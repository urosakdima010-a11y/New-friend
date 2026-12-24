package com.example.orchestrator

import android.content.Context
import com.example.agent.AgentStepStatus
import com.example.agent.AgentTaskStatus
import com.example.agent.AgentTool
import com.example.agent.AutonomyLevel
import com.example.agent.MemoryManager
import com.example.agent.SkillsManager
import com.example.agent.TaskPlanner
import com.example.ai.AiRequest
import com.example.ai.AiStreamEvent
import com.example.ai.AiEngineFactory
import com.example.ai.CustomCloudProviderEngine
import com.example.ai.FirebaseGeminiEngine
import com.example.ai.IntentActionParser
import com.example.ai.NetworkMonitor
import com.example.ai.OfflineRuleBasedEngine
import com.example.ai.SecureSearchClient
import com.example.data.local.AgentLogDao
import com.example.data.local.AgentLogEntity
import com.example.data.local.AgentMessageDao
import com.example.data.local.AgentMessageEntity
import com.example.data.local.AgentStepDao
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskDao
import com.example.data.local.AgentTaskEntity
import com.example.data.local.ReminderDao
import com.example.data.local.VerificationReportDao
import com.example.data.local.VerificationReportEntity
import com.example.data.settings.AiProviderType
import com.example.data.settings.SettingsRepository
import com.example.reminders.ReminderScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import org.json.JSONArray
import java.util.Locale

/**
 * Central Brain of My AI: classifies incoming tasks from chat, voice, or the Agent tab,
 * routes to appropriate AI models and tools, dispatches 7 collaborating specialized agents
 * over a persistent Room message bus, enforces security/budget/loop/retry guards, verifies
 * results against the goal before finishing, and supports checkpoint restart recovery.
 */
