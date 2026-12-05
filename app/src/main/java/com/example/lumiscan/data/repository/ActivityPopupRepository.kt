package com.example.lumiscan.data.repository

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ActivityPopupDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 活动弹窗 Repository
 * 负责获取弹窗数据以及展示频率控制。
 * targetUser 过滤已由服务端完成，客户端仅处理 showFrequency 的本地去重。
 */
class ActivityPopupRepository(private val context: Context) {

    companion object {
        private const val TAG = "ActivityPopupRepo"
        const val POSITION_HOME = "home"
        const val POSITION_SHARE = "share"
        private const val MAX_FETCH_ATTEMPTS = 3
        private const val RETRY_DELAY_MS = 1200L
        private const val PREFS_NAME = "activity_popup_prefs"
        private const val SHOWN_MARK = "1"
        private const val KEY_SHOWN_PREFIX = "popup_shown_"
        private const val LEGACY_KEY_SHOWN_ONCE_PREFIX = "popup_shown_once_"
        private const val LEGACY_KEY_SHOWN_DAY_PREFIX = "popup_shown_day_"
    }

    private val api = RetrofitClient.getInstance().getActivityPopupApi()
    private val gson by lazy { Gson() }
    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * 获取指定位置需要展示的弹窗列表（服务端已过滤 targetUser，客户端仅过滤 showFrequency）
     */
    suspend fun getPopupsToShow(
        position: String = POSITION_HOME
    ): List<ActivityPopupDto.PopupItem> = withContext(Dispatchers.IO) {
        val authorization = buildAuthorization()
        repeat(MAX_FETCH_ATTEMPTS) { attemptIndex ->
            val attempt = attemptIndex + 1
            try {
                Log.d(
                    "yyy",
                    "yyy ActivityPopup/repo request: position=$position, osType=android, hasAuthorization=${authorization != null}, attempt=$attempt"
                )
                val response = api.getActivityPopups(
                    position = position,
                    osType = "android",
                    authorization = authorization
                )
                if (response.isSuccessful) {
                    val responseBody = response.body()
                    Log.d(
                        TAG,
                        "ActivityPopupApi/full success: attempt=$attempt, httpCode=${response.code()}, body=${gson.toJson(responseBody)}"
                    )
                    val popups = responseBody?.data?.list ?: emptyList()
                    Log.d(
                        TAG,
                        "获取到 ${popups.size} 个弹窗, position=$position, hasAuthorization=${authorization != null}"
                    )
                    Log.d(
                        "yyy",
                        "yyy ActivityPopup/repo raw: position=$position, osType=android, httpCode=${response.code()}, total=${popups.size}, hasAuthorization=${authorization != null}"
                    )
                    popups.forEachIndexed { index, popup ->
                        Log.d(
                            "yyy",
                            "yyy popup[$index]: id=${popup.id}, title=${popup.title}, " +
                                "position=${popup.position}, targetUser=${popup.targetUser}, " +
                                "showFrequency=${popup.showFrequency}, linkType=${popup.linkType}"
                        )
                    }
                    popups.forEachIndexed { index, popup ->
                        if (popup.linkType == "pay_with_agreement" || popup.linkType == "pay_without_agreement") {
                            Log.d(TAG, "PopupPayTrace/repo[$index]: ${popup.paymentTraceSummary()}")
                            if (popup.hasSuspiciousEmptyPaymentConfigOverride()) {
                                Log.w(TAG, "PopupPayTrace/repo suspicious: 空 paymentConfig 覆盖了 actionConfig, popupId=${popup.id}")
                            }
                        }
                    }
                    val filteredPopups = popups.filter { shouldShow(it) }
                    Log.d(
                        TAG,
                        "获取弹窗过滤完成: position=$position, total=${popups.size}, filtered=${filteredPopups.size}"
                    )
                    Log.d(
                        "yyy",
                        "yyy ActivityPopup/repo filtered: position=$position, total=${popups.size}, filtered=${filteredPopups.size}"
                    )
                    return@withContext filteredPopups
                }

                val errorBody = runCatching { response.errorBody()?.string() }.getOrNull()
                Log.w(
                    TAG,
                    "ActivityPopupApi/full failure: attempt=$attempt, position=$position, httpCode=${response.code()}, message=${response.message()}, errorBody=$errorBody"
                )
                if (attempt < MAX_FETCH_ATTEMPTS && shouldRetry(response.code())) {
                    Log.w(TAG, "获取弹窗失败，准备重试: position=$position, attempt=$attempt")
                    delay(RETRY_DELAY_MS)
                } else {
                    Log.w(TAG, "获取弹窗失败: position=$position, ${response.code()} ${response.message()}")
                    return@withContext emptyList()
                }
            } catch (e: Exception) {
                Log.e(TAG, "获取弹窗异常: position=$position, attempt=$attempt", e)
                if (attempt < MAX_FETCH_ATTEMPTS) {
                    delay(RETRY_DELAY_MS)
                } else {
                    return@withContext emptyList()
                }
            }
        }

        emptyList()
    }

