package com.example.lumiscan.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.lumiscan.data.local.database.entity.UserEntity

/**
 * 用户信息数据访问对象
 */
@Dao
interface UserDao {

    /**
     * 插入或更新用户信息
     * 如果用户ID已存在，则替换
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(user: UserEntity)

    /**
     * 更新用户信息
     */
    @Update
    suspend fun update(user: UserEntity)

    /**
     * 根据用户ID获取用户信息
     */
    @Query("SELECT * FROM users WHERE id = :userId LIMIT 1")
    suspend fun getUserById(userId: Long): UserEntity?

    /**
     * 获取当前登录的用户（假设只有一个用户）
     */
    @Query("SELECT * FROM users ORDER BY updated_at DESC LIMIT 1")
    suspend fun getCurrentUser(): UserEntity?

    /**
     * 删除指定用户
     */
    @Query("DELETE FROM users WHERE id = :userId")
    suspend fun deleteUser(userId: Long)

    /**
     * 清空所有用户信息
     */
    @Query("DELETE FROM users")
    suspend fun deleteAll()

    /**
     * 更新用户头像
     */
    @Query("UPDATE users SET avatar = :avatar, updated_at = :timestamp WHERE id = :userId")
    suspend fun updateAvatar(userId: Long, avatar: String?, timestamp: Long = System.currentTimeMillis())

    /**
     * 更新用户昵称
     */
    @Query("UPDATE users SET nickname = :nickname, updated_at = :timestamp WHERE id = :userId")
    suspend fun updateNickname(userId: Long, nickname: String?, timestamp: Long = System.currentTimeMillis())

    /**
     * 更新存储配额信息
     */
    @Query("UPDATE users SET storage_used = :used, storage_total = :total, updated_at = :timestamp WHERE id = :userId")
    suspend fun updateStorage(userId: Long, used: Long, total: Long, timestamp: Long = System.currentTimeMillis())

    /**
     * 更新VIP信息
     */
    @Query("UPDATE users SET vip_level = :vipLevel, vip_expire_at = :vipExpireAt, updated_at = :timestamp WHERE id = :userId")
    suspend fun updateVipInfo(userId: Long, vipLevel: Int, vipExpireAt: String?, timestamp: Long = System.currentTimeMillis())

    /**
     * 更新手机号（用于修复数据库中手机号为空的情况）
     */
    @Query("UPDATE users SET phone = :phone, updated_at = :timestamp WHERE id = :userId")
    suspend fun updatePhone(userId: Long, phone: String?, timestamp: Long = System.currentTimeMillis())
}
