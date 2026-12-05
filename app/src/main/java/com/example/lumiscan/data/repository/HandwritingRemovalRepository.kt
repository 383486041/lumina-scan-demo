package com.example.lumiscan.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.entity.PageEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.CreateFromFilesFile
import com.example.lumiscan.data.remote.dto.CreateFromFilesRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.lumiscan.data.service.DocumentService
import com.example.lumiscan.data.service.PageLimitException
import java.util.UUID

/**
 * 手写擦除文档仓库
 * 管理手写擦除文档的存储和云端同步
 */
class HandwritingRemovalRepository(context: Context) {

    companion object {
        private const val TAG = "HandwritingRemovalRepo"
        private const val HANDWRITING_DIR = "handwriting_removal"
        private const val DOC_TYPE = "handwriting_removal"
        private const val PROCESS_TYPE = "handwriting_removal"

        @Volatile
        private var instance: HandwritingRemovalRepository? = null

        fun getInstance(context: Context): HandwritingRemovalRepository {
            return instance ?: synchronized(this) {
                instance ?: HandwritingRemovalRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val database = AppDatabase.getDatabase(appContext)
    private val documentDao = database.documentDao()
    private val pageDao = database.pageDao()
    private val ossManager: OSSManager = OSSManager.getInstance(appContext)
    private val documentApi = RetrofitClient.getInstance().documentApi

    /**
     * 保存处理后的图片和原图到本地
     * @param processedBitmap 处理后的图片
     * @param originalBitmap 原图
     * @return 保存结果，包含处理后图片路径和原图路径
     */
    suspend fun saveToLocal(
        processedBitmap: Bitmap,
        originalBitmap: Bitmap
    ): Result<LocalSaveResult> = withContext(Dispatchers.IO) {
        try {
            val id = UUID.randomUUID().toString()
            val timestamp = System.currentTimeMillis()

            // 创建专属目录
            val handwritingDir = File(FileUtil.getDocumentsDir(appContext), HANDWRITING_DIR)
            val docDir = File(handwritingDir, id)
            if (!docDir.exists()) {
                docDir.mkdirs()
            }

            // 保存处理后的图片
            val processedFile = File(docDir, "processed_$timestamp.jpg")
            FileOutputStream(processedFile).use { outputStream ->
                processedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
            }

            // 保存原图
            val originalFile = File(docDir, "original_$timestamp.jpg")
            FileOutputStream(originalFile).use { outputStream ->
                originalBitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
            }

            Log.d(TAG, "手写擦除图片已保存到本地:")
            Log.d(TAG, "  - 处理后: ${processedFile.absolutePath}")
            Log.d(TAG, "  - 原图: ${originalFile.absolutePath}")

            Result.success(LocalSaveResult(
                processedPath = processedFile.absolutePath,
                originalPath = originalFile.absolutePath
            ))
        } catch (e: Exception) {
            Log.e(TAG, "保存手写擦除图片失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 保存手写擦除文档并上传到云端
     * @param processedBitmap 处理后的图片
     * @param originalBitmap 原图
     * @param title 文档标题（可选，默认自动生成）
     * @return 保存结果，包含文档ID
     */
    suspend fun saveAndUploadToCloud(
        processedBitmap: Bitmap,
        originalBitmap: Bitmap,
        title: String? = null
    ): Result<SaveResult> = withContext(Dispatchers.IO) {
        try {
            // 1. 先保存到本地
            val localResult = saveToLocal(processedBitmap, originalBitmap)
            val localSaveResult = localResult.getOrThrow()

            // 2. 生成标题
            val docTitle = title ?: generateTitle()

            // 3. 检查是否登录
            val token = SessionManager.token(appContext)
            if (token.isNullOrEmpty()) {
                // 未登录，仅保存本地
                Log.d(TAG, "用户未登录，仅保存到本地")
                return@withContext Result.success(SaveResult(
                    processedPath = localSaveResult.processedPath,
                    originalPath = localSaveResult.originalPath,
                    documentId = null,
                    documentTitle = docTitle,
                    isUploaded = false
                ))
            }

            // 4. 上传到云端
            val uploadResult = uploadToCloud(
                localSaveResult.processedPath,
                localSaveResult.originalPath,
                docTitle
            )

            if (uploadResult != null) {
                Log.d(TAG, "手写擦除文档已同步到云端: documentId=${uploadResult.documentId}, originalOssUrl=${uploadResult.originalOssUrl}")
                Result.success(SaveResult(
                    processedPath = localSaveResult.processedPath,
                    originalPath = localSaveResult.originalPath,
                    documentId = uploadResult.documentId.toString(),
                    documentTitle = docTitle,
                    isUploaded = true,
                    originalOssUrl = uploadResult.originalOssUrl
                ))
            } else {
                Log.e(TAG, "上传到云端失败，保留本地记录")
                Result.success(SaveResult(
                    processedPath = localSaveResult.processedPath,
                    originalPath = localSaveResult.originalPath,
                    documentId = null,
                    documentTitle = docTitle,
                    isUploaded = false
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "保存并上传手写擦除文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量保存并上传多页手写擦除文档
     * 一次性使用 create-from-files API 创建包含所有页面的文档
     * @param pages 页面列表，每个元素是 Pair<处理后Bitmap, 原图Bitmap>
     * @param title 文档标题（可选）
     * @return 保存结果，包含文档ID和所有原图的云端URL
     */
    suspend fun saveMultipleAndUploadToCloud(
        pages: List<Pair<Bitmap, Bitmap>>,
        title: String? = null
    ): Result<MultiPageSaveResult> = withContext(Dispatchers.IO) {
        try {
            if (pages.isEmpty()) {
                return@withContext Result.failure(Exception("页面列表不能为空"))
            }

            val docTitle = title ?: generateTitle()
            Log.d(TAG, "开始批量上传 ${pages.size} 页手写擦除文档: $docTitle")

            // 检查是否登录
            val token = SessionManager.token(appContext)
            if (token.isNullOrEmpty()) {
                Log.e(TAG, "用户未登录，无法上传到云端")
                return@withContext Result.failure(Exception("用户未登录"))
            }
            val authHeader = "Bearer $token"

            // 1. 保存所有图片到本地并上传到OSS
            val filesList = mutableListOf<CreateFromFilesFile>()
            val originalOssUrls = mutableListOf<String>()
            var totalFileSize = 0L

            for ((index, pair) in pages.withIndex()) {
                val (processedBitmap, originalBitmap) = pair
                Log.d(TAG, "处理第 ${index + 1}/${pages.size} 页...")

                // 保存到本地
                val localResult = saveToLocal(processedBitmap, originalBitmap)
                val localSaveResult = localResult.getOrThrow()

                // 上传处理后的图片到OSS
                val processedUploadResult = ossManager.uploadFile(
                    localFilePath = localSaveResult.processedPath,
                    fileType = "image"
                )
                if (processedUploadResult.isFailure) {
                    Log.e(TAG, "第 ${index + 1} 页处理后图片上传失败")
                    return@withContext Result.failure(Exception("第 ${index + 1} 页处理后图片上传失败"))
                }
                val processedOssUrl = processedUploadResult.getOrThrow()

                // 上传原图到OSS
                val originalUploadResult = ossManager.uploadFile(
                    localFilePath = localSaveResult.originalPath,
                    fileType = "image"
                )
                if (originalUploadResult.isFailure) {
                    Log.e(TAG, "第 ${index + 1} 页原图上传失败")
                    return@withContext Result.failure(Exception("第 ${index + 1} 页原图上传失败"))
                }
                val originalOssUrl = originalUploadResult.getOrThrow()
                originalOssUrls.add(originalOssUrl)

                val fileSize = File(localSaveResult.processedPath).length()
                totalFileSize += fileSize

                // 构建文件条目
                filesList.add(
                    CreateFromFilesFile(
                        url = processedOssUrl,
                        originalUrl = originalOssUrl,
                        processedUrl = processedOssUrl,
                        thumbnailUrl = processedOssUrl,
                        fileSize = fileSize,
                        mimeType = "image/jpeg",
                        processType = PROCESS_TYPE
                    )
                )
                Log.d(TAG, "第 ${index + 1} 页上传完成: processedUrl=$processedOssUrl, originalUrl=$originalOssUrl")
            }

            // 2. 调用 create-from-files API 一次性创建文档
            val request = CreateFromFilesRequest(
                docName = docTitle,
                docType = DOC_TYPE,
                folderId = null,
                files = filesList,
                mergeDisplay = false
            )

            Log.d(TAG, "调用 create-from-files API 创建 ${filesList.size} 页文档...")
            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.data != null) {
                val createResponse = response.body()?.data
                val documentId = createResponse?.documentId

                if (documentId != null) {
                    Log.d(TAG, "文档创建成功: documentId=$documentId")

                    // 3. 缓存到本地数据库
                    cacheMultipleDocumentToLocal(
                        documentId = documentId,
                        title = docTitle,
                        files = filesList,
                        originalUrls = originalOssUrls
                    )

                    Result.success(MultiPageSaveResult(
                        documentId = documentId.toString(),
                        documentTitle = docTitle,
                        originalOssUrls = originalOssUrls,
                        pageCount = pages.size
                    ))
                } else {
                    Log.e(TAG, "创建文档成功但未返回 documentId")
                    Result.failure(Exception("创建文档失败：未返回文档ID"))
                }
            } else {
                Log.e(TAG, "创建文档失败: ${response.code()} - ${response.message()}")
                Result.failure(Exception("创建文档失败: ${response.body()?.message ?: response.message()}"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "批量上传手写擦除文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 缓存多页文档到本地数据库
     */
    private suspend fun cacheMultipleDocumentToLocal(
        documentId: Long,
        title: String,
        files: List<CreateFromFilesFile>,
        originalUrls: List<String>
    ) {
        try {
            val now = System.currentTimeMillis()
            val docIdStr = documentId.toString()

            // 创建文档实体
            val documentEntity = DocumentEntity(
                id = docIdStr,
                cloudId = documentId,
                title = title,
                folderId = null,
                localFolderId = null,
                pageCount = files.size,
                createdAt = now,
                updatedAt = now,
                isFavorite = false,
                fileSize = files.sumOf { it.fileSize ?: 0L },
                docType = DOC_TYPE,
                thumbnailUrl = files.firstOrNull()?.url
            )

            documentDao.insertDocument(documentEntity)
            Log.d(TAG, "文档已缓存: id=$docIdStr, pageCount=${files.size}")

            // 创建页面实体
            files.forEachIndexed { index, file ->
                val pageEntity = PageEntity(
                    id = UUID.randomUUID().toString(),
                    cloudId = null,
                    documentId = docIdStr,
                    imagePath = file.url,
                    thumbPath = file.thumbnailUrl ?: file.url,
                    ossUrl = file.url,
                    order = index + 1,
                    isDownloaded = false,
                    originalImagePath = originalUrls.getOrNull(index)
                )
                pageDao.insertPage(pageEntity)
                Log.d(TAG, "页面 ${index + 1} 已缓存: originalImagePath=${pageEntity.originalImagePath}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "缓存多页文档到本地失败: ${e.message}", e)
        }
    }

    /**
     * 上传结果（内部使用）
     */
    private data class UploadResult(
        val documentId: Long,
        val originalOssUrl: String
    )

    /**
     * 上传手写擦除文档到云端
     */
    private suspend fun uploadToCloud(
        processedPath: String,
        originalPath: String,
        title: String
    ): UploadResult? {
        val token = SessionManager.token(appContext) ?: return null
        val authHeader = "Bearer $token"

        try {
            val processedFile = File(processedPath)
            val originalFile = File(originalPath)

            if (!processedFile.exists() || !originalFile.exists()) {
                Log.e(TAG, "本地文件不存在")
                return null
            }

            // 1. 上传处理后的图片到OSS
            val processedUploadResult = ossManager.uploadFile(
                localFilePath = processedPath,
                fileType = "image"
            )
            if (processedUploadResult.isFailure) {
                Log.e(TAG, "上传处理后图片到OSS失败")
                return null
            }
            val processedOssUrl = processedUploadResult.getOrThrow()

            // 2. 上传原图到OSS
            val originalUploadResult = ossManager.uploadFile(
                localFilePath = originalPath,
                fileType = "image"
            )
            if (originalUploadResult.isFailure) {
                Log.e(TAG, "上传原图到OSS失败")
                return null
            }
            val originalOssUrl = originalUploadResult.getOrThrow()

            val fileSize = processedFile.length()

            // 3. 构建创建文档请求
            val files = listOf(
                CreateFromFilesFile(
                    url = processedOssUrl,
                    originalUrl = originalOssUrl,
                    processedUrl = processedOssUrl,
                    thumbnailUrl = processedOssUrl,
                    fileSize = fileSize,
                    mimeType = "image/jpeg",
                    processType = PROCESS_TYPE
                )
            )

            val request = CreateFromFilesRequest(
                docName = title,
                docType = DOC_TYPE,
                folderId = null,
                files = files,
                mergeDisplay = false
            )

            // 4. 调用API创建文档
            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.data != null) {
                val createResponse = response.body()?.data
                val documentId = createResponse?.documentId

                if (documentId != null && createResponse != null) {
                    // 5. 缓存文档到本地数据库
                    cacheDocumentToLocal(
                        documentId,
                        title,
                        processedOssUrl,
                        originalOssUrl,
                        fileSize
                    )
                    return UploadResult(documentId, originalOssUrl)
                }

                return null
            } else {
                Log.e(TAG, "创建云端文档失败: ${response.code()} - ${response.message()}")
                return null
            }
        } catch (e: Exception) {
            Log.e(TAG, "上传到云端异常: ${e.message}", e)
            return null
        }
    }

    /**
     * 缓存文档到本地数据库
     */
    private suspend fun cacheDocumentToLocal(
        documentId: Long,
        title: String,
        processedOssUrl: String,
        originalOssUrl: String,
        fileSize: Long
    ) {
        try {
            val now = System.currentTimeMillis()
            val docIdStr = documentId.toString()

            Log.d(TAG, "开始缓存文档到本地数据库:")
            Log.d(TAG, "   - documentId: $documentId")
            Log.d(TAG, "   - title: $title")
            Log.d(TAG, "   - processedOssUrl: $processedOssUrl")
            Log.d(TAG, "   - originalOssUrl: $originalOssUrl")
            Log.d(TAG, "   - docType: $DOC_TYPE")

            // 创建文档实体
            val documentEntity = DocumentEntity(
                id = docIdStr,
                cloudId = documentId,
                title = title,
                folderId = null,
                localFolderId = null,
                pageCount = 1,
                createdAt = now,
                updatedAt = now,
                isFavorite = false,
                fileSize = fileSize,
                docType = DOC_TYPE,
                thumbnailUrl = processedOssUrl
            )

            // 创建页面实体（包含原图路径）
            val pageEntity = PageEntity(
                id = UUID.randomUUID().toString(),
                cloudId = null,
                documentId = docIdStr,
                imagePath = processedOssUrl,  // 使用处理后的图片作为主路径
                thumbPath = processedOssUrl,
                ossUrl = processedOssUrl,
                order = 1,
                isDownloaded = false,
                originalImagePath = originalOssUrl  // 保存原图路径
            )

            Log.d(TAG, "插入文档实体: ${documentEntity.id}, docType=${documentEntity.docType}")
            documentDao.insertDocument(documentEntity)

            Log.d(TAG, "插入页面实体: ${pageEntity.id}, originalImagePath=${pageEntity.originalImagePath}")
            pageDao.insertPage(pageEntity)

            // 验证插入是否成功
            val savedDoc = documentDao.getDocumentById(docIdStr)
            if (savedDoc != null) {
                Log.d(TAG, "文档插入成功: id=${savedDoc.id}, title=${savedDoc.title}, docType=${savedDoc.docType}")
            } else {
                Log.e(TAG, "文档插入失败：无法从数据库读取")
            }

            Log.d(TAG, "文档已缓存到本地数据库: documentId=$documentId")
        } catch (e: Exception) {
            Log.e(TAG, "缓存文档到本地失败: ${e.message}", e)
        }
    }

    /**
     * 向现有文档添加手写擦除页面
     * @param documentId 文档ID
     * @param processedBitmap 处理后的图片
     * @param originalBitmap 原图
     * @return 保存结果
     */
    suspend fun addPageToDocument(
        documentId: String,
        processedBitmap: Bitmap,
        originalBitmap: Bitmap
    ): Result<AddPageResult> = withContext(Dispatchers.IO) {
        try {
            // 1. 先保存到本地
            val localResult = saveToLocal(processedBitmap, originalBitmap)
            val localSaveResult = localResult.getOrThrow()

            // 2. 检查是否登录
            val token = SessionManager.token(appContext)
            if (token.isNullOrEmpty()) {
                Log.e(TAG, "用户未登录，无法添加页面到云端文档")
                return@withContext Result.failure(Exception("用户未登录"))
            }

            // 3. 上传图片到 OSS
            val processedUploadResult = ossManager.uploadFile(
                localFilePath = localSaveResult.processedPath,
                fileType = "image"
            )
            if (processedUploadResult.isFailure) {
                Log.e(TAG, "上传处理后图片到OSS失败")
                return@withContext Result.failure(Exception("上传处理后图片失败"))
            }
            val processedOssUrl = processedUploadResult.getOrThrow()

            val originalUploadResult = ossManager.uploadFile(
                localFilePath = localSaveResult.originalPath,
                fileType = "image"
            )
            if (originalUploadResult.isFailure) {
                Log.e(TAG, "上传原图到OSS失败")
                return@withContext Result.failure(Exception("上传原图失败"))
            }
            val originalOssUrl = originalUploadResult.getOrThrow()

            // 4. 获取当前页面数量以确定新页面的顺序
            val existingDoc = documentDao.getDocumentById(documentId)
            Log.d(TAG, "addPageToDocument: 查询文档 documentId=$documentId, existingDoc=${existingDoc != null}")
            val newOrder = (existingDoc?.pageCount ?: 0) + 1

            // 检查页数限制
            if (newOrder > DocumentService.MAX_PAGES_PER_DOCUMENT) {
                return@withContext Result.failure(
                    PageLimitException()
                )
            }

            // 5. 调用 API 添加页面到文档
            val authHeader = "Bearer $token"
            val fileSize = File(localSaveResult.processedPath).length()
            val addPageRequest = com.example.lumiscan.data.remote.dto.CreatePageRequest(
                imageUrl = processedOssUrl,        // url - 主图片
                order = -1,                        // position - 添加到末尾
                originalImageUrl = originalOssUrl, // originalUrl - 原图
                processedUrl = processedOssUrl,    // processedUrl - 处理后图片
                thumbnailUrl = processedOssUrl,    // thumbnailUrl - 缩略图
                processType = PROCESS_TYPE,
                fileSize = fileSize,
                mimeType = "image/jpeg"
            )
            Log.d(TAG, "addPageToDocument: 请求参数 url=$processedOssUrl, originalUrl=$originalOssUrl")

            val response = documentApi.addPage(authHeader, documentId, addPageRequest)

            if (response.isSuccessful && response.body()?.code == 0) {
                val newPageId = response.body()?.data?.data?.pageId
                Log.d(TAG, "成功向文档 $documentId 添加页面，pageId: $newPageId")

                // 6. 更新本地数据库（无论 existingDoc 是否为空都要存储页面）
                val pageEntity = PageEntity(
                    id = newPageId?.toString() ?: UUID.randomUUID().toString(),
                    cloudId = newPageId,
                    documentId = documentId,
                    imagePath = processedOssUrl,
                    thumbPath = processedOssUrl,
                    ossUrl = processedOssUrl,
                    order = newOrder,
                    isDownloaded = false,
                    originalImagePath = originalOssUrl
                )

                if (existingDoc != null) {
                    documentDao.updateDocument(existingDoc.copy(
                        pageCount = newOrder,
                        updatedAt = System.currentTimeMillis()
                    ))
                } else {
                    Log.w(TAG, "addPageToDocument: 本地数据库未找到文档 $documentId，但仍保存页面")
                }

                // 始终保存页面到本地数据库
                pageDao.insertPage(pageEntity)
                Log.d(TAG, "addPageToDocument: 页面已保存到本地数据库, id=${pageEntity.id}, documentId=${pageEntity.documentId}, originalImagePath=${pageEntity.originalImagePath}")

                Result.success(AddPageResult(
                    processedPath = localSaveResult.processedPath,
                    processedOssUrl = processedOssUrl,
                    originalOssUrl = originalOssUrl
                ))
            } else {
                Log.e(TAG, "添加页面到文档失败: ${response.code()} - ${response.body()?.message}")
                Result.failure(Exception("添加页面失败: ${response.body()?.message}"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "添加页面到文档异常: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 生成默认文档标题
     */
    private fun generateTitle(): String {
        val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        return "试卷擦除_${dateFormat.format(Date())}"
    }

    /**
     * 本地保存结果
     */
    data class LocalSaveResult(
        val processedPath: String,
        val originalPath: String
    )

    /**
     * 保存结果
     */
    data class SaveResult(
        val processedPath: String,
        val originalPath: String,
        val documentId: String?,
        val documentTitle: String,
        val isUploaded: Boolean,
        val originalOssUrl: String? = null  // 原图的云端URL
    )

    /**
     * 多页保存结果
     */
    data class MultiPageSaveResult(
        val documentId: String,
        val documentTitle: String,
        val originalOssUrls: List<String>,  // 所有原图的云端URL
        val pageCount: Int
    )

    /**
     * 添加页面结果
     */
    data class AddPageResult(
        val processedPath: String,
        val processedOssUrl: String,
        val originalOssUrl: String
    )
}
