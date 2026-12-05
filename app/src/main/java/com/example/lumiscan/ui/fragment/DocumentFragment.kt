package com.example.lumiscan.ui.fragment

import android.animation.ValueAnimator
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.CreateDocumentRequest
import com.example.lumiscan.data.remote.dto.CreateFromFilesFile
import com.example.lumiscan.data.remote.dto.CreateFromFilesRequest
import com.example.lumiscan.data.remote.dto.CreatePageRequest
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.data.repository.IdCardRepository
import com.example.lumiscan.data.repository.IdPhotoRepository
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.data.repository.TextExtractRepository
import com.example.lumiscan.data.service.ExcelImportService
import com.example.lumiscan.data.service.PdfImportService
import com.example.lumiscan.data.service.WordImportService
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.ui.activity.DocumentDetailActivity
import com.example.lumiscan.ui.activity.DocumentSearchActivity
import com.example.lumiscan.ui.activity.FolderListActivity
import com.example.lumiscan.ui.activity.PhoneLoginActivity
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.example.lumiscan.ui.activity.ScanEditorActivity
import com.example.lumiscan.ui.activity.WatermarkPreviewActivity
import com.example.lumiscan.ui.activity.idphoto.IdPhotoEditActivity
import com.example.lumiscan.ui.adapter.DocumentFragmentAdapter
import com.example.lumiscan.data.service.DocumentService
import com.example.lumiscan.util.GlideEngine
import com.luck.picture.lib.basic.PictureSelector
import com.luck.picture.lib.config.SelectMimeType
import com.luck.picture.lib.entity.LocalMedia
import com.luck.picture.lib.interfaces.OnResultCallbackListener
import com.luck.picture.lib.interfaces.OnSelectLimitTipsListener
import com.luck.picture.lib.style.BottomNavBarStyle
import com.luck.picture.lib.style.PictureSelectorStyle
import com.luck.picture.lib.style.SelectMainStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.events.DocEvents
import com.example.lumiscan.analytics.events.PageEvents
import com.example.lumiscan.analytics.enums.EntrySource

/**
 * 文档Fragment - 显示文档列表和管理功能
 */
class DocumentFragment : Fragment() {

    // UI组件
    private lateinit var refreshContainer: LinearLayout
    private lateinit var refreshHeader: FrameLayout
    private lateinit var ivLoading: ImageView
    private lateinit var llSearch: LinearLayout
    private lateinit var llImportDocument: LinearLayout
    private lateinit var llImportImage: LinearLayout
    private lateinit var llFolderManagement: LinearLayout
    private lateinit var ivSort: ImageView
    private lateinit var ivCategoryFileType: ImageView
    private lateinit var ivCategoryPurpose: ImageView
    private lateinit var rvDocuments: RecyclerView
    private lateinit var cvBatchDelete: androidx.cardview.widget.CardView
    private lateinit var llLoadMore: LinearLayout
    private lateinit var pbLoadMore: ProgressBar
    private lateinit var tvLoadMore: TextView
    private lateinit var tvRecentTitle: TextView
    private lateinit var categoryAdapter: DocumentCategoryAdapter
    private lateinit var llEmptyState: LinearLayout
    private lateinit var tvStartScan: TextView
    private lateinit var llNotLoggedIn: LinearLayout
    private lateinit var tvPleaseLogin: TextView
    private lateinit var btnLoginNow: TextView

    // 数据和适配器
    private lateinit var documentAdapter: DocumentFragmentAdapter

    // 刷新与分页状态
    private var currentLimit = RecentDocumentStore.DEFAULT_LIMIT
    private val loadMoreStep = 20
    private val loadMoreTriggerOffsetDp = 80
    private var isLoadingMore = false
    private var hasMore = true

    // 下拉刷新相关
    private var startY = 0f
    private var isRefreshing = false
    private val maxPullDistance = 200
    private val triggerDistance = 120
    
    // 排序和分类状态
    private var sortMode = SortMode.DESCENDING // 默认降序
    private var categoryMode = CategoryMode.NONE // 默认无分类
    
    // Repository和Manager
    private lateinit var documentRepository: DocumentRepository
    private lateinit var uploadManager: FileUploadManager
    private lateinit var recentDocumentStore: RecentDocumentStore
    private lateinit var textExtractRepository: TextExtractRepository
    private lateinit var idCardRepository: IdCardRepository
    private lateinit var idPhotoRepository: IdPhotoRepository
    private lateinit var pdfImportService: PdfImportService
    private lateinit var wordImportService: WordImportService
    private lateinit var excelImportService: ExcelImportService
    private lateinit var documentService: DocumentService
    private val documentApi by lazy { RetrofitClient.getInstance().documentApi }

    // 防抖：防止重复处理
    private var isProcessing = false
    
    // 文档格式化信息缓存（文档ID -> 格式化信息）
    private val documentFormattedCache = mutableMapOf<String, com.example.lumiscan.ui.fragment.FormattedDocumentInfo>()
    
    // 文档选择器
    private lateinit var documentPickerLauncher: ActivityResultLauncher<Intent>
    
