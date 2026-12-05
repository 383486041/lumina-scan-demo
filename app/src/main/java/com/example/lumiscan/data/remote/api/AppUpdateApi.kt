package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.AppUpdateDto
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * App 版本更新检查 API
 * API: GET /app/check-update
 */
interface AppUpdateApi {

    /**
     * 检查版本更新
     * @param platform 平台类型，固定为 "android"
     * @param version 当前版本号，格式 x.y.z
     * @return 版本更新信息
     */
    @GET("app/check-update")
    suspend fun checkUpdate(
        @Query("platform") platform: String = "android",
        @Query("version") version: String
    ): Response<AppUpdateDto.CheckUpdateResponse>
}
