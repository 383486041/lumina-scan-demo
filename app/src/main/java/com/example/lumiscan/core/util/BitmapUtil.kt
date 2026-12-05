package com.example.lumiscan.core.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Bitmap工具类
 */
object BitmapUtil {

    /**
     * 从文件路径加载Bitmap
     */
    fun loadFromFile(filePath: String, maxWidth: Int = 2048, maxHeight: Int = 2048): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(filePath, options)

            // 计算缩放比例
            options.inSampleSize = calculateInSampleSize(options, maxWidth, maxHeight)
            options.inJustDecodeBounds = false

            BitmapFactory.decodeFile(filePath, options)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * 从Uri加载Bitmap
     */
    fun loadFromUri(context: Context, uri: Uri, maxWidth: Int = 2048, maxHeight: Int = 2048): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }

            options.inSampleSize = calculateInSampleSize(options, maxWidth, maxHeight)
            options.inJustDecodeBounds = false

            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * 保存Bitmap到文件
     */
    fun saveBitmap(bitmap: Bitmap, file: File, quality: Int = 90): Boolean {
        return try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.flush()
            }
            true
        } catch (e: IOException) {
            e.printStackTrace()
            false
        }
    }

    /**
     * 旋转Bitmap
     */
    fun rotateBitmap(bitmap: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix().apply {
            postRotate(degrees)
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * 生成缩略图
     */
    fun createThumbnail(bitmap: Bitmap, targetWidth: Int): Bitmap {
        val ratio = targetWidth.toFloat() / bitmap.width
        val targetHeight = (bitmap.height * ratio).toInt()
        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    }

    /**
     * 压缩Bitmap到指定KB范围（二分法查找最优JPEG质量）
     * @param bitmap 源Bitmap
     * @param outputFile 输出文件
     * @param minKb 最小文件大小(KB)，null表示无下限
     * @param maxKb 最大文件大小(KB)，null表示无上限
     * @return 压缩成功返回true
     */
    fun compressToKbRange(
        bitmap: Bitmap,
        outputFile: File,
        minKb: Int?,
        maxKb: Int?
    ): Boolean {
        val targetMinBytes = (minKb ?: 0) * 1024L
        val targetMaxBytes = if (maxKb != null) maxKb.toLong() * 1024L else Long.MAX_VALUE

        var low = 1
        var high = 100
        var bestQuality = -1

        while (low <= high) {
            val mid = (low + high) / 2
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, mid, baos)
            val size = baos.size().toLong()
            baos.close()

            if (size in targetMinBytes..targetMaxBytes) {
                bestQuality = mid
                low = mid + 1 // 在范围内尝试更高质量
            } else if (size > targetMaxBytes) {
                high = mid - 1
            } else {
                low = mid + 1
            }
        }

        if (bestQuality == -1) return false
        return saveBitmap(bitmap, outputFile, bestQuality)
    }

    /**
     * 从ByteArray解码Bitmap
     */
    fun decodeFromBytes(bytes: ByteArray, maxWidth: Int = 4096, maxHeight: Int = 4096): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.inSampleSize = calculateInSampleSize(options, maxWidth, maxHeight)
            options.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * 计算采样率
     */
    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2

            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }

        return inSampleSize
    }
}