package com.example.lumiscan.data.local.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import androidx.room.Index

/**
 * 页面数据库实体
 */
@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["documentId"])]
)
data class PageEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val imagePath: String,
    val thumbPath: String?,
    val order: Int,
    val filterMode: String = "NONE",  // NONE/AUTO/BW/COLOR/PHOTO
    val polygon: String? = null,      // JSON格式: [[x,y],[x,y],[x,y],[x,y]]

    // 云端字段
    val cloudId: Long? = null,
    val ossUrl: String? = null,
    val ossThumbnailUrl: String? = null,

    // 同步字段
    val isDownloaded: Boolean = false,
    val syncStatus: String = "pending", // pending/uploading/synced/failed
    val isDirty: Boolean = false,
    val cloudUpdatedAt: Long? = null,

    // 原图路径（用于手写擦除等需要保留原图的场景）
    val originalImagePath: String? = null
)
