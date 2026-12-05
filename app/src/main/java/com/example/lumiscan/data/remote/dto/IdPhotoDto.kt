package com.example.lumiscan.data.remote.dto

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.TypeAdapter
import com.google.gson.annotations.JsonAdapter
import com.google.gson.annotations.SerializedName
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter

/**
 * 证件照模块数据模型
 */

/**
 * 证件照规格
 */
data class IdPhotoSpec(
    @SerializedName("id")
    val id: Int,

    @SerializedName("name")
    val name: String,

    @SerializedName("name_en")
    val nameEn: String? = null,

    @SerializedName("category")
    val category: String,  // common/exam/visa/custom

    @SerializedName("width_mm")
    val widthMm: Float,

    @SerializedName("height_mm")
    val heightMm: Float,

    @SerializedName("width_px")
    val widthPx: Int,

    @SerializedName("height_px")
    val heightPx: Int,

    @SerializedName("dpi")
    val dpi: Int = 300,

    @SerializedName("background_color")
    val backgroundColor: String? = "#FFFFFF",

    @SerializedName("description")
    val description: String? = null,

    @JsonAdapter(StringOrJsonObjectAdapter::class)
    @SerializedName("requirements")
    val requirements: String? = null,  // 服务端可能返回JSON字符串或对象，统一转字符串后按需解析

    @SerializedName("thumbnail_url")
    val thumbnailUrl: String? = null,

    @SerializedName("is_hot")
    val isHot: Boolean = false,

    @SerializedName("sort_order")
    val sortOrder: Int = 0,

    @SerializedName("status")
    val status: Int = 1
) {
    /**
     * 获取尺寸显示文本，如 "25×35mm"
     */
    fun getSizeText(): String {
        return "${widthMm.toInt()}×${heightMm.toInt()}mm"
    }

    /**
     * 解析requirements JSON字符串为对象
     */
    fun getRequirements(): SpecRequirements? {
        return try {
            requirements?.let { Gson().fromJson(it, SpecRequirements::class.java) }
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * 规格特殊要求
 */
data class SpecRequirements(
    @SerializedName("kb_min")
    val kbMin: Int? = null,

    @SerializedName("kb_max")
    val kbMax: Int? = null,

    @SerializedName("format")
    val format: String? = null  // jpg, png
)

/**
 * 规格列表响应
 */
data class IdPhotoSpecListResponse(
    @SerializedName("list")
    val list: List<IdPhotoSpec>,

    @SerializedName("total")
    val total: Int? = null,

    @SerializedName("grouped")
    val grouped: Map<String, List<IdPhotoSpec>>? = null
)

/**
 * 换装模板位置配置
 */
data class PositionConfig(
    @SerializedName("clothes_width_ratio")
    val clothesWidthRatio: Float = 0.95f,

    @SerializedName("clothes_offset_y")
    val clothesOffsetY: Int = 0,

    @SerializedName("clothes_bottom_offset")
    val clothesBottomOffset: Int = 0
)

/**
 * 换装模板
 */
data class IdPhotoClothes(
    @SerializedName("id")
    val id: Int,

    @SerializedName("name")
    val name: String,

    @SerializedName("name_en")
    val nameEn: String? = null,

    @SerializedName("category")
    val category: String,  // male/female/student/child

    @SerializedName("template_url")
    val templateUrl: String,

    @SerializedName("thumbnail_url")
    val thumbnailUrl: String? = null,

    @SerializedName("mask_url")
    val maskUrl: String? = null,

    @SerializedName("position_config")
    val positionConfig: PositionConfig? = null,

    @SerializedName("is_vip")
    val isVip: Boolean = false,

    @SerializedName("sort_order")
    val sortOrder: Int = 0,

    @SerializedName("status")
    val status: Int = 1,

    @SerializedName("use_count")
    val useCount: Int = 0
)

/**
 * 换装模板列表响应
 */
data class IdPhotoClothesListResponse(
    @SerializedName("list")
    val list: List<IdPhotoClothes>,

    @SerializedName("total")
    val total: Int? = null,

    @SerializedName("grouped")
    val grouped: Map<String, List<IdPhotoClothes>>? = null
)

/**
 * 证件照记录
 * 注意：服务端返回的字段名是snake_case格式
 */
data class IdPhoto(
    @SerializedName("id")
    val id: Int,

    @SerializedName("user_id")
    val userId: Int? = null,

    @SerializedName("spec_id")
    val specId: Int? = null,

    @SerializedName("title")
    val title: String? = null,

    @SerializedName(value = "original_url", alternate = ["originalUrl"])
    val originalUrl: String? = null,

    @SerializedName(value = "processed_url", alternate = ["processedUrl"])
    val processedUrl: String? = null,

    @SerializedName(value = "matting_url", alternate = ["mattingUrl"])
    val mattingUrl: String? = null,

    @SerializedName(value = "background_color", alternate = ["backgroundColor"])
    val backgroundColor: String? = null,

    @SerializedName(value = "beauty_params", alternate = ["beautyParams"])
    val beautyParams: BeautyParams? = null,

    @SerializedName(value = "clothes_id", alternate = ["clothesId"])
    val clothesId: Int? = null,

    @SerializedName(value = "clothes_url", alternate = ["clothesUrl"])
    val clothesUrl: String? = null,

    @SerializedName(value = "export_urls", alternate = ["exportUrls"])
    val exportUrls: ExportUrls? = null,

    @SerializedName(value = "current_step", alternate = ["currentStep"])
    val currentStep: String? = null,  // uploaded/matting/background/beauty/clothes/exported

    @SerializedName("status")
    val status: Int = 0,  // 0处理中 1完成 2失败

    @SerializedName(value = "error_message", alternate = ["errorMessage"])
    val errorMessage: String? = null,

    @SerializedName(value = "folder_id", alternate = ["folderId"])
    val folderId: Int? = null,

    @SerializedName(value = "is_favorite", alternate = ["isFavorite"])
    val isFavorite: Int = 0,

    @SerializedName("metadata")
    val metadata: Any? = null,

    @SerializedName(value = "created_at", alternate = ["createdAt"])
    val createdAt: String? = null,

    @SerializedName(value = "updated_at", alternate = ["updatedAt"])
    val updatedAt: String? = null,

    @SerializedName("spec")
    val spec: IdPhotoSpec? = null,

    @SerializedName("clothes")
    val clothes: IdPhotoClothes? = null
)

/**
 * 美颜参数
 */
data class BeautyParams(
    @SerializedName("smoothing")
    val smoothing: Int = 0,  // 磨皮 0-100

    @SerializedName("whitening")
    val whitening: Int = 0,  // 美白 0-100

    @SerializedName("acne_removal")
    val acneRemoval: Int = 0,  // 祛痘 0-100

    @SerializedName("dark_circle")
    val darkCircle: Int = 0,  // 去黑眼圈 0-100

    @SerializedName("sharpening")
    val sharpening: Int = 0,  // 锐化 0-100

    @SerializedName("makeup")
    val makeup: MakeupParams? = null
)

/**
 * 妆容参数
 */
data class MakeupParams(
    @SerializedName("type")
    val type: String = "none",  // none/natural/light/delicate/professional

    @SerializedName("lipstick")
    val lipstick: Int = 0,

    @SerializedName("blush")
    val blush: Int = 0
)

/**
 * 导出URL
 */
data class ExportUrls(
    @JsonAdapter(StringOrUrlObjectAdapter::class)
    @SerializedName(value = "standard", alternate = ["standard_url", "standardUrl", "url", "export_url"])
    val standard: String? = null,

    @JsonAdapter(StringOrUrlObjectAdapter::class)
    @SerializedName(value = "hd", alternate = ["hd_url", "hdUrl"])
    val hd: String? = null,

    @JsonAdapter(StringOrUrlObjectAdapter::class)
    @SerializedName(value = "4k", alternate = ["four_k", "fourK", "fourk", "4K", "four_k_url", "fourKUrl"])
    val fourK: String? = null,

    @JsonAdapter(StringOrUrlObjectAdapter::class)
    @SerializedName(value = "layout", alternate = ["layout_url", "layoutUrl"])
    val layout: String? = null
)

/**
 * 兼容服务端URL字段既可能返回字符串，也可能返回对象（如 { "url": "..." }）
 */
class StringOrUrlObjectAdapter : TypeAdapter<String?>() {
    override fun write(out: JsonWriter, value: String?) {
        if (value == null) {
            out.nullValue()
        } else {
            out.value(value)
        }
    }

    override fun read(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonToken.NULL -> {
                reader.nextNull()
                null
            }

            JsonToken.STRING, JsonToken.NUMBER, JsonToken.BOOLEAN -> reader.nextString()

            JsonToken.BEGIN_OBJECT -> {
                var url: String? = null
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "url", "exportUrl", "export_url", "layoutUrl", "layout_url" -> {
                            url = readPrimitiveAsString(reader)
                        }

                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                url
            }

            else -> {
                reader.skipValue()
                null
            }
        }?.takeIf { it.isNotBlank() }
    }

    private fun readPrimitiveAsString(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonToken.NULL -> {
                reader.nextNull()
                null
            }

            JsonToken.STRING, JsonToken.NUMBER, JsonToken.BOOLEAN -> reader.nextString()

            else -> {
                reader.skipValue()
                null
            }
        }
    }
}

/**
 * 兼容 requirements 字段既可能返回字符串，也可能返回对象
 */
class StringOrJsonObjectAdapter : TypeAdapter<String?>() {
    override fun write(out: JsonWriter, value: String?) {
        if (value == null) {
            out.nullValue()
        } else {
            out.value(value)
        }
    }

    override fun read(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonToken.NULL -> {
                reader.nextNull()
                null
            }

            JsonToken.STRING, JsonToken.NUMBER, JsonToken.BOOLEAN -> reader.nextString()

            JsonToken.BEGIN_OBJECT, JsonToken.BEGIN_ARRAY -> JsonParser.parseReader(reader).toString()

            else -> {
                reader.skipValue()
                null
            }
        }?.takeIf { it.isNotBlank() }
    }
}

