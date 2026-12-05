package com.example.lumiscan.data.remote.api

import com.example.lumiscan.data.remote.dto.*
import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.*

/**
 * 扫描相关API接口
 */
interface ScanApi {

    /**
     * 边缘检测 - 调用后端AI识别文档边缘
     */
    @POST("api/scan/detect-edge")
    suspend fun detectEdge(
        @Body request: EdgeDetectionRequest
    ): Response<EdgeDetectionResponse>

    /**
     * AI图像增强 - 去阴影、去背景、增强清晰度等
     */
    @POST("api/scan/enhance")
    suspend fun enhanceImage(
        @Body request: ImageEnhanceRequest
    ): Response<ImageEnhanceResponse>

    /**
     * 批量边缘检测
     */
    @POST("api/scan/batch-detect")
    suspend fun batchDetectEdge(
        @Body request: List<EdgeDetectionRequest>
    ): Response<ApiResponse<List<EdgeData>>>

    /**
     * 上传图片到临时存储
     */
    @Multipart
    @POST("api/upload/temp")
    suspend fun uploadTempImage(
        @Part image: MultipartBody.Part
    ): Response<ApiResponse<UploadResult>>

    /**
     * 处理扫描 (对应API文档: POST /scan/process)
     * 将图片发送到后端进行AI处理（自动校正、滤镜增强等）
     */
    @POST("scan/process")
    suspend fun processScan(
        @Body request: ScanProcessRequest
    ): Response<ApiResponse<ScanProcessResponse>>

    /**
     * 查询扫描任务状态 (对应API文档: GET /scan/task/:taskId)
     */
    @GET("scan/task/{taskId}")
    suspend fun getScanTaskStatus(
        @Path("taskId") taskId: String
    ): Response<ApiResponse<ScanTaskStatusResponse>>

    /**
     * 删除扫描任务 (对应API文档: DELETE /scan/task/:taskId)
     * 取消或删除正在进行的扫描任务
     */
    @DELETE("scan/task/{taskId}")
    suspend fun deleteScanTask(
        @Path("taskId") taskId: String
    ): Response<ApiResponse<Unit>>

    /**
     * 上报端上API调用结果 (对应API文档: POST /scan/report)
     */
    @POST("scan/report")
    suspend fun reportApiCall(
        @Body request: ApiCallReportRequest
    ): Response<ApiCallReportResponse>

    /**
     * 批量上报端上API调用结果 (对应API文档: POST /scan/report-batch)
     */
    @POST("scan/report-batch")
    suspend fun reportApiCallBatch(
        @Body request: ApiCallReportBatchRequest
    ): Response<ApiCallReportResponse>
}

data class UploadResult(
    val url: String,
    val file_id: String
)