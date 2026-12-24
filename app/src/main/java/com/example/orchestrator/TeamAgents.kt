package com.example.orchestrator

/**
 * Агенты команды My AI 2.0, которых не было в версии 1: Creative и Project Manager.
 */

/**
 * Creative — идеи, тексты, сценарии, названия и описание визуала. Работает через модель;
 * без доступной модели честно сообщает об ошибке, а не придумывает шаблонный ответ.
 */
class CreativeAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.CREATIVE

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val planText = blackboard.getArtifact("execution_plan")
        val researchText = blackboard.getArtifact("research_findings")
        val memoryText = blackboard.getArtifact("memory_context")

        val outcome = ctx.resourceManager.executeWithFallback(
            taskId = blackboard.taskId,
            agentRole = role,
            primaryProvider = ctx.routing.primaryProvider,
            primaryModel = ctx.routing.primaryModel,
            fallbackChain = ctx.routing.fallbackChain,
            economyMode = ctx.settings.economyMode,
            systemPrompt = CREATIVE_SYSTEM_PROMPT,
            userPrompt = buildString {
                append("Задача: ${blackboard.goal}\n")
                if (memoryText.isNotBlank()) append("\nЧто известно о пользователе:\n${memoryText.take(400)}\n")
                if (planText.isNotBlank()) append("\nПлан:\n${planText.take(400)}\n")
                if (researchText.isNotBlank()) append("\nФакты от Researcher:\n${researchText.take(500)}\n")
                ctx.retryHint?.let { append("\nВАЖНО (повтор после самопроверки): $it\n") }
            },
            runner = ctx.llmRunner
        )
        blackboard.totalCostUsd += outcome.estimatedCostUsd
        blackboard.totalTokens += outcome.inputTokens + outcome.outputTokens
        if (outcome.fallbackUsed) blackboard.fallbackCount++
        blackboard.usedModels.add(outcome.modelName)

        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        val text = outcome.text.trim()
        return if (outcome.success && text.isNotBlank()) {
            AgentArtifactResult(
                agent = role,
                success = true,
                artifactKey = "creative_result",
                summary = "Идеи готовы (${outcome.modelName})",
                payload = text,
                messageType = "ARTIFACT",
                targetAgents = listOf(AgentRole.ORCHESTRATOR, AgentRole.PROJECT_MANAGER),
                durationMs = duration
            )
        } else {
            AgentArtifactResult(
                agent = role,
                success = false,
                artifactKey = "creative_result",
                summary = "Ошибка: ${outcome.errorMessage ?: "модель не вернула результат"}",
                payload = "",
                errorMessage = outcome.errorMessage ?: "Creative не получил ответ модели",
                targetAgents = listOf(AgentRole.ORCHESTRATOR),
                durationMs = duration
            )
        }
    }

    companion object {
        const val CREATIVE_SYSTEM_PROMPT =
            "Ты — Creative внутри My AI. Предлагай 3–5 разных конкретных вариантов (идеи, тексты, " +
                "названия, сценарии или описание визуала), у каждого — короткое пояснение, кому и зачем он подходит. " +
                "Пиши по-русски, без воды и без общих фраз."
    }
}

/**
 * Project Manager — сводит работу команды: кто что сделал, что не готово и какой следующий шаг.
 * Работает локально по результатам агентов и отчёту самопроверки, без вызова модели.
 */
class ProjectManagerAgent : SpecializedAgent {
    override val role: AgentRole = AgentRole.PROJECT_MANAGER

    override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
        val start = System.currentTimeMillis()
        val status = buildStatus(blackboard, ctx.routing.assignedAgents)
        val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        ctx.resourceManager.recordNonLlmUsage(blackboard.taskId, role, "project_status", duration)

        return AgentArtifactResult(
            agent = role,
            success = true,
            artifactKey = "project_status",
            summary = status.summary,
            payload = status.text,
            messageType = "ARTIFACT",
            targetAgents = listOf(AgentRole.ORCHESTRATOR),
            durationMs = duration
        )
    }

    data class ProjectStatus(
        val done: Int,
        val failed: Int,
        val waiting: Int,
        val nextSteps: List<String>,
        val summary: String,
        val text: String
    )

    companion object {
        /** Не учитывает служебные роли, которые запускаются после сводки. */
        private val SKIPPED = setOf(AgentRole.ORCHESTRATOR, AgentRole.PROJECT_MANAGER, AgentRole.LEARNING)

        fun buildStatus(blackboard: AgentBlackboard, assigned: List<AgentRole>): ProjectStatus {
            val team = assigned.filter { it !in SKIPPED }
            var done = 0
            var failed = 0
            var waiting = 0
            val nextSteps = mutableListOf<String>()
            val lines = mutableListOf<String>()

            team.forEach { member ->
                val res = blackboard.getAgentResult(member)
                when {
                    res == null -> {
                        failed++
                        lines.add("○ ${member.titleRu} — не выполнен")
                        nextSteps.add("Повторить шаг «${member.titleRu}»")
                    }
                    res.requiresUserConfirmation -> {
                        waiting++
                        lines.add("⏸ ${member.titleRu} — ждёт подтверждения")
                        nextSteps.add("Подтвердить: ${res.pendingStepDescription ?: res.summary}")
                    }
                    res.securityVerdict == SecurityVerdict.BLOCK -> {
                        done++
                        lines.add("⛔ ${member.titleRu} — действие заблокировано")
                    }
                    !res.success -> {
                        failed++
                        lines.add("✗ ${member.titleRu} — ${res.errorMessage ?: res.summary}")
                        nextSteps.add("Исправить: ${member.titleRu} (${res.errorMessage ?: res.summary})")
                    }
                    else -> {
                        done++
                        lines.add("✓ ${member.titleRu} — ${res.summary}")
                    }
                }
            }

            blackboard.lastVerification?.remainingItems
                ?.filter { item -> nextSteps.none { it.contains(item) } }
                ?.take(3)
                ?.forEach { nextSteps.add(it) }

            val total = team.size.coerceAtLeast(1)
            val summary = when {
                failed == 0 && waiting == 0 -> "Проект закрыт: $done из ${team.size} этапов готовы"
                waiting > 0 -> "Ждёт подтверждения: $waiting, готово $done из ${team.size}"
                else -> "Готово $done из ${team.size}, требуют доработки: $failed"
            }
            val text = buildString {
                append("Статус проекта (Project Manager): ${done * 100 / total}% готово\n")
                lines.forEach { append(it).append('\n') }
                if (nextSteps.isNotEmpty()) {
                    append("\nСледующие шаги:\n")
                    nextSteps.distinct().forEachIndexed { i, s -> append("${i + 1}. $s\n") }
                } else {
                    append("\nСледующих шагов нет: всё, что поручено команде, выполнено.")
                }
            }.trim()

            return ProjectStatus(done, failed, waiting, nextSteps.distinct(), summary, text)
        }
    }
}
