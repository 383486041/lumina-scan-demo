package com.example.lumiscan.data.service

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.util.Log
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

/**
 * Office文档转PDF服务
 *
 * 将Word/Excel文件转换为PDF，以便后续使用PdfRenderer转为图片。
 * 这种方式比直接使用WebView截图更稳定，因为：
 * 1. 使用系统的PDF生成能力
 * 2. 分页更准确
 * 3. 输出质量更高
 *
 * 流程：Office文件 → HTML → WebView渲染 → PDF → PdfRenderer → 图片
 */
class OfficeToPdfService(private val context: Context) {

    companion object {
        private const val TAG = "OfficeToPdfService"

        // A4纸尺寸（以1/72英寸为单位，PostScript点）
        private const val A4_WIDTH_POINTS = 595   // 210mm
        private const val A4_HEIGHT_POINTS = 842  // 297mm

        // 渲染时的缩放因子，用于提高清晰度
        private const val RENDER_SCALE = 3

        @Volatile
        private var instance: OfficeToPdfService? = null

        fun getInstance(context: Context): OfficeToPdfService {
            return instance ?: synchronized(this) {
                instance ?: OfficeToPdfService(context.applicationContext).also { instance = it }
            }
        }
    }

    private val officePreviewService by lazy { LocalOfficePreviewService(context) }
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 将Word文件转换为PDF
     *
     * @param wordFile Word文件
     * @param outputName 输出PDF文件名（不含扩展名）
     * @return PDF文件
     */
    suspend fun convertWordToPdf(
        wordFile: File,
        outputName: String = "word_converted"
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "开始转换Word到PDF: ${wordFile.name}")

            // 1. 将Word转换为HTML
            val htmlResult = officePreviewService.convertWordToHtml(wordFile)
            if (htmlResult.isFailure) {
                return@withContext Result.failure(
                    htmlResult.exceptionOrNull() ?: Exception("Word转HTML失败")
                )
            }

            val html = htmlResult.getOrThrow()
            Log.d(TAG, "Word转HTML成功，HTML长度: ${html.length}")

            // 2. 将HTML渲染为PDF
            val pdfFile = renderHtmlToPdf(html, outputName)

            if (pdfFile != null && pdfFile.exists() && pdfFile.length() > 0) {
                Log.d(TAG, "Word转PDF成功: ${pdfFile.absolutePath}, 大小: ${pdfFile.length()}")
                Result.success(pdfFile)
            } else {
                Result.failure(Exception("PDF生成失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Word转PDF失败", e)
            Result.failure(e)
        }
    }

    /**
     * 将Excel文件转换为PDF
     *
     * @param excelFile Excel文件
     * @param outputName 输出PDF文件名（不含扩展名）
     * @return PDF文件
     */
    suspend fun convertExcelToPdf(
        excelFile: File,
        outputName: String = "excel_converted"
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "开始转换Excel到PDF: ${excelFile.name}")

            // 1. 将Excel转换为HTML
            val htmlResult = officePreviewService.convertExcelToHtml(excelFile)
            if (htmlResult.isFailure) {
                return@withContext Result.failure(
                    htmlResult.exceptionOrNull() ?: Exception("Excel转HTML失败")
                )
            }

            val html = htmlResult.getOrThrow()
            Log.d(TAG, "Excel转HTML成功，HTML长度: ${html.length}")

            // 2. 将HTML渲染为PDF
            val pdfFile = renderHtmlToPdf(html, outputName)

            if (pdfFile != null && pdfFile.exists() && pdfFile.length() > 0) {
                Log.d(TAG, "Excel转PDF成功: ${pdfFile.absolutePath}, 大小: ${pdfFile.length()}")
                Result.success(pdfFile)
            } else {
                Result.failure(Exception("PDF生成失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Excel转PDF失败", e)
            Result.failure(e)
        }
    }

    /**
     * 使用WebView将HTML渲染为PDF
     * 利用Android的PrintedPdfDocument API生成高质量PDF
     */
    private suspend fun renderHtmlToPdf(html: String, outputName: String): File? {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                try {
                    // 修改HTML以适应PDF打印
                    val printableHtml = preparePrintableHtml(html)

                    // 创建WebView用于渲染
                    val webView = WebView(context).apply {
                        settings.apply {
                            javaScriptEnabled = true
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            builtInZoomControls = false
                            displayZoomControls = false
                        }
                        setBackgroundColor(android.graphics.Color.WHITE)

                        // 设置WebView尺寸为A4比例
                        val widthPixels = A4_WIDTH_POINTS * RENDER_SCALE
                        val heightPixels = A4_HEIGHT_POINTS * RENDER_SCALE

                        measure(
                            View.MeasureSpec.makeMeasureSpec(widthPixels, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                        )
                    }

                    webView.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)

                            // 延迟确保渲染完成
                            mainHandler.postDelayed({
                                try {
                                    val pdfFile = generatePdfFromWebView(webView, outputName)
                                    webView.destroy()

                                    if (continuation.isActive) {
                                        continuation.resume(pdfFile)
                                    }
                                } catch (e: Exception) {
                                    Log.e(TAG, "生成PDF失败", e)
                                    webView.destroy()
                                    if (continuation.isActive) {
                                        continuation.resume(null)
                                    }
                                }
                            }, 800) // 给足够时间完成渲染
                        }
                    }

