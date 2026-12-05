package com.example.lumiscan.ui.fragment

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ActivityPopupDto
import com.example.lumiscan.data.remote.dto.BannerDto
import com.example.lumiscan.data.repository.ActivityPopupRepository
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.databinding.FragmentHomeBinding
import com.example.lumiscan.ui.activity.DocumentConvertActivity
import com.example.lumiscan.ui.activity.DocumentDetailActivity
import com.example.lumiscan.ui.activity.MainActivity
import com.example.lumiscan.ui.activity.PhoneLoginActivity
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
import com.example.lumiscan.ui.dialog.WelcomeAgreementBottomSheetDialog
import com.example.lumiscan.ui.activity.WatermarkPreviewActivity
import com.example.lumiscan.ui.activity.idphoto.IdPhotoEditActivity
import com.example.lumiscan.ui.activity.idphoto.IdPhotoHomeActivity
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.core.InternalRouter
import com.example.lumiscan.ui.adapter.BannerAdapter
import com.example.lumiscan.ui.adapter.DocumentFragmentAdapter
import com.example.lumiscan.ui.dialog.ActivityPopupDialog
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.events.DocEvents
import com.example.lumiscan.analytics.events.PageEvents
import com.example.lumiscan.analytics.events.ScanEvents
import com.example.lumiscan.analytics.enums.EntrySource
import com.example.lumiscan.analytics.enums.ScanMode
import com.example.lumiscan.analytics.enums.ViewType
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
/**
 * 首页Fragment
 */
