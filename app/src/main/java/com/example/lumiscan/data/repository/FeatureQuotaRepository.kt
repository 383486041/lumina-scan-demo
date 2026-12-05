package com.example.lumiscan.data.repository

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureQuota
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 功能配额仓库
 * 管理功能配额的缓存和网络请求
 */
class FeatureQuotaRepository private constructor(private val context: Context) {

    companion object {
        private const val TAG = "FeatureQuotaRepository"
        private const val CACHE_EXPIRE_TIME = 5 * 60 * 1000L // 5分钟缓存过期

        @Volatile
        private var instance: FeatureQuotaRepository? = null

        fun getInstance(context: Context): FeatureQuotaRepository {
            return instance ?: synchronized(this) {
                instance ?: FeatureQuotaRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val quotaApi by lazy { RetrofitClient.getInstance().featureQuotaApi }

    // 内存缓存
    private val cachedQuotas = ConcurrentHashMap<FeatureKey, FeatureQuota>()
    private var lastFetchTime = 0L

    /**
     * 获取所有配额（启动/登录时调用）
     */
    suspend fun fetchAllQuotas(): Result<Map<FeatureKey, FeatureQuota>> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(appContext)
        if (token.isNullOrBlank()) {
            Log.d(TAG, "用户未登录，跳过配额获取")
            return@withContext Result.failure(Exception("用户未登录"))
        }

        try {
            val response = quotaApi.getAllQuotas("Bearer $token")
            if (response.isSuccessful && response.body()?.code == 0) {
                val quotasMap = response.body()?.data?.toMap() ?: emptyMap()
                cachedQuotas.clear()
                cachedQuotas.putAll(quotasMap)
                lastFetchTime = System.currentTimeMillis()
                Log.d(TAG, "配额缓存已更新: ${quotasMap.keys}")
                Result.success(quotasMap)
            } else {
                Log.e(TAG, "获取配额失败: ${response.code()} - ${response.body()?.message}")
                Result.failure(Exception(response.body()?.message ?: "获取配额失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取配额网络异常", e)
            Result.failure(e)
        }
    }

    /**
     * 检查单个功能配额
     * @param featureKey 功能标识
     * @param forceRefresh 是否强制刷新（不使用缓存）
     */
    suspend fun checkQuota(featureKey: FeatureKey, forceRefresh: Boolean = false): Result<FeatureQuota> = withContext(Dispatchers.IO) {
        // 1. 如果不强制刷新且缓存有效，返回缓存
        if (!forceRefresh && isCacheValid()) {
            cachedQuotas[featureKey]?.let {
                Log.d(TAG, "使用缓存配额: $featureKey -> allowed=${it.allowed}")
                return@withContext Result.success(it)
            }
        }

        // 2. 请求 API
        val token = SessionManager.token(appContext)
        if (token.isNullOrBlank()) {
            // 未登录时，返回默认允许（将在业务层处理登录引导）
            return@withContext Result.success(createDefaultQuota(featureKey))
        }

        try {
            val response = quotaApi.checkQuota("Bearer $token", featureKey.key)
            if (response.isSuccessful && response.body()?.code == 0) {
                val quota = response.body()?.data?.toFeatureQuota()
                if (quota != null) {
                    cachedQuotas[featureKey] = quota
                    Log.d(TAG, "配额检查成功: $featureKey -> allowed=${quota.allowed}, remaining=${quota.remaining}")
                    Result.success(quota)
                } else {
                    Result.failure(Exception("配额数据为空"))
                }
            } else {
                Log.e(TAG, "配额检查失败: ${response.code()} - ${response.body()?.message}")
                // 返回缓存或默认值
                val fallback = cachedQuotas[featureKey] ?: createDefaultQuota(featureKey)
                Result.success(fallback)
            }
        } catch (e: Exception) {
            Log.e(TAG, "配额检查网络异常", e)
            // 网络异常时返回缓存或默认允许
            val fallback = cachedQuotas[featureKey] ?: createDefaultQuota(featureKey)
            Result.success(fallback)
        }
    }

    /**
     * 消耗配额（功能执行成功后调用）
     * 采用 fire-and-forget 模式，不阻塞主流程
     */
    suspend fun consumeQuota(featureKey: FeatureKey, count: Int = 1): Result<FeatureQuota> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(appContext)
        if (token.isNullOrBlank()) {
            Log.d(TAG, "用户未登录，跳过配额消耗")
            return@withContext Result.failure(Exception("用户未登录"))
        }

        try {
            val request = FeatureQuotaDto.ConsumeQuotaRequest(count)
            val response = quotaApi.consumeQuota("Bearer $token", featureKey.key, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val quota = response.body()?.data?.toFeatureQuota()
                if (quota != null) {
                    cachedQuotas[featureKey] = quota
                    Log.d(TAG, "配额消耗成功: $featureKey, remaining=${quota.remaining}")
                    Result.success(quota)
                } else {
                    Result.failure(Exception("消耗结果为空"))
                }
            } else {
                Log.e(TAG, "配额消耗失败: ${response.code()} - ${response.body()?.message}")
                Result.failure(Exception(response.body()?.message ?: "配额消耗失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "配额消耗网络异常", e)
            Result.failure(e)
        }
    }

    /**
     * 批量检查多个功能配额
     * @param featureKeys 功能标识列表
     */
    suspend fun batchCheckQuotas(featureKeys: List<FeatureKey>): Result<Map<FeatureKey, FeatureQuota>> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(appContext)
        if (token.isNullOrBlank()) {
            return@withContext Result.failure(Exception("用户未登录"))
        }

        try {
            val request = FeatureQuotaDto.BatchCheckRequest(featureKeys.map { it.key })
            val response = quotaApi.batchCheckQuotas("Bearer $token", request)
            if (response.isSuccessful && response.body()?.code == 0) {
                val quotasMap = response.body()?.data?.toMap() ?: emptyMap()
                cachedQuotas.putAll(quotasMap)
                lastFetchTime = System.currentTimeMillis()
                Result.success(quotasMap)
            } else {
                Result.failure(Exception(response.body()?.message ?: "批量检查配额失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "批量检查配额网络异常", e)
            Result.failure(e)
        }
    }

    /**
     * 获取本月使用统计
     */
    suspend fun getMonthlyStats(): Result<FeatureQuotaDto.MonthlyStatsResponse> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(appContext)
        if (token.isNullOrBlank()) {
            return@withContext Result.failure(Exception("用户未登录"))
        }

        try {
            val response = quotaApi.getMonthlyStats("Bearer $token")
            if (response.isSuccessful && response.body()?.code == 0) {
                val stats = response.body()?.data
                if (stats != null) {
                    Result.success(stats)
                } else {
                    Result.failure(Exception("统计数据为空"))
                }
            } else {
                Result.failure(Exception(response.body()?.message ?: "获取月度统计失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取月度统计网络异常", e)
            Result.failure(e)
        }
    }

    /**
     * 获取缓存的配额（同步方法，用于 UI 展示）
     */
    fun getCachedQuota(featureKey: FeatureKey): FeatureQuota? {
        return cachedQuotas[featureKey]
    }

    /**
     * 获取所有缓存的配额
     */
    fun getAllCachedQuotas(): Map<FeatureKey, FeatureQuota> {
        return cachedQuotas.toMap()
    }

    /**
     * 清除缓存（登出时调用）
     */
    fun clearCache() {
        cachedQuotas.clear()
        lastFetchTime = 0L
        Log.d(TAG, "配额缓存已清除")
    }

    private fun isCacheValid(): Boolean {
        return System.currentTimeMillis() - lastFetchTime < CACHE_EXPIRE_TIME
    }

    private fun createDefaultQuota(featureKey: FeatureKey): FeatureQuota {
        return FeatureQuota(
            name = featureKey.displayName,
            allowed = true, // 默认允许，让业务流程继续
            used = 0,
            limit = -1,
            remaining = -1,
            unlimited = true,
            vipLevel = 0
        )
    }
}
