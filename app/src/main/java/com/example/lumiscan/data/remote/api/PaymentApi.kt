package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.PaymentDto
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * 支付接口
 * 对应支付系统API文档
 */
interface PaymentApi {

    /**
     * 创建支付订单
     * POST /api/v1/payment/create
     * 返回微信/支付宝支付参数
     */
    @POST("payment/create")
    fun createPaymentOrder(
        @Header("Authorization") authorization: String,
        @Body request: PaymentDto.CreateOrderRequest
    ): Call<ApiResponse<PaymentDto.WechatPayData>>

    /**
     * 创建支付宝订单（使用JsonObject解析嵌套结构）
     * POST /api/v1/payment/create
     */
    @POST("payment/create")
    fun createAlipayOrder(
        @Header("Authorization") authorization: String,
        @Body request: PaymentDto.CreateOrderRequest
    ): Call<com.google.gson.JsonObject>

    /**
     * 查询订单状态
     * GET /api/v1/payment/order/:orderId
     */
    @GET("payment/order/{orderId}")
    fun getOrderStatus(
        @Header("Authorization") authorization: String,
        @Path("orderId") orderId: Long
    ): Call<ApiResponse<PaymentDto.OrderStatusResponse>>

    /**
     * 获取订单列表
     * GET /api/v1/payment/orders
     * @param page 页码，默认1
     * @param pageSize 每页条数，默认20
     * @param orderState 订单状态过滤，如 "succeeded"
     * @param payChannel 支付渠道过滤，如 "apple"/"wechat"/"alipay"
     */
    @GET("payment/orders")
    fun getOrders(
        @Header("Authorization") authorization: String,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
        @Query("orderState") orderState: String? = null,
        @Query("payChannel") payChannel: String? = null
    ): Call<ApiResponse<PaymentDto.OrderListResponse>>

    /**
     * 获取支付渠道
     * GET /api/v1/payment/channels
     */
    @GET("payment/channels")
    fun getPaymentChannels(
        @Header("Authorization") authorization: String
    ): Call<ApiResponse<PaymentDto.PaymentChannelsResponse>>

    /**
     * 关闭订单
     * POST /api/v1/payment/order/:orderId/close
     */
    @POST("payment/order/{orderId}/close")
    fun closeOrder(
        @Header("Authorization") authorization: String,
        @Path("orderId") orderId: Long
    ): Call<ApiResponse<PaymentDto.CloseOrderResponse>>
}
