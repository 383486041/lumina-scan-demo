package com.example.lumiscan.ui.activity.idphoto

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.gson.Gson
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.data.remote.dto.IdPhoto
import com.example.lumiscan.data.remote.dto.IdPhotoSpec
import com.example.lumiscan.data.repository.IdCardRepository
import com.example.lumiscan.data.repository.IdPhotoException
import com.example.lumiscan.data.repository.IdPhotoRepository
import com.example.lumiscan.ui.activity.IdCardPreviewActivity
import com.example.lumiscan.ui.activity.PhoneLoginActivity
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
import com.example.lumiscan.ui.adapter.CertificateListAdapter
import com.example.lumiscan.ui.adapter.IdPhotoGalleryAdapter
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import kotlinx.coroutines.launch

/**
 * 证件夹页面
 * - Hub模式（默认）：显示证件夹总览，包含证件照和各类证件卡片入口
 * - Gallery模式（editAction非空）：显示证件照列表，用于选择照片进行编辑
 */
class IdPhotoGalleryActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "IdPhotoGalleryActivity"

        // 分类常量
        const val CATEGORY_ALL = "all"
        const val CATEGORY_COMMON = "common"
        const val CATEGORY_EXAM = "exam"
        const val CATEGORY_VISA = "visa"
        const val CATEGORY_STUDENT = "student"
        const val CATEGORY_OTHER = "other"
    }

    // 通用View
    private lateinit var tvTitle: TextView
    private lateinit var tvSelectionTitle: TextView
    private lateinit var btnCancelSelection: TextView
    private lateinit var loadingOverlay: FrameLayout
    private lateinit var tvLoadingMessage: TextView

    // Hub模式View
    private lateinit var layoutHubContent: NestedScrollView

    // Gallery模式View
    private lateinit var rvPhotos: RecyclerView
    private lateinit var layoutEmpty: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var btnDelete: Button
    private lateinit var fabCamera: FloatingActionButton
    private lateinit var scrollCategoryTabs: HorizontalScrollView
    private lateinit var layoutCategoryHeader: LinearLayout

    // 分类相关View
    private lateinit var tabAll: TextView
    private lateinit var tabCommon: TextView
    private lateinit var tabExam: TextView
    private lateinit var tabVisa: TextView
    private lateinit var tabStudent: TextView
    private lateinit var tabOther: TextView
    private lateinit var tvCategoryTitle: TextView
    private lateinit var tvCategoryCount: TextView
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptyHint: TextView

    // Hub模式 - 证件卡片的 action TextView
    private lateinit var hubIdcardAction: TextView
    private lateinit var hubBankAction: TextView
    private lateinit var hubHouseholdAction: TextView
    private lateinit var hubGeneralAction: TextView
    private lateinit var hubPhotoAction: TextView

    // 证件列表模式View
    private lateinit var layoutCertListHeader: LinearLayout
    private lateinit var rvCertificates: RecyclerView
    private lateinit var layoutCertEmpty: LinearLayout
    private lateinit var tvCertListTitle: TextView
    private lateinit var tvCertListCount: TextView
    private lateinit var tvCertEmptyTitle: TextView
    private lateinit var fabCertAdd: FloatingActionButton

    private var certificateAdapter: CertificateListAdapter? = null
    private var certListInitialized = false
    private var showingCertListFromHub = false
    private var currentCertCardType: String? = null

    private var adapter: IdPhotoGalleryAdapter? = null
    private val repository by lazy { IdPhotoRepository.getInstance(this) }
    private val idCardRepository by lazy { IdCardRepository.getInstance(this) }

    // 各证件类型的数量缓存
    private var cardTypeCounts: Map<String, Int> = emptyMap()

    private var currentPage = 1
    private var hasMore = true
    private var isLoading = false

    // 来自快捷操作的编辑动作：background/compress/beauty/clothes
    private var editAction: String? = null

    // Hub模式：editAction为空时显示总览
    private val isHubMode: Boolean
        get() = editAction == null

    // 是否从Hub进入了Gallery列表（用于返回键处理）
    private var showingGalleryFromHub = false
    private var galleryInitialized = false

    // 规格相关数据
    private var specNameMap: Map<Int, String> = emptyMap()
    private var specCategoryMap: Map<Int, String> = emptyMap()
    private var specMap: Map<Int, IdPhotoSpec> = emptyMap()
    private var customNameMap: Map<Int, String> = emptyMap()
    private var allPhotos: List<IdPhoto> = emptyList()
    private var currentCategory = CATEGORY_ALL
    private val categoryTabs = mutableListOf<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_id_photo_gallery)

        // 获取编辑动作
        editAction = intent.getStringExtra("EDIT_ACTION")

        initCommonViews()

        if (isHubMode) {
            showHubMode()
        } else {
            showGalleryMode()
        }
    }

    private fun initCommonViews() {
        tvTitle = findViewById(R.id.tv_title)
        tvSelectionTitle = findViewById(R.id.tv_selection_title)
        btnCancelSelection = findViewById(R.id.btn_cancel_selection)
        loadingOverlay = findViewById(R.id.loading_overlay)
        tvLoadingMessage = findViewById(R.id.tv_loading_message)
        layoutHubContent = findViewById(R.id.layout_hub_content)
    }

    // ==================== Hub 模式 ====================

    private fun showHubMode() {
        showingGalleryFromHub = false
        showingCertListFromHub = false
        currentCertCardType = null
        layoutHubContent.visibility = View.VISIBLE
        tvTitle.text = "证件夹"

        // 隐藏Gallery内容（从Gallery返回Hub时需要）
        if (galleryInitialized) {
            scrollCategoryTabs.visibility = View.GONE
            layoutCategoryHeader.visibility = View.GONE
            rvPhotos.visibility = View.GONE
            layoutEmpty.visibility = View.GONE
            fabCamera.visibility = View.GONE
        }

        // 隐藏证件列表内容（从证件列表返回Hub时需要）
        if (certListInitialized) {
            layoutCertListHeader.visibility = View.GONE
            rvCertificates.visibility = View.GONE
            layoutCertEmpty.visibility = View.GONE
            fabCertAdd.visibility = View.GONE
        }

        findViewById<ImageView>(R.id.btn_back).setOnClickListener {
            finish()
        }

        // 初始化Hub卡片的 action TextView
        hubPhotoAction = findViewById(R.id.hub_photo_action)
        hubIdcardAction = findViewById(R.id.hub_idcard_action)
        hubBankAction = findViewById(R.id.hub_bank_action)
        hubHouseholdAction = findViewById(R.id.hub_household_action)
        hubGeneralAction = findViewById(R.id.hub_general_action)

        setupHubListeners()
        loadCardTypeCounts()
    }

    /**
     * 从Hub切换到证件照列表
     */
    private fun switchToGalleryFromHub() {
        showingGalleryFromHub = true
        showingCertListFromHub = false
        currentCertCardType = null
        layoutHubContent.visibility = View.GONE

        // 隐藏证件列表（如果之前显示过）
        if (certListInitialized) {
            layoutCertListHeader.visibility = View.GONE
            rvCertificates.visibility = View.GONE
            layoutCertEmpty.visibility = View.GONE
            fabCertAdd.visibility = View.GONE
        }

        if (!galleryInitialized) {
            initGalleryViews()
            setupRecyclerView()
            setupCategoryTabs()
            galleryInitialized = true
        }

        // 显示Gallery内容
        scrollCategoryTabs.visibility = View.VISIBLE
        layoutCategoryHeader.visibility = View.VISIBLE
        fabCamera.visibility = View.VISIBLE
        tvTitle.text = "我的证件照"

        // 更新返回按钮：返回Hub
        findViewById<ImageView>(R.id.btn_back).setOnClickListener {
            val galleryAdapter = adapter
            if (galleryAdapter != null && galleryAdapter.isSelectionMode()) {
                exitSelectionMode()
            } else {
                switchBackToHub()
            }
        }

        setupGalleryInternalListeners()
        loadSpecsAndPhotos()
    }

    /**
     * 从证件照列表返回Hub
     */
    private fun switchBackToHub() {
        showHubMode()
    }

    private fun setupHubListeners() {
        // 证件照卡片 -> 在当前页面切换到证件照列表
        findViewById<View>(R.id.card_id_photo).setOnClickListener {
            switchToGalleryFromHub()
        }

        // 各证件卡片 -> 有文档时查看最近一张，无文档时打开相机
        findViewById<View>(R.id.card_id_card).setOnClickListener {
            openCardTypeOrCamera("certificate_id")
        }
        findViewById<View>(R.id.card_bank_card).setOnClickListener {
            openCardTypeOrCamera("certificate_bank")
        }
        findViewById<View>(R.id.card_household).setOnClickListener {
            openCardTypeOrCamera("certificate_household")
        }
        findViewById<View>(R.id.card_general).setOnClickListener {
            openCardTypeOrCamera("certificate_general")
        }

        // 添加其他资料 -> 打开扫描相机
        findViewById<View>(R.id.btn_add_other).setOnClickListener {
            UnifiedCameraActivity.start(this, CameraMode.ID_CARD_SCAN)
        }
    }

    /**
     * 加载各证件类型的数量并更新卡片上的提示文字
     */
    private fun loadCardTypeCounts() {
        lifecycleScope.launch {
            try {
                cardTypeCounts = idCardRepository.getCardTypeCounts()
                updateHubCardActions()
            } catch (e: Exception) {
                // 加载失败时保持默认的"添加"文字
            }
        }
    }

    /**
     * 根据数量更新各卡片的 action 文字
     */
    private fun updateHubCardActions() {
        val idCount = cardTypeCounts["certificate_id"] ?: 0
        val bankCount = cardTypeCounts["certificate_bank"] ?: 0
        val householdCount = cardTypeCounts["certificate_household"] ?: 0
        val generalCount = cardTypeCounts["certificate_general"] ?: 0

        hubIdcardAction.text = if (idCount > 0) "${idCount}张" else "添加"
        hubBankAction.text = if (bankCount > 0) "${bankCount}张" else "添加"
        hubHouseholdAction.text = if (householdCount > 0) "${householdCount}张" else "添加"
        hubGeneralAction.text = if (generalCount > 0) "${generalCount}张" else "添加"
    }

    /**
     * 点击证件卡片：有文档时显示列表，无文档时打开相机
     */
    private fun openCardTypeOrCamera(cardType: String) {
        val count = cardTypeCounts[cardType] ?: 0
        if (count > 0) {
            switchToCertificateList(cardType)
        } else {
            UnifiedCameraActivity.start(this, CameraMode.ID_CARD_SCAN)
        }
    }

    // ==================== 证件列表模式 ====================

    private fun getCardTypeDisplayName(cardType: String): String {
        return when (cardType) {
            "certificate_id" -> "身份证"
            "certificate_bank" -> "银行卡"
            "certificate_household" -> "户口本"
            "certificate_general" -> "通用证件"
            else -> "证件"
        }
    }

    /**
     * 从Hub切换到证件列表
     */
    private fun switchToCertificateList(cardType: String) {
        showingCertListFromHub = true
        currentCertCardType = cardType
        layoutHubContent.visibility = View.GONE

        if (!certListInitialized) {
            initCertificateListViews()
            setupCertificateRecyclerView()
            certListInitialized = true
        }

        // 显示证件列表内容
        layoutCertListHeader.visibility = View.VISIBLE
        fabCertAdd.visibility = View.VISIBLE

        val displayName = getCardTypeDisplayName(cardType)
        tvTitle.text = displayName
        tvCertListTitle.text = displayName

        // 更新返回按钮
        findViewById<ImageView>(R.id.btn_back).setOnClickListener {
            switchBackToHub()
        }

        // FAB点击：添加该类型新证件
        fabCertAdd.setOnClickListener {
            UnifiedCameraActivity.start(this, CameraMode.ID_CARD_SCAN)
        }

        // 加载该类型的证件列表
        loadCertificateList(cardType)
    }

    private fun initCertificateListViews() {
        layoutCertListHeader = findViewById(R.id.layout_cert_list_header)
        rvCertificates = findViewById(R.id.rv_certificates)
        layoutCertEmpty = findViewById(R.id.layout_cert_empty)
        tvCertListTitle = findViewById(R.id.tv_cert_list_title)
        tvCertListCount = findViewById(R.id.tv_cert_list_count)
        tvCertEmptyTitle = findViewById(R.id.tv_cert_empty_title)
        fabCertAdd = findViewById(R.id.fab_cert_add)
    }

    private fun setupCertificateRecyclerView() {
        val certAdapter = CertificateListAdapter { item ->
            // 点击证件列表项 -> 进入预览页
            IdCardPreviewActivity.start(this, item.id, item.title)
        }
        certificateAdapter = certAdapter

        rvCertificates.apply {
            layoutManager = LinearLayoutManager(this@IdPhotoGalleryActivity)
            adapter = certAdapter
        }
    }

    /**
     * 加载指定类型的证件列表（合并本地 + 云端）
     */
    private fun loadCertificateList(cardType: String) {
        lifecycleScope.launch {
            try {
                val items = idCardRepository.getAllByCardType(cardType)
                tvCertListCount.text = "(${items.size})"

                certificateAdapter?.submitList(items)

                if (items.isEmpty()) {
                    rvCertificates.visibility = View.GONE
                    layoutCertEmpty.visibility = View.VISIBLE
                    tvCertEmptyTitle.text = "暂无${getCardTypeDisplayName(cardType)}"
                } else {
                    rvCertificates.visibility = View.VISIBLE
                    layoutCertEmpty.visibility = View.GONE
                }
            } catch (e: Exception) {
                Toast.makeText(this@IdPhotoGalleryActivity, "加载失败：${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ==================== Gallery 模式 ====================

    private fun showGalleryMode() {
        // 隐藏Hub内容
        layoutHubContent.visibility = View.GONE

        // 初始化Gallery View
        initGalleryViews()
        setupRecyclerView()
        setupCategoryTabs()
        galleryInitialized = true

        // 返回按钮：直接退出
        findViewById<ImageView>(R.id.btn_back).setOnClickListener {
            val galleryAdapter = adapter
            if (galleryAdapter != null && galleryAdapter.isSelectionMode()) {
                exitSelectionMode()
            } else {
                finish()
            }
        }

        setupGalleryInternalListeners()

        // 显示Gallery内容
        scrollCategoryTabs.visibility = View.VISIBLE
        layoutCategoryHeader.visibility = View.VISIBLE

        // 加载数据
        loadSpecsAndPhotos()
        updateTitleForEditAction()
    }

    private fun initGalleryViews() {
        rvPhotos = findViewById(R.id.rv_photos)
        layoutEmpty = findViewById(R.id.layout_empty)
        bottomBar = findViewById(R.id.bottom_bar)
        btnDelete = findViewById(R.id.btn_delete)
        fabCamera = findViewById(R.id.fab_camera)
        scrollCategoryTabs = findViewById(R.id.scroll_category_tabs)
        layoutCategoryHeader = findViewById(R.id.layout_category_header)

        // 分类相关View
        tabAll = findViewById(R.id.tab_all)
        tabCommon = findViewById(R.id.tab_common)
        tabExam = findViewById(R.id.tab_exam)
        tabVisa = findViewById(R.id.tab_visa)
        tabStudent = findViewById(R.id.tab_student)
        tabOther = findViewById(R.id.tab_other)
        tvCategoryTitle = findViewById(R.id.tv_category_title)
        tvCategoryCount = findViewById(R.id.tv_category_count)
        tvEmptyTitle = findViewById(R.id.tv_empty_title)
        tvEmptyHint = findViewById(R.id.tv_empty_hint)
    }

    /**
     * 先加载规格列表，再加载证件照列表
     */
    private fun loadSpecsAndPhotos() {
        lifecycleScope.launch {
            val galleryAdapter = adapter ?: return@launch
            // 先加载规格列表（不传参数获取全部）
            val specsResult = repository.getSpecs()
            specsResult.onSuccess { response ->
                val specs = response.list
                specMap = specs.associateBy { it.id }
                specNameMap = specs.associate { it.id to it.name }
                specCategoryMap = specs.associate { it.id to it.category }
                galleryAdapter.setSpecNameMap(specNameMap)
                galleryAdapter.setSpecMap(specMap)
            }
            // 无论规格加载成功与否，都继续加载证件照
            loadPhotos()
        }
    }

    override fun onResume() {
        super.onResume()
        if (showingCertListFromHub && currentCertCardType != null) {
            // 证件列表模式：刷新该类型的证件列表
            loadCertificateList(currentCertCardType!!)
        } else if (isHubMode && !showingGalleryFromHub) {
            // Hub模式：刷新证件数量
            loadCardTypeCounts()
        } else {
            // Gallery模式或从Hub进入Gallery时：刷新列表
            refreshList()
        }
    }

    private fun setupCategoryTabs() {
        categoryTabs.clear()
        categoryTabs.addAll(listOf(tabAll, tabCommon, tabExam, tabVisa, tabStudent, tabOther))

        tabAll.setOnClickListener { selectCategory(CATEGORY_ALL) }
        tabCommon.setOnClickListener { selectCategory(CATEGORY_COMMON) }
        tabExam.setOnClickListener { selectCategory(CATEGORY_EXAM) }
        tabVisa.setOnClickListener { selectCategory(CATEGORY_VISA) }
        tabStudent.setOnClickListener { selectCategory(CATEGORY_STUDENT) }
        tabOther.setOnClickListener { selectCategory(CATEGORY_OTHER) }
        selectCategory(currentCategory)
    }

    private fun selectCategory(category: String) {
        currentCategory = category

        // 更新Tab样式
        val blueColor = resources.getColor(R.color.blue_primary, null)
        val grayColor = resources.getColor(R.color.text_secondary, null)

        categoryTabs.forEach { tab ->
            tab.setTextColor(grayColor)
            tab.setBackgroundResource(R.drawable.bg_id_photo_tab_unselected)
        }

        val selectedTab = when (category) {
            CATEGORY_ALL -> tabAll
            CATEGORY_COMMON -> tabCommon
            CATEGORY_EXAM -> tabExam
            CATEGORY_VISA -> tabVisa
            CATEGORY_STUDENT -> tabStudent
            CATEGORY_OTHER -> tabOther
            else -> tabAll
        }
        selectedTab.setTextColor(blueColor)
        selectedTab.setBackgroundResource(R.drawable.bg_id_photo_tab_selected)

        // 更新分类标题
        val title = when (category) {
            CATEGORY_ALL -> "全部"
            CATEGORY_COMMON -> "寸照"
            CATEGORY_EXAM -> "考试"
            CATEGORY_VISA -> "签证"
            CATEGORY_STUDENT -> "学生"
            CATEGORY_OTHER -> "其他"
            else -> "全部"
        }
        tvCategoryTitle.text = title

        // 筛选并显示对应分类的证件照
        filterPhotosByCategory()
    }

    private fun filterPhotosByCategory() {
        val galleryAdapter = adapter ?: return
        val filteredPhotos = when (currentCategory) {
            CATEGORY_ALL -> allPhotos
            CATEGORY_OTHER -> {
                allPhotos.filter { photo ->
                    photo.specId == null || !specCategoryMap.containsKey(photo.specId)
                }
            }
            else -> {
                allPhotos.filter { photo ->
                    photo.specId != null && specCategoryMap[photo.specId] == currentCategory
                }
            }
        }

        tvCategoryCount.text = "(${filteredPhotos.size})"
        customNameMap = repository.getCustomNames(filteredPhotos.map { it.id })
        galleryAdapter.setCustomNameMap(customNameMap)
        galleryAdapter.submitList(filteredPhotos)
        updateEmptyState(filteredPhotos.isEmpty())
    }

    private fun setupRecyclerView() {
        val galleryAdapter = IdPhotoGalleryAdapter(
            onItemClick = { idPhoto ->
                navigateToEdit(idPhoto)
            },
            onItemLongClick = { idPhoto ->
                // 长按进入选择模式已在adapter内部处理
            },
            onSelectionChanged = { count ->
                updateSelectionUI(count)
            }
        )
        adapter = galleryAdapter

        rvPhotos.apply {
            layoutManager = LinearLayoutManager(this@IdPhotoGalleryActivity)
            adapter = galleryAdapter

            // 加载更多
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    super.onScrolled(recyclerView, dx, dy)
                    val layoutManager = recyclerView.layoutManager as LinearLayoutManager
                    val visibleItemCount = layoutManager.childCount
                    val totalItemCount = layoutManager.itemCount
                    val firstVisibleItemPosition = layoutManager.findFirstVisibleItemPosition()

                    if (!isLoading && hasMore) {
                        if ((visibleItemCount + firstVisibleItemPosition) >= totalItemCount
                            && firstVisibleItemPosition >= 0
                        ) {
                            loadMorePhotos()
                        }
                    }
                }
            })
        }
    }

    private fun setupGalleryInternalListeners() {
        btnCancelSelection.setOnClickListener {
            exitSelectionMode()
        }

        btnDelete.setOnClickListener {
            showDeleteConfirmDialog()
        }

        fabCamera.setOnClickListener {
            UnifiedCameraActivity.start(this, CameraMode.ID_PHOTO)
        }
    }

    private fun loadPhotos() {
        if (isLoading) return
        isLoading = true
        showLoading("加载中...")

        lifecycleScope.launch {
            val result = repository.getIdPhotoList(page = 1, pageSize = 20)
            isLoading = false
            hideLoading()

            result.fold(
                onSuccess = { response ->
                    currentPage = 1
                    hasMore = response.list.size >= 20

                    // 首次使用新功能时，将已有的证件照全部标记为已保存
                    val needsMigration = repository.needsMigration()
                    if (needsMigration && response.list.isNotEmpty()) {
                        repository.migrateExistingPhotos(response.list.map { it.id })
                    }
                    // 如果没有更多页了，标记迁移完成
                    if (needsMigration && !hasMore) {
                        repository.markMigrationComplete()
                    }

                    // 保存所有证件照，然后按当前分类筛选显示
                    allPhotos = response.list
                    filterPhotosByCategory()
                },
                onFailure = { error ->
                    handleError(error)
                }
            )
        }
    }

    private fun loadMorePhotos() {
        if (isLoading || !hasMore) return
        isLoading = true

        lifecycleScope.launch {
            val result = repository.getIdPhotoList(page = currentPage + 1, pageSize = 20)
            isLoading = false

            result.fold(
                onSuccess = { response ->
                    currentPage++
                    hasMore = response.list.size >= 20

                    // 迁移期间，新加载的照片也自动标记为已保存
                    val needsMigration = repository.needsMigration()
                    if (needsMigration && response.list.isNotEmpty()) {
                        repository.migrateExistingPhotos(response.list.map { it.id })
                    }
                    // 如果没有更多页了，标记迁移完成
                    if (needsMigration && !hasMore) {
                        repository.markMigrationComplete()
                    }

                    // 追加到所有照片列表（按ID去重，防止分页边界重复），然后重新筛选
                    val existingIds = allPhotos.map { it.id }.toSet()
                    val newPhotos = response.list.filter { it.id !in existingIds }
                    allPhotos = allPhotos + newPhotos
                    filterPhotosByCategory()
                },
                onFailure = { error ->
                    handleError(error)
                }
            )
        }
    }

    private fun refreshList() {
        currentPage = 1
        hasMore = true
        loadPhotos()
    }

    private fun updateEmptyState(isEmpty: Boolean) {
        layoutEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
        rvPhotos.visibility = if (isEmpty) View.GONE else View.VISIBLE

        // 根据当前分类更新空状态提示
        if (isEmpty) {
            val categoryName = when (currentCategory) {
                CATEGORY_ALL -> "证件照"
                CATEGORY_COMMON -> "寸照"
                CATEGORY_EXAM -> "考试类证件照"
                CATEGORY_VISA -> "签证类证件照"
                CATEGORY_STUDENT -> "学生类证件照"
                CATEGORY_OTHER -> "其他证件照"
                else -> "证件照"
            }
            tvEmptyTitle.text = "暂无$categoryName"
            tvEmptyHint.text = if (currentCategory == CATEGORY_ALL) {
                "点击下方按钮拍摄证件照"
            } else {
                "该分类下暂无证件照"
            }
        }
    }

    private fun updateSelectionUI(selectedCount: Int) {
        if (selectedCount > 0) {
            tvTitle.visibility = View.GONE
            tvSelectionTitle.visibility = View.VISIBLE
            tvSelectionTitle.text = "已选择 $selectedCount 项"
            btnCancelSelection.visibility = View.VISIBLE
            bottomBar.visibility = View.VISIBLE
            fabCamera.visibility = View.GONE
        } else {
            tvTitle.visibility = View.VISIBLE
            tvSelectionTitle.visibility = View.GONE
            btnCancelSelection.visibility = View.GONE
            bottomBar.visibility = View.GONE
            fabCamera.visibility = View.VISIBLE
        }
    }

    private fun exitSelectionMode() {
        adapter?.clearSelection()
        tvTitle.visibility = View.VISIBLE
        tvSelectionTitle.visibility = View.GONE
        btnCancelSelection.visibility = View.GONE
        bottomBar.visibility = View.GONE
        fabCamera.visibility = View.VISIBLE
    }

    private fun showDeleteConfirmDialog() {
        val selectedCount = adapter?.getSelectedIds()?.size ?: return
        ConfirmDialogs.showDelete(
            context = this,
            message = "确定要删除选中的 $selectedCount 张证件照吗？此操作不可恢复。"
        ) {
            deleteSelectedPhotos()
        }
    }

    private fun deleteSelectedPhotos() {
        val selectedIds = adapter?.getSelectedIds() ?: return
        if (selectedIds.isEmpty()) return

        showLoading("删除中...")

        lifecycleScope.launch {
            var successCount = 0
            var failCount = 0

            for (id in selectedIds) {
                val result = repository.deleteIdPhoto(id)
                if (result.isSuccess) {
                    successCount++
                } else {
                    failCount++
                }
            }

            hideLoading()
            exitSelectionMode()

            if (failCount == 0) {
                Toast.makeText(this@IdPhotoGalleryActivity, "删除成功", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    this@IdPhotoGalleryActivity,
                    "删除完成：成功 $successCount 张，失败 $failCount 张",
                    Toast.LENGTH_SHORT
                ).show()
            }

            refreshList()
        }
    }

    private fun navigateToEdit(idPhoto: IdPhoto) {
        if (editAction == "compress") {
            val compressIntent = Intent(this, IdPhotoCompressActivity::class.java)
            compressIntent.putExtra("ID_PHOTO_ID", idPhoto.id)
            compressIntent.putExtra("ID_PHOTO_JSON", Gson().toJson(idPhoto))
            startActivity(compressIntent)
            return
        }

        val intent = Intent(this, IdPhotoEditActivity::class.java)
        intent.putExtra("ID_PHOTO_ID", idPhoto.id)
        val previewUrl = when {
            !idPhoto.clothesUrl.isNullOrBlank() -> idPhoto.clothesUrl
            !idPhoto.processedUrl.isNullOrBlank() -> idPhoto.processedUrl
            !idPhoto.mattingUrl.isNullOrBlank() -> idPhoto.mattingUrl
            !idPhoto.exportUrls?.standard.isNullOrBlank() -> idPhoto.exportUrls?.standard
            else -> idPhoto.originalUrl
        }
        intent.putExtra("PREVIEW_URL", previewUrl)
        intent.putExtra("ID_PHOTO_JSON", Gson().toJson(idPhoto))
        editAction?.let { action ->
            intent.putExtra("EDIT_ACTION", action)
            // 从快捷编辑入口进入时，关闭证件夹页面，让用户专注于编辑
            finish()
        }
        startActivity(intent)
    }

    private fun updateTitleForEditAction() {
        val title = when (editAction) {
            "background" -> "选择照片 - 换背景"
            "compress" -> "选择照片 - 去压缩"
            "beauty" -> "选择照片 - 调美颜"
            "clothes" -> "选择照片 - 换服装"
            else -> "证件夹"
        }
        tvTitle.text = title
    }

    private fun showLoading(message: String) {
        tvLoadingMessage.text = message
        loadingOverlay.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        loadingOverlay.visibility = View.GONE
    }

    private fun handleError(error: Throwable) {
        when (error) {
            is IdPhotoException.AuthError -> {
                Toast.makeText(this, error.message, Toast.LENGTH_SHORT).show()
                startActivity(Intent(this, PhoneLoginActivity::class.java))
            }
            is IdPhotoException -> {
                Toast.makeText(this, error.message, Toast.LENGTH_SHORT).show()
            }
            else -> {
                Toast.makeText(this, "加载失败：${error.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onBackPressed() {
        val galleryAdapter = adapter
        if (galleryAdapter != null && galleryAdapter.isSelectionMode()) {
            exitSelectionMode()
        } else if (showingCertListFromHub) {
            switchBackToHub()
        } else if (showingGalleryFromHub) {
            switchBackToHub()
        } else {
            super.onBackPressed()
        }
    }
}
