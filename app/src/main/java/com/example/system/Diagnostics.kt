package com.example.system

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.core.SecureKeyStore
import com.example.data.local.MyAiDatabase
import com.example.data.settings.AppSettings

/** Самодиагностика: что работает, что нет и что с этим сделать. Без секретов в отчёте. */
object Diagnostics {
    enum class Status(val label: String) { OK("Норма"), WARN("Внимание"), FAIL("Ошибка") }

    data class Check(val title: String, val status: Status, val detail: String)

    suspend fun run(context: Context, db: MyAiDatabase, settings: AppSettings, isOnline: Boolean): List<Check> {
        val checks = mutableListOf<Check>()

        val integrity = runCatching {
            db.openHelper.readableDatabase.query("PRAGMA quick_check").use { c -> if (c.moveToFirst()) c.getString(0) else "нет ответа" }
        }.getOrElse { "ошибка: ${it.message}" }
        checks += Check("База данных", if (integrity == "ok") Status.OK else Status.FAIL,
            if (integrity == "ok") "Целостность в порядке" else "Проверка вернула: $integrity")

        val probe = "myai-check-${System.nanoTime()}"
        val roundTrip = runCatching { SecureKeyStore.decrypt(SecureKeyStore.encrypt(probe).orEmpty()) == probe }.getOrDefault(false)
        checks += Check("Хранилище ключей", if (roundTrip) Status.OK else Status.FAIL,
            if (roundTrip) "Ключи шифруются Android Keystore" else "Шифрование ключей не работает: сохранённые ключи API могут не читаться")

        checks += Check("Интернет", if (isOnline) Status.OK else Status.WARN,
            if (isOnline) "Есть подключение" else "Нет сети: работает только офлайн-режим")

        val hasKey = settings.hasGeminiApiKey || settings.hasAnthropicApiKey
        checks += Check(
            "Модель AI",
            if (hasKey) Status.OK else Status.WARN,
            "Провайдер: ${settings.providerType.titleRu}. " + if (hasKey) "Ключ модели сохранён" else
                "Ключа Gemini API или Claude нет: если Firebase в этой сборке не настроен, ответит только офлайн-режим"
        )

        val notifOk = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        checks += Check("Уведомления", if (notifOk) Status.OK else Status.WARN,
            if (notifOk) "Разрешены" else "Запрещены: напоминания и автоматизации не смогут сообщить о себе")

        val alarmsOk = Build.VERSION.SDK_INT < 31 ||
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        checks += Check("Точные будильники", if (alarmsOk) Status.OK else Status.WARN,
            if (alarmsOk) "Разрешены" else "Запрещены: напоминания могут приходить с опозданием")

        val snap = DeviceMonitor.snapshot(context)
        val storageLow = snap.storageFreeBytes in 1 until 500L * 1024 * 1024
        checks += Check("Память телефона", if (storageLow) Status.WARN else Status.OK,
            "Свободно ${DeviceSnapshot.formatBytes(snap.storageFreeBytes)}")

        val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        val errors = db.agentLogDao().countErrorsSince(dayAgo)
        checks += Check("Ошибки агентов за сутки", if (errors == 0) Status.OK else Status.WARN,
            if (errors == 0) "Ошибок нет" else "$errors ошибок, подробности в Журнале")

        val autos = db.automationDao().getAll()
        val failedAutos = autos.count { it.lastResult.startsWith("Ошибка") }
        checks += Check("Автоматизации", if (failedAutos == 0) Status.OK else Status.WARN,
            "Включено ${autos.count { it.isEnabled }} из ${autos.size}" + if (failedAutos > 0) ", с ошибкой: $failedAutos" else "")

        return checks
    }

    fun report(checks: List<Check>, versionName: String): String = buildString {
        append("My AI $versionName · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        checks.forEach { append("[${it.status.label}] ${it.title}: ${it.detail}\n") }
    }
}
