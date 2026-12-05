package com.example.lumiscan.data.local.database.mapper

import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.entity.PageEntity
import com.example.lumiscan.data.local.database.model.DocumentWithPages
import com.example.lumiscan.data.remote.dto.DocumentDto
import com.example.lumiscan.data.remote.dto.DocumentMetadataDto
import com.example.lumiscan.data.remote.dto.PageDto
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.domain.model.FilterMode
import com.example.lumiscan.domain.model.Page
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private fun parseDate(dateString: String?): Long {
    if (dateString.isNullOrBlank()) return System.currentTimeMillis()
    return try {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.getDefault())
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        sdf.parse(dateString)?.time ?: System.currentTimeMillis()
    } catch (_: Exception) {
        System.currentTimeMillis()
    }
}

private fun firstNonBlank(vararg values: String?): String? {
    return values.firstOrNull { !it.isNullOrBlank() }?.trim()
}

private fun resolveRemoteFileSize(
    fileSize: Long,
    pages: List<PageDto>?,
    metadata: DocumentMetadataDto?
): Long {
    if (fileSize > 0L) return fileSize

    val pageSizeSum = pages.orEmpty()
        .sumOf { it.fileSize?.takeIf { size -> size > 0L } ?: 0L }
    if (pageSizeSum > 0L) return pageSizeSum

    val metadataSize = metadata?.resolvePreferredFileSizeBytes() ?: 0L
    return metadataSize.takeIf { it > 0L } ?: 0L
}

fun DocumentWithPages.toDomain(): Document {
    return document.toDomain(pages)
}

/**
 * 根据 doc_type 映射到 DocumentType
 */
private fun mapDocType(docType: String?): DocumentType {
    return when (docType) {
        "text" -> DocumentType.TEXT_EXTRACT
        "certificate_id", "certificate_bank", "certificate_household", "certificate_general" -> DocumentType.ID_CARD
        "watermark_removal" -> DocumentType.WATERMARK_REMOVE
        else -> DocumentType.NORMAL
    }
}

fun DocumentEntity.toDomain(pages: List<PageEntity> = emptyList()): Document {
    // 对于 word/excel/pdf/file_other 类型文档，从 pages[0] 获取原文件 URL 作为 attachmentUrl
    // 因为上传时原文件 URL 是作为 files[0].url 发送的，服务端会存到 pages 表
    val attachmentUrl = when (docType) {
        "word", "excel", "pdf", "file_other" -> pages.firstOrNull()?.let { it.ossUrl ?: it.imagePath }
        else -> null
    }

    return Document(
        id = id,
        title = title,
        folderId = folderId,
        createdAt = createdAt,
        updatedAt = updatedAt,
        pages = pages.sortedBy { it.order }.map { it.toDomain() },
        isFavorite = isFavorite, // 使用数据库中的收藏状态（从云端同步）
        pageCount = pageCount.takeIf { it > 0 } ?: pages.size,
        fileSize = fileSize,
        thumbnailUrl = thumbnailUrl, // 持久化的封面URL
        documentType = mapDocType(docType),
        docType = docType,  // 传递原始文档类型，用于Word/Excel/PDF自动切换TAB
        idPhotoId = idPhotoId,
        ocrContent = ocrContent,  // OCR 文字内容（仅 text 类型文档使用）
        attachmentUrl = attachmentUrl  // 附件URL（Word/Excel/PDF原文件）
    )
}

fun PageEntity.toDomain(): Page {
    return Page(
        id = id,
        documentId = documentId,
        imagePath = imagePath,
        thumbPath = thumbPath ?: imagePath,
        order = order,
        filterMode = runCatching { FilterMode.valueOf(filterMode) }.getOrDefault(FilterMode.NONE)
    )
}

