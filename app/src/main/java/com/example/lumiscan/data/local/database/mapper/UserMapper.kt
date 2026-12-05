package com.example.lumiscan.data.local.database.mapper

import com.example.lumiscan.data.local.database.entity.UserEntity
import com.example.lumiscan.data.remote.dto.AuthDto
import com.example.lumiscan.data.remote.dto.UserDto
import com.example.lumiscan.domain.model.User

/**
 * 用户信息映射工具类
 * 用于在不同数据模型之间进行转换
 */
object UserMapper {

    // 测试账号手机号，用于VIP功能测试
    private const val TEST_PHONE = "13566719740"

    /**
     * 规范化手机号，去掉国家码和空白字符
     */
    private fun normalizePhone(phone: String?): String? {
        val trimmed = phone
            ?.replace("\\s+".toRegex(), "")
            ?.trim()
            ?: return null
        if (trimmed.isBlank()) return null
        return when {
            trimmed.startsWith("+86") -> trimmed.removePrefix("+86")
            trimmed.startsWith("86") -> trimmed.removePrefix("86")
            else -> trimmed
        }
    }

    /**
     * 根据手机号判断是否需要模拟VIP
     * 测试账号会自动获得VIP权限
     */
    private fun getVipLevel(phone: String?, originalVipLevel: Int): Int {
        return if (normalizePhone(phone) == TEST_PHONE) maxOf(1, originalVipLevel) else originalVipLevel
    }

    /**
     * 将 AuthDto.UserInfo 转换为 UserEntity
     */
    fun fromAuthDto(userInfo: AuthDto.UserInfo): UserEntity {
        return UserEntity(
            id = userInfo.id,
            phone = userInfo.phone,
            nickname = userInfo.nickname,
            avatar = null, // AuthDto.UserInfo 中没有 avatar 字段
            vipLevel = getVipLevel(userInfo.phone, userInfo.vipLevel ?: 0),
            vipExpireAt = userInfo.vipExpireAt,
            inviteCode = null,
            storageUsed = 0,
            storageTotal = 0,
            createdAt = null,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * 将 UserDto.UserDetailResponse 转换为 UserEntity
     */
    fun fromUserDetailDto(dto: UserDto.UserDetailResponse): UserEntity {
        return UserEntity(
            id = dto.id,
            phone = dto.phone,
            nickname = dto.nickname,
            avatar = dto.avatar,
            vipLevel = getVipLevel(dto.phone, dto.vipLevel),
            vipExpireAt = dto.vipExpireAt,
            inviteCode = dto.inviteCode,
            storageUsed = dto.storageUsed,
            storageTotal = dto.storageTotal,
            createdAt = dto.createdAt,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * 将 UserDto.UserProfileResponse 转换为 UserEntity
     */
    fun fromUserProfileDto(dto: UserDto.UserProfileResponse): UserEntity {
        return UserEntity(
            id = dto.id,
            phone = dto.phone,
            nickname = dto.nickname,
            avatar = dto.avatar,
            vipLevel = getVipLevel(dto.phone, dto.vipLevel),
            vipExpireAt = dto.vipExpireAt,
            inviteCode = null,
            storageUsed = dto.storageUsed,
            storageTotal = dto.storageTotal,
            createdAt = null,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * 将 UserEntity 转换为 User 领域模型
     */
    fun toUser(entity: UserEntity): User {
        return User(
            id = entity.id,
            phone = entity.phone ?: "",
            nickname = entity.nickname ?: "",
            avatar = entity.avatar,
            vipLevel = getVipLevel(entity.phone, entity.vipLevel),
            vipExpireAt = entity.vipExpireAt,
            inviteCode = entity.inviteCode,
            storageUsed = entity.storageUsed,
            storageTotal = entity.storageTotal,
            createdAt = entity.createdAt
        )
    }

    /**
     * 将 UserDto.UserDetailResponse 转换为 User 领域模型
     */
    fun toUser(dto: UserDto.UserDetailResponse): User {
        return User(
            id = dto.id,
            phone = dto.phone ?: "",
            nickname = dto.nickname ?: "",
            avatar = dto.avatar,
            vipLevel = getVipLevel(dto.phone, dto.vipLevel),
            vipExpireAt = dto.vipExpireAt,
            inviteCode = dto.inviteCode,
            storageUsed = dto.storageUsed,
            storageTotal = dto.storageTotal,
            createdAt = dto.createdAt
        )
    }

    /**
     * 更新 UserEntity 的部分字段
     * 用于从 AuthDto.UserInfo 更新已存在的 UserEntity
     */
    fun updateFromAuthDto(entity: UserEntity, userInfo: AuthDto.UserInfo): UserEntity {
        return entity.copy(
            phone = userInfo.phone,
            nickname = userInfo.nickname,
            vipLevel = getVipLevel(userInfo.phone, userInfo.vipLevel ?: entity.vipLevel),
            vipExpireAt = userInfo.vipExpireAt,
            updatedAt = System.currentTimeMillis()
        )
    }
}
