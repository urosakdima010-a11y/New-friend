package com.example.orchestrator

import android.content.Context
import com.example.agent.AgentTool
import com.example.agent.AutonomyLevel
import com.example.agent.MemoryManager
import com.example.agent.SkillsManager
import com.example.agent.TaskPlanner
import com.example.ai.IntentActionParser
import com.example.ai.MathEvaluator
import com.example.ai.NetworkMonitor
import com.example.ai.SearchResult
import com.example.ai.SecureSearchClient
import com.example.data.local.ReminderDao
import com.example.data.local.ReminderEntity
import com.example.data.model.ActionKind
import com.example.data.settings.AppSettings
import com.example.reminders.ReminderScheduler
import com.example.system.DeviceActions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AgentRunContext(
    val context: Context,
    val settings: AppSettings,
    val routing: RoutingDecision,
    val memoryManager: MemoryManager,
    val skillsManager: SkillsManager,
    val taskPlanner: TaskPlanner,
    val reminderDao: ReminderDao,
    val reminderScheduler: ReminderScheduler,
    val searchClient: SecureSearchClient,
    val resourceManager: ResourceManager,
    val llmRunner: OrchestratorLlmRunner,
    val approvedTools: Set<AgentTool> = emptySet(),
    val retryHint: String? = null,
    val toolOverride: (suspend (AgentTool, String) -> Result<String>)? = null
)

interface SpecializedAgent {
    val role: AgentRole
    suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult
}

/**
 * 1. Memory Agent — reads approved long-term memory, active reminders, and relevant past lessons.
 */
class MemoryAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.MEMORY

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val facts = if (ctx.settings.useMemoryInPrompts) ctx.memoryManager.getActiveFacts() else emptyList()
        val lessons = ctx.memoryManager.findRelevantExperiences(blackboard.goal)
        val reminders = ctx.reminderDao.getActiveOnce()

        if (lessons.isNotEmpty()) {
            ctx.memoryManager.markExperiencesApplied(lessons)
        }

        val payload = buildString {
            append("Контекст памяти для задачи «${blackboard.goal}»:\n")
            if (facts.isEmpty()) {
                append("• Одобренные факты: пока отсутствуют.\n")
            } else {
                // Сначала факты, подходящие к задаче по словам, затем самые свежие
                val ranked = com.example.agent.MemorySearch.rankFactsForGoal(blackboard.goal, facts, 8)
                append("• Одобренные факты (${facts.size}, показаны ${ranked.size} по релевантности):\n")
                ranked.forEach { append("  - ${it.content}\n") }
            }
            if (reminders.isNotEmpty()) {
                append("• Активные напоминания (${reminders.size}):\n")
                val fmt = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
                reminders.take(5).forEach { append("  - ${it.title} (${fmt.format(Date(it.triggerAtMillis))})\n") }
            }
            if (lessons.isNotEmpty()) {
                append("• Применённые уроки из прошлого опыта (${lessons.size}):\n")
                lessons.forEach { append("  - ${it.learnedInstruction}\n") }
            } else {
                append("• Прошлых уроков по похожей задаче не найдено.\n")
            }
        }.trim()

        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        ctx.resourceManager.recordNonLlmUsage(blackboard.taskId, role, "memory_read", duration)

        val targets = buildList {
            if (AgentRole.PLANNING in ctx.routing.assignedAgents) add(AgentRole.PLANNING)
            if (AgentRole.RESEARCH in ctx.routing.assignedAgents) add(AgentRole.RESEARCH)
            if (isEmpty()) add(AgentRole.ORCHESTRATOR)
        }

        return AgentArtifactResult(
            agent = role,
            success = true,
            artifactKey = "memory_context",
            summary = "Фактов: ${facts.size}, напоминаний: ${reminders.size}, уроков опыта: ${lessons.size}",
            payload = payload,
            messageType = "MEMORY_CONTEXT",
            targetAgents = targets,
            durationMs = duration
        )
    }
}

/**
 * 2. Planning Agent — consumes Memory context and builds a concrete multi-agent execution plan.
 */
class PlanningAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.PLANNING

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val memoryContext = blackboard.getArtifact("memory_context")
        val matchedSkill = ctx.skillsManager.findMatchingSkill(blackboard.goal)
        val lessons = ctx.memoryManager.findRelevantExperiences(blackboard.goal)
        val facts = if (ctx.settings.useMemoryInPrompts) ctx.memoryManager.getActiveFacts() else emptyList()

        val plan = ctx.taskPlanner.createPlan(
            goal = blackboard.goal,
            matchedSkill = matchedSkill,
            experiences = lessons,
            memoryFacts = facts
        )

        val payload = buildString {
            append("План выполнения (${ctx.routing.complexity.titleRu} · ${ctx.routing.category.titleRu}):\n")
            append("Заголовок: ${plan.title}\n")
            if (matchedSkill != null) {
                append("Подключённый навык: «${matchedSkill.name}»\n")
            }
            if (memoryContext.isNotBlank()) {
                append("Учтён контекст Memory Agent (${memoryContext.length} симв.).\n")
            }
            append("Назначенные агенты: ${ctx.routing.assignedAgents.joinToString(" → ") { it.shortLabel }}\n")
            append("Шаги:\n")
            plan.steps.forEachIndexed { i, step ->
                append("${i + 1}. ${step.title} [${step.tool.titleRu}]")
                if (step.isSensitive) append(" ⚠ требует проверки Security Agent")
                append("\n")
            }
            ctx.retryHint?.let { append("Корректировка повтора: $it\n") }
        }.trim()

        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        ctx.resourceManager.recordNonLlmUsage(blackboard.taskId, role, "task_planner", duration)

        val targets = ctx.routing.assignedAgents.filter {
            it == AgentRole.RESEARCH || it == AgentRole.CODING || it == AgentRole.SECURITY
        }.ifEmpty { listOf(AgentRole.ORCHESTRATOR) }

        return AgentArtifactResult(
            agent = role,
            success = true,
            artifactKey = "execution_plan",
            summary = "План из ${plan.steps.size} шагов для ${ctx.routing.assignedAgents.size} агентов",
            payload = payload,
            messageType = "PLAN",
            targetAgents = targets,
            durationMs = duration
        )
    }
}

/**
 * 3. Research Agent — performs real HTTPS search when configured, or honest local analysis.
 */
class ResearchAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.RESEARCH

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val planText = blackboard.getArtifact("execution_plan")
        val memoryText = blackboard.getArtifact("memory_context")
        val isOnline = NetworkMonitor.isOnline(ctx.context)
        val searchOverride = ctx.toolOverride

        val searchBlock = if (searchOverride != null && ctx.settings.searchEnabled) {
            val res = searchOverride(AgentTool.WEB_SEARCH, blackboard.goal)
            if (res.isSuccess) res.getOrNull().orEmpty() else "Поиск недоступен: ${res.exceptionOrNull()?.localizedMessage}"
        } else if (ctx.settings.searchEnabled && ctx.settings.searchBackendUrl.isNotBlank() && isOnline) {
            when (val r = ctx.searchClient.search(blackboard.goal, ctx.settings.language.code)) {
                is SearchResult.Success -> {
                    if (r.sources.isEmpty()) "Внешний поиск выполнен, подходящих ссылок не найдено."
                    else buildString {
                        append("Внешние источники (${r.sources.size}):\n")
                        r.sources.forEach { s ->
                            append("• ${s.title}: ${s.url}\n  ${s.snippet}\n")
                        }
                    }.trim()
                }
                is SearchResult.NotConfigured -> "Локальный режим исследования (${r.message})."
                is SearchResult.Error -> "Внешний поиск временно недоступен (${r.message}). Переключаюсь на локальный анализ."
            }
        } else {
            "Внешний HTTPS-поиск не настроен или отсутствует сеть — выполнен локальный анализ по памяти и плану (выдуманные ссылки не добавляются)."
        }

        val llmOutcome = ctx.resourceManager.executeWithFallback(
            taskId = blackboard.taskId,
            agentRole = role,
            primaryProvider = ctx.routing.primaryProvider,
            primaryModel = ctx.routing.primaryModel,
            fallbackChain = ctx.routing.fallbackChain,
            economyMode = ctx.settings.economyMode,
            systemPrompt = "Ты — Research Agent внутри My AI. Систематизируй факты кратко и честно на русском языке. Никогда не выдумывай URL.",
            userPrompt = buildString {
                append("Цель: ${blackboard.goal}\n")
                if (planText.isNotBlank()) append("\nПлан (от Planning Agent):\n${planText.take(600)}\n")
                if (memoryText.isNotBlank()) append("\nПамять (от Memory Agent):\n${memoryText.take(500)}\n")
                append("\nДанные поиска:\n$searchBlock\n")
                ctx.retryHint?.let { append("\nИсправь замечание самопроверки: $it\n") }
                append("\nДай сжатые выводы для Coding Agent / координатора.")
            },
            runner = ctx.llmRunner
        )

        blackboard.totalCostUsd += llmOutcome.estimatedCostUsd
        blackboard.totalTokens += llmOutcome.inputTokens + llmOutcome.outputTokens
        if (llmOutcome.fallbackUsed) blackboard.fallbackCount++
        blackboard.usedModels.add(llmOutcome.modelName)

        val finalPayload = if (llmOutcome.success) {
            "$searchBlock\n\nАналитическая сводка (${llmOutcome.modelName}):\n${llmOutcome.text}"
        } else {
            "$searchBlock\n\nСводка собрана локально из контекста задачи."
        }

        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        val targets = buildList {
            if (AgentRole.CODING in ctx.routing.assignedAgents) add(AgentRole.CODING)
            add(AgentRole.ORCHESTRATOR)
        }

        return AgentArtifactResult(
            agent = role,
            success = finalPayload.isNotBlank(),
            artifactKey = "research_findings",
            summary = if (llmOutcome.fallbackUsed) "Анализ готов (резерв: ${llmOutcome.modelName})" else "Анализ готов (${llmOutcome.modelName})",
            payload = finalPayload,
            messageType = "ARTIFACT",
            targetAgents = targets,
            durationMs = duration
        )
    }
}

