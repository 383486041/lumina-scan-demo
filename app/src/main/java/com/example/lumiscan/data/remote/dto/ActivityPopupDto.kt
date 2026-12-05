package com.example.lumiscan.data.remote.dto

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

/**
 * 活动弹窗相关数据模型
 * API: GET /activity-popups?position=home
 */
object ActivityPopupDto {

    /**
     * 弹窗列表响应
     */
    data class PopupListResponse(
        @SerializedName("list")
        val list: List<PopupItem>
    )

    /**
     * 单个弹窗数据
     */
    data class PopupItem(
        @SerializedName("id")
        val id: Long,

        @SerializedName("title")
        val title: String,

        /** 弹窗图片 URL */
        @SerializedName("imageUrl")
        val imageUrl: String,

        /** 弹窗图片宽度（dp），用于控制弹窗大小 */
        @SerializedName("imageWidth")
        val imageWidth: Int? = null,

        /** 弹窗图片高度（dp），用于控制弹窗大小 */
        @SerializedName("imageHeight")
        val imageHeight: Int? = null,

        /** 跳转类型: url / internal / none / pay_with_agreement / pay_without_agreement */
        @SerializedName("linkType")
        val linkType: String,

        /** 跳转值: URL 或内部路由标识 */
        @SerializedName("linkValue")
        val linkValue: String?,

        /** 展示位置 */
        @SerializedName("position")
        val position: String,

        /** 展示频率: once / every_time / once_per_day */
        @SerializedName("showFrequency")
        val showFrequency: String,

        /** 目标用户，服务端已按当前用户过滤，客户端无需再据此做二次过滤 */
        @SerializedName("targetUser")
        val targetUser: String,

        /** 行为配置，控制后续跳转流程 */
        @SerializedName("actionConfig")
        val actionConfig: ActionConfig? = null,

        /** 支付配置，支付类型时优先使用 */
        @SerializedName("paymentConfig")
        val paymentConfig: PaymentConfig? = null
    ) {
        fun actionDerivedPaymentConfig(): PaymentConfig? {
            return actionConfig?.toPaymentConfig()
        }

        fun resolvePaymentConfig(): PaymentConfig? {
            return paymentConfig
                ?.takeIf { it.hasTarget() }
                ?: actionDerivedPaymentConfig()
        }

        fun resolvedPaymentSource(): String {
            return when {
                paymentConfig?.hasTarget() == true -> "paymentConfig"
                actionDerivedPaymentConfig() != null -> "actionConfig"
                else -> "none"
            }
        }

        fun hasSuspiciousEmptyPaymentConfigOverride(): Boolean {
            val rawPaymentConfig = paymentConfig ?: return false
            val actionDerived = actionDerivedPaymentConfig() ?: return false
            return !rawPaymentConfig.hasTarget() && actionDerived.hasTarget()
        }

        fun paymentTraceSummary(): String {
            val actionDerived = actionDerivedPaymentConfig()
            val resolved = resolvePaymentConfig()
            return "popupId=$id, linkType=$linkType, linkValue=$linkValue, " +
                "actionConfig=$actionConfig, " +
                "rawPaymentConfig=${paymentConfig?.debugSummary()}, " +
                "actionDerivedPaymentConfig=${actionDerived?.debugSummary()}, " +
                "resolvedPaymentSource=${resolvedPaymentSource()}, " +
                "resolvedPaymentConfig=${resolved?.debugSummary()}, " +
                "suspiciousEmptyPaymentConfigOverride=${hasSuspiciousEmptyPaymentConfigOverride()}"
        }
    }

    /**
     * 行为配置
     */
    data class ActionConfig(
        /** 确认按钮的跳转动作 */
        @SerializedName("confirmAction")
        val confirmAction: LinkAction? = null,

        /** 支付金额（元） */
        @SerializedName("amount")
        val amount: Double? = null,

        /** 兼容旧结构的产品标识 */
        @SerializedName("productId")
        val productId: String? = null
    ) {
        fun toPaymentConfig(): PaymentConfig? {
            if (amount == null && productId.isNullOrBlank()) {
                return null
            }
            return PaymentConfig(
                amount = amount,
                legacyStorekitProductId = productId
            )
        }
    }

    /**
     * 支付配置
     */
    data class PaymentConfig(
        /** 兼容旧结构的支付金额（元） */
        @SerializedName("amount")
        val amount: Double? = null,

        /** 新结构为数值商品 ID，旧结构可能仍是字符串商品标识 */
        @SerializedName("productId")
        private val rawProductId: JsonElement? = null,

        /** 新结构透传的商品信息 */
        @SerializedName("product")
        val product: SubscriptionDto.Product? = null,

        /** 优惠活动 ID */
        @SerializedName("offerId")
        val offerId: Int? = null,

        /** 优惠活动详情（价格以此为准） */
        @SerializedName("offer")
        val offer: SubscriptionDto.Offer? = null,

        /** 兼容 actionConfig -> paymentConfig 的旧转换 */
        val legacyStorekitProductId: String? = null
    ) {
        val catalogProductId: Int?
            get() = rawProductId
                ?.takeIf { it.isJsonPrimitive }
                ?.asString
                ?.toIntOrNull()
                ?: product?.id

        val storekitProductId: String?
            get() = product?.productId?.takeIf { it.isNotBlank() }
                ?: legacyStorekitProductId?.takeIf { it.isNotBlank() }
                ?: rawProductId
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
                    ?.takeIf { it.isNotBlank() && it.toIntOrNull() == null }

        /** 解析实际支付金额（元），优先级：offer > product.activeOffer > product.basePriceCents > amount */
        fun resolvedAmount(): Double? {
            // 优先使用顶层 offer 的价格
            offer?.priceCents?.let { return it / 100.0 }
            // 兼容旧结构：amount 字段或 product 内的 offer
            return amount ?: product?.let {
                val cents = it.activeOffer?.priceCents ?: it.priceCents
                cents / 100.0
            }
        }

        /** 解析用于创建订单的 offerId */
        fun resolvedOfferId(): Int? {
            return offerId ?: offer?.id?.takeIf { it != 0 } ?: product?.activeOffer?.id?.takeIf { it != 0 }
        }

        fun hasTarget(): Boolean {
            return catalogProductId != null ||
                !storekitProductId.isNullOrBlank() ||
                product != null ||
                amount != null
        }

        fun debugSummary(): String {
            return "PaymentConfig(" +
                "amount=$amount, " +
                "rawProductId=${rawProductId?.toString()}, " +
                "catalogProductId=$catalogProductId, " +
                "storekitProductId=$storekitProductId, " +
                "productId=${product?.id}, " +
                "productStorekitProductId=${product?.productId}, " +
                "offerId=$offerId, " +
                "resolvedOfferId=${resolvedOfferId()}, " +
                "resolvedAmount=${resolvedAmount()}, " +
                "hasTarget=${hasTarget()}" +
                ")"
        }
    }

    /**
     * 跳转动作
     */
    data class LinkAction(
        /** 跳转类型，与 PopupItem.linkType 保持一致 */
        @SerializedName("linkType")
        val linkType: String,

        /** 跳转值: URL 或内部路由标识 */
        @SerializedName("linkValue")
        val linkValue: String?
    )
}
