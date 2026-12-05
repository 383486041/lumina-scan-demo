package com.example.lumiscan.data.local.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 转换任务（服务端 taskId 生命周期）
 */
@Entity(
    tableName = "convert_tasks",
    indices = [
        Index(value = ["status"]),
        Index(value = ["next_poll_at"]),
        Index(value = ["expire_at"])
    ]
)
data class ConvertTaskEntity(
    @PrimaryKey
    @ColumnInfo(name = "task_id")
    val taskId: String,

    @ColumnInfo(name = "source_tag")
    val sourceTag: String,

    @ColumnInfo(name = "target_format")
    val targetFormat: String,

    @ColumnInfo(name = "status")
    val status: String = STATUS_PENDING,

    @ColumnInfo(name = "source_document_id")
    val sourceDocumentId: String? = null,

    @ColumnInfo(name = "source_url")
    val sourceUrl: String? = null,

    @ColumnInfo(name = "progress")
    val progress: Int = 0,

    @ColumnInfo(name = "poll_count")
    val pollCount: Int = 0,

    @ColumnInfo(name = "retry_count")
    val retryCount: Int = 0,

    @ColumnInfo(name = "max_retry")
    val maxRetry: Int = 8,

    @ColumnInfo(name = "next_poll_at")
    val nextPollAt: Long = 0L,

    @ColumnInfo(name = "result_url")
    val resultUrl: String? = null,

    @ColumnInfo(name = "local_path")
    val localPath: String? = null,

    @ColumnInfo(name = "error_code")
    val errorCode: String? = null,

    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,

    @ColumnInfo(name = "expire_at")
    val expireAt: Long = System.currentTimeMillis() + MAX_LIFECYCLE_MS,

    @ColumnInfo(name = "notification_sent")
    val notificationSent: Boolean = false,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_PROCESSING = "processing"
        const val STATUS_RETRY_WAITING = "retry_waiting"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_FAILED = "failed"
        const val STATUS_FAILED_TIMEOUT = "failed_timeout"
        const val STATUS_CANCELED = "canceled"

        const val SOURCE_WORD_TO_EXCEL = "word_to_excel"
        const val SOURCE_WORD_TO_PDF = "word_to_pdf"
        const val SOURCE_PDF_TO_WORD = "pdf_to_word"
        const val SOURCE_PDF_TO_EXCEL = "pdf_to_excel"

        const val MAX_LIFECYCLE_MS = 24 * 60 * 60 * 1000L
    }
}

