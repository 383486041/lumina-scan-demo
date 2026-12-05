package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.fragment.app.FragmentManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureQuota
import com.example.lumiscan.data.repository.FeatureQuotaRepository
import com.example.lumiscan.ui.dialog.VipUpgradeDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 功能配额管理器
 * 提供便捷的配额检查和消耗方法
 */
object FeatureQuotaManager {
    private const val TAG = "FeatureQuotaManager"

    /**
     * 检查配额并执行操作
     * @param context 上下文
     * @param featureKey 功能标识
     * @param fragmentManager 用于显示弹窗
     * @param onAllowed 配额允许时的回调
     * @param onDenied 配额不足时的回调（可选，默认显示弹窗）
     */
    suspend fun checkAndExecute(
        context: Context,
        featureKey: FeatureKey,
        fragmentManager: FragmentManager?,
        onAllowed: suspend () -> Unit,
        onDenied: ((FeatureQuota) -> Unit)? = null
    ) {
        if (SessionManager.isVip(context)) {
            Log.d(TAG, "VIP用户，跳过付费拦截: $featureKey")
            onAllowed()
            return
        }

        Log.d(TAG, "非VIP用户，直接提示付费: $featureKey")
        val paywallQuota = createPaywallQuota(featureKey)
        if (onDenied != null) {
            onDenied(paywallQuota)
        } else {
            fragmentManager?.let { fm ->
                VipUpgradeDialog.newInstance().show(fm, VipUpgradeDialog.TAG)
            }
        }
    }

    /**
     * 消耗配额（异步，fire-and-forget）
     * 在功能执行成功后调用
     */
    fun consumeAsync(
        context: Context,
        featureKey: FeatureKey,
        count: Int = 1,
        showToast: Boolean = false,
        onExhausted: ((FeatureQuota) -> Unit)? = null
    ) {
        if (!SessionManager.isVip(context)) {
            Log.d(TAG, "非VIP用户已改为付费拦截，跳过配额消耗: $featureKey")
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            val repository = FeatureQuotaRepository.getInstance(context)
            repository.consumeQuota(featureKey, count)
                .onSuccess { quota ->
                    Log.d(TAG, "配额消耗成功: $featureKey")
                    if (showToast) {
                        kotlinx.coroutines.withContext(Dispatchers.Main) {
                            val message = "${quota.name}剩余${quota.displayRemaining}次"
                            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (!quota.unlimited && quota.remaining <= 0) {
                        onExhausted?.let { callback ->
                            kotlinx.coroutines.withContext(Dispatchers.Main) {
                                callback(quota)
                            }
                        }
                    }
                }
                .onFailure { Log.w(TAG, "配额消耗失败: $featureKey, ${it.message}") }
        }
    }

    /**
     * 刷新所有配额（登录/启动时调用）
     */
    fun refreshAllQuotasAsync(context: Context) {
        // 未登录用户不刷新
        if (!SessionManager.isLoggedIn(context)) {
            Log.d(TAG, "用户未登录，跳过配额刷新")
            return
        }

        if (!SessionManager.isVip(context)) {
            Log.d(TAG, "非VIP用户不再加载免费配额，清除本地缓存")
            FeatureQuotaRepository.getInstance(context).clearCache()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            val repository = FeatureQuotaRepository.getInstance(context)
            repository.fetchAllQuotas()
                .onSuccess { Log.d(TAG, "配额刷新成功: ${it.keys}") }
                .onFailure { Log.w(TAG, "配额刷新失败: ${it.message}") }
        }
    }

    /**
     * 清除配额缓存（登出时调用）
     */
    fun clearCache(context: Context) {
        FeatureQuotaRepository.getInstance(context).clearCache()
    }

    /**
     * 获取缓存的配额（用于 UI 展示）
     */
    fun getCachedQuota(context: Context, featureKey: FeatureKey): FeatureQuota? {
        if (!SessionManager.isVip(context)) {
            return null
        }
        return FeatureQuotaRepository.getInstance(context).getCachedQuota(featureKey)
    }

    /**
     * 获取所有缓存的配额
     */
    fun getAllCachedQuotas(context: Context): Map<FeatureKey, FeatureQuota> {
        if (!SessionManager.isVip(context)) {
            return emptyMap()
        }
        return FeatureQuotaRepository.getInstance(context).getAllCachedQuotas()
    }

    /**
     * 批量检查多个功能配额
     */
    suspend fun batchCheckQuotas(
        context: Context,
        featureKeys: List<FeatureKey>
    ): Result<Map<FeatureKey, FeatureQuota>> {
        if (!SessionManager.isVip(context)) {
            return Result.success(emptyMap())
        }
        return FeatureQuotaRepository.getInstance(context).batchCheckQuotas(featureKeys)
    }

    /**
     * 获取本月使用统计
     */
    suspend fun getMonthlyStats(context: Context): Result<com.example.lumiscan.data.remote.dto.FeatureQuotaDto.MonthlyStatsResponse> {
        if (!SessionManager.isVip(context)) {
            return Result.failure(IllegalStateException("非VIP用户无配额统计"))
        }
        return FeatureQuotaRepository.getInstance(context).getMonthlyStats()
    }

    private fun createPaywallQuota(featureKey: FeatureKey): FeatureQuota {
        return FeatureQuota(
            name = featureKey.displayName,
            allowed = false,
            used = 0,
            limit = 0,
            remaining = 0,
            unlimited = false,
            vipLevel = 0
        )
    }
}
