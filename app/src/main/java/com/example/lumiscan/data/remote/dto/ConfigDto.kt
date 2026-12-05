package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 配置模块相关DTO
 * API v1.2 - 配置模块
 */
object ConfigDto {

    /**
     * 模块配置响应
     * API: GET /app-config/:moduleName
     */
    data class ModuleConfigResponse(
        @SerializedName("moduleName")
        val moduleName: String,

        @SerializedName("latestVersion")
        val latestVersion: Int,

        @SerializedName("updatedAt")
        val updatedAt: String,

        @SerializedName("count")
        val count: Int,

        @SerializedName("items")
        val items: List<ConfigItem>
    )

    /**
     * 配置项
     */
    data class ConfigItem(
        @SerializedName("configKey")
        val configKey: String,

        @SerializedName("configValue")
        val configValue: Any,

        @SerializedName("version")
        val version: Int,

        @SerializedName("description")
        val description: String?,

        @SerializedName("updatedBy")
        val updatedBy: String?,

        @SerializedName("updatedAt")
        val updatedAt: String
    )

    /**
     * 常用模块名称常量
     */
    object ModuleName {
        const val APP_REVIEW = "app_review"
        const val FEATURE_FLAGS = "feature_flags"
        const val AD_CONFIG = "ad_config"
        const val PAYMENT_CONFIG = "payment_config"
    }
}
