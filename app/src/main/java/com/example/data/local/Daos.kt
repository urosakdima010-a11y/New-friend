package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ConversationEntity): Long

    @Query("UPDATE conversations SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: Long, title: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE conversations SET updatedAt = :updatedAt WHERE id = :id")
    suspend fun touch(id: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC, id ASC")
    fun observeForConversation(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC, id ASC")
    suspend fun getForConversationOnce(conversationId: Long): List<MessageEntity>

    @Query("SELECT * FROM messages ORDER BY conversationId ASC, createdAt ASC, id ASC")
    suspend fun getAllOnce(): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE conversationId = :conversationId")
    fun observeCount(conversationId: Long): Flow<Int>

    @Query("SELECT content FROM messages WHERE conversationId = :conversationId ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun getLastMessagePreview(conversationId: Long): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MessageEntity): Long

    @Update
    suspend fun update(entity: MessageEntity)

    @Query("UPDATE messages SET content = :content, isError = :isError, providerLabel = :providerLabel WHERE id = :id")
    suspend fun updateContent(id: Long, content: String, isError: Boolean, providerLabel: String)

    @Query("UPDATE messages SET pendingActionJson = :actionJson WHERE id = :id")
    suspend fun updatePendingAction(id: Long, actionJson: String?)

    @Query("UPDATE messages SET sourcesJson = :sourcesJson WHERE id = :id")
    suspend fun updateSources(id: Long, sourcesJson: String)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_facts WHERE isApproved = 1 ORDER BY createdAt DESC")
    fun observeApproved(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts WHERE isApproved = 0 ORDER BY createdAt DESC")
    fun observePending(): Flow<List<MemoryFactEntity>>

    @Query("SELECT * FROM memory_facts WHERE isApproved = 1 AND isEnabled = 1 ORDER BY createdAt DESC")
    suspend fun getActiveFactsOnce(): List<MemoryFactEntity>

    @Query("SELECT * FROM memory_facts WHERE isApproved = 1 AND isEnabled = 1 AND scope IN (:scopes) ORDER BY createdAt DESC")
    suspend fun getActiveFactsInScopes(scopes: List<String>): List<MemoryFactEntity>

    @Query("SELECT * FROM memory_facts ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<MemoryFactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: MemoryFactEntity): Long

    @Update
    suspend fun update(entity: MemoryFactEntity)

    @Delete
    suspend fun delete(entity: MemoryFactEntity)

    @Query("UPDATE memory_facts SET isApproved = 1, isEnabled = 1 WHERE id = :id")
    suspend fun approve(id: Long)

    @Query("UPDATE memory_facts SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM memory_facts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM memory_facts")
    suspend fun deleteAll()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY isDone ASC, triggerAtMillis ASC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isDone = 0 ORDER BY triggerAtMillis ASC")
    suspend fun getActiveOnce(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ReminderEntity): Long

    @Update
    suspend fun update(entity: ReminderEntity)

    @Query("UPDATE reminders SET isDone = :done WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean)

    @Query("UPDATE reminders SET isAlarmScheduled = :scheduled WHERE id = :id")
    suspend fun setAlarmScheduled(id: Long, scheduled: Boolean)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteById(id: Long)
}
