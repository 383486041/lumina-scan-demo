package com.example.lumiscan.ui.word.model

import com.google.gson.annotations.SerializedName

/**
 * 文本片段（Run）
 */
data class WordPaginatedRun(
    @SerializedName("text")
    val text: String = "",

    @SerializedName("bold")
    val bold: Boolean? = null,

    @SerializedName("italic")
    val italic: Boolean? = null,

    @SerializedName("underline")
    val underline: Boolean? = null,

    @SerializedName("color")
    val color: String? = null,  // "#RRGGBB" or "RRGGBB"

    @SerializedName("fontSize")
    val fontSize: Double? = null,  // Points

    @SerializedName("characterSpacing")
    val characterSpacing: Double? = null,

    // Image Run fields
    @SerializedName("type")
    val type: String? = null,  // "image" for image runs

    @SerializedName("imageId")
    val imageId: String? = null,

    @SerializedName("width")
    val width: Double? = null,

    @SerializedName("height")
    val height: Double? = null,

    @SerializedName("altText")
    val altText: String? = null
) {
    /**
     * 判断是否为图片类型的 Run
     */
    val isImage: Boolean
        get() = type == "image" && imageId != null
}