/**
 * 导出响应（部分接口不返回完整IdPhoto）
 */
data class ExportResponse(
    @SerializedName(value = "export_url", alternate = ["exportUrl"])
    val exportUrl: String? = null,

    @SerializedName("quality")
    val quality: String? = null,

    @SerializedName("size")
    val size: ExportSize? = null
)

data class ExportSize(
    @SerializedName("width")
    val width: Int? = null,

    @SerializedName("height")
    val height: Int? = null,

    @SerializedName("kb")
    val kb: Int? = null
)

/**
 * 证件照列表响应
 */
data class IdPhotoListResponse(
    @SerializedName("list")
    val list: List<IdPhoto>,

    @SerializedName("total")
    val total: Int? = null,

    @SerializedName("pagination")
    val pagination: PaginationInfo? = null
)

/**
 * 分页信息
 */
data class PaginationInfo(
    @SerializedName("total")
    val total: Int = 0,

    @SerializedName("page")
    val page: Int = 1,

    @SerializedName("pageSize")
    val pageSize: Int = 20,

    @SerializedName("totalPages")
    val totalPages: Int = 0
)

// ========== 请求体 ==========

/**
 * 创建证件照请求
 */
data class CreateIdPhotoRequest(
    @SerializedName("originalUrl")
    val originalUrl: String,

    @SerializedName("specId")
    val specId: Int? = null,

    @SerializedName("title")
    val title: String? = null,

    @SerializedName("folderId")
    val folderId: Int? = null
)

