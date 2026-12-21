package com.example

import com.example.ai.AiRequest
import com.example.ai.AiStreamEvent
import com.example.ai.IntentActionParser
import com.example.ai.MathEvaluator
import com.example.ai.OfflineRuleBasedEngine
import com.example.data.local.MemoryFactEntity
import com.example.data.model.ActionKind
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyAiLogicTest {

    @Test
    fun mathEvaluator_computesArithmeticAndParentheses() {
        assertEquals(195.0, MathEvaluator.tryEvaluate("(128 * 6) / 4 + 3") ?: 0.0, 0.001)
        assertEquals(357.0, MathEvaluator.tryEvaluate("Посчитай 25 * 14 + 7") ?: 0.0, 0.001)
        assertEquals(8.0, MathEvaluator.tryEvaluate("2^3") ?: 0.0, 0.001)
        assertNull(MathEvaluator.tryEvaluate("10 / 0"))
        assertNull(MathEvaluator.tryEvaluate("привет мир"))
    }

    @Test
    fun intentParser_detectsReminderSettingAppAndMemory() {
        val reminder = IntentActionParser.detect("Напомни через 15 минут выпить воды")
        assertNotNull(reminder)
        assertEquals(ActionKind.CREATE_REMINDER, reminder?.kind)
        assertNotNull(reminder?.triggerAtMillis)

        val wifi = IntentActionParser.detect("Открой настройки Wi-Fi")
        assertNotNull(wifi)
        assertEquals(ActionKind.OPEN_SETTING, wifi?.kind)
        assertEquals("wifi", wifi?.payload)

        val calc = IntentActionParser.detect("Запусти калькулятор")
        assertNotNull(calc)
        assertEquals(ActionKind.OPEN_APP, calc?.kind)
        assertEquals("calculator", calc?.payload)

        val mem = IntentActionParser.detect("Запомни, что я работаю в Android-команде")
        assertNotNull(mem)
        assertEquals(ActionKind.PROPOSE_MEMORY, mem?.kind)
        assertEquals("я работаю в Android-команде", mem?.payload)
    }

    @Test
    fun offlineEngine_respondsWithMathMemoryAndActionProposals() = runTest {
        val engine = OfflineRuleBasedEngine()
        val mathEvents = engine.streamReply(
            AiRequest(
                userPrompt = "25 * 4 + 12",
                history = emptyList(),
                attachments = emptyList(),
                memoryFacts = emptyList(),
                searchSources = emptyList(),
                systemLanguageCode = "ru"
            )
        ).toList()
        val completeMath = mathEvents.filterIsInstance<AiStreamEvent.Complete>().single()
        assertTrue(completeMath.fullText.contains("112"))

        val memoryEvents = engine.streamReply(
            AiRequest(
                userPrompt = "Что ты помнишь обо мне?",
                history = emptyList(),
                attachments = emptyList(),
                memoryFacts = listOf(MemoryFactEntity(id = 1, category = "personal", content = "Люблю эспрессо", isApproved = true, isEnabled = true)),
                searchSources = emptyList(),
                systemLanguageCode = "ru"
            )
        ).toList()
        val completeMem = memoryEvents.filterIsInstance<AiStreamEvent.Complete>().single()
        assertTrue(completeMem.fullText.contains("Люблю эспрессо"))

        val reminderEvents = engine.streamReply(
            AiRequest(
                userPrompt = "Напомни через 10 минут позвонить маме",
                history = emptyList(),
                attachments = emptyList(),
                memoryFacts = emptyList(),
                searchSources = emptyList(),
                systemLanguageCode = "ru"
            )
        ).toList()
        val completeRem = reminderEvents.filterIsInstance<AiStreamEvent.Complete>().single()
        assertEquals(ActionKind.CREATE_REMINDER, completeRem.proposedAction?.kind)
    }
}
