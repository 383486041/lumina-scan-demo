package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 订阅与支付相关数据模型
 * 对应 API 文档的 11. 订阅与支付 模块
 */
object SubscriptionDto {

    const val DEFAULT_RENEWAL_DESCRIPTION = "到期后不会自动续费，需手动续订"
    private const val ANDROID_MONTH_FIRST_8 = "android_month_first_8"
    private const val ANDROID_MONTH_COMMON = "android_month_common"

    private fun normalizePeriod(raw: String?): String {
        val value = raw?.trim()?.lowercase().orEmpty()
        return when (value) {
            "monthly", "month", "1m", "p1m" -> "month"
            "quarterly", "quarter", "3m", "p3m" -> "quarter"
            "yearly", "year", "12m", "1y", "p1y", "p12m" -> "year"
            else -> value
        }
    }

    /**
     * 产品信息
     * 匹配服务器实际返回的数据结构
     */
    data class Product(
        val id: Int,
        @SerializedName(value = "storekitProductId", alternate = ["productId"])
        val productId: String,
        val osType: String? = null,
        val groupId: String? = null,
        val productType: String? = null,
        var period: String, // "month"/"quarter"/"year" (server may return monthly/quarterly/yearly)
        val level: String? = null, // 改为String因为API可能返回"standard"等字符串
        val sortOrder: Int? = null,
        @SerializedName(value = "basePriceCents", alternate = ["priceCents"])
        val priceCents: Int,
        val currency: String? = null,
        @SerializedName(value = "basePriceDisplay", alternate = ["priceDisplay"])
        val priceDisplay: String,
        val originalPriceCents: Int? = null,
        val originalPriceDisplay: String? = null,
        val userPurchaseCount: Int? = null,
        val offers: List<Offer>? = null,
        @SerializedName(value = "marketingTitle", alternate = ["name"])
        val name: String,
        val marketingSubtitle: String? = null,
        val marketingBadge: String? = null,
        val marketingTagline: String? = null,
        val metadata: Map<String, Any>? = null,
        val isNonRenewing: Boolean? = null,
        val renewalInfo: RenewalInfo? = null
    ) {
        @Transient
        var accountHasMonthlyPurchase: Boolean? = null

        init {
            period = normalizePeriod(period)
        }

        // 计算实际价格（元）
        val price: Double
            get() = priceCents / 100.0

        // 计算原价（元）
        val originalPrice: Double?
            get() = originalPriceCents?.let { it / 100.0 }

        private fun resolveMonthOfferByIdentifier(): Offer? {
            val allOffers = offers ?: return null
            val firstOffer = allOffers.firstOrNull { it.identifier == ANDROID_MONTH_FIRST_8 }
            val commonOffer = allOffers.firstOrNull { it.identifier == ANDROID_MONTH_COMMON }
            if (firstOffer == null && commonOffer == null) return null

            return when (accountHasMonthlyPurchase) {
                true -> commonOffer ?: firstOffer
                false -> firstOffer ?: commonOffer
                null -> when (userPurchaseCount) {
                    0 -> commonOffer ?: firstOffer
                    null -> commonOffer ?: firstOffer
                    else -> commonOffer ?: firstOffer
                }
            }
        }

        // 获取当前有效的offer。月会员优先按明确的 identifier 兜底，其他套餐沿用购买次数判断。
        val activeOffer: Offer?
            get() = resolveMonthOfferByIdentifier() ?: offers?.firstOrNull { offer ->
                when {
                    offer.purchaseCount != null -> offer.purchaseCount == 0
                    userPurchaseCount != null -> userPurchaseCount == 0
                    else -> true
                }
            }

        // 获取实际显示的价格（优先使用offer价格）
        val displayPrice: String
            get() = activeOffer?.priceDisplay ?: priceDisplay

        // 获取显示的原价（用于划线）- 优先使用offer原价
        val displayOriginalPrice: String?
            get() = activeOffer?.originalPriceDisplay ?: originalPriceDisplay

        // 获取显示的促销标签（只使用 params.badge）
        val displayBadge: String?
            get() = activeOffer?.badge

        // 获取展示在价格卡片下方的说明文案
        val displayRenewalDescription: String
            get() = DEFAULT_RENEWAL_DESCRIPTION

        // 是否有促销优惠
        val hasPromo: Boolean
            get() = activeOffer != null && activeOffer?.priceDisplay != null

        // 获取周期单位文本
        val periodUnitText: String
            get() = when (period) {
                "month" -> "/月"
                "quarter" -> "/季"
                "year" -> "/年"
                "week" -> "/周"
                else -> ""
            }
    }

