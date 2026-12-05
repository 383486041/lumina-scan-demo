package com.example.lumiscan.util

import com.bumptech.glide.load.model.GlideUrl

/**
 * 自定义GlideUrl，使用原始URL作为缓存键
 * 解决带有签名/时间戳参数的URL导致Glide重复加载的问题
 */
class StableGlideUrl(
    private val signedUrl: String,
    private val originalUrl: String
) : GlideUrl(signedUrl) {

    override fun getCacheKey(): String {
        // 使用原始URL（不带签名参数）作为缓存Key
        // 如果originalUrl为空，回退到signedUrl
        return originalUrl.ifEmpty { signedUrl }
    }
}
