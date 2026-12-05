package com.example.lumiscan.data.service

import android.content.Context
import android.util.Log
import android.webkit.MimeTypeMap
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.FavoriteDocumentStore
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.local.database.entity.PageEntity
import com.example.lumiscan.data.local.database.mapper.toDomain
import com.example.lumiscan.data.local.database.mapper.toEntity
import com.example.lumiscan.data.local.database.mapper.toPageEntities
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.BatchDeleteRequest
import com.example.lumiscan.data.remote.dto.CertificateType
import com.example.lumiscan.data.remote.dto.CreateFromFilesFile
import com.example.lumiscan.data.remote.dto.CreateFromFilesRequest
import com.example.lumiscan.data.remote.dto.CreateFromFilesResponse
import com.example.lumiscan.data.remote.dto.CreateFormatRequest
import com.example.lumiscan.data.remote.dto.CreatePageRequest
import com.example.lumiscan.data.remote.dto.DocumentDto
import com.example.lumiscan.data.remote.dto.FinalizeOcrRequest
import com.example.lumiscan.data.remote.dto.FinalizeOcrResponse
import com.example.lumiscan.data.remote.dto.ReorderPagesRequest
import com.example.lumiscan.data.remote.dto.UpdateDocumentRequest
import com.example.lumiscan.data.sync.DownloadManager
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.Page
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 文档服务 - 统一的文档操作入口
 *
 * 提供简洁清晰的API来处理文档的：
 * - 本地创建、获取、删除
 * - 云端上传、下载
 * - 页面更新
 * - 同步管理
 */
class DocumentService(private val context: Context) {

    companion object {
        private const val TAG = "DocumentService"
        /** 单个文档最大页数限制 */
        const val MAX_PAGES_PER_DOCUMENT = 50

        @Volatile
        private var instance: DocumentService? = null

        fun getInstance(context: Context): DocumentService {
            return instance ?: synchronized(this) {
                instance ?: DocumentService(context.applicationContext).also { instance = it }
            }
        }
    }

    // ==================== 依赖 ====================

    private val db by lazy { AppDatabase.getDatabase(context) }
    private val documentDao by lazy { db.documentDao() }
    private val pageDao by lazy { db.pageDao() }
    private val localFileDao by lazy { db.localFileDao() }

    private val documentApi by lazy { RetrofitClient.getInstance().documentApi }
    private val ossManager by lazy { OSSManager.getInstance(context) }
    private val uploadManager by lazy { FileUploadManager.getInstance(context) }
    private val downloadManager by lazy { DownloadManager(context) }
    private val favoriteStore by lazy { FavoriteDocumentStore.getInstance(context) }

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ==================== URL签名处理（私有OSS） ====================

    /**
     * 对URL进行签名（如果需要）
     * 私有OSS bucket需要签名才能访问
     */
    private suspend fun signUrlIfNeeded(url: String?): String? {
        if (url.isNullOrBlank()) {
            Log.d(TAG, "signUrlIfNeeded: URL为空，跳过签名")
            return url
        }
        if (!url.startsWith("http", ignoreCase = true)) {
            Log.d(TAG, "signUrlIfNeeded: 非HTTP URL，跳过签名: $url")
            return url
        }

        // 检查是否已经签名
        val lower = url.lowercase(Locale.getDefault())
        if (lower.contains("ossaccesskeyid") && lower.contains("signature")) {
            Log.d(TAG, "signUrlIfNeeded: URL已签名，跳过")
            return url
        }

        // 检查是否是私有OSS URL
        val isPrivate = ossManager.isPrivateOssUrl(url)
        Log.d(TAG, "signUrlIfNeeded: isPrivateOssUrl=$isPrivate")
        if (!isPrivate) {
            return url
        }

        return runCatching {
            val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(url)
            Log.d(TAG, "signUrlIfNeeded: 签名成功, 结果包含Signature=${signedUrl.contains("Signature", ignoreCase = true)}")
            signedUrl
        }.getOrElse { e ->
            Log.e(TAG, "signUrlIfNeeded: 签名失败: ${e.message}")
            url
        }
    }

    /**
     * 对页面列表的URL进行签名
     */
    private suspend fun signPageUrls(pages: List<Page>): List<Page> {
        if (pages.isEmpty()) return pages
        return pages.map { page ->
            val signedImage = signUrlIfNeeded(page.imagePath) ?: page.imagePath
            val signedThumb = signUrlIfNeeded(page.thumbPath)
            page.copy(imagePath = signedImage, thumbPath = signedThumb)
        }
    }

    /**
     * 对文档的页面URL进行签名
     */
    private suspend fun signDocumentUrls(document: Document): Document {
        val signedPages = signPageUrls(document.pages)
        return document.copy(pages = signedPages)
    }

    private fun normalizeRemoteKey(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return url.substringBefore("?").trimEnd('/')
    }

    private fun extractImageName(url: String?): String? {
        val base = normalizeRemoteKey(url) ?: return null
        val lastSlash = maxOf(base.lastIndexOf('/'), base.lastIndexOf('\\'))
        val fileName = if (lastSlash >= 0) base.substring(lastSlash + 1) else base
        val nameWithoutExt = fileName.substringBeforeLast('.')
        return nameWithoutExt.ifBlank { fileName }
    }

    private fun isSameCloudImage(newUrl: String?, existingUrl: String?): Boolean {
        val newName = extractImageName(newUrl)
        val existingName = extractImageName(existingUrl)
        return !newName.isNullOrBlank() && newName == existingName
    }

    // ==================== 核心操作 ====================

