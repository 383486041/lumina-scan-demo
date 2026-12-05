package com.example.lumiscan.data.remote.api

import com.google.gson.annotations.SerializedName
import com.example.lumiscan.data.remote.dto.ApiResponse
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.*

/**
 * 上传模块API接口
 * 对应API文档第10章节 - API v1.2
 */
interface UploadApi {

    /**
     * 上传完成通知（API v1.2 补充字段）
     * 对应 API: POST /upload/complete
     */
    @POST("upload/complete")
    suspend fun notifyUploadComplete(
        @Header("Authorization") authorization: String,
        @Body request: UploadCompleteRequest
    ): Response<ApiResponse<UploadCompleteResponse>>

    /**
     * 初始化分片上传
     * 对应 API: POST /upload/init
     */
    @POST("upload/init")
    suspend fun initChunkUpload(
        @Header("Authorization") authorization: String,
        @Body request: InitChunkUploadRequest
    ): Response<ApiResponse<InitChunkUploadResponse>>

    /**
     * 上传分片
     * 对应 API: POST /upload/chunk
     */
    @Multipart
    @POST("upload/chunk")
    suspend fun uploadChunk(
        @Header("Authorization") authorization: String,
        @Part("uploadId") uploadId: RequestBody,
        @Part("chunkIndex") chunkIndex: RequestBody,
        @Part file: MultipartBody.Part
    ): Response<ApiResponse<Unit>>

    /**
     * 完成分片上传
     * 对应 API: POST /upload/complete-chunk
     */
    @POST("upload/complete-chunk")
    suspend fun completeChunkUpload(
        @Header("Authorization") authorization: String,
        @Body request: CompleteChunkRequest
    ): Response<ApiResponse<CompleteChunkResponse>>

    /**
     * 上传完成请求数据（API v1.2 补充字段）
     */
    data class UploadCompleteRequest(
        @SerializedName("fileUrl")
        val fileUrl: String,

        @SerializedName("fileKey")
        val fileKey: String? = null,

        @SerializedName("fileSize")
        val fileSize: Long,

        @SerializedName("docType")
        val docType: String? = null,  // pdf/word/excel/image/certificate_id等

        @SerializedName("docName")
        val docName: String? = null,

        @SerializedName("doc_name")  // 兼容下划线命名
        val doc_name: String? = docName,

        @SerializedName("docId")
        val docId: Long? = null,

        @SerializedName("folderId")
        val folderId: Long? = null,

        @SerializedName("folder_id")  // 兼容下划线命名
        val folder_id: Long? = folderId,

        @SerializedName("alreadyEnhanced")
        val alreadyEnhanced: Boolean? = false,

        @SerializedName("functionOption")
        val functionOption: String? = null,  // document/sharpen等

        @SerializedName("mimeType")
        val mimeType: String? = null
    )

    /**
     * 上传完成响应
     */
    data class UploadCompleteResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("data")
        val data: UploadCompleteData
    )

    data class UploadCompleteData(
        @SerializedName("id")
        val id: Long,

        @SerializedName("title")
        val title: String?,

        @SerializedName("originalUrl")
        val originalUrl: String,

        @SerializedName("optimizedUrl")
        val optimizedUrl: String?,

        @SerializedName("thumbnail")
        val thumbnail: String?,

        @SerializedName("pageCount")
        val pageCount: Int,

        @SerializedName("docType")
        val docType: String?,

        @SerializedName("fileFormat")
        val fileFormat: String?,

        @SerializedName("optimization")
        val optimization: Any?
    )

    /**
     * 初始化分片上传请求
     */
    data class InitChunkUploadRequest(
        @SerializedName("filename")
        val filename: String,

        @SerializedName("fileSize")
        val fileSize: Long,

        @SerializedName("chunkSize")
        val chunkSize: Long
    )

    /**
     * 初始化分片上传响应
     */
    data class InitChunkUploadResponse(
        @SerializedName("uploadId")
        val uploadId: String,

        @SerializedName("chunkCount")
        val chunkCount: Int
    )

    /**
     * 完成分片上传请求
     */
    data class CompleteChunkRequest(
        @SerializedName("uploadId")
        val uploadId: String
    )

    /**
     * 完成分片上传响应
     */
    data class CompleteChunkResponse(
        @SerializedName("fileUrl")
        val fileUrl: String
    )

    // ========== API v1.2 P2 新增接口 ==========

    /**
     * 批量上传（服务端接收）
     * API: POST /upload/batch
     */
    @Multipart
    @POST("upload/batch")
    suspend fun batchUpload(
        @Header("Authorization") authorization: String,
        @Part files: List<MultipartBody.Part>
    ): Response<ApiResponse<BatchUploadResponse>>

    /**
     * 查询分片上传进度
     * API: GET /upload/:uploadId/progress
     */
    @GET("upload/{uploadId}/progress")
    suspend fun getUploadProgress(
        @Header("Authorization") authorization: String,
        @Path("uploadId") uploadId: String
    ): Response<ApiResponse<UploadProgressResponse>>

    /**
     * 取消分片上传
     * API: DELETE /upload/:uploadId
     */
    @DELETE("upload/{uploadId}")
    suspend fun cancelUpload(
        @Header("Authorization") authorization: String,
        @Path("uploadId") uploadId: String
    ): Response<ApiResponse<Unit>>

    /**
     * 获取AI优化结果上传凭证
     * API: GET /upload/optimize-token
     */
    @GET("upload/optimize-token")
    suspend fun getOptimizeUploadToken(
        @Header("Authorization") authorization: String,
        @Query("count") count: Int
    ): Response<ApiResponse<OptimizeTokenResponse>>

    /**
     * 批量上传响应
     */
    data class BatchUploadResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("data")
        val data: List<BatchUploadItem>
    )

    /**
     * 批量上传项
     */
    data class BatchUploadItem(
        @SerializedName("id")
        val id: Long,

        @SerializedName("url")
        val url: String,

        @SerializedName("thumbnail")
        val thumbnail: String?,

        @SerializedName("fileName")
        val fileName: String?,

        @SerializedName("fileSize")
        val fileSize: Long?
    )

    /**
     * 上传进度响应
     */
    data class UploadProgressResponse(
        @SerializedName("uploadId")
        val uploadId: String,

        @SerializedName("status")
        val status: String,  // uploading, completed, failed, cancelled

        @SerializedName("progress")
        val progress: Int,  // 0-100

        @SerializedName("uploadedChunks")
        val uploadedChunks: Int,

        @SerializedName("totalChunks")
        val totalChunks: Int,

        @SerializedName("uploadedBytes")
        val uploadedBytes: Long,

        @SerializedName("totalBytes")
        val totalBytes: Long,

        @SerializedName("fileUrl")
        val fileUrl: String? = null,  // 完成时返回

        @SerializedName("error")
        val error: String? = null
    )

    /**
     * AI优化上传凭证响应
     */
    data class OptimizeTokenResponse(
        @SerializedName("tokens")
        val tokens: List<OptimizeUploadToken>
    )

    /**
     * 单个优化上传凭证
     */
    data class OptimizeUploadToken(
        @SerializedName("index")
        val index: Int,

        @SerializedName("uploadUrl")
        val uploadUrl: String,

        @SerializedName("fileKey")
        val fileKey: String,

        @SerializedName("expiresAt")
        val expiresAt: Long
    )

    /**
     * 上传状态常量
     */
    object UploadStatus {
        const val UPLOADING = "uploading"
        const val COMPLETED = "completed"
        const val FAILED = "failed"
        const val CANCELLED = "cancelled"
    }
}

