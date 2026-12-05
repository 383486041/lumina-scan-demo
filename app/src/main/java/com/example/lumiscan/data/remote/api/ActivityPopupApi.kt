package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.ActivityPopupDto
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

/**
 * 活动弹窗 API 接口（支持可选登录）
 */
interface ActivityPopupApi {

    /**
     * 获取活跃弹窗列表
     * API: GET /activity-popups?position=home
     */
    @GET("activity-popups")
    suspend fun getActivityPopups(
        @Query("position") position: String = "home",
        @Query("osType") osType: String? = null,
        @Header("Authorization") authorization: String? = null
    ): Response<ApiResponse<ActivityPopupDto.PopupListResponse>>
}
