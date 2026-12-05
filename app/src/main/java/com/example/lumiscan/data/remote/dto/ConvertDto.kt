package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 转换模块相关DTO
 */
object ConvertDto {

    /**
     * 转换请求
     */
    data class ConvertRequest(
        @SerializedName("documentId")
        val documentId: Long
    )

    /**
     * 转换为图片的请求
     */
    data class ConvertToImagesRequest(
        @SerializedName("documentId")
        val documentId: Long,
        
        @SerializedName("format")
        val format: String = "jpg", // jpg 或 png
        
        @SerializedName("dpi")
        val dpi: Int = 300
    )

    /**
     * 转换任务响应
     * 兼容任务式（返回taskId）和即时返回（返回downloadUrl）两种模式
     */
    data class ConvertTaskResponse(
        @SerializedName("taskId")
        val taskId: String? = null,

        @SerializedName("status")
        val status: String? = null, // processing, completed, failed

        @SerializedName("success")
        val success: Boolean? = null,

        @SerializedName("downloadUrl")
        val downloadUrl: String? = null,

        @SerializedName("fileName")
        val fileName: String? = null,

        @SerializedName("fileSize")
        val fileSize: Long? = null,

        @SerializedName("formatId")
        val formatId: Long? = null
    )

    /**
     * 转换状态响应
     */
    data class ConvertStatusResponse(
        @SerializedName("taskId")
        val taskId: String,

        @SerializedName("status")
        val status: String, // processing, completed, failed

        @SerializedName("resultUrl")
        val resultUrl: String? = null,

        @SerializedName("progress")
        val progress: Int? = null, // 0-100

        @SerializedName("error")
        val error: String? = null
    )

    // ========== API v1.2 新增接口 ==========

    /**
     * PDF合并请求
     * API: POST /convert/pdf-merge
     */
    data class PdfMergeRequest(
        @SerializedName("fileUrls")
        val fileUrls: List<String>,

        @SerializedName("outputName")
        val outputName: String? = null,

        @SerializedName("strict")
        val strict: Boolean? = false
    )

    /**
     * PDF合并响应
     */
    data class PdfMergeResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("message")
        val message: String,

