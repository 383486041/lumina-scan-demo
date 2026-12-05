package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.dao.ExportCacheDao
import com.example.lumiscan.data.local.database.entity.ExportCacheEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * 导出管理器
 * 统一管理PDF/Word/Excel等导出文件的生成和缓存
 */
class ExportManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "ExportManager"

        // 导出目录
        private const val DIR_EXPORTS = "exports"
        private const val DIR_PDF = "pdf"
        private const val DIR_WORD = "word"
        private const val DIR_EXCEL = "excel"

        @Volatile
        private var INSTANCE: ExportManager? = null

        fun getInstance(context: Context): ExportManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ExportManager(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }

    /**
     * 导出格式
     */
    enum class ExportFormat(val value: String, val extension: String, val dirName: String) {
        PDF(ExportCacheEntity.FORMAT_PDF, "pdf", DIR_PDF),
        WORD(ExportCacheEntity.FORMAT_WORD, "docx", DIR_WORD),
        EXCEL(ExportCacheEntity.FORMAT_EXCEL, "xlsx", DIR_EXCEL)
    }

    private val database by lazy { AppDatabase.getDatabase(context) }
    private val exportCacheDao: ExportCacheDao by lazy { database.exportCacheDao() }
    private val resourceManager by lazy { ResourceManager.getInstance(context) }
    private val imageProvider by lazy { DocumentImageProvider.getInstance(context) }

    /**
     * 获取或生成导出文件
     *
     * 1. 检查缓存是否有效（源图片未变）
     * 2. 有效则直接返回缓存
     * 3. 无效则重新生成
     *
     * @param documentId 文档ID
     * @param format 导出格式
     * @param sourceImages 源图片路径列表（可以是URL或本地路径）
     * @param generateFile 生成文件的函数（传入本地图片路径列表，返回生成的文件）
     * @param onProgress 进度回调
     */
    suspend fun getExportFile(
        documentId: String,
        format: ExportFormat,
        sourceImages: List<String>,
        generateFile: suspend (localImages: List<String>) -> File,
        onProgress: ((Int) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            onProgress?.invoke(5)

            // 1. 确保所有源图片都在本地
            val localImages = ensureLocalImages(sourceImages, documentId, onProgress)
            if (localImages.isEmpty()) {
                return@withContext Result.failure(Exception("无法获取源图片"))
            }

            onProgress?.invoke(30)

            // 2. 计算源图片的hash
            val sourceHash = calculateSourceHash(localImages)

            // 3. 检查缓存
            val cached = exportCacheDao.getByDocumentAndFormat(documentId, format.value)
            if (cached != null && cached.isValid(sourceHash)) {
                val cachedFile = File(cached.localPath)
                if (cachedFile.exists() && cachedFile.length() > 0) {
                    // 更新访问时间
                    exportCacheDao.updateLastAccessed(cached.id)
                    Log.d(TAG, "使用缓存的导出文件: ${cached.localPath}")
                    onProgress?.invoke(100)
                    return@withContext Result.success(cachedFile)
                }
            }

            onProgress?.invoke(40)

            // 4. 生成新文件
            Log.d(TAG, "生成新的${format.value}文件，源图片: ${localImages.size}张")
            val generatedFile = generateFile(localImages)

            onProgress?.invoke(90)

            // 5. 保存到缓存目录并记录
            val cacheFile = saveToCacheDir(documentId, format, generatedFile)
            val cacheEntity = ExportCacheEntity(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                format = format.value,
                localPath = cacheFile.absolutePath,
                sourceHash = sourceHash,
                fileSize = cacheFile.length(),
                pageCount = localImages.size,
                lastAccessedAt = System.currentTimeMillis()
            )
            exportCacheDao.insert(cacheEntity)

            // 删除原临时文件（如果不同）
            if (generatedFile.absolutePath != cacheFile.absolutePath) {
                generatedFile.delete()
            }

            Log.d(TAG, "导出文件已缓存: ${cacheFile.absolutePath}")
            onProgress?.invoke(100)

            Result.success(cacheFile)

        } catch (e: Exception) {
            Log.e(TAG, "导出失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 检查是否有有效缓存
     */
    suspend fun hasValidCache(
        documentId: String,
        format: ExportFormat,
        sourceImages: List<String>
    ): Boolean = withContext(Dispatchers.IO) {
        val cached = exportCacheDao.getByDocumentAndFormat(documentId, format.value)
            ?: return@withContext false

        // 确保本地图片可用以计算hash
        val localImages = sourceImages.mapNotNull { url ->
            if (url.startsWith("http", ignoreCase = true)) {
                imageProvider.getLocalPathOrNull(url, documentId)
            } else {
                url.takeIf { File(it).exists() }
            }
        }

        if (localImages.size != sourceImages.size) {
            return@withContext false
        }

        val sourceHash = calculateSourceHash(localImages)
        val cachedFile = File(cached.localPath)

        cached.isValid(sourceHash) && cachedFile.exists() && cachedFile.length() > 0
    }

    /**
     * 获取缓存的导出文件（不生成）
     */
    suspend fun getCachedFile(documentId: String, format: ExportFormat): File? = withContext(Dispatchers.IO) {
        val cached = exportCacheDao.getByDocumentAndFormat(documentId, format.value)
            ?: return@withContext null

        val file = File(cached.localPath)
        if (file.exists() && file.length() > 0) {
            exportCacheDao.updateLastAccessed(cached.id)
            file
        } else {
            // 缓存文件不存在，删除记录
            exportCacheDao.deleteById(cached.id)
            null
        }
    }

    /**
     * 使缓存失效（文档内容变化时调用）
     */
    suspend fun invalidateCache(documentId: String) = withContext(Dispatchers.IO) {
        val caches = exportCacheDao.getByDocumentId(documentId)
        caches.forEach { cache ->
            File(cache.localPath).delete()
        }
        exportCacheDao.deleteByDocumentId(documentId)
        Log.d(TAG, "文档 $documentId 的导出缓存已失效")
    }

    /**
     * 使指定格式的缓存失效
     */
    suspend fun invalidateCache(documentId: String, format: ExportFormat) = withContext(Dispatchers.IO) {
        val cached = exportCacheDao.getByDocumentAndFormat(documentId, format.value)
        cached?.let {
            File(it.localPath).delete()
            exportCacheDao.deleteById(it.id)
        }
    }

    /**
     * 清理所有导出缓存
     */
    suspend fun clearAllCache() = withContext(Dispatchers.IO) {
        // 删除所有缓存文件
        getExportDir().listFiles()?.forEach { dir ->
            dir.deleteRecursively()
        }
        // 删除数据库记录
        exportCacheDao.deleteAll()
        Log.d(TAG, "所有导出缓存已清理")
    }

    /**
     * 清理过期缓存
     */
    suspend fun cleanupExpiredCache(maxAge: Long = 7 * 24 * 60 * 60 * 1000L) = withContext(Dispatchers.IO) {
        val expireTime = System.currentTimeMillis() - maxAge

        // 获取要删除的缓存
        val oldCaches = exportCacheDao.getOldest(100)
        oldCaches.filter { (it.lastAccessedAt ?: it.createdAt) < expireTime }
            .forEach { cache ->
                File(cache.localPath).delete()
                exportCacheDao.deleteById(cache.id)
            }

        // 清理孤立缓存
        exportCacheDao.deleteOrphanedCaches()

        Log.d(TAG, "过期导出缓存已清理")
    }

    /**
     * 获取缓存统计
     */
    suspend fun getCacheStats(): CacheStats = withContext(Dispatchers.IO) {
        CacheStats(
            totalCount = exportCacheDao.count(),
            totalSize = exportCacheDao.getTotalSize() ?: 0,
            pdfCount = exportCacheDao.countByFormat(ExportFormat.PDF.value),
            wordCount = exportCacheDao.countByFormat(ExportFormat.WORD.value),
            excelCount = exportCacheDao.countByFormat(ExportFormat.EXCEL.value)
        )
    }

    data class CacheStats(
        val totalCount: Int,
        val totalSize: Long,
        val pdfCount: Int,
        val wordCount: Int,
        val excelCount: Int
    )

    // ========== 内部方法 ==========

    /**
     * 确保所有图片都在本地
     */
    private suspend fun ensureLocalImages(
        sourceImages: List<String>,
        documentId: String,
        onProgress: ((Int) -> Unit)?
    ): List<String> {
        val localImages = mutableListOf<String>()
        val total = sourceImages.size

        sourceImages.forEachIndexed { index, url ->
            val localPath = if (url.startsWith("http", ignoreCase = true)) {
                // 远程图片，需要下载
                imageProvider.getLocalPathBlocking(url, documentId)
            } else {
                // 本地路径，检查是否存在
                url.takeIf { File(it).exists() && File(it).length() > 0 }
            }

            if (localPath != null) {
                localImages.add(localPath)
            } else {
                Log.w(TAG, "无法获取图片: $url")
            }

            // 更新进度 (5-30之间)
            val progress = 5 + (index + 1) * 25 / total
            onProgress?.invoke(progress)
        }

        return localImages
    }

    /**
     * 计算源图片的hash
     */
    private fun calculateSourceHash(imagePaths: List<String>): String {
        val digest = MessageDigest.getInstance("MD5")

        imagePaths.forEach { path ->
            val file = File(path)
            if (file.exists()) {
                // 使用文件路径+大小+修改时间作为hash输入
                val info = "$path:${file.length()}:${file.lastModified()}"
                digest.update(info.toByteArray())
            }
        }

        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * 保存到缓存目录
     */
    private fun saveToCacheDir(documentId: String, format: ExportFormat, sourceFile: File): File {
        val dir = getFormatDir(format)
        val fileName = "${documentId}_${System.currentTimeMillis()}.${format.extension}"
        val targetFile = File(dir, fileName)

        // 如果源文件已经在目标目录，直接返回
        if (sourceFile.absolutePath == targetFile.absolutePath) {
            return sourceFile
        }

        // 复制文件
        sourceFile.copyTo(targetFile, overwrite = true)
        return targetFile
    }

    /**
     * 获取导出根目录
     */
    private fun getExportDir(): File {
        val dir = File(context.filesDir, "resources/$DIR_EXPORTS")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 获取指定格式的目录
     */
    private fun getFormatDir(format: ExportFormat): File {
        val dir = File(getExportDir(), format.dirName)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }
}
