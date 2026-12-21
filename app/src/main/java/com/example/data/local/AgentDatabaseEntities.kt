package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "agent_tasks")
data class AgentTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val goal: String,
    val status: String, // AgentTaskStatus.key
    val autonomyLevel: String, // AutonomyLevel.key
    val progressPercent: Int = 0,
    val planSummary: String = "",
    val finalReport: String = "",
    val errorSummary: String = "",
    val retryCount: Int = 0,
    val matchedSkillId: Long? = null,
    val appliedExperiencesJson: String = "[]",
    val isScheduled: Boolean = false,
    val scheduleIntervalHours: Int = 24,
    val awaitingStepId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(
    tableName = "agent_steps",
    foreignKeys = [
        ForeignKey(
            entity = AgentTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class AgentStepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val orderIndex: Int,
    val title: String,
    val description: String,
    val toolName: String, // AgentTool.key
    val inputPayload: String,
    val expectedCheck: String,
    val isSensitive: Boolean = false,
    val userApproved: Boolean = false,
    val status: String = "pending", // AgentStepStatus.key
    val outputText: String = "",
    val validationNote: String = "",
    val retryCount: Int = 0,
    val errorMessage: String = "",
    val startedAt: Long? = null,
    val completedAt: Long? = null
)

@Entity(
    tableName = "agent_logs",
    foreignKeys = [
        ForeignKey(
            entity = AgentTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class AgentLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val stepId: Long? = null,
    val level: String, // INFO | PLAN | STEP | CHECK | RECOVERY | LEARNING | ERROR | USER
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "agent_skills")
data class SkillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val instruction: String,
    val requiredPermissions: String = "",
    val inputDescription: String = "",
    val outputDescription: String = "",
    val validationRule: String = "",
    val toolName: String = "ai_reasoning",
    val usageCount: Int = 0,
    val successCount: Int = 0,
    val isEnabled: Boolean = true,
    val isUserCreated: Boolean = false,
    val lastUsedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "learning_experiences")
data class LearningExperienceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskSignature: String,
    val taskGoal: String,
    val outcome: String, // SUCCESS | FAILURE | USER_CORRECTION
    val whatWorked: String = "",
    val errorEncountered: String = "",
    val learnedInstruction: String,
    val userFeedback: String = "",
    val timesApplied: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
