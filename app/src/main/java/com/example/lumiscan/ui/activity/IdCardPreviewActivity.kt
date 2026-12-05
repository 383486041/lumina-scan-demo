package com.example.lumiscan.ui.activity

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.example.lumiscan.R
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.IdCardEntity
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.data.repository.IdCardRepository
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.sync.DownloadManager
import com.example.lumiscan.databinding.ActivityIdCardPreviewBinding
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.data.repository.ActivityPopupRepository
import com.example.lumiscan.ui.dialog.IdCardExportBottomSheetDialog
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.ui.dialog.ShareActivityPopupHelper
import com.example.lumiscan.core.export.PdfExporter
import com.example.lumiscan.core.export.PdfExportOptions
import com.example.lumiscan.core.export.PaperSize
import com.example.lumiscan.core.scan.GlareReducer
import kotlinx.coroutines.launch
import java.io.File
import java.io.OutputStream

/**
 * 证件预览页面
 * 支持查看、保存相册、导出
 */
class IdCardPreviewActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DOCUMENT_ID = "extra_document_id"
        const val EXTRA_TITLE = "extra_title"
        private const val ACTIVITY_POPUP_CHECK_DELAY_MS = 1000L

        fun start(context: Context, documentId: String, title: String) {
            val intent = Intent(context, IdCardPreviewActivity::class.java)
            intent.putExtra(EXTRA_DOCUMENT_ID, documentId)
            intent.putExtra(EXTRA_TITLE, title)
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityIdCardPreviewBinding
    private lateinit var idCardRepository: IdCardRepository
    private lateinit var documentRepository: DocumentRepository
    private val pageDao by lazy { AppDatabase.getDatabase(this).pageDao() }
    private val downloadManager by lazy { DownloadManager(this) }
    private var documentId: String = ""
    private var currentIdCard: IdCardEntity? = null
    private var currentCloudDocument: Document? = null // 云端证件文档
    private var activityPopupRepository: ActivityPopupRepository? = null
    private var hasCheckedActivityPopup = false

    private var allImagePaths: List<String> = emptyList()
    private var currentTab: TabType = TabType.ALL

    // 当前显示的图片列表（用于滑动时同步Tab）
    private var currentDisplayPaths: List<String> = emptyList()

    private enum class TabType {
        ALL, FRONT, BACK
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityIdCardPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID) ?: ""
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "证件预览"

        if (documentId.isEmpty()) {
            Toast.makeText(this, "无效的文档ID", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        idCardRepository = IdCardRepository.getInstance(this)
        documentRepository = DocumentRepository(this)
        activityPopupRepository = ActivityPopupRepository(this)

        setupViews()
        checkActivityPopups()
        loadIdCard()
    }

    private fun checkActivityPopups() {
        if (hasCheckedActivityPopup) {
            android.util.Log.d("IdCardPreviewActivity", "yyy ActivityPopup/check skipped: hasCheckedActivityPopup=true")
            return
        }
        if (SessionManager.isVip(this)) {
            android.util.Log.d("IdCardPreviewActivity", "yyy ActivityPopup/check skipped: isVip=true")
            return
        }
        hasCheckedActivityPopup = true
        android.util.Log.d(
            "IdCardPreviewActivity",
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
            android.util.Log.d("IdCardPreviewActivity", "yyy ActivityPopup/load fetched: count=${popups.size}, ids=${popups.joinToString { it.id.toString() }}")
            val popupToShow = ShareActivityPopupHelper.findEligiblePopup(popups)
            android.util.Log.d("IdCardPreviewActivity", "yyy ActivityPopup/load selected: popupId=${popupToShow?.id}")
            if (popupToShow != null && !isFinishing && !isDestroyed) {
                ShareActivityPopupHelper.awaitEarliestShowTime(earliestShowTime)
                ShareActivityPopupHelper.showSharePopup(this, popupToShow, repo)
            } else {
                android.util.Log.d(
                    "IdCardPreviewActivity",
                    "yyy ActivityPopup/load not shown: popupId=${popupToShow?.id}, isFinishing=$isFinishing, isDestroyed=$isDestroyed"
                )
            }
        } catch (e: Exception) {
            android.util.Log.e("IdCardPreviewActivity", "加载证件扫描完成页活动弹窗失败", e)
        }
    }

    private fun setupViews() {
        binding.btnClose.setOnClickListener {
            finish()
        }

        binding.btnSaveAlbum.setOnClickListener {
            if (!SessionManager.isLoggedIn(this)) {
                showLoginDialog {
                    saveToAlbumWithQuotaCheck()
                }
                return@setOnClickListener
            }
            saveToAlbumWithQuotaCheck()
        }

        binding.btnExport.setOnClickListener {
            if (!SessionManager.isLoggedIn(this)) {
                showLoginDialog {
                    exportDocument()
                }
                return@setOnClickListener
            }
            exportDocument()
        }

        // Tab点击事件
        binding.tabFront.setOnClickListener { selectTab(TabType.FRONT) }
        binding.tabBack.setOnClickListener { selectTab(TabType.BACK) }
        binding.tabAll.setOnClickListener { selectTab(TabType.ALL) }

        // ViewPager页面切换监听
        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                updatePageIndicator(position)
                // 滑动时根据当前位置更新Tab选中状态
                syncTabWithPage(position)
            }
        })

        // 设置ViewPager2内部RecyclerView的clip属性，允许阴影超出显示
        val recyclerView = binding.viewPager.getChildAt(0) as? RecyclerView
        recyclerView?.apply {
            clipChildren = false
            clipToPadding = false
        }

        // 初始化加载动画
        setupLoadingAnimation()
    }

    /**
     * 初始化加载动画（使用 loading.gif）
     */
    private fun setupLoadingAnimation() {
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(binding.ivLoading)
    }

    private fun navigateBackToMain() {
        val intent = Intent(this, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
        finish()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        super.onBackPressed()
    }

    private fun loadIdCard() {
        showLoading("加载中...")
        lifecycleScope.launch {
            try {
                // 1. 先尝试从本地 IdCardRepository 加载（本地创建的证件）
                val idCard = idCardRepository.getById(documentId)
                if (idCard != null) {
                    currentIdCard = idCard
                    allImagePaths = idCard.getImagePathList()
                    setupTabsAndDisplay()
                    return@launch
                }

                // 2. 如果本地找不到，尝试从 DocumentRepository 加载（云端同步的证件）
                val cloudDocument = documentRepository.getDocument(documentId)
                if (cloudDocument != null) {
                    currentCloudDocument = cloudDocument

                    // 优化：从数据库获取已下载的本地图片路径
                    allImagePaths = getLocalImagePaths(documentId, cloudDocument)

                    if (allImagePaths.isNotEmpty()) {
                        setupTabsAndDisplay()
                    } else {
                        Toast.makeText(this@IdCardPreviewActivity, "证件文档没有图片", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                // 3. 都找不到
                Toast.makeText(this@IdCardPreviewActivity, "证件文档不存在", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this@IdCardPreviewActivity, "错误: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                hideLoading()
            }
        }
    }

    private fun showLoading(hint: String) {
        binding.layoutLoading.visibility = View.VISIBLE
        binding.tvLoadingHint.text = hint
    }

    private fun hideLoading() {
        binding.layoutLoading.visibility = View.GONE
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
     * 获取本地图片路径，优先使用已下载的本地缓存
     * 如果本地没有，会同步下载后返回本地路径
     */
    private suspend fun getLocalImagePaths(documentId: String, cloudDocument: Document): List<String> {
        // 从数据库获取页面实体（包含下载状态和本地路径）
        val pageEntities = pageDao.getPagesByDocumentOnce(documentId)

        // 检查是否需要下载
        val needsDownload = pageEntities.isEmpty() || pageEntities.any { page ->
            page.imagePath.startsWith("http", ignoreCase = true) ||
            (!File(page.imagePath).exists())
        }

        if (needsDownload) {
            // 更新loading提示为下载状态
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                showLoading("正在从云端下载...")
            }
            // 同步等待下载完成（而不是后台异步下载）
            android.util.Log.d("IdCardPreview", "图片需要下载，开始同步下载...")
            downloadManager.downloadDocumentImages(documentId)

            // 下载后重新从数据库获取更新后的路径
            val updatedPages = pageDao.getPagesByDocumentOnce(documentId)
            if (updatedPages.isNotEmpty()) {
                return updatedPages
                    .sortedBy { it.order }
                    .map { page ->
                        // 优先使用本地路径
                        if (!page.imagePath.startsWith("http", ignoreCase = true) &&
                            File(page.imagePath).exists()) {
                            page.imagePath
                        } else {
                            // 降级使用远程URL（Glide可以直接加载）
                            android.util.Log.d("IdCardPreview", "下载后仍使用远程URL: ${page.thumbPath ?: page.imagePath}")
                            page.thumbPath ?: page.imagePath
                        }
                    }
            }
        }

        // 如果数据库中有页面数据，使用已下载的本地路径
        if (pageEntities.isNotEmpty()) {
            return pageEntities
                .sortedBy { it.order }
                .map { page ->
                    // 优先使用本地已下载的路径
                    if (!page.imagePath.startsWith("http", ignoreCase = true) &&
                        File(page.imagePath).exists()) {
                        android.util.Log.d("IdCardPreview", "使用本地缓存: ${page.imagePath}")
                        page.imagePath
                    } else {
                        // 本地文件不存在，使用远程URL（Glide可以直接加载）
                        android.util.Log.d("IdCardPreview", "使用远程URL: ${page.thumbPath ?: page.imagePath}")
                        page.thumbPath ?: page.imagePath
                    }
                }
        }

        // 降级方案：使用 Document 中的路径（云端URL）
        android.util.Log.d("IdCardPreview", "降级使用Document中的云端路径")
        val pagesUrls = cloudDocument.pages
            .sortedBy { it.order }
            .map { page ->
                page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
            }

        // 如果 pages 为空，尝试使用 thumbnailUrl（来自 API 的 coverImage）
        if (pagesUrls.isEmpty() && !cloudDocument.thumbnailUrl.isNullOrBlank()) {
            android.util.Log.d("IdCardPreview", "使用 thumbnailUrl 作为图片: ${cloudDocument.thumbnailUrl}")
            return listOf(cloudDocument.thumbnailUrl!!)
        }

        return pagesUrls
    }

    private fun setupTabsAndDisplay() {
        if (allImagePaths.isEmpty()) {
            Toast.makeText(this, "证件没有图片", Toast.LENGTH_SHORT).show()
            return
        }

        // 判断是否有拼接图（身份证有3张图：正面、反面、拼接）
        val hasMergedImage = allImagePaths.size >= 3

        if (allImagePaths.size == 1) {
            // 只有一页，隐藏Tab栏，直接用ViewPager显示
            binding.layoutTabContainer.visibility = View.GONE
            binding.viewPager.visibility = View.VISIBLE
            binding.scrollViewAll.visibility = View.GONE

            currentTab = TabType.ALL
            currentDisplayPaths = allImagePaths
            displayImages(allImagePaths)
        } else if (hasMergedImage) {
            // 有拼接图，显示"全部""正面""反面"选项
            binding.layoutTabContainer.visibility = View.VISIBLE
            binding.tabAll.visibility = View.VISIBLE
            binding.tabFront.visibility = View.VISIBLE
            binding.tabBack.visibility = View.VISIBLE

            // 默认选中"全部"，上下显示正反面
            currentTab = TabType.ALL
            selectTab(TabType.ALL)
        } else {
            // 只有正面和反面，没有拼接图（size == 2）
            // 显示"全部""正面""反面"选项
            binding.layoutTabContainer.visibility = View.VISIBLE
            binding.tabAll.visibility = View.VISIBLE
            binding.tabFront.visibility = View.VISIBLE
            binding.tabBack.visibility = View.VISIBLE

            // 默认选中"全部"，上下显示正反面
            currentTab = TabType.ALL
            selectTab(TabType.ALL)
        }
    }

    private fun selectTab(tab: TabType) {
        currentTab = tab

        // 更新Tab样式
        updateTabStyles(tab)

        // 图片顺序：[正面, 反面, 拼接图]
        // 根据Tab显示对应图片
        when (tab) {
            TabType.ALL -> {
                // "全部"显示正反面两张（上下排列，不分页）
                binding.viewPager.visibility = View.GONE
                binding.tvPageIndicator.visibility = View.GONE
                binding.scrollViewAll.visibility = View.VISIBLE

                if (allImagePaths.size >= 2) {
                    currentDisplayPaths = listOf(allImagePaths[0], allImagePaths[1])
                    displayAllImagesVertically(allImagePaths[0], allImagePaths[1])
                } else if (allImagePaths.isNotEmpty()) {
                    currentDisplayPaths = listOf(allImagePaths[0])
                    displayAllImagesVertically(allImagePaths[0], null)
                }
            }
            TabType.FRONT -> {
                binding.viewPager.visibility = View.VISIBLE
                binding.scrollViewAll.visibility = View.GONE
                val imagesToDisplay = listOf(allImagePaths[0])
                displayImages(imagesToDisplay)
            }
            TabType.BACK -> {
                binding.viewPager.visibility = View.VISIBLE
                binding.scrollViewAll.visibility = View.GONE
                val imagesToDisplay = if (allImagePaths.size >= 2) {
                    listOf(allImagePaths[1])
                } else {
                    emptyList()
                }
                if (imagesToDisplay.isNotEmpty()) {
                    displayImages(imagesToDisplay)
                }
            }
        }
    }

    /**
     * 在"全部"TAB下，上下排列显示正反面图片
     * 如果超出可用空间则等比例缩小
     */
    private fun displayAllImagesVertically(frontPath: String, backPath: String?) {
        // 获取可用空间的尺寸
        binding.scrollViewAll.post {
            val displayMetrics = resources.displayMetrics
            val screenWidth = displayMetrics.widthPixels
            val padding = dp2px(32f) // 16dp * 2
            val maxWidth = screenWidth - padding

            // 计算可用高度（ScrollView的高度减去padding和间距）
            val availableHeight = binding.scrollViewAll.height - dp2px(48f) // 16dp * 2 padding + 16dp 间距
            val maxSingleImageHeight = (availableHeight - dp2px(16f)) / 2 // 两张图片平分高度，中间留16dp间距

            // 加载正面图片
            loadAllViewImage(frontPath, binding.cardFront, binding.ivFrontImage,
                binding.layoutFrontLoading, binding.ivFrontLoading, maxWidth, maxSingleImageHeight)

            // 加载反面图片
            if (backPath != null) {
                binding.cardBack.visibility = View.VISIBLE
                loadAllViewImage(backPath, binding.cardBack, binding.ivBackImage,
                    binding.layoutBackLoading, binding.ivBackLoading, maxWidth, maxSingleImageHeight)
            } else {
                binding.cardBack.visibility = View.GONE
            }
        }
    }

    /**
     * 加载"全部"视图中的单张图片
     */
    private fun loadAllViewImage(
        imagePath: String,
        cardView: View,
        imageView: ImageView,
        loadingLayout: View,
        loadingImageView: ImageView,
        maxWidth: Int,
        maxHeight: Int
    ) {
        // 显示加载动画
        loadingLayout.visibility = View.VISIBLE
        cardView.visibility = View.INVISIBLE
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(loadingImageView)

        // 如果是OSS URL，需要签名后加载
        if (imagePath.startsWith("http", ignoreCase = true)) {
            lifecycleScope.launch {
                try {
                    val ossManager = OSSManager.getInstance(this@IdCardPreviewActivity)
                    val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(imagePath)
                    loadBitmapAndResize(signedUrl, cardView, imageView, loadingLayout, maxWidth, maxHeight)
                } catch (e: Exception) {
                    android.util.Log.e("IdCardPreview", "签名URL失败: ${e.message}")
                    loadingLayout.visibility = View.GONE
                    cardView.visibility = View.VISIBLE
                    imageView.setImageResource(R.drawable.ic_image_placeholder)
                }
            }
        } else {
            loadBitmapAndResize(imagePath, cardView, imageView, loadingLayout, maxWidth, maxHeight)
        }
    }

    /**
     * 加载图片并根据可用空间等比例调整尺寸
     */
    private fun loadBitmapAndResize(
        imagePath: String,
        cardView: View,
        imageView: ImageView,
        loadingLayout: View,
        maxWidth: Int,
        maxHeight: Int
    ) {
        Glide.with(this)
            .asBitmap()
            .load(imagePath)
            .into(object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    loadingLayout.visibility = View.GONE
                    cardView.visibility = View.VISIBLE

                    // 根据图片实际尺寸计算最佳显示尺寸
                    val imgWidth = resource.width
                    val imgHeight = resource.height
                    val imgRatio = imgWidth.toFloat() / imgHeight.toFloat()

                    var targetWidth: Int
                    var targetHeight: Int

                    // 根据宽高比计算目标尺寸，保持图片比例
                    if (imgRatio > maxWidth.toFloat() / maxHeight.toFloat()) {
                        // 图片更宽，以宽度为基准
                        targetWidth = maxWidth
                        targetHeight = (maxWidth / imgRatio).toInt()
                    } else {
                        // 图片更高，以高度为基准
                        targetHeight = maxHeight
                        targetWidth = (maxHeight * imgRatio).toInt()
                    }

                    // 确保不超过最大值
                    if (targetWidth > maxWidth) {
                        targetWidth = maxWidth
                        targetHeight = (targetWidth / imgRatio).toInt()
                    }
                    if (targetHeight > maxHeight) {
                        targetHeight = maxHeight
                        targetWidth = (targetHeight * imgRatio).toInt()
                    }

                    // 设置CardView尺寸
                    val layoutParams = cardView.layoutParams
                    layoutParams.width = targetWidth
                    layoutParams.height = targetHeight
                    cardView.layoutParams = layoutParams

                    // 设置图片
                    imageView.setImageBitmap(resource)
                }

                override fun onLoadCleared(placeholder: Drawable?) {
                    imageView.setImageDrawable(placeholder)
                }

                override fun onLoadFailed(errorDrawable: Drawable?) {
                    loadingLayout.visibility = View.GONE
                    cardView.visibility = View.VISIBLE
                    imageView.setImageResource(R.drawable.ic_image_placeholder)
                }
            })
    }

    /**
     * 滑动页面时同步Tab选中状态
     */
    private fun syncTabWithPage(position: Int) {
        if (currentDisplayPaths.isEmpty()) return

        if (currentTab == TabType.ALL) return

        val currentImagePath = currentDisplayPaths.getOrNull(position) ?: return

        // 根据当前显示的图片判断应该选中哪个Tab
        val targetTab = when {
            allImagePaths.size >= 3 && currentImagePath == allImagePaths[2] -> TabType.ALL
            currentImagePath == allImagePaths[0] -> TabType.FRONT
            allImagePaths.size >= 2 && currentImagePath == allImagePaths[1] -> TabType.BACK
            else -> currentTab
        }

        if (targetTab != currentTab) {
            currentTab = targetTab
            updateTabStyles(targetTab)
        }
    }

    private fun updateTabStyles(selectedTab: TabType) {
        // 重置所有Tab样式
        binding.tabFront.background = null
        binding.tabFront.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        binding.tabBack.background = null
        binding.tabBack.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        binding.tabAll.background = null
        binding.tabAll.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))

        // 设置选中Tab样式
        when (selectedTab) {
            TabType.FRONT -> {
                binding.tabFront.background = ContextCompat.getDrawable(this, R.drawable.bg_id_tab_selected)
                binding.tabFront.setTextColor(ContextCompat.getColor(this, R.color.white))
            }
            TabType.BACK -> {
                binding.tabBack.background = ContextCompat.getDrawable(this, R.drawable.bg_id_tab_selected)
                binding.tabBack.setTextColor(ContextCompat.getColor(this, R.color.white))
            }
            TabType.ALL -> {
                binding.tabAll.background = ContextCompat.getDrawable(this, R.drawable.bg_id_tab_selected)
                binding.tabAll.setTextColor(ContextCompat.getColor(this, R.color.white))
            }
        }
    }

    private fun displayImages(imagePaths: List<String>) {
        currentDisplayPaths = imagePaths
        binding.viewPager.adapter = IdCardImageAdapter(imagePaths)

        // 更新页面指示器
        if (imagePaths.size > 1) {
            binding.tvPageIndicator.visibility = View.VISIBLE
            updatePageIndicator(0)
        } else {
            binding.tvPageIndicator.visibility = View.GONE
        }
    }

    private fun updatePageIndicator(position: Int) {
        val adapter = binding.viewPager.adapter as? IdCardImageAdapter ?: return
        val total = adapter.itemCount
        if (total > 1) {
            binding.tvPageIndicator.text = "${position + 1}/$total"
        }
    }

    private fun dp2px(dp: Float): Int {
        return (dp * resources.displayMetrics.density + 0.5f).toInt()
    }

    private fun checkPermissionAndSaveToAlbum() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    1001
                )
                return
            }
        }
        saveToAlbum()
    }

    private fun saveToAlbumWithQuotaCheck() {
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@IdCardPreviewActivity,
                featureKey = FeatureKey.DOCUMENT_SCAN,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    checkPermissionAndSaveToAlbum()
                }
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            saveToAlbum()
        }
    }

    /**
     * 使用 Glide 在协程中同步加载 Bitmap
     */
    private suspend fun loadBitmapFromPath(path: String): Bitmap? {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                Glide.with(this@IdCardPreviewActivity)
                    .asBitmap()
                    .load(path)
                    .submit()
                    .get()
            } catch (e: Exception) {
                android.util.Log.e("IdCardPreview", "同步加载图片失败: ${e.message}")
                null
            }
        }
    }

    /**
     * 使用 Glide 在协程中同步加载 Bitmap（自动处理 OSS URL 签名）
     */
    private suspend fun loadBitmapWithAutoSign(imagePath: String): Bitmap? {
        val path = if (imagePath.startsWith("http", ignoreCase = true)) {
            try {
                val ossManager = OSSManager.getInstance(this@IdCardPreviewActivity)
                ossManager.generateSignedUrlWithAutoRefresh(imagePath)
            } catch (e: Exception) {
                imagePath
            }
        } else {
            imagePath
        }
        return loadBitmapFromPath(path)
    }

    /**
     * 将正反面两张图片合成为一张图片
     * 白色背景，上方正面，下方反面，中间有间距
     */
    private fun createCompositeIdCardBitmap(frontBitmap: Bitmap, backBitmap: Bitmap): Bitmap {
        val cardWidth = maxOf(frontBitmap.width, backBitmap.width)

        // 模拟 A4 纸张效果：证件宽度约占画布宽度的 50%，画布为 A4 竖向比例(210:297)
        val canvasWidth = (cardWidth * 2.0f).toInt()
        val canvasHeight = (canvasWidth * 297.0f / 210.0f).toInt()

        // 等比缩放到统一宽度
        val scaledFront = if (frontBitmap.width != cardWidth) {
            val scale = cardWidth.toFloat() / frontBitmap.width
            Bitmap.createScaledBitmap(frontBitmap, cardWidth, (frontBitmap.height * scale).toInt(), true)
        } else {
            frontBitmap
        }

        val scaledBack = if (backBitmap.width != cardWidth) {
            val scale = cardWidth.toFloat() / backBitmap.width
            Bitmap.createScaledBitmap(backBitmap, cardWidth, (backBitmap.height * scale).toInt(), true)
        } else {
            backBitmap
        }

        // 正反面之间的间距
        val gap = (cardWidth * 0.25f).toInt()
        val totalCardsHeight = scaledFront.height + gap + scaledBack.height

        // 水平和垂直居中
        val cardLeft = (canvasWidth - cardWidth) / 2f
        val startY = (canvasHeight - totalCardsHeight) / 2f

        // 对正反面图片进行反光消除增强
        val enhancedFront = GlareReducer.enhance(scaledFront)
        val enhancedBack = GlareReducer.enhance(scaledBack)

        val compositeBitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(compositeBitmap)
        canvas.drawColor(Color.WHITE)

        // 绘制正面
        canvas.drawBitmap(enhancedFront, cardLeft, startY, null)

        // 绘制反面
        val backTop = startY + enhancedFront.height + gap
        canvas.drawBitmap(enhancedBack, cardLeft, backTop, null)

        // 回收增强后的临时 Bitmap（如果与原图不同）
        if (enhancedFront !== scaledFront) enhancedFront.recycle()
        if (enhancedBack !== scaledBack) enhancedBack.recycle()

        return compositeBitmap
    }

    /**
     * 将单张证件图片放到 A4 比例白色画布上居中显示
     * 效果与正反面合成保持一致：证件宽度约占画布 50%
     */
    private fun createSingleCardBitmap(cardBitmap: Bitmap): Bitmap {
        val cardWidth = cardBitmap.width

        // 与双页合成相同的画布比例
        val canvasWidth = (cardWidth * 2.0f).toInt()
        val canvasHeight = (canvasWidth * 297.0f / 210.0f).toInt()

        // 水平和垂直居中
        val cardLeft = (canvasWidth - cardWidth) / 2f
        val cardTop = (canvasHeight - cardBitmap.height) / 2f

        // 反光消除增强
        val enhanced = GlareReducer.enhance(cardBitmap)

        val compositeBitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(compositeBitmap)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(enhanced, cardLeft, cardTop, null)

        if (enhanced !== cardBitmap) enhanced.recycle()

        return compositeBitmap
    }

    private fun saveToAlbum() {
        val imagesToSave = currentDisplayPaths
        if (imagesToSave.isEmpty()) return

        showLoading("保存中...")

        lifecycleScope.launch {
            try {
                if (currentTab == TabType.ALL && imagesToSave.size >= 2) {
                    // "全部"TAB：合成正反面为一张图片保存
                    val frontBitmap = loadBitmapWithAutoSign(imagesToSave[0])
                    val backBitmap = loadBitmapWithAutoSign(imagesToSave[1])

                    if (frontBitmap != null && backBitmap != null) {
                        val compositeBitmap = createCompositeIdCardBitmap(frontBitmap, backBitmap)
                        val saved = saveBitmapToGallery(compositeBitmap)
                        hideLoading()
                        if (saved) {
                            FeatureQuotaManager.consumeAsync(
                                context = this@IdCardPreviewActivity,
                                featureKey = FeatureKey.DOCUMENT_SCAN,
                                showToast = false
                            )
                            Toast.makeText(this@IdCardPreviewActivity, "已保存到相册", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this@IdCardPreviewActivity, "保存失败", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "图片加载失败", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    // 正面/反面TAB：单张证件放到白纸上保存
                    var successCount = 0
                    imagesToSave.forEach { imagePath ->
                        try {
                            val bitmap = loadBitmapWithAutoSign(imagePath)
                            if (bitmap != null) {
                                val composite = createSingleCardBitmap(bitmap)
                                val saved = saveBitmapToGallery(composite)
                                composite.recycle()
                                if (saved) successCount++
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }
                    }
                    hideLoading()
                    if (successCount > 0) {
                        FeatureQuotaManager.consumeAsync(
                            context = this@IdCardPreviewActivity,
                            featureKey = FeatureKey.DOCUMENT_SCAN,
                            showToast = false
                        )
                        Toast.makeText(this@IdCardPreviewActivity, "已保存到相册", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@IdCardPreviewActivity, "保存失败", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@IdCardPreviewActivity, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveBitmapToGallery(bitmap: Bitmap): Boolean {
        val filename = "LUMINA_ID_${System.currentTimeMillis()}.jpg"
        var fos: OutputStream? = null
        var imageUri: Uri? = null

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LuminaScan")
                }
                imageUri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                if (imageUri != null) {
                    fos = contentResolver.openOutputStream(imageUri)
                }
            } else {
                val imagesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).toString() + "/LuminaScan"
                val file = File(imagesDir)
                if (!file.exists()) {
                    file.mkdirs()
                }
                val image = File(imagesDir, filename)
                fos = java.io.FileOutputStream(image)

                // Update gallery
                val intent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
                intent.data = Uri.fromFile(image)
                sendBroadcast(intent)
            }

            fos?.use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it)
                return true
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return false
    }

    private fun exportDocument() {
        // 检查登录状态
        if (!SessionManager.isLoggedIn(this)) {
            showLoginDialog {
                exportDocument()
            }
            return
        }

        // 导出当前显示的图片
        val imagesToExport = currentDisplayPaths

        if (imagesToExport.isEmpty()) {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }

        // 检查配额（与文档导出共用 DOCUMENT_SCAN 限额）
        lifecycleScope.launch {
            FeatureQuotaManager.checkAndExecute(
                context = this@IdCardPreviewActivity,
                featureKey = FeatureKey.DOCUMENT_SCAN,
                fragmentManager = supportFragmentManager,
                onAllowed = {
                    // 显示导出格式选择弹窗
                    IdCardExportBottomSheetDialog.show(
                        supportFragmentManager,
                        onExportImage = { exportAsImage() },
                        onExportPdf = { exportAsPdf() }
                    )
                }
            )
        }
    }

    /**
     * 导出为图片
     */
    private fun exportAsImage() {
        val imagesToExport = currentDisplayPaths

        if (imagesToExport.isEmpty()) {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }

        showLoading("导出中...")

        lifecycleScope.launch {
            try {
                val exportBitmap: Bitmap? = if (currentTab == TabType.ALL && imagesToExport.size >= 2) {
                    // "全部"TAB：合成正反面为一张图片导出
                    val frontPath = getExportImagePath(imagesToExport[0])
                    val backPath = getExportImagePath(imagesToExport[1])

                    if (frontPath == null || backPath == null) {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "图片文件不存在，请重新下载", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    val frontBitmap = loadBitmapFromPath(frontPath)
                    val backBitmap = loadBitmapFromPath(backPath)

                    if (frontBitmap != null && backBitmap != null) {
                        createCompositeIdCardBitmap(frontBitmap, backBitmap)
                    } else {
                        null
                    }
                } else {
                    // 正面/反面TAB：单张证件放到白纸上导出
                    val imagePath = imagesToExport[0]
                    val finalPath = getExportImagePath(imagePath)

                    if (finalPath == null) {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "图片文件不存在，请重新下载", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    val raw = loadBitmapFromPath(finalPath)
                    if (raw != null) createSingleCardBitmap(raw) else null
                }

                if (exportBitmap == null) {
                    hideLoading()
                    Toast.makeText(this@IdCardPreviewActivity, "图片加载失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val tempFile = saveBitmapToTempFile(exportBitmap)
                if (tempFile != null) {
                    hideLoading()
                    FeatureQuotaManager.consumeAsync(
                        context = this@IdCardPreviewActivity,
                        featureKey = FeatureKey.DOCUMENT_SCAN,
                        showToast = false
                    )
                    shareFile(tempFile)
                } else {
                    hideLoading()
                    Toast.makeText(this@IdCardPreviewActivity, "导出失败：保存临时文件失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                android.util.Log.e("IdCardPreview", "导出失败: ${e.message}")
                Toast.makeText(this@IdCardPreviewActivity, "导出失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 导出为PDF
     */
    private fun exportAsPdf() {
        val imagesToExport = currentDisplayPaths

        if (imagesToExport.isEmpty()) {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }

        showLoading("正在生成PDF...")

        lifecycleScope.launch {
            try {
                if (currentTab == TabType.ALL && imagesToExport.size >= 2) {
                    // "全部"TAB：合成正反面为一张带间距的图片，再导出为单页PDF
                    val frontPath = getExportImagePath(imagesToExport[0])
                    val backPath = getExportImagePath(imagesToExport[1])

                    if (frontPath == null || backPath == null) {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "图片文件不存在，请重新下载", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    val frontBitmap = loadBitmapFromPath(frontPath)
                    val backBitmap = loadBitmapFromPath(backPath)

                    if (frontBitmap == null || backBitmap == null) {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "图片加载失败", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    // 合成带间距的正反面图片
                    val compositeBitmap = createCompositeIdCardBitmap(frontBitmap, backBitmap)

                    // 保存合成图到临时文件
                    val tempFile = saveBitmapToTempFile(compositeBitmap)
                    if (tempFile == null) {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "PDF生成失败", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    // 使用合成图生成PDF
                    val pdfExporter = PdfExporter(this@IdCardPreviewActivity)
                    val fileName = "LUMINA_ID_${System.currentTimeMillis()}.pdf"
                    val options = PdfExportOptions(
                        paperSize = PaperSize.FIT_IMAGE,
                        margin = 0
                    )

                    val pdfFile = pdfExporter.exportToPdf(listOf(tempFile.absolutePath), fileName, options)

                    if (pdfFile != null && pdfFile.exists()) {
                        hideLoading()
                        android.util.Log.d("IdCardPreview", "PDF导出成功: ${pdfFile.absolutePath}")
                        FeatureQuotaManager.consumeAsync(
                            context = this@IdCardPreviewActivity,
                            featureKey = FeatureKey.DOCUMENT_SCAN,
                            showToast = false
                        )
                        sharePdfFile(pdfFile)
                    } else {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "PDF生成失败", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    // 正面/反面TAB：单张证件放到白纸上导出PDF
                    val enhancedPaths = mutableListOf<String>()

                    for (imagePath in imagesToExport) {
                        val finalPath = getExportImagePath(imagePath)
                        if (finalPath == null) continue

                        val rawBitmap = if (finalPath.startsWith("http", ignoreCase = true)) {
                            val localFile = downloadImageToLocal(finalPath)
                            localFile?.let { loadBitmapFromPath(it.absolutePath) }
                        } else {
                            loadBitmapFromPath(finalPath)
                        }
                        if (rawBitmap == null) continue

                        val composite = createSingleCardBitmap(rawBitmap)
                        val tempFile = saveBitmapToTempFile(composite)
                        composite.recycle()
                        if (tempFile != null) {
                            enhancedPaths.add(tempFile.absolutePath)
                        }
                    }

                    if (enhancedPaths.isEmpty()) {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "没有可导出的图片", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    val pdfExporter = PdfExporter(this@IdCardPreviewActivity)
                    val fileName = "LUMINA_ID_${System.currentTimeMillis()}.pdf"
                    val options = PdfExportOptions(
                        paperSize = PaperSize.FIT_IMAGE,
                        margin = 0
                    )

                    val pdfFile = pdfExporter.exportToPdf(enhancedPaths, fileName, options)

                    if (pdfFile != null && pdfFile.exists()) {
                        hideLoading()
                        android.util.Log.d("IdCardPreview", "PDF导出成功: ${pdfFile.absolutePath}")
                        FeatureQuotaManager.consumeAsync(
                            context = this@IdCardPreviewActivity,
                            featureKey = FeatureKey.DOCUMENT_SCAN,
                            showToast = false
                        )
                        sharePdfFile(pdfFile)
                    } else {
                        hideLoading()
                        Toast.makeText(this@IdCardPreviewActivity, "PDF生成失败", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                hideLoading()
                android.util.Log.e("IdCardPreview", "PDF导出失败: ${e.message}")
                Toast.makeText(this@IdCardPreviewActivity, "导出失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 下载远程图片到本地临时文件
     */
    private suspend fun downloadImageToLocal(url: String): File? {
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val futureTarget = Glide.with(this@IdCardPreviewActivity)
                    .asFile()
                    .load(url)
                    .submit()

                val sourceFile = futureTarget.get()

                // 复制到临时目录
                val cacheDir = File(cacheDir, "pdf_temp")
                if (!cacheDir.exists()) {
                    cacheDir.mkdirs()
                }
                val destFile = File(cacheDir, "img_${System.currentTimeMillis()}.jpg")
                sourceFile.copyTo(destFile, overwrite = true)

                destFile
            } catch (e: Exception) {
                android.util.Log.e("IdCardPreview", "下载图片失败: ${e.message}")
                null
            }
        }
    }

    /**
     * 分享PDF文件
     */
    private fun sharePdfFile(file: File) {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND)
            intent.type = "application/pdf"
            intent.putExtra(Intent.EXTRA_STREAM, uri)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent, "分享证件PDF"))
        } catch (e: Exception) {
            Toast.makeText(this, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 获取可用的导出图片路径
     * 优先使用远程URL（因为本地文件可能损坏），签名后返回
     */
    private suspend fun getExportImagePath(imagePath: String): String? {
        // 如果是远程URL，直接签名返回
        if (imagePath.startsWith("http", ignoreCase = true)) {
            return try {
                val ossManager = OSSManager.getInstance(this@IdCardPreviewActivity)
                ossManager.generateSignedUrlWithAutoRefresh(imagePath)
            } catch (e: Exception) {
                android.util.Log.e("IdCardPreview", "签名URL失败: ${e.message}")
                imagePath
            }
        }

        // 本地路径 - 优先尝试获取远程URL（更可靠）
        android.util.Log.d("IdCardPreview", "本地路径: $imagePath，尝试获取远程URL")

        // 1. 先从数据库查找对应的远程URL
        val pageEntities = pageDao.getPagesByDocumentOnce(documentId)
        val matchingPage = pageEntities.find { it.imagePath == imagePath }

        if (matchingPage != null && !matchingPage.thumbPath.isNullOrBlank()) {
            android.util.Log.d("IdCardPreview", "使用远程thumbPath: ${matchingPage.thumbPath}")
            return try {
                val ossManager = OSSManager.getInstance(this@IdCardPreviewActivity)
                ossManager.generateSignedUrlWithAutoRefresh(matchingPage.thumbPath!!)
            } catch (e: Exception) {
                android.util.Log.e("IdCardPreview", "签名thumbPath失败: ${e.message}")
                // 签名失败，尝试本地文件
                null
            }
        }

        // 2. 从云端文档获取远程URL
        currentCloudDocument?.let { doc ->
            val sortedPages = doc.pages.sortedBy { it.order }
            // 根据当前显示的图片位置找对应的远程路径
            val displayIndex = currentDisplayPaths.indexOf(imagePath)
            android.util.Log.d("IdCardPreview", "当前图片在显示列表中的索引: $displayIndex, 总页数: ${sortedPages.size}")

            // 根据当前 Tab 确定要导出的页面
            val pageIndex = when (currentTab) {
                TabType.ALL -> if (sortedPages.size >= 3) 2 else 0  // 拼接图是第3张
                TabType.FRONT -> 0
                TabType.BACK -> 1
            }

            if (pageIndex < sortedPages.size) {
                val page = sortedPages[pageIndex]
                val remotePath = page.imagePath.takeIf { it.startsWith("http", ignoreCase = true) }
                    ?: page.thumbPath?.takeIf { it.startsWith("http", ignoreCase = true) }

                if (remotePath != null) {
                    android.util.Log.d("IdCardPreview", "使用云端文档路径: $remotePath (pageIndex=$pageIndex)")
                    return try {
                        val ossManager = OSSManager.getInstance(this@IdCardPreviewActivity)
                        ossManager.generateSignedUrlWithAutoRefresh(remotePath)
                    } catch (e: Exception) {
                        android.util.Log.e("IdCardPreview", "签名云端路径失败: ${e.message}")
                        remotePath
                    }
                }
            }
        }

        // 3. 最后尝试本地文件
        val localFile = File(imagePath)
        if (localFile.exists() && localFile.length() > 0) {
            android.util.Log.d("IdCardPreview", "回退使用本地文件: $imagePath, 大小: ${localFile.length()}")
            return imagePath
        }

        android.util.Log.e("IdCardPreview", "无法找到有效的图片路径")
        return null
    }

    /**
     * 将 Bitmap 保存为临时文件用于分享
     */
    private fun saveBitmapToTempFile(bitmap: Bitmap): File? {
        return try {
            val cacheDir = File(cacheDir, "share_temp")
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            val tempFile = File(cacheDir, "LUMINA_ID_${System.currentTimeMillis()}.jpg")
            java.io.FileOutputStream(tempFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
            }
            tempFile
        } catch (e: Exception) {
            android.util.Log.e("IdCardPreview", "保存临时文件失败: ${e.message}")
            null
        }
    }

    private fun shareFile(file: File) {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND)
            intent.type = "image/jpeg"
            intent.putExtra(Intent.EXTRA_STREAM, uri)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent, "分享证件"))
        } catch (e: Exception) {
             Toast.makeText(this, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 证件图片适配器
     * 支持根据图片实际尺寸自动调整卡片大小
     */
    inner class IdCardImageAdapter(private val imagePaths: List<String>) :
        RecyclerView.Adapter<IdCardImageAdapter.ImageViewHolder>() {

        inner class ImageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val cardContainer: View = itemView.findViewById(R.id.card_container)
            val imageView: ImageView = itemView.findViewById(R.id.iv_card_image)
            val cornerTagView: TextView = itemView.findViewById(R.id.tv_card_corner_tag)
            val loadingLayout: View = itemView.findViewById(R.id.layout_item_loading)
            val loadingImageView: ImageView = itemView.findViewById(R.id.iv_item_loading)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ImageViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_id_card_image, parent, false)
            return ImageViewHolder(view)
        }

        override fun onBindViewHolder(holder: ImageViewHolder, position: Int) {
            val imagePath = imagePaths[position]
            val context = holder.itemView.context
            val imageView = holder.imageView

            updateCornerTag(holder, imagePath)

            // 显示加载动画
            holder.loadingLayout.visibility = View.VISIBLE
            Glide.with(context)
                .asGif()
                .load(R.drawable.loading)
                .into(holder.loadingImageView)

            // 获取可用的最大宽度和高度（减去padding）
            val displayMetrics = context.resources.displayMetrics
            val screenWidth = displayMetrics.widthPixels
            val padding = dp2px(32f) // 16dp * 2
            val maxWidth = screenWidth - padding
            val maxHeight = (displayMetrics.heightPixels * 0.5).toInt() // 最大高度为屏幕高度的50%

            // 如果是OSS URL，需要签名后加载
            if (imagePath.startsWith("http", ignoreCase = true)) {
                lifecycleScope.launch {
                    try {
                        val ossManager = OSSManager.getInstance(context)
                        val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(imagePath)
                        android.util.Log.d("IdCardPreview", "签名URL: $signedUrl")
                        loadImageWithGlide(context, signedUrl, holder, imageView, maxWidth, maxHeight)
                    } catch (e: Exception) {
                        android.util.Log.e("IdCardPreview", "签名URL失败: ${e.message}")
                        holder.loadingLayout.visibility = View.GONE
                        imageView.setImageResource(R.drawable.ic_image_placeholder)
                    }
                }
            } else {
                // 本地路径直接加载
                loadImageWithGlide(context, imagePath, holder, imageView, maxWidth, maxHeight)
            }
        }

        private fun updateCornerTag(holder: ImageViewHolder, imagePath: String) {
            if (currentTab != TabType.ALL || allImagePaths.size < 2) {
                holder.cornerTagView.visibility = View.GONE
                return
            }

            val tagText = when (imagePath) {
                allImagePaths.getOrNull(0) -> "正面"
                allImagePaths.getOrNull(1) -> "反面"
                else -> null
            }

            if (tagText == null) {
                holder.cornerTagView.visibility = View.GONE
            } else {
                holder.cornerTagView.text = tagText
                holder.cornerTagView.visibility = View.VISIBLE
            }
        }

        private fun loadImageWithGlide(
            context: Context,
            imagePath: String,
            holder: ImageViewHolder,
            imageView: ImageView,
            maxWidth: Int,
            maxHeight: Int
        ) {
            Glide.with(context)
                .asBitmap()
                .load(imagePath)
                .into(object : CustomTarget<Bitmap>() {
                    override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                        // 隐藏加载动画
                        holder.loadingLayout.visibility = View.GONE

                        // 根据图片实际尺寸计算最佳显示尺寸
                        val imgWidth = resource.width
                        val imgHeight = resource.height
                        val imgRatio = imgWidth.toFloat() / imgHeight.toFloat()

                        var targetWidth: Int
                        var targetHeight: Int

                        // 根据宽高比计算目标尺寸，保持图片比例
                        if (imgRatio > maxWidth.toFloat() / maxHeight.toFloat()) {
                            // 图片更宽，以宽度为基准
                            targetWidth = maxWidth
                            targetHeight = (maxWidth / imgRatio).toInt()
                        } else {
                            // 图片更高，以高度为基准
                            targetHeight = maxHeight
                            targetWidth = (maxHeight * imgRatio).toInt()
                        }

                        // 确保不超过最大值
                        if (targetWidth > maxWidth) {
                            targetWidth = maxWidth
                            targetHeight = (targetWidth / imgRatio).toInt()
                        }
                        if (targetHeight > maxHeight) {
                            targetHeight = maxHeight
                            targetWidth = (targetHeight * imgRatio).toInt()
                        }

                        // 设置CardView尺寸（ImageView会自动填满）
                        val layoutParams = holder.cardContainer.layoutParams
                        layoutParams.width = targetWidth
                        layoutParams.height = targetHeight
                        holder.cardContainer.layoutParams = layoutParams

                        // 设置图片
                        imageView.setImageBitmap(resource)
                    }

                    override fun onLoadCleared(placeholder: Drawable?) {
                        imageView.setImageDrawable(placeholder)
                    }

                    override fun onLoadFailed(errorDrawable: Drawable?) {
                        // 隐藏加载动画
                        holder.loadingLayout.visibility = View.GONE
                        imageView.setImageResource(R.drawable.ic_image_placeholder)
                    }
                })
        }

        override fun getItemCount(): Int = imagePaths.size
    }
}
