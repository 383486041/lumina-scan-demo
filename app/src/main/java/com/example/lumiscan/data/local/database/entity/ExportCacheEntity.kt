package com.example.lumiscan.data.local.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 导出缓存实体
 * 管理PDF/Word/Excel等导出文件的缓存
 */
@Entity(
    tableName = "export_cache",
    indices = [
        Index(value = ["document_id", "format"], unique = true),
        Index(value = ["source_hash"]),
        Index(value = ["created_at"])
    ]
)
data class ExportCacheEntity(
    @PrimaryKey
    val id: String,  // UUID

    @ColumnInfo(name = "document_id")
    val documentId: String,  // 关联文档ID

    @ColumnInfo(name = "format")
    val format: String,  // pdf / word / excel

    @ColumnInfo(name = "local_path")
    val localPath: String,  // 本地文件路径

    @ColumnInfo(name = "source_hash")
    val sourceHash: String,  // 源图片组合的hash，用于校验缓存有效性

    @ColumnInfo(name = "file_size")
    val fileSize: Long = 0,  // 文件大小(bytes)

    @ColumnInfo(name = "page_count")
    val pageCount: Int = 0,  // 页数

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "last_accessed_at")
    val lastAccessedAt: Long? = null  // 最后访问时间
) {
    companion object {
        // 导出格式
        const val FORMAT_PDF = "pdf"
        const val FORMAT_WORD = "word"
        const val FORMAT_EXCEL = "excel"

        // 文件扩展名
        fun getExtension(format: String): String = when (format) {
            FORMAT_PDF -> "pdf"
            FORMAT_WORD -> "docx"
            FORMAT_EXCEL -> "xlsx"
            else -> format
        }

        // MIME类型
        fun getMimeType(format: String): String = when (format) {
            FORMAT_PDF -> "application/pdf"
            FORMAT_WORD -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            FORMAT_EXCEL -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            else -> "application/octet-stream"
        }
    }

    /**
     * 检查缓存是否仍然有效
     * @param currentSourceHash 当前源图片的hash
     */
    fun isValid(currentSourceHash: String): Boolean {
        return sourceHash == currentSourceHash
    }
}
