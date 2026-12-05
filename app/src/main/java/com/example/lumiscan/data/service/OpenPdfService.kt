package com.example.lumiscan.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * PdfBox-Android 服务 - 生成带有真正可编辑文本层的 PDF
 */
class OpenPdfService(private val context: Context) {

    companion object {
        private const val TAG = "OpenPdfService"

        // A4 纸尺寸（72 DPI 单位）
        private const val PAGE_WIDTH = 595f
        private const val PAGE_HEIGHT = 842f

        // 字体文件路径
        private const val FONT_ASSET_PATH = "fonts/NotoSansSC-Regular.ttf"
        private const val REMOTE_IMAGE_MAX_RETRIES = 2
        private const val REMOTE_RETRY_DELAY_MS = 500L
    }

    // ML Kit 文字识别器（支持中文）
    private val textRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private var pdfBoxInitialized = false

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    data class OcrLine(
        val text: String,
        val box: Rect,
        val confidence: Float
    )

    /**
     * 图片在 PDF 页面中的布局信息
     */
    data class ImageLayout(
        val x: Float,           // 图片左下角 X
        val y: Float,           // 图片左下角 Y
        val width: Float,       // 缩放后宽度
        val height: Float,      // 缩放后高度
        val scale: Float,       // 缩放比例
        val bitmapWidth: Int,   // 原始图片宽度
        val bitmapHeight: Int   // 原始图片高度
    )

    private fun ensurePdfBoxInitialized() {
        if (!pdfBoxInitialized) {
            PDFBoxResourceLoader.init(context)
            pdfBoxInitialized = true
            Log.d(TAG, "PDFBox initialized")
        }
    }

    suspend fun generatePdfWithEditableText(
        imagePaths: List<String>,
        outputName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        if (imagePaths.isEmpty()) {
            return@withContext Result.failure(Exception("No images to generate PDF"))
        }

        Log.d(TAG, "Generating editable PDF from ${imagePaths.size} images using PdfBox-Android")

        var generationSucceeded = false
        var document: PDDocument? = null
        val totalPages = imagePaths.size
        val pdfFile = createPdfFile(outputName)

        try {
            ensurePdfBoxInitialized()

            val pdfDocument = PDDocument()
            document = pdfDocument

            val chineseFont = loadChineseFont(pdfDocument)
            if (chineseFont == null) {
                Log.w(TAG, "Chinese font not available, text layer will be skipped")
            }

            for ((index, path) in imagePaths.withIndex()) {
                val pageNo = index + 1
                val bitmap = loadBitmapWithRetry(path, pageNo, totalPages)
                    ?: return@withContext Result.failure(
                        Exception("第${pageNo}/${totalPages}页图片加载失败")
                    )

                try {
                    // 进行 OCR 识别
                    val ocrLines = performOcr(bitmap)
                    Log.d(TAG, "OCR found ${ocrLines.size} lines on page $pageNo")

                    // 创建页面
                    val page = PDPage(PDRectangle(PAGE_WIDTH, PAGE_HEIGHT))
                    pdfDocument.addPage(page)

                    // 计算图片布局（统一使用这个布局信息）
                    val layout = calculateImageLayout(bitmap)

                    // 添加图片
                    addImageToPage(pdfDocument, page, bitmap, layout)

                    // 添加可编辑文本层
                    if (ocrLines.isNotEmpty() && chineseFont != null) {
                        addTextLayer(pdfDocument, page, ocrLines, chineseFont, layout)
                    }
                } catch (e: Exception) {
                    return@withContext Result.failure(
                        Exception("第${pageNo}/${totalPages}页写入PDF失败: ${e.message}", e)
                    )
                } finally {
                    bitmap.recycle()
                }
            }

            if (pdfDocument.numberOfPages != totalPages) {
                return@withContext Result.failure(
                    Exception("PDF页数不一致: 输入${totalPages}页，输出${pdfDocument.numberOfPages}页")
                )
            }

            pdfDocument.save(pdfFile)
            generationSucceeded = true

            Log.d(TAG, "Editable PDF generated: ${pdfFile.absolutePath}, size: ${pdfFile.length()}")
            return@withContext Result.success(pdfFile)

        } catch (e: Exception) {
            Log.e(TAG, "PdfBox-Android generation error", e)
            return@withContext Result.failure(e)
        } finally {
            try {
                document?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to close PDDocument: ${e.message}")
            }
            if (!generationSucceeded && pdfFile.exists()) {
                runCatching { pdfFile.delete() }
            }
        }
    }

