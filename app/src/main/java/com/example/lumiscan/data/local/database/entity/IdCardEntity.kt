package com.example.lumiscan.data.local.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 证件扫描文档实体
 * 支持本地存储和云端同步
 */
@Entity(tableName = "id_cards")
data class IdCardEntity(
    @PrimaryKey val id: String,
    val title: String,
    val imagePaths: String,     // 图片路径列表，用逗号分隔存储
    val thumbPaths: String?,    // 缩略图路径列表，用逗号分隔存储
    val pageCount: Int,         // 页面数量
    val fileSize: Long = 0,     // 文件大小（所有图片的总大小，字节）
    val createdAt: Long,
    val updatedAt: Long,
    val cardType: String = "certificate_general", // 证件类型: certificate_id, certificate_bank, certificate_household, certificate_general
    val remoteId: Long? = null,          // 云端文档ID
    val syncStatus: String = "local"     // 同步状态: local, syncing, synced, failed
) {
    /**
     * 获取图片路径列表
     */
    fun getImagePathList(): List<String> {
        return if (imagePaths.isBlank()) emptyList()
        else imagePaths.split(",").filter { it.isNotBlank() }
    }

    /**
     * 获取缩略图路径列表
     */
    fun getThumbPathList(): List<String> {
        return if (thumbPaths.isNullOrBlank()) emptyList()
        else thumbPaths.split(",").filter { it.isNotBlank() }
    }

    companion object {
        /**
         * 将路径列表转换为存储字符串
         */
        fun pathsToString(paths: List<String>): String {
            return paths.joinToString(",")
        }
    }
}
