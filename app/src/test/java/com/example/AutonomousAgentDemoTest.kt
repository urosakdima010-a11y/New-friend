package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.agent.AgentStepStatus
import com.example.agent.AgentTaskStatus
import com.example.agent.AgentTool
import com.example.agent.AgentTriggerParser
import com.example.agent.AutonomyLevel
import com.example.agent.MemoryManager
import com.example.agent.SkillsManager
import com.example.agent.StepExecutionResult
import com.example.agent.TaskExecutor
import com.example.agent.TaskPlanner
import com.example.data.local.MyAiDatabase
import com.example.data.settings.SettingsRepository
import com.example.reminders.ReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutonomousAgentDemoTest {

    private lateinit var context: Context
    private lateinit var db: MyAiDatabase
    private lateinit var settingsRepo: SettingsRepository
    private lateinit var memoryManager: MemoryManager
    private lateinit var skillsManager: SkillsManager
    private lateinit var planner: TaskPlanner
    private lateinit var scheduler: ReminderScheduler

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
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun triggerParser_extractsAutonomousGoal() {
        val goal = AgentTriggerParser.extractGoalOrNull("My AI, выполни эту задачу: собери план на день и посчитай 10 * 5")
        assertEquals("собери план на день и посчитай 10 * 5", goal)
    }

    @Test
    fun demo_multiStepPlan_errorRecovery_learningAndReuse() = runTest {
        settingsRepo.updateOfflineForced(true)
        skillsManager.ensureDefaultSkillsSeeded()

        var failFirstReasoningAttempt = true
        val executor = TaskExecutor(
            context = context,
            taskDao = db.agentTaskDao(),
            stepDao = db.agentStepDao(),
            logDao = db.agentLogDao(),
            reminderDao = db.reminderDao(),
            settingsRepository = settingsRepo,
            planner = planner,
            memoryManager = memoryManager,
            skillsManager = skillsManager,
            reminderScheduler = scheduler,
            toolOverride = { tool, _, input ->
                when (tool) {
                    AgentTool.READ_DEVICE_TIME -> StepExecutionResult(true, "Сегодня 21 декабря 2026, 10:00")
                    AgentTool.MEMORY_READ -> StepExecutionResult(true, "Предпочтение: краткие пункты")
                    AgentTool.LIST_REMINDERS -> StepExecutionResult(true, "Активных напоминаний нет.")
                    AgentTool.MATH_CALCULATE -> StepExecutionResult(true, "Результат вычисления: 480")
                    AgentTool.AI_REASONING, AgentTool.SKILL_RUN -> {
                        if (failFirstReasoningAttempt) {
                            failFirstReasoningAttempt = false
                            StepExecutionResult(false, "", "Временный сбой генерации", isTransient = true)
                        } else {
                            StepExecutionResult(true, "План готов: 1. Встреча. 2. Код. 3. Итоги. ($input)")
                        }
                    }
                    else -> StepExecutionResult(true, "Выполнено: $tool")
                }
            }
        )

        // 1. User gives a multi-step task
        val goal1 = "Составь план на день и посчитай (24 * 15) + 120"
        val task1Id = executor.createTask(goal1, AutonomyLevel.AUTONOMOUS)
        val status1 = executor.runTask(task1Id)

        // 2. Verify task planned, recovered from transient error, validated, and reached 100%
        assertEquals(AgentTaskStatus.COMPLETED, status1)
        val savedTask1 = db.agentTaskDao().getById(task1Id)
        assertNotNull(savedTask1)
        assertEquals(100, savedTask1?.progressPercent)
        assertTrue(savedTask1?.finalReport.orEmpty().contains("Задача выполнена"))

        val logs1 = db.agentLogDao().getForTaskOnce(task1Id)
        assertTrue("Expected RECOVERY log entry", logs1.any { it.level == "RECOVERY" })
        assertTrue("Expected LEARNING log entry", logs1.any { it.level == "LEARNING" })

        // 3. User records correction feedback & saves task as a reusable Skill
        memoryManager.recordUserCorrection(
            task = savedTask1!!,
            userFeedback = "Нужно добавлять блок с бюджетом",
            newInstruction = "Всегда включай отдельный итог бюджета дня"
        )
        val steps1 = db.agentStepDao().getForTaskOnce(task1Id)
        val createdSkillId = skillsManager.createSkillFromCompletedTask(savedTask1, steps1, "Утренний план с бюджетом")
        assertTrue(createdSkillId > 0L)

        // 4. Launch a second similar task — verify experience is actually retrieved and applied!
        val goal2 = "Составь план на день и посчитай бюджет 500 + 300"
        val task2Id = executor.createTask(goal2, AutonomyLevel.AUTONOMOUS)
        val status2 = executor.runTask(task2Id)
        assertEquals(AgentTaskStatus.COMPLETED, status2)

        val savedTask2 = db.agentTaskDao().getById(task2Id)
        assertTrue(
            "Second task should apply saved correction instruction",
            savedTask2?.appliedExperiencesJson.orEmpty().contains("итог бюджета дня")
        )
        val exps = memoryManager.experiencesFlow.first()
        assertTrue(exps.any { it.timesApplied >= 1 })

        // 5. Verify recurring task detection proposes automation!
        val suggestions = memoryManager.detectRecurringTasks()
        assertTrue("Should detect recurring planning task", suggestions.isNotEmpty())
    }

    @Test
    fun demo_sensitiveActionPausesForUserConfirmation_andResumeContinues() = runTest {
        settingsRepo.updateOfflineForced(true)
        var launchedSettingCount = 0

        val executor = TaskExecutor(
            context = context,
            taskDao = db.agentTaskDao(),
            stepDao = db.agentStepDao(),
            logDao = db.agentLogDao(),
            reminderDao = db.reminderDao(),
            settingsRepository = settingsRepo,
            planner = planner,
            memoryManager = memoryManager,
            skillsManager = skillsManager,
            reminderScheduler = scheduler,
            toolOverride = { tool, _, _ ->
                if (tool == AgentTool.OPEN_SETTING) launchedSettingCount++
                val text = when (tool) {
                    AgentTool.READ_DEVICE_TIME -> "Сегодня 21.12.2026, 10:15"
                    AgentTool.AI_REASONING -> "Итоговый отчёт: все шаги выполнены, настройки Wi-Fi открыты по подтверждению пользователя."
                    else -> "Выполнено: ${tool.titleRu}"
                }
                StepExecutionResult(true, text)
            }
        )

        val taskId = executor.createTask("Открой настройки Wi-Fi", AutonomyLevel.AUTONOMOUS)
        val pausedStatus = executor.runTask(taskId)
        assertEquals(AgentTaskStatus.AWAITING_CONFIRMATION, pausedStatus)
        assertEquals(0, launchedSettingCount)

        val pausedTask = db.agentTaskDao().getById(taskId)!!
        val awaitingStepId = pausedTask.awaitingStepId!!
        val stepBefore = db.agentStepDao().getById(awaitingStepId)!!
        assertEquals(AgentStepStatus.AWAITING_CONFIRMATION.key, stepBefore.status)

        // User approves the sensitive step; executor resumes from persisted checkpoint!
        executor.approveAwaitingStep(taskId, awaitingStepId)
        val finalStatus = executor.runTask(taskId)
        assertEquals(AgentTaskStatus.COMPLETED, finalStatus)
        assertEquals(1, launchedSettingCount)
    }

    @Test
    fun demo_controlledMode_requiresApprovalBeforeEachStep() = runTest {
        settingsRepo.updateOfflineForced(true)
        val executor = TaskExecutor(
            context = context,
            taskDao = db.agentTaskDao(),
            stepDao = db.agentStepDao(),
            logDao = db.agentLogDao(),
            reminderDao = db.reminderDao(),
            settingsRepository = settingsRepo,
            planner = planner,
            memoryManager = memoryManager,
            skillsManager = skillsManager,
            reminderScheduler = scheduler,
            toolOverride = { tool, _, _ -> StepExecutionResult(true, "OK: ${tool.titleRu}") }
        )

        val taskId = executor.createTask("Посчитай 12 + 8", AutonomyLevel.CONTROLLED)
        val firstStop = executor.runTask(taskId)
        assertEquals(AgentTaskStatus.AWAITING_CONFIRMATION, firstStop)
        val task = db.agentTaskDao().getById(taskId)!!
        assertNotNull(task.awaitingStepId)
        assertEquals(0, task.progressPercent)
    }
}
