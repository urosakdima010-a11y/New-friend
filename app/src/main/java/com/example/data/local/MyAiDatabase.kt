package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        MemoryFactEntity::class,
        ReminderEntity::class,
        AgentTaskEntity::class,
        AgentStepEntity::class,
        AgentLogEntity::class,
        SkillEntity::class,
        LearningExperienceEntity::class,
        AgentMessageEntity::class,
        VerificationReportEntity::class,
        ResourceUsageEntity::class,
        DevProjectEntity::class,
        DevFileEntity::class,
        AutomationEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class MyAiDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun memoryDao(): MemoryDao
    abstract fun reminderDao(): ReminderDao
    abstract fun agentTaskDao(): AgentTaskDao
    abstract fun agentStepDao(): AgentStepDao
    abstract fun agentLogDao(): AgentLogDao
    abstract fun skillDao(): SkillDao
    abstract fun learningExperienceDao(): LearningExperienceDao
    abstract fun agentMessageDao(): AgentMessageDao
    abstract fun verificationReportDao(): VerificationReportDao
    abstract fun resourceUsageDao(): ResourceUsageDao
    abstract fun devStudioDao(): DevStudioDao
    abstract fun automationDao(): AutomationDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `agent_tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `goal` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `autonomyLevel` TEXT NOT NULL,
                        `progressPercent` INTEGER NOT NULL,
                        `planSummary` TEXT NOT NULL,
                        `finalReport` TEXT NOT NULL,
                        `errorSummary` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `matchedSkillId` INTEGER,
                        `appliedExperiencesJson` TEXT NOT NULL,
                        `isScheduled` INTEGER NOT NULL,
                        `scheduleIntervalHours` INTEGER NOT NULL,
                        `awaitingStepId` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `completedAt` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `agent_steps` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `toolName` TEXT NOT NULL,
                        `inputPayload` TEXT NOT NULL,
                        `expectedCheck` TEXT NOT NULL,
                        `isSensitive` INTEGER NOT NULL,
                        `userApproved` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `outputText` TEXT NOT NULL,
                        `validationNote` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `startedAt` INTEGER,
                        `completedAt` INTEGER,
                        FOREIGN KEY(`taskId`) REFERENCES `agent_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_agent_steps_taskId` ON `agent_steps` (`taskId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `agent_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `stepId` INTEGER,
                        `level` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        FOREIGN KEY(`taskId`) REFERENCES `agent_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_agent_logs_taskId` ON `agent_logs` (`taskId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `agent_skills` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `instruction` TEXT NOT NULL,
                        `requiredPermissions` TEXT NOT NULL,
                        `inputDescription` TEXT NOT NULL,
                        `outputDescription` TEXT NOT NULL,
                        `validationRule` TEXT NOT NULL,
                        `toolName` TEXT NOT NULL,
                        `usageCount` INTEGER NOT NULL,
                        `successCount` INTEGER NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isUserCreated` INTEGER NOT NULL,
                        `lastUsedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `learning_experiences` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskSignature` TEXT NOT NULL,
                        `taskGoal` TEXT NOT NULL,
                        `outcome` TEXT NOT NULL,
                        `whatWorked` TEXT NOT NULL,
                        `errorEncountered` TEXT NOT NULL,
                        `learnedInstruction` TEXT NOT NULL,
                        `userFeedback` TEXT NOT NULL,
                        `timesApplied` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `agent_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `fromAgent` TEXT NOT NULL,
                        `toAgent` TEXT NOT NULL,
                        `messageType` TEXT NOT NULL,
                        `artifactKey` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `payload` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`taskId`) REFERENCES `agent_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_agent_messages_taskId` ON `agent_messages` (`taskId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `verification_reports` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `attemptNumber` INTEGER NOT NULL,
                        `goalMatchScore` INTEGER NOT NULL,
                        `completenessScore` INTEGER NOT NULL,
                        `passed` INTEGER NOT NULL,
                        `doneItemsJson` TEXT NOT NULL,
                        `remainingItemsJson` TEXT NOT NULL,
                        `contradictionsJson` TEXT NOT NULL,
                        `retryAgentsJson` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`taskId`) REFERENCES `agent_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_verification_reports_taskId` ON `verification_reports` (`taskId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `resource_usage_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER,
                        `agentRole` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelName` TEXT NOT NULL,
                        `fallbackUsed` INTEGER NOT NULL,
                        `economyMode` INTEGER NOT NULL,
                        `estimatedInputTokens` INTEGER NOT NULL,
                        `estimatedOutputTokens` INTEGER NOT NULL,
                        `estimatedCostUsd` REAL NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_resource_usage_records_taskId` ON `resource_usage_records` (`taskId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_resource_usage_records_createdAt` ON `resource_usage_records` (`createdAt`)")
            }
        }

        /** Версия 4: разграничение доступа к памяти (колонка scope, по умолчанию «all»). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `memory_facts` ADD COLUMN `scope` TEXT NOT NULL DEFAULT 'all'")
            }
        }

        /** Этап 6: Developer Studio — проекты и их файлы. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dev_projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `description` TEXT NOT NULL, `template` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `dev_files` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`projectId` INTEGER NOT NULL, `path` TEXT NOT NULL, `content` TEXT NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_dev_files_projectId_path` ON `dev_files` (`projectId`, `path`)"
                )
            }
        }

        /** Этап 7: проект Developer Studio связывается с репозиторием GitHub. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `dev_projects` ADD COLUMN `githubRepo` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `dev_projects` ADD COLUMN `githubBranch` TEXT NOT NULL DEFAULT 'main'")
            }
        }

        /** Этап 8: сценарии автоматизации. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `automations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `triggerType` TEXT NOT NULL, `triggerParam` TEXT NOT NULL, " +
                        "`actionType` TEXT NOT NULL, `actionParam` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, " +
                        "`runsToday` INTEGER NOT NULL, `runsDay` TEXT NOT NULL, `lastRunAt` INTEGER, " +
                        "`lastResult` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
            }
        }

        @Volatile
        private var instance: MyAiDatabase? = null

        fun getInstance(context: Context): MyAiDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MyAiDatabase::class.java,
                    "my_ai_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
