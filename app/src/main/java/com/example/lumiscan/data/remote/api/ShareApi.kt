package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.ShareDto
import retrofit2.Response
import retrofit2.http.*

/**
 * 分享模块API接口
 * API v1.2 新增
 */
interface ShareApi {

    /**
     * 创建分享（增强版）
     * API: POST /shares
     */
    @POST("shares")
    suspend fun createShare(
        @Header("Authorization") authorization: String,
        @Body request: ShareDto.CreateShareRequest
    ): Response<ApiResponse<ShareDto.CreateShareResponse>>

    /**
     * 访问分享（增强版）
     * API: GET /shares/:shareCode
     */
    @GET("shares/{shareCode}")
    suspend fun getShare(
        @Path("shareCode") shareCode: String,
        @Query("password") password: String? = null
    ): Response<ApiResponse<ShareDto.ShareDetailResponse>>

    /**
     * 下载分享文件（增强版）
     * API: POST /shares/:shareCode/download
     */
    @POST("shares/{shareCode}/download")
    suspend fun downloadShare(
        @Path("shareCode") shareCode: String,
        @Body request: ShareDto.DownloadShareRequest
    ): Response<ApiResponse<ShareDto.DownloadShareResponse>>

    /**
     * 获取分享访问日志（增强版）
     * API: GET /shares/:shareId/logs
     */
    @GET("shares/{shareId}/logs")
    suspend fun getShareLogs(
        @Header("Authorization") authorization: String,
        @Path("shareId") shareId: Long,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20
    ): Response<ApiResponse<ShareDto.ShareLogsResponse>>

    /**
     * 取消分享（增强版）
     * API: DELETE /shares/:shareId
     */
    @DELETE("shares/{shareId}")
    suspend fun cancelShare(
        @Header("Authorization") authorization: String,
        @Path("shareId") shareId: Long
    ): Response<ApiResponse<Unit>>

    /**
     * 获取我的分享列表（增强版）
     * API: GET /shares
     */
    @GET("shares")
    suspend fun getMyShares(
        @Header("Authorization") authorization: String,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20
    ): Response<ApiResponse<ShareDto.ShareListResponse>>
}
