package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.SubscriptionDto
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

/**
 * 订阅与支付接口
 * 对应 API 文档的 11. 订阅与支付 模块
 */
interface SubscriptionApi {

    /**
     * 获取付费墙配置
     * 对应 API: GET /catalog/paywall
     * 认证: 无需认证
     */
    @GET("catalog/paywall")
    fun getPaywallConfig(
        @Query("os_type") osType: String? = null,
        @Query("osType") osTypeLegacy: String? = null
    ): Call<ApiResponse<SubscriptionDto.PaywallResponse>>

    /**
     * 获取订阅状态
     * 对应 API: GET /subscription/state
     * 认证: 需要认证
     */
    @GET("subscription/state")
    fun getSubscriptionState(
        @Header("Authorization") authorization: String
    ): Call<ApiResponse<SubscriptionDto.SubscriptionState>>

    /**
     * 提交订单跟踪
     * 对应 API: POST /order/track
     * 认证: 需要认证
     */
    @POST("order/track")
    fun trackOrder(
        @Header("Authorization") authorization: String,
        @Body request: SubscriptionDto.OrderTrackRequest
    ): Call<ApiResponse<SubscriptionDto.SuccessResponse>>

    /**
     * StoreKit 促销签名
     * 对应 API: POST /storekit/promo/sign
     * 认证: 需要认证
     */
    @POST("storekit/promo/sign")
    fun signPromo(
        @Header("Authorization") authorization: String,
        @Body request: SubscriptionDto.PromoSignRequest
    ): Call<ApiResponse<SubscriptionDto.PromoSignResponse>>

    /**
     * 提交 StoreKit 收据
     * 对应 API: POST /storekit/receipt/submit
     * 认证: 需要认证
     */
    @POST("storekit/receipt/submit")
    fun submitReceipt(
        @Header("Authorization") authorization: String,
        @Body request: SubscriptionDto.ReceiptSubmitRequest
    ): Call<ApiResponse<SubscriptionDto.SuccessResponse>>
}
