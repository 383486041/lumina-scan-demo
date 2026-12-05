package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import android.webkit.MimeTypeMap
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.local.database.entity.UploadTaskEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.api.UploadApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 文件上传管理器
 * 统一管理文件上传流程：本地缓存 -> OSS上传 -> 后端通知
 */
class FileUploadManager(private val context: Context) {

    companion object {
        private const val TAG = "FileUploadManager"
        
        @Volatile
        private var instance: FileUploadManager? = null

        fun getInstance(context: Context): FileUploadManager {
            return instance ?: synchronized(this) {
                instance ?: FileUploadManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val ossManager = OSSManager.getInstance(context)
    private val uploadTaskManager = UploadTaskManager.getInstance(context)
    private val uploadApi = RetrofitClient.getInstance().uploadApi
    private val localFileDao = AppDatabase.getDatabase(context).localFileDao()

    /**
     * 上传单个文件
     * @param localFilePath 本地文件路径
     * @param fileType 文件类型
     * @param progressCallback 进度回调
     * @return 上传结果（包含文件记录ID和OSS URL）
     */
    suspend fun uploadFile(
        localFilePath: String,
        fileType: String = LocalFileEntity.TYPE_IMAGE,
        progressCallback: ((progress: Int) -> Unit)? = null
    ): Result<UploadResult> = withContext(Dispatchers.IO) {
        try {
            val file = File(localFilePath)
            if (!file.exists()) {
                return@withContext Result.failure(Exception("文件不存在: $localFilePath"))
            }

            // 1. 创建本地文件记录
            val fileEntity = LocalFileEntity(
                localPath = localFilePath,
                fileType = fileType,
                fileSize = file.length(),
                mimeType = getMimeType(file),
                uploadStatus = LocalFileEntity.STATUS_PENDING
            )
            val fileId = localFileDao.insert(fileEntity)
            Log.d(TAG, "Created local file record: id=$fileId, path=$localFilePath")

            try {
                // 2. 更新状态为上传中
                localFileDao.updateUploadStatus(fileId, LocalFileEntity.STATUS_UPLOADING, 0)

                // 3. 上传到OSS
                val ossResult = ossManager.uploadFile(
                    localFilePath = localFilePath,
                    fileType = fileType,
                    progressCallback = progressCallback
                )

                if (ossResult.isFailure) {
                    val error = ossResult.exceptionOrNull()
                    localFileDao.updateError(fileId, error?.message ?: "上传失败")
                    return@withContext Result.failure(error ?: Exception("上传失败"))
                }

                val ossUrl = ossResult.getOrThrow()
                Log.d(TAG, "File uploaded to OSS: $ossUrl")

                // 4. 更新本地记录
                localFileDao.updateOssUrl(fileId, ossUrl)

                Result.success(UploadResult(fileId, ossUrl, localFilePath))
            } catch (e: Exception) {
                // 上传失败，更新错误状态
                localFileDao.updateError(fileId, e.message ?: "未知错误")
                throw e
            }
        } catch (e: Exception) {
            Log.e(TAG, "Upload file failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量上传文件
     * @param localFilePaths 本地文件路径列表
     * @param fileType 文件类型
     * @param progressCallback 总体进度回调
     * @return 上传结果列表
     */
    suspend fun uploadFiles(
        localFilePaths: List<String>,
        fileType: String = LocalFileEntity.TYPE_IMAGE,
        progressCallback: ((current: Int, total: Int) -> Unit)? = null
    ): Result<List<UploadResult>> = withContext(Dispatchers.IO) {
        try {
            val batchId = enqueueBatchUpload(localFilePaths, fileType)
            val finalState = observeBatch(batchId)
                .onEach { state ->
                    val done = state.completedCount + state.failedCount + state.canceledCount
                    progressCallback?.invoke(done, state.totalCount)
                }
                .first { it.isFinished }

            progressCallback?.invoke(finalState.totalCount, finalState.totalCount)
            val successResults = finalState.files
                .filter { it.status == UploadTaskEntity.STATUS_COMPLETED && it.localFileId != null && !it.ossUrl.isNullOrBlank() }
                .map {
                    UploadResult(
                        fileId = it.localFileId!!,
                        ossUrl = it.ossUrl!!,
                        localPath = it.localPath
                    )
                }

            if (finalState.failedCount > 0 || finalState.canceledCount > 0) {
                Result.failure(
                    Exception(
                        "批量上传部分失败: completed=${finalState.completedCount}, failed=${finalState.failedCount}, canceled=${finalState.canceledCount}"
                    )
                )
            } else {
                Result.success(successResults)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Batch upload failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 入队批量上传任务（返回 batchId）
     */
    suspend fun enqueueBatchUpload(
        localFilePaths: List<String>,
        fileType: String = LocalFileEntity.TYPE_IMAGE
    ): String {
        return uploadTaskManager.enqueueBatchUpload(localFilePaths, fileType)
    }

    /**
     * 观察批次状态
     */
    fun observeBatch(batchId: String): Flow<UploadTaskManager.BatchState> {
        return uploadTaskManager.observeBatch(batchId)
    }

    /**
     * 恢复指定批次
     */
    fun resumeBatch(batchId: String) {
        uploadTaskManager.resumeBatch(batchId)
    }

    /**
     * 根据本地路径查询文件记录
     */
    suspend fun getFileByLocalPath(localPath: String): LocalFileEntity? {
        return withContext(Dispatchers.IO) {
            localFileDao.getByLocalPath(localPath)
        }
    }

    /**
     * 根据OSS URL查询文件记录
     */
    suspend fun getFileByOssUrl(ossUrl: String): LocalFileEntity? {
        return withContext(Dispatchers.IO) {
            localFileDao.getByOssUrl(ossUrl)
        }
    }

    /**
     * 关联文件到文档
     */
    suspend fun linkFilesToDocument(fileIds: List<Long>, documentId: Long) {
        withContext(Dispatchers.IO) {
            fileIds.forEach { fileId ->
                localFileDao.linkToDocument(fileId, documentId)
            }
        }
    }

    /**
     * 获取待上传的文件
     */
    suspend fun getPendingFiles(): List<LocalFileEntity> {
        return withContext(Dispatchers.IO) {
            localFileDao.getFilesByStatus(LocalFileEntity.STATUS_PENDING)
        }
    }

    /**
     * 获取上传失败的文件
     */
    suspend fun getFailedFiles(): List<LocalFileEntity> {
        return withContext(Dispatchers.IO) {
            localFileDao.getFailedFiles()
        }
    }

    /**
     * 重试上传失败的文件
     */
    suspend fun retryFailedUploads(): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val failedFiles = getFailedFiles()
            var successCount = 0
            
            failedFiles.forEach { file ->
                if (File(file.localPath).exists()) {
                    val result = uploadFile(file.localPath, file.fileType)
                    if (result.isSuccess) {
                        successCount++
                    }
                }
            }
            
            Result.success(successCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 清理旧的已完成记录（超过30天）
     */
    suspend fun cleanupOldRecords() {
        withContext(Dispatchers.IO) {
            val thirtyDaysAgo = System.currentTimeMillis() - (30 * 24 * 60 * 60 * 1000L)
            localFileDao.cleanupOldRecords(thirtyDaysAgo)
        }
    }

    /**
     * 通知后端上传完成（可选）
     */
    private suspend fun notifyUploadComplete(fileUrl: String, fileSize: Long, mimeType: String) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                Log.w(TAG, "No auth token, skip notifying backend")
                return
            }

            val request = UploadApi.UploadCompleteRequest(
                fileUrl = fileUrl,
                fileSize = fileSize,
                mimeType = mimeType
            )

            val response = uploadApi.notifyUploadComplete("Bearer $token", request)

            if (response.isSuccessful && response.body()?.code == 0) {
                Log.d(TAG, "Backend notified successfully")
            } else {
                Log.w(TAG, "Failed to notify backend: ${response.body()?.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to notify backend: ${e.message}", e)
            // 不抛出异常，因为这不是关键步骤
        }
    }

    /**
     * 获取文件MIME类型
     */
    private fun getMimeType(file: File): String {
        val extension = file.extension.lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) 
            ?: "application/octet-stream"
    }

    /**
     * 上传结果
     */
    data class UploadResult(
        val fileId: Long,
        val ossUrl: String,
        val localPath: String
    )
}