class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    
    private lateinit var recentDocumentStore: RecentDocumentStore
    private lateinit var documentAdapter: DocumentFragmentAdapter
    
    // 视图模式：true=网格，false=列表
    private var isGridMode = false
    // 排序模式：true=升序，false=降序
    private var isSortAscending = false
    
    // 文档格式化信息缓存（文档ID -> 格式化信息）
    private val documentFormattedCache = mutableMapOf<String, FormattedDocumentInfo>()

    // Banner 轮播相关
    private lateinit var bannerAdapter: BannerAdapter
    private val bannerHandler = Handler(Looper.getMainLooper())
    private val bannerAutoScrollRunnable = Runnable { autoScrollBanner() }
    private var bannerList: List<BannerDto.BannerItem> = emptyList()
    private var bannerLastFetchTime = 0L
    private var cachedBanners: List<BannerDto.BannerItem>? = null

    // 活动弹窗相关
    private var activityPopupRepository: ActivityPopupRepository? = null
    private val popupCheckRunnable = Runnable {
        if (!isAdded || _binding == null) return@Runnable
        loadActivityPopups()
    }
    
    // 文档保存广播接收器
    private val documentSavedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // 扫描保存完成，刷新文档列表
            recentDocumentStore.refreshAsync()
            loadRecentDocuments()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupFunctionButtons()
        setupBanner()
        setupEmptyState()
        setupNotLoggedIn()
        setupRecentDocuments()
        setupSwipeRefresh()
        setupViewControls()
        recentDocumentStore = RecentDocumentStore.getInstance(requireContext())
        observeRecentDocuments()
        registerBroadcastReceiver()
        checkLoginState()
        loadBanners()

        // 初始化活动弹窗仓库
        activityPopupRepository = ActivityPopupRepository(requireContext())
    }

    override fun onResume() {
        super.onResume()
        // 埋点：首页浏览
        PageEvents.trackHome(requireContext())
        // 每次回到页面时检查登录状态
        checkLoginState()
        // 恢复 Banner 自动轮播
        startBannerAutoScroll()
        // 检查活动弹窗（每次 App 启动仅检查一次）
        checkActivityPopups()
    }

    override fun onPause() {
        super.onPause()
        // 埋点：页面离开
        PageEvents.leave(EventIds.PAGE_HOME)
        // 暂停 Banner 自动轮播
        stopBannerAutoScroll()
        // 移除待执行的弹窗检查任务，避免离开首页后继续触发
        _binding?.root?.removeCallbacks(popupCheckRunnable)
    }

    /**
     * 检查登录状态，根据状态显示不同的界面
     * 未登录用户也可以查看本地文档
     */
    private fun checkLoginState() {
        // 无论是否登录，都隐藏未登录提示，显示本地文档
        binding.llNotLoggedIn.visibility = View.GONE
        loadRecentDocuments()
    }

    /**
     * 设置未登录状态点击事件
     */
    private fun setupNotLoggedIn() {
        binding.tvPleaseLogin.setOnClickListener {
            navigateToLogin()
        }
        binding.btnLoginNow.setOnClickListener {
            navigateToLogin()
        }
    }

    /**
     * 跳转到登录页面
     */
    private fun navigateToLogin() {
        startActivity(Intent(requireContext(), PhoneLoginActivity::class.java))
    }
    
    override fun onDestroyView() {
        super.onDestroyView()
        stopBannerAutoScroll()
        _binding?.root?.removeCallbacks(popupCheckRunnable)
        unregisterBroadcastReceiver()
        _binding = null
    }

    private fun setupFunctionButtons() {
        // 为所有功能按钮添加点击效果
        binding.btnIdPhoto.addPressEffect()
        binding.btnIntelligentScan.addPressEffect()
        binding.btnCertScan.addPressEffect()
        binding.btnToWord.addPressEffect()
        binding.btnExtractText.addPressEffect()
        binding.btnTestPaperErasure.addPressEffect()
        binding.btnRemoveWatermark.addPressEffect()
        binding.btnMoreTools.addPressEffect()

        // 证件照
        binding.btnIdPhoto.setOnClickListener {
            startActivity(Intent(requireContext(), IdPhotoHomeActivity::class.java))
        }

        // 智能扫描
        binding.btnIntelligentScan.setOnClickListener {
            startScanActivity()
        }

        // 扫描证件
        binding.btnCertScan.setOnClickListener {
            startIdCardScanActivity()
        }

        // 转Word
        binding.btnToWord.setOnClickListener {
            requireLoginThen { startConvertActivity("word") }
        }

        // 提取文字
        binding.btnExtractText.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.TEXT_EXTRACT)
        }

        // 试卷擦除（去手写）
        binding.btnTestPaperErasure.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.EXAM_ERASE)
        }

        // 去除水印 - 通过相机模式
        binding.btnRemoveWatermark.setOnClickListener {
            UnifiedCameraActivity.start(requireContext(), CameraMode.WATERMARK_REMOVE)
        }

        // 更多工具 - 跳转到工具tab
        binding.btnMoreTools.setOnClickListener {
            // 获取MainActivity并切换到工具tab
            val activity = requireActivity()
            if (activity is MainActivity) {
                activity.switchToTab(MainActivity.TAB_TOOL)
            }
        }
    }

    // ==================== Banner 轮播图 ====================

    /**
     * 初始化 Banner 轮播图
     */
    private fun setupBanner() {
        bannerAdapter = BannerAdapter()
        binding.vpBanner.adapter = bannerAdapter
        binding.vpBanner.offscreenPageLimit = 1

        bannerAdapter.setOnItemClickListener { banner ->
            handleBannerTap(banner)
        }

        // 监听页面切换，更新指示器 & 重置自动轮播计时
        binding.vpBanner.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateIndicator(position)
                // 手动滑动后重置自动轮播计时
                resetBannerAutoScroll()
            }
        })
    }

    /**
     * 从服务端加载 Banner 列表（带 5 分钟客户端缓存）
     */
    private fun loadBanners(force: Boolean = false) {
        // 检查缓存
        if (!force && cachedBanners != null &&
            System.currentTimeMillis() - bannerLastFetchTime < BANNER_CACHE_DURATION
        ) {
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val response = RetrofitClient.getInstance().getBannerApi().getBanners("home")
                if (response.isSuccessful) {
                    val data = response.body()?.data
                    val banners = data?.list ?: emptyList()
                    android.util.Log.d("HomeFragment", "Banner loaded: ${banners.size} items")
                    cachedBanners = banners
                    bannerLastFetchTime = System.currentTimeMillis()
                    showBanners(banners)
                } else {
                    android.util.Log.w("HomeFragment", "Banner API error: ${response.code()} ${response.message()}")
                }
            } catch (e: Exception) {
                android.util.Log.e("HomeFragment", "Failed to load banners", e)
            }
        }
    }

    /**
     * 展示 Banner 数据到 UI
     */
    private fun showBanners(banners: List<BannerDto.BannerItem>) {
        bannerList = banners
        if (banners.isEmpty()) {
            binding.flBanner.visibility = View.GONE
            stopBannerAutoScroll()
            return
        }

        binding.flBanner.visibility = View.VISIBLE
        bannerAdapter.submitList(banners)
        setupIndicator(banners.size)
        updateIndicator(0)

        // 多张 Banner 时启动自动轮播
        if (banners.size > 1) {
            startBannerAutoScroll()
        } else {
            binding.llIndicator.visibility = View.GONE
        }
    }

    /**
     * 创建指示器圆点
     */
    private fun setupIndicator(count: Int) {
        binding.llIndicator.removeAllViews()
        if (count <= 1) {
            binding.llIndicator.visibility = View.GONE
            return
        }
        binding.llIndicator.visibility = View.VISIBLE

        for (i in 0 until count) {
            val dot = View(requireContext())
            val size = if (i == 0) 16 else 6
            val params = android.widget.LinearLayout.LayoutParams(
                dpToPx(size), dpToPx(6)
            )
            if (i > 0) params.leftMargin = dpToPx(4)
            dot.layoutParams = params
            dot.background = createDotDrawable(i == 0)
            binding.llIndicator.addView(dot)
        }
    }

    /**
     * 更新指示器选中状态
     */
    private fun updateIndicator(selectedPosition: Int) {
        val indicatorLayout = binding.llIndicator
        for (i in 0 until indicatorLayout.childCount) {
            val dot = indicatorLayout.getChildAt(i)
            val isSelected = i == selectedPosition
            val width = if (isSelected) 16 else 6
            val params = dot.layoutParams as android.widget.LinearLayout.LayoutParams
            params.width = dpToPx(width)
            dot.layoutParams = params
            dot.background = createDotDrawable(isSelected)
        }
    }

    private fun createDotDrawable(selected: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(3).toFloat()
            setColor(if (selected) Color.WHITE else Color.parseColor("#80FFFFFF"))
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    private fun autoScrollBanner() {
        if (bannerList.size <= 1) return
        val currentItem = binding.vpBanner.currentItem
        val nextItem = (currentItem + 1) % bannerList.size
        binding.vpBanner.setCurrentItem(nextItem, true)
        bannerHandler.postDelayed(bannerAutoScrollRunnable, BANNER_SCROLL_INTERVAL)
    }

    private fun startBannerAutoScroll() {
        if (bannerList.size <= 1) return
        stopBannerAutoScroll()
        bannerHandler.postDelayed(bannerAutoScrollRunnable, BANNER_SCROLL_INTERVAL)
    }

    private fun stopBannerAutoScroll() {
        bannerHandler.removeCallbacks(bannerAutoScrollRunnable)
    }

    private fun resetBannerAutoScroll() {
        stopBannerAutoScroll()
        startBannerAutoScroll()
    }

    /**
     * 处理 Banner 点击事件，委托给 InternalRouter
     */
    private fun handleBannerTap(banner: BannerDto.BannerItem) {
        InternalRouter.navigate(requireActivity(), banner.linkType, banner.linkValue)
    }

    // ==================== 功能按钮 ====================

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
            false
        }
    }

    private fun setupEmptyState() {
        // 点击"立即扫描"跳转到扫描页面
        binding.tvStartScan.setOnClickListener {
            startScanActivity()
        }
    }

    private fun startScanActivity() {
        try {
            // 埋点：扫描开始
            ScanEvents.trackStart(requireContext(), ScanMode.DOCUMENT, EntrySource.HOME_GRID)
            UnifiedCameraActivity.start(requireContext(), CameraMode.DOCUMENT_SCAN)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "扫描功能暂未实现", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startIdCardScanActivity() {
        try {
            // 埋点：证件扫描开始
            ScanEvents.trackStart(requireContext(), ScanMode.ID_CARD, EntrySource.HOME_GRID)
            UnifiedCameraActivity.start(requireContext(), CameraMode.ID_CARD_SCAN)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "证件扫描功能暂未实现", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 检查登录状态，如果未登录则弹出登录弹窗，登录成功后执行回调
     */
    private fun requireLoginThen(action: () -> Unit) {
        if (SessionManager.isLoggedIn(requireContext())) {
            action()
        } else {
            val loginDialog = LoginBottomSheetDialogFragment()
            loginDialog.onLoginSuccess = {
                action()
            }
            loginDialog.show(childFragmentManager, "LoginBottomSheetDialogFragment")
        }
    }

    /**
     * 启动文档转换Activity
     * 非VIP用户也可以进入，VIP检查在点击"开始转换"按钮时进行
     */
    private fun startConvertActivity(format: String) {
        // 直接进入转换页面，VIP检查在开始转换时进行
        DocumentConvertActivity.start(requireContext(), format)
    }
    
    /**
     * 设置最近文档列表
     */
    private fun setupRecentDocuments() {
        // 设置RecyclerView
        binding.rvRecentDocuments.layoutManager = LinearLayoutManager(requireContext())
        documentAdapter = DocumentFragmentAdapter()
        binding.rvRecentDocuments.adapter = documentAdapter
        
        // 文档项点击事件
        documentAdapter.setOnItemClickListener { document, _ ->
            openDocumentDetail(document)
        }
        
        // 文档选择框点击事件
        documentAdapter.setOnSelectChangeListener { document, _, _ ->
            // 跳转到文档管理界面
            com.example.lumiscan.ui.activity.DocumentManagementActivity.start(requireContext(), document.stringId)
        }
    }

    /**
     * 设置视图控制按钮
     */
    private fun setupViewControls() {
        // 视图模式切换
        binding.ivViewMode.setOnClickListener {
            isGridMode = !isGridMode
            updateViewMode()
            applySortAndRefreshList()
        }

        // 排序切换
        binding.ivSort.setOnClickListener {
            isSortAscending = !isSortAscending
            updateSortIcon()
            applySortAndRefreshList()
        }

        // 初始化排序图标
        updateSortIcon()
    }

    /**
     * 应用排序并刷新列表
     * 直接处理当前缓存的数据，不依赖 StateFlow 重新发射
     */
    private fun applySortAndRefreshList() {
        val documents = recentDocumentStore.documents.value

        android.util.Log.d("HomeFragment", "应用排序: isSortAscending=$isSortAscending, isGridMode=$isGridMode, 文档数=${documents.size}")

        // 根据排序模式排序
        val sortedDocuments = if (isSortAscending) {
            documents.sortedBy { documentTimestamp(it) }
        } else {
            documents.sortedByDescending { documentTimestamp(it) }
        }

        if (sortedDocuments.isEmpty()) {
            binding.llEmptyState.visibility = View.VISIBLE
            binding.rvRecentDocuments.visibility = View.GONE
            // 未登录时显示登录按钮
            binding.btnLoginNow.visibility = if (SessionManager.isLoggedIn(requireContext())) View.GONE else View.VISIBLE
            documentAdapter.submitList(emptyList())
        } else {
            binding.llEmptyState.visibility = View.GONE
            binding.rvRecentDocuments.visibility = View.VISIBLE

            val documentItems = sortedDocuments.map { doc ->
                // 从 pages 中提取所有页面图片，用于文档详情页展示
                val previewImages = buildList {
                    // 1. 优先从 pages 中提取所有页面图片
                    doc.pages
                        .sortedBy { it.order }
                        .mapNotNull { page ->
                            val path = page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                            path.takeIf { it.isNotBlank() }
                        }
                        .forEach { add(it) }

                    // 2. 如果 pages 为空，使用文档级别的 thumbnailUrl 作为兜底
                    if (isEmpty()) {
                        doc.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }

                val formattedInfo = documentFormattedCache.getOrPut(doc.id) {
                    FormattedDocumentInfo(
                        date = formatDate(doc.updatedAt),
                        time = formatTime(doc.updatedAt),
                        size = formatFileSize(doc.fileSize)
                    )
                }

                DocumentItem(
                    id = doc.id.toLongOrNull() ?: 0L,
                    stringId = doc.id,
                    title = doc.title,
                    date = formattedInfo.date,
                    time = formattedInfo.time,
                    size = formattedInfo.size,
                    pageCount = doc.pageCount,
                    previewImages = previewImages,
                    isFavorite = doc.isFavorite,
                    documentType = doc.documentType,
                    ocrContent = doc.ocrContent,
                    docType = doc.docType,
                    idPhotoId = doc.idPhotoId
                )
            }
            documentAdapter.submitList(documentItems)
        }
    }

    /**
     * 更新排序图标
     */
    private fun updateSortIcon() {
        if (isSortAscending) {
            // 升序
            binding.ivSort.setImageResource(com.example.lumiscan.R.drawable.ascending_order)
        } else {
            // 降序
            binding.ivSort.setImageResource(com.example.lumiscan.R.drawable.descending_order_sort)
        }
    }
    
    /**
     * 更新视图模式
     */
    private fun updateViewMode() {
        // 埋点：视图模式切换
        val viewType = if (isGridMode) ViewType.GRID else ViewType.LIST
        DocEvents.trackViewSwitch(requireContext(), viewType)

        if (isGridMode) {
            // 切换到网格视图（一行三个）
            binding.rvRecentDocuments.layoutManager = GridLayoutManager(requireContext(), 3)
            binding.ivViewMode.setImageResource(com.example.lumiscan.R.drawable.ic_view_list)
            documentAdapter.setGridMode(true)
        } else {
            // 切换到列表视图
            binding.rvRecentDocuments.layoutManager = LinearLayoutManager(requireContext())
            binding.ivViewMode.setImageResource(com.example.lumiscan.R.drawable.ic_view_grid)
            documentAdapter.setGridMode(false)
        }
    }

    /**
     * 设置下拉刷新
     */
    private fun setupSwipeRefresh() {
        binding.refreshLayout.setOnRefreshListener {
            loadRecentDocuments()
        }
    }

    private fun documentTimestamp(document: Document): Long {
        return if (document.updatedAt > 0) document.updatedAt else document.createdAt
    }

    private fun observeRecentDocuments() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                recentDocumentStore.documents.collectLatest { documents ->
                    // 根据排序模式排序
                    val sortedDocuments = if (isSortAscending) {
                        documents.sortedBy { documentTimestamp(it) }
                    } else {
                        documents.sortedByDescending { documentTimestamp(it) }
                    }
                    val displayList = sortedDocuments
                    if (displayList.isEmpty()) {
                        binding.llEmptyState.visibility = View.VISIBLE
                        binding.rvRecentDocuments.visibility = View.GONE
                        // 未登录时显示登录按钮
                        binding.btnLoginNow.visibility = if (SessionManager.isLoggedIn(requireContext())) View.GONE else View.VISIBLE
                        documentAdapter.submitList(emptyList())
                    } else {
                        binding.llEmptyState.visibility = View.GONE
                        binding.rvRecentDocuments.visibility = View.VISIBLE
                        val documentItems = displayList.map { doc ->
                            // 从 pages 中提取所有页面图片，用于文档详情页展示
                            val previewImages = buildList {
                                // 1. 优先从 pages 中提取所有页面图片
                                doc.pages
                                    .sortedBy { it.order }
                                    .mapNotNull { page ->
                                        val path = page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                                        path.takeIf { it.isNotBlank() }
                                    }
                                    .forEach { add(it) }

                                // 2. 如果 pages 为空，使用文档级别的 thumbnailUrl 作为兜底
                                if (isEmpty()) {
                                    doc.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }
                            }

                            // 检查缓存中是否已有格式化信息，如果没有则创建并缓存
                            val formattedInfo = documentFormattedCache.getOrPut(doc.id) {
                                FormattedDocumentInfo(
                                    date = formatDate(doc.updatedAt),
                                    time = formatTime(doc.updatedAt),
                                    size = formatFileSize(doc.fileSize)
                                )
                            }

                            DocumentItem(
                                id = doc.id.toLongOrNull() ?: 0L,
                                stringId = doc.id,
                                title = doc.title,
                                date = formattedInfo.date,
                                time = formattedInfo.time,
                                size = formattedInfo.size,
                                pageCount = doc.pageCount,
                                previewImages = previewImages,
                                isFavorite = doc.isFavorite,
                                documentType = doc.documentType,
                                ocrContent = doc.ocrContent,
                                docType = doc.docType,
                                idPhotoId = doc.idPhotoId
                            )
                        }
                        documentAdapter.submitList(documentItems)
                    }
                }
            }
        }
    }

    /**
     * 加载最近文档
     */
    private fun loadRecentDocuments() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                recentDocumentStore.refresh()
            } catch (e: Exception) {
                android.util.Log.e("HomeFragment", "Failed to refresh recent documents", e)
                _binding?.let { binding ->
                    binding.llEmptyState.visibility = View.VISIBLE
                    binding.rvRecentDocuments.visibility = View.GONE
                }
            } finally {
                // 延迟后停止刷新动画
                kotlinx.coroutines.delay(800)
                _binding?.refreshLayout?.finishRefresh()
            }
        }
    }
    
    /**
     * 注册广播接收器
     */
    private fun registerBroadcastReceiver() {
        val filter = IntentFilter("com.example.lumiscan.DOCUMENT_SAVED")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requireContext().registerReceiver(documentSavedReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            requireContext().registerReceiver(documentSavedReceiver, filter)
        }
    }
    
    /**
     * 注销广播接收器
     */
    private fun unregisterBroadcastReceiver() {
        try {
            requireContext().unregisterReceiver(documentSavedReceiver)
        } catch (e: Exception) {
            // 忽略重复注销错误
        }
    }
    
    /**
     * 格式化日期
     */
    private fun formatDate(timestamp: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(timestamp))
    }
    
    /**
     * 格式化时间
     */
    private fun formatTime(timestamp: Long): String {
        val sdf = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(timestamp))
    }
    
    /**
     * 格式化文件大小（使用 API 返回的 file_size）
     */
    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes <= 0 -> "0B"
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> String.format("%.1fKB", bytes / 1024.0)
            bytes < 1024 * 1024 * 1024 -> String.format("%.2fMB", bytes / (1024.0 * 1024.0))
            else -> String.format("%.2fGB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    private fun openDocumentDetail(document: DocumentItem) {
        // 埋点：文档打开
        DocEvents.trackOpen(requireContext(), document.stringId, EntrySource.HOME_LIST)

        if (document.docType == "id_photo" && document.idPhotoId != null) {
            val previewUrl = document.previewImages.firstOrNull()
            startActivity(
                Intent(requireContext(), IdPhotoEditActivity::class.java).apply {
                    putExtra("ID_PHOTO_ID", document.idPhotoId)
                    putExtra("PREVIEW_URL", previewUrl)
                }
            )
            return
        }

        // 根据文档类型决定跳转
        when (document.documentType) {
            DocumentType.TEXT_EXTRACT -> {
                // 文字提取文档：跳转到文字选择界面
                val text = document.ocrContent ?: ""
                val imagePath = document.previewImages.firstOrNull() ?: ""
                if (com.example.lumiscan.ui.activity.TextSelectionActivity.isPdfTextExtractResult(document.title, text)) {
                    com.example.lumiscan.ui.activity.TextSelectionActivity.startPdfTextResult(requireContext(), text, imagePath, document.stringId)
                } else {
                    com.example.lumiscan.ui.activity.TextSelectionActivity.start(requireContext(), text, imagePath, document.stringId)
                }
            }
            DocumentType.ID_CARD -> {
                // 证件扫描文档：跳转到证件预览界面
                com.example.lumiscan.ui.activity.IdCardPreviewActivity.start(
                    requireContext(),
                    document.stringId,
                    document.title
                )
            }
            DocumentType.WATERMARK_REMOVE -> {
                // 去水印文档：跳转到专属预览界面
                WatermarkPreviewActivity.start(requireContext(), document.stringId, document.title)
            }
            DocumentType.HANDWRITING_REMOVAL,
            DocumentType.PPT_SCAN,
            DocumentType.WHITEBOARD_SCAN,
            DocumentType.HANDWRITING_SCAN,
            DocumentType.NORMAL -> {
                // 普通文档/手写擦除文档/PPT扫描文档：跳转到文档详情界面
                val intent = DocumentDetailActivity.createIntent(
                    requireContext(),
                    document.stringId,
                    document.title,
                    document.date,
                    document.time,
                    document.size,
                    document.pageCount,
                    document.previewImages,
                    document.isFavorite,
                    document.docType
                )
                startActivity(intent)
            }
        }
    }

    // ==================== 活动弹窗 ====================

    /**
     * 检查并展示活动弹窗
     * 每次 App 启动仅检查一次。
     * 延迟 2 秒执行，避免与隐私弹窗、版本更新弹窗冲突。
     */
    private fun checkActivityPopups() {
        if (hasCheckedPopupThisLaunch) {
            android.util.Log.d("HomeFragment", "yyy ActivityPopup/check skipped: hasCheckedPopupThisLaunch=true")
            return
        }
        hasCheckedPopupThisLaunch = true

        val rootView = _binding?.root ?: return
        rootView.removeCallbacks(popupCheckRunnable)
        android.util.Log.d(
            "HomeFragment",
            "yyy ActivityPopup/check start: loggedIn=${SessionManager.isLoggedIn(requireContext())}, userId=${SessionManager.getUserId(requireContext())}"
        )
        rootView.postDelayed(popupCheckRunnable, 2000)
    }

    /**
     * 从服务端加载活动弹窗并展示第一个符合条件的弹窗
     */
    private fun loadActivityPopups() {
        val repo = activityPopupRepository
        if (repo == null) {
            android.util.Log.d("HomeFragment", "yyy ActivityPopup/load skipped: repository=null")
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val popups = repo.getPopupsToShow(ActivityPopupRepository.POSITION_HOME)
                android.util.Log.d("HomeFragment", "yyy ActivityPopup/load fetched: count=${popups.size}, ids=${popups.joinToString { it.id.toString() }}")
                val popupToShow = popups.firstOrNull()
                android.util.Log.d("HomeFragment", "yyy ActivityPopup/load selected: popupId=${popupToShow?.id}")
                if (popupToShow != null && isAdded) {
                    showActivityPopup(popupToShow, repo)
                } else {
                    android.util.Log.d(
                        "HomeFragment",
                        "yyy ActivityPopup/load not shown: popupId=${popupToShow?.id}, isAdded=$isAdded"
                    )
                }
            } catch (e: Exception) {
                android.util.Log.e("HomeFragment", "yyy ActivityPopup/load failed", e)
            }
        }
    }

    /**
     * 展示活动弹窗
     */
    private fun showActivityPopup(
        popup: ActivityPopupDto.PopupItem,
        repository: ActivityPopupRepository
    ) {
        val hostFragmentManager = parentFragmentManager

        // 避免重复展示
        if (hostFragmentManager.findFragmentByTag(ActivityPopupDialog.TAG) != null) {
            android.util.Log.d("HomeFragment", "yyy ActivityPopup/show skipped: dialog already showing")
            return
        }

        android.util.Log.d("HomeFragment", "yyy ActivityPopup/show popupId=${popup.id}")
        ActivityPopupDialog.newInstance(popup, repository, ActivityPopupRepository.POSITION_HOME)
            .show(hostFragmentManager, ActivityPopupDialog.TAG)
    }

    companion object {
        private const val BANNER_SCROLL_INTERVAL = 4000L // 4秒自动轮播
        private const val BANNER_CACHE_DURATION = 5 * 60 * 1000L // 5分钟客户端缓存
        private var hasCheckedPopupThisLaunch = false

        fun newInstance() = HomeFragment()
    }
}

/**
 * 文档格式化信息缓存数据类
 */
data class FormattedDocumentInfo(
    val date: String,
    val time: String,
    val size: String
)
