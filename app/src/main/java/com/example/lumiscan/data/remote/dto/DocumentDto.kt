package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 文档 DTO（与 API_CLIENT.md 保持一致）
 *
 * 注意：服务端返回的字段名可能是驼峰或下划线命名，这里同时支持两种格式
 */
data class DocumentDto(
    @SerializedName("id")
    val id: Long,

    @SerializedName("title")
    val title: String,

    @SerializedName("folderId")
    val folderId: Long? = null,

    @SerializedName(value = "docType", alternate = ["doc_type"])
    val docType: String? = null, // 文档类型: image, text, certificate_id, certificate_bank, certificate_household, certificate_general, id_photo

    @SerializedName(value = "ocrContent", alternate = ["ocr_content"])
    val ocrContent: String? = null, // OCR 文字内容（仅 text 类型文档使用）

    @SerializedName(value = "pageCount", alternate = ["page_count"])
    val pageCount: Int = 0,

    @SerializedName(value = "fileSize", alternate = ["file_size"])
    val fileSize: Long = 0,

    @SerializedName(value = "thumbnailUrl", alternate = ["thumbnail_url", "thumbnail"])
    val thumbnailUrl: String? = null,

    // 兼容后端 cover_image/coverUrl 字段（最近列表返回）
    @SerializedName(value = "coverUrl", alternate = ["cover_image", "coverImage"])
    val coverImage: String? = null,

    @SerializedName(value = "isFavorite", alternate = ["is_favorite"])
    val isFavorite: Boolean = false, // API returns boolean

    @SerializedName(value = "createdAt", alternate = ["created_at"])
    val createdAt: String = "",

    @SerializedName(value = "updatedAt", alternate = ["updated_at"])
    val updatedAt: String = "",

    @SerializedName("pages")
    val pages: List<PageDto>? = null,

    @SerializedName("formats")
    val formats: Map<String, FormatDto>? = null, // 文档格式（如 text, pdf 等）

    @SerializedName("metadata")
    val metadata: DocumentMetadataDto? = null, // 文档元数据（包含客户端上报的 word_url, excel_url 等）

    // 兼容服务端返回的 url 和 originalUrl 字段
    @SerializedName("url")
    val url: String? = null,

    @SerializedName("originalUrl")
    val originalUrl: String? = null,

    @SerializedName("fileFormat")
    val fileFormat: String? = null
)

/**
 * 文档 metadata DTO
 * 用于解析服务端返回的 metadata 字段，包含客户端上报的 Word/Excel URL
 */
data class DocumentMetadataDto(
    @SerializedName("source")
    val source: String? = null,

    @SerializedName("has_images")
    val hasImages: Boolean? = null,

    @SerializedName("merge_display")
    val mergeDisplay: Int? = null,

    @SerializedName("word_url")
    val wordUrl: String? = null,

    @SerializedName("excel_url")
    val excelUrl: String? = null,

    @SerializedName(value = "idPhotoId", alternate = ["id_photo_id"])
    val idPhotoId: Int? = null,

    @SerializedName(value = "fileSize", alternate = ["file_size"])
    val fileSize: Long? = null,

    @SerializedName(value = "standardKb", alternate = ["standard_kb"])
    val standardKb: Long? = null,

    @SerializedName(value = "standard", alternate = ["standardExport", "standard_export"])
    val standard: IdPhotoExportAssetDto? = null,

    @SerializedName(value = "hd", alternate = ["hdExport", "hd_export"])
    val hd: IdPhotoExportAssetDto? = null,

    @SerializedName(value = "exportUrls", alternate = ["export_urls"])
    val exportUrls: IdPhotoExportUrlsDto? = null
) {
    /**
     * 解析 metadata 中可用的文件大小（字节）
     * 优先 file_size，其次标准图 kb，再次高清图 kb
     */
    fun resolvePreferredFileSizeBytes(): Long? {
        val directBytes = listOf(
            fileSize,
            standard?.fileSize,
            exportUrls?.standard?.fileSize,
            hd?.fileSize,
            exportUrls?.hd?.fileSize
        ).firstOrNull { (it ?: 0L) > 0L }
        if (directBytes != null) return directBytes

        val kb = listOf(
            standard?.kb,
            exportUrls?.standard?.kb,
            standardKb,
            hd?.kb,
            exportUrls?.hd?.kb
        ).firstOrNull { (it ?: 0L) > 0L } ?: return null

        return kb * 1024L
    }
}

/**
 * 证件照导出资源信息（metadata 兼容解析）
 */
