package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 分享模块相关DTO
 * API v1.2 新增
 */
object ShareDto {

    /**
     * 创建分享请求
     * API: POST /shares
     */
    data class CreateShareRequest(
        @SerializedName("docId")
        val docId: Long,

        @SerializedName("shareType")
        val shareType: String = "link", // link, qrcode

        @SerializedName("password")
        val password: String? = null,

        @SerializedName("expireType")
        val expireType: String? = "7d", // 1d, 7d, 30d, permanent

        @SerializedName("downloadLimit")
        val downloadLimit: Int? = 0, // 0 表示不限制

        @SerializedName("viewLimit")
        val viewLimit: Int? = 0, // 0 表示不限制

        @SerializedName("shareFormats")
        val shareFormats: List<String>? = null, // ["pdf", "word", "excel"]

        @SerializedName("permissions")
        val permissions: Map<String, Any>? = null
    )

    /**
     * 创建分享响应
     */
    data class CreateShareResponse(
        @SerializedName("shareId")
        val shareId: Long,

        @SerializedName("shareCode")
        val shareCode: String,

        @SerializedName("shareUrl")
        val shareUrl: String,

        @SerializedName("password")
        val password: String? = null,

        @SerializedName("expireAt")
        val expireAt: String? = null
    )

    /**
     * 分享详情响应
     * API: GET /shares/:shareCode
     */
    data class ShareDetailResponse(
        @SerializedName("shareId")
        val shareId: Long,

        @SerializedName("shareCode")
        val shareCode: String,

        @SerializedName("docId")
        val docId: Long,

        @SerializedName("docTitle")
        val docTitle: String,

        @SerializedName("docThumbnail")
        val docThumbnail: String? = null,

        @SerializedName("pageCount")
        val pageCount: Int,

        @SerializedName("shareType")
        val shareType: String,

        @SerializedName("hasPassword")
        val hasPassword: Boolean,

        @SerializedName("expireAt")
        val expireAt: String? = null,

        @SerializedName("downloadLimit")
        val downloadLimit: Int,

        @SerializedName("viewLimit")
        val viewLimit: Int,

        @SerializedName("downloadCount")
        val downloadCount: Int,

        @SerializedName("viewCount")
        val viewCount: Int,

        @SerializedName("shareFormats")
        val shareFormats: List<String>? = null,

        @SerializedName("createdAt")
        val createdAt: String
    )

    /**
     * 下载分享请求
     * API: POST /shares/:shareCode/download
     */
    data class DownloadShareRequest(
        @SerializedName("formatType")
        val formatType: String = "pdf", // pdf, word, excel

        @SerializedName("password")
        val password: String? = null
    )

    /**
     * 下载分享响应
     */
    data class DownloadShareResponse(
        @SerializedName("downloadUrl")
        val downloadUrl: String,

        @SerializedName("fileName")
        val fileName: String,

        @SerializedName("fileSize")
        val fileSize: Long? = null,

        @SerializedName("expireAt")
        val expireAt: String? = null
    )

    /**
     * 分享访问日志响应
     * API: GET /shares/:shareId/logs
     */
    data class ShareLogsResponse(
        @SerializedName("logs")
        val logs: List<ShareLog>,

        @SerializedName("total")
        val total: Int
    )

    /**
     * 分享访问日志
     */
    data class ShareLog(
        @SerializedName("id")
        val id: Long,

        @SerializedName("action")
        val action: String, // view, download

        @SerializedName("ipAddress")
        val ipAddress: String? = null,

        @SerializedName("userAgent")
        val userAgent: String? = null,

        @SerializedName("createdAt")
        val createdAt: String
    )

    /**
     * 分享列表响应
     * API: GET /shares
     */
    data class ShareListResponse(
        @SerializedName("shares")
        val shares: List<ShareItem>,

        @SerializedName("total")
        val total: Int
    )

    /**
     * 分享列表项
     */
    data class ShareItem(
        @SerializedName("shareId")
        val shareId: Long,

        @SerializedName("shareCode")
        val shareCode: String,

        @SerializedName("shareUrl")
        val shareUrl: String,

        @SerializedName("docId")
        val docId: Long,

        @SerializedName("docTitle")
        val docTitle: String,

        @SerializedName("docThumbnail")
        val docThumbnail: String? = null,

        @SerializedName("shareType")
        val shareType: String,

        @SerializedName("hasPassword")
        val hasPassword: Boolean,

        @SerializedName("expireAt")
        val expireAt: String? = null,

        @SerializedName("downloadCount")
        val downloadCount: Int,

        @SerializedName("viewCount")
        val viewCount: Int,

        @SerializedName("createdAt")
        val createdAt: String
    )
}
