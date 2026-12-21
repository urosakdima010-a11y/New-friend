package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "agent_messages",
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
data class AgentMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val fromAgent: String, // AgentRole.key
    val toAgent: String,   // AgentRole.key
    val messageType: String, // PLAN | ARTIFACT | MEMORY_CONTEXT | SECURITY_REVIEW | ACTION_RESULT | VERIFICATION | RETRY_DIRECTIVE | LEARNING_INSIGHT | BUDGET_ALERT
    val artifactKey: String = "",
    val summary: String,
    val payload: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "verification_reports",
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
data class VerificationReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val attemptNumber: Int,
    val goalMatchScore: Int,
    val completenessScore: Int,
    val passed: Boolean,
    val doneItemsJson: String,
    val remainingItemsJson: String,
    val contradictionsJson: String,
    val retryAgentsJson: String,
    val summary: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "resource_usage_records",
    indices = [Index("taskId"), Index("createdAt")]
)
data class ResourceUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long? = null,
    val agentRole: String,
    val providerName: String,
    val modelName: String,
    val fallbackUsed: Boolean = false,
    val economyMode: Boolean = false,
    val estimatedInputTokens: Int = 0,
    val estimatedOutputTokens: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val durationMs: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)
