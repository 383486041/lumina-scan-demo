package com.example.lumiscan.ui.activity

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.view.WindowInsetsController
import android.os.SystemClock
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.data.service.PdfService
import com.example.lumiscan.data.service.PdfImportService
import com.example.lumiscan.data.service.WordImportService
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.data.repository.DocumentFormatsRepository
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.manager.ConvertTaskManager
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ConvertDto
import com.example.lumiscan.data.service.LocalOfficePreviewService
import com.example.lumiscan.data.service.OfficeToImageService
import com.example.lumiscan.data.service.TxtEncodingNotSupportedException
import com.example.lumiscan.data.service.TxtConversionService
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.ui.adapter.DocumentSelectAdapter
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.example.lumiscan.ui.dialog.CameraPermissionDialog
import com.example.lumiscan.ui.dialog.ImportPreviewDialog
import com.example.lumiscan.ui.dialog.VipUpgradeDialog
import com.example.lumiscan.ui.dialog.WechatImportGuideDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import android.os.ParcelFileDescriptor
import kotlin.coroutines.resume
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import com.example.lumiscan.analytics.events.PageEvents
import com.example.lumiscan.analytics.events.ConvertEvents
import com.example.lumiscan.data.repository.ActivityPopupRepository
import com.example.lumiscan.ui.dialog.ShareActivityPopupHelper

/**
 * PDF签名入口页。
 * 当前先完整复用转 PDF 页逻辑，后续在这个独立页面上逐步改造。
 */
class PdfSignActivity : AppCompatActivity() {

    companion object {
        private const val ACTIVITY_POPUP_CHECK_DELAY_MS = 1000L
        const val EXTRA_FORMAT = "extra_format"
        private const val EXTRA_PDF_ENTRY_MODE = "extra_pdf_entry_mode"
        private const val PDF_ENTRY_MODE_SIGN = "sign"
        private const val PDF_ENTRY_MODE_EDIT = "edit"
        private const val PDF_ENTRY_MODE_CONTENT_EDIT = "content_edit"
        private const val PDF_ENTRY_MODE_TEXT_EXTRACT = "text_extract"
        private const val PDF_ENTRY_MODE_WATERMARK_REMOVE = "watermark_remove"
        private const val PDF_ENTRY_MODE_HANDWRITING_REMOVE = "handwriting_remove"
        private const val PDF_ENTRY_MODE_TO_WORD = "to_word"
        private const val PDF_ENTRY_MODE_TO_EXCEL = "to_excel"
        private const val PDF_ENTRY_MODE_TO_IMAGES = "to_images"
        private const val PDF_ENTRY_MODE_TO_LONG_IMAGE = "to_long_image"
        private const val WORD_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        private const val EXCEL_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        private const val PDF_MIME = "application/pdf"
        private const val IMAGE_MIME = "image/*"

        fun start(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_SIGN)
            context.startActivity(intent)
        }

