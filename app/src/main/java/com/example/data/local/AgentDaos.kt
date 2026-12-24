package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AgentTaskDao {
    @Query("SELECT * FROM agent_tasks ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<AgentTaskEntity>>

    @Query("SELECT * FROM agent_tasks WHERE status IN ('queued','planning','running','paused','awaiting_confirmation') ORDER BY updatedAt DESC")
    fun observeActive(): Flow<List<AgentTaskEntity>>

    @Query("SELECT * FROM agent_tasks WHERE status IN ('completed','failed','cancelled') ORDER BY completedAt DESC, updatedAt DESC")
    fun observeHistory(): Flow<List<AgentTaskEntity>>

    @Query("SELECT * FROM agent_tasks WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<AgentTaskEntity?>

    @Query("SELECT * FROM agent_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): AgentTaskEntity?

    @Query("SELECT * FROM agent_tasks WHERE status IN ('queued','running','planning') ORDER BY updatedAt ASC")
    suspend fun getRunnableTasks(): List<AgentTaskEntity>

    @Query("SELECT * FROM agent_tasks WHERE isScheduled = 1")
    suspend fun getScheduledTasks(): List<AgentTaskEntity>

    @Query("SELECT * FROM agent_tasks ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<AgentTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AgentTaskEntity): Long

    @Update
    suspend fun update(entity: AgentTaskEntity)

    @Query("UPDATE agent_tasks SET status = :status, updatedAt = :now WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE agent_tasks SET progressPercent = :percent, updatedAt = :now WHERE id = :id")
    suspend fun updateProgress(id: Long, percent: Int, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM agent_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface AgentStepDao {
    @Query("SELECT * FROM agent_steps WHERE taskId = :taskId ORDER BY orderIndex ASC")
    fun observeForTask(taskId: Long): Flow<List<AgentStepEntity>>

    @Query("SELECT * FROM agent_steps WHERE taskId = :taskId ORDER BY orderIndex ASC")
    suspend fun getForTaskOnce(taskId: Long): List<AgentStepEntity>

    @Query("SELECT * FROM agent_steps WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): AgentStepEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(steps: List<AgentStepEntity>): List<Long>

    @Update
    suspend fun update(step: AgentStepEntity)

    @Query("UPDATE agent_steps SET userApproved = :approved WHERE id = :stepId")
    suspend fun setApproved(stepId: Long, approved: Boolean)

    @Query("DELETE FROM agent_steps WHERE taskId = :taskId")
    suspend fun deleteForTask(taskId: Long)
}

@Dao
interface AgentLogDao {
    @Query("SELECT * FROM agent_logs WHERE taskId = :taskId ORDER BY timestamp ASC, id ASC")
    fun observeForTask(taskId: Long): Flow<List<AgentLogEntity>>

    @Query("SELECT * FROM agent_logs WHERE taskId = :taskId ORDER BY timestamp ASC, id ASC")
    suspend fun getForTaskOnce(taskId: Long): List<AgentLogEntity>

    /** Последние события всех задач — для блока «Последние действия» в Command Center. */
    @Query("SELECT * FROM agent_logs ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AgentLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AgentLogEntity): Long

    @Query("SELECT COUNT(*) FROM agent_logs WHERE level = 'ERROR' AND timestamp >= :since")
    suspend fun countErrorsSince(since: Long): Int
}

@Dao
interface SkillDao {
    @Query("SELECT * FROM agent_skills ORDER BY isEnabled DESC, usageCount DESC, updatedAt DESC")
    fun observeAll(): Flow<List<SkillEntity>>

    @Query("SELECT * FROM agent_skills WHERE isEnabled = 1 ORDER BY usageCount DESC")
    suspend fun getEnabledOnce(): List<SkillEntity>

    @Query("SELECT * FROM agent_skills WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SkillEntity?

    @Query("SELECT COUNT(*) FROM agent_skills")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(skill: SkillEntity): Long

    @Update
    suspend fun update(skill: SkillEntity)

    @Query("UPDATE agent_skills SET isEnabled = :enabled, updatedAt = :now WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE agent_skills SET usageCount = usageCount + 1, successCount = successCount + :succeeded, lastUsedAt = :now WHERE id = :id")
    suspend fun recordUsage(id: Long, succeeded: Int, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM agent_skills WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface LearningExperienceDao {
    @Query("SELECT * FROM learning_experiences ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<LearningExperienceEntity>>

    @Query("SELECT * FROM learning_experiences ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<LearningExperienceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LearningExperienceEntity): Long

    @Update
    suspend fun update(entity: LearningExperienceEntity)

    @Query("UPDATE learning_experiences SET timesApplied = timesApplied + 1 WHERE id = :id")
    suspend fun incrementApplied(id: Long)

    @Query("DELETE FROM learning_experiences WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM learning_experiences")
    suspend fun deleteAll()
}
