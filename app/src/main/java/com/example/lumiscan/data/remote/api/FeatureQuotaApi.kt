package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto
import retrofit2.Response
import retrofit2.http.*

/**
 * 功能配额 API 接口
 */
interface FeatureQuotaApi {

    /**
     * 获取所有功能配额
     * GET /user/feature-quotas
     */
    @GET("user/feature-quotas")
    suspend fun getAllQuotas(
        @Header("Authorization") authorization: String
    ): Response<ApiResponse<FeatureQuotaDto.AllQuotasResponse>>

    /**
     * 检查单个功能配额
     * GET /user/feature-quotas/:featureKey
     */
    @GET("user/feature-quotas/{featureKey}")
    suspend fun checkQuota(
        @Header("Authorization") authorization: String,
        @Path("featureKey") featureKey: String
    ): Response<ApiResponse<FeatureQuotaDto.SingleQuotaResponse>>

    /**
     * 消耗配额
     * POST /user/feature-quotas/:featureKey/consume
     */
    @POST("user/feature-quotas/{featureKey}/consume")
    suspend fun consumeQuota(
        @Header("Authorization") authorization: String,
        @Path("featureKey") featureKey: String,
        @Body request: FeatureQuotaDto.ConsumeQuotaRequest
    ): Response<ApiResponse<FeatureQuotaDto.SingleQuotaResponse>>

    /**
     * 批量检查多个功能配额
     * POST /user/feature-quotas/batch-check
     */
    @POST("user/feature-quotas/batch-check")
    suspend fun batchCheckQuotas(
        @Header("Authorization") authorization: String,
        @Body request: FeatureQuotaDto.BatchCheckRequest
    ): Response<ApiResponse<FeatureQuotaDto.AllQuotasResponse>>

    /**
     * 获取本月使用统计
     * GET /user/feature-usage/monthly
     */
    @GET("user/feature-usage/monthly")
    suspend fun getMonthlyStats(
        @Header("Authorization") authorization: String
    ): Response<ApiResponse<FeatureQuotaDto.MonthlyStatsResponse>>
}
