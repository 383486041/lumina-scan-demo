package com.example.lumiscan.core.beauty.processor

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import com.example.lumiscan.core.beauty.OpenCVInitializer

/**
 * 磨皮处理器
 * 使用 OpenCV 双边滤波实现皮肤平滑效果
 */
class SkinSmoother {

    /**
     * 应用磨皮效果
     * @param bitmap 输入图片
     * @param intensity 磨皮强度 (0-100)
     * @return 处理后的图片
     */
    suspend fun smooth(bitmap: Bitmap, intensity: Int): Bitmap = withContext(Dispatchers.Default) {
        if (intensity <= 0) {
            return@withContext bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        if (!OpenCVInitializer.ensureLoaded()) {
            return@withContext bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        val rgbaMat = Mat()
        val bgrMat = Mat()
        val dstMat = Mat()
        val resultRgbaMat = Mat()

        try {
            // Bitmap 转 Mat (RGBA 4通道)
            Utils.bitmapToMat(bitmap, rgbaMat)

            // RGBA -> BGR (3通道)，bilateralFilter 只支持 CV_8UC1 或 CV_8UC3
            Imgproc.cvtColor(rgbaMat, bgrMat, Imgproc.COLOR_RGBA2BGR)

            // 根据强度计算参数
            val normalizedIntensity = intensity.coerceIn(1, 100)

            // 映射强度到滤波参数
            // 强度 0-100 映射到 d: 5-15, sigmaColor: 10-100, sigmaSpace: 5-50
            val d = (normalizedIntensity / 10 + 5).coerceIn(5, 15)
            val sigmaColor = (normalizedIntensity * 0.9 + 10).coerceIn(10.0, 100.0)
            val sigmaSpace = (normalizedIntensity * 0.45 + 5).coerceIn(5.0, 50.0)

            // 应用双边滤波
            Imgproc.bilateralFilter(bgrMat, dstMat, d, sigmaColor, sigmaSpace)

            // 如果强度较低，与原图混合以获得更自然的效果
            if (intensity < 50) {
                val alpha = intensity / 50.0
                val blendedMat = Mat()
                org.opencv.core.Core.addWeighted(dstMat, alpha, bgrMat, 1 - alpha, 0.0, blendedMat)

                // BGR -> RGBA
                Imgproc.cvtColor(blendedMat, resultRgbaMat, Imgproc.COLOR_BGR2RGBA)
                blendedMat.release()

                val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(resultRgbaMat, result)
                return@withContext result
            }

            // BGR -> RGBA
            Imgproc.cvtColor(dstMat, resultRgbaMat, Imgproc.COLOR_BGR2RGBA)

            // 转回 Bitmap
            val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(resultRgbaMat, result)
            result
        } finally {
            rgbaMat.release()
            bgrMat.release()
            dstMat.release()
            resultRgbaMat.release()
        }
    }

    /**
     * 应用增强磨皮效果（使用高斯模糊 + 原图混合）
     * 这是一种更激进的磨皮方式，效果更明显但可能损失更多细节
     */
    suspend fun smoothEnhanced(bitmap: Bitmap, intensity: Int): Bitmap = withContext(Dispatchers.Default) {
        if (intensity <= 0) {
            return@withContext bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        if (!OpenCVInitializer.ensureLoaded()) {
            return@withContext bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        val srcMat = Mat()
        val blurredMat = Mat()

        try {
            Utils.bitmapToMat(bitmap, srcMat)

            val normalizedIntensity = intensity.coerceIn(1, 100)

            // 高斯模糊核大小（必须是奇数）
            val kernelSize = (normalizedIntensity / 5).let {
                if (it % 2 == 0) it + 1 else it
            }.coerceIn(3, 21)

            // 应用高斯模糊
            Imgproc.GaussianBlur(
                srcMat,
                blurredMat,
                Size(kernelSize.toDouble(), kernelSize.toDouble()),
                0.0
            )

            // 混合原图和模糊图（保留原图的细节）
            val alpha = normalizedIntensity / 100.0 * 0.7 // 最多 70% 的模糊效果
            val blendedMat = Mat()
            org.opencv.core.Core.addWeighted(blurredMat, alpha, srcMat, 1 - alpha, 0.0, blendedMat)

            val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(blendedMat, result)

            blendedMat.release()
            result
        } finally {
            srcMat.release()
            blurredMat.release()
        }
    }
}