data class IdPhotoExportAssetDto(
    @SerializedName(value = "url", alternate = ["exportUrl", "layoutUrl"])
    val url: String? = null,

    @SerializedName(value = "kb", alternate = ["sizeKb", "size_kb"])
    val kb: Long? = null,

    @SerializedName(value = "fileSize", alternate = ["file_size", "bytes"])
    val fileSize: Long? = null
)

/**
 * 证件照导出资源集合（metadata 兼容解析）
 */
data class IdPhotoExportUrlsDto(
    @SerializedName("standard")
    val standard: IdPhotoExportAssetDto? = null,

    @SerializedName("hd")
    val hd: IdPhotoExportAssetDto? = null,

    @SerializedName("layout")
    val layout: IdPhotoExportAssetDto? = null
)

/**
 * 文档格式 DTO（用于 OCR 结果等）
 */
data class FormatDto(
    @SerializedName("id")
    val id: Long? = null,

    @SerializedName("format_type")
    val formatType: String? = null,

    @SerializedName("file_path")
    val filePath: String? = null,

    @SerializedName("file_size")
    val fileSize: Long? = null,

    @SerializedName("mime_type")
    val mimeType: String? = null,

    @SerializedName("convert_status")
    val convertStatus: String? = null, // pending, processing, success, failed

    @SerializedName("convert_error")
    val convertError: String? = null,

    @SerializedName("created_at")
    val createdAt: String? = null
) {
    /**
     * 获取下载 URL
     * 如果 filePath 以 http:// 或 https:// 开头，直接返回
     * 否则拼接 OSS 基础 URL
     */
    fun getDownloadUrl(ossBaseUrl: String = "https://your-oss-bucket.oss-cn-hangzhou.aliyuncs.com"): String? {
        val path = filePath ?: return null
        return if (path.startsWith("http://") || path.startsWith("https://")) {
            path
        } else {
            "$ossBaseUrl/$path"
        }
    }

    /**
     * 是否转换成功
     */
    fun isSuccess(): Boolean = convertStatus == "success"

    /**
     * 是否正在处理
     */
    fun isProcessing(): Boolean = convertStatus == "processing" || convertStatus == "pending"

    /**
     * 是否失败
     */
    fun isFailed(): Boolean = convertStatus == "failed"
}

/**
 * 文档页面列表响应
 * 对应 API: GET /documents/:id/pages
 *
 * API 实际返回格式: {"success": true, "data": [...页面数据...]}
 */
data class DocumentPagesResponse(
    @SerializedName("success")
    val success: Boolean = false,

    // 使用 "data" 直接匹配 API 返回的字段名，不使用 alternate 避免混淆
    @SerializedName("data")
    val data: List<PageDto> = emptyList()
) {
    // 兼容性属性，方便现有代码访问
    val pages: List<PageDto> get() = data
}

/**
 * 页面 DTO
 *
 * 注意：服务端返回的字段名可能是驼峰或下划线命名，这里同时支持两种格式
 */
data class PageDto(
    @SerializedName("id")
    val id: Long,

    @SerializedName(value = "documentId", alternate = ["document_id"])
    val documentId: Long = 0,

    @SerializedName(value = "imageUrl", alternate = ["image_url"])
    val imageUrl: String = "",

    @SerializedName(value = "thumbnailUrl", alternate = ["thumbnail_url"])
    val thumbnailUrl: String? = null,

    // 兼容 create-from-files 返回的字段（驼峰和下划线命名）
    @SerializedName(value = "originalImageUrl", alternate = ["original_image", "original_image_url"])
    val originalImage: String? = null,

    @SerializedName(value = "processedImageUrl", alternate = ["processed_image", "processed_image_url"])
    val processedImage: String? = null,

    @SerializedName(value = "aiOptimizedImageUrl", alternate = ["ai_optimized_image", "ai_optimized_image_url"])
    val aiOptimizedImage: String? = null,

    @SerializedName(value = "order", alternate = ["sort_order"])
    val order: Int = 0,

    @SerializedName(value = "pageNumber", alternate = ["page_number"])
    val pageNumber: Int? = null,

    @SerializedName(value = "sortOrder")
    val sortOrder: Int? = null,

    @SerializedName("width")
    val width: Int? = null,

    @SerializedName("height")
    val height: Int? = null,

    @SerializedName(value = "fileSize", alternate = ["file_size"])
    val fileSize: Long? = null
)

/**
 * 创建文档请求
 */
data class CreateDocumentRequest(
    @SerializedName("title")
    val title: String,

    @SerializedName("folderId")
    val folderId: Long? = null,

    @SerializedName("pages")
    val pages: List<CreatePageRequest>
)