    // 文档保存广播接收器
    private val documentSavedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // 扫描保存完成，刷新文档列表
            loadDocuments(limit = currentLimit)
            showToast("文档已保存")
        }
    }

    private var pendingAction: DocumentAction? = null
    private var hasHandledPendingAction = false

    // 存储权限相关
    private var pendingActionAfterPermission: (() -> Unit)? = null
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            pendingActionAfterPermission?.invoke()
        } else {
            Toast.makeText(requireContext(), "需要存储权限才能访问相册", Toast.LENGTH_SHORT).show()
        }
        pendingActionAfterPermission = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        pendingAction = arguments?.getString(ARG_PENDING_ACTION)?.let {
            runCatching { DocumentAction.valueOf(it) }.getOrNull()
        }
        
        // 初始化Repository和Manager
        documentRepository = DocumentRepository(requireContext())
        recentDocumentStore = RecentDocumentStore.getInstance(requireContext())
        textExtractRepository = TextExtractRepository.getInstance(requireContext())
        idCardRepository = IdCardRepository.getInstance(requireContext())
        idPhotoRepository = IdPhotoRepository.getInstance(requireContext())
        uploadManager = FileUploadManager.getInstance(requireContext())
        pdfImportService = PdfImportService.getInstance(requireContext())
        wordImportService = WordImportService.getInstance(requireContext())
        excelImportService = ExcelImportService.getInstance(requireContext())
        documentService = DocumentService.getInstance(requireContext())

        // 初始化文档选择器
        documentPickerLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    handleDocumentSelected(uri)
                }
            }
        }
        
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_document, container, false)
        
        initViews(view)
        setupListeners()
        registerBroadcastReceiver()

        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupRefreshControls()
        observeRecentDocuments()
        checkLoginState()
        handlePendingActionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        // 埋点：文档页浏览
        PageEvents.trackDoc(requireContext())
        // 每次回到页面时检查登录状态
        checkLoginState()
    }

    override fun onPause() {
        super.onPause()
        // 埋点：页面离开
        PageEvents.leave(EventIds.PAGE_DOC)
    }

    private fun handlePendingActionIfNeeded() {
        if (hasHandledPendingAction) return
        val action = pendingAction ?: return
        hasHandledPendingAction = true
        pendingAction = null
        arguments?.remove(ARG_PENDING_ACTION)

        // 根据动作类型执行，需要登录检查
        when (action) {
            DocumentAction.IMPORT_DOCUMENT -> requireLoginThen { openDocumentPicker() }
            DocumentAction.IMPORT_IMAGE -> requireLoginThen { checkPermissionAndOpenGallery() }
            DocumentAction.OPEN_FOLDER_MANAGEMENT -> requireLoginThen { openFolderManagement() }
        }
    }

    fun setPendingAction(action: DocumentAction) {
        pendingAction = action
        hasHandledPendingAction = false
        if (isAdded) {
            handlePendingActionIfNeeded()
        }
    }
    
    override fun onDestroyView() {
        super.onDestroyView()
        unregisterBroadcastReceiver()
    }

    private fun initViews(view: View) {
        refreshContainer = view.findViewById(R.id.refresh_container)
        refreshHeader = view.findViewById(R.id.refresh_header)
        ivLoading = view.findViewById(R.id.iv_loading)
        llSearch = view.findViewById(R.id.ll_search)
        llImportDocument = view.findViewById(R.id.ll_import_document)
        llImportImage = view.findViewById(R.id.ll_import_image)
        llFolderManagement = view.findViewById(R.id.ll_folder_management)
        ivSort = view.findViewById(R.id.iv_sort)
        ivCategoryFileType = view.findViewById(R.id.iv_category_file_type)
        ivCategoryPurpose = view.findViewById(R.id.iv_category_purpose)
        rvDocuments = view.findViewById(R.id.rv_documents)
        cvBatchDelete = view.findViewById(R.id.cv_batch_delete)
        llLoadMore = view.findViewById(R.id.ll_load_more)
        pbLoadMore = view.findViewById(R.id.pb_load_more)
        tvLoadMore = view.findViewById(R.id.tv_load_more)
        tvRecentTitle = view.findViewById(R.id.tv_recent_title)
        llEmptyState = view.findViewById(R.id.ll_empty_state)
        tvStartScan = view.findViewById(R.id.tv_start_scan)
        llNotLoggedIn = view.findViewById(R.id.ll_not_logged_in)
        tvPleaseLogin = view.findViewById(R.id.tv_please_login)
        btnLoginNow = view.findViewById(R.id.btn_login_now)

        // 设置RecyclerView
        rvDocuments.layoutManager = LinearLayoutManager(requireContext())
        documentAdapter = DocumentFragmentAdapter()
        categoryAdapter = DocumentCategoryAdapter()
        rvDocuments.adapter = documentAdapter

        // 设置分类项点击监听
        categoryAdapter.setOnItemClickListener { category ->
            com.example.lumiscan.ui.activity.CategoryDocumentListActivity.start(
                requireContext(),
                category.categoryType,
                category.name
            )
        }

        // 初始化排序和分类按钮状态
        updateSortIcon()
        updateCategoryButtons()
    }

    private fun setupListeners() {
        // 搜索框点击
        llSearch.setOnClickListener {
            if (SessionManager.isLoggedIn(requireContext())) {
                startActivity(Intent(requireContext(), DocumentSearchActivity::class.java))
            } else {
                val dialog = com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment()
                dialog.onLoginSuccess = {
                    startActivity(Intent(requireContext(), DocumentSearchActivity::class.java))
                }
                dialog.show(parentFragmentManager, "LoginBottomSheet")
            }
        }

        // 导入文档
        llImportDocument.setOnClickListener {
            requireLoginThen { openDocumentPicker() }
        }

        // 导入图片
        llImportImage.setOnClickListener {
            requireLoginThen { checkPermissionAndOpenGallery() }
        }

        // 文件夹管理
        llFolderManagement.setOnClickListener {
            requireLoginThen { openFolderManagement() }
        }
        
        // 排序按钮（点击切换升序/降序）
        ivSort.setOnClickListener {
            // 切换排序模式
            sortMode = if (sortMode == SortMode.DESCENDING) SortMode.ASCENDING else SortMode.DESCENDING
            android.util.Log.d("DocumentFragment", "切换排序模式: $sortMode")
            categoryMode = CategoryMode.NONE // 排序时取消分类
            updateSortIcon()
            updateCategoryButtons()
            applySortAndCategory()
        }
        
        // 按文件类型分类按钮
        ivCategoryFileType.setOnClickListener {
            if (categoryMode != CategoryMode.FILE_TYPE) {
                categoryMode = CategoryMode.FILE_TYPE
                sortMode = SortMode.NONE // 分类时取消排序
                updateSortIcon()
                updateCategoryButtons()
                applySortAndCategory()
            } else {
                categoryMode = CategoryMode.NONE
                sortMode = SortMode.DESCENDING // 恢复默认降序
                updateSortIcon()
                updateCategoryButtons()
                applySortAndCategory()
            }
        }

        // 按用途分类按钮
        ivCategoryPurpose.setOnClickListener {
            if (categoryMode != CategoryMode.PURPOSE) {
                categoryMode = CategoryMode.PURPOSE
                sortMode = SortMode.NONE // 分类时取消排序
                updateSortIcon()
                updateCategoryButtons()
                applySortAndCategory()
            } else {
                categoryMode = CategoryMode.NONE
                sortMode = SortMode.DESCENDING // 恢复默认降序
                updateSortIcon()
                updateCategoryButtons()
                applySortAndCategory()
            }
        }

        // 文档项点击事件
        documentAdapter.setOnItemClickListener { document, _ ->
            openDocumentDetail(document)
        }

        // 文档选择框点击事件
        documentAdapter.setOnSelectChangeListener { document, _, _ ->
            // 跳转到文档管理界面
            com.example.lumiscan.ui.activity.DocumentManagementActivity.start(requireContext(), document.stringId)
        }
        
        // 批量删除按钮点击事件
        cvBatchDelete.setOnClickListener {
            // 这里的逻辑不再需要，因为我们会跳转到管理界面
        }

        // 立即扫描点击事件
        tvStartScan.setOnClickListener {
            try {
                com.example.lumiscan.ui.activity.UnifiedCameraActivity.start(requireContext(), com.example.lumiscan.core.camera.CameraMode.DOCUMENT_SCAN)
            } catch (e: Exception) {
                showToast("扫描功能暂未实现")
            }
        }

        // 请先登录点击事件
        tvPleaseLogin.setOnClickListener {
            navigateToLogin()
        }

        // 立即登录按钮点击事件
        btnLoginNow.setOnClickListener {
            navigateToLogin()
        }
    }

    /**
     * 跳转到登录页面
     */
    private fun navigateToLogin() {
        startActivity(Intent(requireContext(), PhoneLoginActivity::class.java))
    }

    /**
     * 显示登录提示弹窗
     */
    private fun showLoginRequiredDialog() {
        ConfirmDialogs.showLoginRequired(requireContext()) {
            navigateToLogin()
        }
    }

    /**
     * 检查登录状态，如果未登录则弹出登录弹窗，登录成功后执行回调
     */
    private fun requireLoginThen(action: () -> Unit) {
        if (SessionManager.isLoggedIn(requireContext())) {
            action()
        } else {
            val loginDialog = com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment()
            loginDialog.onLoginSuccess = {
                action()
            }
            loginDialog.show(childFragmentManager, "LoginBottomSheetDialogFragment")
        }
    }

    /**
     * 检查登录状态，根据状态显示不同的界面
     * 未登录用户也可以查看本地文档
     */
    private fun checkLoginState() {
        // 无论是否登录，都隐藏未登录提示，显示本地文档
        llNotLoggedIn.visibility = View.GONE
        loadDocuments(currentLimit)
    }

    /**
     * 配置下拉刷新与上拉加载
     */
    private fun setupRefreshControls() {
        // 使用 Glide 加载 GIF 动画
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(ivLoading)

        // 设置下拉刷新触摸监听
        rvDocuments.addOnItemTouchListener(object : RecyclerView.OnItemTouchListener {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startY = e.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (isRefreshing) return false
                        val deltaY = e.y - startY
                        val canScrollUp = rv.canScrollVertically(-1)
                        if (!canScrollUp && deltaY > 10) {
                            return true
                        }
                    }
                }
                return false
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                if (isRefreshing) return
                when (e.action) {
                    MotionEvent.ACTION_MOVE -> {
                        val deltaY = e.y - startY
                        if (deltaY > 0) {
                            val pullDistance = (deltaY * 0.4f).coerceAtMost(maxPullDistance.toFloat())
                            updateRefreshHeader(pullDistance.toInt())
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val currentHeight = refreshHeader.layoutParams.height
                        if (currentHeight >= triggerDistance) {
                            startRefresh()
                        } else if (currentHeight > 0) {
                            animateHeaderHeight(currentHeight, 0)
                        }
                    }
                }
            }

            override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {}
        })

        // 使用 RecyclerView 的滑动监听实现上拉加载更多
        rvDocuments.addOnScrollListener(createLoadMoreScrollListener())
    }

    private fun updateRefreshHeader(height: Int) {
        val params = refreshHeader.layoutParams
        params.height = height
        refreshHeader.layoutParams = params
    }

    private fun startRefresh() {
        isRefreshing = true
        animateHeaderHeight(refreshHeader.layoutParams.height, triggerDistance)
        refreshDocuments(showRefreshing = true)
    }

    private fun stopRefresh() {
        animateHeaderHeight(refreshHeader.layoutParams.height, 0) {
            isRefreshing = false
        }
    }

    private fun animateHeaderHeight(from: Int, to: Int, onEnd: (() -> Unit)? = null) {
        ValueAnimator.ofInt(from, to).apply {
            duration = 250
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val value = animator.animatedValue as Int
                updateRefreshHeader(value)
            }
            if (onEnd != null) {
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        onEnd()
                    }
                })
            }
            start()
        }
    }

    private fun createLoadMoreScrollListener(): RecyclerView.OnScrollListener {
        return object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                if (dy <= 0) return // 只处理向下滑动

                val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
                val totalItemCount = layoutManager.itemCount
                val lastVisibleItem = layoutManager.findLastVisibleItemPosition()

                // 当滑动到最后几个item时触发加载更多
                if (totalItemCount > 0 && lastVisibleItem >= totalItemCount - 3
                    && !isLoadingMore && hasMore && !isRefreshing) {
                    loadMoreDocuments()
                }
            }
        }
    }

    private fun refreshDocuments(showRefreshing: Boolean = true) {
        if (isLoadingMore) return
        hasMore = true
        currentLimit = RecentDocumentStore.DEFAULT_LIMIT
        llLoadMore.visibility = View.GONE
        loadDocuments(limit = currentLimit, isRefresh = showRefreshing)
    }

    private fun loadMoreDocuments() {
        if (isLoadingMore || !hasMore) return
        val nextLimit = currentLimit + loadMoreStep
        isLoadingMore = true
        showLoadMoreLoading()
        loadDocuments(limit = nextLimit, isLoadMore = true, previousLimit = currentLimit)
    }
    
    /**
     * 更新排序图标
     */
    private fun updateSortIcon() {
        when (sortMode) {
            SortMode.ASCENDING -> ivSort.setImageResource(R.drawable.ascending_order)
            SortMode.DESCENDING -> ivSort.setImageResource(R.drawable.descending_order_sort)
            SortMode.NONE -> ivSort.setImageResource(R.drawable.descending_order_sort)
        }
    }
    
    /**
     * 更新分类按钮状态
     */
    private fun updateCategoryButtons() {
        // 按文件类型分类按钮
        if (categoryMode == CategoryMode.FILE_TYPE) {
            ivCategoryFileType.setImageResource(R.drawable.ic_file_type_selected)
        } else {
            ivCategoryFileType.setImageResource(R.drawable.ic_file_type)
        }
        
        // 按用途分类按钮
        if (categoryMode == CategoryMode.PURPOSE) {
            ivCategoryPurpose.setImageResource(R.drawable.ic_file_purpose_selected)
        } else {
            ivCategoryPurpose.setImageResource(R.drawable.ic_file_purpose)
        }
    }
    
    /**
     * 应用排序和分类
     * 直接处理当前缓存的数据，不依赖 StateFlow 重新发射
     */
    private fun applySortAndCategory() {
        // 获取当前缓存的文档列表
        val documents = recentDocumentStore.documents.value

        android.util.Log.d("DocumentFragment", "应用排序/分类: sortMode=$sortMode, categoryMode=$categoryMode, 文档数=${documents.size}")

        if (categoryMode == CategoryMode.PURPOSE) {
            // 切换到用途分类视图
            rvDocuments.adapter = categoryAdapter
            tvRecentTitle.text = "用途分类"

            // 计算分类数量 - 使用更准确的判断逻辑
            val idCardCount = documents.count { doc ->
                doc.documentType == DocumentType.ID_CARD ||
                doc.docType == "id_photo" ||
                doc.docType?.startsWith("certificate") == true ||
                doc.title.contains("证件") ||
                doc.title.contains("身份证") ||
                doc.title.contains("护照") ||
                doc.title.contains("驾照")
            }
            val contractCount = documents.count { doc ->
                doc.folderId == "contracts" ||
                doc.title.contains("合同") ||
                doc.title.contains("协议")
            }
            val invoiceCount = documents.count { doc ->
                doc.folderId == "invoices" ||
                doc.title.contains("发票") ||
                doc.title.contains("报销") ||
                doc.title.contains("票据")
            }
            val homeworkCount = documents.count { doc ->
                doc.folderId == "homework" ||
                doc.title.contains("作业") ||
                doc.title.contains("试卷") ||
                doc.title.contains("练习")
            }

            val categories = listOf(
                DocumentCategory("证件照", idCardCount, R.drawable.ic_id_card, R.drawable.bg_icon_orange,
                    com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_ID_CARD),
                DocumentCategory("合同文件", contractCount, R.drawable.ic_document, R.drawable.bg_icon_purple,
                    com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_CONTRACT),
                DocumentCategory("发票文件", invoiceCount, R.drawable.ic_document_file, R.drawable.bg_icon_blue,
                    com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_INVOICE),
                DocumentCategory("作业文件", homeworkCount, R.drawable.ic_edit_doc, R.drawable.bg_icon_indigo,
                    com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_HOMEWORK)
            )
            categoryAdapter.submitList(categories)

            // 分类模式下隐藏加载更多
            llLoadMore.visibility = View.GONE
            cvBatchDelete.visibility = View.GONE
            llEmptyState.visibility = View.GONE
            rvDocuments.visibility = View.VISIBLE

        } else if (categoryMode == CategoryMode.FILE_TYPE) {
            // 切换到文件类型分类视图
            rvDocuments.adapter = categoryAdapter
            tvRecentTitle.text = "文件类型"

            // 计算分类数量 - 使用 docType 字段更准确判断
            val pdfCount = documents.count { doc ->
                doc.docType == "pdf" ||
                doc.title.endsWith(".pdf", ignoreCase = true)
            }
            val wordCount = documents.count { doc ->
                doc.docType == "word" ||
                doc.title.endsWith(".doc", ignoreCase = true) ||
                doc.title.endsWith(".docx", ignoreCase = true)
            }
            val excelCount = documents.count { doc ->
                doc.docType == "excel" ||
                doc.title.endsWith(".xls", ignoreCase = true) ||
                doc.title.endsWith(".xlsx", ignoreCase = true)
            }
            // 其他类型归入最近文件
            val recentCount = documents.count { doc ->
                val isPdf = doc.docType == "pdf" || doc.title.endsWith(".pdf", ignoreCase = true)
                val isWord = doc.docType == "word" || doc.title.endsWith(".doc", ignoreCase = true) || doc.title.endsWith(".docx", ignoreCase = true)
                val isExcel = doc.docType == "excel" || doc.title.endsWith(".xls", ignoreCase = true) || doc.title.endsWith(".xlsx", ignoreCase = true)
                !isPdf && !isWord && !isExcel
            }

            val categories = listOf(
                DocumentCategory("最近文件", recentCount, R.drawable.ic_history, R.drawable.bg_icon_circle_blue,
                    com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_RECENT),
                DocumentCategory("PDF 文件", pdfCount, R.drawable.ic_pdf, R.drawable.bg_icon_circle_red,
                    com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_PDF),
                DocumentCategory("Word 文件", wordCount, R.drawable.ic_word, R.drawable.bg_icon_circle_blue,
                    com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_WORD),
                DocumentCategory("Excel 文件", excelCount, R.drawable.ic_excel, R.drawable.bg_icon_circle_green,
                    com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_EXCEL)
            )
            categoryAdapter.submitList(categories)

            // 分类模式下隐藏加载更多
            llLoadMore.visibility = View.GONE
            cvBatchDelete.visibility = View.GONE
            llEmptyState.visibility = View.GONE
            rvDocuments.visibility = View.VISIBLE

        } else {
            // 切换回文档列表视图
            if (rvDocuments.adapter != documentAdapter) {
                rvDocuments.adapter = documentAdapter
            }
            tvRecentTitle.text = getString(R.string.document_recent_title)

            // 根据排序模式排序
            val sortedDocuments = when (sortMode) {
                SortMode.ASCENDING -> documents.sortedBy { documentTimestamp(it) }
                SortMode.DESCENDING -> documents.sortedByDescending { documentTimestamp(it) }
                SortMode.NONE -> documents
            }

            val currentCount = sortedDocuments.size
            hasMore = currentCount >= currentLimit

            if (currentCount == 0) {
                llEmptyState.visibility = View.VISIBLE
                rvDocuments.visibility = View.GONE
                llLoadMore.visibility = View.GONE
                // 未登录时显示登录按钮
                btnLoginNow.visibility = if (SessionManager.isLoggedIn(requireContext())) View.GONE else View.VISIBLE
            } else {
                llEmptyState.visibility = View.GONE
                rvDocuments.visibility = View.VISIBLE
                updateLoadMoreFooter(currentCount)
            }

            val items = sortedDocuments.map { doc ->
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
                    com.example.lumiscan.ui.fragment.FormattedDocumentInfo(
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
            documentAdapter.submitList(items)
            updateBatchDeleteButton()
        }
    }

    private fun documentTimestamp(document: Document): Long {
        return if (document.updatedAt > 0) document.updatedAt else document.createdAt
    }

    private fun observeRecentDocuments() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                recentDocumentStore.documents.collectLatest { documents ->
                    android.util.Log.d("DocumentFragment", "观察到文档数量: ${documents.size}, 当前排序模式: $sortMode")
                    
                    if (categoryMode == CategoryMode.PURPOSE) {
                        // 切换到分类视图
                        rvDocuments.adapter = categoryAdapter
                        tvRecentTitle.text = "用途分类"

                        // 计算分类数量 - 使用更准确的判断逻辑
                        val idCardCount = documents.count { doc ->
                            doc.documentType == DocumentType.ID_CARD ||
                            doc.docType == "id_photo" ||
                            doc.docType?.startsWith("certificate") == true ||
                            doc.title.contains("证件") ||
                            doc.title.contains("身份证") ||
                            doc.title.contains("护照") ||
                            doc.title.contains("驾照")
                        }
                        val contractCount = documents.count { doc ->
                            doc.folderId == "contracts" ||
                            doc.title.contains("合同") ||
                            doc.title.contains("协议")
                        }
                        val invoiceCount = documents.count { doc ->
                            doc.folderId == "invoices" ||
                            doc.title.contains("发票") ||
                            doc.title.contains("报销") ||
                            doc.title.contains("票据")
                        }
                        val homeworkCount = documents.count { doc ->
                            doc.folderId == "homework" ||
                            doc.title.contains("作业") ||
                            doc.title.contains("试卷") ||
                            doc.title.contains("练习")
                        }

                        val categories = listOf(
                            DocumentCategory("证件照", idCardCount, R.drawable.ic_id_card, R.drawable.bg_icon_orange,
                                com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_ID_CARD),
                            DocumentCategory("合同文件", contractCount, R.drawable.ic_document, R.drawable.bg_icon_purple,
                                com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_CONTRACT),
                            DocumentCategory("发票文件", invoiceCount, R.drawable.ic_document_file, R.drawable.bg_icon_blue,
                                com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_INVOICE),
                            DocumentCategory("作业文件", homeworkCount, R.drawable.ic_edit_doc, R.drawable.bg_icon_indigo,
                                com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_HOMEWORK)
                        )
                        categoryAdapter.submitList(categories)

                        // 分类模式下隐藏加载更多
                        llLoadMore.visibility = View.GONE
                        cvBatchDelete.visibility = View.GONE

                    } else if (categoryMode == CategoryMode.FILE_TYPE) {
                        // 切换到文件类型分类视图
                        rvDocuments.adapter = categoryAdapter
                        tvRecentTitle.text = "文件类型"

                        // 计算分类数量 - 使用 docType 字段更准确判断
                        val pdfCount = documents.count { doc ->
                            doc.docType == "pdf" ||
                            doc.title.endsWith(".pdf", ignoreCase = true)
                        }
                        val wordCount = documents.count { doc ->
                            doc.docType == "word" ||
                            doc.title.endsWith(".doc", ignoreCase = true) ||
                            doc.title.endsWith(".docx", ignoreCase = true)
                        }
                        val excelCount = documents.count { doc ->
                            doc.docType == "excel" ||
                            doc.title.endsWith(".xls", ignoreCase = true) ||
                            doc.title.endsWith(".xlsx", ignoreCase = true)
                        }
                        // 其他类型归入最近文件
                        val recentCount = documents.count { doc ->
                            val isPdf = doc.docType == "pdf" || doc.title.endsWith(".pdf", ignoreCase = true)
                            val isWord = doc.docType == "word" || doc.title.endsWith(".doc", ignoreCase = true) || doc.title.endsWith(".docx", ignoreCase = true)
                            val isExcel = doc.docType == "excel" || doc.title.endsWith(".xls", ignoreCase = true) || doc.title.endsWith(".xlsx", ignoreCase = true)
                            !isPdf && !isWord && !isExcel
                        }

                        val categories = listOf(
                            DocumentCategory("最近文件", recentCount, R.drawable.ic_history, R.drawable.bg_icon_circle_blue,
                                com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_RECENT),
                            DocumentCategory("PDF 文件", pdfCount, R.drawable.ic_pdf, R.drawable.bg_icon_circle_red,
                                com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_PDF),
                            DocumentCategory("Word 文件", wordCount, R.drawable.ic_word, R.drawable.bg_icon_circle_blue,
                                com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_WORD),
                            DocumentCategory("Excel 文件", excelCount, R.drawable.ic_excel, R.drawable.bg_icon_circle_green,
                                com.example.lumiscan.ui.activity.CategoryDocumentListActivity.CATEGORY_EXCEL)
                        )
                        categoryAdapter.submitList(categories)

                        // 分类模式下隐藏加载更多
                        llLoadMore.visibility = View.GONE
                        cvBatchDelete.visibility = View.GONE

                    } else {
                        // 切换回文档列表视图
                        if (rvDocuments.adapter != documentAdapter) {
                            rvDocuments.adapter = documentAdapter
                        }
                        tvRecentTitle.text = getString(R.string.document_recent_title)
                        
                        // 根据排序模式排序（优先使用更新时间，缺失时回退创建时间）
                        val sortedDocuments = when (sortMode) {
                            SortMode.ASCENDING -> documents.sortedBy { documentTimestamp(it) }
                            SortMode.DESCENDING -> documents.sortedByDescending { documentTimestamp(it) }
                            SortMode.NONE -> documents // 分类模式下不排序
                        }
                        
                        // 打印前3个文档的时间戳用于调试
                        sortedDocuments.take(3).forEachIndexed { index, doc ->
                            android.util.Log.d("DocumentFragment", "文档[$index]: ${doc.title}, 时间: ${doc.updatedAt}")
                        }
                        
                        val currentCount = sortedDocuments.size
                        hasMore = currentCount >= currentLimit
    
                        if (currentCount == 0) {
                            llEmptyState.visibility = View.VISIBLE
                            rvDocuments.visibility = View.GONE
                            llLoadMore.visibility = View.GONE
                            // 未登录时显示登录按钮
                            btnLoginNow.visibility = if (SessionManager.isLoggedIn(requireContext())) View.GONE else View.VISIBLE
                        } else {
                            llEmptyState.visibility = View.GONE
                            rvDocuments.visibility = View.VISIBLE
                            updateLoadMoreFooter(currentCount)
                        }

                        val items = sortedDocuments.map { doc ->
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
                                com.example.lumiscan.ui.fragment.FormattedDocumentInfo(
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
                        documentAdapter.submitList(items)
                        updateBatchDeleteButton()
                    }
                }
            }
        }
    }

    private fun loadDocuments(
        limit: Int = currentLimit,
        isRefresh: Boolean = false,
        isLoadMore: Boolean = false,
        previousLimit: Int = currentLimit
    ) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                recentDocumentStore.refresh(limit)
                currentLimit = limit
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (isLoadMore) {
                    currentLimit = previousLimit
                    showToast("加载更多失败: ${e.message}")
                } else {
                    showToast("加载文档失败: ${e.message}")
                }
            } finally {
                if (isRefresh) {
                    // 延迟后停止刷新动画
                    kotlinx.coroutines.delay(800)
                    stopRefresh()
                }
                if (isLoadMore) {
                    isLoadingMore = false
                    hideLoadMoreLoading()
                }
            }
        }
    }
    
    /**
     * 打开文档选择器
     */
    private fun openDocumentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            // 支持的文档类型
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/pdf",
                "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "text/plain"
            ))
        }
        // 添加转场动画
        val options = androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(
            requireContext(),
            R.anim.right_in_activity,
            0
        )
        documentPickerLauncher.launch(intent, options)
    }
    
    /**
     * 检查存储权限并打开相册
     */
    private fun checkPermissionAndOpenGallery() {
        if (hasStoragePermission()) {
            openImagePicker()
        } else {
            pendingActionAfterPermission = { openImagePicker() }
            requestStoragePermission()
        }
    }

    /**
     * 检查是否有存储权限
     */
    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * 请求存储权限
     */
    private fun requestStoragePermission() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        storagePermissionLauncher.launch(permissions)
    }

    /**
     * 打开图片选择器
     * 使用 PictureSelector 库，与相机扫描模式的相册功能一致
     */
    private fun openImagePicker() {
        // 最多可选9张图片
        val maxSelectNum = 9

        // 配置选择器样式，显示数字选择计数器 (1, 2, 3...)
        val mainStyle = SelectMainStyle().apply {
            setSelectNumberStyle(true)
            setSelectBackground(R.drawable.bg_picture_num_selector)
            setAdapterSelectTextColor(0xFFFFFFFF.toInt())
            // 设置底部确定按钮文字格式，显示 "已选 1/9"
            setSelectText(R.string.ps_send_num)
        }
        // 配置底部栏样式，显示选中数量
        val bottomStyle = BottomNavBarStyle().apply {
            setBottomSelectNumTextSize(14)
            setBottomSelectNumTextColor(0xFFFFFFFF.toInt())
            setCompleteCountTips(true)
        }
        val selectorStyle = PictureSelectorStyle().apply {
            setSelectMainStyle(mainStyle)
            setBottomBarStyle(bottomStyle)
        }

        PictureSelector.create(requireActivity())
            .openGallery(SelectMimeType.ofImage())
            .setMaxSelectNum(maxSelectNum)
            .isDisplayCamera(false)
            .setImageEngine(GlideEngine.createGlideEngine())
            .setSelectorUIStyle(selectorStyle)
            .setSelectLimitTipsListener(OnSelectLimitTipsListener { context, _, _, _ ->
                Toast.makeText(context, "最多只能选择9张图片", Toast.LENGTH_SHORT).show()
                true
            })
            .forResult(object : OnResultCallbackListener<LocalMedia> {
                override fun onResult(result: ArrayList<LocalMedia>?) {
                    val imagePaths = result?.mapNotNull { media ->
                        media.realPath ?: media.path
                    } ?: emptyList()
                    if (imagePaths.isNotEmpty()) {
                        handleGalleryImagePaths(imagePaths)
                    }
                }

                override fun onCancel() {
                    // 用户取消
                }
            })
    }
    
    /**
     * 打开文件夹管理界面
     */
    private fun openFolderManagement() {
        val intent = Intent(requireContext(), FolderListActivity::class.java)
        startActivity(intent)
    }
    
    /**
     * 处理选中的文档
     * PDF文件：使用PdfImportService将PDF转换为图片并创建文档
     * Word文件：使用WordImportService将Word转换为图片并创建文档（PDF中转更稳定）
     * Excel文件：使用ExcelImportService将Excel转换为图片并创建文档（PDF中转更稳定）
     * 其他文档：上传到OSS并创建云端文档
     */
    private fun handleDocumentSelected(uri: Uri) {
        val fileName = getFileName(uri)
        val mimeType = requireContext().contentResolver.getType(uri)
        val fileExt = fileName.substringAfterLast('.', "").lowercase()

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

        when {
            isPdf -> handlePdfDocumentImport(uri, fileName)
            isWord -> handleWordDocumentImport(uri, fileName)
            isExcel -> handleExcelDocumentImport(uri, fileName)
            else -> handleOtherDocumentImport(uri, fileName)
        }
    }

    /**
     * 处理Word文档导入
     * 将Word转换为图片，然后走图片文档流程（无需AI增强）
     */
    private fun handleWordDocumentImport(uri: Uri, fileName: String) {
        val progressDialog = android.app.ProgressDialog(requireContext()).apply {
            setMessage("正在解析Word文件...")
            setCancelable(false)
            show()
        }

        val fileExt = fileName.substringAfterLast('.', "").uppercase().ifEmpty { "DOCX" }
        val sdf = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault())
        val timestamp = sdf.format(java.util.Date())
        val importTitle = "导入（$fileExt）$timestamp"

        lifecycleScope.launch {
            try {
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    wordImportService.importWordAndCreateDocument(
                        wordUri = uri,
                        customTitle = importTitle,
                        folderId = null,
                        progressCallback = { progressMessage ->
                            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                progressDialog.setMessage(progressMessage)
                            }
                        }
                    )
                }

                progressDialog.dismiss()

                result.onSuccess { document ->
                    showToast("Word导入成功: ${document.title}")
                    loadDocuments(limit = currentLimit)
                    navigateToDocumentDetail(document)
                }.onFailure { error ->
                    showToast("Word导入失败: ${error.message}")
                }
            } catch (e: Exception) {
                progressDialog.dismiss()
                android.util.Log.e("DocumentFragment", "Word import failed", e)
                showToast("Word导入失败: ${e.message}")
            }
        }
    }

    /**
     * 处理PDF文档导入
     * 将PDF转换为图片并创建文档，与扫描相机界面的导入PDF功能一致
     */
    private fun handlePdfDocumentImport(uri: Uri, fileName: String) {
        // 显示进度对话框
        val progressDialog = android.app.ProgressDialog(requireContext()).apply {
            setMessage("正在解析PDF文件...")
            setCancelable(false)
            show()
        }

        lifecycleScope.launch {
            try {
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    pdfImportService.importPdfAndCreateDocument(
                        pdfUri = uri,
                        progressCallback = { progressMessage ->
                            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                progressDialog.setMessage(progressMessage)
                            }
                        }
                    )
                }

                progressDialog.dismiss()

                result.onSuccess { document ->
                    showToast("PDF导入成功: ${document.title}")
                    // 刷新文档列表
                    loadDocuments(limit = currentLimit)
                    // 跳转到文档详情页
                    navigateToDocumentDetail(document)
                }.onFailure { error ->
                    showToast("PDF导入失败: ${error.message}")
                }
            } catch (e: Exception) {
                progressDialog.dismiss()
                android.util.Log.e("DocumentFragment", "PDF import failed", e)
                showToast("PDF导入失败: ${e.message}")
            }
        }
    }

    /**
     * 处理Excel文档导入
     * 使用PDF中转方式：Excel -> PDF -> 图片，更稳定
     */
    private fun handleExcelDocumentImport(uri: Uri, fileName: String) {
        val progressDialog = android.app.ProgressDialog(requireContext()).apply {
            setMessage("正在解析Excel文件...")
            setCancelable(false)
            show()
        }

        val fileExt = fileName.substringAfterLast('.', "").uppercase().ifEmpty { "XLSX" }
        val sdf = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.getDefault())
        val timestamp = sdf.format(java.util.Date())
        val importTitle = "导入（$fileExt）$timestamp"

        lifecycleScope.launch {
            try {
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    excelImportService.importExcelAndCreateDocument(
                        excelUri = uri,
                        customTitle = importTitle,
                        folderId = null,
                        progressCallback = { progressMessage ->
                            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                progressDialog.setMessage(progressMessage)
                            }
                        }
                    )
                }

                progressDialog.dismiss()

                result.onSuccess { document ->
                    showToast("Excel导入成功: ${document.title}")
                    loadDocuments(limit = currentLimit)
                    navigateToDocumentDetail(document)
                }.onFailure { error ->
                    showToast("Excel导入失败: ${error.message}")
                }
            } catch (e: Exception) {
                progressDialog.dismiss()
                android.util.Log.e("DocumentFragment", "Excel import failed", e)
                showToast("Excel导入失败: ${e.message}")
            }
        }
    }

    /**
     * 跳转到文档详情页
     */
    private fun navigateToDocumentDetail(document: Document) {
        // Word/Excel/PDF类型允许pages为空
        val isOfficeDocument = document.docType in listOf("word", "excel", "pdf")
        if (document.pages.isEmpty() && !isOfficeDocument) {
            showToast("文档数据异常")
            return
        }

        // 提取页面图片路径
        val previewImages = document.pages.map { it.imagePath }

        // 格式化日期和时间
        val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
        val timeFormat = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        val date = java.util.Date(document.createdAt)
        val dateStr = dateFormat.format(date)
        val timeStr = timeFormat.format(date)

        val intent = DocumentDetailActivity.createIntent(
            context = requireContext(),
            id = document.id,
            title = document.title,
            date = dateStr,
            time = timeStr,
            size = "",
            pageCount = document.pages.size,
            previewImages = previewImages,
            isFavorite = false,
            docType = document.docType
        )

        startActivity(intent)
    }

    /**
     * 处理其他类型文档导入（非PDF）
     * Word/Excel等文件直接作为attachment保存，不需要转换
     */
    private fun handleOtherDocumentImport(uri: Uri, fileName: String) {
        lifecycleScope.launch {
            try {
                showToast("正在导入文档: $fileName")

                // 1. 保存到本地临时目录
                val localFile = saveUriToLocalFile(uri, fileName)
                if (localFile == null) {
                    showToast("文件保存失败")
                    return@launch
                }

                // 从文件名获取文件格式和文档类型
                val fileExt = fileName.substringAfterLast('.', "").lowercase()
                val docType = getDocTypeFromExtension(fileExt)
                val mimeType = getMimeTypeFromExtension(fileExt)

                // 2. 如果用户已登录，上传到OSS并创建文档
                if (SessionManager.isLoggedIn(requireContext())) {
                    val uploadResult = uploadManager.uploadFile(
                        localFilePath = localFile.absolutePath,
                        fileType = LocalFileEntity.TYPE_DOCUMENT
                    )

                    if (uploadResult.isSuccess) {
                        val result = uploadResult.getOrThrow()

                        // 3. 创建云端文档（使用正确的docType和mimeType）
                        createCloudDocumentFromFiles(fileName, listOf(result.ossUrl), docType, mimeType)

                        showToast("文档导入成功: $fileName")
                        loadDocuments(limit = currentLimit)
                    } else {
                        showToast(OSSManager.getUserFriendlyError(uploadResult.exceptionOrNull()))
                    }
                } else {
                    showToast("请先登录以同步文档到云端")
                }
            } catch (e: Exception) {
                android.util.Log.e("DocumentFragment", "Document import failed", e)
                showToast(OSSManager.getUserFriendlyError(e))
            }
        }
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
     * 处理从相册选中的图片路径列表
     * 与相机扫描模式的相册功能流程一致：先用原图快速创建文档并跳转，后台再进行AI增强
     */
    private fun handleGalleryImagePaths(imagePaths: List<String>) {
        if (imagePaths.isEmpty()) return
        createDocumentAndNavigateFast(imagePaths)
    }

    /**
     * 快速创建文档并跳转到详情页
     * 先用原图快速创建本地文档，立即跳转给用户反馈，然后在详情页后台进行AI增强
     * 与 DocumentScanFragment.createDocumentAndNavigateFast() 流程一致
     */
    private fun createDocumentAndNavigateFast(imagePaths: List<String>) {
        if (isProcessing) return
        isProcessing = true

        showToast("正在创建文档...")

        lifecycleScope.launch {
            // 用原图快速创建本地文档（不进行AI增强）
            val result = withContext(Dispatchers.IO) {
                documentService.createLocal(imagePaths)
            }

            isProcessing = false

            result.onSuccess { document ->
                // 立即跳转到文档详情页，传递原图路径和需要后台增强的标记
                val intent = Intent(requireContext(), DocumentDetailActivity::class.java).apply {
                    putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_ID, document.id)
                    putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_TITLE, document.title)
                    putExtra(DocumentDetailActivity.EXTRA_FROM_SCAN, true)
                    putExtra(DocumentDetailActivity.EXTRA_NEED_ENHANCE, true)
                    // 预览图片使用原图（先显示原图）
                    putStringArrayListExtra(
                        DocumentDetailActivity.EXTRA_DOCUMENT_PREVIEW_IMAGES,
                        ArrayList(document.pages.map { it.imagePath })
                    )
                    // 传递原图路径用于后台增强处理
                    putStringArrayListExtra(
                        DocumentDetailActivity.EXTRA_ORIGINAL_IMAGE_PATHS,
                        ArrayList(document.pages.map { it.imagePath })
                    )
                }
                startActivity(intent)
            }.onFailure { error ->
                showToast("创建文档失败: ${error.message}")
            }
        }
    }
    
    /**
     * 保存URI内容到本地文件
     */
    private fun saveUriToLocalFile(uri: Uri, fileName: String): File? {
        return try {
            val tempDir = File(FileUtil.getDocumentsDir(requireContext()), "temp")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }
            
            val timestamp = System.currentTimeMillis()
            val safeFileName = fileName.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
            val localFile = File(tempDir, "${timestamp}_$safeFileName")
            
            requireContext().contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(localFile).use { output ->
                    input.copyTo(output)
                }
            }
            
            localFile
        } catch (e: Exception) {
            android.util.Log.e("DocumentFragment", "Failed to save URI to local file", e)
            null
        }
    }
    
    /**
     * 创建云端文档
     */
    private suspend fun createCloudDocument(title: String, imageUrls: List<String>) {
        try {
            val token = SessionManager.token(requireContext())
            if (token.isNullOrEmpty()) {
                android.util.Log.e("DocumentFragment", "❌ Cannot create cloud document: No auth token")
                lifecycleScope.launch {
                    showToast("创建云端文档失败：未登录")
                }
                return
            }
            
            val authHeader = "Bearer $token"
            
            val pages = imageUrls.mapIndexed { index, url ->
                CreatePageRequest(imageUrl = url, order = index + 1)
            }
            
            val request = CreateDocumentRequest(
                title = title,
                folderId = null,
                pages = pages
            )
            
            android.util.Log.d("DocumentFragment", "==================== 创建云端文档 ====================")
            android.util.Log.d("DocumentFragment", "📄 标题: $title")
            android.util.Log.d("DocumentFragment", "📸 页面数: ${pages.size}")
            pages.forEachIndexed { index, page ->
                android.util.Log.d("DocumentFragment", "  页面 ${index + 1}: ${page.imageUrl}")
            }
            
            val response = documentApi.createDocument(authHeader, request)
            
            android.util.Log.d("DocumentFragment", "📡 API响应: HTTP ${response.code()}")
            
            if (response.isSuccessful) {
                val body = response.body()
                android.util.Log.d("DocumentFragment", "📦 响应体: code=${body?.code}, message=${body?.message}")
                
                if (body?.code == 0) {
                    android.util.Log.d("DocumentFragment", "✅ 云端文档创建成功!")
                    android.util.Log.d("DocumentFragment", "  文档ID: ${body.data?.id}")
                    android.util.Log.d("DocumentFragment", "====================================================")
                    
                    lifecycleScope.launch {
                        showToast("云端文档创建成功")
                    }
                } else {
                    android.util.Log.e("DocumentFragment", "❌ API返回错误码: ${body?.code}")
                    android.util.Log.e("DocumentFragment", "❌ 错误信息: ${body?.message}")
                    android.util.Log.d("DocumentFragment", "====================================================")
                    
                    lifecycleScope.launch {
                        showToast("创建云端文档失败: ${body?.message}")
                    }
                }
            } else {
                android.util.Log.e("DocumentFragment", "❌ HTTP请求失败: ${response.code()} ${response.message()}")
                android.util.Log.e("DocumentFragment", "❌ 错误内容: ${response.errorBody()?.string()}")
                android.util.Log.d("DocumentFragment", "====================================================")
                
                lifecycleScope.launch {
                    showToast("创建云端文档失败: HTTP ${response.code()}")
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentFragment", "❌ 创建云端文档异常: ${e.javaClass.simpleName}: ${e.message}", e)
            android.util.Log.d("DocumentFragment", "====================================================")

            lifecycleScope.launch {
                showToast("创建云端文档异常: ${e.message}")
            }
        }
    }

    /**
     * 使用 create-from-files API 创建云端文档
     * 用于 Word/Excel 等非图片文档，使用 attachment 类型
     *
     * @param title 文档标题
     * @param fileUrls 文件URL列表
     * @param docType 文档类型：word, excel, file_other 等
     * @param mimeType 文件MIME类型
     */
    private suspend fun createCloudDocumentFromFiles(
        title: String,
        fileUrls: List<String>,
        docType: String,
        mimeType: String
    ) {
        try {
            val token = SessionManager.token(requireContext())
            if (token.isNullOrEmpty()) {
                android.util.Log.e("DocumentFragment", "Cannot create cloud document: No auth token")
                lifecycleScope.launch {
                    showToast("创建云端文档失败：未登录")
                }
                return
            }

            val authHeader = "Bearer $token"

            // 判断是否为附件类型（Word/Excel等非图片文档需要使用attachment类型）
            val isAttachment = docType in listOf("word", "excel", "file_other")

            // 构建文件列表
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
                folderId = null,
                files = files
            )

            android.util.Log.d("DocumentFragment", "创建云端文档: title=$title, docType=$docType, type=${if (isAttachment) "attachment" else "page"}")

            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                android.util.Log.d("DocumentFragment", "云端文档创建成功, documentId=${response.body()?.data?.documentId}")
                lifecycleScope.launch {
                    showToast("云端文档创建成功")
                }
            } else {
                val errorMsg = response.body()?.message ?: response.errorBody()?.string() ?: "未知错误"
                android.util.Log.e("DocumentFragment", "创建云端文档失败: $errorMsg")
                lifecycleScope.launch {
                    showToast("创建云端文档失败: $errorMsg")
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentFragment", "创建云端文档异常", e)
            lifecycleScope.launch {
                showToast("创建云端文档异常: ${e.message}")
            }
        }
    }

    /**
     * 获取文件名
     */
    private fun getFileName(uri: Uri): String {
        var fileName = "未知文件"
        requireContext().contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) {
                    fileName = cursor.getString(nameIndex)
                }
            }
        }
        return fileName
    }
    
    private fun showLoadMoreLoading() {
        llLoadMore.visibility = View.VISIBLE
        pbLoadMore.visibility = View.VISIBLE
        tvLoadMore.text = "正在加载..."
    }

    private fun showNoMoreData() {
        llLoadMore.visibility = View.VISIBLE
        pbLoadMore.visibility = View.GONE
        tvLoadMore.text = "没有更多文档了"
    }

    private fun hideLoadMoreLoading() {
        if (hasMore) {
            llLoadMore.visibility = View.GONE
        } else {
            showNoMoreData()
        }
    }

    private fun updateLoadMoreFooter(currentCount: Int) {
        if (currentCount <= 0) {
            llLoadMore.visibility = View.GONE
            return
        }
        if (isLoadingMore) {
            showLoadMoreLoading()
            return
        }
        if (hasMore) {
            llLoadMore.visibility = View.GONE
        } else {
            showNoMoreData()
        }
    }
    
    /**
     * 更新批量删除按钮显示状态
     */
    private fun updateBatchDeleteButton() {
        val selectedCount = documentAdapter.getSelectedDocuments().size
        cvBatchDelete.visibility = if (selectedCount > 0) View.VISIBLE else View.GONE
    }
    
    /**
     * 显示批量删除确认对话框
     */
    private fun showBatchDeleteConfirmDialog(selectedDocuments: List<DocumentItem>) {
        ConfirmDialogs.showDelete(
            context = requireContext(),
            message = "确定要删除选中的 ${selectedDocuments.size} 个文档吗？此操作不可恢复。"
        ) {
            performBatchDelete(selectedDocuments)
        }
    }
    
    /**
     * 执行批量删除
     */
    private fun performBatchDelete(selectedDocuments: List<DocumentItem>) {
        lifecycleScope.launch {
            try {
                showToast("正在删除 ${selectedDocuments.size} 个文档...")
                android.util.Log.d("DocumentFragment", "==================== 批量删除开始 ====================")
                android.util.Log.d("DocumentFragment", "📋 待删除文档数量: ${selectedDocuments.size}")

                // 先分离证件照（id_photo），其删除需要走专用链路
                val idPhotoDocs = selectedDocuments.filter { resolveIdPhotoId(it) != null }
                val nonIdPhotoDocs = selectedDocuments.filterNot { resolveIdPhotoId(it) != null }

                // 区分普通文档、文字提取文档、证件扫描文档和去水印文档
                val textExtractDocs = nonIdPhotoDocs.filter { it.documentType == DocumentType.TEXT_EXTRACT }
                val idCardDocs = nonIdPhotoDocs.filter { it.documentType == DocumentType.ID_CARD }
                val watermarkDocs = nonIdPhotoDocs.filter { it.documentType == DocumentType.WATERMARK_REMOVE }
                val normalDocs = nonIdPhotoDocs.filter { it.documentType == DocumentType.NORMAL }

                android.util.Log.d(
                    "DocumentFragment",
                    "📊 文档类型分布: 证件照=${idPhotoDocs.size}, 文字提取=${textExtractDocs.size}, 证件=${idCardDocs.size}, 去水印=${watermarkDocs.size}, 普通=${normalDocs.size}"
                )
                selectedDocuments.forEach { doc ->
                    android.util.Log.d("DocumentFragment", "  - ID=${doc.stringId}, documentType=${doc.documentType}, docType=${doc.docType}, 标题=${doc.title}")
                }

                // 检查：如果 docType 是证件或文字提取类型，但 documentType 是 NORMAL，说明映射有问题
                val misclassifiedDocs = normalDocs.filter { doc ->
                    doc.docType?.let {
                        it.startsWith("certificate") || it == "text"
                    } == true
                }
                if (misclassifiedDocs.isNotEmpty()) {
                    android.util.Log.w("DocumentFragment", "⚠️ 发现分类错误的文档: ${misclassifiedDocs.size}个")
                    misclassifiedDocs.forEach { doc ->
                        android.util.Log.w("DocumentFragment", "  ⚠️ ID=${doc.stringId}, docType=${doc.docType} 应该是证件/文字提取，但 documentType=${doc.documentType}")
                    }
                    // 修正：将这些文档加入到对应的删除列表
                    val additionalTextExtract = misclassifiedDocs.filter { it.docType == "text" }
                    val additionalIdCard = misclassifiedDocs.filter { it.docType?.startsWith("certificate") == true }

                    if (additionalTextExtract.isNotEmpty()) {
                        val textIds = additionalTextExtract.map { it.stringId }
                        android.util.Log.d("DocumentFragment", "🔵 [补充] 删除错分类的文字提取文档: $textIds")
                        documentRepository.batchDeleteDocumentsByStringIds(textIds)
                    }
                    if (additionalIdCard.isNotEmpty()) {
                        val idCardIds = additionalIdCard.map { it.stringId }
                        android.util.Log.d("DocumentFragment", "🟢 [补充] 删除错分类的证件文档: $idCardIds")
                        documentRepository.batchDeleteDocumentsByStringIds(idCardIds)
                    }
                }

                var allSuccess = true

                // 删除证件照文档（走 idPhoto 专用删除，包含级联清理）
                if (idPhotoDocs.isNotEmpty()) {
                    idPhotoDocs.forEach { document ->
                        val idPhotoId = resolveIdPhotoId(document)
                        if (idPhotoId == null) {
                            allSuccess = false
                            android.util.Log.w("DocumentFragment", "删除证件照失败：缺少有效ID, docId=${document.stringId}")
                            return@forEach
                        }

                        val idPhotoResult = idPhotoRepository.deleteIdPhoto(idPhotoId)
                        android.util.Log.d("DocumentFragment", "🪪 删除证件照: idPhotoId=$idPhotoId, success=${idPhotoResult.isSuccess}")
                        if (idPhotoResult.isFailure) {
                            allSuccess = false
                            android.util.Log.e(
                                "DocumentFragment",
                                "删除证件照失败: idPhotoId=$idPhotoId, reason=${idPhotoResult.exceptionOrNull()?.message}"
                            )
                        }
                    }
                }

                // 删除文字提取文档（从 text_extracts 表和云端）
                if (textExtractDocs.isNotEmpty()) {
                    val textExtractIds = textExtractDocs.map { it.stringId }
                    android.util.Log.d("DocumentFragment", "🔵 开始删除文字提取文档: $textExtractIds")
                    // 先从本地 text_extracts 表删除
                    val textResult = textExtractRepository.deleteByIds(textExtractIds)
                    android.util.Log.d("DocumentFragment", "  本地text_extracts表删除结果: ${textResult.isSuccess}")
                    if (textResult.isFailure) {
                        allSuccess = false
                        android.util.Log.e("DocumentFragment", "删除文字提取文档失败: ${textResult.exceptionOrNull()?.message}")
                    }
                    // 同时从 documents 表和云端删除（同步后这些文档也存在于 documents 表）
                    android.util.Log.d("DocumentFragment", "  开始删除云端文字提取文档...")
                    val cloudDeleteResult = documentRepository.batchDeleteDocumentsByStringIds(textExtractIds)
                    android.util.Log.d("DocumentFragment", "  云端删除结果: ${cloudDeleteResult.isSuccess}")
                    if (cloudDeleteResult.isFailure) {
                        android.util.Log.w("DocumentFragment", "删除文字提取云端记录失败(可忽略): ${cloudDeleteResult.exceptionOrNull()?.message}")
                    }
                }

                // 删除证件扫描文档（从 id_cards 表和云端）
                if (idCardDocs.isNotEmpty()) {
                    val idCardIds = idCardDocs.map { it.stringId }
                    android.util.Log.d("DocumentFragment", "🟢 开始删除证件文档: $idCardIds")
                    // 先从本地 id_cards 表删除
                    val idCardResult = idCardRepository.deleteByIds(idCardIds)
                    android.util.Log.d("DocumentFragment", "  本地id_cards表删除结果: ${idCardResult.isSuccess}")
                    if (idCardResult.isFailure) {
                        allSuccess = false
                        android.util.Log.e("DocumentFragment", "删除证件扫描文档失败: ${idCardResult.exceptionOrNull()?.message}")
                    }
                    // 同时从 documents 表和云端删除（同步后这些文档也存在于 documents 表）
                    android.util.Log.d("DocumentFragment", "  开始删除云端证件文档...")
                    val cloudDeleteResult = documentRepository.batchDeleteDocumentsByStringIds(idCardIds)
                    android.util.Log.d("DocumentFragment", "  云端删除结果: ${cloudDeleteResult.isSuccess}")
                    if (cloudDeleteResult.isFailure) {
                        android.util.Log.w("DocumentFragment", "删除证件云端记录失败(可忽略): ${cloudDeleteResult.exceptionOrNull()?.message}")
                    }
                }

                // 删除去水印文档（从 documents 表和云端）
                if (watermarkDocs.isNotEmpty()) {
                    val watermarkIds = watermarkDocs.map { it.stringId }
                    android.util.Log.d("DocumentFragment", "🟣 开始删除去水印文档: $watermarkIds")
                    val watermarkResult = documentRepository.batchDeleteDocumentsByStringIds(watermarkIds)
                    android.util.Log.d("DocumentFragment", "  去水印文档删除结果: ${watermarkResult.isSuccess}")
                    if (watermarkResult.isFailure) {
                        allSuccess = false
                        android.util.Log.e("DocumentFragment", "删除去水印文档失败: ${watermarkResult.exceptionOrNull()?.message}")
                    }
                }

                // 删除普通文档（从 documents 表）
                if (normalDocs.isNotEmpty()) {
                    val normalIds = normalDocs.map { it.stringId }
                    android.util.Log.d("DocumentFragment", "🟠 开始删除普通文档: $normalIds")
                    val normalResult = documentRepository.batchDeleteDocumentsByStringIds(normalIds)
                    android.util.Log.d("DocumentFragment", "  普通文档删除结果: ${normalResult.isSuccess}")
                    if (normalResult.isFailure) {
                        allSuccess = false
                        android.util.Log.e("DocumentFragment", "删除普通文档失败: ${normalResult.exceptionOrNull()?.message}")
                    }
                }

                android.util.Log.d("DocumentFragment", "==================== 批量删除完成 ====================")
                android.util.Log.d("DocumentFragment", "📊 删除结果: allSuccess=$allSuccess")

                if (allSuccess) {
                    // 只有全部删除成功才更新内存缓存
                    val allDocumentIds = selectedDocuments.map { it.stringId }
                    documentAdapter.removeDocumentsByStringIds(allDocumentIds)
                    recentDocumentStore.markDeleted(allDocumentIds)
                    cvBatchDelete.visibility = View.GONE
                    showToast("成功删除 ${selectedDocuments.size} 个文档")
                } else {
                    showToast("删除失败，请重试")
                }

                // 重新加载列表
                recentDocumentStore.refreshAsync(currentLimit)
            } catch (e: Exception) {
                android.util.Log.e("DocumentFragment", "Batch delete failed", e)
                showToast("删除失败: ${e.message}")
            }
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
        val sdf = java.text.SimpleDateFormat("HH:mm更新", java.util.Locale.getDefault())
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

    private fun showToast(message: String) {
        if (!isAdded) return
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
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
            // Receiver already unregistered
        }
    }

    /**
     * 打开文档详情页
     */
    private fun openDocumentDetail(document: DocumentItem) {
        // 埋点：文档打开
        DocEvents.trackOpen(requireContext(), document.stringId, EntrySource.DOC_LIST)

        android.util.Log.d("DocumentFragment", "📄 打开文档: title='${document.title}', type=${document.documentType}, hasOcr=${document.ocrContent != null}")

        val resolvedIdPhotoId = resolveIdPhotoId(document)
        if (resolvedIdPhotoId != null) {
            val previewUrl = document.previewImages.firstOrNull()
            startActivity(
                Intent(requireContext(), IdPhotoEditActivity::class.java).apply {
                    putExtra("ID_PHOTO_ID", resolvedIdPhotoId)
                    putExtra("PREVIEW_URL", previewUrl)
                }
            )
            return
        }

        when (document.documentType) {
            DocumentType.TEXT_EXTRACT -> {
                // 文字提取文档：跳转到文字选择界面
                android.util.Log.d("DocumentFragment", "➡️ TEXT_EXTRACT 类型，跳转到文字选择界面")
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
                android.util.Log.d("DocumentFragment", "➡️ ID_CARD 类型，跳转到证件预览")
                com.example.lumiscan.ui.activity.IdCardPreviewActivity.start(
                    requireContext(),
                    document.stringId,
                    document.title
                )
            }
            DocumentType.WATERMARK_REMOVE -> {
                // 去水印文档：跳转到专属预览界面
                android.util.Log.d("DocumentFragment", "➡️ WATERMARK_REMOVE 类型，跳转到去水印预览页")
                WatermarkPreviewActivity.start(requireContext(), document.stringId, document.title)
            }
            DocumentType.HANDWRITING_REMOVAL,
            DocumentType.PPT_SCAN,
            DocumentType.WHITEBOARD_SCAN,
            DocumentType.HANDWRITING_SCAN,
            DocumentType.NORMAL -> {
                // 普通文档/手写擦除文档/PPT扫描文档：跳转到文档详情页
                android.util.Log.d("DocumentFragment", "➡️ NORMAL/HANDWRITING_REMOVAL/PPT_SCAN 类型，跳转到通用文档详情页, docType=${document.docType}")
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

    private fun resolveIdPhotoId(document: DocumentItem): Int? {
        document.idPhotoId?.takeIf { it > 0 }?.let { return it }
        if (document.docType != "id_photo" && !document.stringId.startsWith(ID_PHOTO_DOC_PREFIX)) {
            return null
        }
        return parseIdPhotoIdFromStringId(document.stringId)
    }

    private fun parseIdPhotoIdFromStringId(stringId: String): Int? {
        if (!stringId.startsWith(ID_PHOTO_DOC_PREFIX)) return null
        return stringId.removePrefix(ID_PHOTO_DOC_PREFIX).toIntOrNull()?.takeIf { it > 0 }
    }

    companion object {
        private const val ARG_PENDING_ACTION = "arg_pending_action"
        private const val ID_PHOTO_DOC_PREFIX = "id_photo_"

        fun newInstance(action: DocumentAction? = null) = DocumentFragment().apply {
            if (action != null) {
                arguments = Bundle().apply {
                    putString(ARG_PENDING_ACTION, action.name)
                }
            }
        }
    }
}

/**
 * 文档数据模型（临时）
 */
data class DocumentItem(
    val id: Long,
    val stringId: String, // 保留原始字符串ID
    val title: String,
    val date: String,
    val time: String,
    val size: String,
    val pageCount: Int,
    val previewImages: List<String> = emptyList(),
    val isFavorite: Boolean = false,
    var isSelected: Boolean = false,
    val documentType: DocumentType = DocumentType.NORMAL,
    val ocrContent: String? = null,  // 文字提取内容
    val docType: String? = null,  // 文档类型: image, word, excel, pdf, id_photo
    val idPhotoId: Int? = null
)

enum class DocumentAction {
    IMPORT_DOCUMENT,
    IMPORT_IMAGE,
    OPEN_FOLDER_MANAGEMENT
}

/**
 * 排序模式
 */
enum class SortMode {
    NONE,        // 无排序
    ASCENDING,   // 升序
    DESCENDING   // 降序
}

/**
 * 分类模式
 */
enum class CategoryMode {
    NONE,        // 无分类
    FILE_TYPE,   // 按文件类型分类
    PURPOSE      // 按用途分类
}

data class DocumentCategory(
    val name: String,
    val count: Int,
    val iconRes: Int,
    val bgRes: Int,
    val categoryType: String = ""  // 分类类型，用于跳转
)

class DocumentCategoryAdapter : androidx.recyclerview.widget.ListAdapter<DocumentCategory, DocumentCategoryAdapter.ViewHolder>(DiffCallback()) {

    private var onItemClickListener: ((DocumentCategory) -> Unit)? = null

    fun setOnItemClickListener(listener: (DocumentCategory) -> Unit) {
        onItemClickListener = listener
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_document_category, parent, false)
        return ViewHolder(view, onItemClickListener)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class ViewHolder(
        itemView: View,
        private val onItemClickListener: ((DocumentCategory) -> Unit)?
    ) : androidx.recyclerview.widget.RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ImageView = itemView.findViewById(R.id.iv_category_icon)
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_category_title)
        private val tvCount: TextView = itemView.findViewById(R.id.tv_category_count)
        private val flIconContainer: android.widget.FrameLayout = itemView.findViewById(R.id.fl_icon_container)

        fun bind(item: DocumentCategory) {
            tvTitle.text = item.name
            tvCount.text = "${item.count} 个文档"
            ivIcon.setImageResource(item.iconRes)
            flIconContainer.setBackgroundResource(item.bgRes)

            // Set icon tint to white
            ivIcon.setColorFilter(android.graphics.Color.WHITE)

            // 点击事件
            itemView.setOnClickListener {
                onItemClickListener?.invoke(item)
            }
        }
    }

    class DiffCallback : androidx.recyclerview.widget.DiffUtil.ItemCallback<DocumentCategory>() {
        override fun areItemsTheSame(oldItem: DocumentCategory, newItem: DocumentCategory): Boolean {
            return oldItem.name == newItem.name
        }
        override fun areContentsTheSame(oldItem: DocumentCategory, newItem: DocumentCategory): Boolean {
            return oldItem == newItem
        }
    }
}
