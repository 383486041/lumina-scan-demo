package com.example.lumiscan.ui.activity.idphoto

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.gson.Gson
import com.example.lumiscan.R
import com.bumptech.glide.Glide
import com.example.lumiscan.core.idphoto.LayoutComposer
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.core.manager.IdPhotoMembershipManager
import com.example.lumiscan.core.util.WeChatShareHelper
import com.example.lumiscan.data.remote.dto.IdPhotoMembershipDto
import com.example.lumiscan.data.remote.dto.IdPhotoSpec
import com.example.lumiscan.data.repository.ActivityPopupRepository
import com.example.lumiscan.data.repository.IdPhotoRepository
import com.example.lumiscan.ui.activity.MainActivity
import com.example.lumiscan.ui.activity.PhoneLoginActivity
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
import com.example.lumiscan.ui.dialog.ShareActivityPopupHelper
import com.example.lumiscan.ui.dialog.VipUpgradeDialog
import com.example.lumiscan.util.OssImageLoader
import com.example.lumiscan.ui.viewmodel.IdPhotoExportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class IdPhotoExportActivity : AppCompatActivity() {

    companion object {
        private const val ACTIVITY_POPUP_CHECK_DELAY_MS = 1000L
    }

    private val viewModel: IdPhotoExportViewModel by viewModels()
    private val repository by lazy { IdPhotoRepository.getInstance(this) }
    private var activityPopupRepository: ActivityPopupRepository? = null
    private var hasCheckedActivityPopup = false

    // Views
    private lateinit var ivPreview: ImageView
    private lateinit var tvSizeInfo: TextView
    private lateinit var tvSpecName: TextView
    private lateinit var btnEditSpec: ImageView
    private lateinit var btnAddToFolder: LinearLayout
    private lateinit var tvAddToFolder: TextView
    private lateinit var btnSave: LinearLayout
    private lateinit var btnCopyLink: LinearLayout
    private lateinit var btnShare: LinearLayout
    private lateinit var btnRetake: TextView
    private lateinit var btnFinish: TextView
    private lateinit var loadingOverlay: FrameLayout
    private lateinit var tvLoadingMessage: TextView

    // Preview Cards
    private lateinit var cardOriginal: LinearLayout
    private lateinit var ivOriginal: ImageView
    private lateinit var tvOriginalSize: TextView
    private lateinit var btnDownloadOriginal: ImageView

    private lateinit var cardHd: LinearLayout
    private lateinit var ivHd: ImageView
    private lateinit var tvHdSize: TextView
    private lateinit var btnDownloadHd: ImageView

    private lateinit var cardSd: LinearLayout
    private lateinit var ivSd: ImageView
    private lateinit var tvSdSize: TextView
    private lateinit var btnDownloadSd: ImageView

    private lateinit var cardLayout: LinearLayout
    private lateinit var ivLayout: ImageView
    private lateinit var tvLayoutSize: TextView
    private lateinit var btnDownloadLayout: ImageView
    private lateinit var gridLayoutPreview: android.widget.GridLayout
    private val ivLayoutItems = mutableListOf<ImageView>()

    private val layoutComposer = LayoutComposer()
    private var idPhotoId: Int = -1
    private var previewUrl: String? = null
    private var idPhotoJson: String? = null
    private var backgroundColor: String? = null
    private var mattingUrl: String? = null
    private var currentSpec: IdPhotoSpec? = null
    private lateinit var cardPreview: androidx.cardview.widget.CardView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_id_photo_export)

        // 设置状态栏和导航栏颜色与背景一致
        val bgColor = Color.parseColor("#F7F7F7")
        window.statusBarColor = bgColor
        window.navigationBarColor = bgColor
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        // Get data from intent
        idPhotoId = intent.getIntExtra("ID_PHOTO_ID", -1)
        previewUrl = intent.getStringExtra("PREVIEW_URL")
        idPhotoJson = intent.getStringExtra("ID_PHOTO_JSON")
        backgroundColor = intent.getStringExtra("BACKGROUND_COLOR")
        mattingUrl = intent.getStringExtra("MATTING_URL")

        // Parse spec info
        intent.getStringExtra("SPEC_JSON")?.let { specJson ->
            try {
                currentSpec = Gson().fromJson(specJson, IdPhotoSpec::class.java)
            } catch (e: Exception) {
                // Ignore parse error
            }
        }

        initViews()
        setupListeners()
        setupObservers()
        activityPopupRepository = ActivityPopupRepository(this)

        // Initialize ViewModel with id photo id
        val idPhotoFromJson = idPhotoJson?.let {
            try {
                com.google.gson.Gson().fromJson(it, com.example.lumiscan.data.remote.dto.IdPhoto::class.java)
            } catch (e: Exception) {
                null
            }
        }
        if (idPhotoFromJson != null) {
            viewModel.setIdPhoto(idPhotoFromJson)
            if (currentSpec == null) {
                currentSpec = idPhotoFromJson.spec
            }
        } else {
            viewModel.setIdPhotoId(idPhotoId)
        }
        // Check if already saved to gallery
        viewModel.checkSavedStatus(idPhotoId)

        loadPreview()
        updateSpecInfo()
        checkActivityPopups()
    }

    private fun initViews() {
        ivPreview = findViewById(R.id.iv_preview)
        cardPreview = findViewById(R.id.card_preview)
        tvSizeInfo = findViewById(R.id.tv_size_info)
        tvSpecName = findViewById(R.id.tv_spec_name)
        btnEditSpec = findViewById(R.id.btn_edit_spec)
        btnAddToFolder = findViewById(R.id.btn_add_to_folder)
        tvAddToFolder = findViewById(R.id.tv_add_to_folder)
        btnSave = findViewById(R.id.btn_save)
        btnCopyLink = findViewById(R.id.btn_copy_link)
        btnShare = findViewById(R.id.btn_share)
        btnRetake = findViewById(R.id.btn_retake)
        btnFinish = findViewById(R.id.btn_finish)
        loadingOverlay = findViewById(R.id.loading_overlay)
        tvLoadingMessage = findViewById(R.id.tv_loading_message)

        cardOriginal = findViewById(R.id.card_original)
        ivOriginal = findViewById(R.id.iv_original)
        tvOriginalSize = findViewById(R.id.tv_original_size)
        btnDownloadOriginal = findViewById(R.id.btn_download_original)

        cardHd = findViewById(R.id.card_hd)
        ivHd = findViewById(R.id.iv_hd)
        tvHdSize = findViewById(R.id.tv_hd_size)
        btnDownloadHd = findViewById(R.id.btn_download_hd)

        cardSd = findViewById(R.id.card_sd)
        ivSd = findViewById(R.id.iv_sd)
        tvSdSize = findViewById(R.id.tv_sd_size)
        btnDownloadSd = findViewById(R.id.btn_download_sd)

        cardLayout = findViewById(R.id.card_layout)
        ivLayout = findViewById(R.id.iv_layout)
        tvLayoutSize = findViewById(R.id.tv_layout_size)
        btnDownloadLayout = findViewById(R.id.btn_download_layout)
        gridLayoutPreview = findViewById(R.id.grid_layout_preview)
        
        ivLayoutItems.clear()
        ivLayoutItems.add(findViewById(R.id.iv_layout_1))
        ivLayoutItems.add(findViewById(R.id.iv_layout_2))
        ivLayoutItems.add(findViewById(R.id.iv_layout_3))
        ivLayoutItems.add(findViewById(R.id.iv_layout_4))
        ivLayoutItems.add(findViewById(R.id.iv_layout_5))
        ivLayoutItems.add(findViewById(R.id.iv_layout_6))
        ivLayoutItems.add(findViewById(R.id.iv_layout_7))
        ivLayoutItems.add(findViewById(R.id.iv_layout_8))
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }

        // Edit photo name
        btnEditSpec.setOnClickListener {
            showEditNameDialog()
        }

        // Add to certificate folder (证件夹)
        btnAddToFolder.setOnClickListener {
            viewModel.saveToGallery(idPhotoId)
        }

        // Share to WeChat
        btnSave.setOnClickListener {
            checkExportBenefitAndExecute(IdPhotoMembershipDto.BenefitKey.EXPORT_ALL) {
                viewModel.exportAndShareToWeChat(idPhotoId)
            }
        }

        // Copy link
        btnCopyLink.setOnClickListener {
            checkExportBenefitAndExecute(IdPhotoMembershipDto.BenefitKey.EXPORT_ALL) {
                viewModel.copyShareLink(idPhotoId)
            }
        }

        // Share to friends
        btnShare.setOnClickListener {
            checkExportBenefitAndExecute(IdPhotoMembershipDto.BenefitKey.EXPORT_ALL) {
                viewModel.exportAndShare(idPhotoId)
            }
        }

        // Download buttons on each card
        btnDownloadOriginal.setOnClickListener {
            checkExportBenefitAndExecute(IdPhotoMembershipDto.BenefitKey.HD_EXPORT) {
                viewModel.downloadPhoto(idPhotoId, "4k")
            }
        }
        btnDownloadHd.setOnClickListener {
            checkExportBenefitAndExecute(IdPhotoMembershipDto.BenefitKey.HD_EXPORT) {
                viewModel.downloadPhoto(idPhotoId, "hd")
            }
        }
        btnDownloadSd.setOnClickListener {
            checkExportBenefitAndExecute(IdPhotoMembershipDto.BenefitKey.EXPORT_ALL) {
                viewModel.downloadPhoto(idPhotoId, "standard")
            }
        }
        btnDownloadLayout.setOnClickListener {
            checkExportBenefitAndExecute(IdPhotoMembershipDto.BenefitKey.LAYOUT_EXPORT) {
                viewModel.downloadPhoto(idPhotoId, "layout", backgroundColor)
            }
        }

        // Retake photo - go to camera
        btnRetake.setOnClickListener {
            UnifiedCameraActivity.startFromIdPhotoHome(this, CameraMode.ID_PHOTO)
            finish()
        }

        // Go to home
        btnFinish.setOnClickListener {
            goToHome()
        }
    }

    private fun setupObservers() {
        // Observe UI state
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    when (state) {
                        is IdPhotoExportViewModel.UiState.Idle -> hideLoading()
                        is IdPhotoExportViewModel.UiState.Loading -> showLoading(state.message)
                        is IdPhotoExportViewModel.UiState.ExportSuccess -> {
                            hideLoading()
                            onExportSuccess(state.localPath)
                        }
                        is IdPhotoExportViewModel.UiState.Error -> {
                            hideLoading()
                            showError(state.message)
                        }
                    }
                }
            }
        }

        // Observe UI events
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiEvent.collect { event ->
                    when (event) {
                        is IdPhotoExportViewModel.UiEvent.NavigateToLogin -> {
                            startActivity(Intent(this@IdPhotoExportActivity, PhoneLoginActivity::class.java))
                        }
                        is IdPhotoExportViewModel.UiEvent.ShowVipDialog -> {
                            Toast.makeText(this@IdPhotoExportActivity, event.message, Toast.LENGTH_LONG).show()
                            if (supportFragmentManager.findFragmentByTag(VipUpgradeDialog.TAG) == null) {
                                VipUpgradeDialog.newInstance()
                                    .show(supportFragmentManager, VipUpgradeDialog.TAG)
                            }
                        }
                        is IdPhotoExportViewModel.UiEvent.ShowToast -> {
                            Toast.makeText(this@IdPhotoExportActivity, event.message, Toast.LENGTH_SHORT).show()
                        }
                        is IdPhotoExportViewModel.UiEvent.ShareToWeChat -> {
                            shareToWeChat(event.localPath)
                        }
                        is IdPhotoExportViewModel.UiEvent.ShareImage -> {
                            shareImage(event.localPath)
                        }
                    }
                }
            }
        }

        // Observe current id photo for spec info
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.currentIdPhoto.collect { idPhoto ->
                    if (idPhoto != null) {
                        if (currentSpec == null) {
                            currentSpec = idPhoto.spec
                        }
                        loadPreview()
                        updateSpecInfo()
                    }
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.savedToGallery.collect { saved ->
                    updateAddToFolderState(saved)
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.fourKExportSize.collect {
                    updateSpecInfo()
                }
            }
        }

    }

    private fun checkActivityPopups() {
        if (hasCheckedActivityPopup) return
        hasCheckedActivityPopup = true

        lifecycleScope.launch {
            val earliestShowTime = SystemClock.elapsedRealtime() + ACTIVITY_POPUP_CHECK_DELAY_MS
            loadActivityPopups(earliestShowTime)
        }
    }

    private suspend fun loadActivityPopups(earliestShowTime: Long) {
        val repo = activityPopupRepository ?: return
        try {
            val popups = repo.getPopupsToShow(ActivityPopupRepository.POSITION_SHARE)
            android.util.Log.d("IdPhotoExportActivity", "yyy ActivityPopup/load fetched: count=${popups.size}, ids=${popups.joinToString { it.id.toString() }}")
            val popupToShow = ShareActivityPopupHelper.findEligiblePopup(popups)
            android.util.Log.d("IdPhotoExportActivity", "yyy ActivityPopup/load selected: popupId=${popupToShow?.id}")
            if (popupToShow != null && !isFinishing && !isDestroyed) {
                ShareActivityPopupHelper.awaitEarliestShowTime(earliestShowTime)
                ShareActivityPopupHelper.showSharePopup(this, popupToShow, repo)
            } else {
                android.util.Log.d(
                    "IdPhotoExportActivity",
                    "yyy ActivityPopup/load not shown: popupId=${popupToShow?.id}, isFinishing=$isFinishing, isDestroyed=$isDestroyed"
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("IdPhotoExportActivity", "加载证件照导出页活动弹窗失败", e)
        }
    }

    private fun checkExportBenefitAndExecute(
        benefitKey: IdPhotoMembershipDto.BenefitKey,
        action: () -> Unit
    ) {
        if (idPhotoId <= 0) {
            Toast.makeText(this, "无效的证件照", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            IdPhotoMembershipManager.checkAndExecute(
                context = this@IdPhotoExportActivity,
                photoId = idPhotoId,
                benefitKey = benefitKey,
                onAllowed = {
                    action()
                },
                onPaywall = {
                    if (supportFragmentManager.findFragmentByTag(VipUpgradeDialog.TAG) == null) {
                        VipUpgradeDialog.newInstance()
                            .show(supportFragmentManager, VipUpgradeDialog.TAG)
                    }
                }
            )
        }
    }

    private fun loadPreview() {
        val current = viewModel.currentIdPhoto.value
        val mattingBaseMode = isMattingBaseMode()
        val resolvedBackgroundColor = backgroundColor ?: current?.backgroundColor
        if (!resolvedBackgroundColor.isNullOrBlank()) {
            runCatching {
                cardPreview.setCardBackgroundColor(android.graphics.Color.parseColor(resolvedBackgroundColor))
                ivPreview.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                
                val bgColorInt = android.graphics.Color.parseColor(resolvedBackgroundColor)
                ivOriginal.setBackgroundColor(bgColorInt)
                ivHd.setBackgroundColor(bgColorInt)
                ivSd.setBackgroundColor(bgColorInt)
                ivLayoutItems.forEach { it.setBackgroundColor(bgColorInt) }
            }
        }
        val candidates = buildPreviewCandidates(current)
        loadPreviewWithCandidates(candidates)

        // Load 4 grid previews
        val standardUrl = resolveStandardPreviewUrl(current, mattingBaseMode)
        loadGridPreview(ivOriginal, standardUrl)
        loadGridPreview(ivHd, standardUrl)
        loadGridPreview(ivSd, standardUrl)

        // 排版照：本地合成排版图
        gridLayoutPreview.visibility = View.GONE
        ivLayout.visibility = View.VISIBLE
        generateLocalLayoutPreview(standardUrl)
    }

    private fun loadGridPreview(imageView: ImageView, url: String?) {
        if (!url.isNullOrBlank()) {
            OssImageLoader.load(this, url, imageView)
        } else {
            imageView.setImageResource(R.drawable.bg_gray_rounded)
        }
    }

    /**
     * 本地合成排版照预览
     */
    private fun generateLocalLayoutPreview(photoUrl: String?) {
        if (photoUrl.isNullOrBlank()) {
            ivLayout.setImageResource(R.drawable.bg_gray_rounded)
            return
        }
        val bgColor = backgroundColor ?: viewModel.currentIdPhoto.value?.backgroundColor
        lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    val ossManager = com.example.lumiscan.core.manager.OSSManager.getInstance(this@IdPhotoExportActivity)
                    val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(photoUrl) ?: photoUrl
                    Glide.with(applicationContext)
                        .asBitmap()
                        .load(signedUrl)
                        .submit()
                        .get()
                }
                val layoutBitmap = layoutComposer.compose(bitmap, bgColor)
                ivLayout.setImageBitmap(layoutBitmap)
            } catch (e: Exception) {
                android.util.Log.w("IdPhotoExportActivity", "Local layout compose failed", e)
                ivLayout.setImageResource(R.drawable.bg_gray_rounded)
            }
        }
    }

    private fun buildPreviewCandidates(idPhoto: com.example.lumiscan.data.remote.dto.IdPhoto?): List<String> {
        val candidates = mutableListOf<String>()
        fun append(url: String?) {
            val value = url?.trim()
            if (!value.isNullOrBlank() && !candidates.contains(value)) {
                candidates.add(value)
            }
        }
        if (isMattingBaseMode()) {
            append(mattingUrl ?: idPhoto?.mattingUrl)
        }
        append(idPhoto?.clothesUrl)
        append(idPhoto?.processedUrl)
        append(mattingUrl ?: idPhoto?.mattingUrl)
        append(idPhoto?.exportUrls?.standard)
        append(idPhoto?.originalUrl)
        append(previewUrl)
        return candidates
    }

    private fun resolveStandardPreviewUrl(
        idPhoto: com.example.lumiscan.data.remote.dto.IdPhoto?,
        mattingBaseMode: Boolean
    ): String? {
        val mattingPreviewUrl = (mattingUrl ?: idPhoto?.mattingUrl)?.trim()?.takeIf { it.isNotEmpty() }
        if (mattingBaseMode && !mattingPreviewUrl.isNullOrBlank()) {
            return mattingPreviewUrl
        }
        return idPhoto?.processedUrl
            ?: idPhoto?.exportUrls?.standard
            ?: mattingPreviewUrl
            ?: idPhoto?.originalUrl
            ?: previewUrl
    }

    private fun isMattingBaseMode(): Boolean {
        return idPhotoId > 0 &&
            repository.getEditPreviewMode(idPhotoId) == IdPhotoRepository.EditPreviewMode.MATTING
    }

    private fun loadPreviewWithCandidates(candidates: List<String>) {
        if (candidates.isEmpty()) {
            ivPreview.setImageResource(R.drawable.bg_gray_rounded)
            return
        }
        fun loadAt(index: Int) {
            if (index >= candidates.size) {
                ivPreview.setImageResource(R.drawable.bg_gray_rounded)
                return
            }
            val url = candidates[index]
            val cacheKey = "export_preview|$idPhotoId|$index|${url.hashCode()}"
            OssImageLoader.loadWithResult(
                context = this,
                imageUrl = url,
                imageView = ivPreview,
                placeholder = R.drawable.bg_gray_rounded,
                cacheKey = cacheKey
            ) { success ->
                if (!success) {
                    loadAt(index + 1)
                }
            }
        }
        loadAt(0)
    }

    private fun updateSpecInfo() {
        val current = viewModel.currentIdPhoto.value
        val resolvedBgColor = backgroundColor ?: current?.backgroundColor

        // Update background color name
        val bgColorName = resolveBgColorName(resolvedBgColor)

        // Calculate and set ImageView widths to match aspect ratio
        currentSpec?.let { spec ->
            if (spec.widthPx > 0 && spec.heightPx > 0) {
                val ratio = spec.widthPx.toFloat() / spec.heightPx.toFloat()
                // The height is 140dp in layout
                val heightInPx = android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_DIP, 140f, resources.displayMetrics
                ).toInt()
                val widthInPx = (heightInPx * ratio).toInt()

                arrayOf(ivOriginal, ivHd, ivSd).forEach { iv ->
                    val params = iv.layoutParams
                    params.width = widthInPx
                    iv.layoutParams = params
                }
            }
        }

        // Use real spec info if available
        currentSpec?.let { spec ->
            tvSizeInfo.text = "${spec.widthPx}x${spec.heightPx}px  |  $bgColorName"
            val customName = viewModel.getCustomName(idPhotoId)
            tvSpecName.text = customName ?: spec.name

            // Update grid cards text with "像素 | 存储大小" format
            tvOriginalSize.text = buildFourKSizeText(spec.widthPx, spec.heightPx)

            val hdWidth = spec.widthPx * 2
            val hdHeight = spec.heightPx * 2
            val hdSize = estimateFileSize(hdWidth, hdHeight)
            tvHdSize.text = "${hdWidth}x${hdHeight}px  |  $hdSize"

            val sdSize = estimateFileSize(spec.widthPx, spec.heightPx, quality = 0.6f)
            tvSdSize.text = "${spec.widthPx}x${spec.heightPx}px  |  $sdSize"
        } ?: run {
            tvSizeInfo.text = "295x413px  |  $bgColorName"
            val customName = viewModel.getCustomName(idPhotoId)
            tvSpecName.text = customName ?: "一寸照证件照-电子版"

            tvOriginalSize.text = buildFourKSizeText(295, 413)
            tvHdSize.text = "590x826px  |  ${estimateFileSize(590, 826)}"
            tvSdSize.text = "295x413px  |  ${estimateFileSize(295, 413, quality = 0.6f)}"
        }

        // Layout card: show layout style
        tvLayoutSize.text = "6寸  |  2排4列"
    }

    private fun buildFourKSizeText(defaultWidthPx: Int, defaultHeightPx: Int): String {
        val exportSize = viewModel.fourKExportSize.value
        val width = exportSize?.width?.takeIf { it > 0 } ?: defaultWidthPx * 4
        val height = exportSize?.height?.takeIf { it > 0 } ?: defaultHeightPx * 4
        val fileSizeText = exportSize?.kb?.takeIf { it > 0 }?.let { formatFileSizeFromKb(it) }
            ?: estimateFileSize(width, height)
        return "${width}x${height}px  |  $fileSizeText"
    }

    private fun formatFileSizeFromKb(kb: Int): String {
        return if (kb >= 1024) {
            "${kb / 1024}MB"
        } else {
            "${kb}KB"
        }
    }

    private fun estimateFileSize(widthPx: Int, heightPx: Int, quality: Float = 1f): String {
        val pixels = widthPx.toLong() * heightPx.toLong()
        val bytesPerPixel = 0.4f * quality
        val bytes = (pixels * bytesPerPixel).toLong()
        return when {
            bytes >= 1024 * 1024 -> "${bytes / (1024 * 1024)}MB"
            bytes >= 1024 -> "${bytes / 1024}KB"
            else -> "${bytes}B"
        }
    }

    private fun resolveBgColorName(color: String?): String {
        if (color.isNullOrBlank()) return "白底"
        val normalized = color.trim().uppercase()
        return when (normalized) {
            "#FFFFFF" -> "白底"
            "#FF0000", "#E60000" -> "红底"
            "#0000FF", "#0000E6" -> "蓝底"
            else -> "自定义底色($normalized)"
        }
    }

    private fun showEditNameDialog() {
        val currentName = tvSpecName.text.toString()
        val editText = android.widget.EditText(this).apply {
            setText(currentName)
            setSelection(currentName.length)
            hint = "请输入证件照名称"
            setPadding(48, 32, 48, 32)
        }

        android.app.AlertDialog.Builder(this)
            .setTitle("编辑名称")
            .setView(editText)
            .setPositiveButton("确定") { _, _ ->
                val newName = editText.text.toString().trim()
                if (newName.isNotEmpty()) {
                    viewModel.renamePhoto(idPhotoId, newName)
                    tvSpecName.text = newName
                    Toast.makeText(this, "名称已更新", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateAddToFolderState(saved: Boolean) {
        if (saved) {
            tvAddToFolder.text = "已保存到证件夹"
            btnAddToFolder.isEnabled = false
            btnAddToFolder.alpha = 0.7f
        } else {
            tvAddToFolder.text = "添加证件照至证件夹"
            btnAddToFolder.isEnabled = true
            btnAddToFolder.alpha = 1f
        }
    }

    private fun showLoading(message: String) {
        tvLoadingMessage.text = message
        loadingOverlay.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        loadingOverlay.visibility = View.GONE
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        viewModel.clearError()
    }

    private fun onExportSuccess(localPath: String) {
        Toast.makeText(this, "保存成功", Toast.LENGTH_SHORT).show()
    }

    private fun shareToWeChat(localPath: String) {
        if (!WeChatShareHelper.isWeChatInstalled(this)) {
            Toast.makeText(this, getString(R.string.export_wechat_not_installed), Toast.LENGTH_SHORT).show()
            return
        }
        showWeChatShareDialog(localPath)
    }

    private fun showWeChatShareDialog(localPath: String) {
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
                performWeChatShare(localPath, target)
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun performWeChatShare(localPath: String, target: Int) {
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(localPath)
            }

            if (bitmap == null) {
                Toast.makeText(this@IdPhotoExportActivity, getString(R.string.export_share_failed), Toast.LENGTH_SHORT).show()
                return@launch
            }

            val success = try {
                WeChatShareHelper.shareImage(
                    context = this@IdPhotoExportActivity,
                    bitmap = bitmap,
                    target = target
                )
            } finally {
                bitmap.recycle()
            }

            if (!success) {
                Toast.makeText(this@IdPhotoExportActivity, getString(R.string.export_share_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun shareImage(localPath: String) {
        try {
            val file = File(localPath)
            val uri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                file
            )

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            startActivity(Intent.createChooser(shareIntent, "分享证件照"))
        } catch (e: Exception) {
            Toast.makeText(this, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun goToHome() {
        MainActivity.start(
            context = this,
            tabIndex = MainActivity.TAB_HOME,
            clearTask = true
        )
    }
}
