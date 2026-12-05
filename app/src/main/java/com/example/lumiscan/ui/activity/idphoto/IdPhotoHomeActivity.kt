package com.example.lumiscan.ui.activity.idphoto

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.IdPhotoSpec
import com.example.lumiscan.databinding.ActivityIdPhotoHomeBinding
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
import com.example.lumiscan.ui.adapter.IdPhotoSpecAdapter
import com.example.lumiscan.ui.adapter.IdPhotoSpecExpandableAdapter
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.util.BlurUtil
import com.google.gson.Gson
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.launch

class IdPhotoHomeActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "IdPhotoHomeActivity"

        // Extra 常量
        const val EXTRA_OPEN_SPECS_TAB = "extra_open_specs_tab"
        const val EXTRA_SELECT_FOR_CAMERA = "extra_select_for_camera"
    }

    private lateinit var binding: ActivityIdPhotoHomeBinding
    private lateinit var specAdapter: IdPhotoSpecAdapter
    private lateinit var specExpandableAdapter: IdPhotoSpecExpandableAdapter

    private val idPhotoApi by lazy { RetrofitClient.getInstance().idPhotoApi }

    // 当前显示的Tab: 0=首页, 1=规格模版
    private var currentTab = 0

    // 当前选中的分类
    private var currentCategory = "hot"

    // 分类Tab列表
    private val categoryTabs = mutableListOf<TextView>()

    // 所有规格数据
    private var allSpecs = listOf<IdPhotoSpec>()

    // 是否是从拍摄页进入选择规格
    private var isSelectForCamera = false

    // 热门规格分页加载相关
    private var hotSpecs = listOf<IdPhotoSpec>()
    private var hotSpecsDisplayCount = 0
    private val hotSpecsPageSize = 6
    private var isLoadingMore = false
    private var pendingEditAction: String? = null

    private val imagePickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) {
            pendingEditAction = null
            return@registerForActivityResult
        }
        handlePickedImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 设置内容延伸到状态栏下方
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityIdPhotoHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 为标题栏添加状态栏高度的 padding
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutTitleBar) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars())
            val originalPaddingTop = (16 * resources.displayMetrics.density).toInt()
            view.setPadding(
                view.paddingLeft,
                insets.top + originalPaddingTop,
                view.paddingRight,
                view.paddingBottom
            )
            windowInsets
        }

        // 为底部导航栏添加导航栏高度的 padding
        ViewCompat.setOnApplyWindowInsetsListener(binding.cardBottomNav) { view, windowInsets ->
            val navBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            // 给导航栏内容区域添加底部 padding
            binding.layoutBottomNavContent.setPadding(0, 0, 0, navBarInsets.bottom)
            windowInsets
        }

        // 为规格模版内容添加状态栏高度的 padding
        ViewCompat.setOnApplyWindowInsetsListener(binding.layoutSpecsContent) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars())
            view.setPadding(
                view.paddingLeft,
                insets.top,
                view.paddingRight,
                view.paddingBottom
            )
            windowInsets
        }

        // 检查是否是从拍摄页进入选择规格
        isSelectForCamera = intent.getBooleanExtra(EXTRA_SELECT_FOR_CAMERA, false)

        setupViews()
        setupBlurOverlay()
        setupRecyclerView()
        setupCategoryTabs()
        setupScrollListener()
        loadHotSpecs()
        loadAllSpecs()

        // 如果需要直接打开规格模板TAB
        if (intent.getBooleanExtra(EXTRA_OPEN_SPECS_TAB, false)) {
            // 延迟切换，确保UI已经初始化完成
            binding.root.post {
                switchToTab(1)
            }
        }
    }

    /**
     * 实现 backdrop-filter: blur(10dp) 效果
     * 截取大卡片实际渲染内容（含人像）→ 高斯模糊 → 作为底层背景
     * 圆角裁剪由 XML CardView (cardCornerRadius=16dp, cardElevation=0dp) 统一处理
     */
    private fun setupBlurOverlay() {
        val overlay = binding.layoutFeatureOverlay

        overlay.post {
            val overlayW = overlay.width
            val overlayH = overlay.height
            if (overlayW <= 0 || overlayH <= 0) return@post

            // 获取大卡片（父 FrameLayout 的第一个子 View）
            val parentFrame = overlay.parent as? ViewGroup ?: return@post
            val gradientCard = parentFrame.getChildAt(0) ?: return@post
            val cardW = gradientCard.width
            val cardH = gradientCard.height
            if (cardW <= 0 || cardH <= 0) return@post

            // 截取大卡片的实际渲染内容（包含渐变、人像等）
            // 先用纯色填充画布，消除大卡片圆角背景带来的透明区域
            val cardBitmap = Bitmap.createBitmap(cardW, cardH, Bitmap.Config.ARGB_8888)
            val cardCanvas = Canvas(cardBitmap)
            cardCanvas.drawColor(0xFFEFF3FB.toInt())
            gradientCard.draw(cardCanvas)

            // 裁剪底部覆盖区域
            val cropY = (cardH - overlayH).coerceAtLeast(0)
            val cropH = overlayH.coerceAtMost(cardH - cropY)
            val cropped = Bitmap.createBitmap(cardBitmap, 0, cropY, cardW, cropH)
            cardBitmap.recycle()

            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    binding.ivBlurBg.setImageBitmap(cropped)
                    binding.ivBlurBg.setRenderEffect(
                        RenderEffect.createBlurEffect(40f, 40f, Shader.TileMode.CLAMP)
                    )
                } else {
                    val blurred = BlurUtil.blur(cropped, radius = 25, scale = 0.25f)
                    binding.ivBlurBg.setImageBitmap(blurred)
                    if (blurred != cropped && !cropped.isRecycled) {
                        cropped.recycle()
                    }
                }
            }.onFailure { error ->
                Log.w(TAG, "setupBlurOverlay fallback to original bitmap", error)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    binding.ivBlurBg.setRenderEffect(null)
                }
                binding.ivBlurBg.setImageBitmap(cropped)
            }
        }
    }

    /** 对 Bitmap 进行非等圆角裁剪 */
    private fun clipRoundCorners(
        src: Bitmap,
        topLeft: Float, topRight: Float,
        bottomRight: Float, bottomLeft: Float
    ): Bitmap {
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        val output = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path()
        path.addRoundRect(
            RectF(0f, 0f, w, h),
            floatArrayOf(
                topLeft, topLeft, topRight, topRight,
                bottomRight, bottomRight, bottomLeft, bottomLeft
            ),
            Path.Direction.CW
        )
        canvas.clipPath(path)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return output
    }

    private fun setupViews() {
        // Close button
        binding.btnClose.setOnClickListener {
            finish()
        }

        // History button - 进入证件夹
        binding.btnHistory.setOnClickListener {
            requireLoginThen {
                startActivity(Intent(this, IdPhotoGalleryActivity::class.java))
            }
        }

        // Camera FAB - 进入通用相机的证件照模式，使用默认一寸照规格
        binding.fabCamera.setOnClickListener {
            val defaultSpec = IdPhotoSpec(
                id = 1,
                name = "一寸照",
                category = "common",
                widthMm = 25f,
                heightMm = 35f,
                widthPx = 295,
                heightPx = 413,
                isHot = true
            )
            navigateToCameraWithSpec(defaultSpec)
        }

        // 1 inch card - 进入通用相机的证件照模式，使用一寸照规格
        binding.cardSpec1inch.setOnClickListener {
            val spec1inch = IdPhotoSpec(
                id = 1,
                name = "一寸照",
                category = "common",
                widthMm = 25f,
                heightMm = 35f,
                widthPx = 295,
                heightPx = 413,
                isHot = true
            )
            navigateToCameraWithSpec(spec1inch)
        }

        // 2 inch card - 进入通用相机的证件照模式，使用二寸照规格
        binding.cardSpec2inch.setOnClickListener {
            val spec2inch = IdPhotoSpec(
                id = 2,
                name = "二寸照",
                category = "common",
                widthMm = 35f,
                heightMm = 49f,
                widthPx = 413,
                heightPx = 579,
                isHot = true
            )
            navigateToCameraWithSpec(spec2inch)
        }

        // More specs card
        binding.cardSpecMore.setOnClickListener {
            switchToTab(1)
        }

        // Quick actions - 这些操作需要先选择已有的证件照
        binding.actionBg.setOnClickListener {
            openGalleryForAction("background")
        }
        binding.actionSpec.setOnClickListener {
            openGalleryForAction("spec")
        }
        binding.actionCompress.setOnClickListener {
            // 去压缩 - 从证件夹选择已生成的证件照
            val intent = Intent(this, IdPhotoGalleryActivity::class.java)
            intent.putExtra("EDIT_ACTION", "compress")
            startActivity(intent)
        }
        binding.actionBeauty.setOnClickListener {
            openGalleryForAction("beauty")
        }
        binding.actionClothes.setOnClickListener {
            openGalleryForAction("clothes")
        }

        // Bottom tabs
        binding.tabHome.setOnClickListener {
            switchToTab(0)
        }
        binding.tabSpecs.setOnClickListener {
            switchToTab(1)
        }
    }

    private fun setupCategoryTabs() {
        // 收集分类Tab
        categoryTabs.clear()
        categoryTabs.add(binding.tabHot)
        categoryTabs.add(binding.tabInch)
        categoryTabs.add(binding.tabExam)
        categoryTabs.add(binding.tabVisa)
        categoryTabs.add(binding.tabStudent)

        // 设置分类Tab点击事件
        binding.tabHot.setOnClickListener { selectCategory("hot", "热门", "🔥") }
        binding.tabInch.setOnClickListener { selectCategory("common", "寸照", "") }
        binding.tabExam.setOnClickListener { selectCategory("exam", "考试", "") }
        binding.tabVisa.setOnClickListener { selectCategory("visa", "签证", "") }
        binding.tabStudent.setOnClickListener { selectCategory("student", "学生", "") }
    }

    private fun selectCategory(category: String, title: String, icon: String) {
        currentCategory = category

        // 更新Tab样式
        categoryTabs.forEach { tab ->
            tab.setTextColor(resources.getColor(R.color.text_secondary, null))
        }

        val selectedTab = when (category) {
            "hot" -> binding.tabHot
            "common" -> binding.tabInch
            "exam" -> binding.tabExam
            "visa" -> binding.tabVisa
            "student" -> binding.tabStudent
            else -> binding.tabHot
        }
        selectedTab.setTextColor(resources.getColor(R.color.blue_primary, null))

        // 更新分类标题
        binding.tvCategoryTitle.text = title
        binding.tvCategoryIcon.text = icon
        binding.tvCategoryIcon.visibility = if (icon.isNotEmpty()) View.VISIBLE else View.GONE

        // 过滤并显示对应分类的规格
        filterSpecsByCategory(category)
    }

    private fun filterSpecsByCategory(category: String) {
        val filteredSpecs = if (category == "hot") {
            allSpecs.filter { it.isHot }
        } else {
            allSpecs.filter { it.category == category }
        }
        specExpandableAdapter.submitList(filteredSpecs)
    }

    private fun switchToTab(tab: Int) {
        if (currentTab == tab) return
        currentTab = tab

        when (tab) {
            0 -> {
                // 切换到首页
                binding.scrollView.visibility = View.VISIBLE
                binding.layoutSpecsContent.visibility = View.GONE
                binding.ivBackground.visibility = View.VISIBLE
                binding.layoutTitleBar.visibility = View.VISIBLE

                // 更新底部Tab样式
                updateBottomTabStyles(true)
            }
            1 -> {
                // 切换到规格模版
                binding.scrollView.visibility = View.GONE
                binding.layoutSpecsContent.visibility = View.VISIBLE
                binding.ivBackground.visibility = View.GONE
                binding.layoutTitleBar.visibility = View.GONE

                // 更新底部Tab样式
                updateBottomTabStyles(false)

                // 重新加载当前分类数据
                selectCategory(currentCategory,
                    when(currentCategory) {
                        "hot" -> "热门"
                        "common" -> "寸照"
                        "exam" -> "考试"
                        "visa" -> "签证"
                        "student" -> "学生"
                        else -> "热门"
                    },
                    if (currentCategory == "hot") "🔥" else ""
                )
            }
        }
    }

    private fun updateBottomTabStyles(isHomeSelected: Boolean) {
        val blueColor = resources.getColor(R.color.blue_primary, null)
        val grayColor = resources.getColor(R.color.text_hint, null)

        if (isHomeSelected) {
            // 首页选中
            binding.ivTabHome.setColorFilter(blueColor)
            binding.tvTabHome.setTextColor(blueColor)
            binding.ivTabSpecs.setColorFilter(grayColor)
            binding.tvTabSpecs.setTextColor(grayColor)
        } else {
            // 规格模版选中
            binding.ivTabHome.setColorFilter(grayColor)
            binding.tvTabHome.setTextColor(grayColor)
            binding.ivTabSpecs.setColorFilter(blueColor)
            binding.tvTabSpecs.setTextColor(blueColor)
        }
    }

    private fun setupRecyclerView() {
        // 首页热门规格适配器
        specAdapter = IdPhotoSpecAdapter(
            onSpecClick = { spec ->
                // 点击规格卡片 - 进入通用相机的证件照模式，传递选中的规格
                navigateToCameraWithSpec(spec)
            },
            onTakePhotoClick = { spec ->
                // 点击直接拍照按钮 - 进入通用相机的证件照模式，传递选中的规格
                navigateToCameraWithSpec(spec)
            }
        )

        binding.rvHotSpecs.apply {
            layoutManager = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
            adapter = specAdapter
            isNestedScrollingEnabled = false
        }

        // 规格模版页面的可展开适配器
        specExpandableAdapter = IdPhotoSpecExpandableAdapter(
            onTakePhotoClick = { spec ->
                navigateToCameraWithSpec(spec)
            }
        )

        binding.rvAllSpecs.apply {
            layoutManager = LinearLayoutManager(this@IdPhotoHomeActivity)
            adapter = specExpandableAdapter
            itemAnimator = null
        }
    }

    /**
     * 设置 NestedScrollView 滚动监听，实现热门规格分页加载
     */
    private fun setupScrollListener() {
        binding.scrollView.setOnScrollChangeListener { v: View, scrollX: Int, scrollY: Int, oldScrollX: Int, oldScrollY: Int ->
            val nestedScrollView = v as androidx.core.widget.NestedScrollView
            val childView = nestedScrollView.getChildAt(0)

            // 判断是否滚动到接近底部（距离底部200dp以内）
            val threshold = (200 * resources.displayMetrics.density).toInt()
            val isNearBottom = scrollY + nestedScrollView.height + threshold >= childView.height

            if (isNearBottom && !isLoadingMore && hotSpecsDisplayCount < hotSpecs.size) {
                loadMoreHotSpecs()
            }
        }
    }

    /**
     * 加载更多热门规格
     */
    private fun loadMoreHotSpecs() {
        if (isLoadingMore || hotSpecsDisplayCount >= hotSpecs.size) return

        isLoadingMore = true

        val nextCount = minOf(hotSpecsDisplayCount + hotSpecsPageSize, hotSpecs.size)
        val newItems = hotSpecs.subList(hotSpecsDisplayCount, nextCount)

        specAdapter.appendList(newItems)
        hotSpecsDisplayCount = nextCount

        isLoadingMore = false
    }

    /**
     * 检查登录状态，如果未登录则弹出登录弹窗，登录成功后执行回调
     */
    private fun requireLoginThen(action: () -> Unit) {
        if (SessionManager.isLoggedIn(this)) {
            action()
        } else {
            val loginDialog = LoginBottomSheetDialogFragment()
            loginDialog.onLoginSuccess = {
                action()
            }
            loginDialog.show(supportFragmentManager, "LoginBottomSheetDialogFragment")
        }
    }

    /**
     * 跳转到相机页面并传递选中的规格
     */
    private fun navigateToCameraWithSpec(spec: IdPhotoSpec) {
        requireLoginThen {
            val specJson = Gson().toJson(spec)
            UnifiedCameraActivity.startFromIdPhotoHome(this, CameraMode.ID_PHOTO, specJson)
            // 如果是从拍摄页进入选择规格的，关闭当前页面
            if (isSelectForCamera) {
                finish()
            }
        }
    }

    private fun loadHotSpecs() {
        lifecycleScope.launch {
            try {
                val response = idPhotoApi.getSpecs(hot = "true")
                if (response.isSuccessful && response.body()?.code == 0) {
                    hotSpecs = response.body()?.data?.list ?: emptyList()
                    // 初始只显示前6个，避免ANR，后续滚动时加载更多
                    hotSpecsDisplayCount = minOf(hotSpecsPageSize, hotSpecs.size)
                    specAdapter.submitList(hotSpecs.take(hotSpecsDisplayCount))
                } else {
                    Log.e(TAG, "加载热门规格失败: ${response.body()?.message}")
                    // 使用默认数据
                    loadDefaultSpecs()
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载热门规格异常", e)
                // 使用默认数据
                loadDefaultSpecs()
            }
        }
    }

    private fun loadAllSpecs() {
        lifecycleScope.launch {
            try {
                val response = idPhotoApi.getSpecs()
                if (response.isSuccessful && response.body()?.code == 0) {
                    allSpecs = response.body()?.data?.list ?: emptyList()
                } else {
                    Log.e(TAG, "加载所有规格失败: ${response.body()?.message}")
                    loadDefaultAllSpecs()
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载所有规格异常", e)
                loadDefaultAllSpecs()
            }
            // 如果当前已经在规格模版Tab，需要刷新显示
            if (currentTab == 1) {
                filterSpecsByCategory(currentCategory)
            }
        }
    }

    private fun loadDefaultSpecs() {
        // 默认热门规格数据
        val defaultSpecs = listOf(
            IdPhotoSpec(
                id = 1,
                name = "教师资格证考试",
                category = "exam",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = true
            ),
            IdPhotoSpec(
                id = 2,
                name = "普通话评分考试",
                category = "exam",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = true
            ),
            IdPhotoSpec(
                id = 3,
                name = "韩国签证(旅游签)",
                category = "visa",
                widthMm = 35f,
                heightMm = 45f,
                widthPx = 413,
                heightPx = 531,
                isHot = true
            ),
            IdPhotoSpec(
                id = 4,
                name = "护照签证",
                category = "visa",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = true
            )
        )
        specAdapter.submitList(defaultSpecs)
    }

    private fun loadDefaultAllSpecs() {
        // 默认所有规格数据
        allSpecs = listOf(
            // 热门规格
            IdPhotoSpec(
                id = 1,
                name = "一寸照",
                category = "common",
                widthMm = 25f,
                heightMm = 35f,
                widthPx = 295,
                heightPx = 413,
                isHot = true
            ),
            IdPhotoSpec(
                id = 2,
                name = "二寸照",
                category = "common",
                widthMm = 35f,
                heightMm = 49f,
                widthPx = 413,
                heightPx = 579,
                isHot = true
            ),
            // 考试类
            IdPhotoSpec(
                id = 3,
                name = "国家公务员考试",
                category = "exam",
                widthMm = 25f,
                heightMm = 35f,
                widthPx = 295,
                heightPx = 413,
                isHot = true
            ),
            IdPhotoSpec(
                id = 4,
                name = "研究生入学考试",
                category = "exam",
                widthMm = 39f,
                heightMm = 52f,
                widthPx = 480,
                heightPx = 640,
                isHot = false
            ),
            IdPhotoSpec(
                id = 5,
                name = "英语四六级考试",
                category = "exam",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = false
            ),
            IdPhotoSpec(
                id = 6,
                name = "教师资格证考试",
                category = "exam",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = true
            ),
            // 签证类
            IdPhotoSpec(
                id = 7,
                name = "护照",
                category = "visa",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = false
            ),
            IdPhotoSpec(
                id = 8,
                name = "美国签证",
                category = "visa",
                widthMm = 51f,
                heightMm = 51f,
                widthPx = 600,
                heightPx = 600,
                isHot = false
            ),
            IdPhotoSpec(
                id = 9,
                name = "日本签证",
                category = "visa",
                widthMm = 45f,
                heightMm = 45f,
                widthPx = 531,
                heightPx = 531,
                isHot = false
            ),
            // 学生类
            IdPhotoSpec(
                id = 10,
                name = "学生证",
                category = "student",
                widthMm = 25f,
                heightMm = 35f,
                widthPx = 295,
                heightPx = 413,
                isHot = false
            ),
            IdPhotoSpec(
                id = 11,
                name = "毕业证",
                category = "student",
                widthMm = 33f,
                heightMm = 48f,
                widthPx = 390,
                heightPx = 567,
                isHot = false
            )
        )
    }

    private fun openGalleryForAction(action: String) {
        requireLoginThen {
            pendingEditAction = action
            imagePickerLauncher.launch("image/*")
        }
    }

    private fun handlePickedImage(uri: Uri) {
        lifecycleScope.launch {
            try {
                val imagePath = copyUriToTempFile(uri)?.absolutePath
                if (imagePath.isNullOrBlank()) {
                    Toast.makeText(this@IdPhotoHomeActivity, "图片读取失败，请重试", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 所有快捷操作都先进前置界面（选择背景色、换装、去眼镜），默认使用一寸照规格
                val defaultSpec = IdPhotoSpec(
                    id = 1,
                    name = "一寸照",
                    category = "common",
                    widthMm = 25f,
                    heightMm = 35f,
                    widthPx = 295,
                    heightPx = 413,
                    isHot = true
                )
                val intent = Intent(this@IdPhotoHomeActivity, IdPhotoClothesSelectActivity::class.java).apply {
                    putExtra("IMAGE_PATH", imagePath)
                    putExtra("SPEC_JSON", Gson().toJson(defaultSpec))
                    pendingEditAction?.let { putExtra("EDIT_ACTION", it) }
                }
                startActivity(intent)
            } catch (e: Exception) {
                Log.e(TAG, "处理相册图片失败", e)
                Toast.makeText(this@IdPhotoHomeActivity, "图片读取失败，请重试", Toast.LENGTH_SHORT).show()
            } finally {
                pendingEditAction = null
            }
        }
    }

    private fun copyUriToTempFile(uri: Uri): File? {
        return try {
            val tempDir = File(FileUtil.getTempDir(this), "id_photo_pick")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }
            val file = File(
                tempDir,
                "id_photo_${System.currentTimeMillis()}.jpg"
            )
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(file).use { output ->
                    input.copyTo(output)
                }
            }
            if (file.exists() && file.length() > 0) file else null
        } catch (e: Exception) {
            null
        }
    }
}
