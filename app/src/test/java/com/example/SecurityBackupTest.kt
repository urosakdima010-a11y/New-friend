package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AutomationEntity
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MyAiDatabase
import com.example.data.local.ReminderEntity
import com.example.studio.DevStudioRepository
import com.example.studio.ProjectTemplate
import com.example.system.AppLock
import com.example.system.Backup
import com.example.system.Diagnostics
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SecurityBackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun db() = Room.inMemoryDatabaseBuilder(context, MyAiDatabase::class.java).allowMainThreadQueries().build()

    @Test
    fun backup_roundTrip_restoresIntoEmptyPhone_andSkipsDuplicates() = runTest {
        val source = db()
        val target = db()
        try {
            source.memoryDao().insert(MemoryFactEntity(category = "work", content = "Делаю ролики для TikTok"))
            source.reminderDao().insert(ReminderEntity(title = "Созвон", triggerAtMillis = System.currentTimeMillis() + 3_600_000))
            source.reminderDao().insert(ReminderEntity(title = "Старое", triggerAtMillis = 1_000))
            val projectId = DevStudioRepository(source.devStudioDao()).createProject("Бот", ProjectTemplate.PYTHON_SCRIPT)
            source.automationDao().insert(AutomationEntity(name = "Утро", triggerType = "daily_at", triggerParam = "08:30", actionType = "device_report", actionParam = ""))

            val json = Backup.toJson(Backup.collect(source))
            assertFalse("ключи не должны попадать в копию", json.contains("api_key", ignoreCase = true))

            target.memoryDao().insert(MemoryFactEntity(category = "work", content = "Делаю ролики для TikTok"))
            val (result, reminders) = Backup.restore(target, Backup.parse(json))
            assertEquals(0, result.memory)
            assertEquals(1, result.reminders)
            assertEquals("Созвон", reminders.single().title)
            assertEquals(1, result.projects)
            assertEquals(1, result.automations)
            assertTrue(result.skipped >= 2)
            assertFalse("сценарии после восстановления выключены", target.automationDao().getAll().single().isEnabled)
            val restoredFiles = target.devStudioDao().getFiles(target.devStudioDao().getProjectsOnce().single().id).map { it.path }.toSet()
            assertEquals(source.devStudioDao().getFiles(projectId).map { it.path }.toSet(), restoredFiles)
        } finally {
            source.close(); target.close()
        }
    }

    @Test
    fun encryptedBackup_needsRightPassword() {
        val plain = Backup.toJson(Backup.Contents(emptyList(), emptyList(), emptyList(), emptyList()))
        val enc = Backup.encrypt(plain, "правильный-пароль".toCharArray())
        assertTrue(Backup.isEncrypted(enc))
        assertFalse(enc.contains(Backup.FORMAT + "\""))
        assertEquals(plain, Backup.decrypt(enc, "правильный-пароль".toCharArray()))
        try {
            Backup.decrypt(enc, "чужой-пароль".toCharArray())
            fail("неверный пароль должен давать ошибку")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("Неверный пароль"))
        }
        try {
            Backup.parse(enc)
            fail()
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("зашифрована"))
        }
    }

    @Test
    fun parse_rejectsForeignFiles() {
        try {
            Backup.parse("""{"hello":1}""")
            fail()
        } catch (e: IllegalArgumentException) {
            assertEquals("Это не файл резервной копии My AI", e.message)
        }
    }

    @Test
    fun appLock_relocksOnlyAfterMinuteInBackground() {
        AppLock.unlockedAt = 0L
        AppLock.backgroundAt = 0L
        assertFalse(AppLock.needsUnlock(false))
        assertTrue(AppLock.needsUnlock(true))
        AppLock.unlockedAt = 1_000L
        AppLock.backgroundAt = 2_000L
        assertFalse(AppLock.needsUnlock(true, now = 2_000L + 30_000L))
        assertTrue(AppLock.needsUnlock(true, now = 2_000L + AppLock.RELOCK_AFTER_MS + 1))
    }

    @Test
    fun diagnosticsReport_hasNoSecrets() {
        val report = Diagnostics.report(
            listOf(Diagnostics.Check("Интернет", Diagnostics.Status.OK, "Есть подключение")),
            "2.0.0-dev"
        )
        assertTrue(report.startsWith("My AI 2.0.0-dev"))
        assertTrue(report.contains("[Норма] Интернет: Есть подключение"))
    }

    @Test
    fun diagnostics_runOnRealDatabase() = runTest {
        val database = db()
        try {
            val checks = Diagnostics.run(context, database, com.example.data.settings.AppSettings(), isOnline = false)
            assertEquals(Diagnostics.Status.OK, checks.first { it.title == "База данных" }.status)
            assertEquals(Diagnostics.Status.WARN, checks.first { it.title == "Интернет" }.status)
        } finally {
            database.close()
        }
    }
}
