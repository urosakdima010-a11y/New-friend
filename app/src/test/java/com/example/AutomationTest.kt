package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.automation.AutomationAction
import com.example.automation.AutomationRules
import com.example.automation.AutomationTrigger
import com.example.data.local.AutomationEntity
import com.example.data.local.MyAiDatabase
import com.example.data.settings.AppSettings
import com.example.plugins.Plugins
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutomationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun validate_checksTriggerAndAction() {
        assertNull(AutomationRules.validate("Утро", AutomationTrigger.DAILY_AT, "08:30", AutomationAction.DEVICE_REPORT, ""))
        assertEquals("Время в формате ЧЧ:ММ", AutomationRules.validate("Утро", AutomationTrigger.DAILY_AT, "25:00", AutomationAction.DEVICE_REPORT, ""))
        assertEquals("Часы от 1 до 168", AutomationRules.validate("x", AutomationTrigger.EVERY_HOURS, "0", AutomationAction.NOTIFY, "hi"))
        assertTrue(AutomationRules.validate("x", AutomationTrigger.WHILE_CHARGING, "6", AutomationAction.AGENT_TASK, " ")!!.startsWith("Заполните"))
        assertEquals("Введите название", AutomationRules.validate(" ", AutomationTrigger.ON_WIFI, "2", AutomationAction.NOTIFY, "a"))
    }

    @Test
    fun dailyDelay_pointsToNextOccurrence() {
        val now = LocalDateTime.of(2026, 12, 24, 14, 0)
        assertEquals(Duration.ofMinutes(30), AutomationRules.initialDelay(AutomationTrigger.DAILY_AT, "14:30", now))
        assertEquals(Duration.ofHours(18).plusMinutes(30), AutomationRules.initialDelay(AutomationTrigger.DAILY_AT, "08:30", now))
        assertEquals(Duration.ZERO, AutomationRules.initialDelay(AutomationTrigger.EVERY_HOURS, "3", now))
        assertEquals(24L, AutomationRules.intervalHours(AutomationTrigger.DAILY_AT, "08:30"))
        assertEquals(3L, AutomationRules.intervalHours(AutomationTrigger.EVERY_HOURS, "3"))
    }

    @Test
    fun dailyLimit_stopsLoops_andResetsNextDay() {
        val today = LocalDate.of(2026, 12, 24)
        val base = AutomationEntity(name = "a", triggerType = "every_hours", triggerParam = "1", actionType = "notify", actionParam = "x")
        val atLimit = base.copy(runsToday = AutomationRules.MAX_RUNS_PER_DAY, runsDay = today.toString())
        assertFalse(AutomationRules.nextCounters(atLimit, today).first)
        assertEquals(true to 1, AutomationRules.nextCounters(atLimit, today.plusDays(1)))
        assertEquals(true to 6, AutomationRules.nextCounters(base.copy(runsToday = 5, runsDay = today.toString()), today))
    }

    @Test
    fun describe_isReadable() {
        val a = AutomationEntity(name = "a", triggerType = "daily_at", triggerParam = "08:30", actionType = "device_report", actionParam = "")
        assertEquals("Каждый день в 08:30 → отчёт о телефоне", AutomationRules.describe(a))
    }

    @Test
    fun plugins_disabledSetControlsFeatures() {
        val settings = AppSettings(disabledPlugins = setOf(Plugins.GITHUB))
        assertFalse(Plugins.isEnabled(settings, Plugins.GITHUB))
        assertTrue(Plugins.isEnabled(settings, Plugins.AUTOMATIONS))
        assertEquals(Plugins.all.size, Plugins.all.map { it.id }.toSet().size)
    }

    @Test
    fun dao_storesAutomations() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, MyAiDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.automationDao()
            val id = dao.insert(AutomationEntity(name = "a", triggerType = "on_wifi", triggerParam = "2", actionType = "notify", actionParam = "x"))
            dao.update(dao.getById(id)!!.copy(isEnabled = false, lastResult = "ok"))
            assertEquals("ok", dao.getById(id)!!.lastResult)
            assertFalse(dao.getById(id)!!.isEnabled)
            dao.delete(id)
            assertTrue(dao.getAll().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun migration6to7_createsAutomations() {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        try {
            val db = helper.writableDatabase
            MyAiDatabase.MIGRATION_6_7.migrate(db)
            db.execSQL(
                "INSERT INTO automations (name, triggerType, triggerParam, actionType, actionParam, isEnabled, runsToday, runsDay, lastResult, createdAt) " +
                    "VALUES ('a', 'daily_at', '08:30', 'notify', 'x', 1, 0, '', '', 0)"
            )
            db.query("SELECT COUNT(*) FROM automations").use { c -> assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)) }
        } finally {
            helper.close()
        }
    }
}
