package com.example.lumiscan.core.inpaint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo

/**
 * OpenCV Inpainting 处理器
 * 使用 OpenCV 的 inpaint 函数进行图像修复
 *
 * 支持两种算法：
 * - TELEA：基于快速行进法，边缘更平滑
 * - NS：基于 Navier-Stokes 方程，纹理效果略好
 */
class OpenCVInpaintProcessor {

    companion object {
        private const val TAG = "OpenCVInpaintProcessor"

        // Inpainting 算法常量（延迟初始化以避免在 OpenCV 加载前访问）
        const val INPAINT_TELEA = 1  // Photo.INPAINT_TELEA
        const val INPAINT_NS = 0     // Photo.INPAINT_NS

        // 默认修复半径
        private const val DEFAULT_INPAINT_RADIUS = 3.0

        // 扩展边距（用于更好的修复效果）
        private const val PADDING = 16

        // OpenCV 初始化状态（全局）
        @Volatile
        private var isOpenCVLoaded = false

        // 在静态块中加载原生库
        init {
            try {
                System.loadLibrary("opencv_java4")
                isOpenCVLoaded = true
                Log.d(TAG, "OpenCV native library loaded")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load OpenCV native library", e)
            }
        }
    }

    private var isInitialized = false
    private var inpaintMethod = INPAINT_NS  // 默认使用 NS 算法
    private var inpaintRadius = DEFAULT_INPAINT_RADIUS

    /**
     * 初始化 OpenCV
     * @return true 如果初始化成功
     */
    suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        // 静态块已经尝试加载了，直接返回结果
        if (isOpenCVLoaded) {
            isInitialized = true
            Log.d(TAG, "OpenCV already loaded, initialize() returning true")
            return@withContext true
        }

