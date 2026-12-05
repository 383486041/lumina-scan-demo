package com.example.lumiscan.data.local.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 本地文件缓存实体
 * 用于记录已上传到OSS的文件信息，方便快速访问和同步状态管理
 */
@Entity(tableName = "local_files")
data class LocalFileEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0,

    /**
     * 本地文件路径
     */
    @ColumnInfo(name = "local_path")
    val localPath: String,

    /**
     * OSS文件URL
     */
    @ColumnInfo(name = "oss_url")
    val ossUrl: String? = null,

    /**
     * 文件类型: "image", "document", "avatar"
     */
    @ColumnInfo(name = "file_type")
    val fileType: String,

    /**
     * 文件大小（字节）
     */
    @ColumnInfo(name = "file_size")
    val fileSize: Long,

    /**
     * MIME类型
     */
    @ColumnInfo(name = "mime_type")
    val mimeType: String,

    /**
     * 上传状态: "pending", "uploading", "completed", "failed"
     */
    @ColumnInfo(name = "upload_status")
    val uploadStatus: String = "pending",

    /**
     * 上传进度 (0-100)
     */
    @ColumnInfo(name = "upload_progress")
    val uploadProgress: Int = 0,

    /**
     * 错误信息（上传失败时）
     */
    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,

    /**
     * 关联的文档ID（如果已创建云端文档）
     */
    @ColumnInfo(name = "document_id")
    val documentId: Long? = null,

    /**
     * 创建时间
     */
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    /**
     * 更新时间
     */
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        // 上传状态常量
        const val STATUS_PENDING = "pending"
        const val STATUS_UPLOADING = "uploading"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_FAILED = "failed"

        // 文件类型常量
        const val TYPE_IMAGE = "image"
        const val TYPE_DOCUMENT = "document"
        const val TYPE_AVATAR = "avatar"
    }
}

