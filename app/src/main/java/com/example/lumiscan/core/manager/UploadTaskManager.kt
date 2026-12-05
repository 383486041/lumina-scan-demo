package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import android.webkit.MimeTypeMap
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.local.database.entity.UploadPartEntity
import com.example.lumiscan.data.local.database.entity.UploadTaskEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.api.UploadApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.io.File
import java.io.RandomAccessFile
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * 上传任务管理器（文件级 + 分片级断点续传）
 */
class UploadTaskManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "UploadTaskManager"

        const val MULTIPART_THRESHOLD = 10L * 1024L * 1024L // 10MB
        const val PART_SIZE = 5L * 1024L * 1024L // 5MB
        const val PART_PARALLELISM = 2
        const val FILE_PARALLELISM = 2
        const val MAX_RETRY = 8

        @Volatile
        private var instance: UploadTaskManager? = null

        fun getInstance(context: Context): UploadTaskManager {
            return instance ?: synchronized(this) {
                instance ?: UploadTaskManager(context.applicationContext).also { instance = it }
            }
        }
    }

    data class BatchState(
        val batchId: String,
        val totalCount: Int,
        val pendingCount: Int,
        val uploadingCount: Int,
        val retryWaitingCount: Int,
        val completedCount: Int,
        val failedCount: Int,
        val canceledCount: Int,
        val progress: Int,
        val files: List<FileState>
    ) {
        val isFinished: Boolean
            get() = totalCount > 0 && (completedCount + failedCount + canceledCount == totalCount)
    }

    data class FileState(
        val taskId: Long,
        val localFileId: Long?,
        val localPath: String,
        val status: String,
        val progress: Int,
        val retryCount: Int,
        val ossUrl: String?,
        val errorMessage: String?
    )

    private class UploadTaskException(
        val apiCode: Int? = null,
        val httpCode: Int? = null,
        message: String
    ) : Exception(message)

    private val database = AppDatabase.getDatabase(context)
    private val uploadTaskDao = database.uploadTaskDao()
    private val uploadPartDao = database.uploadPartDao()
    private val localFileDao = database.localFileDao()
    private val uploadApi = RetrofitClient.getInstance().uploadApi
    private val ossManager = OSSManager.getInstance(context)

    private val managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fileSemaphore = Semaphore(FILE_PARALLELISM)
    private val runningBatches = ConcurrentHashMap.newKeySet<String>()

    suspend fun enqueueBatchUpload(
        localFilePaths: List<String>,
        fileType: String = LocalFileEntity.TYPE_IMAGE
    ): String {
        require(localFilePaths.isNotEmpty()) { "上传文件列表不能为空" }

        val batchId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        localFilePaths.forEach { path ->
            val file = File(path)
            if (!file.exists() || !file.isFile) {
                val failedTask = UploadTaskEntity(
                    batchId = batchId,
                    localPath = path,
                    fileName = file.name.ifBlank { path.substringAfterLast(File.separator) },
                    fileSize = 0L,
                    mimeType = "application/octet-stream",
                    fileType = fileType,
                    status = UploadTaskEntity.STATUS_FAILED,
                    errorCode = "FILE_NOT_FOUND",
                    errorMessage = "文件不存在: $path",
                    createdAt = now,
                    updatedAt = now
                )
                uploadTaskDao.insert(failedTask)
                return@forEach
            }

            val mimeType = resolveMimeType(file)
            val localFileId = localFileDao.insert(
                LocalFileEntity(
                    localPath = file.absolutePath,
                    fileType = fileType,
                    fileSize = file.length(),
                    mimeType = mimeType,
                    uploadStatus = LocalFileEntity.STATUS_PENDING
                )
            )

            val isMultipart = file.length() > MULTIPART_THRESHOLD
            val totalParts = if (isMultipart) ceil(file.length().toDouble() / PART_SIZE.toDouble()).toInt() else 0

            val taskId = uploadTaskDao.insert(
                UploadTaskEntity(
                    batchId = batchId,
                    localFileId = localFileId,
                    localPath = file.absolutePath,
                    fileName = file.name,
                    fileSize = file.length(),
                    mimeType = mimeType,
                    fileType = fileType,
                    isMultipart = isMultipart,
                    partSize = if (isMultipart) PART_SIZE else 0L,
                    totalParts = totalParts,
                    maxRetry = MAX_RETRY,
                    createdAt = now,
                    updatedAt = now
                )
            )

            if (isMultipart && totalParts > 0) {
                uploadPartDao.insertAll(buildPartRows(taskId, file.length(), PART_SIZE, totalParts))
            }
        }

        resumeBatch(batchId)
        return batchId
    }

    fun observeBatch(batchId: String): Flow<BatchState> {
        return uploadTaskDao.observeByBatchId(batchId).map { tasks ->
            toBatchState(batchId, tasks)
        }
    }

    fun resumeBatch(batchId: String) {
        if (!runningBatches.add(batchId)) return
        managerScope.launch {
            try {
                processBatch(batchId)
            } catch (e: Exception) {
                Log.e(TAG, "processBatch failed: batchId=$batchId, ${e.message}", e)
            } finally {
                runningBatches.remove(batchId)
            }
        }
    }

    suspend fun resumePendingBatches() {
        val activeBatchIds = uploadTaskDao.getActiveBatchIds()
        activeBatchIds.forEach { batchId ->
            resumeBatch(batchId)
        }
    }

    suspend fun awaitBatchCompletion(batchId: String, timeoutMs: Long? = null): BatchState? {
        return if (timeoutMs == null) {
            observeBatch(batchId).first { it.isFinished }
        } else {
            withTimeoutOrNull(timeoutMs) {
                observeBatch(batchId).first { it.isFinished }
            }
        }
    }

    private suspend fun processBatch(batchId: String) {
        uploadTaskDao.resetUploadingToPending(batchId)
        uploadTaskDao.getByBatchId(batchId).forEach { task ->
            if (task.isMultipart) {
                uploadPartDao.resetUploadingToPending(task.id)
            }
        }

        val tasks = uploadTaskDao.getRunnableTasksByBatchId(batchId)
        coroutineScope {
            tasks.forEach { task ->
                launch {
                    fileSemaphore.withPermit {
                        processTask(task.id)
                    }
                }
            }
        }
    }

    private suspend fun processTask(taskId: Long) {
        while (true) {
            val currentTask = uploadTaskDao.getById(taskId) ?: return
            if (currentTask.status in terminalStatuses()) return

            val now = System.currentTimeMillis()
            if (currentTask.status == UploadTaskEntity.STATUS_RETRY_WAITING && currentTask.nextRetryAt > now) {
                delay(currentTask.nextRetryAt - now)
            }

            val uploadingTask = currentTask.copy(
                status = UploadTaskEntity.STATUS_UPLOADING,
                errorCode = null,
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            uploadTaskDao.update(uploadingTask)
            currentTask.localFileId?.let {
                localFileDao.updateUploadStatus(it, LocalFileEntity.STATUS_UPLOADING, currentTask.progress)
            }

            val result = runCatching {
                if (uploadingTask.isMultipart) {
                    uploadMultipartFile(uploadingTask)
                } else {
                    uploadSingleFile(uploadingTask)
                }
            }

            if (result.isSuccess) {
                val ossUrl = result.getOrThrow()
                val completedTask = uploadingTask.copy(
                    status = UploadTaskEntity.STATUS_COMPLETED,
                    progress = 100,
                    completedParts = uploadingTask.totalParts,
                    ossUrl = ossUrl,
                    updatedAt = System.currentTimeMillis()
                )
                uploadTaskDao.update(completedTask)
                completedTask.localFileId?.let { localFileDao.updateOssUrl(it, ossUrl) }
                return
            }

            val error = result.exceptionOrNull() ?: Exception("上传失败")
            val isRetryable = isRetryableUploadError(error)
            val nextRetryCount = uploadingTask.retryCount + 1
            if (isRetryable && nextRetryCount <= uploadingTask.maxRetry) {
                val delayMs = computeRetryDelayMillis(uploadingTask.retryCount)
                val retryTask = uploadingTask.copy(
                    status = UploadTaskEntity.STATUS_RETRY_WAITING,
                    retryCount = nextRetryCount,
                    nextRetryAt = System.currentTimeMillis() + delayMs,
                    errorCode = "RETRYABLE",
                    errorMessage = error.message,
                    updatedAt = System.currentTimeMillis()
                )
                uploadTaskDao.update(retryTask)
                delay(delayMs)
                continue
            }

            val failedTask = uploadingTask.copy(
                status = UploadTaskEntity.STATUS_FAILED,
                retryCount = min(nextRetryCount, uploadingTask.maxRetry),
                errorCode = if (isRetryable) "MAX_RETRY_EXCEEDED" else "NON_RETRYABLE",
                errorMessage = error.message,
                updatedAt = System.currentTimeMillis()
            )
            uploadTaskDao.update(failedTask)
            failedTask.localFileId?.let {
                localFileDao.updateError(it, error.message ?: "上传失败")
            }
            return
        }
    }

    private suspend fun uploadSingleFile(task: UploadTaskEntity): String {
        val result = ossManager.uploadFile(task.localPath, task.fileType)
        if (result.isSuccess) {
            return result.getOrThrow()
        }
        throw result.exceptionOrNull() ?: Exception("单文件上传失败")
    }

    private suspend fun uploadMultipartFile(task: UploadTaskEntity): String {
        val token = SessionManager.token(context) ?: throw UploadTaskException(message = "未登录")
        val authHeader = "Bearer $token"
        val file = File(task.localPath)
        if (!file.exists() || !file.isFile) {
            throw UploadTaskException(message = "文件不存在: ${task.localPath}")
        }

        var latestTask = task
        if (latestTask.uploadId.isNullOrBlank()) {
            val initResp = uploadApi.initChunkUpload(
                authHeader,
                UploadApi.InitChunkUploadRequest(
                    filename = file.name,
                    fileSize = file.length(),
                    chunkSize = PART_SIZE
                )
            )
            val initBody = initResp.body()
            if (!initResp.isSuccessful || initBody?.code != 0 || initBody.data == null) {
                throw UploadTaskException(
                    apiCode = initBody?.code,
                    httpCode = initResp.code(),
                    message = initBody?.message ?: "初始化分片上传失败"
                )
            }

            val uploadId = initBody.data.uploadId
            val serverPartCount = initBody.data.chunkCount
            latestTask = latestTask.copy(
                uploadId = uploadId,
                totalParts = serverPartCount,
                partSize = PART_SIZE,
                updatedAt = System.currentTimeMillis()
            )
            uploadTaskDao.update(latestTask)
            ensurePartRows(latestTask.id, file.length(), PART_SIZE, serverPartCount)
        }

        val uploadId = latestTask.uploadId ?: throw UploadTaskException(message = "uploadId 为空")
        uploadPartDao.resetUploadingToPending(latestTask.id)
        val pendingParts = uploadPartDao.getPendingParts(latestTask.id)
        val partSemaphore = Semaphore(PART_PARALLELISM)

        coroutineScope {
            pendingParts.forEach { part ->
                launch {
                    partSemaphore.withPermit {
                        uploadOnePart(authHeader, uploadId, latestTask, part)
                    }
                }
            }
        }

        val completeResp = uploadApi.completeChunkUpload(
            authHeader,
            UploadApi.CompleteChunkRequest(uploadId = uploadId)
        )
        val completeBody = completeResp.body()
        if (!completeResp.isSuccessful || completeBody?.code != 0 || completeBody.data == null) {
            throw UploadTaskException(
                apiCode = completeBody?.code,
                httpCode = completeResp.code(),
                message = completeBody?.message ?: "完成分片上传失败"
            )
        }
        return completeBody.data.fileUrl
    }

    private suspend fun uploadOnePart(
        authHeader: String,
        uploadId: String,
        task: UploadTaskEntity,
        part: UploadPartEntity
    ) {
        val uploadingPart = part.copy(
            status = UploadPartEntity.STATUS_UPLOADING,
            errorMessage = null,
            updatedAt = System.currentTimeMillis()
        )
        uploadPartDao.update(uploadingPart)

        try {
            val bytes = readPartBytes(task.localPath, part.startOffset, part.partSize)
            val uploadIdBody = uploadId.toRequestBody("text/plain".toMediaTypeOrNull())
            val indexBody = part.partIndex.toString().toRequestBody("text/plain".toMediaTypeOrNull())
            val partBody = MultipartBody.Part.createFormData(
                "file",
                "part_${part.partIndex}",
                bytes.toRequestBody("application/octet-stream".toMediaTypeOrNull())
            )

            val resp = uploadApi.uploadChunk(authHeader, uploadIdBody, indexBody, partBody)
            val body = resp.body()
            if (!resp.isSuccessful || body?.code != 0) {
                throw UploadTaskException(
                    apiCode = body?.code,
                    httpCode = resp.code(),
                    message = body?.message ?: "分片上传失败: index=${part.partIndex}"
                )
            }

            val completedPart = part.copy(
                status = UploadPartEntity.STATUS_COMPLETED,
                partEtag = resp.headers()["ETag"] ?: "part_${part.partIndex}",
                errorMessage = null,
                updatedAt = System.currentTimeMillis()
            )
            uploadPartDao.update(completedPart)

            val completedCount = uploadPartDao.countCompletedParts(task.id)
            val totalParts = max(task.totalParts, 1)
            val progress = ((completedCount * 100f) / totalParts.toFloat()).toInt().coerceIn(1, 99)
            val latestTask = uploadTaskDao.getById(task.id) ?: return
            uploadTaskDao.update(
                latestTask.copy(
                    completedParts = completedCount,
                    progress = progress,
                    updatedAt = System.currentTimeMillis()
                )
            )
        } catch (e: Exception) {
            val failedPart = part.copy(
                status = UploadPartEntity.STATUS_FAILED,
                errorMessage = e.message,
                updatedAt = System.currentTimeMillis()
            )
            uploadPartDao.update(failedPart)
            throw e
        }
    }

    private suspend fun ensurePartRows(taskId: Long, fileSize: Long, partSize: Long, totalParts: Int) {
        val existing = uploadPartDao.getByTaskId(taskId)
        if (existing.size == totalParts) return
        uploadPartDao.deleteByTaskId(taskId)
        uploadPartDao.insertAll(buildPartRows(taskId, fileSize, partSize, totalParts))
    }

    private fun buildPartRows(
        taskId: Long,
        fileSize: Long,
        partSize: Long,
        totalParts: Int
    ): List<UploadPartEntity> {
        return (0 until totalParts).map { index ->
            val start = index * partSize
            val endExclusive = min(fileSize, start + partSize)
            val size = max(0L, endExclusive - start)
            UploadPartEntity(
                taskId = taskId,
                partIndex = index,
                startOffset = start,
                endOffset = max(start, endExclusive - 1),
                partSize = size,
                status = UploadPartEntity.STATUS_PENDING
            )
        }
    }

    private fun readPartBytes(path: String, startOffset: Long, size: Long): ByteArray {
        RandomAccessFile(path, "r").use { raf ->
            raf.seek(startOffset)
            val bytes = ByteArray(size.toInt())
            raf.readFully(bytes)
            return bytes
        }
    }

    private fun toBatchState(batchId: String, tasks: List<UploadTaskEntity>): BatchState {
        val total = tasks.size
        val pending = tasks.count { it.status == UploadTaskEntity.STATUS_PENDING }
        val uploading = tasks.count { it.status == UploadTaskEntity.STATUS_UPLOADING }
        val retryWaiting = tasks.count { it.status == UploadTaskEntity.STATUS_RETRY_WAITING }
        val completed = tasks.count { it.status == UploadTaskEntity.STATUS_COMPLETED }
        val failed = tasks.count { it.status == UploadTaskEntity.STATUS_FAILED }
        val canceled = tasks.count { it.status == UploadTaskEntity.STATUS_CANCELED }
        val avgProgress = if (total <= 0) 0 else tasks.sumOf { it.progress } / total

        return BatchState(
            batchId = batchId,
            totalCount = total,
            pendingCount = pending,
            uploadingCount = uploading,
            retryWaitingCount = retryWaiting,
            completedCount = completed,
            failedCount = failed,
            canceledCount = canceled,
            progress = avgProgress,
            files = tasks.map {
                FileState(
                    taskId = it.id,
                    localFileId = it.localFileId,
                    localPath = it.localPath,
                    status = it.status,
                    progress = it.progress,
                    retryCount = it.retryCount,
                    ossUrl = it.ossUrl,
                    errorMessage = it.errorMessage
                )
            }
        )
    }

    private fun resolveMimeType(file: File): String {
        val extension = file.extension.lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
    }

    private fun computeRetryDelayMillis(retryCount: Int): Long {
        val exponent = retryCount.coerceAtMost(20)
        val base = (2000L * (1L shl exponent)).coerceAtMost(5 * 60 * 1000L)
        val jitter = (base * Random.nextDouble(0.0, 0.2)).toLong()
        return base + jitter
    }

    private fun isRetryableUploadError(error: Throwable): Boolean {
        val root = unwrap(error)
        return when (root) {
            is SocketTimeoutException,
            is UnknownHostException,
            is ConnectException -> true
            is java.io.IOException -> true
            is OSSException -> {
                root.errorType == OSSErrorType.NETWORK_ERROR || root.errorType == OSSErrorType.UPLOAD_FAILED
            }
            is UploadTaskException -> {
                val http = root.httpCode ?: 0
                val api = root.apiCode ?: 0
                http == 429 || http in 500..599 || api == 429
            }
            is HttpException -> {
                root.code() == 429 || root.code() in 500..599
            }
            else -> {
                val message = root.message?.lowercase().orEmpty()
                message.contains("timeout") ||
                    message.contains("rate limit") ||
                    message.contains("too many") ||
                    message.contains("connection")
            }
        }
    }

    private fun unwrap(error: Throwable): Throwable {
        var current: Throwable = error
        while (current.cause != null && current.cause !== current) {
            current = current.cause!!
        }
        return current
    }

    private fun terminalStatuses(): Set<String> {
        return setOf(
            UploadTaskEntity.STATUS_COMPLETED,
            UploadTaskEntity.STATUS_FAILED,
            UploadTaskEntity.STATUS_CANCELED
        )
    }
}
