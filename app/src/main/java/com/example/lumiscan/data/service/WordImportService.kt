package com.example.lumiscan.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.domain.model.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Word文档导入服务
 * 将Word文档转换为图片，然后走图片文档创建流程（无需AI增强）
 *
 * 主流程（使用优化的OfficeToImageService）：
 * 1. 使用 Apache POI 将 Word 转换为 HTML
 * 2. 使用 OfficeToImageService 渲染并截图为高质量图片
 * 3. 使用 DocumentService 创建云端文档
 *
 * 备用流程（直接WebView截图，作为fallback）：
 * 1. 使用 Apache POI 将 Word 转换为 HTML
 * 2. 使用 WebView 渲染 HTML 并截图为图片
 * 3. 使用 DocumentService 创建云端文档
 */
class WordImportService(private val context: Context) {

    companion object {
        private const val TAG = "WordImportService"
        private const val JPEG_QUALITY = 90
        private const val PAGE_WIDTH = 2100  // A4 宽度 (像素，约 300dpi)
        private const val PAGE_HEIGHT = 2970 // A4 高度

        @Volatile
        private var instance: WordImportService? = null

        fun getInstance(context: Context): WordImportService {
            return instance ?: synchronized(this) {
                instance ?: WordImportService(context.applicationContext).also { instance = it }
            }
        }
    }

    private val documentService by lazy { DocumentService.getInstance(context) }
    private val officePreviewService by lazy { LocalOfficePreviewService(context) }
    private val officeToImageService by lazy { OfficeToImageService.getInstance(context) }
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 导入Word文件并创建文档
     * 直接上传Word原文件到云端，不转换为图片
     *
     * @param wordUri Word文件的Uri
     * @param customTitle 自定义标题（可选）
     * @param folderId 目标文件夹ID（可选）
     * @param progressCallback 进度回调
     * @return 创建的文档
     */
    suspend fun importWordAndCreateDocument(
        wordUri: Uri,
        customTitle: String? = null,
        folderId: String? = null,
        progressCallback: ((String) -> Unit)? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "开始导入Word: $wordUri")
            progressCallback?.invoke("正在解析Word文件...")

            // 1. 保存Word文件到本地
            val wordFile = saveUriToFile(wordUri)
            if (wordFile == null) {
                return@withContext Result.failure(Exception("无法读取Word文件"))
            }

            val fileName = getFileNameFromUri(wordUri)
            val documentTitle = customTitle ?: generateImportTitle(fileName)

            Log.d(TAG, "文档标题: $documentTitle")

            // 2. 检查登录状态
            if (!SessionManager.isLoggedIn(context)) {
                return@withContext Result.failure(Exception("请先登录后再导入Word文档"))
            }