    /**
     * 自动续费信息
     */
    data class RenewalInfo(
        val autoRenew: Boolean? = null,
        val description: String? = null
    )

    /**
     * 优惠信息
     */
    data class Offer(
        val id: Int = 0,
        val type: String? = null,
        val name: String? = null,
        val identifier: String? = null,
        val purchaseCount: Int? = null,
        val startAt: String? = null,
        val endAt: String? = null,
        val params: Map<String, Any>? = null,
        @SerializedName("promoPriceCents")
        val priceCents: Int?,
        @SerializedName("promoPriceDisplay")
        val priceDisplay: String?,
        @SerializedName("promoTypeName")
        val typeName: String?,
        @SerializedName("promoTagline")
        val tagline: String?,
        @SerializedName("promoBadge")
        val promoBadge: String?,
        @SerializedName("promoStartsAt")
        val startsAt: String?,
        @SerializedName("promoEndsAt")
        val endsAt: String?,
        @SerializedName("promoOriginalPriceCents")
        val originalPriceCents: Int?,
        @SerializedName("promoOriginalPriceDisplay")
        val originalPriceDisplay: String?
    ) {
        // 从 params.badge 获取角标值
        val badge: String?
            get() = params?.get("badge")?.toString()?.takeIf { it.isNotBlank() }
    }

    /**
     * 付费墙配置响应
     * 对应 API: GET /catalog/paywall
     */
    data class PaywallResponse(
        val osType: String? = null,
        val products: List<Product> = emptyList(),
        val subscriptions: List<Map<String, Any>>? = null,
        val summary: Summary? = null
    )

    /**
     * 付费墙摘要信息
     */
    data class Summary(
        val hasActiveSubscription: Boolean? = null,
        val activeSubscriptionId: String? = null,
        val storekitProductId: String? = null,
        val level: Int? = null,
        val period: String? = null,
        val expiresAt: String? = null,
        val environment: String? = null,
        val marketingTitle: String? = null,
        val marketingSubtitle: String? = null
    )

    /**
     * 订阅状态响应
     * 对应 API: GET /subscription/state
     */
    data class SubscriptionState(
        @SerializedName("isSubscribed")
        private val legacyIsSubscribed: Boolean? = null,
        @SerializedName("productId")
        val productId: String? = null,
        @SerializedName("expireAt")
        val expireAt: String? = null,
        @SerializedName("autoRenew")
        val autoRenew: Boolean? = null,
        @SerializedName("vipLevel")
        val vipLevel: Int? = null,
        val subscriptions: List<SubscriptionRecord> = emptyList(),
        val summary: SubscriptionSummary? = null
    ) {
        val isSubscribed: Boolean
            get() = legacyIsSubscribed
                ?: summary?.hasActiveSubscription
                ?: subscriptions.any { it.status.equals("active", ignoreCase = true) }

        fun hasMonthlyPurchaseRecord(): Boolean {
            if (subscriptions.any { it.product?.period?.trim()?.lowercase() == "month" }) {
                return true
            }
            return summary?.period?.trim()?.lowercase() == "month"
        }
    }

    data class SubscriptionRecord(
        val id: Long? = null,
        val status: String? = null,
        val product: SubscriptionRecordProduct? = null,
        val latestOrder: SubscriptionLatestOrder? = null
    )

    data class SubscriptionRecordProduct(
        @SerializedName(value = "storekitProductId", alternate = ["productId"])
        val productId: String? = null,
        val period: String? = null
    )

    data class SubscriptionLatestOrder(
        val id: Long? = null,
        val offerIdentifier: String? = null,
        val orderState: String? = null
    )

    data class SubscriptionSummary(
        val hasActiveSubscription: Boolean? = null,
        @SerializedName(value = "storekitProductId", alternate = ["productId"])
        val productId: String? = null,
        val period: String? = null
    )

    /**
     * 订单跟踪请求
     * 对应 API: POST /order/track
     */
    data class OrderTrackRequest(
        val transactionId: String,
        val productId: String,
        val receipt: String
    )

    /**
     * StoreKit 促销签名请求
     * 对应 API: POST /storekit/promo/sign
     */
    data class PromoSignRequest(
        val productId: String,
        val userId: String
    )

    /**
     * StoreKit 促销签名响应
     */
    data class PromoSignResponse(
        val signature: String,
        val nonce: String,
        val timestamp: Long
    )

    /**
     * StoreKit 收据提交请求
     * 对应 API: POST /storekit/receipt/submit
     */
    data class ReceiptSubmitRequest(
        val receipt: String
    )

    /**
     * 通用成功响应
     */
    data class SuccessResponse(
        val success: Boolean = true,
        val message: String? = null
    )
}
