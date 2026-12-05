package com.example.lumiscan.core.text

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.example.lumiscan.core.inpaint.OpenCVInpaintProcessor
import com.example.lumiscan.domain.model.TextRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 文字检测与删除处理器
 * 使用 ML Kit 检测文字区域，支持 OpenCV Inpainting 进行智能修复，或回退到背景色填充
 */
class TextRemovalProcessor(private val context: Context) {

    companion object {
        private const val TAG = "TextRemovalProcessor"
    }

    private val recognizer = TextRecognition.getClient(
        ChineseTextRecognizerOptions.Builder().build()
    )

    // OpenCV Inpainting 处理器
    private var inpaintProcessor: OpenCVInpaintProcessor? = null
    private var isInpaintInitialized = false
    private var useInpainting = true  // 是否使用 Inpainting（可配置）

    /**
     * 初始化 OpenCV Inpainting（异步）
     * 建议在应用启动或进入编辑页面时调用
     */
    suspend fun initializeInpainting(): Boolean {
        if (isInpaintInitialized) return inpaintProcessor != null

        return withContext(Dispatchers.IO) {
            try {
                val processor = OpenCVInpaintProcessor()
                if (processor.isAvailable() && processor.initialize()) {
                    inpaintProcessor = processor
                    isInpaintInitialized = true
                    Log.d(TAG, "OpenCV inpainting initialized successfully")
                    true
                } else {
                    Log.w(TAG, "OpenCV inpainting not available, will use fallback method")
                    isInpaintInitialized = true
                    false
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize OpenCV inpainting", e)
                isInpaintInitialized = true
                false
            }
        }
    }

    /**
     * 设置是否使用 Inpainting 进行修复
     */
    fun setUseInpainting(use: Boolean) {
        useInpainting = use
    }

    /**
     * 检查 Inpainting 是否可用
     */
    fun isInpaintingAvailable(): Boolean = inpaintProcessor != null

    /**
     * 设置 Inpainting 算法
     * @param method OpenCVInpaintProcessor.INPAINT_TELEA 或 INPAINT_NS
     */
    fun setInpaintMethod(method: Int) {
        inpaintProcessor?.setInpaintMethod(method)
    }

    /**
     * 检测图片中的文字区域（返回行级别）
     * @param bitmap 要检测的图片
     * @return 检测到的文字区域列表
     */
    suspend fun detectTextRegions(bitmap: Bitmap): List<TextRegion> = withContext(Dispatchers.Default) {
        suspendCancellableCoroutine { continuation ->
            val image = InputImage.fromBitmap(bitmap, 0)

            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val regions = mutableListOf<TextRegion>()

                    // 遍历所有文本块
                    for (block in visionText.textBlocks) {
                        // 遍历每一行
                        for (line in block.lines) {
                            val boundingBox = line.boundingBox ?: continue
                            val text = line.text

                            if (text.isNotBlank() && boundingBox.width() > 0 && boundingBox.height() > 0) {
                                regions.add(
                                    TextRegion(
                                        id = UUID.randomUUID().toString(),
                                        boundingBox = RectF(boundingBox),
                                        originalBox = Rect(boundingBox),
                                        text = text,
                                        isDeleted = false
                                    )
                                )
                            }
                        }
                    }

                    continuation.resume(regions)
                }
                .addOnFailureListener { e ->
                    continuation.resumeWithException(e)
                }
        }
    }

