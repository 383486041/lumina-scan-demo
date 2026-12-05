package com.example.lumiscan.data.local.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 同步队列表，记录待上传/下载的任务。
 */
@Entity(tableName = "sync_queue")
data class SyncQueueEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val entityType: String,           // document / page / folder
    val entityId: String,
    val operation: String,            // create / update / delete
    val createdAt: Long,
    val priority: String = "medium",  // high / medium / low
    val retryCount: Int = 0,
    val lastError: String? = null,
    val metadata: String? = null
)
