package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 文件夹DTO - 用于API通信
 * 字段使用 snake_case 匹配后端 API 响应
 */
data class FolderDto(
    @SerializedName("id")
    val id: Long,

    @SerializedName("name")
    val name: String,

    @SerializedName("parent_id")
    val parentId: Long? = null,

    @SerializedName("doc_count")
    val documentCount: Int = 0,

    @SerializedName("type")
    val type: String? = null,  // "system" 或 "custom"

    @SerializedName("color")
    val color: String? = null,  // 颜色值，如 "#666666"

    @SerializedName("created_at")
    val createdAt: String? = null,

    @SerializedName("updated_at")
    val updatedAt: String? = null
) {
    // 根据 type 字段判断是否为系统文件夹
    val isSystemFolder: Boolean
        get() = type == "system"
}

/**
 * 文件夹列表响应
 */
data class FolderListResponse(
    @SerializedName("items")
    val items: List<FolderDto>
)

/**
 * 创建文件夹请求
 */
data class CreateFolderRequest(
    @SerializedName("name")
    val name: String,

    @SerializedName("parentId")
    val parentId: Long? = null,

    @SerializedName("color")
    val color: String? = null  // 颜色值，如 "#666666"
)

/**
 * 创建文件夹响应
 */
data class CreateFolderResponse(
    @SerializedName("id")
    val id: Long,

    @SerializedName("name")
    val name: String,

    @SerializedName("parentId")
    val parentId: Long? = null,

    @SerializedName("color")
    val color: String? = null,

    @SerializedName("createdAt")
    val createdAt: String? = null
)

/**
 * 重命名文件夹请求
 */
data class RenameFolderRequest(
    @SerializedName("name")
    val name: String
)

/**
 * 移动文件夹请求
 */
data class MoveFolderRequest(
    @SerializedName("targetFolderId")
    val targetFolderId: Long?
)

/**
 * 移动文档到文件夹请求
 */
data class MoveDocumentRequest(
    @SerializedName("targetFolderId")
    val targetFolderId: Long?
)

// ========== API v1.2 新增DTO ==========

/**
 * 系统文件夹配置响应
 * API: GET /folders/system/config
 */
data class SystemFolderConfigResponse(
    @SerializedName("systemFolders")
    val systemFolders: List<SystemFolderConfig>
)

/**
 * 系统文件夹配置项
 */
data class SystemFolderConfig(
    @SerializedName("category")
    val category: String,

    @SerializedName("name")
    val name: String
)
