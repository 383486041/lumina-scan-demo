package com.example.lumiscan.ui.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.MotionEvent
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.bumptech.glide.Glide
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.core.text.TextRemovalProcessor
import com.example.lumiscan.databinding.ActivityPdfEditBinding
import com.example.lumiscan.domain.model.TextRegion
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.example.lumiscan.ui.dialog.VipUpgradeDialog
import com.example.lumiscan.ui.widget.PdfEditCanvasView
import com.example.lumiscan.ui.widget.SignaturePadView
import com.example.lumiscan.ui.widget.TextDetectionOverlayView
import com.example.lumiscan.ui.viewmodel.PdfEditStampTab
import com.example.lumiscan.ui.viewmodel.PdfEditViewModel
import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONObject

/**
 * PDF 编辑页面
 * 支持签名、文字标注、印章等 PDF 编辑能力
 */
class PdfEditActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "PdfEditActivity"
        const val EXTRA_PDF_PATH = "pdf_path"
        const val EXTRA_DOCUMENT_ID = "document_id"
        const val EXTRA_DIRECT_EXPORT = "direct_export"
        const val EXTRA_LOCAL_DOCUMENT_ID = "local_document_id"
        const val EXTRA_SOURCE_URI = "source_uri"
        const val EXTRA_SOURCE_NAME = "source_name"
        const val EXTRA_PDF_EDIT_ENTRY = "pdf_edit_entry"
        const val EXTRA_PDF_CONTENT_EDIT_ENTRY = "pdf_content_edit_entry"
        const val EXTRA_PDF_WATERMARK_REMOVE_ENTRY = "pdf_watermark_remove_entry"
        const val EXTRA_PDF_HANDWRITING_REMOVE_ENTRY = "pdf_handwriting_remove_entry"
        private const val PAGE_SETTLE_DEBOUNCE_MS = 220L
        private const val OCR_AFTER_SETTLE_DELAY_MS = 180L
        private const val CONTENT_RECT_RETRY_MAX = 3
        private const val CONTENT_RECT_RETRY_DELAY_MS = 16L
        private const val FLATTEN_CACHE_MAX_PAGES = 3
        private const val FLATTEN_CACHE_MAX_BYTES_CAP = 96L * 1024L * 1024L
        private const val FLATTEN_CACHE_MEMORY_RATIO = 0.12
        private const val FLATTEN_DOWNSAMPLE_FACTOR = 0.85f
        private const val FLATTEN_MIN_LONG_SIDE = 1200
        private const val FLATTEN_SINGLE_PAGE_MIN_BYTES = 8L * 1024L * 1024L
        const val RESULT_EDITED_PDF_PATH = "edited_pdf_path"
        const val RESULT_PREVIEW_IMAGES = "preview_images"

        fun start(
            context: Context,
            pdfPath: String,
            documentId: String? = null,
            isPdfEditEntry: Boolean = false,
            isPdfContentEditEntry: Boolean = false,
            sourceName: String? = null
        ) {
            val intent = Intent(context, PdfEditActivity::class.java).apply {
                putExtra(EXTRA_PDF_PATH, pdfPath)
                putExtra(EXTRA_DOCUMENT_ID, documentId)
                putExtra(EXTRA_PDF_EDIT_ENTRY, isPdfEditEntry)
                putExtra(EXTRA_PDF_CONTENT_EDIT_ENTRY, isPdfContentEditEntry)
                sourceName?.let { putExtra(EXTRA_SOURCE_NAME, it) }
            }
            if (context is Activity) {
                context.startActivityForResult(intent, REQUEST_CODE_PDF_EDIT)
            } else {
                context.startActivity(intent)
            }
        }

        const val REQUEST_CODE_PDF_EDIT = 1100
    }

    private lateinit var binding: ActivityPdfEditBinding
    private val viewModel: PdfEditViewModel by viewModels()

    private var pdfPath: String? = null
    private var documentId: String? = null
    private var directExport: Boolean = false
    private var localDocumentId: String? = null
    private var sourceUri: Uri? = null
    private var sourceName: String? = null
    private var isPdfEditEntry: Boolean = false
    private var isPdfContentEditEntry: Boolean = false
    private var isPdfWatermarkRemoveEntry: Boolean = false
    private var isPdfHandwritingRemoveEntry: Boolean = false
    private var hasStartedWatermarkRemove = false
    private val documentDao by lazy { AppDatabase.getDatabase(this).documentDao() }
    private val recentDocumentStore by lazy { RecentDocumentStore.getInstance(this) }
    private val cloudScanService by lazy { CloudScanService(this) }

    private var pdfRenderer: PdfRenderer? = null
    private var currentPage: PdfRenderer.Page? = null
    private var currentPageIndex: Int
        get() = viewModel.uiState.value.currentPageIndex
        set(value) = viewModel.setCurrentPageIndex(value)
    private var totalPages: Int
        get() = viewModel.uiState.value.totalPages
        set(value) = viewModel.setTotalPages(value)

    // 每页的编辑内容
    private val pageEditSnapshots = mutableMapOf<Int, PageEditSnapshot>()

    // 当前选中的工具
    private var currentTool: PdfEditCanvasView.EditMode
        get() = viewModel.uiState.value.currentTool
        set(value) = viewModel.setCurrentTool(value)
    private var currentStampTab: PdfEditStampTab
        get() = viewModel.uiState.value.currentStampTab
        set(value) = viewModel.setCurrentStampTab(value)

    // 当前选中的颜色
    private var currentColor = Color.BLACK

    // 当前画笔宽度
    private var currentStrokeWidth = 5f

    private var isSaving: Boolean
        get() = viewModel.uiState.value.isSaving
        set(value) = viewModel.setSaving(value)
    private var selectedTextElement: PdfEditCanvasView.TextElement? = null

    private val selectedTint = Color.parseColor("#1F2937")
    private val unselectedTint = Color.parseColor("#9CA3AF")
    private val actionEnabledTint = Color.parseColor("#374151")
    private val actionDisabledTint = Color.parseColor("#C7CDD4")

    // 文字删除相关
    private val textRemovalProcessor by lazy { TextRemovalProcessor(this) }
    private val pageTextRegions = mutableMapOf<Int, List<TextRegion>>()
    private val pageDeletedRegions = mutableMapOf<Int, MutableSet<String>>()
    private var currentPageBitmap: Bitmap? = null

    // 当前选中的OCR区域（用于长按操作）
    private var selectedOcrRegion: TextRegion? = null

    // 重新OCR的防抖Job
    private var reOcrJob: Job? = null
    private var isMovingText = false
    private var hasShownSwipeHint = false
    private var hasStartedAutoOcr = false
    private var currentPageMetrics: PdfPageMetrics? = null
    private var isViewerScrolling = false
    private var pendingPageIndex: Int? = null
    private var pendingMetrics: PdfPageMetrics? = null
    private var settledPageIndex = -1
    private var pageSettleJob: Job? = null
    private var renderJob: Job? = null
    private var ocrJob: Job? = null
    private var renderToken = 0L
    private var isEditLayerSuppressed = false
    private var waitingRenderToRestoreLayers = false
    private var isShowingFlattenPreview = false
    private var flattenCacheBytes = 0L
    private var flattenJob: Job? = null
    private var suppressPageDirtyTracking = false
    private var currentPageBitmapPageIndex = -1
    private val pageEditRevision = mutableMapOf<Int, Int>()
    private val dirtyPages = mutableSetOf<Int>()
    private val flattenPageCache = LinkedHashMap<Int, FlattenPageCacheEntry>(8, 0.75f, true)
    private val flattenCacheMaxBytes by lazy {
        val runtimeLimit = (Runtime.getRuntime().maxMemory() * FLATTEN_CACHE_MEMORY_RATIO).toLong()
        minOf(FLATTEN_CACHE_MAX_BYTES_CAP, runtimeLimit).coerceAtLeast(FLATTEN_SINGLE_PAGE_MIN_BYTES)
    }
    private val flattenPageMaxBytes: Long
        get() = (flattenCacheMaxBytes / 2L).coerceAtLeast(FLATTEN_SINGLE_PAGE_MIN_BYTES)
    private val rendererMutex = Mutex()
    private var swipeHintAutoHideJob: Job? = null
    private val pageNavBaseMarginPx by lazy { dpToPx(16f).toInt() }
    private val floatingControlsGapPx by lazy { dpToPx(6f).toInt() }
    private val editActionsGapPx by lazy { dpToPx(6f).toInt() }
    private val editActionsLiftPx by lazy { dpToPx(4f).toInt() }
    private val keyboardLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        textOverlayCoordinator.adjustTextOverlayForImeIfNeeded()
    }
    private var suppressCanvasStateCallbacks = false
    private lateinit var importCoordinator: PdfEditImportCoordinator
    private lateinit var stampCoordinator: PdfEditStampCoordinator
    private lateinit var textOverlayCoordinator: PdfEditTextOverlayCoordinator
    private lateinit var bottomPanelCoordinator: PdfEditBottomPanelCoordinator

    private data class PdfPageMetrics(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val pdfWidth: Float,
        val pdfHeight: Float,
        val viewerWidth: Float,
        val viewerHeight: Float
    )

    private data class PageEditSnapshot(
        val elements: List<PdfEditCanvasView.DrawElement>,
        val width: Int,
        val height: Int,
        val contentRect: RectF? = null  // PDF图片在画布中的实际显示区域
    )

    private data class FlattenPageCacheEntry(
        val pageIndex: Int,
        val revision: Int,
        val bitmap: Bitmap,
        val memoryBytes: Long,
        val createdAt: Long
    )

    private inner class PdfViewerBridge {
        @JavascriptInterface
        fun onPageChanged(page: Int, total: Int, metricsJson: String?) {
            runOnUiThread {
                handleViewerPageChanged(page, total, parsePageMetrics(metricsJson))
            }
        }

        @JavascriptInterface
        fun onPageScrollState(isScrolling: Boolean) {
            runOnUiThread {
                handleViewerScrollState(isScrolling)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPdfEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        stampCoordinator = PdfEditStampCoordinator(
            activity = this,
            binding = binding,
            viewModel = viewModel,
            exitCurrentTool = { selectTool(PdfEditCanvasView.EditMode.NONE) },
            dpToPx = { dpToPx(it) }
        )
        importCoordinator = PdfEditImportCoordinator(
            activity = this,
            onSignatureReady = { bitmap ->
                stampCoordinator.saveSignatureToHistory(bitmap)
                stampCoordinator.addSignatureToCanvas(bitmap)
            },
            onStampReady = { bitmap ->
                stampCoordinator.addImportedStampToCanvas(bitmap)
            }
        )
        textOverlayCoordinator = PdfEditTextOverlayCoordinator(
            activity = this,
            binding = binding,
            onOverlayCommitted = {
                pageTextRegions.remove(currentPageIndex)
                binding.textDetectionOverlay.isVisible = false
            },
            dpToPx = { dpToPx(it) }
        )
        bottomPanelCoordinator = PdfEditBottomPanelCoordinator(
            binding = binding,
            selectedTint = selectedTint,
            unselectedTint = unselectedTint,
            pageNavBaseMarginPx = pageNavBaseMarginPx,
            floatingControlsGapPx = floatingControlsGapPx,
            editActionsGapPx = editActionsGapPx,
            editActionsLiftPx = editActionsLiftPx,
            selectedTabLiftPx = dpToPx(6f),
            onEnterTextMode = {
                val cached = pageTextRegions[currentPageIndex]
                if (cached != null && cached.isNotEmpty()) {
                    showTextRegionsWithBlueStyle(cached)
                } else {
                    detectTextOnCurrentPageForDisplay()
                }
            },
            onEnterStampMode = { },
            onEnterTextRemovalMode = { enterTextRemovalMode() }
        )

        pdfPath = intent.getStringExtra(EXTRA_PDF_PATH)
        documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID)
        directExport = intent.getBooleanExtra(EXTRA_DIRECT_EXPORT, false)
        localDocumentId = intent.getStringExtra(EXTRA_LOCAL_DOCUMENT_ID)
        sourceUri = intent.getStringExtra(EXTRA_SOURCE_URI)?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        sourceName = intent.getStringExtra(EXTRA_SOURCE_NAME)
        isPdfEditEntry = intent.getBooleanExtra(EXTRA_PDF_EDIT_ENTRY, false)
        isPdfContentEditEntry = intent.getBooleanExtra(EXTRA_PDF_CONTENT_EDIT_ENTRY, false)
        isPdfWatermarkRemoveEntry = intent.getBooleanExtra(EXTRA_PDF_WATERMARK_REMOVE_ENTRY, false)
        isPdfHandwritingRemoveEntry = intent.getBooleanExtra(EXTRA_PDF_HANDWRITING_REMOVE_ENTRY, false)

        if (pdfPath.isNullOrEmpty()) {
            Toast.makeText(this, "PDF文件路径无效", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setupViews()
        bottomPanelCoordinator.setupBottomPanelInsets()
        setupSaveLoadingAnimation()
        setupListeners()
        bottomPanelCoordinator.setupAdaptiveBottomLayout()
        setupKeyboardAvoidance()
        initializeDefaultToolPanel()
        viewModel.refreshSignatureHistory()
        loadPdf()
    }

    private fun setupViews() {
        // 设置标题
        binding.tvTitle.text = when {
            isPdfContentEditEntry -> "PDF改内容"
            isPdfHandwritingRemoveEntry -> "PDF去手写"
            isPdfWatermarkRemoveEntry -> "PDF去水印"
            isPdfEditLikeEntryMode() -> "PDF编辑"
            else -> "PDF签名"
        }
        setupPdfWebView()
        applyPdfEditEntryUi()

        // 初始化画布
        binding.editCanvas.onStateChangeListener = object : PdfEditCanvasView.OnStateChangeListener {
            override fun onCanUndoChanged(canUndo: Boolean) {
                updateHistoryActionState(binding.btnUndo, canUndo)
            }

            override fun onCanRedoChanged(canRedo: Boolean) {
                updateHistoryActionState(binding.btnRedo, canRedo)
            }

            override fun onContentChanged(hasContent: Boolean) {
                if (suppressCanvasStateCallbacks) {
                    return
                }
                if (!suppressPageDirtyTracking) {
                    markCurrentPageDirty("canvas_content_changed")
                }
                val snapshot = cacheCurrentPageSnapshot()
                if (snapshot.elements.isEmpty()) {
                    removeFlattenCacheForPage(currentPageIndex, "live_edit_empty")
                    dirtyPages.remove(currentPageIndex)
                }
                if (isMovingText) {
                    isMovingText = false
                    binding.textDetectionOverlay.setTouchEnabled(true)
                    return
                }
                pageTextRegions.remove(currentPageIndex)
                binding.textDetectionOverlay.isVisible = false
            }
        }

        binding.editCanvas.onTextClickListener = object : PdfEditCanvasView.OnTextClickListener {
            override fun onTextClick(x: Float, y: Float) {
                textOverlayCoordinator.handleCanvasTextTap(x, y)
            }
        }

        binding.editCanvas.onTextElementGestureListener = object : PdfEditCanvasView.OnTextElementGestureListener {
            override fun onTextElementLongPress(
                element: PdfEditCanvasView.TextElement,
                x: Float,
                y: Float
            ) {
                showTextActionBar(element, x, y)
            }

            override fun onTextElementSelectionChanged(element: PdfEditCanvasView.TextElement?) {
                selectedTextElement = element
                if (element == null) {
                    hideTextActionBar()
                }
            }
        }

        binding.editCanvas.onStampDeleteRequestListener = object : PdfEditCanvasView.OnStampDeleteRequestListener {
            override fun onStampDeleteRequest(element: PdfEditCanvasView.StampElement) {
                ConfirmDialogs.showDelete(
                    context = this@PdfEditActivity,
                    message = "确定要删除这个签名吗？"
                ) {
                    binding.editCanvas.deleteStamp(element)
                }
            }
        }

        binding.editCanvas.onStampInteractionListener = object : PdfEditCanvasView.OnStampInteractionListener {
            override fun onStampInteractionChanged(active: Boolean) {
                if (currentTool == PdfEditCanvasView.EditMode.NONE) {
                    setViewerPagingEnabled(!active)
                }
            }
        }
    }

    private fun updateHistoryActionState(button: android.widget.ImageButton, enabled: Boolean) {
        button.isEnabled = enabled
        button.background = ContextCompat.getDrawable(
            this,
            if (enabled) R.drawable.bg_pdf_edit_action_button_enabled
            else R.drawable.bg_pdf_edit_action_button_disabled
        )
        button.imageTintList = android.content.res.ColorStateList.valueOf(
            if (enabled) actionEnabledTint else actionDisabledTint
        )
    }

    private fun setupPdfWebView() {
        val webView = binding.ivPdfPage
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowFileAccessFromFileURLs = true
            allowUniversalAccessFromFileURLs = true
            cacheMode = WebSettings.LOAD_DEFAULT
            builtInZoomControls = false
            displayZoomControls = false
            setSupportZoom(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            defaultTextEncodingName = "UTF-8"
            textZoom = 100
        }
        webView.removeJavascriptInterface("android")
        webView.addJavascriptInterface(PdfViewerBridge(), "android")
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                setViewerPagingEnabled(currentTool == PdfEditCanvasView.EditMode.NONE)
            }
        }
    }

    private fun goToPrevPage() {
        if (currentPageIndex <= 0) return
        if (currentTool != PdfEditCanvasView.EditMode.NONE) return
        binding.ivPdfPage.evaluateJavascript("javascript:if(window.prevPage) window.prevPage();", null)
    }

    private fun goToNextPage() {
        if (currentPageIndex >= totalPages - 1) return
        if (currentTool != PdfEditCanvasView.EditMode.NONE) return
        binding.ivPdfPage.evaluateJavascript("javascript:if(window.nextPage) window.nextPage();", null)
    }

    private fun loadPdfIntoViewer(initialPage: Int = 1) {
        val filePath = pdfPath ?: return
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) return
        val pdfUrl = Uri.fromFile(file).toString()
        val cacheBuster = file.lastModified()
        val safePage = initialPage.coerceAtLeast(1)
        val assetUrl = "file:///android_asset/pdfjs_edit_viewer.html?file=${Uri.encode(pdfUrl)}&page=$safePage&t=$cacheBuster"
        binding.ivPdfPage.loadUrl(assetUrl)
    }

    private fun setViewerPagingEnabled(enabled: Boolean) {
        val script = "javascript:if(window.setPagingEnabled) window.setPagingEnabled(${enabled.toString().lowercase(Locale.ROOT)});"
        binding.ivPdfPage.evaluateJavascript(script, null)
    }

    private fun setEditLayerInteractionEnabled(enabled: Boolean) {
        binding.editCanvas.isEnabled = enabled
        binding.editCanvas.isClickable = enabled
        binding.editCanvas.isFocusable = enabled
        binding.editCanvas.isFocusableInTouchMode = enabled
        binding.textDetectionOverlay.isEnabled = enabled
        binding.textDetectionOverlay.setTouchEnabled(enabled)
    }

    private fun hideFlattenPreview(reason: String, clearImage: Boolean = false) {
        if (isShowingFlattenPreview || binding.ivFlattenPagePreview.isVisible) {
            binding.ivFlattenPagePreview.isVisible = false
            if (clearImage) {
                binding.ivFlattenPagePreview.setImageDrawable(null)
            }
            isShowingFlattenPreview = false
            Log.d(TAG, "[FLATTEN] preview hide reason=$reason page=${currentPageIndex + 1}")
        }
    }

    private fun showFlattenPreviewForPageIfAvailable(pageIndex: Int, reason: String): Boolean {
        val entry = flattenPageCache[pageIndex]
        if (entry == null) {
            Log.d(TAG, "[FLATTEN] cache miss page=${pageIndex + 1} reason=$reason")
            return false
        }
        val currentRevision = pageEditRevision[pageIndex] ?: 0
        if (entry.revision != currentRevision) {
            Log.d(
                TAG,
                "[FLATTEN] cache stale page=${pageIndex + 1} entryRev=${entry.revision} currentRev=$currentRevision"
            )
            removeFlattenCacheForPage(pageIndex, "stale_revision")
            return false
        }

        binding.ivFlattenPagePreview.setImageBitmap(entry.bitmap)
        applyFlattenPreviewMatrix(entry.bitmap)
        binding.ivFlattenPagePreview.isVisible = true
        isShowingFlattenPreview = true
        Log.d(
            TAG,
            "[FLATTEN] cache hit page=${pageIndex + 1} rev=${entry.revision} bytes=${entry.memoryBytes} reason=$reason"
        )
        return true
    }

    private fun applyFlattenPreviewMatrix(bitmap: Bitmap) {
        val contentRect = computeRectFromMetrics(currentPageMetrics)
        if (contentRect == null || bitmap.width <= 0 || bitmap.height <= 0) {
            binding.ivFlattenPagePreview.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            return
        }
        val matrix = Matrix().apply {
            val scaleX = contentRect.width() / bitmap.width.toFloat()
            val scaleY = contentRect.height() / bitmap.height.toFloat()
            postScale(scaleX, scaleY)
            postTranslate(contentRect.left, contentRect.top)
        }
        binding.ivFlattenPagePreview.scaleType = android.widget.ImageView.ScaleType.MATRIX
        binding.ivFlattenPagePreview.imageMatrix = matrix
    }

    private fun hideEditLayersForScroll(reason: String) {
        waitingRenderToRestoreLayers = true
        if (isEditLayerSuppressed) {
            Log.d(TAG, "[LAYER] hide skip reason=$reason page=${currentPageIndex + 1}")
            return
        }
        isEditLayerSuppressed = true
        hideTextActionBar()
        binding.editCanvas.clearTextSelection()
        binding.editCanvas.clearStampSelection()
        if (binding.etTextOverlay.isVisible) {
            binding.etTextOverlay.clearFocus()
        }
        binding.etTextOverlay.isVisible = false
        binding.layoutTextActionBar.isVisible = false
        binding.textDetectionOverlay.visibility = View.INVISIBLE
        binding.editCanvas.visibility = View.INVISIBLE
        val snapshot = cacheCurrentPageSnapshot()
        if (snapshot.elements.isNotEmpty()) {
            if (!showFlattenPreviewForPageIfAvailable(currentPageIndex, "layer_hide_$reason")) {
                hideFlattenPreview("layer_hide_$reason")
            }
        } else {
            hideFlattenPreview("layer_hide_$reason")
        }
        setEditLayerInteractionEnabled(false)
        Log.d(TAG, "[LAYER] hide reason=$reason page=${currentPageIndex + 1}")
    }

    private fun showEditLayersAfterSettle(reason: String) {
        if (isViewerScrolling) {
            Log.d(TAG, "[LAYER] keep hidden reason=$reason page=${currentPageIndex + 1}")
            return
        }
        waitingRenderToRestoreLayers = false
        if (!isEditLayerSuppressed) {
            hideFlattenPreview("layer_already_visible_$reason")
            setEditLayerInteractionEnabled(true)
            return
        }
        hideFlattenPreview("layer_show_$reason")
        binding.editCanvas.visibility = View.VISIBLE
        if (binding.textDetectionOverlay.visibility == View.INVISIBLE) {
            binding.textDetectionOverlay.visibility = View.GONE
        }
        setEditLayerInteractionEnabled(true)
        isEditLayerSuppressed = false
        Log.d(TAG, "[LAYER] show reason=$reason page=${currentPageIndex + 1}")
    }

    private inline fun runWithoutDirtyTracking(block: () -> Unit) {
        val previousDirtyTracking = suppressPageDirtyTracking
        val previousCanvasCallbacks = suppressCanvasStateCallbacks
        suppressPageDirtyTracking = true
        suppressCanvasStateCallbacks = true
        try {
            block()
        } finally {
            suppressPageDirtyTracking = previousDirtyTracking
            suppressCanvasStateCallbacks = previousCanvasCallbacks
        }
    }

    private fun cacheCurrentPageSnapshot(): PageEditSnapshot {
        val elements = binding.editCanvas.snapshotElements()
        val contentRect = getCurrentPageContentRect()
            ?: pageEditSnapshots[currentPageIndex]?.contentRect
        val snapshot = PageEditSnapshot(
            elements = elements,
            width = binding.editCanvas.width,
            height = binding.editCanvas.height,
            contentRect = contentRect
        )
        pageEditSnapshots[currentPageIndex] = snapshot
        return snapshot
    }

    private fun markCurrentPageDirty(reason: String) {
        val nextRevision = (pageEditRevision[currentPageIndex] ?: 0) + 1
        pageEditRevision[currentPageIndex] = nextRevision
        dirtyPages.add(currentPageIndex)
        removeFlattenCacheForPage(currentPageIndex, "dirty_$reason")
        Log.d(TAG, "[FLATTEN] mark dirty page=${currentPageIndex + 1} rev=$nextRevision reason=$reason")
    }

    private fun bitmapBytes(bitmap: Bitmap): Long {
        return bitmap.byteCount.toLong().coerceAtLeast(1L)
    }

    private fun removeFlattenCacheForPage(pageIndex: Int, reason: String) {
        val removed = flattenPageCache.remove(pageIndex) ?: return
        flattenCacheBytes = (flattenCacheBytes - removed.memoryBytes).coerceAtLeast(0L)
        if (isShowingFlattenPreview && currentPageIndex == pageIndex) {
            hideFlattenPreview("cache_remove_$reason", clearImage = true)
        }
        if (!removed.bitmap.isRecycled) {
            removed.bitmap.recycle()
        }
        Log.d(TAG, "[FLATTEN] cache evict page=${pageIndex + 1} bytes=${removed.memoryBytes} reason=$reason")
    }

    private fun clearFlattenCache(reason: String) {
        if (flattenPageCache.isEmpty()) return
        flattenPageCache.values.forEach { entry ->
            if (!entry.bitmap.isRecycled) {
                entry.bitmap.recycle()
            }
        }
        flattenPageCache.clear()
        flattenCacheBytes = 0L
        hideFlattenPreview("cache_clear_$reason", clearImage = true)
        Log.d(TAG, "[FLATTEN] cache clear reason=$reason")
    }

    private fun shouldKeepFlattenCachePage(anchorPageIndex: Int, candidatePageIndex: Int): Boolean {
        return kotlin.math.abs(candidatePageIndex - anchorPageIndex) <= 1
    }

    private fun trimFlattenCache(anchorPageIndex: Int) {
        val candidates = flattenPageCache.keys.toList()
        candidates.forEach { pageIndex ->
            if (!shouldKeepFlattenCachePage(anchorPageIndex, pageIndex)) {
                removeFlattenCacheForPage(pageIndex, "trim_neighbor")
            }
        }

        while (flattenPageCache.size > FLATTEN_CACHE_MAX_PAGES || flattenCacheBytes > flattenCacheMaxBytes) {
            val eldestKey = flattenPageCache.entries.firstOrNull()?.key ?: break
            removeFlattenCacheForPage(eldestKey, "trim_budget")
        }
    }

    private fun putFlattenCacheEntry(entry: FlattenPageCacheEntry) {
        val previous = flattenPageCache.remove(entry.pageIndex)
        if (previous != null) {
            flattenCacheBytes = (flattenCacheBytes - previous.memoryBytes).coerceAtLeast(0L)
            if (!previous.bitmap.isRecycled && previous.bitmap !== entry.bitmap) {
                previous.bitmap.recycle()
            }
        }
        flattenPageCache[entry.pageIndex] = entry
        flattenCacheBytes += entry.memoryBytes
        trimFlattenCache(currentPageIndex)
        Log.d(
            TAG,
            "[FLATTEN] cache put page=${entry.pageIndex + 1} rev=${entry.revision} bytes=${entry.memoryBytes} totalBytes=$flattenCacheBytes"
        )
    }

    private fun enqueueBuildFlattenCacheForPage(
        pageIndex: Int,
        snapshot: PageEditSnapshot,
        reason: String
    ) {
        if (snapshot.elements.isEmpty()) {
            removeFlattenCacheForPage(pageIndex, "empty_snapshot")
            dirtyPages.remove(pageIndex)
            return
        }
        val expectedRevision = pageEditRevision[pageIndex] ?: 0
        flattenJob?.cancel()
        flattenJob = lifecycleScope.launch {
            delay(120L)
            if (!isActive) return@launch
            Log.d(TAG, "[FLATTEN] build start page=${pageIndex + 1} rev=$expectedRevision reason=$reason")
            val bitmap = createFlattenBitmapForPage(pageIndex, snapshot)
            if (bitmap == null) {
                Log.d(TAG, "[FLATTEN] build fail page=${pageIndex + 1} rev=$expectedRevision")
                return@launch
            }
            if (!isActive) {
                bitmap.recycle()
                return@launch
            }

            val latestRevision = pageEditRevision[pageIndex] ?: 0
            if (latestRevision != expectedRevision) {
                bitmap.recycle()
                Log.d(
                    TAG,
                    "[FLATTEN] build skip stale page=${pageIndex + 1} expectedRev=$expectedRevision latestRev=$latestRevision"
                )
                return@launch
            }

            val entry = FlattenPageCacheEntry(
                pageIndex = pageIndex,
                revision = expectedRevision,
                bitmap = bitmap,
                memoryBytes = bitmapBytes(bitmap),
                createdAt = System.currentTimeMillis()
            )
            putFlattenCacheEntry(entry)
            dirtyPages.remove(pageIndex)
            Log.d(TAG, "[FLATTEN] build done page=${pageIndex + 1} rev=$expectedRevision")
        }
    }

    private suspend fun createFlattenBitmapForPage(
        pageIndex: Int,
        snapshot: PageEditSnapshot
    ): Bitmap? {
        val baseBitmap = withContext(Dispatchers.IO) {
            renderFlattenBaseBitmap(pageIndex)
        } ?: return null

        return withContext(Dispatchers.Default) {
            try {
                applySnapshotToBitmap(baseBitmap, snapshot)
                baseBitmap
            } catch (e: Exception) {
                if (!baseBitmap.isRecycled) {
                    baseBitmap.recycle()
                }
                Log.e(TAG, "[FLATTEN] merge fail page=${pageIndex + 1}", e)
                null
            }
        }
    }

    private suspend fun renderFlattenBaseBitmap(pageIndex: Int): Bitmap? {
        val renderer = pdfRenderer ?: return null
        return rendererMutex.withLock {
            val page = renderer.openPage(pageIndex)
            try {
                var targetWidth = page.width.coerceAtLeast(1)
                var targetHeight = page.height.coerceAtLeast(1)
                var estimatedBytes = targetWidth.toLong() * targetHeight.toLong() * 4L
                var downsampleCount = 0

                while (
                    estimatedBytes > flattenPageMaxBytes &&
                    maxOf(targetWidth, targetHeight) > FLATTEN_MIN_LONG_SIDE
                ) {
                    targetWidth = (targetWidth * FLATTEN_DOWNSAMPLE_FACTOR).toInt().coerceAtLeast(1)
                    targetHeight = (targetHeight * FLATTEN_DOWNSAMPLE_FACTOR).toInt().coerceAtLeast(1)
                    estimatedBytes = targetWidth.toLong() * targetHeight.toLong() * 4L
                    downsampleCount++
                }

                if (downsampleCount > 0) {
                    Log.d(
                        TAG,
                        "[FLATTEN] memory guard downsample page=${pageIndex + 1} steps=$downsampleCount target=${targetWidth}x$targetHeight estBytes=$estimatedBytes"
                    )
                }

                val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } catch (e: Exception) {
                Log.e(TAG, "[FLATTEN] render base fail page=${pageIndex + 1}", e)
                null
            } finally {
                page.close()
            }
        }
    }

    private fun applySnapshotToBitmap(pageBitmap: Bitmap, snapshot: PageEditSnapshot) {
        if (snapshot.elements.isEmpty()) return

        val width = pageBitmap.width
        val height = pageBitmap.height
        val canvas = Canvas(pageBitmap)

        val textRemovalElements = snapshot.elements.filterIsInstance<PdfEditCanvasView.TextRemovalElement>()
        textRemovalElements.forEach { element ->
            val scaleX = if (element.sourceWidth > 0) {
                width.toFloat() / element.sourceWidth.toFloat()
            } else {
                1f
            }
            val scaleY = if (element.sourceHeight > 0) {
                height.toFloat() / element.sourceHeight.toFloat()
            } else {
                1f
            }
            val targetRect = RectF(
                element.originalRect.left * scaleX,
                element.originalRect.top * scaleY,
                element.originalRect.right * scaleX,
                element.originalRect.bottom * scaleY
            )

            if (element.inpaintedBitmap != null && !element.inpaintedBitmap.isRecycled) {
                canvas.drawBitmap(element.inpaintedBitmap, null, targetRect, null)
            } else {
                val paint = Paint().apply {
                    isAntiAlias = true
                    style = Paint.Style.FILL
                    color = element.fillColor
                }
                canvas.drawRect(targetRect, paint)
            }
        }

        val otherElements = snapshot.elements.filter { it !is PdfEditCanvasView.TextRemovalElement }
        if (otherElements.isEmpty()) return

        val contentRect = snapshot.contentRect
        if (contentRect != null && contentRect.width() > 0 && contentRect.height() > 0) {
            val scaleX = width.toFloat() / contentRect.width()
            val scaleY = height.toFloat() / contentRect.height()

            otherElements.forEach { element ->
                when (element) {
                    is PdfEditCanvasView.PathElement -> {
                        val transformedPath = Path()
                        val matrix = Matrix().apply {
                            setTranslate(-contentRect.left, -contentRect.top)
                            postScale(scaleX, scaleY)
                        }
                        element.path.transform(matrix, transformedPath)
                        val transformedPaint = Paint(element.paint).apply {
                            strokeWidth = element.paint.strokeWidth * scaleX
                        }
                        canvas.drawPath(transformedPath, transformedPaint)
                    }
                    is PdfEditCanvasView.TextElement -> {
                        val transformedX = (element.x - contentRect.left) * scaleX
                        val transformedY = (element.y - contentRect.top) * scaleY
                        val transformedSize = element.size * scaleY
                        val paint = Paint().apply {
                            isAntiAlias = true
                            color = element.color
                            textSize = transformedSize
                            isFakeBoldText = element.isBold
                        }
                        canvas.drawText(element.text, transformedX, transformedY, paint)
                    }
                    is PdfEditCanvasView.StampElement -> {
                        element.bitmap?.let { stampBitmap ->
                            val transformedX = (element.x - contentRect.left) * scaleX
                            val transformedY = (element.y - contentRect.top) * scaleY
                            val transformedWidth = stampBitmap.width * element.scale * scaleX
                            val transformedHeight = stampBitmap.height * element.scale * scaleY
                            val centerX = transformedX + transformedWidth / 2f
                            val centerY = transformedY + transformedHeight / 2f
                            val destRect = RectF(
                                -transformedWidth / 2f,
                                -transformedHeight / 2f,
                                transformedWidth / 2f,
                                transformedHeight / 2f
                            )
                            canvas.save()
                            canvas.translate(centerX, centerY)
                            canvas.rotate(element.rotation)
                            canvas.drawBitmap(
                                stampBitmap,
                                null,
                                destRect,
                                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                    isDither = true
                                }
                            )
                            canvas.restore()
                        }
                    }
                    else -> Unit
                }
            }
        } else {
            val editBitmap = renderSnapshotToBitmap(snapshot.copy(elements = otherElements))
            if (editBitmap != null) {
                val scaleX = width.toFloat() / editBitmap.width
                val scaleY = height.toFloat() / editBitmap.height
                canvas.save()
                canvas.scale(scaleX, scaleY)
                canvas.drawBitmap(editBitmap, 0f, 0f, null)
                canvas.restore()
                editBitmap.recycle()
            }
        }
    }

    private fun setupSaveLoadingAnimation() {
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(binding.ivSaveLoading)
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(binding.watermarkLoadingGif)
    }

    private fun setupListeners() {
        // 返回按钮
        binding.btnBack.setOnClickListener {
            onBackPressed()
        }

        // 撤销/重做
        binding.btnUndo.setOnClickListener {
            binding.editCanvas.undo()
        }

        binding.btnRedo.setOnClickListener {
            binding.editCanvas.redo()
        }

        // 翻页
        binding.btnPrevPage.setOnClickListener {
            goToPrevPage()
        }

        binding.btnNextPage.setOnClickListener {
            goToNextPage()
        }

        // 工具切换
        binding.tabDraw.setOnClickListener { selectTool(PdfEditCanvasView.EditMode.DRAW) }
        binding.tabText.setOnClickListener { selectTool(PdfEditCanvasView.EditMode.TEXT) }
        binding.tabStamp.setOnClickListener { selectStampTool(PdfEditStampTab.STAMP) }
        binding.tabSeal.setOnClickListener { selectStampTool(PdfEditStampTab.SEAL) }
        binding.tabTextRemoval.setOnClickListener { selectTool(PdfEditCanvasView.EditMode.TEXT_REMOVAL) }
        binding.btnSave.setOnClickListener { showExportConfirmDialog() }
        binding.actionHandwriteSignature.setOnClickListener {
            importCoordinator.launchHandwriteSignature()
        }
        binding.actionScanSignature.setOnClickListener {
            importCoordinator.launchScanSignature()
        }
        binding.actionImportSignature.setOnClickListener {
            importCoordinator.launchImportSignature()
        }
        binding.actionStampScanImport.setOnClickListener {
            importCoordinator.launchScanStamp()
        }
        binding.actionStampAlbumImport.setOnClickListener {
            importCoordinator.launchImportStamp()
        }
        stampCoordinator.setupPresetStampListeners()

        // 颜色选择
        setupColorListeners()

        // 画笔宽度
        binding.seekbarStrokeWidth.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                currentStrokeWidth = (progress + 1).toFloat()
                binding.tvStrokeWidth.text = currentStrokeWidth.toInt().toString()
                binding.editCanvas.strokeWidth = currentStrokeWidth
                if (fromUser) {
                    // 手动拖动时清除预设选中状态
                    clearThicknessPresetSelection()
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 粗细预设
        setupThicknessPresets()
        binding.etTextOverlay.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                textOverlayCoordinator.commitTextOverlay()
                true
            } else {
                false
            }
        }

        binding.etTextOverlay.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                textOverlayCoordinator.commitTextOverlay()
            }
        }

        // 移动按钮
        binding.btnTextMove.setOnClickListener {
            val textElement = selectedTextElement
            val ocrRegion = selectedOcrRegion
            if (textElement == null && ocrRegion == null) return@setOnClickListener
            hideTextActionBar()
            if (textElement != null) {
                val element = textElement
                binding.editCanvas.selectTextElement(element)
                binding.editCanvas.startMoveSelectedText()
                isMovingText = true
                binding.textDetectionOverlay.setTouchEnabled(false)
                Toast.makeText(this, "拖动文字即可移动", Toast.LENGTH_SHORT).show()
            } else if (ocrRegion != null) {
                // OCR区域需要先转换为可编辑文字才能移动
                Toast.makeText(this, "请先点击「编辑」将文字转换为可编辑状态", Toast.LENGTH_SHORT).show()
            }
        }

        // 编辑按钮
        binding.btnTextEdit.setOnClickListener {
            if (selectedTextElement != null) {
                val element = selectedTextElement!!
                hideTextActionBar()
                textOverlayCoordinator.showTextEditOverlay(element)
            } else if (selectedOcrRegion != null) {
                val region = selectedOcrRegion!!
                convertOcrToEditable(region, isBold = false)
            }
        }

        // 删除按钮
        binding.btnTextDelete.setOnClickListener {
            if (selectedTextElement != null) {
                val element = selectedTextElement!!
                hideTextActionBar()
                binding.editCanvas.removeTextElement(element)
                selectedTextElement = null
                Toast.makeText(this, "文字已删除", Toast.LENGTH_SHORT).show()
            } else if (selectedOcrRegion != null) {
                val region = selectedOcrRegion!!
                hideTextActionBar()
                deleteTextRegion(region)
                selectedOcrRegion = null
            }
        }

        // 加粗按钮
        binding.btnTextBold.setOnClickListener {
            if (selectedTextElement != null) {
                val element = selectedTextElement!!
                hideTextActionBar()
                toggleTextBold(element)
            } else if (selectedOcrRegion != null) {
                val region = selectedOcrRegion!!
                convertOcrToEditable(region, isBold = true)
            }
        }

        // 全选按钮
        binding.btnTextSelectAll.setOnClickListener {
            hideTextActionBar()
            selectAllTextElements()
            selectedOcrRegion = null
        }

        // 复制按钮
        binding.btnTextCopy.setOnClickListener {
            val text = selectedTextElement?.text ?: selectedOcrRegion?.text
            if (text != null) {
                hideTextActionBar()
                copyTextToClipboard(text)
            }
            selectedOcrRegion = null
        }
    }

    private fun applyPdfEditEntryUi() {
        // PDF编辑和去水印入口使用同一套编辑工具栏，不再隐藏签名/印章。
    }

    private fun initializeDefaultToolPanel() {
        if (isPdfContentEditEntry) {
            currentTool = PdfEditCanvasView.EditMode.TEXT
            binding.editCanvas.editMode = PdfEditCanvasView.EditMode.TEXT
            setViewerPagingEnabled(false)
            bottomPanelCoordinator.updateToolSelection(PdfEditCanvasView.EditMode.TEXT, currentStampTab)
            bottomPanelCoordinator.showOptionPanelForTool(PdfEditCanvasView.EditMode.TEXT, currentStampTab)
            return
        }
        if (isPdfEditLikeEntryMode()) {
            currentTool = PdfEditCanvasView.EditMode.NONE
            binding.editCanvas.editMode = PdfEditCanvasView.EditMode.NONE
            setViewerPagingEnabled(true)
            bottomPanelCoordinator.updateToolSelection(null, currentStampTab)
            bottomPanelCoordinator.hideAllOptionPanels()
            return
        }
        currentTool = PdfEditCanvasView.EditMode.DRAW
        binding.editCanvas.editMode = PdfEditCanvasView.EditMode.NONE
        setViewerPagingEnabled(false)
        bottomPanelCoordinator.updateToolSelection(PdfEditCanvasView.EditMode.DRAW, currentStampTab)
        bottomPanelCoordinator.showOptionPanelForTool(PdfEditCanvasView.EditMode.DRAW, currentStampTab)
    }

    private fun isPdfEditLikeEntryMode(): Boolean {
        return isPdfEditEntry || isPdfContentEditEntry || isPdfWatermarkRemoveEntry || isPdfHandwritingRemoveEntry
    }

    private fun setupColorListeners() {
        val colorViews = mapOf(
            binding.colorBlack to Color.BLACK,
            binding.colorRed to Color.parseColor("#F44336"),
            binding.colorBlue to Color.parseColor("#2196F3"),
            binding.colorGreen to Color.parseColor("#4CAF50"),
            binding.colorYellow to Color.parseColor("#FFC107"),
            binding.colorWhite to Color.WHITE,
            binding.colorOrange to Color.parseColor("#FF9800"),
            binding.colorPurple to Color.parseColor("#9C27B0"),
            binding.colorPink to Color.parseColor("#E91E63"),
            binding.colorBrown to Color.parseColor("#795548")
        )

        val textColorViews = mapOf(
            binding.textColorBlack to Color.BLACK,
            binding.textColorRed to Color.parseColor("#F44336"),
            binding.textColorBlue to Color.parseColor("#2196F3")
        )

        colorViews.forEach { (view, color) ->
            view.setOnClickListener {
                currentColor = color
                binding.editCanvas.strokeColor = color
                updateColorSelection(view, colorViews.keys)
            }
        }

        textColorViews.forEach { (view, color) ->
            view.setOnClickListener {
                currentColor = color
                binding.editCanvas.textColor = color
                updateColorSelection(view, textColorViews.keys)
            }
        }
    }

    private val colorDrawableMap = mapOf(
        R.id.color_black to Pair(R.drawable.bg_color_black, R.drawable.bg_color_black_selected),
        R.id.text_color_black to Pair(R.drawable.bg_color_black, R.drawable.bg_color_black_selected),
        R.id.color_red to Pair(R.drawable.bg_color_red, R.drawable.bg_color_red_selected),
        R.id.text_color_red to Pair(R.drawable.bg_color_red, R.drawable.bg_color_red_selected),
        R.id.color_blue to Pair(R.drawable.bg_color_blue, R.drawable.bg_color_blue_selected),
        R.id.text_color_blue to Pair(R.drawable.bg_color_blue, R.drawable.bg_color_blue_selected),
        R.id.color_green to Pair(R.drawable.bg_color_green, R.drawable.bg_color_green_selected),
        R.id.color_yellow to Pair(R.drawable.bg_color_yellow, R.drawable.bg_color_yellow_selected),
        R.id.color_white to Pair(R.drawable.bg_color_white, R.drawable.bg_color_white_selected),
        R.id.color_orange to Pair(R.drawable.bg_color_orange, R.drawable.bg_color_orange_selected),
        R.id.color_purple to Pair(R.drawable.bg_color_purple, R.drawable.bg_color_purple_selected),
        R.id.color_pink to Pair(R.drawable.bg_color_pink, R.drawable.bg_color_pink_selected),
        R.id.color_brown to Pair(R.drawable.bg_color_brown, R.drawable.bg_color_brown_selected)
    )

    private fun updateColorSelection(selected: View, allViews: Set<View>) {
        allViews.forEach { view ->
            val isSelected = view == selected
            val drawables = colorDrawableMap[view.id]
            if (drawables != null) {
                view.setBackgroundResource(if (isSelected) drawables.second else drawables.first)
            }
        }
    }

    private fun setupThicknessPresets() {
        val presets = listOf(
            Triple(binding.presetThin, 3, 2),       // view, strokeWidth, seekbar progress
            Triple(binding.presetMedium, 8, 7),
            Triple(binding.presetThick, 15, 14)
        )

        presets.forEach { (view, width, progress) ->
            view.setOnClickListener {
                currentStrokeWidth = width.toFloat()
                binding.seekbarStrokeWidth.progress = progress
                binding.tvStrokeWidth.text = width.toString()
                binding.editCanvas.strokeWidth = currentStrokeWidth
                updateThicknessPresetSelection(view)
            }
        }
    }

    private fun updateThicknessPresetSelection(selected: View) {
        val allPresets = listOf(binding.presetThin, binding.presetMedium, binding.presetThick)
        allPresets.forEach { view ->
            view.setBackgroundResource(
                if (view == selected) R.drawable.bg_thickness_preset_selected
                else R.drawable.bg_thickness_preset
            )
        }
    }

    private fun clearThicknessPresetSelection() {
        val allPresets = listOf(binding.presetThin, binding.presetMedium, binding.presetThick)
        allPresets.forEach { view ->
            view.setBackgroundResource(R.drawable.bg_thickness_preset)
        }
    }

    private fun selectTool(mode: PdfEditCanvasView.EditMode) {
        hideTextActionBar()
        binding.editCanvas.clearTextSelection()
        binding.editCanvas.clearStampSelection()
        // 如果点击已选中的工具，则取消选中
        if (currentTool == mode) {
            currentTool = PdfEditCanvasView.EditMode.NONE
            binding.editCanvas.editMode = PdfEditCanvasView.EditMode.NONE
            setViewerPagingEnabled(true)
            bottomPanelCoordinator.updateToolSelection(null, currentStampTab)
            bottomPanelCoordinator.hideAllOptionPanels()
            textOverlayCoordinator.commitTextOverlay()
            return
        }

        if (mode == PdfEditCanvasView.EditMode.NONE) {
            currentTool = PdfEditCanvasView.EditMode.NONE
            binding.editCanvas.editMode = PdfEditCanvasView.EditMode.NONE
            setViewerPagingEnabled(true)
            bottomPanelCoordinator.updateToolSelection(null, currentStampTab)
            bottomPanelCoordinator.hideAllOptionPanels()
            textOverlayCoordinator.commitTextOverlay()
            return
        }

        currentTool = mode
        binding.editCanvas.editMode = if (mode == PdfEditCanvasView.EditMode.DRAW) {
            PdfEditCanvasView.EditMode.NONE
        } else {
            mode
        }
        setViewerPagingEnabled(mode == PdfEditCanvasView.EditMode.NONE)

        // 更新工具选中状态
        bottomPanelCoordinator.updateToolSelection(mode, currentStampTab)

        // 显示对应的选项面板
        bottomPanelCoordinator.showOptionPanelForTool(mode, currentStampTab)

        if (mode != PdfEditCanvasView.EditMode.TEXT) {
            textOverlayCoordinator.commitTextOverlay()
        }
    }

    private fun selectStampTool(targetTab: PdfEditStampTab) {
        if (currentTool == PdfEditCanvasView.EditMode.STAMP && currentStampTab == targetTab) {
            selectTool(PdfEditCanvasView.EditMode.STAMP)
            return
        }

        currentStampTab = targetTab
        if (currentTool == PdfEditCanvasView.EditMode.STAMP) {
            bottomPanelCoordinator.updateToolSelection(PdfEditCanvasView.EditMode.STAMP, currentStampTab)
            bottomPanelCoordinator.showOptionPanelForTool(PdfEditCanvasView.EditMode.STAMP, currentStampTab)
            return
        }

        selectTool(PdfEditCanvasView.EditMode.STAMP)
    }

    private fun showHandwriteSignatureDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_signature_draw, null, false)
        val signaturePad = dialogView.findViewById<SignaturePadView>(R.id.signature_pad)
        val signatureColors = listOf(
            Triple(R.id.signature_color_black, Color.parseColor("#111827"), R.drawable.bg_color_black_selected),
            Triple(R.id.signature_color_blue, Color.parseColor("#2563EB"), R.drawable.bg_color_blue_selected),
            Triple(R.id.signature_color_red, Color.parseColor("#EF4444"), R.drawable.bg_color_red_selected),
            Triple(R.id.signature_color_orange, Color.parseColor("#F59E0B"), R.drawable.bg_color_orange_selected)
        )
        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        fun updateSignatureColorSelection(selectedId: Int) {
            signatureColors.forEach { (viewId, color, selectedDrawable) ->
                val colorView = dialogView.findViewById<View>(viewId)
                colorView.setBackgroundResource(
                    if (viewId == selectedId) {
                        selectedDrawable
                    } else {
                        when (viewId) {
                            R.id.signature_color_black -> R.drawable.bg_color_black
                            R.id.signature_color_blue -> R.drawable.bg_color_blue
                            R.id.signature_color_red -> R.drawable.bg_color_red
                            else -> R.drawable.bg_color_orange
                        }
                    }
                )
                colorView.setOnClickListener {
                    signaturePad.setStrokeColor(color)
                    updateSignatureColorSelection(viewId)
                }
            }
        }

        signaturePad.setStrokeColor(Color.parseColor("#111827"))
        updateSignatureColorSelection(R.id.signature_color_black)

        dialogView.findViewById<View>(R.id.btn_clear_signature).setOnClickListener {
            signaturePad.clear()
        }
        dialogView.findViewById<View>(R.id.btn_cancel_signature).setOnClickListener {
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.btn_confirm_signature).setOnClickListener {
            val signatureBitmap = signaturePad.exportTrimmedBitmap()
            if (signatureBitmap == null) {
                Toast.makeText(this, "请先签名", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            stampCoordinator.saveSignatureToHistory(signatureBitmap)
            stampCoordinator.addSignatureToCanvas(signatureBitmap)
            dialog.dismiss()
        }

        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    private fun shouldShowTextOverlay(mode: PdfEditCanvasView.EditMode = currentTool): Boolean {
        return mode == PdfEditCanvasView.EditMode.TEXT || mode == PdfEditCanvasView.EditMode.TEXT_REMOVAL
    }

    // ===================== 自动OCR识别功能 =====================

    /**
     * 自动进行OCR文字识别
     * 在进入编辑页面时自动调用
     */
    private fun startAutoOcrDetection() {
        // 异步初始化OpenCV（如果需要）
        lifecycleScope.launch(Dispatchers.IO) {
            textRemovalProcessor.initializeInpainting()
        }

        scheduleOcrAfterSettle(delayMs = 0L)
    }

    /**
     * 检测当前页面文字并以蓝色边框显示（非删除模式）
     */
    private fun detectTextOnCurrentPageForDisplay() {
        if (!canRunOcrNow("display")) {
            scheduleOcrAfterSettle()
            return
        }
        val targetPage = currentPageIndex
        val bitmap = currentPageBitmap ?: return

        ocrJob?.cancel()
        ocrJob = lifecycleScope.launch {
            try {
                Log.d(TAG, "[OCR] start display page=${targetPage + 1}")
                val regions = withContext(Dispatchers.Default) {
                    textRemovalProcessor.detectTextRegions(bitmap)
                }

                if (!isActive || isViewerScrolling || targetPage != currentPageIndex || settledPageIndex != targetPage) {
                    Log.d(TAG, "[OCR] drop display page=${targetPage + 1}")
                    return@launch
                }

                pageTextRegions[targetPage] = regions

                if (regions.isNotEmpty() && currentTool == PdfEditCanvasView.EditMode.TEXT) {
                    showTextRegionsWithBlueStyle(regions)
                } else {
                    binding.textDetectionOverlay.isVisible = false
                }
                Log.d(TAG, "[OCR] done display page=${targetPage + 1}, regions=${regions.size}")
            } catch (e: kotlinx.coroutines.CancellationException) {
                Log.d(TAG, "[OCR] cancelled display page=${targetPage + 1}")
            } catch (e: Exception) {
                Log.e(TAG, "自动文字检测失败", e)
            }
        }
    }

    /**
     * 以蓝色边框样式显示文字区域（用于自动识别展示，非删除模式）
     */
    private fun showTextRegionsWithBlueStyle(regions: List<TextRegion>, retryCount: Int = 0) {
        if (currentTool != PdfEditCanvasView.EditMode.TEXT) {
            binding.textDetectionOverlay.isVisible = false
            return
        }
        if (isViewerScrolling || settledPageIndex != currentPageIndex) {
            return
        }
        val bitmap = currentPageBitmap ?: return
        val contentRect = getCurrentPageContentRect()
        if (contentRect == null) {
            if (retryCount < CONTENT_RECT_RETRY_MAX) {
                binding.editCanvasContainer.postDelayed(
                    { showTextRegionsWithBlueStyle(regions, retryCount + 1) },
                    CONTENT_RECT_RETRY_DELAY_MS
                )
            } else {
                Log.w(TAG, "showTextRegionsWithBlueStyle: contentRect unavailable after retry")
            }
            return
        }

        // 恢复已删除的状态
        val deletedIds = pageDeletedRegions[currentPageIndex] ?: emptySet()
        regions.forEach { region ->
            region.isDeleted = deletedIds.contains(region.id)
        }

        // 设置为蓝色显示模式
        binding.textDetectionOverlay.setDisplayMode(TextDetectionOverlayView.DisplayMode.DISPLAY_ONLY)
        binding.textDetectionOverlay.setTextRegions(regions, bitmap.width, bitmap.height, contentRect)
        binding.textDetectionOverlay.isVisible = true

        // 设置长按监听器，用于显示操作菜单
        binding.textDetectionOverlay.onRegionLongPressListener = { region, x, y ->
            showTextActionBarForOcrRegion(region, x, y)
        }
        // 非删除模式下不响应点击
        binding.textDetectionOverlay.onRegionClickListener = null
    }

    /**
     * 为OCR识别框显示操作菜单
     */
    private fun showTextActionBarForOcrRegion(region: TextRegion, x: Float, y: Float) {
        val editableText = binding.editCanvas.findTextElementAt(x, y)
        if (editableText != null) {
            showTextActionBar(editableText, x, y)
            return
        }
        selectedOcrRegion = region
        selectedTextElement = null  // 清除用户文字的选中状态
        binding.editCanvas.clearTextSelection()

        val actionBar = binding.layoutTextActionBar
        actionBar.isVisible = true

        val container = binding.editCanvasContainer
        container.post {
            val barWidth = actionBar.width
            val barHeight = actionBar.height
            val offsetY = dpToPx(8f)
            val targetX = x - barWidth / 2f
            val targetY = y - barHeight - offsetY
            val maxX = (container.width - barWidth).coerceAtLeast(0)
            val maxY = (container.height - barHeight).coerceAtLeast(0)
            actionBar.x = targetX.coerceIn(0f, maxX.toFloat())
            actionBar.y = targetY.coerceIn(0f, maxY.toFloat())
        }
    }

    /**
     * 将OCR文字转换为可编辑文字
     */
    private fun convertOcrToEditable(region: TextRegion, isBold: Boolean) {
        val bitmap = currentPageBitmap ?: return

        lifecycleScope.launch {
            try {
                binding.progressLoading.isVisible = true

                // 1. 删除原文字（使用inpainting修复）
                val fillColor = withContext(Dispatchers.Default) {
                    textRemovalProcessor.sampleBackgroundColor(bitmap, region.originalBox)
                }

                val contentRect = getCurrentPageContentRect()
                    ?: RectF(0f, 0f, binding.editCanvas.width.toFloat(), binding.editCanvas.height.toFloat())
                val scaleX = contentRect.width() / bitmap.width
                val scaleY = contentRect.height() / bitmap.height
                val viewRect = RectF(
                    contentRect.left + region.originalBox.left * scaleX,
                    contentRect.top + region.originalBox.top * scaleY,
                    contentRect.left + region.originalBox.right * scaleX,
                    contentRect.top + region.originalBox.bottom * scaleY
                )

                // 尝试inpainting
                var inpaintedRegionBitmap: Bitmap? = null
                try {
                    val initialized = textRemovalProcessor.initializeInpainting()
                    if (initialized && textRemovalProcessor.isInpaintingAvailable()) {
                        val inpaintedFullBitmap = textRemovalProcessor.inpaintTextRegion(bitmap, region)
                        if (inpaintedFullBitmap != null) {
                            val rect = region.originalBox
                            val cropLeft = rect.left.coerceAtLeast(0)
                            val cropTop = rect.top.coerceAtLeast(0)
                            val cropRight = rect.right.coerceAtMost(inpaintedFullBitmap.width)
                            val cropBottom = rect.bottom.coerceAtMost(inpaintedFullBitmap.height)
                            val cropWidth = cropRight - cropLeft
                            val cropHeight = cropBottom - cropTop

                            if (cropWidth > 0 && cropHeight > 0) {
                                inpaintedRegionBitmap = Bitmap.createBitmap(
                                    inpaintedFullBitmap, cropLeft, cropTop, cropWidth, cropHeight
                                )
                            }
                            inpaintedFullBitmap.recycle()
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Inpainting failed for conversion", e)
                }

                // 添加删除元素
                val element = PdfEditCanvasView.TextRemovalElement(
                    region.id, fillColor, viewRect, region.originalBox,
                    bitmap.width, bitmap.height, inpaintedRegionBitmap
                )
                binding.editCanvas.addTextRemoval(element)

                // 标记区域为已删除
                binding.textDetectionOverlay.markRegionDeleted(region.id)
                pageDeletedRegions.getOrPut(currentPageIndex) { mutableSetOf() }.add(region.id)

                // 2. 在相同位置创建可编辑文字（同时考虑文本框宽度和高度）
                val targetWidth = viewRect.width()
                val targetHeight = viewRect.height()
                val fontSize = calculateTextSizeToFit(region.text, targetWidth, targetHeight, isBold)
                val textPaint = Paint().apply {
                    isAntiAlias = true
                    textSize = fontSize
                    isFakeBoldText = isBold
                }
                val bounds = Rect()
                textPaint.getTextBounds(region.text, 0, region.text.length, bounds)
                val x = viewRect.left
                val y = viewRect.top - bounds.top
                val textElement = binding.editCanvas.addTextAndReturn(region.text, x, y, isBold, fontSize)

                hideTextActionBar()
                selectedOcrRegion = null
                textOverlayCoordinator.showTextEditOverlay(textElement)

                Toast.makeText(
                    this@PdfEditActivity,
                    if (isBold) "已转换为加粗文字" else "已转换为可编辑文字",
                    Toast.LENGTH_SHORT
                ).show()

            } catch (e: Exception) {
                Log.e(TAG, "转换OCR文字失败", e)
                Toast.makeText(this@PdfEditActivity, "转换失败: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                binding.progressLoading.isVisible = false
            }
        }
    }

    /**
     * 复制文字到剪贴板
     */
    private fun copyTextToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("PDF Text", text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
    }

    /**
     * 全选当前页所有文字元素
     */
    private fun selectAllTextElements() {
        val textElements = binding.editCanvas.getAllTextElements()
        if (textElements.isEmpty()) {
            Toast.makeText(this, "没有可选择的文字", Toast.LENGTH_SHORT).show()
            return
        }
        binding.editCanvas.selectAllTexts()
        Toast.makeText(this, "已选择 ${textElements.size} 个文字", Toast.LENGTH_SHORT).show()
    }

    /**
     * 切换文字加粗状态
     */
    private fun toggleTextBold(element: PdfEditCanvasView.TextElement) {
        binding.editCanvas.toggleTextBold(element)
        Toast.makeText(this, if (element.isBold) "已加粗" else "已取消加粗", Toast.LENGTH_SHORT).show()
    }

    // ===================== 文字删除功能 =====================

    /**
     * 进入文字删除模式
     */
    private fun enterTextRemovalMode() {
        // 异步初始化 OpenCV Inpainting（首次进入时）
        lifecycleScope.launch(Dispatchers.IO) {
            textRemovalProcessor.initializeInpainting()
        }

        val cached = pageTextRegions[currentPageIndex]
        if (cached != null) {
            // 等待布局稳定后再计算 contentRect，避免切换工具栏高度导致坐标错位
            binding.editCanvasContainer.post { showTextRegions(cached) }
        } else {
            detectTextOnCurrentPage()
        }
    }

    /**
     * 检测当前页面上的文字
     */
    private fun detectTextOnCurrentPage() {
        if (!canRunOcrNow("text_removal")) {
            scheduleOcrAfterSettle()
            return
        }
        val targetPage = currentPageIndex
        val bitmap = currentPageBitmap
        if (bitmap == null) {
            Toast.makeText(this, "页面尚未加载", Toast.LENGTH_SHORT).show()
            return
        }

        ocrJob?.cancel()
        ocrJob = lifecycleScope.launch {
            binding.progressLoading.isVisible = true

            try {
                Log.d(TAG, "[OCR] start removal page=${targetPage + 1}")
                val regions = withContext(Dispatchers.Default) {
                    textRemovalProcessor.detectTextRegions(bitmap)
                }

                if (!isActive || isViewerScrolling || targetPage != currentPageIndex || settledPageIndex != targetPage) {
                    Log.d(TAG, "[OCR] drop removal page=${targetPage + 1}")
                    return@launch
                }

                pageTextRegions[targetPage] = regions

                if (regions.isEmpty()) {
                    Toast.makeText(this@PdfEditActivity, "未检测到文字", Toast.LENGTH_SHORT).show()
                } else {
                    showTextRegions(regions)
                }
                Log.d(TAG, "[OCR] done removal page=${targetPage + 1}, regions=${regions.size}")
            } catch (e: kotlinx.coroutines.CancellationException) {
                Log.d(TAG, "[OCR] cancelled removal page=${targetPage + 1}")
            } catch (e: Exception) {
                Log.e(TAG, "文字检测失败", e)
                Toast.makeText(this@PdfEditActivity, "文字检测失败: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                binding.progressLoading.isVisible = false
            }
        }
    }

    /**
     * 显示文字区域红框（删除模式）
     */
    private fun showTextRegions(regions: List<TextRegion>, retryCount: Int = 0) {
        if (isViewerScrolling || settledPageIndex != currentPageIndex) {
            return
        }
        val bitmap = currentPageBitmap ?: return
        val contentRect = getCurrentPageContentRect()
        if (contentRect == null) {
            if (retryCount < CONTENT_RECT_RETRY_MAX) {
                binding.editCanvasContainer.postDelayed(
                    { showTextRegions(regions, retryCount + 1) },
                    CONTENT_RECT_RETRY_DELAY_MS
                )
            } else {
                Log.w(TAG, "showTextRegions: contentRect unavailable after retry")
            }
            return
        }

        // 恢复已删除的状态
        val deletedIds = pageDeletedRegions[currentPageIndex] ?: emptySet()
        regions.forEach { region ->
            region.isDeleted = deletedIds.contains(region.id)
        }

        // 设置为红色删除模式
        binding.textDetectionOverlay.setDisplayMode(TextDetectionOverlayView.DisplayMode.TEXT_REMOVAL)
        binding.textDetectionOverlay.setTextRegions(regions, bitmap.width, bitmap.height, contentRect)
        binding.textDetectionOverlay.isVisible = true
        // 删除模式下响应点击
        binding.textDetectionOverlay.onRegionClickListener = { region ->
            showDeleteConfirmDialog(region)
        }
        // 删除模式下不响应长按
        binding.textDetectionOverlay.onRegionLongPressListener = null
    }

    /**
     * 显示删除确认对话框
     */
    private fun showDeleteConfirmDialog(region: TextRegion) {
        ConfirmDialogs.showDelete(
            context = this,
            message = "确定要删除「${region.text}」吗？"
        ) {
            deleteTextRegion(region)
        }
    }

    /**
     * 删除指定文字区域 - 使用 OpenCV Inpainting 进行智能修复
     */
    private fun deleteTextRegion(region: TextRegion) {
        val bitmap = currentPageBitmap ?: return

        lifecycleScope.launch {
            try {
                // 显示处理中提示
                binding.progressLoading.isVisible = true

                // 采样背景色（用于回退）
                val fillColor = withContext(Dispatchers.Default) {
                    textRemovalProcessor.sampleBackgroundColor(bitmap, region.originalBox)
                }

                // 计算 View 坐标系下的矩形
                val contentRect = getCurrentPageContentRect()
                    ?: RectF(0f, 0f, binding.editCanvas.width.toFloat(), binding.editCanvas.height.toFloat())
                val scaleX = contentRect.width() / bitmap.width
                val scaleY = contentRect.height() / bitmap.height
                val viewRect = RectF(
                    contentRect.left + region.originalBox.left * scaleX,
                    contentRect.top + region.originalBox.top * scaleY,
                    contentRect.left + region.originalBox.right * scaleX,
                    contentRect.top + region.originalBox.bottom * scaleY
                )

                // 尝试使用 OpenCV Inpainting 进行智能修复
                var inpaintedRegionBitmap: Bitmap? = null
                var useInpainting = false

                try {
                    // 确保 inpainting 已初始化
                    val initialized = textRemovalProcessor.initializeInpainting()

                    if (initialized && textRemovalProcessor.isInpaintingAvailable()) {
                        // 执行 inpainting（使用不会回退的方法）
                        val inpaintedFullBitmap = textRemovalProcessor.inpaintTextRegion(bitmap, region)

                        // 如果 inpainting 成功，从修复后的完整图中裁剪出目标区域
                        if (inpaintedFullBitmap != null) {
                            val rect = region.originalBox
                            // 确保裁剪区域在有效范围内
                            val cropLeft = rect.left.coerceAtLeast(0)
                            val cropTop = rect.top.coerceAtLeast(0)
                            val cropRight = rect.right.coerceAtMost(inpaintedFullBitmap.width)
                            val cropBottom = rect.bottom.coerceAtMost(inpaintedFullBitmap.height)
                            val cropWidth = cropRight - cropLeft
                            val cropHeight = cropBottom - cropTop

                            if (cropWidth > 0 && cropHeight > 0) {
                                inpaintedRegionBitmap = Bitmap.createBitmap(
                                    inpaintedFullBitmap,
                                    cropLeft,
                                    cropTop,
                                    cropWidth,
                                    cropHeight
                                )
                                useInpainting = true
                            }

                            // 回收完整的 inpainting 结果（我们只保留裁剪的区域）
                            inpaintedFullBitmap.recycle()
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Inpainting failed, using color fill", e)
                }

                // 添加删除元素到画布
                val element = PdfEditCanvasView.TextRemovalElement(
                    region.id,
                    fillColor,
                    viewRect,
                    region.originalBox,
                    bitmap.width,
                    bitmap.height,
                    inpaintedRegionBitmap
                )
                binding.editCanvas.addTextRemoval(element)

                // 标记区域为已删除
                binding.textDetectionOverlay.markRegionDeleted(region.id)
                pageDeletedRegions.getOrPut(currentPageIndex) { mutableSetOf() }.add(region.id)


            } catch (e: Exception) {
                Log.e(TAG, "删除文字失败", e)
                Toast.makeText(this@PdfEditActivity, "删除失败: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                binding.progressLoading.isVisible = false
            }
        }
    }

    /**
     * 清除当前页的文字检测结果
     */
    private fun clearTextRemovalState() {
        binding.textDetectionOverlay.clearRegions()
        binding.textDetectionOverlay.isVisible = false
    }

    // ===================== 文字删除功能结束 =====================

    private fun loadPdf() {
        lifecycleScope.launch {
            binding.progressLoading.isVisible = true

            try {
                withContext(Dispatchers.IO) {
                    val file = File(pdfPath!!)
                    if (!file.exists()) {
                        throw Exception("PDF文件不存在")
                    }

                    val fileDescriptor = ParcelFileDescriptor.open(
                        file,
                        ParcelFileDescriptor.MODE_READ_ONLY
                    )
                    pdfRenderer = PdfRenderer(fileDescriptor)
                    totalPages = pdfRenderer?.pageCount ?: 0
                }

                if (totalPages > 0) {
                    flattenJob?.cancel()
                    clearFlattenCache("load_pdf")
                    pageEditRevision.clear()
                    dirtyPages.clear()
                    currentPageIndex = 0
                    currentPageMetrics = null
                    pendingPageIndex = 0
                    pendingMetrics = null
                    settledPageIndex = 0
                    isShowingFlattenPreview = false
                    updatePageHintVisibility()
                    updatePageNavigationUi()
                    loadPdfIntoViewer(initialPage = currentPageIndex + 1)
                    enqueueRenderForCurrentPage()
                    if (!hasStartedAutoOcr) {
                        startAutoOcrDetection()
                        hasStartedAutoOcr = true
                    }
                    maybeShowPageSwipeHint()
                    maybeStartWatermarkRemove()
                } else {
                    Toast.makeText(this@PdfEditActivity, "PDF文件为空", Toast.LENGTH_SHORT).show()
                    finish()
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载PDF失败", e)
                Toast.makeText(this@PdfEditActivity, "加载PDF失败: ${e.message}", Toast.LENGTH_SHORT).show()
                finish()
            } finally {
                binding.progressLoading.isVisible = false
            }
        }
    }

    private fun maybeStartWatermarkRemove() {
        if (!isPdfWatermarkRemoveEntry || hasStartedWatermarkRemove) return
        hasStartedWatermarkRemove = true
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@PdfEditActivity,
                featureKey = FeatureKey.WATERMARK_REMOVE,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    processWatermarkRemoveInEditor()
                },
                onDenied = {
                    VipUpgradeDialog.newInstance().show(supportFragmentManager, VipUpgradeDialog.TAG)
                }
            )
        }
    }

    private suspend fun processWatermarkRemoveInEditor() {
        val sourcePdf = pdfPath?.let(::File)
        if (sourcePdf == null || !sourcePdf.exists()) {
            Toast.makeText(this, "PDF文件不存在", Toast.LENGTH_SHORT).show()
            return
        }

        showWatermarkLoadingDialog()
        val result = withContext(Dispatchers.IO) {
            createWatermarkRemovedPdf(
                pdfFile = sourcePdf,
                title = sourceName?.substringBeforeLast(".")?.ifBlank { null }
                    ?: sourcePdf.nameWithoutExtension.ifBlank { removeEntryTitle() }
            )
        }
        dismissWatermarkLoadingDialog()

        if (result.isFailure) {
            Toast.makeText(
                this,
                "${removeEntryTitle()}失败: ${result.exceptionOrNull()?.message ?: "请重试"}",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val outputFile = result.getOrNull()
        if (outputFile == null || !outputFile.exists() || outputFile.length() <= 0L) {
            Toast.makeText(this, "${removeEntryTitle()}失败，请重试", Toast.LENGTH_SHORT).show()
            return
        }

        FeatureQuotaManager.consumeAsync(this, FeatureKey.WATERMARK_REMOVE)
        replacePdfWithProcessedFile(outputFile)
        Toast.makeText(this, "${removeEntryTitle()}完成", Toast.LENGTH_SHORT).show()
    }

    private fun showWatermarkLoadingDialog() {
        if (isFinishing || isDestroyed) return
        binding.tvWatermarkLoading.text = if (isPdfHandwritingRemoveEntry) "正在去除手写" else "正在去除水印"
        binding.watermarkLoadingContainer.isVisible = true
    }

    private fun removeEntryTitle(): String {
        return if (isPdfHandwritingRemoveEntry) "PDF去手写" else "PDF去水印"
    }

    private fun exportTitlePrefix(): String? {
        return when {
            isPdfHandwritingRemoveEntry -> "PDF去手写"
            isPdfWatermarkRemoveEntry -> "PDF去水印"
            isPdfEditEntry || isPdfContentEditEntry -> null
            else -> "PDF签名"
        }
    }

    private fun withFeaturePrefix(title: String): String {
        val prefix = exportTitlePrefix() ?: return title
        val normalizedTitle = title.ifBlank { prefix }
        return if (normalizedTitle == prefix || normalizedTitle.startsWith("${prefix}_")) {
            normalizedTitle
        } else {
            "${prefix}_$normalizedTitle"
        }
    }

    private fun dismissWatermarkLoadingDialog() {
        binding.watermarkLoadingContainer.isVisible = false
    }

    private fun replacePdfWithProcessedFile(outputFile: File) {
        currentPage?.close()
        currentPage = null
        pdfRenderer?.close()
        pdfRenderer = null

        clearEditableStateForPdfReplacement()
        pdfPath = outputFile.absolutePath
        loadPdf()
    }

    private fun clearEditableStateForPdfReplacement() {
        runWithoutDirtyTracking {
            binding.editCanvas.clear()
        }
        pageEditSnapshots.clear()
        clearFlattenCache("watermark_replace_pdf")
        pageEditRevision.clear()
        dirtyPages.clear()
        pageTextRegions.clear()
        pageDeletedRegions.clear()
        currentPageBitmap?.let {
            if (!it.isRecycled) {
                it.recycle()
            }
        }
        currentPageBitmap = null
        currentPageBitmapPageIndex = -1
    }

    private suspend fun createWatermarkRemovedPdf(pdfFile: File, title: String): Result<File> {
        var renderer: PdfRenderer? = null
        var descriptor: ParcelFileDescriptor? = null
        var outputDocument: PdfDocument? = null

        return try {
            descriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(descriptor)
            val pageCount = renderer.pageCount
            if (pageCount <= 0) {
                return Result.failure(Exception("PDF没有可处理的页面"))
            }

            val pdfDocument = PdfDocument()
            outputDocument = pdfDocument

            for (pageIndex in 0 until pageCount) {
                val pageBitmap = renderer.openPage(pageIndex).use { page ->
                    val bitmap = Bitmap.createBitmap(
                        page.width.coerceAtLeast(1),
                        page.height.coerceAtLeast(1),
                        Bitmap.Config.ARGB_8888
                    )
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    bitmap
                }

                val processedResult = cloudScanService.removeWatermarkWithRetry(pageBitmap)
                if (processedResult.isFailure) {
                    pageBitmap.recycle()
                    return Result.failure(
                        Exception(
                            "第${pageIndex + 1}/${pageCount}页处理失败: " +
                                (processedResult.exceptionOrNull()?.message ?: "请重试")
                        )
                    )
                }

                val processedBitmap = processedResult.getOrNull()
                if (processedBitmap == null) {
                    pageBitmap.recycle()
                    return Result.failure(Exception("第${pageIndex + 1}/${pageCount}页处理结果为空"))
                }

                try {
                    val pageInfo = PdfDocument.PageInfo.Builder(
                        pageBitmap.width,
                        pageBitmap.height,
                        pageIndex + 1
                    ).create()
                    val outputPage = pdfDocument.startPage(pageInfo)
                    outputPage.canvas.drawBitmap(
                        processedBitmap,
                        null,
                        Rect(0, 0, pageBitmap.width, pageBitmap.height),
                        null
                    )
                    pdfDocument.finishPage(outputPage)
                } finally {
                    pageBitmap.recycle()
                    if (processedBitmap != pageBitmap) {
                        processedBitmap.recycle()
                    }
                }
            }

            val outputDir = File(cacheDir, "pdf_watermark_remove").apply {
                if (!exists()) mkdirs()
            }
            val safeTitle = withFeaturePrefix(title.ifBlank { removeEntryTitle() })
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .take(48)
            val outputFile = File(outputDir, "${safeTitle}_${System.currentTimeMillis()}.pdf")
            FileOutputStream(outputFile).use { output ->
                pdfDocument.writeTo(output)
            }
            pdfDocument.close()
            outputDocument = null
            Result.success(outputFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try {
                outputDocument?.close()
            } catch (_: Exception) {
            }
            try {
                renderer?.close()
                descriptor?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun handleViewerScrollState(isScrolling: Boolean) {
        if (isViewerScrolling == isScrolling) return
        isViewerScrolling = isScrolling
        if (isScrolling) {
            Log.d(TAG, "[SCROLL] start page=${currentPageIndex + 1}")
            pageSettleJob?.cancel()
            reOcrJob?.cancel()
            ocrJob?.cancel()
            renderJob?.cancel()
            flattenJob?.cancel()
            hideEditLayersForScroll("scroll_start")
        } else {
            Log.d(TAG, "[SCROLL] stop pending=${pendingPageIndex?.plus(1)} current=${currentPageIndex + 1}")
            scheduleSettledCommit()
        }
    }

    private fun handleViewerPageChanged(page: Int, total: Int, metrics: PdfPageMetrics?) {
        if (total > 0) {
            totalPages = total
        }
        if (totalPages <= 0) return

        val targetIndex = (page - 1).coerceIn(0, totalPages - 1)
        pendingPageIndex = targetIndex
        pendingMetrics = metrics
        Log.d(TAG, "[PAGE] pending=${targetIndex + 1}/$totalPages scrolling=$isViewerScrolling")
        updatePageHintVisibility()
        scheduleSettledCommit()
    }

    private fun scheduleSettledCommit() {
        if (isViewerScrolling) return
        pageSettleJob?.cancel()
        pageSettleJob = lifecycleScope.launch {
            delay(PAGE_SETTLE_DEBOUNCE_MS)
            if (isViewerScrolling) return@launch
            val targetIndex = pendingPageIndex ?: currentPageIndex
            val metrics = pendingMetrics
            pendingPageIndex = null
            pendingMetrics = null
            commitSettledPage(targetIndex, metrics)
        }
    }

    private fun commitSettledPage(targetIndex: Int, metrics: PdfPageMetrics?) {
        val safeTarget = targetIndex.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        val pageChanged = safeTarget != currentPageIndex
        val previousMetrics = currentPageMetrics
        if (pageChanged) {
            Log.d(TAG, "[PAGE] settled ${currentPageIndex + 1} -> ${safeTarget + 1}")
            hideTextActionBar()
            textOverlayCoordinator.commitTextOverlay()
            binding.editCanvas.clearStampSelection()
            val switchedFromPage = currentPageIndex
            val snapshot = saveCurrentPageEdits()
            if (snapshot.elements.isNotEmpty()) {
                enqueueBuildFlattenCacheForPage(switchedFromPage, snapshot, "page_switch")
            } else {
                removeFlattenCacheForPage(switchedFromPage, "no_edits_after_switch")
                dirtyPages.remove(switchedFromPage)
            }
            currentPageIndex = safeTarget
            binding.editCanvas.clearTextSelection()
            binding.editCanvas.clearStampSelection()
            binding.textDetectionOverlay.isVisible = false
        }

        settledPageIndex = safeTarget
        currentPageMetrics = when {
            metrics != null -> metrics
            pageChanged -> null
            else -> currentPageMetrics
        }
        trimFlattenCache(safeTarget)
        updatePageNavigationUi()
        val shouldRender = pageChanged || currentPageBitmap == null || (metrics != null && metrics != previousMetrics)
        if (shouldRender) {
            waitingRenderToRestoreLayers = true
            if (pageChanged) {
                showFlattenPreviewForPageIfAvailable(safeTarget, "settled_page_switch")
            } else {
                hideFlattenPreview("settled_render_without_switch")
            }
            enqueueRenderForCurrentPage()
        } else if (hasStartedAutoOcr) {
            showEditLayersAfterSettle("settled_no_render")
            scheduleOcrAfterSettle()
        } else {
            showEditLayersAfterSettle("settled_no_render_no_ocr")
        }
    }

    private fun enqueueRenderForCurrentPage() {
        val targetIndex = currentPageIndex
        val localToken = ++renderToken
        if (renderJob?.isActive == true) {
            Log.d(TAG, "[RENDER] cancel previous token=${localToken - 1}")
        }
        renderJob?.cancel()
        renderJob = lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    renderPageBitmap(targetIndex)
                } ?: return@launch

                if (!isActive || localToken != renderToken || targetIndex != currentPageIndex) {
                    bitmap.recycle()
                    Log.d(TAG, "[RENDER] drop stale token=$localToken page=${targetIndex + 1}")
                    return@launch
                }

                currentPageBitmap?.let { old ->
                    if (old !== bitmap && !old.isRecycled) {
                        old.recycle()
                    }
                }
                currentPageBitmap = bitmap
                currentPageBitmapPageIndex = targetIndex
                Log.d(TAG, "[RENDER] done token=$localToken page=${targetIndex + 1} size=${bitmap.width}x${bitmap.height}")

                restorePageEdits()
                hideTextActionBar()
                binding.editCanvas.clearTextSelection()
                binding.editCanvas.clearStampSelection()
                showEditLayersAfterSettle("render_success")

                if (hasStartedAutoOcr) {
                    scheduleOcrAfterSettle()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                Log.d(TAG, "[RENDER] cancelled token=$localToken page=${targetIndex + 1}")
                if (!isViewerScrolling && localToken == renderToken && waitingRenderToRestoreLayers && !isSaving) {
                    runCatching { restorePageEdits() }
                    showEditLayersAfterSettle("render_cancel_fallback")
                }
            } catch (e: Exception) {
                Log.e(TAG, "渲染页面失败", e)
                if (!isViewerScrolling && localToken == renderToken && waitingRenderToRestoreLayers && !isSaving) {
                    runCatching { restorePageEdits() }
                    showEditLayersAfterSettle("render_error_fallback")
                }
            }
        }
    }

    private suspend fun renderPageBitmap(pageIndex: Int): Bitmap? {
        val renderer = pdfRenderer ?: return null
        val displayMetrics = resources.displayMetrics
        val maxWidth = displayMetrics.widthPixels
        val maxHeight = displayMetrics.heightPixels
        return rendererMutex.withLock {
            val page = renderer.openPage(pageIndex)
            try {
                val scaleX = maxWidth.toFloat() / page.width
                val scaleY = maxHeight.toFloat() / page.height
                val scale = minOf(scaleX, scaleY, 1.5f)
                val width = (page.width * scale).toInt().coerceAtLeast(1)
                val height = (page.height * scale).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } finally {
                page.close()
            }
        }
    }

    private fun scheduleOcrAfterSettle(delayMs: Long = OCR_AFTER_SETTLE_DELAY_MS) {
        if (!hasStartedAutoOcr) return
        reOcrJob?.cancel()
        reOcrJob = lifecycleScope.launch {
            delay(delayMs)
            if (!canRunOcrNow("after_settle")) {
                return@launch
            }

            val cached = pageTextRegions[currentPageIndex]
            if (currentTool == PdfEditCanvasView.EditMode.TEXT_REMOVAL) {
                if (cached != null) {
                    showTextRegions(cached)
                } else {
                    detectTextOnCurrentPage()
                }
            } else if (currentTool == PdfEditCanvasView.EditMode.TEXT) {
                if (cached != null) {
                    showTextRegionsWithBlueStyle(cached)
                } else {
                    detectTextOnCurrentPageForDisplay()
                }
            } else {
                binding.textDetectionOverlay.isVisible = false
            }
        }
    }

    private fun updatePageNavigationUi() {
        binding.tvPageIndicator.text = "${currentPageIndex + 1}/$totalPages"
        val hasPrevPage = currentPageIndex > 0
        val hasNextPage = currentPageIndex < totalPages - 1
        binding.btnPrevPage.isEnabled = hasPrevPage
        binding.btnNextPage.isEnabled = hasNextPage
        binding.btnPrevPage.alpha = if (hasPrevPage) 1f else 0.38f
        binding.btnNextPage.alpha = if (hasNextPage) 1f else 0.38f
    }

    private fun canRunOcrNow(reason: String): Boolean {
        if (isViewerScrolling) {
            Log.d(TAG, "[OCR] blocked($reason): viewer scrolling")
            return false
        }
        if (settledPageIndex != currentPageIndex) {
            Log.d(TAG, "[OCR] blocked($reason): settled=$settledPageIndex current=$currentPageIndex")
            return false
        }
        if (currentPageMetrics == null) {
            Log.d(TAG, "[OCR] blocked($reason): metrics missing for page=${currentPageIndex + 1}")
            requestCurrentViewerMetrics()
            return false
        }
        return true
    }

    private fun saveCurrentPageEdits(): PageEditSnapshot {
        val contentRect = getCurrentPageContentRect()
        val elements = binding.editCanvas.snapshotElements()
        val snapshot = PageEditSnapshot(
            elements,
            binding.editCanvas.width,
            binding.editCanvas.height,
            contentRect
        )
        pageEditSnapshots[currentPageIndex] = snapshot
        if (elements.isNotEmpty()) {
            if ((pageEditRevision[currentPageIndex] ?: 0) <= 0) {
                pageEditRevision[currentPageIndex] = 1
            }
        }
        runWithoutDirtyTracking {
            binding.editCanvas.clear()
        }
        return snapshot
    }

    private fun restorePageEdits() {
        val snapshot = pageEditSnapshots[currentPageIndex]
        runWithoutDirtyTracking {
            if (snapshot == null || snapshot.elements.isEmpty()) {
                binding.editCanvas.clear()
            } else {
                binding.editCanvas.restoreElements(snapshot.elements)
            }
        }
    }

    private fun updatePageHintVisibility() {
        val shouldShowPageHint = totalPages > 1
        binding.layoutPageNav.isVisible = shouldShowPageHint
        if (!shouldShowPageHint) {
            swipeHintAutoHideJob?.cancel()
            binding.tvSwipePageHint.isVisible = false
        }
    }

    private fun maybeShowPageSwipeHint() {
        if (hasShownSwipeHint || totalPages <= 1) return
        hasShownSwipeHint = true
        binding.tvSwipePageHint.alpha = 0f
        binding.tvSwipePageHint.isVisible = true
        binding.tvSwipePageHint.animate()
            .alpha(1f)
            .setDuration(220L)
            .start()

        swipeHintAutoHideJob?.cancel()
        swipeHintAutoHideJob = lifecycleScope.launch {
            delay(2800L)
            binding.tvSwipePageHint.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction {
                    binding.tvSwipePageHint.isVisible = false
                    binding.tvSwipePageHint.alpha = 1f
                }
                .start()
        }
    }

    private fun setupKeyboardAvoidance() {
        binding.root.viewTreeObserver.addOnGlobalLayoutListener(keyboardLayoutListener)
    }

    private fun showTextActionBar(element: PdfEditCanvasView.TextElement, x: Float, y: Float) {
        if (currentTool == PdfEditCanvasView.EditMode.TEXT_REMOVAL) return
        selectedTextElement = element
        val actionBar = binding.layoutTextActionBar
        actionBar.isVisible = true

        val container = binding.editCanvasContainer
        container.post {
            val barWidth = actionBar.width
            val barHeight = actionBar.height
            val offsetY = dpToPx(8f)
            val targetX = x - barWidth / 2f
            val targetY = y - barHeight - offsetY
            val maxX = (container.width - barWidth).coerceAtLeast(0)
            val maxY = (container.height - barHeight).coerceAtLeast(0)
            actionBar.x = targetX.coerceIn(0f, maxX.toFloat())
            actionBar.y = targetY.coerceIn(0f, maxY.toFloat())
        }
    }

    private fun hideTextActionBar() {
        binding.layoutTextActionBar.isVisible = false
        selectedTextElement = null
        selectedOcrRegion = null
    }

    private fun dpToPx(dp: Float): Float {
        return dp * resources.displayMetrics.density
    }

    private fun calculateTextSizeToFit(
        text: String,
        targetWidth: Float,
        targetHeight: Float,
        isBold: Boolean
    ): Float {
        if (targetWidth <= 0f || targetHeight <= 0f) {
            return binding.editCanvas.textSize
        }
        if (text.isEmpty()) {
            return targetHeight * 0.85f
        }

        val paint = Paint().apply {
            isAntiAlias = true
            isFakeBoldText = isBold
        }

        // 用实际文本边界来匹配高度与宽度，尽量填满区域
        paint.textSize = 100f
        val boundsAt100 = Rect()
        paint.getTextBounds(text, 0, text.length, boundsAt100)
        val heightAt100 = boundsAt100.height().toFloat()
        val widthAt100 = boundsAt100.width().toFloat()
        if (heightAt100 <= 0f || widthAt100 <= 0f) {
            return targetHeight * 0.85f
        }

        val sizeFromHeight = targetHeight * 100f / heightAt100
        val sizeFromWidth = targetWidth * 100f / widthAt100
        val size = minOf(sizeFromHeight, sizeFromWidth)

        return size.coerceAtLeast(12f)
    }

    private fun exportPdf() {
        if (isSaving) {
            Toast.makeText(this, "正在导出，请稍候", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            Log.d(
                TAG,
                "yyy export/start pdfPath=$pdfPath page=${currentPageIndex + 1}/$totalPages " +
                    "canvasHas=${binding.editCanvas.hasContent()} snapshots=${pageEditSnapshots.mapValues { it.value.elements.size }}"
            )
            isSaving = true
            binding.btnSave.isEnabled = false
            binding.btnSave.isVisible = false
            binding.ivSaveLoading.isVisible = true
            binding.progressLoading.isVisible = true

            try {
                pageSettleJob?.cancel()
                renderJob?.cancel()
                ocrJob?.cancel()
                reOcrJob?.cancel()
                flattenJob?.cancel()
                textOverlayCoordinator.commitTextOverlay()
                val snapshot = cacheCurrentPageSnapshot()
                Log.d(
                    TAG,
                    "yyy export/snapshot page=${currentPageIndex + 1} elements=${snapshot.elements.size} " +
                        "contentRect=${snapshot.contentRect} canvas=${snapshot.width}x${snapshot.height}"
                )
                snapshot.elements.forEachIndexed { index, element ->
                    Log.d(TAG, "yyy export/element[$index]=${element::class.simpleName}")
                }

                val hasCurrentEdits = binding.editCanvas.hasContent()
                val hasPreviousEdits = pageEditSnapshots.any { it.value.elements.isNotEmpty() }
                Log.d(
                    TAG,
                    "yyy export/decision current=$hasCurrentEdits previous=$hasPreviousEdits " +
                        "snapshotKeys=${pageEditSnapshots.keys}"
                )
                val outputFile = withContext(Dispatchers.IO) {
                    if (hasCurrentEdits || hasPreviousEdits) {
                        createEditedPdf()
                    } else {
                        pdfPath?.let { File(it) }?.takeIf { it.exists() }
                    }
                }

                if (outputFile != null) {
                    Log.d(
                        TAG,
                        "yyy export/output path=${outputFile.absolutePath} exists=${outputFile.exists()} size=${outputFile.length()}"
                    )
                    val previewImages = withContext(Dispatchers.IO) {
                        renderPdfPreviewImages(outputFile)
                    }
                    if (directExport) {
                        val savedFile = persistEditedPdfForDirectExport(outputFile)
                        openExportPage(savedFile, previewImages)
                        Log.d(TAG, "yyy export/direct ok path=${savedFile.absolutePath} previews=${previewImages.size}")
                    } else {
                        val resultIntent = Intent().apply {
                            putExtra(RESULT_EDITED_PDF_PATH, outputFile.absolutePath)
                            putStringArrayListExtra(RESULT_PREVIEW_IMAGES, ArrayList(previewImages))
                        }
                        setResult(Activity.RESULT_OK, resultIntent)
                        Log.d(TAG, "yyy export/setResult ok path=${outputFile.absolutePath} previews=${previewImages.size}")
                    }

                    runWithoutDirtyTracking {
                        binding.editCanvas.clear()
                    }
                    pageEditSnapshots.clear()
                    clearFlattenCache("export_success")
                    pageEditRevision.clear()
                    dirtyPages.clear()

                    binding.progressLoading.isVisible = false
                    Log.d(TAG, "yyy export/finish")
                    finish()
                } else {
                    Log.w(TAG, "yyy export/output null")
                    binding.progressLoading.isVisible = false
                    Toast.makeText(this@PdfEditActivity, "导出失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                // 忽略协程取消异常（保存成功后 finish 导致的）
                if (e is kotlinx.coroutines.CancellationException) {
                    return@launch
                }
                Log.e(TAG, "yyy export/error ${e.message}", e)
                binding.progressLoading.isVisible = false
                val message = if (directExport) {
                    "保存失败，请重试"
                } else {
                    "导出失败: ${e.message}"
                }
                Toast.makeText(this@PdfEditActivity, message, Toast.LENGTH_SHORT).show()
            } finally {
                isSaving = false
                binding.btnSave.isEnabled = true
                binding.btnSave.isVisible = true
                binding.ivSaveLoading.isVisible = false
            }
        }
    }

    private suspend fun persistEditedPdfForDirectExport(editedFile: File): File = withContext(Dispatchers.IO) {
        if (!editedFile.exists() || editedFile.length() <= 0L) {
            throw IllegalStateException("编辑后的PDF无效")
        }

        val targetFile = resolveEditedPdfTargetFile()
        targetFile.parentFile?.mkdirs()
        if (editedFile.absolutePath != targetFile.absolutePath) {
            editedFile.copyTo(targetFile, overwrite = true)
        }
        if (!targetFile.exists() || targetFile.length() <= 0L) {
            throw IllegalStateException("保存后的PDF无效")
        }

        val documentIdToUpdate = localDocumentId?.takeIf { it.isNotBlank() }
        if (documentIdToUpdate != null) {
            val updatedAt = System.currentTimeMillis()
            recentDocumentStore.markDocumentUpdated(documentIdToUpdate, updatedAt)
            savePdfPathToDatabase(documentIdToUpdate, targetFile.absolutePath, updatedAt)
        } else {
            sourceUri?.let { writePdfBackToSourceUri(it, targetFile) }
            saveImportedPdfToRecentDocuments(targetFile)
        }
        recentDocumentStore.refresh()
        targetFile
    }

    private fun resolveEditedPdfTargetFile(): File {
        val documentIdToUpdate = localDocumentId?.takeIf { it.isNotBlank() }
        if (documentIdToUpdate != null) {
            return File(editedPdfCacheDir(), "doc_${documentIdToUpdate}.pdf")
        }

        val sourcePath = pdfPath?.takeIf { it.isNotBlank() }
        if (sourcePath != null) {
            val sourceFile = File(sourcePath)
            if (sourceFile.exists() && sourceFile.canWrite()) {
                return sourceFile
            }
            return File(editedPdfCacheDir(), "file_${sourcePath.hashCode()}.pdf")
        }

        return File(editedPdfCacheDir(), "edited_${System.currentTimeMillis()}.pdf")
    }

    private fun editedPdfCacheDir(): File {
        return File(cacheDir, "pdf_sign_edited").apply {
            if (!exists()) mkdirs()
        }
    }

    private suspend fun savePdfPathToDatabase(documentId: String, filePath: String, updatedAt: Long) {
        val byId = documentDao.getDocumentById(documentId)
        val byCloudDirect = documentId.toLongOrNull()?.let { documentDao.getDocumentByCloudId(it) }
        val candidates = listOfNotNull(byId, byCloudDirect).distinctBy { it.id }
        Log.d(TAG, "yyy directSave/saveDb candidates docId=$documentId count=${candidates.size} ids=${candidates.map { it.id }}")
        if (candidates.isEmpty()) {
            documentDao.updatePdfUrlAndMarkDirty(documentId, filePath, updatedAt)
            return
        }

        val targetIds = linkedSetOf<String>()
        candidates.forEach { doc ->
            targetIds.add(doc.id)
            doc.cloudId?.let { cloudId ->
                documentDao.getDocumentByCloudId(cloudId)?.id?.let { targetIds.add(it) }
            }
        }
        targetIds.forEach { targetId ->
            documentDao.updatePdfUrlAndMarkDirty(targetId, filePath, updatedAt)
            Log.d(TAG, "yyy directSave/saveDb updated target=$targetId path=$filePath")
        }
    }

    private suspend fun writePdfBackToSourceUri(uri: Uri, sourceFile: File) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return
        runCatching {
            contentResolver.openOutputStream(uri, "wt")?.use { output ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(output)
                }
            }
            Log.d(TAG, "yyy directSave/writeUri success uri=$uri size=${sourceFile.length()}")
        }.onFailure {
            Log.w(TAG, "yyy directSave/writeUri fail ${it.message}", it)
        }
    }

    private suspend fun saveImportedPdfToRecentDocuments(sourceFile: File) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return
        val documentIdToInsert = "pdf_${sourceFile.absolutePath.hashCode()}"
        val now = System.currentTimeMillis()
        val existing = documentDao.getDocumentById(documentIdToInsert)
        val title = sourceName
            ?.takeIf { it.isNotBlank() }
            ?: sourceFile.name.takeIf { it.isNotBlank() }
            ?: "PDF签名_${now}.pdf"

        val entity = DocumentEntity(
            id = documentIdToInsert,
            title = withFeaturePrefix(title),
            folderId = existing?.folderId,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            pageCount = existing?.pageCount?.takeIf { it > 0 } ?: 1,
            fileSize = sourceFile.length(),
            thumbnailUrl = existing?.thumbnailUrl,
            docType = "pdf",
            pdfUrl = sourceFile.absolutePath,
            isCloud = existing?.isCloud ?: false,
            cloudId = existing?.cloudId,
            isFavorite = existing?.isFavorite ?: false,
            localFolderId = existing?.localFolderId,
            isSynced = false,
            syncStatus = "pending",
            lastSyncedAt = existing?.lastSyncedAt,
            cloudUpdatedAt = existing?.cloudUpdatedAt,
            isDirty = true,
            isDeleted = false,
            deletedAt = null,
            syncError = null,
            syncRetryCount = existing?.syncRetryCount ?: 0
        )
        documentDao.insertDocument(entity)
        recentDocumentStore.markDocumentUpdated(documentIdToInsert, now)
        Log.d(TAG, "yyy directSave/saveImported id=$documentIdToInsert title=$title path=${sourceFile.absolutePath}")
    }

    private fun openExportPage(pdfFile: File, previewImages: List<String>) {
        val title = sourceName
            ?.substringBeforeLast(".")
            ?.takeIf { it.isNotBlank() }
            ?: pdfFile.nameWithoutExtension.takeIf { it.isNotBlank() }
            ?: "PDF签名"

        val exportIntent = DocumentExportActivity.createIntent(
            context = this,
            id = pdfFile.absolutePath,
            title = withFeaturePrefix(title),
            docType = "pdf",
            pageCount = previewImages.size.coerceAtLeast(1),
            previewImages = previewImages
        )
        startActivity(exportIntent)
        overridePendingTransition(0, 0)
    }

    private fun showExportConfirmDialog() {
        if (isSaving) {
            Toast.makeText(this, "正在导出，请稍候", Toast.LENGTH_SHORT).show()
            return
        }
        Log.d(TAG, "yyy export/confirm_dialog show")
        ConfirmDialogs.showConfirm(
            context = this,
            title = "确认导出",
            message = "导出将保存当前修改，是否继续？",
            positiveText = "继续",
            negativeText = "取消"
        ) {
            Log.d(TAG, "yyy export/confirm positive")
            exportPdf()
        }
    }

    private fun renderPdfPreviewImages(pdfFile: File): List<String> {
        val previewDir = File(cacheDir, "pdf_edit_preview_${pdfFile.nameWithoutExtension}").apply {
            if (!exists()) {
                mkdirs()
            }
        }
        previewDir.listFiles()?.forEach { it.delete() }

        val result = mutableListOf<String>()
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                for (pageIndex in 0 until renderer.pageCount) {
                    renderer.openPage(pageIndex).use { page ->
                        val bitmap = Bitmap.createBitmap(
                            page.width.coerceAtLeast(1),
                            page.height.coerceAtLeast(1),
                            Bitmap.Config.ARGB_8888
                        )
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val previewFile = File(previewDir, "page_${pageIndex + 1}.jpg")
                        FileOutputStream(previewFile).use { output ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
                        }
                        bitmap.recycle()
                        result.add(previewFile.absolutePath)
                    }
                }
            }
        }
        return result
    }

    private suspend fun createEditedPdf(): File? = withContext(Dispatchers.IO) {
        try {
            // 先关闭当前打开的页面，PdfRenderer 同一时间只能打开一个页面
            currentPage?.close()
            currentPage = null

            val pdfDocument = PdfDocument()
            val renderer = pdfRenderer ?: return@withContext null

            Log.d(TAG, "yyy createEditedPdf/start totalPages=$totalPages snapshotKeys=${pageEditSnapshots.keys}")
            pageEditSnapshots.forEach { (index, snapshot) ->
                Log.d(TAG, "yyy createEditedPdf/snapshot[$index] elements=${snapshot.elements.size} rect=${snapshot.contentRect}")
            }

            for (pageIndex in 0 until totalPages) {
                // 串行访问 PdfRenderer，避免与预览渲染并发冲突
                val pageBitmap = rendererMutex.withLock {
                    val originalPage = renderer.openPage(pageIndex)
                    try {
                        val width = originalPage.width
                        val height = originalPage.height
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        originalPage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        bitmap
                    } finally {
                        originalPage.close()
                    }
                }
                val width = pageBitmap.width
                val height = pageBitmap.height

                // 如果有编辑内容，合并到页面上
                val snapshot = pageEditSnapshots[pageIndex]
                if (snapshot != null && snapshot.elements.isNotEmpty()) {
                    Log.d(
                        TAG,
                        "yyy createEditedPdf/apply page=$pageIndex elements=${snapshot.elements.size} " +
                            "stamp=${snapshot.elements.filterIsInstance<PdfEditCanvasView.StampElement>().size} " +
                            "path=${snapshot.elements.filterIsInstance<PdfEditCanvasView.PathElement>().size} " +
                            "text=${snapshot.elements.filterIsInstance<PdfEditCanvasView.TextElement>().size} " +
                            "textRemoval=${snapshot.elements.filterIsInstance<PdfEditCanvasView.TextRemovalElement>().size}"
                    )
                    applySnapshotToBitmap(pageBitmap, snapshot)
                } else {
                    Log.d(TAG, "yyy createEditedPdf/no_edits page=$pageIndex")
                }

                // 创建 PDF 页面
                val pageInfo = PdfDocument.PageInfo.Builder(width, height, pageIndex + 1).create()
                val pdfPage = pdfDocument.startPage(pageInfo)
                pdfPage.canvas.drawBitmap(pageBitmap, 0f, 0f, null)
                pdfDocument.finishPage(pdfPage)

                // 回收位图资源
                pageBitmap.recycle()
            }

            // 保存到文件
            val outputDir = File(cacheDir, "pdf_edit")
            if (!outputDir.exists()) outputDir.mkdirs()

            val timestamp = System.currentTimeMillis()
            val outputFile = File(outputDir, "edited_${timestamp}.pdf")

            FileOutputStream(outputFile).use { out ->
                pdfDocument.writeTo(out)
            }
            pdfDocument.close()

            Log.d(TAG, "yyy createEditedPdf/success path=${outputFile.absolutePath} size=${outputFile.length()}")
            outputFile
        } catch (e: Exception) {
            Log.e(TAG, "yyy createEditedPdf/error ${e.message}", e)
            null
        }
    }

    private fun renderSnapshotToBitmap(snapshot: PageEditSnapshot?): Bitmap? {
        if (snapshot == null || snapshot.elements.isEmpty()) return null

        val width = snapshot.width.coerceAtLeast(1)
        val height = snapshot.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        snapshot.elements.forEach { element ->
            when (element) {
                is PdfEditCanvasView.PathElement -> {
                    canvas.drawPath(element.path, element.paint)
                }
                is PdfEditCanvasView.TextElement -> {
                    val paint = Paint().apply {
                        isAntiAlias = true
                        color = element.color
                        textSize = element.size
                    }
                    canvas.drawText(element.text, element.x, element.y, paint)
                }
                is PdfEditCanvasView.StampElement -> {
                    element.bitmap?.let { stampBitmap ->
                        val width = stampBitmap.width * element.scale
                        val height = stampBitmap.height * element.scale
                        val centerX = element.x + width / 2f
                        val centerY = element.y + height / 2f
                        val destRect = RectF(
                            -width / 2f,
                            -height / 2f,
                            width / 2f,
                            height / 2f
                        )
                        canvas.save()
                        canvas.translate(centerX, centerY)
                        canvas.rotate(element.rotation)
                        canvas.drawBitmap(
                            stampBitmap,
                            null,
                            destRect,
                            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                isDither = true
                            }
                        )
                        canvas.restore()
                    }
                }
                is PdfEditCanvasView.TextRemovalElement -> {
                    val paint = Paint().apply {
                        isAntiAlias = true
                        style = Paint.Style.FILL
                        color = element.fillColor
                    }
                    canvas.drawRect(element.rect, paint)
                }
            }
        }

        return bitmap
    }

    override fun onBackPressed() {
        val hasCurrentEdits = binding.editCanvas.hasContent()
        val hasSnapshotEdits = pageEditSnapshots.any { it.value.elements.isNotEmpty() }
        if (hasCurrentEdits || hasSnapshotEdits) {
            ConfirmDialogs.showDiscardChanges(this) {
                super.onBackPressed()
            }
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        val observer = binding.root.viewTreeObserver
        if (observer.isAlive) {
            observer.removeOnGlobalLayoutListener(keyboardLayoutListener)
        }
        pageSettleJob?.cancel()
        renderJob?.cancel()
        ocrJob?.cancel()
        reOcrJob?.cancel()
        flattenJob?.cancel()
        swipeHintAutoHideJob?.cancel()
        dismissWatermarkLoadingDialog()
        binding.ivPdfPage.removeJavascriptInterface("android")
        binding.ivPdfPage.loadUrl("about:blank")
        binding.ivPdfPage.stopLoading()
        binding.ivPdfPage.destroy()
        super.onDestroy()
        currentPage?.close()
        pdfRenderer?.close()
        currentPageBitmap?.let {
            if (!it.isRecycled) {
                it.recycle()
            }
        }
        currentPageBitmap = null
        currentPageBitmapPageIndex = -1
        pageTextRegions.clear()
        pageDeletedRegions.clear()
        clearFlattenCache("on_destroy")
        pageEditRevision.clear()
        dirtyPages.clear()
        textRemovalProcessor.close()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            textOverlayCoordinator.handleOutsideTouch(ev)
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun parsePageMetrics(metricsJson: String?): PdfPageMetrics? {
        if (metricsJson.isNullOrBlank()) return null
        return runCatching {
            val obj = JSONObject(metricsJson)
            PdfPageMetrics(
                left = obj.optDouble("left", 0.0).toFloat(),
                top = obj.optDouble("top", 0.0).toFloat(),
                width = obj.optDouble("width", 0.0).toFloat(),
                height = obj.optDouble("height", 0.0).toFloat(),
                pdfWidth = obj.optDouble("pdfWidth", 0.0).toFloat(),
                pdfHeight = obj.optDouble("pdfHeight", 0.0).toFloat(),
                viewerWidth = obj.optDouble("viewerWidth", 0.0).toFloat(),
                viewerHeight = obj.optDouble("viewerHeight", 0.0).toFloat()
            )
        }.getOrNull()
    }

    private fun computeRectFromMetrics(metrics: PdfPageMetrics?): RectF? {
        val containerWidth = binding.editCanvas.width
            .takeIf { it > 0 }
            ?: binding.editCanvasContainer.width
        val containerHeight = binding.editCanvas.height
            .takeIf { it > 0 }
            ?: binding.editCanvasContainer.height
        if (containerWidth <= 0 || containerHeight <= 0) {
            return null
        }
        if (metrics == null || metrics.width <= 0f || metrics.height <= 0f || metrics.viewerWidth <= 0f || metrics.viewerHeight <= 0f) {
            return null
        }

        val scaleX = containerWidth.toFloat() / metrics.viewerWidth
        val scaleY = containerHeight.toFloat() / metrics.viewerHeight
        val left = metrics.left * scaleX
        val top = metrics.top * scaleY
        val right = left + metrics.width * scaleX
        val bottom = top + metrics.height * scaleY
        if (right <= left || bottom <= top) {
            return null
        }
        return RectF(left, top, right, bottom)
    }

    private fun getCurrentPageContentRect(): RectF? {
        if (isViewerScrolling) {
            return null
        }
        val containerWidth = binding.editCanvas.width
            .takeIf { it > 0 }
            ?: binding.editCanvasContainer.width
        val containerHeight = binding.editCanvas.height
            .takeIf { it > 0 }
            ?: binding.editCanvasContainer.height
        if (containerWidth <= 0 || containerHeight <= 0) {
            return null
        }

        val metricsRect = computeRectFromMetrics(currentPageMetrics?.takeIf { settledPageIndex == currentPageIndex })
        if (metricsRect != null) {
            return metricsRect
        }

        if (settledPageIndex == currentPageIndex) {
            requestCurrentViewerMetrics()
        }
        val bitmap = currentPageBitmap?.takeIf { currentPageBitmapPageIndex == currentPageIndex } ?: return null
        return calculateAspectFitRect(
            containerWidth = containerWidth,
            containerHeight = containerHeight,
            contentWidth = bitmap.width,
            contentHeight = bitmap.height
        )
    }

    private fun calculateAspectFitRect(
        containerWidth: Int,
        containerHeight: Int,
        contentWidth: Int,
        contentHeight: Int
    ): RectF? {
        if (containerWidth <= 0 || containerHeight <= 0 || contentWidth <= 0 || contentHeight <= 0) {
            return null
        }
        val scale = minOf(
            containerWidth.toFloat() / contentWidth.toFloat(),
            containerHeight.toFloat() / contentHeight.toFloat()
        )
        val displayWidth = contentWidth * scale
        val displayHeight = contentHeight * scale
        val left = (containerWidth - displayWidth) / 2f
        val top = (containerHeight - displayHeight) / 2f
        return RectF(left, top, left + displayWidth, top + displayHeight)
    }

    private fun requestCurrentViewerMetrics() {
        binding.ivPdfPage.evaluateJavascript(
            "javascript:if(window.getCurrentPageMetrics) window.getCurrentPageMetrics();",
            null
        )
    }
}