class AIOrchestrator(
    private val context: Context,
    private val taskDao: AgentTaskDao,
    private val stepDao: AgentStepDao,
    private val logDao: AgentLogDao,
    private val messageDao: AgentMessageDao,
    private val verificationDao: VerificationReportDao,
    private val reminderDao: ReminderDao,
    private val settingsRepository: SettingsRepository,
    private val memoryManager: MemoryManager,
    private val skillsManager: SkillsManager,
    private val taskPlanner: TaskPlanner,
    private val reminderScheduler: ReminderScheduler,
    val resourceManager: ResourceManager,
    private val onNotify: (taskId: Long, title: String, message: String) -> Unit = { _, _, _ -> },
    private val llmRunnerOverride: OrchestratorLlmRunner? = null,
    private val toolOverride: (suspend (AgentTool, String) -> Result<String>)? = null,
    private val agentOverrides: Map<AgentRole, SpecializedAgent> = emptyMap(),
    private val onlineOverride: (() -> Boolean)? = null
) {
    private val searchClient = SecureSearchClient(settingsRepository)
    private val offlineEngine = OfflineRuleBasedEngine()
    private val customEngine = CustomCloudProviderEngine(settingsRepository)
    private val engineFactory = AiEngineFactory(context, settingsRepository)
    private val geminiEngine by lazy {
        FirebaseGeminiEngine(context) { "gemini-4-hydrogen" }
    }

    private val defaultAgents: Map<AgentRole, SpecializedAgent> = mapOf(
        AgentRole.MEMORY to MemoryAgent(),
        AgentRole.PLANNING to PlanningAgent(),
        AgentRole.RESEARCH to ResearchAgent(),
        AgentRole.CODING to CodingAgent(),
        AgentRole.CREATIVE to CreativeAgent(),
        AgentRole.PROJECT_MANAGER to ProjectManagerAgent(),
        AgentRole.SECURITY to SecurityAgent(),
        AgentRole.ANDROID to AndroidAgent(),
        AgentRole.LEARNING to LearningAgent()
    )

    private val defaultLlmRunner = OrchestratorLlmRunner { provider, modelName, systemPrompt, userPrompt ->
        val engine = when (provider) {
            AiProviderType.OFFLINE_LOCAL -> offlineEngine
            AiProviderType.CUSTOM_OPENAI_COMPATIBLE -> customEngine
            else -> engineFactory.engineFor(provider, modelName)
        }
        var output = ""
        var err: String? = null
        val req = AiRequest(
            userPrompt = "$systemPrompt\n\n$userPrompt",
            history = emptyList(),
            attachments = emptyList(),
            memoryFacts = memoryManager.getActiveFacts(),
            searchSources = emptyList(),
            systemLanguageCode = settingsRepository.getSnapshot().language.code,
            activeReminders = reminderDao.getActiveOnce()
        )
        engine.streamReply(req).collect { event ->
            when (event) {
                is AiStreamEvent.Delta -> output = event.text
                is AiStreamEvent.Complete -> output = event.fullText
                is AiStreamEvent.Error -> err = event.message
            }
        }
        if (err != null && output.isBlank()) Result.failure(IllegalStateException(err))
        else Result.success(output)
    }

    /**
     * Один запрос к модели вне многоагентной задачи (например, AI-архитектор Developer Studio).
     * Идёт через тот же роутер моделей, резервные модели и учёт расходов.
     */
    suspend fun generateOnce(
        role: AgentRole,
        systemPrompt: String,
        userPrompt: String,
        complexity: TaskComplexity = TaskComplexity.MEDIUM
    ): ModelExecutionOutcome {
        val settings = settingsRepository.getSnapshot()
        val snapshot = resourceManager.getTodaySnapshot(settings)
        val isOnline = onlineOverride?.invoke() ?: NetworkMonitor.isOnline(context)
        val (primaryProvider, primaryModel, fallbacks) = resourceManager.selectProviderAndFallbacks(
            settings = settings,
            complexity = complexity,
            isOnline = isOnline,
            snapshot = snapshot,
            firebaseAvailable = com.example.ai.FirebaseStatus.isConfigured(context)
        )
        return resourceManager.executeWithFallback(
            taskId = null,
            agentRole = role,
            primaryProvider = primaryProvider,
            primaryModel = primaryModel,
            fallbackChain = fallbacks,
            economyMode = settings.economyMode,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            runner = llmRunnerOverride ?: defaultLlmRunner
        )
    }

    fun observeMessages(taskId: Long): Flow<List<AgentMessageEntity>> = messageDao.observeForTask(taskId)
    fun observeLatestVerification(taskId: Long): Flow<VerificationReportEntity?> =
        verificationDao.observeLatestForTask(taskId)

    /**
     * Classifies task type, complexity, required tools, participating agents, and optimal model route.
     */
    suspend fun classifyAndRoute(goal: String): RoutingDecision {
        val settings = settingsRepository.getSnapshot()
        val snapshot = resourceManager.getTodaySnapshot(settings)
        val isOnline = onlineOverride?.invoke() ?: NetworkMonitor.isOnline(context)
        val lower = goal.lowercase(Locale.ROOT)

        val wantsMemory = Regex("(памят|помни|предпочтен|учт|мой|мои|истори)").containsMatchIn(lower)
        val wantsResearch = Regex("(найди|поищи|исследуй|проанализируй|сравни|обзор|информац|новост|тренды|изучи)").containsMatchIn(lower)
        val wantsCoding = Regex("(код|script|функц|kotlin|python|json|sql|класс|алгоритм|посчитай|вычисли|расчёт|расчет|бюджет|\\d+\\s*[+\\-*/]\\s*\\d+)").containsMatchIn(lower)
        val detectedIntent = IntentActionParser.detect(goal)
        val wantsAndroid = detectedIntent != null || Regex("(напомни|будильник|wi-fi|вайфай|настройк|открой|запусти|приложени|переведи деньг|удали все|отправь сообщен)").containsMatchIn(lower)
        val wantsPlanning = Regex("(план|этап|расписан|шаг|стратег|организуй|составь|подготовь)").containsMatchIn(lower)
        val wantsCreative = Regex("(придумай|иде[яи]|креатив|дизайн|сценари|слоган|назван|логотип|сюжет|стих|сочини|вдохнов|оформлен)").containsMatchIn(lower)

        val requiredTools = linkedSetOf<AgentTool>()
        if (wantsMemory) requiredTools.add(AgentTool.MEMORY_READ)
        if (wantsResearch) requiredTools.add(AgentTool.WEB_SEARCH)
        if (Regex("\\d+\\s*[+\\-*/]\\s*\\d+").containsMatchIn(lower) || lower.contains("посчитай")) {
            requiredTools.add(AgentTool.MATH_CALCULATE)
        }
        if (wantsCoding) requiredTools.add(AgentTool.AI_REASONING)
        if (lower.contains("напомни") || detectedIntent?.kind == com.example.data.model.ActionKind.CREATE_REMINDER) {
            requiredTools.add(AgentTool.CREATE_REMINDER)
        }
        if (detectedIntent?.kind == com.example.data.model.ActionKind.OPEN_SETTING || lower.contains("wi-fi") || lower.contains("настройк")) {
            requiredTools.add(AgentTool.OPEN_SETTING)
        }
        if (detectedIntent?.kind == com.example.data.model.ActionKind.OPEN_APP) {
            requiredTools.add(AgentTool.OPEN_APP)
        }
        if (requiredTools.isEmpty()) requiredTools.add(AgentTool.AI_REASONING)

        val signalCount = listOf(wantsMemory, wantsResearch, wantsCoding, wantsAndroid, wantsPlanning, wantsCreative).count { it }
        val complexity = when {
            signalCount >= 3 || goal.length > 140 -> TaskComplexity.COMPLEX
            signalCount == 2 || wantsResearch || wantsCoding || wantsAndroid || wantsCreative -> TaskComplexity.MEDIUM
            else -> TaskComplexity.SIMPLE
        }

        val category = when {
            signalCount >= 2 -> TaskCategory.MULTI_AGENT_COMPLEX
            wantsCoding -> TaskCategory.CODING
            wantsCreative -> TaskCategory.CREATIVE
            wantsResearch -> TaskCategory.RESEARCH
            wantsAndroid -> TaskCategory.DEVICE_ACTION
            wantsPlanning -> TaskCategory.PLANNING
            wantsMemory -> TaskCategory.MEMORY
            else -> TaskCategory.CHAT_QA
        }

        // Compose real cooperating agent pipeline
        val agents = linkedSetOf<AgentRole>()
        agents.add(AgentRole.MEMORY)
        agents.add(AgentRole.PLANNING)
        if (wantsResearch || complexity == TaskComplexity.COMPLEX) agents.add(AgentRole.RESEARCH)
        if (wantsCoding || complexity == TaskComplexity.COMPLEX) agents.add(AgentRole.CODING)
        if (wantsCreative) agents.add(AgentRole.CREATIVE)
        if (wantsAndroid || complexity == TaskComplexity.COMPLEX) {
            agents.add(AgentRole.SECURITY)
            agents.add(AgentRole.ANDROID)
        }
        // Project Manager сводит работу, когда в задаче участвует большая команда
        if (complexity == TaskComplexity.COMPLEX || agents.size >= 4) agents.add(AgentRole.PROJECT_MANAGER)
        agents.add(AgentRole.LEARNING)

        val (primaryProvider, primaryModel, fallbacks) = resourceManager.selectProviderAndFallbacks(
            settings = settings,
            complexity = complexity,
            isOnline = isOnline,
            snapshot = snapshot,
            firebaseAvailable = com.example.ai.FirebaseStatus.isConfigured(context)
        )

        val economyApplied = settings.economyMode || snapshot.budgetExceeded ||
            primaryModel == ResourceManager.ECONOMY_GEMINI_MODEL

        val rationale = buildString {
            append("Тип: ${category.titleRu}, сложность: ${complexity.titleRu}. ")
            append("Выбран $primaryModel")
            if (snapshot.budgetExceeded) append(" (дневной лимит бюджета достигнут → локальный режим)")
            else if (settings.economyMode) append(" (экономный режим API)")
            append(". Команда: ${agents.joinToString(" → ") { it.shortLabel }}.")
        }

        return RoutingDecision(
            category = category,
            complexity = complexity,
            primaryProvider = primaryProvider,
            primaryModel = primaryModel,
            fallbackChain = fallbacks,
            economyApplied = economyApplied,
            requiredTools = requiredTools.toList(),
            assignedAgents = agents.toList(),
            rationaleRu = rationale
        )
    }

    /**
     * Heuristic helper for Chat / Voice: detects whether an ordinary message should be routed
     * directly to the Central Brain multi-agent orchestrator.
     */
    fun shouldOrchestrateFromConversation(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        val hasExplicitPrefix = com.example.agent.AgentTriggerParser.extractGoalOrNull(text) != null
        val isComplexMultiStep = listOf(
            Regex("(и\\s+посчитай|и\\s+создай|и\\s+напомни|и\\s+открой|и\\s+проанализируй)"),
            Regex("(составь\\s+план.*и\\s+)"),
            Regex("(исследуй.*код|найди.*и\\s+сделай)"),
            Regex("(проверь\\s+безопасн|мультиагент|оркестрат)")
        ).any { it.containsMatchIn(lower) }
        return hasExplicitPrefix || isComplexMultiStep
    }

    suspend fun createOrchestratedTask(
        goal: String,
        source: String = "agent",
        autonomyLevel: AutonomyLevel? = null
    ): Long {
        skillsManager.ensureDefaultSkillsSeeded()
        val settings = settingsRepository.getSnapshot()
        val level = autonomyLevel ?: settings.defaultAutonomyLevel
        val cleanGoal = com.example.agent.AgentTriggerParser.extractGoalOrNull(goal) ?: goal.trim()
        val now = System.currentTimeMillis()
        val taskId = taskDao.insert(
            AgentTaskEntity(
                title = cleanGoal.take(48).let { if (cleanGoal.length > 48) "$it…" else it },
                goal = cleanGoal,
                status = AgentTaskStatus.QUEUED.key,
                autonomyLevel = level.key,
                progressPercent = 0,
                planSummary = "$ORCHESTRATOR_TAG[$source]",
                createdAt = now,
                updatedAt = now
            )
        )
        log(taskId, "USER", "Центральный мозг принял задачу ($source, ${level.titleRu}): «$cleanGoal»")
        return taskId
    }

    fun isOrchestratedTask(task: AgentTaskEntity): Boolean =
        task.planSummary.startsWith(ORCHESTRATOR_TAG)

    /**
     * Executes (or resumes from checkpoint!) a full multi-agent orchestrated task.
     */
    suspend fun orchestrate(taskId: Long): AgentTaskStatus {
        var task = taskDao.getById(taskId) ?: return AgentTaskStatus.CANCELLED
        if (task.status == AgentTaskStatus.CANCELLED.key || task.status == AgentTaskStatus.COMPLETED.key) {
            return AgentTaskStatus.entries.firstOrNull { it.key == task.status } ?: AgentTaskStatus.COMPLETED
        }
        if (task.status == AgentTaskStatus.PAUSED.key) return AgentTaskStatus.PAUSED

        val settings = settingsRepository.getSnapshot()
        val routing = classifyAndRoute(task.goal)
        val autonomy = AutonomyLevel.entries.firstOrNull { it.key == task.autonomyLevel } ?: AutonomyLevel.AUTONOMOUS
        val source = extractSource(task.planSummary)

        val blackboard = AgentBlackboard(
            taskId = taskId,
            goal = task.goal,
            autonomyLevel = autonomy,
            source = source
        )

        // Recovery after restart: reload persisted inter-agent messages & artifacts!
        val persistedMsgs = messageDao.getForTaskOnce(taskId)
        if (persistedMsgs.isNotEmpty()) {
            blackboard.restoreFromPersistedMessages(persistedMsgs)
            log(taskId, "INFO", "Восстановлено из памяти задачи: ${persistedMsgs.size} меж-агентных сообщений.")
        }

        // Prepare step cards in DB so existing Active/Detail UI displays live step states!
        var steps = stepDao.getForTaskOnce(taskId)
        if (steps.isEmpty()) {
            val stepEntities = routing.assignedAgents.mapIndexed { idx, role ->
                AgentStepEntity(
                    taskId = taskId,
                    orderIndex = idx,
                    title = "${role.titleRu} (${role.shortLabel})",
                    description = agentDescription(role),
                    toolName = primaryToolFor(role).key,
                    inputPayload = task.goal,
                    expectedCheck = "Проверенный артефакт от ${role.titleRu}",
                    isSensitive = role == AgentRole.ANDROID && routing.requiredTools.any { it.isInherentlySensitive },
                    status = AgentStepStatus.PENDING.key
                )
            }
            stepDao.insertAll(stepEntities)
            steps = stepDao.getForTaskOnce(taskId)
            publishMessage(
                blackboard,
                from = AgentRole.ORCHESTRATOR,
                to = AgentRole.MEMORY,
                type = "PLAN",
                artifactKey = "routing_decision",
                summary = routing.rationaleRu,
                payload = "Категория: ${routing.category.titleRu}\nСложность: ${routing.complexity.titleRu}\nМодель: ${routing.primaryModel}\nАгенты: ${routing.assignedAgents.joinToString(" → ") { it.titleRu }}"
            )
        }

        task = task.copy(
            status = AgentTaskStatus.RUNNING.key,
            planSummary = "$ORCHESTRATOR_TAG[$source] ${routing.rationaleRu}",
            awaitingStepId = null,
            updatedAt = System.currentTimeMillis()
        )
        taskDao.update(task)
        log(taskId, "PLAN", routing.rationaleRu)

        val approvedTools = steps.filter { it.userApproved }.map { AgentTool.fromKey(it.toolName) }.toSet()
        val stepsByRole = steps.mapIndexedNotNull { idx, step ->
            routing.assignedAgents.getOrNull(idx)?.let { it to step }
        }.toMap()

        val maxLoops = settings.maxOrchestrationSteps.coerceAtLeast(4)
        val maxRetries = settings.maxTaskRetries.coerceAtLeast(0)
        val workQueue = ArrayDeque<AgentRole>()
        val completedBefore = blackboard.completedAgents()

        // Skip agents already completed before a restart/pause OR explicitly skipped by user
        val skippedRoles = stepsByRole
            .filterValues { it.status == AgentStepStatus.SKIPPED.key }
            .keys
        routing.assignedAgents
            .filter { it !in AgentRole.FINALIZERS }
            .filter { it !in completedBefore && it !in skippedRoles }
            .forEach { workQueue.addLast(it) }

        val runner = llmRunnerOverride ?: defaultLlmRunner
        var verificationAttempt = 0
        var lastStopReason = StopReason.NONE

        // --- Main Orchestration Loop (with Loop Guard, Budget Guard & Live Cancellation) ---
        while (workQueue.isNotEmpty()) {
            val freshTask = taskDao.getById(taskId) ?: return AgentTaskStatus.CANCELLED
            if (freshTask.status == AgentTaskStatus.CANCELLED.key) {
                return finishStopped(freshTask, blackboard, routing, StopReason.USER_CANCELLED, AgentTaskStatus.CANCELLED)
            }
            if (freshTask.status == AgentTaskStatus.PAUSED.key) {
                log(taskId, "USER", "Задача приостановлена пользователем.")
                return AgentTaskStatus.PAUSED
            }

            if (blackboard.stepCounter >= maxLoops) {
                lastStopReason = StopReason.LOOP_GUARD
                log(taskId, "ERROR", "Сработала защита от бесконечного цикла (лимит: $maxLoops переходов).")
                break
            }

            val currentRole = workQueue.removeFirst()
            blackboard.stepCounter++

            // Budget check before invoking cloud-capable agent
            val todaySnap = resourceManager.getTodaySnapshot(settings)
            if (todaySnap.budgetExceeded && routing.primaryProvider != AiProviderType.OFFLINE_LOCAL) {
                publishMessage(
                    blackboard,
                    from = AgentRole.ORCHESTRATOR,
                    to = currentRole,
                    type = "BUDGET_ALERT",
                    artifactKey = "",
                    summary = "Дневной лимит $${String.format(Locale.US, "%.2f", todaySnap.dailyBudgetUsd)} достигнут — переход на локальный движок",
                    payload = "Потрачено сегодня: $${String.format(Locale.US, "%.4f", todaySnap.todayCostUsd)}"
                )
            }

            // Re-read step approval status live in case user just confirmed it!
            val stepEntity = stepsByRole[currentRole]?.let { stepDao.getById(it.id) }
            val effectiveApprovedTools = approvedTools.toMutableSet()
            val androidStep = stepsByRole[AgentRole.ANDROID]?.let { stepDao.getById(it.id) }
            val securityStep = stepsByRole[AgentRole.SECURITY]?.let { stepDao.getById(it.id) }
            val explicitlyApprovedForCurrent = stepEntity?.userApproved == true ||
                (currentRole == AgentRole.ANDROID && (androidStep?.userApproved == true || securityStep?.userApproved == true))
            if (explicitlyApprovedForCurrent) {
                stepEntity?.let { effectiveApprovedTools.add(AgentTool.fromKey(it.toolName)) }
                androidStep?.takeIf { it.userApproved }?.let { effectiveApprovedTools.add(AgentTool.fromKey(it.toolName)) }
                securityStep?.takeIf { it.userApproved }?.let { effectiveApprovedTools.add(AgentTool.fromKey(it.toolName)) }
                routing.requiredTools
                    .filter { it == AgentTool.OPEN_SETTING || it == AgentTool.OPEN_APP || it == AgentTool.CREATE_REMINDER }
                    .forEach { effectiveApprovedTools.add(it) }
                if (currentRole == AgentRole.ANDROID && blackboard.securityDecision?.verdict == SecurityVerdict.REQUIRE_CONFIRMATION) {
                    blackboard.securityDecision = SecurityReviewDecision(
                        verdict = SecurityVerdict.APPROVE,
                        flaggedTools = emptyList(),
                        reason = "Действие явно подтверждено пользователем."
                    )
                }
            }

            val stepCtx = AgentRunContext(
                context = context,
                settings = settings,
                routing = if (todaySnap.budgetExceeded) {
                    routing.copy(primaryProvider = AiProviderType.OFFLINE_LOCAL, primaryModel = ResourceManager.LOCAL_MODEL_NAME, fallbackChain = emptyList())
                } else routing,
                memoryManager = memoryManager,
                skillsManager = skillsManager,
                taskPlanner = taskPlanner,
                reminderDao = reminderDao,
                reminderScheduler = reminderScheduler,
                searchClient = searchClient,
                resourceManager = resourceManager,
                llmRunner = runner,
                approvedTools = effectiveApprovedTools,
                retryHint = if ((blackboard.retryCounts[currentRole] ?: 0) > 0) {
                    blackboard.lastVerification?.contradictions?.joinToString("; ")
                        ?.ifBlank { blackboard.lastVerification?.remainingItems?.joinToString("; ") }
                } else null,
                toolOverride = toolOverride
            )

            stepEntity?.let { stepDao.update(it.copy(status = AgentStepStatus.RUNNING.key, startedAt = it.startedAt ?: System.currentTimeMillis())) }
            log(taskId, "STEP", "Запуск ${currentRole.titleRu} (шаг ${blackboard.stepCounter}/$maxLoops)…")

            val agent = agentOverrides[currentRole] ?: defaultAgents.getValue(currentRole)
            val result = try {
                agent.execute(stepCtx, blackboard)
            } catch (e: Exception) {
                AgentArtifactResult(
                    agent = currentRole,
                    success = false,
                    artifactKey = "${currentRole.key}_result",
                    summary = "Ошибка: ${e.localizedMessage ?: "неизвестный сбой"}",
                    payload = "",
                    errorMessage = e.localizedMessage ?: "сбой агента"
                )
            }

            blackboard.putAgentResult(result)

            // Publish REAL inter-agent handoff messages on the persistent bus
            val recipients = if (result.targetAgents.isEmpty()) listOf(AgentRole.ORCHESTRATOR) else result.targetAgents
            recipients.forEach { target ->
                publishMessage(
                    blackboard,
                    from = currentRole,
                    to = target,
                    type = result.messageType,
                    artifactKey = result.artifactKey,
                    summary = result.summary,
                    payload = result.payload.ifBlank { result.errorMessage.orEmpty() }
                )
            }

            // Security Gate Enforcement: if Security says REQUIRE_CONFIRMATION or Android pauses -> WAIT for user!
            if (result.requiresUserConfirmation || result.securityVerdict == SecurityVerdict.REQUIRE_CONFIRMATION) {
                val gateStep = stepsByRole[AgentRole.ANDROID] ?: stepEntity
                gateStep?.let {
                    val pendingToolKey = result.pendingTool?.key ?: it.toolName
                    stepDao.update(
                        it.copy(
                            status = AgentStepStatus.AWAITING_CONFIRMATION.key,
                            toolName = pendingToolKey,
                            errorMessage = result.pendingStepDescription ?: result.summary
                        )
                    )
                }
                task = freshTask.copy(
                    status = AgentTaskStatus.AWAITING_CONFIRMATION.key,
                    awaitingStepId = gateStep?.id,
                    errorSummary = result.pendingStepDescription ?: result.summary,
                    updatedAt = System.currentTimeMillis()
                )
                taskDao.update(task)
                log(taskId, "USER", "Пауза безопасности: ${result.pendingStepDescription ?: result.summary}")
                onNotify(taskId, "My AI ждёт подтверждения", result.summary)
                return AgentTaskStatus.AWAITING_CONFIRMATION
            }

            // If Security Agent BLOCKED the action, record failure cleanly and continue to verification/report
            if (result.securityVerdict == SecurityVerdict.BLOCK) {
                stepEntity?.let {
                    stepDao.update(it.copy(status = AgentStepStatus.COMPLETED.key, outputText = result.payload, validationNote = "Блокировка выполнена"))
                }
                log(taskId, "CHECK", "Security Agent заблокировал рискованное действие.")
                continue
            }

            stepEntity?.let {
                stepDao.update(
                    it.copy(
                        status = if (result.success) AgentStepStatus.COMPLETED.key else AgentStepStatus.FAILED.key,
                        outputText = result.payload,
                        validationNote = if (result.success) result.summary else "",
                        errorMessage = if (result.success) "" else result.errorMessage ?: result.summary,
                        retryCount = blackboard.retryCounts[currentRole] ?: 0,
                        completedAt = System.currentTimeMillis()
                    )
                )
            }

            // Update progress percentage
            val doneCount = blackboard.completedAgents().size
            val totalCount = routing.assignedAgents.size.coerceAtLeast(1)
            taskDao.updateProgress(taskId, ((doneCount * 90f) / totalCount).toInt().coerceIn(5, 92))

            // Self-Verification gate when workQueue finishes before Learning Agent
            if (workQueue.isEmpty() && settings.enableSelfVerification) {
                verificationAttempt++
                val check = SelfVerifier.verify(
                    goal = task.goal,
                    assignedAgents = routing.assignedAgents,
                    blackboard = blackboard,
                    attemptNumber = verificationAttempt
                )
                blackboard.lastVerification = check
                verificationDao.insert(SelfVerifier.toEntity(taskId, check))
                publishMessage(
                    blackboard,
                    from = AgentRole.ORCHESTRATOR,
                    to = AgentRole.LEARNING,
                    type = "VERIFICATION",
                    artifactKey = "verification_report_$verificationAttempt",
                    summary = check.summary,
                    payload = buildString {
                        append("Соответствие цели: ${check.goalMatchScore}%\n")
                        append("Полнота: ${check.completenessScore}%\n")
                        if (check.contradictions.isNotEmpty()) append("Противоречия: ${check.contradictions.joinToString("; ")}\n")
                        if (check.remainingItems.isNotEmpty()) append("Осталось: ${check.remainingItems.joinToString("; ")}")
                    }
                )
                log(taskId, "CHECK", check.summary)

                if (!check.passed && check.retryAgents.isNotEmpty()) {
                    val eligibleRetries = check.retryAgents.filter { role ->
                        (blackboard.retryCounts[role] ?: 0) < maxRetries
                    }
                    if (eligibleRetries.isNotEmpty() && blackboard.stepCounter < maxLoops) {
                        eligibleRetries.forEach { role ->
                            blackboard.retryCounts[role] = (blackboard.retryCounts[role] ?: 0) + 1
                            blackboard.clearAgentForRetry(role)
                            publishMessage(
                                blackboard,
                                from = AgentRole.ORCHESTRATOR,
                                to = role,
                                type = "RETRY_DIRECTIVE",
                                artifactKey = "",
                                summary = "Повторная попытка №${blackboard.retryCounts[role]} после самопроверки",
                                payload = (check.contradictions + check.remainingItems).joinToString("\n")
                            )
                            log(taskId, "RECOVERY", "Самоконтроль отправил ${role.titleRu} на повтор №${blackboard.retryCounts[role]}.")
                            workQueue.addLast(role)
                        }
                    } else if (eligibleRetries.isNotEmpty()) {
                        lastStopReason = StopReason.LOOP_GUARD
                        log(taskId, "ERROR", "Сработала защита от бесконечного цикла (лимит: $maxLoops переходов).")
                    } else {
                        lastStopReason = StopReason.MAX_RETRIES
                    }
                }
            }
        }

        // Финальные агенты (Project Manager, затем Learning) — после самопроверки, если не сработала защита цикла
        if (lastStopReason != StopReason.LOOP_GUARD) {
            AgentRole.FINALIZERS.filter { it in routing.assignedAgents }.forEach { role ->
                val finalStep = stepsByRole[role]
                finalStep?.let { stepDao.update(it.copy(status = AgentStepStatus.RUNNING.key, startedAt = System.currentTimeMillis())) }
                val stepCtx = AgentRunContext(
                    context = context,
                    settings = settings,
                    routing = routing,
                    memoryManager = memoryManager,
                    skillsManager = skillsManager,
                    taskPlanner = taskPlanner,
                    reminderDao = reminderDao,
                    reminderScheduler = reminderScheduler,
                    searchClient = searchClient,
                    resourceManager = resourceManager,
                    llmRunner = runner,
                    toolOverride = toolOverride
                )
                val finalAgent = agentOverrides[role] ?: defaultAgents.getValue(role)
                val res = finalAgent.execute(stepCtx, blackboard)
                blackboard.putAgentResult(res)
                publishMessage(
                    blackboard,
                    from = role,
                    to = AgentRole.ORCHESTRATOR,
                    type = res.messageType,
                    artifactKey = res.artifactKey,
                    summary = res.summary,
                    payload = res.payload
                )
                finalStep?.let {
                    stepDao.update(
                        it.copy(
                            status = if (res.success) AgentStepStatus.COMPLETED.key else AgentStepStatus.FAILED.key,
                            outputText = res.payload,
                            validationNote = res.summary,
                            completedAt = System.currentTimeMillis()
                        )
                    )
                }
                log(taskId, if (role == AgentRole.LEARNING) "LEARNING" else "CHECK", res.summary)
            }
        }

        val finalVerification = blackboard.lastVerification ?: SelfVerifier.verify(
            goal = task.goal,
            assignedAgents = routing.assignedAgents,
            blackboard = blackboard,
            attemptNumber = (verificationAttempt + 1)
        )
        if (blackboard.lastVerification == null) {
            verificationDao.insert(SelfVerifier.toEntity(taskId, finalVerification))
        }

        val finalReport = buildFinalReport(task, routing, blackboard, finalVerification, lastStopReason)
        val finalStatus = when {
            lastStopReason == StopReason.LOOP_GUARD -> AgentTaskStatus.FAILED
            finalVerification.passed -> AgentTaskStatus.COMPLETED
            blackboard.securityDecision?.verdict == SecurityVerdict.BLOCK -> AgentTaskStatus.COMPLETED
            else -> AgentTaskStatus.COMPLETED // Reports transparently what succeeded and what remains
        }

        val latest = taskDao.getById(taskId) ?: task
        taskDao.update(
            latest.copy(
                status = finalStatus.key,
                progressPercent = if (finalStatus == AgentTaskStatus.COMPLETED) 100 else latest.progressPercent,
                finalReport = finalReport,
                errorSummary = if (lastStopReason != StopReason.NONE) lastStopReason.titleRu else "",
                retryCount = blackboard.retryCounts.values.sum(),
                awaitingStepId = null,
                completedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )
        onNotify(
            taskId,
            if (finalVerification.passed) "Задача выполнена (самоконтроль ✓)" else "Отчёт My AI готов",
            latest.title
        )
        return finalStatus
    }

    private suspend fun finishStopped(
        task: AgentTaskEntity,
        blackboard: AgentBlackboard,
        routing: RoutingDecision,
        reason: StopReason,
        status: AgentTaskStatus
    ): AgentTaskStatus {
        val check = SelfVerifier.verify(task.goal, routing.assignedAgents, blackboard, 1)
        val report = buildFinalReport(task, routing, blackboard, check, reason)
        taskDao.update(
            task.copy(
                status = status.key,
                finalReport = report,
                errorSummary = reason.titleRu,
                completedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )
        log(task.taskIdOrId(), "USER", reason.titleRu)
        return status
    }

    private fun AgentTaskEntity.taskIdOrId(): Long = id

    private suspend fun publishMessage(
        blackboard: AgentBlackboard,
        from: AgentRole,
        to: AgentRole,
        type: String,
        artifactKey: String,
        summary: String,
        payload: String
    ) {
        val entity = AgentMessageEntity(
            taskId = blackboard.taskId,
            fromAgent = from.key,
            toAgent = to.key,
            messageType = type,
            artifactKey = artifactKey,
            summary = summary,
            payload = payload
        )
        val id = messageDao.insert(entity)
        blackboard.recordMessage(entity.copy(id = id))
    }

    private fun buildFinalReport(
        task: AgentTaskEntity,
        routing: RoutingDecision,
        blackboard: AgentBlackboard,
        check: SelfCheckReport,
        stopReason: StopReason
    ): String = buildString {
        if (stopReason != StopReason.NONE) {
            append("⚠️ Остановка: ${stopReason.titleRu}\n")
        } else if (check.passed) {
            append("✅ Задача выполнена и прошла самопроверку\n")
        } else {
            append("ℹ️ Задача завершена частично (с честным отчётом)\n")
        }

        append("Маршрут: ${routing.category.titleRu} · ${routing.complexity.titleRu} · ")
        append("Агенты: ${routing.assignedAgents.joinToString(" → ") { it.shortLabel }}\n")
        append("Самоконтроль: цель ${check.goalMatchScore}%, полнота ${check.completenessScore}%\n\n")

        if (check.doneItems.isNotEmpty()) {
            append("Что действительно сделано:\n")
            check.doneItems.forEach { append("✓ $it\n") }
        }
        if (check.remainingItems.isNotEmpty()) {
            append("\nЧто осталось / ограничения:\n")
            check.remainingItems.forEach { append("• $it\n") }
        }
        if (check.contradictions.isNotEmpty()) {
            append("\nЗамечания и противоречия:\n")
            check.contradictions.forEach { append("⚠ $it\n") }
        }
        blackboard.getAgentResult(AgentRole.PROJECT_MANAGER)?.takeIf { it.success }?.let { pm ->
            append("\n").append(pm.payload).append("\n")
        }

        append(
            "\nРесурсы: время ${blackboard.totalDurationMs} мс · " +
                "токены ~${blackboard.totalTokens} · " +
                "стоимость ~$${String.format(Locale.US, "%.5f", blackboard.totalCostUsd)} · " +
                "резервных переключений: ${blackboard.fallbackCount} · " +
                "сообщений между агентами: ${blackboard.allMessages().size}"
        )
    }.trim()

    private fun extractSource(planSummary: String): String {
        val m = Regex("\\[([^\\]]+)]").find(planSummary)
        return m?.groupValues?.getOrNull(1) ?: "agent"
    }

    private fun agentDescription(role: AgentRole): String = when (role) {
        AgentRole.MEMORY -> "Читает одобренные факты, напоминания и прошлый опыт."
        AgentRole.PLANNING -> "Строит пошаговый план с учётом памяти и навыков."
        AgentRole.RESEARCH -> "Ищет информацию или честно анализирует локальный контекст."
        AgentRole.CODING -> "Выполняет расчёты и формирует проверенный код/решение."
        AgentRole.CREATIVE -> "Предлагает идеи, тексты, сценарии и визуальные решения."
        AgentRole.PROJECT_MANAGER -> "Сводит работу команды: что готово, что осталось, следующие шаги."
        AgentRole.SECURITY -> "Проверяет действия на безопасность и необходимость подтверждения."
        AgentRole.ANDROID -> "Выполняет разрешённые действия на устройстве после одобрения."
        AgentRole.LEARNING -> "Сохраняет уроки опыта и ищет повторяющиеся задачи."
        AgentRole.ORCHESTRATOR -> "Координирует всех агентов и проверяет результат."
    }

    private fun primaryToolFor(role: AgentRole): AgentTool = when (role) {
        AgentRole.MEMORY -> AgentTool.MEMORY_READ
        AgentRole.PLANNING -> AgentTool.AI_REASONING
        AgentRole.RESEARCH -> AgentTool.WEB_SEARCH
        AgentRole.CODING -> AgentTool.MATH_CALCULATE
        AgentRole.CREATIVE -> AgentTool.AI_REASONING
        AgentRole.PROJECT_MANAGER -> AgentTool.AI_REASONING
        AgentRole.SECURITY -> AgentTool.SECURITY_CHANGE
        AgentRole.ANDROID -> AgentTool.OPEN_SETTING
        AgentRole.LEARNING -> AgentTool.MEMORY_SAVE
        AgentRole.ORCHESTRATOR -> AgentTool.AI_REASONING
    }

    private suspend fun log(taskId: Long, level: String, message: String) {
        logDao.insert(AgentLogEntity(taskId = taskId, level = level, message = message))
    }

    companion object {
        const val ORCHESTRATOR_TAG = "ORCH:"
    }
}
