package com.example.lumiscan.util

import android.util.Log

/**
 * URL辅助工具类
 * 
 * 用于处理图片URL的转换，特别是OSS到CDN的转换
 * 
 * ## 为什么需要URL转换？
 * 
 * 1. **OSS Bucket 是私有的**：直接访问 OSS URL 会返回 403
 * 2. **CDN 提供公开访问**：通过 CDN 可以公开访问图片，同时享受加速
 * 3. **防盗链问题**：CDN 可能配置了防盗链，需要正确的 Referer 才能访问
 * 
 * ## 如何解决 403 问题？
 * 
 * - **客户端**：配置 Glide 添加正确的 Referer 头（见 MyGlideModule）
 * - **服务端**：配置 CDN 允许来自 App 的请求（或关闭防盗链）
 */
object UrlHelper {
    
    private const val TAG = "UrlHelper"
    private const val OSS_DOMAIN = "https://your-oss-bucket.oss-cn-hangzhou.aliyuncs.com/"
    private const val OSS_DOMAIN_2 = "https://your-oss-bucket.oss-cn-hangzhou.aliyuncs.com/"
    private const val CDN_DOMAIN = "https://cdn.example.com/"
    
    /**
     * 将OSS URL转换为CDN URL
     * 
     * OSS Bucket是私有的，直接访问返回403
     * 需要通过CDN域名访问（公开）
     * 
     * @param ossUrl OSS原始URL
     * @return CDN URL
     */
    fun convertOssToCdn(ossUrl: String?): String? {
        if (ossUrl.isNullOrBlank()) {
            return ossUrl
        }
        
        // 如果是OSS URL，转换为CDN URL
        return if (ossUrl.startsWith(OSS_DOMAIN)) {
            val cdnUrl = ossUrl.replace(OSS_DOMAIN, CDN_DOMAIN)
            Log.d(TAG, "URL转换: OSS -> CDN")
            Log.d(TAG, "  原始: $ossUrl")
            Log.d(TAG, "  转换: $cdnUrl")
            cdnUrl
        } else {
            // 已经是CDN URL或其他URL，直接返回
            ossUrl
        }
    }
    
    /**
     * 智能的OSS到CDN转换
     * 
     * ## 📝 当前状态：保持原始 URL 不转换
     * 
     * ### 问题说明
     * - OSS Bucket 是私有的，需要签名 URL 或 STS Token 认证
     * - CDN 也配置了防盗链，直接访问返回 403
     * - API 的 JWT Token 不能用于 OSS/CDN 认证
     * 
     * ### 后续方案
     * 1. **后端返回签名 URL**（推荐）
     *    - 后端使用 OSS SDK 生成带签名的 URL
     *    - 客户端直接使用，无需额外处理
     * 
     * 2. **使用 STS Token**
     *    - 后端提供 STS Token
     *    - 客户端使用 OSS SDK 访问
     * 
     * 3. **后端代理**
     *    - 通过后端接口代理访问 OSS
     * 
     * @param url 原始URL（可能是OSS、CDN或其他）
     * @return 当前直接返回原始 URL，不做转换
     */
    fun smartConvertToCdn(url: String?): String? {
        if (url.isNullOrBlank()) {
            return url
        }

        // 将 OSS URL 转换为 CDN URL
        val convertedUrl = when {
            url.startsWith(OSS_DOMAIN) -> url.replace(OSS_DOMAIN, CDN_DOMAIN)
            url.startsWith(OSS_DOMAIN_2) -> url.replace(OSS_DOMAIN_2, CDN_DOMAIN)
            else -> url
        }

        if (convertedUrl != url) {
            Log.d(TAG, "URL转换: $url -> $convertedUrl")
        }

        return convertedUrl
    }
}

