package com.example.lumiscan.data.remote.api

import com.google.gson.annotations.SerializedName
import com.example.lumiscan.data.remote.dto.ApiResponse
import retrofit2.Response
import retrofit2.http.*

/**
 * 导出和分享API接口
 */
interface ExportApi {

    // ==================== 新架构分享API（两步流程）====================

    /**
     * Step 1: 创建公开导出
     * POST /documents/:docId/export/public
     */
    @POST("documents/{docId}/export/public")
    suspend fun createPublicExport(
        @Header("Authorization") authorization: String,
        @Path("docId") docId: String,
        @Body request: PublicExportRequest = PublicExportRequest()
    ): Response<ApiResponse<PublicExportResponse>>

    /**
     * Step 2: 创建增强分享
     * POST /documents/:documentId/share/enhanced
     */
    @POST("documents/{documentId}/share/enhanced")
    suspend fun createEnhancedShare(
        @Header("Authorization") authorization: String,
        @Path("documentId") documentId: String,
        @Body request: EnhancedShareRequest
    ): Response<ApiResponse<EnhancedShareResponse>>

    /**
     * 创建公开分享
     * POST /documents/:documentId/share/public
     */
    @POST("documents/{documentId}/share/public")
    suspend fun createPublicShare(
        @Header("Authorization") authorization: String,
        @Path("documentId") documentId: String,
        @Body request: ShareRequest = ShareRequest()
    ): Response<ApiResponse<ShareResponse>>

    /**
     * 获取分享列表
     * GET /shares
     */
    @GET("shares")
    suspend fun getShares(
        @Header("Authorization") authorization: String
    ): Response<ApiResponse<ShareListResponse>>

    /**
     * 删除分享
     * DELETE /shares/:shareId
     */
    @DELETE("shares/{shareId}")
    suspend fun deleteShare(
        @Header("Authorization") authorization: String,
        @Path("shareId") shareId: String
    ): Response<ApiResponse<Unit>>
}

/**
 * 分享请求
 */
data class ShareRequest(
    @SerializedName("docType")
    val docType: String? = null,
    val password: String? = null,
    val expireAt: String? = null,
    val maxViewCount: Int? = null
)

/**
 * 分享响应
 */
data class ShareResponse(
    @SerializedName("share_id")
    val shareId: String,
    @SerializedName("share_url")
    val shareUrl: String,
    @SerializedName("thumbnail_url")
    val thumbnailUrl: String? = null,
    val password: String? = null
)

/**
 * 分享列表响应
 */
data class ShareListResponse(
    val list: List<ShareItem>
)

/**
 * 分享项
 */
data class ShareItem(
    val shareId: String,
    val documentTitle: String,
    val shareUrl: String,
    val viewCount: Int,
    val createdAt: String
)

// ==================== 新架构分享API数据类 ====================

/**
 * Step 1: 创建公开导出请求
 * 支持的格式：pdf / word / excel / images_zip / image / text
 */
data class PublicExportRequest(
    @SerializedName("formatType")
    val formatType: String = "image",
    @SerializedName("docType")
    val docType: String? = null,
    @SerializedName("options")
    val options: PublicExportOptions = PublicExportOptions()
)

data class PublicExportOptions(
    @SerializedName("autoGenerate")
    val autoGenerate: Boolean = true,
    @SerializedName("generateTimeout")
    val generateTimeout: Long = 120000
)

/**
 * Step 1: 创建公开导出响应
 */
data class PublicExportResponse(
    @SerializedName("exportId")
    val exportId: Long,
    @SerializedName("fileUrl")
    val fileUrl: String?,
    @SerializedName("filePath")
    val filePath: String?,
    @SerializedName("fileSize")
    val fileSize: Long?,
    @SerializedName("exportFormat")
    val exportFormat: String?,
    @SerializedName("status")
    val status: String?
)

/**
 * Step 2: 创建增强分享请求
 */
data class EnhancedShareRequest(
    @SerializedName("exportId")
    val exportId: Long,
    @SerializedName("fileType")
    val fileType: String = "image",
    @SerializedName("expireType")
    val expireType: String = "永久",
    @SerializedName("password")
    val password: String? = null,
    @SerializedName("downloadLimit")
    val downloadLimit: Int = 0,
    @SerializedName("viewLimit")
    val viewLimit: Int = 0
)

/**
 * Step 2: 创建增强分享响应
 */
data class EnhancedShareResponse(
    @SerializedName("id")
    val id: Long?,
    @SerializedName("shareCode")
    val shareCode: String,
    @SerializedName("shareUrl")
    val shareUrl: String,
    @SerializedName("shareFileUrl")
    val shareFileUrl: String?,
    @SerializedName("shareFileType")
    val shareFileType: String?,
    @SerializedName("shareFileSize")
    val shareFileSize: Long?,
    @SerializedName("thumbnailUrl")
    val thumbnailUrl: String?,
    @SerializedName("expireAt")
    val expireAt: String?,
    @SerializedName("downloadLimit")
    val downloadLimit: Int?,
    @SerializedName("viewLimit")
    val viewLimit: Int?,
    @SerializedName("viewCount")
    val viewCount: Int?,
    @SerializedName("downloadCount")
    val downloadCount: Int?
)