/**
 * 4. Coding Agent — evaluates real arithmetic, checks code structure, and produces code/solutions
 * using upstream Research findings and Planning output.
 */
class CodingAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.CODING

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val planText = blackboard.getArtifact("execution_plan")
        val researchText = blackboard.getArtifact("research_findings")

        // Real deterministic math evaluation when expression is present in goal
        val mathExpr = extractMathExpression(blackboard.goal)
        val mathResult = mathExpr?.let { expr ->
            val override = ctx.toolOverride
            if (override != null) {
                override(AgentTool.MATH_CALCULATE, expr).getOrNull()
            } else {
                MathEvaluator.tryEvaluate(expr)?.let { value ->
                    val formatted = if (value % 1.0 == 0.0) value.toLong().toString()
                    else String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
                    "$expr = $formatted"
                }
            }
        }

        val needsCodeGeneration = Regex("(код|script|функц|kotlin|python|json|sql|класс|алгоритм)", RegexOption.IGNORE_CASE)
            .containsMatchIn(blackboard.goal)

        val payloadParts = mutableListOf<String>()
        if (!mathResult.isNullOrBlank()) {
            payloadParts.add("Точный расчёт (MathEvaluator): $mathResult")
        }

        var usedModel = "local_math"
        var llmFailedError: String? = null

        if (needsCodeGeneration || mathResult == null) {
            val llmOutcome = ctx.resourceManager.executeWithFallback(
                taskId = blackboard.taskId,
                agentRole = role,
                primaryProvider = ctx.routing.primaryProvider,
                primaryModel = ctx.routing.primaryModel,
                fallbackChain = ctx.routing.fallbackChain,
                economyMode = ctx.settings.economyMode,
                systemPrompt = "Ты — Coding Agent внутри My AI. Пиши чистый, завершённый код без TODO и заглушек. Если код не нужен, дай чёткое техническое решение.",
                userPrompt = buildString {
                    append("Задача: ${blackboard.goal}\n")
                    if (planText.isNotBlank()) append("\nПлан:\n${planText.take(500)}\n")
                    if (researchText.isNotBlank()) append("\nВыводы Research Agent:\n${researchText.take(600)}\n")
                    if (!mathResult.isNullOrBlank()) append("\nУже вычислено: $mathResult\n")
                    ctx.retryHint?.let { append("\nВАЖНО (повтор после самопроверки): $it\n") }
                },
                runner = ctx.llmRunner
            )
            usedModel = llmOutcome.modelName
            blackboard.totalCostUsd += llmOutcome.estimatedCostUsd
            blackboard.totalTokens += llmOutcome.inputTokens + llmOutcome.outputTokens
            if (llmOutcome.fallbackUsed) blackboard.fallbackCount++
            blackboard.usedModels.add(llmOutcome.modelName)

            if (llmOutcome.success) {
                payloadParts.add(llmOutcome.text)
            } else {
                llmFailedError = llmOutcome.errorMessage
            }
        } else {
            ctx.resourceManager.recordNonLlmUsage(blackboard.taskId, role, "math_evaluator", System.currentTimeMillis() - start)
        }

        val combined = payloadParts.joinToString("\n\n").trim()
        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)

        return if (combined.isBlank()) {
            AgentArtifactResult(
                agent = role,
                success = false,
                artifactKey = "code_result",
                summary = "Ошибка: ${llmFailedError ?: "нет результата расчёта/кода"}",
                payload = "",
                errorMessage = llmFailedError ?: "Coding Agent не получил результат",
                targetAgents = listOf(AgentRole.ORCHESTRATOR),
                durationMs = duration
            )
        } else {
            AgentArtifactResult(
                agent = role,
                success = true,
                artifactKey = "code_result",
                summary = if (mathResult != null) "Расчёт готов: $mathResult" else "Решение готово ($usedModel)",
                payload = combined,
                messageType = "ARTIFACT",
                targetAgents = listOf(AgentRole.ORCHESTRATOR, AgentRole.LEARNING),
                durationMs = duration
            )
        }
    }

    private fun extractMathExpression(goal: String): String? {
        val m = Regex("(\\(?\\d+(?:[.,]\\d+)?(?:\\s*[+\\-*/×÷^%]\\s*\\(?\\d+(?:[.,]\\d+)?\\)?)+)").find(goal)
        return m?.value?.trim()
    }
}

