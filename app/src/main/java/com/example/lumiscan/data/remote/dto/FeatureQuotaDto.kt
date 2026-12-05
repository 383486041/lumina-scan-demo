package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 功能配额相关 DTO
 */
object FeatureQuotaDto {

    /**
     * 功能标识枚举
     */
    enum class FeatureKey(val key: String, val displayName: String) {
        DOCUMENT_SCAN("document_scan", "文档扫描"),
        FORMAT_CONVERT("format_convert", "格式转换"),
        TEXT_EXTRACT("text_extract", "文字提取"),
        WATERMARK_REMOVE("watermark_remove", "去水印"),
        HANDWRITING_ERASE("handwriting_erase", "手写擦除"),
        ID_PHOTO_HD("id_photo_hd", "高清证件照"),
        ID_PHOTO_AI_GENERATE("id_photo_ai_generate", "AI证件照生成");

        companion object {
            fun fromKey(key: String): FeatureKey? = values().find { it.key == key }
        }
    }

    /**
     * 单个功能配额信息
     */
    data class FeatureQuota(
        @SerializedName("name")
        val name: String,
        @SerializedName("allowed")
        val allowed: Boolean,
        @SerializedName("used")
        val used: Int,
        @SerializedName("limit")
        val limit: Int,
        @SerializedName("remaining")
        val remaining: Int,
        @SerializedName("unlimited")
        val unlimited: Boolean,
        @SerializedName("vipLevel")
        val vipLevel: Int
    ) {
        val isAvailable: Boolean get() = unlimited || allowed
        val displayRemaining: String get() = if (unlimited) "无限" else "$remaining/$limit"
    }

    /**
     * 所有配额响应
     * GET /user/feature-quotas 响应
     */
    data class AllQuotasResponse(
        @SerializedName("document_scan")
        val documentScan: FeatureQuota?,
        @SerializedName("format_convert")
        val formatConvert: FeatureQuota?,
        @SerializedName("text_extract")
        val textExtract: FeatureQuota?,
        @SerializedName("watermark_remove")
        val watermarkRemove: FeatureQuota?,
        @SerializedName("handwriting_erase")
        val handwritingErase: FeatureQuota?,
        @SerializedName("id_photo_hd")
        val idPhotoHd: FeatureQuota?,
        @SerializedName("id_photo_ai_generate")
        val idPhotoAiGenerate: FeatureQuota?
    ) {
        fun toMap(): Map<FeatureKey, FeatureQuota> {
            return buildMap {
                documentScan?.let { put(FeatureKey.DOCUMENT_SCAN, it) }
                formatConvert?.let { put(FeatureKey.FORMAT_CONVERT, it) }
                textExtract?.let { put(FeatureKey.TEXT_EXTRACT, it) }
                watermarkRemove?.let { put(FeatureKey.WATERMARK_REMOVE, it) }
                handwritingErase?.let { put(FeatureKey.HANDWRITING_ERASE, it) }
                idPhotoHd?.let { put(FeatureKey.ID_PHOTO_HD, it) }
                idPhotoAiGenerate?.let { put(FeatureKey.ID_PHOTO_AI_GENERATE, it) }
            }
        }
    }

    /**
     * 单个配额检查响应
     * GET /user/feature-quotas/:featureKey 响应
     */
    data class SingleQuotaResponse(
        @SerializedName("featureKey")
        val featureKey: String,
        @SerializedName("name")
        val name: String,
        @SerializedName("allowed")
        val allowed: Boolean,
        @SerializedName("used")
        val used: Int,
        @SerializedName("limit")
        val limit: Int,
        @SerializedName("remaining")
        val remaining: Int,
        @SerializedName("unlimited")
        val unlimited: Boolean,
        @SerializedName("vipLevel")
        val vipLevel: Int
    ) {
        fun toFeatureQuota() = FeatureQuota(
            name = name,
            allowed = allowed,
            used = used,
            limit = limit,
            remaining = remaining,
            unlimited = unlimited,
            vipLevel = vipLevel
        )
    }

    /**
     * 消耗配额请求
     * POST /user/feature-quotas/:featureKey/consume 请求体
     */
    data class ConsumeQuotaRequest(
        @SerializedName("count")
        val count: Int = 1
    )

    /**
     * 批量检查配额请求
     * POST /user/feature-quotas/batch-check 请求体
     */
    data class BatchCheckRequest(
        @SerializedName("featureKeys")
        val featureKeys: List<String>
    )

    /**
     * 月度使用统计响应
     * GET /user/feature-usage/monthly 响应
     */
    data class MonthlyStatsResponse(
        @SerializedName("yearMonth")
        val yearMonth: String,
        @SerializedName("usage")
        val usage: Map<String, Int>
    )
}
