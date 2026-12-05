package com.example.lumiscan.core.idphoto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import java.io.File
import java.io.FileOutputStream

/**
 * 本地排版照合成器。
 * 固定 4列×2行 排列到6寸相纸上（1800×1200 @300dpi）。
 */
class LayoutComposer {

    companion object {
        // 6寸相纸尺寸 (152mm × 102mm @300dpi)
        private const val PAPER_WIDTH = 1800
        private const val PAPER_HEIGHT = 1200

        // 相纸背景色（浅灰）
        private const val PAPER_BG_COLOR = 0xFFF0F0F0.toInt()

        // 固定 4列 × 2行
        private const val COLS = 4
        private const val ROWS = 2
        private const val COPIES = 8

        // 照片间距（像素）
        private const val SPACING = 12
        // 外边距（像素）
        private const val MARGIN = 20
    }

    /**
     * 合成排版照
     * @param photo 单张证件照 Bitmap（已含背景色）
     * @param backgroundColor 背景色，用于填充每个照片单元格底色（处理透明 PNG 情况）
     */
    fun compose(
        photo: Bitmap,
        backgroundColor: String? = null
    ): Bitmap {
        val photoRatio = photo.width.toFloat() / photo.height

        // 可用区域
        val availW = PAPER_WIDTH - 2 * MARGIN
        val availH = PAPER_HEIGHT - 2 * MARGIN

        // 根据宽高双约束计算单张尺寸
        val maxCellW = (availW - (COLS - 1) * SPACING) / COLS
        val maxCellH = (availH - (ROWS - 1) * SPACING) / ROWS
        val cellWFromH = (maxCellH * photoRatio).toInt()
        val cellW = minOf(maxCellW, cellWFromH)
        val cellH = (cellW / photoRatio).toInt()

        // 网格居中
        val gridW = COLS * cellW + (COLS - 1) * SPACING
        val gridH = ROWS * cellH + (ROWS - 1) * SPACING
        val offsetX = (PAPER_WIDTH - gridW) / 2
        val offsetY = (PAPER_HEIGHT - gridH) / 2

        val output = Bitmap.createBitmap(PAPER_WIDTH, PAPER_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(PAPER_BG_COLOR)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val bgColor = parseColorSafe(backgroundColor)

        var placed = 0
        for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                if (placed >= COPIES) break
                val x = offsetX + c * (cellW + SPACING)
                val y = offsetY + r * (cellH + SPACING)
                val destRect = Rect(x, y, x + cellW, y + cellH)

                // 先画背景色（处理透明 PNG）
                if (bgColor != Color.TRANSPARENT) {
                    canvas.save()
                    canvas.clipRect(destRect)
                    canvas.drawColor(bgColor)
                    canvas.restore()
                }

                canvas.drawBitmap(photo, null, destRect, paint)
                placed++
            }
        }

        return output
    }

    /**
     * 合成并导出为 JPEG
     */
    fun exportToJpeg(
        photo: Bitmap,
        outputDir: File,
        backgroundColor: String? = null,
        fileName: String? = null
    ): Result<File> {
        return try {
            val bitmap = compose(photo, backgroundColor)
            if (!outputDir.exists()) outputDir.mkdirs()
            val safeName = fileName ?: "id_photo_layout_${System.currentTimeMillis()}.jpg"
            val outputFile = File(outputDir, safeName)
            FileOutputStream(outputFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
                stream.flush()
            }
            bitmap.recycle()
            Result.success(outputFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseColorSafe(color: String?): Int {
        if (color.isNullOrBlank()) return Color.WHITE
        return try {
            Color.parseColor(color)
        } catch (_: Exception) {
            Color.WHITE
        }
    }
}