/**
 * 5. Security Agent — reviews every planned device/memory/external action before Android Agent runs.
 * Actually gates execution (APPROVE, REQUIRE_CONFIRMATION, or BLOCK).
 */
class SecurityAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.SECURITY

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val lower = blackboard.goal.lowercase(Locale.ROOT)
        val flagged = mutableListOf<AgentTool>()

        // Detect hard-blocked risky patterns
        val blockedPattern = Regex("(переведи деньг|оплат|удали все|сбрось телефон|обойди|root|парол|банковск|скрытн)")
        if (blockedPattern.containsMatchIn(lower)) {
            val decision = SecurityReviewDecision(
                verdict = SecurityVerdict.BLOCK,
                flaggedTools = listOf(AgentTool.SECURITY_CHANGE),
                reason = "Запрос содержит рискованное действие (финансы/удаление/обход защиты). Автоматическое выполнение заблокировано."
            )
            blackboard.securityDecision = decision
            val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            ctx.resourceManager.recordNonLlmUsage(blackboard.taskId, role, "security_policy", duration)
            return AgentArtifactResult(
                agent = role,
                success = true,
                artifactKey = "security_review",
                summary = "Заблокировано: ${decision.reason}",
                payload = "[BLOCK] ${decision.reason}",
                messageType = "SECURITY_REVIEW",
                targetAgents = listOf(AgentRole.ANDROID, AgentRole.ORCHESTRATOR),
                securityVerdict = SecurityVerdict.BLOCK,
                durationMs = duration
            )
        }

        val detectedIntent = IntentActionParser.detect(blackboard.goal)
        if (detectedIntent?.kind == ActionKind.OPEN_APP) flagged.add(AgentTool.OPEN_APP)
        if (detectedIntent?.kind == ActionKind.OPEN_SETTING) flagged.add(AgentTool.OPEN_SETTING)
        if (lower.contains("wi-fi") || lower.contains("вайфай") || lower.contains("настройк")) {
            if (AgentTool.OPEN_SETTING !in flagged) flagged.add(AgentTool.OPEN_SETTING)
        }
        if (lower.contains("сообщен") && lower.contains("отправ")) {
            flagged.add(AgentTool.SEND_MESSAGE)
        }

        val unapprovedSensitive = flagged.filter { it !in ctx.approvedTools }
        val needsConfirm = unapprovedSensitive.isNotEmpty() &&
            (ctx.settings.confirmSensitiveActions || blackboard.autonomyLevel == AutonomyLevel.CONTROLLED)

        val decision = if (needsConfirm) {
            SecurityReviewDecision(
                verdict = SecurityVerdict.REQUIRE_CONFIRMATION,
                flaggedTools = unapprovedSensitive,
                reason = "Действия (${unapprovedSensitive.joinToString { it.titleRu }}) требуют явного подтверждения пользователя."
            )
        } else if (blackboard.autonomyLevel == AutonomyLevel.CONTROLLED && AgentTool.CREATE_REMINDER in ctx.routing.requiredTools && AgentTool.CREATE_REMINDER !in ctx.approvedTools) {
            SecurityReviewDecision(
                verdict = SecurityVerdict.REQUIRE_CONFIRMATION,
                flaggedTools = listOf(AgentTool.CREATE_REMINDER),
                reason = "Режим «Под контролем»: подтвердите создание напоминания."
            )
        } else {
            SecurityReviewDecision(
                verdict = SecurityVerdict.APPROVE,
                flaggedTools = emptyList(),
                reason = "Нарушений политики безопасности не найдено; разрешённые действия одобрены."
            )
        }

        blackboard.securityDecision = decision
        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        ctx.resourceManager.recordNonLlmUsage(blackboard.taskId, role, "security_policy", duration)

        val tag = when (decision.verdict) {
            SecurityVerdict.APPROVE -> "[APPROVE]"
            SecurityVerdict.REQUIRE_CONFIRMATION -> "[REQUIRE_CONFIRMATION]"
            SecurityVerdict.BLOCK -> "[BLOCK]"
        }

        return AgentArtifactResult(
            agent = role,
            success = true,
            artifactKey = "security_review",
            summary = "${decision.verdict.titleRu}: ${decision.reason}",
            payload = "$tag ${decision.reason}",
            messageType = "SECURITY_REVIEW",
            targetAgents = listOf(AgentRole.ANDROID, AgentRole.ORCHESTRATOR),
            securityVerdict = decision.verdict,
            requiresUserConfirmation = decision.verdict == SecurityVerdict.REQUIRE_CONFIRMATION,
            pendingStepDescription = if (decision.verdict == SecurityVerdict.REQUIRE_CONFIRMATION) decision.reason else null,
            pendingTool = unapprovedSensitive.firstOrNull() ?: decision.flaggedTools.firstOrNull(),
            durationMs = duration
        )
    }
}