/**
 * 创建页面请求
 * 对应 API: POST /documents/:id/pages
 * 支持驼峰和下划线命名
 */
data class CreatePageRequest(
    @SerializedName("url")
    val imageUrl: String,

    @SerializedName("position")
    val order: Int = -1,  // -1 表示添加到末尾

    @SerializedName("originalUrl")
    val originalImageUrl: String? = null,

    @SerializedName("processedUrl")
    val processedUrl: String? = null,

    @SerializedName("thumbnailUrl")
    val thumbnailUrl: String? = null,

    @SerializedName("processType")
    val processType: String? = null,

    @SerializedName("fileSize")
    val fileSize: Long? = null,

    @SerializedName("mimeType")
    val mimeType: String? = null
)

/**
 * 页面排序请求
 */
data class ReorderPagesRequest(
    @SerializedName("pageIds")
    val pageIds: List<Long>
)

/**
 * 更新文档请求
 */
data class UpdateDocumentRequest(
    @SerializedName("title")
    val title: String? = null,

    @SerializedName("folderId")
    val folderId: String? = null,

    @SerializedName("isFavorite")
    val isFavorite: Boolean? = null,

    @SerializedName("metadata")
    val metadata: DocumentMetadataUpdate? = null
)

/**
 * 文档 metadata 更新请求
 * 用于客户端上报生成的 Word/Excel 格式文件 URL
 */
data class DocumentMetadataUpdate(
    @SerializedName("word_url")
    val wordUrl: String? = null,

    @SerializedName("excel_url")
    val excelUrl: String? = null
)

/**
 * 文档列表响应
 */
data class DocumentListResponse(
    @SerializedName("list")
    val list: List<DocumentDto>,

    @SerializedName("pagination")
    val pagination: PaginationDto?
)

/**
 * 切换收藏状态响应
 * API 返回结构: { success: true, data: { documentId, isFavorite, favoriteCount } }
 */
data class ToggleFavoriteResponse(
    @SerializedName("success")
    val success: Boolean = false,

    @SerializedName("data")
    val data: ToggleFavoriteData? = null
) {
    // 便捷属性，直接获取收藏状态
    val isFavorite: Boolean
        get() = data?.isFavorite ?: false
}

data class ToggleFavoriteData(
    @SerializedName("documentId")
    val documentId: Long? = null,

    @SerializedName("isFavorite")
    val isFavorite: Boolean = false,

    @SerializedName("favoriteCount")
    val favoriteCount: Int = 0
)

/**
 * 分页信息
 */
data class PaginationDto(
    @SerializedName("page")
    val page: Int,

    @SerializedName("pageSize")
    val pageSize: Int,

    @SerializedName("total")
    val total: Int,

    @SerializedName("totalPages")
    val totalPages: Int,

    @SerializedName("hasMore")
    val hasMore: Boolean = false
)

/**
 * 批量删除请求
 */
data class BatchDeleteRequest(
    @SerializedName("documentIds")
    val documentIds: List<Long>
)

/**
 * create-from-files 请求
 *
 * **证件类型说明**:
 * - `certificate_id` (身份证): 必须提供 3 张图片，metadata.imageType 分别为 "front"(正面)、"back"(反面)、"composite"(合成)
 * - `certificate_bank` (银行卡): 至少 1 张图片
 * - `certificate_household` (户口本): 至少 1 张图片
 * - `certificate_general` (通用证件): 至少 1 张图片
 * - `image` (普通图片): 默认类型，无特殊要求
 */
data class CreateFromFilesRequest(
    @SerializedName("doc_name")
    val docName: String,

    @SerializedName("doc_type")
    val docType: String = CertificateType.IMAGE,

    @SerializedName("folder_id")
    val folderId: Long? = null,

    @SerializedName("files")
    val files: List<CreateFromFilesFile>,

    @SerializedName("merge_display")
    val mergeDisplay: Boolean? = null,

    @SerializedName("tags")
    val tags: List<String>? = null
)

/**
 * create-from-files 文件条目
 */
