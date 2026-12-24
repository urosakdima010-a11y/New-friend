package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MyAiDatabase
import com.example.data.local.ReminderEntity
import com.example.data.model.ActionKind
import com.example.data.model.ChatAttachment
import com.example.data.model.ChatJsonCodec
import com.example.data.model.PendingAction
import com.example.data.model.WebSearchSource
import com.example.data.repository.AssistantRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appName_matchesMyAi() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("My AI", context.getString(R.string.app_name))
    }

    @Test
    fun roomRepository_persistsConversationMemoryAndReminders() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MyAiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = AssistantRepository(
                db.conversationDao(),
                db.messageDao(),
                db.memoryDao(),
                db.reminderDao()
            )
            val convId = repo.createConversation("Тестовый чат")
            repo.insertMessage(convId, "user", "Привет")
            repo.insertMessage(convId, "assistant", "Здравствуйте!")

            val msgs = repo.getMessagesOnce(convId)
            assertEquals(2, msgs.size)

            val pendingId = repo.addMemoryFact("Предпочитает краткие ответы", "preferences", approved = false)
            assertEquals(1, repo.pendingMemory.first().size)
            repo.approveMemoryFact(pendingId)
            assertEquals(1, repo.approvedMemory.first().size)

            val remId = repo.insertReminder(
                ReminderEntity(title = "Встреча", triggerAtMillis = System.currentTimeMillis() + 60_000L)
            )
            assertTrue(remId > 0L)
            assertEquals(1, repo.reminders.first().size)

            val json = repo.exportDataAsJson()
            assertTrue(json.contains("Тестовый чат"))
            assertTrue(json.contains("Предпочитает краткие ответы"))
        } finally {
            db.close()
        }
    }

    @Test
    fun mainFlow_navigationAndOfflineMathChatWork() {
        composeTestRule.waitForIdle()
        // My AI 2.0 открывается на Command Center
        composeTestRule.onNodeWithText("Command Center").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_chat").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chip_offline_mode").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithTag("chat_input_field").performTextInput("15 * 4 + 2")
        composeTestRule.onNodeWithTag("send_message_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_memory").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Память и диалоги").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_reminders").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Задачи и действия").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_home").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cc_open_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Интерфейс и язык").assertIsDisplayed()
    }

    @Test
    fun chatJsonCodec_roundTripsAllModels() {
        val atts = listOf(
            ChatAttachment("content://test/1", "notes.txt", "text/plain", 42L, false, "Hello")
        )
        assertEquals(atts, ChatJsonCodec.decodeAttachments(ChatJsonCodec.encodeAttachments(atts)))

        val sources = listOf(
            WebSearchSource("Docs", "https://example.com", "Snippet text")
        )
        assertEquals(sources, ChatJsonCodec.decodeSources(ChatJsonCodec.encodeSources(sources)))

        val action = PendingAction(ActionKind.OPEN_SETTING, "Wi-Fi", "desc", "wifi", null, "pending")
        assertEquals(action, ChatJsonCodec.decodePendingAction(ChatJsonCodec.encodePendingAction(action)))
    }

    @Test
    fun commandCenter_sendsCommandToChat() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("command_center_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cc_input").performScrollTo().performTextInput("2 + 2")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cc_send_chat").performScrollTo().assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_input_field").assertIsDisplayed()
    }

    @Test
    fun commandCenter_opensNewModules() {
        composeTestRule.waitForIdle()
        listOf(
            "cc_module_studio" to "dev_studio_screen",
            "cc_module_automations" to "automations_screen",
            "cc_module_security" to "security_screen",
            "cc_module_journal" to "journal_screen"
        ).forEach { (button, screen) ->
            composeTestRule.onNodeWithTag(button).performScrollTo().performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(screen).assertIsDisplayed()
            composeTestRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("command_center_screen").assertIsDisplayed()
        }
    }

    @Test
    fun devStudio_createsProjectFromTemplate() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cc_module_studio").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_new_project").performClick()
        composeTestRule.onNodeWithTag("studio_project_name").performTextInput("Тест")
        composeTestRule.onNodeWithTag("studio_template_python_script").performClick()
        composeTestRule.onNodeWithTag("studio_create_confirm").performClick()
        // Список файлов ленивый и может быть ниже экрана, поэтому проверяем шапку проекта.
        composeTestRule.waitUntil(10_000) {
            composeTestRule.onAllNodesWithText("Python, скрипт · файлов: 3").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("studio_architect").assertIsDisplayed()
    }
}
