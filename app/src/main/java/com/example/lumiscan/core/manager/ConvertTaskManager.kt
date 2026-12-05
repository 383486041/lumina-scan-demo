package com.example.lumiscan.core.manager

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.ConvertTaskEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.sync.ConvertTaskWorker
import com.example.lumiscan.ui.activity.DocumentConvertActivity
import com.example.lumiscan.util.NotificationPermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.random.Random

/**
 * 转换任务管理器
 * 前台短等 20s，超时后交给 WorkManager 后台继续轮询。
 */
class ConvertTaskManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "ConvertTaskManager"
        private const val FRONT_WAIT_MS = 20_000L
        private val POLL_INTERVALS = longArrayOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L)
        private const val NOTIFICATION_CHANNEL_ID = "convert_task_channel"
        private const val NOTIFICATION_CHANNEL_NAME = "文档转换任务"
        private const val RETRY_BASE_MS = 2_000L
        private const val RETRY_MAX_MS = 5 * 60 * 1000L

        @Volatile
        private var instance: ConvertTaskManager? = null

        fun getInstance(context: Context): ConvertTaskManager {
            return instance ?: synchronized(this) {
                instance ?: ConvertTaskManager(context.applicationContext).also { instance = it }
            }
        }
    }

    sealed class SubmitResult {
        data class Completed(val resultUrl: String) : SubmitResult()
        data class Queued(val taskId: String) : SubmitResult()
        data class Failed(val message: String) : SubmitResult()
    }

    internal sealed class WorkerPollResult {
        object Finished : WorkerPollResult()
        data class Reschedule(val delayMs: Long) : WorkerPollResult()
    }

    private val database = AppDatabase.getDatabase(context)
    private val convertTaskDao = database.convertTaskDao()
    private val convertApi = RetrofitClient.getInstance().convertApi
    private val ossManager = OSSManager.getInstance(context)
    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun submitOrObserveTask(
        sourceTag: String,
        targetFormat: String,
        taskId: String?,
        downloadUrl: String?,
        sourceDocumentId: String? = null,
        sourceUrl: String? = null,
        authorization: String
    ): SubmitResult = withContext(Dispatchers.IO) {
        if (!downloadUrl.isNullOrBlank()) {
            return@withContext SubmitResult.Completed(downloadUrl)
        }
        if (taskId.isNullOrBlank()) {
            return@withContext SubmitResult.Failed("转换任务响应无效")
        }

        val now = System.currentTimeMillis()
        val existing = convertTaskDao.getByTaskId(taskId)
        if (existing?.status == ConvertTaskEntity.STATUS_COMPLETED && !existing.resultUrl.isNullOrBlank()) {
            return@withContext SubmitResult.Completed(existing.resultUrl)
        }
        val entity = (existing ?: ConvertTaskEntity(
            taskId = taskId,
            sourceTag = sourceTag,
            targetFormat = targetFormat,
            sourceDocumentId = sourceDocumentId,
            sourceUrl = sourceUrl,
            status = ConvertTaskEntity.STATUS_PROCESSING,
            nextPollAt = now,
            expireAt = now + ConvertTaskEntity.MAX_LIFECYCLE_MS,
            createdAt = now,
            updatedAt = now
        )).copy(
            sourceTag = sourceTag,
            targetFormat = targetFormat,
            sourceDocumentId = sourceDocumentId,
            sourceUrl = sourceUrl,
            status = if (existing?.status == ConvertTaskEntity.STATUS_COMPLETED) existing.status else ConvertTaskEntity.STATUS_PROCESSING,
            nextPollAt = now,
            updatedAt = now
        )
        convertTaskDao.upsert(entity)

        val foregroundResult = waitInForeground(taskId, authorization, FRONT_WAIT_MS)
        when (foregroundResult) {
            is SubmitResult.Completed -> foregroundResult
            is SubmitResult.Failed -> foregroundResult
            else -> {
                enqueueWorker(taskId, 0L)
                SubmitResult.Queued(taskId)
            }
        }
    }

    fun observeTask(taskId: String): Flow<ConvertTaskEntity?> {
        return convertTaskDao.observeByTaskId(taskId)
    }

    suspend fun resumeActiveTasks() {
        val now = System.currentTimeMillis()
        val tasks = convertTaskDao.getActiveTasks()
        tasks.forEach { task ->
            if (task.status in setOf(
                    ConvertTaskEntity.STATUS_COMPLETED,
                    ConvertTaskEntity.STATUS_FAILED,
                    ConvertTaskEntity.STATUS_FAILED_TIMEOUT,
                    ConvertTaskEntity.STATUS_CANCELED
                )
            ) {
                return@forEach
            }
            val delayMs = maxOf(0L, task.nextPollAt - now)
            enqueueWorker(task.taskId, delayMs)
        }
    }

    suspend fun cancelTask(taskId: String) {
        val task = convertTaskDao.getByTaskId(taskId) ?: return
        convertTaskDao.update(
            task.copy(
                status = ConvertTaskEntity.STATUS_CANCELED,
                updatedAt = System.currentTimeMillis()
            )
        )
        WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(taskId))
    }

    internal suspend fun processTaskInWorker(taskId: String): WorkerPollResult = withContext(Dispatchers.IO) {
        val task = convertTaskDao.getByTaskId(taskId) ?: return@withContext WorkerPollResult.Finished
        if (task.status in terminalStatuses()) return@withContext WorkerPollResult.Finished

        val now = System.currentTimeMillis()
        if (now >= task.expireAt) {
            convertTaskDao.update(
                task.copy(
                    status = ConvertTaskEntity.STATUS_FAILED_TIMEOUT,
                    errorCode = "TASK_TIMEOUT",
                    errorMessage = "转换任务超时（超过24小时）",
                    updatedAt = now
                )
            )
            return@withContext WorkerPollResult.Finished
        }

        val token = SessionManager.token(context)
        if (token.isNullOrBlank()) {
            val delayMs = 30_000L
            convertTaskDao.update(
                task.copy(
                    status = ConvertTaskEntity.STATUS_RETRY_WAITING,
                    nextPollAt = now + delayMs,
                    updatedAt = now
                )
            )
            enqueueWorker(taskId, delayMs)
            return@withContext WorkerPollResult.Reschedule(delayMs)
        }

        return@withContext when (val status = fetchAndApplyTaskStatus(task, "Bearer $token")) {
            is TaskStatusResult.Completed -> {
                sendCompleteNotification(status.task)
                WorkerPollResult.Finished
            }
            is TaskStatusResult.Failed -> WorkerPollResult.Finished
            is TaskStatusResult.Processing -> {
                val delayMs = nextPollDelay(status.task.pollCount)
                convertTaskDao.update(
                    status.task.copy(
                        status = ConvertTaskEntity.STATUS_PROCESSING,
                        pollCount = status.task.pollCount + 1,
                        nextPollAt = System.currentTimeMillis() + delayMs,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                enqueueWorker(taskId, delayMs)
                WorkerPollResult.Reschedule(delayMs)
            }
            is TaskStatusResult.RetryWaiting -> {
                enqueueWorker(taskId, status.delayMs)
                WorkerPollResult.Reschedule(status.delayMs)
            }
        }
    }

    private suspend fun waitInForeground(
        taskId: String,
        authorization: String,
        timeoutMs: Long
    ): SubmitResult {
        val start = System.currentTimeMillis()
        var pollCount = 0
        while (System.currentTimeMillis() - start < timeoutMs) {
            val task = convertTaskDao.getByTaskId(taskId)
                ?: return SubmitResult.Failed("任务不存在: $taskId")
            if (task.status in terminalStatuses()) {
                return when (task.status) {
                    ConvertTaskEntity.STATUS_COMPLETED -> {
                        if (!task.resultUrl.isNullOrBlank()) {
                            SubmitResult.Completed(task.resultUrl)
                        } else {
                            SubmitResult.Failed("转换已完成但结果地址为空")
                        }
                    }
                    else -> SubmitResult.Failed(task.errorMessage ?: "转换失败")
                }
            }

            when (val result = fetchAndApplyTaskStatus(task, authorization)) {
                is TaskStatusResult.Completed -> {
                    val url = result.task.resultUrl
                    if (!url.isNullOrBlank()) {
                        return SubmitResult.Completed(url)
                    }
                    return SubmitResult.Failed("转换已完成但结果地址为空")
                }
                is TaskStatusResult.Failed -> return SubmitResult.Failed(result.task.errorMessage ?: "转换失败")
                is TaskStatusResult.RetryWaiting -> {
                    val remaining = timeoutMs - (System.currentTimeMillis() - start)
                    if (remaining <= 0) break
                    delay(min(result.delayMs, remaining))
                }
                is TaskStatusResult.Processing -> {
                    val delayMs = nextPollDelay(pollCount++)
                    val remaining = timeoutMs - (System.currentTimeMillis() - start)
                    if (remaining <= 0) break
                    delay(min(delayMs, remaining))
                }
            }
        }
        val current = convertTaskDao.getByTaskId(taskId)
        return if (current?.status == ConvertTaskEntity.STATUS_COMPLETED && !current.resultUrl.isNullOrBlank()) {
            SubmitResult.Completed(current.resultUrl)
        } else {
            SubmitResult.Queued(taskId)
        }
    }

    private sealed class TaskStatusResult {
        data class Processing(val task: ConvertTaskEntity) : TaskStatusResult()
        data class RetryWaiting(val task: ConvertTaskEntity, val delayMs: Long) : TaskStatusResult()
        data class Completed(val task: ConvertTaskEntity) : TaskStatusResult()
        data class Failed(val task: ConvertTaskEntity) : TaskStatusResult()
    }

    private suspend fun fetchAndApplyTaskStatus(
        task: ConvertTaskEntity,
        authorization: String
    ): TaskStatusResult {
        val now = System.currentTimeMillis()
        if (now >= task.expireAt) {
            val timeoutTask = task.copy(
                status = ConvertTaskEntity.STATUS_FAILED_TIMEOUT,
                errorCode = "TASK_TIMEOUT",
                errorMessage = "转换任务超时（超过24小时）",
                updatedAt = now
            )
            convertTaskDao.update(timeoutTask)
            return TaskStatusResult.Failed(timeoutTask)
        }

        return try {
            val response = convertApi.getConvertStatus(authorization, task.taskId)
            val body = response.body()
            if (!response.isSuccessful || body?.code != 0 || body.data == null) {
                val error = TaskApiException(
                    apiCode = body?.code,
                    httpCode = response.code(),
                    message = body?.message ?: "查询转换状态失败"
                )
                applyRetryOrFail(task, error)
            } else {
                when (body.data.status.lowercase()) {
                    "completed", "success" -> {
                        val resultUrl = body.data.resultUrl
                        if (resultUrl.isNullOrBlank()) {
                            val failedTask = task.copy(
                                status = ConvertTaskEntity.STATUS_FAILED,
                                errorCode = "EMPTY_RESULT_URL",
                                errorMessage = "转换完成但未返回结果地址",
                                updatedAt = System.currentTimeMillis()
                            )
                            convertTaskDao.update(failedTask)
                            TaskStatusResult.Failed(failedTask)
                        } else {
                            val localPath = downloadResultFile(task.taskId, task.targetFormat, resultUrl)?.absolutePath
                            val completedTask = task.copy(
                                status = ConvertTaskEntity.STATUS_COMPLETED,
                                progress = 100,
                                resultUrl = resultUrl,
                                localPath = localPath,
                                errorCode = null,
                                errorMessage = null,
                                updatedAt = System.currentTimeMillis()
                            )
                            convertTaskDao.update(completedTask)
                            TaskStatusResult.Completed(completedTask)
                        }
                    }
                    "failed", "error" -> {
                        val failedTask = task.copy(
                            status = ConvertTaskEntity.STATUS_FAILED,
                            errorCode = "REMOTE_FAILED",
                            errorMessage = body.data.error ?: "转换失败",
                            updatedAt = System.currentTimeMillis()
                        )
                        convertTaskDao.update(failedTask)
                        TaskStatusResult.Failed(failedTask)
                    }
                    else -> {
                        val processingTask = task.copy(
                            status = ConvertTaskEntity.STATUS_PROCESSING,
                            progress = body.data.progress ?: task.progress,
                            errorCode = null,
                            errorMessage = null,
                            updatedAt = System.currentTimeMillis()
                        )
                        convertTaskDao.update(processingTask)
                        TaskStatusResult.Processing(processingTask)
                    }
                }
            }
        } catch (e: Exception) {
            applyRetryOrFail(task, e)
        }
    }

    private suspend fun applyRetryOrFail(task: ConvertTaskEntity, error: Throwable): TaskStatusResult {
        val retryable = isRetryableError(error)
        val now = System.currentTimeMillis()
        if (retryable && task.retryCount < task.maxRetry) {
            val delayMs = computeRetryDelay(task.retryCount)
            val waitingTask = task.copy(
                status = ConvertTaskEntity.STATUS_RETRY_WAITING,
                retryCount = task.retryCount + 1,
                nextPollAt = now + delayMs,
                errorCode = "RETRYABLE",
                errorMessage = error.message,
                updatedAt = now
            )
            convertTaskDao.update(waitingTask)
            return TaskStatusResult.RetryWaiting(waitingTask, delayMs)
        }

        val failedTask = task.copy(
            status = ConvertTaskEntity.STATUS_FAILED,
            errorCode = if (retryable) "MAX_RETRY_EXCEEDED" else "NON_RETRYABLE",
            errorMessage = error.message ?: "转换失败",
            updatedAt = now
        )
        convertTaskDao.update(failedTask)
        return TaskStatusResult.Failed(failedTask)
    }

    private suspend fun downloadResultFile(taskId: String, targetFormat: String, resultUrl: String): File? {
        return withContext(Dispatchers.IO) {
            try {
                val finalUrl = if (ossManager.isPrivateOssUrl(resultUrl)) {
                    ossManager.generateSignedUrlWithAutoRefresh(resultUrl)
                } else {
                    resultUrl
                }
                val request = Request.Builder().url(finalUrl).build()
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val ext = when (targetFormat.lowercase()) {
                        "word" -> "docx"
                        "excel" -> "xlsx"
                        "pdf" -> "pdf"
                        else -> "bin"
                    }
                    val dir = File(context.cacheDir, "convert_results").apply {
                        if (!exists()) mkdirs()
                    }
                    val outFile = File(dir, "${taskId}_$targetFormat.$ext")
                    response.body?.byteStream()?.use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    outFile.takeIf { it.exists() && it.length() > 0 }
                }
            } catch (e: Exception) {
                Log.w(TAG, "downloadResultFile failed: taskId=$taskId, ${e.message}")
                null
            }
        }
    }

    private fun enqueueWorker(taskId: String, delayMs: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<ConvertTaskWorker>()
            .setInputData(workDataOf(ConvertTaskWorker.KEY_TASK_ID to taskId))
            .setConstraints(constraints)
            .setInitialDelay(maxOf(0L, delayMs), TimeUnit.MILLISECONDS)
            .addTag(ConvertTaskWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            uniqueWorkName(taskId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun uniqueWorkName(taskId: String): String = "convert_task_$taskId"

    private fun nextPollDelay(pollCount: Int): Long {
        val index = pollCount.coerceIn(0, POLL_INTERVALS.lastIndex)
        return POLL_INTERVALS[index]
    }

    private fun computeRetryDelay(retryCount: Int): Long {
        val exponent = retryCount.coerceAtMost(20)
        val base = (RETRY_BASE_MS * (1L shl exponent)).coerceAtMost(RETRY_MAX_MS)
        val jitter = (base * Random.nextDouble(0.0, 0.2)).toLong()
        return base + jitter
    }

    private fun isRetryableError(error: Throwable): Boolean {
        val root = unwrap(error)
        return when (root) {
            is SocketTimeoutException,
            is UnknownHostException,
            is ConnectException,
            is java.io.IOException -> true
            is TaskApiException -> {
                val http = root.httpCode ?: 0
                val api = root.apiCode ?: 0
                http == 429 || http in 500..599 || api == 429
            }
            is HttpException -> root.code() == 429 || root.code() in 500..599
            else -> {
                val msg = root.message?.lowercase().orEmpty()
                msg.contains("timeout") ||
                    msg.contains("rate limit") ||
                    msg.contains("too many requests") ||
                    msg.contains("connection")
            }
        }
    }

    private fun unwrap(error: Throwable): Throwable {
        var current = error
        while (current.cause != null && current.cause !== current) {
            current = current.cause!!
        }
        return current
    }

    private fun terminalStatuses(): Set<String> {
        return setOf(
            ConvertTaskEntity.STATUS_COMPLETED,
            ConvertTaskEntity.STATUS_FAILED,
            ConvertTaskEntity.STATUS_FAILED_TIMEOUT,
            ConvertTaskEntity.STATUS_CANCELED
        )
    }

    private suspend fun sendCompleteNotification(task: ConvertTaskEntity) {
        if (task.notificationSent) return
        if (!NotificationPermissionHelper.hasNotificationPermission(context)) return

        createNotificationChannelIfNeeded()

        val targetLabel = when (task.targetFormat.lowercase()) {
            "pdf" -> "PDF"
            "excel" -> "Excel"
            else -> "Word"
        }
        val contentIntent = Intent(context, DocumentConvertActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(DocumentConvertActivity.EXTRA_FORMAT, task.targetFormat)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            task.taskId.hashCode(),
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("转换已完成")
            .setContentText("$targetLabel 文件已就绪，点击查看")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        NotificationManagerCompat.from(context).notify(task.taskId.hashCode(), notification)
        convertTaskDao.updateNotificationSent(task.taskId, true)
    }

    private fun createNotificationChannelIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            NOTIFICATION_CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        )
        manager.createNotificationChannel(channel)
    }

    private class TaskApiException(
        val apiCode: Int? = null,
        val httpCode: Int? = null,
        message: String
    ) : Exception(message)
}
