package com.example.lumiscan.data.repository

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.IdPhotoMembershipDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 证件照会员权益仓库
 * 管理证件照权益状态的获取与缓存
 */
class IdPhotoMembershipRepository private constructor(private val context: Context) {

    companion object {
        private const val TAG = "IdPhotoMembershipRepo"
        private const val CACHE_EXPIRE_TIME = 5 * 60 * 1000L // 5分钟

        @Volatile
        private var instance: IdPhotoMembershipRepository? = null

        fun getInstance(context: Context): IdPhotoMembershipRepository {
            return instance ?: synchronized(this) {
                instance ?: IdPhotoMembershipRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val idPhotoApi by lazy { RetrofitClient.getInstance().idPhotoApi }

    // 缓存
    private var cachedSummary: IdPhotoMembershipDto.MembershipSummary? = null
    private var summaryFetchTime = 0L
    private val cachedBenefits = mutableMapOf<Int, IdPhotoMembershipDto.PhotoBenefitState>()
    private var benefitsFetchTime = mutableMapOf<Int, Long>()

    /**
     * 获取会员概况
     * @param forceRefresh 强制刷新
     */
    suspend fun getMembershipSummary(forceRefresh: Boolean = false): Result<IdPhotoMembershipDto.MembershipSummary> = withContext(Dispatchers.IO) {
        if (!forceRefresh && cachedSummary != null && isCacheValid(summaryFetchTime)) {
            return@withContext Result.success(cachedSummary!!)
        }

        val token = SessionManager.token(appContext)
        if (token.isNullOrBlank()) {
            return@withContext Result.failure(Exception("用户未登录"))
        }

        try {
            val response = idPhotoApi.getMembershipSummary("Bearer $token")
            if (response.isSuccessful && response.body()?.code == 0) {
                val summary = response.body()?.data
                if (summary != null) {
                    cachedSummary = summary
                    summaryFetchTime = System.currentTimeMillis()
                    Log.d(TAG, "会员概况获取成功: isMember=${summary.isMember}, benefits=${summary.benefitKeys}")
                    Result.success(summary)
                } else {
                    Result.failure(Exception("会员数据为空"))
                }
            } else {
                Log.e(TAG, "获取会员概况失败: ${response.code()} - ${response.body()?.message}")
                cachedSummary?.let { return@withContext Result.success(it) }
                Result.failure(Exception(response.body()?.message ?: "获取会员概况失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取会员概况网络异常", e)
            cachedSummary?.let { return@withContext Result.success(it) }
            Result.failure(e)
        }
    }

    /**
     * 获取特定照片的权益状态
     * @param photoId 照片ID
     * @param forceRefresh 强制刷新
     */
    suspend fun getPhotoBenefits(photoId: Int, forceRefresh: Boolean = false): Result<IdPhotoMembershipDto.PhotoBenefitState> = withContext(Dispatchers.IO) {
        if (!forceRefresh && cachedBenefits.containsKey(photoId) && isCacheValid(benefitsFetchTime[photoId] ?: 0L)) {
            return@withContext Result.success(cachedBenefits[photoId]!!)
        }

        val token = SessionManager.token(appContext)
        if (token.isNullOrBlank()) {
            return@withContext Result.failure(Exception("用户未登录"))
        }

        try {
            val response = idPhotoApi.getPhotoBenefits("Bearer $token", photoId)
            if (response.isSuccessful && response.body()?.code == 0) {
                val state = response.body()?.data
                if (state != null) {
                    cachedBenefits[photoId] = state
                    benefitsFetchTime[photoId] = System.currentTimeMillis()
                    Log.d(TAG, "照片权益获取成功: photoId=$photoId, credits=${state.creditRemaining}")
                    Result.success(state)
                } else {
                    Result.failure(Exception("权益数据为空"))
                }
            } else {
                Log.e(TAG, "获取照片权益失败: ${response.code()} - ${response.body()?.message}")
                cachedBenefits[photoId]?.let { return@withContext Result.success(it) }
                Result.failure(Exception(response.body()?.message ?: "获取照片权益失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "获取照片权益网络异常", e)
            cachedBenefits[photoId]?.let { return@withContext Result.success(it) }
            Result.failure(e)
        }
    }

    /**
     * 检查特定照片的某个权益是否可用
     * @return BenefitPayload 权益状态详情，null 表示获取失败
     */
    suspend fun checkBenefit(photoId: Int, benefitKey: IdPhotoMembershipDto.BenefitKey): IdPhotoMembershipDto.BenefitPayload? {
        val result = getPhotoBenefits(photoId, forceRefresh = true)
        return result.getOrNull()?.benefits?.get(benefitKey)
    }

    /**
     * 获取缓存的会员概况
     */
    fun getCachedSummary(): IdPhotoMembershipDto.MembershipSummary? = cachedSummary

    /**
     * 获取缓存的照片权益
     */
    fun getCachedBenefits(photoId: Int): IdPhotoMembershipDto.PhotoBenefitState? = cachedBenefits[photoId]

    /**
     * 清除缓存（登出时调用）
     */
    fun clearCache() {
        cachedSummary = null
        summaryFetchTime = 0L
        cachedBenefits.clear()
        benefitsFetchTime.clear()
        Log.d(TAG, "会员权益缓存已清除")
    }

    /**
     * 刷新特定照片的权益缓存（操作后调用）
     */
    fun invalidateBenefitCache(photoId: Int) {
        cachedBenefits.remove(photoId)
        benefitsFetchTime.remove(photoId)
    }

    /**
     * 刷新会员概况缓存
     */
    fun invalidateSummaryCache() {
        cachedSummary = null
        summaryFetchTime = 0L
    }

    private fun isCacheValid(fetchTime: Long): Boolean {
        return System.currentTimeMillis() - fetchTime < CACHE_EXPIRE_TIME
    }
}