/**
 * 更新处理后图片URL请求
 */
data class UpdateProcessedUrlRequest(
    @SerializedName("processedUrl")
    val processedUrl: String,

    @SerializedName("backgroundColor")
    val backgroundColor: String? = null
)

/**
 * 更新处理后图片URL响应
 */
data class UpdateProcessedUrlResponse(
    @SerializedName("processedUrl")
    val processedUrl: String? = null
)

/**
 * 美颜请求（参数直接在顶层）
 */
data class ApplyBeautyRequest(
    @SerializedName("smoothing")
    val smoothing: Int = 0,

    @SerializedName("whitening")
    val whitening: Int = 0,

    @SerializedName("acneRemoval")
    val acneRemoval: Int = 0,

    @SerializedName("darkCircle")
    val darkCircle: Int = 0,

    @SerializedName("sharpening")
    val sharpening: Int = 0,

    @SerializedName("makeup")
    val makeup: Any? = null
)

/**
 * 换装请求
 */
data class ChangeClothesRequest(
    @SerializedName("clothesId")
    val clothesId: Int
)

/**
 * 调整规格请求
 */
data class ResizeSpecRequest(
    @SerializedName("specId")
    val specId: Int
)

/**
 * 导出请求
 */
data class ExportIdPhotoRequest(
    @SerializedName("quality")
    val quality: String = "standard",  // standard/hd/4k

    @SerializedName("kbMin")
    val kbMin: Int? = null,

    @SerializedName("kbMax")
    val kbMax: Int? = null
)

/**
 * 排版打印请求
 */
data class LayoutRequest(
    @SerializedName("copies")
    val copies: Int = 8
)

/**
 * 更新证件夹关联请求
 */
data class UpdateFolderRequest(
    @SerializedName("addToFolder")
    val addToFolder: Boolean
)

/**
 * AI 生成证件照请求
 */
