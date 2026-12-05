package com.example.lumiscan.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.lumiscan.core.manager.ConvertTaskManager

/**
 * 转换任务后台轮询 Worker
 */
class ConvertTaskWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val TAG = "ConvertTaskWorker"
    }

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(KEY_TASK_ID) ?: return Result.failure()
        val manager = ConvertTaskManager.getInstance(applicationContext)
        return when (manager.processTaskInWorker(taskId)) {
            is ConvertTaskManager.WorkerPollResult.Finished -> Result.success()
            is ConvertTaskManager.WorkerPollResult.Reschedule -> Result.success()
        }
    }
}
