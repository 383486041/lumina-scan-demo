package com.example.lumiscan.data.local.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 同步日志表，用于记录每次同步的基本信息。
 */
@Entity(tableName = "sync_logs")
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val syncType: String,             // full / incremental
    val direction: String,            // upload / download / mixed
    val startedAt: Long,
    val completedAt: Long? = null,
    val status: String,               // success / failed / cancelled
    val documentCount: Int = 0,
    val pageCount: Int = 0,
    val errorMessage: String? = null
)
