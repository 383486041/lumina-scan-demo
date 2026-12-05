package com.example.lumiscan.core.manager

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.webkit.MimeTypeMap
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.CreateDocumentRequest
import com.example.lumiscan.data.remote.dto.CreateFromFilesFile
import com.example.lumiscan.data.remote.dto.CreateFromFilesRequest
import com.example.lumiscan.data.remote.dto.CreateFromFilesResponse
import com.example.lumiscan.data.remote.dto.CreatePageRequest
import com.example.lumiscan.data.remote.dto.DocumentDto
import com.example.lumiscan.data.remote.dto.ScanOptions
import com.example.lumiscan.data.remote.dto.ScanProcessRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * 文档上传状态追踪器
 * 对标iOS端的DocumentUploadTracker，管理文档从拍摄到上传完成的全流程状态
 */
class DocumentUploadTracker(
    private val context: Context,
    private val ossManager: OSSManager
) {
    companion object {
        private const val TAG = "DocumentUploadTracker"
    }

    /**
     * 上传状态枚举
     */
    enum class UploadState {
        IDLE,           // 空闲
        PREPARING,      // 准备中
        UPLOADING,      // 上传中
        PROCESSING,     // 处理中（增强/OCR等）
        CREATING_DOC,   // 创建文档中
        COMPLETED,      // 完成
        FAILED          // 失败
    }

    /**
     * 上传进度数据
     */
    data class UploadProgress(
        val currentPage: Int = 0,
        val totalPages: Int = 0,
        val pageProgress: Int = 0, // 0-100
        val overallProgress: Int = 0 // 0-100
    )

    /**
     * 增强后的图片数据
     */
    data class EnhancedImage(
        val pageIndex: Int,
        val originalPath: String,
        val enhancedUrl: String,
        val thumbnailUrl: String? = null
    )

    // 状态流
    private val _state = MutableStateFlow(UploadState.IDLE)
    val state: StateFlow<UploadState> = _state.asStateFlow()

    // 进度流
    private val _progress = MutableStateFlow(UploadProgress())
    val progress: StateFlow<UploadProgress> = _progress.asStateFlow()

    // 远程文档ID流
    private val _remoteDocumentId = MutableStateFlow<String?>(null)
    val remoteDocumentId: StateFlow<String?> = _remoteDocumentId.asStateFlow()

    // 增强后图片流
    private val _enhancedImages = MutableSharedFlow<EnhancedImage>(replay = 0)
    val enhancedImages: SharedFlow<EnhancedImage> = _enhancedImages.asSharedFlow()

    // 错误信息流
    private val _errorMessage = MutableSharedFlow<String>(replay = 0)
    val errorMessage: SharedFlow<String> = _errorMessage.asSharedFlow()

    // 上传的页面URL列表
    private val uploadedPageUrls = mutableListOf<String>()

    // 上传的缩略图URL列表
    private val uploadedThumbUrls = mutableListOf<String>()

    // 上传的文件大小（字节）
    private val uploadedFileSizes = mutableListOf<Long>()

    private var uploadJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /**
     * 开始处理文档上传
     * @param images 待上传的图片列表（本地路径或Bitmap）
     * @param documentName 文档名称
     * @param folderId 文件夹ID（可选）
     * @param alreadyEnhanced 是否已经增强过（PDF导入时为true）
     */
    fun startProcessing(
        images: List<Any>, // String path or Bitmap
        documentName: String,
        folderId: String? = null,
        alreadyEnhanced: Boolean = false
    ) {
        if (_state.value != UploadState.IDLE && _state.value != UploadState.FAILED) {
            Log.w(TAG, "Tracker is busy, current state: ${_state.value}")
            return
        }

        uploadJob?.cancel()
        uploadedPageUrls.clear()
        uploadedThumbUrls.clear()
        uploadedFileSizes.clear()

        uploadJob = scope.launch {
            try {
                _state.value = UploadState.PREPARING
                _progress.value = UploadProgress(totalPages = images.size)

                // 1. 上传所有图片到OSS
                _state.value = UploadState.UPLOADING
                val uploadSuccess = uploadImagesToOSS(images)
                if (!uploadSuccess) {
                    throw Exception("Failed to upload images to OSS")
                }

                // 2. 如果需要增强处理
                if (!alreadyEnhanced) {
                    _state.value = UploadState.PROCESSING
                    processEnhancement(images)
                }

                // 3. 创建远程文档
                _state.value = UploadState.CREATING_DOC
                val documentId = createRemoteDocument(documentName, folderId)
                if (documentId != null) {
                    _remoteDocumentId.value = documentId
                    _state.value = UploadState.COMPLETED
                    _progress.value = _progress.value.copy(overallProgress = 100)
                } else {
                    throw Exception("Failed to create remote document")
                }

            } catch (e: CancellationException) {
                Log.d(TAG, "Upload cancelled")
                _state.value = UploadState.IDLE
            } catch (e: Exception) {
                Log.e(TAG, "Upload failed", e)
                _state.value = UploadState.FAILED
                _errorMessage.emit(e.message ?: "Unknown error")
            }
        }
    }

    /**
     * 上传图片到OSS
     */
    private suspend fun uploadImagesToOSS(images: List<Any>): Boolean {
        val total = images.size

        for ((index, image) in images.withIndex()) {
            _progress.value = _progress.value.copy(
                currentPage = index + 1,
                pageProgress = 0,
                overallProgress = (index * 100) / total
            )

            val file = when (image) {
                is String -> File(image)
                is Bitmap -> saveBitmapToTemp(image, "page_$index")
                else -> null
            } ?: continue

            try {
                // 上传原图
                val result = ossManager.uploadFile(
                    localFilePath = file.absolutePath,
                    fileType = "image",
                    progressCallback = { progress ->
                        _progress.value = _progress.value.copy(pageProgress = progress)
                    }
                )

                if (result.isSuccess) {
                    val imageUrl = result.getOrThrow()
                    uploadedPageUrls.add(imageUrl)
                    uploadedFileSizes.add(file.length())

                    // 生成并上传缩略图
                    val thumbUrl = uploadThumbnail(file, index)
                    uploadedThumbUrls.add(thumbUrl ?: imageUrl)
                } else {
                    return false
                }

            } finally {
                // 清理临时Bitmap文件
                if (image is Bitmap) {
                    file.delete()
                }
            }
        }

        return uploadedPageUrls.size == total && uploadedFileSizes.size == total
    }

    /**
     * 上传缩略图
     */
    private suspend fun uploadThumbnail(_originalFile: File, _index: Int): String? {
        // 这里可以添加缩略图生成逻辑
        // 暂时返回原图URL
        return null
    }

    /**
     * 处理图片增强
     */
    private suspend fun processEnhancement(images: List<Any>) {
        val scanApi = RetrofitClient.getInstance().scanApi

        for ((index, imageUrl) in uploadedPageUrls.withIndex()) {
            try {
                val request = ScanProcessRequest(
                    imageUrl = imageUrl,
                    options = ScanOptions(
                        autoCorrect = true,
                        filter = "enhance"
                    )
                )

                val response = scanApi.processScan(request)
                if (response.isSuccessful && response.body()?.code == 0) {
                    val taskId = response.body()?.data?.data?.taskId ?: continue

                    // 轮询任务状态
                    val enhancedUrl = pollEnhancementTask(taskId)
                    if (enhancedUrl != null) {
                        _enhancedImages.emit(
                            EnhancedImage(
                                pageIndex = index,
                                originalPath = images.getOrNull(index)?.toString() ?: "",
                                enhancedUrl = enhancedUrl
                            )
                        )
                        // 更新上传的URL为增强后的URL
                        uploadedPageUrls[index] = enhancedUrl
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Enhancement failed for page $index", e)
            }
        }
    }

    /**
     * 轮询增强任务状态
     */
    private suspend fun pollEnhancementTask(taskId: String): String? {
        val scanApi = RetrofitClient.getInstance().scanApi

        repeat(20) {
            delay(1000)
            try {
                val response = scanApi.getScanTaskStatus(taskId)
                if (response.isSuccessful && response.body()?.code == 0) {
                    val data = response.body()?.data?.data
                    when (data?.status) {
                        "completed" -> return data.resultUrl
                        "failed" -> return null
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Poll enhancement task error", e)
            }
        }
        return null
    }

    /**
     * 创建远程文档
     */
    
/**
 * ??????
 */

/**
 * ??????
 */
private suspend fun createRemoteDocument(name: String, folderId: String?): String? {
    val documentApi = RetrofitClient.getInstance().documentApi
    val token = SessionManager.token(context) ?: return null
    val authHeader = "Bearer $token"

    val files = uploadedPageUrls.mapIndexed { index, imageUrl ->
        val size = uploadedFileSizes.getOrNull(index) ?: 0L

        CreateFromFilesFile(
            url = imageUrl,
            processedUrl = imageUrl,
            thumbnailUrl = imageUrl,
            width = null,
            height = null,
            fileSize = size,
            enhanceMode = "auto",
            pageNumber = index + 1,
            metadata = null,
            mimeType = resolveMimeType(imageUrl),
            type = "page"
        )
    }

    val request = CreateFromFilesRequest(
        docName = name,
        docType = "image",
        folderId = folderId?.toLongOrNull(),
        files = files
    )

    return try {
        val createResponse = documentApi.createDocumentFromFiles(authHeader, request)
        val response: retrofit2.Response<ApiResponse<out Any?>> = if (createResponse.code() == 404) {
            val fallbackPages = uploadedPageUrls.mapIndexed { idx, imageUrl ->
                CreatePageRequest(imageUrl = imageUrl, order = idx + 1)
            }
            val fallbackReq = CreateDocumentRequest(
                title = name,
                folderId = folderId?.toLongOrNull(),
                pages = fallbackPages
            )
            @Suppress("UNCHECKED_CAST")
            (documentApi.createDocument(authHeader, fallbackReq) as retrofit2.Response<ApiResponse<out Any?>>)
        } else {
            @Suppress("UNCHECKED_CAST")
            (createResponse as retrofit2.Response<ApiResponse<out Any?>>)
        }

        if (response.isSuccessful && (response.body()?.data != null || response.body()?.code == 0)) {
            val data = response.body()?.data
            return when (data) {
                is CreateFromFilesResponse -> data.documentId?.toString()
                is DocumentDto -> data.id.toString()
                else -> null
            }
        }
        null
    } catch (e: Exception) {
        Log.e(TAG, "Create document error", e)
        null
    }
    }

    private fun resolveMimeType(path: String): String {
        val cleanPath = path.substringBefore("?")
        val extension = cleanPath.substringAfterLast('.', "").lowercase(Locale.getDefault())
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "image/jpeg"
    }

    /**
     * 将Bitmap保存到临时文件
     */
    private fun saveBitmapToTemp(bitmap: Bitmap, name: String): File? {
        return try {
            val file = File(context.cacheDir, "${name}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            file
        } catch (e: Exception) {
            Log.e(TAG, "Save bitmap to temp error", e)
            null
        }
    }

    /**
     * 取消上传
     */
    fun cancel() {
        uploadJob?.cancel()
        uploadJob = null
        _state.value = UploadState.IDLE
        _progress.value = UploadProgress()
        uploadedPageUrls.clear()
        uploadedThumbUrls.clear()
        uploadedFileSizes.clear()
    }

    /**
     * 重试上传
     */
    fun retry(
        images: List<Any>,
        documentName: String,
        folderId: String? = null,
        alreadyEnhanced: Boolean = false
    ) {
        cancel()
        startProcessing(images, documentName, folderId, alreadyEnhanced)
    }

    /**
     * 获取上传的页面URL列表
     */
    fun getUploadedPageUrls(): List<String> = uploadedPageUrls.toList()

    /**
     * 获取上传的缩略图URL列表
     */
    fun getUploadedThumbUrls(): List<String> = uploadedThumbUrls.toList()

    /**
     * 清理资源
     */
    fun dispose() {
        uploadJob?.cancel()
        scope.cancel()
    }
}
