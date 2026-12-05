package com.example.lumiscan.ui.activity

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.example.lumiscan.R

class BrandActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // 在 super.onCreate 之前切换回应用的标准主题，避免 SplashTheme 导致的潜在兼容性问题
        setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
        
        setContentView(R.layout.activity_brand)

        // 设置沉浸式状态栏：背景白色，图标深色
        // 放在 setContentView 之后，确保 DecorView 已经创建
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.WHITE

        // 使用 WindowCompat 处理状态栏图标颜色，它会兼容不同版本的 API 且更安全
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        // 延迟2秒跳转到主页
        Handler(Looper.getMainLooper()).postDelayed({
            startMainActivity()
        }, 2000)
    }

    private fun startMainActivity() {
        val intent = Intent(this, MainActivity::class.java)
        startActivity(intent)
        finish() // 关闭品牌页，防止用户按返回键回到这里
        // 禁用页面切换动画，实现无缝衔接（可选）
        overridePendingTransition(0, 0)
    }
}
