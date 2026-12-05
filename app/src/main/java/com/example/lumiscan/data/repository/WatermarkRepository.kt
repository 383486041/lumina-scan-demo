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
import com.example.lumiscan.data.remote.dto.CreatePageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 去水印文档仓库
 * 管理去水印文档的存储和云端同步
 */
class WatermarkRepository(context: Context) {

    companion object {
        private const val TAG = "WatermarkRepository"
        private const val WATERMARK_DIR = "watermark_removal"
        private const val DOC_TYPE = "watermark_removal"

        @Volatile
        private var instance: WatermarkRepository? = null

        fun getInstance(context: Context): WatermarkRepository {
            return instance ?: synchronized(this) {
                instance ?: WatermarkRepository(context.applicationContext).also { instance = it }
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
     * 保存去水印后的图片到本地
     * @param bitmap 去水印后的图片
     * @return 保存的文件路径
     */
    suspend fun saveToLocal(bitmap: Bitmap): Result<String> = withContext(Dispatchers.IO) {
        try {
            val id = UUID.randomUUID().toString()
            val timestamp = System.currentTimeMillis()

            // 创建专属目录
            val watermarkDir = File(FileUtil.getDocumentsDir(appContext), WATERMARK_DIR)
            val docDir = File(watermarkDir, id)
            if (!docDir.exists()) {
                docDir.mkdirs()
            }

            // 保存图片
            val imageFile = File(docDir, "watermark_removed_$timestamp.jpg")
            FileOutputStream(imageFile).use { outputStream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
            }

            Log.d(TAG, "去水印图片已保存到本地: ${imageFile.absolutePath}")
            Result.success(imageFile.absolutePath)
        } catch (e: Exception) {
            Log.e(TAG, "保存去水印图片失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 保存去水印文档并上传到云端（包含原图和处理后的图片）
     * @param originalImagePath 原始图片本地路径
     * @param processedBitmap 去水印后的图片
     * @param title 文档标题（可选，默认自动生成）
     * @return 保存结果，包含文档ID
     */
    suspend fun saveWithOriginalAndProcessed(
        originalImagePath: String,
        processedBitmap: Bitmap,
        title: String? = null
    ): Result<SaveResult> = withContext(Dispatchers.IO) {
        try {
            // 1. 保存处理后的图片到本地
            val localResult = saveToLocal(processedBitmap)
            val processedLocalPath = localResult.getOrThrow()

            // 2. 生成标题
            val docTitle = title ?: generateTitle()

            // 3. 检查是否登录
            val token = SessionManager.token(appContext)
            if (token.isNullOrEmpty()) {
                Log.d(TAG, "用户未登录，仅保存到本地")
                return@withContext Result.success(SaveResult(
                    localPath = processedLocalPath,
                    documentId = null,
                    isUploaded = false
                ))
            }

            val authHeader = "Bearer $token"

            // 4. 上传原图到 OSS
            Log.d(TAG, "📤 上传原图到 OSS...")
            val originalUploadResult = ossManager.uploadFile(
                localFilePath = originalImagePath,
                fileType = "image"
            )
            if (originalUploadResult.isFailure) {
                Log.e(TAG, "上传原图到OSS失败")
                return@withContext Result.success(SaveResult(
                    localPath = processedLocalPath,
                    documentId = null,
                    isUploaded = false
                ))
            }
            val originalOssUrl = originalUploadResult.getOrThrow()
            Log.d(TAG, "✅ 原图上传成功: $originalOssUrl")

            // 5. 上传处理后的图片到 OSS
            Log.d(TAG, "📤 上传处理后的图片到 OSS...")
            val processedUploadResult = ossManager.uploadFile(
                localFilePath = processedLocalPath,
                fileType = "image"
            )
            if (processedUploadResult.isFailure) {
                Log.e(TAG, "上传处理后的图片到OSS失败")
                return@withContext Result.success(SaveResult(
                    localPath = processedLocalPath,
                    documentId = null,
                    isUploaded = false
                ))
            }
            val processedOssUrl = processedUploadResult.getOrThrow()
            Log.d(TAG, "✅ 处理后的图片上传成功: $processedOssUrl")

            val fileSize = File(processedLocalPath).length()

            // 6. 构建创建文档请求（包含原图和处理后的图片）
            val files = listOf(
                CreateFromFilesFile(
                    url = processedOssUrl,           // 主 URL 使用处理后的图片
                    originalUrl = originalOssUrl,    // 原图 URL
                    processedUrl = processedOssUrl,  // 处理后的图片 URL
                    thumbnailUrl = processedOssUrl,  // 缩略图使用处理后的
                    fileSize = fileSize,
                    mimeType = "image/jpeg",
                    processType = "watermark_removal",
                    metadata = null
                )
            )

            val request = CreateFromFilesRequest(
                docName = docTitle,
                docType = DOC_TYPE,
                folderId = null,
                files = files,
                mergeDisplay = false
            )

            // 7. 调用 API 创建文档
            Log.d(TAG, "📤 创建云端文档...")
            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.data != null) {
                val createResponse = response.body()?.data
                val documentId = createResponse?.documentId

                if (documentId != null) {
                    // 8. 缓存文档到本地数据库
                    cacheDocumentToLocal(documentId, docTitle, processedLocalPath, processedOssUrl, fileSize)
                    Log.d(TAG, "✅ 去水印文档已同步到云端: documentId=$documentId")
                    return@withContext Result.success(SaveResult(
                        localPath = processedLocalPath,
                        documentId = documentId.toString(),
                        isUploaded = true
                    ))
                }
            }

            Log.e(TAG, "创建云端文档失败: ${response.code()} - ${response.message()}")
            Result.success(SaveResult(
                localPath = processedLocalPath,
                documentId = null,
                isUploaded = false
            ))
        } catch (e: Exception) {
            Log.e(TAG, "保存并上传去水印文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 保存去水印文档并上传到云端（仅处理后的图片，无原图）
     * @param bitmap 去水印后的图片
     * @param title 文档标题（可选，默认自动生成）
     * @return 保存结果，包含文档ID
     */
    suspend fun saveAndUploadToCloud(
        bitmap: Bitmap,
        title: String? = null
    ): Result<SaveResult> = withContext(Dispatchers.IO) {
        try {
            // 1. 先保存到本地
            val localResult = saveToLocal(bitmap)
            val localPath = localResult.getOrThrow()

            // 2. 生成标题
            val docTitle = title ?: generateTitle()

            // 3. 检查是否登录
            val token = SessionManager.token(appContext)
            if (token.isNullOrEmpty()) {
                // 未登录，仅保存本地
                Log.d(TAG, "用户未登录，仅保存到本地")
                return@withContext Result.success(SaveResult(
                    localPath = localPath,
                    documentId = null,
                    isUploaded = false
                ))
            }

            // 4. 上传到云端
            val documentId = uploadToCloud(localPath, docTitle)

            if (documentId != null) {
                Log.d(TAG, "去水印文档已同步到云端: documentId=$documentId")
                Result.success(SaveResult(
                    localPath = localPath,
                    documentId = documentId.toString(),
                    isUploaded = true
                ))
            } else {
                Log.e(TAG, "上传到云端失败，保留本地记录")
                Result.success(SaveResult(
                    localPath = localPath,
                    documentId = null,
                    isUploaded = false
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "保存并上传去水印文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 上传去水印文档到云端
     */
    private suspend fun uploadToCloud(localPath: String, title: String): Long? {
        val token = SessionManager.token(appContext) ?: return null
        val authHeader = "Bearer $token"

        try {
            val file = File(localPath)
            if (!file.exists()) {
                Log.e(TAG, "本地文件不存在: $localPath")
                return null
            }

            // 1. 上传图片到OSS
            val uploadResult = ossManager.uploadFile(
                localFilePath = localPath,
                fileType = "image"
            )

            if (uploadResult.isFailure) {
                Log.e(TAG, "上传图片到OSS失败")
                return null
            }

            val imageUrl = uploadResult.getOrThrow()
            val fileSize = file.length()

            // 2. 构建创建文档请求
            val files = listOf(
                CreateFromFilesFile(
                    url = imageUrl,
                    processedUrl = imageUrl,
                    thumbnailUrl = imageUrl,
                    fileSize = fileSize,
                    mimeType = "image/jpeg",
                    metadata = null
                )
            )

            val request = CreateFromFilesRequest(
                docName = title,
                docType = DOC_TYPE,
                folderId = null,
                files = files,
                mergeDisplay = false
            )

            // 3. 调用API创建文档
            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.data != null) {
                val createResponse = response.body()?.data
                val documentId = createResponse?.documentId

                if (documentId != null && createResponse != null) {
                    // 4. 缓存文档到本地数据库
                    cacheDocumentToLocal(documentId, title, localPath, imageUrl, fileSize)
                }

                return documentId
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
        localPath: String,
        ossUrl: String,
        fileSize: Long
    ) {
        try {
            val now = System.currentTimeMillis()
            val docIdStr = documentId.toString()

            Log.d(TAG, "🔧 开始缓存文档到本地数据库:")
            Log.d(TAG, "   - documentId: $documentId")
            Log.d(TAG, "   - docIdStr: $docIdStr")
            Log.d(TAG, "   - title: $title")
            Log.d(TAG, "   - localPath: $localPath")
            Log.d(TAG, "   - ossUrl: $ossUrl")
            Log.d(TAG, "   - fileSize: $fileSize")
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
                thumbnailUrl = ossUrl
            )

            // 创建页面实体
            val pageEntity = PageEntity(
                id = UUID.randomUUID().toString(),
                cloudId = null,
                documentId = docIdStr,
                imagePath = ossUrl,  // 使用 OSS URL 作为主路径，方便加载
                thumbPath = ossUrl,
                ossUrl = ossUrl,
                order = 1,
                isDownloaded = false  // 标记为未下载，因为使用的是远程 URL
            )

            Log.d(TAG, "📝 插入文档实体: ${documentEntity.id}, docType=${documentEntity.docType}")
            documentDao.insertDocument(documentEntity)

            Log.d(TAG, "📝 插入页面实体: ${pageEntity.id}, documentId=${pageEntity.documentId}")
            pageDao.insertPage(pageEntity)

            // 验证插入是否成功
            val savedDoc = documentDao.getDocumentById(docIdStr)
            if (savedDoc != null) {
                Log.d(TAG, "✅ 文档插入成功验证: id=${savedDoc.id}, title=${savedDoc.title}, docType=${savedDoc.docType}, isDeleted=${savedDoc.isDeleted}")
            } else {
                Log.e(TAG, "❌ 文档插入失败：无法从数据库读取")
            }

            // 验证页面插入
            val savedPages = pageDao.getPagesByDocumentOnce(docIdStr)
            Log.d(TAG, "✅ 页面插入验证: 共 ${savedPages.size} 个页面")
            savedPages.forEach { page ->
                Log.d(TAG, "   - pageId=${page.id}, documentId=${page.documentId}, imagePath=${page.imagePath}")
            }

            Log.d(TAG, "✅ 文档已缓存到本地数据库: documentId=$documentId")
        } catch (e: Exception) {
            Log.e(TAG, "❌ 缓存文档到本地失败: ${e.message}", e)
        }
    }

    /**
     * 生成默认文档标题
     */
    private fun generateTitle(): String {
        val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        return "去水印_${dateFormat.format(Date())}"
    }

    /**
     * 上传原始图片到云端（不进行去水印处理）
     * @param imagePath 原始图片本地路径
     * @param title 文档标题（可选，默认自动生成）
     * @return 上传结果，包含 documentId 和 pageId
     */
    suspend fun uploadOriginalImage(
        imagePath: String,
        title: String? = null
    ): Result<UploadResult> = withContext(Dispatchers.IO) {
        try {
            // 1. 生成标题
            val docTitle = title ?: generateTitle()

            // 2. 检查是否登录
            val token = SessionManager.token(appContext)
            if (token.isNullOrEmpty()) {
                Log.d(TAG, "用户未登录，无法上传到云端")
                return@withContext Result.failure(Exception("用户未登录"))
            }

            val authHeader = "Bearer $token"
            val file = File(imagePath)
            if (!file.exists()) {
                return@withContext Result.failure(Exception("文件不存在: $imagePath"))
            }

            // 3. 上传图片到 OSS
            val uploadResult = ossManager.uploadFile(
                localFilePath = imagePath,
                fileType = "image"
            )

            if (uploadResult.isFailure) {
                Log.e(TAG, "上传图片到OSS失败")
                return@withContext Result.failure(uploadResult.exceptionOrNull() ?: Exception("上传OSS失败"))
            }

            val imageUrl = uploadResult.getOrThrow()
            val fileSize = file.length()

            Log.d(TAG, "原始图片已上传到OSS: $imageUrl")

            // 4. 创建云端文档（原图作为 originalUrl，暂时也作为主 url）
            val files = listOf(
                CreateFromFilesFile(
                    url = imageUrl,
                    originalUrl = imageUrl,  // 原始图片 URL
                    processedUrl = null,     // 尚未处理，暂不设置
                    thumbnailUrl = imageUrl,
                    fileSize = fileSize,
                    mimeType = "image/jpeg",
                    processType = "watermark_removal",  // 标记处理类型
                    metadata = null
                )
            )

            val request = CreateFromFilesRequest(
                docName = docTitle,
                docType = DOC_TYPE,
                folderId = null,
                files = files,
                mergeDisplay = false
            )

            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.data != null) {
                val createResponse = response.body()?.data
                val documentId = createResponse?.documentId

                if (documentId != null) {
                    // 获取 pageId
                    val pageId = createResponse.data?.pages?.firstOrNull()?.id

                    // 缓存到本地数据库
                    cacheDocumentToLocal(documentId, docTitle, imagePath, imageUrl, fileSize)

                    Log.d(TAG, "原始图片文档已创建: documentId=$documentId, pageId=$pageId")
                    return@withContext Result.success(UploadResult(
                        documentId = documentId,
                        pageId = pageId,
                        ossUrl = imageUrl,
                        localPath = imagePath
                    ))
                }
            }

            Log.e(TAG, "创建云端文档失败: ${response.code()} - ${response.message()}")
            Result.failure(Exception("创建云端文档失败"))
        } catch (e: Exception) {
            Log.e(TAG, "上传原始图片失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 更新文档页面图片（去水印后更新）
     * 策略：删除云端旧文档，使用 create-from-files 重新创建（正确设置 originalUrl 和 processedUrl）
     *
     * @param documentId 云端文档ID
     * @param pageId 页面ID（未使用，保留兼容）
     * @param bitmap 去水印后的图片
     * @param originalImageUrl 原始图片的 OSS URL（可选）
     * @return 更新结果
     */
    suspend fun updatePageImage(
        documentId: Long,
        pageId: Long?,
        bitmap: Bitmap,
        originalImageUrl: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(appContext)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("用户未登录"))
            }

            val authHeader = "Bearer $token"

            // 1. 获取旧文档信息（获取原图 URL 和标题）
            val docIdStr = documentId.toString()
            Log.d(TAG, "🔍 查找文档: docIdStr=$docIdStr, documentId=$documentId")

            val docById = documentDao.getDocumentById(docIdStr)
            val docByCloudId = documentDao.getDocumentByCloudId(documentId)
            Log.d(TAG, "🔍 getDocumentById($docIdStr): ${docById?.id}, getDocumentByCloudId($documentId): ${docByCloudId?.id}")

            val existingDoc = docById ?: docByCloudId
            val docTitle = existingDoc?.title ?: generateTitle()
            val localDocId = existingDoc?.id ?: docIdStr
            Log.d(TAG, "📄 existingDoc: id=${existingDoc?.id}, cloudId=${existingDoc?.cloudId}, title=${existingDoc?.title}")

            // 获取原图 URL
            val existingPages = pageDao.getPagesByDocumentOnce(localDocId)
            Log.d(TAG, "📄 existingPages count: ${existingPages.size}, localDocId=$localDocId")
            existingPages.forEachIndexed { index, page ->
                Log.d(TAG, "   Page[$index]: id=${page.id}, ossUrl=${page.ossUrl}, imagePath=${page.imagePath}")
            }

            val origUrl = originalImageUrl
                ?: existingPages.firstOrNull()?.ossUrl
                ?: existingPages.firstOrNull()?.imagePath

            Log.d(TAG, "🔗 origUrl=$origUrl (originalImageUrl param=$originalImageUrl)")
            Log.d(TAG, "准备更新文档: cloudId=$documentId, localId=$localDocId, title=$docTitle, origUrl=$origUrl")

            // 确保 origUrl 不为空
            if (origUrl.isNullOrEmpty()) {
                Log.e(TAG, "❌ origUrl 为空，无法更新！originalImageUrl=$originalImageUrl, existingPages.size=${existingPages.size}")
                return@withContext Result.failure(Exception("无法获取原始图片URL"))
            }

            // 2. 保存去水印图片到本地
            val localResult = saveToLocal(bitmap)
            val localPath = localResult.getOrThrow()

            // 3. 上传去水印图片到 OSS
            val uploadResult = ossManager.uploadFile(
                localFilePath = localPath,
                fileType = "image"
            )

            if (uploadResult.isFailure) {
                Log.e(TAG, "上传去水印图片到OSS失败")
                return@withContext Result.failure(uploadResult.exceptionOrNull() ?: Exception("上传OSS失败"))
            }

            val processedImageUrl = uploadResult.getOrThrow()
            val fileSize = File(localPath).length()
            Log.d(TAG, "去水印图片已上传到OSS: $processedImageUrl")

            // 4. 删除云端旧文档
            val deleteResponse = documentApi.deleteDocument(authHeader, documentId.toString())
            if (deleteResponse.isSuccessful) {
                Log.d(TAG, "云端旧文档已删除: $documentId")
            } else {
                Log.w(TAG, "删除云端旧文档失败: ${deleteResponse.code()}, 继续创建新文档")
            }

            // 5. 使用 create-from-files 创建新文档（正确设置 originalUrl 和 processedUrl）
            Log.d(TAG, "📝 构建 create-from-files 请求:")
            Log.d(TAG, "   url (processed): $processedImageUrl")
            Log.d(TAG, "   originalUrl: $origUrl")
            Log.d(TAG, "   processedUrl: $processedImageUrl")

            val files = listOf(
                CreateFromFilesFile(
                    url = processedImageUrl,           // 主 URL 使用去水印后的图片
                    originalUrl = origUrl,             // 原始图片 URL
                    processedUrl = processedImageUrl,  // 处理后的图片 URL
                    thumbnailUrl = processedImageUrl,  // 缩略图也使用处理后的
                    fileSize = fileSize,
                    mimeType = "image/jpeg",
                    processType = "watermark_removal",
                    metadata = null
                )
            )

            val request = CreateFromFilesRequest(
                docName = docTitle,
                docType = DOC_TYPE,
                folderId = null,
                files = files,
                mergeDisplay = false
            )

            Log.d(TAG, "📤 发送 create-from-files 请求...")
            val response = documentApi.createDocumentFromFiles(authHeader, request)

            Log.d(TAG, "📥 API响应: code=${response.code()}, isSuccessful=${response.isSuccessful}")

            if (response.isSuccessful && response.body()?.data != null) {
                val createResponse = response.body()?.data
                val newDocumentId = createResponse?.documentId

                Log.d(TAG, "📥 响应数据: documentId=$newDocumentId, docType=${createResponse?.docType}, pageCount=${createResponse?.pageCount}")
                val responsePages = createResponse?.data?.pages
                if (!responsePages.isNullOrEmpty()) {
                    for ((index, page) in responsePages.withIndex()) {
                        Log.d(TAG, "   响应Page[$index]: id=${page.id}, imageUrl=${page.imageUrl}, originalImageUrl=${page.originalImageUrl}, processedImageUrl=${page.processedImageUrl}")
                    }
                } else {
                    Log.d(TAG, "   响应中没有pages数据")
                }

                if (newDocumentId != null) {
                    Log.d(TAG, "✅ 新文档已创建: documentId=$newDocumentId")

                    // 6. 更新本地数据库（保持本地 ID 不变，更新 cloudId）
                    updateLocalCacheAfterRecreate(
                        localDocId = localDocId,
                        newCloudId = newDocumentId,
                        processedUrl = processedImageUrl,
                        localPath = localPath
                    )

                    return@withContext Result.success(processedImageUrl)
                }
            }

            val errorBody = response.errorBody()?.string()
            Log.e(TAG, "创建新文档失败: ${response.code()} - ${response.message()}, body: $errorBody")
            return@withContext Result.failure(Exception("创建新文档失败: ${response.code()}"))

        } catch (e: Exception) {
            Log.e(TAG, "更新页面图片失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 重新创建文档后更新本地缓存
     */
    private suspend fun updateLocalCacheAfterRecreate(
        localDocId: String,
        newCloudId: Long,
        processedUrl: String,
        localPath: String
    ) {
        try {
            val now = System.currentTimeMillis()

            Log.d(TAG, "📝 更新本地缓存: localDocId=$localDocId, newCloudId=$newCloudId, processedUrl=$processedUrl")

            // 更新或创建文档记录
            var existingDoc = documentDao.getDocumentById(localDocId)
            if (existingDoc == null) {
                // 尝试通过旧的 cloudId 查找
                existingDoc = documentDao.getDocumentByCloudId(newCloudId)
            }

            if (existingDoc != null) {
                val updatedDoc = existingDoc.copy(
                    cloudId = newCloudId,
                    thumbnailUrl = processedUrl,
                    updatedAt = now
                )
                documentDao.updateDocument(updatedDoc)
                Log.d(TAG, "✅ 本地文档缓存已更新: localId=${existingDoc.id}, newCloudId=$newCloudId")

                // 更新或创建页面记录
                val pages = pageDao.getPagesByDocumentOnce(existingDoc.id)
                if (pages.isNotEmpty()) {
                    val updatedPage = pages[0].copy(
                        imagePath = processedUrl,
                        thumbPath = processedUrl,
                        ossUrl = processedUrl
                    )
                    pageDao.updatePage(updatedPage)
                    Log.d(TAG, "✅ 本地页面缓存已更新")
                } else {
                    // 没有页面，创建新页面
                    val newPage = PageEntity(
                        id = UUID.randomUUID().toString(),
                        cloudId = null,
                        documentId = existingDoc.id,
                        imagePath = processedUrl,
                        thumbPath = processedUrl,
                        ossUrl = processedUrl,
                        order = 1,
                        isDownloaded = false
                    )
                    pageDao.insertPage(newPage)
                    Log.d(TAG, "✅ 创建新页面: pageId=${newPage.id}, documentId=${existingDoc.id}")
                }
            } else {
                // 文档不存在，创建新的文档和页面
                Log.d(TAG, "📝 本地文档不存在，创建新记录")
                val newDocId = newCloudId.toString()
                val newDoc = DocumentEntity(
                    id = newDocId,
                    cloudId = newCloudId,
                    title = generateTitle(),
                    folderId = null,
                    localFolderId = null,
                    pageCount = 1,
                    createdAt = now,
                    updatedAt = now,
                    isFavorite = false,
                    fileSize = 0,
                    docType = DOC_TYPE,
                    thumbnailUrl = processedUrl
                )
                documentDao.insertDocument(newDoc)
                Log.d(TAG, "✅ 创建新文档: id=$newDocId")

                val newPage = PageEntity(
                    id = UUID.randomUUID().toString(),
                    cloudId = null,
                    documentId = newDocId,
                    imagePath = processedUrl,
                    thumbPath = processedUrl,
                    ossUrl = processedUrl,
                    order = 1,
                    isDownloaded = false
                )
                pageDao.insertPage(newPage)
                Log.d(TAG, "✅ 创建新页面: pageId=${newPage.id}, documentId=$newDocId")
            }
        } catch (e: Exception) {
            Log.e(TAG, "❌ 更新本地缓存失败: ${e.message}", e)
        }
    }

    /**
     * 上传结果
     */
    data class UploadResult(
        val documentId: Long,
        val pageId: Long?,
        val ossUrl: String,
        val localPath: String
    )

    /**
     * 保存结果
     */
    data class SaveResult(
        val localPath: String,
        val documentId: String?,
        val isUploaded: Boolean
    )
}
