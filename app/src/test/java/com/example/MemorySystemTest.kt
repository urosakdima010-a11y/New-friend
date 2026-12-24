package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.agent.MemoryManager
import com.example.agent.MemorySearch
import com.example.data.local.ConversationEntity
import com.example.data.local.LearningExperienceEntity
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MemoryScope
import com.example.data.local.MyAiDatabase
import com.example.data.repository.AssistantRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemorySystemTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun search_matchesWordFormsAcrossMemoryKinds() {
        val facts = listOf(
            MemoryFactEntity(id = 1, category = "projects", content = "Проект New-friend собирается через GitHub Actions"),
            MemoryFactEntity(id = 2, category = "preferences", content = "Люблю короткие ответы")
        )
        val experiences = listOf(
            LearningExperienceEntity(
                id = 5, taskSignature = "s", taskGoal = "Собрать APK проекта", outcome = "SUCCESS",
                learnedInstruction = "Сначала прогонять тесты"
            )
        )
        val chats = listOf(ConversationEntity(id = 9, title = "Обсуждение проектов на неделю"))

        val hits = MemorySearch.search("проекты", facts, experiences, conversations = chats)

        assertEquals(setOf(MemorySearch.Kind.FACT, MemorySearch.Kind.EXPERIENCE, MemorySearch.Kind.CONVERSATION), hits.map { it.kind }.toSet())
        assertTrue(hits.none { it.kind == MemorySearch.Kind.FACT && it.id == 2L })
        assertTrue(MemorySearch.search("   ", facts).isEmpty())
    }

    @Test
    fun rankFactsForGoal_putsRelevantFactsFirst() {
        val old = MemoryFactEntity(id = 1, category = "work", content = "Бюджет на рекламу 200 долларов", createdAt = 1)
        val fresh = MemoryFactEntity(id = 2, category = "personal", content = "Живу в Украине", createdAt = 100)
        val ranked = MemorySearch.rankFactsForGoal("посчитай бюджет на месяц", listOf(fresh, old), limit = 2)
        assertEquals(listOf(1L, 2L), ranked.map { it.id })
    }

    @Test
    fun scopes_limitWhatChatAndAgentsSee() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, MyAiDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = AssistantRepository(db.conversationDao(), db.messageDao(), db.memoryDao(), db.reminderDao())
            val memory = MemoryManager(db.memoryDao(), db.learningExperienceDao(), db.agentTaskDao())
            repo.addMemoryFact("для всех", "other", scope = MemoryScope.ALL)
            repo.addMemoryFact("только чат", "other", scope = MemoryScope.CHAT)
            repo.addMemoryFact("секрет", "other", scope = MemoryScope.PRIVATE)

            assertEquals(setOf("для всех", "только чат"), repo.getActiveMemoryFactsOnce().map { it.content }.toSet())
            assertEquals(listOf("для всех"), memory.getActiveFacts().map { it.content })
        } finally {
            db.close()
        }
    }

    @Test
    fun migration3to4_addsScopeWithDefaultAll() {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE `memory_facts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                            "`category` TEXT NOT NULL, `content` TEXT NOT NULL, `isApproved` INTEGER NOT NULL, " +
                            "`isEnabled` INTEGER NOT NULL, `sourceMessageId` INTEGER, `createdAt` INTEGER NOT NULL)"
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val db = helper.writableDatabase
        try {
            db.execSQL("INSERT INTO memory_facts (category, content, isApproved, isEnabled, createdAt) VALUES ('work', 'старый факт', 1, 1, 0)")
            MyAiDatabase.MIGRATION_3_4.migrate(db)
            db.query("SELECT scope FROM memory_facts").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("all", c.getString(0))
            }
        } finally {
            helper.close()
        }
    }
}
