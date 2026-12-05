package com.example.lumiscan.ui.activity

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.databinding.ActivityUnifiedCameraBinding
import com.example.lumiscan.ui.fragment.camera.DocumentScanFragment
import com.example.lumiscan.ui.fragment.camera.ExamEraseFragment
import com.example.lumiscan.ui.fragment.camera.IdCardScanFragment
import com.example.lumiscan.ui.fragment.camera.IdPhotoFragment
import com.example.lumiscan.ui.fragment.camera.PptScanFragment
import com.example.lumiscan.ui.fragment.camera.WhiteboardScanFragment
import com.example.lumiscan.ui.fragment.camera.HandwritingScanFragment
import com.example.lumiscan.ui.fragment.camera.QrScanFragment
import com.example.lumiscan.ui.fragment.camera.TextExtractFragment
import com.example.lumiscan.ui.fragment.camera.WatermarkRemoveFragment
import com.example.lumiscan.ui.viewmodel.UnifiedCameraViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.example.lumiscan.analytics.events.PageEvents
import com.example.lumiscan.analytics.events.ScanEvents
import com.example.lumiscan.analytics.enums.ScanMode

/**
 * 统一相机 Activity
 * 整合文档扫描、证件扫描、二维码扫描、文字提取四种模式
 */
class UnifiedCameraActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_INITIAL_MODE = "extra_initial_mode"
        const val EXTRA_SCAN_ONLY_MODE = "extra_scan_only_mode"
        const val EXTRA_EXISTING_DOCUMENT_ID = "extra_existing_document_id"
        const val EXTRA_EXISTING_DOCUMENT_TITLE = "extra_existing_document_title"
        const val EXTRA_EXISTING_IMAGES = "extra_existing_images"
        const val EXTRA_SIGNATURE_CAPTURE_MODE = "extra_signature_capture_mode"
        const val EXTRA_SIGNATURE_SUBJECT_TYPE = "extra_signature_subject_type"
        const val EXTRA_RETURN_TARGET = "extra_return_target"
        const val EXTRA_SELECTED_SPEC_JSON = "extra_selected_spec_json"
        const val RETURN_TARGET_ID_PHOTO_HOME = "id_photo_home"

        /**
         * 启动统一相机
         * @param initialMode 初始模式，默认为文档扫描
         */
        fun start(context: Context, initialMode: CameraMode = CameraMode.DOCUMENT_SCAN) {
            val intent = Intent(context, UnifiedCameraActivity::class.java).apply {
                putExtra(EXTRA_INITIAL_MODE, initialMode.index)
            }
            context.startActivity(intent)
        }

        fun startForSignatureCapture(
            context: Context,
            initialMode: CameraMode = CameraMode.DOCUMENT_SCAN
        ) {
            val intent = createSignatureCaptureIntent(context, initialMode)
            context.startActivity(intent)
        }

        fun createSignatureCaptureIntent(
            context: Context,
            initialMode: CameraMode = CameraMode.DOCUMENT_SCAN,
            subjectType: SignatureScanCropActivity.SubjectType =
                SignatureScanCropActivity.SubjectType.SIGNATURE
        ): Intent {
            return Intent(context, UnifiedCameraActivity::class.java).apply {
                putExtra(EXTRA_INITIAL_MODE, initialMode.index)
                putExtra(EXTRA_SIGNATURE_CAPTURE_MODE, true)
                putExtra(EXTRA_SIGNATURE_SUBJECT_TYPE, subjectType.name)
            }
        }

        /**
         * 启动统一相机 - 从证件照主页进入
         * @param specJson 选中的规格JSON，可为null
         */
        fun startFromIdPhotoHome(
            context: Context,
            initialMode: CameraMode = CameraMode.ID_PHOTO,
            specJson: String? = null
        ) {
            val intent = Intent(context, UnifiedCameraActivity::class.java).apply {
                putExtra(EXTRA_INITIAL_MODE, initialMode.index)
                putExtra(EXTRA_RETURN_TARGET, RETURN_TARGET_ID_PHOTO_HOME)
                specJson?.let { putExtra(EXTRA_SELECTED_SPEC_JSON, it) }
            }
            context.startActivity(intent)
        }

        /**
         * 启动统一相机 - 继续添加模式
         * 用于从文档详情页进入，继续添加页面到现有文档
         * @param initialMode 初始相机模式，默认为文档扫描，试卷擦除类型应传入 EXAM_ERASE
         */
        fun startForScanOnly(
            context: Context,
            documentId: String,
            documentTitle: String,
            existingImages: ArrayList<String>,
            initialMode: CameraMode = CameraMode.DOCUMENT_SCAN
        ) {
            val intent = Intent(context, UnifiedCameraActivity::class.java).apply {
                putExtra(EXTRA_INITIAL_MODE, initialMode.index)
                putExtra(EXTRA_SCAN_ONLY_MODE, true)
                putExtra(EXTRA_EXISTING_DOCUMENT_ID, documentId)
                putExtra(EXTRA_EXISTING_DOCUMENT_TITLE, documentTitle)
                putStringArrayListExtra(EXTRA_EXISTING_IMAGES, existingImages)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityUnifiedCameraBinding
    private lateinit var viewModel: UnifiedCameraViewModel

    // 模式Tab列表，按顺序排列
    private val modeTabViews = mutableListOf<TextView>()
    private val cameraModes = listOf(
        CameraMode.DOCUMENT_SCAN,
        CameraMode.PPT_SCAN,
        CameraMode.WHITEBOARD_SCAN,
        CameraMode.HANDWRITING_SCAN,
        CameraMode.ID_CARD_SCAN,
        CameraMode.QR_SCAN,
        CameraMode.TEXT_EXTRACT,
        CameraMode.EXAM_ERASE,
        CameraMode.WATERMARK_REMOVE,
        CameraMode.ID_PHOTO
    )
    private var isScrolling = false

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.setHasPermission(true)
            hidePermissionGuide()
            startCamera()
        } else {
            showPermissionGuide()
            Toast.makeText(this, "需要相机权限才能使用扫描功能", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 初始化 ViewModel
        viewModel = ViewModelProvider(this)[UnifiedCameraViewModel::class.java]

        // 全屏沉浸式
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityUnifiedCameraBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 处理系统栏
        setupWindowInsets()

        // 解析Intent参数
        parseIntentExtras()

        // 埋点：扫描拍摄页浏览
        val initialModeIndex = intent.getIntExtra(EXTRA_INITIAL_MODE, CameraMode.DOCUMENT_SCAN.index)
        val scanMode = cameraModes.getOrNull(initialModeIndex)?.name?.lowercase() ?: "document_scan"
        PageEvents.trackScanCapture(this, scanMode)

        // 设置UI
        setupViews()

        // 观察状态
        observeState()

        // 检查权限
        checkPermissionAndStartCamera()

        // 设置初始Fragment
        if (savedInstanceState == null) {
            switchToFragment(viewModel.currentMode.value)
        }
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.topToolbar) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars())
            view.setPadding(view.paddingLeft, insets.top, view.paddingRight, view.paddingBottom)
            windowInsets
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomControlPanel) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, insets.bottom + 16)
            windowInsets
        }
    }

    private fun parseIntentExtras() {
        val initialModeIndex = intent.getIntExtra(EXTRA_INITIAL_MODE, 0)
        val initialMode = CameraMode.fromIndex(initialModeIndex)
        viewModel.setInitialMode(initialMode)

        val isScanOnlyMode = intent.getBooleanExtra(EXTRA_SCAN_ONLY_MODE, false)
        if (isScanOnlyMode) {
            val documentId = intent.getStringExtra(EXTRA_EXISTING_DOCUMENT_ID)
            val documentTitle = intent.getStringExtra(EXTRA_EXISTING_DOCUMENT_TITLE)
            val existingImages = intent.getStringArrayListExtra(EXTRA_EXISTING_IMAGES) ?: arrayListOf()
            viewModel.setScanOnlyMode(true, documentId, documentTitle, existingImages)
        }

        val isSignatureCaptureMode = intent.getBooleanExtra(EXTRA_SIGNATURE_CAPTURE_MODE, false)
        viewModel.setSignatureCaptureMode(isSignatureCaptureMode)
    }

    private fun setupViews() {
        // 返回按钮
        binding.btnBack.setOnClickListener {
            handleBackNavigation()
        }

        // 闪光灯按钮
        binding.btnFlash.setOnClickListener {
            val isOn = viewModel.cameraManager.toggleFlash()
            binding.btnFlash.setImageResource(
                if (isOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off
            )
        }

        // 初始化Tab列表
        modeTabViews.clear()
        modeTabViews.addAll(listOf(
            binding.btnModeDocument,
            binding.btnModePptScan,
            binding.btnModeWhiteboardScan,
            binding.btnModeHandwritingScan,
            binding.btnModeIdCard,
            binding.btnModeQrCode,
            binding.btnModeTextExtract,
            binding.btnModeExamErase,
            binding.btnModeWatermark,
            binding.btnModeIdPhoto
        ))

        // 为每个Tab设置点击事件
        modeTabViews.forEachIndexed { index, tab ->
            tab.setOnClickListener {
                switchMode(cameraModes[index])
            }
        }

        // 设置滚动视图
        setupModeScrollView()

        // 加载GIF动画
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(binding.loadingGif)
    }

    private fun setupModeScrollView() {
        // 等待布局完成后计算spacer宽度
        binding.modeScrollView.viewTreeObserver.addOnGlobalLayoutListener(
            object : ViewTreeObserver.OnGlobalLayoutListener {
                override fun onGlobalLayout() {
                    binding.modeScrollView.viewTreeObserver.removeOnGlobalLayoutListener(this)

                    // 计算spacer宽度：屏幕宽度的一半减去第一个Tab宽度的一半
                    val scrollViewWidth = binding.modeScrollView.width
                    val firstTabWidth = binding.btnModeDocument.width
                    val lastTabWidth = binding.btnModeIdPhoto.width
                    val leftSpacerWidth = (scrollViewWidth - firstTabWidth) / 2
                    val rightSpacerWidth = (scrollViewWidth - lastTabWidth) / 2

                    // 设置左右spacer宽度
                    binding.leftSpacer.layoutParams.width = leftSpacerWidth
                    binding.rightSpacer.layoutParams.width = rightSpacerWidth
                    binding.leftSpacer.requestLayout()
                    binding.rightSpacer.requestLayout()

                    // 滚动到当前选中的Tab
                    scrollToMode(viewModel.currentMode.value, false)
                }
            }
        )

        // 添加滚动停止监听，自动对齐到最近的Tab
        binding.modeScrollView.setOnScrollChangeListener { _, scrollX, _, _, _ ->
            if (!isScrolling) return@setOnScrollChangeListener
        }

        // 使用触摸监听来检测滚动结束
        binding.modeScrollView.setOnTouchListener { _, event ->
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    isScrolling = true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    isScrolling = false
                    // 延迟一下等滚动惯性结束
                    binding.modeScrollView.postDelayed({
                        snapToNearestTab()
                    }, 100)
                }
            }
            false
        }
    }

    private fun snapToNearestTab() {
        val scrollX = binding.modeScrollView.scrollX
        val scrollViewCenterX = scrollX + binding.modeScrollView.width / 2

        var nearestTab: TextView? = null
        var nearestDistance = Int.MAX_VALUE
        var nearestIndex = 0

        modeTabViews.forEachIndexed { index, tab ->
            val tabCenterX = tab.left + tab.width / 2
            val distance = kotlin.math.abs(tabCenterX - scrollViewCenterX)
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearestTab = tab
                nearestIndex = index
            }
        }

        nearestTab?.let {
            val targetMode = cameraModes[nearestIndex]
            if (viewModel.currentMode.value != targetMode) {
                switchMode(targetMode)
            } else {
                // 只滚动对齐，不切换模式
                scrollToMode(targetMode, true)
            }
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 观察当前模式
                launch {
                    viewModel.currentMode.collectLatest { mode ->
                        updateModeIndicators(mode)
                    }
                }

                // 继续添加/签名拍摄模式下，隐藏模式切换滚动栏
                launch {
                    launch {
                        viewModel.isScanOnlyMode.collectLatest {
                            val hideModeSwitch = it || viewModel.isSignatureCaptureMode.value
                            binding.modeSwitchContainer.visibility = if (hideModeSwitch) View.GONE else View.VISIBLE
                        }
                    }
                    launch {
                        viewModel.isSignatureCaptureMode.collectLatest {
                            val hideModeSwitch = it || viewModel.isScanOnlyMode.value
                            binding.modeSwitchContainer.visibility = if (hideModeSwitch) View.GONE else View.VISIBLE
                        }
                    }
                }

                // 观察加载状态
                launch {
                    viewModel.isLoading.collectLatest { isLoading ->
                        binding.loadingContainer.visibility = if (isLoading) View.VISIBLE else View.GONE
                    }
                }

                // 观察加载文字
                launch {
                    viewModel.loadingMessage.collectLatest { message ->
                        if (message.isNotEmpty()) {
                            binding.loadingText.text = message
                        } else {
                            binding.loadingText.text = "正在处理..."
                        }
                    }
                }

                // 观察闪光灯状态
                launch {
                    viewModel.cameraManager.isFlashOn.collectLatest { isOn ->
                        binding.btnFlash.setImageResource(
                            if (isOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off
                        )
                    }
                }
            }
        }
    }

    private fun checkPermissionAndStartCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.setHasPermission(true)
            hidePermissionGuide()
            startCamera()
        } else {
            showPermissionGuide()
        }
    }

    private fun startCamera() {
        viewModel.cameraManager.initialize(
            lifecycleOwner = this,
            previewView = binding.previewView,
            mode = viewModel.currentMode.value,
            onReady = {
                // 相机就绪
            },
            onError = { e ->
                Toast.makeText(this, "相机启动失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun showPermissionGuide() {
        findViewById<View>(R.id.permission_guide_container)?.visibility = View.VISIBLE
        findViewById<View>(R.id.btn_grant_permission)?.setOnClickListener {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
        findViewById<View>(R.id.btn_cancel_permission)?.setOnClickListener {
            finish()
        }
    }

    private fun hidePermissionGuide() {
        findViewById<View>(R.id.permission_guide_container)?.visibility = View.GONE
    }

    private fun switchMode(mode: CameraMode) {
        if (viewModel.currentMode.value == mode) return

        viewModel.switchMode(mode)
        switchToFragment(mode)
    }

    private fun switchToFragment(mode: CameraMode) {
        val fragment = when (mode) {
            CameraMode.DOCUMENT_SCAN -> DocumentScanFragment.newInstance()
            CameraMode.ID_CARD_SCAN -> IdCardScanFragment.newInstance()
            CameraMode.QR_SCAN -> QrScanFragment.newInstance()
            CameraMode.TEXT_EXTRACT -> TextExtractFragment.newInstance()
            CameraMode.EXAM_ERASE -> ExamEraseFragment.newInstance()
            CameraMode.WATERMARK_REMOVE -> WatermarkRemoveFragment.newInstance()
            CameraMode.ID_PHOTO -> IdPhotoFragment.newInstance()
            CameraMode.PPT_SCAN -> PptScanFragment.newInstance()
            CameraMode.WHITEBOARD_SCAN -> WhiteboardScanFragment.newInstance()
            CameraMode.HANDWRITING_SCAN -> HandwritingScanFragment.newInstance()
        }

        supportFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.fade_in, R.anim.fade_out)
            .replace(R.id.fragmentContainer, fragment)
            .commit()
    }

    private var isFirstUpdate = true
    private var indicatorAnimator: ValueAnimator? = null

    private fun updateModeIndicators(mode: CameraMode) {
        val index = cameraModes.indexOf(mode)
        if (index < 0 || index >= modeTabViews.size) return

        val targetTab = modeTabViews[index]

        // 滚动到选中的Tab
        scrollToMode(mode, !isFirstUpdate)

        // 更新指示器宽度（带动画）
        updateIndicatorWidth(targetTab, !isFirstUpdate)

        isFirstUpdate = false

        // 更新文字颜色和大小
        val selectedColor = ContextCompat.getColor(this, android.R.color.white)
        val unselectedColor = 0x80FFFFFF.toInt()

        modeTabViews.forEachIndexed { i, tab ->
            val isSelected = cameraModes[i] == mode
            tab.setTextColor(if (isSelected) selectedColor else unselectedColor)
            tab.textSize = if (isSelected) 16f else 15f
        }
    }

    private fun updateIndicatorWidth(targetTab: TextView, animate: Boolean) {
        targetTab.post {
            // 使用选中状态的字号（16sp）测量文字宽度
            val paint = android.text.TextPaint(targetTab.paint)
            paint.textSize = android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP, 16f, resources.displayMetrics
            )
            val textWidth = paint.measureText(targetTab.text.toString()).toInt()
            // 指示器宽度 = 文字宽度 + 8dp
            val targetWidth = textWidth + (8 * resources.displayMetrics.density).toInt()

            val indicator = binding.slidingIndicator
            val currentWidth = indicator.layoutParams.width

            if (animate && currentWidth > 0) {
                // 取消之前的动画
                indicatorAnimator?.cancel()

                // 宽度变化动画
                indicatorAnimator = ValueAnimator.ofInt(currentWidth, targetWidth).apply {
                    duration = 250
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { animator ->
                        val width = animator.animatedValue as Int
                        indicator.layoutParams.width = width
                        indicator.requestLayout()
                    }
                    start()
                }
            } else {
                // 直接设置宽度
                indicator.layoutParams.width = targetWidth
                indicator.requestLayout()
            }
        }
    }

    private fun scrollToMode(mode: CameraMode, animate: Boolean) {
        val index = cameraModes.indexOf(mode)
        if (index < 0 || index >= modeTabViews.size) return

        val targetTab = modeTabViews[index]

        targetTab.post {
            // 计算需要滚动到的位置：让Tab居中
            val tabCenterX = targetTab.left + targetTab.width / 2
            val scrollViewCenterX = binding.modeScrollView.width / 2
            val targetScrollX = tabCenterX - scrollViewCenterX

            if (animate) {
                binding.modeScrollView.smoothScrollTo(targetScrollX, 0)
            } else {
                binding.modeScrollView.scrollTo(targetScrollX, 0)
            }
        }
    }

    /**
     * 获取拍摄按钮容器，供Fragment填充
     */
    fun getCaptureControlContainer(): View = binding.captureControlContainer

    /**
     * 获取PreviewView，供Fragment使用
     */
    fun getPreviewView() = binding.previewView

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 让当前Fragment处理返回事件
        val currentFragment = supportFragmentManager.findFragmentById(R.id.fragmentContainer)
        if (currentFragment is OnBackPressedHandler && currentFragment.handleBackPressed()) {
            return
        }
        handleBackNavigation()
    }

    private fun handleBackNavigation() {
        // 继续添加模式下，直接返回到文档详情页
        if (viewModel.isScanOnlyMode.value) {
            finish()
            return
        }
        if (viewModel.isSignatureCaptureMode.value) {
            finish()
            return
        }
        if (shouldReturnToIdPhotoHome()) {
            navigateBackToIdPhotoHome()
            return
        }
        navigateBackToMain()
    }

    private fun shouldReturnToIdPhotoHome(): Boolean {
        return intent.getStringExtra(EXTRA_RETURN_TARGET) == RETURN_TARGET_ID_PHOTO_HOME
    }

    private fun navigateBackToIdPhotoHome() {
        val intent = Intent(this, com.example.lumiscan.ui.activity.idphoto.IdPhotoHomeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }

    private fun navigateBackToMain() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }

    override fun onPause() {
        super.onPause()
        viewModel.cameraManager.pause()
    }

    override fun onResume() {
        super.onResume()
        if (viewModel.hasPermission.value) {
            viewModel.cameraManager.resume()
        }
    }

    /**
     * Fragment返回事件处理接口
     */
    interface OnBackPressedHandler {
        fun handleBackPressed(): Boolean
    }
}
