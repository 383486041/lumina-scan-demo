package com.example.lumiscan.analytics

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.data.local.SessionManager
import com.umeng.analytics.MobclickAgent
import java.util.UUID

/**
 * 埋点服务类 - 封装友盟统计调用
 * 提供类型安全的事件追踪方法和自动公共参数注入
 *
 * 使用方式：
 * ```kotlin
 * // 通用事件追踪
 * AnalyticsService.track(context, "scan.start", mapOf("scan_mode" to "document"))
 *
 * // 计算事件追踪
 * AnalyticsService.trackCount(context, "scan.capture")
 *
 * // 页面追踪
 * AnalyticsService.trackPageEnter(context, "page.home")
 * AnalyticsService.trackPageLeave("page.home")
 * ```
 */
object AnalyticsService {

    private const val TAG = "AnalyticsService"

    // 会话ID，应用启动时生成
    private var sessionId: String = UUID.randomUUID().toString()

    // Debug模式开关
    private val isDebugEnabled: Boolean get() = BuildConfig.DEBUG

    /**
     * 追踪事件 - 通用方法
     * @param context Context
     * @param eventId 事件ID，如 "scan.start"
     * @param params 事件参数
     */
    fun track(context: Context, eventId: String, params: Map<String, Any>? = null) {
        val allParams = buildAllParams(context, params)

        // Debug模式打印日志
        if (isDebugEnabled) {
            Log.d(TAG, "Track Event: $eventId")
            Log.d(TAG, "Params: $allParams")
        }

        // 转换为友盟要求的 Map<String, String>
        val stringParams = allParams.mapValues { (_, value) ->
            when (value) {
                is Boolean -> if (value) "1" else "0"
                is Number -> value.toString()
                else -> value.toString()
            }
        }

        try {
            MobclickAgent.onEvent(context, eventId, stringParams)
        } catch (e: Exception) {
            if (isDebugEnabled) {
                Log.e(TAG, "Failed to track event: $eventId", e)
            }
        }
    }

    /**
     * 追踪计算事件（仅统计次数）
     * @param context Context
     * @param eventId 事件ID
     */
    fun trackCount(context: Context, eventId: String) {
        if (isDebugEnabled) {
            Log.d(TAG, "Track Count Event: $eventId")
        }

        try {
            MobclickAgent.onEvent(context, eventId)
        } catch (e: Exception) {
            if (isDebugEnabled) {
                Log.e(TAG, "Failed to track count event: $eventId", e)
            }
        }
    }

    /**
     * 页面进入追踪
     * @param context Context
     * @param pageId 页面ID，如 "page.home"
     * @param params 额外参数
     */
    fun trackPageEnter(context: Context, pageId: String, params: Map<String, Any>? = null) {
        try {
            MobclickAgent.onPageStart(pageId)
        } catch (e: Exception) {
            if (isDebugEnabled) {
                Log.e(TAG, "Failed to track page enter: $pageId", e)
            }
        }
        track(context, pageId, params)
    }

    /**
     * 页面离开追踪
     * @param pageId 页面ID
     */
    fun trackPageLeave(pageId: String) {
        try {
            MobclickAgent.onPageEnd(pageId)
        } catch (e: Exception) {
            if (isDebugEnabled) {
                Log.e(TAG, "Failed to track page leave: $pageId", e)
            }
        }
    }

    /**
     * 重置会话ID（应用重新启动时调用）
     */
    fun resetSession() {
        sessionId = UUID.randomUUID().toString()
        if (isDebugEnabled) {
            Log.d(TAG, "Session reset: $sessionId")
        }
    }

    /**
     * 获取当前会话ID
     */
    fun getSessionId(): String = sessionId

    /**
     * 构建完整参数（公共参数 + 事件参数）
     */
    private fun buildAllParams(context: Context, eventParams: Map<String, Any>?): Map<String, Any> {
        val commonParams = buildCommonParams(context)
        return if (eventParams != null) {
            commonParams + eventParams
        } else {
            commonParams
        }
    }

    /**
     * 构建公共参数
     */
    private fun buildCommonParams(context: Context): Map<String, Any> {
        val userId = try {
            SessionManager.getUserId(context).takeIf { it > 0 }?.toString() ?: ""
        } catch (e: Exception) {
            ""
        }

        val isLoggedIn = try {
            SessionManager.isLoggedIn(context)
        } catch (e: Exception) {
            false
        }

        val isVip = try {
            SessionManager.isVip(context)
        } catch (e: Exception) {
            false
        }

        val vipLevel = try {
            SessionManager.getUserVipLevel(context)
        } catch (e: Exception) {
            0
        }

        return mapOf(
            "user_id" to userId,
            "is_logged_in" to isLoggedIn,
            "is_vip" to isVip,
            "vip_level" to mapVipLevel(vipLevel),
            "app_version" to BuildConfig.VERSION_NAME,
            "os_version" to "Android ${Build.VERSION.RELEASE}",
            "device_model" to Build.MODEL,
            "session_id" to sessionId,
            "timestamp" to System.currentTimeMillis()
        )
    }

    /**
     * 映射VIP等级到字符串
     * 0 -> free
     * 1 -> monthly (月度VIP)
     * 2 -> yearly (年度VIP)
     * 3 -> lifetime (永久VIP)
     */
    private fun mapVipLevel(level: Int): String {
        return when (level) {
            0 -> "free"
            1 -> "monthly"
            2 -> "yearly"
            3 -> "lifetime"
            else -> "free"
        }
    }
}
