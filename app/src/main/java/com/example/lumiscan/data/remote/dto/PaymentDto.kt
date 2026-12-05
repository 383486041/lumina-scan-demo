package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 支付相关数据模型
 * 对应支付系统API文档
 */
object PaymentDto {

    /**
     * 创建支付订单请求
     */
    data class CreateOrderRequest(
        @SerializedName("productId")
        val productId: Int,                    // 产品ID
        @SerializedName("payChannel")
        val payChannel: String,                // 支付渠道: wechat/alipay
        @SerializedName("appType")
        val appType: String = "app",           // 应用类型: weapp/h5/app
        @SerializedName("offerId")
        val offerId: Int? = null,              // 优惠活动ID（决定实际支付价格）
        @SerializedName("openid")
        val openid: String? = null,            // 微信小程序支付必填
        @SerializedName("buyerId")
        val buyerId: String? = null,           // 支付宝小程序必填
        @SerializedName("description")
        val description: String? = null,       // 商品描述
        @SerializedName("returnUrl")
        val returnUrl: String? = null,         // 支付宝H5返回URL
        @SerializedName("quitUrl")
        val quitUrl: String? = null            // 支付宝H5取消URL
    )

    /**
     * 创建支付订单响应
     * 服务端返回: { code, message, data: { orderId, appid/orderString, ... } }
     * 注意：直接使用 ApiResponse<WechatPayData> 即可
     */
    @Deprecated("Use ApiResponse<WechatPayData> directly")
    data class CreateOrderResponse(
        @SerializedName("success")
        val success: Boolean? = null,
        @SerializedName("data")
        val data: WechatPayData? = null
    )

    /**
     * 微信支付数据（包含订单信息和支付参数，平铺结构）
     */
    data class WechatPayData(
        @SerializedName("orderId")
        val orderId: Long? = null,
        @SerializedName("out_trade_no")
        val outTradeNo: String? = null,
        // 微信APP支付参数（平铺）
        @SerializedName("appid")
        val appId: String? = null,
        @SerializedName("partnerid")
        val partnerId: String? = null,
        @SerializedName("prepayid")
        val prepayId: String? = null,
        @SerializedName("package")
        val packageValue: String? = null,
        @SerializedName("noncestr")
        val nonceStr: String? = null,
        @SerializedName("timestamp")
        val timeStamp: String? = null,
        @SerializedName("sign")
        val sign: String? = null,
        // 微信H5支付
        @SerializedName("h5_url")
        val h5Url: String? = null,
        // 支付宝支付
        @SerializedName("pay_url")
        val alipayUrl: String? = null,
        // 支付宝APP支付（支持两种格式：orderString 和 order_string）
        @SerializedName("orderString")
        val alipayOrderString: String? = null,
        @SerializedName("order_string")
        val alipayOrderStringLegacy: String? = null,
        // 兼容旧版嵌套格式：data.data
        @SerializedName("data")
        val nestedData: WechatPayData? = null,
        @SerializedName("success")
        val success: Boolean? = null
    ) {
        /**
         * 检查微信支付参数是否完整
         */
        fun hasWechatPayParams(): Boolean {
            return !appId.isNullOrBlank() &&
                   !partnerId.isNullOrBlank() &&
                   !prepayId.isNullOrBlank() &&
                   !nonceStr.isNullOrBlank() &&
                   !timeStamp.isNullOrBlank() &&
                   !sign.isNullOrBlank()
        }

        /**
         * 获取支付宝订单字符串（兼容新旧格式）
         */
        fun resolveAlipayOrderString(): String? {
            // 优先使用新格式
            if (!alipayOrderString.isNullOrBlank()) return alipayOrderString
            // 兼容旧格式 order_string
            if (!alipayOrderStringLegacy.isNullOrBlank()) return alipayOrderStringLegacy
            // 兼容嵌套格式 data.data.order_string
            return nestedData?.resolveAlipayOrderString()
        }

        /**
         * 获取订单ID（兼容嵌套格式）
         */
        fun resolveOrderId(): Long? {
            return orderId ?: nestedData?.resolveOrderId()
        }
    }

