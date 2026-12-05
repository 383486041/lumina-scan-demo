package com.example.lumiscan.domain.model

/**
 * 文件夹领域模型
 * 统一表示云端文件夹（包括系统文件夹和用户文件夹）
 */
data class Folder(
    val id: String,                         // 云端文件夹ID
    val name: String,                       // 文件夹名称
    val parentId: String?,                  // 父文件夹ID
    val createdAt: Long,                    // 创建时间
    val documentCount: Int = 0,             // 文档数量
    val isSystemFolder: Boolean = false,    // 是否为系统文件夹（系统文件夹不可删除）
    val color: String = "#666666"           // 颜色值，如 "#666666"
)