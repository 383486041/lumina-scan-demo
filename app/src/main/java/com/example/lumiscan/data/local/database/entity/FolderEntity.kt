package com.example.lumiscan.data.local.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 文件夹数据库实体
 * 支持云端同步，文件夹ID使用云端ID（Long类型转String）
 */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,           // 云端文件夹ID（Long转String）
    val name: String,                       // 文件夹名称
    val parentId: String?,                  // 父文件夹ID
    val createdAt: Long,                    // 创建时间
    val updatedAt: Long = System.currentTimeMillis(), // 更新时间
    val documentCount: Int = 0,             // 文档数量
    val isSystemFolder: Boolean = false,    // 是否为系统文件夹（不可删除）
    val isSynced: Boolean = true,           // 是否已同步到云端
    val cloudUpdatedAt: Long? = null,       // 云端最后更新时间
    val color: String = "#666666"           // 颜色值，如 "#666666"
)