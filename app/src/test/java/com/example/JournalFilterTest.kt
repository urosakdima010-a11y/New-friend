package com.example

import com.example.data.local.AgentLogEntity
import com.example.ui.screens.JournalFilter
import org.junit.Assert.assertEquals
import org.junit.Test

class JournalFilterTest {

    private val logs = listOf("STEP", "PLAN", "CHECK", "RECOVERY", "USER", "ERROR", "LEARNING").mapIndexed { i, level ->
        AgentLogEntity(id = i.toLong() + 1, taskId = 1, level = level, message = level)
    }

    @Test
    fun filtersGroupLevels() {
        assertEquals(7, logs.count { JournalFilter.ALL.matches(it) })
        assertEquals(listOf("STEP", "PLAN"), logs.filter { JournalFilter.ACTIONS.matches(it) }.map { it.level })
        assertEquals(listOf("CHECK", "RECOVERY", "LEARNING"), logs.filter { JournalFilter.CHECKS.matches(it) }.map { it.level })
        assertEquals(listOf("USER"), logs.filter { JournalFilter.USER.matches(it) }.map { it.level })
        assertEquals(listOf("ERROR"), logs.filter { JournalFilter.ERRORS.matches(it) }.map { it.level })
    }

    @Test
    fun levelMatchIgnoresCase() {
        val lower = AgentLogEntity(taskId = 1, level = "error", message = "x")
        assertEquals(true, JournalFilter.ERRORS.matches(lower))
    }
}
