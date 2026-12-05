package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 导出模块相关DTO
 */
object ExportDto {

    /**
     * 导出状态响应
     */
    data class ExportStatusResponse(
        @SerializedName("exportId")
        val exportId: String,

        @SerializedName("status")
        val status: String, // processing, completed, failed

        @SerializedName("downloadUrl")
        val downloadUrl: String? = null,

        @SerializedName("expiresAt")
        val expiresAt: String? = null,

        @SerializedName("progress")
        val progress: Int? = null // 0-100
    )

    /**
     * PDF-OCR导出请求
     */
    data class PdfOcrExportRequest(
        @SerializedName("imageUrls")
        val imageUrls: List<String>? = null,

        @SerializedName("ocrLanguage")
        val ocrLanguage: String = "chi_sim+eng" // 中文+英文
    )

    /**
     * PDF-OCR导出响应
     */
    data class PdfOcrExportResponse(
        @SerializedName("pdfUrl")
        val pdfUrl: String? = null,

        @SerializedName("pdfBase64")
        val pdfBase64: String? = null,

        @SerializedName("pageCount")
        val pageCount: Int = 0,

        @SerializedName("hasOcr")
        val hasOcr: Boolean = true
    )

    /**
     * 文档格式信息（服务端返回的格式详情）
     * 服务端返回字段使用下划线命名（如 format_type, file_url）
     */
    data class DocumentFormatInfo(
        @SerializedName("format")
        val format: String, // pdf, word, excel

        @SerializedName("status")
        val status: String, // ready, processing, failed

        @SerializedName("downloadPath")
        val downloadPath: String? = null,

        @SerializedName("fileSize")
        val fileSize: Long? = null,

        @SerializedName("updatedAt")
        val updatedAt: String? = null
    )

    /**
     * 文档格式详情（服务端 formats API 返回的格式对象）
     * 对应 formats: { pdf: {...}, word: {...}, image: { pages: [...] } } 中的每个对象
     */
    data class FormatDetail(
        @SerializedName("id")
        val id: Long? = null,

        @SerializedName("format_type")
        val formatType: String? = null,

        @SerializedName("file_path")
        val filePath: String? = null,

        @SerializedName("file_url")
        val fileUrl: String? = null,

        @SerializedName("file_size")
        val fileSize: Long? = null,

        @SerializedName("mime_type")
        val mimeType: String? = null,

        @SerializedName("convert_status")
        val convertStatus: String? = null, // pending, processing, success, failed

        @SerializedName("convert_error")
        val convertError: String? = null,

        @SerializedName("created_at")
        val createdAt: String? = null,

        @SerializedName("updated_at")
        val updatedAt: String? = null,

        // 仅 image 格式有此字段，包含页面列表
        @SerializedName("pages")
        val pages: List<FormatPageDto>? = null
    ) {
        /**
         * 转换为 DocumentFormatInfo（兼容旧代码）
         */
        fun toFormatInfo(): DocumentFormatInfo {
            return DocumentFormatInfo(
                format = formatType ?: "",
                status = if (convertStatus == "success") "ready" else (convertStatus ?: "unknown"),
                downloadPath = fileUrl,
                fileSize = fileSize,
                updatedAt = updatedAt
            )
        }
    }

    /**
     * 页面信息（formats.image.pages 中的页面对象）
     * 匹配服务端 documentFormat.js 第82-106行的返回结构
     */
    data class FormatPageDto(
        @SerializedName("id")
        val id: Long,

        @SerializedName("pageNumber")
        val pageNumber: Int = 0,

        @SerializedName("docId")
        val docId: Long = 0,

        @SerializedName("thumbnail")
        val thumbnail: String? = null,

        @SerializedName(value = "originalImage", alternate = ["original_image", "original_url"])
        val originalImage: String? = null,

        @SerializedName("processedImage")
        val processedImage: String? = null,

        @SerializedName("aiOptimizedImage")
        val aiOptimizedImage: String? = null,

        @SerializedName("aiOptimizeStatus")
        val aiOptimizeStatus: String? = null,

        @SerializedName("width")
        val width: Int? = null,

        @SerializedName("height")
        val height: Int? = null,

        @SerializedName("fileSize")
        val fileSize: Long? = null,

        @SerializedName("sortOrder")
        val sortOrder: Int = 0,

        @SerializedName("rotation")
        val rotation: Int = 0,

        @SerializedName("enhanceMode")
        val enhanceMode: String? = null,

        @SerializedName("ocrText")
        val ocrText: String? = null,

        @SerializedName("ocrStatus")
        val ocrStatus: String? = null,

        @SerializedName("createdAt")
        val createdAt: String? = null,

        @SerializedName("updatedAt")
        val updatedAt: String? = null
    ) {
        /**
         * 获取最佳图片URL（优先级：AI优化 > 处理后 > 原图）
         */
        fun getBestImageUrl(): String? {
            return aiOptimizedImage?.takeIf { it.isNotBlank() }
                ?: processedImage?.takeIf { it.isNotBlank() }
                ?: originalImage
        }

        /**
         * 获取缩略图URL（优先缩略图，否则使用最佳图片）
         */
        fun getThumbnailUrl(): String? {
            return thumbnail?.takeIf { it.isNotBlank() }
                ?: getBestImageUrl()
        }
    }

    /**
     * 文档格式列表响应（新版：formats 是 Map 结构）
     * 服务端返回结构：{ docId, title, pageCount, docType, formats: { pdf: {...}, image: { pages: [...] } } }
     */
    data class DocumentFormatsMapResponse(
        @SerializedName("docId")
        val docId: Long? = null,

        @SerializedName("title")
        val title: String? = null,

        @SerializedName("pageCount")
        val pageCount: Int? = null,

        @SerializedName("docType")
        val docType: String? = null,

        @SerializedName("originalFileUrl")
        val originalFileUrl: String? = null,

        @SerializedName("formats")
        val formats: Map<String, FormatDetail>? = null
    ) {
        /**
         * 获取格式列表（兼容旧代码）
         */
        fun toFormatList(): List<DocumentFormatInfo> {
            return formats?.map { (key, detail) ->
                detail.toFormatInfo().copy(format = key)
            } ?: emptyList()
        }

        /**
         * 获取指定格式的 URL
         */
        fun getFormatUrl(formatType: String): String? {
            return formats?.get(formatType)?.fileUrl
        }

        /**
         * 获取 image 格式中的页面列表
         */
        fun getPages(): List<FormatPageDto>? {
            return formats?.get("image")?.pages
        }

        /**
         * 获取页面列表（按 sortOrder 排序）
         */
        fun getSortedPages(): List<FormatPageDto> {
            return getPages()?.sortedBy { it.sortOrder } ?: emptyList()
        }
    }

}

