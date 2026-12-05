package com.example.lumiscan.data.service

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.example.lumiscan.core.util.FileUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Office文档转图片服务（优化版）
 *
 * 将Word/Excel文件转换为高质量图片。
 *
 * 流程：Office文件 → HTML → 离屏WebView渲染 → 截图 → 图片
 */
class OfficeToImageService(private val context: Context) {

    companion object {
        private const val TAG = "OfficeToImageService"
        private const val JPEG_QUALITY = 92

        // A4纸尺寸（像素，约200 DPI，平衡质量和性能）
        private const val PAGE_WIDTH = 1654   // 210mm * 200/25.4
        private const val PAGE_HEIGHT = 2339  // 297mm * 200/25.4
        private const val MIN_CONTENT_HEIGHT = 240
        private const val MAX_PAGE_COUNT = 80
        private const val MAX_CAPTURE_HEIGHT = PAGE_HEIGHT * MAX_PAGE_COUNT
        private const val PRIMARY_RENDER_DELAY_MS = 1000L
        private const val FALLBACK_RENDER_DELAY_MS = 1500L
        private const val NON_WHITE_RATIO_THRESHOLD = 0.0001
        private const val MIN_WHITE_RGB = 250
        private const val PDF_RENDER_SCALE = 2.0f

        @Volatile
        private var instance: OfficeToImageService? = null
        @Volatile
        private var hostActivityRef: WeakReference<Activity>? = null

        fun getInstance(context: Context): OfficeToImageService {
            extractActivity(context)?.let { activity ->
                hostActivityRef = WeakReference(activity)
            }
            return instance ?: synchronized(this) {
                instance ?: OfficeToImageService(context.applicationContext).also { instance = it }
            }
        }

        private fun extractActivity(context: Context): Activity? {
            var current: Context? = context
            while (current is ContextWrapper) {
                if (current is Activity) return current
                current = current.baseContext
            }
            return null
        }
    }

    private enum class RenderMode {
        PRIMARY,
        FALLBACK
    }

    private data class RenderMetrics(
        val renderMode: RenderMode,
        var jsWidth: Int? = null,
        var jsHeight: Int? = null,
        var measuredWidth: Int = 0,
        var measuredHeight: Int = 0,
        var resolvedWidth: Int = 0,
        var resolvedHeight: Int = 0,
        var pageCount: Int = 0,
        var nonWhiteRatio: Double = 0.0
    )

    private data class CaptureResult(
        val imagePaths: List<String>,
        val pageCount: Int,
        val maxNonWhiteRatio: Double
    )

    private data class RenderAttemptResult(
        val imagePaths: List<String>,
        val metrics: RenderMetrics
    )

    private val officePreviewService by lazy { LocalOfficePreviewService(context) }
    private val officeToPdfService by lazy { OfficeToPdfService.getInstance(context) }
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 将Word文件转换为图片列表
     */
    suspend fun convertWordToImages(
        wordFile: File,
        outputName: String = "word"
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "开始转换Word到图片: ${wordFile.name}")

            // 1. Word转HTML
            val htmlResult = officePreviewService.convertWordToHtml(wordFile)
            if (htmlResult.isFailure) {
                return@withContext Result.failure(
                    htmlResult.exceptionOrNull() ?: Exception("Word转HTML失败")
                )
            }

            val html = htmlResult.getOrThrow()
            Log.d(TAG, "Word转HTML成功")

            // 2. HTML渲染为图片
            var images = renderHtmlToImagesWithFallback(html, outputName, isExcel = false)
            if (images.isEmpty()) {
                Log.w(TAG, "Word HTML截图为空，尝试PDF链路兜底")
                images = convertOfficePdfToImages(
                    convertPdf = { officeToPdfService.convertWordToPdf(wordFile, "${outputName}_fallback_pdf") },
                    outputName = outputName
                )
            }

