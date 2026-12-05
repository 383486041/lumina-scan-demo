package com.example.lumiscan.core.auth

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.View
import com.example.lumiscan.R
import com.example.lumiscan.core.AppLinks
import com.mobile.auth.gatewayauth.AuthUIConfig
import com.mobile.auth.gatewayauth.PhoneNumberAuthHelper
import com.mobile.auth.gatewayauth.PreLoginResultListener
import com.mobile.auth.gatewayauth.ResultCode
import com.mobile.auth.gatewayauth.TokenResultListener
import com.mobile.auth.gatewayauth.model.TokenRet

/**
 * 手机号一键登录管理类
 * 封装阿里云号码认证SDK
 */
object PhoneAuthManager {
    private const val TAG = "PhoneAuthManager"

    // Android 方案密钥
    private const val AUTH_SECRET = "UkD9qh3NMZwqBFfKo8J9TfsGiNwfWdCf9izqvigPG0YiaTNytfSBxBN9cUZbPrvB0ZPUW1NvXjEAy2d29/cKEqWKVsa6lXYz47EwfZ7su9O0G6wWTDozRwVLvsO2/l9qB77Z8nkLXmifJgmkkyHdPmilBanwdJu5/M+Z3cZOR55/Sse9sl8jf8V4V7SA7jC6zgtxFAMmRp/2w8nsJUOH+fro0fwVfFyyCfRLb+kslw7PHMZUEnrq8UVfmQpY9+vEPbKBAbi4NYqfF7VVxO96vhO166msNX2bDmcboppdZh9VEu6yEWxHSQ=="

    private var authHelper: PhoneNumberAuthHelper? = null

    var isInitialized = false
        private set

    // 预取号获取的脱敏手机号（如：138****8888）
    var maskedPhone: String? = null
        private set

    // 运营商信息
    var carrierName: String? = null
        private set

    /**
     * 初始化SDK（建议在Application中调用）
     */
    fun init(context: Context) {
        try {
            authHelper = PhoneNumberAuthHelper.getInstance(context, null)
            authHelper?.getReporter()?.setLoggerEnable(true)
            authHelper?.setAuthSDKInfo(AUTH_SECRET)
            isInitialized = true
            Log.d(TAG, "PhoneAuthManager initialized successfully")
        } catch (e: Exception) {
            Log.e(TAG, "PhoneAuthManager init failed: ${e.message}")
            e.printStackTrace()
        }
    }

    /**
     * 检查当前环境是否支持一键登录
     * 注意：一键登录需要蜂窝网络（移动数据），WiFi环境下不支持
     * SDK的checkEnvAvailable是异步方法，实际环境检查会在getLoginToken时由SDK自动完成
     */
    fun checkEnvironment(): Boolean {
        return try {
            // 触发SDK环境检查（异步，结果通过回调返回）
            authHelper?.checkEnvAvailable(PhoneNumberAuthHelper.SERVICE_TYPE_LOGIN)
            // 返回SDK是否已初始化，实际环境检查在getLoginToken时由SDK完成
            isInitialized
        } catch (e: Exception) {
            Log.e(TAG, "checkEnvironment failed: ${e.message}")
            false
        }
    }

