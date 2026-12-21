package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentMessageDao {
    @Query("SELECT * FROM agent_messages WHERE taskId = :taskId ORDER BY createdAt ASC, id ASC")
    fun observeForTask(taskId: Long): Flow<List<AgentMessageEntity>>

    @Query("SELECT * FROM agent_messages WHERE taskId = :taskId ORDER BY createdAt ASC, id ASC")
    suspend fun getForTaskOnce(taskId: Long): List<AgentMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: AgentMessageEntity): Long

    @Query("DELETE FROM agent_messages WHERE taskId = :taskId")
    suspend fun deleteForTask(taskId: Long)
}

@Dao
interface VerificationReportDao {
    @Query("SELECT * FROM verification_reports WHERE taskId = :taskId ORDER BY attemptNumber DESC, id DESC")
    fun observeForTask(taskId: Long): Flow<List<VerificationReportEntity>>

    @Query("SELECT * FROM verification_reports WHERE taskId = :taskId ORDER BY attemptNumber DESC, id DESC LIMIT 1")
    fun observeLatestForTask(taskId: Long): Flow<VerificationReportEntity?>

    @Query("SELECT * FROM verification_reports WHERE taskId = :taskId ORDER BY attemptNumber DESC, id DESC")
    suspend fun getForTaskOnce(taskId: Long): List<VerificationReportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(report: VerificationReportEntity): Long
}

@Dao
interface ResourceUsageDao {
    @Query("SELECT * FROM resource_usage_records WHERE createdAt >= :sinceMillis ORDER BY createdAt DESC")
    fun observeSince(sinceMillis: Long): Flow<List<ResourceUsageEntity>>

    @Query("SELECT * FROM resource_usage_records WHERE createdAt >= :sinceMillis ORDER BY createdAt DESC")
    suspend fun getSinceOnce(sinceMillis: Long): List<ResourceUsageEntity>

    @Query("SELECT * FROM resource_usage_records WHERE taskId = :taskId ORDER BY createdAt ASC")
    suspend fun getForTaskOnce(taskId: Long): List<ResourceUsageEntity>

    @Query("SELECT COALESCE(SUM(estimatedCostUsd), 0.0) FROM resource_usage_records WHERE createdAt >= :sinceMillis")
    suspend fun sumCostSince(sinceMillis: Long): Double

    @Query("SELECT COALESCE(SUM(estimatedInputTokens + estimatedOutputTokens), 0) FROM resource_usage_records WHERE createdAt >= :sinceMillis")
    suspend fun sumTokensSince(sinceMillis: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: ResourceUsageEntity): Long

    @Query("DELETE FROM resource_usage_records")
    suspend fun deleteAll()
}
