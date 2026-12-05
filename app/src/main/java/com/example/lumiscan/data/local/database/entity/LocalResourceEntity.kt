package com.example.lumiscan.data.local.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 本地资源实体
 * 统一管理所有下载到本地的资源（图片、缩略图、导出文件等）
 */
@Entity(
    tableName = "local_resources",
    indices = [
        Index(value = ["cloud_url"], unique = true),
        Index(value = ["local_path"]),
        Index(value = ["resource_type"]),
        Index(value = ["related_document_id"]),
        Index(value = ["status"])
    ]
)
data class LocalResourceEntity(
    @PrimaryKey
    val id: String,  // 资源唯一ID (基于cloudUrl的UUID)

    // 云端信息
    @ColumnInfo(name = "cloud_url")
    val cloudUrl: String,  // 云端原始URL(去除签名参数)

    @ColumnInfo(name = "cloud_etag")
    val cloudETag: String? = null,  // 云端ETag/MD5

    @ColumnInfo(name = "cloud_updated_at")
    val cloudUpdatedAt: Long? = null,  // 云端最后更新时间

    // 本地信息
    @ColumnInfo(name = "local_path")
    val localPath: String,  // 本地存储路径

    @ColumnInfo(name = "file_size")
    val fileSize: Long = 0,  // 文件大小(bytes)

    @ColumnInfo(name = "local_hash")
    val localHash: String? = null,  // 本地文件MD5

    // 分类
    @ColumnInfo(name = "resource_type")
    val resourceType: String,  // image / thumbnail / export_pdf / export_word / export_excel

    @ColumnInfo(name = "related_document_id")
    val relatedDocumentId: String? = null,  // 关联的文档ID

    @ColumnInfo(name = "related_page_id")
    val relatedPageId: String? = null,  // 关联的页面ID

    // 状态
    @ColumnInfo(name = "status")
    val status: String = STATUS_PENDING,  // pending / downloading / ready / error

    @ColumnInfo(name = "download_progress")
    val downloadProgress: Int = 0,  // 下载进度 0-100

    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,  // 错误信息

    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,  // 重试次数

    // 时间戳
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "downloaded_at")
    val downloadedAt: Long? = null,  // 下载完成时间

    @ColumnInfo(name = "last_accessed_at")
    val lastAccessedAt: Long? = null,  // 最后访问时间

    @ColumnInfo(name = "last_validated_at")
    val lastValidatedAt: Long? = null  // 最后校验时间
) {
    companion object {
        // 资源类型
        const val TYPE_IMAGE = "image"
        const val TYPE_THUMBNAIL = "thumbnail"
        const val TYPE_EXPORT_PDF = "export_pdf"
        const val TYPE_EXPORT_WORD = "export_word"
        const val TYPE_EXPORT_EXCEL = "export_excel"

        // 状态
        const val STATUS_PENDING = "pending"
        const val STATUS_DOWNLOADING = "downloading"
        const val STATUS_READY = "ready"
        const val STATUS_ERROR = "error"
    }

    /**
     * 是否已就绪可用
     */
    fun isReady(): Boolean = status == STATUS_READY

    /**
     * 是否正在下载
     */
    fun isDownloading(): Boolean = status == STATUS_DOWNLOADING

    /**
     * 是否下载失败
     */
    fun isError(): Boolean = status == STATUS_ERROR
}
