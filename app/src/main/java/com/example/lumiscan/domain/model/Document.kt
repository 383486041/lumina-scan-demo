package com.example.lumiscan.domain.model

/**
 * 文档类型
 */
enum class DocumentType {
    NORMAL,              // 普通扫描文档
    TEXT_EXTRACT,        // 文字提取文档
    ID_CARD,             // 证件扫描文档
    WATERMARK_REMOVE,    // 去水印文档
    HANDWRITING_REMOVAL, // 手写擦除文档
    PPT_SCAN,            // PPT扫描文档
    WHITEBOARD_SCAN,     // 白板扫描文档
    HANDWRITING_SCAN     // 手写板扫描文档
}

/**
 * 文档领域模型
 */
data class Document(
    val id: String,
    val title: String,
    val folderId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val pages: List<Page> = emptyList(),
    val isFavorite: Boolean = false,
    val pageCount: Int = pages.size,
    val fileSize: Long = 0,  // 文件大小（字节）
    val documentType: DocumentType = DocumentType.NORMAL,
    val ocrContent: String? = null,  // 文字提取内容（仅 TEXT_EXTRACT 类型使用）
    val thumbnailUrl: String? = null,  // 持久化的封面URL
    val docType: String? = null,  // 文档类型: image, word, excel, pdf, id_photo 等
    val idPhotoId: Int? = null,  // 证件照关联ID（docType=id_photo时使用）
    val attachmentUrl: String? = null  // 附件URL（Word/Excel/PDF等原文件）
)
