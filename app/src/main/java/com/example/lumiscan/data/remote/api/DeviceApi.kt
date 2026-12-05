package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.DeviceDto
import retrofit2.Response
import retrofit2.http.*

/**
 * 设备推送模块API接口
 * 用于管理用户设备的推送Token（APNs/FCM）
 */
interface DeviceApi {

    /**
     * 注册设备推送Token
     * 注册或更新设备的推送Token。如果相同用户的相同deviceToken已存在，则更新记录；否则创建新记录。
     */
    @POST("device/register")
    suspend fun registerDevice(
        @Header("Authorization") authorization: String,
        @Body request: DeviceDto.RegisterRequest
    ): Response<DeviceDto.RegisterApiResponse>

    /**
     * 移除设备推送Token
     * 将指定的推送Token标记为无效，不再接收推送通知。
     */
    @HTTP(method = "DELETE", path = "device/unregister", hasBody = true)
    suspend fun unregisterDevice(
        @Header("Authorization") authorization: String,
        @Body request: DeviceDto.UnregisterRequest
    ): Response<DeviceDto.MessageApiResponse>

    /**
     * 获取推送设备列表
     * 获取当前用户所有已注册的有效推送设备列表。
     */
    @GET("device/list")
    suspend fun getDeviceList(
        @Header("Authorization") authorization: String
    ): Response<DeviceDto.DeviceListApiResponse>

    /**
     * 更新推送开关状态
     * 开启或关闭指定设备的推送通知。
     */
    @PUT("device/push-status")
    suspend fun updatePushStatus(
        @Header("Authorization") authorization: String,
        @Body request: DeviceDto.UpdatePushStatusRequest
    ): Response<DeviceDto.MessageApiResponse>
}
