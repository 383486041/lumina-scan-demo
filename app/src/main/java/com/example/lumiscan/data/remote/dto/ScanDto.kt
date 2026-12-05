package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 边缘检测请求
 * 用于客户端本地处理，不直接对应API
 */
data class EdgeDetectionRequest(
    @SerializedName("imageUrl")
    val imageUrl: String,

    @SerializedName("detectMode")
    val detectMode: String = "document"
)

/**
 * 边缘检测响应
 * 用于客户端本地处理，不直接对应API
 */
data class EdgeDetectionResponse(
    @SerializedName("success")
    val success: Boolean,

    @SerializedName("message")
    val message: String?,

    @SerializedName("data")
    val data: EdgeData?
)

/**
 * 边缘数据
 */
data class EdgeData(
    @SerializedName("corners")
    val corners: List<Corner>,

    @SerializedName("confidence")
    val confidence: Float,

    @SerializedName("imageWidth")
    val imageWidth: Int,

    @SerializedName("imageHeight")
    val imageHeight: Int
)

/**
 * 角点坐标
 */
data class Corner(
    @SerializedName("x")
    val x: Float,

    @SerializedName("y")
    val y: Float
)

/**
 * AI图像增强请求
 * 用于客户端本地处理，不直接对应API
 */
data class ImageEnhanceRequest(
    @SerializedName("imageUrl")
    val imageUrl: String,

    @SerializedName("enhanceType")
    val enhanceType: String,

    @SerializedName("intensity")
    val intensity: Float = 1.0f
)

/**
 * AI图像增强响应
 * 用于客户端本地处理，不直接对应API
 */
data class ImageEnhanceResponse(
    @SerializedName("success")
    val success: Boolean,

    @SerializedName("message")
    val message: String?,

    @SerializedName("data")
    val data: EnhanceData?
)

/**
 * 增强结果数据
 */
data class EnhanceData(
    @SerializedName("enhancedImageUrl")
    val enhancedImageUrl: String,

    @SerializedName("processTime")
    val processTime: Long
)

/**
 * 扫描处理请求 (对应API: POST /scan/process)
 */
data class ScanProcessRequest(
    @SerializedName("imageUrl")
    val imageUrl: String,
    
    @SerializedName("options")
    val options: ScanOptions? = null
)

/**
 * 扫描选项
 */
data class ScanOptions(
    @SerializedName("autoCorrect")
    val autoCorrect: Boolean = true,
    
    @SerializedName("filter")
    val filter: String = "enhance"
)

/**
 * 扫描处理响应（后端实际返回的嵌套结构）
 * 后端返回：data.data.taskId（多了一层嵌套）
 */
data class ScanProcessResponse(
    @SerializedName("success")
    val success: Boolean,
    
    @SerializedName("message")
    val message: String,
    
    @SerializedName("data")
    val data: ScanProcessData?
)

/**
 * 扫描处理数据（嵌套在响应内部）
 */
data class ScanProcessData(
    @SerializedName("taskId")
    val taskId: String?,
    
    @SerializedName("imageUrl")
    val imageUrl: String?,
    
    @SerializedName("status")
    val status: String?
)

/**
 * 扫描任务状态响应 (对应API: GET /scan/task/:taskId)
 */
data class ScanTaskStatusResponse(
    @SerializedName("success")
    val success: Boolean,

    @SerializedName("data")
    val data: ScanTaskStatusData?,

    @SerializedName("message")
    val message: String? = null
)

/**
 * 扫描任务状态数据
 */
data class ScanTaskStatusData(
    @SerializedName("taskId")
    val taskId: String?,

    @SerializedName("status")
    val status: String?,

    @SerializedName("progress")
    val progress: Int? = null,

    @SerializedName("resultUrl")
    val resultUrl: String?,

    @SerializedName("resultBase64")
    val resultBase64: String? = null,

    @SerializedName("resultImage")
    val resultImage: String? = null,

    @SerializedName("errorMsg")
    val errorMsg: String? = null
)

// ========== API调用上报相关 ==========

/**
 * 单条API调用上报请求
 */
data class ApiCallReportRequest(
    @SerializedName("reqId")
    val reqId: String?,

    @SerializedName("apiType")
    val apiType: String,

    @SerializedName("functionOption")
    val functionOption: String? = null,

    @SerializedName("status")
    val status: String,

    @SerializedName("responseTimeMs")
    val responseTimeMs: Long? = null,

    @SerializedName("errorCode")
    val errorCode: String? = null,

    @SerializedName("errorMessage")
    val errorMessage: String? = null,

    @SerializedName("documentId")
    val documentId: Long? = null,

    @SerializedName("pageId")
    val pageId: Long? = null
)

/**
 * 批量API调用上报请求
 */
data class ApiCallReportBatchRequest(
    @SerializedName("reports")
    val reports: List<ApiCallReportRequest>
)

/**
 * API调用上报响应
 */
data class ApiCallReportResponse(
    @SerializedName("code")
    val code: Int,

    @SerializedName("success")
    val success: Boolean,

    @SerializedName("message")
    val message: String,

    @SerializedName("data")
    val data: ApiCallReportData? = null
)

/**
 * 批量上报响应数据
 */
data class ApiCallReportData(
    @SerializedName("reported")
    val reported: Int? = null,

    @SerializedName("total")
    val total: Int? = null
)
