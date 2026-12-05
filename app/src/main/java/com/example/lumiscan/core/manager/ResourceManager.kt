package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.dao.LocalResourceDao
import com.example.lumiscan.data.local.database.dao.PageDao
import com.example.lumiscan.data.local.database.entity.LocalResourceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 资源管理器
 * 统一管理所有资源的下载、存储、校验
 */
class ResourceManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "ResourceManager"
        private const val CONNECT_TIMEOUT = 15L
        private const val READ_TIMEOUT = 30L
        private const val MAX_RETRY = 3

        // 资源目录名
        private const val DIR_RESOURCES = "resources"
        private const val DIR_IMAGES = "images"
        private const val DIR_THUMBNAILS = "thumbnails"
        private const val DIR_EXPORTS = "exports"
        private const val DIR_TEMP = "temp"

        @Volatile
        private var INSTANCE: ResourceManager? = null

        fun getInstance(context: Context): ResourceManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ResourceManager(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }

    private val database by lazy { AppDatabase.getDatabase(context) }
    private val localResourceDao: LocalResourceDao by lazy { database.localResourceDao() }
    private val pageDao: PageDao by lazy { database.pageDao() }
    private val ossManager by lazy { OSSManager.getInstance(context) }

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT, TimeUnit.SECONDS)
            .build()
    }

    // 下载锁，避免重复下载同一资源
    private val downloadLocks = mutableMapOf<String, Mutex>()
    private val locksLock = Mutex()

    /**
     * 资源类型枚举
     */
    enum class ResourceType(val value: String, val dirName: String) {
        IMAGE(LocalResourceEntity.TYPE_IMAGE, DIR_IMAGES),
        THUMBNAIL(LocalResourceEntity.TYPE_THUMBNAIL, DIR_THUMBNAILS),
        EXPORT_PDF(LocalResourceEntity.TYPE_EXPORT_PDF, DIR_EXPORTS),
        EXPORT_WORD(LocalResourceEntity.TYPE_EXPORT_WORD, DIR_EXPORTS),
        EXPORT_EXCEL(LocalResourceEntity.TYPE_EXPORT_EXCEL, DIR_EXPORTS)
    }

    /**
     * 资源状态
     */
    sealed class ResourceStatus {
        object NotCached : ResourceStatus()
        data class Downloading(val progress: Int) : ResourceStatus()
        data class Ready(val localPath: String) : ResourceStatus()
        data class Error(val message: String) : ResourceStatus()
    }

    // ========== 公开API ==========

    /**
     * 获取本地资源路径
     * 如果本地不存在或需要更新，则先下载
     *
     * @param cloudUrl 云端URL
     * @param type 资源类型
     * @param documentId 关联文档ID（可选）
     * @param pageId 关联页面ID（可选）
     * @param forceRefresh 强制刷新
     * @return 本地文件路径，如果下载失败返回null
     */
    suspend fun getLocalPath(
        cloudUrl: String,
        type: ResourceType,
        documentId: String? = null,
        pageId: String? = null,
        forceRefresh: Boolean = false
    ): String? = withContext(Dispatchers.IO) {
        if (cloudUrl.isBlank()) return@withContext null

        // 本地路径直接返回
        if (!cloudUrl.startsWith("http", ignoreCase = true)) {
            val file = File(cloudUrl)
            return@withContext if (file.exists() && file.length() > 0) cloudUrl else null
        }

        val normalizedUrl = normalizeCloudUrl(cloudUrl)
        val resourceId = generateResourceId(normalizedUrl)

        // 获取下载锁
        val mutex = getDownloadLock(resourceId)

        mutex.withLock {
            // 查询本地缓存
            val existing = localResourceDao.getByCloudUrl(normalizedUrl)

            if (existing != null && !forceRefresh) {
                val localFile = File(existing.localPath)
                if (localFile.exists() && localFile.length() > 0) {
                    // 更新最后访问时间
                    localResourceDao.updateLastAccessed(existing.id)
                    return@withContext existing.localPath
                }
            }

            // 需要下载
            return@withContext downloadResource(
                cloudUrl = cloudUrl,
                normalizedUrl = normalizedUrl,
                resourceId = resourceId,
                type = type,
                documentId = documentId,
                pageId = pageId
            )
        }
    }

    /**
     * 预下载资源（后台静默下载，不阻塞）
     */
    suspend fun prefetch(
        cloudUrl: String,
        type: ResourceType,
        documentId: String? = null,
        pageId: String? = null
    ) = withContext(Dispatchers.IO) {
        if (cloudUrl.isBlank() || !cloudUrl.startsWith("http", ignoreCase = true)) return@withContext

        val normalizedUrl = normalizeCloudUrl(cloudUrl)
        val existing = localResourceDao.getByCloudUrl(normalizedUrl)

        // 如果已存在且文件有效，跳过
        if (existing != null) {
            val localFile = File(existing.localPath)
            if (localFile.exists() && localFile.length() > 0) {
                return@withContext
            }
        }

        // 创建待下载记录
        val resourceId = generateResourceId(normalizedUrl)
        val localPath = generateLocalPath(resourceId, type, cloudUrl)

        val entity = LocalResourceEntity(
            id = resourceId,
            cloudUrl = normalizedUrl,
            localPath = localPath,
            resourceType = type.value,
            relatedDocumentId = documentId,
            relatedPageId = pageId,
            status = LocalResourceEntity.STATUS_PENDING
        )

        localResourceDao.insert(entity)
        Log.d(TAG, "预下载任务已创建: $normalizedUrl")
    }

    /**
     * 批量预下载文档的所有页面
     */
    suspend fun prefetchDocumentPages(documentId: String) = withContext(Dispatchers.IO) {
        val pages = pageDao.getPagesByDocumentOnce(documentId)
        pages.forEach { page ->
            val imageUrl = page.ossUrl ?: page.imagePath
            if (imageUrl.startsWith("http", ignoreCase = true)) {
                prefetch(imageUrl, ResourceType.IMAGE, documentId, page.id)
            }

            val thumbUrl = page.ossThumbnailUrl ?: page.thumbPath
            if (!thumbUrl.isNullOrBlank() && thumbUrl.startsWith("http", ignoreCase = true)) {
                prefetch(thumbUrl, ResourceType.THUMBNAIL, documentId, page.id)
            }
        }
        Log.d(TAG, "文档 $documentId 预下载任务已创建: ${pages.size} 页")
    }

    /**
     * 检查资源是否需要更新
     */
    suspend fun needsUpdate(cloudUrl: String, cloudUpdatedAt: Long? = null): Boolean = withContext(Dispatchers.IO) {
        if (cloudUrl.isBlank() || !cloudUrl.startsWith("http", ignoreCase = true)) {
            return@withContext false
        }

        val normalizedUrl = normalizeCloudUrl(cloudUrl)
        val existing = localResourceDao.getByCloudUrl(normalizedUrl)

        // 本地不存在，需要下载
        if (existing == null) return@withContext true

        // 本地文件不存在，需要重新下载
        val localFile = File(existing.localPath)
        if (!localFile.exists() || localFile.length() == 0L) return@withContext true

        // 云端有更新时间，且比本地新
        if (cloudUpdatedAt != null && existing.cloudUpdatedAt != null) {
            return@withContext cloudUpdatedAt > existing.cloudUpdatedAt
        }

        // 默认不需要更新
        return@withContext false
    }

    /**
     * 获取资源状态Flow
     */
    fun getResourceStatus(cloudUrl: String): Flow<ResourceStatus> {
        val normalizedUrl = normalizeCloudUrl(cloudUrl)
        return localResourceDao.observeByCloudUrl(normalizedUrl).map { entity ->
            when {
                entity == null -> ResourceStatus.NotCached
                entity.status == LocalResourceEntity.STATUS_DOWNLOADING ->
                    ResourceStatus.Downloading(entity.downloadProgress)
                entity.status == LocalResourceEntity.STATUS_READY -> {
                    val localFile = File(entity.localPath)
                    if (localFile.exists() && localFile.length() > 0) {
                        ResourceStatus.Ready(entity.localPath)
                    } else {
                        ResourceStatus.NotCached
                    }
                }
                entity.status == LocalResourceEntity.STATUS_ERROR ->
                    ResourceStatus.Error(entity.errorMessage ?: "下载失败")
                else -> ResourceStatus.NotCached
            }
        }
    }

    /**
     * 处理待下载队列（由WorkManager调用）
     */
    suspend fun processPendingDownloads(limit: Int = 10) = withContext(Dispatchers.IO) {
        val pending = localResourceDao.getPendingDownloads(limit)
        pending.forEach { resource ->
            try {
                downloadResource(
                    cloudUrl = resource.cloudUrl,
                    normalizedUrl = resource.cloudUrl,
                    resourceId = resource.id,
                    type = ResourceType.entries.find { it.value == resource.resourceType } ?: ResourceType.IMAGE,
                    documentId = resource.relatedDocumentId,
                    pageId = resource.relatedPageId
                )
            } catch (e: Exception) {
                Log.e(TAG, "处理下载失败: ${resource.cloudUrl}", e)
            }
        }
    }

    /**
     * 清理过期/孤立资源
     */
    suspend fun cleanup(maxAge: Long = 7 * 24 * 60 * 60 * 1000L) = withContext(Dispatchers.IO) {
        val expireTime = System.currentTimeMillis() - maxAge

        // 删除过期资源记录
        localResourceDao.deleteExpired(expireTime)

        // 删除失败的资源
        localResourceDao.deleteFailedResources(MAX_RETRY)

        // 删除孤立资源
        localResourceDao.deleteOrphanedResources()

        // 清理临时目录
        cleanTempDirectory()

        Log.d(TAG, "资源清理完成")
    }

    /**
     * 删除指定文档的所有资源
     */
    suspend fun deleteDocumentResources(documentId: String) = withContext(Dispatchers.IO) {
        val resources = localResourceDao.getByDocumentId(documentId)
        resources.forEach { resource ->
            File(resource.localPath).delete()
        }
        localResourceDao.deleteByDocumentId(documentId)
        Log.d(TAG, "文档 $documentId 的 ${resources.size} 个资源已删除")
    }

    /**
     * 获取图片缓存大小（包括原图和缩略图）
     * @return Pair<总大小(字节), 文件数量>
     */
    suspend fun getImageCacheStats(): Pair<Long, Int> = withContext(Dispatchers.IO) {
        var totalSize = 0L
        var totalCount = 0

        // 统计 images 目录
        val imagesDir = getResourceDir(ResourceType.IMAGE)
        imagesDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                totalSize += file.length()
                totalCount++
            }
        }

        // 统计 thumbnails 目录
        val thumbsDir = getResourceDir(ResourceType.THUMBNAIL)
        thumbsDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                totalSize += file.length()
                totalCount++
            }
        }

        Pair(totalSize, totalCount)
    }

    /**
     * 清理所有图片缓存（包括原图和缩略图）
     * @return 清理的文件数量
     */
    suspend fun clearAllImageCache(): Int = withContext(Dispatchers.IO) {
        var deletedCount = 0

        // 清理 images 目录
        val imagesDir = getResourceDir(ResourceType.IMAGE)
        imagesDir.listFiles()?.forEach { file ->
            if (file.isFile && file.delete()) {
                deletedCount++
            }
        }

        // 清理 thumbnails 目录
        val thumbsDir = getResourceDir(ResourceType.THUMBNAIL)
        thumbsDir.listFiles()?.forEach { file ->
            if (file.isFile && file.delete()) {
                deletedCount++
            }
        }

        // 清理数据库中的图片和缩略图记录
        localResourceDao.deleteByType(LocalResourceEntity.TYPE_IMAGE)
        localResourceDao.deleteByType(LocalResourceEntity.TYPE_THUMBNAIL)

        Log.d(TAG, "已清理 $deletedCount 个图片缓存文件")
        deletedCount
    }

    // ========== 内部方法 ==========

    /**
     * 下载资源
     */
    private suspend fun downloadResource(
        cloudUrl: String,
        normalizedUrl: String,
        resourceId: String,
        type: ResourceType,
        documentId: String?,
        pageId: String?
    ): String? {
        val localPath = generateLocalPath(resourceId, type, cloudUrl)
        val targetFile = File(localPath)

        // 确保目录存在
        targetFile.parentFile?.mkdirs()

        // 创建或更新记录为下载中
        val entity = LocalResourceEntity(
            id = resourceId,
            cloudUrl = normalizedUrl,
            localPath = localPath,
            resourceType = type.value,
            relatedDocumentId = documentId,
            relatedPageId = pageId,
            status = LocalResourceEntity.STATUS_DOWNLOADING,
            downloadProgress = 0
        )
        localResourceDao.insert(entity)

        var lastError: Exception? = null
        repeat(MAX_RETRY) { attempt ->
            try {
                // 获取签名URL
                val signedUrl = try {
                    ossManager.generateSignedUrlWithAutoRefresh(cloudUrl)
                } catch (e: Exception) {
                    cloudUrl
                }

                // 下载文件
                val request = Request.Builder().url(signedUrl).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw Exception("HTTP ${response.code}")
                    }

                    val body = response.body ?: throw Exception("响应体为空")
                    val contentLength = body.contentLength()

                    body.source().use { source ->
                        targetFile.sink().buffer().use { sink ->
                            var totalRead = 0L
                            var lastProgress = 0

                            while (true) {
                                val read = source.read(sink.buffer, 8192)
                                if (read == -1L) break

                                totalRead += read
                                sink.emitCompleteSegments()

                                // 更新进度
                                if (contentLength > 0) {
                                    val progress = ((totalRead * 100) / contentLength).toInt()
                                    if (progress != lastProgress) {
                                        lastProgress = progress
                                        localResourceDao.updateStatus(resourceId, LocalResourceEntity.STATUS_DOWNLOADING, progress)
                                    }
                                }
                            }
                        }
                    }
                }

                // 验证文件
                if (targetFile.exists() && targetFile.length() > 0) {
                    val fileHash = calculateFileHash(targetFile)
                    localResourceDao.markReady(
                        id = resourceId,
                        downloadedAt = System.currentTimeMillis(),
                        fileSize = targetFile.length(),
                        localHash = fileHash
                    )
                    Log.d(TAG, "下载成功: $normalizedUrl -> $localPath")
                    return localPath
                } else {
                    throw Exception("下载的文件无效")
                }

            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "下载失败 (尝试 ${attempt + 1}/$MAX_RETRY): ${e.message}")
            }
        }

        // 所有重试都失败
        localResourceDao.updateError(
            id = resourceId,
            status = LocalResourceEntity.STATUS_ERROR,
            errorMessage = lastError?.message ?: "下载失败"
        )
        Log.e(TAG, "下载最终失败: $normalizedUrl", lastError)
        return null
    }

    /**
     * 获取下载锁
     */
    private suspend fun getDownloadLock(resourceId: String): Mutex {
        return locksLock.withLock {
            downloadLocks.getOrPut(resourceId) { Mutex() }
        }
    }

    /**
     * 规范化云端URL（去除签名参数）
     */
    private fun normalizeCloudUrl(url: String): String {
        return url.substringBefore("?").trimEnd('/')
    }

    /**
     * 生成资源ID（基于URL的稳定UUID）
     */
    private fun generateResourceId(normalizedUrl: String): String {
        return UUID.nameUUIDFromBytes(normalizedUrl.toByteArray()).toString()
    }

    /**
     * 生成本地存储路径
     */
    private fun generateLocalPath(resourceId: String, type: ResourceType, cloudUrl: String): String {
        val extension = guessExtension(cloudUrl)
        val dir = getResourceDir(type)
        return File(dir, "$resourceId.$extension").absolutePath
    }

    /**
     * 获取资源目录
     */
    private fun getResourceDir(type: ResourceType): File {
        val baseDir = File(context.filesDir, DIR_RESOURCES)
        val dir = File(baseDir, type.dirName)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 获取临时目录
     */
    private fun getTempDir(): File {
        val dir = File(context.cacheDir, DIR_TEMP)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 清理临时目录
     */
    private fun cleanTempDirectory() {
        val tempDir = getTempDir()
        val expireTime = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        tempDir.listFiles()?.forEach { file ->
            if (file.lastModified() < expireTime) {
                file.delete()
            }
        }
    }

    /**
     * 猜测文件扩展名
     */
    private fun guessExtension(url: String): String {
        val lower = url.lowercase()
        return when {
            lower.contains(".png") -> "png"
            lower.contains(".webp") -> "webp"
            lower.contains(".jpeg") -> "jpeg"
            lower.contains(".gif") -> "gif"
            lower.contains(".pdf") -> "pdf"
            lower.contains(".docx") -> "docx"
            lower.contains(".xlsx") -> "xlsx"
            else -> "jpg"
        }
    }

    /**
     * 计算文件MD5
     */
    private fun calculateFileHash(file: File): String {
        return file.inputStream().use { input ->
            val digest = MessageDigest.getInstance("MD5")
            val buffer = ByteArray(8192)
            var read: Int
            while (input.read(buffer).also { read = it } > 0) {
                digest.update(buffer, 0, read)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
