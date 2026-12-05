package com.example.lumiscan

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.lumiscan.core.auth.PhoneAuthManager
import com.example.lumiscan.core.manager.ConvertTaskManager
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.manager.UploadTaskManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.ApiCallReporter
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SyncApplication : Application() {

    companion object {
        /** Token失效广播Action */
        const val ACTION_TOKEN_EXPIRED = "com.example.lumiscan.TOKEN_EXPIRED"
        /** 设备被踢出广播Action */
        const val ACTION_DEVICE_KICKED = "com.example.lumiscan.DEVICE_KICKED"
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Token失效/设备踢出广播接收器
     * 在主线程显示Toast提示用户重新登录
     */
    private val tokenExpiredReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val messageResId = when (action) {
                ACTION_TOKEN_EXPIRED -> R.string.token_expired_toast
                ACTION_DEVICE_KICKED -> R.string.device_kicked_toast
                else -> return
            }

            // 确保在主线程显示Toast
            mainHandler.post {
                Toast.makeText(
                    this@SyncApplication,
                    messageResId,
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 初始化 RetrofitClient（启用 Token 自动刷新）
        RetrofitClient.init(this)
        // ApiCallReporter 延迟到用户同意隐私协议后初始化（在SessionManager中触发）
        // 避免后台30秒定时上报触发合规问题(2.8条款)
        // 启动时只做清理，避免旧版本安排的后台任务在用户未授权时继续运行
        SyncWorker.cancel(this)
        // 友盟完整初始化在用户同意隐私后执行
        SessionManager.initUmengIfNeeded(this)
        // 号码认证SDK和OSS预热延迟到用户同意隐私协议后执行
        // 避免在静默状态下触发运营商网关交互和网络请求（合规2.8条款）
        if (SessionManager.isPrivacyAccepted(this)) {
            PhoneAuthManager.init(this)
            SessionManager.initPhoneAuthIfNeeded(this)
            OSSManager.getInstance(this).preloadToken()
            // 用户已同意隐私，初始化API上报服务
            ApiCallReporter.init(this)
        }
        // 以下操作仅在用户已登录且同意隐私协议后执行
        if (SessionManager.isPrivacyAccepted(this) && SessionManager.isLoggedIn(this)) {
            // 预加载功能配额（后台执行）
            FeatureQuotaManager.refreshAllQuotasAsync(this)
            // 恢复未完成的转换任务（前台超时后后台继续）
            CoroutineScope(Dispatchers.IO).launch {
                ConvertTaskManager.getInstance(this@SyncApplication).resumeActiveTasks()
                UploadTaskManager.getInstance(this@SyncApplication).resumePendingBatches()
            }
        }
        // 注册Token失效/设备踢出广播接收器
        registerTokenExpiredReceiver()
    }

    /**
     * 注册Token失效和设备踢出的广播接收器
     */
    private fun registerTokenExpiredReceiver() {
        val filter = IntentFilter().apply {
            addAction(ACTION_TOKEN_EXPIRED)
            addAction(ACTION_DEVICE_KICKED)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(tokenExpiredReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(tokenExpiredReceiver, filter)
        }
    }
}
