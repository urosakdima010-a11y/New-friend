package com.example

import android.app.Application
import com.example.agent.AgentWorkScheduler
import com.example.agent.MemoryManager
import com.example.agent.SkillsManager
import com.example.agent.TaskExecutor
import com.example.agent.TaskPlanner
import com.example.data.local.MyAiDatabase
import com.example.data.repository.AssistantRepository
import com.example.data.settings.SettingsRepository
import com.example.orchestrator.AIOrchestrator
import com.example.orchestrator.ResourceManager
import com.example.reminders.ReminderReceiver
import com.example.reminders.ReminderScheduler

class MyAiApp : Application() {
    lateinit var database: MyAiDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var assistantRepository: AssistantRepository
        private set
    lateinit var reminderScheduler: ReminderScheduler
        private set
    lateinit var memoryManager: MemoryManager
        private set
    lateinit var skillsManager: SkillsManager
        private set
    lateinit var taskPlanner: TaskPlanner
        private set
    lateinit var taskExecutor: TaskExecutor
        private set
    lateinit var agentWorkScheduler: AgentWorkScheduler
        private set
    lateinit var resourceManager: ResourceManager
        private set
    lateinit var aiOrchestrator: AIOrchestrator
        private set
    lateinit var devStudioRepository: com.example.studio.DevStudioRepository
        private set
    lateinit var automationScheduler: com.example.automation.AutomationScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        // Firebase App Check is intentionally initialized in MainActivity.onCreate()
        // so the launch Intent extra (FIREBASE_APPCHECK_DEBUG_TOKEN) is available.
        database = MyAiDatabase.getInstance(this)
        devStudioRepository = com.example.studio.DevStudioRepository(database.devStudioDao())
        automationScheduler = com.example.automation.AutomationScheduler(this)
        settingsRepository = SettingsRepository(this)
        assistantRepository = AssistantRepository(
            conversationDao = database.conversationDao(),
            messageDao = database.messageDao(),
            memoryDao = database.memoryDao(),
            reminderDao = database.reminderDao()
        )
        reminderScheduler = ReminderScheduler(this)
        reminderScheduler.ensureNotificationChannel()

        memoryManager = MemoryManager(
            memoryDao = database.memoryDao(),
            experienceDao = database.learningExperienceDao(),
            taskDao = database.agentTaskDao()
        )
        skillsManager = SkillsManager(database.skillDao())
        taskPlanner = TaskPlanner(this, settingsRepository)
        agentWorkScheduler = AgentWorkScheduler(this)
        taskExecutor = TaskExecutor(
            context = this,
            taskDao = database.agentTaskDao(),
            stepDao = database.agentStepDao(),
            logDao = database.agentLogDao(),
            reminderDao = database.reminderDao(),
            settingsRepository = settingsRepository,
            planner = taskPlanner,
            memoryManager = memoryManager,
            skillsManager = skillsManager,
            reminderScheduler = reminderScheduler,
            onNotify = { taskId, title, message ->
                ReminderReceiver.showNotification(this, (70_000 + taskId).toInt(), title, message)
            }
        )
        resourceManager = ResourceManager(database.resourceUsageDao())
        aiOrchestrator = AIOrchestrator(
            context = this,
            taskDao = database.agentTaskDao(),
            stepDao = database.agentStepDao(),
            logDao = database.agentLogDao(),
            messageDao = database.agentMessageDao(),
            verificationDao = database.verificationReportDao(),
            reminderDao = database.reminderDao(),
            settingsRepository = settingsRepository,
            memoryManager = memoryManager,
            skillsManager = skillsManager,
            taskPlanner = taskPlanner,
            reminderScheduler = reminderScheduler,
            resourceManager = resourceManager,
            onNotify = { taskId, title, message ->
                ReminderReceiver.showNotification(this, (80_000 + taskId).toInt(), title, message)
            }
        )
    }
}