    /**
     * 订单状态响应
     */
    data class OrderStatusResponse(
        @SerializedName("orderId")
        val orderId: Long,
        @SerializedName("orderState")
        val orderState: String,  // initiated/in_progress/succeeded/cancelled/failed/refunded
        @SerializedName("payChannel")
        val payChannel: String?,
        @SerializedName("priceAmountCents")
        val priceAmountCents: Int,
        @SerializedName("payTime")
        val payTime: String?,
        @SerializedName("productId")
        val productId: Int?,
        // 支付成功后返回的用户VIP信息（用于立即更新本地状态）
        @SerializedName("user")
        val user: UserVipInfo? = null
    )

    /**
     * 用户VIP信息（支付成功后返回）
     */
    data class UserVipInfo(
        @SerializedName("isVip")
        val isVip: Boolean,
        @SerializedName("vipLevel")
        val vipLevel: Int,
        @SerializedName("vipExpireTime")
        val vipExpireTime: String?,
        @SerializedName("vipName")
        val vipName: String?
    )

    /**
     * 订单列表响应
     */
    data class OrderListResponse(
        @SerializedName("list")
        val list: List<Order>?,
        @SerializedName("total")
        val total: Int = 0,
        @SerializedName("page")
        val page: Int,
        @SerializedName("pageSize")
        val pageSize: Int
    )

