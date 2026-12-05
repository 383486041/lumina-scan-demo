package com.example.lumiscan.domain.model

/**
 * 用户领域模型
 */
data class User(
    val id: Long,
    val phone: String,
    val nickname: String,
    val avatar: String?,
    val vipLevel: Int,
    val vipExpireAt: String?,
    val inviteCode: String?,
    val storageUsed: Long,
    val storageTotal: Long,
    val createdAt: String?
) {
    /**
     * 是否是VIP用户
     */
    val isVip: Boolean
        get() = vipLevel > 0

    /**
     * 格式化存储使用情况
     */
    fun getStorageUsageText(): String {
        val usedMB = storageUsed / (1024 * 1024)
        val totalGB = storageTotal / (1024 * 1024 * 1024)
        return "${usedMB}MB / ${totalGB}GB"
    }

    /**
     * 存储使用百分比
     */
    fun getStoragePercentage(): Float {
        if (storageTotal == 0L) return 0f
        return (storageUsed.toFloat() / storageTotal.toFloat()) * 100
    }

    /**
     * 脱敏手机号（显示前3位+****+后4位）
     */
    fun getMaskedPhone(): String {
        if (phone.length < 11) return phone
        return phone.substring(0, 3) + "****" + phone.substring(7)
    }
}

