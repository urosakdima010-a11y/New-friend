package com.example

import com.example.ai.IntentActionParser
import com.example.data.model.ActionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class VoiceAndDeviceActionsTest {

    @Test
    fun noteCommand_becomesNoteAction() {
        val action = IntentActionParser.detect("Заметка: купить батарейки для пульта")
        assertNotNull(action)
        assertEquals(ActionKind.CREATE_NOTE, action!!.kind)
        assertEquals("купить батарейки для пульта", action.payload)
    }

    @Test
    fun calendarCommand_parsesTitleAndTime() {
        val action = IntentActionParser.detect("Добавь в календарь встреча с Олегом завтра в 15:30")
        assertNotNull(action)
        assertEquals(ActionKind.CREATE_CALENDAR_EVENT, action!!.kind)
        assertEquals("Встреча с Олегом", action.payload)
        val cal = Calendar.getInstance().apply { timeInMillis = action.triggerAtMillis!! }
        assertEquals(15, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))
        assertTrue(action.triggerAtMillis!! > System.currentTimeMillis())
    }

    @Test
    fun reminderStillWorks() {
        val action = IntentActionParser.detect("Напомни через 20 минут выключить духовку")
        assertEquals(ActionKind.CREATE_REMINDER, action?.kind)
    }

    @Test
    fun resolveTime_handlesRelativeAndDefault() {
        val now = 1_000_000_000_000L
        assertEquals(now + 20 * 60_000L, IntentActionParser.resolveTime("через 20 минут", now))
        assertEquals(now + 2 * 3_600_000L, IntentActionParser.resolveTime("через 2 часа", now))
        assertEquals(now + 3_600_000L, IntentActionParser.resolveTime("просто событие", now))
    }
}
