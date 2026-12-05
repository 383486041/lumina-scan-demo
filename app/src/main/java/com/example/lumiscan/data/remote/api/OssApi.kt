package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.OssTokenResponse
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header

/**
 * OSS存储API接口
 */
interface OssApi {

    /**
     * 获取OSS上传凭证
     * 对应 API: GET /oss/stsToken
     */
    @GET("oss/stsToken")
    fun getStsToken(@Header("Authorization") authorization: String): Call<ApiResponse<OssTokenResponse>>
}