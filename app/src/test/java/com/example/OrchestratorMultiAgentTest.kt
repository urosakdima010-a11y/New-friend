package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.agent.AgentTaskStatus
import com.example.agent.AgentTool
import com.example.agent.AutonomyLevel
import com.example.agent.MemoryManager
import com.example.agent.SkillsManager
import com.example.agent.TaskPlanner
import com.example.data.local.MyAiDatabase
import com.example.data.settings.AiProviderType
import com.example.data.settings.SettingsRepository
import com.example.orchestrator.AIOrchestrator
import com.example.orchestrator.AgentArtifactResult
import com.example.orchestrator.AgentBlackboard
import com.example.orchestrator.AgentRole
import com.example.orchestrator.TaskCategory
import com.example.orchestrator.AgentRunContext
import com.example.orchestrator.OrchestratorLlmRunner
import com.example.orchestrator.ResourceManager
import com.example.orchestrator.SpecializedAgent
import com.example.orchestrator.TaskComplexity
import com.example.reminders.ReminderScheduler
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OrchestratorMultiAgentTest {

    private lateinit var context: Context
    private lateinit var db: MyAiDatabase
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var memoryManager: MemoryManager
    private lateinit var skillsManager: SkillsManager
    private lateinit var planner: TaskPlanner
    private lateinit var scheduler: ReminderScheduler
    private lateinit var resourceManager: ResourceManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, MyAiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsRepo = SettingsRepository(context)
        memoryManager = MemoryManager(db.memoryDao(), db.learningExperienceDao(), db.agentTaskDao())
        skillsManager = SkillsManager(db.skillDao())
        planner = TaskPlanner(context, settingsRepo)
        scheduler = ReminderScheduler(context)
        resourceManager = ResourceManager(db.resourceUsageDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun buildOrchestrator(
        llmRunner: OrchestratorLlmRunner,
        toolOverride: (suspend (AgentTool, String) -> Result<String>)? = null,
        agentOverrides: Map<AgentRole, SpecializedAgent> = emptyMap(),
        isOnline: Boolean = true
    ): AIOrchestrator = AIOrchestrator(
        context = context,
        taskDao = db.agentTaskDao(),
        stepDao = db.agentStepDao(),
        logDao = db.agentLogDao(),
        messageDao = db.agentMessageDao(),
        verificationDao = db.verificationReportDao(),
        reminderDao = db.reminderDao(),
        settingsRepository = settingsRepo,
        memoryManager = memoryManager,
        skillsManager = skillsManager,
        taskPlanner = planner,
        reminderScheduler = scheduler,
        resourceManager = resourceManager,
        llmRunnerOverride = llmRunner,
        toolOverride = toolOverride,
        agentOverrides = agentOverrides,
        onlineOverride = { isOnline }
    )

    @Test
    fun fullMultiAgentPipeline_allSevenAgentsActuallyExchangeArtifacts() = runTest {
        settingsRepo.updateOfflineForced(false)
        settingsRepo.updateProviderType(AiProviderType.FIREBASE_GEMINI)
        memoryManager.saveApprovedFact("Предпочитаю утренние блоки глубокой работы с 9:00", "preferences")

        val receivedPrompts = mutableListOf<String>()
        val orchestrator = buildOrchestrator(
            llmRunner = { _, model, _, prompt ->
                receivedPrompts.add(prompt)
                Result.success(
                    "Аналитическая сводка ($model): учтены предпочтения пользователя (глубокая работа с 9:00), " +
                        "план структурирован, расчёт бюджета проверен и напоминание подготовлено."
                )
            },
            toolOverride = { tool, input ->
                when (tool) {
                    AgentTool.CREATE_REMINDER -> Result.success("Напоминание создано (ID #42): «$input» на завтра 09:00.")
                    AgentTool.MATH_CALCULATE -> Result.success("$input = 480")
                    else -> Result.success("OK: $input")
                }
            }
        )

        val goal = "Найди идеи планирования дня, учти мою память, составь план, посчитай бюджет (24 * 15) + 120 и напомни через 30 минут"
        val taskId = orchestrator.createOrchestratedTask(goal, source = "chat", autonomyLevel = AutonomyLevel.AUTONOMOUS)
        val status = orchestrator.orchestrate(taskId)

        assertEquals(AgentTaskStatus.COMPLETED, status)

        val messages = db.agentMessageDao().getForTaskOnce(taskId)
        val senderRoles = messages.map { it.fromAgent }.toSet()
        // ALL 7 specialized agents + Orchestrator actually exchanged persisted messages!
        AgentRole.entries.forEach { role ->
            assertTrue("Expected real message from ${role.key}, got: $senderRoles", role.key in senderRoles)
        }

        // Verify genuine handoff chain (downstream received upstream artifacts!)
        assertTrue(messages.any { it.fromAgent == "memory" && it.toAgent == "planning" })
        assertTrue(messages.any { it.fromAgent == "planning" && it.toAgent == "research" })
        assertTrue(messages.any { it.fromAgent == "research" && it.toAgent == "coding" })
        assertTrue(messages.any { it.fromAgent == "security" && it.toAgent == "android" })
        assertTrue(messages.any { it.fromAgent == "learning" && it.toAgent == "orchestrator" })
        assertTrue(
            "Research prompt must carry Planning/Memory context",
            receivedPrompts.any { it.contains("глубокой работы") && it.contains("Planning Agent") }
        )

        val reports = db.verificationReportDao().getForTaskOnce(taskId)
        assertTrue("Expected verification report", reports.isNotEmpty())
        assertTrue("Expected verification to pass", reports.first().passed)

        val usage = db.resourceUsageDao().getForTaskOnce(taskId)
        assertTrue("Expected real resource accounting records", usage.size >= 5)

        val savedTask = db.agentTaskDao().getById(taskId)!!
        assertTrue(savedTask.finalReport.contains("Что действительно сделано:"))
        assertTrue(savedTask.finalReport.contains("Самоконтроль:"))
    }

    @Test
    fun selfVerification_detectsBrokenCodeAndTriggersTargetedRetry() = runTest {
        settingsRepo.updateOfflineForced(false)
        settingsRepo.updateResourceControls(maxTaskRetries = 2, enableSelfVerification = true)

        var codingAttempts = 0
        val fakeCodingAgent = object : SpecializedAgent {
            override val role: AgentRole = AgentRole.CODING
            override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
                codingAttempts++
                return if (codingAttempts == 1) {
                    // Intentionally broken output: unclosed code fence + TODO stub
                    AgentArtifactResult(
                        agent = role,
                        success = true,
                        artifactKey = "code_result",
                        summary = "Черновик кода",
                        payload = "```kotlin\nfun isValidEmail(s: String): Boolean { // TODO: реализовать",
                        targetAgents = listOf(AgentRole.ORCHESTRATOR)
                    )
                } else {
                    // Fixed output on targeted retry after reading retryHint
                    assertNotNull("Expected retry hint from SelfVerifier", ctx.retryHint)
                    AgentArtifactResult(
                        agent = role,
                        success = true,
                        artifactKey = "code_result",
                        summary = "Рабочая функция email готова",
                        payload = "```kotlin\nfun isValidEmail(email: String): Boolean = Regex(\"^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$\").matches(email.trim())\n```",
                        targetAgents = listOf(AgentRole.ORCHESTRATOR)
                    )
                }
            }
        }

        val orchestrator = buildOrchestrator(
            llmRunner = { _, _, _, _ -> Result.success("Исследование требований валидации email завершено без замечаний.") },
            agentOverrides = mapOf(AgentRole.CODING to fakeCodingAgent)
        )

        val taskId = orchestrator.createOrchestratedTask("Напиши функцию на Kotlin для проверки email", source = "agent")
        val status = orchestrator.orchestrate(taskId)

        assertEquals(AgentTaskStatus.COMPLETED, status)
        assertEquals("CodingAgent must be retried exactly once", 2, codingAttempts)

        val reports = db.verificationReportDao().getForTaskOnce(taskId).sortedBy { it.attemptNumber }
        assertTrue("Expected at least 2 verification reports", reports.size >= 2)
        assertFalse("First verification must catch broken code", reports.first().passed)
        assertTrue("Second verification must pass after retry", reports.last().passed)

        val msgs = db.agentMessageDao().getForTaskOnce(taskId)
        assertTrue("Expected RETRY_DIRECTIVE message", msgs.any { it.messageType == "RETRY_DIRECTIVE" && it.toAgent == "coding" })
    }

    @Test
    fun securityAgent_gatesSensitiveAction_andRecoversAfterRestart() = runTest {
        settingsRepo.updateOfflineForced(true)
        var wifiOpened = 0

        val orchestratorBeforeRestart = buildOrchestrator(
            llmRunner = { _, _, _, _ -> Result.success("Офлайн-план для открытия Wi-Fi сформирован.") },
            toolOverride = { tool, _ ->
                if (tool == AgentTool.OPEN_SETTING) wifiOpened++
                Result.success("Экран настроек Wi-Fi открыт по подтверждению.")
            }
        )

        val taskId = orchestratorBeforeRestart.createOrchestratedTask("Открой настройки Wi-Fi", source = "voice")
        val paused = orchestratorBeforeRestart.orchestrate(taskId)

        assertEquals(AgentTaskStatus.AWAITING_CONFIRMATION, paused)
        assertEquals("Android action must NOT run before approval", 0, wifiOpened)

        val pausedTask = db.agentTaskDao().getById(taskId)!!
        val awaitingStepId = pausedTask.awaitingStepId!!

        // Simulate user approving step & complete app restart (brand-new orchestrator instance!)
        db.agentStepDao().setApproved(awaitingStepId, true)
        db.agentTaskDao().updateStatus(taskId, AgentTaskStatus.RUNNING.key)

        val orchestratorAfterRestart = buildOrchestrator(
            llmRunner = { _, _, _, _ -> Result.success("Продолжение после перезапуска.") },
            toolOverride = { tool, _ ->
                if (tool == AgentTool.OPEN_SETTING) wifiOpened++
                Result.success("Экран настроек Wi-Fi открыт по подтверждению.")
            }
        )
        val completed = orchestratorAfterRestart.orchestrate(taskId)
        assertEquals(AgentTaskStatus.COMPLETED, completed)
        assertEquals(1, wifiOpened)

        val logs = db.agentLogDao().getForTaskOnce(taskId)
        assertTrue(logs.any { it.message.contains("Восстановлено из памяти задачи") })
    }

    @Test
    fun resourceManager_fallbackChain_economyMode_andBudgetLimit() = runTest {
        settingsRepo.updateOfflineForced(false)
        settingsRepo.updateProviderType(AiProviderType.FIREBASE_GEMINI)
        settingsRepo.updateResourceControls(economyMode = true, dailyBudgetUsd = 0.05f)

        val settings = settingsRepo.getSnapshot()
        val snap = resourceManager.getTodaySnapshot(settings)
        val (provider, model, fallbacks) = resourceManager.selectProviderAndFallbacks(
            settings = settings,
            complexity = TaskComplexity.COMPLEX,
            isOnline = true,
            snapshot = snap
        )
        assertEquals(AiProviderType.FIREBASE_GEMINI, provider)
        assertEquals(ResourceManager.ECONOMY_GEMINI_MODEL, model)
        assertTrue(fallbacks.any { it.first == AiProviderType.OFFLINE_LOCAL })

        // Verify fallback execution when primary throws error
        val outcome = resourceManager.executeWithFallback(
            taskId = null,
            agentRole = AgentRole.RESEARCH,
            primaryProvider = AiProviderType.FIREBASE_GEMINI,
            primaryModel = ResourceManager.PRIMARY_GEMINI_MODEL,
            fallbackChain = listOf(
                AiProviderType.FIREBASE_GEMINI to ResourceManager.ECONOMY_GEMINI_MODEL,
                AiProviderType.OFFLINE_LOCAL to ResourceManager.LOCAL_MODEL_NAME
            ),
            economyMode = false,
            systemPrompt = "sys",
            userPrompt = "user",
            runner = { _, m, _, _ ->
                if (m == ResourceManager.PRIMARY_GEMINI_MODEL) Result.failure(IllegalStateException("503 overloaded"))
                else Result.success("Резервный ответ от $m")
            }
        )
        assertTrue(outcome.success)
        assertTrue(outcome.fallbackUsed)
        assertEquals(ResourceManager.ECONOMY_GEMINI_MODEL, outcome.modelName)

        // Verify hard daily budget cap forces offline local model
        db.resourceUsageDao().insert(
            com.example.data.local.ResourceUsageEntity(
                agentRole = AgentRole.CODING.key,
                providerName = AiProviderType.FIREBASE_GEMINI.key,
                modelName = ResourceManager.PRIMARY_GEMINI_MODEL,
                estimatedCostUsd = 0.10 // exceeds $0.05 limit!
            )
        )
        val exceededSnap = resourceManager.getTodaySnapshot(settings)
        assertTrue(exceededSnap.budgetExceeded)
        val (capProvider, capModel, _) = resourceManager.selectProviderAndFallbacks(
            settings = settings,
            complexity = TaskComplexity.COMPLEX,
            isOnline = true,
            snapshot = exceededSnap
        )
        assertEquals(AiProviderType.OFFLINE_LOCAL, capProvider)
        assertEquals(ResourceManager.LOCAL_MODEL_NAME, capModel)
    }

    @Test
    fun reliabilityGuards_loopGuardStopsInfiniteRetries_andRespectsCancellation() = runTest {
        settingsRepo.updateOfflineForced(true)
        settingsRepo.updateResourceControls(maxOrchestrationSteps = 4, maxTaskRetries = 5, enableSelfVerification = true)

        val alwaysFailingCoding = object : SpecializedAgent {
            override val role: AgentRole = AgentRole.CODING
            override suspend fun execute(ctx: AgentRunContext, blackboard: AgentBlackboard): AgentArtifactResult {
                return AgentArtifactResult(
                    agent = role,
                    success = false,
                    artifactKey = "code_result",
                    summary = "Ошибка: постоянный сбой",
                    payload = "",
                    errorMessage = "постоянный сбой"
                )
            }
        }

        val orchestrator = buildOrchestrator(
            llmRunner = { _, _, _, _ -> Result.success("ok") },
            agentOverrides = mapOf(AgentRole.CODING to alwaysFailingCoding)
        )

        val loopTaskId = orchestrator.createOrchestratedTask("Напиши код сортировки", source = "agent")
        val loopStatus = orchestrator.orchestrate(loopTaskId)
        assertEquals(AgentTaskStatus.FAILED, loopStatus)
        val loopTask = db.agentTaskDao().getById(loopTaskId)!!
        assertTrue(loopTask.errorSummary.contains("бесконечного цикла"))

        // Verify live cancellation prevents execution immediately
        val cancelTaskId = orchestrator.createOrchestratedTask("Составь план на неделю", source = "chat")
        db.agentTaskDao().updateStatus(cancelTaskId, AgentTaskStatus.CANCELLED.key)
        val cancelStatus = orchestrator.orchestrate(cancelTaskId)
        assertEquals(AgentTaskStatus.CANCELLED, cancelStatus)
    }

    @Test
    fun routing_assignsCreativeAndProjectManagerFromTz() = runTest {
        settingsRepo.updateOfflineForced(true)
        val orchestrator = buildOrchestrator(llmRunner = { _, _, _, _ -> Result.success("ok") })

        val creative = orchestrator.classifyAndRoute("Придумай 5 идей названия для канала")
        assertTrue(AgentRole.CREATIVE in creative.assignedAgents)
        assertEquals(TaskCategory.CREATIVE, creative.category)

        val big = orchestrator.classifyAndRoute(
            "Найди тренды, составь план, придумай сценарий и посчитай бюджет 120 * 3"
        )
        assertTrue(AgentRole.PROJECT_MANAGER in big.assignedAgents)
        // Project Manager идёт перед Learning, после основной команды
        assertEquals(AgentRole.LEARNING, big.assignedAgents.last())
        assertEquals(AgentRole.PROJECT_MANAGER, big.assignedAgents[big.assignedAgents.size - 2])

        val simple = orchestrator.classifyAndRoute("Привет")
        assertTrue(AgentRole.PROJECT_MANAGER !in simple.assignedAgents)
        assertTrue(AgentRole.CREATIVE !in simple.assignedAgents)
    }
}
