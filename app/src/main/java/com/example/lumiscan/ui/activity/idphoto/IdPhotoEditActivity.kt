package com.example.lumiscan.ui.activity.idphoto

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.ViewFlipper
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.google.gson.Gson
import com.example.lumiscan.R
import com.example.lumiscan.core.beauty.model.*
import com.example.lumiscan.core.idphoto.ForegroundComposer
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.remote.dto.BeautyParams
import com.example.lumiscan.data.remote.dto.IdPhoto
import com.example.lumiscan.data.remote.dto.IdPhotoSpec
import com.example.lumiscan.data.repository.IdPhotoException
import com.example.lumiscan.data.repository.IdPhotoRepository
import com.example.lumiscan.ui.activity.PhoneLoginActivity
import com.example.lumiscan.ui.dialog.VipUpgradeDialog
import com.example.lumiscan.ui.adapter.BeautyPresetAdapter
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.example.lumiscan.ui.adapter.IdPhotoClothesAdapter
import com.example.lumiscan.ui.adapter.IdPhotoSpecSimpleAdapter
import com.example.lumiscan.ui.adapter.MakeupColorAdapter
import com.example.lumiscan.ui.viewmodel.IdPhotoEditViewModel
import com.example.lumiscan.ui.viewmodel.MakeupSubType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.example.lumiscan.util.OssImageLoader
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.sqrt
import kotlin.coroutines.resume

class IdPhotoEditActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "IdPhotoEditActivity"
        private const val LOADING_OVERLAY_STATUS_BAR_COLOR = "#E6F5F6F8"

        /**
         * 使用示例数据启动编辑页面（用于调试 UI）
         * 长按证件照首页标题可触发此入口
         */
        fun startDemo(context: android.content.Context) {
            val intent = Intent(context, IdPhotoEditActivity::class.java)
            intent.putExtra("DEMO_MODE", true)
            context.startActivity(intent)
        }
    }

    private val viewModel: IdPhotoEditViewModel by viewModels()

    // Views - Panels
    private lateinit var panelSize: View
    private lateinit var panelBg: View
    private lateinit var panelBeauty: View
    private lateinit var panelClothes: View

    // Views - Tabs
    private lateinit var tabSize: LinearLayout
    private lateinit var tabBg: LinearLayout
    private lateinit var tabBeauty: LinearLayout
    private lateinit var tabClothes: LinearLayout

    private lateinit var tvTabSize: TextView
    private lateinit var tvTabBg: TextView
    private lateinit var tvTabBeauty: TextView
    private lateinit var tvTabClothes: TextView

    private lateinit var indicatorSize: View
    private lateinit var indicatorBg: View
    private lateinit var indicatorBeauty: View
    private lateinit var indicatorClothes: View

    private lateinit var tvTitle: TextView
    private lateinit var tvSpecDesc: TextView
    private lateinit var btnBack: View
    private lateinit var btnExport: View
    private lateinit var ivPreview: ImageView
    private lateinit var cardPreview: androidx.cardview.widget.CardView
    private lateinit var previewContainer: FrameLayout

    // Loading overlay
    private lateinit var loadingOverlay: FrameLayout
    private lateinit var tvLoadingTitle: TextView
    private lateinit var tvLoadingMessage: TextView
    private lateinit var ivLoadingPreview: ImageView
    private lateinit var cardLoadingPreview: androidx.cardview.widget.CardView
    private lateinit var progressLoading: android.widget.ProgressBar

    // Background panel views
    private lateinit var tabCommonColor: TextView
    private lateinit var tabCustomColor: TextView
    private lateinit var indicatorCommonColor: View
    private lateinit var indicatorCustomColor: View
    private lateinit var layoutCommonColors: View
    private lateinit var layoutCustomColor: View
    private lateinit var colorWhite: View
    private lateinit var colorBlue: View
    private lateinit var colorRed: View
    private lateinit var colorGray: View
    private lateinit var colorCyan: View
    private lateinit var ivCheckWhite: ImageView
    private lateinit var ivCheckRed: ImageView
    private lateinit var ivCheckBlue: ImageView
    private lateinit var ivCheckGray: ImageView
    private lateinit var ivCheckCyan: ImageView
    private lateinit var hueSeekBar: com.example.lumiscan.ui.widget.HueSeekBar
    private var currentBgColorKey: String? = null // 当前选中的常用颜色key，自定义色时为null

    // Size panel views
    private lateinit var rvSpecs: RecyclerView
    private lateinit var specAdapter: IdPhotoSpecSimpleAdapter
    private lateinit var tabSpecCommon: TextView
    private lateinit var tabSpecExam: TextView
    private lateinit var tabSpecVisa: TextView
    private lateinit var tabSpecStudent: TextView
    private lateinit var tabSpecProfessional: TextView
    private lateinit var tabSpecCustom: View
    private lateinit var tvTabSpecCustom: TextView
    private lateinit var indicatorSpecCommon: View
    private lateinit var indicatorSpecExam: View
    private lateinit var indicatorSpecVisa: View
    private lateinit var indicatorSpecStudent: View
    private lateinit var indicatorSpecProfessional: View
    private var currentSpecCategory: String = "common"
    private var allSpecs: List<IdPhotoSpec> = emptyList()

    // Beauty panel views - 重构为顶部TAB + 内容面板
    private lateinit var tabBeautyPreset: TextView
    private lateinit var tabSmoothing: TextView
    private lateinit var tabWhitening: TextView
    private lateinit var tabMakeup: TextView
    private lateinit var indicatorBeautyPreset: View
    private lateinit var indicatorSmoothing: View
    private lateinit var indicatorWhitening: View
    private lateinit var indicatorMakeup: View
    private lateinit var flipperBeautyContent: ViewFlipper
    // 一键美化预设卡片
    private lateinit var cardPresetOriginal: androidx.cardview.widget.CardView
    private lateinit var cardPresetNatural: androidx.cardview.widget.CardView
    private lateinit var cardPresetExquisite: androidx.cardview.widget.CardView
    private lateinit var cardPresetVitality: androidx.cardview.widget.CardView
    private lateinit var cardPresetChildlike: androidx.cardview.widget.CardView
    private var currentPreset: String = "original"  // 当前选中的预设
    // 磨皮面板
    private lateinit var seekbarSmoothing: SeekBar
    private lateinit var tvSmoothingValue: TextView
    // 美白面板
    private lateinit var seekbarWhitening: SeekBar
    private lateinit var tvWhiteningValue: TextView
    // 淡妆面板
    private lateinit var tabLipstick: TextView
    private lateinit var tabBlush: TextView
    private lateinit var tabEyeshadow: TextView
    private lateinit var tabEyebrow: TextView
    private lateinit var tabContour: TextView
    private lateinit var indicatorLipstick: View
    private lateinit var indicatorBlush: View
    private lateinit var indicatorEyeshadow: View
    private lateinit var indicatorEyebrow: View
    private lateinit var indicatorContour: View
    private lateinit var rvMakeupColors: RecyclerView
    private lateinit var makeupColorAdapter: MakeupColorAdapter
    private lateinit var seekbarMakeup: SeekBar
    private lateinit var tvMakeupSliderLabel: TextView
    private lateinit var tvMakeupSliderValue: TextView
    private var currentBeautyTab = 0  // 0=一键美化, 1=磨皮, 2=美白, 3=淡妆
    private var currentMakeupSubType = MakeupSubType.LIPSTICK

    // Clothes panel views
    private lateinit var rvClothes: RecyclerView
    private lateinit var clothesAdapter: IdPhotoClothesAdapter
    private lateinit var tabMale: TextView
    private lateinit var tabFemale: TextView
    private lateinit var tabStudent: TextView
    private lateinit var tabChild: TextView
    private var currentClothesCategory: String? = "male"

    // Bottom panel dynamic sizing
    private lateinit var toolContentContainer: FrameLayout
    private lateinit var guidelineBottomPanel: androidx.constraintlayout.widget.Guideline
    private val defaultContentHeightDp = 135
    private val beautyContentHeightDp = 165 // 美颜TAB额外增加30dp空间

    private val selectedColor = Color.parseColor("#1E90FF")
    private val unselectedColor = Color.parseColor("#999999")
    private val beautyTabSelectedColor = Color.parseColor("#1E90FF")
    private val beautyTabUnselectedColor = Color.parseColor("#666666")

    // Background colors map
    private val backgroundColors = mapOf(
        "white" to "#FFFFFF",
        "blue" to "#4285F4",
        "red" to "#DB4437",
        "gray" to "#9AA0A6",
        "cyan" to "#96BCCB"
    )

    // Current beauty params
    private var currentBeautyParams = BeautyParams()
    private var isBackgroundTabActive: Boolean = false
    private var currentMainTab: Int = 0
    private var localBeautySourceKey: String? = null
    private var isCreatingIdPhoto: Boolean = false
    private var pendingClothesId: Int = 0  // 从换装选择界面传入，>0 表示需要自动换装
    private var pendingBgColor: String? = null  // 从效果选择界面传入的背景色
    private var pendingAutoBgColor: String? = null  // 自动AI链路使用的背景色，避免被背景面板初始化提前清空
    private var pendingRemoveGlasses: Boolean = false  // 是否需要 AI 去眼镜
    private var pendingRetouchLevel: String = "medium"  // 精修程度
    private var autoEffectsStarted: Boolean = false  // 防止重复触发自动效果
    private var keepLoadingUntilAiResult: Boolean = false  // 去眼镜自动链路期间，保持加载态直到 AI 图返回
    private var shouldAutoGenerateOnEntry: Boolean = false
    private var strictAiThenMattingFlow: Boolean = false

    // 背景编辑本地工作流状态
    private data class BackgroundEditState(
        val selectedBackgroundColor: String = "#FFFFFF",
        val hasUnsavedBackgroundChange: Boolean = false
    )

    private data class LocalBeautySource(
        val key: String,
        val imagePath: String? = null,
        val imageUrl: String? = null,
        val inMemoryBitmap: Bitmap? = null
    )

    private sealed class LocalMattingState {
        object NotReady : LocalMattingState()
        data class Preparing(val photoId: Int) : LocalMattingState()
        data class Ready(
            val photoId: Int,
            val foregroundData: ForegroundComposer.ForegroundData,
            val qualityScore: Float
        ) : LocalMattingState()
        data class Failed(val reason: String) : LocalMattingState()
    }

    private enum class PreviewBaseMode {
        AI_BASE,
        MATTING_BASE
    }

    private val foregroundComposer = ForegroundComposer()
    private val repository by lazy { IdPhotoRepository.getInstance(this) }
    private val ossManager by lazy { OSSManager.getInstance(this) }
    private var localMattingState: LocalMattingState = LocalMattingState.NotReady
    private var backgroundEditState = BackgroundEditState()
    private var isBackgroundSaving = false
    private var backgroundFlowInitDone = false
    private var backgroundStatePhotoId: Int? = null
    private var previewBaseMode: PreviewBaseMode = PreviewBaseMode.AI_BASE
    private var previewModePhotoId: Int? = null
    private val mattingRetryNextAtMsByPhotoId = mutableMapOf<Int, Long>()
    private val mattingRetryThrottleMs = 2500L
    private var foregroundSourceSignature: String? = null
    private val foregroundPrepareMutex = Mutex()
    private var mattingRetryJob: Job? = null
    private var mattingRetryPhotoId: Int? = null
    private var lastMattingFailureReason: String? = null
    private var defaultStatusBarColor: Int = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_id_photo_edit)
        defaultStatusBarColor = window.statusBarColor

        initViews()
        setupAdapters()
        setupListeners()
        setupObservers()

        // Get data from intent
        val isDemoMode = intent.getBooleanExtra("DEMO_MODE", false)
        val imagePath = intent.getStringExtra("IMAGE_PATH")
        val specJson = intent.getStringExtra("SPEC_JSON")
        val idPhotoId = intent.getIntExtra("ID_PHOTO_ID", -1)
        val previewUrl = intent.getStringExtra("PREVIEW_URL")
        val idPhotoJson = intent.getStringExtra("ID_PHOTO_JSON")
        val editAction = intent.getStringExtra("EDIT_ACTION")
        pendingClothesId = intent.getIntExtra("SELECTED_CLOTHES_ID", 0)
        pendingBgColor = intent.getStringExtra("BACKGROUND_COLOR")
        pendingAutoBgColor = pendingBgColor
        pendingRemoveGlasses = intent.getBooleanExtra("REMOVE_GLASSES", false)
        pendingRetouchLevel = intent.getStringExtra("RETOUCH_LEVEL") ?: "medium"
        shouldAutoGenerateOnEntry = !imagePath.isNullOrEmpty() || pendingRemoveGlasses || pendingClothesId > 0
        strictAiThenMattingFlow = shouldAutoGenerateOnEntry
        keepLoadingUntilAiResult = shouldAutoGenerateOnEntry

        // 统一隐藏换装TAB（换装在前置选择界面完成）
        tabClothes.visibility = View.GONE

        // Demo 模式：使用示例数据，方便调试 UI
        if (isDemoMode) {
            setupDemoMode()
        } else {
            // Parse spec if provided
            val spec = specJson?.let {
                try {
                    Gson().fromJson(it, IdPhotoSpec::class.java)
                } catch (e: Exception) {
                    null
                }
            }

            val idPhotoFromJson = idPhotoJson?.let {
                try {
                    Gson().fromJson(it, IdPhoto::class.java)
                } catch (e: Exception) {
                    null
                }
            }
            val previewModeId = idPhotoFromJson?.id?.takeIf { it > 0 } ?: idPhotoId.takeIf { it > 0 }
            previewModeId?.let { primePreviewModeByPhotoId(it) }

            // Check if editing existing photo (from gallery)
            if (idPhotoFromJson != null) {
                viewModel.setIdPhoto(idPhotoFromJson)
            } else if (idPhotoId > 0) {
                // Load existing photo preview with OSS signed URL
                if (!previewUrl.isNullOrEmpty() && previewBaseMode != PreviewBaseMode.MATTING_BASE) {
                    OssImageLoader.load(
                        context = this,
                        imageUrl = previewUrl,
                        imageView = ivPreview,
                        placeholder = R.drawable.bg_gray_rounded
                    )
                }
                // Set ID photo to ViewModel
                viewModel.setIdPhotoId(idPhotoId)
            } else if (!imagePath.isNullOrEmpty()) {
                // Load preview and create id photo if image path provided
                // Show local preview immediately
                Glide.with(this)
                    .load(File(imagePath))
                    .into(ivPreview)

                // Set spec info
                spec?.let { updateSpecInfo(it) }

                // Create id photo (upload and process)
                viewModel.createIdPhoto(imagePath, spec)
            }

            // 初始化本地美颜的原始Bitmap
            ensureLocalBeautySource(imagePath, previewUrl, idPhotoFromJson)
        }

        // Load data
        viewModel.loadSpecList()
        viewModel.loadClothesList(currentClothesCategory)

        // Select tab based on edit action or default to Size tab
        val initialTab = when (editAction) {
            "background" -> 1
            "beauty" -> 2
            else -> 0  // clothes TAB 已隐藏，不再跳转
        }
        selectTab(initialTab)

        // 初始化背景色选中状态（默认白色）
        updateBgColorCheckmarks()
    }

    private fun initViews() {
        toolContentContainer = findViewById(R.id.tool_content_container)
        guidelineBottomPanel = findViewById(R.id.guideline_bottom_panel)

        panelSize = findViewById(R.id.panel_size)
        panelBg = findViewById(R.id.panel_background)
        panelBeauty = findViewById(R.id.panel_beauty)
        panelClothes = findViewById(R.id.panel_clothes)

        tabSize = findViewById(R.id.tab_size)
        tabBg = findViewById(R.id.tab_bg)
        tabBeauty = findViewById(R.id.tab_beauty)
        tabClothes = findViewById(R.id.tab_clothes)

        tvTabSize = findViewById(R.id.tv_tab_size)
        tvTabBg = findViewById(R.id.tv_tab_bg)
        tvTabBeauty = findViewById(R.id.tv_tab_beauty)
        tvTabClothes = findViewById(R.id.tv_tab_clothes)

        indicatorSize = findViewById(R.id.indicator_size)
        indicatorBg = findViewById(R.id.indicator_bg)
        indicatorBeauty = findViewById(R.id.indicator_beauty)
        indicatorClothes = findViewById(R.id.indicator_clothes)

        tvTitle = findViewById(R.id.tv_title)
        tvSpecDesc = findViewById(R.id.tv_spec_desc)
        btnBack = findViewById(R.id.btn_back)
        btnExport = findViewById(R.id.btn_export)
        ivPreview = findViewById(R.id.iv_preview)
        cardPreview = findViewById(R.id.card_preview)
        previewContainer = findViewById(R.id.preview_container)

        // Loading overlay
        loadingOverlay = findViewById(R.id.loading_overlay)
        tvLoadingTitle = findViewById(R.id.tv_loading_title)
        tvLoadingMessage = findViewById(R.id.tv_loading_message)
        ivLoadingPreview = findViewById(R.id.iv_loading_preview)
        cardLoadingPreview = findViewById(R.id.card_loading_preview)
        progressLoading = findViewById(R.id.progress_loading)

        // Background panel views
        tabCommonColor = findViewById(R.id.tab_common_color)
        tabCustomColor = findViewById(R.id.tab_custom_color)
        indicatorCommonColor = findViewById(R.id.indicator_common_color)
        indicatorCustomColor = findViewById(R.id.indicator_custom_color)
        layoutCommonColors = findViewById(R.id.layout_common_colors)
        layoutCustomColor = findViewById(R.id.layout_custom_color)
        colorWhite = findViewById(R.id.color_white)
        colorBlue = findViewById(R.id.color_blue)
        colorRed = findViewById(R.id.color_red)
        colorGray = findViewById(R.id.color_gray)
        colorCyan = findViewById(R.id.color_cyan)
        ivCheckWhite = findViewById(R.id.iv_check_white)
        ivCheckRed = findViewById(R.id.iv_check_red)
        ivCheckBlue = findViewById(R.id.iv_check_blue)
        ivCheckGray = findViewById(R.id.iv_check_gray)
        ivCheckCyan = findViewById(R.id.iv_check_cyan)
        hueSeekBar = findViewById(R.id.hue_seekbar)

        // Size panel views
        rvSpecs = findViewById(R.id.rv_specs)
        tabSpecCommon = findViewById(R.id.tab_spec_common)
        tabSpecExam = findViewById(R.id.tab_spec_exam)
        tabSpecVisa = findViewById(R.id.tab_spec_visa)
        tabSpecStudent = findViewById(R.id.tab_spec_student)
        tabSpecProfessional = findViewById(R.id.tab_spec_professional)
        tabSpecCustom = findViewById(R.id.tab_spec_custom)
        tvTabSpecCustom = findViewById(R.id.tv_tab_spec_custom)
        indicatorSpecCommon = findViewById(R.id.indicator_spec_common)
        indicatorSpecExam = findViewById(R.id.indicator_spec_exam)
        indicatorSpecVisa = findViewById(R.id.indicator_spec_visa)
        indicatorSpecStudent = findViewById(R.id.indicator_spec_student)
        indicatorSpecProfessional = findViewById(R.id.indicator_spec_professional)

        // Beauty panel views - 顶部分类TAB
        tabBeautyPreset = findViewById(R.id.tab_beauty_preset)
        tabSmoothing = findViewById(R.id.tab_smoothing)
        tabWhitening = findViewById(R.id.tab_whitening)
        tabMakeup = findViewById(R.id.tab_makeup)
        indicatorBeautyPreset = findViewById(R.id.indicator_beauty_preset)
        indicatorSmoothing = findViewById(R.id.indicator_smoothing)
        indicatorWhitening = findViewById(R.id.indicator_whitening)
        indicatorMakeup = findViewById(R.id.indicator_makeup)
        flipperBeautyContent = findViewById(R.id.flipper_beauty_content)
        // 一键美化预设卡片
        cardPresetOriginal = findViewById(R.id.card_preset_original)
        cardPresetNatural = findViewById(R.id.card_preset_natural)
        cardPresetExquisite = findViewById(R.id.card_preset_exquisite)
        cardPresetVitality = findViewById(R.id.card_preset_vitality)
        cardPresetChildlike = findViewById(R.id.card_preset_childlike)
        // 磨皮面板
        seekbarSmoothing = findViewById(R.id.seekbar_smoothing)
        tvSmoothingValue = findViewById(R.id.tv_smoothing_value)
        // 美白面板
        seekbarWhitening = findViewById(R.id.seekbar_whitening)
        tvWhiteningValue = findViewById(R.id.tv_whitening_value)
        // 淡妆面板
        tabLipstick = findViewById(R.id.tab_lipstick)
        tabBlush = findViewById(R.id.tab_blush)
        tabEyeshadow = findViewById(R.id.tab_eyeshadow)
        tabEyebrow = findViewById(R.id.tab_eyebrow)
        tabContour = findViewById(R.id.tab_contour)
        indicatorLipstick = findViewById(R.id.indicator_lipstick)
        indicatorBlush = findViewById(R.id.indicator_blush)
        indicatorEyeshadow = findViewById(R.id.indicator_eyeshadow)
        indicatorEyebrow = findViewById(R.id.indicator_eyebrow)
        indicatorContour = findViewById(R.id.indicator_contour)
        rvMakeupColors = findViewById(R.id.rv_makeup_colors)
        seekbarMakeup = findViewById(R.id.seekbar_makeup)
        tvMakeupSliderLabel = findViewById(R.id.tv_makeup_slider_label)
        tvMakeupSliderValue = findViewById(R.id.tv_makeup_slider_value)

        // Clothes panel views
        rvClothes = findViewById(R.id.rv_clothes)
        tabMale = findViewById(R.id.tab_male)
        tabFemale = findViewById(R.id.tab_female)
        tabStudent = findViewById(R.id.tab_student)
        tabChild = findViewById(R.id.tab_child)

        // 设置默认选中的预设卡片（原图）
        cardPresetOriginal.foreground = resources.getDrawable(R.drawable.bg_card_selected_border, null)
    }

    private fun setupAdapters() {
        // Setup spec adapter
        specAdapter = IdPhotoSpecSimpleAdapter { spec ->
            // 规格切换先仅更新本地预览比例，避免频繁请求导致累计裁切
            viewModel.setCurrentSpec(spec)
            specAdapter.setSelectedId(spec.id)
        }
        rvSpecs.apply {
            layoutManager = LinearLayoutManager(this@IdPhotoEditActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = specAdapter
        }

        // Setup clothes adapter
        clothesAdapter = IdPhotoClothesAdapter { clothes ->
            viewModel.changeClothes(clothes.id)
            clothesAdapter.setSelectedId(clothes.id)
        }
        rvClothes.apply {
            layoutManager = LinearLayoutManager(this@IdPhotoEditActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = clothesAdapter
        }

        // Setup makeup color adapter
        makeupColorAdapter = MakeupColorAdapter { colorItem ->
            onMakeupColorSelected(colorItem)
        }
        rvMakeupColors.apply {
            layoutManager = LinearLayoutManager(this@IdPhotoEditActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = makeupColorAdapter
        }
        // 初始加载口红颜色
        loadLipstickColors()
    }

    private fun loadLipstickColors() {
        val imageResMap = mapOf(
            LipstickParams.COLOR_SOFT_PINK to R.drawable.lipstick_soft_pink,
            LipstickParams.COLOR_CORAL to R.drawable.lipstick_coral,
            LipstickParams.COLOR_MILK_TEA to R.drawable.lipstick_milk_tea,
            LipstickParams.COLOR_BEAN_PASTE to R.drawable.lipstick_bean_paste,
            LipstickParams.COLOR_VITALITY_ORANGE to R.drawable.lipstick_vitality_orange,
            LipstickParams.COLOR_WATERMELON to R.drawable.lipstick_watermelon_red
        )
        val colors = LipstickParams.PRESET_COLORS.map {
            MakeupColorAdapter.ColorItem(it.name, it.color, imageResMap[it.color] ?: 0)
        }
        makeupColorAdapter.submitList(colors)
    }

    private fun loadBlushColors() {
        val imageResMap = mapOf(
            BlushParams.COLOR_DAILY to R.drawable.blush_daily,
            BlushParams.COLOR_FIRST_LOVE to R.drawable.blush_first_love,
            BlushParams.COLOR_PEACH to R.drawable.blush_peach,
            BlushParams.COLOR_BARBIE to R.drawable.blush_barbie
        )
        val colors = BlushParams.PRESET_COLORS.map {
            MakeupColorAdapter.ColorItem(it.name, it.color, imageResMap[it.color] ?: 0)
        }
        makeupColorAdapter.submitList(colors)
    }

    private fun loadEyeshadowStyles() {
        val imageResMap = mapOf(
            EyeshadowStyle.ELEGANT_PINK to R.drawable.eyeshadow_elegant_pink,
            EyeshadowStyle.MILK_TEA to R.drawable.eyeshadow_milk_tea,
            EyeshadowStyle.PLUM_RED to R.drawable.eyeshadow_plum_red,
            EyeshadowStyle.VITALITY_ORANGE to R.drawable.eyeshadow_vitality_orange
        )
        val styles = EyeshadowStyle.values().map {
            MakeupColorAdapter.ColorItem(it.displayName, it.primaryColor, imageResMap[it] ?: 0)
        }
        makeupColorAdapter.submitList(styles)
    }

    private fun loadEyebrowColors() {
        val imageResMap = mapOf(
            EyebrowParams.COLOR_WILD to R.drawable.eyebrow_wild,
            EyebrowParams.COLOR_BROWN to R.drawable.eyebrow_brown,
            EyebrowParams.COLOR_BLACK to R.drawable.eyebrow_black,
            EyebrowParams.COLOR_STRAIGHT to R.drawable.eyebrow_straight,
            EyebrowParams.COLOR_MALE to R.drawable.eyebrow_male
        )
        val colors = EyebrowParams.PRESET_COLORS.map {
            MakeupColorAdapter.ColorItem(it.name, it.color, imageResMap[it.color] ?: 0)
        }
        makeupColorAdapter.submitList(colors)
    }

    private fun loadContourStyles() {
        val imageResMap = mapOf(
            ContourStyle.NATURAL to R.drawable.contour_natural,
            ContourStyle.DEEP to R.drawable.contour_deep,
            ContourStyle.SMALL_FACE to R.drawable.contour_small_face,
            ContourStyle.EXQUISITE to R.drawable.contour_exquisite
        )
        val styles = ContourStyle.values().map {
            MakeupColorAdapter.ColorItem(it.displayName, it.primaryColor, imageResMap[it] ?: 0)
        }
        makeupColorAdapter.submitList(styles)
    }

    private fun onMakeupColorSelected(colorItem: MakeupColorAdapter.ColorItem) {
        makeupColorAdapter.setSelectedColor(colorItem.color)
        when (currentMakeupSubType) {
            MakeupSubType.LIPSTICK -> {
                viewModel.updateLipstick(colorItem.color, seekbarMakeup.progress)
            }
            MakeupSubType.BLUSH -> {
                viewModel.updateBlush(colorItem.color, seekbarMakeup.progress)
            }
            MakeupSubType.EYESHADOW -> {
                val style = EyeshadowStyle.values().find { it.primaryColor == colorItem.color }
                style?.let { viewModel.updateEyeshadow(it, seekbarMakeup.progress) }
            }
            MakeupSubType.EYEBROW -> {
                val currentShape = viewModel.selectedEyebrowShape.value ?: EyebrowShape.NATURAL
                viewModel.updateEyebrow(currentShape, colorItem.color, seekbarMakeup.progress)
            }
            MakeupSubType.CONTOUR -> {
                val style = ContourStyle.values().find { it.primaryColor == colorItem.color }
                style?.let { viewModel.updateContour(it, seekbarMakeup.progress) }
            }
        }
    }

    private fun setupListeners() {
        btnBack.setOnClickListener {
            if (interceptIfCreatingIdPhoto()) return@setOnClickListener
            finish()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (interceptIfCreatingIdPhoto()) return
                finish()
            }
        })
        btnExport.setOnClickListener {
            if (interceptIfCreatingIdPhoto()) return@setOnClickListener
            prepareExportAfterSave()
        }

        // Tab listeners
        tabSize.setOnClickListener { selectTab(0) }
        tabBg.setOnClickListener { selectTab(1) }
        tabBeauty.setOnClickListener { selectTab(2) }
        tabClothes.setOnClickListener { selectTab(3) }

        // Spec category tab listeners
        tabSpecCommon.setOnClickListener { selectSpecCategory("common") }
        tabSpecExam.setOnClickListener { selectSpecCategory("exam") }
        tabSpecVisa.setOnClickListener { selectSpecCategory("visa") }
        tabSpecStudent.setOnClickListener { selectSpecCategory("student") }
        tabSpecProfessional.setOnClickListener { selectSpecCategory("professional") }
        tabSpecCustom.setOnClickListener {
            // 自定义规格跳转到自定义页面
            Toast.makeText(this, "自定义规格功能开发中", Toast.LENGTH_SHORT).show()
        }

        // Background panel tab listeners
        tabCommonColor.setOnClickListener { selectBgColorTab(true) }
        tabCustomColor.setOnClickListener { selectBgColorTab(false) }

        // Background color listeners
        colorWhite.setOnClickListener { selectBgColor("white") }
        colorBlue.setOnClickListener { selectBgColor("blue") }
        colorRed.setOnClickListener { selectBgColor("red") }
        colorGray.setOnClickListener { selectBgColor("gray") }
        colorCyan.setOnClickListener { selectBgColor("cyan") }

        // Hue seekbar listener
        hueSeekBar.onColorChanged = { color ->
            val hexColor = String.format("#%06X", 0xFFFFFF and color)
            applyPreviewBackground(hexColor)
            viewModel.changeBackground(hexColor)
        }

        // Beauty category tab listeners - 一键美化 | 磨皮 | 美白 | 淡妆
        tabBeautyPreset.setOnClickListener { selectBeautyCategoryTab(0) }
        tabSmoothing.setOnClickListener { selectBeautyCategoryTab(1) }
        tabWhitening.setOnClickListener { selectBeautyCategoryTab(2) }
        tabMakeup.setOnClickListener { selectBeautyCategoryTab(3) }

        // 一键美化预设卡片点击监听
        cardPresetOriginal.setOnClickListener { selectBeautyPreset("original") }
        cardPresetNatural.setOnClickListener { selectBeautyPreset("natural") }
        cardPresetExquisite.setOnClickListener { selectBeautyPreset("exquisite") }
        cardPresetVitality.setOnClickListener { selectBeautyPreset("vitality") }
        cardPresetChildlike.setOnClickListener { selectBeautyPreset("childlike") }

        // 磨皮滑块
        seekbarSmoothing.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    tvSmoothingValue.text = progress.toString()
                    viewModel.updateSmoothing(progress)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 美白滑块
        seekbarWhitening.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    tvWhiteningValue.text = progress.toString()
                    viewModel.updateWhitening(progress)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 淡妆子TAB监听
        tabLipstick.setOnClickListener { selectMakeupSubType(MakeupSubType.LIPSTICK) }
        tabBlush.setOnClickListener { selectMakeupSubType(MakeupSubType.BLUSH) }
        tabEyeshadow.setOnClickListener { selectMakeupSubType(MakeupSubType.EYESHADOW) }
        tabEyebrow.setOnClickListener { selectMakeupSubType(MakeupSubType.EYEBROW) }
        tabContour.setOnClickListener { selectMakeupSubType(MakeupSubType.CONTOUR) }

        // 淡妆强度滑块
        seekbarMakeup.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    tvMakeupSliderValue.text = progress.toString()
                    applyMakeupIntensity(progress)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Clothes category tabs
        tabMale.setOnClickListener { selectClothesCategory("male") }
        tabFemale.setOnClickListener { selectClothesCategory("female") }
        tabStudent.setOnClickListener { selectClothesCategory("student") }
        tabChild.setOnClickListener { selectClothesCategory("child") }
    }

    private fun setupObservers() {
        // Observe UI state
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    when (state) {
                        is IdPhotoEditViewModel.UiState.Idle -> hideLoading()
                        is IdPhotoEditViewModel.UiState.Loading -> showLoading(state)
                        is IdPhotoEditViewModel.UiState.Success -> {
                            initBackgroundFlowStateIfNeeded(state.idPhoto)
                            invalidateForegroundStateIfNeeded(state.idPhoto)

                            val needsInitialProcessing =
                                shouldAutoGenerateOnEntry &&
                                state.idPhoto.processedUrl.isNullOrBlank() &&
                                state.idPhoto.mattingUrl.isNullOrBlank()
                            if (!autoEffectsStarted && needsInitialProcessing) {
                                keepLoadingUntilAiResult = true
                                autoEffectsStarted = true
                                startAutoEffectsChain()
                            }

                            val hasAiPreview = !state.idPhoto.clothesUrl.isNullOrBlank() || !state.idPhoto.processedUrl.isNullOrBlank()
                            if (keepLoadingUntilAiResult && !hasAiPreview) {
                                showLoading(
                                    IdPhotoEditViewModel.UiState.Loading(
                                        message = "AI正在生成证件照...",
                                        title = "AI处理中"
                                    )
                                )
                                return@collect
                            }

                            if (!ensureMattingReadyBeforeRender(state.idPhoto)) {
                                return@collect
                            }

                            keepLoadingUntilAiResult = false
                            lastMattingFailureReason = null
                            renderPreviewForCurrentState(state.idPhoto)
                            retryMattingInBackgroundIfNeeded(state.idPhoto)
                            hideLoading()
                        }
                        is IdPhotoEditViewModel.UiState.Error -> {
                            keepLoadingUntilAiResult = false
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
                        is IdPhotoEditViewModel.UiEvent.NavigateToLogin -> {
                            startActivity(Intent(this@IdPhotoEditActivity, PhoneLoginActivity::class.java))
                        }
                        is IdPhotoEditViewModel.UiEvent.NavigateToExport -> {
                            navigateToExport()
                        }
                        is IdPhotoEditViewModel.UiEvent.ExitEditor -> {
                            finish()
                        }
                        is IdPhotoEditViewModel.UiEvent.ShowVipDialog -> {
                            VipUpgradeDialog.newInstance()
                                .show(supportFragmentManager, VipUpgradeDialog.TAG)
                        }
                        is IdPhotoEditViewModel.UiEvent.ConfirmExitAfterSaveFailure -> {
                            showSaveFailureDialog(event.message)
                        }
                        is IdPhotoEditViewModel.UiEvent.ShowToast -> {
                            Toast.makeText(this@IdPhotoEditActivity, event.message, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }

        // Observe current spec
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.currentSpec.collect { spec ->
                    spec?.let {
                        updateSpecInfo(it)
                        specAdapter.setSelectedId(it.id)
                    }
                }
            }
        }

        // Observe spec list
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.specList.collect { specs ->
                    allSpecs = specs
                    filterSpecsByCategory(currentSpecCategory)
                    if (viewModel.currentSpec.value == null) {
                        val specId = viewModel.currentIdPhoto.value?.specId
                        val matchedSpec = specId?.let { id -> specs.firstOrNull { it.id == id } }
                        matchedSpec?.let { viewModel.setCurrentSpec(it) }
                    }
                    // Set initial selection if current spec is set
                    viewModel.currentSpec.value?.let { currentSpec ->
                        specAdapter.setSelectedId(currentSpec.id)
                        // 规格列表到齐后，重新计算预览尺寸，避免初次进入时比例过大
                        updatePreviewSize(currentSpec)
                    }
                }
            }
        }

        // Observe clothes list
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.clothesList.collect { clothes ->
                    clothesAdapter.submitList(clothes)
                    // Set initial selection
                    viewModel.selectedClothesId.value?.let { selectedId ->
                        clothesAdapter.setSelectedId(selectedId)
                    }
                }
            }
        }

        // Observe beauty params (for server-side beauty, kept for compatibility)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.beautyParams.collect { params ->
                    currentBeautyParams = params
                }
            }
        }

        // Observe local beauty preview bitmap
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.beautyPreviewBitmap.collect { bitmap ->
                    if (!shouldUseLocalBeautyPreview()) {
                        return@collect
                    }
                    bitmap?.let {
                        ivPreview.setImageBitmap(it)
                    }
                }
            }
        }

        // Observe local beauty params to update UI
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.localBeautyParams.collect { params ->
                    // Update seekbars without triggering callbacks
                    seekbarSmoothing.progress = params.smoothing
                    tvSmoothingValue.text = params.smoothing.toString()
                    seekbarWhitening.progress = params.whitening
                    tvWhiteningValue.text = params.whitening.toString()

                    // Update preset selection indicators
                    updatePresetIndicators(params.preset)

                    if (shouldUseLocalBeautyPreview()) {
                        viewModel.getBeautyBitmap()?.let { ivPreview.setImageBitmap(it) }
                    } else {
                        viewModel.currentIdPhoto.value?.let { renderPreviewForCurrentState(it) }
                    }
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.isCreatingIdPhoto.collect { creating ->
                    isCreatingIdPhoto = creating
                    updateTopActionEnabledState(!creating)
                }
            }
        }

        // Observe selected clothes id
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.selectedClothesId.collect { selectedId ->
                    clothesAdapter.setSelectedId(selectedId)
                }
            }
        }
    }

    private fun showLoading(state: IdPhotoEditViewModel.UiState.Loading) {
        tvLoadingTitle.text = state.title
        tvLoadingMessage.text = state.message

        // 设置进度条
        if (state.progress >= 0) {
            progressLoading.isIndeterminate = false
            progressLoading.progress = state.progress
        } else {
            progressLoading.isIndeterminate = true
        }

        // 设置预览图
        val imagePath = intent.getStringExtra("IMAGE_PATH")
        val previewUrl = intent.getStringExtra("PREVIEW_URL")
        val idPhoto = viewModel.currentIdPhoto.value

        when {
            !imagePath.isNullOrEmpty() -> {
                Glide.with(this)
                    .load(File(imagePath))
                    .into(ivLoadingPreview)
            }
            idPhoto != null -> {
                val candidates = buildPreviewCandidates(idPhoto)
                loadPreviewWithCandidates(
                    imageView = ivLoadingPreview,
                    candidates = candidates,
                    cacheKeyPrefix = "loading_preview|${idPhoto.id}|${idPhoto.updatedAt ?: ""}"
                )
            }
            !previewUrl.isNullOrEmpty() -> {
                OssImageLoader.load(
                    context = this,
                    imageUrl = previewUrl,
                    imageView = ivLoadingPreview,
                    placeholder = R.drawable.bg_gray_rounded
                )
            }
        }

        // 设置预览卡片背景色
        val bgColor = viewModel.currentBackgroundColor.value
        runCatching {
            cardLoadingPreview.setCardBackgroundColor(Color.parseColor(bgColor))
        }

        window.statusBarColor = Color.parseColor(LOADING_OVERLAY_STATUS_BAR_COLOR)
        loadingOverlay.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        window.statusBarColor = defaultStatusBarColor
        loadingOverlay.visibility = View.GONE
    }

    private fun showError(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        viewModel.clearError()
    }

    private fun showSaveFailureDialog(message: String = "当前修改未保存，不保存并退出即可") {
        ConfirmDialogs.showExitWithoutSaving(this, message) {
            finish()
        }
    }

    private fun requestExitAfterSave() {
        lifecycleScope.launch {
            val saveResult = saveAllChangesOnExit()
            if (saveResult.isFailure) {
                handleSaveFailure(saveResult.exceptionOrNull(), allowRetryDialog = true)
                return@launch
            }
            viewModel.requestExitWithSave()
        }
    }

    private fun prepareExportAfterSave() {
        lifecycleScope.launch {
            val saveResult = saveAllChangesOnExit()
            if (saveResult.isFailure) {
                when (saveResult.exceptionOrNull()) {
                    is IdPhotoException.QuotaExceeded,
                    is IdPhotoException.VipRequired -> {
                        Log.w(TAG, "prepareExportAfterSave: 保存同步命中会员/配额限制，继续进入导出页")
                    }
                    else -> {
                        handleSaveFailure(saveResult.exceptionOrNull(), allowRetryDialog = false)
                        return@launch
                    }
                }
            }
            viewModel.prepareExport()
        }
    }

    private fun interceptIfCreatingIdPhoto(): Boolean {
        if (!isCreatingIdPhoto) return false
        Toast.makeText(this, "证件照生成中，请稍候", Toast.LENGTH_SHORT).show()
        return true
    }

    private fun updateTopActionEnabledState(enabled: Boolean) {
        val alpha = if (enabled) 1f else 0.45f
        btnBack.isEnabled = enabled
        btnBack.alpha = alpha
        btnExport.isEnabled = enabled
        btnExport.alpha = alpha
    }

    /**
     * 统一保存所有编辑变更（背景色 + 美颜）
     * 1. 立即更新本地状态（导出页通过 Intent 获取本地数据）
     * 2. 同步等待上传 processedUrl 到服务端（确保返回键退出前完成）
     * 3. 上传失败时返回具体错误，便于区分网络失败和 VIP/配额限制
     */
    private fun handleSaveFailure(error: Throwable?, allowRetryDialog: Boolean) {
        when (error) {
            is IdPhotoException.QuotaExceeded,
            is IdPhotoException.VipRequired -> {
                if (supportFragmentManager.findFragmentByTag(VipUpgradeDialog.TAG) == null) {
                    VipUpgradeDialog.newInstance()
                        .show(supportFragmentManager, VipUpgradeDialog.TAG)
                }
            }
            else -> {
                if (allowRetryDialog) {
                    showSaveFailureDialog()
                } else {
                    Toast.makeText(this, "网络异常，请检查网络后重试", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private suspend fun saveAllChangesOnExit(): Result<Unit> {
        val idPhoto = viewModel.currentIdPhoto.value ?: return Result.success(Unit)
        if (idPhoto.id <= 0) return Result.failure(
            IdPhotoException.ProcessingError("证件照数据异常，无法保存")
        )

        val hasBeautyEffect = hasActiveLocalBeautyEffect(viewModel.localBeautyParams.value)
        val hasBackgroundChange = backgroundEditState.hasUnsavedBackgroundChange

        // 无任何编辑，直接返回
        if (!hasBeautyEffect && !hasBackgroundChange) return Result.success(Unit)

        val targetColor = backgroundEditState.selectedBackgroundColor

        // 立即更新本地状态，确保导出页拿到最新数据
        if (hasBackgroundChange) {
            val updated = idPhoto.copy(backgroundColor = targetColor)
            repository.updateCachedBackgroundColor(idPhoto.id, targetColor)
            viewModel.setIdPhoto(updated)
            backgroundEditState = backgroundEditState.copy(hasUnsavedBackgroundChange = false)
        }

        // 获取最终合成图 Bitmap
        val finalBitmap: Bitmap? = if (hasBeautyEffect) {
            // 美颜预览已包含背景合成，直接使用
            viewModel.getBeautyBitmap()
        } else {
            // 仅背景变更：本地合成前景 + 背景色
            val readyState = localMattingState as? LocalMattingState.Ready
            if (readyState != null && readyState.photoId == idPhoto.id) {
                foregroundComposer.compose(readyState.foregroundData, targetColor)
            } else {
                null
            }
        }

        if (finalBitmap == null) {
            Log.w("IdPhotoEditActivity", "No bitmap available for save, skip upload")
            return Result.success(Unit)
        }

        // 同步等待上传到服务端，失败时阻塞
        val outputDir = File(cacheDir, "id_photo_save")
        if (!outputDir.exists()) outputDir.mkdirs()
        val outputFile = File(outputDir, "final_${idPhoto.id}_${System.currentTimeMillis()}.jpg")
        return try {
            withContext(Dispatchers.IO) {
                FileOutputStream(outputFile).use { stream ->
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
                    stream.flush()
                }
            }
            val result = repository.uploadAndUpdateProcessedUrl(
                idPhotoId = idPhoto.id,
                backgroundColor = targetColor,
                processedLocalPath = outputFile.absolutePath
            )
            outputFile.delete()
            if (result.isFailure) {
                Log.w("IdPhotoEditActivity", "processedUrl sync failed", result.exceptionOrNull())
                Result.failure(result.exceptionOrNull() ?: IdPhotoException.ProcessingError("保存失败"))
            } else {
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Log.e("IdPhotoEditActivity", "processedUrl sync exception", e)
            outputFile.delete()
            Result.failure(e)
        }
    }

    private fun initBackgroundFlowStateIfNeeded(idPhoto: IdPhoto) {
        if (backgroundStatePhotoId != idPhoto.id) {
            bindPreviewModeToPhotoIfNeeded(idPhoto)
            val persistedColor = idPhoto.backgroundColor ?: "#FFFFFF"
            val initialColor = pendingBgColor ?: persistedColor
            backgroundEditState = BackgroundEditState(
                selectedBackgroundColor = initialColor,
                hasUnsavedBackgroundChange = !initialColor.equals(persistedColor, ignoreCase = true)
            )
            backgroundStatePhotoId = idPhoto.id
            backgroundFlowInitDone = true
            localMattingState = LocalMattingState.NotReady
            mattingRetryNextAtMsByPhotoId.clear()
            foregroundSourceSignature = buildForegroundSourceSignature(idPhoto)
            pendingBgColor = null
            viewModel.changeBackground(initialColor)
            setPreviewBackgroundColor(initialColor)
            currentBgColorKey = resolveBgColorKey(initialColor)
            updateBgColorCheckmarks()
            return
        }

        if (!backgroundFlowInitDone) {
            backgroundFlowInitDone = true
        }
        if (!backgroundEditState.hasUnsavedBackgroundChange) {
            val persistedColor = idPhoto.backgroundColor ?: "#FFFFFF"
            val shouldSyncServerColor =
                previewBaseMode != PreviewBaseMode.MATTING_BASE || isBackgroundSaving
            if (
                shouldSyncServerColor &&
                !persistedColor.equals(backgroundEditState.selectedBackgroundColor, ignoreCase = true)
            ) {
                backgroundEditState = backgroundEditState.copy(selectedBackgroundColor = persistedColor)
                viewModel.changeBackground(persistedColor)
            }
        }
    }

    private fun renderPreviewForCurrentState(idPhoto: IdPhoto) {
        val effectivePhoto = resolveLatestPhotoForMattingIfNeeded(idPhoto)
        ensureLocalBeautySource(null, null, effectivePhoto)
        if (shouldUseLocalBeautyPreview()) {
            viewModel.getBeautyBitmap()?.let { ivPreview.setImageBitmap(it) }
            return
        }
        updatePreview(effectivePhoto)
    }

    private fun resolveLatestPhotoForMattingIfNeeded(idPhoto: IdPhoto): IdPhoto {
        if (previewBaseMode != PreviewBaseMode.MATTING_BASE) return idPhoto
        if (idPhoto.id <= 0 || !idPhoto.mattingUrl.isNullOrBlank()) return idPhoto
        val cached = repository.getCurrentIdPhoto()
            ?.takeIf { it.id == idPhoto.id && !it.mattingUrl.isNullOrBlank() }
            ?: return idPhoto
        return idPhoto.copy(mattingUrl = cached.mattingUrl)
    }

    private fun tryRenderLocalBackgroundPreview(idPhoto: IdPhoto): Boolean {
        val readyState = localMattingState as? LocalMattingState.Ready ?: return false
        if (readyState.photoId != idPhoto.id) return false

        return try {
            val composed = foregroundComposer.compose(
                foregroundData = readyState.foregroundData,
                backgroundColor = backgroundEditState.selectedBackgroundColor
            )
            ivPreview.setImageBitmap(composed)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isBackgroundDirty(targetColor: String): Boolean {
        val persisted = viewModel.currentIdPhoto.value?.backgroundColor ?: "#FFFFFF"
        return !persisted.equals(targetColor, ignoreCase = true)
    }

    private fun bindPreviewModeToPhotoIfNeeded(idPhoto: IdPhoto) {
        if (previewModePhotoId == idPhoto.id) return
        primePreviewModeByPhotoId(idPhoto.id)
    }

    private fun primePreviewModeByPhotoId(idPhotoId: Int) {
        previewModePhotoId = idPhotoId
        previewBaseMode = if (
            idPhotoId > 0 &&
            repository.getEditPreviewMode(idPhotoId) == IdPhotoRepository.EditPreviewMode.MATTING
        ) {
            PreviewBaseMode.MATTING_BASE
        } else {
            PreviewBaseMode.AI_BASE
        }
    }

    private fun enterMattingModeIfNeeded(idPhoto: IdPhoto) {
        bindPreviewModeToPhotoIfNeeded(idPhoto)
        if (previewBaseMode == PreviewBaseMode.MATTING_BASE) return
        previewBaseMode = PreviewBaseMode.MATTING_BASE
        localBeautySourceKey = null
        if (idPhoto.id > 0) {
            repository.markEditPreviewModeMatting(idPhoto.id)
            mattingRetryNextAtMsByPhotoId.remove(idPhoto.id)
        }
    }

    private fun canRetryMattingNow(photoId: Int): Boolean {
        if (photoId <= 0) return true
        val nextAt = mattingRetryNextAtMsByPhotoId[photoId] ?: 0L
        return System.currentTimeMillis() >= nextAt
    }

    private fun markMattingRetryBackoff(photoId: Int) {
        if (photoId <= 0) return
        mattingRetryNextAtMsByPhotoId[photoId] = System.currentTimeMillis() + mattingRetryThrottleMs
    }

    private fun clearMattingRetryBackoff(photoId: Int) {
        if (photoId <= 0) return
        mattingRetryNextAtMsByPhotoId.remove(photoId)
    }

    private fun retryMattingInBackgroundIfNeeded(idPhoto: IdPhoto) {
        if (previewBaseMode != PreviewBaseMode.MATTING_BASE) return
        when (val state = localMattingState) {
            is LocalMattingState.Ready -> if (state.photoId == idPhoto.id) return
            is LocalMattingState.Preparing -> if (state.photoId == idPhoto.id) return
            else -> Unit
        }
        if (mattingRetryJob?.isActive == true && mattingRetryPhotoId == idPhoto.id) return
        mattingRetryJob?.cancel()
        mattingRetryPhotoId = idPhoto.id
        mattingRetryJob = lifecycleScope.launch {
            while (previewBaseMode == PreviewBaseMode.MATTING_BASE) {
                val latestPhoto = viewModel.currentIdPhoto.value?.takeIf { it.id == idPhoto.id } ?: break
                val waitMs = if (!canRetryMattingNow(latestPhoto.id) && localMattingState !is LocalMattingState.Ready) {
                    (mattingRetryNextAtMsByPhotoId[latestPhoto.id] ?: 0L) - System.currentTimeMillis()
                } else {
                    0L
                }
                if (waitMs > 0L) {
                    delay(waitMs)
                }
                val ready = ensureForegroundForPhoto(latestPhoto)
                if (ready != null) {
                    renderPreviewForCurrentState(latestPhoto)
                    hideLoading()
                    lastMattingFailureReason = null
                    break
                }

                val failedReason = (localMattingState as? LocalMattingState.Failed)?.reason
                if (!failedReason.isNullOrBlank() && failedReason != lastMattingFailureReason) {
                    lastMattingFailureReason = failedReason
                    Toast.makeText(this@IdPhotoEditActivity, "抠图失败，正在重试", Toast.LENGTH_SHORT).show()
                }
                showLoading(
                    IdPhotoEditViewModel.UiState.Loading(
                        message = "正在抠图...",
                        title = "背景处理中"
                    )
                )
                delay(300L)
            }
            if (mattingRetryPhotoId == idPhoto.id) {
                mattingRetryPhotoId = null
            }
        }
    }

    private suspend fun ensureMattingReadyBeforeRender(idPhoto: IdPhoto): Boolean {
        val effectivePhoto = resolveLatestPhotoForMattingIfNeeded(idPhoto)
        bindPreviewModeToPhotoIfNeeded(effectivePhoto)
        if (previewBaseMode != PreviewBaseMode.MATTING_BASE) {
            return true
        }

        // 如果状态卡在 Preparing（例如上次协程被 repeatOnLifecycle 取消），
        // 重置为 NotReady，让 ensureForegroundForPhoto 重新处理。
        if (localMattingState is LocalMattingState.Preparing) {
            localMattingState = LocalMattingState.NotReady
        }

        val readyForeground = ensureForegroundForPhoto(effectivePhoto)
        if (readyForeground != null) {
            return true
        }

        val failedReason = (localMattingState as? LocalMattingState.Failed)?.reason
        if (!failedReason.isNullOrBlank() && failedReason != lastMattingFailureReason) {
            lastMattingFailureReason = failedReason
            Toast.makeText(this@IdPhotoEditActivity, "抠图失败，正在重试", Toast.LENGTH_SHORT).show()
        }
        showLoading(
            IdPhotoEditViewModel.UiState.Loading(
                message = "正在抠图...",
                title = "背景处理中"
            )
        )
        retryMattingInBackgroundIfNeeded(effectivePhoto)
        return false
    }

    private fun prepareForegroundForColorSwitch(idPhoto: IdPhoto) {
        lifecycleScope.launch {
            val showMattingLoading = shouldShowLoadingForMattingOnColorSwitch(idPhoto)
            if (showMattingLoading) {
                showLoading(
                    IdPhotoEditViewModel.UiState.Loading(
                        message = "正在抠图...",
                        title = "背景处理中"
                    )
                )
            }

            try {
                ensureForegroundForPhoto(idPhoto)
            } finally {
                if (showMattingLoading) {
                    hideLoading()
                }
                renderPreviewForCurrentState(idPhoto)
            }
        }
    }

    private fun shouldShowLoadingForMattingOnColorSwitch(idPhoto: IdPhoto): Boolean {
        if (previewBaseMode != PreviewBaseMode.MATTING_BASE) return false
        when (val state = localMattingState) {
            is LocalMattingState.Ready -> if (state.photoId == idPhoto.id) return false
            is LocalMattingState.Preparing -> if (state.photoId == idPhoto.id) return false
            else -> Unit
        }

        // 已有可用 mattingUrl 或本地缓存时，不会命中抠图接口。
        if (!idPhoto.mattingUrl.isNullOrBlank()) return false
        if (loadForegroundFromLocalCache(idPhoto.id) != null) return false

        if (!canRetryMattingNow(idPhoto.id)) return false

        val hasGeneralMattingSource = !idPhoto.clothesUrl.isNullOrBlank() ||
            !idPhoto.processedUrl.isNullOrBlank() ||
            (!strictAiThenMattingFlow && !idPhoto.originalUrl.isNullOrBlank())
        if (hasGeneralMattingSource) return true

        val canFallbackMatting = !strictAiThenMattingFlow &&
            idPhoto.id > 0
        return canFallbackMatting
    }

    private fun isAiResultReadyForMatting(idPhoto: IdPhoto): Boolean {
        return !idPhoto.clothesUrl.isNullOrBlank() || !idPhoto.processedUrl.isNullOrBlank()
    }

    private suspend fun ensureForegroundForPhoto(
        idPhoto: IdPhoto,
        force: Boolean = false
    ): LocalMattingState.Ready? = foregroundPrepareMutex.withLock {
        val currentState = localMattingState
        if (!force && currentState is LocalMattingState.Ready && currentState.photoId == idPhoto.id) {
            return@withLock currentState
        }
        if (!force && currentState is LocalMattingState.Preparing && currentState.photoId == idPhoto.id) {
            return@withLock null
        }

        // 严格链路：首次创建必须先拿到 AI/换装结果，再允许抠图。
        if (strictAiThenMattingFlow && !isAiResultReadyForMatting(idPhoto)) {
            localMattingState = LocalMattingState.Failed("AI结果尚未就绪")
            return@withLock null
        }

        localMattingState = LocalMattingState.Preparing(idPhoto.id)

        // 1) 优先使用服务端已产出的 matting 透明图
        buildForegroundFromMattingUrl(idPhoto.mattingUrl)?.let { foreground ->
            saveForegroundToLocalCache(idPhoto.id, foreground)
            val ready = LocalMattingState.Ready(
                photoId = idPhoto.id,
                foregroundData = foreground,
                qualityScore = 1f
            )
            localMattingState = ready
            clearMattingRetryBackoff(idPhoto.id)
            return@withLock ready
        }

        // 2) 读取本地缓存 foreground
        loadForegroundFromLocalCache(idPhoto.id)?.let { foreground ->
            val ready = LocalMattingState.Ready(
                photoId = idPhoto.id,
                foregroundData = foreground,
                qualityScore = 0.9f
            )
            localMattingState = ready
            clearMattingRetryBackoff(idPhoto.id)
            return@withLock ready
        }

        if (!force && !canRetryMattingNow(idPhoto.id)) {
            return@withLock null
        }

        // 2.5) 通用抠图接口
        requestImageMattingByUrl(idPhoto, strictAiThenMattingFlow)?.let { (foreground, mattingUrl) ->
            saveForegroundToLocalCache(idPhoto.id, foreground)
            // 将 mattingUrl 持久化到 idPhoto 缓存，下次进入可直接复用，避免重复调接口
            repository.updateCachedMattingUrl(idPhoto.id, mattingUrl)
            if (idPhoto.id > 0) {
                repository.syncMattingUrl(idPhoto.id, mattingUrl).onFailure { syncError ->
                    Log.w(TAG, "sync matting url failed: photoId=${idPhoto.id}", syncError)
                }
            }
            val ready = LocalMattingState.Ready(
                photoId = idPhoto.id,
                foregroundData = foreground,
                qualityScore = 1f
            )
            localMattingState = ready
            clearMattingRetryBackoff(idPhoto.id)
            return@withLock ready
        }

        // 3) 非严格链路才允许证件照绑定 matting 兜底
        if (!strictAiThenMattingFlow) {
            val fallbackPhoto = requestMattingFallbackIfNeeded(idPhoto)
            if (fallbackPhoto != null) {
                buildForegroundFromMattingUrl(fallbackPhoto.mattingUrl)?.let { foreground ->
                    saveForegroundToLocalCache(idPhoto.id, foreground)
                    val ready = LocalMattingState.Ready(
                        photoId = idPhoto.id,
                        foregroundData = foreground,
                        qualityScore = 1f
                    )
                    localMattingState = ready
                    return@withLock ready
                }
            }
        }

        markMattingRetryBackoff(idPhoto.id)
        localMattingState = LocalMattingState.Failed("前景资源准备失败")
        return@withLock null
    }

    private suspend fun requestMattingFallbackIfNeeded(idPhoto: IdPhoto): IdPhoto? {
        val photoId = idPhoto.id
        if (photoId <= 0 || !canRetryMattingNow(photoId)) {
            return null
        }
        val result = repository.matting(photoId)
        result.onSuccess {
            clearMattingRetryBackoff(photoId)
        }.onFailure {
            markMattingRetryBackoff(photoId)
        }
        return result.getOrNull()
    }

    private suspend fun buildForegroundFromMattingUrl(
        mattingUrl: String?
    ): ForegroundComposer.ForegroundData? {
        if (mattingUrl.isNullOrBlank()) return null
        val bitmap = loadBitmapWithAutoSignedUrl(mattingUrl) ?: return null
        return foregroundComposer.fromMattingBitmap(bitmap)
    }

    /**
     * 通用人像抠图：
     * 1. 优先 clothesUrl
     * 2. 其次 processedUrl
     * 3. 非严格链路才允许 originalUrl 兜底
     *
     * @return Pair(前景数据, mattingUrl) 或 null
     */
    private suspend fun requestImageMattingByUrl(
        idPhoto: IdPhoto,
        strictFlow: Boolean
    ): Pair<ForegroundComposer.ForegroundData, String>? {
        val sourceUrl = idPhoto.clothesUrl?.takeIf { it.isNotBlank() }
            ?: idPhoto.processedUrl?.takeIf { it.isNotBlank() }
            ?: if (!strictFlow) idPhoto.originalUrl?.takeIf { it.isNotBlank() } else null
        if (sourceUrl.isNullOrBlank()) return null
        val mattingUrl = repository.imageMattingByUrl(sourceUrl).getOrNull() ?: return null
        val foreground = buildForegroundFromMattingUrl(mattingUrl) ?: return null
        return Pair(foreground, mattingUrl)
    }

    private fun saveForegroundToLocalCache(
        photoId: Int,
        foregroundData: ForegroundComposer.ForegroundData
    ) {
        if (photoId <= 0) return
        val cacheFile = getForegroundCacheFile(photoId)
        runCatching {
            cacheFile.parentFile?.mkdirs()
            java.io.FileOutputStream(cacheFile).use { output ->
                foregroundData.foregroundBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                output.flush()
            }
        }
    }

    private fun loadForegroundFromLocalCache(photoId: Int): ForegroundComposer.ForegroundData? {
        if (photoId <= 0) return null
        val cacheFile = getForegroundCacheFile(photoId)
        if (!cacheFile.exists() || !cacheFile.isFile) return null
        val bitmap = runCatching {
            BitmapFactory.decodeFile(cacheFile.absolutePath)
        }.getOrNull() ?: return null
        return foregroundComposer.fromMattingBitmap(bitmap)
    }

    private fun getForegroundCacheFile(photoId: Int): File {
        val rootDir = File(this.cacheDir, "id_photo_local_mask")
        return File(rootDir, "$photoId.png")
    }

    private fun clearForegroundLocalCache(photoId: Int) {
        if (photoId <= 0) return
        runCatching {
            val file = getForegroundCacheFile(photoId)
            if (file.exists()) {
                file.delete()
            }
        }
    }

    private suspend fun loadBitmapWithAutoSignedUrl(url: String): Bitmap? {
        val resolvedUrl = if (ossManager.isPrivateOssUrl(url)) {
            withContext(Dispatchers.IO) {
                ossManager.generateSignedUrlWithAutoRefresh(url)
            }
        } else {
            url
        }
        return loadBitmapFromUrl(resolvedUrl)
    }

    private suspend fun loadBitmapFromUrl(url: String): Bitmap? {
        if (url.isBlank()) return null
        return suspendCancellableCoroutine { continuation ->
            val target = object : CustomTarget<Bitmap>() {
                override fun onResourceReady(
                    resource: Bitmap,
                    transition: Transition<in Bitmap>?
                ) {
                    if (continuation.isActive) {
                        continuation.resume(resource)
                    }
                }

                override fun onLoadFailed(errorDrawable: android.graphics.drawable.Drawable?) {
                    if (continuation.isActive) {
                        continuation.resume(null)
                    }
                }

                override fun onLoadCleared(placeholder: android.graphics.drawable.Drawable?) {
                    // no-op
                }
            }

            Glide.with(this@IdPhotoEditActivity)
                .asBitmap()
                .load(url)
                .into(target)

            continuation.invokeOnCancellation {
                Glide.with(this@IdPhotoEditActivity).clear(target)
            }
        }
    }

    private fun buildPreviewCandidates(idPhoto: IdPhoto): List<String> {
        bindPreviewModeToPhotoIfNeeded(idPhoto)
        val candidates = mutableListOf<String>()
        fun append(url: String?) {
            val value = url?.trim()
            if (!value.isNullOrBlank() && !candidates.contains(value)) {
                candidates.add(value)
            }
        }
        if (previewBaseMode == PreviewBaseMode.MATTING_BASE) {
            append(idPhoto.mattingUrl)
        } else {
            append(idPhoto.clothesUrl)
            append(idPhoto.processedUrl)
            append(idPhoto.mattingUrl)
            append(idPhoto.originalUrl)
        }
        return candidates
    }

    private fun loadPreviewWithCandidates(
        imageView: ImageView,
        candidates: List<String>,
        cacheKeyPrefix: String
    ) {
        if (candidates.isEmpty()) {
            imageView.setImageResource(R.drawable.bg_gray_rounded)
            return
        }

        fun loadAt(index: Int) {
            if (index >= candidates.size) {
                imageView.setImageResource(R.drawable.bg_gray_rounded)
                return
            }
            val url = candidates[index]
            val cacheKey = "$cacheKeyPrefix|$index|${url.hashCode()}"
            OssImageLoader.loadWithResult(
                context = this,
                imageUrl = url,
                imageView = imageView,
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

    private fun updatePreview(idPhoto: IdPhoto) {
        bindPreviewModeToPhotoIfNeeded(idPhoto)
        val effectiveBgColor = backgroundEditState.selectedBackgroundColor.ifBlank {
            idPhoto.backgroundColor ?: "#FFFFFF"
        }
        setPreviewBackgroundColor(effectiveBgColor)
        val matchedKey = resolveBgColorKey(effectiveBgColor)
        if (currentBgColorKey != matchedKey) {
            currentBgColorKey = matchedKey
            updateBgColorCheckmarks()
        }

        if (shouldRenderLocalBackgroundComposite() && tryRenderLocalBackgroundPreview(idPhoto)) {
            return
        }

        if (
            previewBaseMode == PreviewBaseMode.MATTING_BASE &&
            idPhoto.mattingUrl.isNullOrBlank() &&
            localMattingState !is LocalMattingState.Ready &&
            localMattingState !is LocalMattingState.Preparing
        ) {
            retryMattingInBackgroundIfNeeded(idPhoto)
        }

        val candidates = buildPreviewCandidates(idPhoto)
        val cacheKey = buildString {
            append("edit_preview|")
            append(idPhoto.id)
            append("|")
            append(idPhoto.updatedAt ?: "")
            append("|")
            append(idPhoto.specId ?: "")
            append("|")
            append(idPhoto.clothesId ?: "")
            append("|")
            append(effectiveBgColor)
        }
        loadPreviewWithCandidates(ivPreview, candidates, cacheKey)
    }

    private fun shouldRenderLocalBackgroundComposite(): Boolean {
        val hasReadyForeground = localMattingState is LocalMattingState.Ready
        return isBackgroundTabActive ||
            backgroundEditState.hasUnsavedBackgroundChange ||
            isBackgroundSaving ||
            (previewBaseMode == PreviewBaseMode.MATTING_BASE && hasReadyForeground)
    }

    private fun applyPreviewBackground(color: String) {
        backgroundEditState = backgroundEditState.copy(
            selectedBackgroundColor = color,
            hasUnsavedBackgroundChange = isBackgroundDirty(color)
        )
        setPreviewBackgroundColor(color)
        val idPhoto = viewModel.currentIdPhoto.value ?: return
        enterMattingModeIfNeeded(idPhoto)
        prepareForegroundForColorSwitch(idPhoto)
        renderPreviewForCurrentState(idPhoto)
    }

    private fun setPreviewBackgroundColor(color: String?) {
        if (color.isNullOrBlank()) return
        runCatching {
            cardPreview.setCardBackgroundColor(Color.parseColor(color))
            ivPreview.setBackgroundColor(Color.TRANSPARENT)
        }
    }

    private fun updateSpecInfo(spec: IdPhotoSpec) {
        tvTitle.text = spec.name
        // 格式化尺寸描述，如 "25x35mm · 295x413px"
        val widthMm = spec.widthMm.toInt()
        val heightMm = spec.heightMm.toInt()
        tvSpecDesc.text = "${widthMm}x${heightMm}mm · ${spec.widthPx}x${spec.heightPx}px"
        updatePreviewSize(spec)
    }

    private fun updatePreviewSize(spec: IdPhotoSpec) {
        // 等待容器测量完成后再计算预览尺寸
        previewContainer.post {
            val containerWidth = previewContainer.width
            val containerHeight = previewContainer.height

            if (containerWidth <= 0 || containerHeight <= 0) return@post

            // 预留左右和上下边距，避免正方形等比例规格撑满容器
            val usableWidth = (containerWidth * 0.85f).toInt()
            val usableHeight = (containerHeight * 0.9f).toInt()

            // 计算证件照的宽高比
            val specRatio = spec.widthMm / spec.heightMm

            // 根据比例计算最大可用尺寸
            val maxWidth: Int
            val maxHeight: Int

            if (usableWidth / usableHeight.toFloat() > specRatio) {
                maxHeight = usableHeight
                maxWidth = (maxHeight * specRatio).toInt()
            } else {
                maxWidth = usableWidth
                maxHeight = (maxWidth / specRatio).toInt()
            }

            val maxArea = allSpecs
                .maxOfOrNull { it.widthMm * it.heightMm }
                ?: (spec.widthMm * spec.heightMm)
            val specArea = spec.widthMm * spec.heightMm
            val scale = sqrt((specArea / maxArea).toDouble()).toFloat().coerceIn(0.7f, 1f)

            // 放大约20%，超出容器时等比缩回
            val enlargeFactor = 1.0f
            val targetWidth = maxWidth * scale * enlargeFactor
            val targetHeight = maxHeight * scale * enlargeFactor
            val fitScale = minOf(
                usableWidth / targetWidth,
                usableHeight / targetHeight,
                1f
            )
            val previewWidth = (targetWidth * fitScale).toInt().coerceAtLeast(1)
            val previewHeight = (targetHeight * fitScale).toInt().coerceAtLeast(1)

            // 更新ImageView尺寸
            val layoutParams = ivPreview.layoutParams
            layoutParams.width = previewWidth
            layoutParams.height = previewHeight
            ivPreview.layoutParams = layoutParams
        }
    }

    private fun ensureLocalBeautySource(
        imagePath: String?,
        previewUrl: String?,
        idPhoto: IdPhoto?
    ) {
        val effectivePhoto = idPhoto?.let { resolveLatestPhotoForMattingIfNeeded(it) }

        if (previewBaseMode == PreviewBaseMode.MATTING_BASE && effectivePhoto != null) {
            buildComposedMattingBeautySource(effectivePhoto)?.let { source ->
                if (source.key == localBeautySourceKey) return
                localBeautySourceKey = source.key
                source.inMemoryBitmap?.let { bitmap ->
                    viewModel.setOriginalBitmap(bitmap)
                    return
                }
            }
        }

        val source = resolveLocalBeautySource(imagePath, previewUrl, effectivePhoto) ?: return
        if (source.key == localBeautySourceKey) return
        localBeautySourceKey = source.key

        source.inMemoryBitmap?.let { bitmap ->
            viewModel.setOriginalBitmap(bitmap)
            return
        }

        source.imagePath?.let { path ->
            loadBitmapForBeautySource(File(path), source.key)
            return
        }

        val url = source.imageUrl ?: return
        val ossManager = com.example.lumiscan.core.manager.OSSManager.getInstance(this)
        if (ossManager.isPrivateOssUrl(url)) {
            lifecycleScope.launch {
                val signedUrl = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ossManager.generateSignedUrlWithAutoRefresh(url)
                }
                if (source.key != localBeautySourceKey) return@launch
                loadBitmapForBeautySource(signedUrl, source.key)
            }
        } else {
            loadBitmapForBeautySource(url, source.key)
        }
    }

    private fun buildComposedMattingBeautySource(idPhoto: IdPhoto): LocalBeautySource? {
        if (previewBaseMode != PreviewBaseMode.MATTING_BASE) return null
        val readyState = localMattingState as? LocalMattingState.Ready ?: return null
        if (readyState.photoId != idPhoto.id) return null

        val backgroundColor = backgroundEditState.selectedBackgroundColor.ifBlank {
            idPhoto.backgroundColor ?: "#FFFFFF"
        }
        val composedBitmap = runCatching {
            foregroundComposer.compose(
                foregroundData = readyState.foregroundData,
                backgroundColor = backgroundColor
            )
        }.getOrNull() ?: return null

        val signature = foregroundSourceSignature ?: buildForegroundSourceSignature(idPhoto)
        val sourceKey = "matting:composed:${idPhoto.id}:${signature.hashCode()}:${backgroundColor.uppercase(Locale.getDefault())}"
        return LocalBeautySource(
            key = sourceKey,
            inMemoryBitmap = composedBitmap
        )
    }

    private fun buildForegroundSourceSignature(idPhoto: IdPhoto): String {
        val clothes = idPhoto.clothesUrl?.trim().orEmpty()
        val processed = idPhoto.processedUrl?.trim().orEmpty()
        val matting = idPhoto.mattingUrl?.trim().orEmpty()
        val updatedAt = idPhoto.updatedAt?.trim().orEmpty()
        return "${idPhoto.id}|$clothes|$processed|$matting|$updatedAt"
    }

    private fun invalidateForegroundStateIfNeeded(idPhoto: IdPhoto) {
        val newSignature = buildForegroundSourceSignature(idPhoto)
        val oldSignature = foregroundSourceSignature
        if (oldSignature == null) {
            foregroundSourceSignature = newSignature
            return
        }
        if (oldSignature == newSignature) {
            return
        }

        if (previewBaseMode == PreviewBaseMode.MATTING_BASE) {
            foregroundSourceSignature = newSignature
            localMattingState = LocalMattingState.NotReady
            clearForegroundLocalCache(idPhoto.id)
            return
        }

        // AI/换装结果更新后，失效旧前景缓存，避免预览回退到过时抠图图层。
        localMattingState = LocalMattingState.NotReady
        clearForegroundLocalCache(idPhoto.id)
        foregroundSourceSignature = newSignature
    }

    private fun resolveLocalBeautySource(
        imagePath: String?,
        previewUrl: String?,
        idPhoto: IdPhoto?
    ): LocalBeautySource? {
        val keyPrefix = if (previewBaseMode == PreviewBaseMode.MATTING_BASE) "matting" else "ai"
        val normalizedImagePath = imagePath?.trim()
        if (!normalizedImagePath.isNullOrEmpty()) {
            return LocalBeautySource(
                key = "$keyPrefix:file:$normalizedImagePath",
                imagePath = normalizedImagePath
            )
        }

        val sourceUrl = if (idPhoto != null) {
            bindPreviewModeToPhotoIfNeeded(idPhoto)
            if (previewBaseMode == PreviewBaseMode.MATTING_BASE) {
                idPhoto.mattingUrl?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                idPhoto.clothesUrl?.trim()?.takeIf { it.isNotEmpty() }
                    ?: idPhoto.processedUrl?.trim()?.takeIf { it.isNotEmpty() }
                    ?: idPhoto.mattingUrl?.trim()?.takeIf { it.isNotEmpty() }
                    ?: idPhoto.originalUrl?.trim()?.takeIf { it.isNotEmpty() }
            }
        } else {
            null
        } ?: if (previewBaseMode == PreviewBaseMode.MATTING_BASE) {
            null
        } else {
            previewUrl?.trim()?.takeIf { it.isNotEmpty() }
        }

        if (sourceUrl.isNullOrBlank()) return null
        return LocalBeautySource(
            key = "$keyPrefix:url:$sourceUrl",
            imageUrl = sourceUrl
        )
    }

    private fun loadBitmapForBeautySource(source: Any, sourceKey: String) {
        Glide.with(this)
            .asBitmap()
            .load(source)
            .into(object : CustomTarget<android.graphics.Bitmap>() {
                override fun onResourceReady(
                    resource: android.graphics.Bitmap,
                    transition: Transition<in android.graphics.Bitmap>?
                ) {
                    if (sourceKey != localBeautySourceKey) {
                        return
                    }
                    viewModel.setOriginalBitmap(resource)
                }

                override fun onLoadCleared(placeholder: android.graphics.drawable.Drawable?) {
                    // no-op
                }
            })
    }

    /**
     * 执行效果选择界面的预设效果
     * 无论是否有预设参数，都优先走 generate-ai；
     * 背景色优先使用前置界面选择值，失败即停止并提示重新创建
     */
    private fun startAutoEffectsChain() {
        val removeGlasses = pendingRemoveGlasses
        val clothesId = pendingClothesId
        val selectedBackgroundColor = pendingAutoBgColor?.trim()?.takeIf { it.isNotEmpty() }
            ?: pendingBgColor?.trim()?.takeIf { it.isNotEmpty() }
            ?: "#FFFFFF"
        pendingRemoveGlasses = false
        pendingAutoBgColor = null
        pendingBgColor = null
        pendingClothesId = 0

        lifecycleScope.launch {
            Log.d(
                TAG,
                "startAutoEffectsChain: removeGlasses=$removeGlasses, clothesId=$clothesId, backgroundColor=$selectedBackgroundColor"
            )
            viewModel.generateAiPhoto(
                removeGlasses = removeGlasses,
                backgroundColor = selectedBackgroundColor,
                clothesTemplateId = clothesId.takeIf { it > 0 }?.toString(),
                retouchLevel = pendingRetouchLevel
            )
        }
    }

    private fun navigateToExport() {
        val idPhoto = viewModel.currentIdPhoto.value
            ?: repository.getCurrentIdPhoto()
            ?: return
        val spec = viewModel.currentSpec.value

        val intent = Intent(this, IdPhotoExportActivity::class.java)
        intent.putExtra("ID_PHOTO_ID", idPhoto.id)
        val previewUrl = idPhoto.clothesUrl
            ?: idPhoto.processedUrl
            ?: idPhoto.mattingUrl
            ?: idPhoto.originalUrl
        intent.putExtra("PREVIEW_URL", previewUrl)
        intent.putExtra("ID_PHOTO_JSON", Gson().toJson(idPhoto))
        val backgroundColor = backgroundEditState.selectedBackgroundColor.ifBlank {
            idPhoto.backgroundColor ?: "#FFFFFF"
        }
        intent.putExtra("BACKGROUND_COLOR", backgroundColor)
        idPhoto.mattingUrl?.let { intent.putExtra("MATTING_URL", it) }
        spec?.let {
            intent.putExtra("SPEC_JSON", Gson().toJson(it))
        }
        startActivity(intent)
    }

    private fun selectTab(index: Int) {
        currentMainTab = index
        isBackgroundTabActive = index == 1
        // Reset all panels
        panelSize.visibility = View.GONE
        panelBg.visibility = View.GONE
        panelBeauty.visibility = View.GONE
        panelClothes.visibility = View.GONE

        // 美颜TAB使用更大的内容区域
        val density = resources.displayMetrics.density
        val contentHeightDp = if (index == 2) beautyContentHeightDp else defaultContentHeightDp
        toolContentContainer.layoutParams = toolContentContainer.layoutParams.apply {
            height = (contentHeightDp * density).toInt()
        }
        val guidelineEndDp = contentHeightDp + 45 // 44dp tabs + ~1dp divider
        val glp = guidelineBottomPanel.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
        glp.guideEnd = (guidelineEndDp * density).toInt()
        guidelineBottomPanel.layoutParams = glp

        // Reset tabs style
        setTabStyle(tvTabSize, indicatorSize, false)
        setTabStyle(tvTabBg, indicatorBg, false)
        setTabStyle(tvTabBeauty, indicatorBeauty, false)
        setTabStyle(tvTabClothes, indicatorClothes, false)

        when (index) {
            0 -> {
                panelSize.visibility = View.VISIBLE
                setTabStyle(tvTabSize, indicatorSize, true)
            }
            1 -> {
                panelBg.visibility = View.VISIBLE
                setTabStyle(tvTabBg, indicatorBg, true)
            }
            2 -> {
                panelBeauty.visibility = View.VISIBLE
                setTabStyle(tvTabBeauty, indicatorBeauty, true)
            }
            3 -> {
                panelClothes.visibility = View.VISIBLE
                setTabStyle(tvTabClothes, indicatorClothes, true)
            }
        }

        if (index != 2 && !shouldUseLocalBeautyPreview()) {
            viewModel.currentIdPhoto.value?.let { renderPreviewForCurrentState(it) }
        }
    }

    private fun shouldUseLocalBeautyPreview(): Boolean {
        val hasBeautyEffect = hasActiveLocalBeautyEffect(viewModel.localBeautyParams.value)
        if (!hasBeautyEffect) return false

        if (previewBaseMode == PreviewBaseMode.MATTING_BASE) {
            val currentPhotoId = viewModel.currentIdPhoto.value?.id
            val readyState = localMattingState as? LocalMattingState.Ready
            val hasReadyForeground = currentPhotoId != null && readyState?.photoId == currentPhotoId
            val hasMattingUrl = !viewModel.currentIdPhoto.value?.mattingUrl.isNullOrBlank()
            return hasReadyForeground || hasMattingUrl || isMattingBeautySource(localBeautySourceKey)
        }

        if (shouldRenderLocalBackgroundComposite()) {
            return false
        }
        return true
    }

    private fun isMattingBeautySource(sourceKey: String?): Boolean {
        return sourceKey?.startsWith("matting:") == true
    }

    private fun hasActiveLocalBeautyEffect(params: LocalBeautyParams): Boolean {
        if (params.preset != BeautyPreset.NONE) return true
        if (params.smoothing > 0 || params.whitening > 0 || (params.contour?.intensity ?: 0) > 0) return true
        if ((params.lipstick?.intensity ?: 0) > 0) return true
        if ((params.blush?.intensity ?: 0) > 0) return true
        if ((params.eyeshadow?.intensity ?: 0) > 0) return true
        if ((params.eyebrow?.intensity ?: 0) > 0) return true
        return false
    }

    private fun setTabStyle(text: TextView, indicator: View, isSelected: Boolean) {
        if (isSelected) {
            text.setTextColor(selectedColor)
            indicator.setBackgroundColor(selectedColor)
        } else {
            text.setTextColor(Color.parseColor("#333333"))
            indicator.setBackgroundColor(Color.WHITE)
        }
    }

    // Beauty category tab selection (一键美化/磨皮/美白/淡妆)
    private fun selectBeautyCategoryTab(index: Int) {
        currentBeautyTab = index
        flipperBeautyContent.displayedChild = index

        // Update tab styles
        val tabs = listOf(tabBeautyPreset, tabSmoothing, tabWhitening, tabMakeup)
        val indicators = listOf(indicatorBeautyPreset, indicatorSmoothing, indicatorWhitening, indicatorMakeup)
        tabs.forEachIndexed { i, tab ->
            if (i == index) {
                tab.setTextColor(beautyTabSelectedColor)
                tab.setTypeface(null, android.graphics.Typeface.BOLD)
                indicators[i].visibility = View.VISIBLE
            } else {
                tab.setTextColor(beautyTabUnselectedColor)
                tab.setTypeface(null, android.graphics.Typeface.NORMAL)
                indicators[i].visibility = View.INVISIBLE
            }
        }

        // 切换到淡妆时，确保显示当前子类型的颜色列表
        if (index == 3) {
            selectMakeupSubType(currentMakeupSubType)
        }
    }

    // 一键美化预设选择
    private fun selectBeautyPreset(preset: String) {
        currentPreset = preset

        // Update card foreground (border) for selection state
        val selectedDrawable = resources.getDrawable(R.drawable.bg_card_selected_border, null)
        cardPresetOriginal.foreground = if (preset == "original") selectedDrawable else null
        cardPresetNatural.foreground = if (preset == "natural") selectedDrawable else null
        cardPresetExquisite.foreground = if (preset == "exquisite") selectedDrawable else null
        cardPresetVitality.foreground = if (preset == "vitality") selectedDrawable else null
        cardPresetChildlike.foreground = if (preset == "childlike") selectedDrawable else null

        // Apply preset to ViewModel
        val beautyPreset = when (preset) {
            "original" -> BeautyPreset.NONE
            "natural" -> BeautyPreset.NATURAL
            "exquisite" -> BeautyPreset.EXQUISITE
            "vitality" -> BeautyPreset.VITALITY
            "childlike" -> BeautyPreset.CHILDLIKE
            else -> BeautyPreset.NONE
        }
        viewModel.applyPreset(beautyPreset)
    }

    // Makeup sub-type selection (口红/腮红/眼影/眉毛/修容)
    private fun selectMakeupSubType(type: MakeupSubType) {
        currentMakeupSubType = type

        // Update sub-tab styles
        val subTabs = mapOf(
            MakeupSubType.LIPSTICK to Pair(tabLipstick, indicatorLipstick),
            MakeupSubType.BLUSH to Pair(tabBlush, indicatorBlush),
            MakeupSubType.EYESHADOW to Pair(tabEyeshadow, indicatorEyeshadow),
            MakeupSubType.EYEBROW to Pair(tabEyebrow, indicatorEyebrow),
            MakeupSubType.CONTOUR to Pair(tabContour, indicatorContour)
        )
        subTabs.forEach { (subType, pair) ->
            val (tab, indicator) = pair
            if (subType == type) {
                tab.setTextColor(beautyTabSelectedColor)
                tab.setTypeface(null, android.graphics.Typeface.BOLD)
                indicator.visibility = View.VISIBLE
            } else {
                tab.setTextColor(beautyTabUnselectedColor)
                tab.setTypeface(null, android.graphics.Typeface.NORMAL)
                indicator.visibility = View.INVISIBLE
            }
        }

        // Update slider label
        tvMakeupSliderLabel.text = when (type) {
            MakeupSubType.LIPSTICK -> "口红强度"
            MakeupSubType.BLUSH -> "腮红强度"
            MakeupSubType.EYESHADOW -> "眼影强度"
            MakeupSubType.EYEBROW -> "眉毛强度"
            MakeupSubType.CONTOUR -> "修容强度"
        }

        // Load corresponding color list
        when (type) {
            MakeupSubType.LIPSTICK -> loadLipstickColors()
            MakeupSubType.BLUSH -> loadBlushColors()
            MakeupSubType.EYESHADOW -> loadEyeshadowStyles()
            MakeupSubType.EYEBROW -> loadEyebrowColors()
            MakeupSubType.CONTOUR -> loadContourStyles()
        }

        // Update slider value based on current params
        val params = viewModel.localBeautyParams.value
        val currentIntensity = when (type) {
            MakeupSubType.LIPSTICK -> params.lipstick?.intensity ?: 50
            MakeupSubType.BLUSH -> params.blush?.intensity ?: 40
            MakeupSubType.EYESHADOW -> params.eyeshadow?.intensity ?: 40
            MakeupSubType.EYEBROW -> params.eyebrow?.intensity ?: 50
            MakeupSubType.CONTOUR -> params.contour?.intensity ?: 40
        }
        seekbarMakeup.progress = currentIntensity
        tvMakeupSliderValue.text = currentIntensity.toString()
    }

    // Apply makeup intensity based on current sub-type
    private fun applyMakeupIntensity(progress: Int) {
        val params = viewModel.localBeautyParams.value
        when (currentMakeupSubType) {
            MakeupSubType.LIPSTICK -> {
                val color = params.lipstick?.color ?: LipstickParams.PRESET_COLORS.first().color
                viewModel.updateLipstick(color, progress)
            }
            MakeupSubType.BLUSH -> {
                val color = params.blush?.color ?: BlushParams.PRESET_COLORS.first().color
                viewModel.updateBlush(color, progress)
            }
            MakeupSubType.EYESHADOW -> {
                val style = params.eyeshadow?.style ?: EyeshadowStyle.ELEGANT_PINK
                viewModel.updateEyeshadow(style, progress)
            }
            MakeupSubType.EYEBROW -> {
                val shape = params.eyebrow?.shape ?: EyebrowShape.NATURAL
                val color = params.eyebrow?.color ?: EyebrowParams.PRESET_COLORS.first().color
                viewModel.updateEyebrow(shape, color, progress)
            }
            MakeupSubType.CONTOUR -> {
                val style = params.contour?.style ?: ContourStyle.NATURAL
                viewModel.updateContour(style, progress)
            }
        }
    }

    private fun showOriginalImage() {
        // TODO: Implement compare with original image
        Toast.makeText(this, "长按查看原图", Toast.LENGTH_SHORT).show()
    }

    private fun resetLocalBeauty() {
        viewModel.resetLocalBeauty()
        selectBeautyPreset("original")
        seekbarSmoothing.progress = 0
        tvSmoothingValue.text = "0"
        seekbarWhitening.progress = 0
        tvWhiteningValue.text = "0"
        seekbarMakeup.progress = 0
        tvMakeupSliderValue.text = "0"
        Toast.makeText(this, "已重置美颜参数", Toast.LENGTH_SHORT).show()
    }

    // 根据 BeautyPreset 更新预设卡片选中状态
    private fun updatePresetIndicators(preset: BeautyPreset) {
        val presetKey = when (preset) {
            BeautyPreset.NONE -> "original"
            BeautyPreset.NATURAL -> "natural"
            BeautyPreset.EXQUISITE -> "exquisite"
            BeautyPreset.VITALITY -> "vitality"
            BeautyPreset.CHILDLIKE -> "childlike"
        }
        if (currentPreset != presetKey) {
            currentPreset = presetKey
            val selectedDrawable = resources.getDrawable(R.drawable.bg_card_selected_border, null)
            cardPresetOriginal.foreground = if (presetKey == "original") selectedDrawable else null
            cardPresetNatural.foreground = if (presetKey == "natural") selectedDrawable else null
            cardPresetExquisite.foreground = if (presetKey == "exquisite") selectedDrawable else null
            cardPresetVitality.foreground = if (presetKey == "vitality") selectedDrawable else null
            cardPresetChildlike.foreground = if (presetKey == "childlike") selectedDrawable else null
        }
    }

    // Clothes category selection
    private fun selectClothesCategory(category: String) {
        currentClothesCategory = category

        // Update tab UI
        updateClothesCategoryTabUI(tabMale, category == "male")
        updateClothesCategoryTabUI(tabFemale, category == "female")
        updateClothesCategoryTabUI(tabStudent, category == "student")
        updateClothesCategoryTabUI(tabChild, category == "child")

        // Load clothes list for selected category
        viewModel.loadClothesList(category)
    }

    private fun updateClothesCategoryTabUI(tab: TextView, isSelected: Boolean) {
        if (isSelected) {
            tab.setBackgroundResource(R.drawable.bg_black_radius_15)
            tab.setTextColor(Color.WHITE)
        } else {
            tab.setBackgroundResource(R.drawable.bg_gray_rounded)
            tab.setTextColor(Color.parseColor("#666666"))
        }
    }

    // Background color tab selection
    private fun selectBgColorTab(isCommon: Boolean) {
        if (isCommon) {
            tabCommonColor.setTextColor(Color.parseColor("#333333"))
            tabCommonColor.setTypeface(null, android.graphics.Typeface.BOLD)
            indicatorCommonColor.visibility = View.VISIBLE
            tabCustomColor.setTextColor(Color.parseColor("#999999"))
            tabCustomColor.setTypeface(null, android.graphics.Typeface.NORMAL)
            indicatorCustomColor.visibility = View.INVISIBLE
            layoutCommonColors.visibility = View.VISIBLE
            layoutCustomColor.visibility = View.GONE
        } else {
            tabCommonColor.setTextColor(Color.parseColor("#999999"))
            tabCommonColor.setTypeface(null, android.graphics.Typeface.NORMAL)
            indicatorCommonColor.visibility = View.INVISIBLE
            tabCustomColor.setTextColor(Color.parseColor("#333333"))
            tabCustomColor.setTypeface(null, android.graphics.Typeface.BOLD)
            indicatorCustomColor.visibility = View.VISIBLE
            layoutCommonColors.visibility = View.GONE
            layoutCustomColor.visibility = View.VISIBLE
        }
    }

    // Background color selection
    private fun selectBgColor(colorKey: String) {
        currentBgColorKey = colorKey
        val color = backgroundColors[colorKey]!!
        applyPreviewBackground(color)
        viewModel.changeBackground(color)
        updateBgColorCheckmarks()
    }

    private fun updateBgColorCheckmarks() {
        ivCheckWhite.visibility = if (currentBgColorKey == "white") View.VISIBLE else View.GONE
        ivCheckRed.visibility = if (currentBgColorKey == "red") View.VISIBLE else View.GONE
        ivCheckBlue.visibility = if (currentBgColorKey == "blue") View.VISIBLE else View.GONE
        ivCheckGray.visibility = if (currentBgColorKey == "gray") View.VISIBLE else View.GONE
        ivCheckCyan.visibility = if (currentBgColorKey == "cyan") View.VISIBLE else View.GONE
    }

    private fun resolveBgColorKey(color: String?): String? {
        if (color.isNullOrBlank()) return null
        val normalized = color.trim().uppercase(Locale.getDefault())
        return backgroundColors.entries.firstOrNull { it.value.uppercase(Locale.getDefault()) == normalized }?.key
    }

    /**
     * 设置 Demo 模式，使用示例数据来调试 UI
     */
    private fun setupDemoMode() {
        // 使用默认的一寸照规格
        val demoSpec = IdPhotoSpec(
            id = 1,
            name = "一寸照",
            category = "common",
            widthMm = 25f,
            heightMm = 35f,
            widthPx = 295,
            heightPx = 413,
            isHot = true
        )
        viewModel.setCurrentSpec(demoSpec)
        updateSpecInfo(demoSpec)

        // 使用 drawable 中的示例图片
        ivPreview.setImageResource(R.drawable.passport_photo)

        // 设置预览背景为蓝色（默认）
        setPreviewBackgroundColor("#4285F4")
        currentBgColorKey = "blue"
        updateBgColorCheckmarks()

        // 加载示例图片作为本地美颜的原始 Bitmap
        val drawable = resources.getDrawable(R.drawable.passport_photo, null)
        if (drawable is android.graphics.drawable.BitmapDrawable) {
            viewModel.setOriginalBitmap(drawable.bitmap)
            localBeautySourceKey = "demo:passport_photo"
        }

        Toast.makeText(this, "Demo 模式：使用示例数据调试 UI", Toast.LENGTH_SHORT).show()
    }

    // Spec category selection
    private fun selectSpecCategory(category: String) {
        currentSpecCategory = category

        // Update tab UI
        updateSpecCategoryTabUI(tabSpecCommon, indicatorSpecCommon, category == "common")
        updateSpecCategoryTabUI(tabSpecExam, indicatorSpecExam, category == "exam")
        updateSpecCategoryTabUI(tabSpecVisa, indicatorSpecVisa, category == "visa")
        updateSpecCategoryTabUI(tabSpecStudent, indicatorSpecStudent, category == "student")
        updateSpecCategoryTabUI(tabSpecProfessional, indicatorSpecProfessional, category == "professional")
        tvTabSpecCustom.setTextColor(Color.parseColor("#666666"))

        // Filter specs
        filterSpecsByCategory(category)
    }

    private fun updateSpecCategoryTabUI(tab: TextView, indicator: View, isSelected: Boolean) {
        if (isSelected) {
            tab.setTextColor(selectedColor)
            tab.setTypeface(null, android.graphics.Typeface.BOLD)
            indicator.visibility = View.VISIBLE
        } else {
            tab.setTextColor(Color.parseColor("#666666"))
            tab.setTypeface(null, android.graphics.Typeface.NORMAL)
            indicator.visibility = View.INVISIBLE
        }
    }

    private fun filterSpecsByCategory(category: String) {
        val filtered = allSpecs.filter { it.category == category }
        specAdapter.submitList(filtered)
    }
}
