package com.example.data.repository

import com.example.data.local.ConversationDao
import com.example.data.local.ConversationEntity
import com.example.data.local.MemoryDao
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MemoryScope
import com.example.data.local.MessageDao
import com.example.data.local.MessageEntity
import com.example.data.local.ReminderDao
import com.example.data.local.ReminderEntity
import com.example.data.model.ChatAttachment
import com.example.data.model.ChatJsonCodec
import com.example.data.model.PendingAction
import com.example.data.model.WebSearchSource
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

class AssistantRepository(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val memoryDao: MemoryDao,
    private val reminderDao: ReminderDao
) {
    // Conversations
    val conversations: Flow<List<ConversationEntity>> = conversationDao.observeAll()

    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>> =
        messageDao.observeForConversation(conversationId)

    suspend fun getConversation(id: Long): ConversationEntity? = conversationDao.getById(id)

    suspend fun getMessagesOnce(conversationId: Long): List<MessageEntity> =
        messageDao.getForConversationOnce(conversationId)

    suspend fun createConversation(title: String = "Новый диалог"): Long =
        conversationDao.insert(ConversationEntity(title = title))

    suspend fun renameConversation(id: Long, title: String) {
        conversationDao.rename(id, title.trim().ifBlank { "Диалог" })
    }

    suspend fun deleteConversation(id: Long) = conversationDao.deleteById(id)

    suspend fun clearAllConversations() = conversationDao.deleteAll()

    suspend fun insertMessage(
        conversationId: Long,
        role: String,
        content: String,
        attachments: List<ChatAttachment> = emptyList(),
        sources: List<WebSearchSource> = emptyList(),
        pendingAction: PendingAction? = null,
        isError: Boolean = false,
        providerLabel: String = ""
    ): Long {
        val now = System.currentTimeMillis()
        val id = messageDao.insert(
            MessageEntity(
                conversationId = conversationId,
                role = role,
                content = content,
                attachmentsJson = ChatJsonCodec.encodeAttachments(attachments),
                sourcesJson = ChatJsonCodec.encodeSources(sources),
                pendingActionJson = ChatJsonCodec.encodePendingAction(pendingAction),
                isError = isError,
                providerLabel = providerLabel,
                createdAt = now
            )
        )
        conversationDao.touch(conversationId, now)
        return id
    }

    suspend fun updateMessageContent(
        messageId: Long,
        content: String,
        isError: Boolean = false,
        providerLabel: String = ""
    ) {
        messageDao.updateContent(messageId, content, isError, providerLabel)
    }

    suspend fun updateMessagePendingAction(messageId: Long, action: PendingAction?) {
        messageDao.updatePendingAction(messageId, ChatJsonCodec.encodePendingAction(action))
    }

    suspend fun updateMessageSources(messageId: Long, sources: List<WebSearchSource>) {
        messageDao.updateSources(messageId, ChatJsonCodec.encodeSources(sources))
    }

    suspend fun deleteMessage(messageId: Long) = messageDao.deleteById(messageId)

    // Memory
    val approvedMemory: Flow<List<MemoryFactEntity>> = memoryDao.observeApproved()
    val pendingMemory: Flow<List<MemoryFactEntity>> = memoryDao.observePending()

    /** Факты для обычного чата: доступ «Чат и агенты» и «Только чат». */
    suspend fun getActiveMemoryFactsOnce(): List<MemoryFactEntity> =
        memoryDao.getActiveFactsInScopes(MemoryScope.FOR_CHAT)

    suspend fun addMemoryFact(
        content: String,
        category: String = "other",
        approved: Boolean = true,
        sourceMessageId: Long? = null,
        scope: MemoryScope = MemoryScope.ALL
    ): Long = memoryDao.insert(
        MemoryFactEntity(
            scope = scope.key,
            category = category,
            content = content.trim(),
            isApproved = approved,
            isEnabled = approved,
            sourceMessageId = sourceMessageId
        )
    )

    suspend fun approveMemoryFact(id: Long) = memoryDao.approve(id)

    suspend fun setMemoryEnabled(id: Long, enabled: Boolean) = memoryDao.setEnabled(id, enabled)

    suspend fun updateMemoryFact(fact: MemoryFactEntity) = memoryDao.update(fact)

    suspend fun deleteMemoryFact(id: Long) = memoryDao.deleteById(id)

    suspend fun clearAllMemory() = memoryDao.deleteAll()

    // Reminders
    val reminders: Flow<List<ReminderEntity>> = reminderDao.observeAll()

    suspend fun getActiveRemindersOnce(): List<ReminderEntity> = reminderDao.getActiveOnce()

    suspend fun getReminderById(id: Long): ReminderEntity? = reminderDao.getById(id)

    suspend fun insertReminder(reminder: ReminderEntity): Long = reminderDao.insert(reminder)

    suspend fun updateReminder(reminder: ReminderEntity) = reminderDao.update(reminder)

    suspend fun setReminderDone(id: Long, done: Boolean) = reminderDao.setDone(id, done)

    suspend fun setReminderScheduled(id: Long, scheduled: Boolean) =
        reminderDao.setAlarmScheduled(id, scheduled)

    suspend fun deleteReminder(id: Long) = reminderDao.deleteById(id)

    // Export all local conversations and approved memory to JSON
    suspend fun exportDataAsJson(): String {
        val root = JSONObject()
        root.put("exportedAt", System.currentTimeMillis())
        root.put("app", "My AI")

        val convsArr = JSONArray()
        val allConvs = conversationDao.getAllOnce()
        val allMessagesByConv = messageDao.getAllOnce().groupBy { it.conversationId }
        allConvs.forEach { conv ->
            val convObj = JSONObject().apply {
                put("id", conv.id)
                put("title", conv.title)
                put("createdAt", conv.createdAt)
                put("updatedAt", conv.updatedAt)
                val msgsArr = JSONArray()
                allMessagesByConv[conv.id].orEmpty().forEach { msg ->
                    msgsArr.put(
                        JSONObject().apply {
                            put("role", msg.role)
                            put("content", msg.content)
                            put("provider", msg.providerLabel)
                            put("createdAt", msg.createdAt)
                        }
                    )
                }
                put("messages", msgsArr)
            }
            convsArr.put(convObj)
        }
        root.put("conversations", convsArr)

        val memArr = JSONArray()
        memoryDao.getAllOnce().forEach { fact ->
            memArr.put(
                JSONObject().apply {
                    put("category", fact.category)
                    put("content", fact.content)
                    put("approved", fact.isApproved)
                    put("enabled", fact.isEnabled)
                    put("createdAt", fact.createdAt)
                }
            )
        }
        root.put("memory", memArr)
        return root.toString(2)
    }
}
