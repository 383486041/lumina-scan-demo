package com.example.lumiscan.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.domain.model.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * PDF导入服务
 * 负责处理PDF文件的导入：
 * - 直接上传PDF原文件到云端（与Word导入一致）
 * - 不转换为图片，保留PDF原始格式
 */
class PdfImportService(private val context: Context) {

    companion object {
        private const val TAG = "PdfImportService"
        private const val PDF_RENDER_DPI = 300 // 渲染PDF缩略图的DPI

        @Volatile
        private var instance: PdfImportService? = null

        fun getInstance(context: Context): PdfImportService {
            return instance ?: synchronized(this) {
                instance ?: PdfImportService(context.applicationContext).also { instance = it }
            }
        }
    }

    private val documentService by lazy { DocumentService.getInstance(context) }

    /**
     * 导入PDF文件并创建文档
     * 直接上传PDF原文件到云端，不转换为图片
     *
     * @param pdfUri PDF文件的Uri
     * @param customTitle 自定义标题（可选，默认使用文件名）
     * @param folderId 目标文件夹ID（可选，用于将文档保存到指定文件夹）
     * @param progressCallback 进度回调
     * @return 创建的文档
     */
    suspend fun importPdfAndCreateDocument(
        pdfUri: Uri,
        customTitle: String? = null,
        folderId: String? = null,
        progressCallback: ((String) -> Unit)? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "开始导入PDF: $pdfUri")
            progressCallback?.invoke("正在解析PDF文件...")

            // 1. 检查登录状态
            if (!SessionManager.isLoggedIn(context)) {
                return@withContext Result.failure(Exception("请先登录后再导入PDF文档"))
            }

            // 2. 保存PDF文件到本地
            val pdfFile = saveUriToFile(pdfUri)
            if (pdfFile == null) {
                return@withContext Result.failure(Exception("无法读取PDF文件"))
            }

            // 3. 获取PDF文件名作为默认标题
            val fileName = getFileNameFromUri(pdfUri)
            val documentTitle = customTitle ?: generateImportTitle(fileName)

            Log.d(TAG, "文档标题: $documentTitle")

            // 4. 直接上传PDF文件到云端（不转换为图片）
            progressCallback?.invoke("正在上传到云端...")
            documentService.createPdfDocument(
                pdfFilePath = pdfFile.absolutePath,
                title = documentTitle,
                folderId = folderId,
                progressCallback = { current, total ->
                    progressCallback?.invoke("上传中...")
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "导入PDF失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 保存Uri内容到本地文件
     */
    private fun saveUriToFile(uri: Uri): File? {
        return try {
            val tempDir = File(FileUtil.getTempDir(context), "pdf_temp")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }

            val timestamp = System.currentTimeMillis()
            val localFile = File(tempDir, "pdf_${timestamp}.pdf")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(localFile).use { output ->
                    input.copyTo(output)
                }
            }

            localFile
        } catch (e: Exception) {
            Log.e(TAG, "保存PDF文件失败", e)
            null
        }
    }

    /**
     * 从Uri获取文件名
     */
    private fun getFileNameFromUri(uri: Uri): String {
        var fileName = "unknown"

        // 尝试从ContentResolver获取文件名
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) {
                fileName = cursor.getString(nameIndex) ?: "unknown"
            }
        }

        // 移除.pdf扩展名
        if (fileName.lowercase(Locale.getDefault()).endsWith(".pdf")) {
            fileName = fileName.dropLast(4)
        }

        return fileName
    }

    /**
     * 生成导入文档的标题
     * 命名规则：导入（PDF）时间戳
     */
    private fun generateImportTitle(originalFileName: String): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        val timestamp = sdf.format(Date())

        return "导入（PDF）${timestamp}"
    }

    /**
     * 获取PDF页数（不实际转换）
     * 用于预览或显示信息
     */
    suspend fun getPdfPageCount(pdfUri: Uri): Int = withContext(Dispatchers.IO) {
        var pdfRenderer: PdfRenderer? = null
        var fileDescriptor: ParcelFileDescriptor? = null

        try {
            fileDescriptor = context.contentResolver.openFileDescriptor(pdfUri, "r")
                ?: return@withContext 0

            pdfRenderer = PdfRenderer(fileDescriptor)
            pdfRenderer.pageCount
        } catch (e: Exception) {
            Log.e(TAG, "获取PDF页数失败: ${e.message}")
            0
        } finally {
            try {
                pdfRenderer?.close()
                fileDescriptor?.close()
            } catch (ignored: Exception) {}
        }
    }

    /**
     * 获取PDF预览缩略图（仅第一页）
     */
    suspend fun getPdfThumbnail(pdfUri: Uri, maxWidth: Int = 200): Bitmap? = withContext(Dispatchers.IO) {
        var pdfRenderer: PdfRenderer? = null
        var fileDescriptor: ParcelFileDescriptor? = null

        try {
            fileDescriptor = context.contentResolver.openFileDescriptor(pdfUri, "r")
                ?: return@withContext null

            pdfRenderer = PdfRenderer(fileDescriptor)

            if (pdfRenderer.pageCount == 0) {
                return@withContext null
            }

            val page = pdfRenderer.openPage(0)
            try {
                // 计算缩略图尺寸
                val scale = maxWidth.toFloat() / page.width
                val width = maxWidth
                val height = (page.height * scale).toInt()

                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)

                page.render(
                    bitmap,
                    null,
                    null,
                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                )

                bitmap
            } finally {
                page.close()
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取PDF缩略图失败: ${e.message}")
            null
        } finally {
            try {
                pdfRenderer?.close()
                fileDescriptor?.close()
            } catch (ignored: Exception) {}
        }
    }

    /**
     * 检查文件是否为PDF文档
     */
    fun isPdfDocument(uri: Uri): Boolean {
        val mimeType = context.contentResolver.getType(uri)
        return mimeType == "application/pdf"
    }

    /**
     * 检查文件是否为PDF文档（根据文件名）
     */
    fun isPdfDocument(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext == "pdf"
    }
}
