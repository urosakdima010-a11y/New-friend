package com.example.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.MyAiApp
import com.example.R
import com.example.data.local.AutomationEntity
import com.example.plugins.Plugins
import com.example.system.DeviceMonitor
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Планирует сценарии в WorkManager. Android сам решает точное время запуска в своих лимитах. */
class AutomationScheduler(private val context: Context) {
    private val workManager get() = WorkManager.getInstance(context)

    private fun workName(id: Long) = "myai_automation_$id"

    fun schedule(entity: AutomationEntity) {
        val trigger = AutomationTrigger.fromKey(entity.triggerType) ?: return
        if (!entity.isEnabled) {
            cancel(entity.id)
            return
        }
        val constraints = Constraints.Builder().apply {
            if (trigger == AutomationTrigger.WHILE_CHARGING) setRequiresCharging(true)
            if (trigger == AutomationTrigger.ON_WIFI) setRequiredNetworkType(NetworkType.UNMETERED)
            if (AutomationAction.fromKey(entity.actionType) == AutomationAction.AGENT_TASK &&
                trigger != AutomationTrigger.ON_WIFI
            ) setRequiredNetworkType(NetworkType.CONNECTED)
        }.build()
        val hours = AutomationRules.intervalHours(trigger, entity.triggerParam)
        val delay = AutomationRules.initialDelay(trigger, entity.triggerParam, LocalDateTime.now())
        val request = PeriodicWorkRequestBuilder<AutomationWorker>(hours, TimeUnit.HOURS)
            .setInputData(workDataOf(AutomationWorker.KEY_ID to entity.id))
            .setConstraints(constraints)
            .setInitialDelay(delay.toMinutes(), TimeUnit.MINUTES)
            .addTag("myai_automation")
            .build()
        workManager.enqueueUniquePeriodicWork(workName(entity.id), ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun runNow(id: Long) {
        workManager.enqueue(
            OneTimeWorkRequestBuilder<AutomationWorker>()
                .setInputData(workDataOf(AutomationWorker.KEY_ID to id, AutomationWorker.KEY_MANUAL to true))
                .build()
        )
    }

    fun cancel(id: Long) = workManager.cancelUniqueWork(workName(id))
}

class AutomationWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? MyAiApp ?: return Result.failure()
        val id = inputData.getLong(KEY_ID, -1L)
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        val dao = app.database.automationDao()
        val entity = dao.getById(id) ?: return Result.success()
        if (!entity.isEnabled && !manual) return Result.success()

        val settings = app.settingsRepository.getSnapshot()
        if (!Plugins.isEnabled(settings, Plugins.AUTOMATIONS)) {
            dao.update(entity.copy(lastResult = "Пропущено: модуль «Автоматизации» выключен"))
            return Result.success()
        }
        val (allowed, nextRuns) = AutomationRules.nextCounters(entity, LocalDate.now())
        if (!allowed) {
            dao.update(entity.copy(lastResult = "Пропущено: лимит ${AutomationRules.MAX_RUNS_PER_DAY} запусков в сутки"))
            return Result.success()
        }

        val result = runCatching { execute(app, entity) }
            .getOrElse { "Ошибка: ${it.message ?: it.javaClass.simpleName}" }
        dao.update(
            entity.copy(
                runsToday = nextRuns,
                runsDay = LocalDate.now().toString(),
                lastRunAt = System.currentTimeMillis(),
                lastResult = result
            )
        )
        return Result.success()
    }

    private suspend fun execute(app: MyAiApp, entity: AutomationEntity): String =
        when (AutomationAction.fromKey(entity.actionType)) {
            AutomationAction.AGENT_TASK -> {
                // Задача идёт обычным путём: опасные шаги всё так же ждут подтверждения.
                val taskId = app.aiOrchestrator.createOrchestratedTask(entity.actionParam, source = "automation")
                app.agentWorkScheduler.enqueueTaskNow(taskId)
                "Создана задача #$taskId"
            }
            AutomationAction.NOTIFY -> {
                if (notify(app, entity.id, entity.name, entity.actionParam)) "Уведомление показано"
                else "Уведомления выключены для приложения"
            }
            AutomationAction.DEVICE_REPORT -> {
                val s = DeviceMonitor.snapshot(app)
                val text = "Батарея ${s.batteryPercent}%" + (if (s.isCharging) " (заряжается)" else "") +
                    " · память ${com.example.system.DeviceSnapshot.formatBytes(s.storageFreeBytes)} свободно" +
                    " · ОЗУ ${com.example.system.DeviceSnapshot.formatBytes(s.ramAvailableBytes)} свободно"
                notify(app, entity.id, entity.name, text)
                text
            }
            null -> "Неизвестное действие"
        }

    private fun notify(context: Context, id: Long, title: String, text: String): Boolean {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            (10_000 + id).toInt(),
            Intent(context, MainActivity::class.java).putExtra("navigate_to", "home"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify((10_000 + id).toInt(), notification)
            true
        }.getOrDefault(false)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Автоматизации", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    companion object {
        const val KEY_ID = "automation_id"
        const val KEY_MANUAL = "automation_manual"
        const val CHANNEL_ID = "myai_automations"
    }
}
