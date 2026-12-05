package com.example.lumiscan.ui.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import android.annotation.SuppressLint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.signature.ObjectKey
import com.github.barteksc.pdfviewer.listener.OnErrorListener
import com.github.barteksc.pdfviewer.listener.OnLoadCompleteListener
import com.github.barteksc.pdfviewer.listener.OnPageChangeListener
import com.google.android.material.tabs.TabLayout
import com.example.lumiscan.R
import com.example.lumiscan.databinding.ActivityDocumentDetailBinding
import androidx.lifecycle.lifecycleScope
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import com.example.lumiscan.core.manager.DocumentImageProvider
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.data.remote.CloudOcrService
import com.example.lumiscan.data.repository.DocumentFormatsRepository
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.data.repository.ExportRepository
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.service.LocalOfficePreviewService
import com.example.lumiscan.data.service.OfficeToImageService
import com.example.lumiscan.data.service.OfficeToPdfService
import com.example.lumiscan.data.service.PaginatedDocxGenerator
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.ui.dialog.VipUpgradeDialog
import com.example.lumiscan.data.service.PdfService
import com.example.lumiscan.data.remote.dto.ConvertDto
import com.example.lumiscan.ui.word.repository.WordPaginatedRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import kotlinx.coroutines.delay
import com.example.lumiscan.analytics.events.PageEvents
import com.example.lumiscan.analytics.events.DocEvents
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.data.local.database.entity.PageEntity
import com.example.lumiscan.domain.model.PageUpdateItem
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayList
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull

import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.lumiscan.ui.activity.documentdetail.DocumentDetailFormatCacheHelper
import com.example.lumiscan.ui.activity.documentdetail.DocumentDetailFormatDownloadHelper
import com.example.lumiscan.ui.activity.documentdetail.DocumentDetailFormatStorageHelper
import com.example.lumiscan.ui.activity.documentdetail.DocumentDetailTabUiController
import com.example.lumiscan.ui.adapter.ThumbnailAdapter
import com.example.lumiscan.ui.viewmodel.DocumentDetailViewModel
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.example.lumiscan.ui.word.compose.WordPaginatedPreviewScreen
import com.example.lumiscan.ui.word.compose.WordPageCommand

/**
 * 文档详情页 - 展示单个文档的信息与操作入口
 */
class DocumentDetailActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "DocumentDetailActivity"
        private val processingDocumentIds =
            Collections.synchronizedSet(mutableSetOf<String>())
        const val EXTRA_DOCUMENT_ID = "extra_document_id"
        const val EXTRA_DOCUMENT_TITLE = "extra_document_title"
        const val EXTRA_DOCUMENT_DATE = "extra_document_date"
        const val EXTRA_DOCUMENT_TIME = "extra_document_time"
        const val EXTRA_DOCUMENT_SIZE = "extra_document_size"
        const val EXTRA_DOCUMENT_PAGE_COUNT = "extra_document_page_count"
        const val EXTRA_DOCUMENT_PREVIEW_IMAGES = "extra_document_preview_images"
        const val EXTRA_DOCUMENT_IS_FAVORITE = "extra_document_is_favorite"
        const val EXTRA_DOC_TYPE = "extra_doc_type"  // 文档类型: image, word, excel, pdf
        const val EXTRA_FROM_SCAN = "extra_from_scan"  // 是否从扫描进入（新创建的文档）
        const val EXTRA_NEED_ENHANCE = "extra_need_enhance"  // 是否需要后台增强处理
        const val EXTRA_PENDING_HANDWRITING_REMOVAL = "extra_pending_handwriting_removal"  // 是否需要后台手写擦除处理
        const val EXTRA_ORIGINAL_IMAGE_PATHS = "extra_original_image_paths"  // 待处理的原图路径列表
        const val EXTRA_PDF_EDIT_ENTRY_MODE = "extra_pdf_edit_entry_mode"
        const val EXTRA_INITIAL_TAB_INDEX = "extra_initial_tab_index"
        const val PDF_EDIT_ENTRY_MODE_EDIT = "edit"
        const val PDF_EDIT_ENTRY_MODE_CONTENT_EDIT = "content_edit"

        fun createIntent(
            context: Context,
            id: String,
            title: String,
            date: String,
            time: String,
            size: String,
            pageCount: Int,
            previewImages: List<String>,
            isFavorite: Boolean = false,
            docType: String? = null,
            fromScan: Boolean = false
        ): Intent = Intent(context, DocumentDetailActivity::class.java).apply {
            putExtra(EXTRA_DOCUMENT_ID, id)
            putExtra(EXTRA_DOCUMENT_TITLE, title)
            putExtra(EXTRA_DOCUMENT_DATE, date)
            putExtra(EXTRA_DOCUMENT_TIME, time)
            putExtra(EXTRA_DOCUMENT_SIZE, size)
            putExtra(EXTRA_DOCUMENT_PAGE_COUNT, pageCount)
            putExtra(EXTRA_DOCUMENT_IS_FAVORITE, isFavorite)
            putExtra(EXTRA_DOC_TYPE, docType)
            putExtra(EXTRA_FROM_SCAN, fromScan)
            putStringArrayListExtra(
                EXTRA_DOCUMENT_PREVIEW_IMAGES,
                ArrayList(previewImages)
            )
        }
    }

    private data class LocalDocumentSnapshot(
        val cloudId: String?,
        val isFavorite: Boolean,
        val pages: List<PageEntity>,
        val hasPendingChanges: Boolean
    )

    private data class EnhanceResult(
        val path: String,
        val shouldRetry: Boolean
    )

    private lateinit var binding: ActivityDocumentDetailBinding
    private val tabUiController by lazy { DocumentDetailTabUiController(binding) }
    private lateinit var viewModel: DocumentDetailViewModel
    private lateinit var documentRepository: DocumentRepository
    private lateinit var recentDocumentStore: RecentDocumentStore
    private lateinit var pdfService: PdfService
    private lateinit var cloudScanService: CloudScanService
    private val exportRepository by lazy { ExportRepository(this) }
    private val documentFormatsRepository by lazy { DocumentFormatsRepository(this) }
    private val convertApi by lazy { RetrofitClient.getInstance().convertApi }
    private val ossManager by lazy { OSSManager.getInstance(this) }
    private val imageProvider by lazy { DocumentImageProvider.getInstance(this) }
    private val localOfficePreviewService by lazy { LocalOfficePreviewService(this) }
    private val wordPaginatedRepository by lazy { WordPaginatedRepository(this) }
    private val officeToImageService by lazy { OfficeToImageService.getInstance(this) }
    private val officeToPdfService by lazy { OfficeToPdfService.getInstance(this) }
    private val appDatabase by lazy { com.example.lumiscan.data.local.database.AppDatabase.getDatabase(this) }
    private val documentDao by lazy { appDatabase.documentDao() }
    private val fileUploadManager by lazy { com.example.lumiscan.core.manager.FileUploadManager.getInstance(this) }

    private var documentId: String = ""
    private var documentTitle: String = ""
    private var documentDate: String = ""
    private var documentTime: String = ""
    private var documentSize: String = ""
    private var pageCount: Int = 0
    private var previewImages: MutableList<String> = mutableListOf()
    // 原图路径列表（用于PDF/Word/Excel生成，保持高分辨率）
    private var fullResolutionImages: MutableList<String> = mutableListOf()
    // 本地数据库页面原图路径快照（用于导出时保留本地编辑结果）
    private var localExportImages: MutableList<String> = mutableListOf()
    // 每个页面对应的云端 ID（与 previewImages 索引一一对应），用于页面管理的云端同步
    private var pageCloudIds: MutableList<Long?> = mutableListOf()
    private var isFavorite: Boolean = false
    private var docType: String? = null  // 文档类型: image, word, excel, pdf
    private var pdfEditEntryMode: String? = null
    private var isFromScan: Boolean = false  // 是否从扫描进入（新创建的文档）

    // 原图相关（用于手写擦除类型文档）
    private var originalImages: MutableList<String> = mutableListOf()
    private var isShowingOriginal: Boolean = false
    private var needEnhance: Boolean = false  // 是否需要后台增强处理
    private var isEnhancing: Boolean = false  // 是否正在增强处理中
    private var pendingHandwritingRemoval: Boolean = false  // 是否需要后台手写擦除处理
    private var originalImagePaths: MutableList<String> = mutableListOf()  // 待手写擦除的原图路径
    private var isPreviewOnly: Boolean = false  // 仅预览模式（用户取消登录时）
    private lateinit var thumbnailAdapter: ThumbnailAdapter
    private var currentPreviewIndex = 0

    // 图片预览区滑动手势检测器
    private lateinit var imageSwipeGestureDetector: GestureDetector

    // PDF相关状态
    private var currentPdfFile: File? = null
    private var isPdfLoading = false
    private var currentTabIndex = 0
    private var initialDocumentTabIndex: Int? = null
    private var loadedPdfWebViewPath: String? = null  // 当前WebView中已加载的PDF路径，用于避免重复加载
    private var pendingPdfImagePreview = false
    private var pendingPdfWordPreview = false
    private var pendingPdfExcelPreview = false

    // Word/Excel相关状态
    private var currentWordFile: File? = null
    private var currentWordPreviewUrl: String? = null  // Word在线预览URL缓存
    private var currentExcelFile: File? = null
    private var isWordLoading = false
    private var isExcelLoading = false
    private var isRemoteLoading = false
    private var isPdfGenerating = false
    private var isWordImageConverting = false
    private var isExcelImageConverting = false
    private var isPdfImageConverting = false  // PDF类型文档转图片中
    private var isPdfToWordConverting = false  // PDF类型文档转Word中
    private var isPdfToExcelConverting = false  // PDF类型文档转Excel中
    private val wordPageCommands = MutableSharedFlow<WordPageCommand>(extraBufferCapacity = 1)
    private var wordCurrentPage = 1
    private var wordTotalPages = 1
    private var isProcessingLocked = false
    private var isAwaitingProcessingRefresh = false
    @Volatile
    private var isUiActive = true
    private val processingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var processingMonitorJob: Job? = null
    private var pendingPreviewSigningJob: Job? = null

    private val wordPdfImageCacheDir by lazy { File(cacheDir, "word_pdf_images").apply { mkdirs() } }

    // 持久化目录（使用 filesDir 而非 cacheDir，避免被系统清理）
    private val pdfCacheDir by lazy { File(filesDir, "pdf_files").apply { mkdirs() } }
    private val wordCacheDir by lazy { File(filesDir, "word_files").apply { mkdirs() } }
    private val excelCacheDir by lazy { File(filesDir, "excel_files").apply { mkdirs() } }
    private val formatCacheHelper by lazy {
        DocumentDetailFormatCacheHelper(
            tag = TAG,
            documentIdProvider = { documentId },
            documentTitleProvider = { documentTitle },
            previewImagesProvider = { previewImages },
            fullResolutionImagesProvider = { fullResolutionImages },
            pdfCacheDir = pdfCacheDir,
            wordCacheDir = wordCacheDir,
            excelCacheDir = excelCacheDir
        )
    }
    private val formatStorageHelper by lazy {
        DocumentDetailFormatStorageHelper(
            tag = TAG,
            documentDao = documentDao,
            documentIdProvider = { documentId }
        )
    }
    private val formatDownloadHelper by lazy {
        DocumentDetailFormatDownloadHelper(
            tag = TAG,
            signUrl = { url -> ossManager.generateSignedUrlWithAutoRefresh(url) }
        )
    }

    // 标记图片已编辑，需要重新生成格式文件（跳过云端缓存）
    private var needRegenerateFormats = false
    // PDF独立失效标记：true时禁止复用内存/磁盘/数据库/云端PDF缓存，必须从最新图片重建
    private var needRegeneratePdf = false
    // Word编辑后需要重新从后端转换PDF（跳过云端PDF缓存，强制Word→PDF转换）
    private var wordEditedNeedsPdfRefresh = false
    private var pendingContinueScanRemoteTabIndex: Int? = null


    // 清除本地缓存（Activity级别），配合 ViewModel.clearDocumentCache() 使用
    private fun clearLocalFormatCache() {
        currentPdfFile = null
        viewModel.currentPdfFile = null
        currentWordFile = null
        currentExcelFile = null
        loadedPdfWebViewPath = null
        // 标记需要重新生成，跳过云端缓存
        needRegenerateFormats = true
        needRegeneratePdf = true
        wordEditedNeedsPdfRefresh = false
        // 重置预加载标志，允许重新触发预加载
        hasStartedPreload = false

        // 同时删除磁盘上的缓存文件，确保Tab切换时不会使用旧缓存
        deleteDiskFormatCaches()

        // 清理数据库中的格式文件路径，避免继续使用旧的缓存文件
        if (documentId.isNotBlank()) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    documentDao.clearFormatUrls(documentId)
                } catch (e: Exception) {
                    Log.e(TAG, "🗑️ [clearLocalFormatCache] 清除数据库格式缓存失败: ${e.message}", e)
                }
            }
        }

        Log.d(TAG, "🗑️ [clearLocalFormatCache] 已清除Activity级别的格式文件缓存，needRegenerateFormats=true, needRegeneratePdf=true")
    }

    private fun markPendingRegenerate(reason: String, oldPageCount: Int) {
        // 已移除预生成机制，格式文件在用户切换 Tab 时按需生成
    }

    private fun consumePendingRegenerateIfNeeded() {
        // 已移除预生成机制
    }

    /**
     * 删除磁盘上的格式文件缓存
     * 用于图片编辑后，确保不会使用旧的PDF/Word/Excel缓存
     */
    private fun deleteDiskFormatCaches() {
        try {
            val pdfCacheKey = generateCacheKey("pdf")
            val wordCacheKey = generateCacheKey("docx")
            val excelCacheKey = generateCacheKey("xlsx")

            val pdfFile = File(pdfCacheDir, pdfCacheKey)
            val wordFile = File(wordCacheDir, wordCacheKey)
            val excelFile = File(excelCacheDir, excelCacheKey)

            if (pdfFile.exists()) {
                pdfFile.delete()
                Log.d(TAG, "🗑️ [deleteDiskFormatCaches] 已删除PDF缓存: ${pdfFile.absolutePath}")
            }
            if (wordFile.exists()) {
                wordFile.delete()
                Log.d(TAG, "🗑️ [deleteDiskFormatCaches] 已删除Word缓存: ${wordFile.absolutePath}")
            }
            if (excelFile.exists()) {
                excelFile.delete()
                Log.d(TAG, "🗑️ [deleteDiskFormatCaches] 已删除Excel缓存: ${excelFile.absolutePath}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "删除磁盘格式缓存失败: ${e.message}", e)
        }
    }

    // 预加载状态标记，避免重复预加载
    private var hasStartedPreload = false
    private var isPreloadingPdf = false
    private var isPreloadingWord = false
    private var isPreloadingExcel = false

    /**
     * 后台预加载PDF/Word/Excel，实现Tab秒切换
     * 策略：
     * - PDF：优先加载已存在的缓存，如果没有则后台生成（免费）
     * - Word/Excel：只加载已存在的缓存，不自动生成（付费接口）
     */
    private fun preloadFormatsInBackground() {
        // 已移除预加载机制，PDF/Word/Excel 在用户切换 Tab 时按需生成，避免资源浪费
    }

    /**
     * 预加载PDF：优先从缓存/云端加载，如果没有则后台生成
     */
    private suspend fun preloadPdf() {
        if (isPreloadingPdf || isPdfLoading) return
        isPreloadingPdf = true

        try {
            Log.d(TAG, "📄 [preloadPdf] 开始预加载PDF...")

            // 1. 检查内存缓存
            if (currentPdfFile != null && currentPdfFile!!.exists() && currentPdfFile!!.length() > 0) {
                Log.d(TAG, "📄 [preloadPdf] PDF已在内存缓存中")
                return
            }

            // 2. 检查磁盘缓存
            val cachedPdf = getCachedPdfFile()
            if (cachedPdf != null) {
                Log.d(TAG, "📄 [preloadPdf] 从磁盘缓存加载PDF: ${cachedPdf.absolutePath}")
                currentPdfFile = cachedPdf
                viewModel.currentPdfFile = cachedPdf
                return
            }

            // 3. 检查数据库缓存路径
            val savedPath = getCachedFormatUrl("pdf")
            if (savedPath != null) {
                val savedFile = File(savedPath)
                if (savedFile.exists() && savedFile.length() > 0) {
                    Log.d(TAG, "📄 [preloadPdf] 从数据库缓存路径加载PDF: ${savedFile.absolutePath}")
                    currentPdfFile = savedFile
                    viewModel.currentPdfFile = savedFile
                    return
                }
            }

            // 4. 如果已登录，尝试从云端下载
            if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                val cloudId = getDocumentCloudId()
                if (cloudId != null) {
                    val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "pdf")
                    if (!cloudUrl.isNullOrEmpty()) {
                        Log.d(TAG, "📄 [preloadPdf] 从云端下载PDF...")
                        val downloadedFile = exportRepository.downloadFormatFromCloud(
                            downloadUrl = cloudUrl,
                            formatType = "pdf",
                            documentId = cloudId,
                            targetDir = pdfCacheDir
                        )
                        if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                            Log.d(TAG, "📄 [preloadPdf] 云端下载成功: ${downloadedFile.absolutePath}")
                            val cacheKey = generateCacheKey("pdf")
                            val cachedFile = File(pdfCacheDir, cacheKey)
                            try {
                                if (downloadedFile.absolutePath != cachedFile.absolutePath) {
                                    downloadedFile.copyTo(cachedFile, overwrite = true)
                                    downloadedFile.delete()
                                }
                                currentPdfFile = cachedFile
                                viewModel.currentPdfFile = cachedFile
                                saveFormatUrlToDatabase("pdf", cachedFile.absolutePath)
                            } catch (e: Exception) {
                                currentPdfFile = downloadedFile
                                viewModel.currentPdfFile = downloadedFile
                                saveFormatUrlToDatabase("pdf", downloadedFile.absolutePath)
                            }
                            return
                        }
                    }
                }
            }

            // 5. 没有现成的PDF，在后台生成（免费）
            Log.d(TAG, "📄 [preloadPdf] 云端无PDF，后台生成...")
            generatePdfInBackground()

        } catch (e: Exception) {
            Log.e(TAG, "📄 [preloadPdf] 预加载失败: ${e.message}", e)
        } finally {
            isPreloadingPdf = false
        }
    }

    /**
     * 后台生成PDF（不显示loading，静默生成）
     */
    private suspend fun generatePdfInBackground() {
        if (isPdfGenerating) {
            Log.d(TAG, "📄 [generatePdfInBackground] 正在生成PDF，跳过重复触发")
            return
        }
        isPdfGenerating = true
        try {
            val highResImages = getHighResolutionImages()
            if (highResImages.isEmpty()) {
                Log.d(TAG, "📄 [generatePdfInBackground] 无可用图片，跳过生成")
                return
            }

            Log.d(TAG, "📄 [generatePdfInBackground] 开始后台生成PDF，共${highResImages.size}张图片")

            // 对私有 OSS URL 进行签名，确保能正常下载（与 Word/Excel 流程一致）
            val signedImages = ensureSignedImages(highResImages)

            // 使用 OpenPDF 生成带可编辑文本层的 PDF
            val result = withContext(Dispatchers.IO) {
                pdfService.generatePdfWithEditableOcr(signedImages, documentTitle ?: "document")
            }

            result.onSuccess { pdfFile ->
                if (pdfFile.exists() && pdfFile.length() > 0) {
                    Log.d(TAG, "📄 [generatePdfInBackground] PDF生成成功: ${pdfFile.absolutePath}")

                    // 保存到标准缓存位置
                    val cacheKey = generateCacheKey("pdf")
                    val cachedFile = File(pdfCacheDir, cacheKey)
                    try {
                        if (pdfFile.absolutePath != cachedFile.absolutePath) {
                            pdfFile.copyTo(cachedFile, overwrite = true)
                        }
                        currentPdfFile = cachedFile
                        viewModel.currentPdfFile = cachedFile
                        saveFormatUrlToDatabase("pdf", cachedFile.absolutePath)
                    } catch (e: Exception) {
                        currentPdfFile = pdfFile
                        viewModel.currentPdfFile = pdfFile
                        saveFormatUrlToDatabase("pdf", pdfFile.absolutePath)
                    }
                    needRegeneratePdf = false

                    // 后台上传到云端（如果已登录）
                    if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                        uploadFormatToCloudInBackground("pdf", currentPdfFile!!)
                    }

                    if (currentTabIndex == 1 && isUiActive && currentPdfFile != null) {
                        lifecycleScope.launch(Dispatchers.Main) {
                            showPdfView(currentPdfFile!!)
                        }
                    }
                } else {
                    Log.w(TAG, "📄 [generatePdfInBackground] PDF文件无效")
                }
            }.onFailure { error ->
                Log.w(TAG, "📄 [generatePdfInBackground] PDF生成失败: ${error.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "📄 [generatePdfInBackground] 生成异常: ${e.message}", e)
        } finally {
            isPdfGenerating = false
        }
    }

    /**
     * 预加载Word：只加载已存在的缓存，不自动生成（付费接口）
     */
    private suspend fun preloadWordIfExists() {
        if (isPreloadingWord || isWordLoading) return
        isPreloadingWord = true

        try {
            Log.d(TAG, "📝 [preloadWord] 开始预加载Word...")

            // 1. 检查内存缓存
            if (currentWordFile != null && currentWordFile!!.exists() && currentWordFile!!.length() > 0) {
                Log.d(TAG, "📝 [preloadWord] Word已在内存缓存中")
                return
            }

            // 2. 检查磁盘缓存
            val cachedWord = getCachedWordFile()
            if (cachedWord != null) {
                Log.d(TAG, "📝 [preloadWord] 从磁盘缓存加载Word: ${cachedWord.absolutePath}")
                currentWordFile = cachedWord
                return
            }

            // 3. 检查数据库缓存路径
            val savedPath = getCachedFormatUrl("word")
            if (savedPath != null) {
                val savedFile = File(savedPath)
                if (savedFile.exists() && savedFile.length() > 0) {
                    Log.d(TAG, "📝 [preloadWord] 从数据库缓存路径加载Word: ${savedFile.absolutePath}")
                    currentWordFile = savedFile
                    return
                }
            }

            // 4. 如果已登录，尝试从云端下载（只下载已有的，不生成）
            if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                val cloudId = getDocumentCloudId()
                if (cloudId != null) {
                    val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "word")
                    if (!cloudUrl.isNullOrEmpty()) {
                        Log.d(TAG, "📝 [preloadWord] 从云端下载Word...")
                        val downloadedFile = exportRepository.downloadFormatFromCloud(
                            downloadUrl = cloudUrl,
                            formatType = "word",
                            documentId = cloudId,
                            targetDir = wordCacheDir
                        )
                        if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                            Log.d(TAG, "📝 [preloadWord] 云端下载成功: ${downloadedFile.absolutePath}")
                            currentWordFile = downloadedFile
                            saveFormatUrlToDatabase("word", downloadedFile.absolutePath)
                            return
                        }
                    }
                }
            }

            // 不自动生成Word（付费接口），等用户点击Tab时再生成
            Log.d(TAG, "📝 [preloadWord] 无现成Word文件，等待用户点击Tab时生成")

        } catch (e: Exception) {
            Log.e(TAG, "📝 [preloadWord] 预加载失败: ${e.message}", e)
        } finally {
            isPreloadingWord = false
        }
    }

    /**
     * 预加载Excel：只加载已存在的缓存，不自动生成（付费接口）
     */
    private suspend fun preloadExcelIfExists() {
        if (isPreloadingExcel || isExcelLoading) return
        isPreloadingExcel = true

        try {
            Log.d(TAG, "📊 [preloadExcel] 开始预加载Excel...")

            // 1. 检查内存缓存
            if (currentExcelFile != null && currentExcelFile!!.exists() && currentExcelFile!!.length() > 0) {
                Log.d(TAG, "📊 [preloadExcel] Excel已在内存缓存中")
                return
            }

            // 2. 检查磁盘缓存
            val cachedExcel = getCachedExcelFile()
            if (cachedExcel != null) {
                Log.d(TAG, "📊 [preloadExcel] 从磁盘缓存加载Excel: ${cachedExcel.absolutePath}")
                currentExcelFile = cachedExcel
                return
            }

            // 3. 检查数据库缓存路径
            val savedPath = getCachedFormatUrl("excel")
            if (savedPath != null) {
                val savedFile = File(savedPath)
                if (savedFile.exists() && savedFile.length() > 0) {
                    Log.d(TAG, "📊 [preloadExcel] 从数据库缓存路径加载Excel: ${savedFile.absolutePath}")
                    currentExcelFile = savedFile
                    return
                }
            }

            // 4. 如果已登录，尝试从云端下载（只下载已有的，不生成）
            if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                val cloudId = getDocumentCloudId()
                if (cloudId != null) {
                    val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "excel")
                    if (!cloudUrl.isNullOrEmpty()) {
                        Log.d(TAG, "📊 [preloadExcel] 从云端下载Excel...")
                        val downloadedFile = exportRepository.downloadFormatFromCloud(
                            downloadUrl = cloudUrl,
                            formatType = "excel",
                            documentId = cloudId,
                            targetDir = excelCacheDir
                        )
                        if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                            Log.d(TAG, "📊 [preloadExcel] 云端下载成功: ${downloadedFile.absolutePath}")
                            currentExcelFile = downloadedFile
                            saveFormatUrlToDatabase("excel", downloadedFile.absolutePath)
                            return
                        }
                    }
                }
            }

            // 不自动生成Excel（付费接口），等用户点击Tab时再生成
            Log.d(TAG, "📊 [preloadExcel] 无现成Excel文件，等待用户点击Tab时生成")

        } catch (e: Exception) {
            Log.e(TAG, "📊 [preloadExcel] 预加载失败: ${e.message}", e)
        } finally {
            isPreloadingExcel = false
        }
    }

    /**
     * 后台上传格式文件到云端
     */
    private fun uploadFormatToCloudInBackground(format: String, file: File) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val cloudId = getDocumentCloudId() ?: return@launch
                Log.d(TAG, "☁️ [uploadFormat] 后台上传${format}到云端: ${file.absolutePath}")

                // 使用 exportRepository 上传到云端（内部会处理OSS上传和服务端更新）
                val ossUrl = exportRepository.uploadFormatToCloud(cloudId, format, file)
                if (!ossUrl.isNullOrBlank()) {
                    Log.d(TAG, "☁️ [uploadFormat] ${format}上传成功: $ossUrl")
                } else {
                    Log.w(TAG, "☁️ [uploadFormat] ${format}上传失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "☁️ [uploadFormat] ${format}上传失败: ${e.message}", e)
            }
        }
    }

    // 记录编辑过的图片索引，用于跳过缓存
    private val editedImageIndices = mutableSetOf<Int>()

    // 图片编辑结果处理
    private val editLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        // 无论结果如何，都重置编辑状态标志
        isNavigatingToEditor = false
        binding.btnEditDoc.isEnabled = true

        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.let { data ->
                val editedPath = data.getStringExtra(ImageEditorActivity.RESULT_IMAGE_PATH)
                val editedIndex = data.getIntExtra(ImageEditorActivity.RESULT_IMAGE_INDEX, -1)

                if (!editedPath.isNullOrBlank() && editedIndex >= 0) {
                    // Record edited index for cache skipping
                    editedImageIndices.add(editedIndex)

                    // 同步更新本地图片列表，确保缩略图使用新路径
                    if (editedIndex < previewImages.size) {
                        previewImages[editedIndex] = editedPath
                    }

                    // 同步更新预览区显示（跳过缓存加载新图片）
                    if (currentPreviewIndex == editedIndex) {
                        showPreviewImage(editedPath)
                    }

                    // 重新提交列表给缩略图adapter，同时设置跳过缓存标记
                    if (::thumbnailAdapter.isInitialized) {
                        thumbnailAdapter.setEditedIndices(editedImageIndices)
                        thumbnailAdapter.submitList(previewImages.toList())
                        thumbnailAdapter.setSelectedIndex(currentPreviewIndex)
                    }

                    // 清除Activity级别的格式文件缓存，确保TAB切换时重新生成
                    clearLocalFormatCache()

                    // Update ViewModel (同时会清除ViewModel的缓存和磁盘缓存)
                    viewModel.updateEditedPage(editedIndex, editedPath)
                }
            }
        }
    }

    // 页面管理结果处理
    private val pageManagementLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getParcelableArrayListExtra<PageUpdateItem>(PageManagementActivity.RESULT_PAGES)?.let { newPages ->
                val pageStructureChanged = hasPageStructureChanged(newPages)
                if (!pageStructureChanged) {
                    Log.d(TAG, "🗂️ [pageManagementLauncher] 页面顺序未变化，跳过缓存失效与同步")
                    return@let
                }

                val newPreviewImages = newPages.map { it.thumbPath ?: it.imagePath }
                val newFullImages = newPages.map { it.imagePath }
                val newOriginalImages = newPages.mapNotNull { it.originalImagePath?.takeIf { path -> path.isNotBlank() } }

                // 在内存中算出被删除的 cloudId（不依赖本地 DB）
                val newCloudIdSet = newPages.mapNotNull { it.cloudId }.toSet()
                val deletedCloudIds = pageCloudIds.filterNotNull().filter { it !in newCloudIdSet }

                // 页面顺序/数量变化时，必须让 PDF/Word/Excel 缓存全部失效
                clearLocalFormatCache()

                // 更新内存中的所有页面相关列表
                previewImages.clear()
                previewImages.addAll(newPreviewImages)
                fullResolutionImages.clear()
                fullResolutionImages.addAll(newFullImages)
                localExportImages.clear()
                localExportImages.addAll(newFullImages)
                originalImages.clear()
                originalImages.addAll(newOriginalImages)
                pageCloudIds.clear()
                pageCloudIds.addAll(newPages.map { it.cloudId })
                pageCount = newPages.size
                currentPreviewIndex = currentPreviewIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                renderPreviewImages(previewImages)

                // 清除 formats 缓存，防止退出重进时读到旧缓存
                lifecycleScope.launch(Dispatchers.IO) {
                    documentFormatsRepository.clearCache(documentId)
                }

                // 更新 ViewModel（立即更新 UI 状态，DB + 云端后台同步）
                Log.w("PAGE_TRACE", "【3.页面管理返回】新页数=${newPages.size}, cloudIds=${newPages.map { it.cloudId }}, 被删cloudIds=$deletedCloudIds, pageStructureChanged=$pageStructureChanged")
                viewModel.updatePagesWithItems(newPages, deletedCloudIds)
                showCurrentTabAfterDocumentPagesRefresh()
                showToast("页面已更新")
                checkAndSetupOriginalImageToggle()
            }
        }
    }

    private fun hasPageStructureChanged(newPages: List<PageUpdateItem>): Boolean {
        val currentFingerprints = buildCurrentPageFingerprints()
        val newFingerprints = newPages.map { page ->
            buildPageFingerprint(
                cloudId = page.cloudId,
                originalImagePath = page.originalImagePath,
                imagePath = page.imagePath
            )
        }
        return currentFingerprints != newFingerprints
    }

    private fun buildCurrentPageFingerprints(): List<String> {
        val pageSize = maxOf(
            previewImages.size,
            fullResolutionImages.size,
            originalImages.size,
            pageCloudIds.size
        )
        return (0 until pageSize).map { index ->
            buildPageFingerprint(
                cloudId = pageCloudIds.getOrNull(index),
                originalImagePath = originalImages.getOrNull(index),
                imagePath = fullResolutionImages.getOrNull(index)
                    ?: previewImages.getOrNull(index)
                    ?: ""
            )
        }
    }

    private fun buildPageFingerprint(
        cloudId: Long?,
        originalImagePath: String?,
        imagePath: String
    ): String {
        cloudId?.let { return "cloud:$it" }
        normalizePageFingerprintPath(originalImagePath)?.let { return "original:$it" }
        return "image:${normalizePageFingerprintPath(imagePath).orEmpty()}"
    }

    private fun normalizePageFingerprintPath(path: String?): String? {
        if (path.isNullOrBlank()) return null
        return if (path.startsWith("http", ignoreCase = true)) {
            path.substringBefore('?')
        } else {
            path
        }
    }

    /**
     * 页面管理完成后，强制重新生成PDF/Word/Excel（不依赖旧缓存）
     */
    private fun regenerateFormatsAfterPageUpdate(reason: String, pageCountChanged: Boolean) {
        // 已移除预生成机制，格式文件在用户切换 Tab 时按需生成
    }

    /**
     * 后台生成Word/Excel（不触发预览与加载动画）
     */
    private suspend fun generateOfficeFormatInBackground(format: String) {
        val formatName = if (format == "word") "Word" else "Excel"
        val rawImages = getHighResolutionImages()
        if (rawImages.isEmpty()) {
            Log.d(TAG, "🧩 [generateOfficeFormatInBackground] 无可用图片，跳过生成${formatName}")
            return
        }

        Log.d(TAG, "🧩 [generateOfficeFormatInBackground] 开始后台生成${formatName}，共${rawImages.size}张图片")

        val imagesToConvert = withContext(Dispatchers.IO) {
            rawImages.map { path ->
                if (path.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(path)) {
                    try {
                        ossManager.generateSignedUrlWithAutoRefresh(path)
                    } catch (e: Exception) {
                        Log.e(TAG, "签名${formatName}图片URL失败: ${e.message}")
                        path
                    }
                } else {
                    path
                }
            }
        }

        try {
            val result = if (format == "word") {
                cloudScanService.convertToWord(imagesToConvert)
            } else {
                cloudScanService.convertToExcel(imagesToConvert)
            }

            result.onSuccess { generatedFile ->
                val extension = if (format == "word") "docx" else "xlsx"
                val cacheKey = if (format == "word" && isImageDocType(docType)) {
                    generateWordCacheKeyForImages(getHighResolutionImages())
                } else {
                    generateCacheKey(extension)
                }
                val persistDir = if (format == "word") wordCacheDir else excelCacheDir
                val persistedFile = File(persistDir, cacheKey)

                try {
                    generatedFile.copyTo(persistedFile, overwrite = true)
                    if (generatedFile.absolutePath != persistedFile.absolutePath) {
                        generatedFile.delete()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "保存${formatName}文件失败", e)
                }

                saveFormatUrlToDatabase(format, persistedFile.absolutePath)

                if (format == "word") {
                    currentWordFile = persistedFile
                    if (currentTabIndex == 2 && isUiActive) {
                        lifecycleScope.launch(Dispatchers.Main) {
                            showWordPreview(persistedFile)
                        }
                    }
                } else {
                    currentExcelFile = persistedFile
                    if (currentTabIndex == 3 && isUiActive) {
                        lifecycleScope.launch(Dispatchers.Main) {
                            showExcelPreview(persistedFile)
                        }
                    }
                }

                if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                    uploadFormatToCloudInBackground(format, persistedFile)
                }

                Log.d(TAG, "🧩 [generateOfficeFormatInBackground] ${formatName}生成完成: ${persistedFile.absolutePath}")
            }.onFailure { error ->
                Log.w(TAG, "🧩 [generateOfficeFormatInBackground] ${formatName}生成失败: ${error.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "🧩 [generateOfficeFormatInBackground] ${formatName}生成异常: ${e.message}", e)
        }
    }

    // 继续添加结果处理
    private val continueScanLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val targetTabIndex = currentTabIndex
            val updatedDocumentId = result.data?.getStringExtra(ScanEditorActivity.RESULT_UPDATED_DOCUMENT_ID)
            if (!updatedDocumentId.isNullOrBlank() && updatedDocumentId != documentId) {
                Log.d(TAG, "continueScanLauncher: documentId 更新 $documentId -> $updatedDocumentId")
                documentId = updatedDocumentId
            }
            // 新增页面后，PDF/Word/Excel 缓存必须失效，否则切换到PDF Tab时会复用旧文件
            clearLocalFormatCache()
            lifecycleScope.launch {
                val localPages = withContext(Dispatchers.IO) {
                    appDatabase.pageDao().getPagesByDocumentOnce(documentId)
                }
                if (localPages.isNotEmpty()) {
                    Log.d(TAG, "continueScanLauncher: 使用本地新增页面刷新，pages=${localPages.size}, targetTab=$targetTabIndex")
                    applyLocalPages(localPages)
                    refreshCurrentTabAfterContinueScan(targetTabIndex)
                } else {
                    Log.w(TAG, "continueScanLauncher: 本地页面为空，等待远端刷新 documentId=$documentId")
                    pendingContinueScanRemoteTabIndex = targetTabIndex
                }
                maybeLoadRemoteDocument(forceRefresh = true)
            }
        }
    }

    // Word 在线编辑结果处理
    private val wordEditorLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val modified = result.data?.getBooleanExtra(
                WordEditorActivity.RESULT_DOCUMENT_MODIFIED, false
            ) == true
            if (modified) {
                Log.d(TAG, "wordEditorLauncher: 文档已修改，刷新 Word 预览")
                refreshWordPreviewAfterEdit()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "====== DocumentDetailActivity.onCreate 开始 ======")
        binding = ActivityDocumentDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 埋点：文档详情页浏览
        val docId = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
        PageEvents.trackDocDetail(this, docId)

        viewModel = ViewModelProvider(this)[DocumentDetailViewModel::class.java]

        documentRepository = DocumentRepository(this)
        recentDocumentStore = RecentDocumentStore.getInstance(this)
        pdfService = PdfService(this)
        cloudScanService = CloudScanService(this)

        Log.d(TAG, "onCreate: 调用 setupThumbnailRecyclerView")
        setupThumbnailRecyclerView()
        Log.d(TAG, "onCreate: 调用 bindDocumentData")
        bindDocumentData()
        Log.d(TAG, "onCreate: 调用 signPreviewImagesIfNeeded")
        signPreviewImagesIfNeeded()
        setupListeners()
        applyInitialDocumentTabIfNeeded()
        setupLoadingAnimation()
        setupA4RatioConstraint()
        // 对于新扫描的文档（需要增强处理），跳过远程加载
        // 增强完成后会调用 create-from-files 创建云端文档
        if (isFromScan && needEnhance) {
            Log.d(TAG, "onCreate: 跳过 maybeLoadRemoteDocument - 新扫描文档，等待增强处理完成后同步")
        } else {
            Log.d(TAG, "onCreate: 调用 maybeLoadRemoteDocument")
            maybeLoadRemoteDocument()
        }
        Log.d(TAG, "====== DocumentDetailActivity.onCreate 完成 ======")

        observeViewModel()

        // logic moved to ViewModel
        // if (needEnhance) {
        //    startBackgroundEnhance()
        // }
    }

    private fun observeViewModel() {
        viewModel.uiState.observe(this) { state ->
            // Sync documentId (可能从本地UUID变为云端ID)
            if (state.documentId.isNotBlank() && state.documentId != documentId) {
                Log.d(TAG, "observeViewModel: documentId 更新 $documentId -> ${state.documentId}")
                documentId = state.documentId
            }

            // Sync isFromScan 状态
            if (state.isFromScan != isFromScan) {
                Log.d(TAG, "observeViewModel: isFromScan 更新 $isFromScan -> ${state.isFromScan}")
                isFromScan = state.isFromScan
            }

            // Sync local state - 收藏状态变化时启用动画
            val favoriteChanged = isFavorite != state.isFavorite
            isFavorite = state.isFavorite
            updateFavoriteIcon(animate = favoriteChanged)

            if (state.previewImages != previewImages) {
                Log.w("PAGE_TRACE", "【2.ViewModel观察】previewImages变更: ${previewImages.size} → ${state.previewImages.size}", Throwable("调用栈"))
                previewImages.clear()
                previewImages.addAll(state.previewImages)
                pageCount = previewImages.size
                // renderPreviewImages 内部会检查并签名未签名的URL
                renderPreviewImages(previewImages)
            }

            if (state.fullResolutionImages != fullResolutionImages) {
                fullResolutionImages.clear()
                fullResolutionImages.addAll(state.fullResolutionImages)
            }

            if (state.documentTitle != documentTitle) {
                documentTitle = state.documentTitle
                binding.tvTitle.text = documentTitle
            }

            // Sync loading state
            if (state.isLoading) {
                // 增强过程中保持图片可见，其他loading状态隐藏图片
                val keepImagesVisible = state.isEnhancing && previewImages.isNotEmpty()
                showLoadingState(state.loadingMessage, keepImagesVisible)
            } else if (state.error == null && !isPdfLoading && !isWordLoading && !isExcelLoading) {
                // 隐藏loading，恢复正常显示
                hideLoading()
            }

            // 同步增强状态
            isEnhancing = state.isEnhancing

            // Handle error
            state.error?.let {
                showErrorState(it)
            }
            
            // Sync files
            viewModel.currentPdfFile?.let {
                if (currentPdfFile != it) {
                    currentPdfFile = it
                    // Maybe refresh view?
                    resumePendingPdfPreviewsIfNeeded()
                }
            }
        }
    }

    /**
     * 设置预览区域的A4比例最大高度约束
     * A4纸比例为 210:297 (宽:高)，即高度 = 宽度 * 1.414
     */
    private fun setupA4RatioConstraint() {
        binding.scrollDocument.post {
            val containerWidth = binding.scrollDocument.width
            if (containerWidth > 0) {
                // A4比例: 297/210 ≈ 1.414
                val a4Ratio = 297f / 210f
                val maxHeight = (containerWidth * a4Ratio).toInt()

                // 设置ScrollView的最大高度
                binding.scrollDocument.layoutParams = binding.scrollDocument.layoutParams.apply {
                    height = maxHeight
                }
                binding.scrollDocument.requestLayout()
            }
        }
    }

    private fun bindDocumentData() {
        documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
        documentTitle = intent.getStringExtra(EXTRA_DOCUMENT_TITLE)
            ?: getString(R.string.document_history_sample_filename)
        documentDate = intent.getStringExtra(EXTRA_DOCUMENT_DATE).orEmpty()
        documentTime = intent.getStringExtra(EXTRA_DOCUMENT_TIME).orEmpty()
        documentSize = intent.getStringExtra(EXTRA_DOCUMENT_SIZE).orEmpty()
        pageCount = intent.getIntExtra(EXTRA_DOCUMENT_PAGE_COUNT, 0)
        previewImages = intent.getStringArrayListExtra(EXTRA_DOCUMENT_PREVIEW_IMAGES)
            ?.filter { it.isNotBlank() }
            ?.toMutableList()
            ?: mutableListOf()
        Log.w("PAGE_TRACE", "【1.入口 intent】pageCount=${previewImages.size}, docId=$documentId")
        isFavorite = intent.getBooleanExtra(EXTRA_DOCUMENT_IS_FAVORITE, false)
        docType = intent.getStringExtra(EXTRA_DOC_TYPE)
        pdfEditEntryMode = intent.getStringExtra(EXTRA_PDF_EDIT_ENTRY_MODE)
        isFromScan = intent.getBooleanExtra(EXTRA_FROM_SCAN, false)
        needEnhance = intent.getBooleanExtra(EXTRA_NEED_ENHANCE, false)
        pendingHandwritingRemoval = intent.getBooleanExtra(EXTRA_PENDING_HANDWRITING_REMOVAL, false)
        originalImagePaths = intent.getStringArrayListExtra(EXTRA_ORIGINAL_IMAGE_PATHS)
            ?.filter { it.isNotBlank() }
            ?.toMutableList()
            ?: mutableListOf()
        if (pageCount <= 0 && previewImages.isNotEmpty()) {
            pageCount = previewImages.size
        }

        // Initialize ViewModel (不自动开始增强处理，由下面的登录检查逻辑决定)
        viewModel.initData(
            id = documentId,
            title = documentTitle,
            images = previewImages,
            favorite = isFavorite,
            needEnhance = needEnhance,
            docType = docType,
            fromScan = isFromScan
        )

        binding.tvTitle.text = documentTitle
        updateFavoriteIcon()
        renderPreviewImages(previewImages)
        loadLocalPagesIfAny("init")

        // 如果需要增强处理且有原图路径，检查登录状态
        if (needEnhance && originalImagePaths.isNotEmpty()) {
            checkLoginAndStartProcess()
        }

        // 如果需要手写擦除处理，启动后台处理
        if (pendingHandwritingRemoval && originalImagePaths.isNotEmpty()) {
            startBackgroundHandwritingRemoval()
        }

        syncProcessingLockState()

        // 扫描类文档（PPT/白板/手写板）：仅保留图像和PDF两个TAB
        if (docType in listOf("scan_ppt", "scan_whiteboard", "scan_handwriting")) {
            binding.tabLayout.removeTabAt(3) // 移除Excel
            binding.tabLayout.removeTabAt(2) // 移除Word
        }

        // PDF编辑/PDF改内容入口先进详情页时，默认停在PDF标签。
        val explicitInitialTab = intent.takeIf { it.hasExtra(EXTRA_INITIAL_TAB_INDEX) }
            ?.getIntExtra(EXTRA_INITIAL_TAB_INDEX, 0)
        val initialDocTab = when {
            explicitInitialTab != null -> explicitInitialTab
            pdfEditEntryMode == PDF_EDIT_ENTRY_MODE_EDIT ||
                pdfEditEntryMode == PDF_EDIT_ENTRY_MODE_CONTENT_EDIT -> 1
            docType == "word" -> 2
            docType == "excel" -> 3
            docType == "pdf" -> 1
            else -> null
        }
        initialDocumentTabIndex = initialDocTab
        initialDocTab?.let { applyDocumentTabSelection(it, triggerLoad = false) }
    }

    private fun applyInitialDocumentTabIfNeeded() {
        initialDocumentTabIndex?.let { tabIndex ->
            applyDocumentTabSelection(tabIndex, triggerLoad = true)
        }
    }

    private fun applyDocumentTabSelection(tabIndex: Int, triggerLoad: Boolean) {
        val safeTabIndex = tabIndex.coerceIn(0, binding.tabLayout.tabCount - 1)
        currentTabIndex = safeTabIndex
        binding.ivDocument.isVisible = false
        binding.rvThumbnails.isVisible = false
        binding.bottomBarImage.isVisible = false
        binding.bottomBarDocument.isVisible = true
        binding.tabLayout.post {
            if (binding.tabLayout.selectedTabPosition != safeTabIndex) {
                binding.tabLayout.getTabAt(safeTabIndex)?.select()
            } else if (triggerLoad) {
                handleTabSelection(safeTabIndex)
            }
        }
    }

      private fun setupListeners() = with(binding) {
          btnBack.setOnClickListener { onBackPressed() }
          btnEdit.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              showRenameDialog()
          }
          btnFavorite.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              toggleFavorite()
          }
          btnContinueScan.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              navigateToScanCamera()
          }
          btnEditDoc.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              navigateToImageEditor()
          }
          btnPageManage.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              openPageManagement()
          }
          btnExtractText.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              extractTextFromCurrentImage()
          }
          btnExport.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              // 检查登录状态
              if (!SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                  showLoginDialog {
                      openExportPageWhenReady()
                  }
                  return@setOnClickListener
              }
              openExportPageWhenReady()
          }

        // 文档模式导出按钮（PDF/Word/Excel Tab时显示）
          btnExportDocument.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              exportCurrentDocument()
          }

        // 文档模式功能按钮（PDF/Excel Tab时显示）
          binding.btnContinueScanDoc.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              navigateToScanCamera()
          }
          binding.btnPageManageDoc.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              openPageManagement()
          }
          binding.btnExtractTextDoc.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              extractTextFromCurrentImage()
          }

        // PDF 编辑按钮
          binding.btnEditPdf.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              openPdfEditor()
          }

        // Word 编辑按钮（进入独立的 Word 编辑器页面）
          binding.btnEditWord.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              if (shouldUsePaginatedEditor()) {
                  lifecycleScope.launch {
                      val cloudId = ensureCloudIdForWordEditor()
                      if (cloudId.isNullOrBlank()) {
                          showToast("文档ID异常，无法打开编辑")
                          return@launch
                      }
                      val forceParse = needRegenerateFormats
                      if (forceParse) {
                          val synced = syncWordForEditorIfNeeded(cloudId)
                          if (!synced) return@launch
                      }
                      val intent = WordEditorActivity.createIntent(
                          this@DocumentDetailActivity,
                          cloudId,
                          documentTitle,
                          forceParse
                      )
                      wordEditorLauncher.launch(intent)
                  }
              } else {
                  showToast("请先登录后使用编辑功能")
              }
          }

          // 图片TAB分页按钮
          btnPrevPage.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              showPreviousImage()
          }

          btnNextPage.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              showNextImage()
          }

          // PDF/Word TAB分页按钮
          binding.btnDocPrevPage.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              if (currentTabIndex == 2) {
                  if (wordCurrentPage > 1) {
                      wordPageCommands.tryEmit(WordPageCommand.Prev)
                  }
              } else {
                  binding.pdfWebview.evaluateJavascript("javascript:if(window.prevPage) window.prevPage();", null)
              }
          }

          binding.btnDocNextPage.setOnClickListener {
              if (shouldBlockAction()) return@setOnClickListener
              if (currentTabIndex == 2) {
                  if (wordCurrentPage < wordTotalPages) {
                      wordPageCommands.tryEmit(WordPageCommand.Next)
                  }
              } else {
                  binding.pdfWebview.evaluateJavascript("javascript:if(window.nextPage) window.nextPage();", null)
              }
          }

        // 原图/处理后切换开关（仅手写擦除类型文档显示）
          binding.switchOriginal.setOnCheckedChangeListener(object : com.pianolog.widget.view.SwitchButton.OnCheckedChangeListener {
              override fun onCheckedChanged(button: com.pianolog.widget.view.SwitchButton, checked: Boolean) {
                  if (shouldBlockAction()) {
                      button.setChecked(!checked, false)
                      return
                  }
                  toggleOriginalImage(checked)
              }
          })

        // 图片预览区滑动手势检测（左右滑动切换图片）
        setupImageSwipeGesture()

          tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
              override fun onTabSelected(tab: TabLayout.Tab?) {
                  val position = tab?.position ?: 0
                  val previous = currentTabIndex
                  if (isProcessingLocked && position != previous) {
                      binding.tabLayout.getTabAt(previous)?.select()
                      showToast(getString(R.string.document_processing_wait))
                      return
                  }
                  currentTabIndex = position
                  handleTabSelection(position)
              }

            override fun onTabUnselected(tab: TabLayout.Tab?) = Unit

              override fun onTabReselected(tab: TabLayout.Tab?) {
                  val position = tab?.position ?: 0
                  if (isProcessingLocked && position != currentTabIndex) {
                      showToast(getString(R.string.document_processing_wait))
                      return
                  }
                  handleTabSelection(position)
              }
          })

        // 设置按钮透明度渐变点击效果
        setupAlphaClickEffect()
      }

    /**
     * 设置图片预览区滑动手势检测
     * 左滑切换下一张，右滑切换上一张
     */
    private fun setupImageSwipeGesture() {
        imageSwipeGestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            private val SWIPE_THRESHOLD = 100
            private val SWIPE_VELOCITY_THRESHOLD = 100

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 == null) return false
                val diffX = e2.x - e1.x
                val diffY = e2.y - e1.y

                // 只处理水平滑动（水平位移大于垂直位移）
                if (Math.abs(diffX) > Math.abs(diffY)) {
                    if (Math.abs(diffX) > SWIPE_THRESHOLD && Math.abs(velocityX) > SWIPE_VELOCITY_THRESHOLD) {
                        if (diffX > 0) {
                            // 右滑 -> 上一张
                            showPreviousImage()
                        } else {
                            // 左滑 -> 下一张
                            showNextImage()
                        }
                        return true
                    }
                }
                return false
            }

            override fun onDown(e: MotionEvent): Boolean {
                return true
            }
        })

        binding.ivDocument.setOnTouchListener { view, event ->
            // 只在图片TAB时处理滑动
            if (currentTabIndex == 0 && previewImages.size > 1) {
                imageSwipeGestureDetector.onTouchEvent(event)
                true  // 消费事件，确保能接收完整的触摸序列
            } else {
                false
            }
        }
    }

    /**
     * 设置按钮透明度渐变点击效果
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupAlphaClickEffect() {
        val alphaOnPress = 0.5f
        val alphaOnRelease = 1.0f
        val animDuration = 100L

        val touchListener = View.OnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().alpha(alphaOnPress).setDuration(animDuration).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().alpha(alphaOnRelease).setDuration(animDuration).start()
                }
            }
            false
        }

        // 图像模式按钮
        binding.btnContinueScan.setOnTouchListener(touchListener)
        binding.btnEditDoc.setOnTouchListener(touchListener)
        binding.btnPageManage.setOnTouchListener(touchListener)
        binding.btnExtractText.setOnTouchListener(touchListener)
        binding.btnExport.setOnTouchListener(touchListener)

        // 文档模式按钮
        binding.btnEditWord.setOnTouchListener(touchListener)
        binding.btnContinueScanDoc.setOnTouchListener(touchListener)
        binding.btnPageManageDoc.setOnTouchListener(touchListener)
        binding.btnExtractTextDoc.setOnTouchListener(touchListener)
        binding.btnExportDocument.setOnTouchListener(touchListener)

        // 图片分页控制按钮
        binding.btnPrevPage.setOnTouchListener(touchListener)
        binding.btnNextPage.setOnTouchListener(touchListener)

        // 文档分页控制按钮
        binding.btnDocPrevPage.setOnTouchListener(touchListener)
        binding.btnDocNextPage.setOnTouchListener(touchListener)
    }

    /**
     * 切换到上一张图片
     */
    private fun showPreviousImage() {
        if (previewImages.isEmpty() || currentPreviewIndex <= 0) return

        currentPreviewIndex--
        val path = if (isShowingOriginal && originalImages.isNotEmpty()) {
            originalImages.getOrNull(currentPreviewIndex) ?: previewImages[currentPreviewIndex]
        } else {
            previewImages[currentPreviewIndex]
        }
        showPreviewImage(path)
        thumbnailAdapter.setSelectedIndex(currentPreviewIndex)
        binding.rvThumbnails.smoothScrollToPosition(currentPreviewIndex)
        updateImageIndicator()
    }

    /**
     * 切换到下一张图片
     */
    private fun showNextImage() {
        if (previewImages.isEmpty() || currentPreviewIndex >= previewImages.size - 1) return

        currentPreviewIndex++
        val path = if (isShowingOriginal && originalImages.isNotEmpty()) {
            originalImages.getOrNull(currentPreviewIndex) ?: previewImages[currentPreviewIndex]
        } else {
            previewImages[currentPreviewIndex]
        }
        showPreviewImage(path)
        thumbnailAdapter.setSelectedIndex(currentPreviewIndex)
        binding.rvThumbnails.smoothScrollToPosition(currentPreviewIndex)
        updateImageIndicator()
    }

    /**
     * 初始化加载动画（使用统一的loading.gif）
     */
    private fun setupLoadingAnimation() {
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(binding.ivLoading)
    }

    /**
     * 处理TAB选择
     */
    private fun handleTabSelection(position: Int) {
        // 切换到非图像TAB时，检查登录状态
        if (position != 0 && !SessionManager.isLoggedIn(this)) {
            // 切换回图像TAB
            binding.tabLayout.getTabAt(0)?.select()
            // 显示登录弹窗
            showLoginDialog {
                // 登录成功后切换到目标TAB
                binding.tabLayout.getTabAt(position)?.select()
            }
            return
        }

        // 切换底部栏显示
        updateBottomBarVisibility(position)

        // 控制原图切换开关的显示（只在图片TAB且试卷擦除类型时显示）
        updateOriginalToggleVisibility(position)

        // 控制图片页码指示器的显示（只在图片TAB时显示）
        updateImageIndicatorVisibility(position)

        when (position) {
            0 -> handleImageTabSelection() // 图像
            1 -> handlePdfTabSelection() // PDF
            2 -> handleWordTabSelection() // Word
            3 -> handleExcelTabSelection() // Excel
        }
    }

    /**
     * 更新原图切换开关的显示状态
     * 只在图片TAB（position=0）且文档类型为试卷擦除（handwriting_removal）时显示
     */
    private fun updateOriginalToggleVisibility(tabPosition: Int) {
        tabUiController.updateOriginalToggleVisibility(
            tabPosition = tabPosition,
            docType = docType,
            hasOriginalImages = originalImages.isNotEmpty()
        )
    }

    /**
     * 更新图片页码指示器的显示状态
     * 只在图片TAB（position=0）且有多张图片时显示分页控制
     */
    private fun updateImageIndicatorVisibility(tabPosition: Int) {
        tabUiController.updateImageIndicatorVisibility(
            tabPosition = tabPosition,
            previewImageCount = previewImages.size,
            currentPreviewIndex = currentPreviewIndex
        )
    }

    /**
     * 更新图片页码指示器文本
     * 格式: 当前页/总页数，如 1/9
     */
    private fun updateImageIndicator() {
        tabUiController.updateImageIndicator(
            currentPreviewIndex = currentPreviewIndex,
            previewImageCount = previewImages.size
        )
    }

    /**
     * 处理图片TAB选择
     * 对于Word/Excel/PDF类型的文档，需要转换为图片预览
     */
    private fun handleImageTabSelection() {
        val imagePreviews = filterImagePaths(previewImages)
        if (imagePreviews.isEmpty()) {
            if (docType == "word") {
                convertWordToImagesForPreview()
            } else if (docType == "excel") {
                convertExcelToImagesForPreview()
            } else if (docType == "pdf") {
                convertPdfToImagesForPreview()
            } else {
                showNoContentState("暂无图片信息")
            }
            return
        }

        if (imagePreviews != previewImages) {
            previewImages.clear()
            previewImages.addAll(imagePreviews)
        }
        showImageView()
    }

    /**
     * 显示暂无内容状态
     */
    private fun showNoContentState(message: String) {
        tabUiController.showNoContentState(message)
    }

    /**
     * 根据Tab位置更新底部栏显示
     * 图像模式(0)显示完整操作栏，其他模式只显示导出按钮
     */
    private fun updateBottomBarVisibility(tabPosition: Int) {
        tabUiController.updateBottomBarVisibility(
            tabPosition = tabPosition,
            previewImageCount = previewImages.size
        )
    }

    /**
     * 显示图像视图
     */
    private fun showImageView() {
        if (currentTabIndex != 0) {
            Log.d(TAG, "showImageView: skipped, currentTabIndex=$currentTabIndex")
            return
        }
        tabUiController.showImageView(
            previewImageCount = previewImages.size,
            currentPreviewIndex = currentPreviewIndex
        )

        // 恢复当前预览图片
        if (previewImages.isNotEmpty() && currentPreviewIndex < previewImages.size) {
            showPreviewImage(previewImages[currentPreviewIndex])
        }
    }

    /**
     * 处理PDF TAB选择
     */
    private fun handlePdfTabSelection() {
        Log.d(TAG, "📄 [handlePdfTabSelection] 开始处理PDF TAB, docType=$docType, " +
            "needRegenerateFormats=$needRegenerateFormats, " +
            "needRegeneratePdf=$needRegeneratePdf, " +
            "currentPdfFile=${currentPdfFile?.absolutePath}, " +
            "highResImages=${getHighResolutionImages().size}")

        if (isRemoteLoading && previewImages.isEmpty()) {
            showLoadingState("正在加载PDF文档...")
            return
        }

        if (needRegeneratePdf) {
            Log.d(TAG, "📄 [handlePdfTabSelection] needRegeneratePdf=true，强制从最新图片重建PDF")
            generatePdfAndUpload()
            return
        }

        // Word编辑后需要从后端重新转换PDF（适用于所有docType，包括image类型文档的Word编辑）
        if (wordEditedNeedsPdfRefresh) {
            Log.d(TAG, "📄 [handlePdfTabSelection] wordEditedNeedsPdfRefresh=true，通过后端Word→PDF转换更新PDF")
            loadPdfFromCloudForWordType()
            return
        }

        // 优先检查内存中的文件引用（可能是本次会话中新生成的，不受needRegenerateFormats影响）
        if (currentPdfFile != null && currentPdfFile!!.exists() && currentPdfFile!!.length() > 0) {
            Log.d(TAG, "📄 [handlePdfTabSelection] 使用内存缓存PDF: ${currentPdfFile!!.absolutePath}")
            showPdfView(currentPdfFile!!)
            return
        }

        // 如果图片未编辑，检查磁盘缓存
        if (!needRegenerateFormats) {
            val cachedPdf = getCachedPdfFile()
            if (cachedPdf != null) {
                Log.d(TAG, "📄 [handlePdfTabSelection] 使用磁盘缓存PDF: ${cachedPdf.absolutePath}")
                currentPdfFile = cachedPdf
                showPdfView(cachedPdf)
                return
            }
        } else {
            Log.d(TAG, "📄 [handlePdfTabSelection] 图片已编辑，跳过磁盘缓存检查，将重新生成PDF")
        }

        // PDF类型文档：直接加载原始PDF文件
        if (docType == "pdf") {
            Log.d(TAG, "📄 [handlePdfTabSelection] PDF类型文档，调用 loadPdfFromCloudForPdfType()")
            loadPdfFromCloudForPdfType()
            return
        }

        // Word类型文档：通过云端API将Word转换为PDF
        if (docType == "word") {
            Log.d(TAG, "📄 [handlePdfTabSelection] Word类型文档，调用 loadPdfFromCloudForWordType()")
            loadPdfFromCloudForWordType()
            return
        }

        if (docType == "excel") {
            Log.d(TAG, "📄 [handlePdfTabSelection] Excel类型文档，转换为PDF")
            if (isPdfLoading) return
            isPdfLoading = true
            showLoadingState("正在生成PDF...")

            lifecycleScope.launch {
                try {
                    val excelFile = resolveExcelFileForConversion()
                    if (excelFile == null) {
                        val hiResImages = getHighResolutionImages()
                        if (hiResImages.isNotEmpty()) {
                            isPdfLoading = false
                            val signedImages = ensureSignedImages(hiResImages)
                            viewModel.loadPdf(
                                images = signedImages,
                                onSuccess = { file ->
                                    currentPdfFile = file
                                    viewModel.currentPdfFile = file
                                    needRegeneratePdf = false
                                    runOnUiThread { showPdfView(file) }
                                },
                                onError = { error ->
                                    runOnUiThread { showErrorState("PDF生成失败: $error") }
                                }
                            )
                        } else {
                            showNoContentState("无PDF内容")
                        }
                        return@launch
                    }

                    val pdfFile = convertExcelToPdfForPreview(excelFile)
                    if (pdfFile != null && pdfFile.exists() && pdfFile.length() > 0) {
                        currentPdfFile = pdfFile
                        viewModel.currentPdfFile = pdfFile
                        showPdfView(pdfFile)
                    } else {
                        showErrorState("PDF转换失败")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Excel转PDF失败: ${e.message}", e)
                    showErrorState("PDF生成失败: ${e.message}")
                } finally {
                    isPdfLoading = false
                }
            }
            return
        }

        val highResImages = getHighResolutionImages()
        Log.d(TAG, "📄 [handlePdfTabSelection] 进入默认路径 (docType=$docType), " +
            "highResImages=${highResImages.size}, images=${highResImages.take(1)}")

        // 过滤掉非图片URL (Word/Excel/PDF文件URL)
        val imageOnlyUrls = highResImages.filter { url ->
            val lower = url.lowercase()
            !lower.endsWith(".docx") && !lower.endsWith(".doc") &&
            !lower.endsWith(".xlsx") && !lower.endsWith(".xls") &&
            !lower.endsWith(".pdf") &&
            !lower.contains(".docx?") && !lower.contains(".doc?") &&
            !lower.contains(".xlsx?") && !lower.contains(".xls?") &&
            !lower.contains(".pdf?")
        }

        if (imageOnlyUrls.isNotEmpty()) {
            Log.d(TAG, "📄 [handlePdfTabSelection] 有图片URL (${imageOnlyUrls.size}张图片)，先检查数据库缓存")
            // 先检查数据库中是否有缓存的PDF，有则直接使用，没有才生成
            lifecycleScope.launch {
                val savedPath = getCachedFormatUrl("pdf")
                if (savedPath != null) {
                    val savedFile = File(savedPath)
                    if (savedFile.exists() && savedFile.length() > 0) {
                        Log.d(TAG, "✅ [handlePdfTabSelection] 数据库缓存存在，直接加载: ${savedFile.absolutePath}")
                        currentPdfFile = savedFile
                        viewModel.currentPdfFile = savedFile
                        showPdfView(savedFile)
                        return@launch
                    } else {
                        Log.w(TAG, "⚠️ [handlePdfTabSelection] 数据库有路径但文件不存在: $savedPath")
                    }
                }

                // 如果图片已编辑，跳过云端缓存，直接从图片重新生成
                if (needRegenerateFormats) {
                    Log.d(TAG, "📄 [handlePdfTabSelection] 图片已编辑，跳过云端缓存，从图片重新生成PDF")
                } else {
                    // 数据库没有缓存，检查云端是否有PDF
                    val cloudId = getDocumentCloudId()
                    if (cloudId != null) {
                        val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "pdf")
                        if (!cloudUrl.isNullOrEmpty()) {
                            Log.d(TAG, "☁️ [handlePdfTabSelection] 云端有PDF，开始下载...")
                            showLoadingState("正在下载PDF文档...")
                            val downloadedFile = exportRepository.downloadFormatFromCloud(
                                downloadUrl = cloudUrl,
                                formatType = "pdf",
                                documentId = cloudId,
                                targetDir = pdfCacheDir
                            )
                            if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                                Log.d(TAG, "✅ [handlePdfTabSelection] 云端下载成功: ${downloadedFile.absolutePath}")
                                val cacheKey = generateCacheKey("pdf")
                                val cachedFile = File(pdfCacheDir, cacheKey)
                                try {
                                    if (downloadedFile.absolutePath != cachedFile.absolutePath) {
                                        downloadedFile.copyTo(cachedFile, overwrite = true)
                                        downloadedFile.delete()
                                    }
                                    currentPdfFile = cachedFile
                                    viewModel.currentPdfFile = cachedFile
                                    saveFormatUrlToDatabase("pdf", cachedFile.absolutePath)
                                } catch (e: Exception) {
                                    currentPdfFile = downloadedFile
                                    viewModel.currentPdfFile = downloadedFile
                                    saveFormatUrlToDatabase("pdf", downloadedFile.absolutePath)
                                }
                                showPdfView(currentPdfFile!!)
                                return@launch
                            }
                        }
                    }
                }

                // 云端也没有或图片已编辑，从图片生成PDF
                Log.d(TAG, "📄 [handlePdfTabSelection] 云端无PDF，调用 viewModel.loadPdf() 从图片生成")
                val signedImageUrls = ensureSignedImages(imageOnlyUrls)
                viewModel.loadPdf(
                    images = signedImageUrls,
                    onSuccess = { file ->
                        currentPdfFile = file
                        viewModel.currentPdfFile = file
                        needRegeneratePdf = false
                        // 保存路径到数据库，下次可以直接使用
                        lifecycleScope.launch {
                            saveFormatUrlToDatabase("pdf", file.absolutePath)
                        }
                        runOnUiThread { showPdfView(file) }
                    },
                    onError = { error ->
                        runOnUiThread { showErrorState("PDF生成失败: $error") }
                    }
                )
            }
            return
        }

        // 如果 highResImages 包含非图片URL但没有有效的图片，检查文档类型并使用对应的云端转换
        if (highResImages.isNotEmpty() && imageOnlyUrls.isEmpty()) {
            Log.d(TAG, "📄 [handlePdfTabSelection] 检测到非图片URL (docType=$docType), 尝试云端转换")
            // 根据 URL 类型推断文档类型
            val firstUrl = highResImages.firstOrNull()?.lowercase() ?: ""
            when {
                firstUrl.contains(".docx") || firstUrl.contains(".doc") -> {
                    Log.d(TAG, "📄 [handlePdfTabSelection] 检测到Word URL，调用云端Word转PDF")
                    loadPdfFromCloudForWordType()
                    return
                }
                firstUrl.contains(".xlsx") || firstUrl.contains(".xls") -> {
                    Log.d(TAG, "📄 [handlePdfTabSelection] 检测到Excel URL，尝试Excel转PDF")
                    // Excel 类型在上面的 docType == "excel" 分支已处理
                    // 这里作为备用逻辑
                    showErrorState("请点击Excel标签查看表格")
                    return
                }
                firstUrl.contains(".pdf") -> {
                    Log.d(TAG, "📄 [handlePdfTabSelection] 检测到PDF URL，调用云端加载PDF")
                    loadPdfFromCloudForPdfType()
                    return
                }
            }
        }

        Log.d(TAG, "📄 [handlePdfTabSelection] 无本地图片，调用 loadPdfFromCloud()")
        loadPdfFromCloud()
    }

    private fun loadPdfFromCloud() {
        if (needRegeneratePdf) {
            Log.d(TAG, "☁️ [loadPdfFromCloud] needRegeneratePdf=true，跳过所有缓存，强制重建PDF")
            generatePdfAndUpload()
            return
        }
        if (isPdfLoading) return
        isPdfLoading = true
        showLoadingState("正在加载PDF文档...")

        lifecycleScope.launch {
            try {
                // 1. 先检查数据库中是否有缓存的PDF路径
                val savedPath = getCachedFormatUrl("pdf")
                if (savedPath != null) {
                    val savedFile = File(savedPath)
                    if (savedFile.exists() && savedFile.length() > 0) {
                        Log.d(TAG, "✅ [loadPdfFromCloud] 数据库缓存存在，直接加载: ${savedFile.absolutePath}")
                        currentPdfFile = savedFile
                        viewModel.currentPdfFile = savedFile
                        isPdfLoading = false
                        showPdfView(savedFile)
                        return@launch
                    } else {
                        Log.w(TAG, "⚠️ [loadPdfFromCloud] 数据库有路径但文件不存在: $savedPath")
                    }
                }

                val cloudId = getDocumentCloudId()
                if (cloudId == null) {
                    // 没有云端ID，尝试本地生成（会自动上传）
                    Log.d(TAG, "☁️ [loadPdfFromCloud] 无云端ID，尝试本地生成PDF")
                    isPdfLoading = false
                    generatePdfAndUpload()
                    return@launch
                }

                val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "pdf")
                if (cloudUrl.isNullOrEmpty()) {
                    // 云端没有PDF，本地生成并上传
                    Log.d(TAG, "☁️ [loadPdfFromCloud] 云端无PDF，本地生成并上传")
                    isPdfLoading = false
                    generatePdfAndUpload()
                    return@launch
                }

                val downloadedFile = exportRepository.downloadFormatFromCloud(
                    downloadUrl = cloudUrl,
                    formatType = "pdf",
                    documentId = cloudId,
                    targetDir = pdfCacheDir
                )

                if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                    Log.d(TAG, "✅ [loadPdfFromCloud] 云端下载成功: ${downloadedFile.absolutePath}")
                    // 复制到标准缓存位置，使 getCachedPdfFile() 能找到
                    val cacheKey = generateCacheKey("pdf")
                    val cachedFile = File(pdfCacheDir, cacheKey)
                    try {
                        if (downloadedFile.absolutePath != cachedFile.absolutePath) {
                            downloadedFile.copyTo(cachedFile, overwrite = true)
                            downloadedFile.delete()
                            Log.d(TAG, "📝 [loadPdfFromCloud] PDF已保存到标准缓存位置: ${cachedFile.absolutePath}")
                        }
                        currentPdfFile = cachedFile
                        viewModel.currentPdfFile = cachedFile
                        // 保存路径到数据库，下次可以直接使用
                        saveFormatUrlToDatabase("pdf", cachedFile.absolutePath)
                    } catch (e: Exception) {
                        Log.w(TAG, "⚠️ [loadPdfFromCloud] 复制到标准缓存位置失败: ${e.message}")
                        currentPdfFile = downloadedFile
                        viewModel.currentPdfFile = downloadedFile
                        // 保存路径到数据库
                        saveFormatUrlToDatabase("pdf", downloadedFile.absolutePath)
                    }
                    isPdfLoading = false
                    showPdfView(currentPdfFile!!)
                } else {
                    // 下载失败，尝试本地生成并上传
                    Log.w(TAG, "⚠️ [loadPdfFromCloud] 云端下载失败，尝试本地生成")
                    isPdfLoading = false
                    generatePdfAndUpload()
                }
            } catch (e: Exception) {
                Log.e(TAG, "PDF加载失败: ${e.message}", e)
                isPdfLoading = false
                showErrorState("PDF加载失败: ${e.message}")
            }
        }
    }

    /**
     * 生成PDF并上传到云端（用于云端没有PDF时的回退方案）
     */
    private fun generatePdfAndUpload() {
        val forceRegenerate = needRegeneratePdf
        val rawImages = filterImagePaths(getHighResolutionImages())
        if (rawImages.isEmpty()) {
            if (forceRegenerate) {
                Log.w(TAG, "📄 [generatePdfAndUpload] needRegeneratePdf=true 但无可用图片，无法重建")
                showErrorState("图片已更新，但无可用于重建PDF的图片")
            } else {
                showNoContentState("暂无PDF信息")
            }
            return
        }

        if (isPdfLoading) {
            Log.d(TAG, "📄 [generatePdfAndUpload] 正在生成PDF，忽略重复触发")
            return
        }

        isPdfLoading = true
        val loadingMsg = if (forceRegenerate) "正在重新生成PDF..." else "正在生成PDF..."
        showLoadingState(loadingMsg)

        lifecycleScope.launch {
            try {
                // 对私有 OSS URL 进行签名，确保 PDF 生成时能正常下载（与 Word/Excel 流程一致）
                val signedImages = ensureSignedImages(rawImages)
                // 调用 ViewModel 的 loadPdf，它会自动上传到云端
                viewModel.loadPdf(
                    images = signedImages,
                    onSuccess = { file ->
                        if (!file.exists() || file.length() == 0L) {
                            runOnUiThread {
                                isPdfLoading = false
                                if (forceRegenerate) {
                                    needRegeneratePdf = true
                                    currentPdfFile = null
                                    viewModel.currentPdfFile = null
                                    loadedPdfWebViewPath = null
                                }
                                showErrorState("PDF生成失败: 生成结果无效")
                            }
                            return@loadPdf
                        }

                        currentPdfFile = file
                        viewModel.currentPdfFile = file
                        needRegeneratePdf = false
                        // 保存路径到数据库，下次可以直接使用
                        lifecycleScope.launch {
                            saveFormatUrlToDatabase("pdf", file.absolutePath)
                        }
                        runOnUiThread {
                            isPdfLoading = false
                            showPdfView(file)
                        }
                    },
                    onError = { error ->
                        runOnUiThread {
                            isPdfLoading = false
                            if (forceRegenerate) {
                                // 强制重建失败时不回退旧PDF，保持失效状态等待下次重试
                                needRegeneratePdf = true
                                currentPdfFile = null
                                viewModel.currentPdfFile = null
                                loadedPdfWebViewPath = null
                                showErrorState("PDF重新生成失败: $error")
                            } else {
                                showErrorState("PDF生成失败: $error")
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "📄 [generatePdfAndUpload] 生成异常: ${e.message}", e)
                runOnUiThread {
                    isPdfLoading = false
                    if (forceRegenerate) {
                        needRegeneratePdf = true
                        currentPdfFile = null
                        viewModel.currentPdfFile = null
                        loadedPdfWebViewPath = null
                        showErrorState("PDF重新生成失败: ${e.message}")
                    } else {
                        showErrorState("PDF生成失败: ${e.message}")
                    }
                }
            }
        }
    }

    // ========== PDF类型文档转换方法 ==========

    /**
     * 从云端加载PDF类型文档的原始PDF文件
     * 用于PDF类型文档在PDF Tab的预览
     * 参考 loadWordFromCloud() 的实现模式
     */
    private fun loadPdfFromCloudForPdfType() {
        if (needRegeneratePdf) {
            Log.d(TAG, "📄 [loadPdfFromCloudForPdfType] needRegeneratePdf=true，改为基于最新图片重建PDF")
            generatePdfAndUpload()
            return
        }
        if (isPdfLoading) return
        isPdfLoading = true
        showLoadingState("正在加载PDF文档...")

        lifecycleScope.launch {
            try {
                resolvePdfSignEditedCacheFile()?.let { editedFile ->
                    Log.d(TAG, "✅ [loadPdfFromCloudForPdfType] 使用PDF签名编辑缓存: ${editedFile.absolutePath}")
                    currentPdfFile = editedFile
                    viewModel.currentPdfFile = editedFile
                    isPdfLoading = false
                    showPdfView(editedFile)
                    resumePendingPdfPreviewsIfNeeded()
                    return@launch
                }

                // 1. 先检查数据库中是否有缓存的PDF路径
                val savedPath = getCachedFormatUrl("pdf")
                if (savedPath != null) {
                    val savedFile = File(savedPath)
                    if (savedFile.exists() && savedFile.length() > 0) {
                        Log.d(TAG, "✅ [loadPdfFromCloudForPdfType] 数据库缓存存在，直接加载: ${savedFile.absolutePath}")
                        currentPdfFile = savedFile
                        viewModel.currentPdfFile = savedFile
                        isPdfLoading = false
                        showPdfView(savedFile)
                        resumePendingPdfPreviewsIfNeeded()
                        return@launch
                    } else {
                        Log.w(TAG, "⚠️ [loadPdfFromCloudForPdfType] 数据库有路径但文件不存在: $savedPath")
                    }
                }

                var rawUrl: String? = null

                // 对于 PDF 类型文档，从 formats API 获取真正的 PDF 文件 URL
                if (documentId.isNotBlank()) {
                    Log.d(TAG, "从云端获取PDF文件URL (docType=pdf)")

                    val cloudId = getDocumentCloudId()

                    // 1. 优先从 formats API 获取（PDF 文件 URL 存储在 formats 表中）
                    if (cloudId != null) {
                        val formatUrl = exportRepository.getCloudFormatUrl(cloudId, "pdf")
                        if (!formatUrl.isNullOrBlank()) {
                            Log.d(TAG, "从 formats API 获取到 PDF URL: $formatUrl")
                            rawUrl = formatUrl
                        }
                    }

                    // 2. 如果 formats API 没有，从文档详情获取 attachmentUrl
                    if (rawUrl.isNullOrBlank()) {
                        val remoteDoc = documentRepository.getDocument(documentId, forceRefresh = true)
                        rawUrl = remoteDoc?.attachmentUrl
                            ?: remoteDoc?.pages?.firstOrNull()?.imagePath
                    }
                }

                if (rawUrl.isNullOrBlank()) {
                    isPdfLoading = false
                    showErrorState("无法获取PDF文件地址")
                    return@launch
                }

                // 检查 URL 是否是封面图标（PNG），如果是则说明服务端没有返回真正的 PDF 文件 URL
                val lowerUrl = rawUrl.lowercase()
                if (lowerUrl.contains("/icons/") || lowerUrl.endsWith(".png") || lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg")) {
                    Log.e(TAG, "获取到的是封面图片而非PDF文件: $rawUrl")
                    isPdfLoading = false
                    showErrorState("PDF文件未找到，请联系客服")
                    return@launch
                }

                Log.d(TAG, "PDF文件原始URL: $rawUrl")

                // 检查是否已经是本地文件路径
                if (!rawUrl.startsWith("http", true)) {
                    val localFile = File(rawUrl)
                    if (localFile.exists() && localFile.length() > 0) {
                        Log.d(TAG, "使用本地PDF文件: ${localFile.absolutePath}")
                        currentPdfFile = localFile
                        viewModel.currentPdfFile = localFile
                        isPdfLoading = false
                        showPdfView(localFile)
                        resumePendingPdfPreviewsIfNeeded()
                        return@launch
                    }
                }

                // 对URL进行签名（如果是OSS私有桶URL且未签名）
                val pdfUrl: String = if (rawUrl.startsWith("http", true)) {
                    val lower = rawUrl.lowercase()
                    if (!lower.contains("ossaccesskeyid") || !lower.contains("signature")) {
                        runCatching { ossManager.generateSignedUrlWithAutoRefresh(rawUrl) }.getOrElse { rawUrl }
                    } else {
                        rawUrl
                    }
                } else {
                    rawUrl
                }

                Log.d(TAG, "PDF文件签名URL: $pdfUrl")

                // 下载PDF文件
                val cacheKey = generateCacheKey("pdf")
                val cachedFile = File(pdfCacheDir, cacheKey)

                val downloadSuccess = downloadPdfFile(pdfUrl, cachedFile)
                if (downloadSuccess && cachedFile.exists()) {
                    currentPdfFile = cachedFile
                    viewModel.currentPdfFile = cachedFile
                    // 保存路径到数据库，下次可以直接使用
                    saveFormatUrlToDatabase("pdf", cachedFile.absolutePath)
                    isPdfLoading = false
                    showPdfView(cachedFile)
                    resumePendingPdfPreviewsIfNeeded()
                } else {
                    isPdfLoading = false
                    showErrorState("PDF文件下载失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载PDF文档失败", e)
                isPdfLoading = false
                showErrorState("加载失败: ${e.message}")
            }
        }
    }

    /**
     * 从云端加载Word类型文档的PDF
     * 复用转图片时的云端API转换逻辑
     */
    private fun loadPdfFromCloudForWordType() {
        if (needRegeneratePdf) {
            Log.d(TAG, "📄 [loadPdfFromCloudForWordType] needRegeneratePdf=true，改为基于最新图片重建PDF")
            generatePdfAndUpload()
            return
        }
        if (isPdfLoading) return
        isPdfLoading = true

        if (!SessionManager.isLoggedIn(this)) {
            isPdfLoading = false
            showLoginDialog {
                loadPdfFromCloudForWordType()
            }
            return
        }

        showLoadingState("正在生成PDF...")

        lifecycleScope.launch {
            try {
                val cloudId = getDocumentCloudId()
                if (cloudId.isNullOrBlank()) {
                    isPdfLoading = false
                    showErrorState("无法获取文档信息")
                    return@launch
                }

                val token = SessionManager.token(this@DocumentDetailActivity)
                if (token.isNullOrBlank()) {
                    isPdfLoading = false
                    showErrorState("登录状态失效，请重新登录")
                    return@launch
                }
                val authHeader = "Bearer $token"

                // 1. 优先检查云端是否已有PDF格式（Word编辑后跳过，强制重新转换）
                if (wordEditedNeedsPdfRefresh) {
                    Log.d(TAG, "📝 [loadPdfFromCloudForWordType] Word编辑后需要重新转换PDF，跳过云端格式缓存")
                } else {
                    val formatsData = documentFormatsRepository
                        .getDocumentFormats(cloudId, forceRefresh = false)
                        .getOrNull()

                    if (formatsData?.pdfFormat?.isReady() == true) {
                        val pdfUrl = formatsData.pdfFormat.url
                        if (!pdfUrl.isNullOrBlank()) {
                            Log.d(TAG, "云端已有PDF格式，直接下载: $pdfUrl")
                            downloadAndShowPdf(pdfUrl, cloudId)
                            return@launch
                        }
                    }
                }

                // 2. 云端没有PDF或Word编辑后强制重新转换，调用API转换
                var wordUrl = resolveWordSourceUrl(cloudId)
                if (wordUrl.isNullOrBlank()) {
                    // 云端无Word文件，尝试本地生成DOCX并上传到OSS
                    Log.d(TAG, "📄 [loadPdfFromCloudForWordType] 云端无Word文件，尝试本地生成DOCX并上传")
                    wordUrl = generateAndUploadDocxFromPaginated(cloudId, authHeader)
                    if (wordUrl.isNullOrBlank()) {
                        Log.w(TAG, "📄 [loadPdfFromCloudForWordType] 本地DOCX生成/上传失败，回退到从图片生成PDF")
                        isPdfLoading = false
                        wordEditedNeedsPdfRefresh = false
                        generatePdfAndUpload()
                        return@launch
                    }
                }

                val signedWordUrl = if (wordUrl.startsWith("http", ignoreCase = true) &&
                    ossManager.isPrivateOssUrl(wordUrl)
                ) {
                    runCatching { ossManager.generateSignedUrlWithAutoRefresh(wordUrl) }.getOrElse { wordUrl }
                } else {
                    wordUrl
                }

                Log.d(TAG, "调用云端API将Word转PDF: $signedWordUrl")
                val wordResponse = requestWordToPdf(authHeader, signedWordUrl, cloudId)
                if (wordResponse == null) {
                    isPdfLoading = false
                    showErrorState("Word转PDF失败")
                    return@launch
                }

                // 3. 等待转换完成
                if (!wordResponse.taskId.isNullOrBlank()) {
                    val wordStatus = pollConvertStatus(authHeader, wordResponse.taskId)
                    if (wordStatus?.status != "completed") {
                        isPdfLoading = false
                        showErrorState("Word转PDF失败")
                        return@launch
                    }
                } else if (wordResponse.success != true && wordResponse.downloadUrl.isNullOrBlank()) {
                    isPdfLoading = false
                    showErrorState("Word转PDF失败")
                    return@launch
                }

                // 4. 获取PDF下载地址并下载
                val pdfUrl = wordResponse.downloadUrl
                if (!pdfUrl.isNullOrBlank()) {
                    downloadAndShowPdf(pdfUrl, cloudId)
                    return@launch
                }

                // 5. 如果downloadUrl为空，刷新formats获取PDF
                val refreshedFormats = documentFormatsRepository
                    .getDocumentFormats(cloudId, forceRefresh = true)
                    .getOrNull()
                val refreshedPdfUrl = refreshedFormats?.pdfFormat?.url
                if (!refreshedPdfUrl.isNullOrBlank()) {
                    downloadAndShowPdf(refreshedPdfUrl, cloudId)
                } else {
                    isPdfLoading = false
                    showErrorState("无法获取PDF文件")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Word转PDF失败: ${e.message}", e)
                isPdfLoading = false
                showErrorState("转换失败: ${e.message}")
            }
        }
    }

    /**
     * 下载PDF并显示
     */
    private suspend fun downloadAndShowPdf(pdfUrl: String, cloudId: String) {
        val downloadedFile = exportRepository.downloadFormatFromCloud(
            downloadUrl = pdfUrl,
            formatType = "pdf",
            documentId = cloudId,
            targetDir = pdfCacheDir
        )

        if (downloadedFile == null || !downloadedFile.exists() || downloadedFile.length() == 0L) {
            isPdfLoading = false
            showErrorState("PDF下载失败")
            return
        }

        // 保存到标准缓存位置
        val cacheKey = generateCacheKey("pdf")
        val cachedFile = File(pdfCacheDir, cacheKey)
        try {
            if (downloadedFile.absolutePath != cachedFile.absolutePath) {
                downloadedFile.copyTo(cachedFile, overwrite = true)
            }
            currentPdfFile = cachedFile
            viewModel.currentPdfFile = cachedFile
            // 保存路径到数据库，下次可以直接使用
            saveFormatUrlToDatabase("pdf", cachedFile.absolutePath)
        } catch (e: Exception) {
            currentPdfFile = downloadedFile
            viewModel.currentPdfFile = downloadedFile
            // 保存路径到数据库
            saveFormatUrlToDatabase("pdf", downloadedFile.absolutePath)
        }

        isPdfLoading = false
        wordEditedNeedsPdfRefresh = false
        showPdfView(currentPdfFile!!)
    }

    /**
     * 获取PDF类型文档的原始PDF URL
     */
    private suspend fun resolvePdfSourceUrl(cloudId: String): String? {
        // 1. 优先从 formats API 获取
        val formatsData = documentFormatsRepository.getDocumentFormats(cloudId, forceRefresh = false).getOrNull()
        val formatUrl = formatsData?.pdfFormat?.url ?: formatsData?.originalFileUrl
        if (!formatUrl.isNullOrBlank()) {
            // 如果需要签名，生成签名URL
            return if (formatUrl.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(formatUrl)) {
                runCatching { ossManager.generateSignedUrlWithAutoRefresh(formatUrl) }.getOrElse { formatUrl }
            } else {
                formatUrl
            }
        }

        // 2. 从 exportRepository 获取
        val cloudFormatUrl = exportRepository.getCloudFormatUrl(cloudId, "pdf")
        if (!cloudFormatUrl.isNullOrBlank()) {
            return if (cloudFormatUrl.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(cloudFormatUrl)) {
                runCatching { ossManager.generateSignedUrlWithAutoRefresh(cloudFormatUrl) }.getOrElse { cloudFormatUrl }
            } else {
                cloudFormatUrl
            }
        }

        // 3. 从文档详情获取 attachmentUrl
        val remoteDoc = documentRepository.getDocument(cloudId, forceRefresh = true)
        val attachmentUrl = remoteDoc?.attachmentUrl
        if (!attachmentUrl.isNullOrBlank()) {
            return if (attachmentUrl.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(attachmentUrl)) {
                runCatching { ossManager.generateSignedUrlWithAutoRefresh(attachmentUrl) }.getOrElse { attachmentUrl }
            } else {
                attachmentUrl
            }
        }

        return null
    }

    /**
     * PDF类型文档转换为图片预览
     * 优先复用已缓存的PDF，否则从云端获取
     */
    private fun convertPdfToImagesForPreview() {
        if (isPdfImageConverting) return

        if (!SessionManager.isLoggedIn(this)) {
            showLoginDialog {
                convertPdfToImagesForPreview()
            }
            return
        }

        if (currentPdfFile == null && isPdfLoading) {
            pendingPdfImagePreview = true
            showLoadingState("正在加载PDF文档...")
            return
        }

        showLoadingState("正在加载图片...")
        isPdfImageConverting = true

        lifecycleScope.launch {
            try {
                val cloudId = getDocumentCloudId()
                Log.d(TAG, "📷 [convertPdfToImagesForPreview] 开始转换, cloudId=$cloudId")

                // 1. 优先复用已缓存的PDF文件（PDF TAB可能已经下载过）
                val cachedPdf = currentPdfFile?.takeIf { it.exists() && it.length() > 0 }
                    ?: getCachedPdfFile()
                if (cachedPdf != null) {
                    Log.d(TAG, "📷 [convertPdfToImagesForPreview] 复用缓存PDF: ${cachedPdf.absolutePath}")
                    showLoadingState("正在将PDF转换为图片...")
                    val imagePaths = renderPdfToImages(cachedPdf)
                    if (imagePaths.isNotEmpty()) {
                        if (!cloudId.isNullOrBlank()) {
                            applyLocalImagesWithPersistence(cloudId, imagePaths)
                        } else {
                            previewImages.clear()
                            previewImages.addAll(imagePaths)
                            fullResolutionImages.clear()
                            fullResolutionImages.addAll(imagePaths)
                            pageCount = imagePaths.size
                            renderPreviewImages(previewImages)
                            showImageView()
                        }
                        return@launch
                    }
                }

                if (cloudId.isNullOrBlank()) {
                    showNoContentState("暂无图片信息")
                    return@launch
                }

                // 2. 从云端获取已转换的图片（过滤掉封面图标）
                val remoteDoc = documentRepository.getDocument(cloudId, forceRefresh = true)
                val pageImages = remoteDoc?.pages?.sortedBy { it.order }?.map { it.imagePath }
                    ?.filter { path ->
                        path.isNotBlank() &&
                        (path.startsWith("http", ignoreCase = true) || File(path).exists()) &&
                        !path.lowercase().contains("/icons/") // 过滤封面图标
                    }
                    ?.filter { isImagePath(it) } // 只保留真正的图片

                if (!pageImages.isNullOrEmpty()) {
                    Log.d(TAG, "📷 [convertPdfToImagesForPreview] 发现云端图片，共 ${pageImages.size} 张")
                    previewImages.clear()
                    previewImages.addAll(pageImages)
                    fullResolutionImages.clear()
                    fullResolutionImages.addAll(pageImages)
                    pageCount = pageImages.size
                    isPdfImageConverting = false
                    renderPreviewImages(previewImages)
                    showImageView()
                    return@launch
                }

                // 3. 云端没有图片，下载PDF并本地渲染
                showLoadingState("正在将PDF转换为图片...")
                Log.d(TAG, "📷 [convertPdfToImagesForPreview] 云端无图片，尝试下载PDF")

                val pdfUrl = resolvePdfSourceUrl(cloudId)
                if (pdfUrl.isNullOrBlank()) {
                    Log.e(TAG, "📷 [convertPdfToImagesForPreview] 无法获取PDF URL")
                    showErrorState("无法获取PDF文件")
                    return@launch
                }

                Log.d(TAG, "📷 [convertPdfToImagesForPreview] PDF URL: ${pdfUrl.take(80)}...")

                // 下载PDF并转换为图片
                if (!convertPdfUrlToImagesForPreview(pdfUrl, cloudId)) {
                    showErrorState("PDF转图片失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "PDF转图片失败: ${e.message}", e)
                showErrorState("PDF转图片失败: ${e.message}")
            } finally {
                isPdfImageConverting = false
            }
        }
    }

    private fun preparePdfImagesForFormatGeneration(onReady: () -> Unit) {
        if (isPdfImageConverting) return

        val existingImages = filterImagePaths(getHighResolutionImages())
        if (existingImages.isNotEmpty()) {
            onReady()
            return
        }

        showLoadingState("正在准备图片...")
        isPdfImageConverting = true

        lifecycleScope.launch {
            try {
                val cloudId = getDocumentCloudId()
                val targetId = cloudId ?: documentId
                if (targetId.isBlank()) {
                    showNoContentState("暂无图片信息")
                    return@launch
                }

                val formatsData = cloudId?.let {
                    documentFormatsRepository.getDocumentFormats(it, forceRefresh = false).getOrNull()
                }

                if (formatsData?.pages?.isNotEmpty() == true) {
                    applyFormatsPages(formatsData)
                    withContext(Dispatchers.Main) { onReady() }
                    return@launch
                }

                val cachedPdf = currentPdfFile?.takeIf { it.exists() && it.length() > 0 }
                    ?: getCachedPdfFile()
                val pdfFile = cachedPdf ?: cloudId?.let { ensureLocalPdfFile(it) }

                if (pdfFile == null) {
                    showNoContentState("暂无图片信息")
                    return@launch
                }

                val imagePaths = renderPdfToImages(pdfFile)
                if (imagePaths.isNotEmpty()) {
                    applyLocalImagesWithPersistence(targetId, imagePaths)
                    withContext(Dispatchers.Main) { onReady() }
                } else {
                    showErrorState("PDF转图片失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "PDF转图片失败: ${e.message}", e)
                showErrorState("PDF转图片失败: ${e.message}")
            } finally {
                isPdfImageConverting = false
            }
        }
    }

    private fun resumePendingPdfPreviewsIfNeeded() {
        val pdfFile = currentPdfFile
        val pdfReady = pdfFile != null && pdfFile.exists() && pdfFile.length() > 0
        if (!pdfReady) return

        when (currentTabIndex) {
            0 -> if (pendingPdfImagePreview && !isPdfImageConverting) {
                pendingPdfImagePreview = false
                convertPdfToImagesForPreview()
            }
            2 -> if (pendingPdfWordPreview && !isPdfToWordConverting) {
                pendingPdfWordPreview = false
                preparePdfImagesForFormatGeneration { loadWord() }
            }
            3 -> if (pendingPdfExcelPreview && !isPdfToExcelConverting) {
                pendingPdfExcelPreview = false
                preparePdfImagesForFormatGeneration { loadExcel() }
            }
        }
    }

    /**
     * PDF类型文档转换为Word预览
     * 优先从云端获取已转换的Word，否则使用云端接口转换
     */
    private fun convertPdfToWordForPreview() {
        if (isPdfToWordConverting) return

        if (!SessionManager.isLoggedIn(this)) {
            showLoginDialog {
                convertPdfToWordForPreview()
            }
            return
        }

        if (currentPdfFile == null && isPdfLoading) {
            pendingPdfWordPreview = true
            showLoadingState("正在加载PDF文档...")
            return
        }

        showLoadingState("正在加载Word文档...")
        isPdfToWordConverting = true

        lifecycleScope.launch {
            try {
                val cloudId = getDocumentCloudId()
                if (cloudId.isNullOrBlank()) {
                    showNoContentState("暂无Word信息")
                    return@launch
                }

                // 1. 优先从云端获取已转换的Word格式
                val cloudWordUrl = tryGetCloudFormatUrl(cloudId, "word")
                if (!cloudWordUrl.isNullOrBlank()) {
                    Log.d(TAG, "发现云端Word格式，从云端下载: $cloudWordUrl")
                    val downloadedFile = downloadFormatFile(cloudWordUrl, "word", cloudId)
                    if (downloadedFile != null) {
                        currentWordFile = downloadedFile
                        isPdfToWordConverting = false
                        showWordPreview(downloadedFile)
                        return@launch
                    }
                    Log.w(TAG, "云端Word下载失败，将重新转换")
                }

                // 2. 云端没有，使用云端接口转换
                showLoadingState("正在将PDF转换为Word...")

                val pdfFile = ensureLocalPdfFile(cloudId)
                if (pdfFile == null) {
                    showErrorState("无法获取PDF文件")
                    return@launch
                }

                Log.d(TAG, "开始使用云端接口转换PDF到Word: ${pdfFile.absolutePath}")

                val result = cloudScanService.convertToWord(listOf(pdfFile.absolutePath))
                result.onSuccess { wordFile ->
                    Log.d(TAG, "云端PDF转Word成功: ${wordFile.absolutePath}")

                    // 3. 复制到缓存目录
                    val cacheKey = generateCacheKey("word")
                    val cachedFile = File(wordCacheDir, cacheKey)
                    wordFile.copyTo(cachedFile, overwrite = true)

                    currentWordFile = cachedFile
                    showWordPreview(cachedFile)

                    // 4. 异步上传到云端
                    uploadWordToCloudAsync(cachedFile, cloudId)
                }.onFailure { error ->
                    Log.e(TAG, "云端PDF转Word失败: ${error.message}", error)
                    showErrorState("PDF转Word失败: ${error.message}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "PDF转Word失败: ${e.message}", e)
                showErrorState("PDF转Word失败: ${e.message}")
            } finally {
                isPdfToWordConverting = false
            }
        }
    }

    /**
     * 异步上传Word文件到云端
     */
    private fun uploadWordToCloudAsync(wordFile: File, cloudId: String) {
        lifecycleScope.launch {
            try {
                val uploadResult = fileUploadManager.uploadFiles(
                    localFilePaths = listOf(wordFile.absolutePath),
                    fileType = "document"
                )
                uploadResult.onSuccess { uploadedFiles ->
                    if (uploadedFiles.isNotEmpty()) {
                        val ossUrl = uploadedFiles.first().ossUrl
                        Log.d(TAG, "Word文件上传成功: $ossUrl")
                        // 保存到本地数据库
                        saveFormatUrlToDatabase("word", wordFile.absolutePath)
                    }
                }.onFailure { error ->
                    Log.w(TAG, "Word文件上传失败: ${error.message}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Word文件上传异常: ${e.message}")
            }
        }
    }

    /**
     * PDF类型文档转换为Excel预览
     * 优先从云端获取已转换的Excel，否则使用云端接口转换
     */
    private fun convertPdfToExcelForPreview() {
        if (isPdfToExcelConverting) return

        if (!SessionManager.isLoggedIn(this)) {
            showLoginDialog {
                convertPdfToExcelForPreview()
            }
            return
        }

        if (currentPdfFile == null && isPdfLoading) {
            pendingPdfExcelPreview = true
            showLoadingState("正在加载PDF文档...")
            return
        }

        showLoadingState("正在加载Excel文档...")
        isPdfToExcelConverting = true

        lifecycleScope.launch {
            try {
                val cloudId = getDocumentCloudId()
                if (cloudId.isNullOrBlank()) {
                    showNoContentState("暂无Excel信息")
                    return@launch
                }

                // 1. 优先从云端获取已转换的Excel格式
                val cloudExcelUrl = tryGetCloudFormatUrl(cloudId, "excel")
                if (!cloudExcelUrl.isNullOrBlank()) {
                    Log.d(TAG, "发现云端Excel格式，从云端下载: $cloudExcelUrl")
                    val downloadedFile = downloadFormatFile(cloudExcelUrl, "excel", cloudId)
                    if (downloadedFile != null) {
                        currentExcelFile = downloadedFile
                        isPdfToExcelConverting = false
                        showExcelPreview(downloadedFile)
                        return@launch
                    }
                    Log.w(TAG, "云端Excel下载失败，将重新转换")
                }

                // 2. 云端没有，使用云端接口转换
                showLoadingState("正在将PDF转换为Excel...")

                val pdfFile = ensureLocalPdfFile(cloudId)
                if (pdfFile == null) {
                    showErrorState("无法获取PDF文件")
                    return@launch
                }

                Log.d(TAG, "开始使用云端接口转换PDF到Excel: ${pdfFile.absolutePath}")

                val result = cloudScanService.convertToExcel(listOf(pdfFile.absolutePath))
                result.onSuccess { excelFile ->
                    Log.d(TAG, "云端PDF转Excel成功: ${excelFile.absolutePath}")

                    // 3. 复制到缓存目录
                    val cacheKey = generateCacheKey("excel")
                    val cachedFile = File(excelCacheDir, cacheKey)
                    excelFile.copyTo(cachedFile, overwrite = true)

                    currentExcelFile = cachedFile
                    showExcelPreview(cachedFile)

                    // 4. 异步上传到云端
                    uploadExcelToCloudAsync(cachedFile, cloudId)
                }.onFailure { error ->
                    Log.e(TAG, "云端PDF转Excel失败: ${error.message}", error)
                    showErrorState("PDF转Excel失败: ${error.message}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "PDF转Excel失败: ${e.message}", e)
                showErrorState("PDF转Excel失败: ${e.message}")
            } finally {
                isPdfToExcelConverting = false
            }
        }
    }

    /**
     * 异步上传Excel文件到云端
     */
    private fun uploadExcelToCloudAsync(excelFile: File, cloudId: String) {
        lifecycleScope.launch {
            try {
                val uploadResult = fileUploadManager.uploadFiles(
                    localFilePaths = listOf(excelFile.absolutePath),
                    fileType = "document"
                )
                uploadResult.onSuccess { uploadedFiles ->
                    if (uploadedFiles.isNotEmpty()) {
                        val ossUrl = uploadedFiles.first().ossUrl
                        Log.d(TAG, "Excel文件上传成功: $ossUrl")
                        // 保存到本地数据库
                        saveFormatUrlToDatabase("excel", excelFile.absolutePath)
                    }
                }.onFailure { error ->
                    Log.w(TAG, "Excel文件上传失败: ${error.message}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Excel文件上传异常: ${e.message}")
            }
        }
    }

    /**
     * 确保本地有PDF文件
     * 如果已下载则返回缓存文件，否则从云端下载
     */
    private suspend fun ensureLocalPdfFile(cloudId: String): File? = withContext(Dispatchers.IO) {
        // 1. 检查缓存
        val cachedPdf = currentPdfFile?.takeIf { it.exists() && it.length() > 0 }
            ?: getCachedPdfFile()
        if (cachedPdf != null) {
            return@withContext cachedPdf
        }

        // 2. 从云端下载
        val pdfUrl = resolvePdfSourceUrl(cloudId)
        if (pdfUrl.isNullOrBlank()) {
            return@withContext null
        }

        val downloadedFile = exportRepository.downloadFormatFromCloud(
            downloadUrl = pdfUrl,
            formatType = "pdf",
            documentId = cloudId,
            targetDir = pdfCacheDir
        )

        if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
            // 复制到标准缓存位置
            val cacheKey = generateCacheKey("pdf")
            val cachedFile = File(pdfCacheDir, cacheKey)
            val resultFile = try {
                if (downloadedFile.absolutePath != cachedFile.absolutePath) {
                    downloadedFile.copyTo(cachedFile, overwrite = true)
                    downloadedFile.delete()
                }
                currentPdfFile = cachedFile
                cachedFile
            } catch (e: Exception) {
                currentPdfFile = downloadedFile
                downloadedFile
            }
            // 保存路径到数据库，下次可以直接使用
            saveFormatUrlToDatabase("pdf", resultFile.absolutePath)
            return@withContext resultFile
        }

        null
    }

    /**
     * 尝试从云端或本地缓存获取指定格式的URL/路径
     * @param cloudId 文档云端ID
     * @param formatType 格式类型: word, excel, images
     * @return 格式文件URL或本地路径，如果不存在返回null
     */
    private suspend fun tryGetCloudFormatUrl(cloudId: String, formatType: String): String? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "🔍 [tryGetFormat] 开始查找 $formatType, cloudId=$cloudId, documentId=$documentId")

            // 1. 优先检查本地数据库缓存的路径
            val localPath = getLocalFormatPath(formatType)
            Log.d(TAG, "🔍 [tryGetFormat] 本地数据库查询: $formatType = ${localPath ?: "null"}")
            if (!localPath.isNullOrBlank()) {
                val localFile = File(localPath)
                if (localFile.exists() && localFile.length() > 0) {
                    Log.d(TAG, "✅ [tryGetFormat] 使用本地缓存: $localPath (size=${localFile.length()})")
                    return@withContext localPath
                } else {
                    Log.w(TAG, "⚠️ [tryGetFormat] 本地缓存文件不存在: $localPath, exists=${localFile.exists()}")
                }
            }

            // 2. 从 formats API 获取
            val formatsData = documentFormatsRepository.getDocumentFormats(cloudId, forceRefresh = false).getOrNull()
            val formatUrl = when (formatType) {
                "word" -> formatsData?.wordFormat?.url
                "excel" -> formatsData?.excelFormat?.url
                else -> null
            }

            if (!formatUrl.isNullOrBlank()) {
                Log.d(TAG, "从 formats API 获取到 $formatType URL: $formatUrl")
                // 如果需要签名
                return@withContext if (formatUrl.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(formatUrl)) {
                    runCatching { ossManager.generateSignedUrlWithAutoRefresh(formatUrl) }.getOrElse { formatUrl }
                } else {
                    formatUrl
                }
            }

            // 3. 从 exportRepository 获取
            val exportFormatUrl = exportRepository.getCloudFormatUrl(cloudId, formatType)
            if (!exportFormatUrl.isNullOrBlank()) {
                Log.d(TAG, "从 exportRepository 获取到 $formatType URL: $exportFormatUrl")
                return@withContext if (exportFormatUrl.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(exportFormatUrl)) {
                    runCatching { ossManager.generateSignedUrlWithAutoRefresh(exportFormatUrl) }.getOrElse { exportFormatUrl }
                } else {
                    exportFormatUrl
                }
            }

            null
        } catch (e: Exception) {
            Log.w(TAG, "获取 $formatType 格式URL失败: ${e.message}")
            null
        }
    }

    /**
     * 从本地数据库获取格式文件路径
     */
    private suspend fun getLocalFormatPath(formatType: String): String? = withContext(Dispatchers.IO) {
        if (documentId.isBlank()) {
            Log.w(TAG, "🔍 [getLocalFormatPath] documentId为空，跳过本地查询")
            return@withContext null
        }
        try {
            val doc = documentDao.getDocumentById(documentId)
            Log.d(TAG, "🔍 [getLocalFormatPath] 查询 documentId=$documentId, 找到文档=${doc != null}, wordUrl=${doc?.wordUrl}, excelUrl=${doc?.excelUrl}")
            when (formatType) {
                "word" -> doc?.wordUrl
                "excel" -> doc?.excelUrl
                else -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "获取本地 $formatType 路径失败: ${e.message}")
            null
        }
    }

    /**
     * 下载格式文件到本地缓存，或直接返回本地文件
     * @param urlOrPath 文件下载URL或本地文件路径
     * @param formatType 格式类型: word, excel
     * @param cloudId 文档云端ID
     * @return 本地文件，失败返回null
     */
    private suspend fun downloadFormatFile(urlOrPath: String, formatType: String, cloudId: String): File? = withContext(Dispatchers.IO) {
        try {
            // 如果是本地文件路径，直接返回
            if (!urlOrPath.startsWith("http", ignoreCase = true)) {
                val localFile = File(urlOrPath)
                if (localFile.exists() && localFile.length() > 0) {
                    Log.d(TAG, "$formatType 使用本地缓存文件: ${localFile.absolutePath}")
                    return@withContext localFile
                }
                Log.w(TAG, "$formatType 本地文件不存在: $urlOrPath")
                return@withContext null
            }

            // 网络URL，需要下载
            val targetDir = when (formatType) {
                "word" -> wordCacheDir
                "excel" -> excelCacheDir
                else -> cacheDir
            }

            val extension = when (formatType) {
                "word" -> "docx"
                "excel" -> "xlsx"
                else -> formatType
            }

            val downloadedFile = exportRepository.downloadFormatFromCloud(
                downloadUrl = urlOrPath,
                formatType = formatType,
                documentId = cloudId,
                targetDir = targetDir
            )

            if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                // 复制到标准缓存位置
                val cacheKey = generateCacheKey(extension)
                val cachedFile = File(targetDir, cacheKey)
                try {
                    if (downloadedFile.absolutePath != cachedFile.absolutePath) {
                        downloadedFile.copyTo(cachedFile, overwrite = true)
                        downloadedFile.delete()
                    }
                    Log.d(TAG, "$formatType 文件下载成功: ${cachedFile.absolutePath}")
                    return@withContext cachedFile
                } catch (e: Exception) {
                    Log.d(TAG, "$formatType 文件下载成功: ${downloadedFile.absolutePath}")
                    return@withContext downloadedFile
                }
            }

            null
        } catch (e: Exception) {
            Log.e(TAG, "获取 $formatType 文件失败: ${e.message}", e)
            null
        }
    }

    /**
     * 调用服务端 PDF→Word 转换
     * 支持两种响应模式：
     * 1. 即时返回：直接返回downloadUrl
     * 2. 任务式：返回taskId，需要轮询状态
     */
    private suspend fun convertPdfToWordViaServer(
        authorization: String,
        pdfUrl: String,
        documentId: Long?
    ): String? = withContext(Dispatchers.IO) {
        try {
            val request = ConvertDto.PdfToWordRequest(
                fileUrl = pdfUrl,
                documentId = documentId,
                mode = "auto"
            )
            val response = convertApi.convertPdfToWordV2(authorization, request)
            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data

                // 优先检查是否即时返回了downloadUrl
                if (!data?.downloadUrl.isNullOrBlank()) {
                    Log.d(TAG, "PDF→Word 即时转换成功: ${data?.downloadUrl}")
                    return@withContext data?.downloadUrl
                }

                // 否则检查是否返回了taskId，需要轮询
                val taskId = data?.taskId
                if (!taskId.isNullOrBlank()) {
                    Log.d(TAG, "PDF→Word 异步任务: $taskId")
                    pollConvertStatusForPdf(authorization, taskId)
                } else {
                    Log.w(TAG, "PDF→Word 响应无效：既无downloadUrl也无taskId")
                    null
                }
            } else {
                Log.w(TAG, "PDF→Word 转换请求失败: ${response.body()?.message}")
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "PDF→Word 转换异常: ${e.message}", e)
            null
        }
    }

    /**
     * 调用服务端 PDF→Excel 转换
     * 支持两种响应模式：
     * 1. 即时返回：直接返回downloadUrl
     * 2. 任务式：返回taskId，需要轮询状态
     */
    private suspend fun convertPdfToExcelViaServer(
        authorization: String,
        pdfUrl: String,
        documentId: Long?
    ): String? = withContext(Dispatchers.IO) {
        try {
            val request = ConvertDto.PdfToExcelRequest(
                fileUrl = pdfUrl,
                documentId = documentId
            )
            val response = convertApi.convertPdfToExcelV2(authorization, request)
            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data

                // 优先检查是否即时返回了downloadUrl
                if (!data?.downloadUrl.isNullOrBlank()) {
                    Log.d(TAG, "PDF→Excel 即时转换成功: ${data?.downloadUrl}")
                    return@withContext data?.downloadUrl
                }

                // 否则检查是否返回了taskId，需要轮询
                val taskId = data?.taskId
                if (!taskId.isNullOrBlank()) {
                    Log.d(TAG, "PDF→Excel 异步任务: $taskId")
                    pollConvertStatusForPdf(authorization, taskId)
                } else {
                    Log.w(TAG, "PDF→Excel 响应无效：既无downloadUrl也无taskId")
                    null
                }
            } else {
                Log.w(TAG, "PDF→Excel 转换请求失败: ${response.body()?.message}")
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "PDF→Excel 转换异常: ${e.message}", e)
            null
        }
    }

    /**
     * 轮询PDF转换任务状态
     */
    private suspend fun pollConvertStatusForPdf(authorization: String, taskId: String): String? {
        val maxAttempts = 60
        val pollInterval = 2000L

        repeat(maxAttempts) {
            try {
                delay(pollInterval)
                val response = convertApi.getConvertStatus(authorization, taskId)
                if (response.isSuccessful) {
                    val data = response.body()?.data
                    when (data?.status) {
                        "completed" -> {
                            Log.d(TAG, "转换完成: ${data.resultUrl}")
                            return data.resultUrl
                        }
                        "failed" -> {
                            Log.w(TAG, "转换失败: ${data.error}")
                            return null
                        }
                        "processing" -> {
                            Log.d(TAG, "转换中... ${data.progress ?: 0}%")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "轮询状态异常: ${e.message}")
            }
        }

        Log.w(TAG, "转换超时")
        return null
    }

    /**
     * 下载Excel文件到本地
     */
    private suspend fun downloadExcelFile(url: String, targetFile: File): Boolean = withContext(Dispatchers.IO) {
        formatDownloadHelper.downloadExcelFile(url, targetFile)
    }

    // ========== 原有转换方法 ==========

    private fun convertWordToImagesForPreview() {
        if (isWordImageConverting) return

        if (!SessionManager.isLoggedIn(this)) {
            showLoginDialog {
                convertWordToImagesForPreview()
            }
            return
        }

        showLoadingState("正在将Word转换为图片...")
        isWordImageConverting = true

        lifecycleScope.launch {
            try {
                val cloudId = getDocumentCloudId()
                val targetId = cloudId ?: documentId
                if (targetId.isBlank()) {
                    showNoContentState("暂无图片信息")
                    return@launch
                }

                // 优先检查本地是否已有缓存的PDF，直接用它转图片
                val cachedPdf = currentPdfFile?.takeIf { it.exists() && it.length() > 0 }
                    ?: getCachedPdfFile()
                if (cachedPdf != null) {
                    Log.d(TAG, "使用本地缓存的PDF转图片: ${cachedPdf.absolutePath}")
                    val imagePaths = renderPdfToImages(cachedPdf)
                    if (imagePaths.isNotEmpty()) {
                        applyLocalImagesWithPersistence(targetId, imagePaths)
                        return@launch
                    }
                }

                if (cloudId.isNullOrBlank()) {
                    showNoContentState("暂无图片信息")
                    return@launch
                }

                val token = SessionManager.token(this@DocumentDetailActivity)
                if (token.isNullOrBlank()) {
                    showErrorState("登录状态失效，请重新登录")
                    return@launch
                }
                val authHeader = "Bearer $token"

                val formatsData = documentFormatsRepository
                    .getDocumentFormats(cloudId, forceRefresh = false)
                    .getOrNull()

                if (formatsData?.pages?.isNotEmpty() == true) {
                    applyFormatsPages(formatsData)
                    return@launch
                }

                if (formatsData?.pdfFormat?.isReady() == true) {
                    val pdfUrl = formatsData.pdfFormat.url
                    if (pdfUrl.isNullOrBlank()) {
                        showErrorState("PDF转图片失败")
                        return@launch
                    }
                    if (!convertPdfUrlToImagesForPreview(pdfUrl, cloudId)) {
                        showErrorState("PDF转图片失败")
                    }
                    return@launch
                }

                val wordUrl = resolveWordSourceUrl(cloudId)
                if (wordUrl.isNullOrBlank()) {
                    showNoContentState("暂无图片信息")
                    return@launch
                }

                val signedWordUrl = if (wordUrl.startsWith("http", ignoreCase = true) &&
                    ossManager.isPrivateOssUrl(wordUrl)
                ) {
                    runCatching { ossManager.generateSignedUrlWithAutoRefresh(wordUrl) }.getOrElse { wordUrl }
                } else {
                    wordUrl
                }

                val wordResponse = requestWordToPdf(authHeader, signedWordUrl, cloudId)
                if (wordResponse == null) {
                    showErrorState("Word转PDF失败")
                    return@launch
                }
                if (!wordResponse.taskId.isNullOrBlank()) {
                    val wordStatus = pollConvertStatus(authHeader, wordResponse.taskId)
                    if (wordStatus?.status != "completed") {
                        showErrorState("Word转PDF失败")
                        return@launch
                    }
                } else if (wordResponse.success != true && wordResponse.downloadUrl.isNullOrBlank()) {
                    showErrorState("Word转PDF失败")
                    return@launch
                }

                // Server-side PDF->images always 404; render locally from the PDF instead.
                val pdfUrl = wordResponse.downloadUrl
                if (!pdfUrl.isNullOrBlank()) {
                    if (!convertPdfUrlToImagesForPreview(pdfUrl, cloudId)) {
                        showErrorState("PDF?????")
                    }
                    return@launch
                }

                val refreshedFormats = documentFormatsRepository
                    .getDocumentFormats(cloudId, forceRefresh = true)
                    .getOrNull()
                val refreshedPdfUrl = refreshedFormats?.pdfFormat?.url
                if (refreshedPdfUrl.isNullOrBlank() ||
                    !convertPdfUrlToImagesForPreview(refreshedPdfUrl, cloudId)
                ) {
                    showErrorState("PDF?????")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Word转图片失败: ${e.message}", e)
                showErrorState("转换失败: ${e.message}")
            } finally {
                isWordImageConverting = false
            }
        }
    }

    private fun convertExcelToImagesForPreview(onSuccess: (() -> Unit)? = null) {
        if (isExcelImageConverting) return

        showLoadingState("???Excel?????...")
        isExcelImageConverting = true

        lifecycleScope.launch {
            try {
                val cloudId = getDocumentCloudId()
                val targetId = cloudId ?: documentId
                if (targetId.isBlank()) {
                    showNoContentState("??????")
                    return@launch
                }

                val formatsData = cloudId?.let {
                    documentFormatsRepository.getDocumentFormats(it, forceRefresh = false).getOrNull()
                }

                if (formatsData?.pages?.isNotEmpty() == true) {
                    applyFormatsPages(formatsData)
                    onSuccess?.invoke()
                    return@launch
                }

                if (formatsData?.pdfFormat?.isReady() == true) {
                    val pdfUrl = formatsData.pdfFormat.url
                    if (!pdfUrl.isNullOrBlank()) {
                        if (!convertPdfUrlToImagesForPreview(pdfUrl, targetId)) {
                            showErrorState("Excel?????")
                        } else {
                            onSuccess?.invoke()
                        }
                        return@launch
                    }
                }

                val excelFile = resolveExcelFileForConversion()
                if (excelFile == null) {
                    showNoContentState("??????")
                    return@launch
                }

                val result = officeToImageService.convertExcelToImages(
                    excelFile,
                    documentTitle.ifBlank { "excel" }
                )
                if (result.isSuccess) {
                    val images = result.getOrThrow()
                    if (images.isNotEmpty()) {
                        applyLocalImagesWithPersistence(targetId, images)
                        onSuccess?.invoke()
                    } else {
                        showErrorState("Excel?????")
                    }
                } else {
                    showErrorState("Excel?????: ${result.exceptionOrNull()?.message}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Excel?????: ${e.message}", e)
                showErrorState("Excel?????: ${e.message}")
            } finally {
                isExcelImageConverting = false
            }
        }
    }

    private suspend fun resolveExcelFileForConversion(): File? {
        currentExcelFile?.takeIf { it.exists() && it.length() > 0 }?.let { return it }

        val cachedExcel = getCachedExcelFile()
        if (cachedExcel != null) {
            currentExcelFile = cachedExcel
            return cachedExcel
        }

        val savedPath = getCachedFormatUrl("excel")
        if (!savedPath.isNullOrBlank()) {
            val savedFile = File(savedPath)
            if (savedFile.exists() && savedFile.length() > 0) {
                currentExcelFile = savedFile
                return savedFile
            }
        }

        if (SessionManager.isLoggedIn(this)) {
            val cloudId = getDocumentCloudId()
            if (cloudId != null) {
                val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "excel")
                if (!cloudUrl.isNullOrBlank()) {
                    val downloadedFile = exportRepository.downloadFormatFromCloud(
                        downloadUrl = cloudUrl,
                        formatType = "excel",
                        documentId = cloudId,
                        targetDir = excelCacheDir
                    )
                    if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                        saveFormatUrlToDatabase("excel", downloadedFile.absolutePath)
                        currentExcelFile = downloadedFile
                        return downloadedFile
                    }
                }
            }
        }

        return null
    }

    /**
     * 获取用于转换的Word文件
     * 优先内存缓存 -> 磁盘缓存 -> 云端下载
     */
    private suspend fun resolveWordFileForConversion(): File? {
        // 1. 优先检查内存中的文件
        currentWordFile?.takeIf { it.exists() && it.length() > 0 }?.let { return it }

        // 2. 检查磁盘缓存
        val cachedWord = getCachedWordFile()
        if (cachedWord != null) {
            currentWordFile = cachedWord
            return cachedWord
        }

        // 3. 从数据库获取本地缓存路径
        val savedPath = getCachedFormatUrl("word")
        if (!savedPath.isNullOrBlank()) {
            val savedFile = File(savedPath)
            if (savedFile.exists() && savedFile.length() > 0) {
                currentWordFile = savedFile
                return savedFile
            }
        }

        // 4. 从云端下载
        if (SessionManager.isLoggedIn(this)) {
            val cloudId = getDocumentCloudId()
            if (cloudId != null) {
                // 优先从 formats API 获取
                var cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "word")

                // 备用从 attachmentUrl 获取
                if (cloudUrl.isNullOrBlank()) {
                    val remoteDoc = documentRepository.getDocument(documentId, forceRefresh = true)
                    cloudUrl = remoteDoc?.attachmentUrl
                }

                if (!cloudUrl.isNullOrBlank()) {
                    // 检查是否是封面图片
                    val lowerUrl = cloudUrl.lowercase()
                    if (!lowerUrl.contains("/icons/") && !lowerUrl.endsWith(".png") &&
                        !lowerUrl.endsWith(".jpg") && !lowerUrl.endsWith(".jpeg")) {

                        val cacheKey = generateCacheKey("docx")
                        val cachedFile = File(wordCacheDir, cacheKey)
                        val downloadSuccess = downloadWordFile(cloudUrl, cachedFile)
                        if (downloadSuccess && cachedFile.exists() && cachedFile.length() > 0) {
                            saveFormatUrlToDatabase("word", cachedFile.absolutePath)
                            currentWordFile = cachedFile
                            return cachedFile
                        }
                    }
                }
            }
        }

        return null
    }

    private suspend fun convertExcelToPdfForPreview(excelFile: File): File? {
        val cachedPdf = getCachedPdfFile()
        if (cachedPdf != null) return cachedPdf

        val result = officeToPdfService.convertExcelToPdf(
            excelFile,
            documentTitle.ifBlank { "excel" }
        )
        if (result.isFailure) {
            Log.w(TAG, "Excel转PDF失败: ${result.exceptionOrNull()?.message}")
            return null
        }

        val pdfFile = result.getOrNull() ?: return null
        if (!pdfFile.exists() || pdfFile.length() == 0L) return null

        val targetFile = File(pdfCacheDir, generateCacheKey("pdf"))
        return try {
            pdfFile.copyTo(targetFile, overwrite = true)

            // 后台上传PDF到云端
            uploadPdfToCloudAsync(targetFile)

            targetFile
        } catch (e: Exception) {
            Log.w(TAG, "复制Excel PDF缓存失败: ${e.message}", e)
            pdfFile
        }
    }

    /**
     * 后台异步上传PDF到云端（不阻塞UI）
     */
    private fun uploadPdfToCloudAsync(pdfFile: File) {
        if (!SessionManager.isLoggedIn(this)) {
            Log.d(TAG, "未登录，跳过PDF云端上传")
            return
        }

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val cloudId = getDocumentCloudId()
                if (cloudId == null) {
                    Log.w(TAG, "无法获取云端文档ID，跳过PDF上传")
                    return@launch
                }

                Log.d(TAG, "☁️ [uploadPdfToCloudAsync] 开始上传PDF到云端 (cloudId=$cloudId)")

                val ossUrl = exportRepository.uploadFormatToCloud(
                    documentId = cloudId,
                    formatType = "pdf",
                    localFile = pdfFile
                )

                if (ossUrl != null) {
                    Log.d(TAG, "✅ [uploadPdfToCloudAsync] PDF上传云端成功: $ossUrl")
                } else {
                    Log.w(TAG, "⚠️ [uploadPdfToCloudAsync] PDF上传云端失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "❌ [uploadPdfToCloudAsync] PDF上传云端异常: ${e.message}", e)
            }
        }
    }

    private suspend fun resolveWordSourceUrl(cloudId: String): String? {
        val formatsData = documentFormatsRepository.getDocumentFormats(cloudId, forceRefresh = false).getOrNull()
        val formatUrl = formatsData?.wordFormat?.url ?: formatsData?.originalFileUrl
        if (!formatUrl.isNullOrBlank() && !isImageUrl(formatUrl)) {
            return formatUrl
        }

        val cloudFormatUrl = exportRepository.getCloudFormatUrl(cloudId, "word")
        if (!cloudFormatUrl.isNullOrBlank() && !isImageUrl(cloudFormatUrl)) {
            return cloudFormatUrl
        }

        val remoteDoc = documentRepository.getDocument(cloudId, forceRefresh = true)
        val attachmentUrl = remoteDoc?.attachmentUrl
        if (!attachmentUrl.isNullOrBlank() && !isImageUrl(attachmentUrl)) {
            return attachmentUrl
        }

        return null
    }

    private fun isImageUrl(url: String): Boolean {
        val cleanUrl = url.substringBefore("?").lowercase()
        return cleanUrl.endsWith(".png") ||
            cleanUrl.endsWith(".jpg") ||
            cleanUrl.endsWith(".jpeg") ||
            cleanUrl.endsWith(".webp") ||
            cleanUrl.endsWith(".gif") ||
            cleanUrl.endsWith(".bmp")
    }

    private fun isImagePath(path: String): Boolean {
        return if (path.startsWith("http", ignoreCase = true)) {
            isImageUrl(path)
        } else {
            val extension = path.substringAfterLast('.', "").lowercase()
            extension in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")
        }
    }

    private fun filterImagePaths(paths: List<String>): List<String> {
        return paths.filter { isImagePath(it) }
    }

    private suspend fun requestWordToPdf(
        authHeader: String,
        wordUrl: String,
        cloudId: String
    ): ConvertDto.WordToPdfResponse? = withContext(Dispatchers.IO) {
        val request = ConvertDto.WordToPdfRequest(
            fileUrl = wordUrl,
            documentId = cloudId.toLongOrNull()
        )
        try {
            val response = convertApi.convertWordToPdf(authHeader, request)
            if (response.isSuccessful && response.body()?.code == 0) {
                response.body()?.data
            } else {
                Log.e(TAG, "Word转PDF请求失败: code=${response.code()}, message=${response.body()?.message}")
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Word转PDF请求异常: ${e.message}", e)
            null
        }
    }

    private suspend fun pollConvertStatus(
        authHeader: String,
        taskId: String
    ): ConvertDto.ConvertStatusResponse? = withContext(Dispatchers.IO) {
        repeat(30) {
            try {
                val response = convertApi.getConvertStatus(authHeader, taskId)
                if (response.isSuccessful && response.body()?.code == 0) {
                    val data = response.body()?.data
                    when (data?.status) {
                        "completed" -> return@withContext data
                        "failed" -> return@withContext data
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "转换状态查询异常: ${e.message}", e)
            }
            delay(1000L)
        }
        null
    }

    private suspend fun refreshPreviewFromFormats(cloudId: String) {
        val formatsResult = documentFormatsRepository.getDocumentFormats(cloudId, forceRefresh = true)
        formatsResult.onSuccess { formatsData ->
            applyFormatsPages(formatsData)
        }.onFailure { error ->
            Log.e(TAG, "刷新formats失败: ${error.message}")
            showNoContentState("暂无图片信息")
        }
    }

    private suspend fun convertPdfUrlToImagesForPreview(pdfUrl: String, cloudId: String): Boolean {
        Log.d(TAG, "📷 [convertPdfUrlToImagesForPreview] 开始下载PDF: ${pdfUrl.take(80)}...")

        val downloadedFile = exportRepository.downloadFormatFromCloud(
            downloadUrl = pdfUrl,
            formatType = "pdf",
            documentId = cloudId,
            targetDir = pdfCacheDir
        )

        if (downloadedFile == null || !downloadedFile.exists() || downloadedFile.length() == 0L) {
            Log.e(TAG, "📷 [convertPdfUrlToImagesForPreview] PDF下载失败: file=${downloadedFile?.absolutePath}, exists=${downloadedFile?.exists()}, size=${downloadedFile?.length()}")
            return false
        }

        Log.d(TAG, "📷 [convertPdfUrlToImagesForPreview] PDF下载成功: ${downloadedFile.absolutePath}, size=${downloadedFile.length()}")

        // 将下载的PDF保存到标准缓存位置，供PDF TAB复用
        val cacheKey = generateCacheKey("pdf")
        val cachedFile = File(pdfCacheDir, cacheKey)
        try {
            if (downloadedFile.absolutePath != cachedFile.absolutePath) {
                downloadedFile.copyTo(cachedFile, overwrite = true)
                Log.d(TAG, "PDF已缓存到标准位置供复用: ${cachedFile.absolutePath}")
            }
            currentPdfFile = cachedFile
            viewModel.currentPdfFile = cachedFile
            // 保存路径到数据库，下次可以直接使用
            saveFormatUrlToDatabase("pdf", cachedFile.absolutePath)
        } catch (e: Exception) {
            Log.w(TAG, "缓存PDF失败，使用原始文件: ${e.message}")
            currentPdfFile = downloadedFile
            viewModel.currentPdfFile = downloadedFile
            // 保存路径到数据库
            saveFormatUrlToDatabase("pdf", downloadedFile.absolutePath)
        }

        val imagePaths = renderPdfToImages(downloadedFile)
        if (imagePaths.isEmpty()) {
            return false
        }

        applyLocalImagesWithPersistence(cloudId, imagePaths)
        return true
    }

    private suspend fun applyLocalImagesWithPersistence(documentId: String, imagePaths: List<String>) {
        val documentService = com.example.lumiscan.data.service.DocumentService.getInstance(this)
        val result = documentService.updatePageImages(documentId, imagePaths)

        result.onSuccess { updatedDoc ->
            val newImages = updatedDoc.pages.sortedBy { it.order }.map { it.imagePath }
            previewImages.clear()
            previewImages.addAll(newImages)
            fullResolutionImages.clear()
            fullResolutionImages.addAll(newImages)
            pageCount = updatedDoc.pageCount

            renderPreviewImages(previewImages)
            showImageView()
        }.onFailure { error ->
            Log.w(TAG, "保存转换图片失败，使用临时预览: ${error.message}")
            previewImages.clear()
            previewImages.addAll(imagePaths)
            fullResolutionImages.clear()
            fullResolutionImages.addAll(imagePaths)
            pageCount = imagePaths.size
            renderPreviewImages(previewImages)
            showImageView()
        }
    }

    private suspend fun renderPdfToImages(pdfFile: File): List<String> = withContext(Dispatchers.IO) {
        Log.d(TAG, "📷 [renderPdfToImages] 开始渲染PDF: ${pdfFile.absolutePath}, size=${pdfFile.length()}")
        val imagePaths = mutableListOf<String>()
        var pdfRenderer: PdfRenderer? = null
        var fileDescriptor: ParcelFileDescriptor? = null

        try {
            fileDescriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            pdfRenderer = PdfRenderer(fileDescriptor)

            val pageCount = pdfRenderer.pageCount
            Log.d(TAG, "📷 [renderPdfToImages] PDF页数: $pageCount")
            if (pageCount == 0) {
                Log.w(TAG, "📷 [renderPdfToImages] PDF无页面")
                return@withContext emptyList()
            }

            val outputDir = File(wordPdfImageCacheDir, "render_${System.currentTimeMillis()}").apply {
                mkdirs()
            }

            val renderDpi = 300f
            val jpegQuality = 90

            for (pageIndex in 0 until pageCount) {
                val page = pdfRenderer.openPage(pageIndex)
                try {
                    val scale = renderDpi / 72f
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)

                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)

                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    val imageFile = File(outputDir, "page_${pageIndex + 1}.jpg")
                    FileOutputStream(imageFile).use { fos ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, fos)
                    }

                    imagePaths.add(imageFile.absolutePath)
                    bitmap.recycle()
                } finally {
                    page.close()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "PDF渲染失败: ${e.message}", e)
            imagePaths.forEach { path ->
                runCatching { File(path).delete() }
            }
            return@withContext emptyList()
        } finally {
            try {
                pdfRenderer?.close()
                fileDescriptor?.close()
            } catch (e: Exception) {
                Log.w(TAG, "关闭PDF资源失败: ${e.message}")
            }
        }

        Log.d(TAG, "📷 [renderPdfToImages] 渲染完成，生成 ${imagePaths.size} 张图片")
        imagePaths
    }

    private suspend fun applyFormatsPages(formatsData: DocumentFormatsRepository.DocumentFormatsData) {
        if (!formatsData.title.isNullOrBlank()) {
            documentTitle = formatsData.title
            binding.tvTitle.text = documentTitle
        }

        // 更新 docType
        if (!formatsData.docType.isNullOrBlank()) {
            docType = formatsData.docType
        }

        if (formatsData.pages.isNotEmpty()) {
            pageCount = formatsData.pages.size
            val sortedPages = formatsData.pages.sortedBy { it.order }
            val newImages = sortedPages
                .mapNotNull { page ->
                    page.thumbnailUrl?.takeIf { it.isNotBlank() }
                        ?: page.imageUrl.takeIf { it.isNotBlank() }
                }
                .toMutableList()
            val newFullImages = sortedPages
                .mapNotNull { page -> page.imageUrl.takeIf { it.isNotBlank() } }
                .toMutableList()

            // 提取原图URL（用于手写擦除等需要显示原图的场景）
            // 需要过滤掉与处理后图片相同的URL（服务端未正确保存原图时会返回相同URL）
            var newOriginalImages = sortedPages
                .mapIndexedNotNull { index, page ->
                    val originalUrl = page.originalImageUrl?.takeIf { it.isNotBlank() }
                    val processedUrl = page.imageUrl
                    // 如果原图URL与处理后URL不同，才认为是有效的原图
                    if (originalUrl != null && originalUrl != processedUrl) {
                        originalUrl
                    } else {
                        null
                    }
                }
                .toMutableList()

            Log.d(TAG, "applyFormatsPages: 服务端返回有效原图数量=${newOriginalImages.size}, 总页数=${sortedPages.size}")

            // 如果服务端返回的原图列表不完整，从本地数据库补充
            if (docType == "handwriting_removal" && newOriginalImages.size < sortedPages.size) {
                val localPages = withContext(Dispatchers.IO) {
                    appDatabase.pageDao().getPagesByDocumentOnce(documentId)
                }
                Log.d(TAG, "applyFormatsPages: 本地数据库页面数量=${localPages.size}")
                if (localPages.isNotEmpty()) {
                    val localOriginalImages = localPages
                        .sortedBy { it.order }
                        .mapNotNull { it.originalImagePath?.takeIf { url -> url.isNotBlank() } }
                    Log.d(TAG, "applyFormatsPages: 本地数据库原图数量=${localOriginalImages.size}")
                    if (localOriginalImages.size > newOriginalImages.size) {
                        newOriginalImages = localOriginalImages.toMutableList()
                        Log.d(TAG, "从本地数据库补充原图列表: ${localOriginalImages.size}张")
                    }
                }
            }

            originalImages.clear()
            originalImages.addAll(newOriginalImages)
            Log.d(TAG, "applyFormatsPages: 最终原图列表大小=${originalImages.size}")

            previewImages.clear()
            previewImages.addAll(newImages)
            fullResolutionImages.clear()
            fullResolutionImages.addAll(newFullImages)

            renderPreviewImages(previewImages)
            showImageView()
            recentDocumentStore.updateDocumentPages(documentId, previewImages)

            // 检查并设置原图切换按钮
            checkAndSetupOriginalImageToggle()
        } else {
            showNoContentState("暂无图片信息")
        }
    }

    /**
     * 处理Word TAB选择
     */
    private fun handleWordTabSelection() {
        Log.d(TAG, "📝 [handleWordTabSelection] 开始处理Word TAB, docType=$docType, " +
            "needRegenerateFormats=$needRegenerateFormats, " +
            "currentWordFile=${currentWordFile?.absolutePath}")

        // 显示/隐藏 Word 编辑按钮（仅 Word 类型文档且已登录时显示）
        updateWordEditButtonVisibility()

        if (isImageDocType(docType)) {
            val images = getHighResolutionImages()
            if (images.isNotEmpty()) {
                lifecycleScope.launch {
                    val cached = resolveWordFileWithBackups(images)
                    if (cached != null && !needRegenerateFormats) {
                        currentWordFile = cached
                        showWordPreview(cached)
                        return@launch
                    }
                    if (!isWordLoading) {
                        isWordLoading = true
                        generateAndUploadFormat("word")
                    }
                }
                return
            }
        }

        // 优先检查内存中的文件引用（可能是本次会话中新生成的，不受needRegenerateFormats影响）
        if (currentWordFile != null && currentWordFile!!.exists() && currentWordFile!!.length() > 0) {
            Log.d(TAG, "📝 [handleWordTabSelection] 使用内存缓存Word: ${currentWordFile!!.absolutePath}")
            showWordPreview(currentWordFile!!)
            return
        }

        // 如果图片未编辑，检查磁盘缓存
        if (!needRegenerateFormats) {
            val cachedWord = getCachedWordFile()
            if (cachedWord != null) {
                Log.d(TAG, "📝 [handleWordTabSelection] 使用磁盘缓存Word: ${cachedWord.absolutePath}")
                currentWordFile = cachedWord
                showWordPreview(cachedWord)
                return
            }
        } else {
            Log.d(TAG, "📝 [handleWordTabSelection] 图片已编辑，跳过磁盘缓存检查，将重新生成Word")
        }

        if (docType == "excel" && getHighResolutionImages().isEmpty()) {
            convertExcelToImagesForPreview { loadWord() }
            return
        }

        // 如果正在加载，不重复请求
        if (isWordLoading || isPdfToWordConverting) {
            return
        }

        // 根据文档类型选择加载方式
        if (docType == "word") {
            if (needRegenerateFormats) {
                Log.d(TAG, "📝 [handleWordTabSelection] 图片已更新，跳过云端Word缓存，改为从图片重新生成")
                loadWord()
            } else {
                // Word类型文档：从云端下载Word附件
                loadWordFromCloud()
            }
        } else if (docType == "pdf") {
            if (currentPdfFile == null && isPdfLoading) {
                pendingPdfWordPreview = true
                showLoadingState("正在加载PDF文档...")
                return
            }
            // PDF类型文档：先生成并持久化图片，再按图片类型流式转换Word
            preparePdfImagesForFormatGeneration { loadWord() }
        } else {
            // 普通图片文档：从图片转换为Word
            loadWord()
        }
    }

    /**
     * 判断是否应该使用分页编辑器
     * 当前条件：Word 类型文档 + 已登录
     */
    private fun shouldUsePaginatedEditor(): Boolean {
        // 需要已登录才能使用分页编辑器（因为需要调用 API）
        if (!com.example.lumiscan.data.local.SessionManager.isLoggedIn(this)) {
            return false
        }
        // 简单检查：如果 documentId 是数字，说明可能是云端 ID
        return documentId.toLongOrNull() != null || documentId.isNotBlank()
    }

    private suspend fun syncWordForEditorIfNeeded(cloudId: String): Boolean {
        if (!needRegenerateFormats) return true

        val wordFile = resolveWordFileForConversion()
        if (wordFile == null || !wordFile.exists() || wordFile.length() == 0L) {
            withContext(Dispatchers.Main) {
                showToast("Word文件未准备好，请先生成预览")
            }
            return false
        }

        withContext(Dispatchers.Main) {
            showToast("正在同步Word到云端...")
        }

        val ossUrl = exportRepository.uploadFormatToCloud(
            documentId = cloudId,
            formatType = "word",
            localFile = wordFile
        )
        if (ossUrl.isNullOrBlank()) {
            withContext(Dispatchers.Main) {
                showToast("同步Word失败，请稍后重试")
            }
            return false
        }

        return true
    }

    /**
     * 更新 Word 编辑按钮的可见性
     * 用户已登录时显示（所有类型文档在 Word TAB 都可以编辑）
     */
    private fun updateWordEditButtonVisibility() {
        val shouldShow = shouldUsePaginatedEditor()
        binding.btnEditWord.visibility = if (shouldShow) View.VISIBLE else View.GONE
        Log.d(TAG, "📝 [updateWordEditButtonVisibility] shouldShow=$shouldShow, docType=$docType")
    }

    /**
     * Word 编辑后刷新预览
     * 从 WordEditorActivity 返回后调用
     * 先调用导出 API 生成新的 DOCX 文件，再下载并预览
     */
    private fun refreshWordPreviewAfterEdit() {
        Log.d(TAG, "📝 [refreshWordPreviewAfterEdit] 开始刷新 Word 预览")

        // 清除本地缓存
        currentWordFile = null
        isWordLoading = true
        showLoadingState("正在生成更新后的Word文档...")

        lifecycleScope.launch {
            try {
                val cloudId = getDocumentCloudId()
                if (cloudId.isNullOrBlank()) {
                    Log.w(TAG, "📝 [refreshWordPreviewAfterEdit] cloudId 为空，跳过刷新")
                    isWordLoading = false
                    binding.loadingContainer.isVisible = false
                    return@launch
                }

                // 1. 调用导出 API 生成新的 DOCX 文件
                Log.d(TAG, "📝 [refreshWordPreviewAfterEdit] 调用导出 API: cloudId=$cloudId")
                val exportResult = wordPaginatedRepository.exportToDocx(cloudId)

                exportResult.onSuccess { fileUrl ->
                    Log.d(TAG, "📝 [refreshWordPreviewAfterEdit] 导出成功: $fileUrl")

                    // 2. 下载新的 Word 文件
                    showLoadingState("正在下载Word文档...")
                    val cacheKey = generateCacheKey("docx")
                    val cachedFile = File(wordCacheDir, cacheKey)

                    // 对 URL 进行签名
                    val signedUrl = if (fileUrl.startsWith("http", true)) {
                        val lower = fileUrl.lowercase()
                        if (!lower.contains("ossaccesskeyid") || !lower.contains("signature")) {
                            runCatching { ossManager.generateSignedUrlWithAutoRefresh(fileUrl) }.getOrElse { fileUrl }
                        } else {
                            fileUrl
                        }
                    } else {
                        fileUrl
                    }

                    val downloadSuccess = downloadWordFile(signedUrl, cachedFile)
                    if (downloadSuccess && cachedFile.exists() && cachedFile.length() > 0) {
                        Log.d(TAG, "📝 [refreshWordPreviewAfterEdit] 下载成功: ${cachedFile.absolutePath}")
                        currentWordFile = cachedFile
                        isWordLoading = false

                        // 保存到本地数据库
                        saveFormatUrlToDatabase("word", cachedFile.absolutePath)

                        // 3. 强制销毁旧的Compose预览composition，确保重新加载最新数据
                        binding.wordComposeView.disposeComposition()
                        showWordPreview(cachedFile)

                        // 4. Word内容已变更，使PDF缓存失效，后续切到PDF tab时将通过后端重新转换
                        invalidatePdfCacheAfterWordEdit(cloudId)
                    } else {
                        Log.e(TAG, "📝 [refreshWordPreviewAfterEdit] 下载失败")
                        isWordLoading = false
                        showErrorState("Word文件下载失败")
                    }
                }.onFailure { error ->
                    Log.e(TAG, "📝 [refreshWordPreviewAfterEdit] DOCX导出失败: ${error.message}", error)
                    isWordLoading = false
                    // DOCX文件导出失败，但paginated数据已保存成功
                    // Compose预览直接使用paginated数据渲染，无需DOCX文件
                    // 强制销毁旧的composition，确保LaunchedEffect重新执行并加载最新数据
                    binding.wordComposeView.disposeComposition()
                    showWordComposePreview()
                    // Word内容已变更，使PDF缓存失效
                    invalidatePdfCacheAfterWordEdit(cloudId)
                }
            } catch (e: Exception) {
                Log.e(TAG, "📝 [refreshWordPreviewAfterEdit] 异常: ${e.message}", e)
                isWordLoading = false
                showErrorState("刷新Word预览失败: ${e.message}")
            }
        }
    }

    /**
     * Word编辑完成后，使PDF缓存失效
     * 确保用户切换到PDF tab时会通过后端重新将更新后的Word转换为PDF
     */
    private fun invalidatePdfCacheAfterWordEdit(cloudId: String) {
        Log.d(TAG, "📝 [invalidatePdfCacheAfterWordEdit] Word编辑完成，使PDF缓存失效")

        // 清除PDF内存缓存
        currentPdfFile = null
        viewModel.currentPdfFile = null
        loadedPdfWebViewPath = null

        // 标记需要从Word重新生成PDF（不设置needRegeneratePdf，因为那会从图片重建）
        wordEditedNeedsPdfRefresh = true

        // 删除磁盘上的PDF缓存文件
        try {
            val pdfCacheKey = generateCacheKey("pdf")
            val pdfFile = File(pdfCacheDir, pdfCacheKey)
            if (pdfFile.exists()) {
                pdfFile.delete()
                Log.d(TAG, "📝 [invalidatePdfCacheAfterWordEdit] 已删除PDF磁盘缓存")
            }
        } catch (e: Exception) {
            Log.e(TAG, "📝 [invalidatePdfCacheAfterWordEdit] 删除PDF磁盘缓存失败: ${e.message}", e)
        }

        // 清除数据库中的PDF路径缓存和云端格式缓存
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                // 清除数据库中保存的PDF文件路径
                saveFormatUrlToDatabase("pdf", "")
                // 清除DocumentFormatsRepository的本地缓存，避免返回旧的PDF URL
                documentFormatsRepository.clearCache(cloudId)
            } catch (e: Exception) {
                Log.e(TAG, "📝 [invalidatePdfCacheAfterWordEdit] 清除PDF数据库缓存失败: ${e.message}", e)
            }
        }
    }

    /**
     * 从paginated数据本地生成DOCX并上传到OSS
     * 用于后端DOCX导出接口不可用时，为word-to-pdf API提供Word文件URL
     * @return 上传成功的OSS URL（已签名），失败返回null
     */
    private suspend fun generateAndUploadDocxFromPaginated(cloudId: String, authHeader: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                // 1. 获取 paginated 数据
                val docResult = wordPaginatedRepository.getOrParseDocument(cloudId, forceParse = false)
                val paginatedDoc = docResult.getOrNull()
                if (paginatedDoc == null) {
                    Log.w(TAG, "📄 [generateAndUploadDocx] 获取paginated数据失败")
                    return@withContext null
                }

                // 2. 本地生成 DOCX
                val docxFile = File(wordCacheDir, "local_paginated_${cloudId}.docx")
                PaginatedDocxGenerator.generate(paginatedDoc, docxFile)

                if (!docxFile.exists() || docxFile.length() == 0L) {
                    Log.w(TAG, "📄 [generateAndUploadDocx] DOCX生成失败")
                    return@withContext null
                }
                Log.d(TAG, "📄 [generateAndUploadDocx] 本地DOCX生成成功: ${docxFile.length()} bytes")

                // 3. 上传到 OSS
                val ossUrl = ossManager.uploadFile(docxFile.absolutePath, "format").getOrNull()
                if (ossUrl.isNullOrBlank()) {
                    Log.w(TAG, "📄 [generateAndUploadDocx] OSS上传失败")
                    return@withContext null
                }
                Log.d(TAG, "📄 [generateAndUploadDocx] OSS上传成功: $ossUrl")

                // 4. 签名URL
                val signedUrl = runCatching {
                    ossManager.generateSignedUrlWithAutoRefresh(ossUrl)
                }.getOrElse { ossUrl }

                return@withContext signedUrl
            } catch (e: Exception) {
                Log.e(TAG, "📄 [generateAndUploadDocx] 异常: ${e.message}", e)
                return@withContext null
            }
        }
    }

    /**
     * 从云端下载Word文档附件
     * 用于Word类型文档的预览
     */
    private fun loadWordFromCloud() {
        isWordLoading = true
        showLoadingState("正在加载Word文档...")

        lifecycleScope.launch {
            try {
                var rawUrl: String? = null

                // 对于 Word 类型文档，从 formats API 获取真正的 Word 文件 URL
                // 不使用 previewImages，因为那里存的是封面图标（PNG），不是 Word 文件
                if (documentId.isNotBlank()) {
                    Log.d(TAG, "从云端获取Word文件URL (docType=word)")

                    val cloudId = getDocumentCloudId()

                    // 1. 优先从 formats API 获取（Word 文件 URL 存储在 formats 表中）
                    if (cloudId != null) {
                        val formatUrl = exportRepository.getCloudFormatUrl(cloudId, "word")
                        if (!formatUrl.isNullOrBlank()) {
                            Log.d(TAG, "从 formats API 获取到 Word URL: $formatUrl")
                            rawUrl = formatUrl
                        }
                    }

                    // 2. 如果 formats API 没有，从文档详情获取 attachmentUrl
                    if (rawUrl.isNullOrBlank()) {
                        val remoteDoc = documentRepository.getDocument(documentId, forceRefresh = true)
                        rawUrl = remoteDoc?.attachmentUrl
                            ?: remoteDoc?.pages?.firstOrNull()?.imagePath
                    }
                }

                if (rawUrl.isNullOrBlank()) {
                    isWordLoading = false
                    showErrorState("无法获取Word文件地址")
                    return@launch
                }

                // 检查 URL 是否是封面图标（PNG），如果是则说明服务端没有返回真正的 Word 文件 URL
                val lowerUrl = rawUrl.lowercase()
                if (lowerUrl.contains("/icons/") || lowerUrl.endsWith(".png") || lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg")) {
                    Log.e(TAG, "获取到的是封面图片而非Word文件: $rawUrl")
                    isWordLoading = false
                    showErrorState("Word文件未找到，请联系客服")
                    return@launch
                }

                Log.d(TAG, "Word文件原始URL: $rawUrl")

                // 检查是否已经是本地文件路径
                if (!rawUrl.startsWith("http", true)) {
                    val localFile = File(rawUrl)
                    if (localFile.exists() && localFile.length() > 0) {
                        Log.d(TAG, "使用本地Word文件: ${localFile.absolutePath}")
                        currentWordFile = localFile
                        isWordLoading = false
                        showWordPreview(localFile)
                        return@launch
                    }
                }

                // 对URL进行签名（如果是OSS私有桶URL且未签名）
                val wordUrl: String = if (rawUrl.startsWith("http", true)) {
                    val lower = rawUrl.lowercase()
                    if (!lower.contains("ossaccesskeyid") || !lower.contains("signature")) {
                        runCatching { ossManager.generateSignedUrlWithAutoRefresh(rawUrl) }.getOrElse { rawUrl }
                    } else {
                        rawUrl
                    }
                } else {
                    rawUrl
                }

                Log.d(TAG, "Word文件签名URL: $wordUrl")

                // 下载Word文件
                val cacheKey = generateCacheKey("docx")
                val cachedFile = File(wordCacheDir, cacheKey)

                val downloadSuccess = downloadWordFile(wordUrl, cachedFile)
                if (downloadSuccess && cachedFile.exists()) {
                    currentWordFile = cachedFile
                    isWordLoading = false
                    showWordPreview(cachedFile)
                } else {
                    isWordLoading = false
                    showErrorState("Word文件下载失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载Word文档失败", e)
                isWordLoading = false
                showErrorState("加载失败: ${e.message}")
            }
        }
    }

    /**
     * 下载Word文件到本地
     */
    private suspend fun downloadWordFile(url: String, targetFile: File): Boolean {
        return formatDownloadHelper.downloadWordFile(url, targetFile)
    }

    /**
     * 下载PDF文件到本地
     * 参考 downloadWordFile() 实现
     */
    private suspend fun downloadPdfFile(url: String, targetFile: File): Boolean {
        return formatDownloadHelper.downloadPdfFile(url, targetFile)
    }

    /**
     * 显示Word预览
     * 使用 Compose 分页预览组件，与 Word 编辑器相同的渲染效果，只读模式
     */
    private fun showWordPreview(wordFile: File) {
        if (currentTabIndex != 2) {
            Log.d(TAG, "showWordPreview: 当前Tab不是Word，忽略更新 (currentTabIndex=$currentTabIndex)")
            return
        }
        if (docType != "word") {
            showLocalWordPreview(wordFile)
            return
        }
        Log.d(TAG, "📝 [showWordPreview] 使用 Compose 分页预览")
        showWordComposePreview()
    }

    /**
     * 非原生 Word 文档生成的 Word 预览使用本地 docx 文件。
     * 这类文档服务端 original_file_url 仍是图片或 PDF，强制走分页解析会被服务端识别成 JPEG/PDF 并返回 422。
     */
    private fun showLocalWordPreview(wordFile: File) {
        if (!isValidWordFile(wordFile)) {
            Log.w(TAG, "showLocalWordPreview: Word文件无效 path=${wordFile.absolutePath}, exists=${wordFile.exists()}, size=${if (wordFile.exists()) wordFile.length() else -1}")
            showErrorState("Word文件不存在或已损坏")
            return
        }

        Log.d(TAG, "📝 [showWordPreview] 非原生Word文档使用本地Word预览: ${wordFile.absolutePath}, docType=$docType")
        showLoadingState("正在加载Word文档...")
        lifecycleScope.launch {
            try {
                val result = localOfficePreviewService.convertWordToHtml(wordFile)
                if (currentTabIndex != 2) {
                    Log.d(TAG, "showLocalWordPreview: 当前Tab不是Word，忽略更新 (currentTabIndex=$currentTabIndex)")
                    return@launch
                }
                result.onSuccess { html ->
                    showLocalHtmlPreview(html, "Word")
                }.onFailure { error ->
                    Log.e(TAG, "本地Word预览失败", error)
                    showErrorState("Word预览失败: ${error.message}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "本地Word预览异常", e)
                showErrorState("Word预览失败: ${e.message}")
            }
        }
    }

    /**
     * 使用 Compose 组件预览 Word（与编辑器相同效果，只读模式）
     */
    private fun showWordComposePreview() {
        // 隐藏其他视图
        binding.ivDocument.isVisible = false
        binding.loadingContainer.isVisible = false
        binding.pdfView.isVisible = false
        binding.pdfWebview.isVisible = false
        binding.rvThumbnails.isVisible = false
        binding.layoutPagination.isVisible = false
        // 显示底部分页器，由 Compose 组件通过回调更新
        binding.layoutDocPagination.isVisible = true
        val safeTotal = wordTotalPages.coerceAtLeast(1)
        val safeCurrent = wordCurrentPage.coerceIn(1, safeTotal)
        wordCurrentPage = safeCurrent
        wordTotalPages = safeTotal
        binding.tvDocPageIndicator.text = "$safeCurrent/$safeTotal"
        binding.btnDocPrevPage.isEnabled = safeCurrent > 1
        binding.btnDocNextPage.isEnabled = safeCurrent < safeTotal

        // 显示 Compose 预览
        binding.wordComposeView.isVisible = true
        binding.wordComposeView.apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MaterialTheme {
                    WordPaginatedPreviewScreen(
                        documentId = documentId,
                        onPageChanged = { currentPage, totalPages ->
                            // 更新底部分页指示器
                            runOnUiThread {
                                wordCurrentPage = currentPage
                                wordTotalPages = totalPages
                                binding.tvDocPageIndicator.text = "$currentPage/$totalPages"
                                binding.btnDocPrevPage.isEnabled = currentPage > 1
                                binding.btnDocNextPage.isEnabled = currentPage < totalPages
                            }
                        },
                        pageCommandFlow = wordPageCommands,
                        showPageIndicator = false
                    )
                }
            }
        }
    }

    // ==================== 以下为在线预览相关代码，暂时保留备用 ====================

    /**
     * 从云端formats获取Word文件URL用于在线预览（暂未使用）
     */
    private suspend fun getWordCloudUrlForPreview(): String? = withContext(Dispatchers.IO) {
        if (!SessionManager.isLoggedIn(this@DocumentDetailActivity)) return@withContext null
        val cloudId = getDocumentCloudId() ?: return@withContext null

        val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "word")
        if (cloudUrl.isNullOrBlank()) return@withContext null

        Log.d(TAG, "从云端formats获取Word URL: $cloudUrl")

        // 如果是OSS私有URL，需要签名
        if (cloudUrl.startsWith("http", true) && ossManager.isPrivateOssUrl(cloudUrl)) {
            runCatching { ossManager.generateSignedUrlWithAutoRefresh(cloudUrl, 3600) }.getOrElse { cloudUrl }
        } else {
            cloudUrl
        }
    }

    /**
     * 使用微软在线Office预览（Word/Excel）
     */
    private fun showOfficeWebView(previewUrl: String, label: String) {
        binding.ivDocument.isVisible = false
        binding.loadingContainer.isVisible = false
        binding.pdfView.isVisible = false
        binding.pdfWebview.isVisible = true
        binding.wordComposeView.isVisible = false
        binding.rvThumbnails.isVisible = false
        binding.layoutPagination.isVisible = false
        binding.layoutDocPagination.isVisible = false

        val webView = binding.pdfWebview
        val viewerUrl = "https://view.officeapps.live.com/op/embed.aspx?src=${Uri.encode(previewUrl)}"

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowFileAccessFromFileURLs = false
        webView.settings.allowUniversalAccessFromFileURLs = false
        webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
        webView.settings.builtInZoomControls = true
        webView.settings.displayZoomControls = false
        // 设置为整页显示
        webView.settings.loadWithOverviewMode = true
        webView.settings.useWideViewPort = true
        // Word适应宽度
        webView.setInitialScale(0)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                hideLoading()
                Log.d(TAG, "$label 在线预览加载完成")
            }

            override fun onReceivedError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                // 只有主框架加载失败才显示错误
                if (request?.isForMainFrame == true) {
                    Log.e(TAG, "$label 预览加载失败: ${error?.description}")
                    // 在线预览失败，尝试 Compose 预览
                    if (label == "Word") {
                        showWordComposePreview()
                    }
                } else {
                    Log.w(TAG, "$label 子资源加载失败: ${request?.url}, ${error?.description}")
                }
            }
        }
        webView.webChromeClient = WebChromeClient()

        Log.d(TAG, "加载${label}在线预览: $viewerUrl")
        webView.loadUrl(viewerUrl)
    }

    /**
     * 处理Excel TAB选择
     */
    private fun handleExcelTabSelection() {
        Log.d(TAG, "📊 [handleExcelTabSelection] 开始处理Excel TAB, docType=$docType, " +
            "needRegenerateFormats=$needRegenerateFormats, " +
            "currentExcelFile=${currentExcelFile?.absolutePath}")

        // 优先检查内存中的文件引用（可能是本次会话中新生成的，不受needRegenerateFormats影响）
        if (currentExcelFile != null && currentExcelFile!!.exists() && currentExcelFile!!.length() > 0) {
            Log.d(TAG, "📊 [handleExcelTabSelection] 使用内存缓存Excel: ${currentExcelFile!!.absolutePath}")
            showExcelPreview(currentExcelFile!!)
            return
        }

        // 如果图片未编辑，检查磁盘缓存
        if (!needRegenerateFormats) {
            val cachedExcel = getCachedExcelFile()
            if (cachedExcel != null) {
                Log.d(TAG, "📊 [handleExcelTabSelection] 使用磁盘缓存Excel: ${cachedExcel.absolutePath}")
                currentExcelFile = cachedExcel
                showExcelPreview(cachedExcel)
                return
            }
        } else {
            Log.d(TAG, "📊 [handleExcelTabSelection] 图片已编辑，跳过磁盘缓存检查，将重新生成Excel")
        }

        // 如果正在加载，不重复请求
        if (isExcelLoading || isPdfToExcelConverting) {
            return
        }

        // 根据文档类型选择加载方式
        if (docType == "excel") {
            if (needRegenerateFormats) {
                Log.d(TAG, "📊 [handleExcelTabSelection] 图片已更新，跳过云端Excel缓存，改为从图片重新生成")
                loadExcel()
            } else {
                // Excel类型文档：从云端下载Excel附件
                loadExcelFromCloud()
            }
        } else if (docType == "pdf") {
            if (currentPdfFile == null && isPdfLoading) {
                pendingPdfExcelPreview = true
                showLoadingState("正在加载PDF文档...")
                return
            }
            // PDF类型文档：先生成并持久化图片，再按图片类型流式转换Excel
            preparePdfImagesForFormatGeneration { loadExcel() }
        } else {
            // 普通图片文档：从图片转换为Excel
            loadExcel()
        }
    }

    /**
     * 显示Excel预览
     * 使用本地POI转换为HTML预览（完整表格结构，模拟Excel界面）
     */
    private fun showExcelPreview(excelFile: File) {
        if (currentTabIndex != 3) {
            Log.d(TAG, "showExcelPreview: 当前Tab不是Excel，忽略更新 (currentTabIndex=$currentTabIndex)")
            return
        }
        if (!isValidExcelFile(excelFile)) {
            Log.w(TAG, "showExcelPreview: Excel文件无效 path=${excelFile.absolutePath}, exists=${excelFile.exists()}, size=${if (excelFile.exists()) excelFile.length() else -1}")
            if (currentExcelFile?.absolutePath == excelFile.absolutePath) {
                currentExcelFile = null
            }
            showErrorState("Excel文件不存在或已损坏")
            return
        }
        showLoadingState("正在准备Excel预览...")
        lifecycleScope.launch {
            try {
                val result = localOfficePreviewService.convertExcelToHtml(excelFile)
                result.onSuccess { html ->
                    showLocalHtmlPreview(html, "Excel")
                }.onFailure { error ->
                    Log.e(TAG, "Excel本地预览失败", error)
                    showErrorState("Excel预览失败: ${error.message}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Excel预览异常", e)
                showErrorState("Excel预览失败: ${e.message}")
            }
        }
    }

    /**
     * 从云端下载Excel文档附件
     * 用于Excel类型文档的预览
     * 参考 loadWordFromCloud() 的实现模式
     */
    private fun loadExcelFromCloud() {
        isExcelLoading = true
        showLoadingState("正在加载Excel文档...")

        lifecycleScope.launch {
            try {
                var rawUrl: String? = null

                // 对于 Excel 类型文档，从 formats API 获取真正的 Excel 文件 URL
                // 不使用 previewImages，因为那里存的是封面图标（PNG），不是 Excel 文件
                if (documentId.isNotBlank()) {
                    Log.d(TAG, "从云端获取Excel文件URL (docType=excel)")

                    val cloudId = getDocumentCloudId()

                    // 1. 优先从 formats API 获取（Excel 文件 URL 存储在 formats 表中）
                    if (cloudId != null) {
                        val formatUrl = exportRepository.getCloudFormatUrl(cloudId, "excel")
                        if (!formatUrl.isNullOrBlank()) {
                            Log.d(TAG, "从 formats API 获取到 Excel URL: $formatUrl")
                            rawUrl = formatUrl
                        }
                    }

                    // 2. 如果 formats API 没有，从文档详情获取 attachmentUrl
                    if (rawUrl.isNullOrBlank()) {
                        val remoteDoc = documentRepository.getDocument(documentId, forceRefresh = true)
                        rawUrl = remoteDoc?.attachmentUrl
                            ?: remoteDoc?.pages?.firstOrNull()?.imagePath
                    }
                }

                if (rawUrl.isNullOrBlank()) {
                    isExcelLoading = false
                    showErrorState("无法获取Excel文件地址")
                    return@launch
                }

                // 检查 URL 是否是封面图标（PNG），如果是则说明服务端没有返回真正的 Excel 文件 URL
                val lowerUrl = rawUrl.lowercase()
                if (lowerUrl.contains("/icons/") || lowerUrl.endsWith(".png") || lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg")) {
                    Log.e(TAG, "获取到的是封面图片而非Excel文件: $rawUrl")
                    isExcelLoading = false
                    showErrorState("Excel文件未找到，请联系客服")
                    return@launch
                }

                Log.d(TAG, "Excel文件原始URL: $rawUrl")

                // 检查是否已经是本地文件路径
                if (!rawUrl.startsWith("http", true)) {
                    val localFile = File(rawUrl)
                    if (localFile.exists() && localFile.length() > 0) {
                        Log.d(TAG, "使用本地Excel文件: ${localFile.absolutePath}")
                        currentExcelFile = localFile
                        isExcelLoading = false
                        showExcelPreview(localFile)
                        return@launch
                    }
                }

                // 对URL进行签名（如果是OSS私有桶URL且未签名）
                val excelUrl: String = if (rawUrl.startsWith("http", true)) {
                    val lower = rawUrl.lowercase()
                    if (!lower.contains("ossaccesskeyid") || !lower.contains("signature")) {
                        runCatching { ossManager.generateSignedUrlWithAutoRefresh(rawUrl) }.getOrElse { rawUrl }
                    } else {
                        rawUrl
                    }
                } else {
                    rawUrl
                }

                Log.d(TAG, "Excel文件签名URL: $excelUrl")

                // 下载Excel文件
                val cacheKey = generateCacheKey("xlsx")
                val cachedFile = File(excelCacheDir, cacheKey)

                val downloadSuccess = downloadExcelFile(excelUrl, cachedFile)
                if (downloadSuccess && cachedFile.exists()) {
                    currentExcelFile = cachedFile
                    isExcelLoading = false
                    showExcelPreview(cachedFile)
                } else {
                    isExcelLoading = false
                    showErrorState("Excel文件下载失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载Excel文档失败", e)
                isExcelLoading = false
                showErrorState("加载失败: ${e.message}")
            }
        }
    }

    /**
     * 生成缓存文件的唯一键
     * 使用文档ID和页数作为稳定标识，加入高分辨率标记区分不同质量的缓存
     */
    private fun generateCacheKey(extension: String): String {
        return formatCacheHelper.generateCacheKey(extension)
    }

    private fun generateWordCacheKeyForImages(images: List<String>): String {
        return formatCacheHelper.generateWordCacheKeyForImages(images)
    }

    private fun getCachedWordFileForImages(images: List<String>): File? {
        return formatCacheHelper.getCachedWordFileForImages(images)
    }

    private fun isValidWordFile(file: File): Boolean {
        return formatCacheHelper.isValidWordFile(file)
    }

    private suspend fun resolveWordFileWithBackups(images: List<String>): File? = withContext(Dispatchers.IO) {
        currentWordFile?.takeIf { isValidWordFile(it) }?.let { return@withContext it }
        if (images.isNotEmpty()) {
            getCachedWordFileForImages(images)?.takeIf { isValidWordFile(it) }?.let { return@withContext it }
        }
        getCachedWordFile()?.takeIf { isValidWordFile(it) }?.let { return@withContext it }
        val savedPath = getCachedFormatUrl("word")
        if (!savedPath.isNullOrBlank()) {
            val savedFile = File(savedPath)
            if (isValidWordFile(savedFile)) {
                return@withContext savedFile
            }
        }
        if (!SessionManager.isLoggedIn(this@DocumentDetailActivity)) return@withContext null
        val cloudId = getDocumentCloudId() ?: return@withContext null
        val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "word")
        if (cloudUrl.isNullOrBlank()) return@withContext null

        val cacheKey = if (images.isNotEmpty()) {
            generateWordCacheKeyForImages(images)
        } else {
            generateCacheKey("docx")
        }
        val targetFile = File(wordCacheDir, cacheKey)
        if (isValidWordFile(targetFile)) {
            return@withContext targetFile
        }

        val signedUrl = if (cloudUrl.startsWith("http", true)) {
            val lower = cloudUrl.lowercase()
            if (!lower.contains("ossaccesskeyid") || !lower.contains("signature")) {
                runCatching { ossManager.generateSignedUrlWithAutoRefresh(cloudUrl) }.getOrElse { cloudUrl }
            } else {
                cloudUrl
            }
        } else {
            cloudUrl
        }

        val downloaded = downloadWordFile(signedUrl, targetFile)
        if (downloaded && isValidWordFile(targetFile)) {
            saveFormatUrlToDatabase("word", targetFile.absolutePath)
            return@withContext targetFile
        }
        null
    }

    /**
     * 获取缓存的Word文件
     * 同时验证文件是否是有效的 Office 文件（ZIP 格式），避免使用错误缓存的图片文件
     */
    private fun getCachedWordFile(): File? {
        val cachedFile = formatCacheHelper.getCachedWordFile()
        return if (isValidWordFile(cachedFile)) {
            cachedFile
        } else {
            Log.w(TAG, "Word缓存无效: path=${cachedFile.absolutePath}, exists=${cachedFile.exists()}, size=${if (cachedFile.exists()) cachedFile.length() else -1}")
            if (currentWordFile?.absolutePath == cachedFile.absolutePath) {
                currentWordFile = null
            }
            null
        }
    }

    /**
     * 获取缓存的Excel文件
     * 同时验证文件是否是有效的 Office 文件（ZIP 格式），避免使用错误缓存的图片文件
     */
    private fun getCachedExcelFile(): File? {
        val cachedFile = formatCacheHelper.getCachedExcelFile()
        return if (isValidExcelFile(cachedFile)) {
            cachedFile
        } else {
            Log.w(TAG, "Excel缓存无效: path=${cachedFile.absolutePath}, exists=${cachedFile.exists()}, size=${if (cachedFile.exists()) cachedFile.length() else -1}")
            if (currentExcelFile?.absolutePath == cachedFile.absolutePath) {
                currentExcelFile = null
            }
            null
        }
    }

    private fun isValidExcelFile(file: File?): Boolean {
        if (file == null || !file.exists() || !file.isFile || file.length() <= 0L) {
            return false
        }
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(2)
                input.read(header) == header.size &&
                    header[0] == 'P'.code.toByte() &&
                    header[1] == 'K'.code.toByte()
            }
        }.getOrDefault(false)
    }

    /**
     * 获取缓存的PDF文件
     * 验证文件是否是有效的PDF格式（以 %PDF 开头）
     */
    private fun getCachedPdfFile(): File? {
        val cachedFile = formatCacheHelper.getCachedPdfFile()
        return if (isValidPdfFile(cachedFile)) {
            cachedFile
        } else {
            discardInvalidPdfFile(cachedFile, "getCachedPdfFile")
            null
        }
    }

    private fun isValidPdfFile(file: File?): Boolean {
        if (file == null || !file.exists() || !file.isFile || file.length() <= 0L) {
            return false
        }

        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(4)
                input.read(header) == header.size && String(header, Charsets.US_ASCII) == "%PDF"
            }
        }.getOrDefault(false)
    }

    private fun discardInvalidPdfFile(file: File?, source: String) {
        file ?: return
        Log.w(TAG, "PDF缓存无效[$source]: path=${file.absolutePath}, exists=${file.exists()}, size=${if (file.exists()) file.length() else -1}")
        if (currentPdfFile?.absolutePath == file.absolutePath) {
            currentPdfFile = null
        }
        if (viewModel.currentPdfFile?.absolutePath == file.absolutePath) {
            viewModel.currentPdfFile = null
        }
        if (loadedPdfWebViewPath == file.absolutePath) {
            loadedPdfWebViewPath = null
        }
        if (file.exists() && file.length() <= 0L) {
            runCatching { file.delete() }
        }
    }

    /**
     * 加载Word文档（支持跨设备同步）
     * 流程:
     * 1. 检查本地数据库是否有保存的文件路径
     * 2. 如果有且文件存在，直接加载
     * 3. 如果已登录，尝试从云端获取
     * 4. 如果云端有，下载到本地
     * 5. 否则调用云端云端API生成（付费接口）并上传到云端
     */
    private fun loadWord() {
        isWordLoading = true
        showLoadingState("正在加载Word文档...")

        lifecycleScope.launch {
            try {
                // 1. 检查本地数据库是否有保存的文件路径
                val savedPath = getCachedFormatUrl("word")
                Log.d(TAG, "🔍 [loadWord] 检查本地数据库: savedPath=$savedPath")

                if (!needRegenerateFormats && savedPath != null) {
                    val savedFile = File(savedPath)
                    if (savedFile.exists() && savedFile.length() > 0) {
                        // 2. 本地文件存在，直接加载
                        Log.d(TAG, "✅ [loadWord] 本地文件存在，直接加载: ${savedFile.absolutePath}")
                        currentWordFile = savedFile
                        isWordLoading = false
                        showWordPreview(savedFile)
                        return@launch
                    } else {
                        Log.w(TAG, "⚠️ [loadWord] 数据库有路径但文件不存在或为空: $savedPath")
                    }
                }

                // 3. 如果图片已编辑，跳过云端缓存，直接重新生成
                if (needRegenerateFormats) {
                    Log.d(TAG, "📝 [loadWord] 图片已编辑，跳过云端缓存，从图片重新生成Word")
                } else if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                    // 如果已登录，尝试从云端获取
                    val cloudId = getDocumentCloudId()
                    if (cloudId != null) {
                        Log.d(TAG, "☁️ [loadWord] 已登录，尝试从云端获取 (cloudId=$cloudId)")
                        showLoadingState("正在检查云端Word文档...")

                        val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "word")
                        if (!cloudUrl.isNullOrEmpty()) {
                            Log.d(TAG, "☁️ [loadWord] 云端有Word文件，开始下载...")
                            showLoadingState("正在下载Word文档...")

                            val downloadedFile = exportRepository.downloadFormatFromCloud(
                                downloadUrl = cloudUrl,
                                formatType = "word",
                                documentId = cloudId,
                                targetDir = wordCacheDir
                            )

                            if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                                Log.d(TAG, "✅ [loadWord] 云端下载成功: ${downloadedFile.absolutePath}")
                                // 保存到本地数据库
                                saveFormatUrlToDatabase("word", downloadedFile.absolutePath)
                                currentWordFile = downloadedFile
                                isWordLoading = false
                                showWordPreview(downloadedFile)
                                return@launch
                            } else {
                                Log.w(TAG, "⚠️ [loadWord] 云端下载失败，将调用云端API生成")
                            }
                        } else {
                            Log.d(TAG, "☁️ [loadWord] 云端无Word文件，将调用云端API生成并上传")
                        }
                    }
                }

                // 4. 本地没有缓存且云端也没有（或图片已编辑），使用流式生成
                Log.d(TAG, "📝 [loadWord] 本地无缓存，开始流式生成...")
                generateAndUploadFormatStreaming("word")
            } catch (e: Exception) {
                Log.e(TAG, "❌ [loadWord] 加载失败: ${e.message}", e)
                isWordLoading = false
                showErrorState("Word加载失败: ${e.message}")
            }
        }
    }

    /**
     * 加载Excel文档（支持跨设备同步）
     * 流程:
     * 1. 检查本地数据库是否有保存的文件路径
     * 2. 如果有且文件存在，直接加载
     * 3. 如果已登录，尝试从云端获取
     * 4. 如果云端有，下载到本地
     * 5. 否则调用云端云端API生成（付费接口）并上传到云端
     */
    private fun loadExcel() {
        isExcelLoading = true
        showLoadingState("正在加载Excel文档...")

        lifecycleScope.launch {
            try {
                // 1. 检查本地数据库是否有保存的文件路径
                val savedPath = getCachedFormatUrl("excel")
                Log.d(TAG, "🔍 [loadExcel] 检查本地数据库: savedPath=$savedPath")

                if (!needRegenerateFormats && savedPath != null) {
                    val savedFile = File(savedPath)
                    if (savedFile.exists() && savedFile.length() > 0) {
                        // 2. 本地文件存在，直接加载
                        Log.d(TAG, "✅ [loadExcel] 本地文件存在，直接加载: ${savedFile.absolutePath}")
                        currentExcelFile = savedFile
                        isExcelLoading = false
                        showExcelPreview(savedFile)
                        return@launch
                    } else {
                        Log.w(TAG, "⚠️ [loadExcel] 数据库有路径但文件不存在或为空: $savedPath")
                    }
                }

                // 3. 如果图片已编辑，跳过云端缓存，直接重新生成
                if (needRegenerateFormats) {
                    Log.d(TAG, "📝 [loadExcel] 图片已编辑，跳过云端缓存，从图片重新生成Excel")
                } else if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                    // 如果已登录，尝试从云端获取
                    val cloudId = getDocumentCloudId()
                    if (cloudId != null) {
                        Log.d(TAG, "☁️ [loadExcel] 已登录，尝试从云端获取 (cloudId=$cloudId)")
                        showLoadingState("正在检查云端Excel文档...")

                        val cloudUrl = exportRepository.getCloudFormatUrl(cloudId, "excel")
                        if (!cloudUrl.isNullOrEmpty()) {
                            Log.d(TAG, "☁️ [loadExcel] 云端有Excel文件，开始下载...")
                            showLoadingState("正在下载Excel文档...")

                            val downloadedFile = exportRepository.downloadFormatFromCloud(
                                downloadUrl = cloudUrl,
                                formatType = "excel",
                                documentId = cloudId,
                                targetDir = excelCacheDir
                            )

                            if (downloadedFile != null && downloadedFile.exists() && downloadedFile.length() > 0) {
                                Log.d(TAG, "✅ [loadExcel] 云端下载成功: ${downloadedFile.absolutePath}")
                                // 保存到本地数据库
                                saveFormatUrlToDatabase("excel", downloadedFile.absolutePath)
                                currentExcelFile = downloadedFile
                                isExcelLoading = false
                                showExcelPreview(downloadedFile)
                                return@launch
                            } else {
                                Log.w(TAG, "⚠️ [loadExcel] 云端下载失败，将调用云端API生成")
                            }
                        } else {
                            Log.d(TAG, "☁️ [loadExcel] 云端无Excel文件，将调用云端API生成并上传")
                        }
                    }
                }

                // 4. 本地没有缓存且云端也没有（或图片已编辑），使用流式生成
                Log.d(TAG, "📝 [loadExcel] 本地无缓存，开始流式生成...")
                generateAndUploadFormatStreaming("excel")
            } catch (e: Exception) {
                Log.e(TAG, "❌ [loadExcel] 加载失败: ${e.message}", e)
                isExcelLoading = false
                showErrorState("Excel加载失败: ${e.message}")
            }
        }
    }

    /**
     * 从本地数据库获取缓存的格式URL
     */
    private suspend fun getCachedFormatUrl(formatType: String): String? {
        return formatStorageHelper.getCachedFormatUrl(formatType)
    }

    private fun resolvePdfSignEditedCacheFile(): File? {
        val candidateIds = linkedSetOf<String>()
        documentId.takeIf { it.isNotBlank() }?.let { candidateIds.add(it) }
        documentId.toLongOrNull()?.toString()?.let { candidateIds.add(it) }

        return candidateIds.firstNotNullOfOrNull { id ->
            File(cacheDir, "pdf_sign_edited/doc_$id.pdf")
                .takeIf { it.exists() && it.length() > 0L }
        }
    }

    /**
     * 获取文档的云端ID（用于API调用）
     * 优先使用数据库中的cloudId，否则尝试将documentId解析为Long
     */
    private suspend fun getDocumentCloudId(): String? {
        return formatStorageHelper.getDocumentCloudId()
    }

    private suspend fun ensureCloudIdForWordEditor(): String? {
        val existingCloudId = getDocumentCloudId()
        if (!existingCloudId.isNullOrBlank()) return existingCloudId
        if (!SessionManager.isLoggedIn(this)) return null

        withContext(Dispatchers.Main) {
            showLoadingState("正在同步文档到云端...")
        }

        val result = withContext(Dispatchers.IO) {
            val documentService = com.example.lumiscan.data.service.DocumentService.getInstance(this@DocumentDetailActivity)
            documentService.syncLocalDocumentToCloud(documentId, docType)
        }

        withContext(Dispatchers.Main) {
            hideLoading()
        }

        val cloudDocument = result.getOrNull()
        if (cloudDocument != null) {
            withContext(Dispatchers.Main) {
                documentId = cloudDocument.id
                isFromScan = false
                isFavorite = cloudDocument.isFavorite
                updateFavoriteIcon()
            }
            return cloudDocument.id
        }

        val error = result.exceptionOrNull()
        Log.e(TAG, "Failed to sync document before Word edit", error)
        withContext(Dispatchers.Main) {
            showToast("同步失败: ${error?.message}")
        }
        return null
    }

    private fun openExportPageWhenReady() {
        lifecycleScope.launch {
            val exportIntent = DocumentExportActivity.createIntent(
                this@DocumentDetailActivity,
                documentId,
                documentTitle,
                docType = docType,
                pageCount = (pageCount.takeIf { it > 0 } ?: previewImages.size).coerceAtLeast(1),
                previewImages = previewImages
            )
            if (!isFinishing && !isDestroyed) {
                startActivity(exportIntent)
            }
        }
    }

    private suspend fun hasPendingSyncChanges(): Boolean {
        if (documentId.isBlank()) return false
        return withContext(Dispatchers.IO) {
            try {
                val entity = documentDao.getDocumentById(documentId)
                val pages = appDatabase.pageDao().getPagesByDocumentOnce(documentId)
                (entity?.isDirty == true) ||
                    (entity?.syncStatus == "pending") ||
                    pages.any { page -> page.isDirty || page.syncStatus == "pending" }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to check pending sync state", e)
                false
            }
        }
    }

    /**
     * 调用云端云端API生成格式文件并上传到OSS（付费接口，支持跨设备同步）
     */
    private suspend fun generateAndUploadFormat(format: String) {
        val formatName = if (format == "word") "Word" else "Excel"
        showLoadingState("正在生成${formatName}文档...")

        val rawImages = getHighResolutionImages()
        Log.d(TAG, "Generating $format with ${rawImages.size} high-resolution images")

        // 对OSS私有桶URL进行签名，避免403错误
        val imagesToConvert = withContext(Dispatchers.IO) {
            rawImages.map { path ->
                if (path.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(path)) {
                    try {
                        val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(path)
                        Log.d(TAG, "Signed URL for $format conversion: ${signedUrl.take(80)}...")
                        signedUrl
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to sign URL for $format conversion: ${e.message}")
                        path
                    }
                } else {
                    path
                }
            }
        }

        try {
            val result = if (format == "word") {
                cloudScanService.convertToWord(imagesToConvert)
            } else {
                cloudScanService.convertToExcel(imagesToConvert)
            }

            result.onSuccess { generatedFile ->
                // 保存到本地持久化目录（filesDir，不会被系统清理）
                val extension = if (format == "word") "docx" else "xlsx"
                val cacheKey = if (format == "word" && isImageDocType(docType)) {
                    generateWordCacheKeyForImages(getHighResolutionImages())
                } else {
                    generateCacheKey(extension)
                }
                val persistDir = if (format == "word") wordCacheDir else excelCacheDir
                val persistedFile = File(persistDir, cacheKey)

                try {
                    generatedFile.copyTo(persistedFile, overwrite = true)
                    if (generatedFile.absolutePath != persistedFile.absolutePath) {
                        generatedFile.delete()
                    }
                    Log.d(TAG, "💾 [generateFormat] $format 文件已保存到持久化目录: ${persistedFile.absolutePath}")
                } catch (e: Exception) {
                    Log.e(TAG, "❌ [generateFormat] 保存 $format 文件失败", e)
                }

                // 保存本地文件路径到数据库
                saveFormatUrlToDatabase(format, persistedFile.absolutePath)

                // 如果已登录，上传到云端实现跨设备同步（后台异步上传，不阻塞预览）
                if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                    var cloudId = getDocumentCloudId()
                    Log.d(TAG, "☁️ [generateFormat] 检查云端上传条件: isLoggedIn=true, cloudId=$cloudId, file=${persistedFile.absolutePath}, fileSize=${persistedFile.length()}")

                    // 若文档尚未同步到云端（如初次创建的扫描文档），先同步再上传，以支持 Word 预览
                    var uploadedSynchronously = false
                    if (cloudId == null && format == "word") {
                        Log.d(TAG, "☁️ [generateFormat] 文档未同步到云端，尝试同步以启用 Word 预览...")
                        val syncedId = ensureCloudIdForWordEditor()
                        if (syncedId != null) {
                            cloudId = syncedId
                            // 同步成功后重新保存格式路径（documentId 已更新为云端 ID）
                            saveFormatUrlToDatabase(format, persistedFile.absolutePath)
                            // 同步上传 word 文件，确保服务端解析 API 能访问到文件
                            withContext(Dispatchers.Main) { showLoadingState("正在上传Word文件...") }
                            try {
                                val ossUrl = exportRepository.uploadFormatToCloud(
                                    documentId = cloudId,
                                    formatType = format,
                                    localFile = persistedFile
                                )
                                if (ossUrl != null) {
                                    Log.d(TAG, "✅ [generateFormat] word 首次上传云端成功: $ossUrl")
                                } else {
                                    Log.w(TAG, "⚠️ [generateFormat] word 首次上传云端失败")
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "❌ [generateFormat] word 首次上传云端异常: ${e.message}", e)
                            }
                            uploadedSynchronously = true
                        } else {
                            Log.w(TAG, "☁️ [generateFormat] 文档同步失败，Word 预览可能不可用")
                        }
                    }

                    if (cloudId != null && !uploadedSynchronously) {
                        Log.d(TAG, "☁️ [generateFormat] 开始后台上传 $format 到云端 (cloudId=$cloudId)")
                        val finalCloudId = cloudId
                        // 使用 lifecycleScope 在后台上传（不阻塞预览显示）
                        lifecycleScope.launch(Dispatchers.IO) {
                            try {
                                val ossUrl = exportRepository.uploadFormatToCloud(
                                    documentId = finalCloudId,
                                    formatType = format,
                                    localFile = persistedFile
                                )
                                if (ossUrl != null) {
                                    Log.d(TAG, "✅ [generateFormat] $format 上传云端成功: $ossUrl")
                                } else {
                                    Log.w(TAG, "⚠️ [generateFormat] $format 上传云端失败")
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "❌ [generateFormat] $format 上传云端异常: ${e.message}", e)
                            }
                        }
                    }
                }

                // 显示预览
                withContext(Dispatchers.Main) {
                    // 格式文件生成成功，重置标志避免重复生成
                    needRegenerateFormats = false
                    if (format == "word") {
                        currentWordFile = persistedFile
                        isWordLoading = false
                        showWordPreview(persistedFile)
                    } else {
                        currentExcelFile = persistedFile
                        isExcelLoading = false
                        showExcelPreview(persistedFile)
                    }
                }
            }.onFailure { error ->
                Log.e(TAG, "$format conversion failed", error)
                withContext(Dispatchers.Main) {
                    if (format == "word") {
                        isWordLoading = false
                    } else {
                        isExcelLoading = false
                    }
                    showErrorState("${formatName}转换失败: ${error.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "$format generation error", e)
            withContext(Dispatchers.Main) {
                if (format == "word") {
                    isWordLoading = false
                } else {
                    isExcelLoading = false
                }
                showErrorState("${formatName}生成失败: ${e.message}")
            }
        }
    }

    /**
     * 流式生成Word/Excel文档
     * 每转换一页就立即在WebView中显示该页内容
     *
     * @param format "word" 或 "excel"
     */
    private suspend fun generateAndUploadFormatStreaming(format: String) {
        val formatName = if (format == "word") "Word" else "Excel"
        val rawImages = getHighResolutionImages()
        val pageCount = rawImages.size

        if (pageCount == 0) {
            if (format == "word") {
                isWordLoading = false
                showNoContentState("暂无Word信息")
            } else {
                isExcelLoading = false
                showNoContentState("暂无Excel信息")
            }
            return
        }

        Log.d(TAG, "Streaming $format generation with $pageCount images")

        // 1. 初始化WebView显示带占位符的HTML
        withContext(Dispatchers.Main) {
            val baseHtml = if (format == "word") {
                localOfficePreviewService.generateStreamingWordHtml(pageCount)
            } else {
                localOfficePreviewService.generateStreamingExcelHtml(pageCount)
            }
            showStreamingHtmlPreview(baseHtml, formatName)
        }

        // 2. 对OSS私有桶URL进行签名
        val imagesToConvert = withContext(Dispatchers.IO) {
            rawImages.map { path ->
                if (path.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(path)) {
                    try {
                        ossManager.generateSignedUrlWithAutoRefresh(path)
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to sign URL: ${e.message}")
                        path
                    }
                } else {
                    path
                }
            }
        }

        try {
            // 3. 使用流式转换方法，每页完成时注入内容到WebView
            val result = if (format == "word") {
                cloudScanService.convertToWordStreaming(imagesToConvert) { pageIndex, pageFile ->
                    // 每完成一页就转换为HTML并注入到WebView
                    val pageHtml = localOfficePreviewService.convertWordPageToHtml(pageFile)
                    pageHtml.onSuccess { html ->
                        withContext(Dispatchers.Main) {
                            injectPageContent(pageIndex, html)
                        }
                    }
                }
            } else {
                cloudScanService.convertToExcelStreaming(imagesToConvert) { pageIndex, pageFile ->
                    val pageHtml = localOfficePreviewService.convertExcelPageToHtml(pageFile)
                    pageHtml.onSuccess { html ->
                        withContext(Dispatchers.Main) {
                            injectPageContent(pageIndex, html)
                        }
                    }
                }
            }

            // 4. 处理最终结果
            result.onSuccess { generatedFile ->
                // 保存到本地持久化目录
                val extension = if (format == "word") "docx" else "xlsx"
                val cacheKey = generateCacheKey(extension)
                val persistDir = if (format == "word") wordCacheDir else excelCacheDir
                val persistedFile = File(persistDir, cacheKey)

                try {
                    generatedFile.copyTo(persistedFile, overwrite = true)
                    if (generatedFile.absolutePath != persistedFile.absolutePath) {
                        generatedFile.delete()
                    }
                    Log.d(TAG, "$format 文件已保存: ${persistedFile.absolutePath}")
                } catch (e: Exception) {
                    Log.e(TAG, "保存 $format 文件失败", e)
                }

                // 保存路径到数据库
                saveFormatUrlToDatabase(format, persistedFile.absolutePath)

                // 后台上传到云端
                if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                    val cloudId = getDocumentCloudId()
                    if (cloudId != null) {
                        lifecycleScope.launch(Dispatchers.IO) {
                            try {
                                val ossUrl = exportRepository.uploadFormatToCloud(
                                    documentId = cloudId,
                                    formatType = format,
                                    localFile = persistedFile
                                )
                                if (ossUrl != null) {
                                    Log.d(TAG, "$format 上传云端成功: $ossUrl")
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "$format 上传云端异常: ${e.message}", e)
                            }
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    // 格式文件生成成功，重置标志避免重复生成
                    needRegenerateFormats = false
                    if (format == "word") {
                        currentWordFile = persistedFile
                        isWordLoading = false
                    } else {
                        currentExcelFile = persistedFile
                        isExcelLoading = false
                    }
                    // 流式显示已完成，自动切换到完整预览，避免二次点击TAB才正常
                    if (format == "word" && currentTabIndex == 2) {
                        showWordPreview(persistedFile)
                    }
                    if (format == "excel" && currentTabIndex == 3) {
                        showExcelPreview(persistedFile)
                    }
                    Log.d(TAG, "$format 流式转换完成")
                }
            }.onFailure { error ->
                Log.e(TAG, "$format streaming conversion failed", error)
                withContext(Dispatchers.Main) {
                    if (format == "word") {
                        isWordLoading = false
                    } else {
                        isExcelLoading = false
                    }
                    showErrorState("${formatName}转换失败: ${error.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "$format streaming generation error", e)
            withContext(Dispatchers.Main) {
                if (format == "word") {
                    isWordLoading = false
                } else {
                    isExcelLoading = false
                }
                showErrorState("${formatName}生成失败: ${e.message}")
            }
        }
    }

    /**
     * 显示流式HTML预览（带占位符的基础HTML）
     */
    private fun showStreamingHtmlPreview(
        html: String,
        label: String,
        onReady: (() -> Unit)? = null
    ) {
        val expectedTab = if (label == "Word") 2 else 3
        if (currentTabIndex != expectedTab) {
            Log.d(TAG, "showStreamingHtmlPreview: 当前Tab不匹配($label)，忽略更新")
            return
        }
        binding.ivDocument.isVisible = false
        binding.loadingContainer.isVisible = false
        binding.pdfView.isVisible = false
        binding.pdfWebview.isVisible = true
        binding.wordComposeView.isVisible = false
        binding.rvThumbnails.isVisible = false
        binding.layoutPagination.isVisible = false
        // Word显示文档分页按钮，Excel不显示
        binding.layoutDocPagination.isVisible = (label == "Word")

        loadedPdfWebViewPath = null

        val webView = binding.pdfWebview
        webView.removeJavascriptInterface("android")
        webView.addJavascriptInterface(WebAppInterface(), "android")

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
            builtInZoomControls = true
            displayZoomControls = false
            setLoadWithOverviewMode(true)
            setUseWideViewPort(true)
            defaultTextEncodingName = "UTF-8"
            textZoom = 100
        }

          webView.webViewClient = object : WebViewClient() {
              override fun onPageFinished(view: WebView?, url: String?) {
                  super.onPageFinished(view, url)
                  Log.d(TAG, "$label 流式预览初始化完成")
                  onReady?.invoke()
              }
          }
        webView.webChromeClient = WebChromeClient()

        webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    /**
     * 通过JavaScript注入页面内容到WebView占位符
     */
    private fun injectPageContent(pageIndex: Int, htmlContent: String) {
        if (currentTabIndex != 2 && currentTabIndex != 3) {
            return
        }
        val escapedHtml = htmlContent
            .replace("\\", "\\\\")
            .replace("`", "\\`")
            .replace("\$", "\\\$")
            .replace("\n", "\\n")
            .replace("\r", "")

        val js = "javascript:if(typeof replacePage === 'function') replacePage($pageIndex, `$escapedHtml`);"
        binding.pdfWebview.evaluateJavascript(js) { result ->
            Log.d(TAG, "注入第 ${pageIndex + 1} 页内容完成")
        }
    }

    /**
     * 上传格式文件到OSS
     */
    private suspend fun uploadFormatToOss(file: File, format: String): String? {
        return withContext(Dispatchers.IO) {
            try {
                // 使用 "format" 作为文件类型，让 OSSManager 处理路径生成
                val result = ossManager.uploadFile(file.absolutePath, "format")
                result.fold(
                    onSuccess = { ossUrl ->
                        Log.d(TAG, "Uploaded $format to OSS: $ossUrl")
                        ossUrl
                    },
                    onFailure = { error ->
                        Log.e(TAG, "OSS upload failed: ${error.message}")
                        null
                    }
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to upload $format to OSS", e)
                null
            }
        }
    }

    /**
     * 保存格式文件路径到本地数据库（仅本地持久化，不同步云端）
     * 跨设备需要重新生成
     */
    private suspend fun saveFormatUrlToDatabase(format: String, filePath: String) {
        formatStorageHelper.saveFormatUrlToDatabase(format, filePath)
    }

    /**
     * 使用Intent打开文件
     */
    private fun openFileWithIntent(file: File, mimeType: String) {
        try {
            val uri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                file
            )

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
            } else {
                // 没有可用的应用，尝试分享
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, "打开文件"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open file", e)
            showToast("无法打开文件: ${e.message}")
        }
    }

    /**
     * 获取用于文档生成的高分辨率图片列表
     * 优先使用原图路径，如果没有则回退到预览图路径
     */
    private fun getHighResolutionImages(): List<String> {
        if (localExportImages.isNotEmpty() && localExportImages != fullResolutionImages) {
            return localExportImages
        }
        if (fullResolutionImages.isEmpty()) {
            return previewImages
        }
        if (previewImages.isEmpty()) {
            return fullResolutionImages
        }

        val previewHasLocal = previewImages.any { it.isNotBlank() && !it.startsWith("http", true) }
        val fullHasLocal = fullResolutionImages.any { it.isNotBlank() && !it.startsWith("http", true) }
        if (!previewHasLocal || fullHasLocal) {
            return fullResolutionImages
        }

        // 预览里有本地编辑图（如印章），但高清图全是远程URL时，用本地路径覆盖对应页
        val merged = fullResolutionImages.toMutableList()
        val count = minOf(merged.size, previewImages.size)
        var replaced = false
        for (index in 0 until count) {
            val previewPath = previewImages[index]
            if (previewPath.isNotBlank() && !previewPath.startsWith("http", true)) {
                if (merged[index] != previewPath) {
                    merged[index] = previewPath
                    replaced = true
                }
            }
        }
        return if (replaced) merged else fullResolutionImages
    }

    /**
     * Load PDF
     */
    private fun loadPdf() {
        // Logic moved to ViewModel
    }

    private fun showLoadingState(message: String, keepImagesVisible: Boolean = false) {
        if (keepImagesVisible) {
            // 增强过程中保持图片可见，只显示loading动画（不显示文字）
            binding.ivDocument.isVisible = true
            binding.rvThumbnails.isVisible = previewImages.isNotEmpty()
            binding.pdfView.isVisible = false
            binding.pdfWebview.isVisible = false
            binding.wordComposeView.isVisible = false
            binding.loadingContainer.isVisible = true
            binding.tvLoadingText.isVisible = false  // 增强时不显示文字
        } else {
            // 完全隐藏图片，显示loading和文字
            binding.ivDocument.isVisible = false
            binding.pdfView.isVisible = false
            binding.pdfWebview.isVisible = false
            binding.wordComposeView.isVisible = false
            binding.loadingContainer.isVisible = true
            binding.tvLoadingText.isVisible = true
            binding.tvLoadingText.text = message
            binding.rvThumbnails.isVisible = false
        }
    }

    private fun setProcessingUiLocked(locked: Boolean) {
        if (isProcessingLocked == locked) return
        isProcessingLocked = locked
        setTabsEnabled(!locked)
        if (locked) {
            startProcessingMonitor()
        } else {
            processingMonitorJob?.cancel()
            processingMonitorJob = null
        }
    }

    /**
     * 显示错误状态（在预览区域显示错误信息）
     */
    private fun showErrorState(message: String) {
        binding.ivDocument.isVisible = false
        binding.pdfView.isVisible = false
        binding.pdfWebview.isVisible = false
        binding.wordComposeView.isVisible = false
        binding.loadingContainer.isVisible = true
        binding.tvLoadingText.text = message
        binding.rvThumbnails.isVisible = false
    }

    inner class WebAppInterface {
        @android.webkit.JavascriptInterface
        fun onPageChanged(page: Int, total: Int) {
            runOnUiThread {
                if (currentTabIndex != 1) return@runOnUiThread
                binding.tvDocPageIndicator.text = "$page/$total"
                binding.btnDocPrevPage.isEnabled = page > 1
                binding.btnDocNextPage.isEnabled = page < total
            }
        }
    }

    /**
     * 显示PDF视图
     * @param pdfFile PDF文件
     * @param initialPage 初始页码（1-based），默认为0表示使用currentPreviewIndex同步
     */
    private fun showPdfView(pdfFile: File, initialPage: Int = 0) {
        if (currentTabIndex != 1) {
            Log.d(TAG, "showPdfView: 当前Tab不是PDF，忽略更新")
            return
        }
        if (!isValidPdfFile(pdfFile)) {
            discardInvalidPdfFile(pdfFile, "showPdfView")
            if (getHighResolutionImages().isNotEmpty()) {
                Log.w(TAG, "showPdfView: PDF文件无效，改为从图片重新生成")
                generatePdfAndUpload()
            } else {
                showErrorState("PDF文件不存在或已损坏")
            }
            return
        }
        binding.ivDocument.isVisible = false
        binding.loadingContainer.isVisible = false
        binding.pdfView.isVisible = false
        binding.pdfWebview.isVisible = true
        binding.wordComposeView.isVisible = false
        binding.rvThumbnails.isVisible = false
        binding.layoutPagination.isVisible = false
        binding.layoutDocPagination.isVisible = true // Ensure visible for PDF

        // 计算目标页码：如果传入了initialPage则使用，否则使用当前图片索引同步
        val targetPage = if (initialPage > 0) initialPage else (currentPreviewIndex + 1)
        binding.btnDocPrevPage.isEnabled = targetPage > 1
        binding.btnDocNextPage.isEnabled = true

        val webView = binding.pdfWebview
        val pdfPath = pdfFile.absolutePath

        // 如果WebView已经加载了相同的PDF，只需要跳转页码，不需要重新加载
        if (loadedPdfWebViewPath == pdfPath &&
            webView.url?.contains("pdfjs_viewer.html") == true &&
            pdfFile.exists() &&
            pdfFile.length() > 0
        ) {
            Log.d(TAG, "PDF already loaded, just jumping to page: $targetPage")
            webView.evaluateJavascript("javascript:if(window.goToPage) window.goToPage($targetPage, true);", null)
            return
        }

        Log.d(TAG, "Loading PDF in WebView: $pdfPath, size: ${pdfFile.length()}, targetPage: $targetPage")

        webView.addJavascriptInterface(WebAppInterface(), "android")

        val pdfUrl = Uri.fromFile(pdfFile).toString() // file:///... absolute path
        // 添加时间戳参数防止 WebView 缓存旧的 PDF 内容
        val cacheBuster = pdfFile.lastModified()
        val assetUrl = "file:///android_asset/pdfjs_viewer.html?file=${Uri.encode(pdfUrl)}&page=$targetPage&t=$cacheBuster"

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowFileAccessFromFileURLs = true
            allowUniversalAccessFromFileURLs = true
            cacheMode = WebSettings.LOAD_DEFAULT
            builtInZoomControls = true
            displayZoomControls = false
            setLoadWithOverviewMode(true)
            setUseWideViewPort(true)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                // 页面加载完成，记录已加载的PDF路径
                loadedPdfWebViewPath = pdfPath
                // 隐藏loading
                if (binding.loadingContainer.isVisible) {
                    binding.loadingContainer.isVisible = false
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                // 只有主框架加载失败才显示错误
                if (request?.isForMainFrame == true) {
                    Log.e(TAG, "WebView load error: ${error?.description}")
                    loadedPdfWebViewPath = null  // 加载失败，清除记录
                    showErrorState("PDF加载失败，请尝试导出查看")
                } else {
                    Log.w(TAG, "PDF 子资源加载失败: ${request?.url}, ${error?.description}")
                }
            }
        }
        webView.webChromeClient = WebChromeClient()

        webView.loadUrl(assetUrl)
    }

    /**
     * 本地HTML预览（用于Word/Excel本地渲染）
     * @param html HTML内容
     * @param label 标签（"Word"或"Excel"）
     * @param initialPage 初始页码（1-based），默认为0表示使用currentPreviewIndex同步
     */
    private fun showLocalHtmlPreview(html: String, label: String, initialPage: Int = 0) {
        val expectedTab = if (label == "Word") 2 else 3
        if (currentTabIndex != expectedTab) {
            Log.d(TAG, "showLocalHtmlPreview: 当前Tab不匹配($label)，忽略更新")
            return
        }
        binding.ivDocument.isVisible = false
        binding.loadingContainer.isVisible = false
        binding.pdfView.isVisible = false
        binding.pdfWebview.isVisible = true
        binding.wordComposeView.isVisible = false
        binding.rvThumbnails.isVisible = false
        binding.layoutPagination.isVisible = false
        // Only show doc pagination for Word (label == "Word"), Excel has its own tab switching in HTML or scrolling
        binding.layoutDocPagination.isVisible = (label == "Word")

        // 清除PDF加载标记，因为WebView将加载新内容
        loadedPdfWebViewPath = null

        val webView = binding.pdfWebview
        // Re-add interface (needed if webview was reset or for safety)
        webView.removeJavascriptInterface("android") // Remove old one to be safe
        webView.addJavascriptInterface(WebAppInterface(), "android")

        // 计算目标页码：如果传入了initialPage则使用，否则使用当前图片索引同步
        val targetPage = if (initialPage > 0) initialPage else (currentPreviewIndex + 1)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            cacheMode = WebSettings.LOAD_DEFAULT
            builtInZoomControls = true
            displayZoomControls = false
            setLoadWithOverviewMode(true)
            setUseWideViewPort(true)
            // 设置默认文本编码
            defaultTextEncodingName = "UTF-8"
            textZoom = 100
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (binding.loadingContainer.isVisible) {
                    binding.loadingContainer.isVisible = false
                }
                // Word预览加载完成后，跳转到指定页码（需要等待分页完成）
                if (label == "Word" && targetPage > 1) {
                    view?.postDelayed({
                        view.evaluateJavascript("javascript:if(window.goToPage) window.goToPage($targetPage);", null)
                    }, 300) // 等待paginateContent完成（150ms + 缓冲）
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    Log.e(TAG, "$label 本地预览加载失败: ${error?.description}")
                    showErrorState("$label 预览加载失败")
                }
            }
        }
        webView.webChromeClient = WebChromeClient()

        // 使用loadDataWithBaseURL加载HTML内容
        webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun shouldBlockAction(): Boolean {
        syncProcessingLockState()
        if (!isProcessingLocked) return false
        showToast(getString(R.string.document_processing_wait))
        return true
    }

    private fun runOnUiIfActive(action: () -> Unit) {
        if (!isUiActive) return
        runOnUiThread {
            if (isUiActive && !isFinishing && !isDestroyed) {
                action()
            }
        }
    }

    private fun syncProcessingLockState() {
        if (documentId.isBlank()) return
        val shouldLock = processingDocumentIds.contains(documentId) || isAwaitingProcessingRefresh
        if (shouldLock) {
            setProcessingUiLocked(true)
        } else if (isProcessingLocked) {
            setProcessingUiLocked(false)
        }
    }

    private fun setTabsEnabled(enabled: Boolean) {
        binding.tabLayout.isEnabled = enabled
        val tabStrip = binding.tabLayout.getChildAt(0) as? ViewGroup ?: return
        for (index in 0 until tabStrip.childCount) {
            tabStrip.getChildAt(index).isEnabled = enabled
        }
    }

    private suspend fun reloadPagesFromLocalIfAvailable(reason: String, force: Boolean = false) {
        // 仅在 force=true 时（如增强/去手写处理完成后）才从 DB 刷新，其余场景跳过
        if (!force) return
        if (documentId.isBlank()) return
        val pages = withContext(Dispatchers.IO) {
            appDatabase.pageDao().getPagesByDocumentOnce(documentId)
        }
        if (pages.isEmpty()) return
        val sorted = pages.sortedBy { it.order }
        val newImages = sorted.mapNotNull { page ->
            page.thumbPath?.takeIf { it.isNotBlank() }
                ?: page.imagePath?.takeIf { it.isNotBlank() }
        }
        if (newImages.isEmpty()) return
        if (newImages != previewImages) {
            Log.d(TAG, "reloadPagesFromLocalIfAvailable: reason=$reason, count=${newImages.size}")
            applyLocalPages(pages)
            recentDocumentStore.updateDocumentPages(documentId, previewImages)
        }
    }

    private fun markProcessingFinishedAndRefresh(reason: String) {
        if (documentId.isBlank()) return
        if (isAwaitingProcessingRefresh) return
        isAwaitingProcessingRefresh = true
        setProcessingUiLocked(true)
        lifecycleScope.launch {
            try {
                reloadPagesFromLocalIfAvailable(reason, force = true)
                awaitPendingPreviewSigningRefresh(reason)
            } finally {
                isAwaitingProcessingRefresh = false
                setProcessingUiLocked(false)
            }
        }
    }

    /**
     * 等待签名触发的二次刷新完成后再解锁，避免处理中与可操作状态交错
     */
    private suspend fun awaitPendingPreviewSigningRefresh(reason: String) {
        val pendingJob = pendingPreviewSigningJob ?: return
        if (!pendingJob.isActive) return
        Log.d(TAG, "awaitPendingPreviewSigningRefresh: reason=$reason, 等待二次刷新完成")
        val finished = withTimeoutOrNull(5000L) {
            pendingJob.join()
            true
        } ?: false
        if (!finished) {
            Log.w(TAG, "awaitPendingPreviewSigningRefresh: 等待超时，继续解锁")
        }
    }

    private fun loadLocalPagesIfAny(reason: String) {
        // 不再从本地 DB 读取页面，页面数据以内存/云端为准
    }

    private suspend fun ensureLocalPagesFromOriginals() {
        if (documentId.isBlank() || originalImagePaths.isEmpty()) return
        val existingCount = appDatabase.pageDao().getPagesByDocumentOnce(documentId).size
        if (existingCount >= originalImagePaths.size) return
        try {
            val documentService = com.example.lumiscan.data.service.DocumentService.getInstance(this@DocumentDetailActivity)
            documentService.updatePageImages(documentId, originalImagePaths.toList())
            Log.d(TAG, "ensureLocalPagesFromOriginals: 补全本地页面 ${originalImagePaths.size} 张")
        } catch (e: Exception) {
            Log.e(TAG, "ensureLocalPagesFromOriginals: 补全本地页面失败: ${e.message}", e)
        }
    }

    private fun startProcessingMonitor() {
        if (documentId.isBlank()) return
        if (processingMonitorJob?.isActive == true) return
        processingMonitorJob = lifecycleScope.launch {
            while (isProcessingLocked) {
                delay(1000)
                if (!processingDocumentIds.contains(documentId)) {
                    markProcessingFinishedAndRefresh("processing_finished")
                    break
                }
            }
        }
    }


    /**
     * 检查登录状态并开始后台处理流程
     * 流程：
     * - 已登录：直接开始后台处理（压缩→增强→上传OSS→create-from-files→缓存本地）
     * - 未登录：弹出登录弹窗
     *   - 登录成功：开始后台处理
     *   - 取消登录：提示"需要登录才能保存"，进入仅预览模式
     */
    private fun checkLoginAndStartProcess() {
        if (SessionManager.isLoggedIn(this)) {
            // 已登录，直接开始后台处理（使用Activity的方法，支持原图+处理图同步）
            Log.d(TAG, "checkLoginAndStartProcess: 已登录，开始后台处理")
            startBackgroundEnhance()
        } else {
            // 未登录，弹出登录弹窗
            Log.d(TAG, "checkLoginAndStartProcess: 未登录，弹出登录弹窗")
            showLoginDialogForProcess()
        }
    }

    /**
     * 显示登录弹窗（用于后台处理流程）
     * 登录成功后开始后台处理，取消登录则进入仅预览模式
     */
    private fun showLoginDialogForProcess() {
        val dialog = LoginBottomSheetDialogFragment()
        dialog.onLoginSuccess = {
            Log.d(TAG, "showLoginDialogForProcess: 登录成功，开始后台处理")
            startBackgroundEnhance()
        }
        dialog.onDismissWithoutLogin = {
            Log.d(TAG, "showLoginDialogForProcess: 用户取消登录，进入仅预览模式")
            isPreviewOnly = true
            Toast.makeText(this, "需要登录才能保存文档", Toast.LENGTH_LONG).show()
        }
        dialog.show(supportFragmentManager, "LoginBottomSheetForProcess")
    }

    /**
     * 显示登录弹窗
     */
    private fun showLoginDialog(onSuccess: (() -> Unit)? = null) {
        val dialog = LoginBottomSheetDialogFragment()
        dialog.onLoginSuccess = {
            onSuccess?.invoke()
        }
        dialog.show(supportFragmentManager, "LoginBottomSheet")
    }

    /**
     * 获取或下载远程图片到本地缓存
     * 委托给DocumentImageProvider统一管理
     */
    private suspend fun downloadImageToLocal(url: String, index: Int): String? {
        return imageProvider.getLocalPathBlocking(url, documentId, "${documentId}_${index}")
    }

    /**
     * 确保编辑用到本地文件，远程URL会先下载到缓存
     * 使用DocumentImageProvider统一管理
     */
    private suspend fun ensureLocalImageForEdit(url: String, index: Int): String? {
        return imageProvider.getLocalPathBlocking(url, documentId, "${documentId}_${index}")
    }

    /**
     * 导出当前文档（根据当前Tab选择的格式）
     */
    private fun exportCurrentDocument() {
        // 检查登录状态
        if (!SessionManager.isLoggedIn(this)) {
            showLoginDialog {
                exportCurrentDocument()
            }
            return
        }

        // 详情页只负责进入导出页，会员/配额统一由导出页内各操作处理。
        executeExport()
    }

    /**
     * 执行导出操作并消耗配额
     */
    private fun executeExport() {
        // 详情页所有导出入口统一落到导出分享页，避免不同 Tab 再走系统分享弹窗。
        openExportPageWhenReady()
        consumeExportQuota()
    }

    /**
     * 消耗导出配额
     */
    private fun consumeExportQuota() {
        FeatureQuotaManager.consumeAsync(
            context = this,
            featureKey = FeatureKey.DOCUMENT_SCAN,
            showToast = false,
            onExhausted = {
                VipUpgradeDialog.newInstance().show(supportFragmentManager, VipUpgradeDialog.TAG)
            }
        )
    }

    /**
     * 导出PDF文件
     */
    private fun exportPdf() {
        val pdfFile = currentPdfFile
        if (pdfFile == null || !pdfFile.exists()) {
            showToast("PDF文件尚未生成，请稍候")
            return
        }
        shareFile(pdfFile, "application/pdf")
    }

    /**
     * 导出Word文件
     */
    private fun exportWord() {
        lifecycleScope.launch {
            val images = if (isImageDocType(docType)) {
                getHighResolutionImages()
            } else {
                emptyList()
            }
            val cached = resolveWordFileWithBackups(images)
            if (cached != null) {
                currentWordFile = cached
                shareFile(cached, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                return@launch
            }
            if (docType == "word") {
                val remoteWord = resolveWordFileForConversion()
                if (remoteWord != null) {
                    currentWordFile = remoteWord
                    shareFile(remoteWord, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                    return@launch
                }
            }
            val shouldRegenerate = isImageDocType(docType) && images.isNotEmpty()
            if (shouldRegenerate) {
                isWordLoading = true
                generateAndUploadFormat("word")
            }
            val wordFile = currentWordFile
            if (wordFile == null || !wordFile.exists()) {
                showToast("Word文件尚未生成，请稍候")
                return@launch
            }
            shareFile(wordFile, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        }
    }

    private fun isImageDocType(docType: String?): Boolean {
        return docType.isNullOrBlank() || docType == "image"
    }

    /**
     * 导出Excel文件
     */
    private fun exportExcel() {
        val excelFile = currentExcelFile
        if (excelFile == null || !excelFile.exists()) {
            showToast("Excel文件尚未生成，请稍候")
            return
        }
        shareFile(excelFile, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    }

    /**
     * 分享文件
     */
    private fun shareFile(file: File, mimeType: String) {
        try {
            val uri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                file
            )

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "导出文件"))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share file", e)
            showToast("导出失败: ${e.message}")
        }
    }

    private fun showFeatureTodo(@StringRes labelRes: Int) {
        val label = getString(labelRes)
        showToast(getString(R.string.feature_in_development, label))
    }

    private fun setupThumbnailRecyclerView() {
        thumbnailAdapter = ThumbnailAdapter { index, path ->
            if (currentPreviewIndex != index) {
                currentPreviewIndex = index
                // 如果当前处于显示原图状态，显示对应索引的原图
                if (isShowingOriginal && originalImages.isNotEmpty()) {
                    val originalPath = originalImages.getOrNull(index)
                    if (originalPath != null) {
                        showPreviewImage(originalPath)
                    } else {
                        showPreviewImage(path)
                    }
                } else {
                    showPreviewImage(path)
                }
                thumbnailAdapter.setSelectedIndex(index)
                binding.rvThumbnails.smoothScrollToPosition(index)
                // 更新页码指示器
                updateImageIndicator()
            }
        }
        binding.rvThumbnails.apply {
            layoutManager = LinearLayoutManager(this@DocumentDetailActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = thumbnailAdapter
        }
    }

    private fun renderPreviewImages(images: List<String>) {
        Log.w("PAGE_TRACE", "【9.render渲染】页数=${images.size}", Throwable("调用栈"))
        val imagePaths = filterImagePaths(images)
        if (imagePaths.isEmpty()) {
            binding.rvThumbnails.isVisible = false
            binding.ivDocument.setImageDrawable(null)
            return
        }

        binding.rvThumbnails.isVisible = true

        // Ensure adapter is initialized before using it
        if (!::thumbnailAdapter.isInitialized) {
            setupThumbnailRecyclerView()
        }

        // 检查是否有需要签名的URL
        if (imagePaths != previewImages) {
            previewImages.clear()
            previewImages.addAll(imagePaths)
        }

        val needsSigning = imagePaths.any { url ->
            url.startsWith("http", ignoreCase = true) &&
            ossManager.isPrivateOssUrl(url) &&
            !url.contains("Signature", ignoreCase = true) &&
            !url.contains("OSSAccessKeyId", ignoreCase = true)
        }

        if (needsSigning) {
            Log.d(TAG, "renderPreviewImages: 检测到未签名的私有OSS URL，异步签名中...")
            // 等待签名完成后再提交，避免未签名URL导致403错误和二次加载
            pendingPreviewSigningJob?.cancel()
            pendingPreviewSigningJob = lifecycleScope.launch {
                try {
                    val signedImages = imagePaths.map { url ->
                        if (url.startsWith("http", ignoreCase = true) &&
                            ossManager.isPrivateOssUrl(url) &&
                            !url.contains("Signature", ignoreCase = true) &&
                            !url.contains("OSSAccessKeyId", ignoreCase = true)) {
                            try {
                                ossManager.generateSignedUrlWithAutoRefresh(url)
                            } catch (e: Exception) {
                                Log.e(TAG, "renderPreviewImages: URL签名失败: ${e.message}")
                                url
                            }
                        } else {
                            url
                        }
                    }
                    // 签名完成后一次性提交
                    Log.d(TAG, "renderPreviewImages: URL签名完成，提交列表")
                    thumbnailAdapter.submitList(signedImages)
                    // 更新本地列表
                    previewImages.clear()
                    previewImages.addAll(signedImages)
                    // 更新选中状态和主预览图
                    if (currentPreviewIndex >= signedImages.size) {
                        currentPreviewIndex = 0
                    }
                    if (signedImages.isNotEmpty()) {
                        showPreviewImage(signedImages[currentPreviewIndex])
                        thumbnailAdapter.setSelectedIndex(currentPreviewIndex)
                        // 更新页码指示器
                        updateImageIndicator()
                    }
                } finally {
                    val currentJob = coroutineContext[Job]
                    if (pendingPreviewSigningJob === currentJob) {
                        pendingPreviewSigningJob = null
                    }
                }
            }
        } else {
            pendingPreviewSigningJob?.cancel()
            pendingPreviewSigningJob = null
            thumbnailAdapter.submitList(imagePaths)
            // Keep current selection if valid, otherwise reset to 0
            if (currentPreviewIndex >= imagePaths.size) {
                currentPreviewIndex = 0
            }
            if (imagePaths.isNotEmpty()) {
                showPreviewImage(imagePaths[currentPreviewIndex])
                thumbnailAdapter.setSelectedIndex(currentPreviewIndex)
                // 更新页码指示器
                updateImageIndicator()
            }
        }
    }

    private fun showPreviewImage(path: String) {
        val skipCache = currentPreviewIndex in editedImageIndices
        loadImageInto(binding.ivDocument, path, skipCache)
    }

    private fun loadImageInto(target: ImageView, sourcePath: String?, skipCache: Boolean = false) {
        if (sourcePath.isNullOrBlank()) {
            return
        }
        if (!isImagePath(sourcePath)) {
            return
        }

        val isMainPreview = target == binding.ivDocument
        if (isMainPreview && currentTabIndex != 0) {
            return
        }
        val modelIsRemote = sourcePath.startsWith("http", ignoreCase = true)

        if (modelIsRemote && !skipCache) {
            // 远程图片：使用ImageProvider获取本地路径
            val imageIndex = previewImages.indexOf(sourcePath)

            // 主预览区显示加载动画（不隐藏缩略图栏）
            if (isMainPreview) {
                binding.ivDocument.isVisible = false
                binding.loadingContainer.isVisible = true
                binding.tvLoadingText.text = "正在加载图片..."
            }

            lifecycleScope.launch {
                // 使用 first 只获取最终状态，避免无限订阅
                val finalState = imageProvider.getPageImage(
                    com.example.lumiscan.domain.model.Page(
                        id = "${documentId}_${imageIndex}",
                        documentId = documentId,
                        imagePath = sourcePath,
                        thumbPath = sourcePath,
                        order = imageIndex
                    )
                ).first { state: DocumentImageProvider.ImageState ->
                    // 只等待最终状态（LocalReady 或 Error）
                    state is DocumentImageProvider.ImageState.LocalReady ||
                    state is DocumentImageProvider.ImageState.Error
                }

                // 主预览区隐藏加载动画
                if (isMainPreview) {
                    binding.loadingContainer.isVisible = false
                    binding.ivDocument.isVisible = true
                }

                when (finalState) {
                    is DocumentImageProvider.ImageState.LocalReady -> {
                        // 更新previewImages中的路径为本地路径
                        if (imageIndex >= 0 && imageIndex < previewImages.size) {
                            previewImages[imageIndex] = finalState.path
                        }
                        loadLocalImage(target, finalState.path, skipCache)
                    }
                    is DocumentImageProvider.ImageState.Error -> {
                        // 加载失败，尝试直接用Glide加载远程URL作为fallback
                        loadRemoteImageFallback(target, sourcePath)
                    }
                    else -> {
                        // 不应该到达这里
                    }
                }
            }
        } else {
            // 本地图片：直接加载
            loadLocalImage(target, sourcePath, skipCache)
        }
    }

    /**
     * 加载本地图片
     */
    private fun loadLocalImage(target: ImageView, localPath: String, skipCache: Boolean = false) {
        if (isFinishing || isDestroyed) return

        val file = File(localPath)

        if (!file.exists() || file.length() == 0L) {
            return
        }

        var request = Glide.with(this)
            .load(file)
            .signature(ObjectKey(file.lastModified()))

        if (skipCache) {
            request = request
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .skipMemoryCache(true)
                .signature(ObjectKey(System.currentTimeMillis()))
        }

        request.into(target)
    }

    /**
     * 远程图片加载失败时的fallback
     */
    private fun loadRemoteImageFallback(target: ImageView, url: String) {
        lifecycleScope.launch {
            val signedUrl = try {
                ossManager.generateSignedUrlWithAutoRefresh(url)
            } catch (e: Exception) {
                url
            }
            Glide.with(this@DocumentDetailActivity)
                .load(signedUrl)
                .into(target)
        }
    }

    /**
     * 将远程图片保存到本地(供编辑使用)
     * 通过DocumentImageProvider预下载
     */
    private fun saveRemoteImageToLocal(url: String, index: Int) {
        // 触发预下载，由ResourceManager统一管理
        lifecycleScope.launch(Dispatchers.IO) {
            imageProvider.getLocalPathBlocking(url, documentId, "${documentId}_${index}")
        }
    }

    private fun updateFavoriteIcon(animate: Boolean = false) {
        // 使用原来的图标
        val iconRes = if (isFavorite) R.drawable.ic_collectioned else R.drawable.ic_collection
        if (animate) {
            // 先取消之前的动画
            binding.btnFavorite.animate().cancel()
            // 渐变动画效果（淡入淡出 + 缩放）
            binding.btnFavorite.animate()
                .alpha(0f)
                .scaleX(0.8f)
                .scaleY(0.8f)
                .setDuration(100)
                .withEndAction {
                    binding.btnFavorite.setImageResource(iconRes)
                    binding.btnFavorite.alpha = 0f
                    binding.btnFavorite.scaleX = 0.8f
                    binding.btnFavorite.scaleY = 0.8f
                    binding.btnFavorite.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(150)
                        .start()
                }
                .start()
        } else {
            binding.btnFavorite.alpha = 1f
            binding.btnFavorite.scaleX = 1f
            binding.btnFavorite.scaleY = 1f
            binding.btnFavorite.setImageResource(iconRes)
        }
        binding.btnFavorite.contentDescription = getString(
            if (isFavorite) R.string.favorite_added else R.string.favorite
        )
    }

    private fun toggleFavorite() {
        if (documentId.isBlank()) return
        // 埋点：收藏切换
        DocEvents.trackFavorite(this, documentId, !isFavorite)
        viewModel.toggleFavorite()
    }

    private fun dpToPx(value: Int): Int {
        val density = resources.displayMetrics.density
        return (value * density + 0.5f).toInt()
    }

    /**
     * 跳转到扫描相机页面（继续添加模式）
     * 只显示扫描功能，不显示模式切换
     * 根据文档类型选择对应的相机模式
     */
    private fun navigateToScanCamera() {
        // 根据文档类型决定相机模式
        val cameraMode = when (docType) {
            "handwriting_removal" -> com.example.lumiscan.core.camera.CameraMode.EXAM_ERASE
            "scan_ppt" -> com.example.lumiscan.core.camera.CameraMode.PPT_SCAN
            "scan_whiteboard" -> com.example.lumiscan.core.camera.CameraMode.WHITEBOARD_SCAN
            "scan_handwriting" -> com.example.lumiscan.core.camera.CameraMode.HANDWRITING_SCAN
            else -> com.example.lumiscan.core.camera.CameraMode.DOCUMENT_SCAN
        }

        val intent = Intent(this, UnifiedCameraActivity::class.java).apply {
            putExtra(UnifiedCameraActivity.EXTRA_INITIAL_MODE, cameraMode.index)
            putExtra(UnifiedCameraActivity.EXTRA_SCAN_ONLY_MODE, true)
            putExtra(UnifiedCameraActivity.EXTRA_EXISTING_DOCUMENT_ID, documentId)
            putExtra(UnifiedCameraActivity.EXTRA_EXISTING_DOCUMENT_TITLE, documentTitle)
            putStringArrayListExtra(
                UnifiedCameraActivity.EXTRA_EXISTING_IMAGES,
                ArrayList(previewImages)
            )
        }
        continueScanLauncher.launch(intent)
    }

    /**
     * 显示重命名对话框
     */
    private fun showRenameDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_rename, null)
        val etName = dialogView.findViewById<android.widget.EditText>(R.id.et_name)
        val btnCancel = dialogView.findViewById<android.widget.Button>(R.id.btn_cancel)
        val btnConfirm = dialogView.findViewById<android.widget.Button>(R.id.btn_confirm)

        // 设置当前文档标题
        etName.setText(documentTitle)
        etName.setSelection(documentTitle.length)

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        btnConfirm.setOnClickListener {
            val newName = etName.text.toString().trim()
            if (newName.isBlank()) {
                showToast("文件名不能为空")
                return@setOnClickListener
            }
            if (newName == documentTitle) {
                dialog.dismiss()
                return@setOnClickListener
            }

            // 执行重命名
            lifecycleScope.launch {
                val result = documentRepository.renameDocument(documentId, newName)
                result.onSuccess {
                    // 埋点：重命名成功
                    DocEvents.trackRename(this@DocumentDetailActivity, documentId)
                    documentTitle = newName
                    binding.tvTitle.text = newName
                    recentDocumentStore.updateDocumentTitle(documentId, newName)
                    showToast("重命名成功")
                }.onFailure { error ->
                    showToast(error.message ?: "重命名失败")
                }
            }
            dialog.dismiss()
        }

        dialog.show()
    }

    /**
     * 从当前显示的图片提取文字（本地OCR）
     */
    private fun extractTextFromCurrentImage() {
        // 检查登录状态
        if (!SessionManager.isLoggedIn(this)) {
            showLoginDialog {
                extractTextFromCurrentImage()
            }
            return
        }

        if (docType == "pdf") {
            extractTextFromCurrentPdf()
            return
        }

        if (previewImages.isEmpty()) {
            showToast("没有可提取文字的图片")
            return
        }

        // 检查配额（与文字提取相机共用 TEXT_EXTRACT 限额）
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@DocumentDetailActivity,
                featureKey = FeatureKey.TEXT_EXTRACT,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    doExtractTextFromCurrentImage()
                }
            )
        }
    }

    private fun extractTextFromCurrentPdf() {
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@DocumentDetailActivity,
                featureKey = FeatureKey.TEXT_EXTRACT,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    launchPdfTextExtractFromDetail()
                }
            )
        }
    }

    private suspend fun launchPdfTextExtractFromDetail() {
        binding.btnExtractText.isEnabled = false
        binding.btnExtractTextDoc.isEnabled = false
        showLoadingState("正在准备PDF...")

        try {
            val cloudId = getDocumentCloudId()
            val pdfFile = currentPdfFile?.takeIf { it.exists() && it.length() > 0 }
                ?: getCachedPdfFile()
                ?: cloudId?.let { ensureLocalPdfFile(it) }

            hideLoading()
            binding.btnExtractText.isEnabled = true
            binding.btnExtractTextDoc.isEnabled = true

            if (pdfFile == null || !pdfFile.exists() || pdfFile.length() <= 0L) {
                showToast("未找到可识别的PDF文件")
                return
            }

            TextSelectionActivity.startWithPendingPdf(
                this@DocumentDetailActivity,
                pdfFile.absolutePath,
                documentTitle
            )
        } catch (e: Exception) {
            hideLoading()
            binding.btnExtractText.isEnabled = true
            binding.btnExtractTextDoc.isEnabled = true
            Log.e(TAG, "PDF文字识别启动失败: ${e.message}", e)
            showToast("PDF文字识别失败: ${e.message}")
        }
    }

    /**
     * 实际执行文字提取（配额检查通过后调用）
     */
    private suspend fun doExtractTextFromCurrentImage() {
        val currentImage = previewImages.getOrNull(currentPreviewIndex) ?: previewImages.first()

        // 如果是远程图片，先下载到本地
        if (currentImage.startsWith("http", true)) {
            withContext(Dispatchers.Main) {
                binding.btnExtractText.isEnabled = false
                showToast("正在准备图片...")
            }
            val localPath = withContext(Dispatchers.IO) {
                ensureLocalImageForEdit(currentImage, currentPreviewIndex)
            }
            withContext(Dispatchers.Main) {
                binding.btnExtractText.isEnabled = true
                if (localPath != null) {
                    previewImages[currentPreviewIndex] = localPath
                    performOcrAndNavigate(localPath)
                } else {
                    showToast("图片下载失败，无法提取文字")
                }
            }
        } else {
            withContext(Dispatchers.Main) {
                performOcrAndNavigate(currentImage)
            }
        }
    }

    /**
     * 执行OCR识别并跳转到文字选择界面
     */
    private fun performOcrAndNavigate(imagePath: String) {
        val file = File(imagePath)
        if (!file.exists()) {
            showToast("图片文件不存在")
            return
        }

        showToast("正在识别文字...")
        binding.btnExtractText.isEnabled = false

        lifecycleScope.launch {
            try {
                val resultText = withContext(Dispatchers.IO) {
                    val bitmap = BitmapFactory.decodeFile(imagePath)
                        ?: throw Exception("无法加载图片")

                    // 使用云端OCR服务
                    val ocrService = CloudOcrService.getInstance(this@DocumentDetailActivity)
                    val ocrInfos = ocrService.recognize(bitmap)
                    bitmap.recycle()

                    // 提取文字
                    ocrService.extractText(ocrInfos)
                }

                binding.btnExtractText.isEnabled = true

                if (resultText.isNullOrBlank()) {
                    showToast("未识别到文字")
                } else {
                    // 消耗配额（与文字提取相机共用 TEXT_EXTRACT 限额）
                    FeatureQuotaManager.consumeAsync(
                        context = this@DocumentDetailActivity,
                        featureKey = FeatureKey.TEXT_EXTRACT,
                        showToast = false
                    )
                    // 跳转到文字选择界面
                    TextSelectionActivity.start(this@DocumentDetailActivity, resultText, imagePath)
                }
            } catch (e: Exception) {
                Log.e(TAG, "OCR recognition failed", e)
                binding.btnExtractText.isEnabled = true
                showToast("文字识别失败: ${e.message}")
            }
        }
    }

    // 防止编辑按钮重复点击的标志
    private var isNavigatingToEditor = false

    /**
     * 跳转到图片编辑页面
     */
    private fun navigateToImageEditor() {
        // 防止重复点击
        if (isNavigatingToEditor) {
            return
        }

        if (previewImages.isEmpty()) {
            showToast(getString(R.string.editor_no_image))
            return
        }

        val currentImage = previewImages.getOrNull(currentPreviewIndex) ?: previewImages.first()
        if (currentImage.startsWith("http", true)) {
            isNavigatingToEditor = true
            binding.btnEditDoc.isEnabled = false
            lifecycleScope.launch {
                val localPath = withContext(Dispatchers.IO) {
                    ensureLocalImageForEdit(currentImage, currentPreviewIndex)
                }
                if (localPath != null) {
                    previewImages[currentPreviewIndex] = localPath
                    renderPreviewImages(previewImages)
                    thumbnailAdapter.setSelectedIndex(currentPreviewIndex)

                    val intent = ImageEditorActivity.createIntent(this@DocumentDetailActivity, localPath, currentPreviewIndex)
                    editLauncher.launch(intent)
                } else {
                    showToast("图片下载失败，无法编辑")
                    isNavigatingToEditor = false
                    binding.btnEditDoc.isEnabled = true
                }
            }
        } else {
            isNavigatingToEditor = true
            binding.btnEditDoc.isEnabled = false
            val intent = ImageEditorActivity.createIntent(this, currentImage, currentPreviewIndex)
            editLauncher.launch(intent)
        }
    }

    override fun onPause() {
        super.onPause()
        // 如果有编辑过的图片，更新RecentDocumentStore
        if (editedImageIndices.isNotEmpty() && documentId.isNotBlank()) {
            recentDocumentStore.updateDocumentPages(documentId, previewImages)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PdfEditActivity.REQUEST_CODE_PDF_EDIT || resultCode != Activity.RESULT_OK) {
            return
        }

        val editedPath = data?.getStringExtra(PdfEditActivity.RESULT_EDITED_PDF_PATH)
        Log.d(TAG, "📝 [onActivityResult] PDF编辑返回: editedPath=$editedPath")
        if (editedPath.isNullOrBlank()) {
            return
        }

        val editedFile = File(editedPath)
        if (!editedFile.exists() || editedFile.length() == 0L) {
            showToast("编辑后的PDF无效")
            return
        }

        val cacheKey = generateCacheKey("pdf")
        val cachedFile = File(pdfCacheDir, cacheKey)
        val targetFile = try {
            if (editedFile.absolutePath != cachedFile.absolutePath) {
                editedFile.copyTo(cachedFile, overwrite = true)
                Log.d(TAG, "📝 [onActivityResult] 复制编辑后的PDF: ${editedFile.absolutePath} -> ${cachedFile.absolutePath}")
                cachedFile
            } else {
                editedFile
            }
        } catch (e: Exception) {
            Log.w(TAG, "编辑PDF缓存失败，使用原始文件: ${e.message}")
            editedFile
        }

        currentPdfFile = targetFile
        viewModel.currentPdfFile = targetFile
        loadedPdfWebViewPath = null
        Log.d(TAG, "📝 [onActivityResult] 更新currentPdfFile: ${targetFile.absolutePath}, size=${targetFile.length()}, lastModified=${targetFile.lastModified()}")

        // 标记需要重新生成图片预览（如果用户查看图片Tab）
        needRegenerateFormats = true
        // 当前PDF已是最新编辑结果，不需要再从图片重建PDF
        needRegeneratePdf = false
        // 清除旧的图片缓存，确保从编辑后的PDF重新生成
        previewImages.clear()
        fullResolutionImages.clear()

        lifecycleScope.launch {
            saveFormatUrlToDatabase("pdf", targetFile.absolutePath)
        }
        if (currentTabIndex == 1 && isUiActive) {
            Log.d(TAG, "📝 [onActivityResult] 当前在PDF Tab，调用showPdfView")
            showPdfView(targetFile)
        } else {
            Log.d(TAG, "📝 [onActivityResult] 当前Tab=$currentTabIndex，跳过showPdfView")
        }
        uploadPdfToCloudAsync(targetFile)
    }

    override fun onResume() {
        super.onResume()
        Log.w("PAGE_TRACE", "【8.onResume】当前内存页数=${previewImages.size}")
        syncProcessingLockState()
        // 不再从本地 DB 重新加载页面，页面数据以内存状态为准
    }

    /**
     * 对已有预览URL进行签名，避免OSS私有桶403
     */
    private fun signPreviewImagesIfNeeded() {
        if (previewImages.isEmpty()) return
        lifecycleScope.launch {
            // 创建副本避免并发修改异常
            val currentImages = previewImages.toList()
            if (currentImages.isEmpty()) return@launch

            val signed = currentImages.map { path ->
                if (path.startsWith("http", true)) {
                    // Let OSSManager handle validity check (it now checks for expiration)
                    runCatching { ossManager.generateSignedUrlWithAutoRefresh(path) }.getOrElse { path }
                } else {
                    path
                }
            }
            // 再次检查，避免在签名期间列表已被其他协程更新
            if (signed != currentImages || previewImages != currentImages) {
                previewImages.clear()
                previewImages.addAll(signed)
                renderPreviewImages(previewImages)
                if (currentTabIndex == 0) {
                    showImageView()
                }
            }
        }
    }

    /**
     * 后台手写擦除处理 - 逐张处理原图，实时更新UI
     * 处理完成后创建云端文档
     */
    private fun startBackgroundHandwritingRemoval() {
        if (isEnhancing || originalImagePaths.isEmpty()) {
            return
        }
        isEnhancing = true
        setProcessingUiLocked(true)
        val processingId = documentId
        if (processingId.isNotBlank()) {
            processingDocumentIds.add(processingId)
        }
        pendingHandwritingRemoval = false  // 标记已开始处理，避免重复

        // 将原图路径复制到 originalImages，用于原图/处理后切换
        originalImages.clear()
        originalImages.addAll(originalImagePaths)
        // 显示原图切换开关
        checkAndSetupOriginalImageToggle()

        val handwritingRepository = com.example.lumiscan.data.repository.HandwritingRemovalRepository.getInstance(this)

        processingScope.launch {
            try {
                ensureLocalPagesFromOriginals()
                Log.d(TAG, "开始后台手写擦除处理，共 ${originalImagePaths.size} 张图片")

                val processedPaths = mutableListOf<String>()
                val processedBitmaps = mutableListOf<Pair<android.graphics.Bitmap, android.graphics.Bitmap>>()  // processed, original

                // 逐张处理图片
                for ((index, imagePath) in originalImagePaths.withIndex()) {
                    Log.d(TAG, "正在擦除第 ${index + 1}/${originalImagePaths.size} 张图片")

                    val result = withContext(Dispatchers.IO) {
                        try {
                            val originalBitmap = BitmapFactory.decodeFile(imagePath)
                            if (originalBitmap != null) {
                                // 调用手写擦除API
                                val removeResult = cloudScanService.removeHandwritingWithRetry(originalBitmap)
                                if (removeResult.isSuccess) {
                                    val processedBitmap = removeResult.getOrThrow()
                                    // 保存到本地
                                    val saveResult = handwritingRepository.saveToLocal(processedBitmap, originalBitmap)
                                    if (saveResult.isSuccess) {
                                        val localSave = saveResult.getOrThrow()
                                        Triple(localSave.processedPath, processedBitmap, originalBitmap)
                                    } else {
                                        Log.w(TAG, "第 ${index + 1} 张保存失败，使用原图")
                                        if (!processedBitmap.isRecycled) processedBitmap.recycle()
                                        if (!originalBitmap.isRecycled) originalBitmap.recycle()
                                        Triple(imagePath, null, null)
                                    }
                                } else {
                                    Log.w(TAG, "第 ${index + 1} 张擦除失败，使用原图")
                                    if (!originalBitmap.isRecycled) originalBitmap.recycle()
                                    Triple(imagePath, null, null)
                                }
                            } else {
                                Log.w(TAG, "无法加载第 ${index + 1} 张图片")
                                Triple(imagePath, null, null)
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "第 ${index + 1} 张擦除异常: ${e.message}")
                            Triple(imagePath, null, null)
                        }
                    }

                    val (processedPath, processedBitmap, originalBitmap) = result
                    processedPaths.add(processedPath)
                    if (processedBitmap != null && originalBitmap != null) {
                        processedBitmaps.add(Pair(processedBitmap, originalBitmap))
                    }

                    // 实时更新当前处理完成的图片显示
                    if (processedPath != imagePath && index < previewImages.size) {
                        runOnUiIfActive {
                            previewImages[index] = processedPath
                            if (index < fullResolutionImages.size) {
                                fullResolutionImages[index] = processedPath
                            }
                            renderPreviewImages(previewImages)
                        }
                    }
                }

                Log.d(TAG, "后台手写擦除处理完成，共处理 ${processedPaths.size} 张")

                // 上传到云端创建文档（使用批量上传，一次性创建所有页面）
                if (SessionManager.isLoggedIn(this@DocumentDetailActivity) && processedBitmaps.isNotEmpty()) {
                    Log.d(TAG, "开始批量创建云端文档，共 ${processedBitmaps.size} 页...")

                    // 一次性上传所有页面，使用 create-from-files API
                    val saveResult = withContext(Dispatchers.IO) {
                        handwritingRepository.saveMultipleAndUploadToCloud(processedBitmaps, documentTitle)
                    }

                    val docResult = saveResult.getOrNull()
                    if (docResult != null) {
                        runOnUiIfActive {
                            // 将处理锁从旧ID转移到新的云端ID
                            if (processingDocumentIds.remove(documentId)) {
                                processingDocumentIds.add(docResult.documentId)
                            }
                            documentId = docResult.documentId
                            Log.d(TAG, "云端文档创建成功: $documentId, 共 ${docResult.pageCount} 页")

                            // 直接使用返回的所有原图URL
                            if (docResult.originalOssUrls.size == processedBitmaps.size) {
                                originalImages.clear()
                                originalImages.addAll(docResult.originalOssUrls)
                                Log.d(TAG, "已更新 originalImages 为云端URL，共 ${docResult.originalOssUrls.size} 张")
                            } else {
                                Log.w(TAG, "原图URL数量不匹配: originalOssUrls=${docResult.originalOssUrls.size}, processedBitmaps=${processedBitmaps.size}")
                            }

                            isFromScan = false
                            Log.d(TAG, "手写擦除文档同步完成")
                        }
                    } else {
                        Log.e(TAG, "创建云端文档失败: ${saveResult.exceptionOrNull()?.message}")
                    }
                }

                // 回收Bitmap
                for ((processed, original) in processedBitmaps) {
                    if (!processed.isRecycled) processed.recycle()
                    if (!original.isRecycled) original.recycle()
                }

            } catch (e: Exception) {
                Log.e(TAG, "后台手写擦除处理失败: ${e.message}", e)
            } finally {
                // 必须在UI线程释放处理锁，确保documentId已更新后再解锁
                runOnUiIfActive {
                    if (processingId.isNotBlank()) {
                        processingDocumentIds.remove(processingId)
                    }
                    if (documentId.isNotBlank() && documentId != processingId) {
                        processingDocumentIds.remove(documentId)
                    }
                    isEnhancing = false
                    markProcessingFinishedAndRefresh("processing_finished")
                }
                originalImagePaths.clear()
            }
        }
    }

    /**
     * 后台增强处理 - 对扫描的图片进行云端API增强
     * 使用 originalImagePaths 作为待处理的原图（类似去手写模式）
     * 使用并行处理提升速度，哪张先完成先显示
     * 处理完成后同时上传原图和处理后的图到云端
     */
    private fun startBackgroundEnhance() {
        if (isEnhancing || originalImagePaths.isEmpty()) {
            return
        }
        isEnhancing = true
        setProcessingUiLocked(true)
        val processingId = documentId
        if (processingId.isNotBlank()) {
            processingDocumentIds.add(processingId)
        }
        needEnhance = false  // 标记已开始处理，避免重复

        processingScope.launch {
            try {
                ensureLocalPagesFromOriginals()
                val pathsToProcess = originalImagePaths.toList()
                val totalCount = pathsToProcess.size
                Log.d(TAG, "开始后台并行增强处理，共 $totalCount 张图片")

                // 设置所有图片为加载中状态
                val loadingIndices = (0 until totalCount).toSet()
                runOnUiIfActive {
                    thumbnailAdapter.setLoadingIndices(loadingIndices)
                }

                // 用于存储增强结果，按索引保持顺序
                val enhancedPaths = Array(totalCount) { pathsToProcess[it] }
                val qpsRetryIndices =
                    Collections.synchronizedSet(mutableSetOf<Int>())

                // 限制并发数为5，避免内存溢出和API限流
                val semaphore = Semaphore(5)

                // 并行启动所有图片的增强任务
                val jobs = pathsToProcess.mapIndexed { index, imagePath ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            Log.d(TAG, "开始增强第 ${index + 1}/$totalCount 张图片")
                            val enhancedResult = enhanceSingleImage(imagePath, index)

                            enhancedPaths[index] = enhancedResult.path
                            if (enhancedResult.shouldRetry) {
                                qpsRetryIndices.add(index)
                            }
                            runOnUiIfActive {
                                if (index < previewImages.size) {
                                    previewImages[index] = enhancedResult.path
                                }
                                if (index < fullResolutionImages.size) {
                                    fullResolutionImages[index] = enhancedResult.path
                                }

                                // 更新缩略图并移除加载状态
                                thumbnailAdapter.updateItemAndRemoveLoading(index, enhancedResult.path)

                                // 如果当前显示的是这一页，刷新主预览
                                if (currentPreviewIndex == index) {
                                    showPreviewImage(enhancedResult.path)
                                }

                                Log.d(TAG, "第 ${index + 1}/$totalCount 张图片增强完成并更新UI")
                            }

                        }
                    }
                }

                // 等待所有任务完成
                jobs.awaitAll()

                Log.d(TAG, "后台并行增强处理全部完成")

                // 清除所有加载状态（以防万一）
                runOnUiIfActive {
                    thumbnailAdapter.clearLoadingIndices()
                }

                if (qpsRetryIndices.isNotEmpty()) {
                    val retryTargets = qpsRetryIndices.toList().sorted()
                    Log.w(TAG, "检测到QPS限制，准备补救重试 ${retryTargets.size} 张图片")
                    runOnUiIfActive {
                        thumbnailAdapter.setLoadingIndices(retryTargets.toSet())
                    }
                    for (index in retryTargets) {
                        val retryResult = enhanceSingleImage(pathsToProcess[index], index)
                        if (!retryResult.shouldRetry) {
                            enhancedPaths[index] = retryResult.path
                            runOnUiIfActive {
                                if (index < previewImages.size) {
                                    previewImages[index] = retryResult.path
                                }
                                if (index < fullResolutionImages.size) {
                                    fullResolutionImages[index] = retryResult.path
                                }
                                thumbnailAdapter.updateItemAndRemoveLoading(index, retryResult.path)
                                if (currentPreviewIndex == index) {
                                    showPreviewImage(retryResult.path)
                                }
                            }
                        } else {
                            Log.w(TAG, "第 ${index + 1} 张补救重试仍失败，保持原图")
                            runOnUiIfActive {
                                thumbnailAdapter.updateItemAndRemoveLoading(index, enhancedPaths[index])
                            }
                        }
                        delay(800L)
                    }
                    runOnUiIfActive {
                        thumbnailAdapter.clearLoadingIndices()
                    }
                }

                // 更新本地数据库中的文档页面
                withContext(Dispatchers.IO) {
                    try {
                        val documentService = com.example.lumiscan.data.service.DocumentService.getInstance(this@DocumentDetailActivity)
                        documentService.updatePageImages(documentId, enhancedPaths.toList())
                    } catch (e: Exception) {
                        Log.e(TAG, "更新本地文档失败: ${e.message}")
                    }
                }

                // 如果已登录，同步到云端（同时上传原图和处理后的图）
                if (SessionManager.isLoggedIn(this@DocumentDetailActivity)) {
                    syncEnhancedDocumentWithOriginals(pathsToProcess, enhancedPaths.toList())
                }

            } catch (e: Exception) {
                Log.e(TAG, "后台增强处理失败: ${e.message}", e)
                runOnUiIfActive {
                    thumbnailAdapter.clearLoadingIndices()
                }
            } finally {
                // 必须在UI线程释放处理锁，确保documentId已更新后再解锁
                // 避免IO线程提前remove导致shouldBlockAction()在documentId未更新时放行
                runOnUiIfActive {
                    if (processingId.isNotBlank()) {
                        processingDocumentIds.remove(processingId)
                    }
                    // 同时移除可能已更新的云端ID
                    if (documentId.isNotBlank() && documentId != processingId) {
                        processingDocumentIds.remove(documentId)
                    }
                    isEnhancing = false
                    markProcessingFinishedAndRefresh("processing_finished")
                }
            }
        }
    }

    /**
     * 增强单张图片
     * @return 增强后的图片路径，失败则返回原路径
     */
    private suspend fun enhanceSingleImage(imagePath: String, index: Int): EnhanceResult {
        return try {
            val bitmap = com.example.lumiscan.core.util.BitmapUtil.loadFromFile(imagePath)
            if (bitmap != null) {
                val scanResult = cloudScanService.scanImageWithRetry(bitmap)
                if (scanResult.isSuccess) {
                    val enhancedBitmap = scanResult.getOrThrow()
                    // 保存增强后的图片
                    val savedPath = saveEnhancedBitmap(enhancedBitmap, index)
                    if (!enhancedBitmap.isRecycled) {
                        enhancedBitmap.recycle()
                    }
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                    EnhanceResult(path = savedPath ?: imagePath, shouldRetry = false)
                } else {
                    val error = scanResult.exceptionOrNull()
                    Log.w(TAG, "第 ${index + 1} 张增强失败，使用原图")
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                    EnhanceResult(
                        path = imagePath,
                        shouldRetry = error != null && cloudScanService.isQpsError(error)
                    )
                }
            } else {
                Log.w(TAG, "无法加载第 ${index + 1} 张图片")
                EnhanceResult(path = imagePath, shouldRetry = false)
            }
        } catch (e: Exception) {
            Log.e(TAG, "第 ${index + 1} 张增强异常: ${e.message}")
            EnhanceResult(path = imagePath, shouldRetry = cloudScanService.isQpsError(e))
        }
    }

    /**
     * 保存增强后的图片
     */
    private fun saveEnhancedBitmap(bitmap: android.graphics.Bitmap, index: Int): String? {
        return try {
            val cacheDir = File(cacheDir, "enhanced")
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            val fileName = "${documentId}_enhanced_${index}_${System.currentTimeMillis()}.jpg"
            val file = File(cacheDir, fileName)
            java.io.FileOutputStream(file).use { fos ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, fos)
            }
            file.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "保存增强图片失败: ${e.message}")
            null
        }
    }

    /**
     * 同步增强后的文档到云端（同时上传原图和处理后的图）
     * 类似去手写文档的处理方式
     */
    private suspend fun syncEnhancedDocumentWithOriginals(originalPaths: List<String>, processedPaths: List<String>) {
        try {
            Log.d(TAG, "开始同步增强文档（含原图）到云端, docType=$docType")
            val documentService = com.example.lumiscan.data.service.DocumentService.getInstance(applicationContext)

            val result = withContext(Dispatchers.IO) {
                documentService.syncEnhancedDocumentWithOriginals(
                    localDocumentId = documentId,
                    originalPaths = originalPaths,
                    processedPaths = processedPaths,
                    docType = docType
                )
            }

            result.onSuccess { cloudDocument ->
                runOnUiIfActive {
                    Log.d(TAG, "增强文档（含原图）同步成功: ${cloudDocument.id}")
                    // 将处理锁从旧ID转移到新的云端ID，防止ID切换期间锁失效
                    val oldId = documentId
                    if (processingDocumentIds.remove(oldId)) {
                        processingDocumentIds.add(cloudDocument.id)
                    }
                    // 更新documentId为云端ID
                    documentId = cloudDocument.id
                    isFromScan = false
                    isFavorite = cloudDocument.isFavorite
                    updateFavoriteIcon()

                    // 更新previewImages为云端URL
                    previewImages.clear()
                    previewImages.addAll(cloudDocument.pages.map { it.imagePath })
                    renderPreviewImages(previewImages)
                }
            }.onFailure { error ->
                Log.e(TAG, "增强文档（含原图）同步失败: ${error.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "同步增强文档（含原图）异常: ${e.message}", e)
        }
    }

    /**
     * 判断是否是云端文档ID（数字格式）
     * 本地文档使用UUID格式，云端文档使用数字ID
     */
    private fun isCloudDocumentId(id: String): Boolean {
        return id.toLongOrNull() != null
    }

    /**
     * 加载文档数据（优化版）
     * 使用统一的 formats API（includePages=true）替代之前的多次 API 调用
     * 策略：本地缓存优先 → 服务端更新
     */
    private fun maybeLoadRemoteDocument(forceRefresh: Boolean = false) {
        Log.d(TAG, "maybeLoadRemoteDocument: documentId=$documentId, isRemoteLoading=$isRemoteLoading, forceRefresh=$forceRefresh")

        if (documentId.isBlank() || isRemoteLoading) {
            Log.d(TAG, "maybeLoadRemoteDocument: 跳过 - documentId为空或正在加载中")
            return
        }

        Log.d(TAG, "maybeLoadRemoteDocument: 开始加载文档 $documentId (isCloudId=${isCloudDocumentId(documentId)})")

        // 只有在没有任何预览图时才显示全屏加载状态
        if (previewImages.isEmpty()) {
            showLoadingState("正在加载文档...")
        }

        isRemoteLoading = true

        lifecycleScope.launch {
            try {
                // 1. 查询本地数据库获取 cloudId 和 isFavorite
                val localSnapshot = withContext(Dispatchers.IO) {
                    val entity = documentDao.getDocumentById(documentId)
                    val id = entity?.cloudId?.toString() ?: if (isCloudDocumentId(documentId)) documentId else null
                    val favorite = entity?.isFavorite ?: false
                    val pages = appDatabase.pageDao().getPagesByDocumentOnce(documentId)
                    val hasPending = (entity?.isDirty == true) ||
                        pages.any { page -> page.isDirty || page.syncStatus == "pending" }
                    Log.d(TAG, "maybeLoadRemoteDocument: 本地查询 localId=$documentId, cloudId=${entity?.cloudId}, isFavorite=$favorite")
                    LocalDocumentSnapshot(id, favorite, pages, hasPending)
                }

                // 更新收藏状态（使用本地数据库的值）
                isFavorite = localSnapshot.isFavorite
                updateFavoriteIcon()

                // 不再从本地 DB 读取页面，直接从云端加载，以云端为唯一数据源
                Log.w("PAGE_TRACE", "【4.maybeLoadRemote】cloudId=${localSnapshot.cloudId}, 当前内存页数=${previewImages.size}")
                if (localSnapshot.cloudId == null) {
                    // 纯本地文档（无 cloudId），无法从云端加载
                    Log.d(TAG, "maybeLoadRemoteDocument: 纯本地文档，跳过云端加载")
                    isRemoteLoading = false
                    hideLoading()
                    return@launch
                }

                // 使用统一的 formats API 获取文档数据
                if (localSnapshot.cloudId != null) {
                    Log.d(TAG, "maybeLoadRemoteDocument: 调用 documentFormatsRepository.getDocumentFormats(${localSnapshot.cloudId})")
                    val result = withContext(Dispatchers.IO) {
                        documentFormatsRepository.getDocumentFormats(localSnapshot.cloudId, forceRefresh)
                    }

                    result.onSuccess { formatsData ->
                        Log.d(TAG, "maybeLoadRemoteDocument: formats 获取成功，pageCount=${formatsData.pageCount}, pages=${formatsData.pages.size}")

                        // 保存原始 docType（用于后续原图fallback判断，因为服务端可能返回不同的docType）
                        val originalDocType = docType

                        // 更新标题
                        if (!formatsData.title.isNullOrBlank()) {
                            documentTitle = formatsData.title
                            binding.tvTitle.text = documentTitle
                        }

                        // 更新 docType
                        if (!formatsData.docType.isNullOrBlank()) {
                            docType = formatsData.docType
                        }

                        // 处理页面数据
                        if (formatsData.pages.isNotEmpty()) {
                            pageCount = formatsData.pages.size

                            val sortedPages = formatsData.pages.sortedBy { it.order }

                            // 预览图使用缩略图（优先级：thumbnailUrl > imageUrl）
                            val newImages = sortedPages
                                .mapNotNull { page ->
                                    page.thumbnailUrl?.takeIf { it.isNotBlank() }
                                        ?: page.imageUrl.takeIf { it.isNotBlank() }
                                }
                                .toMutableList()

                            // 原图路径用于 PDF/Word/Excel 生成
                            val newFullImages = sortedPages
                                .mapNotNull { page ->
                                    page.imageUrl.takeIf { it.isNotBlank() }
                                }
                                .toMutableList()

                            // 提取原图URL（用于手写擦除等需要显示原图的场景）
                            // 需要过滤掉与处理后图片相同的URL（服务端未正确保存原图时会返回相同URL）
                            var newOriginalImages = sortedPages
                                .mapIndexedNotNull { index, page ->
                                    val originalUrl = page.originalImageUrl?.takeIf { it.isNotBlank() }
                                    val processedUrl = page.imageUrl
                                    // 如果原图URL与处理后URL不同，才认为是有效的原图
                                    if (originalUrl != null && originalUrl != processedUrl) {
                                        originalUrl
                                    } else {
                                        null
                                    }
                                }
                                .toMutableList()

                            Log.d(TAG, "maybeLoadRemoteDocument: 服务端返回有效原图数量=${newOriginalImages.size}, 总页数=${sortedPages.size}, originalDocType=$originalDocType, serverDocType=$docType")

                            // 如果服务端返回的原图列表不完整，从本地数据库补充
                            // 使用原始 docType 判断（服务端可能返回 "image" 而非 "handwriting_removal"）
                            val isHandwritingRemoval = originalDocType == "handwriting_removal" || docType == "handwriting_removal"
                            if (isHandwritingRemoval && newOriginalImages.size < sortedPages.size) {
                                // 尝试从本地数据库获取页面（先用documentId查询，再用cloudId查询）
                                var localPages = withContext(Dispatchers.IO) {
                                    appDatabase.pageDao().getPagesByDocumentOnce(documentId)
                                }
                                Log.d(TAG, "maybeLoadRemoteDocument: 本地数据库页面数量=${localPages.size} (查询documentId=$documentId)")

                                // 如果用documentId查不到，尝试用cloudId查询
                                if (localPages.isEmpty() && localSnapshot.cloudId != documentId) {
                                    localPages = withContext(Dispatchers.IO) {
                                        appDatabase.pageDao().getPagesByDocumentOnce(localSnapshot.cloudId)
                                    }
                                    Log.d(TAG, "maybeLoadRemoteDocument: 用cloudId重新查询，页面数量=${localPages.size} (cloudId=${localSnapshot.cloudId})")
                                }

                                if (localPages.isNotEmpty()) {
                                    val localOriginalImages = localPages
                                        .sortedBy { it.order }
                                        .mapNotNull { it.originalImagePath?.takeIf { url -> url.isNotBlank() } }
                                    Log.d(TAG, "maybeLoadRemoteDocument: 本地数据库原图数量=${localOriginalImages.size}")
                                    if (localOriginalImages.size > newOriginalImages.size) {
                                        newOriginalImages = localOriginalImages.toMutableList()
                                        Log.d(TAG, "从本地数据库补充原图列表: ${localOriginalImages.size}张")
                                    }
                                }
                            }

                            originalImages.clear()
                            originalImages.addAll(newOriginalImages)
                            Log.d(TAG, "maybeLoadRemoteDocument: 最终原图列表大小=${originalImages.size}")

                            // 记录每个页面的云端 ID，供页面管理使用
                            pageCloudIds.clear()
                            pageCloudIds.addAll(sortedPages.map { it.id })

                            Log.w("PAGE_TRACE", "【5.云端返回】页数=${sortedPages.size}, cloudIds=${sortedPages.map { it.id }}")

                            // 如果数据变化则更新 UI
                            if (newImages != previewImages) {
                                Log.w("PAGE_TRACE", "【5a.云端覆盖UI】旧页数=${previewImages.size} → 新页数=${newImages.size}")
                                previewImages.clear()
                                previewImages.addAll(newImages)
                                fullResolutionImages.clear()
                                fullResolutionImages.addAll(newFullImages)

                                renderPreviewImages(previewImages)
                                showCurrentTabAfterDocumentPagesRefresh()
                                recentDocumentStore.updateDocumentPages(documentId, previewImages)
                            } else {
                                // 数据一致，仅确保显示内容视图
                                if (fullResolutionImages.isEmpty() && newFullImages.isNotEmpty()) {
                                    fullResolutionImages.addAll(newFullImages)
                                }
                                showCurrentTabAfterDocumentPagesRefresh()
                            }

                            // 检查并设置原图切换按钮
                            checkAndSetupOriginalImageToggle()
                            pendingContinueScanRemoteTabIndex?.let { targetTab ->
                                pendingContinueScanRemoteTabIndex = null
                                refreshCurrentTabAfterContinueScan(targetTab)
                            }
                        } else {
                            // formats 返回无页面，显示内容或错误
                            if (previewImages.isEmpty()) {
                                handleRemoteDocumentWithoutPages()
                            } else {
                                showCurrentTabAfterDocumentPagesRefresh()
                            }
                        }
                    }.onFailure { error ->
                        Log.e(TAG, "maybeLoadRemoteDocument: formats 获取失败 - ${error.message}")
                        // 降级：尝试使用旧的 getDocument API
                        fallbackToLegacyLoad(localSnapshot.cloudId)
                    }
                } else {
                    // 无云端ID（纯本地文档），显示已有内容
                    Log.d(TAG, "maybeLoadRemoteDocument: 无cloudId，跳过formats请求")
                    if (previewImages.isNotEmpty()) {
                        showCurrentTabAfterDocumentPagesRefresh()
                    } else {
                        showErrorState("本地文档数据不完整")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load remote document", e)
                if (previewImages.isEmpty()) {
                    showErrorState("文档加载失败: ${e.message}")
                } else {
                    showCurrentTabAfterDocumentPagesRefresh()
                }
            } finally {
                isRemoteLoading = false
            }
        }
    }

    private fun applyLocalPages(pages: List<PageEntity>) {
        Log.w("PAGE_TRACE", "【6.applyLocalPages】页数=${pages.size}, cloudIds=${pages.map { it.cloudId }}", Throwable("调用栈"))
        val sortedPages = pages.sortedBy { it.order }
        pageCount = sortedPages.size

        val newImages = sortedPages
            .mapNotNull { page ->
                page.thumbPath?.takeIf { it.isNotBlank() }
                    ?: page.imagePath.takeIf { it.isNotBlank() }
            }
            .toMutableList()

        val newFullImages = sortedPages
            .mapNotNull { page -> page.imagePath.takeIf { it.isNotBlank() } }
            .toMutableList()

        if (newFullImages.isNotEmpty()) {
            localExportImages.clear()
            localExportImages.addAll(newFullImages)
        }

        val newOriginalImages = sortedPages
            .mapNotNull { page -> page.originalImagePath?.takeIf { it.isNotBlank() } }
            .toMutableList()

        previewImages.clear()
        previewImages.addAll(newImages)
        fullResolutionImages.clear()
        fullResolutionImages.addAll(newFullImages)
        originalImages.clear()
        originalImages.addAll(newOriginalImages)

        renderPreviewImages(previewImages)
        if (currentTabIndex == 0) {
            showImageView()
        } else {
            binding.rvThumbnails.isVisible = false
        }
        recentDocumentStore.updateDocumentPages(documentId, previewImages)
        checkAndSetupOriginalImageToggle()
    }

    private fun refreshCurrentTabAfterContinueScan(targetTabIndex: Int) {
        val safeTabIndex = targetTabIndex.coerceIn(0, binding.tabLayout.tabCount - 1)
        Log.d(
            TAG,
            "continueScanLauncher: 刷新当前标签 targetTab=$safeTabIndex, " +
                "pages=${previewImages.size}, needRegenerateFormats=$needRegenerateFormats, needRegeneratePdf=$needRegeneratePdf"
        )
        currentTabIndex = safeTabIndex
        if (binding.tabLayout.selectedTabPosition != safeTabIndex) {
            binding.tabLayout.getTabAt(safeTabIndex)?.select()
        } else {
            handleTabSelection(safeTabIndex)
        }
    }

    private fun showCurrentTabAfterDocumentPagesRefresh() {
        if (currentTabIndex == 0) {
            showImageView()
        } else {
            binding.rvThumbnails.isVisible = false
            handleTabSelection(currentTabIndex)
        }
    }

    private fun handleRemoteDocumentWithoutPages() {
        if (currentTabIndex == 0) {
            showErrorState("云端文档暂无页面")
            return
        }
        Log.d(TAG, "remote document pages empty, keep current tab=$currentTabIndex and load document format")
        isRemoteLoading = false
        showCurrentTabAfterDocumentPagesRefresh()
    }

    /**
     * 打开 PDF 编辑器
     */
    private fun openPdfEditor() {
        val pdfFile = currentPdfFile
        if (pdfFile == null || !pdfFile.exists()) {
            showToast("请先等待PDF加载完成")
            return
        }
        val isPdfContentEditEntry = pdfEditEntryMode == PDF_EDIT_ENTRY_MODE_CONTENT_EDIT
        PdfEditActivity.start(
            context = this,
            pdfPath = pdfFile.absolutePath,
            documentId = documentId,
            isPdfEditEntry = true,
            isPdfContentEditEntry = isPdfContentEditEntry,
            sourceName = documentTitle
        )
    }

    private fun openPageManagement() {
        lifecycleScope.launch {
            val pageItems = if (docType == "pdf") {
                buildPdfPageManagementItems()
            } else {
                buildCurrentPageManagementItems()
            }
            if (pageItems.isEmpty()) {
                showToast("暂无可管理页面")
                return@launch
            }
            val signedItems = signPageItems(pageItems)
            val intent = PageManagementActivity.createIntent(this@DocumentDetailActivity, ArrayList(signedItems))
            pageManagementLauncher.launch(intent)
        }
    }

    private fun buildCurrentPageManagementItems(): List<PageUpdateItem> {
        return previewImages.mapIndexed { index, path ->
            val fullPath = fullResolutionImages.getOrNull(index) ?: path
            val originalPath = originalImages.getOrNull(index)
            val cloudId = pageCloudIds.getOrNull(index)
            PageUpdateItem(
                cloudId = cloudId,
                imagePath = fullPath,
                thumbPath = path,
                originalImagePath = originalPath
            )
        }
    }

    private suspend fun buildPdfPageManagementItems(): List<PageUpdateItem> {
        val cloudId = getDocumentCloudId()
        val pdfFile = currentPdfFile?.takeIf { it.exists() && it.length() > 0 }
            ?: getCachedPdfFile()
            ?: cloudId?.let { ensureLocalPdfFile(it) }

        if (pdfFile == null) {
            Log.w(TAG, "openPageManagement: PDF文件不可用，回退到现有图片列表")
            return buildCurrentPageManagementItems()
        }

        showLoadingState("正在准备页面...")
        val renderedImages = renderPdfToImages(pdfFile)
        hideLoading()

        if (renderedImages.isEmpty()) {
            Log.w(TAG, "openPageManagement: PDF渲染页面为空，回退到现有图片列表")
            return buildCurrentPageManagementItems()
        }

        val canReuseCloudIds = pageCloudIds.size == renderedImages.size
        return renderedImages.mapIndexed { index, path ->
            PageUpdateItem(
                cloudId = if (canReuseCloudIds) pageCloudIds.getOrNull(index) else null,
                imagePath = path,
                thumbPath = path,
                originalImagePath = null
            )
        }
    }

    private suspend fun signPageItems(items: List<PageUpdateItem>): List<PageUpdateItem> {
        return withContext(Dispatchers.IO) {
            items.map { item ->
                val signedImage = if (item.imagePath.startsWith("http", true)) {
                    runCatching { ossManager.generateSignedUrlWithAutoRefresh(item.imagePath) }
                        .getOrElse { item.imagePath }
                } else {
                    item.imagePath
                }
                val signedThumb = item.thumbPath?.let { thumb ->
                    if (thumb.startsWith("http", true)) {
                        runCatching { ossManager.generateSignedUrlWithAutoRefresh(thumb) }
                            .getOrElse { thumb }
                    } else {
                        thumb
                    }
                }
                item.copy(imagePath = signedImage, thumbPath = signedThumb)
            }
        }
    }

    /**
     * 对图片路径列表中的私有 OSS URL 进行签名，确保 PDF 生成时能正常下载
     * 与 Word/Excel 的 generateOfficeFormatInBackground 保持一致
     */
    private suspend fun ensureSignedImages(images: List<String>): List<String> = withContext(Dispatchers.IO) {
        images.map { path ->
            if (path.startsWith("http", ignoreCase = true) && ossManager.isPrivateOssUrl(path)) {
                try {
                    ossManager.generateSignedUrlWithAutoRefresh(path)
                } catch (e: Exception) {
                    Log.e(TAG, "签名PDF图片URL失败: ${e.message}")
                    path
                }
            } else {
                path
            }
        }
    }

    private suspend fun persistFormatsPagesToLocal(
        localDocumentId: String,
        pages: List<DocumentFormatsRepository.PageInfo>
    ) {
        if (localDocumentId.isBlank() || pages.isEmpty()) return

        val pageEntities = pages.map { page ->
            val order = when {
                page.order > 0 -> page.order
                page.pageNumber > 0 -> page.pageNumber
                else -> 1
            }
            PageEntity(
                id = page.id.toString(),
                documentId = localDocumentId,
                imagePath = page.imageUrl,
                thumbPath = page.thumbnailUrl,
                order = order,
                cloudId = page.id,
                ossUrl = page.imageUrl,
                ossThumbnailUrl = page.thumbnailUrl,
                isDownloaded = !page.imageUrl.startsWith("http", ignoreCase = true),
                syncStatus = "synced",
                isDirty = false,
                originalImagePath = page.originalImageUrl
            )
        }

        val pageDao = appDatabase.pageDao()
        pageDao.deletePagesByDocument(localDocumentId)
        pageDao.insertPages(pageEntities)

        val document = documentDao.getDocumentById(localDocumentId)
        if (document != null && document.pageCount != pageEntities.size) {
            documentDao.insertDocument(document.copy(pageCount = pageEntities.size))
        }
    }

    /**
     * 降级加载：当 formats API 失败时，使用旧的 getDocument API
     */
    private suspend fun fallbackToLegacyLoad(cloudId: String) {
        Log.d(TAG, "fallbackToLegacyLoad: 使用旧 API 加载 documentId=$cloudId")
        try {
            val remoteDoc = withContext(Dispatchers.IO) {
                documentRepository.getDocument(cloudId)
            }

            if (remoteDoc != null) {
                // 更新收藏状态
                isFavorite = remoteDoc.isFavorite
                updateFavoriteIcon()

                documentTitle = remoteDoc.title.ifBlank { documentTitle }
                binding.tvTitle.text = documentTitle

                if (remoteDoc.pages.isNotEmpty()) {
                    pageCount = remoteDoc.pages.size
                    Log.w("PAGE_TRACE", "【7.fallbackLegacy】云端返回页数=${remoteDoc.pages.size}, ids=${remoteDoc.pages.map { it.id }}")

                    val sortedPages = remoteDoc.pages.sortedBy { it.order }

                    val newImages = sortedPages
                        .mapNotNull { page ->
                            val path = page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                            path.takeIf { it.isNotBlank() }
                        }
                        .toMutableList()

                    val newFullImages = sortedPages
                        .mapNotNull { page ->
                            page.imagePath.takeIf { it.isNotBlank() }
                        }
                        .toMutableList()

                    // 记录页面 cloudId
                    pageCloudIds.clear()
                    pageCloudIds.addAll(sortedPages.map { it.id.toLongOrNull() })

                    if (newImages != previewImages) {
                        previewImages.clear()
                        previewImages.addAll(newImages)
                        fullResolutionImages.clear()
                        fullResolutionImages.addAll(newFullImages)

                        renderPreviewImages(previewImages)
                        showCurrentTabAfterDocumentPagesRefresh()
                        recentDocumentStore.updateDocumentPages(documentId, previewImages)
                    } else {
                        if (fullResolutionImages.isEmpty() && newFullImages.isNotEmpty()) {
                            fullResolutionImages.addAll(newFullImages)
                        }
                        showCurrentTabAfterDocumentPagesRefresh()
                    }
                } else {
                    if (previewImages.isEmpty()) {
                        handleRemoteDocumentWithoutPages()
                    } else {
                        showCurrentTabAfterDocumentPagesRefresh()
                    }
                }
            } else {
                if (previewImages.isEmpty()) {
                    showErrorState("云端文档加载失败")
                } else {
                    showCurrentTabAfterDocumentPagesRefresh()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "fallbackToLegacyLoad failed", e)
            if (previewImages.isEmpty()) {
                showErrorState("云端文档加载失败: ${e.message}")
            } else {
                showCurrentTabAfterDocumentPagesRefresh()
            }
        }
    }

    // ==================== 未登录状态返回处理 ====================

    /**
     * 处理返回操作
     * 如果是从扫描进入的新文档且未登录，显示确认弹窗
     */
    override fun onBackPressed() {
        if (isProcessingLocked) {
            showToast(getString(R.string.document_processing_background))
            super.onBackPressed()
            return
        }
        if (isFromScan && !SessionManager.isLoggedIn(this)) {
            // 未登录状态从扫描进入，显示确认弹窗
            showUnsavedConfirmDialog()
        } else {
            // 已登录或非新扫描文档，直接返回
            super.onBackPressed()
        }
    }

    /**
     * 显示未保存确认弹窗
     */
    private fun showUnsavedConfirmDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_unsaved_confirm, null)
        val btnConfirmBack = dialogView.findViewById<android.widget.Button>(R.id.btn_confirm_back)
        val btnGoLogin = dialogView.findViewById<android.widget.Button>(R.id.btn_go_login)

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnConfirmBack.setOnClickListener {
            dialog.dismiss()
            // 删除本地文档并返回
            deleteLocalDocumentAndFinish()
        }

        btnGoLogin.setOnClickListener {
            dialog.dismiss()
            // 显示登录弹窗
            showLoginDialog {
                // 登录成功后，同步文档到云端
                syncDocumentToCloudAfterLogin()
            }
        }

        dialog.show()
    }

    /**
     * 删除本地文档并关闭页面
     * 用于未登录状态确认返回时
     */
    private fun deleteLocalDocumentAndFinish() {
        if (documentId.isBlank()) {
            finish()
            return
        }

        lifecycleScope.launch {
            try {
                // 删除本地数据库中的文档
                withContext(Dispatchers.IO) {
                    documentDao.deleteDocumentById(documentId)
                    // 同时删除页面数据
                    appDatabase.pageDao().deletePagesByDocument(documentId)
                }
                Log.d(TAG, "Local document deleted: $documentId")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to delete local document", e)
            }
            finish()
        }
    }

    /**
     * 登录成功后同步文档到云端
     */
    private fun syncDocumentToCloudAfterLogin() {
        if (documentId.isBlank() || previewImages.isEmpty()) {
            showToast("文档数据异常")
            finish()
            return
        }

        showLoadingState("正在同步到云端...")

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val documentService = com.example.lumiscan.data.service.DocumentService.getInstance(this@DocumentDetailActivity)
                    // 将本地文档同步到云端，传递docType参数
                    documentService.syncLocalDocumentToCloud(documentId, docType)
                }

                hideLoading()

                result.onSuccess { cloudDocument ->
                    Log.d(TAG, "Document synced to cloud: ${cloudDocument.id}, docType=$docType")
                    showToast("保存成功")
                    // 更新documentId为云端ID
                    documentId = cloudDocument.id
                    // 标记为非新扫描文档
                    isFromScan = false
                    // 刷新收藏状态
                    isFavorite = cloudDocument.isFavorite
                    updateFavoriteIcon()
                }.onFailure { error ->
                    Log.e(TAG, "Failed to sync document to cloud", error)
                    showToast("同步失败: ${error.message}")
                }
            } catch (e: Exception) {
                hideLoading()
                Log.e(TAG, "Sync to cloud error", e)
                showToast("同步失败: ${e.message}")
            }
        }
    }

    /**
     * 隐藏loading状态
     * 根据当前TAB恢复对应的视图，而不是固定显示图片视图
     */
    private fun hideLoading() {
        binding.loadingContainer.isVisible = false
        // 根据当前TAB恢复对应的视图
        when (currentTabIndex) {
            0 -> {
                // 图像TAB：显示图片视图
                if (previewImages.isNotEmpty()) {
                    showImageView()
                }
            }
            // PDF/Word/Excel TAB：不自动切换视图，保持当前显示状态
            // 这些TAB的视图由handleTabSelection控制
        }
    }

    /**
     * 切换显示原图/处理后图（仅手写擦除类型文档）
     * @param showOriginal true=显示原图，false=显示处理后的图
     */
    private fun toggleOriginalImage(showOriginal: Boolean) {
        Log.d(TAG, "toggleOriginalImage: showOriginal=$showOriginal, currentPreviewIndex=$currentPreviewIndex, originalImages.size=${originalImages.size}, previewImages.size=${previewImages.size}")

        if (originalImages.isEmpty()) {
            Log.w(TAG, "toggleOriginalImage: originalImages为空")
            return
        }

        isShowingOriginal = showOriginal

        if (showOriginal) {
            // 显示原图
            val originalPath = originalImages.getOrNull(currentPreviewIndex)
            if (originalPath == null) {
                Log.w(TAG, "toggleOriginalImage: 索引 $currentPreviewIndex 的原图不存在")
                return
            }
            Log.d(TAG, "toggleOriginalImage: 显示原图 $originalPath")
            showPreviewImage(originalPath)
        } else {
            // 显示处理后的图
            val processedPath = previewImages.getOrNull(currentPreviewIndex) ?: return
            showPreviewImage(processedPath)
        }
    }

    /**
     * 检查是否为手写擦除类型文档，如果是则设置切换开关状态
     * 开关的显示由 updateOriginalToggleVisibility 控制（只在图片TAB显示）
     */
    private fun checkAndSetupOriginalImageToggle() {
        if (docType == "handwriting_removal" && originalImages.isNotEmpty()) {
            // 默认关闭（显示处理后的图），打开时显示原图
            binding.switchOriginal.setChecked(false, false)
            isShowingOriginal = false
            // 根据当前TAB决定是否显示开关
            updateOriginalToggleVisibility(currentTabIndex)
        } else {
            binding.layoutToggleOriginal.visibility = View.GONE
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onDestroy() {
        isUiActive = false
        binding.pdfWebview.apply {
            loadUrl("about:blank")
            stopLoading()
            clearHistory()
            removeAllViews()
            destroy()
        }
        super.onDestroy()
    }

}
