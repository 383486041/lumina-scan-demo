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
 * Excel文档导入服务
 * 将Excel文档转换为图片，然后走图片文档创建流程（无需AI增强）
 *
 * 主流程（使用优化的OfficeToImageService）：
 * 1. 使用 Apache POI 将 Excel 转换为 HTML
 * 2. 使用 OfficeToImageService 渲染并截图为高质量图片
 * 3. 使用 DocumentService 创建云端文档
 *
 * 备用流程（直接WebView截图，作为fallback）：
 * 1. 使用 Apache POI 将 Excel 转换为 HTML
 * 2. 使用 WebView 渲染 HTML 并截图为图片
 * 3. 使用 DocumentService 创建云端文档
 */
class ExcelImportService(private val context: Context) {

    companion object {
        private const val TAG = "ExcelImportService"
        private const val JPEG_QUALITY = 90
        private const val PAGE_WIDTH = 2100  // A4 宽度 (像素，约 300dpi)
        private const val PAGE_HEIGHT = 2970 // A4 高度

        @Volatile
        private var instance: ExcelImportService? = null

        fun getInstance(context: Context): ExcelImportService {
            return instance ?: synchronized(this) {
                instance ?: ExcelImportService(context.applicationContext).also { instance = it }
            }
        }
    }

    private val documentService by lazy { DocumentService.getInstance(context) }
    private val officePreviewService by lazy { LocalOfficePreviewService(context) }
    private val officeToImageService by lazy { OfficeToImageService.getInstance(context) }
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 导入Excel文件并创建文档
     *
     * @param excelUri Excel文件的Uri
     * @param customTitle 自定义标题（可选）
     * @param folderId 目标文件夹ID（可选）
     * @param progressCallback 进度回调
     * @return 创建的文档
     */
    suspend fun importExcelAndCreateDocument(
        excelUri: Uri,
        customTitle: String? = null,
        folderId: String? = null,
        progressCallback: ((String) -> Unit)? = null
    ): Result<Document> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "开始导入Excel: $excelUri")
            progressCallback?.invoke("正在解析Excel文件...")

            // 1. 保存Excel文件到本地
            val excelFile = saveUriToFile(excelUri)
            if (excelFile == null) {
                return@withContext Result.failure(Exception("无法读取Excel文件"))
            }

            val fileName = getFileNameFromUri(excelUri)
            val documentTitle = customTitle ?: generateImportTitle(fileName)

            Log.d(TAG, "文档标题: $documentTitle")

            // 2. 使用优化的Office转图片服务（主方案）
            progressCallback?.invoke("正在转换文档...")
            var imagePaths = convertExcelViaOptimizedService(excelFile, documentTitle)

            // 3. 如果主方案失败，回退到直接截图方式
            if (imagePaths.isEmpty()) {
                Log.w(TAG, "优化方案失败，尝试备用截图方式")
                progressCallback?.invoke("正在使用备用方式转换...")
                imagePaths = convertExcelViaWebView(excelFile, documentTitle)
            }

            if (imagePaths.isEmpty()) {
                return@withContext Result.failure(Exception("文档转换失败，未能生成图片"))
            }

            Log.d(TAG, "生成了 ${imagePaths.size} 张图片")

            // 4. 创建文档
            progressCallback?.invoke("正在创建文档...")

            if (SessionManager.isLoggedIn(context)) {
                progressCallback?.invoke("正在同步到云端...")
                documentService.createCloudOnly(
                    imagePaths = imagePaths,
                    title = documentTitle,
                    folderId = folderId,
                    progressCallback = { current, total ->
                        progressCallback?.invoke("上传中 $current/$total")
                    }
                )
            } else {
                documentService.createLocal(imagePaths, documentTitle)
            }
        } catch (e: Exception) {
            Log.e(TAG, "导入Excel失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 使用优化的Office转图片服务转换Excel
     * 流程：Excel -> HTML -> WebView渲染 -> 图片
     */
    private suspend fun convertExcelViaOptimizedService(
        excelFile: File,
        documentTitle: String
    ): List<String> {
        return try {
            val result = officeToImageService.convertExcelToImages(excelFile, documentTitle)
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
     * 通过WebView截图方式转换Excel为图片（备用方案）
     * 流程：Excel -> HTML -> WebView截图 -> 图片
     */
    private suspend fun convertExcelViaWebView(excelFile: File, documentTitle: String): List<String> {
        return try {
            // Excel转HTML
            val htmlResult = officePreviewService.convertExcelToHtml(excelFile)
            if (htmlResult.isFailure) {
                Log.e(TAG, "Excel转HTML失败: ${htmlResult.exceptionOrNull()?.message}")
                return emptyList()
            }

            val html = htmlResult.getOrThrow()
            Log.d(TAG, "Excel转HTML成功")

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
            val tempDir = File(FileUtil.getTempDir(context), "excel_import_${System.currentTimeMillis()}")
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
            val tempDir = File(FileUtil.getTempDir(context), "excel_temp")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }

            val timestamp = System.currentTimeMillis()
            val localFile = File(tempDir, "excel_${timestamp}.xlsx")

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

        return "导入（XLSX）${timestamp}"
    }

    /**
     * 检查文件是否为Excel文档
     */
    fun isExcelDocument(uri: Uri): Boolean {
        val mimeType = context.contentResolver.getType(uri)
        return mimeType in listOf(
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        )
    }

    /**
     * 检查文件是否为Excel文档（根据文件名）
     */
    fun isExcelDocument(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in listOf("xls", "xlsx")
    }
}
