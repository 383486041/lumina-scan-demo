package com.example.lumiscan.ui.activity

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsetsController
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.R
import com.example.lumiscan.core.AppLinks
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.ui.dialog.AppUpdateDialog
import com.example.lumiscan.ui.dialog.PrivacyPolicyBottomSheetDialogFragment
import com.example.lumiscan.util.AppUpdateManager
import kotlinx.coroutines.launch
import com.example.lumiscan.ui.fragment.DocumentAction
import com.example.lumiscan.ui.fragment.DocumentFragment
import com.example.lumiscan.ui.fragment.HomeFragment
import com.example.lumiscan.ui.fragment.ProfileFragment
import com.example.lumiscan.ui.fragment.ToolFragment
import com.example.lumiscan.util.NotificationPermissionHelper
import com.pianolog.umeng.UmengClient
import android.os.Handler
import android.os.Looper

/**
 * 主界面 - 支持4个Fragment切换
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tabHome: LinearLayout
    private lateinit var tabDocument: LinearLayout
    private lateinit var tabTool: LinearLayout
    private lateinit var tabProfile: LinearLayout
    
    private lateinit var ivTabHome: ImageView
    private lateinit var ivTabDocument: ImageView
    private lateinit var ivTabTool: ImageView
    private lateinit var ivTabProfile: ImageView
    
    private lateinit var tvTabHome: TextView
    private lateinit var tvTabDocument: TextView
    private lateinit var tvTabTool: TextView
    private lateinit var tvTabProfile: TextView
    
    private lateinit var fabScan: ImageButton
    
    private var currentFragment: Fragment? = null
    private var currentTab = 0
    private val fragmentTags = arrayOf("tab_home", "tab_document", "tab_tool", "tab_profile")
    private val mainHandler = Handler(Looper.getMainLooper())
    private val welcomeDialogRunnable = Runnable {
        if (canShowUi()) {
            checkAndShowWelcomeDialog()
        }
    }
    private val appUpdateRunnable = Runnable {
        if (canShowUi()) {
            checkAppUpdate()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.WHITE

        setContentView(R.layout.activity_main)

        // 设置状态栏和导航栏为浅色模式（深色图标）- 必须在 setContentView 之后
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }

        initViews()
        setupListeners()
        setupEdgeToEdge()

        // 获取Intent中指定的tab，如果没有则默认显示首页
        val targetTab = intent.getIntExtra(EXTRA_TAB_INDEX, 0)
        switchFragment(targetTab)

        // 检查隐私政策是否已同意
        ensurePrivacyConsent()

        // 延迟3秒检查并展示新人福利弹窗
        mainHandler.postDelayed(welcomeDialogRunnable, 3000)

        // 已同意隐私政策，延迟检查版本更新
        if (SessionManager.isPrivacyAccepted(this)) {
            mainHandler.postDelayed(appUpdateRunnable, 1500)
        }

        // [测试环境] 显示 DeviceToken 弹窗，用于推送调试（暂时禁用）
        // if (BuildConfig.IS_TEST_ENV && SessionManager.isPrivacyAccepted(this)) {
        //     SessionManager.initUmengIfNeeded(this)
        //     window.decorView.postDelayed({
        //         UmengClient.showDeviceTokenDialog(this)
        //     }, 1500)
        // }
    }

    /**
     * 检查 App 版本更新
     */
    private fun checkAppUpdate() {
        lifecycleScope.launch {
            try {
                if (!canShowUi()) return@launch
                val updateInfo = AppUpdateManager.checkUpdate(this@MainActivity)

                if (
                    canShowUi() &&
                    updateInfo != null &&
                    AppUpdateManager.shouldShowUpdateDialog(this@MainActivity, updateInfo)
                ) {
                    AppUpdateDialog.show(this@MainActivity, updateInfo)
                }
            } catch (e: Exception) {
                // 版本检查失败不影响正常使用，静默处理
            }
        }
    }

    private fun checkAndShowWelcomeDialog() {
        // TODO: 暂时禁用新人福利弹窗
        return
    }

    /**
     * 首次使用时展示隐私弹窗，征得同意后才可继续使用
     */
    private fun ensurePrivacyConsent() {
        if (SessionManager.isPrivacyAccepted(this)) {
            return
        }

        val messageText = "请先阅读并同意《隐私政策》，我们不会在未同意前进行自动启动、关联启动或后台同步。点击查看完整《用户条款与隐私协议》。"
        val message = SpannableString(messageText)
        val keyword1 = "《隐私政策》"
        val keyword2 = "《用户条款与隐私协议》"

        val policySpan = object : ClickableSpan() {
            override fun onClick(widget: View) {
                showPrivacyPolicyDialog()
            }

            override fun updateDrawState(ds: TextPaint) {
                super.updateDrawState(ds)
                ds.color = 0xFF0a66c2.toInt()
                ds.isUnderlineText = true
            }
        }

        val first = messageText.indexOf(keyword1)
        val second = messageText.indexOf(keyword2)
        if (first >= 0) {
            message.setSpan(policySpan, first, first + keyword1.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (second >= 0) {
            // 为《用户条款与隐私协议》创建新的span实例，点击打开BottomSheet弹窗
            val policySpan2 = object : ClickableSpan() {
                override fun onClick(widget: View) {
                    PrivacyPolicyBottomSheetDialogFragment.newInstance(
                        PrivacyPolicyBottomSheetDialogFragment.TabType.USER_TERMS
                    ).show(supportFragmentManager, PrivacyPolicyBottomSheetDialogFragment.TAG)
                }

                override fun updateDrawState(ds: TextPaint) {
                    super.updateDrawState(ds)
                    ds.color = 0xFF0a66c2.toInt()
                    ds.isUnderlineText = true
                }
            }
            message.setSpan(policySpan2, second, second + keyword2.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        val msgView = TextView(this).apply {
            text = message
            movementMethod = LinkMovementMethod.getInstance()
            textSize = 15f
            setPadding(48, 24, 48, 8)
        }

        AlertDialog.Builder(this)
            .setTitle("隐私保护提示")
            .setView(msgView)
            .setCancelable(false)
            .setPositiveButton("同意并继续") { _, _ ->
                SessionManager.acceptPrivacy(this@MainActivity)
                // 请求通知权限（Android 13+）
                requestNotificationPermissionIfNeeded()
                // 延迟检查版本更新
                mainHandler.postDelayed(appUpdateRunnable, 1500)
                
                // 延迟3秒检查并展示新人福利弹窗
                mainHandler.postDelayed(welcomeDialogRunnable, 3000)
            }
            .setNegativeButton("不同意并退出") { dialog, _ ->
                dialog.dismiss()
                finish()
            }
            .create()
            .apply {
                setCanceledOnTouchOutside(false)
                // 设置按钮颜色（因为主题 colorPrimary 是白色，需要手动设置）
                setOnShowListener {
                    getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFF007AFF.toInt())
                    getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFFF44336.toInt())
                }
            }
            .show()
    }

    /**
     * 显示隐私政策弹窗
     */
    private fun showPrivacyPolicyDialog() {
        val dialog = android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)

        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFFFFFFF.toInt())
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 标题栏
        val titleBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(32, 32, 32, 32)
            setBackgroundColor(0xFFFFFFFF.toInt())
        }

        val closeBtn = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setPadding(16, 16, 16, 16)
            setOnClickListener { dialog.dismiss() }
        }

        val titleView = TextView(this).apply {
            text = "隐私政策"
            textSize = 18f
            setTextColor(0xFF333333.toInt())
            setPadding(32, 0, 0, 0)
        }

        titleBar.addView(closeBtn)
        titleBar.addView(titleView)

        // 分隔线
        val divider = View(this).apply {
            setBackgroundColor(0xFFEEEEEE.toInt())
            layoutParams = LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, 2
            )
        }

        // WebView
        val webView = android.webkit.WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            webViewClient = android.webkit.WebViewClient()
            loadUrl(AppLinks.PRIVACY_POLICY_URL)
        }

        mainLayout.addView(titleBar)
        mainLayout.addView(divider)
        mainLayout.addView(webView)

        dialog.setContentView(mainLayout)
        dialog.show()
    }

    /**
     * 请求通知权限（Android 13+）
     * 在用户同意隐私政策后调用
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (!NotificationPermissionHelper.needsPermissionRequest()) {
            return
        }
        if (NotificationPermissionHelper.hasNotificationPermission(this)) {
            return
        }
        if (NotificationPermissionHelper.shouldShowRationale(this)) {
            // 显示权限说明对话框
            showNotificationPermissionRationale()
        } else {
            NotificationPermissionHelper.requestNotificationPermission(this)
        }
    }

    /**
     * 显示通知权限说明对话框
     */
    private fun showNotificationPermissionRationale() {
        AlertDialog.Builder(this)
            .setTitle("通知权限")
            .setMessage("开启通知权限后，您可以及时收到文档同步完成、新功能上线等重要消息提醒。")
            .setPositiveButton("去开启") { _, _ ->
                NotificationPermissionHelper.requestNotificationPermission(this)
            }
            .setNegativeButton("暂不开启", null)
            .create()
            .apply {
                setOnShowListener {
                    getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(0xFF007AFF.toInt())
                }
            }
            .show()
    }

    private fun setupEdgeToEdge() {
        // 为底部导航栏按钮容器添加导航栏高度的底部边距（用margin而非padding，让背景能铺满）
        val navButtonsContainer = findViewById<View>(R.id.nav_buttons_container)
        ViewCompat.setOnApplyWindowInsetsListener(navButtonsContainer) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val params = v.layoutParams as android.widget.FrameLayout.LayoutParams
            // 基础 margin 为 0，仅添加系统导航栏高度
            val baseMarginDp = 0
            val baseMarginPx = (baseMarginDp * resources.displayMetrics.density).toInt()
            params.bottomMargin = baseMarginPx + insets.bottom
            v.layoutParams = params
            windowInsets
        }

        // 浮动扫描按钮现在相对于 bottom_navigation 定位，会自动跟随导航栏移动
        // Fragment容器不设置顶部padding，让背景延伸到状态栏
        // Fragment内部自己通过 fitsSystemWindows 或 padding 处理状态栏适配
    }

    private fun canShowUi(): Boolean {
        return !isFinishing && !isDestroyed && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }
    
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let {
            // 处理新的Intent，如果指定了tab则切换
            val targetTab = it.getIntExtra(EXTRA_TAB_INDEX, -1)
            if (targetTab >= 0) {
                switchFragment(targetTab)
            }
        }
    }

    private fun initViews() {
        // 底部导航栏
        tabHome = findViewById(R.id.tab_home)
        tabDocument = findViewById(R.id.tab_document)
        tabTool = findViewById(R.id.tab_tool)
        tabProfile = findViewById(R.id.tab_profile)
        
        ivTabHome = findViewById(R.id.iv_tab_home)
        ivTabDocument = findViewById(R.id.iv_tab_document)
        ivTabTool = findViewById(R.id.iv_tab_tool)
        ivTabProfile = findViewById(R.id.iv_tab_profile)
        
        tvTabHome = findViewById(R.id.tv_tab_home)
        tvTabDocument = findViewById(R.id.tv_tab_document)
        tvTabTool = findViewById(R.id.tv_tab_tool)
        tvTabProfile = findViewById(R.id.tv_tab_profile)
        
        // 浮动按钮
        fabScan = findViewById(R.id.fab_scan)
    }

    private fun setupListeners() {
        // 为底部导航栏 tab 添加透明度点击效果（不下沉）
        tabHome.addAlphaEffect()
        tabDocument.addAlphaEffect()
        tabTool.addAlphaEffect()
        tabProfile.addAlphaEffect()

        // 为扫描按钮添加透明度+下沉效果
        fabScan.addPressEffect()

        tabHome.setOnClickListener { switchFragment(0) }
        tabDocument.setOnClickListener { switchFragment(1) }
        tabTool.setOnClickListener { switchFragment(2) }
        tabProfile.setOnClickListener { switchFragment(3) }

        fabScan.setOnClickListener {
            try {
                UnifiedCameraActivity.start(this, com.example.lumiscan.core.camera.CameraMode.DOCUMENT_SCAN)
            } catch (e: Exception) {
                Toast.makeText(this, "扫描功能暂未实现", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /**
     * 为 View 添加透明度点击效果（不下沉）
     */
    private fun View.addAlphaEffect(
        alpha: Float = 0.6f,
        duration: Long = 80L
    ) {
        setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate()
                        .alpha(alpha)
                        .setDuration(duration)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .alpha(1f)
                        .setDuration(duration)
                        .start()
                }
            }
            false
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
                        .translationYBy(translationY)
                        .setDuration(duration)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate()
                        .alpha(1f)
                        .translationYBy(-translationY)
                        .setDuration(duration)
                        .start()
                }
            }
            false
        }
    }

    /**
     * 切换到指定的tab
     * @param tabIndex tab索引
     */
    fun switchToTab(tabIndex: Int) {
        switchFragment(tabIndex)
    }

    fun openDocumentTab(action: DocumentAction? = null) {
        switchFragment(TAB_DOCUMENT, action)
    }
    
    private fun switchFragment(
        tabIndex: Int,
        documentAction: DocumentAction? = null
    ) {
        if (currentTab == tabIndex && documentAction == null && currentFragment != null) {
            updateTabUI(tabIndex)
            return
        }

        val fragment = getOrCreateFragment(tabIndex, documentAction)
        if (currentFragment == fragment) {
            currentTab = tabIndex
            updateTabUI(tabIndex)
            return
        }

        val transaction = supportFragmentManager.beginTransaction()
        currentFragment?.let { current ->
            transaction.hide(current)
            transaction.setMaxLifecycle(current, Lifecycle.State.STARTED)
        }

        val tag = fragmentTags[tabIndex]
        if (fragment.isAdded) {
            transaction.show(fragment)
        } else {
            transaction.add(R.id.fragment_container, fragment, tag)
        }
        transaction.setMaxLifecycle(fragment, Lifecycle.State.RESUMED)
        transaction.commit()

        currentFragment = fragment
        currentTab = tabIndex
        updateTabUI(tabIndex)
    }

    private fun getOrCreateFragment(
        tabIndex: Int,
        documentAction: DocumentAction?
    ): Fragment {
        val tag = fragmentTags[tabIndex]
        val existing = supportFragmentManager.findFragmentByTag(tag)
        val fragment = existing ?: when (tabIndex) {
            0 -> HomeFragment.newInstance()
            1 -> DocumentFragment.newInstance(documentAction)
            2 -> ToolFragment.newInstance()
            3 -> ProfileFragment.newInstance()
            else -> HomeFragment.newInstance()
        }

        if (tabIndex == TAB_DOCUMENT && documentAction != null && fragment is DocumentFragment) {
            fragment.setPendingAction(documentAction)
        }

        return fragment
    }

    private fun updateTabUI(selectedTab: Int) {
        // 重置所有标签
        ivTabHome.isSelected = false
        ivTabDocument.isSelected = false
        ivTabTool.isSelected = false
        ivTabProfile.isSelected = false
        
        tvTabHome.setTextColor(getColor(R.color.tab_text_unselected))
        tvTabDocument.setTextColor(getColor(R.color.tab_text_unselected))
        tvTabTool.setTextColor(getColor(R.color.tab_text_unselected))
        tvTabProfile.setTextColor(getColor(R.color.tab_text_unselected))
        
        // 设置选中的标签
        when (selectedTab) {
            0 -> {
                ivTabHome.isSelected = true
                tvTabHome.setTextColor(getColor(R.color.tab_text_selected))
            }
            1 -> {
                ivTabDocument.isSelected = true
                tvTabDocument.setTextColor(getColor(R.color.tab_text_selected))
            }
            2 -> {
                ivTabTool.isSelected = true
                tvTabTool.setTextColor(getColor(R.color.tab_text_selected))
            }
            3 -> {
                ivTabProfile.isSelected = true
                tvTabProfile.setTextColor(getColor(R.color.tab_text_selected))
            }
        }
    }
    
    companion object {
        const val EXTRA_TAB_INDEX = "extra_tab_index"
        
        // Tab索引常量
        const val TAB_HOME = 0
        const val TAB_DOCUMENT = 1
        const val TAB_TOOL = 2
        const val TAB_PROFILE = 3
        
        /**
         * 启动MainActivity并指定要显示的tab
         * @param context 上下文
         * @param tabIndex tab索引（默认为首页）
         * @param clearTask 是否清除任务栈
         */
        @JvmStatic
        fun start(context: android.content.Context, tabIndex: Int = TAB_HOME, clearTask: Boolean = false) {
            val intent = Intent(context, MainActivity::class.java)
            intent.putExtra(EXTRA_TAB_INDEX, tabIndex)
            if (clearTask) {
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            context.startActivity(intent)
        }
    }
}
