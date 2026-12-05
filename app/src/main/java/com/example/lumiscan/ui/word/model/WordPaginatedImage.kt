package com.example.lumiscan.ui.word.model

import com.google.gson.annotations.SerializedName

/**
 * 图片信息
 */
data class WordPaginatedImage(
    @SerializedName("id")
    val id: String,

    @SerializedName("originalName")
    val originalName: String? = null,

    @SerializedName("url")
    val url: String? = null,

    @SerializedName("thumbnailUrl")
    val thumbnailUrl: String? = null,

    @SerializedName("widthPt")
    val widthPt: Double? = null,

    @SerializedName("heightPt")
    val heightPt: Double? = null,

    @SerializedName("layoutType")
    val layoutType: String? = null,  // "inline" or "anchor"

    @SerializedName("anchorBlockId")
    val anchorBlockId: String? = null,

    @SerializedName("behindDoc")
    val behindDoc: Boolean? = null,

    @SerializedName("positionH")
    val positionH: ImagePosition? = null,

    @SerializedName("positionV")
    val positionV: ImagePosition? = null,

    @SerializedName("wrapType")
    val wrapType: String? = null,

    @SerializedName("distance")
    val distance: ImageDistance? = null,

    @SerializedName("altText")
    val altText: String? = null,

    @SerializedName("mimeType")
    val mimeType: String? = null
) {
    /**
     * 判断是否为浮动图片
     */
    val isFloating: Boolean
        get() = layoutType == "anchor" && (positionH != null || positionV != null)
}

/**
 * 图片位置信息
 */
data class ImagePosition(
    @SerializedName("relativeFrom")
    val relativeFrom: String? = null,  // "page", "column", "paragraph", "margin"

    @SerializedName("offset")
    val offset: Double? = null,  // Points

    @SerializedName("align")
    val align: String? = null  // "left", "center", "right", "top", "bottom"
)

/**
 * 图片与文字的距离
 */
data class ImageDistance(
    @SerializedName("top")
    val top: Double? = null,

    @SerializedName("bottom")
    val bottom: Double? = null,

    @SerializedName("left")
    val left: Double? = null,

    @SerializedName("right")
    val right: Double? = null
)
