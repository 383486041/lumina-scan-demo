package com.example.lumiscan.data.local.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 文档数据库实体
 * 本地缓存了远程文档的基础信息，字段需与 Room 生成的 DAO 一致。
 */
@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val folderId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val pageCount: Int = 0,
    val fileSize: Long = 0,
    val thumbnailUrl: String? = null,
    val docType: String? = null, // 文档类型: image, text, certificate_id, certificate_bank, certificate_household, certificate_general, id_photo
    val idPhotoId: Int? = null, // 证件照关联ID（docType=id_photo时使用）
    val ocrContent: String? = null, // OCR 文字内容（仅 text 类型文档使用）

    // 格式缓存字段（客户端生成后上传到OSS的URL）
    val wordUrl: String? = null,  // Word文档OSS URL
    val excelUrl: String? = null, // Excel文档OSS URL
    val pdfUrl: String? = null,   // PDF文档本地文件路径

    // 云端字段
    val isCloud: Boolean = false,
    val cloudId: Long? = null,

    // 收藏状态（从云端同步）
    val isFavorite: Boolean = false,

    // 本地文件夹分类（不参与云端同步，纯本地使用）
    val localFolderId: String? = null,

    // 同步与状态字段
    val isSynced: Boolean = false,
    val syncStatus: String = "pending", // pending/uploading/synced/failed
    val lastSyncedAt: Long? = null,
    val cloudUpdatedAt: Long? = null,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val syncError: String? = null,
    val syncRetryCount: Int = 0
)