        fun startEdit(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_EDIT)
            context.startActivity(intent)
        }

        fun startContentEdit(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_CONTENT_EDIT)
            context.startActivity(intent)
        }

        fun startTextExtract(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_TEXT_EXTRACT)
            context.startActivity(intent)
        }

        fun startWatermarkRemove(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_WATERMARK_REMOVE)
            context.startActivity(intent)
        }

        fun startHandwritingRemove(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_HANDWRITING_REMOVE)
            context.startActivity(intent)
        }

        fun startPdfToWord(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_TO_WORD)
            context.startActivity(intent)
        }

        fun startPdfToExcel(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_TO_EXCEL)
            context.startActivity(intent)
        }

        fun startPdfToImages(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_TO_IMAGES)
            context.startActivity(intent)
        }

        fun startPdfToLongImage(context: Context) {
            val intent = Intent(context, PdfSignActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, "pdf")
            intent.putExtra(EXTRA_PDF_ENTRY_MODE, PDF_ENTRY_MODE_TO_LONG_IMAGE)
            context.startActivity(intent)
        }
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var progressBar: LinearProgressIndicator
    private lateinit var emptyView: View
    private var tvMainTitle: TextView? = null
    private var tvSubtitle1: TextView? = null
    private var tvSubtitle2: TextView? = null
    private var formatIcon: ImageView? = null
    private var backButton: ImageButton? = null
    private var startButton: View? = null
    private var loadingContainer: FrameLayout? = null
    private var loadingGif: ImageView? = null
    
    private lateinit var documentAdapter: DocumentSelectAdapter
    private lateinit var recentDocumentStore: RecentDocumentStore
    private lateinit var documentRepository: DocumentRepository
    private val documentFormatsRepository by lazy { DocumentFormatsRepository(this) }
    private val documentDao by lazy { AppDatabase.getDatabase(this).documentDao() }
    private val ossManager by lazy { OSSManager.getInstance(this) }
    private lateinit var cloudScanService: CloudScanService
    private val pdfService by lazy { PdfService(this) }
    private val txtConversionService by lazy { TxtConversionService(this) }
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    
    private var convertFormat: String = "word" // word, pdf, excel, picture
    private var isConverting = false

    // 视图模式：true=网格，false=列表
    private var isGridMode = false
    // 排序模式：true=升序，false=降序
    private var isSortAscending = false
    private var currentVisibleDocuments: List<Document> = emptyList()

    // 文件夹导入相关
    private lateinit var uploadManager: FileUploadManager
    private lateinit var convertTaskManager: ConvertTaskManager
    private lateinit var pdfImportService: PdfImportService
    private lateinit var wordImportService: WordImportService
    private val fileHelper by lazy { PdfSignFileHelper(contentResolver, cacheDir) }
    private val launchCoordinator by lazy {
        PdfSignLaunchCoordinator(
            activity = this,
            onPdfEdited = ::handleEditedPdfResult,
            onFileSelected = ::handleSelectedFile,
            onCameraPhotoReady = ::handleCameraPhoto
        )
    }
    private val convertApi by lazy { RetrofitClient.getInstance().convertApi }
    private var activityPopupRepository: ActivityPopupRepository? = null
    private var hasCheckedActivityPopup = false
    private lateinit var shareImportCoordinator: PdfSignShareImportCoordinator

    private var currentEditingDocumentId: String? = null
    private var currentEditingSourcePath: String? = null
    private var currentEditingSourceUri: Uri? = null
    private var currentEditingSourceName: String? = null
    private var pdfEntryMode: String = PDF_ENTRY_MODE_SIGN

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.WHITE

        setContentView(R.layout.activity_document_convert)

        // 设置状态栏图标为深色
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }

        // 获取转换格式参数
        convertFormat = intent.getStringExtra(EXTRA_FORMAT) ?: "word"
        pdfEntryMode = intent.getStringExtra(EXTRA_PDF_ENTRY_MODE) ?: PDF_ENTRY_MODE_SIGN
        // 埋点：格式转换页浏览
        PageEvents.trackConvert(this, convertFormat)

        recentDocumentStore = RecentDocumentStore.getInstance(this)
        documentRepository = DocumentRepository(this)
        cloudScanService = CloudScanService(this)
        activityPopupRepository = ActivityPopupRepository(this)

        // 初始化文件夹导入相关服务
        uploadManager = FileUploadManager.getInstance(this)
        convertTaskManager = ConvertTaskManager.getInstance(this)
        pdfImportService = PdfImportService.getInstance(this)
        wordImportService = WordImportService.getInstance(this)
        shareImportCoordinator = PdfSignShareImportCoordinator(
            activity = this,
            fileHelper = fileHelper,
            pdfImportService = pdfImportService,
            wordImportService = wordImportService,
            uploadManager = uploadManager,
            documentApi = RetrofitClient.getInstance().documentApi,
            isPdfSignMode = { isPdfSignMode() },
            importPdfForCurrentMode = ::handlePdfModeImport,
            showLoading = ::showLoading,
            hideLoading = ::hideLoading
        )

        launchCoordinator.registerLaunchers()
        initViews()
        setupImportButtons()
        setupViewControls()
        observeRecentDocuments()
        checkLoginStatus()
        checkActivityPopups()

        // 处理外部分享的文件（如从微信分享过来）
        shareImportCoordinator.handleIncomingShare(intent)
    }

    private fun checkActivityPopups() {
        if (hasCheckedActivityPopup) {
            android.util.Log.d("PdfSignActivity", "yyy ActivityPopup/check skipped: hasCheckedActivityPopup=true")
            return
        }
        if (SessionManager.isVip(this)) {
            android.util.Log.d("PdfSignActivity", "yyy ActivityPopup/check skipped: isVip=true")
            return
        }
        hasCheckedActivityPopup = true
        android.util.Log.d(
            "PdfSignActivity",
            "yyy ActivityPopup/check start: loggedIn=${SessionManager.isLoggedIn(this)}, userId=${SessionManager.getUserId(this)}"
        )

        lifecycleScope.launch {
            val earliestShowTime = SystemClock.elapsedRealtime() + ACTIVITY_POPUP_CHECK_DELAY_MS
            loadActivityPopups(earliestShowTime)
        }
    }

    private suspend fun loadActivityPopups(earliestShowTime: Long) {
        val repo = activityPopupRepository ?: return
        try {
            val popups = repo.getPopupsToShow(ActivityPopupRepository.POSITION_SHARE)
            android.util.Log.d("PdfSignActivity", "yyy ActivityPopup/load fetched: count=${popups.size}, ids=${popups.joinToString { it.id.toString() }}")
            val popupToShow = ShareActivityPopupHelper.findEligiblePopup(popups)
            android.util.Log.d("PdfSignActivity", "yyy ActivityPopup/load selected: popupId=${popupToShow?.id}")
            if (popupToShow != null && !isFinishing && !isDestroyed) {
                ShareActivityPopupHelper.awaitEarliestShowTime(earliestShowTime)
                ShareActivityPopupHelper.showSharePopup(this, popupToShow, repo)
            } else {
                android.util.Log.d(
                    "PdfSignActivity",
                    "yyy ActivityPopup/load not shown: popupId=${popupToShow?.id}, isFinishing=$isFinishing, isDestroyed=$isDestroyed"
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("PdfSignActivity", "yyy ActivityPopup/load failed", e)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let { shareImportCoordinator.handleIncomingShare(it) }
    }

    // ==================== 原有方法 ====================

    private fun handleEditedPdfResult(editedPath: String?, previewImages: List<String>) {
        android.util.Log.d(
            "PdfSignActivity",
            "yyy handleResult/start editedPath=$editedPath previews=${previewImages.size} docId=$currentEditingDocumentId " +
                "sourcePath=$currentEditingSourcePath sourceUri=$currentEditingSourceUri"
        )
        val cachedPath = launchCoordinator.cacheEditedPdf(
            editedPath = editedPath,
            currentEditingDocumentId = currentEditingDocumentId,
            currentEditingSourcePath = currentEditingSourcePath
        )
        if (cachedPath == null) {
            android.util.Log.w("PdfSignActivity", "yyy handleResult/cache null editedPath=$editedPath")
            if (!editedPath.isNullOrBlank()) {
                Toast.makeText(this, "编辑后的PDF无效", Toast.LENGTH_SHORT).show()
            }
            return
        }
        android.util.Log.d(
            "PdfSignActivity",
            "yyy handleResult/cached path=$cachedPath exists=${File(cachedPath).exists()} size=${File(cachedPath).takeIf { it.exists() }?.length()}"
        )

        runCatching {
            currentEditingSourcePath = cachedPath
        }.onFailure {
            android.util.Log.w("PdfSignActivity", "yyy handleResult/cache assign fail: ${it.message}", it)
            Toast.makeText(this, "编辑后的PDF无效", Toast.LENGTH_SHORT).show()
        }

        val documentId = currentEditingDocumentId?.takeIf { it.isNotBlank() }
        if (documentId != null) {
            lifecycleScope.launch {
                val updatedAt = System.currentTimeMillis()
                recentDocumentStore.markDocumentUpdated(documentId, updatedAt)
                val saveResult = runCatching {
                    android.util.Log.d("PdfSignActivity", "yyy handleResult/saveDb docId=$documentId path=$cachedPath")
                    savePdfPathToDatabase(documentId, cachedPath, updatedAt)
                    android.util.Log.d("PdfSignActivity", "yyy handleResult/saveDb done docId=$documentId")
                }.onFailure {
                    android.util.Log.w("PdfSignActivity", "yyy handleResult/saveDb fail: ${it.message}", it)
                }
                recentDocumentStore.refresh()
                if (saveResult.isSuccess) {
                    openExportPageForSavedPdf(cachedPath, previewImages)
                } else {
                    Toast.makeText(this@PdfSignActivity, "保存失败，请重试", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            lifecycleScope.launch {
                val saveResult = runCatching {
                    currentEditingSourceUri?.let { sourceUri ->
                        android.util.Log.d("PdfSignActivity", "yyy handleResult/writeUri uri=$sourceUri path=$cachedPath")
                        writePdfBackToSourceUri(sourceUri, File(cachedPath))
                    }
                    android.util.Log.d("PdfSignActivity", "yyy handleResult/saveImported path=$cachedPath")
                    saveImportedPdfToRecentDocuments(cachedPath)
                    android.util.Log.d("PdfSignActivity", "yyy handleResult/saveImported done")
                }.onFailure {
                    android.util.Log.w("PdfSignActivity", "yyy handleResult/import fail: ${it.message}", it)
                }
                recentDocumentStore.refresh()
                if (saveResult.isSuccess) {
                    openExportPageForSavedPdf(cachedPath, previewImages)
                } else {
                    Toast.makeText(this@PdfSignActivity, "保存失败，请重试", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun launchPdfEditor(intent: Intent) {
        startActivity(intent)
        overridePendingTransition(0, 0)
        finish()
    }

    private fun withPdfSignPrefix(title: String): String {
        val prefix = "PDF签名"
        val normalizedTitle = title.ifBlank { prefix }
        return if (normalizedTitle == prefix || normalizedTitle.startsWith("${prefix}_")) {
            normalizedTitle
        } else {
            "${prefix}_$normalizedTitle"
        }
    }

    private fun withWatermarkPrefix(title: String): String {
        val prefix = "PDF去水印"
        val normalizedTitle = title.ifBlank { prefix }
        return if (normalizedTitle == prefix || normalizedTitle.startsWith("${prefix}_")) {
            normalizedTitle
        } else {
            "${prefix}_$normalizedTitle"
        }
    }

    private suspend fun openExportPageForSavedPdf(pdfPath: String, preparedPreviewImages: List<String> = emptyList()) {
        val pdfFile = File(pdfPath)
        if (!pdfFile.exists() || pdfFile.length() <= 0L) {
            android.util.Log.w("PdfSignActivity", "yyy openExport/skip invalid path=$pdfPath")
            return
        }

        val previewImages = preparedPreviewImages.takeIf { it.isNotEmpty() } ?: withContext(Dispatchers.IO) {
            renderPdfPreviewImages(pdfFile)
        }
        val title = currentEditingSourceName
            ?.substringBeforeLast(".")
            ?.takeIf { it.isNotBlank() }
            ?: pdfFile.nameWithoutExtension
                .takeIf { it.isNotBlank() }
            ?: "PDF签名"

        android.util.Log.d(
            "PdfSignActivity",
            "yyy openExport/start path=$pdfPath size=${pdfFile.length()} previews=${previewImages.size} title=$title"
        )
        if (!isFinishing && !isDestroyed) {
            val exportIntent = DocumentExportActivity.createIntent(
                context = this,
                id = pdfFile.absolutePath,
                title = withPdfSignPrefix(title),
                docType = "pdf",
                pageCount = previewImages.size.coerceAtLeast(1),
                previewImages = previewImages
            )
            startActivity(exportIntent)
            overridePendingTransition(0, 0)
            finish()
        } else {
            android.util.Log.w("PdfSignActivity", "yyy openExport/skip finishing=$isFinishing destroyed=$isDestroyed")
        }
    }

    private fun renderPdfPreviewImages(pdfFile: File): List<String> {
        val previewDir = File(cacheDir, "pdf_sign_export_preview_${pdfFile.nameWithoutExtension}").apply {
            if (!exists()) {
                mkdirs()
            }
        }
        previewDir.listFiles()?.forEach { it.delete() }

        val result = mutableListOf<String>()
        return try {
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
            android.util.Log.d("PdfSignActivity", "yyy openExport/preview success count=${result.size}")
            result
        } catch (e: Exception) {
            android.util.Log.w("PdfSignActivity", "yyy openExport/preview fail ${e.message}", e)
            emptyList()
        }
    }

    private suspend fun savePdfPathToDatabase(documentId: String, filePath: String, updatedAt: Long = System.currentTimeMillis()) {
        val byId = documentDao.getDocumentById(documentId)
        val byCloudDirect = documentId.toLongOrNull()?.let { documentDao.getDocumentByCloudId(it) }
        val candidates = listOfNotNull(byId, byCloudDirect).distinctBy { it.id }
        android.util.Log.d(
            "PdfSignActivity",
            "yyy saveDb candidates docId=$documentId count=${candidates.size} ids=${candidates.map { it.id }}"
        )
        if (candidates.isEmpty()) {
            documentDao.updatePdfUrlAndMarkDirty(documentId, filePath, updatedAt)
            android.util.Log.d("PdfSignActivity", "yyy saveDb updateDirect docId=$documentId path=$filePath")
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
            val saved = documentDao.getDocumentById(targetId)
            android.util.Log.d(
                "PdfSignActivity",
                "yyy saveDb updated target=$targetId pdfUrl=${saved?.pdfUrl} updatedAt=${saved?.updatedAt}"
            )
        }
    }

    private suspend fun writePdfBackToSourceUri(sourceUri: Uri, sourceFile: File) {
        withContext(Dispatchers.IO) {
            if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext
            runCatching {
                contentResolver.openOutputStream(sourceUri, "wt")?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                }
                android.util.Log.d("PdfSignActivity", "yyy writeUri/success uri=$sourceUri size=${sourceFile.length()}")
            }.onFailure {
                android.util.Log.w("PdfSignActivity", "yyy writeUri/fail ${it.message}", it)
            }
        }
    }

    private suspend fun saveImportedPdfToRecentDocuments(filePath: String) {
        withContext(Dispatchers.IO) {
            val sourceFile = File(filePath)
            if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext

            val documentId = "pdf_${sourceFile.absolutePath.hashCode()}"
            val now = System.currentTimeMillis()
            val existing = documentDao.getDocumentById(documentId)
            val title = currentEditingSourceName
                ?.takeIf { it.isNotBlank() }
                ?: sourceFile.name
                    .takeIf { it.isNotBlank() }
                ?: "PDF签名_${now}.pdf"

            val entity = DocumentEntity(
                id = documentId,
                title = withPdfSignPrefix(title),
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
            android.util.Log.d(
                "PdfSignActivity",
                "yyy saveImported/insert id=$documentId title=${withPdfSignPrefix(title)} path=${sourceFile.absolutePath} size=${sourceFile.length()}"
            )
            currentEditingDocumentId = documentId
        }
    }

    private fun initViews() {
        recyclerView = findViewById(R.id.rv_documents)
        progressBar = findViewById(R.id.progress_bar)
        emptyView = findViewById(R.id.empty_view)
        tvMainTitle = findViewById(R.id.tv_main_title)
        tvSubtitle1 = findViewById(R.id.tv_subtitle1)
        tvSubtitle2 = findViewById(R.id.tv_subtitle2)
        formatIcon = findViewById(R.id.iv_format_icon)
        backButton = findViewById(R.id.btn_back)

        val config = getUiConfig(convertFormat)
        tvMainTitle?.setText(config.titleRes)
        tvSubtitle1?.setText(config.subtitle1Res)
        tvSubtitle2?.setText(config.subtitle2Res)
        formatIcon?.setImageResource(config.iconRes)
        backButton?.setOnClickListener { finish() }
        findViewById<MaterialToolbar?>(R.id.toolbar)?.setNavigationOnClickListener { finish() }

        findViewById<ImageView>(R.id.iv_page_background)?.setImageResource(config.backgroundRes)
        findViewById<View>(R.id.view_bottom_gradient_overlay)?.visibility = View.GONE

        // 设置RecyclerView
        documentAdapter = DocumentSelectAdapter { selected ->
            updateStartButtonState(selected)
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = documentAdapter

        startButton = findViewById(R.id.btn_start_convert)
        (startButton as? TextView)?.setText(R.string.pdf_sign_primary_action)
        startButton?.setOnClickListener { startConversion() }
        updateStartButtonState(null)

        // 初始化加载动画
        loadingContainer = findViewById(R.id.loading_container)
        loadingGif = findViewById(R.id.loading_gif)
        loadingGif?.let {
            Glide.with(this)
                .load(R.drawable.loading)
                .into(it)
        }
    }

    /**
     * 设置导入按钮点击事件
     */
    private fun setupImportButtons() {
        val localFilesButton = findViewById<LinearLayout>(R.id.ll_local_files)
        val cameraButton = findViewById<LinearLayout>(R.id.ll_camera)
        val albumButton = findViewById<LinearLayout>(R.id.ll_album)
        val wechatButton = findViewById<LinearLayout>(R.id.ll_wechat)
        val importOptionsLayout = findViewById<LinearLayout>(R.id.layout_import_options)
        val localImportIcon = findViewById<ImageView>(R.id.iv_local_import_icon)
        val wechatImportLabel = findViewById<TextView>(R.id.tv_wechat_import_label)

        if (isPdfSignMode()) {
            // PDF签名页只保留本地文档和微信导入，两项各占一半。
            cameraButton?.visibility = View.GONE
            albumButton?.visibility = View.GONE
            importOptionsLayout?.weightSum = 2f
            localImportIcon?.setImageResource(R.drawable.pdf_sign_local_icon)
            wechatImportLabel?.setText(R.string.convert_import_wechat)
            wechatImportLabel?.setTypeface(wechatImportLabel.typeface, Typeface.BOLD)
        }

        // 本地文档导入
        localFilesButton?.setOnClickListener {
            openFilePicker()
        }

        // 拍照导入
        cameraButton?.setOnClickListener {
            checkCameraPermissionAndLaunch()
        }

        // 相册导入
        albumButton?.setOnClickListener {
            openAlbumPicker()
        }

        // 微信导入
        wechatButton?.setOnClickListener {
            openWechatFilesPicker()
        }
    }

    /**
     * 打开文件选择器
     */
    private fun openFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
            if (isPdfSignMode()) {
                type = PDF_MIME
            } else {
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                    "image/*",
                    "application/pdf",
                    "application/msword",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.ms-excel",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "text/plain"
                ))
            }
        }
        launchCoordinator.filePickerLauncher.launch(intent)
    }

    /**
     * 打开相册选择器
     * 参考 DocumentFragment 的实现方式
     */
    private fun openAlbumPicker() {
        // 使用 ACTION_GET_CONTENT 打开系统图片选择器
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            // 只显示可以打开的内容
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        // 创建选择器，让用户选择使用哪个应用打开
        val chooserIntent = Intent.createChooser(intent, "选择图片")
        launchCoordinator.albumPickerLauncher.launch(chooserIntent)
    }

    /**
     * 显示微信导入引导弹窗
     * 引导用户从微信分享文件到本应用
     */
    private fun openWechatFilesPicker() {
        WechatImportGuideDialog.newInstance("请选择PDF文件进行导入")
            .show(supportFragmentManager, WechatImportGuideDialog.TAG)
    }

    /**
     * 检查相机权限并启动
     * 为通过APP市场审核，在请求权限前先显示引导弹窗说明权限用途
     */
    private fun checkCameraPermissionAndLaunch() {
        when {
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED -> {
                // 已有权限，直接启动相机
                launchCoordinator.launchCamera()
            }
            else -> {
                // 显示权限引导弹窗，说明为什么需要相机权限
                showCameraPermissionGuide()
            }
        }
    }

    /**
     * 显示相机权限引导弹窗
     * 符合应用市场审核要求：在请求权限前向用户说明权限用途
     */
    private fun showCameraPermissionGuide() {
        CameraPermissionDialog.newInstance()
            .setOnGrantClickListener {
                // 用户同意后再请求系统权限
                launchCoordinator.cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
            .setOnCancelClickListener {
                // 用户取消，不做任何操作
            }
            .show(supportFragmentManager, CameraPermissionDialog.TAG)
    }

    /**
     * 处理选择的文件
     */
    private fun handleSelectedFile(uri: Uri, sourceType: String) {
        val fileName = fileHelper.getFileName(uri) ?: "未知文件"
        val fileSize = fileHelper.getFileSize(uri)
        val fileType = fileHelper.getFileType(uri, fileName)

        if (isPdfSignMode()) {
            if (fileType != "pdf") {
                Toast.makeText(this, "只支持PDF文件导入", Toast.LENGTH_SHORT).show()
                return
            }
            handlePdfModeImport(uri, fileName)
            return
        }

        // 显示导入预览弹窗
        val dialog = ImportPreviewDialog.newInstance(
            fileUri = uri,
            fileName = fileName,
            fileSize = fileSize,
            fileType = fileType,
            targetFormat = convertFormat
        )

        dialog.setOnConvertClickListener { fileUri, format ->
            startImportConversion(fileUri, fileName, format, fileType)
        }

        dialog.show(supportFragmentManager, ImportPreviewDialog.TAG)
    }

    /**
     * 处理相机拍照结果
     */
    private fun handleCameraPhoto(uri: Uri) {
        val fileName = "拍照_${System.currentTimeMillis()}.jpg"
        val fileSize = fileHelper.getFileSize(uri)

        // 显示导入预览弹窗
        val dialog = ImportPreviewDialog.newInstance(
            fileUri = uri,
            fileName = fileName,
            fileSize = fileSize,
            fileType = "image",
            targetFormat = convertFormat
        )

        dialog.setOnConvertClickListener { fileUri, format ->
            startImportConversion(fileUri, fileName, format, "image")
        }

        dialog.show(supportFragmentManager, ImportPreviewDialog.TAG)
    }

    /**
     * 开始导入文件的转换
     */
    private fun startImportConversion(
        uri: Uri,
        fileName: String,
        format: String,
        sourceFileType: String? = null
    ) {
        if (isConverting) return

        val resolvedSourceType = sourceFileType ?: fileHelper.getFileType(uri, fileName)
        val isTxtImport = resolvedSourceType == "txt" || isTxtImportSource(uri, fileName)
        if (isTxtImport && format == "excel") {
            Toast.makeText(this, getString(R.string.convert_txt_not_support_excel), Toast.LENGTH_SHORT).show()
            return
        }

        // 检查配额
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@PdfSignActivity,
                featureKey = FeatureKey.FORMAT_CONVERT,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    isConverting = true
                    showLoading()

                    try {
                        // 将Uri复制到本地缓存
                        val localFile = fileHelper.copyUriToCache(uri, fileName)
                        if (localFile == null) {
                            Toast.makeText(
                                this@PdfSignActivity,
                                "文件读取失败",
                                Toast.LENGTH_SHORT
                            ).show()
                            hideLoading()
                            return@checkAndExecute
                        }

                        if (isTxtImport || isTxtFile(localFile.name) || isTxtFile(fileName)) {
                            val txtSuccess = convertTxtFileAndShare(
                                txtFile = localFile,
                                targetFormat = format,
                                outputBaseName = fileName.substringBeforeLast(".")
                            )
                            if (txtSuccess) {
                                FeatureQuotaManager.consumeAsync(
                                    this@PdfSignActivity,
                                    FeatureKey.FORMAT_CONVERT
                                )
                            }
                            return@checkAndExecute
                        }

                        val imagePaths = listOf(localFile.absolutePath)

                        when (format) {
                            "word" -> convertWithCloud(imagePaths, "word")
                            "excel" -> convertWithCloud(imagePaths, "excel")
                            "pdf" -> exportToPdf(imagePaths, fileName.substringBeforeLast("."))
                            "picture" -> exportToPicture(imagePaths, importFileType = resolvedSourceType)
                            else -> convertWithCloud(imagePaths, "word")
                        }
                        // 转换成功后消耗配额
                        FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
                    } finally {
                        isConverting = false
                        updateStartButtonState(documentAdapter.getSelectedDocument())
                    }
                }
            )
        }
    }

    /**
     * 设置视图控制按钮
     */
    private fun setupViewControls() {
        // 视图模式切换
        findViewById<ImageView>(R.id.iv_view_mode)?.setOnClickListener {
            isGridMode = !isGridMode
            updateViewMode()
        }
        
        // 排序切换
        findViewById<ImageView>(R.id.iv_sort)?.setOnClickListener {
            isSortAscending = !isSortAscending
            updateSortIcon()
            submitSortedRecentDocuments()
        }
        
        // 初始化排序图标
        updateSortIcon()
    }
    
    /**
     * 更新排序图标
     */
    private fun updateSortIcon() {
        val ivSort = findViewById<ImageView>(R.id.iv_sort)
        if (isSortAscending) {
            // 升序
            ivSort?.setImageResource(R.drawable.ascending_order)
        } else {
            // 降序
            ivSort?.setImageResource(R.drawable.descending_order_sort)
        }
    }
    
    /**
     * 更新视图模式
     */
    private fun updateViewMode() {
        val ivViewMode = findViewById<ImageView>(R.id.iv_view_mode)
        if (isGridMode) {
            // 切换到网格视图（一行三个）
            recyclerView.layoutManager = GridLayoutManager(this, 3)
            ivViewMode?.setImageResource(R.drawable.ic_view_list)
            documentAdapter.setGridMode(true)
        } else {
            // 切换到列表视图
            recyclerView.layoutManager = LinearLayoutManager(this)
            ivViewMode?.setImageResource(R.drawable.ic_view_grid)
            documentAdapter.setGridMode(false)
        }
    }

    private fun observeRecentDocuments() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                recentDocumentStore.documents.collectLatest { documents ->
                    currentVisibleDocuments = documents
                        .filterNot { isIdPhotoDocument(it) }
                        .filter { !isPdfSignMode() || isPdfDocument(it) }
                    submitSortedRecentDocuments()
                    progressBar.visibility = View.GONE
                }
            }
        }
    }

    private fun submitSortedRecentDocuments() {
        val sortedDocuments = if (isSortAscending) {
            currentVisibleDocuments.sortedBy { it.updatedAt }
        } else {
            currentVisibleDocuments.sortedByDescending { it.updatedAt }
        }

        showEmptyState(sortedDocuments.isEmpty())
        documentAdapter.submitList(sortedDocuments)
        updateStartButtonState(documentAdapter.getSelectedDocument())
    }

    /**
     * 检查登录状态
     */
    private fun checkLoginStatus() {
        if (!SessionManager.isLoggedIn(this)) {
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        
        loadDocuments()
    }

    private fun isPdfSignMode(): Boolean = convertFormat == "pdf"

    private fun isPdfEditEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_EDIT
    }

    private fun isPdfContentEditEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_CONTENT_EDIT
    }

    private fun isPdfTextExtractEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_TEXT_EXTRACT
    }

    private fun isPdfWatermarkRemoveEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_WATERMARK_REMOVE
    }

    private fun isPdfHandwritingRemoveEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_HANDWRITING_REMOVE
    }

    private fun isPdfWatermarkLikeRemoveEntryMode(): Boolean {
        return isPdfWatermarkRemoveEntryMode() || isPdfHandwritingRemoveEntryMode()
    }

    private fun isPdfToWordEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_TO_WORD
    }

    private fun isPdfToExcelEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_TO_EXCEL
    }

    private fun isPdfToOfficeEntryMode(): Boolean {
        return isPdfToWordEntryMode() || isPdfToExcelEntryMode()
    }

    private fun isPdfToImagesEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_TO_IMAGES
    }

    private fun isPdfToLongImageEntryMode(): Boolean {
        return isPdfSignMode() && pdfEntryMode == PDF_ENTRY_MODE_TO_LONG_IMAGE
    }

    private fun getPdfToOfficeTargetFormat(): String {
        return if (isPdfToExcelEntryMode()) "excel" else "word"
    }

    private fun isPdfDocument(document: Document): Boolean {
        return document.docType == "pdf" ||
            document.title.endsWith(".pdf", ignoreCase = true)
    }

    private fun handlePdfModeImport(uri: Uri, fileName: String) {
        if (isPdfWatermarkLikeRemoveEntryMode()) {
            importPdfAndRemoveWatermark(uri, fileName)
            return
        }
        if (isPdfTextExtractEntryMode()) {
            importPdfAndExtractText(uri, fileName)
            return
        }
        if (isPdfToOfficeEntryMode()) {
            hideLoading()
            startImportConversion(uri, fileName, getPdfToOfficeTargetFormat(), "pdf")
            return
        }
        if (isPdfToImagesEntryMode()) {
            importPdfAndConvertToImages(uri, fileName)
            return
        }
        if (isPdfToLongImageEntryMode()) {
            importPdfAndConvertToLongImage(uri, fileName)
            return
        }
        importPdfAndOpenEditor(uri, fileName)
    }

    private fun importPdfAndConvertToImages(uri: Uri, fileName: String) {
        showLoading()
        lifecycleScope.launch {
            try {
                val localPdfFile = withContext(Dispatchers.IO) {
                    fileHelper.copyUriToCache(uri, fileName.ifBlank { "import.pdf" })
                }

                android.util.Log.d(
                    "PdfSignActivity",
                    "yyy pdfToImages/import copied path=${localPdfFile?.absolutePath} exists=${localPdfFile?.exists()} size=${localPdfFile?.length()}"
                )
                if (localPdfFile == null || !localPdfFile.exists()) {
                    hideLoading()
                    Toast.makeText(this@PdfSignActivity, "PDF读取失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                FeatureQuotaManager.checkAndExecute(
                    context = this@PdfSignActivity,
                    featureKey = FeatureKey.FORMAT_CONVERT,
                    fragmentManager = supportFragmentManager,
                    onAllowed = {
                        convertPdfToImages(localPdfFile.absolutePath)
                        FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
                    },
                    onDenied = {
                        hideLoading()
                        VipUpgradeDialog.newInstance().show(supportFragmentManager, VipUpgradeDialog.TAG)
                    }
                )
            } catch (e: Exception) {
                hideLoading()
                android.util.Log.w("PdfSignActivity", "yyy pdfToImages/import fail ${e.message}", e)
                Toast.makeText(this@PdfSignActivity, "PDF转图片失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun importPdfAndConvertToLongImage(uri: Uri, fileName: String) {
        showLoading()
        lifecycleScope.launch {
            try {
                val localPdfFile = withContext(Dispatchers.IO) {
                    fileHelper.copyUriToCache(uri, fileName.ifBlank { "import.pdf" })
                }

                if (localPdfFile == null || !localPdfFile.exists()) {
                    hideLoading()
                    Toast.makeText(this@PdfSignActivity, "PDF读取失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                FeatureQuotaManager.checkAndExecute(
                    context = this@PdfSignActivity,
                    featureKey = FeatureKey.FORMAT_CONVERT,
                    fragmentManager = supportFragmentManager,
                    onAllowed = {
                        convertPdfToLongImage(localPdfFile.absolutePath)
                        FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
                    },
                    onDenied = {
                        hideLoading()
                        VipUpgradeDialog.newInstance().show(supportFragmentManager, VipUpgradeDialog.TAG)
                    }
                )
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "PDF转长图失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun importPdfAndOpenEditor(uri: Uri, fileName: String) {
        showLoading()
        lifecycleScope.launch {
            try {
                val localPdfFile = withContext(Dispatchers.IO) {
                    fileHelper.copyUriToCache(uri, fileName.ifBlank { "import.pdf" })
                }

                if (localPdfFile == null || !localPdfFile.exists()) {
                    hideLoading()
                    Toast.makeText(this@PdfSignActivity, "PDF读取失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                hideLoading()
                currentEditingDocumentId = null
                currentEditingSourcePath = localPdfFile.absolutePath
                currentEditingSourceUri = uri
                currentEditingSourceName = fileName
                android.util.Log.d(
                    "PdfSignActivity",
                    "yyy openEditor/import path=${localPdfFile.absolutePath} size=${localPdfFile.length()} uri=$uri name=$fileName"
                )
                val intent = Intent(this@PdfSignActivity, PdfEditActivity::class.java).apply {
                    putExtra(PdfEditActivity.EXTRA_PDF_PATH, localPdfFile.absolutePath)
                    putExtra(PdfEditActivity.EXTRA_DIRECT_EXPORT, true)
                    putExtra(PdfEditActivity.EXTRA_PDF_EDIT_ENTRY, isPdfEditEntryMode() || isPdfContentEditEntryMode())
                    putExtra(PdfEditActivity.EXTRA_PDF_CONTENT_EDIT_ENTRY, isPdfContentEditEntryMode())
                    putExtra(PdfEditActivity.EXTRA_SOURCE_URI, uri.toString())
                    putExtra(PdfEditActivity.EXTRA_SOURCE_NAME, fileName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                launchPdfEditor(intent)
            } catch (e: Exception) {
                window.decorView.visibility = View.VISIBLE
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "PDF导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun importPdfAndRemoveWatermark(uri: Uri, fileName: String) {
        showLoading()
        lifecycleScope.launch {
            try {
                val localPdfFile = withContext(Dispatchers.IO) {
                    fileHelper.copyUriToCache(uri, fileName.ifBlank { "import.pdf" })
                }

                if (localPdfFile == null || !localPdfFile.exists()) {
                    hideLoading()
                    Toast.makeText(this@PdfSignActivity, "PDF读取失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                hideLoading()
                currentEditingDocumentId = null
                currentEditingSourcePath = localPdfFile.absolutePath
                currentEditingSourceUri = uri
                currentEditingSourceName = fileName
                val intent = Intent(this@PdfSignActivity, PdfEditActivity::class.java).apply {
                    putExtra(PdfEditActivity.EXTRA_PDF_PATH, localPdfFile.absolutePath)
                    putExtra(PdfEditActivity.EXTRA_DIRECT_EXPORT, true)
                    putExtra(PdfEditActivity.EXTRA_PDF_WATERMARK_REMOVE_ENTRY, true)
                    putExtra(PdfEditActivity.EXTRA_PDF_HANDWRITING_REMOVE_ENTRY, isPdfHandwritingRemoveEntryMode())
                    putExtra(PdfEditActivity.EXTRA_SOURCE_URI, uri.toString())
                    putExtra(PdfEditActivity.EXTRA_SOURCE_NAME, fileName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                launchPdfEditor(intent)
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "PDF去水印失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun importPdfAndExtractText(uri: Uri, fileName: String) {
        showLoading()
        lifecycleScope.launch {
            try {
                val localPdfFile = withContext(Dispatchers.IO) {
                    fileHelper.copyUriToCache(uri, fileName.ifBlank { "import.pdf" })
                }

                if (localPdfFile == null || !localPdfFile.exists()) {
                    hideLoading()
                    Toast.makeText(this@PdfSignActivity, "PDF读取失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                hideLoading()
                launchPdfTextExtract(localPdfFile, fileName)
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "PDF文字提取失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun launchPdfTextExtract(pdfFile: File, title: String) {
        TextSelectionActivity.startWithPendingPdf(
            this,
            pdfFile.absolutePath,
            title
        )
        overridePendingTransition(0, 0)
        finish()
    }

    private fun removeWatermarkForDocument(document: Document) {
        showLoading()
        lifecycleScope.launch {
            try {
                val pdfFile = resolvePdfSourceFile(document)
                if (pdfFile == null || !pdfFile.exists()) {
                    hideLoading()
                    Toast.makeText(this@PdfSignActivity, "未找到可处理的PDF文件", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                hideLoading()
                currentEditingDocumentId = document.id
                currentEditingSourcePath = pdfFile.absolutePath
                currentEditingSourceUri = null
                currentEditingSourceName = document.title
                val intent = Intent(this@PdfSignActivity, PdfEditActivity::class.java).apply {
                    putExtra(PdfEditActivity.EXTRA_PDF_PATH, pdfFile.absolutePath)
                    putExtra(PdfEditActivity.EXTRA_DOCUMENT_ID, getCloudId(document))
                    putExtra(PdfEditActivity.EXTRA_DIRECT_EXPORT, true)
                    putExtra(PdfEditActivity.EXTRA_PDF_WATERMARK_REMOVE_ENTRY, true)
                    putExtra(PdfEditActivity.EXTRA_PDF_HANDWRITING_REMOVE_ENTRY, isPdfHandwritingRemoveEntryMode())
                    putExtra(PdfEditActivity.EXTRA_LOCAL_DOCUMENT_ID, document.id)
                    putExtra(PdfEditActivity.EXTRA_SOURCE_NAME, document.title)
                }
                launchPdfEditor(intent)
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "PDF去水印失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private suspend fun removeWatermarkFromPdf(pdfFile: File, title: String) {
        FeatureQuotaManager.checkAndExecute(
            context = this@PdfSignActivity,
            featureKey = FeatureKey.WATERMARK_REMOVE,
            fragmentManager = supportFragmentManager,
            onAllowed = {
                Toast.makeText(this@PdfSignActivity, "正在处理PDF去水印", Toast.LENGTH_SHORT).show()
                val result = withContext(Dispatchers.IO) {
                    createWatermarkRemovedPdf(pdfFile, title)
                }

                hideLoading()
                if (result.isFailure) {
                    Toast.makeText(
                        this@PdfSignActivity,
                        "PDF去水印失败: ${result.exceptionOrNull()?.message ?: "请重试"}",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@checkAndExecute
                }

                val outputFile = result.getOrNull()
                if (outputFile == null || !outputFile.exists() || outputFile.length() <= 0L) {
                    Toast.makeText(this@PdfSignActivity, "PDF去水印失败，请重试", Toast.LENGTH_SHORT).show()
                    return@checkAndExecute
                }

                FeatureQuotaManager.consumeAsync(
                    this@PdfSignActivity,
                    FeatureKey.WATERMARK_REMOVE
                )
                openExportPageForSavedPdf(outputFile.absolutePath)
            },
            onDenied = {
                hideLoading()
                VipUpgradeDialog.newInstance().show(supportFragmentManager, VipUpgradeDialog.TAG)
            }
        )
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
                        android.graphics.Rect(0, 0, pageBitmap.width, pageBitmap.height),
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
            val safeTitle = withWatermarkPrefix(title.ifBlank { "PDF去水印" })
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

    private fun openPdfEditorForDocument(document: Document) {
        if (isPdfEditEntryMode() || isPdfContentEditEntryMode()) {
            openPdfDetailForEditEntry(document)
            return
        }
        lifecycleScope.launch {
            showLoading()
            try {
                val pdfFile = resolvePdfSourceFile(document)
                hideLoading()

                if (pdfFile == null || !pdfFile.exists()) {
                    Toast.makeText(this@PdfSignActivity, "未找到可编辑的PDF文件", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                currentEditingDocumentId = document.id
                currentEditingSourcePath = pdfFile.absolutePath
                currentEditingSourceUri = null
                currentEditingSourceName = document.title
                android.util.Log.d(
                    "PdfSignActivity",
                    "yyy openEditor/document docId=${document.id} path=${pdfFile.absolutePath} size=${pdfFile.length()} title=${document.title}"
                )
                val intent = Intent(this@PdfSignActivity, PdfEditActivity::class.java).apply {
                    putExtra(PdfEditActivity.EXTRA_PDF_PATH, pdfFile.absolutePath)
                    putExtra(PdfEditActivity.EXTRA_DOCUMENT_ID, getCloudId(document))
                    putExtra(PdfEditActivity.EXTRA_DIRECT_EXPORT, true)
                    putExtra(PdfEditActivity.EXTRA_PDF_EDIT_ENTRY, isPdfEditEntryMode() || isPdfContentEditEntryMode())
                    putExtra(PdfEditActivity.EXTRA_PDF_CONTENT_EDIT_ENTRY, isPdfContentEditEntryMode())
                    putExtra(PdfEditActivity.EXTRA_LOCAL_DOCUMENT_ID, document.id)
                    putExtra(PdfEditActivity.EXTRA_SOURCE_NAME, document.title)
                }
                launchPdfEditor(intent)
            } catch (e: Exception) {
                window.decorView.visibility = View.VISIBLE
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "打开PDF失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openPdfDetailForEditEntry(document: Document) {
        openPdfDetailForEntry(
            document = document,
            initialTabIndex = 1,
            editEntryMode = if (isPdfContentEditEntryMode()) {
                DocumentDetailActivity.PDF_EDIT_ENTRY_MODE_CONTENT_EDIT
            } else {
                DocumentDetailActivity.PDF_EDIT_ENTRY_MODE_EDIT
            }
        )
    }

    private fun openPdfDetailForImageEntry(document: Document) {
        openPdfDetailForEntry(
            document = document,
            initialTabIndex = 0,
            editEntryMode = null
        )
    }

    private fun openPdfDetailForEntry(
        document: Document,
        initialTabIndex: Int,
        editEntryMode: String?
    ) {
        val previewImages = document.pages.mapNotNull { page ->
            page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath.takeIf { it.isNotBlank() }
        }
        val intent = DocumentDetailActivity.createIntent(
            context = this,
            id = document.id,
            title = document.title,
            date = "",
            time = "",
            size = "",
            pageCount = document.pageCount,
            previewImages = previewImages,
            isFavorite = document.isFavorite,
            docType = "pdf"
        ).apply {
            putExtra(DocumentDetailActivity.EXTRA_INITIAL_TAB_INDEX, initialTabIndex)
            editEntryMode?.let {
                putExtra(DocumentDetailActivity.EXTRA_PDF_EDIT_ENTRY_MODE, it)
            }
        }
        startActivity(intent)
        overridePendingTransition(0, 0)
        finish()
    }

    private fun extractTextForPdfDocument(document: Document) {
        lifecycleScope.launch {
            showLoading()
            try {
                val pdfFile = resolvePdfSourceFile(document)
                hideLoading()

                if (pdfFile == null || !pdfFile.exists()) {
                    Toast.makeText(this@PdfSignActivity, "未找到可提取的PDF文件", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                launchPdfTextExtract(pdfFile, document.title)
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "PDF文字提取失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun convertPdfDocumentToImages(document: Document) {
        lifecycleScope.launch {
            if (isConverting) return@launch
            isConverting = true
            updateStartButtonState(document)
            showLoading()
            try {
                val pdfFile = resolvePdfSourceFile(document)
                if (pdfFile == null || !pdfFile.exists()) {
                    hideLoading()
                    Toast.makeText(this@PdfSignActivity, "未找到可转换的PDF文件", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                convertPdfToImages(pdfFile.absolutePath)
                FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "PDF转图片失败: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isConverting = false
                updateStartButtonState(documentAdapter.getSelectedDocument())
            }
        }
    }

    private fun convertPdfDocumentToLongImage(document: Document) {
        lifecycleScope.launch {
            if (isConverting) return@launch
            isConverting = true
            updateStartButtonState(document)
            showLoading()
            try {
                val pdfFile = resolvePdfSourceFile(document)
                if (pdfFile == null || !pdfFile.exists()) {
                    hideLoading()
                    Toast.makeText(this@PdfSignActivity, "未找到可转换的PDF文件", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                convertPdfToLongImage(pdfFile.absolutePath)
                FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@PdfSignActivity, "PDF转长图失败: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isConverting = false
                updateStartButtonState(documentAdapter.getSelectedDocument())
            }
        }
    }

    /**
     * 加载文档列表
     */
    private fun loadDocuments() {
        progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                recentDocumentStore.refresh()
            } catch (e: Exception) {
                progressBar.visibility = View.GONE
                showEmptyState(true)
                Toast.makeText(
                    this@PdfSignActivity,
                    "加载文档失败: ${e.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * 开始转换
     */
    private fun startConversion() {
        if (isConverting) return

        val selected = documentAdapter.getSelectedDocument()
        if (selected == null) {
            Toast.makeText(this, "请先选择需要导入的PDF文件", Toast.LENGTH_SHORT).show()
            return
        }

        if (isPdfSignMode()) {
            if (isPdfWatermarkLikeRemoveEntryMode()) {
                removeWatermarkForDocument(selected)
                return
            }
            if (isPdfTextExtractEntryMode()) {
                extractTextForPdfDocument(selected)
                return
            }
            if (isPdfToOfficeEntryMode()) {
                lifecycleScope.launch {
                    FeatureQuotaManager.checkAndExecute(
                        context = this@PdfSignActivity,
                        featureKey = FeatureKey.FORMAT_CONVERT,
                        fragmentManager = supportFragmentManager,
                        onAllowed = {
                            performConversion(selected, getPdfToOfficeTargetFormat())
                        }
                    )
                }
                return
            }
            if (isPdfToImagesEntryMode()) {
                openPdfDetailForImageEntry(selected)
                return
            }
            if (isPdfToLongImageEntryMode()) {
                openPdfDetailForImageEntry(selected)
                return
            }
            openPdfEditorForDocument(selected)
            return
        }

        if (convertFormat == "excel" && isTxtDocument(selected)) {
            Toast.makeText(this, getString(R.string.convert_txt_not_support_excel), Toast.LENGTH_SHORT).show()
            return
        }

        // 检查配额
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@PdfSignActivity,
                featureKey = FeatureKey.FORMAT_CONVERT,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    performConversion(selected, convertFormat)
                }
            )
        }
    }

    /**
     * 执行转换（配额检查通过后调用）
     */
    private fun performConversion(selected: Document, targetFormat: String = convertFormat) {
        // 埋点：转换开始
        ConvertEvents.trackStart(this, "image", targetFormat)

        lifecycleScope.launch {
            isConverting = true
            updateStartButtonState(selected)
            showLoading()

            try {
                if (isTxtDocument(selected)) {
                    val txtSuccess = tryConvertTxtDocument(selected, targetFormat)
                    if (txtSuccess) {
                        FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
                    }
                    return@launch
                }

                // 先尝试获取已有的目标格式，避免不必要的云端API调用
                val cloudId = getCloudId(selected)
                if (cloudId != null && targetFormat != "picture") {
                    val existingFormatUrl = tryGetExistingFormat(cloudId, targetFormat)
                    if (existingFormatUrl != null) {
                        android.util.Log.d("DocumentConvert", "发现已有格式: $targetFormat, 直接下载")
                        val success = downloadAndShareExistingFormat(
                            url = existingFormatUrl,
                            format = targetFormat,
                            sourceDocument = selected
                        )
                        if (success) {
                            FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
                            return@launch
                        }
                        val refreshedFormatUrl = tryGetExistingFormat(
                            cloudId,
                            targetFormat,
                            forceRefresh = true
                        )
                        if (!refreshedFormatUrl.isNullOrBlank()) {
                            android.util.Log.d("DocumentConvert", "formats refresh retry: $targetFormat")
                            val refreshedSuccess = downloadAndShareExistingFormat(
                                url = refreshedFormatUrl,
                                format = targetFormat,
                                sourceDocument = selected
                            )
                            if (refreshedSuccess) {
                                FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
                                return@launch
                            }
                        }
                        // 下载失败，降级到云端转换
                        android.util.Log.w("DocumentConvert", "已有格式下载失败，降级到云端转换")
                    }

                    // 尝试服务端格式转换（Word→Excel, Word→PDF, PDF→Word, PDF→Excel）
                    val serverConvertSuccess = tryServerConversion(cloudId, targetFormat, selected)
                    if (serverConvertSuccess) {
                        FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
                        return@launch
                    }
                }

                if (targetFormat == "excel" && selected.docType == "word") {
                    hideLoading()
                    Toast.makeText(
                        this@PdfSignActivity,
                        "Word 转 Excel 失败，请稍后重试",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }

                val document = ensureDocumentPages(selected)
                val imagePaths = document.pages
                    .sortedBy { it.order }
                    .map { it.imagePath }
                    .filter { it.isNotBlank() }

                if (imagePaths.isEmpty()) {
                    // 如果没有图片页面，提示用户该文档不支持当前转换
                    Toast.makeText(
                        this@PdfSignActivity,
                        "当前文档没有可转换的页面",
                        Toast.LENGTH_SHORT
                    ).show()
                    hideLoading()
                    return@launch
                }

                when (targetFormat) {
                    "word" -> convertWithCloud(imagePaths, "word", sourceDocument = selected)
                    "excel" -> convertWithCloud(imagePaths, "excel", sourceDocument = selected)
                    "pdf" -> exportToPdf(imagePaths, document.title, sourceDocument = selected)
                    "picture" -> exportToPicture(
                        imagePaths,
                        skipEnhanceForImageSource = shouldSkipEnhance(selected)
                    )
                    else -> convertWithCloud(imagePaths, "word", sourceDocument = selected)
                }
                // 转换成功后消耗配额
                FeatureQuotaManager.consumeAsync(this@PdfSignActivity, FeatureKey.FORMAT_CONVERT)
            } finally {
                isConverting = false
                updateStartButtonState(documentAdapter.getSelectedDocument())
            }
        }
    }

    /**
     * 如果列表数据缺少页详情，则尝试请求文档详情补充图片
     * 优先使用 formats API 获取完整页面数据
     */
    private suspend fun ensureDocumentPages(document: Document): Document {
        // 如果已有有效的页面路径，直接返回（但需要确保 URL 已签名）
        val hasValidPages = document.pages.isNotEmpty() &&
            document.pages.any { it.imagePath.isNotBlank() }
        if (hasValidPages) {
            // 对现有页面的 URL 进行签名
            return signDocumentPageUrls(document)
        }

        // 尝试从 formats API 获取完整页面数据
        val cloudId = getCloudId(document)
        if (cloudId != null) {
            try {
                val result = documentFormatsRepository.getDocumentFormats(cloudId)
                result.getOrNull()?.let { formatsData ->
                    if (formatsData.pages.isNotEmpty()) {
                        android.util.Log.d("DocumentConvert", "从 formats API 获取到 ${formatsData.pages.size} 个页面")
                        val pages = formatsData.pages.map { pageInfo ->
                            // 对每个页面 URL 进行签名
                            val signedImageUrl = signUrlIfNeeded(pageInfo.imageUrl)
                            val signedThumbUrl = pageInfo.thumbnailUrl?.let { signUrlIfNeeded(it) }
                            com.example.lumiscan.domain.model.Page(
                                id = pageInfo.id.toString(),
                                documentId = document.id,
                                imagePath = signedImageUrl,
                                thumbPath = signedThumbUrl,
                                order = pageInfo.order
                            )
                        }
                        android.util.Log.d("DocumentConvert", "页面 URL 签名完成")
                        return document.copy(pages = pages)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("DocumentConvert", "formats API 调用失败: ${e.message}")
            }
        }

        // 降级：使用旧的 document API
        android.util.Log.d("DocumentConvert", "降级使用 document API 获取页面数据")
        val doc = documentRepository.getDocument(document.id) ?: document
        return signDocumentPageUrls(doc)
    }

    /**
     * 对文档中所有页面的 URL 进行签名
     */
    private suspend fun signDocumentPageUrls(document: Document): Document {
        if (document.pages.isEmpty()) return document

        val signedPages = document.pages.map { page ->
            val signedImageUrl = signUrlIfNeeded(page.imagePath)
            val signedThumbUrl = page.thumbPath?.let { signUrlIfNeeded(it) }
            page.copy(imagePath = signedImageUrl, thumbPath = signedThumbUrl)
        }
        return document.copy(pages = signedPages)
    }

    /**
     * 对单个 URL 进行签名（如果需要）
     */
    private suspend fun signUrlIfNeeded(url: String): String {
        // 非 HTTP URL（本地路径）不需要签名
        if (!url.startsWith("http", ignoreCase = true)) return url

        // 已经签名的 URL 不需要再次签名
        if (url.contains("Signature", ignoreCase = true)) return url

        // 非私有 OSS URL 不需要签名
        if (!ossManager.isPrivateOssUrl(url)) return url

        // 生成签名 URL
        return try {
            val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(url)
            android.util.Log.d("DocumentConvert", "URL 签名成功: ${url.take(50)}... -> 已签名")
            signedUrl
        } catch (e: Exception) {
            android.util.Log.w("DocumentConvert", "URL 签名失败: ${e.message}")
            url
        }
    }

    /**
     * 获取文档的云端 ID
     */
    private suspend fun getCloudId(document: Document): String? {
        // 如果 document.id 是数字，可能就是 cloudId
        if (document.id.toLongOrNull() != null) return document.id

        // 从数据库查询 cloudId
        val entity = documentDao.getDocumentById(document.id)
        return entity?.cloudId?.toString()
    }

    /**
     * 尝试获取已存在的目标格式
     * 如果文档已有目标格式的文件（Word/Excel/PDF），直接返回URL，避免调用云端API
     *
     * @param cloudId 文档云端ID
     * @param format 目标格式 (word/excel/pdf)
     * @return 格式文件URL，如果不存在或未就绪返回null
     */
    private suspend fun tryGetExistingFormat(
        cloudId: String,
        format: String,
        forceRefresh: Boolean = false
    ): String? {
        return try {
            val formatsData = documentFormatsRepository
                .getDocumentFormats(cloudId, forceRefresh = forceRefresh)
                .getOrNull() ?: return null

            val formatInfo = when (format) {
                "word" -> formatsData.wordFormat
                "excel" -> formatsData.excelFormat
                "pdf" -> formatsData.pdfFormat
                else -> null
            }

            if (formatInfo?.isReady() == true) {
                android.util.Log.d("DocumentConvert", "找到已有格式: $format, status=${formatInfo.status}")
                formatInfo.url
            } else {
                android.util.Log.d("DocumentConvert", "未找到已有格式: $format, formatInfo=$formatInfo")
                null
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "获取已有格式失败", e)
            null
        }
    }

    /**
     * 下载并分享已存在的格式文件
     *
     * @param url 格式文件URL
     * @param format 格式类型 (word/excel/pdf)
     * @return 是否成功（false表示需要降级到云端转换）
     */
    private suspend fun downloadAndShareExistingFormat(
        url: String,
        format: String,
        sourceDocument: Document? = null
    ): Boolean {
        return try {
            // 对URL进行签名（如果需要）
            val signedUrl = signUrlIfNeeded(url)

            // 确定文件扩展名
            val extension = when (format) {
                "word" -> "docx"
                "excel" -> "xlsx"
                "pdf" -> "pdf"
                else -> "tmp"
            }

            // 下载文件
            val file = downloadFileToCache(signedUrl, extension)

            if (file == null || !file.exists() || file.length() == 0L) {
                android.util.Log.w("DocumentConvert", "已有格式文件下载失败或为空")
                return false
            }

            val mimeType = when (format) {
                "word" -> WORD_MIME
                "excel" -> EXCEL_MIME
                "pdf" -> PDF_MIME
                else -> "*/*"
            }
            val label = when (format) {
                "word" -> "Word"
                "excel" -> "Excel"
                "pdf" -> "PDF"
                else -> "文件"
            }

            handleSuccessfulConversionResult(
                sourceDocument = sourceDocument,
                outputFiles = listOf(file),
                mimeType = mimeType,
                successMessage = "$label 已就绪"
            )

        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "下载已有格式失败: ${e.message}", e)
            false
        }
    }

    private fun handleSuccessfulConversionResult(
        sourceDocument: Document?,
        outputFiles: List<File>,
        mimeType: String,
        successMessage: String
    ): Boolean {
        hideLoading()
        Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show()
        if (sourceDocument != null) {
            openExportPageForDocument(sourceDocument)
        } else {
            shareFiles(outputFiles, mimeType)
        }
        return true
    }

    /**
     * 列表文档转换完成后统一进入导出分享页，避免直接弹系统分享面板。
     */
    private fun openExportPageForDocument(document: Document) {
        val previewImages = document.pages
            .sortedBy { it.order }
            .map { it.imagePath }
            .filter { it.isNotBlank() }

        val exportIntent = DocumentExportActivity.createIntent(
            context = this,
            id = document.id,
            title = document.title,
            docType = document.docType,
            pageCount = previewImages.size.coerceAtLeast(1),
            previewImages = previewImages
        )
        if (!isFinishing && !isDestroyed) {
            startActivity(exportIntent)
        }
    }

    /**
     * 尝试使用服务端接口进行格式转换
     * 支持: Word→Excel, Word→PDF, PDF→Word, PDF→Excel
     *
     * @param cloudId 文档云端ID
     * @param targetFormat 目标格式 (word/excel/pdf)
     * @return 是否成功（false表示不支持该转换或转换失败）
     */
    private sealed class ServerConvertResult {
        data class Ready(val url: String) : ServerConvertResult()
        data class Queued(val taskId: String) : ServerConvertResult()
        object Failed : ServerConvertResult()
    }

    private suspend fun tryServerConversion(
        cloudId: String,
        targetFormat: String,
        document: Document?
    ): Boolean {
        return try {
            val formatsData = documentFormatsRepository
                .getDocumentFormats(cloudId, forceRefresh = targetFormat == "excel")
                .getOrNull() ?: return false

            val token = SessionManager.token(this) ?: return false
            val authorization = "Bearer $token"

            val docType = formatsData.docType
            val originalFileUrl = formatsData.originalFileUrl

            // 检查源格式和可用的转换路径
            // 优先级: 1. 已转换的格式文件 2. 原始上传文件（根据docType判断）
            val wordUrl = if (targetFormat == "excel") {
                resolveWordSourceUrl(cloudId, formatsData, document)
            } else {
                formatsData.wordFormat?.takeIf { it.isReady() }?.url
                    ?: if (docType == "word" && !originalFileUrl.isNullOrBlank()) originalFileUrl else null
            }
            val pdfUrl = formatsData.pdfFormat?.takeIf { it.isReady() }?.url
                ?: if (docType == "pdf" && !originalFileUrl.isNullOrBlank()) originalFileUrl else null

            android.util.Log.d("DocumentConvert", "服务端转换检查: targetFormat=$targetFormat, docType=$docType, hasWord=${wordUrl != null}, hasPdf=${pdfUrl != null}")
            android.util.Log.d("DocumentConvert", "服务端转换URL详情: originalFileUrl=$originalFileUrl")
            android.util.Log.d("DocumentConvert", "服务端转换URL详情: wordFormat.url=${formatsData.wordFormat?.url}, wordFormat.status=${formatsData.wordFormat?.status}")
            android.util.Log.d("DocumentConvert", "服务端转换URL详情: pdfFormat.url=${formatsData.pdfFormat?.url}, pdfFormat.status=${formatsData.pdfFormat?.status}")
            android.util.Log.d("DocumentConvert", "服务端转换URL详情: wordUrl=$wordUrl, pdfUrl=$pdfUrl")

            // 根据源格式和目标格式选择转换方式
            var convertResult: ServerConvertResult = ServerConvertResult.Failed

            when (targetFormat) {
                "excel" -> {
                    // 优先尝试 Word →Excel
                    if (wordUrl != null) {
                        android.util.Log.d("DocumentConvert", "调用服务端 Word→Excel 转换")
                        convertResult = convertWordToExcelViaServer(authorization, wordUrl, cloudId.toLongOrNull())
                    }
                    if (convertResult is ServerConvertResult.Failed && document?.docType == "word") {
                        val localWordUrl = uploadLocalWordForConversion(document, wordUrl)
                        if (!localWordUrl.isNullOrBlank() && localWordUrl != wordUrl) {
                            android.util.Log.d("DocumentConvert", "Retry Word→Excel with local upload")
                            convertResult = convertWordToExcelViaServer(authorization, localWordUrl, cloudId.toLongOrNull())
                        }
                    }
                    // 如果 Word 转换失败或不可用，尝试 PDF →Excel
                    if (convertResult is ServerConvertResult.Failed && pdfUrl != null) {
                        android.util.Log.d("DocumentConvert", "Word→Excel失败或不可用，尝试 PDF→Excel 转换")
                        convertResult = convertPdfToExcelViaServer(cloudId.toLongOrNull())
                    }
                }
                "pdf" -> {
                    // Word → PDF
                    if (wordUrl != null) {
                        android.util.Log.d("DocumentConvert", "调用服务端 Word→PDF 转换")
                        convertResult = convertWordToPdfViaServer(authorization, wordUrl, cloudId.toLongOrNull())
                    }
                }
                "word" -> {
                    // PDF → Word
                    if (pdfUrl != null) {
                        android.util.Log.d("DocumentConvert", "调用服务端 PDF→Word 转换")
                        convertResult = convertPdfToWordViaServer(authorization, pdfUrl, cloudId.toLongOrNull())
                    }
                }
                else -> {
                    android.util.Log.d("DocumentConvert", "不支持的服务端转换: targetFormat=$targetFormat")
                }
            }

            when (convertResult) {
                is ServerConvertResult.Ready -> {
                    // 下载并分享转换结果
                    val success = downloadAndShareExistingFormat(
                        url = convertResult.url,
                        format = targetFormat,
                        sourceDocument = document
                    )
                    if (success) {
                        return true
                    }
                }
                is ServerConvertResult.Queued -> return true
                ServerConvertResult.Failed -> Unit
            }

            false
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "服务端转换失败: ${e.message}", e)
            false
        }
    }

    /**
     * 调用服务端 Word→Excel 转换
     * 注意：服务端有自己的OSS访问权限，不需要签名URL
     */
    private suspend fun convertWordToExcelViaServer(
        authorization: String,
        wordUrl: String,
        documentId: Long?
    ): ServerConvertResult {
        return try {
            val requestUrl = signUrlIfNeeded(wordUrl)
            // 服务端有自己的OSS访问权限，直接使用原始URL
            val request = ConvertDto.WordToExcelRequest(
                fileUrl = requestUrl,
                documentId = documentId
            )
            val response = convertApi.convertWordToExcel(authorization, request)
            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                handleServerTaskResult(
                    sourceTag = com.example.lumiscan.data.local.database.entity.ConvertTaskEntity.SOURCE_WORD_TO_EXCEL,
                    targetFormat = "excel",
                    authorization = authorization,
                    taskId = data?.taskId,
                    downloadUrl = data?.downloadUrl,
                    sourceDocumentId = documentId?.toString(),
                    sourceUrl = requestUrl
                )
            } else {
                android.util.Log.w("DocumentConvert", "Word→Excel 转换请求失败: ${response.body()?.message}")
                ServerConvertResult.Failed
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "Word→Excel 转换异常: ${e.message}", e)
            ServerConvertResult.Failed
        }
    }

    /**
     * 调用服务端 Word→PDF 转换
     * 注意：服务端有自己的OSS访问权限，不需要签名URL
     */
    private suspend fun convertWordToPdfViaServer(
        authorization: String,
        wordUrl: String,
        documentId: Long?
    ): ServerConvertResult {
        return try {
            val requestUrl = signUrlIfNeeded(wordUrl)
            // 服务端有自己的OSS访问权限，直接使用原始URL
            val request = ConvertDto.WordToPdfRequest(
                fileUrl = requestUrl,
                documentId = documentId
            )
            val response = convertApi.convertWordToPdf(authorization, request)
            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                handleServerTaskResult(
                    sourceTag = com.example.lumiscan.data.local.database.entity.ConvertTaskEntity.SOURCE_WORD_TO_PDF,
                    targetFormat = "pdf",
                    authorization = authorization,
                    taskId = data?.taskId,
                    downloadUrl = data?.downloadUrl,
                    sourceDocumentId = documentId?.toString(),
                    sourceUrl = requestUrl
                )
            } else {
                android.util.Log.w("DocumentConvert", "Word→PDF 转换请求失败: ${response.body()?.message}")
                ServerConvertResult.Failed
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "Word→PDF 转换异常: ${e.message}", e)
            ServerConvertResult.Failed
        }
    }

    /**
     * 调用服务端 PDF→Word 转换
     * 注意：服务端有自己的OSS访问权限，不需要签名URL
     */
    private suspend fun convertPdfToWordViaServer(
        authorization: String,
        pdfUrl: String,
        documentId: Long?
    ): ServerConvertResult {
        return try {
            val requestUrl = signUrlIfNeeded(pdfUrl)
            // 服务端有自己的OSS访问权限，直接使用原始URL
            val request = ConvertDto.PdfToWordRequest(
                fileUrl = requestUrl,
                documentId = documentId,
                mode = "auto"
            )
            val response = convertApi.convertPdfToWordV2(authorization, request)
            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                handleServerTaskResult(
                    sourceTag = com.example.lumiscan.data.local.database.entity.ConvertTaskEntity.SOURCE_PDF_TO_WORD,
                    targetFormat = "word",
                    authorization = authorization,
                    taskId = data?.taskId,
                    downloadUrl = data?.downloadUrl,
                    sourceDocumentId = documentId?.toString(),
                    sourceUrl = requestUrl
                )
            } else {
                android.util.Log.w("DocumentConvert", "PDF→Word 转换请求失败: ${response.body()?.message}")
                ServerConvertResult.Failed
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "PDF→Word 转换异常: ${e.message}", e)
            ServerConvertResult.Failed
        }
    }

    /**
     * 调用服务端 PDF→Excel 转换
     */
    private suspend fun convertPdfToExcelViaServer(documentId: Long?): ServerConvertResult {
        return try {
            if (documentId == null) return ServerConvertResult.Failed
            val request = ConvertDto.ConvertRequest(documentId = documentId)
            val response = convertApi.convertPdfToExcel(request)
            if (response.isSuccessful && response.body()?.code == 0) {
                val token = SessionManager.token(this) ?: return ServerConvertResult.Failed
                val data = response.body()?.data
                handleServerTaskResult(
                    sourceTag = com.example.lumiscan.data.local.database.entity.ConvertTaskEntity.SOURCE_PDF_TO_EXCEL,
                    targetFormat = "excel",
                    authorization = "Bearer $token",
                    taskId = data?.taskId,
                    downloadUrl = data?.downloadUrl,
                    sourceDocumentId = documentId.toString(),
                    sourceUrl = null
                )
            } else {
                android.util.Log.w("DocumentConvert", "PDF→Excel 转换请求失败: ${response.body()?.message}")
                ServerConvertResult.Failed
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "PDF→Excel 转换异常: ${e.message}", e)
            ServerConvertResult.Failed
        }
    }

    /**
     * 统一处理 taskId / downloadUrl 结果
     */
    private suspend fun handleServerTaskResult(
        sourceTag: String,
        targetFormat: String,
        authorization: String,
        taskId: String?,
        downloadUrl: String?,
        sourceDocumentId: String?,
        sourceUrl: String?
    ): ServerConvertResult {
        return when (val result = convertTaskManager.submitOrObserveTask(
            sourceTag = sourceTag,
            targetFormat = targetFormat,
            taskId = taskId,
            downloadUrl = downloadUrl,
            sourceDocumentId = sourceDocumentId,
            sourceUrl = sourceUrl,
            authorization = authorization
        )) {
            is ConvertTaskManager.SubmitResult.Completed -> ServerConvertResult.Ready(result.resultUrl)
            is ConvertTaskManager.SubmitResult.Queued -> {
                hideLoading()
                Toast.makeText(this, "转换已转入后台处理，完成后会通知你", Toast.LENGTH_SHORT).show()
                ServerConvertResult.Queued(result.taskId)
            }
            is ConvertTaskManager.SubmitResult.Failed -> {
                android.util.Log.w("DocumentConvert", "服务端转换失败: ${result.message}")
                ServerConvertResult.Failed
            }
        }
    }

    private suspend fun tryConvertTxtDocument(document: Document, targetFormat: String): Boolean {
        val txtFile = resolveTxtSourceFile(document)
        if (txtFile == null) {
            hideLoading()
            Toast.makeText(this, getString(R.string.convert_txt_source_not_found), Toast.LENGTH_SHORT).show()
            return false
        }

        val outputBaseName = document.title.substringBeforeLast(".")
            .ifBlank { txtFile.nameWithoutExtension }

        return convertTxtFileAndShare(
            txtFile = txtFile,
            targetFormat = targetFormat,
            outputBaseName = outputBaseName,
            sourceDocument = document
        )
    }

    private suspend fun convertTxtFileAndShare(
        txtFile: File,
        targetFormat: String,
        outputBaseName: String,
        sourceDocument: Document? = null
    ): Boolean {
        if (targetFormat == "excel") {
            hideLoading()
            Toast.makeText(this, getString(R.string.convert_txt_not_support_excel), Toast.LENGTH_SHORT).show()
            return false
        }

        val safeOutputName = outputBaseName.ifBlank { txtFile.nameWithoutExtension }
        return when (targetFormat) {
            "word" -> txtConversionService.convertToWord(txtFile, safeOutputName).fold(
                onSuccess = { file ->
                    handleSuccessfulConversionResult(
                        sourceDocument = sourceDocument,
                        outputFiles = listOf(file),
                        mimeType = WORD_MIME,
                        successMessage = "Word 转换完成"
                    )
                },
                onFailure = { error ->
                    handleTxtConversionError(error)
                    false
                }
            )
            "pdf" -> txtConversionService.convertToPdf(txtFile, safeOutputName).fold(
                onSuccess = { file ->
                    handleSuccessfulConversionResult(
                        sourceDocument = sourceDocument,
                        outputFiles = listOf(file),
                        mimeType = PDF_MIME,
                        successMessage = "PDF 转换完成"
                    )
                },
                onFailure = { error ->
                    handleTxtConversionError(error)
                    false
                }
            )
            "picture" -> txtConversionService.convertToImages(txtFile, safeOutputName).fold(
                onSuccess = { imagePaths ->
                    val imageFiles = imagePaths
                        .map(::File)
                        .filter { it.exists() && it.length() > 0 }
                    hideLoading()
                    if (imageFiles.isEmpty()) {
                        Toast.makeText(this, "图片转换失败", Toast.LENGTH_SHORT).show()
                        return@fold false
                    }
                    handleSuccessfulConversionResult(
                        sourceDocument = sourceDocument,
                        outputFiles = imageFiles,
                        mimeType = IMAGE_MIME,
                        successMessage = "图片转换完成"
                    )
                },
                onFailure = { error ->
                    handleTxtConversionError(error)
                    false
                }
            )
            else -> txtConversionService.convertToWord(txtFile, safeOutputName).fold(
                onSuccess = { file ->
                    handleSuccessfulConversionResult(
                        sourceDocument = sourceDocument,
                        outputFiles = listOf(file),
                        mimeType = WORD_MIME,
                        successMessage = "Word 转换完成"
                    )
                },
                onFailure = { error ->
                    handleTxtConversionError(error)
                    false
                }
            )
        }
    }

    private fun handleTxtConversionError(error: Throwable) {
        hideLoading()
        val isEncodingError = error is TxtEncodingNotSupportedException ||
            error.cause is TxtEncodingNotSupportedException
        val message = if (isEncodingError) {
            getString(R.string.convert_txt_encoding_not_supported)
        } else {
            "TXT 转换失败: ${error.message ?: getString(R.string.network_error)}"
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private suspend fun resolveTxtSourceFile(document: Document): File? {
        val localCandidates = mutableListOf<String>()
        val remoteCandidates = linkedSetOf<String>()

        fun addLocalCandidate(path: String?) {
            val value = path?.trim().orEmpty()
            if (value.isBlank()) return
            if (!value.startsWith("http", ignoreCase = true)) {
                localCandidates.add(value)
            }
        }

        fun addRemoteCandidate(path: String?) {
            val value = path?.trim().orEmpty()
            if (value.isBlank()) return
            if (value.startsWith("http", ignoreCase = true)) {
                remoteCandidates.add(value)
            }
        }

        addLocalCandidate(document.attachmentUrl)
        document.pages.forEach { page ->
            addLocalCandidate(page.imagePath)
            addLocalCandidate(page.thumbPath)
        }

        localCandidates.firstOrNull { path ->
            isTxtFile(path) && File(path).exists() && File(path).length() > 0
        }?.let { return File(it) }

        // 第二优先级：附件URL
        addRemoteCandidate(document.attachmentUrl)

        // 第三优先级：formats.originalFileUrl
        val cloudId = getCloudId(document)
        if (cloudId != null) {
            val formatsData = documentFormatsRepository
                .getDocumentFormats(cloudId, forceRefresh = true)
                .getOrNull()
            addRemoteCandidate(formatsData?.originalFileUrl)
        }

        for (url in remoteCandidates) {
            val signedUrl = signUrlIfNeeded(url)
            val downloaded = downloadFileToCache(signedUrl, "txt")
            if (downloaded != null &&
                downloaded.exists() &&
                downloaded.length() > 0 &&
                isTxtFile(downloaded.name)
            ) {
                return downloaded
            }
        }

        return null
    }

    private fun isTxtDocument(document: Document): Boolean {
        if (document.docType != "file_other") return false
        if (isTxtFile(document.title)) return true
        if (isTxtFile(document.attachmentUrl)) return true
        return document.pages.any { page ->
            isTxtFile(page.imagePath) || isTxtFile(page.thumbPath)
        }
    }

    /**
     * 使用云端Typeset进行Word/Excel转换
     */
    private suspend fun convertWithCloud(
        imagePaths: List<String>,
        format: String,
        sourceDocument: Document? = null
    ) {
        val result = if (format == "excel") {
            cloudScanService.convertToExcel(imagePaths)
        } else {
            cloudScanService.convertToWord(imagePaths)
        }

        result.onSuccess { file ->
            val mimeType = if (format == "excel") EXCEL_MIME else WORD_MIME
            val label = if (format == "excel") "Excel" else "Word"
            handleSuccessfulConversionResult(
                sourceDocument = sourceDocument,
                outputFiles = listOf(file),
                mimeType = mimeType,
                successMessage = "$label 转换完成"
            )
        }.onFailure { error ->
            hideLoading()
            val errorMsg = getNetworkErrorMessage(error)
            Toast.makeText(this, errorMsg, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 导出为PDF（使用 OpenPDF 生成带可编辑文本层的 PDF）
     */
    private suspend fun exportToPdf(
        imagePaths: List<String>,
        documentTitle: String,
        sourceDocument: Document? = null
    ) {
        val pdfResult = pdfService.generatePdfWithEditableOcr(
            imagePaths,
            documentTitle.ifBlank { "document" }
        )

        pdfResult.onSuccess { pdfFile ->
            handleSuccessfulConversionResult(
                sourceDocument = sourceDocument,
                outputFiles = listOf(pdfFile),
                mimeType = PDF_MIME,
                successMessage = "PDF 转换完成"
            )
        }.onFailure { error ->
            hideLoading()
            val errorMsg = getNetworkErrorMessage(error, "PDF 转换失败")
            Toast.makeText(this, errorMsg, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 导出为图片
     * - 图片文件：经过云端扫描增强后分享
     * - 其他文件（PDF/Word/Excel等）：直接准备文件分享
     */
    private suspend fun exportToPicture(
        imagePaths: List<String>,
        skipEnhanceForImageSource: Boolean = false,
        importFileType: String? = null
    ) {
        // 判断是否为图片文件（只要有一个是图片就走增强流程）
        val isImageSource = when (importFileType) {
            "image" -> true
            "pdf", "word", "excel", "txt" -> false
            else -> imagePaths.any { path -> isImageFile(path) }
        }

        if (isImageSource && !skipEnhanceForImageSource) {
            // 图片 → 图片：走云端扫描增强
            exportToPictureWithEnhance(imagePaths)
        } else {
            // 其他文件 → 图片：直接准备分享
            exportToPictureDirectly(imagePaths, importFileType)
        }
    }

    /**
     * 判断是否为图片文件
     */
    private fun isImageFile(path: String): Boolean {
        val lowerPath = path.lowercase()
        val imageExtensions = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".heic", ".heif")
        return imageExtensions.any { ext ->
            lowerPath.endsWith(ext) || lowerPath.contains("$ext?")
        }
    }

    private fun isImageDocType(docType: String?): Boolean {
        return docType.isNullOrBlank() || docType == "image"
    }

    private fun isIdPhotoDocument(document: Document): Boolean {
        return document.docType == "id_photo" || document.idPhotoId != null
    }

    /**
     * 判断是否跳过增强处理
     * 以下情况跳过增强：
     * - 图片类型文档（docType 为空或 "image"）
     * - 证件类型文档（已经经过增强处理）
     */
    private fun shouldSkipEnhance(document: Document): Boolean {
        return isImageDocType(document.docType) ||
            document.documentType == DocumentType.ID_CARD
    }

    /**
     * 图片导出（经过云端扫描增强）
     */
    private suspend fun exportToPictureWithEnhance(imagePaths: List<String>) {
        val enhancedImages = mutableListOf<File>()

        try {
            for ((index, path) in imagePaths.withIndex()) {
                // 加载原始图片
                val bitmap = loadBitmapFromPath(path)
                if (bitmap == null) {
                    Toast.makeText(
                        this@PdfSignActivity,
                        "无法加载第${index + 1}张图片",
                        Toast.LENGTH_SHORT
                    ).show()
                    continue
                }

                // 调用云端扫描增强
                val result = cloudScanService.scanImageWithRetry(bitmap)

                result.onSuccess { enhancedBitmap ->
                    // 保存增强后的图片
                    val outputFile = File(
                        cacheDir,
                        "enhanced_${System.currentTimeMillis()}_$index.jpg"
                    )
                    FileOutputStream(outputFile).use { fos ->
                        enhancedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                    }
                    enhancedImages.add(outputFile)

                    // 回收bitmap
                    if (!enhancedBitmap.isRecycled && enhancedBitmap != bitmap) {
                        enhancedBitmap.recycle()
                    }
                }.onFailure { error ->
                    Toast.makeText(
                        this@PdfSignActivity,
                        "图片增强失败: ${error.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }

                // 回收原始bitmap
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }

            hideLoading()

            if (enhancedImages.isEmpty()) {
                Toast.makeText(this, "没有可分享的图片", Toast.LENGTH_SHORT).show()
                return
            }

            Toast.makeText(this, "图片增强完成", Toast.LENGTH_SHORT).show()
            shareFiles(enhancedImages, IMAGE_MIME)

        } catch (e: Exception) {
            hideLoading()
            Toast.makeText(this, "图片处理失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 其他文件导出为图片
     * - PDF文件：本地使用 PdfRenderer 转换
     * - Word/Excel文件：使用云端接口转换
     */
    private suspend fun exportToPictureDirectly(
        imagePaths: List<String>,
        sourceFileType: String? = null
    ) {
        if (imagePaths.isEmpty()) {
            hideLoading()
            Toast.makeText(this, "没有可转换的文件", Toast.LENGTH_SHORT).show()
            return
        }

        val firstPath = imagePaths.first()
        val isPdfSource = sourceFileType == "pdf" || isPdfFile(firstPath)
        val isWordSource = sourceFileType == "word" || isWordFile(firstPath)
        val isExcelSource = sourceFileType == "excel" || isExcelFile(firstPath)

        when {
            isPdfSource -> {
                // PDF → 图片：本地转换
                convertPdfToImages(firstPath)
            }
            isWordSource || isExcelSource -> {
                // Word/Excel → 图片：使用本地Office渲染
                convertOfficeToImages(imagePaths, sourceFileType)
            }
            else -> {
                // 其他文件：尝试直接准备
                val localImages = prepareLocalImageFiles(imagePaths)
                hideLoading()

                if (localImages.isEmpty()) {
                    Toast.makeText(this, "没有可分享的图片文件", Toast.LENGTH_SHORT).show()
                    return
                }

                Toast.makeText(this, "图片准备完成", Toast.LENGTH_SHORT).show()
                shareFiles(localImages, IMAGE_MIME)
            }
        }
    }

    /**
     * 判断是否为PDF文件
     */
    private fun isPdfFile(path: String): Boolean {
        val lowerPath = path.lowercase()
        return lowerPath.endsWith(".pdf") || lowerPath.contains(".pdf?")
    }

    /**
     * 判断是否为Word文件
     */
    private fun isWordFile(path: String): Boolean {
        val lowerPath = path.lowercase()
        return lowerPath.endsWith(".doc") || lowerPath.endsWith(".docx") ||
                lowerPath.contains(".doc?") || lowerPath.contains(".docx?")
    }

    /**
     * 判断是否为Excel文件
     */
    private fun isExcelFile(path: String): Boolean {
        val lowerPath = path.lowercase()
        return lowerPath.endsWith(".xls") || lowerPath.endsWith(".xlsx") ||
                lowerPath.contains(".xls?") || lowerPath.contains(".xlsx?")
    }

    /**
     * 判断是否为TXT文件
     */
    private fun isTxtFile(path: String?): Boolean {
        val lowerPath = path?.lowercase() ?: return false
        return lowerPath.endsWith(".txt") || lowerPath.contains(".txt?")
    }

    private fun isTxtImportSource(uri: Uri, fileName: String): Boolean {
        val mimeType = contentResolver.getType(uri)?.lowercase()
        return mimeType == "text/plain" || isTxtFile(fileName) || isTxtFile(uri.toString())
    }

    /**
     * PDF文件转图片（本地转换）
     */
    private suspend fun convertPdfToImages(pdfPath: String) {
        try {
            // 如果是远程URL，先下载到本地
            val localPdfFile = if (pdfPath.startsWith("http", ignoreCase = true)) {
                withContext(Dispatchers.IO) {
                    downloadFileToCache(pdfPath, "pdf")
                }
            } else {
                File(pdfPath)
            }

            if (localPdfFile == null || !localPdfFile.exists()) {
                hideLoading()
                Toast.makeText(this, "无法读取PDF文件", Toast.LENGTH_SHORT).show()
                return
            }
            android.util.Log.d(
                "PdfSignActivity",
                "yyy pdfToImages/start path=${localPdfFile.absolutePath} size=${localPdfFile.length()}"
            )

            // 使用 PdfRenderer 将 PDF 转换为图片
            val pdfUri = Uri.fromFile(localPdfFile)
            val imagePaths = withContext(Dispatchers.IO) {
                convertPdfPagesToImages(pdfUri)
            }

            hideLoading()

            if (imagePaths.isEmpty()) {
                Toast.makeText(this, "PDF转换失败", Toast.LENGTH_SHORT).show()
                return
            }

            Toast.makeText(this, "PDF转图片完成，共${imagePaths.size}页", Toast.LENGTH_SHORT).show()
            openPdfImagesPreview(
                imagePaths = imagePaths,
                title = localPdfFile.nameWithoutExtension.ifBlank { "PDF逐页图片" }
            )

        } catch (e: Exception) {
            hideLoading()
            android.util.Log.w("PdfSignActivity", "yyy pdfToImages/fail ${e.message}", e)
            Toast.makeText(this, "PDF转换失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun convertPdfToLongImage(pdfPath: String) {
        try {
            val localPdfFile = if (pdfPath.startsWith("http", ignoreCase = true)) {
                withContext(Dispatchers.IO) {
                    downloadFileToCache(pdfPath, "pdf")
                }
            } else {
                File(pdfPath)
            }

            if (localPdfFile == null || !localPdfFile.exists()) {
                hideLoading()
                Toast.makeText(this, "无法读取PDF文件", Toast.LENGTH_SHORT).show()
                return
            }
            android.util.Log.d(
                "PdfSignActivity",
                "yyy pdfToLongImage/start path=${localPdfFile.absolutePath} size=${localPdfFile.length()}"
            )

            val longImageResult = withContext(Dispatchers.IO) {
                val pageImages = convertPdfPagesToImages(Uri.fromFile(localPdfFile))
                if (pageImages.isEmpty()) return@withContext null
                val longImagePath = createLongImageFromPages(pageImages, localPdfFile.nameWithoutExtension)
                    ?: return@withContext null
                longImagePath to pageImages
            }

            hideLoading()

            if (longImageResult == null) {
                Toast.makeText(this, "PDF转长图失败", Toast.LENGTH_SHORT).show()
                return
            }
            val (longImagePath, pageImages) = longImageResult

            Toast.makeText(this, "PDF转长图完成", Toast.LENGTH_SHORT).show()
            openPdfImagesPreview(
                imagePaths = listOf(longImagePath),
                title = localPdfFile.nameWithoutExtension.ifBlank { "PDF长图" },
                isLongImage = true,
                previewImages = pageImages
            )
        } catch (e: Exception) {
            hideLoading()
            android.util.Log.w("PdfSignActivity", "yyy pdfToLongImage/fail ${e.message}", e)
            Toast.makeText(this, "PDF转长图失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun createLongImageFromPages(pageImagePaths: List<String>, title: String): String? {
        if (pageImagePaths.isEmpty()) return null

        val pageSizes = pageImagePaths.mapNotNull { path ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            if (options.outWidth > 0 && options.outHeight > 0) {
                Triple(path, options.outWidth, options.outHeight)
            } else {
                null
            }
        }
        if (pageSizes.isEmpty()) return null

        val maxSourceWidth = pageSizes.maxOf { it.second }
        val baseTargetWidth = minOf(maxSourceWidth, 1440)
        val estimatedHeight = pageSizes.sumOf { (_, width, height) ->
            (height * (baseTargetWidth.toFloat() / width)).toInt().coerceAtLeast(1)
        }
        val maxLongImageHeight = 32000
        val fitScale = if (estimatedHeight > maxLongImageHeight) {
            maxLongImageHeight.toFloat() / estimatedHeight
        } else {
            1f
        }
        val targetWidth = (baseTargetWidth * fitScale).toInt().coerceAtLeast(1)
        val targetHeights = pageSizes.map { (_, width, height) ->
            (height * (targetWidth.toFloat() / width)).toInt().coerceAtLeast(1)
        }
        val targetHeight = targetHeights.sum().coerceAtMost(maxLongImageHeight)
        if (targetHeight <= 0) return null
        android.util.Log.d(
            "PdfSignActivity",
            "yyy pdfLongImage/create pages=${pageSizes.size} sourceMaxWidth=$maxSourceWidth target=${targetWidth}x$targetHeight estimatedHeight=$estimatedHeight"
        )

        val outputBitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565)
        val canvas = Canvas(outputBitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        var top = 0
        pageSizes.forEachIndexed { index, (path, _, _) ->
            val targetPageHeight = targetHeights[index]
            if (top >= targetHeight) return@forEachIndexed
            val pageBitmap = BitmapFactory.decodeFile(path) ?: return@forEachIndexed
            try {
                val bottom = minOf(top + targetPageHeight, targetHeight)
                canvas.drawBitmap(
                    pageBitmap,
                    null,
                    Rect(0, top, targetWidth, bottom),
                    paint
                )
                top = bottom
            } finally {
                pageBitmap.recycle()
            }
        }

        val outputDir = File(cacheDir, "pdf_long_image").apply {
            if (!exists()) mkdirs()
        }
        val safeTitle = title.ifBlank { "PDF长图" }
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .take(48)
        val outputFile = File(outputDir, "${safeTitle}_${System.currentTimeMillis()}.jpg")
        return try {
            FileOutputStream(outputFile).use { output ->
                outputBitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)
            }
            android.util.Log.d(
                "PdfSignActivity",
                "yyy pdfLongImage/saved path=${outputFile.absolutePath} size=${outputFile.length()} nonWhiteRatio=${calculateNonWhiteRatio(outputBitmap)}"
            )
            outputFile.absolutePath
        } finally {
            outputBitmap.recycle()
        }
    }

    private fun openPdfImagesPreview(
        imagePaths: List<String>,
        title: String,
        isLongImage: Boolean = false,
        previewImages: List<String> = emptyList()
    ) {
        PdfImagesPreviewActivity.start(
            this,
            imagePaths,
            title.ifBlank { "PDF逐页图片" },
            isLongImage,
            previewImages
        )
    }

    /**
     * 将PDF页面转换为图片
     */
    private suspend fun convertPdfPagesToImages(pdfUri: Uri): List<String> {
        return withContext(Dispatchers.IO) {
            val imagePaths = mutableListOf<String>()
            var pdfRenderer: android.graphics.pdf.PdfRenderer? = null
            var fileDescriptor: android.os.ParcelFileDescriptor? = null

            try {
                android.util.Log.d("PdfSignActivity", "yyy pdfRender/open uri=$pdfUri")
                fileDescriptor = contentResolver.openFileDescriptor(pdfUri, "r")
                    ?: return@withContext emptyList()

                pdfRenderer = android.graphics.pdf.PdfRenderer(fileDescriptor)
                val pageCount = pdfRenderer.pageCount
                android.util.Log.d("PdfSignActivity", "yyy pdfRender/pageCount=$pageCount")

                if (pageCount == 0) {
                    return@withContext emptyList()
                }

                // 创建临时目录
                val tempDir = File(cacheDir, "pdf_to_image_${System.currentTimeMillis()}")
                if (!tempDir.exists()) {
                    tempDir.mkdirs()
                }

                // 逐页转换
                for (pageIndex in 0 until pageCount) {
                    val page = pdfRenderer.openPage(pageIndex)
                    try {
                        // 预览导出只需要可见效果，限制尺寸避免超大页面渲染成空白或 OOM。
                        val maxRenderSide = 2400f
                        val scale = minOf(
                            maxRenderSide / page.width.coerceAtLeast(1),
                            maxRenderSide / page.height.coerceAtLeast(1),
                            300f / 72f
                        ).coerceAtLeast(1f)
                        val width = (page.width * scale).toInt()
                        val height = (page.height * scale).toInt()
                        android.util.Log.d(
                            "PdfSignActivity",
                            "yyy pdfRender/page start index=$pageIndex page=${page.width}x${page.height} bitmap=${width}x$height scale=$scale"
                        )

                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)

                        page.render(
                            bitmap,
                            null,
                            null,
                            android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_PRINT
                        )
                        val nonWhiteRatio = calculateNonWhiteRatio(bitmap)

                        // 保存为JPEG
                        val imageFile = File(tempDir, "page_${pageIndex + 1}.jpg")
                        FileOutputStream(imageFile).use { fos ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                        }
                        android.util.Log.d(
                            "PdfSignActivity",
                            "yyy pdfRender/page saved index=$pageIndex path=${imageFile.absolutePath} size=${imageFile.length()} nonWhiteRatio=$nonWhiteRatio"
                        )

                        imagePaths.add(imageFile.absolutePath)
                        bitmap.recycle()
                    } finally {
                        page.close()
                    }
                }

                imagePaths
            } catch (e: Exception) {
                android.util.Log.w("PdfSignActivity", "yyy pdfRender/fail ${e.message}", e)
                // 清理已生成的文件
                imagePaths.forEach { path ->
                    try { File(path).delete() } catch (ignored: Exception) {}
                }
                emptyList()
            } finally {
                try {
                    pdfRenderer?.close()
                    fileDescriptor?.close()
                } catch (ignored: Exception) {}
            }
        }
    }

    private fun calculateNonWhiteRatio(bitmap: Bitmap): Float {
        val stepX = (bitmap.width / 24).coerceAtLeast(1)
        val stepY = (bitmap.height / 24).coerceAtLeast(1)
        var total = 0
        var nonWhite = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val color = bitmap.getPixel(x, y)
                val alpha = Color.alpha(color)
                val red = Color.red(color)
                val green = Color.green(color)
                val blue = Color.blue(color)
                if (alpha > 8 && (red < 245 || green < 245 || blue < 245)) {
                    nonWhite++
                }
                total++
                x += stepX
            }
            y += stepY
        }
        return if (total == 0) 0f else nonWhite.toFloat() / total
    }

    /**
     * Word/Excel文件转图片（使用 OfficeToImageService，效果与文档详情页一致）
     */
    private suspend fun convertOfficeToImages(
        filePaths: List<String>,
        sourceFileType: String? = null
    ) {
        try {
            val officeToImageService = OfficeToImageService.getInstance(this)
            val resultImages = mutableListOf<File>()

            for ((index, path) in filePaths.withIndex()) {
                val isWordSource = sourceFileType == "word" || (sourceFileType == null && isWordFile(path))
                val isExcelSource = sourceFileType == "excel" || (sourceFileType == null && isExcelFile(path))

                // 如果是远程URL，先下载
                val localFile = if (path.startsWith("http", ignoreCase = true)) {
                    withContext(Dispatchers.IO) {
                        val ext = when {
                            isWordSource -> "docx"
                            isExcelSource -> "xlsx"
                            else -> "tmp"
                        }
                        downloadFileToCache(path, ext)
                    }
                } else {
                    File(path)
                }

                if (localFile == null || !localFile.exists()) {
                    continue
                }

                // 使用 OfficeToImageService 转换（与文档详情页相同的方法）
                val result = when {
                    isWordSource -> officeToImageService.convertWordToImages(
                        localFile,
                        "word_${System.currentTimeMillis()}_$index"
                    )
                    isExcelSource -> officeToImageService.convertExcelToImages(
                        localFile,
                        "excel_${System.currentTimeMillis()}_$index"
                    )
                    else -> null
                }

                if (result == null || result.isFailure) {
                    Toast.makeText(
                        this,
                        "第${index + 1}个文件转换失败",
                        Toast.LENGTH_SHORT
                    ).show()
                    continue
                }

                // 获取所有生成的图片文件
                val imagePaths = result.getOrNull() ?: continue
                imagePaths.forEach { imagePath ->
                    val imageFile = File(imagePath)
                    if (imageFile.exists()) {
                        resultImages.add(imageFile)
                    }
                }
            }

            hideLoading()

            if (resultImages.isEmpty()) {
                Toast.makeText(this, "文件转换失败", Toast.LENGTH_SHORT).show()
                return
            }

            Toast.makeText(this, "转换完成，共${resultImages.size}张图片", Toast.LENGTH_SHORT).show()
            shareFiles(resultImages, IMAGE_MIME)

        } catch (e: Exception) {
            hideLoading()
            Toast.makeText(this, "转换失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 下载远程文件到本地缓存
     */
    private suspend fun downloadFileToCache(url: String, extension: String): File? {
        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(fixRemoteUrl(url))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null

                    val cacheFile = File(cacheDir, "download_${System.currentTimeMillis()}.$extension")
                    response.body?.byteStream()?.use { input ->
                        FileOutputStream(cacheFile).use { output ->
                            input.copyTo(output)
                        }
                    }

                    if (cacheFile.exists() && cacheFile.length() > 0) cacheFile else null
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    /**
     * 从路径加载Bitmap（支持本地文件和远程URL）
     */
    private suspend fun resolveWordSourceUrl(
        cloudId: String,
        formatsData: DocumentFormatsRepository.DocumentFormatsData,
        document: Document?
    ): String? {
        val formatUrl = formatsData.wordFormat?.url ?: formatsData.originalFileUrl
        if (!formatUrl.isNullOrBlank() && !isImageUrl(formatUrl)) {
            return formatUrl
        }

        val attachmentUrl = document?.attachmentUrl
        if (!attachmentUrl.isNullOrBlank() && !isImageUrl(attachmentUrl)) {
            return attachmentUrl
        }

        val remoteDoc = documentRepository.getDocument(cloudId, forceRefresh = true)
        val remoteAttachment = remoteDoc?.attachmentUrl
        if (!remoteAttachment.isNullOrBlank() && !isImageUrl(remoteAttachment)) {
            return remoteAttachment
        }

        return null
    }

    private suspend fun resolvePdfSourceFile(document: Document): File? {
        val editedCacheFile = launchCoordinator.editedPdfCacheFileForDocument(document.id)
            .takeIf { it.exists() && it.length() > 0L }
        val localPdfUrl = runCatching {
            documentDao.getDocumentById(document.id)?.pdfUrl
                ?: getCloudId(document)?.toLongOrNull()?.let { cloudId ->
                    documentDao.getDocumentByCloudId(cloudId)?.pdfUrl
                }
        }.getOrNull()
        android.util.Log.d(
            "PdfSignActivity",
            "yyy resolveSource/start docId=${document.id} title=${document.title} localPdfUrl=$localPdfUrl " +
                "editedCache=${editedCacheFile?.absolutePath} attachment=${document.attachmentUrl} pages=${document.pages.size}"
        )

        if (editedCacheFile != null && isPdfFile(editedCacheFile.name)) {
            android.util.Log.d(
                "PdfSignActivity",
                "yyy resolveSource/cacheHit path=${editedCacheFile.absolutePath} size=${editedCacheFile.length()}"
            )
            return editedCacheFile
        }

        val localCandidates = mutableListOf<String>()
        val remoteCandidates = linkedSetOf<String>()

        fun addLocalCandidate(path: String?) {
            val value = path?.trim().orEmpty()
            if (value.isBlank()) return
            if (!value.startsWith("http", ignoreCase = true)) {
                localCandidates.add(value)
            }
        }

        fun addRemoteCandidate(path: String?) {
            val value = path?.trim().orEmpty()
            if (value.isBlank()) return
            if (value.startsWith("http", ignoreCase = true)) {
                remoteCandidates.add(value)
            }
        }

        addLocalCandidate(localPdfUrl)
        addLocalCandidate(document.attachmentUrl)
        document.pages.forEach { page ->
            addLocalCandidate(page.imagePath)
            addLocalCandidate(page.thumbPath)
        }

        android.util.Log.d("PdfSignActivity", "yyy resolveSource/localCandidates=$localCandidates")
        localCandidates.firstOrNull { path ->
            isPdfFile(path) && File(path).exists() && File(path).length() > 0
        }?.let {
            android.util.Log.d("PdfSignActivity", "yyy resolveSource/localHit path=$it size=${File(it).length()}")
            return File(it)
        }

        addRemoteCandidate(document.attachmentUrl)

        val cloudId = getCloudId(document)
        if (cloudId != null) {
            val formatsData = documentFormatsRepository
                .getDocumentFormats(cloudId, forceRefresh = true)
                .getOrNull()
            addRemoteCandidate(formatsData?.originalFileUrl)
            addRemoteCandidate(formatsData?.pdfFormat?.url)
        }

        for (url in remoteCandidates) {
            android.util.Log.d("PdfSignActivity", "yyy resolveSource/remoteTry url=$url")
            val signedUrl = signUrlIfNeeded(url)
            val downloaded = downloadFileToCache(signedUrl, "pdf")
            if (downloaded != null &&
                downloaded.exists() &&
                downloaded.length() > 0 &&
                isPdfFile(downloaded.name)
            ) {
                android.util.Log.d(
                    "PdfSignActivity",
                    "yyy resolveSource/remoteHit path=${downloaded.absolutePath} size=${downloaded.length()}"
                )
                return downloaded
            }
        }

        android.util.Log.w("PdfSignActivity", "yyy resolveSource/null docId=${document.id}")
        return null
    }


    private fun findLocalWordFile(document: Document): File? {
        val candidates = buildList {
            document.attachmentUrl?.let { add(it) }
            document.pages.forEach { page ->
                if (page.imagePath.isNotBlank()) {
                    add(page.imagePath)
                }
            }
        }

        return candidates.firstNotNullOfOrNull { path ->
            if (path.startsWith("http", ignoreCase = true)) return@firstNotNullOfOrNull null
            if (!isWordFile(path)) return@firstNotNullOfOrNull null
            val file = File(path)
            file.takeIf { it.exists() && it.length() > 0 }
        }
    }

    private suspend fun uploadLocalWordForConversion(document: Document, wordUrl: String?): String? {
        val localFile = findLocalWordFile(document)
            ?: wordUrl?.let { downloadWordFileForConversion(it) }
            ?: return null

        val uploadResult = ossManager.uploadFile(localFile.absolutePath, "document")
        return uploadResult.getOrNull()
    }

    private suspend fun downloadWordFileForConversion(wordUrl: String): File? {
        val signedUrl = signUrlIfNeeded(wordUrl)
        val downloaded = downloadFileToCache(signedUrl, "docx") ?: return null
        return if (isValidOfficeZip(downloaded)) downloaded else null
    }

    private fun isValidOfficeZip(file: File): Boolean {
        return try {
            file.inputStream().use { input ->
                val header = ByteArray(4)
                val bytesRead = input.read(header)
                bytesRead >= 4 &&
                    header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() &&
                    header[3] == 0x04.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun loadBitmapFromPath(path: String): Bitmap? {
        return withContext(Dispatchers.IO) {
            try {
                if (path.startsWith("http", ignoreCase = true)) {
                    // 远程URL
                    val request = Request.Builder()
                        .url(fixRemoteUrl(path))
                        .build()
                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@withContext null
                        response.body?.byteStream()?.use { input ->
                            BitmapFactory.decodeStream(input)
                        }
                    }
                } else {
                    // 本地文件
                    val file = File(path)
                    if (file.exists()) {
                        BitmapFactory.decodeFile(path)
                    } else {
                        null
                    }
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    private fun shareFiles(files: List<File>, mimeType: String) {
        if (files.isEmpty()) return

        val uris = files.map {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", it)
        }

        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = ClipData.newUri(contentResolver, "shared_file", uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mimeType
                putParcelableArrayListExtra(
                    Intent.EXTRA_STREAM,
                    ArrayList<Uri>().apply { addAll(uris) }
                )
                val clipData = ClipData.newUri(contentResolver, "shared_files", uris.first())
                uris.drop(1).forEach { clipData.addItem(ClipData.Item(it)) }
                this.clipData = clipData
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        startActivity(Intent.createChooser(shareIntent, "分享文件"))
    }

    private suspend fun prepareLocalImageFiles(imagePaths: List<String>): List<File> {
        return withContext(Dispatchers.IO) {
            imagePaths.mapNotNull { path -> ensureLocalImageFile(path) }
        }
    }

    private fun ensureLocalImageFile(path: String): File? {
        if (!path.startsWith("http", ignoreCase = true)) {
            val localFile = File(path)
            return if (localFile.exists() && localFile.length() > 0) localFile else null
        }

        return runCatching {
            val request = Request.Builder()
                .url(fixRemoteUrl(path))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val cleanPath = path.substringBefore("?")
                val suffix = cleanPath.substringAfterLast('.', "jpg")
                val target = File(cacheDir, "share_img_${System.currentTimeMillis()}_${path.hashCode()}.$suffix")
                response.body?.byteStream()?.use { input ->
                    target.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                target.takeIf { it.exists() && it.length() > 0 }
            }
        }.getOrNull()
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

    private fun fixRemoteUrl(url: String): String {
        return when {
            url.startsWith("https:/") && !url.startsWith("https://") -> url.replaceFirst("https:/", "https://")
            url.startsWith("http:/") && !url.startsWith("http://") -> url.replaceFirst("http:/", "http://")
            else -> url
        }
    }

    private fun updateStartButtonState(selected: Document?) {
        val enabled = selected != null && !isConverting
        startButton?.isEnabled = enabled
        startButton?.alpha = if (enabled) 1f else 0.6f
    }

    private fun showEmptyState(show: Boolean) {
        emptyView.visibility = if (show) View.VISIBLE else View.GONE
        recyclerView.visibility = if (show) View.GONE else View.VISIBLE
    }

    /**
     * 显示加载动画
     */
    private fun showLoading() {
        loadingContainer?.visibility = View.VISIBLE
    }

    /**
     * 隐藏加载动画
     */
    private fun hideLoading() {
        loadingContainer?.visibility = View.GONE
    }

    private data class ConvertUiConfig(
        @StringRes val titleRes: Int,
        @StringRes val subtitle1Res: Int,
        @StringRes val subtitle2Res: Int,
        @DrawableRes val iconRes: Int,
        @DrawableRes val backgroundRes: Int
    )

    private fun getNetworkErrorMessage(error: Throwable, defaultPrefix: String = "转换失败"): String {
        return when {
            error is UnknownHostException || error.cause is UnknownHostException ->
                getString(R.string.network_unavailable)
            error is SocketTimeoutException || error.cause is SocketTimeoutException ->
                getString(R.string.network_timeout)
            error.message?.contains("Unable to resolve host", ignoreCase = true) == true ->
                getString(R.string.network_unavailable)
            else -> "$defaultPrefix: ${error.message ?: getString(R.string.network_error)}"
        }
    }

    private fun getUiConfig(format: String): ConvertUiConfig {
        return when (format) {
            "pdf" -> ConvertUiConfig(
                titleRes = when {
                    isPdfToImagesEntryMode() -> R.string.convert_title_picture
                    isPdfToLongImageEntryMode() -> R.string.tool_pdf_to_long_image
                    isPdfToExcelEntryMode() -> R.string.convert_title_excel
                    isPdfToWordEntryMode() -> R.string.convert_title_word
                    isPdfHandwritingRemoveEntryMode() -> R.string.pdf_handwriting_remove_import_title
                    isPdfWatermarkRemoveEntryMode() -> R.string.pdf_watermark_remove_import_title
                    isPdfTextExtractEntryMode() -> R.string.pdf_edit_import_title
                    isPdfContentEditEntryMode() -> R.string.tool_pdf_content_edit
                    isPdfEditEntryMode() -> R.string.pdf_edit_import_title
                    else -> R.string.pdf_sign_title
                },
                subtitle1Res = when {
                    isPdfToImagesEntryMode() -> R.string.convert_subtitle_picture_1
                    isPdfToLongImageEntryMode() -> R.string.convert_subtitle_picture_1
                    isPdfToExcelEntryMode() -> R.string.convert_subtitle_excel_1
                    isPdfToWordEntryMode() -> R.string.convert_subtitle_word_1
                    isPdfHandwritingRemoveEntryMode() -> R.string.pdf_handwriting_remove_import_subtitle_1
                    isPdfWatermarkRemoveEntryMode() -> R.string.pdf_watermark_remove_import_subtitle_1
                    isPdfTextExtractEntryMode() -> R.string.pdf_edit_import_subtitle_1
                    isPdfContentEditEntryMode() -> R.string.pdf_edit_import_subtitle_1
                    isPdfEditEntryMode() -> R.string.pdf_edit_import_subtitle_1
                    else -> R.string.pdf_sign_subtitle_1
                },
                subtitle2Res = R.string.pdf_sign_subtitle_2,
                iconRes = when {
                    isPdfToImagesEntryMode() -> R.drawable.ic_picture_large
                    isPdfToLongImageEntryMode() -> R.drawable.ic_picture_large
                    isPdfToExcelEntryMode() -> R.drawable.ic_excel_large
                    isPdfToWordEntryMode() -> R.drawable.ic_word_large
                    else -> R.drawable.ic_pdf_large
                },
                backgroundRes = when {
                    isPdfToImagesEntryMode() -> R.mipmap.bg_topic
                    isPdfToLongImageEntryMode() -> R.mipmap.bg_topic
                    isPdfToExcelEntryMode() -> R.mipmap.bg_toexcel
                    isPdfToWordEntryMode() -> R.mipmap.bg_toword
                    isPdfHandwritingRemoveEntryMode() -> R.drawable.bg_pdf_handwriting_remove_entry
                    isPdfWatermarkRemoveEntryMode() -> R.drawable.bg_pdf_watermark_remove_entry
                    isPdfTextExtractEntryMode() -> R.drawable.bg_pdf_edit_entry
                    isPdfContentEditEntryMode() -> R.drawable.bg_pdf_content_edit_entry
                    isPdfEditEntryMode() -> R.drawable.bg_pdf_edit_entry
                    else -> R.mipmap.bg_pdfsign
                }
            )
            "excel" -> ConvertUiConfig(
                titleRes = R.string.convert_title_excel,
                subtitle1Res = R.string.convert_subtitle_excel_1,
                subtitle2Res = R.string.convert_subtitle_excel_2,
                iconRes = R.drawable.ic_excel_large,
                backgroundRes = R.mipmap.bg_toexcel
            )
            "picture" -> ConvertUiConfig(
                titleRes = R.string.convert_title_picture,
                subtitle1Res = R.string.convert_subtitle_picture_1,
                subtitle2Res = R.string.convert_subtitle_picture_2,
                iconRes = R.drawable.ic_picture_large,
                backgroundRes = R.mipmap.bg_topic
            )
            else -> ConvertUiConfig(
                titleRes = R.string.convert_title_word,
                subtitle1Res = R.string.convert_subtitle_word_1,
                subtitle2Res = R.string.convert_subtitle_word_2,
                iconRes = R.drawable.ic_word_large,
                backgroundRes = R.mipmap.bg_toword
            )
        }
    }
}