    /**
     * 仅使用 OpenCV Inpainting 进行智能修复（不回退到颜色填充）
     * @param bitmap 原始图片
     * @param region 要删除的文字区域
     * @return 修复后的图片，如果 inpainting 不可用或失败则返回 null
     */
    suspend fun inpaintTextRegion(bitmap: Bitmap, region: TextRegion): Bitmap? = withContext(Dispatchers.Default) {
        if (!useInpainting || inpaintProcessor == null) {
            Log.d(TAG, "Inpainting not available: useInpainting=$useInpainting, processor=${inpaintProcessor != null}")
            return@withContext null
        }

        try {
            val result = inpaintProcessor?.inpaint(bitmap, region.originalBox)
            if (result != null) {
                Log.d(TAG, "Text region inpainted successfully: ${region.text}")
                return@withContext result
            } else {
                Log.w(TAG, "Inpainting returned null")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Inpainting failed with exception", e)
        }
        null
    }

    /**
     * 删除指定文字区域
     * 优先使用 OpenCV Inpainting 进行智能修复，如果不可用则回退到背景色填充
     * @param bitmap 原始图片
     * @param region 要删除的文字区域
     * @return 处理后的图片
     */
    suspend fun removeTextRegion(bitmap: Bitmap, region: TextRegion): Bitmap = withContext(Dispatchers.Default) {
        // 优先尝试使用 OpenCV Inpainting 进行智能修复
        val inpaintedResult = inpaintTextRegion(bitmap, region)
        if (inpaintedResult != null) {
            return@withContext inpaintedResult
        }

        // 回退到背景色填充
        Log.d(TAG, "Using background color fill for text removal")
        removeTextRegionWithColorFill(bitmap, region)
    }

    /**
     * 使用背景色填充删除文字区域（原始方法）
     */
    private fun removeTextRegionWithColorFill(bitmap: Bitmap, region: TextRegion): Bitmap {
        val mutableBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(mutableBitmap)

        val fillColor = sampleBackgroundColor(bitmap, region.originalBox)
        val paint = Paint().apply {
            color = fillColor
            style = Paint.Style.FILL
        }

        canvas.drawRect(RectF(region.originalBox), paint)
        return mutableBitmap
    }

    /**
     * 批量删除多个文字区域
     * 使用 OpenCV Inpainting 进行批量修复效率更高
     */
    suspend fun removeTextRegions(bitmap: Bitmap, regions: List<TextRegion>): Bitmap = withContext(Dispatchers.Default) {
        if (regions.isEmpty()) return@withContext bitmap

        // 优先尝试使用 OpenCV 批量修复
        if (useInpainting && inpaintProcessor != null) {
            try {
                val rects = regions.map { it.originalBox }
                val result = inpaintProcessor?.inpaintMultiple(bitmap, rects)
                if (result != null) {
                    Log.d(TAG, "Multiple text regions removed using OpenCV inpainting")
                    return@withContext result
                }
            } catch (e: Exception) {
                Log.w(TAG, "OpenCV batch inpainting failed, falling back to color fill", e)
            }
        }

        // 回退到逐个背景色填充
        var currentBitmap = bitmap
        for (region in regions) {
            currentBitmap = removeTextRegionWithColorFill(currentBitmap, region)
        }
        currentBitmap
    }

    /**
     * 采样区域周围的背景色
     * 策略：采样区域四周 5px 范围的像素，统计出现频率最高的颜色
     * @param bitmap 原始图片
     * @param rect 文字区域
     * @return 背景色
     */
    fun sampleBackgroundColor(bitmap: Bitmap, rect: Rect): Int {
        val colorCount = mutableMapOf<Int, Int>()
        val margin = 5

        // 采样区域边界
        val left = (rect.left - margin).coerceAtLeast(0)
        val top = (rect.top - margin).coerceAtLeast(0)
        val right = (rect.right + margin).coerceAtMost(bitmap.width)
        val bottom = (rect.bottom + margin).coerceAtMost(bitmap.height)

        // 采样顶部边缘
        for (x in left until right) {
            for (y in top until (rect.top.coerceAtLeast(0))) {
                if (x >= 0 && x < bitmap.width && y >= 0 && y < bitmap.height) {
                    val color = bitmap.getPixel(x, y)
                    colorCount[color] = (colorCount[color] ?: 0) + 1
                }
            }
        }

        // 采样底部边缘
        for (x in left until right) {
            for (y in (rect.bottom.coerceAtMost(bitmap.height)) until bottom) {
                if (x >= 0 && x < bitmap.width && y >= 0 && y < bitmap.height) {
                    val color = bitmap.getPixel(x, y)
                    colorCount[color] = (colorCount[color] ?: 0) + 1
                }
            }
        }

        // 采样左侧边缘
        for (x in left until (rect.left.coerceAtLeast(0))) {
            for (y in top until bottom) {
                if (x >= 0 && x < bitmap.width && y >= 0 && y < bitmap.height) {
                    val color = bitmap.getPixel(x, y)
                    colorCount[color] = (colorCount[color] ?: 0) + 1
                }
            }
        }

        // 采样右侧边缘
        for (x in (rect.right.coerceAtMost(bitmap.width)) until right) {
            for (y in top until bottom) {
                if (x >= 0 && x < bitmap.width && y >= 0 && y < bitmap.height) {
                    val color = bitmap.getPixel(x, y)
                    colorCount[color] = (colorCount[color] ?: 0) + 1
                }
            }
        }

        // 如果没有采样到任何颜色，默认返回白色
        if (colorCount.isEmpty()) {
            return Color.WHITE
        }

        // 返回出现频率最高的颜色
        return colorCount.maxByOrNull { it.value }?.key ?: Color.WHITE
    }

    /**
     * 释放资源
     */
    fun close() {
        recognizer.close()
        inpaintProcessor?.close()
        inpaintProcessor = null
        isInpaintInitialized = false
    }
}
