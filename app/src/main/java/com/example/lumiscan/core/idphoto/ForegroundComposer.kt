package com.example.lumiscan.core.idphoto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.File
import java.io.FileOutputStream

/**
 * 本地前景与背景色合成器。
 */
class ForegroundComposer {

    data class ForegroundData(
        val foregroundBitmap: Bitmap,
        val alphaMask: ByteArray? = null,
        val maskWidth: Int = foregroundBitmap.width,
        val maskHeight: Int = foregroundBitmap.height
    )

    fun fromMattingBitmap(mattingBitmap: Bitmap): ForegroundData {
        val normalized = if (mattingBitmap.config == Bitmap.Config.ARGB_8888) {
            mattingBitmap
        } else {
            mattingBitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        return ForegroundData(
            foregroundBitmap = normalized,
            maskWidth = normalized.width,
            maskHeight = normalized.height
        )
    }

    fun compose(
        foregroundData: ForegroundData,
        backgroundColor: String
    ): Bitmap {
        val width = foregroundData.foregroundBitmap.width
        val height = foregroundData.foregroundBitmap.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(parseColorSafe(backgroundColor))
        canvas.drawBitmap(foregroundData.foregroundBitmap, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        return output
    }

    fun exportCompositeToJpeg(
        foregroundData: ForegroundData,
        backgroundColor: String,
        outputDir: File,
        fileName: String? = null
    ): Result<File> {
        return try {
            if (!outputDir.exists()) {
                outputDir.mkdirs()
            }
            val safeName = fileName ?: "id_photo_bg_${System.currentTimeMillis()}.jpg"
            val outputFile = File(outputDir, safeName)
            val outputBitmap = compose(foregroundData, backgroundColor)
            FileOutputStream(outputFile).use { stream ->
                if (!outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)) {
                    return Result.failure(IllegalStateException("导出合成图失败"))
                }
                stream.flush()
            }
            outputBitmap.recycle()
            Result.success(outputFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseColorSafe(color: String): Int {
        return try {
            Color.parseColor(color)
        } catch (_: Exception) {
            Color.WHITE
        }
    }
}
