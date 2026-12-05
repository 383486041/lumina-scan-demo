package com.example.lumiscan.data.local.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 用户信息实体
 * 用于在本地数据库中持久化保存用户信息
 */
@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Long,

    @ColumnInfo(name = "phone")
    val phone: String?,

    @ColumnInfo(name = "nickname")
    val nickname: String?,

    @ColumnInfo(name = "avatar")
    val avatar: String?,

    @ColumnInfo(name = "vip_level")
    val vipLevel: Int = 0,

    @ColumnInfo(name = "vip_expire_at")
    val vipExpireAt: String?,

    @ColumnInfo(name = "invite_code")
    val inviteCode: String?,

    @ColumnInfo(name = "storage_used")
    val storageUsed: Long = 0,

    @ColumnInfo(name = "storage_total")
    val storageTotal: Long = 0,

    @ColumnInfo(name = "created_at")
    val createdAt: String?,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),

    // API v1.2 新增字段 - 上传密钥相关
    @ColumnInfo(name = "upload_key")
    val uploadKey: String? = null,

    @ColumnInfo(name = "upload_key_expires")
    val uploadKeyExpires: Long? = null
)