fun DocumentDto.toEntity(): DocumentEntity {
    val now = System.currentTimeMillis()
    val coverFromPages = pages?.firstOrNull()?.thumbnailUrl ?: pages?.firstOrNull()?.imageUrl
    val thumb = firstNonBlank(thumbnailUrl, coverImage, coverFromPages)
    val parsedCreated = parseDate(createdAt)
    val parsedUpdated = parseDate(updatedAt)
    val resolvedFileSize = resolveRemoteFileSize(fileSize, pages, metadata)

    val finalPageCount = if (pageCount > 0) pageCount else pages?.size ?: 0

    return DocumentEntity(
        id = id.toString(),
        title = title,
        folderId = folderId?.toString(),
        createdAt = parsedCreated,
        updatedAt = parsedUpdated,
        pageCount = finalPageCount,
        fileSize = resolvedFileSize,
        thumbnailUrl = thumb,
        docType = docType, // 保存文档类型
        idPhotoId = metadata?.idPhotoId,
        ocrContent = ocrContent, // OCR 文字内容（仅 text 类型文档使用）
        isCloud = true,
        cloudId = id,
        isFavorite = isFavorite, // 同步云端收藏状态 (API returns boolean)
        isSynced = true,
        syncStatus = "synced",
        lastSyncedAt = now,
        cloudUpdatedAt = parsedUpdated,
        isDirty = false,
        isDeleted = false,
        syncRetryCount = 0,
        syncError = null
    )
}

fun DocumentDto.toPageEntities(): List<PageEntity> {
    val docId = id.toString()
    return pages?.mapNotNull { page -> page.toEntity(docId) } ?: emptyList()
}

fun PageDto.toEntity(documentId: String): PageEntity? {
    val imagePath = firstNonBlank(imageUrl, processedImage, aiOptimizedImage, originalImage, thumbnailUrl)
        ?: return null

    val orderValue = when {
        order > 0 -> order
        (pageNumber ?: 0) > 0 -> pageNumber!!
        (sortOrder ?: 0) > 0 -> sortOrder!!
        else -> 1
    }

    return PageEntity(
        id = id.toString(),
        documentId = documentId,
        imagePath = imagePath,
        thumbPath = firstNonBlank(thumbnailUrl, aiOptimizedImage, processedImage),
        order = orderValue,
        filterMode = "NONE",
        polygon = null,
        cloudId = id,
        ossUrl = imagePath,
        ossThumbnailUrl = thumbnailUrl,
        isDownloaded = false,
        syncStatus = "synced",
        isDirty = false,
        cloudUpdatedAt = null
    )
}

fun Document.toEntity(
    syncStatus: String = "synced",
    isDirty: Boolean = false,
    isDeleted: Boolean = false
): DocumentEntity {
    val now = System.currentTimeMillis()
    val remoteId = id.toLongOrNull()
    val isCloudDoc = !isDirty && remoteId != null
    return DocumentEntity(
        id = id,
        title = title,
        folderId = folderId,
        createdAt = createdAt,
        updatedAt = updatedAt,
        pageCount = pageCount,
        fileSize = fileSize,
        thumbnailUrl = pages.firstOrNull()?.thumbPath ?: pages.firstOrNull()?.imagePath,
        docType = docType, // 保存文档类型
        idPhotoId = idPhotoId,
        ocrContent = ocrContent, // OCR 文字内容
        isCloud = isCloudDoc,
        cloudId = if (isCloudDoc) remoteId else null,
        isFavorite = isFavorite, // 保持收藏状态
        isSynced = !isDirty,
        syncStatus = syncStatus,
        lastSyncedAt = if (!isDirty) now else null,
        cloudUpdatedAt = if (!isDirty) updatedAt else null,
        isDirty = isDirty,
        isDeleted = isDeleted
    )
}

fun Page.toEntity(): PageEntity {
    return PageEntity(
        id = id,
        documentId = documentId,
        imagePath = imagePath,
        thumbPath = thumbPath,
        order = order,
        filterMode = filterMode.name,
        polygon = null,
        cloudId = id.toLongOrNull(),
        ossUrl = imagePath,
        ossThumbnailUrl = thumbPath,
        isDownloaded = !imagePath.startsWith("http", ignoreCase = true),
        syncStatus = if (imagePath.startsWith("http", ignoreCase = true)) "synced" else "pending",
        isDirty = !imagePath.startsWith("http", ignoreCase = true),
        cloudUpdatedAt = null
    )
}