                    // 加载HTML
                    webView.loadDataWithBaseURL(null, printableHtml, "text/html", "UTF-8", null)

                    continuation.invokeOnCancellation {
                        webView.destroy()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "渲染HTML到PDF失败", e)
                    if (continuation.isActive) {
                        continuation.resume(null)
                    }
                }
            }
        }
    }

    /**
     * 准备适合打印的HTML
     * 移除不必要的滚动样式，添加打印友好的样式
     */
    private fun preparePrintableHtml(html: String): String {
        // 添加打印友好的CSS
        val printStyles = """
            <style>
                @media print {
                    body { margin: 0; padding: 0; }
                    .document-container {
                        display: block !important;
                        overflow: visible !important;
                        height: auto !important;
                    }
                    .page {
                        box-shadow: none !important;
                        margin: 0 !important;
                        page-break-after: always;
                        height: auto !important;
                    }
                    .page:last-child {
                        page-break-after: avoid;
                    }
                }

                /* 强制使用垂直布局 */
                .document-container {
                    display: block !important;
                    flex-direction: column !important;
                    overflow: visible !important;
                    height: auto !important;
                    padding: 0 !important;
                }

                .page {
                    height: auto !important;
                    min-height: auto !important;
                    aspect-ratio: auto !important;
                    margin-bottom: 20px !important;
                    box-shadow: none !important;
                }

                .page-content {
                    overflow: visible !important;
                }

                /* 移除滚动相关样式 */
                html, body {
                    overflow: visible !important;
                    height: auto !important;
                }
            </style>
        """

        // 在</head>前插入打印样式
        return if (html.contains("</head>")) {
            html.replace("</head>", "$printStyles</head>")
        } else {
            printStyles + html
        }
    }

    /**
     * 从WebView生成PDF文件
     * 使用Android的PdfDocument API
     */
    private fun generatePdfFromWebView(webView: WebView, outputName: String): File? {
        try {
            // 重新测量WebView以获取完整内容高度
            val pageWidthPixels = A4_WIDTH_POINTS * RENDER_SCALE

            webView.measure(
                View.MeasureSpec.makeMeasureSpec(pageWidthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )

            val contentWidth = pageWidthPixels
            val contentHeight = webView.measuredHeight.coerceAtLeast(100)

            webView.layout(0, 0, contentWidth, contentHeight)

            Log.d(TAG, "WebView内容尺寸: ${contentWidth}x${contentHeight}")

            // 创建PDF文档
            val pdfDocument = PdfDocument()

            // 计算需要多少页（按A4比例）
            val pageHeightPixels = A4_HEIGHT_POINTS * RENDER_SCALE
            val pageCount = ((contentHeight + pageHeightPixels - 1) / pageHeightPixels).coerceAtLeast(1)

            Log.d(TAG, "需要 $pageCount 页PDF")

            for (pageIndex in 0 until pageCount) {
                val startY = pageIndex * pageHeightPixels
                val thisPageHeight = minOf(pageHeightPixels, contentHeight - startY)

                if (thisPageHeight <= 0) break

                // 创建A4尺寸的页面（使用PostScript点）
                val pageInfo = PdfDocument.PageInfo.Builder(
                    A4_WIDTH_POINTS,
                    A4_HEIGHT_POINTS,
                    pageIndex + 1
                ).create()

                val page = pdfDocument.startPage(pageInfo)
                val canvas = page.canvas

                // 白色背景
                canvas.drawColor(android.graphics.Color.WHITE)

                // 缩放以适应A4页面
                val scale = 1f / RENDER_SCALE
                canvas.scale(scale, scale)

                // 平移到正确的位置以截取对应区域
                canvas.translate(0f, -startY.toFloat())

                // 绘制WebView内容
                webView.draw(canvas)

                pdfDocument.finishPage(page)
            }

            // 保存PDF文件
            val pdfDir = File(context.cacheDir, "office_pdf")
            if (!pdfDir.exists()) {
                pdfDir.mkdirs()
            }

            val pdfFile = File(pdfDir, "${outputName}_${System.currentTimeMillis()}.pdf")
            FileOutputStream(pdfFile).use { outputStream ->
                pdfDocument.writeTo(outputStream)
            }
            pdfDocument.close()

            Log.d(TAG, "PDF生成成功: ${pdfFile.absolutePath}, 大小: ${pdfFile.length()}")

            return pdfFile
        } catch (e: Exception) {
            Log.e(TAG, "生成PDF失败", e)
            return null
        }
    }

    /**
     * 清理缓存的PDF文件
     */
    fun clearCache() {
        try {
            val pdfDir = File(context.cacheDir, "office_pdf")
            if (pdfDir.exists()) {
                pdfDir.listFiles()?.forEach { it.delete() }
            }
            Log.d(TAG, "PDF缓存已清理")
        } catch (e: Exception) {
            Log.e(TAG, "清理PDF缓存失败", e)
        }
    }
}
