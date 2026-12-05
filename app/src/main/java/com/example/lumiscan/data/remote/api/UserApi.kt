package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.UserDto
import okhttp3.MultipartBody
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part

/**
 * 用户相关API接口
 */
interface UserApi {

    /**
     * 获取用户详细信息
     * 对应 API: GET /user/detail
     */
    @GET("user/detail")
    fun getUserDetail(@Header("Authorization") authorization: String): Call<ApiResponse<UserDto.UserDetailResponse>>

    /**
     * 获取用户资料
     * 对应 API: GET /user/profile
     */
    @GET("user/profile")
    fun getUserProfile(@Header("Authorization") authorization: String): Call<ApiResponse<UserDto.UserProfileResponse>>

    /**
     * 更新用户资料
     * 对应 API: PUT /user/profile
     */
    @PUT("user/profile")
    fun updateProfile(
        @Header("Authorization") authorization: String,
        @Body request: UserDto.UpdateProfileRequest
    ): Call<ApiResponse<Any>>

    /**
     * 更新用户详情（仅头像等字段）
     * 对应 API: PUT /user/detail
     */
    @PUT("user/detail")
    fun updateUserDetail(
        @Header("Authorization") authorization: String,
        @Body request: UserDto.UpdateAvatarRequest
    ): Call<ApiResponse<UserDto.UserDetailResponse>>

    /**
     * 获取存储配额
     * 对应 API: GET /user/quota
     */
    @GET("user/quota")
    fun getQuota(@Header("Authorization") authorization: String): Call<ApiResponse<UserDto.QuotaResponse>>

    /**
     * 上传头像
     * 对应 API: POST /user/avatar
     */
    @Multipart
    @POST("user/avatar")
    fun uploadAvatar(
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part
    ): Call<ApiResponse<UserDto.AvatarUploadResponse>>

    /**
     * 获取已登录设备列表
     * 对应 API: GET /user/devices
     */
    @GET("user/devices")
    fun getDeviceList(@Header("Authorization") authorization: String): Call<ApiResponse<UserDto.DeviceListResponse>>

    /**
     * 退出登录指定设备
     * 对应 API: DELETE /user/devices/:deviceId
     */
    @retrofit2.http.DELETE("user/devices/{deviceId}")
    fun logoutDevice(
        @Header("Authorization") authorization: String,
        @retrofit2.http.Path("deviceId") deviceId: Long
    ): Call<ApiResponse<Any>>

    /**
     * 注销账号
     * 对应 API: DELETE /user/account
     */
    @retrofit2.http.DELETE("user/account")
    fun deleteAccount(
        @Header("Authorization") authorization: String
    ): Call<ApiResponse<Any>>

    /**
     * 更换手机号
     * 对应 API: PUT /user/phone
     */
    @PUT("user/phone")
    fun changePhone(
        @Header("Authorization") authorization: String,
        @Body request: UserDto.ChangePhoneRequest
    ): Call<ApiResponse<Any>>

    // ========== API v1.2 P2 新增接口 ==========

    /**
     * 获取用户设置
     * API: GET /user/settings
     */
    @GET("user/settings")
    suspend fun getUserSettings(
        @Header("Authorization") authorization: String
    ): retrofit2.Response<ApiResponse<UserDto.UserSettingsResponse>>

    /**
     * 更新用户设置
     * API: PUT /user/settings
     */
    @PUT("user/settings")
    suspend fun updateUserSettings(
        @Header("Authorization") authorization: String,
        @Body request: UserDto.UpdateSettingsRequest
    ): retrofit2.Response<ApiResponse<UserDto.UserSettingsResponse>>

    /**
     * 获取用户统计信息
     * API: GET /user/statistics
     */
    @GET("user/statistics")
    suspend fun getUserStatistics(
        @Header("Authorization") authorization: String
    ): retrofit2.Response<ApiResponse<UserDto.UserStatisticsResponse>>

    /**
     * 获取邀请码信息
     * API: GET /user/invite-code
     */
    @GET("user/invite-code")
    suspend fun getInviteCode(
        @Header("Authorization") authorization: String
    ): retrofit2.Response<ApiResponse<UserDto.InviteCodeResponse>>

    /**
     * 刷新上传密钥
     * API: POST /user/refresh-upload-key
     */
    @POST("user/refresh-upload-key")
    suspend fun refreshUploadKey(
        @Header("Authorization") authorization: String
    ): retrofit2.Response<ApiResponse<UserDto.RefreshUploadKeyResponse>>

    /**
     * 修改密码
     * API: PUT /user/password
     */
    @PUT("user/password")
    suspend fun changePassword(
        @Header("Authorization") authorization: String,
        @Body request: UserDto.ChangePasswordRequest
    ): retrofit2.Response<ApiResponse<Any>>

    /**
     * 更新用户详情（扩展版 - 支持更多字段）
     * API: PUT /user/detail
     */
    @PUT("user/detail")
    suspend fun updateUserDetailV2(
        @Header("Authorization") authorization: String,
        @Body request: UserDto.UpdateUserDetailRequest
    ): retrofit2.Response<ApiResponse<UserDto.UserDetailResponse>>
}