        // 如果静态块没有成功加载，再尝试一次
        Log.d(TAG, "Static init failed, trying alternative methods...")
        try {
            System.loadLibrary("opencv_java4")
            isOpenCVLoaded = true
            isInitialized = true
            Log.d(TAG, "OpenCV loaded via System.loadLibrary in initialize()")
            return@withContext true
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "Failed to load opencv_java4 in initialize()", e)
        }

        false
    }

    /**
     * 设置 inpainting 算法
     * @param method INPAINT_TELEA 或 INPAINT_NS
     */
    fun setInpaintMethod(method: Int) {
        inpaintMethod = method
    }

    /**
     * 设置修复半径
     * @param radius 修复半径（像素），值越大修复范围越广但可能更模糊
     */
    fun setInpaintRadius(radius: Double) {
        inpaintRadius = radius.coerceIn(1.0, 10.0)
    }

    /**
     * 对指定区域进行图像修复
     * @param bitmap 原始图像
     * @param maskRect 需要修复的区域（在原始图像坐标系中）
     * @return 修复后的图像，如果失败则返回 null
     */
    suspend fun inpaint(bitmap: Bitmap, maskRect: Rect): Bitmap? = withContext(Dispatchers.Default) {
        if (!isAvailable()) {
            Log.w(TAG, "OpenCV not initialized, call initialize() first")
            return@withContext null
        }

        try {
            // 1. 扩展修复区域（添加上下文以获得更好效果）
            val expandedRect = expandRect(maskRect, bitmap.width, bitmap.height, PADDING)

            // 2. 裁剪出需要处理的区域
            val croppedBitmap = Bitmap.createBitmap(
                bitmap,
                expandedRect.left,
                expandedRect.top,
                expandedRect.width(),
                expandedRect.height()
            )

            // 3. 转换为 OpenCV Mat
            val srcMat = Mat()
            Utils.bitmapToMat(croppedBitmap, srcMat)

            // 转换为 BGR（OpenCV 默认格式）
            Imgproc.cvtColor(srcMat, srcMat, Imgproc.COLOR_RGBA2BGR)

            // 4. 创建 mask（相对于裁剪区域）
            val maskMat = Mat.zeros(srcMat.rows(), srcMat.cols(), org.opencv.core.CvType.CV_8UC1)
            val relativeRect = Rect(
                maskRect.left - expandedRect.left,
                maskRect.top - expandedRect.top,
                maskRect.right - expandedRect.left,
                maskRect.bottom - expandedRect.top
            )

            // 在 mask 上绘制白色矩形（表示需要修复的区域）
            Imgproc.rectangle(
                maskMat,
                org.opencv.core.Point(relativeRect.left.toDouble(), relativeRect.top.toDouble()),
                org.opencv.core.Point(relativeRect.right.toDouble(), relativeRect.bottom.toDouble()),
                Scalar(255.0),
                -1  // 填充
            )

            // 5. 执行 inpainting
            val dstMat = Mat()
            Photo.inpaint(srcMat, maskMat, dstMat, inpaintRadius, inpaintMethod)

            // 6. 转换回 Bitmap
            Imgproc.cvtColor(dstMat, dstMat, Imgproc.COLOR_BGR2RGBA)
            val resultBitmap = Bitmap.createBitmap(dstMat.cols(), dstMat.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(dstMat, resultBitmap)

            // 7. 将修复结果合并回原图
            val finalBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(finalBitmap)
            canvas.drawBitmap(resultBitmap, expandedRect.left.toFloat(), expandedRect.top.toFloat(), null)

            // 释放资源
            srcMat.release()
            maskMat.release()
            dstMat.release()
            croppedBitmap.recycle()
            resultBitmap.recycle()

            Log.d(TAG, "Inpainting completed using ${if (inpaintMethod == INPAINT_TELEA) "TELEA" else "NS"} algorithm")
            finalBitmap
        } catch (e: Exception) {
            Log.e(TAG, "Inpainting failed", e)
            null
        }
    }

    /**
     * 批量修复多个区域
     */
    suspend fun inpaintMultiple(bitmap: Bitmap, maskRects: List<Rect>): Bitmap? = withContext(Dispatchers.Default) {
        if (maskRects.isEmpty()) return@withContext bitmap

        if (!isAvailable()) {
            Log.w(TAG, "OpenCV not initialized, call initialize() first")
            return@withContext null
        }

        try {
            // 转换为 OpenCV Mat
            val srcMat = Mat()
            Utils.bitmapToMat(bitmap, srcMat)
            Imgproc.cvtColor(srcMat, srcMat, Imgproc.COLOR_RGBA2BGR)

            // 创建合并的 mask
            val maskMat = Mat.zeros(srcMat.rows(), srcMat.cols(), org.opencv.core.CvType.CV_8UC1)

            for (rect in maskRects) {
                Imgproc.rectangle(
                    maskMat,
                    org.opencv.core.Point(rect.left.toDouble(), rect.top.toDouble()),
                    org.opencv.core.Point(rect.right.toDouble(), rect.bottom.toDouble()),
                    Scalar(255.0),
                    -1
                )
            }

            // 执行 inpainting
            val dstMat = Mat()
            Photo.inpaint(srcMat, maskMat, dstMat, inpaintRadius, inpaintMethod)

            // 转换回 Bitmap
            Imgproc.cvtColor(dstMat, dstMat, Imgproc.COLOR_BGR2RGBA)
            val resultBitmap = Bitmap.createBitmap(dstMat.cols(), dstMat.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(dstMat, resultBitmap)

            // 释放资源
            srcMat.release()
            maskMat.release()
            dstMat.release()

            Log.d(TAG, "Batch inpainting completed for ${maskRects.size} regions")
            resultBitmap
        } catch (e: Exception) {
            Log.e(TAG, "Batch inpainting failed", e)
            null
        }
    }

    /**
     * 释放资源
     */
    fun close() {
        isInitialized = false
    }

    /**
     * 检查是否可用（OpenCV 原生库已加载）
     */
    fun isAvailable(): Boolean = isOpenCVLoaded

    private fun expandRect(rect: Rect, maxWidth: Int, maxHeight: Int, padding: Int): Rect {
        return Rect(
            (rect.left - padding).coerceAtLeast(0),
            (rect.top - padding).coerceAtLeast(0),
            (rect.right + padding).coerceAtMost(maxWidth),
            (rect.bottom + padding).coerceAtMost(maxHeight)
        )
    }
}
