package com.example.lumiscan.core.scan

import android.graphics.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * 透视校正器
 */
class PerspectiveCorrector {

    /**
     * 执行透视校正
     * @param bitmap 原始图片
     * @param corners 四个角点（左上、右上、右下、左下）
     * @return 校正后的图片
     */
    suspend fun correctPerspective(bitmap: Bitmap, corners: List<PointF>): Bitmap? =
        withContext(Dispatchers.Default) {
            if (corners.size != 4) return@withContext null

            try {
                // 排序角点（左上、右上、右下、左下）
                val sortedCorners = sortCorners(corners)

                // 计算目标尺寸
                val width = maxOf(
                    distance(sortedCorners[0], sortedCorners[1]),
                    distance(sortedCorners[2], sortedCorners[3])
                ).toInt()

                val height = maxOf(
                    distance(sortedCorners[0], sortedCorners[3]),
                    distance(sortedCorners[1], sortedCorners[2])
                ).toInt()

                if (width <= 0 || height <= 0) return@withContext null

                // 目标点
                val dst = floatArrayOf(
                    0f, 0f,              // 左上
                    width.toFloat(), 0f,  // 右上
                    width.toFloat(), height.toFloat(),  // 右下
                    0f, height.toFloat()  // 左下
                )

                // 源点
                val src = floatArrayOf(
                    sortedCorners[0].x, sortedCorners[0].y,
                    sortedCorners[1].x, sortedCorners[1].y,
                    sortedCorners[2].x, sortedCorners[2].y,
                    sortedCorners[3].x, sortedCorners[3].y
                )

                // 计算透视变换矩阵
                val matrix = Matrix()
                matrix.setPolyToPoly(src, 0, dst, 0, 4)

                // 应用变换
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { result ->
                    val canvas = Canvas(result)
                    canvas.drawBitmap(bitmap, matrix, Paint(Paint.ANTI_ALIAS_FLAG))
                }
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }

    /**
     * 排序角点（左上、右上、右下、左下）
     */
    private fun sortCorners(corners: List<PointF>): List<PointF> {
        val sorted = corners.sortedWith(compareBy({ it.y }, { it.x }))

        val topPoints = sorted.take(2).sortedBy { it.x }
        val bottomPoints = sorted.takeLast(2).sortedBy { it.x }

        return listOf(
            topPoints[0],     // 左上
            topPoints[1],     // 右上
            bottomPoints[1],  // 右下
            bottomPoints[0]   // 左下
        )
    }

    /**
     * 计算两点距离
     */
    private fun distance(p1: PointF, p2: PointF): Float {
        val dx = p2.x - p1.x
        val dy = p2.y - p1.y
        return sqrt(dx * dx + dy * dy)
    }
}