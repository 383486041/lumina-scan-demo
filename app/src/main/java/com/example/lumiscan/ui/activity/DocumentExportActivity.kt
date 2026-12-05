package com.example.lumiscan.ui.activity

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.print.PrintHelper
import android.os.Build
import android.os.SystemClock
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsetsController
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.core.util.WeChatShareHelper
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.api.ConvertApi
import com.example.lumiscan.data.remote.api.ExportApi
import com.example.lumiscan.data.remote.dto.ConvertDto
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.data.remote.api.EnhancedShareRequest
import com.example.lumiscan.data.repository.ActivityPopupRepository
import com.example.lumiscan.data.repository.DocumentFormatsRepository
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.databinding.ActivityDocumentExportBinding
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.core.manager.ExportManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.ui.dialog.ShareActivityPopupHelper
import com.example.lumiscan.ui.dialog.VipUpgradeDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URL
import java.util.ArrayList
import kotlin.random.Random

/**
 * 文档导出分享页
 */
class DocumentExportActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDocumentExportBinding
    private lateinit var exportApi: ExportApi
    private lateinit var convertApi: ConvertApi
    private lateinit var cloudScanService: CloudScanService
    private lateinit var exportManager: ExportManager
    private lateinit var documentFormatsRepository: DocumentFormatsRepository
    private lateinit var documentRepository: DocumentRepository
    private var activityPopupRepository: ActivityPopupRepository? = null

    private var documentId: String = ""
    private var documentTitle: String = ""
    private var documentType: String? = null
    private var pageCount: Int = 1
    private var previewImages: List<String> = emptyList()
    private var isProcessing = false
    private var pendingPermissionAction: (() -> Unit)? = null
    private var shareUrl: String? = null
    private var shareThumbnailUrl: String? = null
    private var isPreparingShare = false
    private val prepareShareRetryCount = 3
    private val prepareShareRetryDelayMs = 1200L
    private var localDocumentId: String? = null
    private var isWaitingForCloudId = false
    private var hasCheckedActivityPopup = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.WHITE

        binding = ActivityDocumentExportBinding.inflate(layoutInflater)
        setContentView(binding.root)

        initLoading()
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

        exportApi = RetrofitClient.getInstance().exportApi
        convertApi = RetrofitClient.getInstance().convertApi
        cloudScanService = CloudScanService(this)
        exportManager = ExportManager.getInstance(this)
        documentFormatsRepository = DocumentFormatsRepository(this)
        documentRepository = DocumentRepository(this)
        activityPopupRepository = ActivityPopupRepository(this)

        bindDocumentInfo()
        setupListeners()
        checkActivityPopups()
        if (isCloudDocumentId(documentId)) {
            preparePublicShare()
        } else {
            Log.d(TAG, "preparePublicShare: local documentId, wait for cloudId")
        }
    }

    /**
     * 启动扫描相机
     */
    private fun startScanCamera() {
        UnifiedCameraActivity.start(this)
        finish()
    }

    /**
     * 返回主页
     */
    private fun goToMainPage() {
        val intent = Intent(this, MainActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
        finish()
    }

    private fun bindDocumentInfo() {
        documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
        documentTitle = intent.getStringExtra(EXTRA_DOCUMENT_TITLE)
            ?: getString(R.string.export_document_name_placeholder)
        documentType = intent.getStringExtra(EXTRA_DOC_TYPE)
        pageCount = intent.getIntExtra(EXTRA_PAGE_COUNT, 1).coerceAtLeast(1)
        previewImages = intent.getStringArrayListExtra(EXTRA_PREVIEW_IMAGES)
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        localDocumentId = if (isCloudDocumentId(documentId)) null else documentId
        Log.d(TAG, "bindDocumentInfo: documentId=$documentId, title=$documentTitle, docType=$documentType, pageCount=$pageCount, previewImages.size=${previewImages.size}")
        Log.d(TAG, "用户登录状态: isLoggedIn=${SessionManager.isLoggedIn(this)}")

        binding.tvDocumentName.text = documentTitle
        binding.tvPageCount.text = getString(R.string.export_page_count_format, previewImages.size.coerceAtLeast(pageCount))
        binding.tvPageTotal.text = getString(R.string.export_page_total_format, previewImages.size.coerceAtLeast(pageCount))
        loadPreviewImage(previewImages.firstOrNull())

        // 扫描类文档（PPT/白板/手写板）：仅保留保存图片和PDF导出
        if (documentType in listOf("scan_ppt", "scan_whiteboard", "scan_handwriting")) {
            binding.btnExportExcel.visibility = View.GONE
            binding.btnExportWord.visibility = View.GONE
            binding.btnExportTxt.visibility = View.GONE
        }
    }

    private fun setupListeners() = with(binding) {
        btnReturn.setOnClickListener { finish() }

        // 应用透明度+下沉点击效果
        btnWechatShare.addPressEffect()
        btnCopyLink.addPressEffect()
        btnPrint.addPressEffect()
        btnMoreShare.addPressEffect()

        btnWechatShare.setOnClickListener {
            checkExportQuotaAndExecute { handleWechatShare() }
        }
        btnCopyLink.setOnClickListener {
            checkExportQuotaAndExecute { handleCopyLink() }
        }
        btnPrint.setOnClickListener {
            checkExportQuotaAndExecute { handlePrint() }
        }
        btnMoreShare.setOnClickListener {
            checkExportQuotaAndExecute { handleMoreShare() }
        }

        btnSaveImage.setOnClickListener { handleSaveImageClick() }
        btnExportPdf.setOnClickListener { handleExportPdfClick() }
        btnExportExcel.setOnClickListener { handleExportExcel() }
        btnExportWord.setOnClickListener { handleExportWord() }
        btnExportTxt.setOnClickListener { handleExportTxt() }

        // 底部按钮
        btnScanAgain.setOnClickListener { startScanCamera() }
        btnGoHome.setOnClickListener { goToMainPage() }
    }

    private fun initLoading() {
        Glide.with(this)
            .load(R.drawable.loading)
            .into(binding.ivLoadingGif)
    }

    /**
     * 检查并展示导出页活动弹窗
     */
    private fun checkActivityPopups() {
        if (hasCheckedActivityPopup) {
            Log.d(TAG, "yyy ActivityPopup/check skipped: hasCheckedActivityPopup=true")
            return
        }
        hasCheckedActivityPopup = true
        Log.d(
            TAG,
            "yyy ActivityPopup/check start: isVip=${SessionManager.isVip(this)}, loggedIn=${SessionManager.isLoggedIn(this)}, docId=$documentId, docType=$documentType"
        )

        lifecycleScope.launch {
            val earliestShowTime = SystemClock.elapsedRealtime() + ACTIVITY_POPUP_CHECK_DELAY_MS
            loadActivityPopups(earliestShowTime)
        }
    }

    /**
     * 加载导出页活动弹窗并展示第一个符合条件的弹窗
     */
    private suspend fun loadActivityPopups(earliestShowTime: Long) {
        val repo = activityPopupRepository ?: return
        try {
            Log.d(
                "yyy",
                "yyy popup userState: " +
                    "loggedIn=${SessionManager.isLoggedIn(this)}, " +
                    "userId=${SessionManager.getUserId(this)}, " +
                    "nickname=${SessionManager.getUserNickname(this)}, " +
                    "vipLevel=${SessionManager.getUserVipLevel(this)}, " +
                    "vipExpire=${SessionManager.getUserVipExpire(this)}, " +
                    "isVip=${SessionManager.isVip(this)}, " +
                    "tokenPresent=${!SessionManager.token(this).isNullOrBlank()}"
            )
            val popups = repo.getPopupsToShow(ActivityPopupRepository.POSITION_SHARE)
            Log.d(TAG, "yyy ActivityPopup/load fetched: count=${popups.size}, ids=${popups.joinToString { it.id.toString() }}")
            val popupToShow = ShareActivityPopupHelper.findEligiblePopup(popups)
            Log.d(TAG, "yyy ActivityPopup/load selected: popupId=${popupToShow?.id}")
            if (popupToShow != null && !isFinishing && !isDestroyed) {
                ShareActivityPopupHelper.awaitEarliestShowTime(earliestShowTime)
                ShareActivityPopupHelper.showSharePopup(this, popupToShow, repo)
            } else {
                Log.d(
                    TAG,
                    "yyy ActivityPopup/load not shown: popupId=${popupToShow?.id}, isFinishing=$isFinishing, isDestroyed=$isDestroyed"
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "加载导出页活动弹窗失败", e)
        }
    }

    private fun setLoadingVisible(visible: Boolean) {
        binding.loadingContainer.visibility = if (visible) View.VISIBLE else View.GONE
    }

    /**
     * 使用新架构两步流程准备公开分享
     * Step 1: POST /documents/:docId/export/public - 创建公开导出
     * Step 2: POST /documents/:documentId/share/enhanced - 创建增强分享
     *
     * 文件类型说明：
     * - image: 单张图片
     * - images_zip: 多张图片打包为zip
     * - pdf: PDF文件
     * - word: Word文档
     * - excel: Excel文档
     *
     * 扫描文档的原始格式是图片，所以默认使用图片格式分享（一定存在）
     */
    private fun resolveShareFormatType(): String {
        return when (documentType) {
            "word", "excel", "pdf" -> documentType ?: "pdf"
            // 无论单页还是多页图片，都统一使用 "image" 类型分享
            else -> "image"
        }
    }

    private fun preparePublicShare() {
        // 检查前置条件
        if (documentId.isBlank()) {
            Log.w(TAG, "preparePublicShare: documentId is blank")
            return
        }
        if (!SessionManager.isLoggedIn(this)) {
            Log.w(TAG, "preparePublicShare: user not logged in")
            return
        }
        if (!isCloudDocumentId(documentId)) {
            Log.d(TAG, "preparePublicShare: local documentId, skip")
            return
        }

        lifecycleScope.launch {
            isPreparingShare = true
            // 统一使用 image 类型分享（无论单页还是多页）
            val formatType = resolveShareFormatType()
            val imageCount = previewImages.size.coerceAtLeast(pageCount)
            Log.d(TAG, "开始准备公开分享(新架构), documentId=$documentId, docType=$documentType, formatType=$formatType, imageCount=$imageCount")

            try {
                val token = SessionManager.token(this@DocumentExportActivity)
                if (token.isNullOrBlank()) {
                    Log.w(TAG, "preparePublicShare: token is null or blank")
                    return@launch
                }
                val authHeader = "Bearer $token"

                repeat(prepareShareRetryCount) { attempt ->
                    // Step 1: 创建公开导出（使用图片格式，因为扫描文档的图片一定存在）
                    // handwriting_removal 类型传 docType="image"，让后端当作普通图片文档处理
                    val requestDocType = if (documentType == "handwriting_removal") "image" else null
                    Log.d(TAG, "Step 1: 创建公开导出, formatType=$formatType, docType=$requestDocType, attempt=${attempt + 1}")
                    val exportRequest = com.example.lumiscan.data.remote.api.PublicExportRequest(
                        formatType = formatType,
                        docType = requestDocType
                    )
                    val exportResponse = callWithRetry {
                        exportApi.createPublicExport(authHeader, documentId, exportRequest)
                    }
                    Log.d(TAG, "Step 1 响应: isSuccessful=${exportResponse?.isSuccessful}, code=${exportResponse?.body()?.code}")

                    if (exportResponse == null || !exportResponse.isSuccessful || exportResponse.body()?.code != 0) {
                        val isServerNotReady = exportResponse?.code() == 500
                        Log.e(TAG, "Step 1 失败: code=${exportResponse?.body()?.code}, message=${exportResponse?.body()?.message}")
                        if (isServerNotReady && attempt < prepareShareRetryCount - 1) {
                            delay(prepareShareRetryDelayMs * (attempt + 1))
                            return@repeat
                        }
                        // 降级到旧架构
                        fallbackToOldShare(authHeader)
                        return@launch
                    }

                    val exportData = exportResponse.body()?.data
                    val exportId = exportData?.exportId
                    if (exportId == null) {
                        Log.e(TAG, "Step 1 失败: exportId is null")
                        fallbackToOldShare(authHeader)
                        return@launch
                    }
                    Log.d(TAG, "Step 1 成功: exportId=$exportId, exportFormat=${exportData.exportFormat}, fileUrl=${exportData.fileUrl}")

                    // Step 2: 创建增强分享（使用与导出相同的文件类型）
                    Log.d(TAG, "Step 2: 创建增强分享, fileType=$formatType, attempt=${attempt + 1}")
                    val shareRequest = EnhancedShareRequest(
                        exportId = exportId,
                        fileType = formatType,
                        expireType = "永久"
                    )
                    val shareResponse = callWithRetry {
                        exportApi.createEnhancedShare(authHeader, documentId, shareRequest)
                    }
                    Log.d(TAG, "Step 2 响应: isSuccessful=${shareResponse?.isSuccessful}, code=${shareResponse?.body()?.code}")

                    if (shareResponse != null && shareResponse.isSuccessful && shareResponse.body()?.code == 0) {
                        val shareData = shareResponse.body()?.data
                        // 优先使用服务端返回的 shareUrl，或用 shareCode 构建
                        shareUrl = shareData?.shareUrl?.takeIf { it.isNotBlank() }
                            ?: shareData?.shareCode?.let { "$SHARE_BASE_URL?id=$it" }
                        shareThumbnailUrl = shareData?.thumbnailUrl
                        Log.d(TAG, "分享创建成功: shareCode=${shareData?.shareCode}, shareUrl=$shareUrl, fileType=${shareData?.shareFileType}")
                        return@launch
                    } else {
                        val isServerNotReady = shareResponse?.code() == 500
                        Log.e(TAG, "Step 2 失败: code=${shareResponse?.body()?.code}, message=${shareResponse?.body()?.message}")
                        if (isServerNotReady && attempt < prepareShareRetryCount - 1) {
                            delay(prepareShareRetryDelayMs * (attempt + 1))
                            return@repeat
                        }
                        fallbackToOldShare(authHeader)
                        return@launch
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "preparePublicShare error", e)
            } finally {
                isPreparingShare = false
            }
        }
    }

    /**
     * 降级到旧架构分享
     */
    private suspend fun fallbackToOldShare(authHeader: String) {
        // handwriting_removal 类型传 docType="image"，让后端当作普通图片文档处理
        val requestDocType = if (documentType == "handwriting_removal") "image" else null
        Log.d(TAG, "降级到旧架构分享, docType=$requestDocType")
        try {
            val request = com.example.lumiscan.data.remote.api.ShareRequest(docType = requestDocType)
            val response = callWithRetry {
                exportApi.createPublicShare(authHeader, documentId, request)
            }
            if (response != null && response.isSuccessful && response.body()?.code == 0) {
                val shareData = response.body()?.data
                shareUrl = shareData?.shareUrl
                shareThumbnailUrl = shareData?.thumbnailUrl
                Log.d(TAG, "旧架构分享成功: shareUrl=$shareUrl")
            } else {
                Log.e(TAG, "旧架构分享也失败: code=${response?.body()?.code}, message=${response?.body()?.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "fallbackToOldShare error", e)
        }
    }

    private suspend fun <T> callWithRetry(
        maxRetries: Int = 2,
        baseDelayMs: Long = 1200L,
        block: suspend () -> T
    ): T? {
        var lastError: Exception? = null
        repeat(maxRetries + 1) { attempt ->
            try {
                return block()
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "callWithRetry attempt ${attempt + 1} failed: ${e.message}")
                if (isRetryableNetworkError(e) && attempt < maxRetries) {
                    val jitter = Random.nextLong(0, 400)
                    delay(baseDelayMs * (attempt + 1) + jitter)
                } else {
                    return null
                }
            }
        }
        Log.e(TAG, "callWithRetry failed: ${lastError?.message}", lastError)
        return null
    }

    private fun isRetryableNetworkError(e: Exception): Boolean {
        return e is SocketTimeoutException || e is UnknownHostException
    }

    private fun prepareShareWithCloudId() {
        if (isPreparingShare || isWaitingForCloudId) return
        isWaitingForCloudId = true
        isPreparingShare = true
        lifecycleScope.launch {
            val cloudId = resolveCloudIdWithWait()
            if (cloudId.isNullOrBlank()) {
                isWaitingForCloudId = false
                isPreparingShare = false
                return@launch
            }
            documentId = cloudId
            localDocumentId = null
            isWaitingForCloudId = false
            preparePublicShare()
        }
    }

    private suspend fun resolveCloudIdWithWait(
        timeoutMs: Long = 30000L,
        intervalMs: Long = 400L
    ): String? {
        if (isCloudDocumentId(documentId)) return documentId
        val localId = localDocumentId ?: return null
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val cloudId = withContext(Dispatchers.IO) {
                AppDatabase.getDatabase(applicationContext)
                    .documentDao()
                    .getDocumentById(localId)
                    ?.cloudId
                    ?.toString()
            }
            if (!cloudId.isNullOrBlank()) {
                return cloudId
            }
            delay(intervalMs)
        }
        return null
    }

    private fun isCloudDocumentId(id: String): Boolean {
        return id.toLongOrNull() != null
    }

    private fun handleWechatShare() {
        // 检查微信是否已安装
        if (!WeChatShareHelper.isWeChatInstalled(this)) {
            toast(R.string.export_wechat_not_installed)
            return
        }

        // 显示分享选项对话框
        showWeChatShareDialog()
    }

    /**
     * 显示微信分享选项对话框
     */
    private fun showWeChatShareDialog() {
        val options = arrayOf(
            getString(R.string.wechat_share_to_session),
            getString(R.string.wechat_share_to_timeline),
            getString(R.string.wechat_share_to_favorite)
        )

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.wechat_share_title)
            .setItems(options) { _, which ->
                val target = when (which) {
                    0 -> WeChatShareHelper.ShareTarget.SESSION
                    1 -> WeChatShareHelper.ShareTarget.TIMELINE
                    2 -> WeChatShareHelper.ShareTarget.FAVORITE
                    else -> WeChatShareHelper.ShareTarget.SESSION
                }
                performWeChatShare(target)
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    /**
     * 执行微信分享
     * 分享策略（优先级从高到低）：
     * 1. 链接分享：使用 publicShareInfo.shareUrl
     * 2. 图片分享（降级）：使用预览图片
     */
    private fun performWeChatShare(target: Int) {
        Log.d(TAG, "performWeChatShare: shareUrl=$shareUrl, isPreparingShare=$isPreparingShare, previewImages.size=${previewImages.size}")
        val url = shareUrl

        // 优先使用公开分享链接
        if (!url.isNullOrBlank()) {
            Log.d(TAG, "分享网页链接到微信: $url")
            shareWebpageToWeChat(url, target)
            return
        }

        // 如果正在准备分享链接，提示用户稍后重试
        if (isPreparingShare) {
            Log.d(TAG, "分享链接正在准备中，请稍后重试")
            toast(R.string.export_share_preparing)
            return
        }

        prepareShareWithCloudId()
        toast(R.string.export_share_preparing)
    }

    /**
     * 分享网页链接到微信
     */
    private fun shareWebpageToWeChat(url: String, target: Int) {
        lifecycleScope.launch {
            // 尝试加载缩略图：优先使用服务器返回的缩略图，降级为本地预览图
            val thumbBitmap = withContext(Dispatchers.IO) {
                // 优先使用服务器返回的专用分享缩略图
                shareThumbnailUrl?.takeIf { it.isNotBlank() }?.let { loadBitmapFromPath(it) }
                    // 降级为本地预览图片
                    ?: previewImages.firstOrNull()?.let { loadBitmapFromPath(it) }
            }

            val success = WeChatShareHelper.shareWebpage(
                context = this@DocumentExportActivity,
                url = url,
                title = documentTitle,
                description = getString(R.string.wechat_share_description),
                thumbBitmap = thumbBitmap,
                target = target
            )

            thumbBitmap?.recycle()

            if (!success) {
                toast(R.string.export_share_failed)
            }
        }
    }

    /**
     * 分享图片到微信
     */
    private fun shareImageToWeChat(imagePath: String, target: Int) {
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                loadBitmapFromPath(imagePath)
            }

            if (bitmap != null) {
                val success = WeChatShareHelper.shareImage(
                    context = this@DocumentExportActivity,
                    bitmap = bitmap,
                    target = target
                )
                bitmap.recycle()

                if (!success) {
                    toast(R.string.export_share_failed)
                }
            } else {
                toast(R.string.export_share_failed)
            }
        }
    }

    /**
     * 更多分享 - 调用系统分享面板
     */
    private fun handleMoreShare() {
        Log.d(TAG, "handleMoreShare: shareUrl=$shareUrl, isPreparingShare=$isPreparingShare")
        val url = shareUrl

        // 优先使用公开分享链接
        if (!url.isNullOrBlank()) {
            try {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, url)
                    putExtra(Intent.EXTRA_SUBJECT, documentTitle)
                }
                startActivity(Intent.createChooser(shareIntent, getString(R.string.export_share_more)))
                Log.d(TAG, "启动系统分享面板: $url")
            } catch (e: Exception) {
                Log.e(TAG, "handleMoreShare error", e)
                toast(R.string.export_share_failed)
            }
            return
        }

        // 如果正在准备分享链接，提示用户稍后重试
        if (isPreparingShare) {
            toast(R.string.export_share_preparing)
            Log.d(TAG, "分享链接正在准备中")
            return
        }

        prepareShareWithCloudId()
        toast(R.string.export_share_preparing)
    }

    /**
     * 复制链接到剪贴板
     */
    private fun handleCopyLink() {
        Log.d(TAG, "handleCopyLink: shareUrl=$shareUrl, isPreparingShare=$isPreparingShare")
        val url = shareUrl

        // 优先使用公开分享链接
        if (!url.isNullOrBlank()) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("share_link", url)
            clipboard.setPrimaryClip(clip)
            toast(R.string.export_link_copied)
            Log.d(TAG, "链接已复制: $url")
            return
        }

        // 如果正在准备分享链接，提示用户稍后重试
        if (isPreparingShare) {
            toast(R.string.export_share_preparing)
            Log.d(TAG, "分享链接正在准备中")
            return
        }

        prepareShareWithCloudId()
        toast(R.string.export_share_preparing)
    }

    /**
     * 处理打印按钮点击
     * 显示打印格式选择对话框
     */
    private fun handlePrint() {
        if (previewImages.isEmpty()) {
            toast(R.string.export_print_no_content)
            return
        }
        if (isProcessing) return

        val options = arrayOf(
            getString(R.string.export_print_as_image),
            getString(R.string.export_print_as_pdf),
            getString(R.string.export_print_as_word),
            getString(R.string.export_print_as_excel)
        )

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.export_print_title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> printAsImages()
                    1 -> printAsPdf()
                    2 -> printAsWord()
                    3 -> printAsExcel()
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    /**
     * 打印为图片
     * 每张图片单独一页
     */
    private fun printAsImages() {
        lifecycleScope.launch {
            isProcessing = true
            setLoadingVisible(true)
            binding.tvLoadingText.text = getString(R.string.export_print_preparing)

            try {
                // 加载所有图片
                val bitmaps = withContext(Dispatchers.IO) {
                    previewImages.mapNotNull { loadBitmapFromPath(it) }
                }

                if (bitmaps.isEmpty()) {
                    toast(R.string.export_print_failed)
                    return@launch
                }

                // 使用PrintDocumentAdapter打印多页图片
                printBitmapsAsPages(bitmaps)

            } catch (e: Exception) {
                Log.e(TAG, "printAsImages error", e)
                toast(R.string.export_print_failed)
            } finally {
                setLoadingVisible(false)
                isProcessing = false
            }
        }
    }

    /**
     * 将多张图片作为多页打印
     * 每张图片单独一页
     */
    private fun printBitmapsAsPages(bitmaps: List<Bitmap>) {
        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val jobName = documentTitle

        try {
            val printAdapter = object : PrintDocumentAdapter() {
                private var pageWidth = 0
                private var pageHeight = 0
                private var contentWidth = 0
                private var contentHeight = 0
                private var contentLeft = 0
                private var contentTop = 0

                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: android.os.CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }

                    // 获取页面尺寸
                    val mediaSize = newAttributes.mediaSize
                    if (mediaSize != null) {
                        pageWidth = milsToPoints(mediaSize.widthMils)
                        pageHeight = milsToPoints(mediaSize.heightMils)
                    } else {
                        // 默认A4尺寸 (72 points per inch)
                        pageWidth = 595  // 8.27 inches * 72
                        pageHeight = 842 // 11.69 inches * 72
                    }
                    val margins = newAttributes.minMargins
                    contentLeft = milsToPoints(margins?.leftMils ?: 0)
                    contentTop = milsToPoints(margins?.topMils ?: 0)
                    val contentRight = milsToPoints(margins?.rightMils ?: 0)
                    val contentBottom = milsToPoints(margins?.bottomMils ?: 0)
                    contentWidth = (pageWidth - contentLeft - contentRight).coerceAtLeast(1)
                    contentHeight = (pageHeight - contentTop - contentBottom).coerceAtLeast(1)

                    val info = PrintDocumentInfo.Builder(jobName)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO)
                        .setPageCount(bitmaps.size)
                        .build()

                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: android.os.CancellationSignal?,
                    callback: WriteResultCallback
                ) {
                    val pdfDocument = PdfDocument()

                    try {
                        bitmaps.forEachIndexed { index, bitmap ->
                            if (cancellationSignal?.isCanceled == true) {
                                callback.onWriteCancelled()
                                pdfDocument.close()
                                return
                            }

                            // 计算缩放比例，使图片适应页面并保持比例
                            val scale = minOf(
                                contentWidth.toFloat() / bitmap.width,
                                contentHeight.toFloat() / bitmap.height
                            )
                            val scaledWidth = (bitmap.width * scale).toInt()
                            val scaledHeight = (bitmap.height * scale).toInt()

                            // 创建页面
                            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                            val page = pdfDocument.startPage(pageInfo)

                            // 居中绘制图片
                            val left = contentLeft + (contentWidth - scaledWidth) / 2f
                            val top = contentTop + (contentHeight - scaledHeight) / 2f

                            val canvas = page.canvas
                            canvas.drawColor(android.graphics.Color.WHITE)

                            // 创建缩放后的bitmap
                            val scaledBitmap = Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
                            canvas.drawBitmap(scaledBitmap, left, top, null)
                            if (scaledBitmap != bitmap) {
                                scaledBitmap.recycle()
                            }

                            pdfDocument.finishPage(page)
                        }

                        // 写入到输出
                        java.io.FileOutputStream(destination.fileDescriptor).use { output ->
                            pdfDocument.writeTo(output)
                        }

                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) {
                        Log.e(TAG, "printBitmapsAsPages write error", e)
                        callback.onWriteFailed(e.message)
                    } finally {
                        pdfDocument.close()
                    }
                }

                override fun onFinish() {
                    // 打印完成后回收bitmap
                    bitmaps.forEach { it.recycle() }
                }
            }

            printManager.print(jobName, printAdapter, PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .build())
        } catch (e: Exception) {
            Log.e(TAG, "printBitmapsAsPages error", e)
            bitmaps.forEach { it.recycle() }
            toast(R.string.export_print_failed)
        }
    }

    /**
     * 打印为PDF
     */
    private fun printAsPdf() {
        lifecycleScope.launch {
            isProcessing = true
            setLoadingVisible(true)
            binding.tvLoadingText.text = getString(R.string.export_print_preparing)

            try {
                val pdfFile = withContext(Dispatchers.IO) {
                    createPrintPdfFileFromPaths(previewImages)
                }

                if (pdfFile != null) {
                    printPdfFile(pdfFile)
                } else {
                    toast(R.string.export_print_failed)
                }
            } catch (e: Exception) {
                Log.e(TAG, "printAsPdf error", e)
                toast(R.string.export_print_failed)
            } finally {
                setLoadingVisible(false)
                isProcessing = false
            }
        }
    }

    /**
     * 使用系统打印服务打印PDF文件
     */
    private fun printPdfFile(pdfFile: File) {
        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val jobName = "$documentTitle - PDF"

        try {
            val printAdapter = object : PrintDocumentAdapter() {
                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: android.os.CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }

                    val info = PrintDocumentInfo.Builder(jobName)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                        .build()

                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: android.os.CancellationSignal?,
                    callback: WriteResultCallback
                ) {
                    try {
                        pdfFile.inputStream().use { input ->
                            java.io.FileOutputStream(destination.fileDescriptor).use { output ->
                                input.copyTo(output)
                            }
                        }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) {
                        callback.onWriteFailed(e.message)
                    }
                }
            }

            printManager.print(
                jobName,
                printAdapter,
                PrintAttributes.Builder()
                    .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build()
            )
        } catch (e: Exception) {
            Log.e(TAG, "printPdfFile error", e)
            toast(R.string.export_print_failed)
        }
    }

    /**
     * 打印为Word
     * 先生成Word文件，再转换为PDF进行打印
     */
    private fun printAsWord() {
        checkExportQuotaAndExecute {
            startPrintAsWord()
        }
    }

    private fun startPrintAsWord() {
        lifecycleScope.launch {
            isProcessing = true
            setLoadingVisible(true)
            binding.tvLoadingText.text = getString(R.string.export_print_preparing)

            try {
                // 1. 获取或生成Word文件
                val cachedWordFile = if (documentId.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        exportManager.getCachedFile(documentId, ExportManager.ExportFormat.WORD)
                    }
                } else {
                    null
                }

                val wordFile = if (cachedWordFile != null && cachedWordFile.exists()) {
                    Log.d(TAG, "使用缓存的Word文件打印: ${cachedWordFile.absolutePath}")
                    cachedWordFile
                } else {
                    Log.d(TAG, "没有Word缓存，调用云端接口生成")
                    val result = cloudScanService.convertToWord(previewImages)
                    val generatedWordFile = result.getOrNull()

                    if (generatedWordFile == null) {
                        Log.e(TAG, "printAsWord error", result.exceptionOrNull())
                        val errorMsg = getNetworkErrorMessage(result.exceptionOrNull(), getString(R.string.export_print_failed))
                        Toast.makeText(this@DocumentExportActivity, errorMsg, Toast.LENGTH_LONG).show()
                        return@launch
                    }

                    // 保存到缓存
                    if (documentId.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            saveWordToCache(generatedWordFile)
                        }
                    } else {
                        generatedWordFile
                    }
                }

                // 2. 将Word内容打印（通过系统分享到支持打印的应用）
                if (printDocumentFile(
                        wordFile,
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "Word"
                    )
                ) {
                    onExportSucceeded()
                }

            } catch (e: Exception) {
                Log.e(TAG, "printAsWord error", e)
                val errorMsg = getNetworkErrorMessage(e, getString(R.string.export_print_failed))
                Toast.makeText(this@DocumentExportActivity, errorMsg, Toast.LENGTH_LONG).show()
            } finally {
                setLoadingVisible(false)
                isProcessing = false
            }
        }
    }

    /**
     * 打印为Excel
     * 先生成Excel文件，再通过系统打印
     */
    private fun printAsExcel() {
        checkExportQuotaAndExecute {
            startPrintAsExcel()
        }
    }

    private fun startPrintAsExcel() {
        lifecycleScope.launch {
            isProcessing = true
            setLoadingVisible(true)
            binding.tvLoadingText.text = getString(R.string.export_print_preparing)

            try {
                // 1. 获取或生成Excel文件
                val cachedExcelFile = if (documentId.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        exportManager.getCachedFile(documentId, ExportManager.ExportFormat.EXCEL)
                    }
                } else {
                    null
                }

                val excelFile = if (cachedExcelFile != null && cachedExcelFile.exists()) {
                    Log.d(TAG, "使用缓存的Excel文件打印: ${cachedExcelFile.absolutePath}")
                    cachedExcelFile
                } else {
                    Log.d(TAG, "没有Excel缓存，调用云端接口生成")
                    val result = cloudScanService.convertToExcel(previewImages)
                    val generatedExcelFile = result.getOrNull()

                    if (generatedExcelFile == null) {
                        Log.e(TAG, "printAsExcel error", result.exceptionOrNull())
                        val errorMsg = getNetworkErrorMessage(result.exceptionOrNull(), getString(R.string.export_print_failed))
                        Toast.makeText(this@DocumentExportActivity, errorMsg, Toast.LENGTH_LONG).show()
                        return@launch
                    }

                    // 保存到缓存
                    if (documentId.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            saveExcelToCache(generatedExcelFile)
                        }
                    } else {
                        generatedExcelFile
                    }
                }

                // 2. 通过系统分享到支持打印的应用
                if (printDocumentFile(
                        excelFile,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        "Excel"
                    )
                ) {
                    onExportSucceeded()
                }

            } catch (e: Exception) {
                Log.e(TAG, "printAsExcel error", e)
                val errorMsg = getNetworkErrorMessage(e, getString(R.string.export_print_failed))
                Toast.makeText(this@DocumentExportActivity, errorMsg, Toast.LENGTH_LONG).show()
            } finally {
                setLoadingVisible(false)
                isProcessing = false
            }
        }
    }

    /**
     * 打印文档文件（Word/Excel）
     * 由于Android原生不支持直接打印Office文档，通过Intent让用户选择支持打印的应用
     */
    private fun printDocumentFile(file: File, mimeType: String, formatName: String): Boolean {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )

            // 尝试使用ACTION_VIEW让用户用其他应用打开并打印
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            // 检查是否有应用可以处理
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(Intent.createChooser(intent, getString(R.string.export_print_title)))
                return true
            } else {
                // 如果没有应用可以打开，使用分享方式
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, getString(R.string.export_print_title)))
                return true
            }
        } catch (e: Exception) {
            Log.e(TAG, "printDocumentFile error", e)
            toast(R.string.export_print_failed)
        }
        return false
    }

    private fun handleSaveImageClick() {
        if (previewImages.isEmpty()) {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }
        if (isProcessing) return
        checkExportQuotaAndExecute {
            ensureStoragePermission { persistAllImages() }
        }
    }

    private fun handleExportPdfClick() {
        if (previewImages.isEmpty()) {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }
        if (isProcessing) return
        checkExportQuotaAndExecute {
            exportAllAsPdf()
        }
    }

    private fun handleExportWord() {
        if (previewImages.isEmpty() && documentType != "pdf") {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }
        checkExportQuotaAndExecute {
            startExportWord()
        }
    }

    private fun startExportWord() {
        lifecycleScope.launch {
            isProcessing = true
            setExportActionsEnabled(false)
            setLoadingVisible(true)

            try {
                // 1. 如果有documentId，先检查是否有缓存的Word文件
                val cachedWordFile = if (documentId.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        exportManager.getCachedFile(documentId, ExportManager.ExportFormat.WORD)
                    }
                } else {
                    null
                }

                val wordFile = if (cachedWordFile != null && cachedWordFile.exists()) {
                    Log.d(TAG, "使用缓存的Word文件: ${cachedWordFile.absolutePath}")
                    cachedWordFile
                } else {
                    // 2. 没有缓存：PDF导入文档优先走服务端PDF→Word，普通图片文档走云端图片转换
                    val generatedWordFile = generateWordFileForExport()
                    if (generatedWordFile == null) {
                        Toast.makeText(
                            this@DocumentExportActivity,
                            getString(R.string.export_word_failed),
                            Toast.LENGTH_LONG
                        ).show()
                        return@launch
                    }

                    // 3. 保存Word到缓存（以便将来TXT导出复用）
                    // 只有在documentId有效时才缓存
                    if (documentId.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            saveWordToCache(generatedWordFile)
                        }
                    } else {
                        generatedWordFile
                    }
                }

                shareFile(wordFile, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", getString(R.string.export_option_word))
                onExportSucceeded()
            } catch (e: Exception) {
                Log.e(TAG, "exportWord error", e)
                val errorMsg = getNetworkErrorMessage(e, getString(R.string.export_word_failed))
                Toast.makeText(this@DocumentExportActivity, errorMsg, Toast.LENGTH_LONG).show()
            } finally {
                setLoadingVisible(false)
                setExportActionsEnabled(true)
                isProcessing = false
            }
        }
    }

    private suspend fun generateWordFileForExport(): File? {
        if (shouldUsePdfWordExport()) {
            val pdfWordFile = tryExportPdfDocumentAsWord()
            if (pdfWordFile != null) {
                return pdfWordFile
            }
            if (previewImages.isEmpty()) {
                Log.e(TAG, "PDF Word export failed: no preview images for fallback")
                return null
            }
        }

        Log.d(TAG, "没有Word缓存，调用云端接口生成")
        val result = cloudScanService.convertToWord(previewImages)
        return result.getOrElse { error ->
            Log.e(TAG, "exportWord by images error", error)
            null
        }
    }

    private fun shouldUsePdfWordExport(): Boolean {
        return documentType == "pdf" || previewImages.any { isPdfPathHint(it) }
    }

    private suspend fun tryExportPdfDocumentAsWord(): File? = withContext(Dispatchers.IO) {
        try {
            val cloudId = resolveCloudIdForExport()
            val formatsData = cloudId?.let { id ->
                documentFormatsRepository.getDocumentFormats(id, forceRefresh = false).getOrNull()
            }

            val existingWordUrl = formatsData?.wordFormat
                ?.takeIf { it.isReady() }
                ?.url
                ?.takeIf { it.isNotBlank() }
            if (!existingWordUrl.isNullOrBlank()) {
                Log.d(TAG, "PDF文档已有云端Word格式，直接下载: $existingWordUrl")
                downloadWordFileForExport(existingWordUrl)?.let { return@withContext it }
            }

            var pdfSource = resolvePdfSourceForExport(formatsData)
            if (pdfSource.isNullOrBlank() && !cloudId.isNullOrBlank()) {
                val remoteDoc = documentRepository.getDocument(cloudId, forceRefresh = true)
                pdfSource = remoteDoc?.attachmentUrl
                    ?: remoteDoc?.pages?.firstOrNull()?.imagePath?.takeIf { isPdfPathHint(it) }
            }
            if (pdfSource.isNullOrBlank()) {
                Log.w(TAG, "PDF Word export skipped: no PDF source url")
                return@withContext null
            }

            val signedPdfSource = signExportUrlIfNeeded(pdfSource)
            val token = SessionManager.token(this@DocumentExportActivity)

            if (!token.isNullOrBlank() && signedPdfSource.startsWith("http", ignoreCase = true)) {
                val wordUrl = convertPdfToWordViaServer(
                    authorization = "Bearer $token",
                    pdfUrl = signedPdfSource,
                    documentId = cloudId?.toLongOrNull()
                )
                if (!wordUrl.isNullOrBlank()) {
                    downloadWordFileForExport(wordUrl)?.let { return@withContext it }
                }
            }

            Log.d(TAG, "服务端PDF转Word不可用，尝试本地渲染后走云端转换")
            val result = cloudScanService.convertToWord(listOf(signedPdfSource))
            result.getOrElse { error ->
                Log.e(TAG, "fallback PDF Word export error", error)
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "tryExportPdfDocumentAsWord error", e)
            null
        }
    }

    private suspend fun resolveCloudIdForExport(): String? {
        return when {
            isCloudDocumentId(documentId) -> documentId
            localDocumentId != null -> resolveCloudIdWithWait(timeoutMs = 5000L, intervalMs = 400L)
            else -> null
        }
    }

    private fun resolvePdfSourceForExport(
        formatsData: DocumentFormatsRepository.DocumentFormatsData?
    ): String? {
        val candidates = buildList {
            formatsData?.pdfFormat?.url?.let { add(it) }
            formatsData?.originalFileUrl?.let { add(it) }
            previewImages.filter { isPdfPathHint(it) }.forEach { add(it) }
        }

        return candidates.firstOrNull { it.isNotBlank() && !isKnownImageOrIconUrl(it) }
    }

    private suspend fun convertPdfToWordViaServer(
        authorization: String,
        pdfUrl: String,
        documentId: Long?
    ): String? {
        return try {
            val request = ConvertDto.PdfToWordRequest(
                fileUrl = pdfUrl,
                documentId = documentId,
                mode = "auto"
            )
            val response = convertApi.convertPdfToWordV2(authorization, request)
            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                when {
                    !data?.downloadUrl.isNullOrBlank() -> data?.downloadUrl
                    !data?.taskId.isNullOrBlank() -> pollConvertStatusForExport(authorization, data?.taskId.orEmpty())
                    else -> null
                }
            } else {
                Log.w(TAG, "PDF转Word请求失败: code=${response.code()}, message=${response.body()?.message}")
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "PDF转Word请求异常: ${e.message}", e)
            null
        }
    }

    private suspend fun pollConvertStatusForExport(authorization: String, taskId: String): String? {
        val maxAttempts = 60
        val pollIntervalMs = 2000L

        repeat(maxAttempts) {
            delay(pollIntervalMs)
            try {
                val response = convertApi.getConvertStatus(authorization, taskId)
                if (!response.isSuccessful) return@repeat
                val data = response.body()?.data
                when (data?.status) {
                    "completed", "success" -> return data?.resultUrl
                    "failed" -> {
                        Log.w(TAG, "PDF转Word任务失败: ${data.error}")
                        return null
                    }
                    else -> Log.d(TAG, "PDF转Word任务处理中: ${data?.progress ?: 0}%")
                }
            } catch (e: Exception) {
                Log.w(TAG, "轮询PDF转Word任务异常: ${e.message}")
            }
        }

        Log.w(TAG, "PDF转Word任务超时: $taskId")
        return null
    }

    private suspend fun downloadWordFileForExport(urlOrPath: String): File? {
        val source = signExportUrlIfNeeded(urlOrPath)
        return withContext(Dispatchers.IO) {
            if (!source.startsWith("http", ignoreCase = true)) {
                return@withContext File(source).takeIf { it.exists() && it.length() > 0 }
            }

            var connection: HttpURLConnection? = null
            try {
                val targetFile = File(cacheDir, buildFileName("docx"))
                connection = (URL(source).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30_000
                    readTimeout = 120_000
                }
                if (connection.responseCode !in 200..299) {
                    Log.w(TAG, "下载Word文件失败: HTTP ${connection.responseCode}")
                    return@withContext null
                }
                connection.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output -> input.copyTo(output) }
                }
                targetFile.takeIf { it.exists() && it.length() > 0 }
            } catch (e: Exception) {
                Log.e(TAG, "下载Word文件异常: ${e.message}", e)
                null
            } finally {
                connection?.disconnect()
            }
        }
    }

    private suspend fun signExportUrlIfNeeded(url: String): String = withContext(Dispatchers.IO) {
        if (!url.startsWith("http", ignoreCase = true)) return@withContext url
        val ossManager = OSSManager.getInstance(this@DocumentExportActivity)
        if (ossManager.isPrivateOssUrl(url)) {
            runCatching { ossManager.generateSignedUrlWithAutoRefresh(url) }
                .getOrElse {
                    Log.w(TAG, "签名导出URL失败: ${it.message}")
                    url
                }
        } else {
            url
        }
    }

    private fun isPdfPathHint(path: String): Boolean {
        val lower = path.substringBefore("?").substringBefore("#").lowercase()
        return lower.endsWith(".pdf") || lower.contains(".pdf/")
    }

    private fun isKnownImageOrIconUrl(url: String): Boolean {
        val lower = url.substringBefore("?").substringBefore("#").lowercase()
        return lower.contains("/icons/") ||
            lower.endsWith(".png") ||
            lower.endsWith(".jpg") ||
            lower.endsWith(".jpeg") ||
            lower.endsWith(".webp") ||
            lower.endsWith(".gif") ||
            lower.endsWith(".bmp")
    }

    private fun handleExportTxt() {
        if (previewImages.isEmpty()) {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }
        checkExportQuotaAndExecute {
            startExportTxt()
        }
    }

    private fun startExportTxt() {
        lifecycleScope.launch {
            isProcessing = true
            setExportActionsEnabled(false)
            setLoadingVisible(true)

            try {
                val txtFile = exportTxtFromWord()
                if (txtFile != null) {
                    shareFile(txtFile, "text/plain", getString(R.string.export_option_txt))
                    onExportSucceeded()
                } else {
                    Toast.makeText(this@DocumentExportActivity, "TXT导出失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.e(TAG, "exportTxt error", e)
                val errorMsg = getNetworkErrorMessage(e, "TXT导出失败")
                Toast.makeText(this@DocumentExportActivity, errorMsg, Toast.LENGTH_SHORT).show()
            } finally {
                setLoadingVisible(false)
                setExportActionsEnabled(true)
                isProcessing = false
            }
        }
    }

    /**
     * 从Word文件导出TXT
     * 策略：
     * 1. 优先检查是否有缓存的Word文件
     * 2. 如果有Word缓存，直接从Word提取文本
     * 3. 如果没有Word缓存，调用云端接口生成Word并保存，然后提取文本
     * 这样可以减少云端付费接口的调用次数
     */
    private suspend fun exportTxtFromWord(): File? = withContext(Dispatchers.IO) {
        try {
            // 1. 如果有documentId，先检查是否有缓存的Word文件
            val cachedWordFile = if (documentId.isNotBlank()) {
                exportManager.getCachedFile(documentId, ExportManager.ExportFormat.WORD)
            } else {
                null
            }

            val wordFile = if (cachedWordFile != null && cachedWordFile.exists()) {
                Log.d(TAG, "使用缓存的Word文件生成TXT: ${cachedWordFile.absolutePath}")
                cachedWordFile
            } else {
                // 2. 没有Word缓存，需要调用云端接口生成
                Log.d(TAG, "没有Word缓存，调用云端接口生成Word")
                val result = cloudScanService.convertToWord(previewImages)
                val generatedWordFile = result.getOrNull()
                    ?: throw (result.exceptionOrNull() ?: Exception("Word生成失败"))

                // 3. 保存Word到缓存（以便将来预览和重复使用）
                // 只有在documentId有效时才缓存
                if (documentId.isNotBlank()) {
                    saveWordToCache(generatedWordFile)
                } else {
                    generatedWordFile
                }
            }

            // 4. 从Word文件提取文本生成TXT
            val txtFileName = buildFileName("txt").removeSuffix(".txt")
            cloudScanService.convertWordToTxt(wordFile, txtFileName)
        } catch (e: Exception) {
            Log.e(TAG, "exportTxtFromWord error", e)
            null
        }
    }

    /**
     * 保存Word文件到ExportManager缓存
     * 用于未来的TXT导出和Word预览
     */
    private suspend fun saveWordToCache(wordFile: File): File {
        return exportManager.getExportFile(
            documentId = documentId,
            format = ExportManager.ExportFormat.WORD,
            sourceImages = previewImages,
            generateFile = { wordFile }
        ).getOrElse { wordFile }
    }

    /**
     * 保存Word文件到公共存储
     */
    private suspend fun saveWordToStorage(sourceFile: File): File? = withContext(Dispatchers.IO) {
        try {
            val fileName = buildFileName("docx")
            val resolver = contentResolver

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/LuminaScan")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val uri = resolver.insert(collection, values) ?: return@withContext null
                resolver.openOutputStream(uri)?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                }

                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)

                // 返回缓存文件用于打开
                sourceFile
            } else {
                // Android 9及以下
                @Suppress("DEPRECATION")
                val baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                val targetDir = File(baseDir, LEGACY_FOLDER_NAME)
                if (!targetDir.exists()) targetDir.mkdirs()

                val destFile = File(targetDir, fileName)
                sourceFile.copyTo(destFile, overwrite = true)
                destFile
            }
        } catch (e: Exception) {
            Log.e(TAG, "saveWordToStorage error", e)
            null
        }
    }

    private fun handleExportExcel() {
        if (previewImages.isEmpty()) {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }
        checkExportQuotaAndExecute {
            startExportExcel()
        }
    }

    private fun startExportExcel() {
        lifecycleScope.launch {
            isProcessing = true
            setExportActionsEnabled(false)
            setLoadingVisible(true)

            try {
                // 1. 如果有documentId，先检查是否有缓存的Excel文件
                val cachedExcelFile = if (documentId.isNotBlank()) {
                    withContext(Dispatchers.IO) {
                        exportManager.getCachedFile(documentId, ExportManager.ExportFormat.EXCEL)
                    }
                } else {
                    null
                }

                val excelFile = if (cachedExcelFile != null && cachedExcelFile.exists()) {
                    Log.d(TAG, "使用缓存的Excel文件: ${cachedExcelFile.absolutePath}")
                    cachedExcelFile
                } else {
                    // 2. 没有缓存，调用云端接口生成Excel
                    Log.d(TAG, "没有Excel缓存，调用云端接口生成")
                    val result = cloudScanService.convertToExcel(previewImages)
                    val generatedExcelFile = result.getOrNull()
                    val error = result.exceptionOrNull()

                    if (generatedExcelFile == null) {
                        Log.e(TAG, "exportExcel error", error)
                        val errorMsg = getNetworkErrorMessage(error, getString(R.string.export_excel_failed))
                        Toast.makeText(this@DocumentExportActivity, errorMsg, Toast.LENGTH_LONG).show()
                        return@launch
                    }

                    // 3. 保存Excel到缓存（以便将来复用）
                    // 只有在documentId有效时才缓存
                    if (documentId.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            saveExcelToCache(generatedExcelFile)
                        }
                    } else {
                        generatedExcelFile
                    }
                }

                shareFile(excelFile, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", getString(R.string.export_option_excel))
                onExportSucceeded()
            } catch (e: Exception) {
                Log.e(TAG, "exportExcel error", e)
                val errorMsg = getNetworkErrorMessage(e, getString(R.string.export_excel_failed))
                Toast.makeText(this@DocumentExportActivity, errorMsg, Toast.LENGTH_LONG).show()
            } finally {
                setLoadingVisible(false)
                setExportActionsEnabled(true)
                isProcessing = false
            }
        }
    }

    /**
     * 保存Excel文件到ExportManager缓存
     * 用于未来的Excel导出和预览
     */
    private suspend fun saveExcelToCache(excelFile: File): File {
        return exportManager.getExportFile(
            documentId = documentId,
            format = ExportManager.ExportFormat.EXCEL,
            sourceImages = previewImages,
            generateFile = { excelFile }
        ).getOrElse { excelFile }
    }

    /**
     * 分享文件（弹出分享选择器）
     */
    private fun shareFile(file: File, mimeType: String, title: String) {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, title))
        } catch (e: Exception) {
            Log.e(TAG, "shareFile error", e)
            toast(R.string.export_share_failed)
        }
    }

    private fun loadPreviewImage(path: String?) {
        val placeholder = R.drawable.ic_picture_large
        if (path.isNullOrBlank()) {
            binding.ivPreview.setImageResource(placeholder)
            return
        }

        // 如果是远程 URL，需要先签名
        if (path.startsWith("http", ignoreCase = true)) {
            // 先显示占位图
            binding.ivPreview.setImageResource(placeholder)

            // 异步签名并加载
            lifecycleScope.launch {
                val signedUrl = if (path.contains("aliyuncs.com") || path.contains("oss-cn-")) {
                    withContext(Dispatchers.IO) {
                        try {
                            val ossManager = OSSManager.getInstance(this@DocumentExportActivity)
                            ossManager.generateSignedUrlWithAutoRefresh(path)
                        } catch (e: Exception) {
                            Log.e(TAG, "签名预览图 URL 失败: ${e.message}")
                            path
                        }
                    }
                } else {
                    path
                }

                Glide.with(this@DocumentExportActivity)
                    .load(signedUrl)
                    .placeholder(placeholder)
                    .error(placeholder)
                    .centerCrop()
                    .into(binding.ivPreview)
            }
        } else {
            // 本地文件直接加载
            Glide.with(this)
                .load(File(path))
                .placeholder(placeholder)
                .error(placeholder)
                .centerCrop()
                .into(binding.ivPreview)
        }
    }

    private fun persistAllImages() {
        lifecycleScope.launch {
            isProcessing = true
            setExportActionsEnabled(false)
            setLoadingVisible(true)

            try {
                var savedCount = 0
                withContext(Dispatchers.IO) {
                    previewImages.forEach { path ->
                        val bitmap = loadBitmapFromPath(path)
                        if (bitmap != null) {
                            try {
                                if (saveBitmapToGallery(bitmap) != null) {
                                    savedCount++
                                }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }

                if (savedCount > 0) {
                    Toast.makeText(
                        this@DocumentExportActivity,
                        getString(R.string.export_save_images_success, savedCount),
                        Toast.LENGTH_SHORT
                    ).show()
                    onExportSucceeded()
                } else {
                    toast(R.string.export_save_image_failed)
                }
            } finally {
                setLoadingVisible(false)
                setExportActionsEnabled(true)
                isProcessing = false
            }
        }
    }

    private fun exportAllAsPdf() {
        lifecycleScope.launch {
            isProcessing = true
            setExportActionsEnabled(false)
            setLoadingVisible(true)

            try {
                val pdfFile = withContext(Dispatchers.IO) {
                    createPdfFileFromPaths(previewImages)
                }

                if (pdfFile != null) {
                    shareFile(pdfFile, "application/pdf", getString(R.string.export_option_pdf))
                    onExportSucceeded()
                } else {
                    toast(R.string.export_save_pdf_failed)
                }
            } finally {
                setLoadingVisible(false)
                setExportActionsEnabled(true)
                isProcessing = false
            }
        }
    }

    /**
     * 逐批加载图片并绘制到 PDF，避免一次性加载所有 Bitmap 导致 OOM
     * 每批并行加载以提高效率，按顺序绘制保证页码正确
     */
    private suspend fun createPdfFileFromPaths(imagePaths: List<String>): File? {
        val pdfDocument = PdfDocument()
        return try {
            var pageNumber = 0
            val batchSize = 3

            for (batch in imagePaths.chunked(batchSize)) {
                // 批量并行加载图片
                val bitmaps = coroutineScope {
                    batch.map { path -> async { loadBitmapFromPath(path) } }
                        .map { it.await() }
                }
                // 按顺序绘制到 PDF，绘制后立即回收
                for (bitmap in bitmaps) {
                    if (bitmap == null) continue
                    try {
                        pageNumber++
                        val pageInfo = PdfDocument.PageInfo.Builder(
                            bitmap.width, bitmap.height, pageNumber
                        ).create()
                        val page = pdfDocument.startPage(pageInfo)
                        page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                        pdfDocument.finishPage(page)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }

            if (pageNumber == 0) return null

            val pdfFile = File(cacheDir, buildFileName("pdf"))
            FileOutputStream(pdfFile).use { pdfDocument.writeTo(it) }
            pdfFile
        } catch (e: Exception) {
            Log.e(TAG, "createPdfFileFromPaths error", e)
            null
        } finally {
            pdfDocument.close()
        }
    }

    /**
     * 逐批加载图片并绘制到 A4 尺寸 PDF（用于打印），避免 OOM
     */
    private suspend fun createPrintPdfFileFromPaths(imagePaths: List<String>): File? {
        val pdfDocument = PdfDocument()
        return try {
            val pageWidth = milsToPoints(PrintAttributes.MediaSize.ISO_A4.widthMils)
            val pageHeight = milsToPoints(PrintAttributes.MediaSize.ISO_A4.heightMils)
            var pageNumber = 0
            val batchSize = 3

            for (batch in imagePaths.chunked(batchSize)) {
                val bitmaps = coroutineScope {
                    batch.map { path -> async { loadBitmapFromPath(path) } }
                        .map { it.await() }
                }
                for (bitmap in bitmaps) {
                    if (bitmap == null) continue
                    try {
                        pageNumber++
                        val scale = minOf(
                            pageWidth.toFloat() / bitmap.width,
                            pageHeight.toFloat() / bitmap.height
                        )
                        val scaledWidth = (bitmap.width * scale).toInt()
                        val scaledHeight = (bitmap.height * scale).toInt()

                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                        val page = pdfDocument.startPage(pageInfo)
                        val left = (pageWidth - scaledWidth) / 2f
                        val top = (pageHeight - scaledHeight) / 2f

                        val canvas = page.canvas
                        canvas.drawColor(android.graphics.Color.WHITE)
                        val scaledBitmap = Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)
                        canvas.drawBitmap(scaledBitmap, left, top, null)
                        if (scaledBitmap != bitmap) {
                            scaledBitmap.recycle()
                        }
                        pdfDocument.finishPage(page)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }

            if (pageNumber == 0) return null

            val pdfFile = File(cacheDir, buildFileName("pdf"))
            FileOutputStream(pdfFile).use { pdfDocument.writeTo(it) }
            pdfFile
        } catch (e: Exception) {
            Log.e(TAG, "createPrintPdfFileFromPaths error", e)
            null
        } finally {
            pdfDocument.close()
        }
    }

    private suspend fun loadBitmapFromPath(path: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            when {
                path.startsWith("http", ignoreCase = true) -> {
                    // 对 OSS URL 进行签名
                    val signedUrl = if (path.contains("aliyuncs.com") || path.contains("oss-cn-")) {
                        try {
                            val ossManager = OSSManager.getInstance(this@DocumentExportActivity)
                            ossManager.generateSignedUrlWithAutoRefresh(path)
                        } catch (e: Exception) {
                            Log.e(TAG, "签名 URL 失败: ${e.message}")
                            path // 签名失败则使用原 URL
                        }
                    } else {
                        path
                    }
                    loadBitmapFromRemote(signedUrl)
                }
                path.startsWith("content://", ignoreCase = true) -> {
                    contentResolver.openInputStream(Uri.parse(path))?.use { input ->
                        BitmapFactory.decodeStream(input)
                    }
                }
                else -> {
                    val file = File(path)
                    if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
                }
            }
        }.onFailure {
            Log.e(TAG, "loadBitmapFromPath failure", it)
        }.getOrNull()
    }

    private fun loadBitmapFromRemote(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            connection.inputStream.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        } catch (e: Exception) {
            Log.e(TAG, "loadBitmapFromRemote error", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun saveBitmapToGallery(bitmap: Bitmap): Uri? {
        val resolver = contentResolver
        val fileName = buildFileName("jpg")
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, IMAGE_RELATIVE_PATH)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                put(MediaStore.Images.Media.DATA, createLegacyFilePath(Environment.DIRECTORY_PICTURES, fileName))
            }
        }
        val uri = resolver.insert(collection, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                    throw IOException("Bitmap compress failed")
                }
            } ?: throw IOException("Unable to open output stream")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            Log.e(TAG, "saveBitmapToGallery error", e)
            resolver.delete(uri, null, null)
            null
        }
    }

    private fun createPdfFromBitmaps(bitmaps: List<Bitmap>): Uri? {
        val pdfDocument = PdfDocument()
        return try {
            bitmaps.forEachIndexed { index, bitmap ->
                val pageInfo = PdfDocument.PageInfo.Builder(bitmap.width, bitmap.height, index + 1).create()
                val page = pdfDocument.startPage(pageInfo)
                page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                pdfDocument.finishPage(page)
            }
            savePdfToStorage(pdfDocument)
        } catch (e: Exception) {
            Log.e(TAG, "createPdfFromBitmaps error", e)
            null
        } finally {
            pdfDocument.close()
        }
    }

    private fun savePdfToStorage(document: PdfDocument): Uri? {
        val resolver = contentResolver
        val fileName = buildFileName("pdf")
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, PDF_RELATIVE_PATH)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                put(MediaStore.MediaColumns.DATA, createLegacyFilePath(Environment.DIRECTORY_DOCUMENTS, fileName))
            }
        }
        val uri = resolver.insert(collection, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { output ->
                document.writeTo(output)
            } ?: throw IOException("Unable to open pdf output")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            Log.e(TAG, "savePdfToStorage error", e)
            resolver.delete(uri, null, null)
            null
        }
    }

    private fun buildFileName(extension: String): String {
        val safeTitle = documentTitle
            .ifBlank { documentId.ifBlank { "document" } }
            .replace(INVALID_FILENAME_CHARS, "_")
            .take(32)
            .ifBlank { "document" }
        return "${safeTitle}_${System.currentTimeMillis()}.$extension"
    }

    private fun createLegacyFilePath(directoryType: String, fileName: String): String {
        @Suppress("DEPRECATION")
        val baseDir = Environment.getExternalStoragePublicDirectory(directoryType)
        val targetDir = File(baseDir, LEGACY_FOLDER_NAME)
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("Unable to create folder: ${targetDir.absolutePath}")
        }
        return File(targetDir, fileName).absolutePath
    }

    private fun milsToPoints(mils: Int): Int {
        return (mils * 72 / 1000f).toInt()
    }

    private fun toast(@StringRes resId: Int) {
        Toast.makeText(this, getString(resId), Toast.LENGTH_SHORT).show()
    }

    private fun setExportActionsEnabled(enabled: Boolean) = with(binding) {
        btnSaveImage.isEnabled = enabled
        btnExportPdf.isEnabled = enabled
        btnExportWord.isEnabled = enabled
        btnExportExcel.isEnabled = enabled
        btnExportTxt.isEnabled = enabled
    }

    private fun ensureStoragePermission(action: () -> Unit) {
        if (!needsLegacyStoragePermission()) {
            action()
            return
        }
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            pendingPermissionAction = action
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST_WRITE_PERMISSION
            )
        }
    }

    private fun needsLegacyStoragePermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    private fun checkExportQuotaAndExecute(action: () -> Unit) {
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@DocumentExportActivity,
                featureKey = FeatureKey.DOCUMENT_SCAN,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    action()
                }
            )
        }
    }

    private fun onExportSucceeded() {
        FeatureQuotaManager.consumeAsync(
            context = this,
            featureKey = FeatureKey.DOCUMENT_SCAN,
            onExhausted = {
                VipUpgradeDialog.newInstance().show(supportFragmentManager, VipUpgradeDialog.TAG)
            }
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_WRITE_PERMISSION) {
            if (grantResults.isNotEmpty() &&
                grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                pendingPermissionAction?.invoke()
            } else {
                toast(R.string.export_storage_permission_denied)
            }
            pendingPermissionAction = null
        }
    }

    /**
     * 为 View 添加透明度+下沉的点击效果
     */
    private fun View.addPressEffect(
        alpha: Float = 0.6f,
        translationY: Float = 4f,
        duration: Long = 80L
    ) {
        setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .alpha(alpha)
                        .translationY(translationY)
                        .setDuration(duration)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(duration)
                        .start()
                }
            }
            false // 返回 false 以便 OnClickListener 仍能接收到事件
        }
    }

    private fun getNetworkErrorMessage(error: Throwable?, defaultMsg: String): String {
        return when {
            error == null -> defaultMsg
            error is UnknownHostException || error.cause is UnknownHostException ->
                getString(R.string.network_unavailable)
            error is SocketTimeoutException || error.cause is SocketTimeoutException ->
                getString(R.string.network_timeout)
            error.message?.contains("Unable to resolve host", ignoreCase = true) == true ->
                getString(R.string.network_unavailable)
            else -> defaultMsg
        }
    }

    companion object {
        private const val ACTIVITY_POPUP_CHECK_DELAY_MS = 1000L
        private const val EXTRA_DOCUMENT_ID = "extra_document_id"
        private const val EXTRA_DOCUMENT_TITLE = "extra_document_title"
        private const val EXTRA_DOC_TYPE = "extra_doc_type"
        private const val EXTRA_PAGE_COUNT = "extra_page_count"
        private const val EXTRA_PREVIEW_IMAGES = "extra_preview_images"
        private const val REQUEST_WRITE_PERMISSION = 0x96
        private const val LEGACY_FOLDER_NAME = "LuminaScan"
        private const val TAG = "DocumentExportActivity"
        private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|]")
        private val IMAGE_RELATIVE_PATH = Environment.DIRECTORY_PICTURES + "/LuminaScan"
        private val PDF_RELATIVE_PATH = Environment.DIRECTORY_DOCUMENTS + "/LuminaScan"
        /** H5分享页面基础URL */
        private const val SHARE_BASE_URL = "https://example.com/share/index.html"

        fun createIntent(
            context: Context,
            id: String,
            title: String,
            docType: String? = null,
            pageCount: Int = 1,
            previewImages: List<String> = emptyList()
        ): Intent = Intent(context, DocumentExportActivity::class.java).apply {
            putExtra(EXTRA_DOCUMENT_ID, id)
            putExtra(EXTRA_DOCUMENT_TITLE, title)
            putExtra(EXTRA_DOC_TYPE, docType)
            putExtra(EXTRA_PAGE_COUNT, pageCount)
            putStringArrayListExtra(EXTRA_PREVIEW_IMAGES, ArrayList(previewImages))
        }
    }
}
