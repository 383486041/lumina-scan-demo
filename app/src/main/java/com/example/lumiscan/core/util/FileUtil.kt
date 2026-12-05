package com.example.lumiscan.core.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.util.*

/**
 * 文件工具类
 */
object FileUtil {

    /**
     * 获取文档目录
     */
    fun getDocumentsDir(context: Context): File {
        val dir = File(context.filesDir, "documents")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 获取文档的页面目录
     */
    fun getDocumentPagesDir(context: Context, documentId: String): File {
        val dir = File(getDocumentsDir(context), "$documentId/pages")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 获取文档的缩略图目录
     */
    fun getDocumentThumbsDir(context: Context, documentId: String): File {
        val dir = File(getDocumentsDir(context), "$documentId/thumbs")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 获取导出目录
     */
    fun getExportDir(context: Context): File {
        val dir = File(context.getExternalFilesDir(null), "exports")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 获取临时目录
     */
    fun getTempDir(context: Context): File {
        val dir = File(context.cacheDir, "temp")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 生成唯一文件名
     */
    fun generateUniqueFileName(prefix: String = "IMG", extension: String = "jpg"): String {
        return "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$extension"
    }

    /**
     * 删除文件或目录
     */
    fun deleteRecursively(file: File): Boolean {
        return if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
            file.delete()
        } else {
            file.delete()
        }
    }

    /**
     * 获取文件大小（格式化）
     */
    fun getFormattedFileSize(file: File): String {
        val bytes = file.length()
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format("%.2f KB", bytes / 1024.0)
            else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    /**
     * 添加文件到媒体库
     */
    fun addToMediaStore(context: Context, file: File, mimeType: String): Boolean {
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
            }

            val collection = when {
                mimeType.startsWith("image/") -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                }
                mimeType == "application/pdf" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    } else {
                        MediaStore.Files.getContentUri("external")
                    }
                }
                else -> return false
            }

            resolver.insert(collection, values) != null
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 获取上传目录
     */
    fun getUploadDir(context: Context): File {
        val dir = File(context.cacheDir, "uploads")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * 清理过期的临时文件
     */
    fun cleanExpiredTempFiles(context: Context, maxAgeMs: Long = 24 * 60 * 60 * 1000L) {
        val now = System.currentTimeMillis()
        getTempDir(context).listFiles()?.forEach { file ->
            if (now - file.lastModified() > maxAgeMs) {
                file.delete()
            }
        }
        getUploadDir(context).listFiles()?.forEach { file ->
            if (now - file.lastModified() > maxAgeMs) {
                file.delete()
            }
        }
    }
}