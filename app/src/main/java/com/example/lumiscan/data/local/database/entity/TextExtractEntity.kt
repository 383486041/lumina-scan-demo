package com.example.lumiscan.data.local.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 文字提取文档实体
 * 与普通文档分开存储，纯本地数据，不需要上传同步
 */
@Entity(tableName = "text_extracts")
data class TextExtractEntity(
    @PrimaryKey val id: String,
    val title: String,
    val imagePath: String,      // 原图路径
    val thumbPath: String?,     // 缩略图路径
    val ocrContent: String,     // 提取的文字内容
    val createdAt: Long,
    val updatedAt: Long
)
