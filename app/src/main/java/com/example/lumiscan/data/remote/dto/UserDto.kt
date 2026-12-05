package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 用户相关DTO
 */
object UserDto {

    /**
     * 用户详细信息响应
     * 对应 API: GET /user/detail
     */
    data class UserDetailResponse(
        @SerializedName("id")
        val id: Long,

        @SerializedName("phone")
        val phone: String?,

        @SerializedName("nickname")
        val nickname: String?,

        @SerializedName("avatar")
        val avatar: String?,

        @SerializedName("vipLevel")
        val vipLevel: Int = 0,

        @SerializedName("vipExpireTime")
        val vipExpireAt: String?,

        @SerializedName("inviteCode")
        val inviteCode: String?,

        @SerializedName("storageUsed")
        val storageUsed: Long = 0,

        @SerializedName("storageTotal")
        val storageTotal: Long = 0,

        @SerializedName("createdAt")
        val createdAt: String?,

        // 云端统计数据
        @SerializedName("totalScanCount")
        val totalScanCount: Int = 0,

        @SerializedName("totalDocCount")
        val totalDocCount: Int = 0,

        @SerializedName("favoriteCount")
        val favoriteCount: Int = 0
    )

    /**
     * 用户资料响应
     * 对应 API: GET /user/profile
     */
    data class UserProfileResponse(
        @SerializedName("id")
        val id: Long,

        @SerializedName("phone")
        val phone: String?,

        @SerializedName("nickname")
        val nickname: String?,

        @SerializedName("avatar")
        val avatar: String?,

        @SerializedName("vipLevel")
        val vipLevel: Int = 0,

        @SerializedName("vipExpireTime")
        val vipExpireAt: String?,

        @SerializedName("storageUsed")
        val storageUsed: Long = 0,

        @SerializedName("storageTotal")
        val storageTotal: Long = 0
    )

    /**
     * 更新用户资料请求
     * 对应 API: PUT /user/profile
     */
    data class UpdateProfileRequest(
        @SerializedName("nickname")
        val nickname: String?,

        @SerializedName("avatar")
        val avatar: String?
    )

    /**
     * 更新用户详情（目前用于头像更新）
     * 对应 API: PUT /user/detail
     */
    data class UpdateAvatarRequest(
        @SerializedName("avatar")
        val avatar: String
    )

    /**
     * 存储配额响应
     * 对应 API: GET /user/quota
     */
    data class QuotaResponse(
        @SerializedName("used")
        val used: Long,

        @SerializedName("total")
        val total: Long,

        @SerializedName("percentage")
        val percentage: Double
    )

    /**
     * 头像上传响应
     * 对应 API: POST /user/avatar
     */
    data class AvatarUploadResponse(
        @SerializedName("avatar")
        val avatar: String
    )

    /**
     * 设备信息
     * 对应 API: GET /user/devices
     */
    data class DeviceInfo(
        @SerializedName("id")
        val id: Long,

        @SerializedName("deviceId")
        val deviceId: String?,  // 设备唯一标识（UUID）

        @SerializedName("deviceName")
        val deviceName: String?,  // 设备名称，如"iPhone"

        @SerializedName("deviceType")
        val deviceType: String?,  // 设备类型: iPhone, Android等

        @SerializedName("deviceModel")
        val deviceModel: String?,  // 设备型号

        @SerializedName("platform")
        val platform: String?,  // 平台: iOS, Android, Web

        @SerializedName("ipAddress")
        val ipAddress: String?,  // 登录IP地址

        @SerializedName("location")
        val location: String?,  // 登录地点

        @SerializedName("loginTime")
        val loginTime: String?,  // 登录时间

        @SerializedName("lastActiveTime")
        val lastActiveTime: String?,  // 最后活跃时间

        @SerializedName("isCurrent")
        val isCurrent: Boolean = false  // 是否为当前设备
    ) {
        // 兼容旧字段名的属性
        val loginIp: String? get() = ipAddress
        val loginLocation: String? get() = location
        val osVersion: String? get() = platform
    }

