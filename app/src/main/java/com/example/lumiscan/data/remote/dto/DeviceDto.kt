package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 设备推送模块DTO
 * 用于设备注册、注销和推送状态管理的数据传输对象
 */
object DeviceDto {

    /**
     * 注册设备推送Token请求
     */
    data class RegisterRequest(
        @SerializedName("deviceToken")
        val deviceToken: String,

        @SerializedName("deviceId")
        val deviceId: String? = null,

        @SerializedName("platform")
        val platform: String? = null,

        @SerializedName("appVersion")
        val appVersion: String? = null,

        @SerializedName("osVersion")
        val osVersion: String? = null,

        @SerializedName("deviceModel")
        val deviceModel: String? = null
    )

    /**
     * 注册设备响应数据
     */
    data class RegisterResponse(
        @SerializedName("id")
        val id: Long,

        @SerializedName("deviceToken")
        val deviceToken: String,

        @SerializedName("platform")
        val platform: String? = null,

        @SerializedName("status")
        val status: Int? = null,

        @SerializedName("createdAt")
        val createdAt: String? = null,

        @SerializedName("updatedAt")
        val updatedAt: String? = null
    )

    /**
     * 注册设备API响应（使用success字段）
     */
    data class RegisterApiResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("message")
        val message: String? = null,

        @SerializedName("data")
        val data: RegisterResponse? = null
    )

    /**
     * 注销设备请求
     */
    data class UnregisterRequest(
        @SerializedName("deviceToken")
        val deviceToken: String
    )

    /**
     * 通用消息响应
     */
    data class MessageApiResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("message")
        val message: String? = null
    )

    /**
     * 设备列表响应
     */
    data class DeviceListResponse(
        @SerializedName("devices")
        val devices: List<DeviceInfo>,

        @SerializedName("total")
        val total: Int
    )

    /**
     * 设备列表API响应
     */
    data class DeviceListApiResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("data")
        val data: DeviceListResponse? = null
    )

    /**
     * 设备信息
     */
    data class DeviceInfo(
        @SerializedName("id")
        val id: Long,

        @SerializedName("deviceToken")
        val deviceToken: String,

        @SerializedName("deviceId")
        val deviceId: String? = null,

        @SerializedName("platform")
        val platform: String? = null,

        @SerializedName("appVersion")
        val appVersion: String? = null,

        @SerializedName("osVersion")
        val osVersion: String? = null,

        @SerializedName("deviceModel")
        val deviceModel: String? = null,

        @SerializedName("pushEnabled")
        val pushEnabled: Boolean = true,

        @SerializedName("lastActiveAt")
        val lastActiveAt: String? = null
    )

    /**
     * 更新推送开关状态请求
     */
    data class UpdatePushStatusRequest(
        @SerializedName("deviceToken")
        val deviceToken: String,

        @SerializedName("enabled")
        val enabled: Boolean
    )
}
