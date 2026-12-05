package com.example.lumiscan.core.scan

import android.graphics.*
import com.example.lumiscan.domain.model.FilterMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 滤镜处理器
 */
class FilterProcessor {

    /**
     * 应用滤镜
     */
    suspend fun applyFilter(bitmap: Bitmap, mode: FilterMode): Bitmap =
        withContext(Dispatchers.Default) {
            when (mode) {
                FilterMode.NONE -> bitmap
                FilterMode.AUTO -> applyAutoEnhance(bitmap)
                FilterMode.BW -> applyBlackWhite(bitmap)
                FilterMode.COLOR -> applyColorEnhance(bitmap)
                FilterMode.PHOTO -> applyPhotoEnhance(bitmap)
            }
        }

    /**
     * 同步版本，便于 Java 代码直接调用
     */
    fun applyFilterSync(bitmap: Bitmap, mode: FilterMode): Bitmap {
        return when (mode) {
            FilterMode.NONE -> bitmap
            FilterMode.AUTO -> applyAutoEnhance(bitmap)
            FilterMode.BW -> applyBlackWhite(bitmap)
            FilterMode.COLOR -> applyColorEnhance(bitmap)
            FilterMode.PHOTO -> applyPhotoEnhance(bitmap)
        }
    }

    /**
     * 自动增强
     */
    private fun applyAutoEnhance(bitmap: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, bitmap.config)
        val canvas = Canvas(result)
        val paint = Paint()

        // 增加对比度和亮度
        val colorMatrix = ColorMatrix(
            floatArrayOf(
                1.2f, 0f, 0f, 0f, 10f,
                0f, 1.2f, 0f, 0f, 10f,
                0f, 0f, 1.2f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)

        return result
    }

    /**
     * 黑白滤镜
     */
    private fun applyBlackWhite(bitmap: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, bitmap.config)
        val canvas = Canvas(result)
        val paint = Paint()

        // 灰度化 + 高对比度
        val colorMatrix = ColorMatrix()
        colorMatrix.setSaturation(0f) // 灰度化

        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                2f, 0f, 0f, 0f, -128f,
                0f, 2f, 0f, 0f, -128f,
                0f, 0f, 2f, 0f, -128f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        colorMatrix.postConcat(contrastMatrix)
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)

        return result
    }

    /**
     * 彩色增强
     */
    private fun applyColorEnhance(bitmap: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, bitmap.config)
        val canvas = Canvas(result)
        val paint = Paint()

        // 增加饱和度和对比度
        val colorMatrix = ColorMatrix()
        colorMatrix.setSaturation(1.3f) // 增加饱和度

        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                1.3f, 0f, 0f, 0f, 0f,
                0f, 1.3f, 0f, 0f, 0f,
                0f, 0f, 1.3f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        colorMatrix.postConcat(contrastMatrix)
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)

        return result
    }

    /**
     * 照片模式
     */
    private fun applyPhotoEnhance(bitmap: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, bitmap.config)
        val canvas = Canvas(result)
        val paint = Paint()

        // 轻微增强，保持自然
        val colorMatrix = ColorMatrix(
            floatArrayOf(
                1.1f, 0f, 0f, 0f, 5f,
                0f, 1.1f, 0f, 0f, 5f,
                0f, 0f, 1.1f, 0f, 5f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)

        return result
    }
}