            if (images.isNotEmpty()) {
                Log.d(TAG, "Word转图片成功，共 ${images.size} 页")
                Result.success(images)
            } else {
                Result.failure(Exception("图片生成失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Word转图片失败", e)
            Result.failure(e)
        }
    }

    /**
     * 将Excel文件转换为图片列表
     */
    suspend fun convertExcelToImages(
        excelFile: File,
        outputName: String = "excel"
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "开始转换Excel到图片: ${excelFile.name}")

            // 1. Excel转HTML
            val htmlResult = officePreviewService.convertExcelToHtml(excelFile)
            if (htmlResult.isFailure) {
                return@withContext Result.failure(
                    htmlResult.exceptionOrNull() ?: Exception("Excel转HTML失败")
                )
            }

            val html = htmlResult.getOrThrow()
            Log.d(TAG, "Excel转HTML成功")

            // 2. HTML渲染为图片
            var images = renderHtmlToImagesWithFallback(html, outputName, isExcel = true)
            if (images.isEmpty()) {
                Log.w(TAG, "Excel HTML截图为空，尝试PDF链路兜底")
                images = convertOfficePdfToImages(
                    convertPdf = { officeToPdfService.convertExcelToPdf(excelFile, "${outputName}_fallback_pdf") },
                    outputName = outputName
                )
            }

            if (images.isNotEmpty()) {
                Log.d(TAG, "Excel转图片成功，共 ${images.size} 页")
                Result.success(images)
            } else {
                Result.failure(Exception("图片生成失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Excel转图片失败", e)
            Result.failure(e)
        }
    }

    /**
     * 主渲染失败或白图时，自动执行一次fallback渲染
     */
    private suspend fun renderHtmlToImagesWithFallback(
        html: String,
        outputName: String,
        isExcel: Boolean
    ): List<String> {
        val primaryResult = renderHtmlToImages(html, outputName, isExcel, RenderMode.PRIMARY)
        if (primaryResult.imagePaths.isNotEmpty()) {
            Log.d(TAG, "render fallbackUsed=false, renderMode=${primaryResult.metrics.renderMode}")
            return primaryResult.imagePaths
        }

        Log.w(
            TAG,
            "primary render empty, fallbackUsed=true, jsHeight=${primaryResult.metrics.jsHeight}, measuredHeight=${primaryResult.metrics.measuredHeight}"
        )
        val fallbackResult = renderHtmlToImages(html, outputName, isExcel, RenderMode.FALLBACK)
        Log.d(
            TAG,
            "fallback render completed, fallbackUsed=true, pageCount=${fallbackResult.metrics.pageCount}, nonWhiteRatio=${"%.6f".format(fallbackResult.metrics.nonWhiteRatio)}"
        )
        return fallbackResult.imagePaths
    }

    /**
     * 使用WebView渲染HTML并截图为图片
     */
    private suspend fun renderHtmlToImages(
        html: String,
        outputName: String,
        isExcel: Boolean,
        renderMode: RenderMode
    ): RenderAttemptResult = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            var containerView: FrameLayout? = null
            var webView: WebView? = null
            var attachedToHost = false
            var finished = false
            val metrics = RenderMetrics(renderMode = renderMode)

            fun complete(result: RenderAttemptResult) {
                if (finished) return
                finished = true
                cleanupRenderViews(containerView, webView, attachedToHost)
                if (continuation.isActive) {
                    continuation.resume(result)
                }
            }

