package com.pianolog.umeng

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.umeng.analytics.MobclickAgent
import com.umeng.commonsdk.UMConfigure
import com.umeng.message.PushAgent
import com.umeng.message.api.UPushRegisterCallback
// 厂商推送通道
import org.android.agoo.huawei.HuaWeiRegister
import org.android.agoo.xiaomi.MiPushRegistar
import org.android.agoo.oppo.OppoRegister
import org.android.agoo.vivo.VivoRegister
import org.android.agoo.honor.HonorRegister

/**
 * 友盟客户端
 * 集成友盟统计和推送功能
 */
object UmengClient {

    private const val TAG = "UmengClient"

    // Device Token 缓存
    private var deviceToken: String? = null

    // 推送注册回调监听
    private var pushRegisterCallback: PushRegisterCallback? = null

    /**
     * 推送注册结果回调接口
     */
    interface PushRegisterCallback {
        fun onSuccess(deviceToken: String)
        fun onFailure(errorCode: Int, errorMessage: String)
    }

    /**
     * 预初始化 SDK（在用户没有同意隐私协议前调用）
     * 不会采集设备信息，仅做基础配置
     */
    fun preInit(application: Application?, logEnable: Boolean) {
        application ?: return

        UMConfigure.preInit(application, BuildConfig.UM_KEY, "Umeng")
        // 选用自动采集模式：https://developer.umeng.com/docs/119267/detail/118588#h1-u9875u9762u91C7u96C63
        MobclickAgent.setPageCollectionMode(MobclickAgent.PageMode.AUTO)

        // 初始化各个平台的文件提供者（必须要初始化，否则会导致无法分享文件）
        val fileProvider = application.packageName + ".provider"

        // 是否开启日志打印
        UMConfigure.setLogEnabled(logEnable)
    }

    /**
     * 初始化友盟相关 SDK（用户同意隐私协议后调用）
     * 包含统计和推送功能
     */
    fun init(application: Application?, logEnable: Boolean) {
        application ?: return

        // 先执行预初始化
        preInit(application, logEnable)

        // 友盟统计初始化（带推送 Secret）
        // 友盟统计：https://developer.umeng.com/docs/66632/detail/101814#h1-u521Du59CBu5316u53CAu901Au7528u63A5u53E32
        UMConfigure.init(
            application,
            BuildConfig.UM_KEY,
            "Umeng",
            UMConfigure.DEVICE_TYPE_PHONE,
            BuildConfig.UM_PUSH_SECRET
        )

        // 初始化推送
        initPush(application, logEnable)
    }

    /**
     * 初始化友盟推送
     */
    private fun initPush(application: Application, logEnable: Boolean) {
        try {
            val pushAgent = PushAgent.getInstance(application)

            // 关闭友盟 Push 卸载分析监听，避免后台监听应用安装/卸载广播触发合规风险。
            // 必须在 register() 前调用，否则 SDK 可能已注册 PACKAGE_ADDED/PACKAGE_REMOVED 监听。
            pushAgent.setPackageListenerEnable(false)

            // 设置推送消息处理器
            pushAgent.messageHandler = UmengPushHandler()

            // 设置通知点击回调
            pushAgent.notificationClickHandler = UmengPushCallback()

            // 注册推送
            pushAgent.register(object : UPushRegisterCallback {
                override fun onSuccess(token: String?) {
                    Log.i(TAG, "========== PUSH REGISTER SUCCESS ==========")
                    Log.i(TAG, "deviceToken: $token")
                    Log.i(TAG, "brand: ${android.os.Build.BRAND}, model: ${android.os.Build.MODEL}")
                    Log.i(TAG, "============================================")
                    deviceToken = token
                    token?.let {
                        pushRegisterCallback?.onSuccess(it)
                        // 检查是否有等待显示的弹窗
                        tryShowPendingDialog(it)
                    }
                }

                override fun onFailure(errorCode: String?, errorMessage: String?) {
                    Log.e(TAG, "========== PUSH REGISTER FAILED ==========")
                    Log.e(TAG, "errorCode: $errorCode, errorMessage: $errorMessage")
                    Log.e(TAG, "brand: ${android.os.Build.BRAND}, model: ${android.os.Build.MODEL}")
                    Log.e(TAG, "==========================================")
                    pushRegisterCallback?.onFailure(
                        errorCode?.toIntOrNull() ?: -1,
                        errorMessage ?: "Unknown error"
                    )
                }
            })

            Log.i(TAG, "Push SDK initialized")

            // 注册厂商推送通道
            registerVendorChannels(application)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to init push", e)
        }
    }

