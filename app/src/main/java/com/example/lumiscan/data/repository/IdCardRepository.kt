package com.example.lumiscan.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.webkit.MimeTypeMap
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.dao.IdCardDao
import com.example.lumiscan.data.local.database.entity.IdCardEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.entity.PageEntity
import com.example.lumiscan.data.remote.dto.CreateFromFilesFile
import com.example.lumiscan.data.remote.dto.CreateFromFilesRequest
import com.example.lumiscan.data.remote.dto.CreateFromFilesResponse
import kotlinx.coroutines.Dispatchers
import com.example.lumiscan.ui.adapter.CertificateItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

/**
 * 证件扫描文档仓库
 * 管理证件扫描文档的存储和读取，支持本地存储和云端同步
 */
class IdCardRepository(context: Context) {

    companion object {
        private const val TAG = "IdCardRepository"
        private const val ID_CARD_DIR = "id_cards"

        @Volatile
        private var instance: IdCardRepository? = null

        fun getInstance(context: Context): IdCardRepository {
            return instance ?: synchronized(this) {
                instance ?: IdCardRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val database = AppDatabase.getDatabase(appContext)
    private val idCardDao: IdCardDao = database.idCardDao()
    private val documentDao = database.documentDao()
    private val pageDao = database.pageDao()
    private val ossManager: OSSManager = OSSManager.getInstance(appContext)
    private val documentApi = RetrofitClient.getInstance().documentApi

    /**
     * 保存证件扫描文档（仅本地）
     * @param imagePaths 原图路径列表
     * @param title 标题
     * @param cardType 证件类型
     * @return 保存结果
     */
    suspend fun save(
        imagePaths: List<String>,
        title: String,
        cardType: String = "certificate_general"
    ): Result<IdCardEntity> = withContext(Dispatchers.IO) {
        try {
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()

            // 创建专属目录
            val idCardDir = File(FileUtil.getDocumentsDir(appContext), ID_CARD_DIR)
            val docDir = File(idCardDir, id)
            if (!docDir.exists()) {
                docDir.mkdirs()
            }

            val savedImagePaths = mutableListOf<String>()
            val savedThumbPaths = mutableListOf<String>()
            var totalFileSize = 0L

            // 复制每张原图到专属目录
            imagePaths.forEachIndexed { index, imagePath ->
                val sourceFile = File(imagePath)
                val destImageFile = File(docDir, "image_${index + 1}.jpg")
                sourceFile.copyTo(destImageFile, overwrite = true)
                savedImagePaths.add(destImageFile.absolutePath)
                totalFileSize += destImageFile.length()

                // 生成缩略图
                val thumbPath = generateThumbnail(destImageFile.absolutePath, docDir, index + 1)
                if (thumbPath != null) {
                    savedThumbPaths.add(thumbPath)
                }
            }

            val entity = IdCardEntity(
                id = id,
                title = title,
                imagePaths = IdCardEntity.pathsToString(savedImagePaths),
                thumbPaths = IdCardEntity.pathsToString(savedThumbPaths),
                pageCount = savedImagePaths.size,
                fileSize = totalFileSize,
                createdAt = now,
                updatedAt = now,
                cardType = cardType,
                remoteId = null,
                syncStatus = "local"
            )

            idCardDao.insert(entity)
            Log.d(TAG, "证件扫描文档已保存: id=$id, title=$title, cardType=$cardType, pageCount=${savedImagePaths.size}")

            Result.success(entity)
        } catch (e: Exception) {
            Log.e(TAG, "保存证件扫描文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 保存证件扫描文档并上传到云端
     * @param imagePaths 原图路径列表
     * @param title 标题
     * @param cardType 证件类型: certificate_id, certificate_bank, certificate_household, certificate_general
     * @return 保存结果，如果上传成功，返回的 entity.id 为云端 ID
     */
    suspend fun saveAndUploadToCloud(
        imagePaths: List<String>,
        title: String,
        cardType: String = "certificate_general"
    ): Result<IdCardEntity> = withContext(Dispatchers.IO) {
        try {
            // 1. 先保存到本地（临时）
            val localResult = save(imagePaths, title, cardType)
            val localEntity = localResult.getOrThrow()

            // 2. 上传到云端
            val remoteId = uploadToCloud(localEntity)

            if (remoteId != null) {
                // 3. 上传成功，删除本地记录（避免与云端文档重复）
                idCardDao.deleteById(localEntity.id)
                Log.d(TAG, "证件文档已同步到云端: localId=${localEntity.id}, remoteId=$remoteId, 本地记录已删除")

                // 返回带有云端 ID 的实体，供跳转预览页使用
                val cloudEntity = localEntity.copy(
                    id = remoteId.toString(),
                    remoteId = remoteId,
                    syncStatus = "synced"
                )
                Result.success(cloudEntity)
            } else {
                // 上传失败，保留本地记录
                val failedEntity = localEntity.copy(syncStatus = "local")
                idCardDao.update(failedEntity)
                Log.e(TAG, "证件文档上传云端失败: id=${localEntity.id}, 保留本地记录")
                Result.success(failedEntity)
            }
        } catch (e: Exception) {
            Log.e(TAG, "保存并上传证件文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 上传证件文档到云端
     */
    private suspend fun uploadToCloud(entity: IdCardEntity): Long? {
        val token = SessionManager.token(appContext) ?: return null
        val authHeader = "Bearer $token"
        val imagePaths = entity.getImagePathList()

        try {
            // 1. 上传所有图片到OSS
            val uploadedUrls = mutableListOf<String>()
            val fileSizes = mutableListOf<Long>()

            for (path in imagePaths) {
                val file = File(path)
                if (!file.exists()) continue

                val result = ossManager.uploadFile(
                    localFilePath = path,
                    fileType = "image"
                )

                if (result.isSuccess) {
                    uploadedUrls.add(result.getOrThrow())
                    fileSizes.add(file.length())
                } else {
                    Log.e(TAG, "上传图片到OSS失败: $path")
                    return null
                }
            }

            if (uploadedUrls.size != imagePaths.size) {
                Log.e(TAG, "部分图片上传失败")
                return null
            }

            // 2. 构建创建文档请求
            val files = uploadedUrls.mapIndexed { index, imageUrl ->
                val size = fileSizes.getOrNull(index) ?: 0L

                // 为身份证类型设置metadata
                val metadata: Map<String, Any>? = if (entity.cardType == "certificate_id") {
                    mapOf(
                        "image_type" to when (index) {
                            0 -> "front"      // 第一张：正面（人像面）- 实际是国徽面先拍
                            1 -> "back"       // 第二张：反面（国徽面）- 实际是人像面后拍
                            else -> "composite" // 第三张：合成图
                        }
                    )
                } else null

                CreateFromFilesFile(
                    url = imageUrl,
                    processedUrl = imageUrl,
                    thumbnailUrl = imageUrl,
                    width = null,
                    height = null,
                    fileSize = size,
                    enhanceMode = "auto",
                    pageNumber = index + 1,
                    metadata = metadata,
                    mimeType = resolveMimeType(imageUrl),
                    type = "page"
                )
            }

            val request = CreateFromFilesRequest(
                docName = entity.title,
                docType = entity.cardType,
                folderId = null,
                files = files,
                mergeDisplay = entity.cardType == "certificate_id"
            )

            // 3. 调用API创建文档
            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.data != null) {
                val createResponse = response.body()?.data
                val documentId = createResponse?.documentId

                if (documentId != null && createResponse != null) {
                    // 4. 缓存文档和页面数据到本地数据库，这样预览页可以直接使用
                    cacheDocumentFromCreateResponse(createResponse, entity.cardType)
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
     * 从创建响应缓存文档和页面数据
     */
    private suspend fun cacheDocumentFromCreateResponse(
        createResponse: CreateFromFilesResponse,
        cardType: String
    ) {
        try {
            Log.d(TAG, "📦 开始缓存创建响应: documentId=${createResponse.documentId}, " +
                "data.id=${createResponse.data?.id}, data.pages=${createResponse.data?.pages?.size}")

            val documentId = createResponse.documentId ?: createResponse.data?.id ?: run {
                Log.e(TAG, "❌ 无法获取 documentId")
                return
            }
            val data = createResponse.data ?: run {
                Log.e(TAG, "❌ 无法获取 data")
                return
            }

            val now = System.currentTimeMillis()

            // 解析时间
            val createdAt = parseIsoDate(data.createdAt) ?: now
            val updatedAt = parseIsoDate(data.updatedAt) ?: now

            // 获取封面URL
            val coverUrl = data.coverUrl ?: data.thumbnail ?: data.url ?: data.originalUrl
            Log.d(TAG, "📷 封面URL: $coverUrl")

            // 创建文档实体
            val documentEntity = DocumentEntity(
                id = documentId.toString(),
                title = data.title ?: "证件扫描",
                folderId = null,
                createdAt = createdAt,
                updatedAt = updatedAt,
                pageCount = data.pageCount ?: data.pages?.size ?: 1,
                fileSize = data.fileSize ?: 0,
                thumbnailUrl = coverUrl,
                docType = cardType,
                ocrContent = null,
                isCloud = true,
                cloudId = documentId,
                isFavorite = false,
                isSynced = true,
                syncStatus = "synced",
                lastSyncedAt = now,
                cloudUpdatedAt = updatedAt,
                isDirty = false,
                isDeleted = false
            )

            // 插入文档
            documentDao.insertDocument(documentEntity)
            Log.d(TAG, "✅ 已缓存证件文档: id=$documentId, title=${data.title}")

            // 创建页面实体
            val pages = data.pages
            Log.d(TAG, "📄 API返回pages: ${pages?.size ?: 0} 个")

            if (!pages.isNullOrEmpty()) {
                val pageEntities = pages.mapIndexed { index, pageData ->
                    val pageId = pageData.id?.toString() ?: "${documentId}_$index"
                    val imageUrl = pageData.imageUrl
                        ?: pageData.processedImageUrl
                        ?: pageData.originalImageUrl
                        ?: pageData.aiOptimizedImageUrl
                        ?: ""

                    Log.d(TAG, "  📄 Page[$index]: id=$pageId, imageUrl=$imageUrl")

                    PageEntity(
                        id = pageId,
                        documentId = documentId.toString(),
                        imagePath = imageUrl,
                        thumbPath = pageData.thumbnailUrl ?: imageUrl,
                        order = pageData.pageNumber ?: (index + 1),
                        filterMode = "NONE",
                        polygon = null,
                        cloudId = pageData.id,
                        ossUrl = imageUrl,
                        ossThumbnailUrl = pageData.thumbnailUrl,
                        isDownloaded = false,
                        syncStatus = "synced",
                        isDirty = false,
                        cloudUpdatedAt = null
                    )
                }

                pageDao.insertPages(pageEntities)
                Log.d(TAG, "✅ 已缓存 ${pageEntities.size} 个页面")
            } else if (!coverUrl.isNullOrBlank()) {
                // 如果没有 pages 但有封面URL，创建一个合成的页面
                Log.w(TAG, "⚠️ API未返回pages，使用coverUrl创建合成页面")
                val syntheticPage = PageEntity(
                    id = "${documentId}_0",
                    documentId = documentId.toString(),
                    imagePath = coverUrl,
                    thumbPath = coverUrl,
                    order = 1,
                    filterMode = "NONE",
                    polygon = null,
                    cloudId = null,
                    ossUrl = coverUrl,
                    ossThumbnailUrl = coverUrl,
                    isDownloaded = false,
                    syncStatus = "synced",
                    isDirty = false,
                    cloudUpdatedAt = null
                )
                pageDao.insertPages(listOf(syntheticPage))
                Log.d(TAG, "✅ 已创建合成页面: $coverUrl")
            } else {
                Log.e(TAG, "❌ 没有pages也没有coverUrl，无法创建页面")
            }
        } catch (e: Exception) {
            Log.e(TAG, "缓存文档数据失败: ${e.message}", e)
        }
    }

    /**
     * 解析 ISO 日期字符串
     */
    private fun parseIsoDate(dateString: String?): Long? {
        if (dateString.isNullOrBlank()) return null
        return try {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.getDefault())
            sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
            sdf.parse(dateString)?.time
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 解析MIME类型
     */
    private fun resolveMimeType(path: String): String {
        val cleanPath = path.substringBefore("?")
        val extension = cleanPath.substringAfterLast('.', "").lowercase(Locale.getDefault())
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "image/jpeg"
    }

    /**
     * 获取所有证件扫描文档
     */
    fun getAll(): Flow<List<IdCardEntity>> {
        return idCardDao.getAll()
    }

    /**
     * 获取所有证件扫描文档（一次性）
     */
    suspend fun getAllOnce(): List<IdCardEntity> {
        return idCardDao.getAllOnce()
    }

    /**
     * 获取最近的证件扫描文档
     */
    suspend fun getRecent(limit: Int): List<IdCardEntity> {
        return idCardDao.getRecent(limit)
    }

    /**
     * 根据ID获取证件扫描文档
     */
    suspend fun getById(id: String): IdCardEntity? {
        return idCardDao.getById(id)
    }

    /**
     * 搜索证件扫描文档（根据标题）
     */
    fun search(query: String): Flow<List<IdCardEntity>> {
        return idCardDao.search(query)
    }

    /**
     * 更新证件扫描文档
     */
    suspend fun update(entity: IdCardEntity): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val updated = entity.copy(updatedAt = System.currentTimeMillis())
            idCardDao.update(updated)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "更新证件扫描文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 重命名证件扫描文档
     */
    suspend fun rename(id: String, newTitle: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val entity = idCardDao.getById(id) ?: return@withContext Result.failure(Exception("文档不存在"))
            val updated = entity.copy(title = newTitle, updatedAt = System.currentTimeMillis())
            idCardDao.update(updated)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "重命名证件扫描文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 删除证件扫描文档
     */
    suspend fun delete(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val entity = idCardDao.getById(id)
            if (entity != null) {
                // 删除文件目录
                val imagePaths = entity.getImagePathList()
                if (imagePaths.isNotEmpty()) {
                    val imageFile = File(imagePaths.first())
                    val docDir = imageFile.parentFile
                    if (docDir?.exists() == true) {
                        docDir.deleteRecursively()
                    }
                }
            }
            idCardDao.deleteById(id)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "删除证件扫描文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量删除证件扫描文档
     */
    suspend fun deleteByIds(ids: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ids.forEach { id ->
                val entity = idCardDao.getById(id)
                if (entity != null) {
                    val imagePaths = entity.getImagePathList()
                    if (imagePaths.isNotEmpty()) {
                        val imageFile = File(imagePaths.first())
                        val docDir = imageFile.parentFile
                        if (docDir?.exists() == true) {
                            docDir.deleteRecursively()
                        }
                    }
                }
            }
            idCardDao.deleteByIds(ids)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "批量删除证件扫描文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 获取文档数量
     */
    suspend fun getCount(): Int {
        return idCardDao.getCount()
    }

    /**
     * 按证件类型获取本地文档
     */
    suspend fun getByCardType(cardType: String): List<IdCardEntity> {
        return idCardDao.getByCardType(cardType)
    }

    /**
     * 获取各证件类型的总数量（本地 + 云端）
     * @return Map<cardType, count>
     */
    suspend fun getCardTypeCounts(): Map<String, Int> = withContext(Dispatchers.IO) {
        val counts = mutableMapOf<String, Int>()
        val types = listOf("certificate_id", "certificate_bank", "certificate_household", "certificate_general")
        for (type in types) {
            val localCount = idCardDao.getCountByCardType(type)
            val cloudCount = documentDao.getCountByDocType(type)
            counts[type] = localCount + cloudCount
        }
        counts
    }

    /**
     * 按证件类型获取云端文档
     */
    suspend fun getCloudDocsByType(docType: String): List<DocumentEntity> = withContext(Dispatchers.IO) {
        documentDao.getByDocType(docType)
    }

    /**
     * 获取某个证件类型的所有文档（合并本地 + 云端），按 updatedAt 降序排列
     * 返回统一的 CertificateItem 列表
     */
    suspend fun getAllByCardType(cardType: String): List<CertificateItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<CertificateItem>()

        // 本地未同步的证件
        val localDocs = idCardDao.getByCardType(cardType)
        for (doc in localDocs) {
            val thumbs = doc.getThumbPathList()
            items.add(
                CertificateItem(
                    id = doc.id,
                    title = doc.title,
                    thumbnailPath = thumbs.firstOrNull() ?: doc.getImagePathList().firstOrNull(),
                    updatedAt = doc.updatedAt,
                    pageCount = doc.pageCount,
                    fileSize = doc.fileSize,
                    isCloud = false
                )
            )
        }

        // 云端同步的证件
        val cloudDocs = documentDao.getByDocType(cardType)
        for (doc in cloudDocs) {
            items.add(
                CertificateItem(
                    id = doc.id,
                    title = doc.title,
                    thumbnailPath = doc.thumbnailUrl,
                    updatedAt = doc.updatedAt,
                    pageCount = doc.pageCount,
                    fileSize = doc.fileSize,
                    isCloud = true
                )
            )
        }

        // 按更新时间降序排列
        items.sortByDescending { it.updatedAt }
        items
    }

    /**
     * 生成缩略图
     */
    private fun generateThumbnail(imagePath: String, destDir: File, index: Int): String? {
        return try {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(imagePath, options)

            val targetSize = 200
            val scale = maxOf(
                options.outWidth / targetSize,
                options.outHeight / targetSize
            ).coerceAtLeast(1)

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = scale
            }
            val bitmap = BitmapFactory.decodeFile(imagePath, decodeOptions) ?: return null

            val thumbFile = File(destDir, "thumb_$index.jpg")
            FileOutputStream(thumbFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 80, fos)
            }
            bitmap.recycle()

            thumbFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "生成缩略图失败: ${e.message}", e)
            null
        }
    }
}