    /**
     * 设备列表响应
     * 对应 API: GET /user/devices
     */
    data class DeviceListResponse(
        @SerializedName("devices")
        val devices: List<DeviceInfo>,

        @SerializedName("total")
        val total: Int = 0
    )

    /**
     * 退出登录设备请求
     * 对应 API: POST /user/devices/:deviceId/logout
     */
    data class LogoutDeviceRequest(
        @SerializedName("deviceId")
        val deviceId: Long
    )

    /**
     * 更换手机号请求
     * 对应 API: PUT /user/phone
     */
    data class ChangePhoneRequest(
        @SerializedName("newPhone")
        val newPhone: String,

        @SerializedName("code")
        val code: String
    )

    // ========== API v1.2 P2 新增接口 ==========

    /**
     * 用户设置响应
     * API: GET /user/settings
     */
    data class UserSettingsResponse(
        @SerializedName("language")
        val language: String? = "zh-CN",

        @SerializedName("theme")
        val theme: String? = "light",

        @SerializedName("autoScan")
        val autoScan: Boolean? = true,

        @SerializedName("autoEnhance")
        val autoEnhance: Boolean? = true,

        @SerializedName("defaultExportFormat")
        val defaultExportFormat: String? = "pdf",

        @SerializedName("notification")
        val notification: NotificationSettings? = null
    )

    /**
     * 通知设置
     */
    data class NotificationSettings(
        @SerializedName("export")
        val export: Boolean? = true,

        @SerializedName("ocr")
        val ocr: Boolean? = true,

        @SerializedName("share")
        val share: Boolean? = true
    )

    /**
     * 更新用户设置请求
     * API: PUT /user/settings
     */
    data class UpdateSettingsRequest(
        @SerializedName("language")
        val language: String? = null,

        @SerializedName("theme")
        val theme: String? = null,

        @SerializedName("autoScan")
        val autoScan: Boolean? = null,

        @SerializedName("autoEnhance")
        val autoEnhance: Boolean? = null,

        @SerializedName("defaultExportFormat")
        val defaultExportFormat: String? = null,

        @SerializedName("notification")
        val notification: NotificationSettings? = null
    )

    /**
     * 用户统计信息响应
     * API: GET /user/statistics
     */
    data class UserStatisticsResponse(
        @SerializedName("totalScanCount")
        val totalScanCount: Int = 0,

        @SerializedName("totalDocCount")
        val totalDocCount: Int = 0,

        @SerializedName("favoriteCount")
        val favoriteCount: Int = 0
    )

    /**
     * 邀请码信息响应
     * API: GET /user/invite-code
     */
    data class InviteCodeResponse(
        @SerializedName("inviteCode")
        val inviteCode: String,

        @SerializedName("inviteUrl")
        val inviteUrl: String
    )

    /**
     * 刷新上传密钥响应
     * API: POST /user/refresh-upload-key
     */
    data class RefreshUploadKeyResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("data")
        val data: UploadKeyData
    )

    /**
     * 上传密钥数据
     */
    data class UploadKeyData(
        @SerializedName("uploadKey")
        val uploadKey: String,

        @SerializedName("expires")
        val expires: Long
    )

    /**
     * 修改密码请求
     * API: PUT /user/password
     */
    data class ChangePasswordRequest(
        @SerializedName("oldPassword")
        val oldPassword: String,

        @SerializedName("newPassword")
        val newPassword: String
    )

    /**
     * 更新用户详情请求（扩展版）
     * API: PUT /user/detail
     */
    data class UpdateUserDetailRequest(
        @SerializedName("nickname")
        val nickname: String? = null,

        @SerializedName("avatar")
        val avatar: String? = null,

        @SerializedName("email")
        val email: String? = null
    )
}

