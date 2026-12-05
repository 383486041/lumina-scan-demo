package com.example.lumiscan.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.util.Base64
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ExportDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class ApiNotImplementedException(message: String) : Exception(message)

/**
 * PDF service for generating PDFs with editable text layer using PdfBox-Android
 */
class PdfService(private val context: Context) {

    companion object {
        private const val TAG = "PdfService"
        private const val PDF_TIMEOUT_MS = 120000L
        // A4纸尺寸使用300 DPI（打印质量）：8.27 × 300 = 2481, 11.69 × 300 = 3507
        private const val PAGE_WIDTH = 2481
        private const val PAGE_HEIGHT = 3507
        private const val REMOTE_IMAGE_MAX_RETRIES = 2
        private const val REMOTE_RETRY_DELAY_MS = 500L
    }

    private val documentApi = RetrofitClient.getInstance().getDocumentApi()

    // PdfBox-Android 服务，用于生成带有真正可编辑文本层的 PDF
    private val pdfBoxService by lazy { OpenPdfService(context) }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(PDF_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(PDF_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    /**
     * Legacy cloud OCR export (kept for compatibility with other callers)
     */
    suspend fun exportPdfWithOcr(
        documentId: String,
        imageUrls: List<String>? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("Not logged in, cannot export PDF"))
            }

            val authHeader = "Bearer $token"
            val request = ExportDto.PdfOcrExportRequest(
                imageUrls = imageUrls,
                ocrLanguage = "chi_sim+eng"
            )

            Log.d(TAG, "Requesting PDF-OCR export for document: $documentId")

            val response = documentApi.exportPdfWithOcr(authHeader, documentId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val pdfResponse = response.body()?.data
                    ?: return@withContext Result.failure(Exception("PDF export response is empty"))

                Log.d(TAG, "PDF-OCR export successful, pageCount: ${pdfResponse.pageCount}")

                if (!pdfResponse.pdfBase64.isNullOrEmpty()) {
                    val pdfFile = savePdfFromBase64(pdfResponse.pdfBase64, documentId)
                    return@withContext Result.success(pdfFile)
                }

                if (!pdfResponse.pdfUrl.isNullOrEmpty()) {
                    val pdfFile = downloadPdfFromUrl(pdfResponse.pdfUrl, documentId)
                    return@withContext Result.success(pdfFile)
                }

                return@withContext Result.failure(Exception("PDF export response has no data"))
            } else if (response.code() == 404) {
                Log.w(TAG, "PDF-OCR API not implemented (404), will fallback to local generation")
                return@withContext Result.failure(ApiNotImplementedException("PDF-OCR API not implemented"))
            } else {
                val errorMessage = response.body()?.message ?: "PDF export failed: ${response.code()}"
                Log.e(TAG, "PDF-OCR export failed: $errorMessage")
                return@withContext Result.failure(Exception(errorMessage))
            }
        } catch (e: Exception) {
            Log.e(TAG, "PDF-OCR export error", e)
            return@withContext Result.failure(e)
        }
    }

    /**
     * Generate PDF from local images without text layer (fallback method)
     */
    suspend fun generatePdfFromImages(
        imagePaths: List<String>,
        outputName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        var pdfDocument: PdfDocument? = null
        try {
            if (imagePaths.isEmpty()) {
                return@withContext Result.failure(Exception("No images to generate PDF"))
            }

            Log.d(TAG, "Generating PDF from ${imagePaths.size} images (no text layer)")

            val localPdfDocument = PdfDocument()
            pdfDocument = localPdfDocument
            var pageNumber = 1
            val totalPages = imagePaths.size

            imagePaths.forEachIndexed { index, path ->
                val pageNo = index + 1
                val bitmap = loadBitmapWithRetry(path, pageNo, totalPages)
                    ?: return@withContext Result.failure(
                        Exception("第${pageNo}/${totalPages}页图片加载失败")
                    )

                try {
                    val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                    val page = localPdfDocument.startPage(pageInfo)
                    try {
                        val canvas = page.canvas

                        val scale = minOf(
                            PAGE_WIDTH.toFloat() / bitmap.width,
                            PAGE_HEIGHT.toFloat() / bitmap.height
                        )

                        val scaledWidth = (bitmap.width * scale).toInt()
                        val scaledHeight = (bitmap.height * scale).toInt()

                        val left = (PAGE_WIDTH - scaledWidth) / 2f
                        val top = (PAGE_HEIGHT - scaledHeight) / 2f

                        val scaledBitmap = Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
                        try {
                            canvas.drawBitmap(scaledBitmap, left, top, null)
                        } finally {
                            if (scaledBitmap != bitmap) {
                                scaledBitmap.recycle()
                            }
                        }

                        localPdfDocument.finishPage(page)
                    } catch (e: Exception) {
                        return@withContext Result.failure(
                            Exception("第${pageNo}/${totalPages}页写入PDF失败: ${e.message}", e)
                        )
                    }

                    pageNumber++
                } finally {
                    bitmap.recycle()
                }
            }

            if (pageNumber - 1 != totalPages) {
                return@withContext Result.failure(
                    Exception("PDF页数不一致: 输入${totalPages}页，输出${pageNumber - 1}页")
                )
            }

            val pdfFile = createPdfFile(outputName)
            FileOutputStream(pdfFile).use { outputStream ->
                localPdfDocument.writeTo(outputStream)
            }
            localPdfDocument.close()
            pdfDocument = null

            Log.d(TAG, "PDF generated successfully: ${pdfFile.absolutePath}, size: ${pdfFile.length()}")

            return@withContext Result.success(pdfFile)
        } catch (e: Exception) {
            Log.e(TAG, "PDF generation error", e)
            return@withContext Result.failure(e)
        } finally {
            try {
                pdfDocument?.close()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to close PdfDocument: ${e.message}")
            }
        }
    }

    /**
     * 生成带有真正可编辑文本层的 PDF（使用 PdfBox-Android）
     *
     * 此方法生成的 PDF 中的文本层是真正的 PDF 文本对象，
     * 可以在 Adobe Acrobat 等软件中直接选择、复制和编辑。
     *
     * 注意：需要在 assets/fonts/ 目录下放置 NotoSansSC-Regular.ttf 字体文件
     *
     * @param imagePaths 图片路径列表
     * @param outputName 输出文件名
     * @return 生成的 PDF 文件
     */
    suspend fun generatePdfWithEditableOcr(
        imagePaths: List<String>,
        outputName: String
    ): Result<File> {
        return pdfBoxService.generatePdfWithEditableText(imagePaths, outputName)
    }

    private fun savePdfFromBase64(base64Data: String, documentId: String): File {
        val cleanBase64 = base64Data
            .replace("\n", "")
            .replace("\r", "")
            .replace(" ", "")

        val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)

        val pdfDir = File(context.cacheDir, "pdf")
        if (!pdfDir.exists()) {
            pdfDir.mkdirs()
        }

        val pdfFile = File(pdfDir, "doc_${documentId}_${System.currentTimeMillis()}.pdf")
        pdfFile.writeBytes(bytes)

        Log.d(TAG, "PDF saved from Base64: ${pdfFile.absolutePath}, size: ${pdfFile.length()}")

        return pdfFile
    }

    private fun downloadPdfFromUrl(url: String, documentId: String): File {
        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        val response = httpClient.newCall(request).execute()

        if (!response.isSuccessful) {
            throw Exception("PDF download failed: ${response.code}")
        }

        val bytes = response.body?.bytes()
            ?: throw Exception("PDF download response is empty")

        val pdfDir = File(context.cacheDir, "pdf")
        if (!pdfDir.exists()) {
            pdfDir.mkdirs()
        }

        val pdfFile = File(pdfDir, "doc_${documentId}_${System.currentTimeMillis()}.pdf")
        pdfFile.writeBytes(bytes)

        Log.d(TAG, "PDF downloaded: ${pdfFile.absolutePath}, size: ${pdfFile.length()}")

        return pdfFile
    }

    private fun createPdfFile(outputName: String): File {
        val pdfDir = File(context.cacheDir, "pdf")
        if (!pdfDir.exists()) {
            pdfDir.mkdirs()
        }
        val safeName = outputName.ifBlank { "document" }.replace("\\s+".toRegex(), "_")
        return File(pdfDir, "${safeName}_${System.currentTimeMillis()}.pdf")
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
                val request = Request.Builder().url(path).build()
                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        response.body?.byteStream()?.use { inputStream ->
                            BitmapFactory.decodeStream(inputStream)
                        }
                    } else {
                        null
                    }
                }
            } else {
                val file = File(path)
                if (file.exists()) {
                    val bitmap = BitmapFactory.decodeFile(path) ?: return null
                    // 处理 EXIF 旋转
                    val rotatedBitmap = applyExifRotation(path, bitmap)
                    Log.d(TAG, "Loaded bitmap: ${rotatedBitmap.width}x${rotatedBitmap.height} from $path")
                    rotatedBitmap
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load bitmap: $path", e)
            null
        }
    }

    /**
     * 根据 EXIF 信息旋转图片
     */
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
                else -> return bitmap // 无需旋转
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

    fun clearPdfCache() {
        try {
            val pdfDir = File(context.cacheDir, "pdf")
            if (pdfDir.exists()) {
                pdfDir.listFiles()?.forEach { file ->
                    file.delete()
                }
            }
            Log.d(TAG, "PDF cache cleared")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear PDF cache", e)
        }
    }
}
