package com.example.lumiscan.data.local.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 上传任务（文件级）
 */
@Entity(
    tableName = "upload_tasks",
    indices = [
        Index(value = ["batch_id"]),
        Index(value = ["upload_status"]),
        Index(value = ["next_retry_at"])
    ]
)
data class UploadTaskEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0,

    @ColumnInfo(name = "batch_id")
    val batchId: String,

    @ColumnInfo(name = "local_file_id")
    val localFileId: Long? = null,

    @ColumnInfo(name = "local_path")
    val localPath: String,

    @ColumnInfo(name = "file_name")
    val fileName: String,

    @ColumnInfo(name = "file_size")
    val fileSize: Long,

    @ColumnInfo(name = "mime_type")
    val mimeType: String,

    @ColumnInfo(name = "file_type")
    val fileType: String,

    @ColumnInfo(name = "is_multipart")
    val isMultipart: Boolean = false,

    @ColumnInfo(name = "part_size")
    val partSize: Long = 0L,

    @ColumnInfo(name = "total_parts")
    val totalParts: Int = 0,

    @ColumnInfo(name = "completed_parts")
    val completedParts: Int = 0,

    @ColumnInfo(name = "upload_id")
    val uploadId: String? = null,

    @ColumnInfo(name = "upload_status")
    val status: String = STATUS_PENDING,

    @ColumnInfo(name = "upload_progress")
    val progress: Int = 0,

    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,

    @ColumnInfo(name = "max_retry")
    val maxRetry: Int = 8,

    @ColumnInfo(name = "next_retry_at")
    val nextRetryAt: Long = 0L,

    @ColumnInfo(name = "oss_url")
    val ossUrl: String? = null,

    @ColumnInfo(name = "error_code")
    val errorCode: String? = null,

    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_UPLOADING = "uploading"
        const val STATUS_RETRY_WAITING = "retry_waiting"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_FAILED = "failed"
        const val STATUS_CANCELED = "canceled"
    }
}

