package com.example.lumiscan.core.beauty.processor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 美白处理器
 * 使用 ColorMatrix 实现皮肤美白效果
 */
class SkinWhitener {

    /**
     * 应用美白效果
     * @param bitmap 输入图片
     * @param intensity 美白强度 (0-100)
     * @return 处理后的图片
     */
    suspend fun whiten(bitmap: Bitmap, intensity: Int): Bitmap = withContext(Dispatchers.Default) {
        if (intensity <= 0) {
            return@withContext bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        val normalizedIntensity = intensity.coerceIn(1, 100)

        // 创建结果 Bitmap
        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 计算美白参数
        // 美白效果通过提高亮度和轻微降低饱和度实现

        // 亮度增加量 (0-40)
        val brightness = normalizedIntensity * 0.4f

        // 饱和度降低量 (1.0-0.85)，轻微降饱和让肤色更白皙
        val saturation = 1f - (normalizedIntensity / 100f * 0.15f)

        // 对比度轻微降低 (1.0-0.95)，让皮肤更平滑
        val contrast = 1f - (normalizedIntensity / 100f * 0.05f)

        // 构建 ColorMatrix
        val colorMatrix = ColorMatrix()

        // 1. 先应用饱和度调整
        colorMatrix.setSaturation(saturation)

        // 2. 应用亮度和对比度调整
        val brightnessContrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )

        colorMatrix.postConcat(brightnessContrastMatrix)

        // 3. 可选：添加轻微的红润效果（让皮肤更有气色）
        if (normalizedIntensity > 30) {
            val warmth = (normalizedIntensity - 30) / 70f * 5f // 最多增加 5 的红色
            val warmthMatrix = ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, warmth,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f, -warmth * 0.3f, // 轻微减少蓝色
                    0f, 0f, 0f, 1f, 0f
                )
            )
            colorMatrix.postConcat(warmthMatrix)
        }

        // 应用 ColorMatrix
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)

        result
    }

    /**
     * 应用冷白效果（偏蓝白）
     * 适合清冷风格的证件照
     */
    suspend fun whitenCool(bitmap: Bitmap, intensity: Int): Bitmap = withContext(Dispatchers.Default) {
        if (intensity <= 0) {
            return@withContext bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        val normalizedIntensity = intensity.coerceIn(1, 100)

        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val brightness = normalizedIntensity * 0.35f
        val saturation = 1f - (normalizedIntensity / 100f * 0.2f)

        val colorMatrix = ColorMatrix()
        colorMatrix.setSaturation(saturation)

        // 冷色调矩阵（轻微增加蓝色，减少红色）
        val coolMatrix = ColorMatrix(
            floatArrayOf(
                1f, 0f, 0f, 0f, brightness - normalizedIntensity * 0.05f,
                0f, 1f, 0f, 0f, brightness,
                0f, 0f, 1f, 0f, brightness + normalizedIntensity * 0.08f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        colorMatrix.postConcat(coolMatrix)
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)

        result
    }

    /**
     * 应用暖白效果（偏粉白）
     * 适合甜美风格的证件照
     */
    suspend fun whitenWarm(bitmap: Bitmap, intensity: Int): Bitmap = withContext(Dispatchers.Default) {
        if (intensity <= 0) {
            return@withContext bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        val normalizedIntensity = intensity.coerceIn(1, 100)

        val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val brightness = normalizedIntensity * 0.35f
        val saturation = 1f - (normalizedIntensity / 100f * 0.1f)

        val colorMatrix = ColorMatrix()
        colorMatrix.setSaturation(saturation)

        // 暖色调矩阵（轻微增加红色和黄色）
        val warmMatrix = ColorMatrix(
            floatArrayOf(
                1f, 0f, 0f, 0f, brightness + normalizedIntensity * 0.08f,
                0f, 1f, 0f, 0f, brightness + normalizedIntensity * 0.03f,
                0f, 0f, 1f, 0f, brightness - normalizedIntensity * 0.05f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        colorMatrix.postConcat(warmMatrix)
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)

        result
    }
}