    /**
     * 注册厂商推送通道
     * 需要在友盟后台配置对应厂商的 AppKey/AppSecret
     * 各厂商通道仅在对应品牌设备上生效
     */
    private fun registerVendorChannels(application: Application) {
        try {
            // 小米推送（仅在小米 MIUI 设备上生效）
            if (BuildConfig.XIAOMI_APP_ID.isNotEmpty() && BuildConfig.XIAOMI_APP_KEY.isNotEmpty()) {
                MiPushRegistar.register(application, BuildConfig.XIAOMI_APP_ID, BuildConfig.XIAOMI_APP_KEY, false)
                Log.i(TAG, "Xiaomi push channel registered")
            }

            // 华为推送（仅在华为 EMUI 设备上生效，需要在 AndroidManifest.xml 中配置 HMS_APP_ID）
            HuaWeiRegister.register(application)
            Log.i(TAG, "Huawei push channel registered")

            // OPPO 推送（仅在 OPPO/OnePlus 设备上生效）
            if (BuildConfig.OPPO_APP_KEY.isNotEmpty() && BuildConfig.OPPO_APP_SECRET.isNotEmpty()) {
                Log.i(TAG, "OPPO push registering, appKey: ${BuildConfig.OPPO_APP_KEY.take(8)}..., brand: ${android.os.Build.BRAND}, model: ${android.os.Build.MODEL}")
                OppoRegister.register(application, BuildConfig.OPPO_APP_KEY, BuildConfig.OPPO_APP_SECRET)
                Log.i(TAG, "OPPO push channel registered")
            } else {
                Log.w(TAG, "OPPO push skipped: appKey or appSecret is empty")
            }

            // vivo 推送（仅在 vivo 设备上生效，需要在 AndroidManifest.xml 中配置 VIVO_APP_ID 和 VIVO_APP_KEY）
            VivoRegister.register(application)
            Log.i(TAG, "vivo push channel registered")

            // 荣耀推送（仅在 Magic UI 4.0+ 设备上生效，需要在 AndroidManifest.xml 中配置 HONOR_APP_ID）
            HonorRegister.register(application)
            Log.i(TAG, "Honor push channel registered")

        } catch (e: Exception) {
            Log.e(TAG, "Failed to register vendor channels", e)
        }
    }

    /**
     * 设置推送注册回调
     */
    fun setPushRegisterCallback(callback: PushRegisterCallback?) {
        pushRegisterCallback = callback
        // 如果已有缓存的 deviceToken，立即回调
        deviceToken?.let {
            callback?.onSuccess(it)
        }
    }

    /**
     * 获取 Device Token
     */
    fun getDeviceToken(): String? = deviceToken

