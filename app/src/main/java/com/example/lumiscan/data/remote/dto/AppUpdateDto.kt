package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * App 版本更新相关数据模型
 */
object AppUpdateDto {

    /**
     * 版本检查响应
     * API: GET /app/check-update
     */
    data class CheckUpdateResponse(
        /** 是否有可用更新 */
        @SerializedName("hasUpdate")
        val hasUpdate: Boolean,

        /** 是否强制更新 */
        @SerializedName("forceUpdate")
        val forceUpdate: Boolean,

        /** 当前版本号（请求传入的版本） */
        @SerializedName("currentVersion")
        val currentVersion: String,

        /** 最新版本号 */
        @SerializedName("latestVersion")
        val latestVersion: String,

        /** 最新版本号数值（用于比较） */
        @SerializedName("latestVersionCode")
        val latestVersionCode: Int?,

        /** 更新标题（无更新时为 null） */
        @SerializedName("title")
        val title: String?,

        /** 更新说明（无更新时为 null） */
        @SerializedName("description")
        val description: String?,

        /** 新特性列表（无更新时为 null） */
        @SerializedName("features")
        val features: List<String>?,

        /** APK 下载链接（Android 专用） */
        @SerializedName("downloadUrl")
        val downloadUrl: String?,

        /** 应用商店链接 */
        @SerializedName("storeUrl")
        val storeUrl: String?,

        /** 安装包大小描述，如 "50MB" */
        @SerializedName("fileSize")
        val fileSize: String?,

        /** 详细更新日志链接 */
        @SerializedName("releaseNotesUrl")
        val releaseNotesUrl: String?,

        /** 最低支持版本 */
        @SerializedName("minSupportedVersion")
        val minSupportedVersion: String?,

        /** 发布时间 (ISO 8601) */
        @SerializedName("publishAt")
        val publishAt: String?
    ) {
        /**
         * 获取格式化的更新内容
         * 将 features 列表转换为带序号的字符串
         */
        fun getFormattedFeatures(): String {
            return features?.mapIndexed { index, feature ->
                "${index + 1}. $feature"
            }?.joinToString("\n") ?: description ?: ""
        }
    }
}