data class CreateFromFilesFile(
    @SerializedName("url")
    val url: String,

    @SerializedName("original_url")
    val originalUrl: String? = null,

    @SerializedName("processed_url")
    val processedUrl: String? = null,

    @SerializedName("thumbnail_url")
    val thumbnailUrl: String? = null,

    @SerializedName("width")
    val width: Int? = null,

    @SerializedName("height")
    val height: Int? = null,

    @SerializedName("file_size")
    val fileSize: Long? = null,

    @SerializedName("enhance_mode")
    val enhanceMode: String? = null,

    @SerializedName("process_type")
    val processType: String? = null,

    @SerializedName("page_number")
    val pageNumber: Int? = null,

    /**
     * 文件元数据
     * - 对于证件类型文档，应包含 "image_type" 字段，可使用 FileMetadata.toMap() 生成
     * - 例如: metadata = FileMetadata(imageType = FileMetadata.IMAGE_TYPE_FRONT).toMap()
     */
    @SerializedName("metadata")
    val metadata: Map<String, Any>? = null,

    @SerializedName("mime_type")
    val mimeType: String? = null,

    @SerializedName("type")
    val type: String? = "page"
)

/**
 * create-from-files 响应
 *
 * 服务端返回结构:
 * ```json
 * {
 *   "code": 0,
 *   "data": {
 *     "success": true,
 *     "data": {
 *       "id": 1422,
 *       "documentId": 1422,
 *       "title": "...",
 *       ...
 *     }
 *   }
 * }
 * ```
 */
data class CreateFromFilesResponse(
    @SerializedName("success")
    val success: Boolean? = null,

    @SerializedName("data")
    val data: CreateFromFilesData? = null
) {
    // 便捷属性，直接获取 documentId
    val documentId: Long?
        get() = data?.documentId ?: data?.id

    val docType: String?
        get() = data?.docType

    val pageCount: Int?
        get() = data?.pageCount

    val coverUrl: String?
        get() = data?.coverUrl
}

/**
 * create-from-files 响应数据
 */
data class CreateFromFilesData(
    @SerializedName("id")
    val id: Long? = null,

    @SerializedName("documentId")
    val documentId: Long? = null,

    @SerializedName("title")
    val title: String? = null,

    @SerializedName("docType")
    val docType: String? = null,

    @SerializedName("fileFormat")
    val fileFormat: String? = null,

    @SerializedName("pageCount")
    val pageCount: Int? = null,

    @SerializedName("coverUrl")
    val coverUrl: String? = null,

    @SerializedName("url")
    val url: String? = null,

    @SerializedName("originalUrl")
    val originalUrl: String? = null,

    @SerializedName("thumbnail")
    val thumbnail: String? = null,

    @SerializedName("fileSize")
    val fileSize: Long? = null,

    @SerializedName("createdAt")
    val createdAt: String? = null,

    @SerializedName("updatedAt")
    val updatedAt: String? = null,

    @SerializedName("pages")
    val pages: List<CreateFromFilesPageData>? = null
)

/**
 * create-from-files 响应中的页面数据
 */
data class CreateFromFilesPageData(
    @SerializedName("id")
    val id: Long? = null,

    @SerializedName("pageNumber")
    val pageNumber: Int? = null,

    @SerializedName("imageUrl")
    val imageUrl: String? = null,

    @SerializedName("thumbnailUrl")
    val thumbnailUrl: String? = null,

    @SerializedName("originalImageUrl")
    val originalImageUrl: String? = null,

    @SerializedName("processedImageUrl")
    val processedImageUrl: String? = null,

    @SerializedName("aiOptimizedImageUrl")
    val aiOptimizedImageUrl: String? = null
)

/**
 * 添加页面响应（服务端返回 success + data.pageId）
 */
data class AddPageResponse(
    @SerializedName("success")
    val success: Boolean = false,

    @SerializedName("data")
    val data: AddPageData? = null
)

data class AddPageData(
    @SerializedName("pageId")
    val pageId: Long? = null,

    @SerializedName("message")
    val message: String? = null
)

/**
 * 触发 OCR 响应
 */
data class TriggerOcrResponse(
    @SerializedName("taskId")
    val taskId: String? = null,

    @SerializedName("status")
    val status: String? = null // processing, success, failed
)

/**
 * OCR Finalize 请求
 * 对应 API: POST /documents/{id}/ocr/finalize
 */
data class FinalizeOcrRequest(
    @SerializedName("text")
    val text: String? = null  // 可选：客户端聚合的文本，不传则由服务端从数据库聚合
)

/**
 * OCR Finalize 响应
 */
data class FinalizeOcrResponse(
    @SerializedName("documentId")
    val documentId: Long? = null,

    @SerializedName("textFormat")
    val textFormat: TextFormatInfo? = null
)

/**
 * 文本格式信息
 */
