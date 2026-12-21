package com.example.agent

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MyAiApp
import java.util.concurrent.TimeUnit

/**
 * Official Android WorkManager worker that continues an unfinished autonomous task
 * after the user closes the screen or app, strictly within Android background limits.
 */
class AgentTaskWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        val app = applicationContext as? MyAiApp ?: return Result.failure()

        if (taskId <= 0L) {
            // Periodic auto-resume sweep for queued/interrupted runnable tasks
            val runnable = app.database.agentTaskDao().getRunnableTasks()
            runnable.forEach { task ->
                if (app.aiOrchestrator.isOrchestratedTask(task)) {
                    app.aiOrchestrator.orchestrate(task.id)
                } else {
                    app.taskExecutor.runTask(task.id)
                }
            }
            return Result.success()
        }

        val task = app.database.agentTaskDao().getById(taskId)
        val outcome = if (task != null && app.aiOrchestrator.isOrchestratedTask(task)) {
            app.aiOrchestrator.orchestrate(taskId)
        } else {
            app.taskExecutor.runTask(taskId)
        }
        return when (outcome) {
            AgentTaskStatus.COMPLETED,
            AgentTaskStatus.PAUSED,
            AgentTaskStatus.CANCELLED,
            AgentTaskStatus.AWAITING_CONFIRMATION -> Result.success()
            AgentTaskStatus.FAILED -> Result.failure()
            else -> Result.retry()
        }
    }

    companion object {
        const val KEY_TASK_ID = "agent_task_id"
    }
}

class AgentWorkScheduler(private val context: Context) {
    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    fun enqueueTaskNow(taskId: Long) {
        val request = OneTimeWorkRequestBuilder<AgentTaskWorker>()
            .setInputData(workDataOf(AgentTaskWorker.KEY_TASK_ID to taskId))
            .addTag("agent_task_$taskId")
            .build()
        workManager.enqueueUniqueWork(
            "myai_agent_task_$taskId",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelTaskWork(taskId: Long) {
        workManager.cancelUniqueWork("myai_agent_task_$taskId")
    }

    fun scheduleRecurringTask(taskId: Long, intervalHours: Int) {
        val safeHours = intervalHours.coerceAtLeast(1).toLong()
        val request = PeriodicWorkRequestBuilder<AgentTaskWorker>(safeHours, TimeUnit.HOURS)
            .setInputData(workDataOf(AgentTaskWorker.KEY_TASK_ID to taskId))
            .addTag("agent_recurring_$taskId")
            .build()
        workManager.enqueueUniquePeriodicWork(
            "myai_agent_recurring_$taskId",
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelRecurringTask(taskId: Long) {
        workManager.cancelUniqueWork("myai_agent_recurring_$taskId")
    }
}
