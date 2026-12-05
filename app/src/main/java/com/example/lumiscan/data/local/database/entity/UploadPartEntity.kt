package com.example.lumiscan.data.local.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 上传任务分片（分片级）
 */
@Entity(
    tableName = "upload_parts",
    foreignKeys = [
        ForeignKey(
            entity = UploadTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["task_id"]),
        Index(value = ["task_id", "part_index"], unique = true),
        Index(value = ["part_status"])
    ]
)
data class UploadPartEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0,

    @ColumnInfo(name = "task_id")
    val taskId: Long,

    @ColumnInfo(name = "part_index")
    val partIndex: Int,

    @ColumnInfo(name = "start_offset")
    val startOffset: Long,

    @ColumnInfo(name = "end_offset")
    val endOffset: Long,

    @ColumnInfo(name = "part_size")
    val partSize: Long,

    @ColumnInfo(name = "part_etag")
    val partEtag: String? = null,

    @ColumnInfo(name = "part_status")
    val status: String = STATUS_PENDING,

    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,

    @ColumnInfo(name = "next_retry_at")
    val nextRetryAt: Long = 0L,

    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_UPLOADING = "uploading"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_FAILED = "failed"
    }
}

