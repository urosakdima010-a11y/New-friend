package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.MyAiApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? MyAiApp ?: return@launch
                val active = app.assistantRepository.getActiveRemindersOnce()
                val now = System.currentTimeMillis()
                active.forEach { reminder ->
                    if (reminder.triggerAtMillis > now || reminder.repeatDaily) {
                        val scheduled = app.reminderScheduler.schedule(reminder)
                        app.assistantRepository.setReminderScheduled(reminder.id, scheduled)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
