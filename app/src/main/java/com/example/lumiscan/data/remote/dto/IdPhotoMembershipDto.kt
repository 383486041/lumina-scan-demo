package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 证件照会员权益相关 DTO
 */
object IdPhotoMembershipDto {

    /**
     * 权益标识枚举
     */
    enum class BenefitKey(val key: String, val displayName: String) {
        HD_EXPORT("hd_export", "高清导出"),
        LAYOUT_EXPORT("layout_export", "排版导出"),
        EXPORT_ALL("export_all", "全部导出"),
        BEAUTY("beauty", "AI美颜"),
        CLOTHES("clothes", "AI换装"),
        RESIZE("resize", "智能裁剪");

        companion object {
            fun fromKey(key: String): BenefitKey? = values().find { it.key == key }
        }
    }

    /**
     * 权益来源
     */
    enum class BenefitSource(val value: String) {
        ENTITLEMENT("entitlement"),     // 直接拥有权益，无需消耗
        MONTHLY_QUOTA("monthly_quota"), // VIP月度配额，使用时自动消耗
        CREDIT("credit"),               // 编辑积分，使用时扣减
        PAYWALL("paywall");             // 需要付费

        companion object {
            fun fromValue(value: String): BenefitSource? = values().find { it.value == value }
        }
    }

    // ===== 会员概况 =====

    /**
     * 证件照会员概况响应
     * GET /id-photo/membership/me
     */
    data class MembershipSummary(
        @SerializedName("isMember")
        val isMember: Boolean,
        @SerializedName("benefitKeys")
        val benefitKeys: List<String>,
        @SerializedName("creditRemaining")
        val creditRemaining: Int,
        @SerializedName("expiresAt")
        val expiresAt: String?,
        @SerializedName("memberships")
        val memberships: List<MembershipItem>,
        @SerializedName("vipSource")
        val vipSource: String?,
        @SerializedName("quotas")
        val quotas: MembershipQuotas?
    ) {
        val isGeneralVip: Boolean get() = vipSource == "general_vip"

        fun hasBenefit(key: BenefitKey): Boolean = benefitKeys.contains(key.key)
    }

    data class MembershipItem(
        @SerializedName("benefitKey")
        val benefitKey: String,
        @SerializedName("expiresAt")
        val expiresAt: String?,
        @SerializedName("sourceOrderId")
        val sourceOrderId: Int?,
        @SerializedName("sourceProductId")
        val sourceProductId: Int?
    )

    data class MembershipQuotas(
        @SerializedName("id_photo_hd")
        val idPhotoHd: QuotaInfo?
    )

    data class QuotaInfo(
        @SerializedName("name")
        val name: String,
        @SerializedName("used")
        val used: Int,
        @SerializedName("limit")
        val limit: Int,
        @SerializedName("remaining")
        val remaining: Int,
        @SerializedName("unlimited")
        val unlimited: Boolean
    ) {
        val displayRemaining: String get() = if (unlimited) "无限" else "$remaining/$limit"
    }

    // ===== 照片权益状态 =====

    /**
     * 照片权益状态响应
     * GET /id-photo/:photoId/benefits
     */
    data class PhotoBenefitState(
        @SerializedName("photoId")
        val photoId: Int,
        @SerializedName("creditRemaining")
        val creditRemaining: Int,
        @SerializedName("benefits")
        val benefits: BenefitsMap
    )

    data class BenefitsMap(
        @SerializedName("hd_export")
        val hdExport: BenefitPayload?,
        @SerializedName("layout_export")
        val layoutExport: BenefitPayload?,
        @SerializedName("export_all")
        val exportAll: BenefitPayload?,
        @SerializedName("beauty")
        val beauty: BenefitPayload?,
        @SerializedName("clothes")
        val clothes: BenefitPayload?,
        @SerializedName("resize")
        val resize: BenefitPayload?
    ) {
        fun get(key: BenefitKey): BenefitPayload? = when (key) {
            BenefitKey.HD_EXPORT -> hdExport
            BenefitKey.LAYOUT_EXPORT -> layoutExport
            BenefitKey.EXPORT_ALL -> exportAll
            BenefitKey.BEAUTY -> beauty
            BenefitKey.CLOTHES -> clothes
            BenefitKey.RESIZE -> resize
        }

        fun toMap(): Map<BenefitKey, BenefitPayload> = buildMap {
            hdExport?.let { put(BenefitKey.HD_EXPORT, it) }
            layoutExport?.let { put(BenefitKey.LAYOUT_EXPORT, it) }
            exportAll?.let { put(BenefitKey.EXPORT_ALL, it) }
            beauty?.let { put(BenefitKey.BEAUTY, it) }
            clothes?.let { put(BenefitKey.CLOTHES, it) }
            resize?.let { put(BenefitKey.RESIZE, it) }
        }
    }

    /**
     * 单个权益状态
     */
    data class BenefitPayload(
        @SerializedName("allowed")
        val allowed: Boolean,
        @SerializedName("source")
        val source: String,
        @SerializedName("recommendedSkuCode")
        val recommendedSkuCode: String?,
        @SerializedName("creditRemaining")
        val creditRemaining: Int,
        @SerializedName("monthlyQuota")
        val monthlyQuota: MonthlyQuota?
    ) {
        val benefitSource: BenefitSource? get() = BenefitSource.fromValue(source)

        val isPaywall: Boolean get() = source == "paywall"
        val isCredit: Boolean get() = source == "credit"
        val isMonthlyQuota: Boolean get() = source == "monthly_quota"
        val isEntitlement: Boolean get() = source == "entitlement"
    }

    data class MonthlyQuota(
        @SerializedName("used")
        val used: Int,
        @SerializedName("limit")
        val limit: Int,
        @SerializedName("remaining")
        val remaining: Int,
        @SerializedName("unlimited")
        val unlimited: Boolean
    ) {
        val displayRemaining: String get() = if (unlimited) "无限" else "$remaining/$limit"
    }

    // ===== 购买方案 =====

    /**
     * 购买方案
     * GET /id-photo/membership/plans
     */
    data class MembershipPlan(
        @SerializedName("id")
        val id: Int,
        @SerializedName("skuCode")
        val skuCode: String,
        @SerializedName("title")
        val title: String,
        @SerializedName("description")
        val description: String,
        @SerializedName("priceCents")
        val priceCents: Int,
        @SerializedName("priceDisplay")
        val priceDisplay: String,
        @SerializedName("planType")
        val planType: String,
        @SerializedName("scopeType")
        val scopeType: String,
        @SerializedName("benefitKeys")
        val benefitKeys: List<String>,
        @SerializedName("creditAmount")
        val creditAmount: Int,
        @SerializedName("period")
        val period: String?,
        @SerializedName("sortOrder")
        val sortOrder: Int,
        @SerializedName("badge")
        val badge: String?,
        @SerializedName("recommended")
        val recommended: Boolean
    )
}
