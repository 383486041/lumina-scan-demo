package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.R
import com.example.lumiscan.ui.dialog.InviteShareBottomSheetDialog

/**
 * 邀请好友页面
 */
class InviteFriendsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        setContentView(R.layout.activity_invite_friends)

        // 设置状态栏浅色模式（深色图标，适配浅色渐变背景）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            )
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        initViews()
        setupEdgeToEdge()
    }

    private fun initViews() {
        // 返回按钮
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }

        // 邀请好友按钮
        findViewById<View>(R.id.btnInvite).setOnClickListener {
            showInviteShareDialog()
        }

        val toolbar = findViewById<View>(R.id.layoutToolbar)
        val tvHelpBoostDebugEntry = findViewById<TextView>(R.id.tvHelpBoostDebugEntry)

        if (BuildConfig.DEBUG) {
            tvHelpBoostDebugEntry.visibility = View.VISIBLE
            tvHelpBoostDebugEntry.setOnClickListener {
                HelpBoostActivity.start(this)
            }

            // Debug 包保留长按入口，便于快速测试
            toolbar.setOnLongClickListener {
                HelpBoostActivity.start(this)
                true
            }
        } else {
            tvHelpBoostDebugEntry.visibility = View.GONE
        }

        // 4个好友槽位点击
        val slotIds = intArrayOf(
            R.id.slotInvite1,
            R.id.slotInvite2,
            R.id.slotInvite3,
            R.id.slotInvite4
        )
        slotIds.forEach { slotId ->
            findViewById<View>(slotId).setOnClickListener {
                showInviteShareDialog()
            }
        }
    }

    private fun setupEdgeToEdge() {
        val toolbar = findViewById<View>(R.id.layoutToolbar)
        val banner = findViewById<ImageView>(R.id.ivBanner)
        val card = findViewById<View>(R.id.layoutCard)

        val density = resources.displayMetrics.density
        val toolbarHeightPx = (56 * density).toInt()
        val bannerBaseMarginPx = (20 * density).toInt()
        val cardOrigPaddingTop = card.paddingTop

        // 工具栏：添加状态栏高度的顶部内边距，并增加总高度
        ViewCompat.setOnApplyWindowInsetsListener(toolbar) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, insets.top, v.paddingRight, v.paddingBottom)
            val lp = v.layoutParams as FrameLayout.LayoutParams
            lp.height = toolbarHeightPx + insets.top
            v.layoutParams = lp
            windowInsets
        }

        // Banner：顶部间距 = 状态栏高度 + 基础间距，保持与工具栏的视觉层次
        ViewCompat.setOnApplyWindowInsetsListener(banner) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val lp = v.layoutParams as LinearLayout.LayoutParams
            lp.topMargin = bannerBaseMarginPx + insets.top
            v.layoutParams = lp
            windowInsets
        }

        // 白色卡片：底部内边距 = 导航栏高度，确保内容不被遮挡
        ViewCompat.setOnApplyWindowInsetsListener(card) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, cardOrigPaddingTop, v.paddingRight, insets.bottom)
            windowInsets
        }
    }

    private fun showInviteShareDialog() {
        InviteShareBottomSheetDialog.show(
            fragmentManager = supportFragmentManager,
            onSharePoster = { InvitePosterActivity.start(this) }
        )
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, InviteFriendsActivity::class.java))
        }
    }
}