    /**
     * 判断弹窗是否应该展示
     */
    private fun shouldShow(popup: ActivityPopupDto.PopupItem): Boolean {
        // 服务端已完成用户过滤，客户端只处理展示频率
        if (!matchFrequency(popup.id, popup.showFrequency)) {
            Log.d(TAG, "弹窗 ${popup.id} 不满足展示频率: ${popup.showFrequency}")
            Log.d(
                "yyy",
                "yyy ActivityPopup/repo filtered_out: popupId=${popup.id}, reason=showFrequency, showFrequency=${popup.showFrequency}"
            )
            return false
        }

        return true
    }

    /**
     * 判断弹窗是否满足展示频率
     */
    private fun matchFrequency(popupId: Long, frequency: String): Boolean {
        return when (frequency) {
            "every_time" -> true
            "once" -> {
                val hasShown = hasShownOnce(popupId)
                Log.d("yyy", "yyy ActivityPopup/repo frequency: popupId=$popupId, frequency=$frequency, hasShownOnce=$hasShown")
                !hasShown
            }
            "once_per_day" -> {
                val hasShown = hasShownToday(popupId)
                Log.d("yyy", "yyy ActivityPopup/repo frequency: popupId=$popupId, frequency=$frequency, hasShownToday=$hasShown")
                !hasShown
            }
            else -> true
        }
    }

    /**
     * 记录弹窗已展示
     */
    fun recordShown(popup: ActivityPopupDto.PopupItem) {
        val editor = prefs.edit()
        when (popup.showFrequency) {
            "once" -> {
                editor.putString(buildShownOnceKey(popup.id), SHOWN_MARK)
            }
            "once_per_day" -> {
                editor.putString(buildShownDayKey(popup.id, todayDateString()), SHOWN_MARK)
            }
        }
        editor.apply()
        Log.d(TAG, "记录弹窗 ${popup.id} 已展示, frequency=${popup.showFrequency}")
    }

    private fun hasShownOnce(popupId: Long): Boolean {
        return prefs.contains(buildShownOnceKey(popupId)) ||
            prefs.contains("${LEGACY_KEY_SHOWN_ONCE_PREFIX}$popupId")
    }

    private fun hasShownToday(popupId: Long): Boolean {
        val today = todayDateString()
        if (prefs.contains(buildShownDayKey(popupId, today))) {
            return true
        }

        val legacyLastShownDate = prefs.getString("${LEGACY_KEY_SHOWN_DAY_PREFIX}$popupId", null)
        return legacyLastShownDate == today
    }

    private fun todayDateString(): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
        return sdf.format(java.util.Date())
    }

    private fun shouldRetry(httpCode: Int): Boolean {
        return httpCode in 500..599 || httpCode == 408 || httpCode == 429
    }

    private fun buildAuthorization(): String? {
        val token = SessionManager.token(context)?.takeIf { it.isNotBlank() } ?: return null
        return "Bearer $token"
    }

    private fun buildShownOnceKey(popupId: Long): String {
        return "$KEY_SHOWN_PREFIX$popupId"
    }

    private fun buildShownDayKey(popupId: Long, date: String): String {
        return "${KEY_SHOWN_PREFIX}${popupId}_$date"
    }
}