data class TextFormatInfo(
    @SerializedName("id")
    val id: Long? = null,

    @SerializedName("formatType")
    val formatType: String? = null,

    @SerializedName("filePath")
    val filePath: String? = null,

    @SerializedName("fileSize")
    val fileSize: Long? = null,

    @SerializedName("status")
    val status: String? = null
)

/**
 * OSS 上传 Token
 */
data class OssTokenResponse(
    @SerializedName("success")
    val success: Boolean,

    @SerializedName("accessKeyId")
    val accessKeyId: String,

    @SerializedName("accessKeySecret")
    val accessKeySecret: String,

    @SerializedName("stsToken")
    val stsToken: String,

    @SerializedName("bucket")
    val bucket: String,

    @SerializedName("region")
    val region: String,

    @SerializedName("expiration")
    val expiration: String,

    @SerializedName("uploadPath")
    val uploadPath: String,

    @SerializedName("ossBaseUrl")
    val ossBaseUrl: String,

    @SerializedName("cdnDomain")
    val cdnDomain: String? = null
)

/**
 * 创建文档格式请求
 * 对应 API: POST /documents/{docId}/formats
 * 用于客户端上传格式文件（PDF/Word/Excel）后创建格式记录
 */
data class CreateFormatRequest(
    @SerializedName("formatType")
    val formatType: String,  // word, excel, pdf

    @SerializedName("fileUrl")
    val fileUrl: String,

    @SerializedName("fileSize")
    val fileSize: Long? = null,

    @SerializedName("filePath")
    val filePath: String? = null,

    @SerializedName("generatedBy")
    val generatedBy: String = "client"
)

/**
 * 创建文档格式响应
 * 对应 API: POST /documents/{docId}/formats
 */
data class CreateFormatResponse(
    @SerializedName("success")
    val success: Boolean = false,

    @SerializedName("data")
    val data: CreateFormatData? = null
)

/**
 * 创建文档格式响应数据
 */
data class CreateFormatData(
    @SerializedName("id")
    val id: Long? = null,

    @SerializedName("format_type")
    val formatType: String? = null,

    @SerializedName("file_path")
    val filePath: String? = null,

    @SerializedName("file_url")
    val fileUrl: String? = null,

    @SerializedName("file_size")
    val fileSize: Long? = null
)

// ========== API v1.2 新增DTO ==========

/**
 * 复制文档请求
 * API: POST /documents/:documentId/copy
 */
data class CopyDocumentRequest(
    @SerializedName("targetFolderId")
    val targetFolderId: Long,

    @SerializedName("title")
    val title: String? = null
)

/**
 * 复制文档响应
 */
data class CopyDocumentResponse(
    @SerializedName("id")
    val id: Long,

    @SerializedName("title")
    val title: String
)

/**
 * 批量移动文档请求
 * API: POST /documents/batch-move
 */
data class BatchMoveRequest(
    @SerializedName("documentIds")
    val documentIds: List<Long>,

    @SerializedName("targetFolderId")
    val targetFolderId: Long
)

/**
 * 证件类型文件元数据
 * 用于 certificate_id (身份证), certificate_bank (银行卡), certificate_household (户口本) 等证件类型
 *
 * **使用示例**:
 * ```kotlin
 * // 身份证正面
 * val frontMetadata = FileMetadata(imageType = FileMetadata.IMAGE_TYPE_FRONT)
 * CreateFromFilesFile(
 *     url = "https://...",
 *     metadata = frontMetadata.toMap()
 * )
 * ```
 */
data class FileMetadata(
    @SerializedName("image_type")
    val imageType: String  // "front" (正面), "back" (反面), "composite" (合成)
) {
    companion object {
        const val IMAGE_TYPE_FRONT = "front"       // 正面
        const val IMAGE_TYPE_BACK = "back"         // 反面
        const val IMAGE_TYPE_COMPOSITE = "composite"  // 合成图
    }

    /**
     * 转换为 Map，用于传给 CreateFromFilesFile.metadata
     */
    fun toMap(): Map<String, Any> = mapOf("image_type" to imageType)
}

/**
 * 证件类型常量
 * 用于 CreateFromFilesRequest.docType 字段
 */
object CertificateType {
    const val IMAGE = "image"                          // 普通图片文档
    const val TEXT = "text"                            // 文本文档（OCR）
    const val CERTIFICATE_ID = "certificate_id"        // 身份证（需要3张图片：front, back, composite）
    const val CERTIFICATE_BANK = "certificate_bank"    // 银行卡
    const val CERTIFICATE_HOUSEHOLD = "certificate_household"  // 户口本
    const val CERTIFICATE_GENERAL = "certificate_general"      // 通用证件
}