    /**
     * 1. 本地创建文档
     * - 保存图片到本地目录
     * - 写入数据库
     * - 不涉及云端
     *
     * @param imagePaths 图片路径列表
     * @param title 文档标题（可选，默认生成）
     * @param folderId 所属文件夹ID（可选）
     * @return 创建的文档
     */
    suspend fun createLocal(
        imagePaths: List<String>,
        title: String? = null,
        folderId: String? = null,
        docType: String? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            if (imagePaths.isEmpty()) {
                return@withContext Result.failure(Exception("图片列表为空"))
            }

            val documentTitle = title ?: generateDocumentTitle(docType)
            val documentId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()

            Log.d(TAG, "创建本地文档: $documentTitle, ${imagePaths.size}页")

            // 保存图片到本地目录
            val savedPaths = mutableListOf<String>()
            imagePaths.forEachIndexed { index, path ->
                val savedPath = saveImageToLocal(path, documentTitle, index + 1)
                if (savedPath != null) {
                    savedPaths.add(savedPath)
                } else {
                    Log.w(TAG, "保存图片失败: $path")
                }
            }

            if (savedPaths.isEmpty()) {
                return@withContext Result.failure(Exception("保存图片失败"))
            }

            // 计算所有图片的文件大小总和
            val totalFileSize = savedPaths.sumOf { path ->
                try {
                    File(path).length()
                } catch (e: Exception) {
                    0L
                }
            }

            // 创建页面实体
            val pageEntities = savedPaths.mapIndexed { index, path ->
                PageEntity(
                    id = "${documentId}_${index + 1}",
                    documentId = documentId,
                    imagePath = path,
                    thumbPath = path,
                    order = index + 1,
                    isDownloaded = true,
                    syncStatus = "pending",
                    isDirty = true
                )
            }

            // 创建文档实体
            val documentEntity = DocumentEntity(
                id = documentId,
                title = documentTitle,
                folderId = folderId,
                createdAt = now,
                updatedAt = now,
                pageCount = savedPaths.size,
                fileSize = totalFileSize,
                thumbnailUrl = savedPaths.firstOrNull(),
                isCloud = false,
                cloudId = null,
                syncStatus = "pending",
                isDirty = true
            )

            // 写入数据库
            documentDao.insertDocument(documentEntity)
            pageDao.insertPages(pageEntities)

            Log.d(TAG, "本地文档创建成功: $documentId")

            // 构建返回的领域模型
            val document = Document(
                id = documentId,
                title = documentTitle,
                folderId = folderId,
                createdAt = now,
                updatedAt = now,
                pages = savedPaths.mapIndexed { index, path ->
                    Page(
                        id = "${documentId}_${index + 1}",
                        documentId = documentId,
                        imagePath = path,
                        thumbPath = path,
                        order = index + 1
                    )
                },
                pageCount = savedPaths.size,
                fileSize = totalFileSize,
                isFavorite = false
            )

            Result.success(document)
        } catch (e: Exception) {
            Log.e(TAG, "创建本地文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 1.5 直接创建云端文档（不创建本地文档）
     * - 保存图片到临时目录
     * - 上传到OSS
     * - 调用API创建云端文档
     * - 缓存云端文档元数据到本地数据库
     *
     * 适用场景：已登录用户扫描时，直接创建云端文档避免重复
     *
     * @param imagePaths 图片路径列表
     * @param title 文档标题（可选）
     * @param folderId 所属文件夹ID（可选）
     * @param progressCallback 上传进度回调
     * @return 创建的云端文档
     */
    suspend fun createCloudOnly(
        imagePaths: List<String>,
        title: String? = null,
        folderId: String? = null,
        docType: String? = null,
        progressCallback: ((current: Int, total: Int) -> Unit)? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录，无法创建云端文档"))
            }

            if (imagePaths.isEmpty()) {
                return@withContext Result.failure(Exception("图片列表为空"))
            }

            val documentTitle = title ?: generateDocumentTitle(docType)
            Log.d(TAG, "开始创建云端文档: $documentTitle, ${imagePaths.size}页")

            // 1. 上传图片到OSS
            val uploadResult = uploadManager.uploadFiles(
                localFilePaths = imagePaths,
                fileType = LocalFileEntity.TYPE_IMAGE,
                progressCallback = progressCallback
            )

            if (uploadResult.isFailure) {
                return@withContext Result.failure(
                    uploadResult.exceptionOrNull() ?: Exception("上传图片失败")
                )
            }

            val uploadedFiles = uploadResult.getOrThrow()
            val ossUrls = uploadedFiles.map { it.ossUrl }

            Log.d(TAG, "OSS上传成功: ${ossUrls.size}张图片")

            // 2. 创建云端文档
            val cloudDoc = createCloudDocument(documentTitle, uploadedFiles, folderId, docType)
                ?: return@withContext Result.failure(Exception("云端文档创建失败"))

            val cloudDocId = cloudDoc.id.toLongOrNull()
            Log.d(TAG, "云端文档创建成功: cloudId=$cloudDocId")

            // 3. 关联本地文件到云端文档
            if (cloudDocId != null) {
                val fileIds = uploadedFiles.map { it.fileId }
                uploadManager.linkFilesToDocument(fileIds, cloudDocId)
            }

            // 4. 缓存云端文档元数据到本地数据库（仅元数据，不保存本地图片文件）
            val now = System.currentTimeMillis()
            val documentEntity = DocumentEntity(
                id = cloudDoc.id,
                title = documentTitle,
                folderId = folderId,
                createdAt = now,
                updatedAt = now,
                pageCount = uploadedFiles.size,
                thumbnailUrl = uploadedFiles.firstOrNull()?.ossUrl,
                isCloud = true,
                cloudId = cloudDocId,
                syncStatus = "synced",
                isDirty = false,
                lastSyncedAt = now,
                cloudUpdatedAt = now
            )

            val pageEntities = uploadedFiles.mapIndexed { index, file ->
                PageEntity(
                    id = "${cloudDoc.id}_${index + 1}",
                    documentId = cloudDoc.id,
                    imagePath = file.ossUrl,
                    thumbPath = file.ossUrl,
                    ossUrl = file.ossUrl,
                    order = index + 1,
                    isDownloaded = false, // 云端文档，图片未下载到本地
                    syncStatus = "synced",
                    isDirty = false,
                    cloudUpdatedAt = now
                )
            }

            documentDao.insertDocument(documentEntity)
            pageDao.insertPages(pageEntities)

            Log.d(TAG, "云端文档缓存成功: ${cloudDoc.id}")

            // 5. 构建返回的领域模型（先创建未签名的页面）
            val unsignedPages = uploadedFiles.mapIndexed { index, file ->
                Log.d(TAG, "未签名URL[$index]: ${file.ossUrl}")
                Page(
                    id = "${cloudDoc.id}_${index + 1}",
                    documentId = cloudDoc.id,
                    imagePath = file.ossUrl,
                    thumbPath = file.ossUrl,
                    order = index + 1
                )
            }

            // 6. 对页面URL进行签名（OSS私有访问需要签名）
            Log.d(TAG, "开始对 ${unsignedPages.size} 个页面URL进行签名...")
            val signedPages = signPageUrls(unsignedPages)
            signedPages.forEachIndexed { index, page ->
                Log.d(TAG, "签名后URL[$index]: ${page.imagePath.take(100)}...")
            }
            Log.d(TAG, "页面URL签名完成")

            val document = Document(
                id = cloudDoc.id,
                title = documentTitle,
                folderId = folderId,
                createdAt = now,
                updatedAt = now,
                pages = signedPages,
                pageCount = uploadedFiles.size,
                isFavorite = false
            )

            // 7. 后台下载图片到本地
            ioScope.launch {
                downloadManager.downloadDocumentImages(cloudDoc.id)
            }

            Result.success(document)
        } catch (e: Exception) {
            Log.e(TAG, "创建云端文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 创建Word类型的云端文档
     * 直接上传Word原文件到云端，不转换为图片
     *
     * @param wordFilePath Word文件本地路径
     * @param title 文档标题
     * @param folderId 所属文件夹ID（可选）
     * @param progressCallback 上传进度回调
     * @return 创建的云端文档
     */
    suspend fun createWordDocument(
        wordFilePath: String,
        title: String,
        folderId: String? = null,
        progressCallback: ((current: Int, total: Int) -> Unit)? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录，无法创建云端文档"))
            }

            val wordFile = File(wordFilePath)
            if (!wordFile.exists()) {
                return@withContext Result.failure(Exception("Word文件不存在"))
            }

            Log.d(TAG, "开始创建Word云端文档: $title")

            // 1. 上传Word文件到OSS
            progressCallback?.invoke(0, 1)
            val uploadResult = uploadManager.uploadFiles(
                localFilePaths = listOf(wordFilePath),
                fileType = LocalFileEntity.TYPE_DOCUMENT,
                progressCallback = progressCallback
            )

            if (uploadResult.isFailure) {
                return@withContext Result.failure(
                    uploadResult.exceptionOrNull() ?: Exception("上传Word文件失败")
                )
            }

            val uploadedFiles = uploadResult.getOrThrow()
            if (uploadedFiles.isEmpty()) {
                return@withContext Result.failure(Exception("上传结果为空"))
            }

            val uploadedFile = uploadedFiles.first()
            Log.d(TAG, "Word文件上传成功: ${uploadedFile.ossUrl}")

            // 2. 创建云端文档（docType = word）
            val authHeader = "Bearer $token"
            val files = listOf(
                CreateFromFilesFile(
                    url = uploadedFile.ossUrl,
                    processedUrl = uploadedFile.ossUrl, // 使用原文件URL作为processedUrl
                    thumbnailUrl = null,
                    width = null,
                    height = null,
                    fileSize = wordFile.length(),
                    enhanceMode = null,
                    pageNumber = 1,
                    metadata = null,
                    mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    type = "page"  // 改为page，确保后端返回此文件信息
                )
            )

            val request = CreateFromFilesRequest(
                docName = title,
                docType = "word",
                folderId = folderId?.toLongOrNull(),
                files = files
            )

            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                val docId = data?.documentId?.toString()
                    ?: return@withContext Result.failure(Exception("创建文档失败：无文档ID"))

                Log.d(TAG, "Word云端文档创建成功: docId=$docId")

                // 3. 缓存文档元数据到本地
                val now = System.currentTimeMillis()
                val documentEntity = DocumentEntity(
                    id = docId,
                    title = title,
                    folderId = folderId,
                    createdAt = now,
                    updatedAt = now,
                    pageCount = 0, // Word文档没有页面
                    thumbnailUrl = null,
                    isCloud = true,
                    cloudId = docId.toLongOrNull(),
                    syncStatus = "synced",
                    isDirty = false,
                    lastSyncedAt = now,
                    cloudUpdatedAt = now,
                    docType = "word"
                )

                documentDao.insertDocument(documentEntity)

                // 4. 构建返回的领域模型
                val document = Document(
                    id = docId,
                    title = title,
                    folderId = folderId,
                    createdAt = now,
                    updatedAt = now,
                    pages = emptyList(), // Word文档没有图片页面
                    pageCount = 0,
                    isFavorite = false,
                    docType = "word",
                    attachmentUrl = uploadedFile.ossUrl
                )

                Result.success(document)
            } else {
                val errorMsg = response.body()?.message ?: "创建文档失败：${response.code()}"
                Log.e(TAG, "创建Word文档失败: $errorMsg")
                Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            Log.e(TAG, "创建Word云端文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 创建PDF类型的云端文档
     * 直接上传PDF原文件到云端，不转换为图片
     *
     * @param pdfFilePath PDF文件本地路径
     * @param title 文档标题
     * @param folderId 所属文件夹ID（可选）
     * @param progressCallback 上传进度回调
     * @return 创建的云端文档
     */
    suspend fun createPdfDocument(
        pdfFilePath: String,
        title: String,
        folderId: String? = null,
        progressCallback: ((current: Int, total: Int) -> Unit)? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录，无法创建云端文档"))
            }

            val pdfFile = File(pdfFilePath)
            if (!pdfFile.exists()) {
                return@withContext Result.failure(Exception("PDF文件不存在"))
            }

            Log.d(TAG, "开始创建PDF云端文档: $title")

            // 1. 上传PDF文件到OSS
            progressCallback?.invoke(0, 1)
            val uploadResult = uploadManager.uploadFiles(
                localFilePaths = listOf(pdfFilePath),
                fileType = LocalFileEntity.TYPE_DOCUMENT,
                progressCallback = progressCallback
            )

            if (uploadResult.isFailure) {
                return@withContext Result.failure(
                    uploadResult.exceptionOrNull() ?: Exception("上传PDF文件失败")
                )
            }

            val uploadedFiles = uploadResult.getOrThrow()
            if (uploadedFiles.isEmpty()) {
                return@withContext Result.failure(Exception("上传结果为空"))
            }

            val uploadedFile = uploadedFiles.first()
            Log.d(TAG, "PDF文件上传成功: ${uploadedFile.ossUrl}")

            // 2. 创建云端文档（docType = pdf）
            val authHeader = "Bearer $token"
            val files = listOf(
                CreateFromFilesFile(
                    url = uploadedFile.ossUrl,
                    processedUrl = uploadedFile.ossUrl, // 使用原文件URL作为processedUrl
                    thumbnailUrl = null,
                    width = null,
                    height = null,
                    fileSize = pdfFile.length(),
                    enhanceMode = null,
                    pageNumber = 1,
                    metadata = null,
                    mimeType = "application/pdf",
                    type = "page"  // 确保后端返回此文件信息
                )
            )

            val request = CreateFromFilesRequest(
                docName = title,
                docType = "pdf",
                folderId = folderId?.toLongOrNull(),
                files = files
            )

            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                val docId = data?.documentId?.toString()
                    ?: return@withContext Result.failure(Exception("创建文档失败：无文档ID"))

                Log.d(TAG, "PDF云端文档创建成功: docId=$docId")

                // 3. 缓存文档元数据到本地
                val now = System.currentTimeMillis()
                val documentEntity = DocumentEntity(
                    id = docId,
                    title = title,
                    folderId = folderId,
                    createdAt = now,
                    updatedAt = now,
                    pageCount = 0, // PDF文档没有页面
                    thumbnailUrl = null,
                    isCloud = true,
                    cloudId = docId.toLongOrNull(),
                    syncStatus = "synced",
                    isDirty = false,
                    lastSyncedAt = now,
                    cloudUpdatedAt = now,
                    docType = "pdf"
                )

                documentDao.insertDocument(documentEntity)

                // 4. 构建返回的领域模型
                val document = Document(
                    id = docId,
                    title = title,
                    folderId = folderId,
                    createdAt = now,
                    updatedAt = now,
                    pages = emptyList(), // PDF文档没有图片页面
                    pageCount = 0,
                    isFavorite = false,
                    docType = "pdf",
                    attachmentUrl = uploadedFile.ossUrl
                )

                Result.success(document)
            } else {
                val errorMsg = response.body()?.message ?: "创建文档失败：${response.code()}"
                Log.e(TAG, "创建PDF文档失败: $errorMsg")
                Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            Log.e(TAG, "创建PDF云端文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 创建文字提取类型的云端文档（直接保存本地 OCR 内容）
     * 上传图片到云端，使用已有的 OCR 内容，不等待服务端 OCR
     *
     * 流程：
     * 1. 上传图片到 OSS
     * 2. 创建云端文档（docType = "text"）
     * 3. 将本地 OCR 内容直接保存到本地数据库
     *
     * @param imagePath 图片本地路径
     * @param title 文档标题
     * @param ocrContent 已识别的 OCR 内容（来自云端 OCR）
     * @param folderId 所属文件夹ID（可选）
     * @param progressCallback 上传进度回调
     * @return 创建的文档（包含 documentId 和 ocrContent）
     */
    suspend fun createTextExtractWithOcrContent(
        imagePath: String,
        title: String,
        ocrContent: String,
        folderId: String? = null,
        progressCallback: ((current: Int, total: Int) -> Unit)? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录，无法创建云端文档"))
            }

            val imageFile = File(imagePath)
            if (!imageFile.exists()) {
                return@withContext Result.failure(Exception("图片文件不存在"))
            }

            Log.d(TAG, "开始创建文字提取云端文档（带本地OCR内容）: $title")

            // 1. 上传图片到OSS
            progressCallback?.invoke(0, 1)
            val uploadResult = uploadManager.uploadFiles(
                localFilePaths = listOf(imagePath),
                fileType = LocalFileEntity.TYPE_IMAGE,
                progressCallback = progressCallback
            )

            if (uploadResult.isFailure) {
                return@withContext Result.failure(
                    uploadResult.exceptionOrNull() ?: Exception("上传图片失败")
                )
            }

            val uploadedFiles = uploadResult.getOrThrow()
            if (uploadedFiles.isEmpty()) {
                return@withContext Result.failure(Exception("上传结果为空"))
            }

            val uploadedFile = uploadedFiles.first()
            Log.d(TAG, "图片上传成功: ${uploadedFile.ossUrl}")

            // 2. 获取图片尺寸
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(imagePath, options)
            val imageWidth = options.outWidth
            val imageHeight = options.outHeight

            // 3. 创建云端文档
            val authHeader = "Bearer $token"
            val files = listOf(
                CreateFromFilesFile(
                    url = uploadedFile.ossUrl,
                    processedUrl = uploadedFile.ossUrl,
                    thumbnailUrl = null,
                    width = imageWidth,
                    height = imageHeight,
                    fileSize = imageFile.length(),
                    enhanceMode = "auto",
                    pageNumber = 1,
                    metadata = null,
                    mimeType = resolveMimeType(imagePath),
                    type = "page"
                )
            )

            val request = CreateFromFilesRequest(
                docName = title,
                docType = "text",
                folderId = folderId?.toLongOrNull(),
                files = files
            )

            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                val docId = data?.documentId?.toString()
                    ?: return@withContext Result.failure(Exception("创建文档失败：无文档ID"))

                Log.d(TAG, "文字提取云端文档创建成功（带本地OCR）: docId=$docId")

                // 4. 缓存文档元数据到本地（包含 OCR 内容）
                val now = System.currentTimeMillis()
                val documentEntity = DocumentEntity(
                    id = docId,
                    title = title,
                    folderId = folderId,
                    createdAt = now,
                    updatedAt = now,
                    pageCount = 1,
                    thumbnailUrl = uploadedFile.ossUrl,
                    isCloud = true,
                    cloudId = docId.toLongOrNull(),
                    syncStatus = "synced",
                    isDirty = false,
                    lastSyncedAt = now,
                    cloudUpdatedAt = now,
                    docType = "text",
                    ocrContent = ocrContent // 直接保存本地 OCR 内容
                )

                val pageEntity = PageEntity(
                    id = "${docId}_1",
                    documentId = docId,
                    imagePath = uploadedFile.ossUrl,
                    thumbPath = uploadedFile.ossUrl,
                    ossUrl = uploadedFile.ossUrl,
                    order = 1,
                    isDownloaded = false,
                    syncStatus = "synced",
                    isDirty = false,
                    cloudUpdatedAt = now
                )

                documentDao.insertDocument(documentEntity)
                pageDao.insertPages(listOf(pageEntity))

                // 5. 保存 OCR 内容到本地 txt 文件（作为备份，防止云端同步覆盖）
                saveOcrContentToLocalFile(docId, ocrContent)

                // 6. 调用 finalize 接口完成 OCR 并创建 formats 记录
                Log.d(TAG, "调用 finalize 接口完成 OCR: docId=$docId, textLength=${ocrContent.length}")
                runCatching {
                    finalizeOcrDocument(docId, ocrContent)
                }.onFailure { e ->
                    Log.w(TAG, "finalize OCR 失败，回退到手动上传: ${e.message}")
                    // 回退方案：手动上传（兼容旧版后端）
                    runCatching { uploadOcrContentAsTextFormat(docId, ocrContent) }
                }

                // 7. 构建返回的领域模型
                val document = Document(
                    id = docId,
                    title = title,
                    folderId = folderId,
                    createdAt = now,
                    updatedAt = now,
                    pages = listOf(
                        Page(
                            id = "${docId}_1",
                            documentId = docId,
                            imagePath = uploadedFile.ossUrl,
                            thumbPath = uploadedFile.ossUrl,
                            order = 1
                        )
                    ),
                    pageCount = 1,
                    isFavorite = false,
                    docType = "text",
                    ocrContent = ocrContent
                )

                // 8. 后台下载图片到本地
                ioScope.launch {
                    downloadManager.downloadDocumentImages(docId)
                }

                Result.success(document)
            } else {
                val errorMsg = response.body()?.message ?: "创建文档失败：${response.code()}"
                Log.e(TAG, "创建文字提取文档失败: $errorMsg")
                Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            Log.e(TAG, "创建文字提取云端文档（带OCR）失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 将 OCR 内容上传为 text 格式文件，供云端 formats.text 获取
     */
    private suspend fun uploadOcrContentAsTextFormat(documentId: String, ocrContent: String): Boolean {
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            Log.w(TAG, "uploadOcrContentAsTextFormat: 未登录，跳过上传")
            return false
        }
        if (ocrContent.isBlank()) {
            Log.w(TAG, "uploadOcrContentAsTextFormat: OCR 内容为空，跳过上传")
            return false
        }

        val cacheDir = File(context.cacheDir, "ocr_upload")
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        val txtFile = File(cacheDir, "$documentId.txt")

        try {
            Log.d(TAG, "uploadOcrContentAsTextFormat: 开始写入临时文件: ${txtFile.absolutePath}")
            txtFile.writeText(ocrContent, Charsets.UTF_8)

            Log.d(TAG, "uploadOcrContentAsTextFormat: 开始上传 txt 到 OSS")
            val ossResult = ossManager.uploadFile(txtFile.absolutePath, "format")
            val ossUrl = ossResult.getOrNull()
            if (ossUrl.isNullOrBlank()) {
                Log.e(TAG, "uploadOcrContentAsTextFormat: OSS 上传失败 - ${ossResult.exceptionOrNull()?.message}")
                return false
            }
            Log.d(TAG, "uploadOcrContentAsTextFormat: OSS 上传成功: ${ossUrl.take(120)}")

            val authHeader = "Bearer $token"
            val request = CreateFormatRequest(
                formatType = "text",
                fileUrl = ossUrl,
                fileSize = txtFile.length()
            )

            val response = documentApi.uploadDocumentFormat(authHeader, documentId, "text", request)
            Log.d(TAG, "uploadOcrContentAsTextFormat: PUT /formats/text response=${response.code()}, code=${response.body()?.code}, msg=${response.body()?.message}")
            if (response.isSuccessful && response.body()?.code == 0) {
                Log.d(TAG, "uploadOcrContentAsTextFormat: text 格式同步成功（PUT）")
                return true
            }

            Log.w(TAG, "uploadOcrContentAsTextFormat: PUT 失败，fallback POST /formats")
            val fallbackResponse = documentApi.createDocumentFormat(authHeader, documentId, request)
            Log.d(TAG, "uploadOcrContentAsTextFormat: POST /formats response=${fallbackResponse.code()}, code=${fallbackResponse.body()?.code}, msg=${fallbackResponse.body()?.message}")
            if (fallbackResponse.isSuccessful && fallbackResponse.body()?.code == 0) {
                Log.d(TAG, "uploadOcrContentAsTextFormat: fallback 同步成功（POST）")
                return true
            } else {
                Log.w(TAG, "uploadOcrContentAsTextFormat: fallback 失败 - ${fallbackResponse.body()?.message}")
            }
            return false
        } catch (e: Exception) {
            Log.e(TAG, "uploadOcrContentAsTextFormat: 异常 - ${e.message}", e)
            return false
        } finally {
            runCatching { txtFile.delete() }
        }
    }

    /**
     * 调用 finalize 接口完成 OCR 识别
     * 该接口会：
     * 1. 聚合文本（如果客户端传入则直接使用）
     * 2. 创建 document_formats 记录
     * 3. 上传文本到 OSS: formats/text/text.txt
     * 4. 更新 documents.ocr_status = 2
     *
     * @param documentId 文档 ID
     * @param text 客户端聚合的 OCR 文本（可选）
     */
    suspend fun finalizeOcrDocument(documentId: String, text: String? = null): Result<FinalizeOcrResponse> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录"))
            }

            val authHeader = "Bearer $token"
            val request = if (text.isNullOrBlank()) null else FinalizeOcrRequest(text = text)

            Log.d(TAG, "finalizeOcrDocument: 调用 finalize 接口，docId=$documentId, textLength=${text?.length ?: 0}")
            val response = documentApi.finalizeOcr(authHeader, documentId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                Log.d(TAG, "finalizeOcrDocument: 成功，docId=$documentId, formatId=${data?.textFormat?.id}")
                Result.success(data ?: FinalizeOcrResponse(documentId.toLongOrNull(), null))
            } else {
                val errorMsg = response.body()?.message ?: "finalize OCR 失败: ${response.code()}"
                Log.e(TAG, "finalizeOcrDocument: 失败 - $errorMsg")
                Result.failure(Exception(errorMsg))
            }
        } catch (e: Exception) {
            Log.e(TAG, "finalizeOcrDocument: 异常 - ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 手动同步 OCR 文本到云端 formats.text（用于编辑后保存）
     * 优先使用 finalize 接口，失败时回退到手动上传
     */
    suspend fun syncOcrContentToCloudFormat(
        documentId: String,
        ocrContent: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // 优先使用 finalize 接口
            val finalizeResult = finalizeOcrDocument(documentId, ocrContent)
            if (finalizeResult.isSuccess) {
                Log.d(TAG, "syncOcrContentToCloudFormat: finalize 成功")
                return@withContext Result.success(Unit)
            }

            // 回退：手动上传（兼容旧版后端）
            Log.w(TAG, "syncOcrContentToCloudFormat: finalize 失败，回退到手动上传 - ${finalizeResult.exceptionOrNull()?.message}")
            val success = uploadOcrContentAsTextFormat(documentId, ocrContent)
            if (success) {
                Result.success(Unit)
            } else {
                Result.failure(Exception("OCR 文本同步失败"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Java 兼容接口：同步 OCR 文本到云端 formats.text
     */
    fun syncOcrContentToCloudFormatJava(
        documentId: String,
        ocrContent: String,
        onSuccess: java.util.function.Consumer<Unit>,
        onError: java.util.function.Consumer<Exception>
    ) {
        ioScope.launch {
            val result = syncOcrContentToCloudFormat(documentId, ocrContent)
            withContext(Dispatchers.Main) {
                result.onSuccess { onSuccess.accept(Unit) }
                      .onFailure { onError.accept(it as Exception) }
            }
        }
    }

    /**
     * Java 兼容接口：创建文字提取类型的云端文档（带本地 OCR 内容）
     */
    fun createTextExtractWithOcrContentJava(
        imagePath: String,
        title: String,
        ocrContent: String,
        folderId: String?,
        onSuccess: java.util.function.Consumer<Document>,
        onError: java.util.function.Consumer<Exception>
    ) {
        ioScope.launch {
            val result = createTextExtractWithOcrContent(imagePath, title, ocrContent, folderId)
            withContext(Dispatchers.Main) {
                result.onSuccess { onSuccess.accept(it) }
                      .onFailure { onError.accept(it as Exception) }
            }
        }
    }

    /**
     * 获取文字提取结果（从服务端获取 OCR 内容）
     *
     * @param documentId 文档ID
     * @param maxRetries 最大重试次数（用于等待服务端 OCR 完成）
     * @param retryDelayMs 重试间隔（毫秒）
     * @return OCR 文本内容，如果服务端 OCR 失败或不可用返回 null
     */
    suspend fun getTextExtractResult(
        documentId: String,
        maxRetries: Int = 10,
        retryDelayMs: Long = 2000
    ): String? = withContext(Dispatchers.IO) {
        val token = SessionManager.token(context) ?: return@withContext null
        val authHeader = "Bearer $token"

        repeat(maxRetries) { attempt ->
            try {
                Log.d(TAG, "获取 OCR 结果，第 ${attempt + 1} 次尝试: docId=$documentId")

                val response = documentApi.getDocumentFormats(authHeader, documentId, false)
                if (!response.isSuccessful || response.body()?.code != 0) {
                    Log.w(TAG, "获取文档格式失败: ${response.code()}")
                    return@withContext null
                }

                val formatsData = response.body()?.data ?: return@withContext null
                val textFormat = formatsData.formats?.get("text")

                when {
                    textFormat == null -> {
                        Log.d(TAG, "formats.text 不存在，等待服务端处理...")
                        kotlinx.coroutines.delay(retryDelayMs)
                    }
                    textFormat.convertStatus == "success" -> {
                        // OCR 成功，下载文本内容
                        val rawTextUrl = textFormat.fileUrl
                            ?: textFormat.filePath?.let { path ->
                                if (path.startsWith("http", ignoreCase = true)) {
                                    path
                                } else {
                                    "https://your-oss-bucket.oss-cn-hangzhou.aliyuncs.com/$path"
                                }
                            }
                        if (rawTextUrl != null) {
                            val signedTextUrl = signUrlIfNeeded(rawTextUrl) ?: rawTextUrl
                            val textContent = downloadTextFromOss(signedTextUrl)
                            if (!textContent.isNullOrEmpty()) {
                                // 缓存到本地
                                val entity = documentDao.getDocumentById(documentId)
                                if (entity != null) {
                                    documentDao.insertDocument(entity.copy(ocrContent = textContent))
                                }
                                return@withContext textContent
                            }
                        }
                        return@withContext null
                    }
                    textFormat.convertStatus == "failed" -> {
                        Log.w(TAG, "服务端 OCR 失败: ${textFormat.convertError}")
                        return@withContext null
                    }
                    else -> {
                        Log.d(TAG, "formats.text 处理中: status=${textFormat.convertStatus}")
                        kotlinx.coroutines.delay(retryDelayMs)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "获取 OCR 结果失败: ${e.message}", e)
                if (attempt == maxRetries - 1) return@withContext null
                kotlinx.coroutines.delay(retryDelayMs)
            }
        }
        null
    }

    /**
     * 从 OSS 下载文本内容
     * 添加超时设置，避免长时间阻塞
     */
    private suspend fun downloadTextFromOss(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val finalUrl = signUrlIfNeeded(url) ?: url
            // 创建带超时设置的 OkHttpClient
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build()

            val request = okhttp3.Request.Builder().url(finalUrl).build()
            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                response.body?.string()
            } else {
                Log.w(TAG, "下载文本失败: ${response.code}")
                null
            }
        } catch (e: java.net.SocketTimeoutException) {
            Log.e(TAG, "下载文本超时: ${e.message}")
            null
        } catch (e: java.net.UnknownHostException) {
            Log.e(TAG, "网络不可用，无法解析主机: ${e.message}")
            null
        } catch (e: java.io.IOException) {
            Log.e(TAG, "下载文本IO异常: ${e.message}")
            null
        } catch (e: Exception) {
            Log.e(TAG, "下载文本异常: ${e.message}", e)
            null
        }
    }

    /**
     * 获取文字提取结果（Java 封装）
     */
    fun getTextExtractResultJava(
        documentId: String,
        onSuccess: (String?) -> Unit,
        onError: (Exception) -> Unit
    ) {
        ioScope.launch {
            try {
                val result = getTextExtractResult(documentId)
                withContext(Dispatchers.Main) {
                    onSuccess(result)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError(e)
                }
            }
        }
    }

    /**
     * 2. 上传文档到云端
     * - 上传页面图片到OSS
     * - 调用API创建云端文档
     * - 更新本地同步状态
     *
     * @param documentId 本地文档ID
     * @param progressCallback 上传进度回调
     * @return 上传后的文档（包含云端ID）
     */
    suspend fun upload(
        documentId: String,
        progressCallback: ((current: Int, total: Int) -> Unit)? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录"))
            }

            // 获取本地文档
            val docWithPages = documentDao.getDocumentWithPages(documentId)
                ?: return@withContext Result.failure(Exception("文档不存在"))

            val document = docWithPages.document
            val pages = docWithPages.pages.sortedBy { it.order }

            Log.d(TAG, "开始上传文档: ${document.title}, ${pages.size}页, 现有cloudId=${document.cloudId}")

            // 🔧 幂等性检查：如果文档已有 cloudId 且已同步，直接返回
            if (document.cloudId != null && document.syncStatus == "synced" && !document.isDirty) {
                Log.d(TAG, "文档已同步到云端 (cloudId=${document.cloudId})，跳过重复上传")
                return@withContext Result.success(
                    docWithPages.toDomain().copy(isFavorite = favoriteStore.isFavorite(documentId))
                )
            }

            // 收集需要上传的本地图片路径
            val localPaths = pages.mapNotNull { page ->
                if (!page.imagePath.startsWith("http", ignoreCase = true)) {
                    page.imagePath
                } else {
                    null
                }
            }

            if (localPaths.isEmpty()) {
                Log.d(TAG, "所有图片已在云端")
                return@withContext Result.success(
                    docWithPages.toDomain().copy(isFavorite = favoriteStore.isFavorite(documentId))
                )
            }

            // 上传图片到OSS
            val uploadResult = uploadManager.uploadFiles(
                localFilePaths = localPaths,
                fileType = LocalFileEntity.TYPE_IMAGE,
                progressCallback = progressCallback
            )

            if (uploadResult.isFailure) {
                return@withContext Result.failure(
                    uploadResult.exceptionOrNull() ?: Exception("上传失败")
                )
            }

            val uploadedFiles = uploadResult.getOrThrow()
            val ossUrls = uploadedFiles.map { it.ossUrl }

            Log.d(TAG, "OSS上传成功: ${ossUrls.size}张图片")

            // 🔧 幂等性：只有在没有 cloudId 时才创建云端文档
            val cloudDocId: Long?
            if (document.cloudId != null) {
                // 已有云端文档，复用现有 cloudId
                Log.d(TAG, "复用现有 cloudId: ${document.cloudId}")
                cloudDocId = document.cloudId
            } else {
                // 创建新的云端文档
                val cloudDoc = createCloudDocument(document.title, uploadedFiles, document.folderId)
                    ?: return@withContext Result.failure(Exception("云端文档创建失败"))
                cloudDocId = cloudDoc.id.toLongOrNull()
                Log.d(TAG, "创建新云端文档: cloudId=$cloudDocId")
            }

            val now = System.currentTimeMillis()

            // 更新本地文档状态
            val updatedDoc = document.copy(
                cloudId = cloudDocId,
                isCloud = true,
                syncStatus = "synced",
                isDirty = false,
                lastSyncedAt = now,
                cloudUpdatedAt = now
            )
            documentDao.insertDocument(updatedDoc)

            // 更新页面状态
            val updatedPages = pages.mapIndexed { index, page ->
                page.copy(
                    ossUrl = uploadedFiles.getOrNull(index)?.ossUrl,
                    syncStatus = "synced",
                    isDirty = false,
                    cloudUpdatedAt = now
                )
            }
            pageDao.insertPages(updatedPages)

            // 关联本地文件到云端文档
            if (cloudDocId != null) {
                val fileIds = uploadedFiles.map { it.fileId }
                uploadManager.linkFilesToDocument(fileIds, cloudDocId)
            }

            Log.d(TAG, "文档上传成功: cloudId=$cloudDocId")

            // 返回更新后的本地文档（保持原有的本地UUID作为id）
            val updatedDocWithPages = documentDao.getDocumentWithPages(documentId)
            if (updatedDocWithPages != null) {
                Result.success(
                    updatedDocWithPages.toDomain().copy(isFavorite = favoriteStore.isFavorite(documentId))
                )
            } else {
                Result.failure(Exception("获取更新后的文档失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "上传文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 3. 从云端下载文档
     * - 拉取文档元数据
     * - 下载页面图片到本地（保留已下载的本地文件）
     * - 写入数据库
     *
     * @param cloudDocumentId 云端文档ID
     * @return 下载的文档
     */
    suspend fun download(cloudDocumentId: String): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录"))
            }

            Log.d(TAG, "开始下载云端文档: $cloudDocumentId")

            val authHeader = "Bearer $token"
            val response = documentApi.getDocument(authHeader, cloudDocumentId)

            if (!response.isSuccessful || response.body()?.code != 0) {
                return@withContext Result.failure(
                    Exception(response.body()?.message ?: "获取文档失败")
                )
            }

            val dto = response.body()?.data
                ?: return@withContext Result.failure(Exception("文档数据为空"))

            // 转换并保存到本地数据库
            cacheRemoteDocument(dto)
            
            // Re-fetch the saved entity to get the correct local ID
            val savedEntity = documentDao.getDocumentByCloudId(dto.id) 
                ?: documentDao.getDocumentById(dto.id.toString())
                ?: dto.toEntity() // Fallback (shouldn't happen)

            Log.d(TAG, "文档元数据已保存，开始下载图片: ${savedEntity.id}")

            // 后台下载图片
            ioScope.launch {
                downloadManager.downloadDocumentImages(savedEntity.id)
            }

            val pages = pageDao.getPagesByDocumentOnce(savedEntity.id)
            var domain = savedEntity.toDomain(pages)
            domain = domain.copy(isFavorite = favoriteStore.isFavorite(domain.id))
            Result.success(domain)
        } catch (e: Exception) {
            Log.e(TAG, "下载文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 4. 删除文档
     * - 删除本地文件
     * - 删除数据库记录
     * - 如已登录且有云端ID，删除云端
     *
     * @param documentId 文档ID
     * @return 操作结果
     */
    suspend fun delete(documentId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "删除文档: $documentId")

            val document = documentDao.getDocumentById(documentId)

            // 删除云端（如有云端ID则必须成功才继续）
            val token = SessionManager.token(context)
            val cloudId = document?.cloudId ?: documentId.toLongOrNull()

            if (cloudId != null) {
                if (token.isNullOrEmpty()) {
                    return@withContext Result.failure(Exception("Cloud delete requires login"))
                }

                val authHeader = "Bearer $token"
                val response = documentApi.deleteDocument(authHeader, cloudId.toString())
                if (!response.isSuccessful || response.body()?.code != 0) {
                    val message = response.body()?.message ?: "HTTP ${response.code()}"
                    Log.w(TAG, "Cloud delete failed: $message")
                    return@withContext Result.failure(Exception("Cloud delete failed: $message"))
                }
                Log.d(TAG, "Cloud document deleted: $cloudId")
            }

            // 删除本地文件
            deleteLocalFiles(documentId, document?.title)

            // 删除数据库记录
            documentDao.deleteDocumentById(documentId)

            Log.d(TAG, "文档删除成功: $documentId")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "删除文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 5. 更新文档元数据
     * - 更新标题、文件夹等
     * - 同步到云端（如已登录）
     *
     * @param documentId 文档ID
     * @param title 新标题
     * @param folderId 新文件夹ID
     * @return 更新后的文档
     */
    suspend fun update(
        documentId: String,
        title: String? = null,
        folderId: String? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val document = documentDao.getDocumentById(documentId)
                ?: return@withContext Result.failure(Exception("文档不存在"))

            val now = System.currentTimeMillis()
            val newTitle = title ?: document.title
            val newFolderId = folderId ?: document.folderId

            Log.d(TAG, "更新文档: $documentId, title=$newTitle")

            // 更新本地数据库
            val updatedDoc = document.copy(
                title = newTitle,
                folderId = newFolderId,
                updatedAt = now,
                isDirty = true,
                syncStatus = "pending"
            )
            documentDao.insertDocument(updatedDoc)

            // 同步到云端
            val token = SessionManager.token(context)
            val cloudId = document.cloudId ?: documentId.toLongOrNull()

            if (!token.isNullOrEmpty() && cloudId != null) {
                try {
                    val authHeader = "Bearer $token"
                    val payload = UpdateDocumentRequest(
                        title = title,
                        folderId = folderId
                    )

                    val response = documentApi.updateDocument(authHeader, cloudId.toString(), payload)

                    if (response.isSuccessful && response.body()?.code == 0) {
                        // 更新同步状态
                        documentDao.insertDocument(
                            updatedDoc.copy(
                                syncStatus = "synced",
                                isDirty = false,
                                lastSyncedAt = now
                            )
                        )
                        Log.d(TAG, "云端同步成功")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "云端同步失败: ${e.message}")
                }
            }

            val pages = pageDao.getPagesByDocumentOnce(documentId)
            val domainDoc = updatedDoc.toDomain(pages).copy(isFavorite = favoriteStore.isFavorite(documentId))
            Result.success(domainDoc)
        } catch (e: Exception) {
            Log.e(TAG, "更新文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 6. 更新页面
     * - 支持添加、删除、重排序、替换
     * - 同步到云端（如已登录）
     *
     * @param documentId 文档ID
     * @param updates 页面更新操作列表
     * @return 更新后的文档
     */
    suspend fun updatePages(
        documentId: String,
        updates: List<PageUpdate>
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val document = documentDao.getDocumentById(documentId)
                ?: return@withContext Result.failure(Exception("文档不存在"))

            var pages = pageDao.getPagesByDocumentOnce(documentId).toMutableList()
            val now = System.currentTimeMillis()

            Log.d(TAG, "更新页面: $documentId, ${updates.size}个操作")

            // 检查页数限制：当前页数 + 新增页数不能超过上限
            val addCount = updates.count { it is PageUpdate.Add }
            if (addCount > 0 && pages.size + addCount > MAX_PAGES_PER_DOCUMENT) {
                return@withContext Result.failure(
                    PageLimitException()
                )
            }

            // 处理每个更新操作
            updates.forEach { update ->
                when (update) {
                    is PageUpdate.Add -> {
                        val savedPath = saveImageToLocal(
                            update.imagePath,
                            document.title,
                            update.order
                        ) ?: update.imagePath

                        val newPage = PageEntity(
                            id = "${documentId}_${UUID.randomUUID()}",
                            documentId = documentId,
                            imagePath = savedPath,
                            thumbPath = savedPath,
                            order = update.order,
                            isDownloaded = true,
                            syncStatus = "pending",
                            isDirty = true
                        )
                        pages.add(newPage)
                    }

                    is PageUpdate.Delete -> {
                        pages.removeIf { it.id == update.pageId }
                    }

                    is PageUpdate.Replace -> {
                        val index = pages.indexOfFirst { it.id == update.pageId }
                        if (index >= 0) {
                            val page = pages[index]
                            val savedPath = saveImageToLocal(
                                update.newImagePath,
                                document.title,
                                page.order
                            ) ?: update.newImagePath

                            pages[index] = page.copy(
                                imagePath = savedPath,
                                thumbPath = savedPath,
                                isDirty = true,
                                syncStatus = "pending"
                            )
                        }
                    }

                    is PageUpdate.Move -> {
                        val index = pages.indexOfFirst { it.id == update.pageId }
                        if (index >= 0) {
                            pages[index] = pages[index].copy(order = update.newOrder)
                        }
                    }
                }
            }

            // 重新排序并更新order
            pages = pages.sortedBy { it.order }
                .mapIndexed { index, page -> page.copy(order = index + 1) }
                .toMutableList()

            // 更新数据库
            pageDao.deletePagesByDocument(documentId)
            pageDao.insertPages(pages)

            val updatedDoc = document.copy(
                pageCount = pages.size,
                updatedAt = now,
                isDirty = true,
                syncStatus = "pending"
            )
            documentDao.insertDocument(updatedDoc)

            // 同步到云端
            syncPagesToCloud(updatedDoc, pages)

            Log.d(TAG, "页面更新成功: ${pages.size}页")
            val domainDoc = updatedDoc.toDomain(pages).copy(isFavorite = favoriteStore.isFavorite(documentId))
            Result.success(domainDoc)
        } catch (e: Exception) {
            Log.e(TAG, "更新页面失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 按顺序更新文档页面的图片路径
     * 用于增强处理后更新图片
     *
     * @param documentId 文档ID
     * @param newImagePaths 新的图片路径列表（按页面顺序）
     * @return 更新后的文档
     */
    suspend fun updatePageImages(
        documentId: String,
        newImagePaths: List<String>
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val document = documentDao.getDocumentById(documentId)
                ?: return@withContext Result.failure(Exception("文档不存在"))

            val existingPages = pageDao.getPagesByDocumentOnce(documentId).toMutableList()
            val now = System.currentTimeMillis()

            Log.d(TAG, "更新页面图片: $documentId, 新图片=${newImagePaths.size}张, 现有页面=${existingPages.size}个")

            val updatedPages = mutableListOf<PageEntity>()

            // 按顺序处理每个新图片路径
            newImagePaths.forEachIndexed { index, newPath ->
                // 保存图片到本地目录
                val savedPath = saveImageToLocal(newPath, document.title, index + 1) ?: newPath

                if (index < existingPages.size) {
                    // 更新已存在的页面
                    val page = existingPages[index]
                    updatedPages.add(page.copy(
                        imagePath = savedPath,
                        thumbPath = savedPath,
                        isDirty = true,
                        syncStatus = "pending"
                    ))
                } else {
                    // 创建新页面（如果DB中页面数量少于新图片数量）
                    Log.d(TAG, "创建新页面: index=$index, path=$savedPath")
                    updatedPages.add(PageEntity(
                        id = "${documentId}_${index + 1}",
                        documentId = documentId,
                        imagePath = savedPath,
                        thumbPath = savedPath,
                        order = index + 1,
                        isDownloaded = true,
                        syncStatus = "pending",
                        isDirty = true
                    ))
                }
            }

            if (updatedPages.isEmpty()) {
                Log.e(TAG, "更新后页面列表为空，跳过数据库更新")
                return@withContext Result.failure(Exception("没有页面可更新"))
            }

            // 更新数据库
            pageDao.deletePagesByDocument(documentId)
            pageDao.insertPages(updatedPages)

            val updatedDoc = document.copy(
                updatedAt = now,
                pageCount = updatedPages.size,
                isDirty = true,
                syncStatus = "pending"
            )
            documentDao.insertDocument(updatedDoc)

            Log.d(TAG, "页面图片更新成功: ${updatedPages.size}个页面")
            val domainDoc = updatedDoc.toDomain(updatedPages).copy(isFavorite = favoriteStore.isFavorite(documentId))
            Result.success(domainDoc)
        } catch (e: Exception) {
            Log.e(TAG, "更新页面图片失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 7. 获取文档
     * - 优先从本地缓存获取
     * - 按需从云端刷新
     * - 自动对私有OSS URL签名
     *
     * @param documentId 文档ID
     * @param forceRefresh 是否强制从云端刷新
     * @return 文档（URL已签名）
     */
    suspend fun get(
        documentId: String,
        forceRefresh: Boolean = false
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)

            // 强制刷新
            if (forceRefresh && !token.isNullOrEmpty()) {
                val result = download(documentId)
                return@withContext result.map { signDocumentUrls(it) }
            }

            // 尝试从本地获取
            val cached = documentDao.getDocumentWithPages(documentId)
            if (cached != null) {
                var domain = cached.toDomain()

                // 处理本地文件路径和远程URL
                val processedPages = domain.pages.map { page ->
                    if (!page.imagePath.startsWith("http", ignoreCase = true)) {
                        // 本地路径，检查文件是否存在
                        val localFile = File(page.imagePath)
                        if (localFile.exists() && localFile.length() > 100) {
                            page // 使用本地文件
                        } else {
                            // 本地文件不存在，尝试使用ossUrl
                            val entity = cached.pages.find { it.id == page.id }
                            val remoteUrl = entity?.ossUrl
                            if (!remoteUrl.isNullOrBlank()) {
                                val signedUrl = signUrlIfNeeded(remoteUrl) ?: remoteUrl
                                page.copy(imagePath = signedUrl, thumbPath = signedUrl)
                            } else {
                                page
                            }
                        }
                    } else {
                        // 远程URL，签名后使用
                        val signedImage = signUrlIfNeeded(page.imagePath) ?: page.imagePath
                        val signedThumb = signUrlIfNeeded(page.thumbPath)
                        page.copy(imagePath = signedImage, thumbPath = signedThumb)
                    }
                }

                domain = domain.copy(
                    pages = processedPages,
                    isFavorite = favoriteStore.isFavorite(documentId)
                )

                // 检查缓存是否过期（5分钟）
                val cacheAge = System.currentTimeMillis() - cached.document.updatedAt
                if (cacheAge > 5 * 60 * 1000 && !token.isNullOrEmpty()) {
                    // 后台刷新
                    ioScope.launch {
                        download(documentId)
                    }
                }

                // 确保图片已下载
                ioScope.launch {
                    downloadManager.downloadDocumentImages(documentId)
                }

                return@withContext Result.success(domain)
            }

            // 本地没有，尝试从云端获取
            if (!token.isNullOrEmpty()) {
                val result = download(documentId)
                return@withContext result.map { signDocumentUrls(it) }
            }

            Result.failure(Exception("文档不存在"))
        } catch (e: Exception) {
            Log.e(TAG, "获取文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    // ==================== 文档属性操作 ====================

    /**
     * 8. 切换收藏状态
     *
     * @param documentId 文档ID
     * @return 更新后的收藏状态
     */
    suspend fun toggleFavorite(documentId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            // 使用 FavoriteStore 管理收藏状态
            val currentFavorite = favoriteStore.isFavorite(documentId)
            val newFavorite = !currentFavorite

            Log.d(TAG, "切换收藏: $documentId -> $newFavorite")

            // 更新本地状态
            if (SessionManager.isLoggedIn(context)) {
                 // 如果已登录，尝试更新云端
                 // 先更新本地以便 UI 响应
                 favoriteStore.setFavorite(documentId, newFavorite)
                 
                 val document = documentDao.getDocumentById(documentId)
                 if (document != null) {
                     val token = SessionManager.token(context)
                     val cloudId = document.cloudId ?: documentId.toLongOrNull()
                     
                     if (!token.isNullOrEmpty() && cloudId != null) {
                        try {
                            val authHeader = "Bearer $token"
                            documentApi.updateDocument(
                                authHeader,
                                cloudId.toString(),
                                UpdateDocumentRequest(isFavorite = newFavorite)
                            )
                            // 云端更新成功，无需回滚
                        } catch (e: Exception) {
                            Log.w(TAG, "云端同步收藏状态失败: ${e.message}")
                            // 失败是否回滚？这里选择不回滚，以本地为主，或者可以保留离线状态
                        }
                     }
                 }
            } else {
                // 离线模式
                favoriteStore.toggleLocalFavorite(documentId)
            }

            Result.success(newFavorite)
        } catch (e: Exception) {
            Log.e(TAG, "切换收藏失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 9. 重命名文档
     *
     * @param documentId 文档ID
     * @param newTitle 新标题
     * @return 更新后的文档
     */
    suspend fun rename(documentId: String, newTitle: String): Result<Document> = withContext(Dispatchers.IO) {
        try {
            if (newTitle.isBlank()) {
                return@withContext Result.failure(Exception("标题不能为空"))
            }

            val document = documentDao.getDocumentById(documentId)
                ?: return@withContext Result.failure(Exception("文档不存在"))

            val now = System.currentTimeMillis()
            Log.d(TAG, "重命名文档: $documentId -> $newTitle")

            // 重命名本地文件夹
            renameLocalFolder(document.title, newTitle)

            // 更新本地数据库
            val updatedDoc = document.copy(
                title = newTitle,
                updatedAt = now,
                isDirty = true
            )
            documentDao.insertDocument(updatedDoc)

            // 同步到云端
            val token = SessionManager.token(context)
            val cloudId = document.cloudId ?: documentId.toLongOrNull()

            if (!token.isNullOrEmpty() && cloudId != null) {
                try {
                    val authHeader = "Bearer $token"
                    documentApi.updateDocument(
                        authHeader,
                        cloudId.toString(),
                        UpdateDocumentRequest(title = newTitle)
                    )
                    documentDao.insertDocument(updatedDoc.copy(isDirty = false, lastSyncedAt = now))
                } catch (e: Exception) {
                    Log.w(TAG, "云端同步重命名失败: ${e.message}")
                }
            }

            val pages = pageDao.getPagesByDocumentOnce(documentId)
            val domainDoc = updatedDoc.toDomain(pages).copy(isFavorite = favoriteStore.isFavorite(documentId))
            Result.success(domainDoc)
        } catch (e: Exception) {
            Log.e(TAG, "重命名文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 10. 移动文档到文件夹
     *
     * @param documentId 文档ID
     * @param targetFolderId 目标文件夹ID（null表示根目录）
     * @return 更新后的文档
     */
    suspend fun moveToFolder(documentId: String, targetFolderId: String?): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val document = documentDao.getDocumentById(documentId)
                ?: return@withContext Result.failure(Exception("文档不存在"))

            val now = System.currentTimeMillis()
            Log.d(TAG, "移动文档: $documentId -> 文件夹:$targetFolderId")

            // 更新本地
            val updatedDoc = document.copy(
                folderId = targetFolderId,
                updatedAt = now,
                isDirty = true
            )
            documentDao.insertDocument(updatedDoc)

            // 同步到云端
            val token = SessionManager.token(context)
            val cloudId = document.cloudId ?: documentId.toLongOrNull()

            if (!token.isNullOrEmpty() && cloudId != null) {
                try {
                    val authHeader = "Bearer $token"
                    documentApi.updateDocument(
                        authHeader,
                        cloudId.toString(),
                        UpdateDocumentRequest(folderId = targetFolderId)
                    )
                    documentDao.insertDocument(updatedDoc.copy(isDirty = false, lastSyncedAt = now))
                } catch (e: Exception) {
                    Log.w(TAG, "云端同步移动失败: ${e.message}")
                }
            }

            val pages = pageDao.getPagesByDocumentOnce(documentId)
            val domainDoc = updatedDoc.toDomain(pages).copy(isFavorite = favoriteStore.isFavorite(documentId))
            Result.success(domainDoc)
        } catch (e: Exception) {
            Log.e(TAG, "移动文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 11. 复制文档
     *
     * @param documentId 源文档ID
     * @param newTitle 新文档标题（可选）
     * @param targetFolderId 目标文件夹（可选）
     * @return 复制后的新文档
     */
    suspend fun copy(
        documentId: String,
        newTitle: String? = null,
        targetFolderId: String? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val sourceDoc = documentDao.getDocumentWithPages(documentId)
                ?: return@withContext Result.failure(Exception("源文档不存在"))

            val now = System.currentTimeMillis()
            val copyTitle = newTitle ?: "${sourceDoc.document.title}_副本"
            val newDocId = UUID.randomUUID().toString()

            Log.d(TAG, "复制文档: $documentId -> $newDocId ($copyTitle)")

            // 复制本地文件
            val newPaths = mutableListOf<String>()
            sourceDoc.pages.sortedBy { it.order }.forEachIndexed { index, page ->
                val sourcePath = page.imagePath
                if (!sourcePath.startsWith("http", ignoreCase = true)) {
                    val savedPath = saveImageToLocal(sourcePath, copyTitle, index + 1)
                    if (savedPath != null) {
                        newPaths.add(savedPath)
                    }
                } else {
                    newPaths.add(sourcePath) // 保持远程URL
                }
            }

            // 创建新文档实体
            val newDocEntity = DocumentEntity(
                id = newDocId,
                title = copyTitle,
                folderId = targetFolderId ?: sourceDoc.document.folderId,
                createdAt = now,
                updatedAt = now,
                pageCount = newPaths.size,
                thumbnailUrl = newPaths.firstOrNull(),
                isCloud = false,
                cloudId = null,
                syncStatus = "pending",
                isDirty = true
            )

            // 创建新页面实体
            val newPageEntities = newPaths.mapIndexed { index, path ->
                PageEntity(
                    id = "${newDocId}_${index + 1}",
                    documentId = newDocId,
                    imagePath = path,
                    thumbPath = path,
                    order = index + 1,
                    isDownloaded = true,
                    syncStatus = "pending",
                    isDirty = true
                )
            }

            // 写入数据库
            documentDao.insertDocument(newDocEntity)
            pageDao.insertPages(newPageEntities)

            Log.d(TAG, "文档复制成功: $newDocId")
            val domainDoc = newDocEntity.toDomain(newPageEntities).copy(isFavorite = false)
            Result.success(domainDoc)
        } catch (e: Exception) {
            Log.e(TAG, "复制文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    // ==================== 页面编辑操作 ====================

    /**
     * 12. 保存编辑后的页面
     *
     * @param documentId 文档ID
     * @param editedImagePaths 编辑后的图片路径列表
     * @param editedPageIndex 编辑的页面索引（从0开始）
     * @return 更新后的文档
     */
    suspend fun saveEditedPage(
        documentId: String,
        editedImagePaths: List<String>,
        editedPageIndex: Int
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            val document = documentDao.getDocumentById(documentId)
                ?: return@withContext Result.failure(Exception("文档不存在"))

            val pages = pageDao.getPagesByDocumentOnce(documentId).toMutableList()

            if (editedPageIndex < 0 || editedPageIndex >= pages.size) {
                return@withContext Result.failure(Exception("页面索引无效"))
            }

            Log.d(TAG, "保存编辑页面: $documentId, 索引=$editedPageIndex")

            val now = System.currentTimeMillis()
            val page = pages[editedPageIndex]

            val newSourcePath = editedImagePaths.getOrNull(editedPageIndex)
                ?: return@withContext Result.failure(Exception("无效的编辑图片"))

            // 保存编辑后的图片
            val savedPath = saveImageToLocal(newSourcePath, document.title, page.order)
                ?: newSourcePath

            // 删除原图文件（仅本地路径且不同于新文件），避免旧图遗留
            if (page.imagePath != savedPath && !page.imagePath.startsWith("http", true) && !page.imagePath.startsWith("content://")) {
                runCatching {
                    val oldFile = File(page.imagePath)
                    if (oldFile.exists()) oldFile.delete()
                }
            }

            // 更新页面
            pages[editedPageIndex] = page.copy(
                imagePath = savedPath,
                thumbPath = savedPath,
                isDirty = true,
                syncStatus = "pending"
            )

            // 更新数据库
            pageDao.insertPages(listOf(pages[editedPageIndex]))
            documentDao.insertDocument(document.copy(updatedAt = now, isDirty = true))

            // 后台同步到云端
            ioScope.launch {
                syncPagesToCloud(document, pages)
            }

            val domainDoc = document.toDomain(pages).copy(isFavorite = favoriteStore.isFavorite(documentId))
            Result.success(domainDoc)
        } catch (e: Exception) {
            Log.e(TAG, "保存编辑页面失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 13. 替换所有页面
     *
     * @param documentId 文档ID
     * @param newImagePaths 新的图片路径列表
     * @return 更新后的文档
     */
    suspend fun replaceAllPages(
        documentId: String,
        newImagePaths: List<String>
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            if (newImagePaths.isEmpty()) {
                return@withContext Result.failure(Exception("图片列表为空"))
            }

            val document = documentDao.getDocumentById(documentId)
                ?: return@withContext Result.failure(Exception("文档不存在"))

            val now = System.currentTimeMillis()
            Log.d(TAG, "替换所有页面: $documentId, ${newImagePaths.size}页")

            // 保存新图片
            val savedPaths = mutableListOf<String>()
            newImagePaths.forEachIndexed { index, path ->
                val savedPath = saveImageToLocal(path, document.title, index + 1)
                savedPaths.add(savedPath ?: path)
            }

            // 创建新页面实体
            val newPageEntities = savedPaths.mapIndexed { index, path ->
                PageEntity(
                    id = "${documentId}_${UUID.randomUUID()}",
                    documentId = documentId,
                    imagePath = path,
                    thumbPath = path,
                    order = index + 1,
                    isDownloaded = true,
                    syncStatus = "pending",
                    isDirty = true
                )
            }

            // 删除旧页面，插入新页面
            pageDao.deletePagesByDocument(documentId)
            pageDao.insertPages(newPageEntities)

            val updatedDoc = document.copy(
                pageCount = savedPaths.size,
                thumbnailUrl = savedPaths.firstOrNull(),
                updatedAt = now,
                isDirty = true,
                syncStatus = "pending"
            )
            documentDao.insertDocument(updatedDoc)

            // 后台同步
            ioScope.launch {
                syncPagesToCloud(updatedDoc, newPageEntities)
            }

            val domainDoc = updatedDoc.toDomain(newPageEntities).copy(isFavorite = favoriteStore.isFavorite(documentId))
            Result.success(domainDoc)
        } catch (e: Exception) {
            Log.e(TAG, "替换所有页面失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    // ==================== 搜索操作 ====================

    /**
     * 14. 搜索文档
     *
     * @param keyword 搜索关键词
     * @return 匹配的文档列表
     */
    suspend fun search(keyword: String): Result<List<Document>> = withContext(Dispatchers.IO) {
        try {
            if (keyword.isBlank()) {
                return@withContext Result.success(emptyList())
            }

            Log.d(TAG, "搜索文档: $keyword")

            // 本地搜索
            val allDocs = documentDao.getAllDocumentsOnce()
            val matchedDocs = allDocs.filter { doc ->
                doc.title.contains(keyword, ignoreCase = true)
            }

            val results = mutableListOf<Document>()
            for (doc in matchedDocs) {
                 val pages = pageDao.getPagesByDocumentOnce(doc.id)
                 var domainDoc = doc.toDomain(pages)
                 domainDoc = domainDoc.copy(isFavorite = favoriteStore.isFavorite(doc.id))
                 results.add(signDocumentUrls(domainDoc))
            }

            Result.success(results)
        } catch (e: Exception) {
            Log.e(TAG, "搜索文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    // ==================== 辅助操作 ====================

    /**
     * 获取文档列表
     * - 自动对私有OSS URL签名
     *
     * @param folderId 文件夹ID（可选）
     * @param page 页码
     * @param pageSize 每页数量
     * @return 文档列表（URL已签名）
     */
    suspend fun list(
        folderId: String? = null,
        page: Int = 1,
        pageSize: Int = 20
    ): Result<List<Document>> = withContext(Dispatchers.IO) {
        try {
            // 获取本地缓存
            val cached = if (folderId == null) {
                documentDao.getRecentDocumentsWithPages(pageSize)
            } else {
                documentDao.getDocumentsWithPagesByFolderOnce(folderId)
            }

            // 🔍 日志：检查本地缓存中的水印文档
            Log.d(TAG, "📋 DocumentService.list: 本地缓存共 ${cached.size} 个文档")
            cached.forEach { doc ->
                Log.d(TAG, "   - id=${doc.document.id}, title=${doc.document.title}, docType=${doc.document.docType}, isDeleted=${doc.document.isDeleted}")
            }
            val watermarkDocs = cached.filter { it.document.docType == "watermark_removal" }
            Log.d(TAG, "📋 其中水印文档: ${watermarkDocs.size} 个")

            // 创建 id -> cloudId 映射，用于后续去重
            val idToCloudId = cached.associate {
                it.document.id to it.document.cloudId
            }

            val localDocs = cached.map {
                it.toDomain().copy(isFavorite = favoriteStore.isFavorite(it.document.id))
            }

            // 尝试获取云端数据
            val token = SessionManager.token(context)
            if (!token.isNullOrEmpty()) {
                try {
                    val authHeader = "Bearer $token"
                    val response = documentApi.getDocuments(authHeader, folderId, page, pageSize)

                    if (response.isSuccessful && response.body()?.code == 0) {
                        val remoteDtos = response.body()?.data?.list ?: emptyList()

                        // 缓存远程数据
                        remoteDtos.forEach { dto ->
                            cacheRemoteDocument(dto)
                        }

                        // 收集云端文档的 cloudId 集合
                        val remoteCloudIds = remoteDtos.map { it.id }.toSet()

                        val remoteDocs = remoteDtos.mapNotNull { dto ->
                            // Fetch the updated/inserted entity to return correct ID
                            val entity = documentDao.getDocumentByCloudId(dto.id)
                                ?: documentDao.getDocumentById(dto.id.toString())

                            if (entity != null) {
                                val pages = pageDao.getPagesByDocumentOnce(entity.id)
                                val domain = entity.toDomain(pages)
                                domain.copy(isFavorite = favoriteStore.isFavorite(domain.id))
                            } else {
                                null
                            }
                        }

                        // 🔧 关键修复：基于 cloudId 和 id 双重去重
                        // 1. 先按 id 去重
                        // 2. 再过滤掉 localDocs 中已存在于 remoteDocs（按 cloudId）的文档
                        val filteredLocalDocs = localDocs.filter { doc ->
                            val cloudId = idToCloudId[doc.id]
                            // 保留没有 cloudId 的本地文档，或 cloudId 不在远程列表中的文档
                            cloudId == null || cloudId !in remoteCloudIds
                        }

                        val merged = (remoteDocs + filteredLocalDocs)
                            .distinctBy { it.id }
                            .sortedByDescending { it.updatedAt }
                            .take(pageSize)
                            .map { signDocumentUrls(it) }

                        return@withContext Result.success(merged)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "获取云端列表失败: ${e.message}")
                }
            }

            // 本地数据也需要签名（可能有远程URL）
            val signedLocalDocs = localDocs
                .sortedByDescending { it.updatedAt }
                .map { signDocumentUrls(it) }

            Result.success(signedLocalDocs)
        } catch (e: Exception) {
            Log.e(TAG, "获取文档列表失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量删除文档
     *
     * @param documentIds 文档ID列表
     * @return 操作结果
     */
    suspend fun batchDelete(documentIds: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "批量删除: ${documentIds.size}个文档")

            // 删除云端（如有云端ID则必须成功才继续）
            val token = SessionManager.token(context)
            val cloudIds = documentIds.mapNotNull { it.toLongOrNull() }

            if (cloudIds.isNotEmpty()) {
                if (token.isNullOrEmpty()) {
                    return@withContext Result.failure(Exception("Cloud delete requires login"))
                }

                val authHeader = "Bearer $token"
                val response = documentApi.batchDeleteDocuments(authHeader, BatchDeleteRequest(cloudIds))
                if (!response.isSuccessful || response.body()?.code != 0) {
                    val message = response.body()?.message ?: "HTTP ${response.code()}"
                    Log.w(TAG, "Cloud batch delete failed: $message")
                    return@withContext Result.failure(Exception("Cloud batch delete failed: $message"))
                }
                Log.d(TAG, "Cloud batch delete success")
            }

            // 删除本地
            documentIds.forEach { id ->
                val doc = documentDao.getDocumentById(id)
                deleteLocalFiles(id, doc?.title)
                documentDao.deleteDocumentById(id)
            }

            Log.d(TAG, "批量删除成功")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "批量删除失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 同步所有待同步文档
     *
     * @return 同步结果
     */
    suspend fun syncPending(): Result<SyncResult> = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        var docCount = 0
        val pageCount = 0

        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.success(SyncResult(success = true))
            }

            val pendingDocs = documentDao.getPendingDocuments()
            Log.d(TAG, "待同步文档: ${pendingDocs.size}个")

            pendingDocs.forEach { doc ->
                try {
                    if (doc.isDeleted && doc.cloudId != null) {
                        // 删除操作
                        delete(doc.id)
                    } else if (doc.cloudId != null) {
                        // 更新操作
                        upload(doc.id)
                    } else {
                        // 新建上传
                        upload(doc.id)
                    }
                    docCount++
                } catch (e: Exception) {
                    Log.w(TAG, "同步文档 ${doc.id} 失败: ${e.message}")
                }
            }

            val duration = System.currentTimeMillis() - startTime
            Log.d(TAG, "同步完成: $docCount 个文档, 耗时 ${duration}ms")

            Result.success(
                SyncResult(
                    syncType = "pending",
                    documentCount = docCount,
                    pageCount = pageCount,
                    success = true,
                    duration = duration
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "同步失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    // ==================== 私有方法 ====================

    private fun generateDocumentTitle(docType: String? = null): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        val prefix = when (docType) {
            "scan_ppt" -> "PPT"
            "scan_whiteboard" -> "白板"
            "scan_handwriting" -> "手写板"
            else -> "扫描件"
        }
        return "${prefix}_${sdf.format(Date())}"
    }

    private suspend fun uploadFileWithRetry(
        localFilePath: String,
        fileType: String,
        maxRetries: Int = 2,
        baseDelayMs: Long = 300L
    ): Result<FileUploadManager.UploadResult> {
        var attempt = 0
        var lastError: Throwable? = null
        while (attempt <= maxRetries) {
            val result = uploadManager.uploadFile(localFilePath, fileType)
            if (result.isSuccess) {
                return result
            }
            lastError = result.exceptionOrNull()
            attempt++
            if (attempt <= maxRetries) {
                delay(baseDelayMs * attempt)
            }
        }
        return Result.failure(lastError ?: Exception("上传失败"))
    }

    private fun saveImageToLocal(sourcePath: String, documentTitle: String, pageNumber: Int): String? {
        return try {
            val docDir = File(FileUtil.getDocumentsDir(context), documentTitle)
            if (!docDir.exists()) {
                docDir.mkdirs()
            }

            val targetFile = File(docDir, "page_$pageNumber.jpg")
            val sourceFile = File(sourcePath)

            if (sourceFile.exists()) {
                val sourceAbsolute = sourceFile.absolutePath
                val targetAbsolute = targetFile.absolutePath
                if (sourceAbsolute == targetAbsolute) {
                    return targetAbsolute
                }
                sourceFile.copyTo(targetFile, overwrite = true)
                targetFile.absolutePath
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "保存图片失败: ${e.message}")
            null
        }
    }

    private fun renameLocalFolder(oldTitle: String, newTitle: String) {
        try {
            val docsDir = FileUtil.getDocumentsDir(context)
            val oldDir = File(docsDir, oldTitle)
            val newDir = File(docsDir, newTitle)

            if (oldDir.exists() && !newDir.exists()) {
                oldDir.renameTo(newDir)
                Log.d(TAG, "本地文件夹重命名: $oldTitle -> $newTitle")
            }
        } catch (e: Exception) {
            Log.e(TAG, "重命名本地文件夹失败: ${e.message}")
        }
    }

    private suspend fun deleteLocalFiles(documentId: String, documentTitle: String?) {
        try {
            // 删除文档目录
            val docsDir = FileUtil.getDocumentsDir(context)

            // 按标题查找
            documentTitle?.let {
                val dirByTitle = File(docsDir, it)
                if (dirByTitle.exists()) {
                    dirByTitle.deleteRecursively()
                }
            }

            // 按ID查找
            val dirById = File(docsDir, documentId)
            if (dirById.exists()) {
                dirById.deleteRecursively()
            }

            // 删除关联的本地文件记录
            documentId.toLongOrNull()?.let { longId ->
                val localFiles = localFileDao.getFilesByDocumentId(longId)
                localFiles.forEach { file ->
                    File(file.localPath).delete()
                    localFileDao.delete(file)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "删除本地文件失败: ${e.message}")
        }
    }

    private suspend fun cacheRemoteDocument(dto: DocumentDto) {
        val entityFromDto = dto.toEntity()
        val pages = dto.toPageEntities()

        // 1. Check if a document with this cloudId already exists (e.g. uploaded local doc)
        val existingByCloudId = documentDao.getDocumentByCloudId(dto.id)

        // 2. Check if a document with this ID (as string) exists
        val existingById = documentDao.getDocumentById(dto.id.toString())

        // 3. Check if an id_photo placeholder with the same idPhotoId exists
        val existingByIdPhotoId = entityFromDto.idPhotoId?.let { idPhotoId ->
            documentDao.getDocumentByIdPhotoId(idPhotoId)
        }

        val finalEntity = when {
            existingByCloudId != null -> {
                // Found by cloudId: update this record while keeping its local ID
                // 🔧 关键修复：保留本地的 localFolderId，避免云端同步时覆盖本地文件夹分类
                // 🔧 关键修复：保留本地的 ocrContent，避免云端同步时覆盖（云端列表不返回此字段）
                entityFromDto.copy(
                    id = existingByCloudId.id,
                    folderId = existingByCloudId.folderId ?: entityFromDto.folderId,
                    localFolderId = existingByCloudId.localFolderId, // 保留本地文件夹分类
                    ocrContent = entityFromDto.ocrContent ?: existingByCloudId.ocrContent // 保留本地 OCR 内容
                )
            }
            existingById != null -> {
                // Found by ID: update this record
                // 🔧 关键修复：保留本地的 localFolderId
                // 🔧 关键修复：保留本地的 ocrContent
                entityFromDto.copy(
                    folderId = existingById.folderId ?: entityFromDto.folderId,
                    localFolderId = existingById.localFolderId, // 保留本地文件夹分类
                    ocrContent = entityFromDto.ocrContent ?: existingById.ocrContent // 保留本地 OCR 内容
                )
            }
            existingByIdPhotoId != null -> {
                // Found existing id_photo placeholder: reuse its local ID and upgrade to cloud record
                entityFromDto.copy(
                    id = existingByIdPhotoId.id,
                    folderId = existingByIdPhotoId.folderId ?: entityFromDto.folderId,
                    localFolderId = existingByIdPhotoId.localFolderId,
                    ocrContent = entityFromDto.ocrContent ?: existingByIdPhotoId.ocrContent
                )
            }
            else -> {
                // New record
                entityFromDto
            }
        }

        // 🔧 关键修复：删除可能存在的重复记录
        // 情况1：当找到了本地文档时，删除以 cloudId 为 id 的旧记录
        if (finalEntity.cloudId != null && finalEntity.id != finalEntity.cloudId.toString()) {
            val oldDuplicateId = finalEntity.cloudId.toString()
            val oldDuplicate = documentDao.getDocumentById(oldDuplicateId)
            if (oldDuplicate != null) {
                pageDao.deletePagesByDocument(oldDuplicateId)
                documentDao.deleteDocumentById(oldDuplicateId)
            }
        }

        // 情况2：检查是否存在另一个具有相同 cloudId 但不同 id 的记录（处理竞态条件）
        if (existingByCloudId == null && existingById == null && finalEntity.cloudId != null) {
            // 新记录即将被创建，但可能存在一个已上传的本地文档（cloudId已设置但查询时还没看到）
            // 延迟一下再次检查，以防止竞态条件
            val recheckByCloudId = documentDao.getDocumentByCloudId(dto.id)
            if (recheckByCloudId != null && recheckByCloudId.id != finalEntity.id) {
                // 发现有本地文档已经有这个 cloudId，使用它的 id
                val correctedEntity = entityFromDto.copy(id = recheckByCloudId.id)
                documentDao.insertDocument(correctedEntity)
                if (pages.isNotEmpty()) {
                    val fixedPages = pages.map { it.copy(documentId = correctedEntity.id) }
                    pageDao.deletePagesByDocument(correctedEntity.id)
                    pageDao.insertPages(fixedPages)
                }
                return
            }
        }

        documentDao.insertDocument(finalEntity)

        if (pages.isNotEmpty()) {
            // Need to map page entities to the correct document ID
            val fixedPages = pages.map { it.copy(documentId = finalEntity.id) }
            pageDao.deletePagesByDocument(finalEntity.id)
            pageDao.insertPages(fixedPages)
        }
        // 🔧 关键保护：列表API没有返回pages时，保留现有缓存（不做任何操作）
    }

    private suspend fun createCloudDocument(
        title: String,
        uploadedFiles: List<FileUploadManager.UploadResult>,
        folderId: String?,
        docType: String? = null
    ): Document? {
        val token = SessionManager.token(context) ?: return null
        val authHeader = "Bearer $token"

        try {
            val files = uploadedFiles.mapIndexed { index, file ->
                val localFile = File(file.localPath)
                val fileSize = localFile.takeIf { it.exists() }?.length() ?: 0L

                CreateFromFilesFile(
                    url = file.ossUrl,
                    processedUrl = file.ossUrl,
                    thumbnailUrl = file.ossUrl,
                    width = null,
                    height = null,
                    fileSize = fileSize,
                    enhanceMode = "auto",
                    pageNumber = index + 1,
                    metadata = null,
                    mimeType = resolveMimeType(file.localPath),
                    type = "page"
                )
            }

            // 使用传入的docType，如果为空则默认为"image"
            val finalDocType = docType ?: CertificateType.IMAGE

            val request = CreateFromFilesRequest(
                docName = title,
                docType = finalDocType,
                folderId = folderId?.toLongOrNull(),
                files = files
            )

            val response = documentApi.createDocumentFromFiles(authHeader, request)

            Log.d(TAG, "createCloudDocument: response.isSuccessful=${response.isSuccessful}, code=${response.code()}")

            if (response.isSuccessful) {
                val body = response.body()
                Log.d(TAG, "createCloudDocument: body.code=${body?.code}, body.message=${body?.message}")

                if (body?.code == 0) {
                    val data = body.data
                    Log.d(TAG, "createCloudDocument: data.success=${data?.success}, data.data=${data?.data}")

                    // 优先使用便捷属性，如果为空则尝试直接访问内部 data
                    val docId = data?.documentId?.toString()
                        ?: data?.data?.documentId?.toString()
                        ?: data?.data?.id?.toString()

                    Log.d(TAG, "createCloudDocument: docId=$docId")

                    if (docId == null) {
                        Log.e(TAG, "createCloudDocument: 无法获取 documentId，data=$data")
                        return null
                    }

                    return Document(
                        id = docId,
                        title = title,
                        folderId = folderId,
                        createdAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                        pages = uploadedFiles.mapIndexed { index, file ->
                            Page(
                                id = "${docId}_${index + 1}",
                                documentId = docId,
                                imagePath = file.ossUrl,
                                thumbPath = file.ossUrl,
                                order = index + 1
                            )
                        }
                    )
                } else {
                    Log.e(TAG, "createCloudDocument: API返回错误 code=${body?.code}, message=${body?.message}")
                }
            } else {
                Log.e(TAG, "createCloudDocument: HTTP错误 code=${response.code()}, error=${response.errorBody()?.string()}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "创建云端文档失败: ${e.message}", e)
        }
        return null
    }

    /**
     * 保存 OCR 内容到本地文件（作为持久化备份）
     * 文件路径: documents/ocr_cache/{documentId}.txt
     * 此文件与账号无关，只要不删除文档就会一直存在
     */
    fun saveOcrContentToLocalFile(documentId: String, ocrContent: String) {
        try {
            val ocrCacheDir = File(FileUtil.getDocumentsDir(context), "ocr_cache")
            if (!ocrCacheDir.exists()) {
                ocrCacheDir.mkdirs()
            }
            val ocrFile = File(ocrCacheDir, "$documentId.txt")
            ocrFile.writeText(ocrContent, Charsets.UTF_8)
            Log.d(TAG, "OCR 内容已备份到本地: ${ocrFile.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "保存 OCR 备份失败: ${e.message}", e)
        }
    }

    /**
     * 从本地文件读取 OCR 内容（备份）
     * @return OCR 内容，如果文件不存在返回 null
     */
    fun loadOcrContentFromLocalFile(documentId: String): String? {
        try {
            val ocrCacheDir = File(FileUtil.getDocumentsDir(context), "ocr_cache")
            val ocrFile = File(ocrCacheDir, "$documentId.txt")
            Log.d(TAG, "尝试读取 OCR 备份文件: ${ocrFile.absolutePath}, 存在: ${ocrFile.exists()}")
            if (ocrFile.exists()) {
                val content = ocrFile.readText(Charsets.UTF_8)
                Log.d(TAG, "从本地备份加载 OCR 内容成功: $documentId, 长度: ${content.length}")
                return content
            } else {
                Log.w(TAG, "OCR 备份文件不存在: ${ocrFile.absolutePath}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "读取 OCR 备份失败: ${e.message}", e)
        }
        return null
    }

    private fun resolveMimeType(path: String): String {
        val cleanPath = path.substringBefore("?")
        val extension = cleanPath.substringAfterLast('.', "").lowercase(Locale.getDefault())
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "image/jpeg"
    }

    private suspend fun syncPagesToCloud(document: DocumentEntity, pages: List<PageEntity>) {
        val token = SessionManager.token(context) ?: return
        val cloudDocId = document.cloudId ?: document.id.toLongOrNull() ?: return

        try {
            val authHeader = "Bearer $token"
            val nextCloudOrder = fetchNextCloudPageOrder(authHeader, cloudDocId.toString())
            var currentOrder = nextCloudOrder

            // 上传需要同步的页面
            // 使用 order = -1 表示追加到末尾，避免与云端已有页面位置冲突
            pages.filter { it.isDirty && !it.imagePath.startsWith("http", ignoreCase = true) }
                .forEach { page ->
                    val uploadResult = uploadManager.uploadFile(
                        localFilePath = page.imagePath,
                        fileType = LocalFileEntity.TYPE_IMAGE
                    )
                    if (uploadResult.isSuccess) {
                        val ossUrl = uploadResult.getOrThrow().ossUrl
                        val orderToSend = currentOrder ?: -1
                        val request = CreatePageRequest(imageUrl = ossUrl, order = orderToSend)
                        documentApi.addPage(authHeader, cloudDocId.toString(), request)
                        if (orderToSend > 0) {
                            currentOrder = orderToSend + 1
                        }
                    }
                }

            // 重排序
            val pageIds = pages.mapNotNull { it.cloudId ?: it.id.toLongOrNull() }
            if (pageIds.size == pages.size) {
                documentApi.reorderPages(
                    authHeader,
                    cloudDocId.toString(),
                    ReorderPagesRequest(pageIds)
                )
            }

            // 更新同步状态
            val now = System.currentTimeMillis()
            documentDao.insertDocument(
                document.copy(
                    syncStatus = "synced",
                    isDirty = false,
                    lastSyncedAt = now
                )
            )
            pageDao.insertPages(
                pages.map { it.copy(syncStatus = "synced", isDirty = false) }
            )
        } catch (e: Exception) {
            Log.e(TAG, "云端同步页面失败: ${e.message}")
        }
    }

    private suspend fun fetchNextCloudPageOrder(authHeader: String, cloudDocId: String): Int? {
        return try {
            val response = documentApi.getDocumentPages(authHeader, cloudDocId)
            if (!response.isSuccessful || response.body()?.code != 0) {
                Log.w(TAG, "获取云端页面失败: code=${response.code()}, message=${response.body()?.message}")
                return null
            }
            val serverPages = response.body()?.data?.data.orEmpty()
            val maxPageNumber = serverPages.mapNotNull { it.pageNumber }.maxOrNull() ?: 0
            val maxSortOrder = serverPages.mapNotNull { it.sortOrder ?: it.order.takeIf { order -> order > 0 } }.maxOrNull() ?: 0
            val maxOrder = maxOf(maxPageNumber, maxSortOrder, serverPages.size)
            (maxOrder + 1).takeIf { it > 0 }
        } catch (e: Exception) {
            Log.w(TAG, "获取云端页面序号异常: ${e.message}")
            null
        }
    }

    /**
     * 将本地文档同步到云端
     * 用于未登录状态扫描后，登录后将文档上传到云端
     *
     * @param localDocumentId 本地文档ID
     * @param docType 文档类型，如 "image"、"word"、"excel" 等，为空时默认为 "image"
     * @return 创建的云端文档
     */
    suspend fun syncLocalDocumentToCloud(localDocumentId: String, docType: String? = null): Result<Document> = withContext(Dispatchers.IO) {
        Log.d(TAG, ">>> syncLocalDocumentToCloud 开始: localDocumentId=$localDocumentId, docType=$docType")
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                Log.e(TAG, "syncLocalDocumentToCloud: 未登录")
                return@withContext Result.failure(Exception("未登录，无法同步到云端"))
            }

            // 1. 获取本地文档信息
            val localDocument = documentDao.getDocumentById(localDocumentId)
            if (localDocument == null) {
                Log.e(TAG, "syncLocalDocumentToCloud: 本地文档不存在 id=$localDocumentId")
                return@withContext Result.failure(Exception("本地文档不存在"))
            }
            Log.d(TAG, "syncLocalDocumentToCloud: 找到本地文档 title=${localDocument.title}")

            val localPages = pageDao.getPagesByDocumentOnce(localDocumentId)
            Log.d(TAG, "syncLocalDocumentToCloud: 查询到 ${localPages.size} 个页面")
            if (localPages.isEmpty()) {
                Log.e(TAG, "syncLocalDocumentToCloud: 文档没有页面")
                return@withContext Result.failure(Exception("文档没有页面"))
            }

            // 2. 获取本地图片路径
            val imagePaths = localPages.sortedBy { it.order }.mapNotNull { page ->
                val path = page.imagePath
                val isHttp = path.startsWith("http")
                val exists = !isHttp && File(path).exists()
                Log.d(TAG, "syncLocalDocumentToCloud: 页面${page.order} path=$path, isHttp=$isHttp, exists=$exists")
                path.takeIf { !isHttp && exists }
            }

            if (imagePaths.isEmpty()) {
                Log.e(TAG, "syncLocalDocumentToCloud: 没有可用的本地图片（全部是URL或文件不存在）")
                return@withContext Result.failure(Exception("没有可用的本地图片"))
            }

            Log.d(TAG, "同步本地文档到云端: $localDocumentId, ${imagePaths.size}张图片")

            // 3. 上传图片到OSS
            Log.d(TAG, ">>> 开始上传图片到OSS...")
            val uploadResult = uploadManager.uploadFiles(imagePaths) { current, total ->
                Log.d(TAG, "OSS上传进度: $current/$total")
            }
            if (uploadResult.isFailure) {
                val error = uploadResult.exceptionOrNull()
                Log.e(TAG, "OSS上传失败: ${error?.message}", error)
                return@withContext Result.failure(error ?: Exception("上传图片失败"))
            }

            val uploadedFiles = uploadResult.getOrThrow()
            Log.d(TAG, "<<< OSS上传成功: ${uploadedFiles.size}张图片")
            uploadedFiles.forEachIndexed { index, file ->
                Log.d(TAG, "  文件$index: fileId=${file.fileId}, ossUrl=${file.ossUrl.take(60)}...")
            }

            // 4. 创建云端文档（传递docType参数）
            Log.d(TAG, ">>> 开始调用 create-from-files API, docType=$docType")
            val cloudDoc = createCloudDocument(localDocument.title, uploadedFiles, localDocument.folderId, docType)
            if (cloudDoc == null) {
                Log.e(TAG, "<<< create-from-files 失败: cloudDoc 为 null")
                return@withContext Result.failure(Exception("云端文档创建失败"))
            }

            val cloudDocId = cloudDoc.id.toLongOrNull()
            Log.d(TAG, "<<< create-from-files 成功: cloudId=$cloudDocId, title=${cloudDoc.title}")

            // 5. 关联本地文件到云端文档
            if (cloudDocId != null) {
                Log.d(TAG, "关联文件到云端文档...")
                val fileIds = uploadedFiles.map { file -> file.fileId }
                uploadManager.linkFilesToDocument(fileIds, cloudDocId)
            }

            // 6. 删除本地文档（避免重复）
            documentDao.deleteDocumentById(localDocumentId)
            pageDao.deletePagesByDocument(localDocumentId)
            Log.d(TAG, "本地文档已删除: $localDocumentId")

            Log.d(TAG, "<<< syncLocalDocumentToCloud 完成")
            Result.success(cloudDoc)
        } catch (e: Exception) {
            Log.e(TAG, "同步本地文档到云端失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 同步增强后的文档到云端（同时上传原图和处理后的图）
     * 类似去手写文档的处理方式，设置 originalUrl 和 processedUrl
     *
     * @param localDocumentId 本地文档ID
     * @param originalPaths 原图路径列表
     * @param processedPaths 处理后图片路径列表
     * @param docType 文档类型
     * @return 创建的云端文档
     */
    suspend fun syncEnhancedDocumentWithOriginals(
        localDocumentId: String,
        originalPaths: List<String>,
        processedPaths: List<String>,
        docType: String? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        Log.d(TAG, ">>> syncEnhancedDocumentWithOriginals 开始: localDocumentId=$localDocumentId")
        Log.d(TAG, "    原图数量: ${originalPaths.size}, 处理后图片数量: ${processedPaths.size}")
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录，无法同步到云端"))
            }
            val authHeader = "Bearer $token"

            // 1. 获取本地文档信息
            val localDocument = documentDao.getDocumentById(localDocumentId)
            if (localDocument == null) {
                return@withContext Result.failure(Exception("本地文档不存在"))
            }

            if (originalPaths.size != processedPaths.size) {
                return@withContext Result.failure(Exception("原图和处理后图片数量不匹配"))
            }

            val filesList = mutableListOf<CreateFromFilesFile>()
            val originalOssUrls = mutableListOf<String>()
            var totalFileSize = 0L

            data class PageUploadResult(
                val index: Int,
                val processedOssUrl: String,
                val originalOssUrl: String,
                val processedLocalPath: String,
                val fileSize: Long
            )

            // 2. 逐页上传原图和处理后的图（每页内并行，页间限并发）
            val pageSemaphore = Semaphore(3)
            val pageResults = coroutineScope {
                originalPaths.indices.map { index ->
                    async(Dispatchers.IO) {
                        pageSemaphore.withPermit {
                            val originalPath = originalPaths[index]
                            val processedPath = processedPaths[index]

                            Log.d(TAG, "处理第 ${index + 1}/${originalPaths.size} 页...")

                            val processedDeferred = async {
                                uploadFileWithRetry(
                                    localFilePath = processedPath,
                                    fileType = LocalFileEntity.TYPE_IMAGE
                                )
                            }
                            val originalDeferred = if (processedPath == originalPath) {
                                processedDeferred
                            } else {
                                async {
                                    uploadFileWithRetry(
                                        localFilePath = originalPath,
                                        fileType = LocalFileEntity.TYPE_IMAGE
                                    )
                                }
                            }

                            val processedUploadResult = processedDeferred.await()
                            val originalUploadResult = originalDeferred.await()

                            val processedOssUrl = if (processedUploadResult.isSuccess) {
                                processedUploadResult.getOrThrow().ossUrl
                            } else if (originalUploadResult.isSuccess) {
                                Log.w(TAG, "第 ${index + 1} 页处理图上传失败，回退使用原图作为处理图")
                                originalUploadResult.getOrThrow().ossUrl
                            } else {
                                Log.e(TAG, "第 ${index + 1} 页处理后图片上传失败")
                                throw Exception("第 ${index + 1} 页处理后图片上传失败")
                            }

                            val originalOssUrl = if (originalUploadResult.isSuccess) {
                                originalUploadResult.getOrThrow().ossUrl
                            } else if (processedUploadResult.isSuccess) {
                                Log.w(TAG, "第 ${index + 1} 页原图上传失败，使用处理图URL回退")
                                processedUploadResult.getOrThrow().ossUrl
                            } else {
                                Log.e(TAG, "第 ${index + 1} 页原图上传失败")
                                throw Exception("第 ${index + 1} 页原图上传失败")
                            }

                            val processedLocalPath = if (processedUploadResult.isSuccess) {
                                processedPath
                            } else {
                                originalPath
                            }

                            val fileSize = File(processedLocalPath).takeIf { it.exists() }?.length() ?: 0L

                            Log.d(TAG, "第 ${index + 1} 页上传完成: processedUrl=$processedOssUrl, originalUrl=$originalOssUrl")
                            PageUploadResult(
                                index = index,
                                processedOssUrl = processedOssUrl,
                                originalOssUrl = originalOssUrl,
                                processedLocalPath = processedLocalPath,
                                fileSize = fileSize
                            )
                        }
                    }
                }.awaitAll()
            }.sortedBy { it.index }

            pageResults.forEach { result ->
                originalOssUrls.add(result.originalOssUrl)
                totalFileSize += result.fileSize
                filesList.add(
                    CreateFromFilesFile(
                        url = result.processedOssUrl,
                        originalUrl = result.originalOssUrl,
                        processedUrl = result.processedOssUrl,
                        thumbnailUrl = result.processedOssUrl,
                        fileSize = result.fileSize,
                        mimeType = resolveMimeType(result.processedLocalPath),
                        pageNumber = result.index + 1,
                        enhanceMode = "auto",
                        type = "page"
                    )
                )
            }

            // 3. 调用 create-from-files API 创建文档
            val finalDocType = docType ?: CertificateType.IMAGE
            val request = CreateFromFilesRequest(
                docName = localDocument.title,
                docType = finalDocType,
                folderId = localDocument.folderId?.toLongOrNull(),
                files = filesList
            )

            Log.d(TAG, "调用 create-from-files API 创建 ${filesList.size} 页文档...")
            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val createResponse = response.body()?.data
                val cloudDocId = createResponse?.documentId
                    ?: createResponse?.data?.documentId
                    ?: createResponse?.data?.id

                if (cloudDocId != null) {
                    Log.d(TAG, "文档创建成功: documentId=$cloudDocId")

                    // 4. 缓存到本地数据库
                    val now = System.currentTimeMillis()
                    val docIdStr = cloudDocId.toString()

                    val documentEntity = DocumentEntity(
                        id = docIdStr,
                        cloudId = cloudDocId,
                        title = localDocument.title,
                        folderId = localDocument.folderId,
                        localFolderId = localDocument.localFolderId,
                        pageCount = filesList.size,
                        createdAt = now,
                        updatedAt = now,
                        isFavorite = localDocument.isFavorite,
                        fileSize = totalFileSize,
                        docType = finalDocType,
                        thumbnailUrl = filesList.firstOrNull()?.url,
                        isCloud = true,
                        syncStatus = "synced",
                        isDirty = false,
                        lastSyncedAt = now
                    )
                    documentDao.insertDocument(documentEntity)

                    // 创建页面实体
                    val pageEntities = filesList.mapIndexed { index, file ->
                        PageEntity(
                            id = "${docIdStr}_${index + 1}",
                            cloudId = null,
                            documentId = docIdStr,
                            imagePath = file.url,
                            thumbPath = file.thumbnailUrl ?: file.url,
                            ossUrl = file.url,
                            order = index + 1,
                            isDownloaded = false,
                            originalImagePath = originalOssUrls.getOrNull(index),
                            syncStatus = "synced",
                            isDirty = false
                        )
                    }
                    pageDao.deletePagesByDocument(docIdStr)
                    pageDao.insertPages(pageEntities)

                    // 5. 删除本地文档（避免重复）
                    if (localDocumentId != docIdStr) {
                        documentDao.deleteDocumentById(localDocumentId)
                        pageDao.deletePagesByDocument(localDocumentId)
                        Log.d(TAG, "本地文档已删除: $localDocumentId")
                    }

                    val cloudDoc = Document(
                        id = docIdStr,
                        title = localDocument.title,
                        folderId = localDocument.folderId,
                        createdAt = now,
                        updatedAt = now,
                        pages = filesList.mapIndexed { index, file ->
                            Page(
                                id = "${docIdStr}_${index + 1}",
                                documentId = docIdStr,
                                imagePath = file.url,
                                thumbPath = file.thumbnailUrl ?: file.url,
                                order = index + 1
                            )
                        },
                        pageCount = filesList.size,
                        isFavorite = localDocument.isFavorite
                    )

                    Log.d(TAG, "<<< syncEnhancedDocumentWithOriginals 完成")
                    Result.success(cloudDoc)
                } else {
                    Log.e(TAG, "创建文档成功但未返回 documentId")
                    Result.failure(Exception("创建文档失败：未返回文档ID"))
                }
            } else {
                Log.e(TAG, "创建文档失败: ${response.code()} - ${response.message()}")
                Result.failure(Exception("创建文档失败: ${response.body()?.message ?: response.message()}"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "syncEnhancedDocumentWithOriginals 失败: ${e.message}", e)
            Result.failure(e)
        }
    }
}