    /**
     * 获取登录Token
     * @param activity 当前Activity
     * @param timeout 超时时间（毫秒），默认5000
     * @param onSuccess 成功回调，返回token
     * @param onFailed 失败回调，返回错误码和错误信息
     */
    fun getLoginToken(
        activity: Activity,
        timeout: Int = 5000,
        onSuccess: (String) -> Unit,
        onFailed: (String, String) -> Unit
    ) {
        if (!isInitialized) {
            onFailed("SDK_NOT_INIT", "SDK未初始化")
            return
        }

        val listener = object : TokenResultListener {
            override fun onTokenSuccess(result: String?) {
                Log.d(TAG, "onTokenSuccess: $result")
                if (result == null) {
                    onFailed("EMPTY_RESULT", "返回结果为空")
                    return
                }
                try {
                    val tokenRet = TokenRet.fromJson(result)
                    when (tokenRet.code) {
                        ResultCode.CODE_SUCCESS -> {
                            Log.d(TAG, "获取token成功")
                            onSuccess(tokenRet.token)
                            // 关闭授权页
                            authHelper?.quitLoginPage()
                        }
                        ResultCode.CODE_START_AUTHPAGE_SUCCESS -> {
                            Log.d(TAG, "唤起授权页成功")
                            // 不做处理，等待用户操作
                        }
                        else -> {
                            Log.w(TAG, "Token回调code: ${tokenRet.code}, msg: ${tokenRet.msg}")
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "解析token结果失败: ${e.message}")
                    onFailed("PARSE_ERROR", e.message ?: "解析失败")
                }
            }

            override fun onTokenFailed(result: String?) {
                Log.e(TAG, "onTokenFailed: $result")
                authHelper?.hideLoginLoading()
                try {
                    if (result != null) {
                        val tokenRet = TokenRet.fromJson(result)
                        // 用户取消
                        if (ResultCode.CODE_ERROR_USER_CANCEL == tokenRet.code) {
                            onFailed("USER_CANCEL", "用户取消登录")
                        } else {
                            onFailed(tokenRet.code ?: "UNKNOWN", tokenRet.msg ?: "获取Token失败")
                        }
                    } else {
                        onFailed("EMPTY_RESULT", "返回结果为空")
                    }
                } catch (e: Exception) {
                    onFailed("PARSE_ERROR", e.message ?: "未知错误")
                }
                authHelper?.quitLoginPage()
            }
        }

        authHelper?.setAuthListener(listener)
        authHelper?.getLoginToken(activity, timeout)
    }

    /**
     * 关闭授权页
     */
    fun quitLoginPage() {
        authHelper?.quitLoginPage()
    }

    /**
     * 隐藏加载框
     */
    fun hideLoading() {
        authHelper?.hideLoginLoading()
    }

    // 切换账号的回调
    private var onSwitchAccountCallback: (() -> Unit)? = null

    /**
     * 设置切换账号回调
     */
    fun setOnSwitchAccountListener(callback: () -> Unit) {
        onSwitchAccountCallback = callback
    }

    /**
     * 配置授权页UI样式
     * @param activity 当前Activity
     */
    fun configAuthUI(activity: Activity) {
        val screenWidthDp = activity.resources.displayMetrics.widthPixels /
            activity.resources.displayMetrics.density
        val screenHeightDp = activity.resources.displayMetrics.heightPixels /
            activity.resources.displayMetrics.density

        // 获取状态栏高度
        val statusBarHeight = getStatusBarHeight(activity)
        val statusBarHeightDp = statusBarHeight / activity.resources.displayMetrics.density

        // 计算各元素位置（考虑状态栏）
        val logoTopDp = (statusBarHeightDp + 40).toInt()  // Logo距顶部（状态栏 + 间距）
        val logoSizeDp = 180  // Logo大小
        val numberTopDp = logoTopDp + logoSizeDp + 30  // 手机号距顶部
        val sloganTopDp = numberTopDp + 45  // 运营商文字距顶部
        val loginBtnTopDp = sloganTopDp + 60  // 登录按钮距顶部
        val switchTopDp = loginBtnTopDp + 70  // 切换按钮距顶部

        val config = AuthUIConfig.Builder()
            // 状态栏 - 全屏沉浸式
            .setStatusBarColor(Color.TRANSPARENT)
            .setStatusBarUIFlag(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
            .setLightColor(true)  // 浅色状态栏（深色图标）

            // 顶部导航栏 - 透明背景，显示返回按钮
            .setNavHidden(false)
            .setNavColor(Color.TRANSPARENT)
            .setNavText("")
            .setNavReturnHidden(false)
            .setNavReturnImgDrawable(activity.getDrawable(R.drawable.ic_back))

            // 底部虚拟导航栏 - 透明
            .setBottomNavColor(Color.TRANSPARENT)

            // 背景 - 全屏显示
            .setPageBackgroundDrawable(activity.getDrawable(R.mipmap.login_bg))

            // Logo
            .setLogoImgDrawable(activity.getDrawable(R.drawable.login_logo))
            .setLogoWidth(logoSizeDp)
            .setLogoHeight(logoSizeDp)
            .setLogoOffsetY(logoTopDp)
            .setLogoHidden(false)

            // 手机号（脱敏显示）
            .setNumberColor(Color.parseColor("#000000"))
            .setNumberSize(26)
            .setNumFieldOffsetY(numberTopDp)

            // 运营商品牌（Slogan）- SDK会自动在前面加上运营商名称
            .setSloganTextColor(Color.parseColor("#999999"))
            .setSloganTextSize(13)
            .setSloganOffsetY(sloganTopDp)

            // 登录按钮
            .setLogBtnText("本机号码一键登录")
            .setLogBtnTextColor(Color.WHITE)
            .setLogBtnTextSize(16)
            .setLogBtnBackgroundDrawable(activity.getDrawable(R.drawable.bg_login_button_simple_12))
            .setLogBtnWidth((screenWidthDp - 64).toInt())  // 左右各32dp边距
            .setLogBtnHeight(50)
            .setLogBtnOffsetY(loginBtnTopDp)
            .setLogBtnMarginLeftAndRight(32)

            // 切换账号按钮
            .setSwitchAccText("其他手机号码登录")
            .setSwitchAccTextColor(Color.parseColor("#666666"))
            .setSwitchAccTextSize(14)
            .setSwitchOffsetY(switchTopDp)
            .setSwitchAccHidden(false)

            // 隐私协议
            .setPrivacyBefore("登录即代表同意")
            .setAppPrivacyOne("《用户条款》", AppLinks.USER_TERMS_URL)
            .setAppPrivacyTwo("《隐私协议》", AppLinks.PRIVACY_POLICY_URL)
            .setPrivacyConectTexts(arrayOf("、", "与", ""))  // 运营商协议、用户条款与隐私协议
            .setAppPrivacyColor(Color.parseColor("#999999"), Color.parseColor("#5599FF"))
            .setPrivacyTextSize(12)
            .setPrivacyOffsetY_B(50)  // 距底部50dp（避开底部虚拟导航栏）
            .setCheckboxHidden(false)
            .setUncheckedImgDrawable(activity.getDrawable(R.drawable.ic_privacy_checkbox_unchecked))
            .setCheckedImgDrawable(activity.getDrawable(R.drawable.ic_privacy_checkbox_checked))
            .setPrivacyState(false)  // 默认不勾选

            // 协议页面导航栏
            .setWebNavColor(Color.WHITE)
            .setWebNavTextColor(Color.parseColor("#333333"))
            .setWebNavTextSize(18)

            .create()

        authHelper?.setAuthUIConfig(config)

        // 监听授权页控件点击事件
        authHelper?.setUIClickListener { code, context, jsonString ->
            Log.d(TAG, "UI点击事件: code=$code, json=$jsonString")
            when (code) {
                "700000" -> {
                    // 点击返回按钮
                    authHelper?.quitLoginPage()
                }
                "700001" -> {
                    // 点击切换账号
                    authHelper?.quitLoginPage()
                    onSwitchAccountCallback?.invoke()
                }
                "700002" -> {
                    // 点击登录按钮
                }
                "700003" -> {
                    // 点击勾选框
                }
                "700004" -> {
                    // 点击协议链接
                }
            }
        }
    }

    /**
     * 预取号（加速登录并获取脱敏手机号）
     * @param timeout 超时时间（毫秒），默认5000
     * @param onSuccess 成功回调，返回脱敏手机号
     * @param onFailed 失败回调，返回错误信息
     */
    fun accelerateLogin(
        timeout: Int = 5000,
        onSuccess: (maskedPhone: String) -> Unit,
        onFailed: (String) -> Unit
    ) {
        if (!isInitialized) {
            onFailed("SDK未初始化")
            return
        }

        authHelper?.accelerateLoginPage(timeout, object : PreLoginResultListener {
            override fun onTokenSuccess(result: String?) {
                Log.d(TAG, "预取号成功: $result")
                // result 可能是运营商代码（如 "CUCC"）或 JSON 字符串
                // 先尝试作为运营商代码处理
                if (result != null && !result.startsWith("{")) {
                    // 非 JSON，是运营商代码
                    carrierName = getCarrierName(result)
                    Log.d(TAG, "预取号成功, 运营商: $carrierName")
                    onSuccess("")
                    return
                }

                try {
                    if (result != null) {
                        val tokenRet = TokenRet.fromJson(result)
                        if (tokenRet.code == ResultCode.CODE_SUCCESS) {
                            carrierName = getCarrierFromVendor()
                            Log.d(TAG, "预取号成功, 运营商: $carrierName")
                            onSuccess("")
                        } else {
                            onFailed(tokenRet.msg ?: "预取号失败")
                        }
                    } else {
                        onFailed("返回结果为空")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "解析预取号结果失败: ${e.message}")
                    // 解析失败也视为成功（可能是不支持的格式）
                    carrierName = getCarrierFromVendor()
                    onSuccess("")
                }
            }

            override fun onTokenFailed(vendor: String?, result: String?) {
                Log.e(TAG, "预取号失败: vendor=$vendor, result=$result")
                // 保存运营商信息
                carrierName = getCarrierName(vendor)

                if (result == null || !result.startsWith("{")) {
                    onFailed(result ?: "预取号失败")
                    return
                }

                try {
                    val tokenRet = TokenRet.fromJson(result)
                    onFailed(tokenRet.msg ?: "预取号失败")
                } catch (e: Exception) {
                    onFailed(result)
                }
            }
        })
    }

    /**
     * 从 vendor 获取运营商名称
     */
    private fun getCarrierFromVendor(): String {
        return try {
            val vendor = authHelper?.javaClass?.getMethod("getCurrentCarrierName")?.invoke(authHelper) as? String
            getCarrierName(vendor)
        } catch (e: Exception) {
            "运营商"
        }
    }

    /**
     * 转换运营商名称
     */
    private fun getCarrierName(vendor: String?): String {
        return when (vendor?.uppercase()) {
            "CMCC" -> "中国移动"
            "CUCC" -> "中国联通"
            "CTCC" -> "中国电信"
            else -> "运营商"
        }
    }

    /**
     * 从 token 中提取脱敏手机号（如果有的话）
     */
    private fun extractMaskedPhone(token: String): String? {
        // 尝试从 token 解析手机号
        return null
    }

    /**
     * 格式化脱敏手机号
     */
    private fun formatMaskedPhone(phone: String?): String? {
        if (phone == null || phone.length < 11) return null
        return "${phone.substring(0, 3)}****${phone.substring(7)}"
    }

    /**
     * 获取状态栏高度
     */
    private fun getStatusBarHeight(activity: Activity): Int {
        var result = 0
        val resourceId = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (resourceId > 0) {
            result = activity.resources.getDimensionPixelSize(resourceId)
        }
        return result
    }

    /**
     * 检测是否是鸿蒙系统
     */
    fun isHarmonyOS(): Boolean {
        // 方式1：通过 BuildEx 检测
        try {
            val clazz = Class.forName("com.huawei.system.BuildEx")
            val method = clazz.getMethod("getOsBrand")
            val osBrand = method.invoke(null) as? String
            if (osBrand?.equals("harmony", ignoreCase = true) == true) {
                return true
            }
        } catch (e: Exception) {
            // 忽略
        }

        // 方式2：通过 SystemProperties 检测
        try {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            val harmonyVersion = method.invoke(null, "hw_sc.build.platform.version", "") as? String
            if (!harmonyVersion.isNullOrEmpty()) {
                return true
            }
        } catch (e: Exception) {
            // 忽略
        }

        return false
    }

    /**
     * 检测是否支持一键登录。
     * 不再主动读取电话状态或 SIM 信息，实际环境由运营商 SDK 在拉起授权页时自行判断。
     */
    fun isOneClickLoginSupported(context: Context): Boolean {
        if (isHarmonyOS()) {
            Log.d(TAG, "检测到鸿蒙系统，尝试一键登录")
        }
        return true
    }
}
