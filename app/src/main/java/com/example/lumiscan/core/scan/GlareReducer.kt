package com.example.lumiscan.core.scan

import android.graphics.Bitmap
import android.util.Log
import com.example.lumiscan.core.beauty.OpenCVInitializer
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * 反光消除处理器
 * 使用 CLAHE（自适应直方图均衡）压制局部过曝高光，
 * 恢复因反光而丢失的文字和细节。
 */
object GlareReducer {

    private const val TAG = "GlareReducer"

    /**
     * 对证件图像进行反光消除增强
     *
     * 处理流程：
     * 1. 转到 LAB 色彩空间，只处理亮度通道（L），保留色彩不变
     * 2. 对 L 通道应用 CLAHE，压制高亮区域、提升暗部细节
     * 3. 转回 RGB
     *
     * @param bitmap 原始证件图像
     * @param clipLimit CLAHE 对比度限制，值越大增强越强（默认 2.0，建议 1.5-3.0）
     * @param tileSize CLAHE 分块大小，值越小越精细（默认 8x8）
     * @return 增强后的图像；OpenCV 不可用时返回原图
     */
    fun enhance(
        bitmap: Bitmap,
        clipLimit: Double = 2.0,
        tileSize: Int = 8
    ): Bitmap {
        if (!OpenCVInitializer.ensureLoaded()) {
            Log.w(TAG, "OpenCV not available, returning original bitmap")
            return bitmap
        }

        val srcMat = Mat()
        val labMat = Mat()

        try {
            Utils.bitmapToMat(bitmap, srcMat)

            // RGBA → BGR
            val bgrMat = Mat()
            Imgproc.cvtColor(srcMat, bgrMat, Imgproc.COLOR_RGBA2BGR)

            // BGR → LAB（只需要处理亮度通道 L）
            Imgproc.cvtColor(bgrMat, labMat, Imgproc.COLOR_BGR2Lab)

            // 分离 L, A, B 通道
            val channels = mutableListOf<Mat>()
            Core.split(labMat, channels)

            // 对 L 通道应用 CLAHE
            val clahe = Imgproc.createCLAHE(
                clipLimit,
                Size(tileSize.toDouble(), tileSize.toDouble())
            )
            clahe.apply(channels[0], channels[0])

            // 合并通道
            Core.merge(channels, labMat)

            // LAB → BGR → RGBA
            Imgproc.cvtColor(labMat, bgrMat, Imgproc.COLOR_Lab2BGR)
            Imgproc.cvtColor(bgrMat, srcMat, Imgproc.COLOR_BGR2RGBA)

            val result = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(srcMat, result)

            // 释放
            bgrMat.release()
            channels.forEach { it.release() }

            return result
        } catch (e: Exception) {
            Log.e(TAG, "Glare reduction failed, returning original", e)
            return bitmap
        } finally {
            srcMat.release()
            labMat.release()
        }
    }
}