    /**
     * 计算图片在 PDF 页面中的布局
     */
    private fun calculateImageLayout(bitmap: Bitmap): ImageLayout {
        val scaleX = PAGE_WIDTH / bitmap.width
        val scaleY = PAGE_HEIGHT / bitmap.height
        val scale = minOf(scaleX, scaleY)

        val scaledWidth = bitmap.width * scale
        val scaledHeight = bitmap.height * scale

        // 居中放置，(x, y) 是图片左下角在 PDF 坐标系中的位置
        val x = (PAGE_WIDTH - scaledWidth) / 2
        val y = (PAGE_HEIGHT - scaledHeight) / 2

        return ImageLayout(
            x = x,
            y = y,
            width = scaledWidth,
            height = scaledHeight,
            scale = scale,
            bitmapWidth = bitmap.width,
            bitmapHeight = bitmap.height
        )
    }

    private fun loadChineseFont(document: PDDocument): PDFont? {
        return try {
            context.assets.open(FONT_ASSET_PATH).use { inputStream ->
                PDType0Font.load(document, inputStream)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load Chinese font: ${e.message}")
            null
        }
    }

    /**
     * 添加图片到页面
     */
    private fun addImageToPage(document: PDDocument, page: PDPage, bitmap: Bitmap, layout: ImageLayout) {
        val byteArrayOutputStream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, byteArrayOutputStream)
        val imageBytes = byteArrayOutputStream.toByteArray()

        val pdImage = JPEGFactory.createFromByteArray(document, imageBytes)

        PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true).use { contentStream ->
            contentStream.drawImage(pdImage, layout.x, layout.y, layout.width, layout.height)
        }
    }

    /**
     * 添加可编辑文本层
     *
     * 坐标转换说明：
     * - Android 坐标系：原点在左上角，Y 向下增长
     * - PDF 坐标系：原点在左下角，Y 向上增长
     * - 图片在 PDF 中的位置：左下角 (layout.x, layout.y)，右上角 (layout.x + layout.width, layout.y + layout.height)
     */
    private fun addTextLayer(
        document: PDDocument,
        page: PDPage,
        ocrLines: List<OcrLine>,
        font: PDFont,
        layout: ImageLayout
    ) {
        PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true).use { contentStream ->
            // 设置文本渲染模式为不可见（但可选择/编辑）
            contentStream.setRenderingMode(RenderingMode.NEITHER)

            for (line in ocrLines) {
                try {
                    val box = line.box
                    val text = line.text

                    // 过滤掉字体不支持的字符
                    val filteredText = filterUnsupportedCharacters(text, font)
                    if (filteredText.isBlank()) continue

                    // OCR 框的尺寸（在原始图片坐标系中）
                    val boxWidth = (box.right - box.left).toFloat()
                    val boxHeight = (box.bottom - box.top).toFloat()

                    // 计算字体大小：使用框高度的 90%
                    val fontSize = (boxHeight * layout.scale * 0.9f).coerceIn(4f, 72f)

                    // ===== 坐标转换 =====
                    // Android 坐标 (box.left, box.top) 是相对于图片左上角的
                    // 图片左上角在 PDF 中的位置是 (layout.x, layout.y + layout.height)

                    // PDF X 坐标：从图片左边界开始
                    val pdfX = layout.x + box.left * layout.scale

                    // PDF Y 坐标：
                    // 1. 图片顶部在 PDF 中的 Y = layout.y + layout.height
                    // 2. Android 中 box.bottom 是文字框底部（距图片顶部的距离）
                    // 3. PDF 中文字基线通常在框底部往上一点（约 15% 的位置）
                    // 4. 所以 PDF Y = 图片顶部Y - (box.bottom - boxHeight * 0.15) * scale
                    //              = layout.y + layout.height - box.bottom * scale + boxHeight * 0.15 * scale
                    val pdfY = layout.y + layout.height - box.bottom * layout.scale + boxHeight * 0.15f * layout.scale

                    Log.d(TAG, "Text: '$filteredText', Android box: (${box.left}, ${box.top}, ${box.right}, ${box.bottom}), PDF pos: ($pdfX, $pdfY), fontSize: $fontSize")

                    contentStream.beginText()
                    contentStream.setFont(font, fontSize)
                    contentStream.newLineAtOffset(pdfX, pdfY)
                    contentStream.showText(filteredText)
                    contentStream.endText()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to add text line: ${line.text}, error: ${e.message}")
                }
            }
        }
    }

    private fun filterUnsupportedCharacters(text: String, font: PDFont): String {
        val sb = StringBuilder()
        for (char in text) {
            try {
                font.encode(char.toString())
                sb.append(char)
            } catch (e: Exception) {
                // 字符不支持，跳过
            }
        }
        return sb.toString()
    }

    private suspend fun performOcr(bitmap: Bitmap): List<OcrLine> {
        return try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)

            val result = suspendCancellableCoroutine<Text> { continuation ->
                textRecognizer.process(inputImage)
                    .addOnSuccessListener { text ->
                        continuation.resume(text)
                    }
                    .addOnFailureListener { e ->
                        continuation.resumeWithException(e)
                    }
            }

            val lines = mutableListOf<OcrLine>()
            for (block in result.textBlocks) {
                for (line in block.lines) {
                    val box = line.boundingBox ?: continue
                    lines.add(
                        OcrLine(
                            text = line.text,
                            box = box,
                            confidence = line.confidence ?: 0f
                        )
                    )
                }
            }
            lines
        } catch (e: Exception) {
            Log.w(TAG, "OCR failed: ${e.message}")
            emptyList()
        }
    }

    private fun createPdfFile(outputName: String): File {
        val pdfDir = File(context.cacheDir, "pdf")
        if (!pdfDir.exists()) {
            pdfDir.mkdirs()
        }
        val safeName = outputName.ifBlank { "document" }.replace("\\s+".toRegex(), "_")
        return File(pdfDir, "${safeName}_${System.currentTimeMillis()}_editable.pdf")
    }

    private fun loadBitmapWithRetry(path: String, pageNo: Int, totalPages: Int): Bitmap? {
        val isRemote = path.startsWith("http", ignoreCase = true)
        val maxAttempts = if (isRemote) REMOTE_IMAGE_MAX_RETRIES + 1 else 1

        for (attempt in 1..maxAttempts) {
            val bitmap = loadBitmap(path)
            if (bitmap != null) {
                if (attempt > 1) {
                    Log.d(TAG, "第${pageNo}/${totalPages}页图片重试成功，attempt=$attempt")
                }
                return bitmap
            }

            if (attempt < maxAttempts) {
                Log.w(TAG, "第${pageNo}/${totalPages}页图片加载失败，准备重试 attempt=${attempt + 1}/$maxAttempts: $path")
                try {
                    Thread.sleep(REMOTE_RETRY_DELAY_MS * attempt)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }

        return null
    }

    private fun loadBitmap(path: String): Bitmap? {
        return try {
            if (path.startsWith("http", ignoreCase = true)) {
                // HTTP URL：通过 OkHttp 下载（云端图片未缓存到本地时的兜底）
                val request = Request.Builder().url(path).build()
                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        response.body?.byteStream()?.use { inputStream ->
                            BitmapFactory.decodeStream(inputStream)
                        }
                    } else {
                        Log.w(TAG, "Failed to download image, HTTP ${response.code}: $path")
                        null
                    }
                }
            } else {
                val file = File(path)
                if (!file.exists()) {
                    Log.w(TAG, "File does not exist: $path")
                    return null
                }

                val bitmap = BitmapFactory.decodeFile(path) ?: return null
                val rotatedBitmap = applyExifRotation(path, bitmap)
                Log.d(TAG, "Loaded bitmap: ${rotatedBitmap.width}x${rotatedBitmap.height} from $path")
                rotatedBitmap
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load bitmap: $path", e)
            null
        }
    }

    private fun applyExifRotation(path: String, bitmap: Bitmap): Bitmap {
        return try {
            val exif = ExifInterface(path)
            val orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )

            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.preScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.preScale(-1f, 1f)
                }
                else -> return bitmap
            }

            val rotatedBitmap = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
            )
            if (rotatedBitmap != bitmap) {
                bitmap.recycle()
            }
            rotatedBitmap
        } catch (e: Exception) {
            Log.w(TAG, "Failed to apply EXIF rotation: ${e.message}")
            bitmap
        }
    }
}
