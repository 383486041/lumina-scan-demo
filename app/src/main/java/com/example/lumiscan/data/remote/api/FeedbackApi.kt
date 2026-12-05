package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.FeedbackDto
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

/**
 * 用户反馈接口
 */
interface FeedbackApi {

    /**
     * 提交反馈
     * 对应 API: POST /feedback
     */
    @POST("feedback")
    fun submitFeedback(
        @Header("Authorization") authorization: String,
        @Body request: FeedbackDto.SubmitRequest
    ): Call<ApiResponse<FeedbackDto.SubmitResponse>>

    /**
     * 获取反馈类型列表（无需登录）
     * 对应 API: GET /feedback/types
     */
    @GET("feedback/types")
    fun getFeedbackTypes(): Call<ApiResponse<List<FeedbackDto.FeedbackType>>>

    /**
     * 获取反馈列表
     * 对应 API: GET /feedback/list
     */
    @GET("feedback/list")
    fun getFeedbackList(
        @Header("Authorization") authorization: String
    ): Call<ApiResponse<FeedbackDto.ListResponse>>

    /**
     * 获取反馈详情
     * 对应 API: GET /feedback/:id
     */
    @GET("feedback/{id}")
    fun getFeedbackDetail(
        @Header("Authorization") authorization: String,
        @Path("id") feedbackId: Long
    ): Call<ApiResponse<FeedbackDto.DetailResponse>>
}
