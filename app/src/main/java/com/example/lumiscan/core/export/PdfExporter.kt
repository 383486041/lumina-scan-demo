package com.example.lumiscan.core.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.graphics.Rect
import android.graphics.Paint
import com.example.lumiscan.core.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * PDF导出器
 */
class PdfExporter(private val context: Context) {

    /**
     * 导出为PDF
     * @param imagePaths 图片路径列表
     * @param fileName 输出文件名
     * @param options 导出选项
     * @return 导出的PDF文件
     */
    suspend fun exportToPdf(
        imagePaths: List<String>,
        fileName: String,
        options: PdfExportOptions = PdfExportOptions()
    ): File? = withContext(Dispatchers.IO) {
        if (imagePaths.isEmpty()) return@withContext null

        val pdfDocument = PdfDocument()

        try {
            imagePaths.forEachIndexed { index, imagePath ->
                val bitmap = BitmapFactory.decodeFile(imagePath) ?: return@forEachIndexed

                // 计算页面尺寸
                val (pageWidth, pageHeight) = when (options.paperSize) {
                    PaperSize.A4 -> Pair(595, 842) // A4尺寸(pt)
                    PaperSize.LETTER -> Pair(612, 792) // Letter尺寸(pt)
                    PaperSize.FIT_IMAGE -> Pair(bitmap.width, bitmap.height)
                }

                // 创建页面
                val pageInfo = PdfDocument.PageInfo.Builder(
                    pageWidth,
                    pageHeight,
                    index + 1
                ).create()

                val page = pdfDocument.startPage(pageInfo)

                // 计算图片绘制区域（考虑边距）
                val canvas = page.canvas
                val margin = options.margin
                val rect = Rect(
                    margin,
                    margin,
                    pageWidth - margin,
                    pageHeight - margin
                )

                // 绘制图片
                val paint = Paint().apply {
                    isAntiAlias = true
                    isFilterBitmap = true
                }
                canvas.drawBitmap(bitmap, null, rect, paint)

                pdfDocument.finishPage(page)
                bitmap.recycle()
            }

            // 保存PDF
            val outputFile = File(FileUtil.getExportDir(context), fileName)
            FileOutputStream(outputFile).use { outputStream ->
                pdfDocument.writeTo(outputStream)
            }

            outputFile
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            pdfDocument.close()
        }
    }
}

/**
 * PDF导出选项
 */
data class PdfExportOptions(
    val paperSize: PaperSize = PaperSize.A4,
    val margin: Int = 20,  // 单位：pt
    val quality: Int = 90
)

/**
 * 纸张大小
 */
enum class PaperSize {
    A4,        // 210 x 297 mm
    LETTER,    // 216 x 279 mm
    FIT_IMAGE  // 适应图片大小
}