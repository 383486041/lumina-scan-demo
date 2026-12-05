package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.database.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 缓存清理管理器
 * 负责清理旧缓存目录、迁移数据、以及提供缓存大小统计
 */
class CacheCleanupManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "CacheCleanupManager"

        // 旧目录路径（需要清理或迁移）
        private val OLD_CACHE_DIRS = listOf(
            "pdf_cache",
            "word_cache",
            "excel_cache",
            "pdf",
            "enhanced",
            "temp",
            "uploads"
        )

        private val OLD_FILES_DIRS = listOf(
            "documents",
            "document_images"
        )

        @Volatile
        private var INSTANCE: CacheCleanupManager? = null

        fun getInstance(context: Context): CacheCleanupManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: CacheCleanupManager(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }

    private val database by lazy { AppDatabase.getDatabase(context) }
    private val localResourceDao by lazy { database.localResourceDao() }
    private val exportCacheDao by lazy { database.exportCacheDao() }
    private val resourceManager by lazy { ResourceManager.getInstance(context) }

    /**
     * 缓存清理结果
     */
    data class CleanupResult(
        val deletedFiles: Int,
        val freedBytes: Long,
        val errors: List<String>
    )

    /**
     * 缓存大小统计
     */
    data class CacheStats(
        val totalSize: Long,
        val resourceCacheSize: Long,
        val exportCacheSize: Long,
        val tempCacheSize: Long,
        val oldCacheSize: Long
    ) {
        fun toReadableString(): String {
            return """
                总缓存: ${formatSize(totalSize)}
                资源缓存: ${formatSize(resourceCacheSize)}
                导出缓存: ${formatSize(exportCacheSize)}
                临时缓存: ${formatSize(tempCacheSize)}
                旧版缓存: ${formatSize(oldCacheSize)}
            """.trimIndent()
        }

        private fun formatSize(bytes: Long): String {
            return when {
                bytes < 1024 -> "$bytes B"
                bytes < 1024 * 1024 -> "${bytes / 1024} KB"
                bytes < 1024 * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
                else -> "%.2f GB".format(bytes.toDouble() / (1024 * 1024 * 1024))
            }
        }
    }

    /**
     * 获取缓存大小统计
     */
    suspend fun getCacheStats(): CacheStats = withContext(Dispatchers.IO) {
        var resourceCacheSize = 0L
        var exportCacheSize = 0L
        var oldCacheSize = 0L

        // 新资源目录
        val resourceDir = File(context.filesDir, "resources")
        if (resourceDir.exists()) {
            resourceCacheSize = getDirSize(File(resourceDir, "images"))
            resourceCacheSize += getDirSize(File(resourceDir, "thumbnails"))
            exportCacheSize = getDirSize(File(resourceDir, "exports"))
        }

        // 临时目录
        val tempCacheSize = getDirSize(File(context.cacheDir, "temp"))

        // 旧缓存目录
        OLD_CACHE_DIRS.forEach { dir ->
            oldCacheSize += getDirSize(File(context.cacheDir, dir))
        }
        OLD_FILES_DIRS.forEach { dir ->
            oldCacheSize += getDirSize(File(context.filesDir, dir))
        }
        context.getExternalFilesDir("Documents")?.let {
            oldCacheSize += getDirSize(it)
        }
        context.getExternalFilesDir(null)?.let { baseDir ->
            oldCacheSize += getDirSize(File(baseDir, "exports"))
        }

        val totalSize = resourceCacheSize + exportCacheSize + tempCacheSize + oldCacheSize

        CacheStats(
            totalSize = totalSize,
            resourceCacheSize = resourceCacheSize,
            exportCacheSize = exportCacheSize,
            tempCacheSize = tempCacheSize,
            oldCacheSize = oldCacheSize
        )
    }

    /**
     * 清理所有缓存（包括旧版和新版）
     */
    suspend fun clearAllCache(): CleanupResult = withContext(Dispatchers.IO) {
        var deletedFiles = 0
        var freedBytes = 0L
        val errors = mutableListOf<String>()

        // 清理旧版缓存
        val oldResult = clearOldCache()
        deletedFiles += oldResult.deletedFiles
        freedBytes += oldResult.freedBytes
        errors.addAll(oldResult.errors)

        // 清理新版资源缓存
        val resourceResult = clearResourceCache()
        deletedFiles += resourceResult.deletedFiles
        freedBytes += resourceResult.freedBytes
        errors.addAll(resourceResult.errors)

        // 清理导出缓存
        val exportResult = clearExportCache()
        deletedFiles += exportResult.deletedFiles
        freedBytes += exportResult.freedBytes
        errors.addAll(exportResult.errors)

        // 清理临时目录
        val tempResult = clearTempCache()
        deletedFiles += tempResult.deletedFiles
        freedBytes += tempResult.freedBytes
        errors.addAll(tempResult.errors)

        Log.d(TAG, "清理完成: 删除 $deletedFiles 个文件, 释放 ${freedBytes / 1024} KB")

        CleanupResult(deletedFiles, freedBytes, errors)
    }

    /**
     * 仅清理旧版缓存目录
     */
    suspend fun clearOldCache(): CleanupResult = withContext(Dispatchers.IO) {
        var deletedFiles = 0
        var freedBytes = 0L
        val errors = mutableListOf<String>()

        // 清理cacheDir下的旧目录
        OLD_CACHE_DIRS.forEach { dirName ->
            val dir = File(context.cacheDir, dirName)
            if (dir.exists()) {
                val (count, bytes) = deleteDirectory(dir)
                deletedFiles += count
                freedBytes += bytes
                Log.d(TAG, "清理旧缓存目录: $dirName, 删除 $count 个文件")
            }
        }

        // 清理filesDir下的旧目录
        OLD_FILES_DIRS.forEach { dirName ->
            val dir = File(context.filesDir, dirName)
            if (dir.exists()) {
                val (count, bytes) = deleteDirectory(dir)
                deletedFiles += count
                freedBytes += bytes
                Log.d(TAG, "清理旧文件目录: $dirName, 删除 $count 个文件")
            }
        }

        // 清理外部存储旧目录
        context.getExternalFilesDir("Documents")?.let { dir ->
            if (dir.exists()) {
                val (count, bytes) = deleteDirectory(dir)
                deletedFiles += count
                freedBytes += bytes
                Log.d(TAG, "清理外部Documents目录, 删除 $count 个文件")
            }
        }

        // 清理外部exports目录
        context.getExternalFilesDir(null)?.let { baseDir ->
            val exportsDir = File(baseDir, "exports")
            if (exportsDir.exists()) {
                val (count, bytes) = deleteDirectory(exportsDir)
                deletedFiles += count
                freedBytes += bytes
                Log.d(TAG, "清理外部exports目录, 删除 $count 个文件")
            }
        }

        CleanupResult(deletedFiles, freedBytes, errors)
    }

    /**
     * 清理资源缓存（图片、缩略图）
     */
    suspend fun clearResourceCache(): CleanupResult = withContext(Dispatchers.IO) {
        var deletedFiles = 0
        var freedBytes = 0L
        val errors = mutableListOf<String>()

        val resourceDir = File(context.filesDir, "resources")

        // 清理images目录
        val imagesDir = File(resourceDir, "images")
        if (imagesDir.exists()) {
            val (count, bytes) = deleteDirectory(imagesDir)
            deletedFiles += count
            freedBytes += bytes
        }

        // 清理thumbnails目录
        val thumbsDir = File(resourceDir, "thumbnails")
        if (thumbsDir.exists()) {
            val (count, bytes) = deleteDirectory(thumbsDir)
            deletedFiles += count
            freedBytes += bytes
        }

        // 清除数据库中的资源记录
        try {
            localResourceDao.deleteAll()
            Log.d(TAG, "已清除所有LocalResource记录")
        } catch (e: Exception) {
            errors.add("清除LocalResource记录失败: ${e.message}")
            Log.e(TAG, "清除LocalResource记录失败", e)
        }

        CleanupResult(deletedFiles, freedBytes, errors)
    }

    /**
     * 清理导出缓存
     */
    suspend fun clearExportCache(): CleanupResult = withContext(Dispatchers.IO) {
        var deletedFiles = 0
        var freedBytes = 0L
        val errors = mutableListOf<String>()

        val exportsDir = File(context.filesDir, "resources/exports")
        if (exportsDir.exists()) {
            val (count, bytes) = deleteDirectory(exportsDir)
            deletedFiles += count
            freedBytes += bytes
        }

        // 清除数据库中的导出缓存记录
        try {
            exportCacheDao.deleteAll()
            Log.d(TAG, "已清除所有ExportCache记录")
        } catch (e: Exception) {
            errors.add("清除ExportCache记录失败: ${e.message}")
            Log.e(TAG, "清除ExportCache记录失败", e)
        }

        CleanupResult(deletedFiles, freedBytes, errors)
    }

    /**
     * 清理临时缓存
     */
    suspend fun clearTempCache(): CleanupResult = withContext(Dispatchers.IO) {
        var deletedFiles = 0
        var freedBytes = 0L
        val errors = mutableListOf<String>()

        val tempDir = File(context.cacheDir, "temp")
        if (tempDir.exists()) {
            val (count, bytes) = deleteDirectory(tempDir)
            deletedFiles += count
            freedBytes += bytes
        }

        CleanupResult(deletedFiles, freedBytes, errors)
    }

    /**
     * 清理过期资源（保留指定天数内的）
     */
    suspend fun cleanupExpiredResources(maxAgeDays: Int = 30): CleanupResult = withContext(Dispatchers.IO) {
        var deletedFiles = 0
        var freedBytes = 0L
        val errors = mutableListOf<String>()

        val maxAgeMillis = maxAgeDays.toLong() * 24 * 60 * 60 * 1000

        try {
            // 使用ResourceManager的清理方法
            resourceManager.cleanup(maxAgeMillis)

            // 清理过期的导出缓存
            val expiredExports = exportCacheDao.getExpiredCache(System.currentTimeMillis() - maxAgeMillis)
            expiredExports.forEach { export ->
                val file = File(export.localPath)
                if (file.exists()) {
                    freedBytes += file.length()
                    if (file.delete()) {
                        deletedFiles++
                    }
                }
                exportCacheDao.deleteById(export.id)
            }

            Log.d(TAG, "清理过期资源完成: 删除 $deletedFiles 个文件")
        } catch (e: Exception) {
            errors.add("清理过期资源失败: ${e.message}")
            Log.e(TAG, "清理过期资源失败", e)
        }

        CleanupResult(deletedFiles, freedBytes, errors)
    }

    /**
     * 清理孤立文件（数据库中没有记录的文件）
     */
    suspend fun cleanupOrphanedFiles(): CleanupResult = withContext(Dispatchers.IO) {
        var deletedFiles = 0
        var freedBytes = 0L
        val errors = mutableListOf<String>()

        try {
            // 获取数据库中所有资源的本地路径
            val validPaths = localResourceDao.getAllLocalPaths().toSet()
            val validExportPaths = exportCacheDao.getAllLocalPaths().toSet()
            val allValidPaths = validPaths + validExportPaths

            // 扫描资源目录
            val resourceDir = File(context.filesDir, "resources")
            if (resourceDir.exists()) {
                resourceDir.walkTopDown().forEach { file ->
                    if (file.isFile && file.absolutePath !in allValidPaths) {
                        freedBytes += file.length()
                        if (file.delete()) {
                            deletedFiles++
                            Log.d(TAG, "删除孤立文件: ${file.absolutePath}")
                        }
                    }
                }
            }

            // 清理空目录
            cleanEmptyDirectories(resourceDir)

            Log.d(TAG, "清理孤立文件完成: 删除 $deletedFiles 个文件")
        } catch (e: Exception) {
            errors.add("清理孤立文件失败: ${e.message}")
            Log.e(TAG, "清理孤立文件失败", e)
        }

        CleanupResult(deletedFiles, freedBytes, errors)
    }

    // ========== 工具方法 ==========

    /**
     * 获取目录大小
     */
    private fun getDirSize(dir: File): Long {
        if (!dir.exists()) return 0
        var size = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                size += file.length()
            }
        }
        return size
    }

    /**
     * 删除目录及其内容
     * @return Pair(删除的文件数, 释放的字节数)
     */
    private fun deleteDirectory(dir: File): Pair<Int, Long> {
        if (!dir.exists()) return Pair(0, 0L)

        var deletedFiles = 0
        var freedBytes = 0L

        dir.walkBottomUp().forEach { file ->
            if (file.isFile) {
                freedBytes += file.length()
                if (file.delete()) {
                    deletedFiles++
                }
            } else if (file.isDirectory && file != dir) {
                file.delete() // 删除空目录
            }
        }

        dir.delete() // 删除根目录

        return Pair(deletedFiles, freedBytes)
    }

    /**
     * 清理空目录
     */
    private fun cleanEmptyDirectories(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return

        dir.walkBottomUp().forEach { file ->
            if (file.isDirectory && file.listFiles()?.isEmpty() == true) {
                file.delete()
            }
        }
    }
}