data class GenerateAiRequest(
    @SerializedName("imageUrl")
    val imageUrl: String,

    @SerializedName("specId")
    val specId: Int? = null,

    @SerializedName("removeGlasses")
    val removeGlasses: Boolean = false,

    @SerializedName("clothesTemplate")
    val clothesTemplate: String? = null,

    @SerializedName("backgroundColor")
    val backgroundColor: String = "#FFFFFF",

    @SerializedName("size")
    val size: String = "2K",

    @SerializedName("seed")
    val seed: Int = -1,

    @SerializedName("photoId")
    val photoId: Int? = null,

    @SerializedName("retouchLevel")
    val retouchLevel: String = "medium"
)

/**
 * 通用人像抠图请求
 */
data class ImageMattingRequest(
    @SerializedName("imageUrl")
    val imageUrl: String
)

/**
 * 回写抠图结果请求
 */
data class SyncMattingRequest(
    @SerializedName("mattingUrl")
    val mattingUrl: String
)

// ========== 响应体 ==========

/**
 * 抠图响应
 */
data class MattingResponse(
    @SerializedName("mattingUrl")
    val mattingUrl: String
)

/**
 * 高清分割响应
 */
data class SegmentHdResponse(
    @SerializedName("jobId")
    val jobId: String? = null,

    @SerializedName("imageUrl")
    val imageUrl: String? = null
)

/**
 * 回写抠图结果响应
 */
data class SyncMattingResponse(
    @SerializedName("mattingUrl")
    val mattingUrl: String? = null,

    @SerializedName("documentId")
    val documentId: Int? = null
)

/**
 * 美颜预设响应
 */
data class BeautyPresetsResponse(
    @SerializedName("makeup")
    val makeup: Any? = null,

    @SerializedName("defaults")
    val defaults: BeautyDefaults? = null
)

/**
 * 美颜默认值
 */
data class BeautyDefaults(
    @SerializedName("smoothing")
    val smoothing: Int = 50,

    @SerializedName("whitening")
    val whitening: Int = 30,

    @SerializedName("acne_removal")
    val acneRemoval: Int = 0,

    @SerializedName("dark_circle")
    val darkCircle: Int = 0,

    @SerializedName("sharpening")
    val sharpening: Int = 20
)

/**
 * 导出全部产物响应
 */
data class ExportAllResponse(
    @SerializedName("documentId")
    val documentId: Int? = null,

    @SerializedName("idPhotoId")
    val idPhotoId: Int? = null,

    @SerializedName("originalUrl")
    val originalUrl: String? = null,

    @SerializedName("processedUrl")
    val processedUrl: String? = null,

    @SerializedName("standardExport")
    val standardExport: ExportResponse? = null,

    @SerializedName("hdExport")
    val hdExport: ExportResponse? = null,

    @SerializedName("layout")
    val layout: LayoutResponse? = null,

    @SerializedName("spec")
    val spec: IdPhotoSpec? = null
)

/**
 * 排版打印响应
 */
data class LayoutResponse(
    @SerializedName("layoutUrl")
    val layoutUrl: String? = null,

    @SerializedName("layout")
    val layout: LayoutInfo? = null
)

/**
 * 排版详情
 */
data class LayoutInfo(
    @SerializedName("copies")
    val copies: Int = 0,

    @SerializedName("rows")
    val rows: Int = 0,

    @SerializedName("cols")
    val cols: Int = 0,

    @SerializedName("photoSize")
    val photoSize: PhotoSize? = null
)

/**
 * 照片尺寸
 */
data class PhotoSize(
    @SerializedName("width")
    val width: Int = 0,

    @SerializedName("height")
    val height: Int = 0
)

/**
 * AI 生成证件照响应
 * 成功时返回 ossUrl；配额不足(402)时返回 quota + paywall
 */
data class GenerateAiResponse(
    @SerializedName("ossUrl")
    val ossUrl: String? = null,
    @SerializedName("quota")
    val quota: AiGenerateQuota? = null,
    @SerializedName("paywall")
    val paywall: AiGeneratePaywall? = null
)

/**
 * AI 生成配额信息（402 响应中返回）
 */
data class AiGenerateQuota(
    @SerializedName("used")
    val used: Int = 0,
    @SerializedName("limit")
    val limit: Int = 0,
    @SerializedName("remaining")
    val remaining: Int = 0
)

/**
 * AI 生成付费墙信息（402 响应中返回）
 */
data class AiGeneratePaywall(
    @SerializedName("benefitKey")
    val benefitKey: String? = null,
    @SerializedName("recommendedSkuCode")
    val recommendedSkuCode: String? = null
)
