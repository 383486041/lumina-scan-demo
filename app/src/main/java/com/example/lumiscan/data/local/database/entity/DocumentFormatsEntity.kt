package com.example.lumiscan.data.local.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 文档格式缓存实体
 * 用于缓存 /documents/:docId/formats 接口返回的数据
 * 包含文档基本信息、各格式状态和页面列表
 */
@Entity(
    tableName = "document_formats_cache",
    indices = [
        Index(value = ["document_id"], unique = true),
        Index(value = ["cache_expires_at"])
    ]
)
data class DocumentFormatsEntity(
    @PrimaryKey
    val id: String,  // UUID

    @ColumnInfo(name = "document_id")
    val documentId: String,  // 云端文档ID

    @ColumnInfo(name = "title")
    val title: String? = null,

    @ColumnInfo(name = "doc_type")
    val docType: String? = null,

    @ColumnInfo(name = "page_count")
    val pageCount: Int = 0,

    @ColumnInfo(name = "original_file_url")
    val originalFileUrl: String? = null,

    // PDF 格式信息
    @ColumnInfo(name = "pdf_url")
    val pdfUrl: String? = null,

    @ColumnInfo(name = "pdf_status")
    val pdfStatus: String? = null,  // success, processing, failed, pending

    @ColumnInfo(name = "pdf_file_size")
    val pdfFileSize: Long? = null,

    // Word 格式信息
    @ColumnInfo(name = "word_url")
    val wordUrl: String? = null,

    @ColumnInfo(name = "word_status")
    val wordStatus: String? = null,

    @ColumnInfo(name = "word_file_size")
    val wordFileSize: Long? = null,

    // Excel 格式信息
    @ColumnInfo(name = "excel_url")
    val excelUrl: String? = null,

    @ColumnInfo(name = "excel_status")
    val excelStatus: String? = null,

    @ColumnInfo(name = "excel_file_size")
    val excelFileSize: Long? = null,

    // 页面列表（JSON序列化）
    @ColumnInfo(name = "pages_json")
    val pagesJson: String? = null,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),

    // 缓存过期时间（默认5分钟）
    @ColumnInfo(name = "cache_expires_at")
    val cacheExpiresAt: Long = System.currentTimeMillis() + CACHE_DURATION_MS
) {
    companion object {
        // 缓存有效期：5分钟
        const val CACHE_DURATION_MS = 5 * 60 * 1000L

        /**
         * 检查缓存是否过期
         */
        fun isExpired(entity: DocumentFormatsEntity?): Boolean {
            if (entity == null) return true
            return System.currentTimeMillis() > entity.cacheExpiresAt
        }
    }

    /**
     * 缓存是否有效
     */
    fun isValid(): Boolean {
        return System.currentTimeMillis() <= cacheExpiresAt
    }

    /**
     * 刷新过期时间
     */
    fun refreshExpiration(): DocumentFormatsEntity {
        return copy(
            cacheExpiresAt = System.currentTimeMillis() + CACHE_DURATION_MS,
            updatedAt = System.currentTimeMillis()
        )
    }
}
