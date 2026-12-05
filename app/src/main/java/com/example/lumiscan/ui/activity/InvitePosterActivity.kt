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
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CircleCrop
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.util.StableGlideUrl
import kotlinx.coroutines.launch

class InvitePosterActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        setContentView(R.layout.activity_invite_poster)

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
        bindUserInfo()
    }

    private fun initViews() {
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnSavePoster).setOnClickListener {
            Toast.makeText(this, "保存海报功能开发中", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupEdgeToEdge() {
        val toolbar = findViewById<View>(R.id.layoutToolbar)
        val content = findViewById<View>(R.id.layoutContent)

        val density = resources.displayMetrics.density
        val toolbarHeightPx = (56 * density).toInt()
        val contentOrigPaddingBottom = content.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(toolbar) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, insets.top, v.paddingRight, v.paddingBottom)
            val lp = v.layoutParams as FrameLayout.LayoutParams
            lp.height = toolbarHeightPx + insets.top
            v.layoutParams = lp
            windowInsets
        }

        ViewCompat.setOnApplyWindowInsetsListener(content) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, contentOrigPaddingBottom + insets.bottom)
            windowInsets
        }
    }

    private fun bindUserInfo() {
        val tvNickname = findViewById<TextView>(R.id.tvNickname)
        val tvPhone = findViewById<TextView>(R.id.tvPhone)
        val ivAvatar = findViewById<ImageView>(R.id.ivAvatar)

        val nickname = SessionManager.getUserNickname(this)
        val phone = SessionManager.getUserPhone(this)
        val avatarUrl = SessionManager.getUserAvatar(this)

        tvNickname.text = if (nickname.isNullOrBlank()) "光影用户" else nickname
        tvPhone.text = if (phone.isNullOrBlank()) "" else maskPhone(phone)
        loadAvatar(ivAvatar, avatarUrl)
    }

    private fun loadAvatar(target: ImageView, avatarUrl: String?) {
        if (avatarUrl.isNullOrBlank()) {
            target.setImageResource(R.mipmap.default_avatar)
            return
        }

        val ossManager = OSSManager.getInstance(this)
        if (ossManager.isPrivateOssUrl(avatarUrl)) {
            lifecycleScope.launch {
                val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(avatarUrl)
                Glide.with(this@InvitePosterActivity)
                    .load(StableGlideUrl(signedUrl, avatarUrl))
                    .transform(CircleCrop())
                    .placeholder(R.mipmap.default_avatar)
                    .error(R.mipmap.default_avatar)
                    .into(target)
            }
            return
        }

        Glide.with(this)
            .load(avatarUrl)
            .transform(CircleCrop())
            .placeholder(R.mipmap.default_avatar)
            .error(R.mipmap.default_avatar)
            .into(target)
    }

    private fun maskPhone(phone: String): String {
        return if (phone.length >= 11) {
            phone.substring(0, 3) + "****" + phone.substring(7)
        } else {
            phone
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, InvitePosterActivity::class.java))
        }
    }
}