        @SerializedName("data")
        val data: PdfMergeData
    )

    /**
     * PDF合并数据
     */
    data class PdfMergeData(
        @SerializedName("downloadUrl")
        val downloadUrl: String,

        @SerializedName("fileName")
        val fileName: String,

        @SerializedName("fileSize")
        val fileSize: Long,

        @SerializedName("pageCount")
        val pageCount: Int,

        @SerializedName("sourceCount")
        val sourceCount: Int
    )

    /**
     * 图片转PDF请求
     * API: POST /convert/image-to-pdf
     */
    data class ImageToPdfRequest(
        @SerializedName("fileUrls")
        val fileUrls: List<String>,

        @SerializedName("language")
        val language: String? = "chi_sim+eng",

        @SerializedName("optimize")
        val optimize: Int? = 3,

        @SerializedName("outputName")
        val outputName: String? = null,

        @SerializedName("exportText")
        val exportText: Boolean? = true,

        @SerializedName("rotatePages")
        val rotatePages: Boolean? = true,

        @SerializedName("deskew")
        val deskew: Boolean? = true,

        @SerializedName("clean")
        val clean: Boolean? = false
    )

    /**
     * 图片转PDF响应
     */
    data class ImageToPdfResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("message")
        val message: String,

        @SerializedName("data")
        val data: ImageToPdfData
    )

    /**
     * 图片转PDF数据
     */
    data class ImageToPdfData(
        @SerializedName("downloadUrl")
        val downloadUrl: String,

        @SerializedName("fileName")
        val fileName: String,

        @SerializedName("fileSize")
        val fileSize: Long,

        @SerializedName("pageCount")
        val pageCount: Int,

        @SerializedName("sidecarUrl")
        val sidecarUrl: String? = null,

        @SerializedName("warnings")
        val warnings: List<String>? = null
    )

    /**
     * Word转PDF请求
     * API: POST /convert/word-to-pdf
     */
    data class WordToPdfRequest(
        @SerializedName("fileUrl")
        val fileUrl: String,

        @SerializedName("documentId")
        val documentId: Long? = null
    )

    /**
     * Word转PDF响应
     * API: POST /convert/word-to-pdf
     *
     * 兼容任务式和即时返回两种结构
     */
    data class WordToPdfResponse(
        @SerializedName("taskId")
        val taskId: String? = null,

        @SerializedName("status")
        val status: String? = null,

        @SerializedName("success")
        val success: Boolean? = null,

        @SerializedName("downloadUrl")
        val downloadUrl: String? = null,

        @SerializedName("fileName")
        val fileName: String? = null,

        @SerializedName("fileSize")
        val fileSize: Long? = null,

        @SerializedName("processTime")
        val processTime: Long? = null,

        @SerializedName("formatId")
        val formatId: Long? = null
    )

    // ========== API v1.2 P2 新增接口 ==========

    /**
     * PDF转Excel请求（支持fileUrl）
     * API: POST /convert/pdf-to-excel
     */
    data class PdfToExcelRequest(
        @SerializedName("fileUrl")
        val fileUrl: String,

        @SerializedName("documentId")
        val documentId: Long? = null
    )

    /**
     * PDF转Word请求（增强版 - 支持更多参数）
     * API: POST /convert/pdf-to-word
     */
    data class PdfToWordRequest(
        @SerializedName("fileUrl")
        val fileUrl: String,

        @SerializedName("documentId")
        val documentId: Long? = null,

        @SerializedName("mode")
        val mode: String? = "auto",  // auto, direct, ocr, mixed

        @SerializedName("ocrLanguage")
        val ocrLanguage: String? = "chi_sim+eng"
    )

    /**
     * PDF转Word（LibreOffice版本）请求
     * API: POST /convert/pdf-to-word2
     */
    data class PdfToWordLibreRequest(
        @SerializedName("fileUrl")
        val fileUrl: String,

        @SerializedName("documentId")
        val documentId: Long? = null
    )

    /**
     * 批量PDF转Word请求
     * API: POST /convert/batch-pdf-to-word
     */
    data class BatchPdfToWordRequest(
        @SerializedName("fileUrls")
        val fileUrls: List<String>,

        @SerializedName("mode")
        val mode: String? = "auto",

        @SerializedName("ocrLanguage")
        val ocrLanguage: String? = "chi_sim+eng"
    )

    /**
     * 批量转换响应
     */
    data class BatchConvertResponse(
        @SerializedName("tasks")
        val tasks: List<BatchConvertTask>,

        @SerializedName("totalCount")
        val totalCount: Int,

        @SerializedName("successCount")
        val successCount: Int? = null,

        @SerializedName("failedCount")
        val failedCount: Int? = null
    )

    /**
     * 批量转换任务项
     */
    data class BatchConvertTask(
        @SerializedName("taskId")
        val taskId: String,

        @SerializedName("fileUrl")
        val fileUrl: String,

        @SerializedName("status")
        val status: String
    )

    /**
     * Word合并请求
     * API: POST /convert/word-merge
     */
    data class WordMergeRequest(
        @SerializedName("fileUrls")
        val fileUrls: List<String>,

        @SerializedName("documentId")
        val documentId: Long? = null,

        @SerializedName("outputName")
        val outputName: String? = null
    )

    /**
     * Word合并响应
     */
    data class WordMergeResponse(
        @SerializedName("success")
        val success: Boolean,

        @SerializedName("message")
        val message: String,

        @SerializedName("data")
        val data: WordMergeData
    )

    /**
     * Word合并数据
     */
    data class WordMergeData(
        @SerializedName("downloadUrl")
        val downloadUrl: String,

        @SerializedName("fileName")
        val fileName: String,

        @SerializedName("fileSize")
        val fileSize: Long,

        @SerializedName("pageCount")
        val pageCount: Int? = null
    )

    /**
     * Word转Excel请求
     * API: POST /convert/word-to-excel
     */
    data class WordToExcelRequest(
        @SerializedName("fileUrl")
        val fileUrl: String,

        @SerializedName("documentId")
        val documentId: Long? = null
    )

    /**
     * 支持的转换格式响应
     * API: GET /convert/formats
     */
    data class ConvertFormatsResponse(
        @SerializedName("formats")
        val formats: List<ConvertFormat>
    )

    /**
     * 转换格式信息
     */
    data class ConvertFormat(
        @SerializedName("source")
        val source: String,  // 源格式（如 pdf, word, image）

        @SerializedName("target")
        val target: List<String>,  // 可转换的目标格式列表

        @SerializedName("description")
        val description: String? = null
    )

    /**
     * LibreOffice状态响应
     * API: GET /convert/check-libreoffice
     */
    data class LibreOfficeStatusResponse(
        @SerializedName("available")
        val available: Boolean,

        @SerializedName("version")
        val version: String? = null,

        @SerializedName("path")
        val path: String? = null,

        @SerializedName("error")
        val error: String? = null
    )

    /**
     * 转换模式常量
     */
    object ConvertMode {
        const val AUTO = "auto"        // 自动选择最优模式
        const val DIRECT = "direct"    // 直接转换（保留原始格式）
        const val OCR = "ocr"          // OCR模式（扫描件）
        const val MIXED = "mixed"      // 混合模式
    }
}