            try {
                val renderContext = resolveRenderContext()

                // 创建容器视图
                containerView = FrameLayout(renderContext)
                attachedToHost = attachContainerToHostWindow(containerView)
                Log.d(TAG, "renderMode=$renderMode, attachToHostWindow=$attachedToHost")

                // 启用完整文档绘制，确保WebView渲染所有内容而非仅可视区域
                WebView.enableSlowWholeDocumentDraw()

                // 创建WebView
                webView = WebView(renderContext).apply {
                    settings.apply {
                        javaScriptEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        builtInZoomControls = false
                        displayZoomControls = false
                        // 允许文件访问
                        allowFileAccess = true
                        // 禁用缩放
                        setSupportZoom(false)
                    }
                    setBackgroundColor(Color.WHITE)
                    // 使用LAYER_TYPE_NONE避免软件图层内存超限
                    // LAYER_TYPE_SOFTWARE在大文档时需要的内存(15MB+)超过设备限制(~10MB)，
                    // 导致后续页面无法渲染为空白
                    setLayerType(View.LAYER_TYPE_NONE, null)
                }

                // 将WebView添加到容器
                containerView.addView(webView, ViewGroup.LayoutParams(
                    PAGE_WIDTH,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ))

                // 准备适合截图的HTML
                val renderHtml = prepareRenderHtml(html, isExcel, renderMode)

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (finished) return

                        // 延迟确保渲染完成，包括JavaScript执行
                        mainHandler.postDelayed({
                            if (finished) return@postDelayed
                            try {
                                val wv = view ?: return@postDelayed

                                wv.measure(
                                    View.MeasureSpec.makeMeasureSpec(PAGE_WIDTH, View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                                )
                                val measuredWidth = wv.measuredWidth.coerceAtLeast(PAGE_WIDTH)
                                val measuredHeight = wv.measuredHeight.coerceAtLeast(MIN_CONTENT_HEIGHT)
                                metrics.measuredWidth = measuredWidth
                                metrics.measuredHeight = measuredHeight

                                requestJsContentSize(wv) { jsWidth, jsHeight ->
                                    if (finished) return@requestJsContentSize
                                    try {
                                        metrics.jsWidth = jsWidth
                                        metrics.jsHeight = jsHeight

                                        val contentWidth = resolveContentWidth(measuredWidth, jsWidth)
                                        val contentHeight = resolveContentHeight(wv, measuredHeight, jsHeight)
                                        metrics.resolvedWidth = contentWidth
                                        metrics.resolvedHeight = contentHeight

                                        Log.d(
                                            TAG,
                                            "renderMode=$renderMode, jsWidth=$jsWidth, jsHeight=$jsHeight, measuredWidth=$measuredWidth, measuredHeight=$measuredHeight, resolvedWidth=$contentWidth, resolvedHeight=$contentHeight"
                                        )

                                        wv.layout(0, 0, contentWidth, contentHeight)
                                        val capture = captureWebViewToImages(
                                            webView = wv,
                                            contentWidth = contentWidth,
                                            contentHeight = contentHeight,
                                            outputName = outputName,
                                            renderMode = renderMode
                                        )
                                        metrics.pageCount = capture.pageCount
                                        metrics.nonWhiteRatio = capture.maxNonWhiteRatio
                                        logRenderMetrics(metrics)

                                        complete(RenderAttemptResult(capture.imagePaths, metrics))
                                    } catch (e: Exception) {
                                        Log.e(TAG, "截图失败", e)
                                        logRenderMetrics(metrics)
                                        complete(RenderAttemptResult(emptyList(), metrics))
                                    }
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "截图失败", e)
                                logRenderMetrics(metrics)
                                complete(RenderAttemptResult(emptyList(), metrics))
                            }
                        }, if (renderMode == RenderMode.PRIMARY) PRIMARY_RENDER_DELAY_MS else FALLBACK_RENDER_DELAY_MS)
                    }
                }

                // 加载HTML
                webView.loadDataWithBaseURL(
                    "file:///android_asset/",
                    renderHtml,
                    "text/html",
                    "UTF-8",
                    null
                )

