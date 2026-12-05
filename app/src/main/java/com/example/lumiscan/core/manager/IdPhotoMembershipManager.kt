package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.dto.IdPhotoMembershipDto
import com.example.lumiscan.data.repository.IdPhotoMembershipRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 证件照会员权益管理器
 * 提供便捷的权益检查方法，对齐 iOS 端和后端逻辑
 *
 * ## 权益来源优先级
 * 1. entitlement — 直接拥有（通用VIP自动享有全部 / 单独购买），无需消耗
 * 2. monthly_quota — VIP月度配额（hd_export/layout_export/export_all 共享 id_photo_hd 配额）
 * 3. credit — 编辑积分（仅 beauty/clothes/resize），使用时扣减
 * 4. paywall — 需要付费
 */
object IdPhotoMembershipManager {
    private const val TAG = "IdPhotoMembershipMgr"

    /**
     * 检查照片权益并执行操作
     * @param context 上下文
     * @param photoId 照片ID
     * @param benefitKey 权益标识
     * @param onAllowed 权益允许时的回调，参数为权益详情
     * @param onPaywall 需要付费时的回调，参数为推荐购买方案 skuCode
     * @param onCreditConfirm 需要消耗积分时的回调（仅 beauty/clothes/resize），参数为剩余积分数
     */
    suspend fun checkAndExecute(
        context: Context,
        photoId: Int,
        benefitKey: IdPhotoMembershipDto.BenefitKey,
        onAllowed: suspend (IdPhotoMembershipDto.BenefitPayload) -> Unit,
        onPaywall: ((skuCode: String?) -> Unit)? = null,
        onCreditConfirm: ((creditRemaining: Int) -> Unit)? = null
    ) {
        // VIP 用户直接放行（后端会自动处理月度配额消耗）
        if (SessionManager.isVip(context)) {
            Log.d(TAG, "VIP用户，直接放行: $benefitKey")
            val defaultPayload = IdPhotoMembershipDto.BenefitPayload(
                allowed = true,
                source = "entitlement",
                recommendedSkuCode = null,
                creditRemaining = 0,
                monthlyQuota = null
            )
            onAllowed(defaultPayload)
            return
        }

        val repository = IdPhotoMembershipRepository.getInstance(context)
        val benefit = repository.checkBenefit(photoId, benefitKey)

        if (benefit == null) {
            Log.e(TAG, "获取权益状态失败: photoId=$photoId, benefitKey=$benefitKey, 默认放行")
            val fallback = IdPhotoMembershipDto.BenefitPayload(
                allowed = true,
                source = "entitlement",
                recommendedSkuCode = null,
                creditRemaining = 0,
                monthlyQuota = null
            )
            onAllowed(fallback)
            return
        }

        when {
            benefit.allowed && benefit.isEntitlement -> {
                Log.d(TAG, "权益放行(entitlement): $benefitKey")
                onAllowed(benefit)
            }
            benefit.allowed && benefit.isMonthlyQuota -> {
                Log.d(TAG, "权益放行(monthly_quota): $benefitKey, remaining=${benefit.monthlyQuota?.remaining}")
                onAllowed(benefit)
            }
            benefit.allowed && benefit.isCredit -> {
                Log.d(TAG, "权益需积分确认(credit): $benefitKey, credits=${benefit.creditRemaining}")
                if (onCreditConfirm != null) {
                    onCreditConfirm(benefit.creditRemaining)
                } else {
                    onAllowed(benefit)
                }
            }
            else -> {
                Log.d(TAG, "权益需付费(paywall): $benefitKey, sku=${benefit.recommendedSkuCode}")
                onPaywall?.invoke(benefit.recommendedSkuCode)
            }
        }
    }

    /**
     * 获取会员概况（用于显示会员状态卡片等）
     */
    suspend fun getMembershipSummary(context: Context, forceRefresh: Boolean = false): IdPhotoMembershipDto.MembershipSummary? {
        return IdPhotoMembershipRepository.getInstance(context)
            .getMembershipSummary(forceRefresh)
            .getOrNull()
    }

    /**
     * 获取照片的所有权益状态
     */
    suspend fun getPhotoBenefits(context: Context, photoId: Int, forceRefresh: Boolean = false): IdPhotoMembershipDto.PhotoBenefitState? {
        return IdPhotoMembershipRepository.getInstance(context)
            .getPhotoBenefits(photoId, forceRefresh)
            .getOrNull()
    }

    /**
     * 操作成功后刷新权益缓存（如导出后、美颜后）
     */
    fun refreshAfterConsume(context: Context, photoId: Int) {
        val repository = IdPhotoMembershipRepository.getInstance(context)
        repository.invalidateBenefitCache(photoId)
        repository.invalidateSummaryCache()
        CoroutineScope(Dispatchers.IO).launch {
            repository.getPhotoBenefits(photoId, forceRefresh = true)
            repository.getMembershipSummary(forceRefresh = true)
        }
    }

    /**
     * 清除缓存（登出时调用）
     */
    fun clearCache(context: Context) {
        IdPhotoMembershipRepository.getInstance(context).clearCache()
    }
}
