package com.example.lumiscan.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 扫描能力服务（示例实现，纯本地）
 *
 * 原工程的云端增强 / 排版转换依赖第三方私有接口，本开源版不做内置，
 * 统一收敛到本类，方便替换成你自己的实现：
 *   - scanImageWithRetry / scanImage / scanImageBlocking：默认原样返回（可接你自己的增强）
 *   - convertToWord / convertToExcel：本地用 Apache POI 把扫描页嵌进 docx / xlsx，可直接用
 *   - removeWatermark / removeHandwriting：需要视觉模型，未实现，返回失败由调用方降级
 */
class CloudScanService(private val context: Context) {

    companion object {
        private const val TAG = "CloudScanService"

        @Volatile
        private var instance: CloudScanService? = null

        fun getInstance(context: Context): CloudScanService =
            instance ?: synchronized(this) {
                instance ?: CloudScanService(context.applicationContext).also { instance = it }
            }
    }

    // ---------------- 图像增强 ----------------

    /**
     * 文档增强（带重试）。未接入云端时直接返回原图，保证流程可跑通。
     * 想接入自己的服务，只需要在这里换成你的实现。
     */
    suspend fun scanImageWithRetry(bitmap: Bitmap): Result<Bitmap> = withContext(Dispatchers.IO) {
        Result.success(bitmap)
    }

    suspend fun scanImage(bitmap: Bitmap, forceRefreshSignature: Boolean = false): Result<Bitmap> =
        withContext(Dispatchers.IO) {
            Result.success(bitmap)
        }

    fun scanImageBlocking(bitmap: Bitmap, forceRefresh: Boolean = false): Bitmap? = bitmap

    /** 去水印：需要视觉模型，示例未实现 */
    suspend fun removeWatermarkWithRetry(bitmap: Bitmap): Result<Bitmap> =
        Result.failure(UnsupportedOperationException("示例未接入去水印能力"))

    /** 去手写：需要视觉模型，示例未实现 */
    suspend fun removeHandwritingWithRetry(bitmap: Bitmap): Result<Bitmap> =
        Result.failure(UnsupportedOperationException("示例未接入去手写能力"))

    fun isQpsError(e: Throwable): Boolean = false

    // ---------------- 格式转换（本地 POI 实现） --------------

    suspend fun convertToWord(imagePaths: List<String>): Result<File> = withContext(Dispatchers.IO) {
        convertToWordStreaming(imagePaths) { _, _ -> }
    }

    suspend fun convertToExcel(imagePaths: List<String>): Result<File> = withContext(Dispatchers.IO) {
        convertToExcelStreaming(imagePaths) { _, _ -> }
    }

    /**
     * 逐页转 Word：每完成一页回调一次，最后返回合并后的文件。
     * 这里用 POI 把每张扫描图原样嵌入一页，不做版面还原。
     */
    suspend fun convertToWordStreaming(
        imagePaths: List<String>,
        onPageConverted: suspend (pageIndex: Int, pageFile: File) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val usable = imagePaths.filter { File(it).exists() }
            require(usable.isNotEmpty()) { "没有可用的图片路径" }

            val doc = XWPFDocument()
            usable.forEachIndexed { index, path ->
                val paragraph: XWPFParagraph = doc.createParagraph()
                val run = paragraph.createRun()
                FileInputStream(path).use { fis ->
                    run.addPicture(
                        fis,
                        org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG,
                        File(path).name,
                        6 * 914400,
                        8 * 914400
                    )
                }
                if (index < usable.size - 1) {
                    run.addBreak(org.apache.poi.xwpf.usermodel.BreakType.PAGE)
                }
            }
            val out = File(context.cacheDir, "scan_${System.currentTimeMillis()}.docx")
            FileOutputStream(out).use { doc.write(it) }
            doc.close()
            usable.indices.forEach { i -> onPageConverted(i, out) }
            out
        }.onFailure { Log.e(TAG, "convertToWord failed", it) }
    }

    /**
     * 逐页转 Excel：每完成一页回调一次，最后返回合并后的文件。
     */
    suspend fun convertToExcelStreaming(
        imagePaths: List<String>,
        onPageConverted: suspend (pageIndex: Int, pageFile: File) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val usable = imagePaths.filter { File(it).exists() }
            require(usable.isNotEmpty()) { "没有可用的图片路径" }

            val wb = org.apache.poi.xssf.usermodel.XSSFWorkbook()
            usable.forEachIndexed { index, path ->
                val sheet = wb.createSheet("Page${index + 1}")
                val drawing = sheet.createDrawingPatriarch()
                val anchor = drawing.createAnchor(0, 0, 0, 0, 0, 0, 10, 20)
                FileInputStream(path).use { fis ->
                    val bytes = fis.readBytes()
                    drawing.createPicture(anchor, wb.addPicture(bytes, org.apache.poi.ss.usermodel.Workbook.PICTURE_TYPE_PNG))
                }
            }
            val out = File(context.cacheDir, "scan_${System.currentTimeMillis()}.xlsx")
            FileOutputStream(out).use { wb.write(it) }
            wb.close()
            usable.indices.forEach { i -> onPageConverted(i, out) }
            out
        }.onFailure { Log.e(TAG, "convertToExcel failed", it) }
    }

    // ---------------- Word 文本工具 --------------

    fun extractTextFromWord(wordFile: File): String {
        if (!wordFile.exists()) throw IllegalStateException("Word 文件不存在: ${wordFile.absolutePath}")
        val builder = StringBuilder()
        FileInputStream(wordFile).use { fis ->
            XWPFDocument(fis).use { doc ->
                doc.paragraphs.forEach { p ->
                    val text = p.text?.trim()
                    if (!text.isNullOrEmpty()) builder.appendLine(text)
                }
                doc.tables.forEach { table ->
                    table.rows.forEach { row ->
                        val cells = row.tableCells.mapNotNull { it.text?.trim()?.takeIf { t -> t.isNotEmpty() } }
                        if (cells.isNotEmpty()) builder.appendLine(cells.joinToString("\t"))
                    }
                    builder.appendLine()
                }
            }
        }
        return builder.toString().trim()
    }

    fun convertWordToTxt(wordFile: File, outputFileName: String? = null): File {
        val text = extractTextFromWord(wordFile)
        val name = outputFileName ?: "converted_${System.currentTimeMillis()}"
        val txt = File(context.cacheDir, "$name.txt")
        txt.writeText(text, Charsets.UTF_8)
        return txt
    }
}
