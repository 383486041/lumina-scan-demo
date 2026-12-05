package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.BannerDto
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Banner 轮播图 API 接口（公开接口，无需登录）
 */
interface BannerApi {

    /**
     * 获取 Banner 列表
     * API: GET /banners?position=home
     */
    @GET("banners")
    suspend fun getBanners(
        @Query("position") position: String = "home"
    ): Response<ApiResponse<BannerDto.BannerListResponse>>
}