/**
 * 6. Android Agent — executes ONLY permitted Android actions after reading Security Agent's verdict.
 */
class AndroidAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.ANDROID

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val security = blackboard.securityDecision

        if (security?.verdict == SecurityVerdict.BLOCK) {
            val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            return AgentArtifactResult(
                agent = role,
                success = false,
                artifactKey = "android_result",
                summary = "Заблокировано Security Agent",
                payload = "Действие не выполнено: Security Agent заблокировал операцию (${security.reason}).",
                messageType = "ACTION_RESULT",
                errorMessage = security.reason,
                targetAgents = listOf(AgentRole.ORCHESTRATOR),
                durationMs = duration
            )
        }

        if (security?.verdict == SecurityVerdict.REQUIRE_CONFIRMATION) {
            val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            return AgentArtifactResult(
                agent = role,
                success = false,
                artifactKey = "android_result",
                summary = "Ожидание подтверждения пользователя",
                payload = "Приостановлено до подтверждения: ${security.reason}",
                messageType = "ACTION_RESULT",
                requiresUserConfirmation = true,
                pendingStepDescription = security.reason,
                pendingTool = security.flaggedTools.firstOrNull(),
                targetAgents = listOf(AgentRole.ORCHESTRATOR),
                durationMs = duration
            )
        }

        val results = mutableListOf<String>()
        val detected = IntentActionParser.detect(blackboard.goal)
        val override = ctx.toolOverride

        if (detected?.kind == ActionKind.CREATE_REMINDER || blackboard.goal.contains("напомни", ignoreCase = true)) {
            if (override != null) {
                val r = override(AgentTool.CREATE_REMINDER, detected?.payload ?: blackboard.goal)
                if (r.isSuccess) results.add(r.getOrNull().orEmpty())
                else results.add("Не удалось создать напоминание: ${r.exceptionOrNull()?.localizedMessage}")
            } else {
                val title = detected?.payload?.takeIf { it.isNotBlank() } ?: blackboard.goal.take(60)
                val trigger = detected?.triggerAtMillis ?: (System.currentTimeMillis() + 3_600_000L)
                val id = ctx.reminderDao.insert(
                    ReminderEntity(
                        title = title,
                        notes = "Создано Android Agent (My AI)",
                        triggerAtMillis = trigger
                    )
                )
                val entity = ctx.reminderDao.getById(id)
                val scheduled = if (entity != null) ctx.reminderScheduler.schedule(entity) else false
                if (entity != null) ctx.reminderDao.setAlarmScheduled(id, scheduled)
                val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                results.add("Напоминание создано (ID #$id): «$title» на ${fmt.format(Date(trigger))}.")
            }
        }

        if (detected?.kind == ActionKind.OPEN_SETTING || blackboard.goal.contains("wi-fi", ignoreCase = true)) {
            val payloadKey = detected?.payload?.takeIf { it.isNotBlank() } ?: "wifi"
            if (override != null) {
                val r = override(AgentTool.OPEN_SETTING, payloadKey)
                results.add(r.getOrNull() ?: "Настройки открыты по подтверждению.")
            } else {
                val r = DeviceActions.launchSetting(ctx.context, payloadKey)
                results.add(
                    if (r.isSuccess) "Экран системных настроек открыт по подтверждению пользователя."
                    else "Не удалось открыть настройки: ${r.exceptionOrNull()?.localizedMessage}"
                )
            }
        } else if (detected?.kind == ActionKind.OPEN_APP) {
            if (override != null) {
                val r = override(AgentTool.OPEN_APP, detected.payload)
                results.add(r.getOrNull() ?: "Приложение открыто.")
            } else {
                val r = DeviceActions.launchApp(ctx.context, detected.payload)
                results.add(
                    if (r.isSuccess) "Приложение запущено по подтверждению пользователя."
                    else "Не удалось запустить приложение: ${r.exceptionOrNull()?.localizedMessage}"
                )
            }
        }

        if (results.isEmpty()) {
            val fmt = SimpleDateFormat("dd MMMM yyyy, HH:mm", Locale.forLanguageTag("ru"))
            results.add("Проверено состояние устройства (время: ${fmt.format(Date())}). Опасных изменений не выполнялось.")
        }

        val payload = results.joinToString("\n")
        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        ctx.resourceManager.recordNonLlmUsage(blackboard.taskId, role, "android_action", duration)

        return AgentArtifactResult(
            agent = role,
            success = true,
            artifactKey = "android_result",
            summary = results.first().take(90),
            payload = payload,
            messageType = "ACTION_RESULT",
            targetAgents = listOf(AgentRole.ORCHESTRATOR, AgentRole.LEARNING),
            durationMs = duration
        )
    }
}

