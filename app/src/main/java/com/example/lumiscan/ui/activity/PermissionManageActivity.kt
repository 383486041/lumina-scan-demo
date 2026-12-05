package com.example.lumiscan.ui.activity

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.lumiscan.R
import com.pianolog.widget.view.SwitchButton

/**
 * 权限管理页面
 */
class PermissionManageActivity : AppCompatActivity() {

    private lateinit var switchCamera: SwitchButton
    private lateinit var switchPhotos: SwitchButton
    private lateinit var switchNotification: SwitchButton
    private lateinit var btnGoToSettings: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_permission_manage)

        initViews()
        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        // 每次返回页面时刷新权限状态
        updatePermissionStatus()
    }

    private fun initViews() {
        // 返回按钮
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }

        // 权限开关
        switchCamera = findViewById(R.id.switchCamera)
        switchPhotos = findViewById(R.id.switchPhotos)
        switchNotification = findViewById(R.id.switchNotification)

        // 前往系统设置按钮
        btnGoToSettings = findViewById(R.id.btnGoToSettings)

        // 更新权限状态
        updatePermissionStatus()
    }

    private fun setupListeners() {
        // 开关只用于显示状态，不能直接切换
        // 点击时跳转到系统设置
        switchCamera.setOnClickListener {
            openAppSettings()
        }

        switchPhotos.setOnClickListener {
            openAppSettings()
        }

        switchNotification.setOnClickListener {
            openAppSettings()
        }

        // 前往系统设置按钮
        btnGoToSettings.setOnClickListener {
            openAppSettings()
        }
    }

    /**
     * 更新权限状态
     */
    private fun updatePermissionStatus() {
        // 相机权限
        val cameraGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        switchCamera.setChecked(cameraGranted, false)

        // 相册权限（根据 Android 版本不同）
        val photosGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+ 需要检查 READ_MEDIA_IMAGES
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            // Android 12 及以下检查 READ_EXTERNAL_STORAGE
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
        switchPhotos.setChecked(photosGranted, false)

        // 通知权限
        val notificationGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+ 需要检查 POST_NOTIFICATIONS
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            // Android 12 及以下检查通知是否启用
            NotificationManagerCompat.from(this).areNotificationsEnabled()
        }
        switchNotification.setChecked(notificationGranted, false)
    }

    /**
     * 打开应用的系统设置页面
     */
    private fun openAppSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            val uri = Uri.fromParts("package", packageName, null)
            intent.data = uri
            startActivity(intent)
        } catch (e: Exception) {
            // 如果失败，尝试打开应用管理页面
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)
                startActivity(intent)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}