            // 3. 直接上传Word文件到云端（不转换为图片）
            progressCallback?.invoke("正在上传到云端...")
            documentService.createWordDocument(
                wordFilePath = wordFile.absolutePath,
                title = documentTitle,
                folderId = folderId,
                progressCallback = { current, total ->
                    progressCallback?.invoke("上传中...")
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "导入Word失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 使用优化的Office转图片服务转换Word
     * 流程：Word -> HTML -> WebView渲染 -> 图片
     */
    private suspend fun convertWordViaOptimizedService(
        wordFile: File,
        documentTitle: String
    ): List<String> {
        return try {
            val result = officeToImageService.convertWordToImages(wordFile, documentTitle)
            if (result.isSuccess) {
                result.getOrThrow()
            } else {
                Log.w(TAG, "优化转换失败: ${result.exceptionOrNull()?.message}")
                emptyList()
            }
        } catch (e: Exception) {
            Log.e(TAG, "优化转换方式失败", e)
            emptyList()
        }
    }

    /**
     * 通过WebView截图方式转换Word为图片（备用方案）
     * 流程：Word -> HTML -> WebView截图 -> 图片
     */
    private suspend fun convertWordViaWebView(wordFile: File, documentTitle: String): List<String> {
        return try {
            // Word转HTML
            val htmlResult = officePreviewService.convertWordToHtml(wordFile)
            if (htmlResult.isFailure) {
                Log.e(TAG, "Word转HTML失败: ${htmlResult.exceptionOrNull()?.message}")
                return emptyList()
            }

            val html = htmlResult.getOrThrow()
            Log.d(TAG, "Word转HTML成功")

            // WebView渲染并截图
            renderHtmlToImages(html, documentTitle)
        } catch (e: Exception) {
            Log.e(TAG, "WebView截图方式失败", e)
            emptyList()
        }
    }

    /**
     * 使用WebView渲染HTML并截图为图片
     */
    private suspend fun renderHtmlToImages(
        html: String,
        documentTitle: String
    ): List<String> = suspendCancellableCoroutine { continuation ->
        mainHandler.post {
            try {
                val webView = WebView(context).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        builtInZoomControls = false
                        displayZoomControls = false
                    }
                    setBackgroundColor(Color.WHITE)
                    // 设置固定宽度，高度自适应
                    measure(
                        View.MeasureSpec.makeMeasureSpec(PAGE_WIDTH, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                    )
                }

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)

                        // 延迟一下确保渲染完成
                        mainHandler.postDelayed({
                            try {
                                val imagePaths = captureWebViewToImages(webView, documentTitle)
                                webView.destroy()
                                continuation.resume(imagePaths)
                            } catch (e: Exception) {
                                Log.e(TAG, "截图失败", e)
                                webView.destroy()
                                continuation.resume(emptyList())
                            }
                        }, 500)
                    }
                }

                // 加载HTML内容
                webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)

            } catch (e: Exception) {
                Log.e(TAG, "创建WebView失败", e)
                continuation.resume(emptyList())
            }
        }
    }

    /**
     * 将WebView内容截图并分页保存为图片
     */
    private fun captureWebViewToImages(webView: WebView, documentTitle: String): List<String> {
        val imagePaths = mutableListOf<String>()

        try {
            // 重新测量以获取完整内容高度
            webView.measure(
                View.MeasureSpec.makeMeasureSpec(PAGE_WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )

            val contentWidth = PAGE_WIDTH
            val contentHeight = webView.measuredHeight.coerceAtLeast(100)

            webView.layout(0, 0, contentWidth, contentHeight)

            Log.d(TAG, "WebView尺寸: ${contentWidth}x${contentHeight}")

            // 创建临时目录
            val tempDir = File(FileUtil.getTempDir(context), "word_import_${System.currentTimeMillis()}")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }

            // 计算需要多少页
            val pageCount = ((contentHeight + PAGE_HEIGHT - 1) / PAGE_HEIGHT).coerceAtLeast(1)
            Log.d(TAG, "需要 $pageCount 页")

            for (pageIndex in 0 until pageCount) {
                val startY = pageIndex * PAGE_HEIGHT
                val pageHeight = minOf(PAGE_HEIGHT, contentHeight - startY)

                if (pageHeight <= 0) break

                // 创建页面bitmap
                val bitmap = Bitmap.createBitmap(contentWidth, pageHeight, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)

                // 偏移canvas以截取对应区域
                canvas.translate(0f, -startY.toFloat())
                webView.draw(canvas)

                // 保存为JPEG
                val imageFile = File(tempDir, "page_${pageIndex + 1}.jpg")
                FileOutputStream(imageFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
                }

                imagePaths.add(imageFile.absolutePath)
                Log.d(TAG, "页面 ${pageIndex + 1} 保存完成: ${imageFile.absolutePath}")

                bitmap.recycle()
            }

        } catch (e: Exception) {
            Log.e(TAG, "截图保存失败", e)
        }

        return imagePaths
    }

    /**
     * 保存Uri内容到本地文件
     */
    private fun saveUriToFile(uri: Uri): File? {
        return try {
            val tempDir = File(FileUtil.getTempDir(context), "word_temp")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }

            val timestamp = System.currentTimeMillis()
            val localFile = File(tempDir, "word_${timestamp}.docx")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(localFile).use { output ->
                    input.copyTo(output)
                }
            }

            localFile
        } catch (e: Exception) {
            Log.e(TAG, "保存文件失败", e)
            null
        }
    }

    /**
     * 从Uri获取文件名
     */
    private fun getFileNameFromUri(uri: Uri): String {
        var fileName = "unknown"

        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) {
                fileName = cursor.getString(nameIndex) ?: "unknown"
            }
        }

        // 移除扩展名
        val extIndex = fileName.lastIndexOf('.')
        if (extIndex > 0) {
            fileName = fileName.substring(0, extIndex)
        }

        return fileName
    }

    /**
     * 生成导入文档的标题
     */
    private fun generateImportTitle(originalFileName: String): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        val timestamp = sdf.format(Date())

        val truncatedName = if (originalFileName.length > 20) {
            originalFileName.take(20) + "..."
        } else {
            originalFileName
        }

        return "导入（DOCX）${timestamp}"
    }

    /**
     * 检查文件是否为Word文档
     */
    fun isWordDocument(uri: Uri): Boolean {
        val mimeType = context.contentResolver.getType(uri)
        return mimeType in listOf(
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
    }

    /**
     * 检查文件是否为Word文档（根据文件名）
     */
    fun isWordDocument(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in listOf("doc", "docx")
    }
}