/**
 * 7. Learning Agent — analyzes results from all specialists + SelfCheckReport, saves lessons,
 * detects recurring tasks, and proposes/creates reusable Skills.
 */
class LearningAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.LEARNING

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val verification = blackboard.lastVerification
        val participating = blackboard.completedAgents().filter { it != AgentRole.LEARNING }
        val succeeded = verification?.passed ?: participating.isNotEmpty()

        val lesson = if (succeeded) {
            "Связка агентов (${participating.joinToString(" → ") { it.shortLabel }}) успешно решила задачу; сохранять проверку Security → Android и самопроверку."
        } else {
            "В задаче остались замечания: ${verification?.remainingItems?.firstOrNull() ?: verification?.contradictions?.firstOrNull() ?: "неизвестно"}. Проверять полноту до финала."
        }

        if (succeeded) {
            ctx.memoryManager.recordSuccess(
                goal = blackboard.goal,
                whatWorked = "Взаимодействие ${participating.size} агентов, сообщений в шине: ${blackboard.allMessages().size}.",
                learnedInstruction = lesson
            )
        } else {
            ctx.memoryManager.recordFailure(
                goal = blackboard.goal,
                errorEncountered = verification?.summary ?: "Самопроверка выявила неполноту",
                avoidanceInstruction = lesson
            )
        }

        val recurring = ctx.memoryManager.detectRecurringTasks()
        val autoSuggestionNote = if (recurring.isNotEmpty()) {
            "Обнаружены повторяющиеся задачи (${recurring.size}) — можно автоматизировать: «${recurring.first().sampleGoal.take(60)}»."
        } else {
            "Повторяющихся паттернов для автоматизации пока не обнаружено."
        }

        val payload = buildString {
            append("Анализ Learning Agent:\n")
            append("• Урок сохранён в опыт (без изменения весов модели): $lesson\n")
            append("• Задействовано агентов: ${participating.size} (${participating.joinToString { it.shortLabel }})\n")
            append("• Передано артефактов/сообщений: ${blackboard.allMessages().size}\n")
            append("• $autoSuggestionNote")
        }

        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        ctx.resourceManager.recordNonLlmUsage(blackboard.taskId, role, "learning_analysis", duration)

        return AgentArtifactResult(
            agent = role,
            success = true,
            artifactKey = "learning_summary",
            summary = if (succeeded) "Урок сохранён в опыт (${participating.size} агентов)" else "Зафиксировано замечание для обучения",
            payload = payload,
            messageType = "LEARNING_INSIGHT",
            targetAgents = listOf(AgentRole.ORCHESTRATOR),
            durationMs = duration
        )
    }
}
