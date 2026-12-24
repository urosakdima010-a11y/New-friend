package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId")]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String, // "user" | "assistant" | "system"
    val content: String,
    val attachmentsJson: String = "[]",
    val sourcesJson: String = "[]",
    val pendingActionJson: String? = null,
    val isError: Boolean = false,
    val providerLabel: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_facts")
data class MemoryFactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // "preferences" | "work" | "personal" | "projects" | "other"
    val content: String,
    val isApproved: Boolean = true,
    val isEnabled: Boolean = true,
    val sourceMessageId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Кто может читать запись: см. [MemoryScope]. Добавлено в версии базы 4. */
    val scope: String = MemoryScope.ALL.key
)

/**
 * Разграничение доступа к памяти.
 * ALL — чат и агенты, CHAT — только обычный чат, PRIVATE — хранится, но никогда не уходит в модели.
 */
enum class MemoryScope(val key: String, val titleRu: String, val descriptionRu: String) {
    ALL("all", "Чат и агенты", "Используется в чате и всеми агентами"),
    CHAT("chat", "Только чат", "Агенты не видят эту запись"),
    PRIVATE("private", "Только для меня", "Хранится на телефоне, не отправляется ни одной модели");

    companion object {
        fun fromKey(key: String?): MemoryScope = entries.firstOrNull { it.key == key } ?: ALL

        /** Что получает обычный чат. */
        val FOR_CHAT: List<String> = listOf(ALL.key, CHAT.key)

        /** Что получают агенты и оркестратор. */
        val FOR_AGENTS: List<String> = listOf(ALL.key)
    }
}

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    val triggerAtMillis: Long,
    val repeatDaily: Boolean = false,
    val isDone: Boolean = false,
    val isAlarmScheduled: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
