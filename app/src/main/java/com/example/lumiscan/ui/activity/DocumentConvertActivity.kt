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
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.view.WindowInsetsController
import android.os.SystemClock
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.WechatImportState
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.data.service.PdfService
import com.example.lumiscan.data.service.PdfImportService
import com.example.lumiscan.data.service.WordImportService
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.data.repository.DocumentFormatsRepository
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.manager.ConvertTaskManager
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ConvertDto
import com.example.lumiscan.data.remote.dto.CreateFromFilesFile
import com.example.lumiscan.data.remote.dto.CreateFromFilesRequest
import com.example.lumiscan.data.service.LocalOfficePreviewService
import com.example.lumiscan.data.service.OfficeToImageService
import com.example.lumiscan.data.service.TxtEncodingNotSupportedException
import com.example.lumiscan.data.service.TxtConversionService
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
 * 文档转换Activity
 * 用于选择文档并进行格式转换（Word/PDF/Excel）
 */
class DocumentConvertActivity : AppCompatActivity() {

    companion object {
        private const val ACTIVITY_POPUP_CHECK_DELAY_MS = 1000L
        const val EXTRA_FORMAT = "extra_format"
        private const val WORD_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        private const val EXCEL_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        private const val PDF_MIME = "application/pdf"
        private const val IMAGE_MIME = "image/*"

        /**
         * 启动转换Activity
         */
        fun start(context: Context, format: String) {
            val intent = Intent(context, DocumentConvertActivity::class.java)
            intent.putExtra(EXTRA_FORMAT, format)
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
    private val documentApi by lazy { RetrofitClient.getInstance().documentApi }
    private val convertApi by lazy { RetrofitClient.getInstance().convertApi }
    private var activityPopupRepository: ActivityPopupRepository? = null
    private var hasCheckedActivityPopup = false

    // 相机拍照临时文件
    private var cameraPhotoUri: Uri? = null

    // 文件选择器
    private lateinit var filePickerLauncher: ActivityResultLauncher<Intent>
    // 相册选择器
    private lateinit var albumPickerLauncher: ActivityResultLauncher<Intent>
    // 相机拍照
    private lateinit var cameraLauncher: ActivityResultLauncher<Uri>
    // 相机权限请求
    private lateinit var cameraPermissionLauncher: ActivityResultLauncher<String>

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

        initResultLaunchers()
        initViews()
        setupImportButtons()
        setupViewControls()
        observeRecentDocuments()
        checkLoginStatus()
        checkActivityPopups()

        // 处理外部分享的文件（如从微信分享过来）
        handleIncomingShare(intent)
    }

    private fun checkActivityPopups() {
        if (hasCheckedActivityPopup) {
            android.util.Log.d("DocumentConvertActivity", "yyy ActivityPopup/check skipped: hasCheckedActivityPopup=true")
            return
        }
        if (SessionManager.isVip(this)) {
            android.util.Log.d("DocumentConvertActivity", "yyy ActivityPopup/check skipped: isVip=true")
            return
        }
        hasCheckedActivityPopup = true
        android.util.Log.d(
            "DocumentConvertActivity",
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
            android.util.Log.d("DocumentConvertActivity", "yyy ActivityPopup/load fetched: count=${popups.size}, ids=${popups.joinToString { it.id.toString() }}")
            val popupToShow = ShareActivityPopupHelper.findEligiblePopup(popups)
            android.util.Log.d("DocumentConvertActivity", "yyy ActivityPopup/load selected: popupId=${popupToShow?.id}")
            if (popupToShow != null && !isFinishing && !isDestroyed) {
                ShareActivityPopupHelper.awaitEarliestShowTime(earliestShowTime)
                ShareActivityPopupHelper.showSharePopup(this, popupToShow, repo)
            } else {
                android.util.Log.d(
                    "DocumentConvertActivity",
                    "yyy ActivityPopup/load not shown: popupId=${popupToShow?.id}, isFinishing=$isFinishing, isDestroyed=$isDestroyed"
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvertActivity", "加载格式转换页活动弹窗失败", e)
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let { handleIncomingShare(it) }
    }

    /**
     * 处理外部分享的文件
     * 检查是否有待导入的文件夹，如果有则导入到文件夹，否则走正常转换流程
     */
    private fun handleIncomingShare(intent: Intent) {
        // 检查是否有待导入的文件夹（从 FolderDetailActivity 发起的微信导入）
        val hasPendingFolder = WechatImportState.hasPendingFolder()
        val pendingFolderId = WechatImportState.getPendingFolderId()
        val pendingFolderName = WechatImportState.getPendingFolderName()

        if (hasPendingFolder && pendingFolderId != null) {
            android.util.Log.d("DocumentConvert", "检测到待导入的文件夹: $pendingFolderName ($pendingFolderId)")
            // 走文件夹导入流程
            when (intent.action) {
                Intent.ACTION_SEND -> {
                    handleSingleShareToFolder(intent, pendingFolderId, pendingFolderName)
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    handleMultipleShareToFolder(intent, pendingFolderId, pendingFolderName)
                }
                Intent.ACTION_VIEW -> {
                    handleViewToFolder(intent, pendingFolderId, pendingFolderName)
                }
            }
        } else {
            // 正常的转换流程
            when (intent.action) {
                Intent.ACTION_SEND -> {
                    handleSingleShare(intent)
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    handleMultipleShare(intent)
                }
                Intent.ACTION_VIEW -> {
                    handleView(intent)
                }
            }
        }
    }

    /**
     * 处理 ACTION_VIEW 打开文件（如微信"用其他应用打开"）
     * 默认导入到文档列表
     */
    private fun handleView(intent: Intent) {
        val uri = intent.data
        uri?.let { fileUri ->
            android.util.Log.d("DocumentConvert", "ACTION_VIEW 接收文件，导入到文档列表: $fileUri")
            importFileToDocumentList(fileUri)
        }
    }

    /**
     * 处理 ACTION_VIEW 打开文件到文件夹
     */
    private fun handleViewToFolder(intent: Intent, folderId: String, folderName: String?) {
        val uri = intent.data
        uri?.let { fileUri ->
            android.util.Log.d("DocumentConvert", "ACTION_VIEW 导入到文件夹: $fileUri -> $folderName")
            importFileToFolder(fileUri, folderId, folderName)
        }
    }

    /**
     * 处理单个文件分享
     * 默认导入到文档列表
     */
    private fun handleSingleShare(intent: Intent) {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

        uri?.let { fileUri ->
            android.util.Log.d("DocumentConvert", "ACTION_SEND 接收文件，导入到文档列表: $fileUri")
            importFileToDocumentList(fileUri)
        }
    }

    /**
     * 处理多个文件分享
     * 默认导入到文档列表
     */
    private fun handleMultipleShare(intent: Intent) {
        val uriList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        }

        // 目前只处理第一个文件，后续可扩展为批量处理
        uriList?.firstOrNull()?.let { fileUri ->
            android.util.Log.d("DocumentConvert", "ACTION_SEND_MULTIPLE 接收文件，导入到文档列表: $fileUri")
            importFileToDocumentList(fileUri)
        }
    }

    // ==================== 文件夹导入相关方法 ====================

    /**
     * 导入文件到文档列表（不指定文件夹）
     * 作为外部分享的默认处理方式
     */
    private fun importFileToDocumentList(uri: Uri) {
        val fileName = getFileName(uri) ?: "未知文件"
        val mimeType = contentResolver.getType(uri)
        val fileExt = fileName.substringAfterLast('.', "").lowercase()

        android.util.Log.d("DocumentConvert", "导入文件到文档列表: fileName=$fileName, mimeType=$mimeType")

        // 判断文件类型
        val isPdf = mimeType == "application/pdf" || fileExt == "pdf"
        val isWord = mimeType in listOf(
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ) || fileExt in listOf("doc", "docx")
        val isExcel = mimeType in listOf(
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        ) || fileExt in listOf("xls", "xlsx")
        val isImage = mimeType?.startsWith("image/") == true ||
            fileExt in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")

        showLoading()

        when {
            isPdf -> importPdfToDocumentList(uri, fileName)
            isWord -> importWordToDocumentList(uri, fileName)
            isImage -> importImageToDocumentList(uri, fileName)
            else -> importOtherFileToDocumentList(uri, fileName)
        }
    }

    /**
     * 导入PDF到文档列表
     */
    private fun importPdfToDocumentList(uri: Uri, fileName: String) {
        val importTitle = generateImportTitle("PDF")

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    pdfImportService.importPdfAndCreateDocument(
                        pdfUri = uri,
                        customTitle = importTitle,
                        folderId = null, // 不指定文件夹，导入到文档列表
                        progressCallback = { progressMessage ->
                            android.util.Log.d("DocumentConvert", "PDF导入进度: $progressMessage")
                        }
                    )
                }

                hideLoading()

                result.onSuccess { document ->
                    Toast.makeText(this@DocumentConvertActivity, "PDF已导入到文档列表", Toast.LENGTH_SHORT).show()
                    navigateToDocumentList()
                }.onFailure { error ->
                    Toast.makeText(this@DocumentConvertActivity, "PDF导入失败: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                android.util.Log.e("DocumentConvert", "PDF import to document list failed", e)
                Toast.makeText(this@DocumentConvertActivity, "PDF导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 导入Word到文档列表
     */
    private fun importWordToDocumentList(uri: Uri, fileName: String) {
        val fileExt = fileName.substringAfterLast('.', "").uppercase().ifEmpty { "DOCX" }
        val importTitle = generateImportTitle(fileExt)

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    wordImportService.importWordAndCreateDocument(
                        wordUri = uri,
                        customTitle = importTitle,
                        folderId = null, // 不指定文件夹，导入到文档列表
                        progressCallback = { progressMessage ->
                            android.util.Log.d("DocumentConvert", "Word导入进度: $progressMessage")
                        }
                    )
                }

                hideLoading()

                result.onSuccess { document ->
                    Toast.makeText(this@DocumentConvertActivity, "Word已导入到文档列表", Toast.LENGTH_SHORT).show()
                    navigateToDocumentList()
                }.onFailure { error ->
                    Toast.makeText(this@DocumentConvertActivity, "Word导入失败: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                android.util.Log.e("DocumentConvert", "Word import to document list failed", e)
                Toast.makeText(this@DocumentConvertActivity, "Word导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 导入图片到文档列表
     * 跳转到 ScanEditorActivity 进行AI增强处理
     */
    private fun importImageToDocumentList(uri: Uri, fileName: String) {
        lifecycleScope.launch {
            try {
                hideLoading()

                // 保存到本地临时文件
                val localFile = withContext(Dispatchers.IO) {
                    saveUriToLocalFile(uri, fileName)
                }

                if (localFile == null) {
                    Toast.makeText(this@DocumentConvertActivity, "图片保存失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val importTitle = generateImportTitle("图片")

                // 跳转到 ScanEditorActivity 进行AI增强处理
                val intent = Intent(this@DocumentConvertActivity, ScanEditorActivity::class.java).apply {
                    putStringArrayListExtra(
                        ScanEditorActivity.EXTRA_IMAGE_PATHS,
                        arrayListOf(localFile.absolutePath)
                    )
                    // 不指定 folderId，导入到文档列表
                    putExtra(ScanEditorActivity.EXTRA_IMPORT_TITLE, importTitle)
                }
                startActivity(intent)
                finish()

            } catch (e: Exception) {
                hideLoading()
                android.util.Log.e("DocumentConvert", "Image import to document list failed", e)
                Toast.makeText(this@DocumentConvertActivity, "图片导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 导入其他类型文件到文档列表
     */
    private fun importOtherFileToDocumentList(uri: Uri, fileName: String) {
        lifecycleScope.launch {
            try {
                // 检查登录状态
                if (!SessionManager.isLoggedIn(this@DocumentConvertActivity)) {
                    hideLoading()
                    Toast.makeText(this@DocumentConvertActivity, "请先登录", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val token = SessionManager.token(this@DocumentConvertActivity)
                if (token.isNullOrEmpty()) {
                    hideLoading()
                    Toast.makeText(this@DocumentConvertActivity, "请先登录", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 保存到本地临时文件
                val localFile = withContext(Dispatchers.IO) {
                    saveUriToLocalFile(uri, fileName)
                }

                if (localFile == null) {
                    hideLoading()
                    Toast.makeText(this@DocumentConvertActivity, "文件保存失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 上传到OSS
                val uploadResult = withContext(Dispatchers.IO) {
                    uploadManager.uploadFile(
                        localFilePath = localFile.absolutePath,
                        fileType = LocalFileEntity.TYPE_DOCUMENT
                    )
                }

                val ossUrl = uploadResult.getOrNull()?.ossUrl
                if (ossUrl == null) {
                    hideLoading()
                    Toast.makeText(this@DocumentConvertActivity, "文件上传失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 创建云端文档
                val importTitle = generateImportTitle(fileName.substringAfterLast('.', "文件").uppercase())
                val authHeader = "Bearer $token"
                val request = CreateFromFilesRequest(
                    docName = importTitle,
                    docType = "file_other",
                    folderId = null, // 不指定文件夹，导入到文档列表
                    files = listOf(CreateFromFilesFile(
                        url = ossUrl,
                        processedUrl = ossUrl,
                        pageNumber = 1,
                        type = "attachment"
                    ))
                )

                val response = withContext(Dispatchers.IO) {
                    documentApi.createDocumentFromFiles(authHeader, request)
                }
                hideLoading()

                if (response.isSuccessful && response.body()?.code == 0) {
                    Toast.makeText(this@DocumentConvertActivity, "文件已导入到文档列表", Toast.LENGTH_SHORT).show()
                    navigateToDocumentList()
                } else {
                    val errorMsg = response.body()?.message ?: "未知错误"
                    Toast.makeText(this@DocumentConvertActivity, "文件导入失败: $errorMsg", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                android.util.Log.e("DocumentConvert", "Other file import to document list failed", e)
                Toast.makeText(this@DocumentConvertActivity, "文件导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 导航到文档列表
     */
    private fun navigateToDocumentList() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
        finish()
    }

    /**
     * 处理单个文件分享到文件夹
     */
    private fun handleSingleShareToFolder(intent: Intent, folderId: String, folderName: String?) {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

        uri?.let { fileUri ->
            importFileToFolder(fileUri, folderId, folderName)
        }
    }

    /**
     * 处理多个文件分享到文件夹
     */
    private fun handleMultipleShareToFolder(intent: Intent, folderId: String, folderName: String?) {
        val uriList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        }

        // 目前只处理第一个文件
        uriList?.firstOrNull()?.let { fileUri ->
            importFileToFolder(fileUri, folderId, folderName)
        }
    }

    /**
     * 导入文件到指定文件夹
     * @param uri 文件Uri
     * @param folderId 目标文件夹ID
     * @param folderName 目标文件夹名称（用于显示）
     */
    private fun importFileToFolder(uri: Uri, folderId: String, folderName: String?) {
        val fileName = getFileName(uri) ?: "未知文件"
        val mimeType = contentResolver.getType(uri)
        val fileExt = fileName.substringAfterLast('.', "").lowercase()

        android.util.Log.d("DocumentConvert", "导入文件到文件夹: fileName=$fileName, folderId=$folderId")

        // 判断文件类型
        val isPdf = mimeType == "application/pdf" || fileExt == "pdf"
        val isWord = mimeType in listOf(
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ) || fileExt in listOf("doc", "docx")
        val isExcel = mimeType in listOf(
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        ) || fileExt in listOf("xls", "xlsx")
        val isImage = mimeType?.startsWith("image/") == true ||
            fileExt in listOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")

        showLoading()

        when {
            isPdf -> importPdfToFolder(uri, fileName, folderId, folderName)
            isWord -> importWordToFolder(uri, fileName, folderId, folderName)
            isImage -> importImageToFolder(uri, fileName, folderId, folderName)
            else -> importOtherFileToFolder(uri, fileName, folderId, folderName)
        }
    }

    /**
     * 导入PDF到文件夹
     */
    private fun importPdfToFolder(uri: Uri, fileName: String, folderId: String, folderName: String?) {
        val importTitle = generateImportTitle("PDF")

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    pdfImportService.importPdfAndCreateDocument(
                        pdfUri = uri,
                        customTitle = importTitle,
                        folderId = folderId,
                        progressCallback = { progressMessage ->
                            android.util.Log.d("DocumentConvert", "PDF导入进度: $progressMessage")
                        }
                    )
                }

                hideLoading()
                WechatImportState.clearPendingFolder()

                result.onSuccess { document ->
                    Toast.makeText(this@DocumentConvertActivity, "PDF已导入到「${folderName ?: "文件夹"}」", Toast.LENGTH_SHORT).show()
                    navigateToFolderDetail(folderId, folderName)
                }.onFailure { error ->
                    Toast.makeText(this@DocumentConvertActivity, "PDF导入失败: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                WechatImportState.clearPendingFolder()
                android.util.Log.e("DocumentConvert", "PDF import to folder failed", e)
                Toast.makeText(this@DocumentConvertActivity, "PDF导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 导入Word到文件夹
     */
    private fun importWordToFolder(uri: Uri, fileName: String, folderId: String, folderName: String?) {
        val fileExt = fileName.substringAfterLast('.', "").uppercase().ifEmpty { "DOCX" }
        val importTitle = generateImportTitle(fileExt)

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    wordImportService.importWordAndCreateDocument(
                        wordUri = uri,
                        customTitle = importTitle,
                        folderId = folderId,
                        progressCallback = { progressMessage ->
                            android.util.Log.d("DocumentConvert", "Word导入进度: $progressMessage")
                        }
                    )
                }

                hideLoading()
                WechatImportState.clearPendingFolder()

                result.onSuccess { document ->
                    Toast.makeText(this@DocumentConvertActivity, "Word已导入到「${folderName ?: "文件夹"}」", Toast.LENGTH_SHORT).show()
                    navigateToFolderDetail(folderId, folderName)
                }.onFailure { error ->
                    Toast.makeText(this@DocumentConvertActivity, "Word导入失败: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                WechatImportState.clearPendingFolder()
                android.util.Log.e("DocumentConvert", "Word import to folder failed", e)
                Toast.makeText(this@DocumentConvertActivity, "Word导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 导入图片到文件夹
     * 跳转到 ScanEditorActivity 进行AI增强处理
     */
    private fun importImageToFolder(uri: Uri, fileName: String, folderId: String, folderName: String?) {
        lifecycleScope.launch {
            try {
                hideLoading()
                WechatImportState.clearPendingFolder()

                // 保存到本地临时文件
                val localFile = withContext(Dispatchers.IO) {
                    saveUriToLocalFile(uri, fileName)
                }

                if (localFile == null) {
                    Toast.makeText(this@DocumentConvertActivity, "图片保存失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val importTitle = generateImportTitle("图片")

                // 跳转到 ScanEditorActivity 进行AI增强处理
                val intent = Intent(this@DocumentConvertActivity, ScanEditorActivity::class.java).apply {
                    putStringArrayListExtra(
                        ScanEditorActivity.EXTRA_IMAGE_PATHS,
                        arrayListOf(localFile.absolutePath)
                    )
                    putExtra(ScanEditorActivity.EXTRA_FOLDER_ID, folderId)
                    putExtra(ScanEditorActivity.EXTRA_IMPORT_TITLE, importTitle)
                }
                startActivity(intent)
                finish() // 关闭当前页面

            } catch (e: Exception) {
                hideLoading()
                WechatImportState.clearPendingFolder()
                android.util.Log.e("DocumentConvert", "Image import to folder failed", e)
                Toast.makeText(this@DocumentConvertActivity, "图片导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 导入其他类型文件到文件夹
     */
    private fun importOtherFileToFolder(uri: Uri, fileName: String, folderId: String, folderName: String?) {
        lifecycleScope.launch {
            try {
                val localFile = withContext(Dispatchers.IO) {
                    saveUriToLocalFile(uri, fileName)
                }

                if (localFile == null) {
                    hideLoading()
                    WechatImportState.clearPendingFolder()
                    Toast.makeText(this@DocumentConvertActivity, "文件保存失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val fileExt = fileName.substringAfterLast('.', "").lowercase()
                val docType = getDocTypeFromExtension(fileExt)
                val mimeType = getMimeTypeFromExtension(fileExt)
                val importTitle = generateImportTitle(fileExt.uppercase().ifEmpty { "文档" })

                if (!SessionManager.isLoggedIn(this@DocumentConvertActivity)) {
                    hideLoading()
                    WechatImportState.clearPendingFolder()
                    Toast.makeText(this@DocumentConvertActivity, "请先登录以同步文档到云端", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val uploadResult = withContext(Dispatchers.IO) {
                    uploadManager.uploadFile(
                        localFilePath = localFile.absolutePath,
                        fileType = LocalFileEntity.TYPE_DOCUMENT
                    )
                }

                if (uploadResult.isSuccess) {
                    val result = uploadResult.getOrThrow()
                    createCloudDocumentInFolder(importTitle, listOf(result.ossUrl), folderId, docType, mimeType)
                    hideLoading()
                    WechatImportState.clearPendingFolder()
                    Toast.makeText(this@DocumentConvertActivity, "文档已导入到「${folderName ?: "文件夹"}」", Toast.LENGTH_SHORT).show()
                    navigateToFolderDetail(folderId, folderName)
                } else {
                    hideLoading()
                    WechatImportState.clearPendingFolder()
                    Toast.makeText(this@DocumentConvertActivity, OSSManager.getUserFriendlyError(uploadResult.exceptionOrNull()), Toast.LENGTH_SHORT).show()
                }

            } catch (e: Exception) {
                hideLoading()
                WechatImportState.clearPendingFolder()
                android.util.Log.e("DocumentConvert", "Other file import to folder failed", e)
                Toast.makeText(this@DocumentConvertActivity, OSSManager.getUserFriendlyError(e), Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 保存URI内容到本地文件
     */
    private fun saveUriToLocalFile(uri: Uri, fileName: String): File? {
        return try {
            val tempDir = File(FileUtil.getDocumentsDir(this), "temp")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }

            val timestamp = System.currentTimeMillis()
            val safeFileName = fileName.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
            val localFile = File(tempDir, "${timestamp}_$safeFileName")

            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(localFile).use { output ->
                    input.copyTo(output)
                }
            }

            localFile
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "Failed to save URI to local file", e)
            null
        }
    }

    /**
     * 生成导入文档标题
     */
    private fun generateImportTitle(fileType: String): String {
        val sdf = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault())
        val timestamp = sdf.format(java.util.Date())
        return "导入（$fileType）$timestamp"
    }

    /**
     * 根据文件扩展名获取文档类型
     */
    private fun getDocTypeFromExtension(ext: String): String {
        return when (ext) {
            "doc", "docx" -> "word"
            "xls", "xlsx" -> "excel"
            "pdf" -> "pdf"
            "txt" -> "file_other"
            else -> "file_other"
        }
    }

    /**
     * 根据文件扩展名获取MIME类型
     */
    private fun getMimeTypeFromExtension(ext: String): String {
        return when (ext) {
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    /**
     * 在指定文件夹中创建云端文档
     */
    private suspend fun createCloudDocumentInFolder(
        title: String,
        fileUrls: List<String>,
        folderId: String,
        docType: String = "file_other",
        mimeType: String? = null
    ) {
        try {
            val token = SessionManager.token(this)
            if (token.isNullOrEmpty()) {
                android.util.Log.e("DocumentConvert", "Cannot create cloud document: No auth token")
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@DocumentConvertActivity, "创建云端文档失败：未登录", Toast.LENGTH_SHORT).show()
                }
                return
            }

            val authHeader = "Bearer $token"
            val isAttachment = docType in listOf("word", "excel", "file_other")

            val files = fileUrls.mapIndexed { index, url ->
                CreateFromFilesFile(
                    url = url,
                    processedUrl = url,
                    pageNumber = index + 1,
                    type = if (isAttachment) "attachment" else "page",
                    mimeType = mimeType
                )
            }

            val request = CreateFromFilesRequest(
                docName = title,
                docType = docType,
                folderId = folderId.toLongOrNull(),
                files = files
            )

            android.util.Log.d("DocumentConvert", "创建云端文档到文件夹: title=$title, folderId=$folderId")

            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                android.util.Log.d("DocumentConvert", "云端文档创建成功")
            } else {
                val errorMsg = response.body()?.message ?: response.errorBody()?.string() ?: "未知错误"
                android.util.Log.e("DocumentConvert", "创建云端文档失败: $errorMsg")
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentConvert", "创建云端文档异常", e)
        }
    }

    /**
     * 跳转到文件夹详情页
     */
    private fun navigateToFolderDetail(folderId: String, folderName: String?) {
        val intent = Intent(this, FolderDetailActivity::class.java).apply {
            putExtra(FolderDetailActivity.EXTRA_FOLDER_ID, folderId)
            putExtra(FolderDetailActivity.EXTRA_FOLDER_NAME, folderName ?: "文件夹")
            // 清除任务栈，确保返回时不会回到当前页面
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
        finish()
    }

    // ==================== 原有方法 ====================

    /**
     * 初始化 ActivityResultLaunchers
     */
    private fun initResultLaunchers() {
        // 文件选择器结果处理
        filePickerLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) {
                result.data?.data?.let { uri ->
                    handleSelectedFile(uri, "document")
                }
            }
        }

        // 相册选择器结果处理
        albumPickerLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) {
                result.data?.data?.let { uri ->
                    handleSelectedFile(uri, "image")
                }
            }
        }

        // 相机拍照结果处理
        cameraLauncher = registerForActivityResult(
            ActivityResultContracts.TakePicture()
        ) { success ->
            if (success) {
                cameraPhotoUri?.let { uri ->
                    handleCameraPhoto(uri)
                }
            }
        }

        // 相机权限请求结果处理
        cameraPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                launchCamera()
            } else {
                Toast.makeText(this, "需要相机权限才能拍照", Toast.LENGTH_SHORT).show()
            }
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

        // 使用图片层承载页面背景，避免位图因 View background 被强制拉伸。
        findViewById<ImageView>(R.id.iv_page_background)?.setImageResource(config.backgroundRes)

        // 设置RecyclerView
        documentAdapter = DocumentSelectAdapter { selected ->
            updateStartButtonState(selected)
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = documentAdapter

        startButton = findViewById(R.id.btn_start_convert)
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
        // 本地文档导入
        findViewById<LinearLayout>(R.id.ll_local_files)?.setOnClickListener {
            openFilePicker()
        }

        // 拍照导入
        findViewById<LinearLayout>(R.id.ll_camera)?.setOnClickListener {
            checkCameraPermissionAndLaunch()
        }

        // 相册导入
        findViewById<LinearLayout>(R.id.ll_album)?.setOnClickListener {
            openAlbumPicker()
        }

        // 微信导入
        findViewById<LinearLayout>(R.id.ll_wechat)?.setOnClickListener {
            openWechatFilesPicker()
        }
    }

    /**
     * 打开文件选择器
     */
    private fun openFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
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
        filePickerLauncher.launch(intent)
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
        albumPickerLauncher.launch(chooserIntent)
    }

    /**
     * 显示微信导入引导弹窗
     * 引导用户从微信分享文件到本应用
     */
    private fun openWechatFilesPicker() {
        WechatImportGuideDialog.newInstance()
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
                launchCamera()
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
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
            .setOnCancelClickListener {
                // 用户取消，不做任何操作
            }
            .show(supportFragmentManager, CameraPermissionDialog.TAG)
    }

    /**
     * 启动相机拍照
     */
    private fun launchCamera() {
        val photoFile = File(cacheDir, "camera_import_${System.currentTimeMillis()}.jpg")
        cameraPhotoUri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            photoFile
        )
        cameraPhotoUri?.let { uri ->
            cameraLauncher.launch(uri)
        }
    }

    /**
     * 处理选择的文件
     */
    private fun handleSelectedFile(uri: Uri, sourceType: String) {
        val fileName = getFileName(uri) ?: "未知文件"
        val fileSize = getFileSize(uri)
        val fileType = getFileType(uri, fileName)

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
        val fileSize = getFileSize(uri)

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

        val resolvedSourceType = sourceFileType ?: getFileType(uri, fileName)
        val isTxtImport = resolvedSourceType == "txt" || isTxtImportSource(uri, fileName)
        if (isTxtImport && format == "excel") {
            Toast.makeText(this, getString(R.string.convert_txt_not_support_excel), Toast.LENGTH_SHORT).show()
            return
        }

        // 检查配额
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@DocumentConvertActivity,
                featureKey = FeatureKey.FORMAT_CONVERT,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    isConverting = true
                    showLoading()

                    try {
                        // 将Uri复制到本地缓存
                        val localFile = copyUriToCache(uri, fileName)
                        if (localFile == null) {
                            Toast.makeText(
                                this@DocumentConvertActivity,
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
                                    this@DocumentConvertActivity,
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
                        FeatureQuotaManager.consumeAsync(this@DocumentConvertActivity, FeatureKey.FORMAT_CONVERT)
                    } finally {
                        isConverting = false
                        updateStartButtonState(documentAdapter.getSelectedDocument())
                    }
                }
            )
        }
    }

    /**
     * 将Uri复制到本地缓存
     */
    private suspend fun copyUriToCache(uri: Uri, fileName: String): File? {
        return withContext(Dispatchers.IO) {
            try {
                val extension = fileName.substringAfterLast(".", "tmp")
                val cacheFile = File(cacheDir, "import_${System.currentTimeMillis()}.$extension")

                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(cacheFile).use { output ->
                        input.copyTo(output)
                    }
                }

                if (cacheFile.exists() && cacheFile.length() > 0) cacheFile else null
            } catch (e: Exception) {
                null
            }
        }
    }

    /**
     * 获取文件名
     */
    private fun getFileName(uri: Uri): String? {
        var name: String? = null
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && nameIndex >= 0) {
                name = cursor.getString(nameIndex)
            }
        }
        return name ?: uri.lastPathSegment
    }

    /**
     * 获取文件大小
     */
    private fun getFileSize(uri: Uri): Long {
        var size = 0L
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst() && sizeIndex >= 0) {
                size = cursor.getLong(sizeIndex)
            }
        }
        return size
    }

    /**
     * 获取文件类型
     */
    private fun getFileType(uri: Uri, fileName: String): String {
        val mimeType = contentResolver.getType(uri)
        return when {
            mimeType?.startsWith("image/") == true -> "image"
            mimeType == "application/pdf" -> "pdf"
            mimeType?.contains("word") == true -> "word"
            mimeType?.contains("excel") == true || mimeType?.contains("spreadsheet") == true -> "excel"
            mimeType == "text/plain" -> "txt"
            fileName.endsWith(".pdf", ignoreCase = true) -> "pdf"
            fileName.endsWith(".doc", ignoreCase = true) || fileName.endsWith(".docx", ignoreCase = true) -> "word"
            fileName.endsWith(".xls", ignoreCase = true) || fileName.endsWith(".xlsx", ignoreCase = true) -> "excel"
            fileName.endsWith(".txt", ignoreCase = true) -> "txt"
            fileName.endsWith(".jpg", ignoreCase = true) ||
            fileName.endsWith(".jpeg", ignoreCase = true) ||
            fileName.endsWith(".png", ignoreCase = true) ||
            fileName.endsWith(".webp", ignoreCase = true) -> "image"
            else -> "document"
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
                    currentVisibleDocuments = documents.filterNot { isIdPhotoDocument(it) }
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
                    this@DocumentConvertActivity,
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
            Toast.makeText(this, "请先选择需要转换的文档", Toast.LENGTH_SHORT).show()
            return
        }

        if (convertFormat == "excel" && isTxtDocument(selected)) {
            Toast.makeText(this, getString(R.string.convert_txt_not_support_excel), Toast.LENGTH_SHORT).show()
            return
        }

        // 检查配额
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@DocumentConvertActivity,
                featureKey = FeatureKey.FORMAT_CONVERT,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    performConversion(selected)
                }
            )
        }
    }

    /**
     * 执行转换（配额检查通过后调用）
     */
    private fun performConversion(selected: Document) {
        // 埋点：转换开始
        ConvertEvents.trackStart(this, "image", convertFormat)

        lifecycleScope.launch {
            isConverting = true
            updateStartButtonState(selected)
            showLoading()

            try {
                if (isTxtDocument(selected)) {
                    val txtSuccess = tryConvertTxtDocument(selected, convertFormat)
                    if (txtSuccess) {
                        FeatureQuotaManager.consumeAsync(this@DocumentConvertActivity, FeatureKey.FORMAT_CONVERT)
                    }
                    return@launch
                }

                // 先尝试获取已有的目标格式，避免不必要的云端API调用
                val cloudId = getCloudId(selected)
                if (cloudId != null && convertFormat != "picture") {
                    val existingFormatUrl = tryGetExistingFormat(cloudId, convertFormat)
                    if (existingFormatUrl != null) {
                        android.util.Log.d("DocumentConvert", "发现已有格式: $convertFormat, 直接下载")
                        val success = downloadAndShareExistingFormat(
                            url = existingFormatUrl,
                            format = convertFormat,
                            sourceDocument = selected
                        )
                        if (success) {
                            FeatureQuotaManager.consumeAsync(this@DocumentConvertActivity, FeatureKey.FORMAT_CONVERT)
                            return@launch
                        }
                        val refreshedFormatUrl = tryGetExistingFormat(
                            cloudId,
                            convertFormat,
                            forceRefresh = true
                        )
                        if (!refreshedFormatUrl.isNullOrBlank()) {
                            android.util.Log.d("DocumentConvert", "formats refresh retry: $convertFormat")
                            val refreshedSuccess = downloadAndShareExistingFormat(
                                url = refreshedFormatUrl,
                                format = convertFormat,
                                sourceDocument = selected
                            )
                            if (refreshedSuccess) {
                                FeatureQuotaManager.consumeAsync(this@DocumentConvertActivity, FeatureKey.FORMAT_CONVERT)
                                return@launch
                            }
                        }
                        // 下载失败，降级到云端转换
                        android.util.Log.w("DocumentConvert", "已有格式下载失败，降级到云端转换")
                    }

                    // 尝试服务端格式转换（Word→Excel, Word→PDF, PDF→Word, PDF→Excel）
                    val serverConvertSuccess = tryServerConversion(cloudId, convertFormat, selected)
                    if (serverConvertSuccess) {
                        FeatureQuotaManager.consumeAsync(this@DocumentConvertActivity, FeatureKey.FORMAT_CONVERT)
                        return@launch
                    }
                }

                if (convertFormat == "excel" && selected.docType == "word") {
                    hideLoading()
                    Toast.makeText(
                        this@DocumentConvertActivity,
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
                        this@DocumentConvertActivity,
                        "当前文档没有可转换的页面",
                        Toast.LENGTH_SHORT
                    ).show()
                    hideLoading()
                    return@launch
                }

                when (convertFormat) {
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
                FeatureQuotaManager.consumeAsync(this@DocumentConvertActivity, FeatureKey.FORMAT_CONVERT)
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
                        this@DocumentConvertActivity,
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
                        this@DocumentConvertActivity,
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
            val pdfImportService = PdfImportService.getInstance(this)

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

            val imageFiles = imagePaths.map { File(it) }
            Toast.makeText(this, "PDF转图片完成，共${imageFiles.size}页", Toast.LENGTH_SHORT).show()
            shareFiles(imageFiles, IMAGE_MIME)

        } catch (e: Exception) {
            hideLoading()
            Toast.makeText(this, "PDF转换失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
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
                fileDescriptor = contentResolver.openFileDescriptor(pdfUri, "r")
                    ?: return@withContext emptyList()

                pdfRenderer = android.graphics.pdf.PdfRenderer(fileDescriptor)
                val pageCount = pdfRenderer.pageCount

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
                        // 计算渲染尺寸（300 DPI）
                        val scale = 300f / 72f
                        val width = (page.width * scale).toInt()
                        val height = (page.height * scale).toInt()

                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)

                        page.render(
                            bitmap,
                            null,
                            null,
                            android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                        )

                        // 保存为JPEG
                        val imageFile = File(tempDir, "page_${pageIndex + 1}.jpg")
                        FileOutputStream(imageFile).use { fos ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                        }

                        imagePaths.add(imageFile.absolutePath)
                        bitmap.recycle()
                    } finally {
                        page.close()
                    }
                }

                imagePaths
            } catch (e: Exception) {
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
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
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
                titleRes = R.string.convert_title_pdf,
                subtitle1Res = R.string.convert_subtitle_pdf_1,
                subtitle2Res = R.string.convert_subtitle_pdf_2,
                iconRes = R.drawable.ic_pdf_large,
                backgroundRes = R.mipmap.bg_topdf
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