    /**
     * 订单详情
     */
    data class Order(
        @SerializedName("id")
        val id: Long,
        @SerializedName("user_id")
        val userId: Long?,
        @SerializedName("product_id")
        val productId: Int?,
        @SerializedName("storekit_product_id")
        val storekitProductId: String?,
        @SerializedName("transaction_id")
        val transactionId: String?,
        @SerializedName("original_transaction_id")
        val originalTransactionId: String?,
        @SerializedName("order_state")
        val orderState: String,
        @SerializedName("pay_channel")
        val payChannel: String?,
        @SerializedName("price_amount_cents")
        val priceAmountCents: Int?,
        @SerializedName("currency")
        val currency: String?,
        @SerializedName("pay_time")
        val payTime: String?,
        @SerializedName("period_start_at")
        val periodStartAt: String?,
        @SerializedName("period_end_at")
        val periodEndAt: String?,
        @SerializedName("created_at")
        val createdAt: String,
        @SerializedName("updated_at")
        val updatedAt: String?,
        @SerializedName("product")
        val product: OrderProduct?
    ) {
        /**
         * 获取订单号（优先使用transactionId）
         */
        val orderNo: String
            get() = transactionId ?: originalTransactionId ?: id.toString()

        /**
         * 获取显示价格
         */
        val displayPrice: String
            get() {
                val cents = priceAmountCents ?: return "¥0"
                val amount = cents / 100.0
                return if (amount % 1 == 0.0) {
                    "¥${amount.toInt()}"
                } else {
                    "¥${String.format("%.2f", amount)}"
                }
            }

        /**
         * 获取产品名称
         */
        val productName: String
            get() {
                product?.metadata?.let { metadata ->
                    metadata.marketingTitle?.takeIf { it.isNotBlank() }?.let { return it }
                    metadata.displayName?.takeIf { it.isNotBlank() }?.let { return it }
                    metadata.title?.takeIf { it.isNotBlank() }?.let { return it }
                }
                return product?.period?.let { getPeriodDisplayName(it) } ?: "会员订阅"
            }

        /**
         * 获取支付时间（优先payTime，fallback到periodStartAt）
         */
        val displayPayTime: String
            get() {
                val time = payTime?.takeIf { it.isNotBlank() }
                    ?: periodStartAt?.takeIf { it.isNotBlank() }
                    ?: return "-"
                return formatDateTime(time)
            }

        /**
         * 获取购买日期
         */
        val displayPurchaseDate: String
            get() = formatDateOnly(createdAt, "yyyy - MM - dd")

        /**
         * 获取到期日期
         */
        val displayExpireDate: String
            get() = periodEndAt?.takeIf { it.isNotBlank() }?.let { formatDateOnly(it, "yyyy-MM-dd") } ?: "-"

        /**
         * 订单状态文本
         */
        val orderStateText: String
            get() = when (orderState) {
                "succeeded", "renewed" -> "交易成功"
                "initiated", "in_progress" -> "待支付"
                "cancelled" -> "已取消"
                "failed" -> "支付失败"
                "refunded" -> "已退款"
                "expired" -> "已过期"
                else -> "未知状态"
            }

        /**
         * 是否交易成功
         */
        val isSuccessful: Boolean
            get() = orderState == "succeeded" || orderState == "renewed"

        private fun getPeriodDisplayName(period: String): String {
            return when (period) {
                "week" -> "连续包周"
                "month" -> "连续包月"
                "quarter" -> "连续包季"
                "year" -> "连续包年"
                "lifetime" -> "终身会员"
                else -> "会员订阅"
            }
        }

        private fun formatDateTime(isoString: String): String {
            return try {
                val inputFormat = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.getDefault())
                inputFormat.timeZone = java.util.TimeZone.getTimeZone("UTC")
                val outputFormat = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                outputFormat.timeZone = java.util.TimeZone.getDefault()
                val date = inputFormat.parse(isoString)
                date?.let { outputFormat.format(it) } ?: isoString
            } catch (e: Exception) {
                try {
                    val inputFormat = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.getDefault())
                    inputFormat.timeZone = java.util.TimeZone.getTimeZone("UTC")
                    val outputFormat = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                    outputFormat.timeZone = java.util.TimeZone.getDefault()
                    val date = inputFormat.parse(isoString)
                    date?.let { outputFormat.format(it) } ?: isoString
                } catch (e2: Exception) {
                    isoString
                }
            }
        }

        private fun formatDateOnly(isoString: String, pattern: String): String {
            return try {
                val inputFormat = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.getDefault())
                inputFormat.timeZone = java.util.TimeZone.getTimeZone("UTC")
                val outputFormat = java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
                outputFormat.timeZone = java.util.TimeZone.getDefault()
                val date = inputFormat.parse(isoString)
                date?.let { outputFormat.format(it) } ?: isoString.substring(0, 10)
            } catch (e: Exception) {
                try {
                    val inputFormat = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.getDefault())
                    inputFormat.timeZone = java.util.TimeZone.getTimeZone("UTC")
                    val outputFormat = java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
                    outputFormat.timeZone = java.util.TimeZone.getDefault()
                    val date = inputFormat.parse(isoString)
                    date?.let { outputFormat.format(it) } ?: isoString.substring(0, 10)
                } catch (e2: Exception) {
                    isoString.substring(0, minOf(10, isoString.length))
                }
            }
        }
    }

    /**
     * 订单关联产品
     */
    data class OrderProduct(
        @SerializedName("id")
        val id: Int?,
        @SerializedName("storekit_product_id")
        val storekitProductId: String?,
        @SerializedName("period")
        val period: String?,
        @SerializedName("level")
        val level: String?,
        @SerializedName("base_price_cents")
        val basePriceCents: Int?,
        @SerializedName("currency")
        val currency: String?,
        @SerializedName("metadata")
        val metadata: OrderProductMetadata?
    )

    /**
     * 产品元数据
     */
    data class OrderProductMetadata(
        @SerializedName("title")
        val title: String?,
        @SerializedName("displayName")
        val displayName: String?,
        @SerializedName("displayPrice")
        val displayPrice: String?,
        @SerializedName("description")
        val description: String?,
        @SerializedName("marketingTitle")
        val marketingTitle: String?,
        @SerializedName("marketingSubtitle")
        val marketingSubtitle: String?,
        @SerializedName("marketingBadge")
        val marketingBadge: String?,
        @SerializedName("isNonRenewing")
        val isNonRenewing: Boolean?
    )

    /**
     * 支付渠道响应
     */
    data class PaymentChannelsResponse(
        @SerializedName("channels")
        val channels: List<PaymentChannel>
    )

    /**
     * 支付渠道
     */
    data class PaymentChannel(
        @SerializedName("id")
        val id: String,
        @SerializedName("name")
        val name: String,
        @SerializedName("enabled")
        val enabled: Boolean,
        @SerializedName("icon")
        val icon: String?
    )

    /**
     * 关闭订单响应
     */
    data class CloseOrderResponse(
        @SerializedName("success")
        val success: Boolean,
        @SerializedName("message")
        val message: String?
    )
}
