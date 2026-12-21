package com.example.reminders

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.MyAiApp
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(ReminderScheduler.EXTRA_REMINDER_ID, 0L)
        val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.reminder_notification_default_title)
        val notes = intent.getStringExtra(ReminderScheduler.EXTRA_NOTES).orEmpty()
        val repeatDaily = intent.getBooleanExtra(ReminderScheduler.EXTRA_REPEAT_DAILY, false)

        showNotification(context, reminderId.toInt(), title, notes)

        if (repeatDaily && reminderId > 0L) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val app = context.applicationContext as? MyAiApp ?: return@launch
                    val existing = app.assistantRepository.getReminderById(reminderId) ?: return@launch
                    if (!existing.isDone) {
                        val nextCal = Calendar.getInstance().apply {
                            timeInMillis = existing.triggerAtMillis
                            while (timeInMillis <= System.currentTimeMillis() + 5_000L) {
                                add(Calendar.DAY_OF_YEAR, 1)
                            }
                        }
                        val updated = existing.copy(triggerAtMillis = nextCal.timeInMillis)
                        app.assistantRepository.updateReminder(updated)
                        app.reminderScheduler.schedule(updated)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        fun showNotification(context: Context, notificationId: Int, title: String, notes: String): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return false
            }

            ReminderScheduler(context).ensureNotificationChannel()

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("navigate_to", "reminders")
            }
            val contentPending = PendingIntent.getActivity(
                context,
                notificationId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(notes.ifBlank { context.getString(R.string.reminder_notification_default_title) })
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(contentPending)
                .build()

            return runCatching {
                NotificationManagerCompat.from(context).notify(notificationId, notification)
                true
            }.getOrDefault(false)
        }
    }
}