                continuation.invokeOnCancellation {
                    mainHandler.post {
                        cleanupRenderViews(containerView, webView, attachedToHost)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "渲染失败", e)
                logRenderMetrics(metrics)
                cleanupRenderViews(containerView, webView, attachedToHost)
                if (continuation.isActive) {
                    continuation.resume(RenderAttemptResult(emptyList(), metrics))
                }
            }
        }
    }

    /**
     * 准备适合截图的HTML
     */
    private fun prepareRenderHtml(html: String, isExcel: Boolean, renderMode: RenderMode): String {
        val sanitizedHtml = sanitizeHtmlForRender(html, renderMode)
        val captureStyles = if (isExcel) {
            val fallbackExtra = if (renderMode == RenderMode.FALLBACK) {
                """
                .sheet-content {
                    position: static !important;
                    transform: none !important;
                    box-shadow: none !important;
                }
                """
            } else {
                ""
            }
            """
            <style>
                html, body {
                    margin: 0 !important;
                    padding: 10px !important;
                    background: white !important;
                    overflow: visible !important;
                    height: auto !important;
                    width: ${PAGE_WIDTH}px !important;
                    color: #111 !important;
                }
                body * {
                    color: #111 !important;
                    -webkit-text-fill-color: #111 !important;
                    opacity: 1 !important;
                    visibility: visible !important;
                }
                .sheet-tabs {
                    display: none !important;
                }
                .sheet-content {
                    display: block !important;
                }
                .table-container {
                    overflow: visible !important;
                    max-height: none !important;
                }
                .excel-table {
                    font-size: 14px !important;
                }
                .excel-table th,
                .excel-table td {
                    padding: 6px 8px !important;
                    min-width: 80px !important;
                }
                $fallbackExtra
            </style>
            """
        } else {
            val fallbackExtra = if (renderMode == RenderMode.FALLBACK) {
                """
                * {
                    transform: none !important;
                    animation: none !important;
                    transition: none !important;
                    filter: none !important;
                    text-shadow: none !important;
                }
                .floating-images-container,
                .page-number {
                    display: none !important;
                }
                .document-container,
                .page,
                .page-content {
                    position: static !important;
                }
                """
            } else {
                ""
            }
            """
            <style>
                html, body {
                    margin: 0 !important;
                    padding: 0 !important;
                    background: white !important;
                    overflow: visible !important;
                    height: auto !important;
                    width: ${PAGE_WIDTH}px !important;
                    color: #111 !important;
                }
                body * {
                    color: #111 !important;
                    -webkit-text-fill-color: #111 !important;
                    opacity: 1 !important;
                    visibility: visible !important;
                }
                .document-container {
                    display: block !important;
                    flex-direction: column !important;
                    overflow: visible !important;
                    height: auto !important;
                    padding: 0 !important;
                    width: 100% !important;
                }
                .page {
                    width: 100% !important;
                    height: auto !important;
                    min-height: auto !important;
                    aspect-ratio: unset !important;
                    margin: 0 0 20px 0 !important;
                    padding: 40px !important;
                    box-shadow: none !important;
                    box-sizing: border-box !important;
                    page-break-inside: avoid;
                }
                .page-content {
                    overflow: visible !important;
                }
                .page-number {
                    display: none !important;
                }
                .paragraph {
                    font-size: 14pt !important;
                    line-height: 1.8 !important;
                    margin-bottom: 12px !important;
                }
                .heading1 { font-size: 20pt !important; }
                .heading2 { font-size: 18pt !important; }
                .heading3 { font-size: 16pt !important; }
                .word-table {
                    font-size: 12pt !important;
                }
                .word-image {
                    max-width: 100% !important;
                }
                $fallbackExtra
            </style>
            """
        }

        // 在</head>前插入样式
        return if (sanitizedHtml.contains("</head>", ignoreCase = true)) {
            sanitizedHtml.replace("</head>", "$captureStyles</head>", ignoreCase = true)
        } else {
            captureStyles + sanitizedHtml
        }
    }

    private fun sanitizeHtmlForRender(html: String, renderMode: RenderMode): String {
        val allScriptRegex = Regex("(?is)<script[^>]*>.*?</script>")
        return when (renderMode) {
            RenderMode.PRIMARY -> {
                val paginationScriptRegex = Regex(
                    "(?is)<script[^>]*>.*?(paginateContent|waitForAssetsAndPaginate|replacePage|showSheet|onPageChanged|IntersectionObserver|goToPage|scrollIntoView).*?</script>"
                )
                html.replace(paginationScriptRegex, "")
            }
            RenderMode.FALLBACK -> html.replace(allScriptRegex, "")
        }
    }

    private fun requestJsContentSize(webView: WebView, callback: (Int?, Int?) -> Unit) {
        val script = """
            (function() {
                var de = document.documentElement || {};
                var b = document.body || {};
                var width = Math.max(
                    de.scrollWidth || 0, de.offsetWidth || 0, de.clientWidth || 0,
                    b.scrollWidth || 0, b.offsetWidth || 0, b.clientWidth || 0
                );
                var height = Math.max(
                    de.scrollHeight || 0, de.offsetHeight || 0, de.clientHeight || 0,
                    b.scrollHeight || 0, b.offsetHeight || 0, b.clientHeight || 0
                );
                return width + ":" + height;
            })();
        """.trimIndent()

        try {
            webView.evaluateJavascript(script) { raw ->
                val result = raw
                    ?.trim()
                    ?.trim('"')
                    ?.split(":")
                    ?.takeIf { it.size == 2 }
                val jsWidth = result?.getOrNull(0)?.toIntOrNull()
                val jsHeight = result?.getOrNull(1)?.toIntOrNull()
                callback(jsWidth, jsHeight)
            }
        } catch (e: Exception) {
            Log.w(TAG, "JS尺寸读取失败: ${e.message}")
            callback(null, null)
        }
    }

    private fun resolveContentWidth(measuredWidth: Int, jsWidth: Int?): Int {
        val raw = maxOf(PAGE_WIDTH, measuredWidth, jsWidth ?: 0)
        return raw.coerceIn(PAGE_WIDTH, PAGE_WIDTH * 2)
    }

    private fun resolveContentHeight(webView: WebView, measuredHeight: Int, jsHeight: Int?): Int {
        val webContentHeight = webView.contentHeight
        val raw = maxOf(MIN_CONTENT_HEIGHT, measuredHeight, jsHeight ?: 0, webContentHeight)
        return raw.coerceIn(MIN_CONTENT_HEIGHT, MAX_CAPTURE_HEIGHT)
    }

    private fun resolveRenderContext(): Context {
        val activity = hostActivityRef?.get()
        if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
            return activity
        }
        return context
    }

    private fun cleanupRenderViews(containerView: FrameLayout?, webView: WebView?, attachedToHost: Boolean) {
        runCatching { containerView?.removeAllViews() }
        if (attachedToHost) {
            runCatching {
                (containerView?.parent as? ViewGroup)?.removeView(containerView)
            }
        }
        runCatching {
            webView?.stopLoading()
            webView?.destroy()
        }
    }

    private fun attachContainerToHostWindow(containerView: FrameLayout?): Boolean {
        val container = containerView ?: return false
        val hostActivity = hostActivityRef?.get() ?: return false
        if (hostActivity.isFinishing || hostActivity.isDestroyed) return false
        val decor = hostActivity.window?.decorView as? ViewGroup ?: return false
        if (container.parent != null) return true

        return runCatching {
            val params = FrameLayout.LayoutParams(PAGE_WIDTH, PAGE_HEIGHT.coerceAtLeast(1))
            container.alpha = 0.01f
            container.translationX = 0f
            container.translationY = 0f
            decor.addView(container, params)
            true
        }.getOrElse { error ->
            Log.w(TAG, "attach host window failed: ${error.message}")
            false
        }
    }

    private fun logRenderMetrics(metrics: RenderMetrics) {
        Log.d(
            TAG,
            "renderMode=${metrics.renderMode}, jsHeight=${metrics.jsHeight}, measuredHeight=${metrics.measuredHeight}, pageCount=${metrics.pageCount}, nonWhiteRatio=${"%.6f".format(metrics.nonWhiteRatio)}"
        )
    }

    /**
     * 将WebView内容截图并分页保存
     *
     * 通过canvas平移截取WebView不同区域，每页前先scrollTo提示WebView
     * 渲染对应区域的tile，避免大文档后半部分空白。
     */
    private fun captureWebViewToImages(
        webView: WebView,
        contentWidth: Int,
        contentHeight: Int,
        outputName: String,
        renderMode: RenderMode
    ): CaptureResult {
        val imagePaths = mutableListOf<String>()
        var maxNonWhiteRatio = 0.0

        try {
            // 创建临时目录
            val tempDir = File(FileUtil.getTempDir(context), "office_capture_${System.currentTimeMillis()}")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }

            // 计算页数
            val pageCount = ((contentHeight + PAGE_HEIGHT - 1) / PAGE_HEIGHT)
                .coerceAtLeast(1)
                .coerceAtMost(MAX_PAGE_COUNT)
            Log.d(TAG, "renderMode=$renderMode, 内容高度: $contentHeight, 需要 $pageCount 页")

            // 记录连续空白页数，用于提前截断尾部空白
            var consecutiveBlankPages = 0

            for (pageIndex in 0 until pageCount) {
                val startY = pageIndex * PAGE_HEIGHT
                val thisPageHeight = minOf(PAGE_HEIGHT, contentHeight - startY)

                if (thisPageHeight <= 0) break

                // 创建Bitmap
                val bitmap = Bitmap.createBitmap(contentWidth, thisPageHeight, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)

                // 提示WebView渲染对应区域的tile
                webView.scrollTo(0, startY)

                // 平移画布以截取对应区域
                canvas.translate(0f, -startY.toFloat())

                // 绘制WebView内容
                webView.draw(canvas)

                val nonWhiteRatio = estimateNonWhiteRatio(bitmap)
                maxNonWhiteRatio = maxOf(maxNonWhiteRatio, nonWhiteRatio)

                // 检测连续空白页（排除最后一页可能的少量内容）
                if (nonWhiteRatio < NON_WHITE_RATIO_THRESHOLD && pageIndex < pageCount - 1) {
                    consecutiveBlankPages++
                } else {
                    consecutiveBlankPages = 0
                }

                // 保存为JPEG
                val imageFile = File(tempDir, "${outputName}_page_${pageIndex + 1}.jpg")
                FileOutputStream(imageFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
                }

                imagePaths.add(imageFile.absolutePath)
                Log.d(
                    TAG,
                    "renderMode=$renderMode, 页面 ${pageIndex + 1} 保存完成: ${imageFile.absolutePath}, 大小: ${imageFile.length()}, nonWhiteRatio=${"%.6f".format(nonWhiteRatio)}"
                )

                bitmap.recycle()

                // 连续3页空白则截断，避免生成大量无意义空白页
                if (consecutiveBlankPages >= 3) {
                    Log.w(TAG, "renderMode=$renderMode, 检测到连续${consecutiveBlankPages}页空白，截断后续页面")
                    break
                }
            }

            // 清理尾部连续空白页
            if (consecutiveBlankPages > 0 && imagePaths.size > consecutiveBlankPages) {
                val removeCount = consecutiveBlankPages
                Log.d(TAG, "renderMode=$renderMode, 清理尾部${removeCount}页空白图片")
                repeat(removeCount) {
                    val path = imagePaths.removeAt(imagePaths.lastIndex)
                    runCatching { File(path).delete() }
                }
            }

            if (imagePaths.isNotEmpty() && maxNonWhiteRatio < NON_WHITE_RATIO_THRESHOLD) {
                Log.w(
                    TAG,
                    "renderMode=$renderMode 判定空白图，maxNonWhiteRatio=${"%.6f".format(maxNonWhiteRatio)}，清理本次图片并触发兜底"
                )
                imagePaths.forEach { path -> runCatching { File(path).delete() } }
                return CaptureResult(emptyList(), pageCount, maxNonWhiteRatio)
            }
        } catch (e: Exception) {
            Log.e(TAG, "截图保存失败", e)
            // 清理已生成的文件
            imagePaths.forEach { path ->
                try { File(path).delete() } catch (ignored: Exception) {}
            }
            return CaptureResult(emptyList(), 0, 0.0)
        }

        return CaptureResult(imagePaths, imagePaths.size, maxNonWhiteRatio)
    }

    private suspend fun convertOfficePdfToImages(
        convertPdf: suspend () -> Result<File>,
        outputName: String
    ): List<String> = withContext(Dispatchers.IO) {
        val pdfResult = try {
            convertPdf()
        } catch (e: Exception) {
            Log.e(TAG, "PDF兜底转换失败", e)
            return@withContext emptyList()
        }

        val pdfFile = pdfResult.getOrNull()
        if (pdfFile == null || !pdfFile.exists() || pdfFile.length() <= 0L) {
            Log.w(TAG, "PDF兜底输出为空")
            return@withContext emptyList()
        }

        try {
            val images = renderPdfToImages(pdfFile, "${outputName}_pdf")
            if (images.isNotEmpty()) {
                Log.d(TAG, "PDF兜底转图片成功，共 ${images.size} 页")
            }
            images
        } finally {
            runCatching { pdfFile.delete() }
        }
    }

    private fun renderPdfToImages(pdfFile: File, outputName: String): List<String> {
        val imagePaths = mutableListOf<String>()
        var descriptor: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var maxNonWhiteRatio = 0.0

        try {
            descriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(descriptor)

            val pageCount = minOf(renderer.pageCount, MAX_PAGE_COUNT)
            val tempDir = File(FileUtil.getTempDir(context), "office_pdf_capture_${System.currentTimeMillis()}").apply {
                if (!exists()) mkdirs()
            }

            for (index in 0 until pageCount) {
                val page = renderer.openPage(index)
                try {
                    val width = (page.width * PDF_RENDER_SCALE).toInt().coerceAtLeast(1)
                    val height = (page.height * PDF_RENDER_SCALE).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val nonWhiteRatio = estimateNonWhiteRatio(bitmap)
                    maxNonWhiteRatio = maxOf(maxNonWhiteRatio, nonWhiteRatio)

                    val imageFile = File(tempDir, "${outputName}_page_${index + 1}.jpg")
                    FileOutputStream(imageFile).use { output ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
                    }
                    bitmap.recycle()
                    imagePaths.add(imageFile.absolutePath)
                } finally {
                    page.close()
                }
            }

            Log.d(
                TAG,
                "pdf fallback render completed, pageCount=${imagePaths.size}, nonWhiteRatio=${"%.6f".format(maxNonWhiteRatio)}"
            )
        } catch (e: Exception) {
            Log.e(TAG, "PDF转图片失败", e)
            imagePaths.forEach { path -> runCatching { File(path).delete() } }
            return emptyList()
        } finally {
            runCatching { renderer?.close() }
            runCatching { descriptor?.close() }
        }

        return imagePaths
    }

    private fun estimateNonWhiteRatio(bitmap: Bitmap): Double {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return 0.0

        val stepX = (width / 96).coerceAtLeast(6)
        val stepY = (height / 96).coerceAtLeast(6)
        var total = 0
        var nonWhite = 0

        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                total++
                val pixel = bitmap.getPixel(x, y)
                val alpha = Color.alpha(pixel)
                val red = Color.red(pixel)
                val green = Color.green(pixel)
                val blue = Color.blue(pixel)
                val nearWhite = alpha > 0 &&
                    red >= MIN_WHITE_RGB &&
                    green >= MIN_WHITE_RGB &&
                    blue >= MIN_WHITE_RGB
                if (!nearWhite) {
                    nonWhite++
                }
                x += stepX
            }
            y += stepY
        }

        if (total <= 0) return 0.0
        return nonWhite.toDouble() / total.toDouble()
    }
}
