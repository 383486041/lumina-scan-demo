package com.example.lumiscan.core.manager

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * 去水印图片持久化缓存管理
 * 缓存目录: files/documents/image_cache/watermark/
 * 只有用户在存储管理页面点击清理图片缓存时才会清理
 */
class WatermarkImageCache private constructor(private val context: Context) {

    companion object {
        private const val TAG = "WatermarkImageCache"
        private const val CACHE_DIR = "documents/image_cache/watermark"

        @Volatile
        private var INSTANCE: WatermarkImageCache? = null

        fun getInstance(context: Context): WatermarkImageCache {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: WatermarkImageCache(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }

    private val cacheDir: File by lazy {
        File(context.filesDir, CACHE_DIR).apply {
            if (!exists()) mkdirs()
        }
    }

    /**
     * 从缓存获取图片
     * @param url 图片URL（作为缓存key）
     * @return 缓存的Bitmap，如果不存在返回null
     */
    suspend fun get(url: String): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val cacheFile = getCacheFile(url)
            if (cacheFile.exists() && cacheFile.length() > 0) {
                Log.d(TAG, "Cache hit: $url")
                BitmapFactory.decodeFile(cacheFile.absolutePath)
            } else {
                Log.d(TAG, "Cache miss: $url")
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read cache: ${e.message}")
            null
        }
    }

    /**
     * 将图片保存到缓存
     * @param url 图片URL（作为缓存key）
     * @param bitmap 要缓存的图片
     */
    suspend fun put(url: String, bitmap: Bitmap) = withContext(Dispatchers.IO) {
        try {
            val cacheFile = getCacheFile(url)
            FileOutputStream(cacheFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }
            Log.d(TAG, "Cached: $url -> ${cacheFile.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to cache: ${e.message}")
        }
    }

    /**
     * 检查缓存是否存在
     */
    fun exists(url: String): Boolean {
        val cacheFile = getCacheFile(url)
        return cacheFile.exists() && cacheFile.length() > 0
    }

    /**
     * 清理所有缓存
     */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        try {
            cacheDir.listFiles()?.forEach { it.delete() }
            Log.d(TAG, "All cache cleared")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear cache: ${e.message}")
        }
    }

    /**
     * 获取缓存大小（字节）
     */
    fun getCacheSize(): Long {
        return cacheDir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    /**
     * 获取缓存文件数量
     */
    fun getCacheCount(): Int {
        return cacheDir.listFiles()?.size ?: 0
    }

    /**
     * 根据URL生成缓存文件
     */
    private fun getCacheFile(url: String): File {
        val hash = md5(normalizeUrl(url))
        return File(cacheDir, "$hash.jpg")
    }

    /**
     * 规范化URL（去除签名参数，只保留核心路径）
     */
    private fun normalizeUrl(url: String): String {
        return try {
            // 去除查询参数，只保留路径部分
            url.substringBefore("?")
        } catch (e: Exception) {
            url
        }
    }

    /**
     * 计算MD5哈希
     */
    private fun md5(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