    /**
     * 添加推送标签
     * 用于分组推送
     */
    fun addTags(context: Context, vararg tags: String) {
        try {
            PushAgent.getInstance(context).tagManager.addTags(
                { isSuccess, result ->
                    Log.d(TAG, "Add tags result: isSuccess=$isSuccess, result=$result")
                },
                *tags
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add tags", e)
        }
    }

    /**
     * 删除推送标签
     */
    fun deleteTags(context: Context, vararg tags: String) {
        try {
            PushAgent.getInstance(context).tagManager.deleteTags(
                { isSuccess, result ->
                    Log.d(TAG, "Delete tags result: isSuccess=$isSuccess, result=$result")
                },
                *tags
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete tags", e)
        }
    }

    /**
     * 设置推送别名（通常使用用户ID）
     * 用于定向推送
     */
    fun setAlias(context: Context, alias: String, aliasType: String = "USER_ID") {
        try {
            PushAgent.getInstance(context).setAlias(alias, aliasType) { isSuccess, message ->
                Log.d(TAG, "Set alias result: isSuccess=$isSuccess, message=$message")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set alias", e)
        }
    }

    /**
     * 删除推送别名
     */
    fun deleteAlias(context: Context, alias: String, aliasType: String = "USER_ID") {
        try {
            PushAgent.getInstance(context).deleteAlias(alias, aliasType) { isSuccess, message ->
                Log.d(TAG, "Delete alias result: isSuccess=$isSuccess, message=$message")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete alias", e)
        }
    }

    /**
     * 启用推送
     */
    fun enablePush(context: Context) {
        try {
            PushAgent.getInstance(context).enable(object : com.umeng.message.api.UPushSettingCallback {
                override fun onSuccess() {
                    Log.d(TAG, "Enable push success")
                }
                override fun onFailure(code: String?, msg: String?) {
                    Log.e(TAG, "Enable push failed: code=$code, msg=$msg")
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enable push", e)
        }
    }

    /**
     * 禁用推送
     */
    fun disablePush(context: Context) {
        try {
            PushAgent.getInstance(context).disable(object : com.umeng.message.api.UPushSettingCallback {
                override fun onSuccess() {
                    Log.d(TAG, "Disable push success")
                }
                override fun onFailure(code: String?, msg: String?) {
                    Log.e(TAG, "Disable push failed: code=$code, msg=$msg")
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "Failed to disable push", e)
        }
    }

    /**
     * 检查推送是否启用
     * 注意：友盟推送 SDK 没有直接的同步方法检查状态，默认返回 true
     */
    fun isPushEnabled(context: Context): Boolean {
        return true
    }

    private fun isAppInstalled(context: Context?, packageName: String?): Boolean {
        if (packageName == null || "" == packageName) {
            return false
        }
        return try {
            context?.packageManager?.getApplicationInfo(packageName, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            e.printStackTrace()
            false
        }
    }

    // ==================== Debug: DeviceToken 弹窗 ====================

    // 等待显示弹窗的 Activity（弱引用避免内存泄漏）
    private var pendingDialogActivity: java.lang.ref.WeakReference<Activity>? = null

    /**
     * [测试用] 显示 DeviceToken 弹窗
     * 如果 token 已获取，立即显示；否则等待获取后显示
     */
    fun showDeviceTokenDialog(activity: Activity) {
        val token = deviceToken
        if (token != null) {
            showTokenDialogInternal(activity, token)
        } else {
            // token 还没获取到，保存 Activity 等待
            pendingDialogActivity = java.lang.ref.WeakReference(activity)
            Toast.makeText(activity, "正在获取 DeviceToken...", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 内部方法：显示 token 弹窗
     */
    private fun showTokenDialogInternal(activity: Activity, token: String) {
        if (activity.isFinishing || activity.isDestroyed) return

        val deviceInfo = """
            |Brand: ${android.os.Build.BRAND}
            |Model: ${android.os.Build.MODEL}
            |SDK: ${android.os.Build.VERSION.SDK_INT}
        """.trimMargin()

        // 创建可选择复制的 TextView
        val container = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(60, 40, 60, 20)
        }

        val infoText = android.widget.TextView(activity).apply {
            text = deviceInfo
            textSize = 14f
        }

        val tokenLabel = android.widget.TextView(activity).apply {
            text = "\nDeviceToken:"
            textSize = 14f
            setPadding(0, 20, 0, 8)
        }

        val tokenText = android.widget.TextView(activity).apply {
            text = token
            textSize = 13f
            setTextIsSelectable(true)  // 允许长按选择复制
            setBackgroundColor(0xFFF5F5F5.toInt())
            setPadding(16, 16, 16, 16)
        }

        container.addView(infoText)
        container.addView(tokenLabel)
        container.addView(tokenText)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("推送调试信息")
            .setView(container)
            .setPositiveButton("复制 Token", null)  // 先设为 null，后面单独处理
            .setNegativeButton("关闭", null)
            .create()

        dialog.show()

        // 设置按钮颜色（主题 colorPrimary 可能是白色导致按钮不可见）
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            setTextColor(0xFF007AFF.toInt())
            // 点击后不关闭弹窗
            setOnClickListener {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("DeviceToken", token))
                Toast.makeText(activity, "DeviceToken 已复制到剪贴板", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(0xFF666666.toInt())
    }

    /**
     * 内部调用：token 获取成功后检查是否需要显示弹窗
     */
    private fun tryShowPendingDialog(token: String) {
        pendingDialogActivity?.get()?.let { activity ->
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.runOnUiThread {
                    showTokenDialogInternal(activity, token)
                }
            }
        }
        pendingDialogActivity = null
    }
}
