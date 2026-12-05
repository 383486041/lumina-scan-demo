package com.example.lumiscan.ui.word.model

import com.google.gson.annotations.SerializedName

/**
 * 页面元信息
 */
data class WordPaginatedMeta(
    @SerializedName("pageSize")
    val pageSize: String? = null,  // "A4", "A3", "8K", "16K", "custom"

    @SerializedName("pageWidth")
    val pageWidth: Double? = null,  // Points (1pt = 1/72 inch)

    @SerializedName("pageHeight")
    val pageHeight: Double? = null,

    @SerializedName("margins")
    val margins: PageMargins? = null,

    @SerializedName("defaultFont")
    val defaultFont: String? = null,

    @SerializedName("defaultFontSize")
    val defaultFontSize: Double? = null,

    @SerializedName("lineHeight")
    val lineHeight: Double? = null  // Line height multiplier (e.g., 1.15)
) {
    companion object {
        const val DEFAULT_PAGE_WIDTH = 595.28  // A4 width in points
        const val DEFAULT_PAGE_HEIGHT = 841.89 // A4 height in points
        const val DEFAULT_FONT_SIZE = 12.0
        const val DEFAULT_LINE_HEIGHT = 1.15
        const val DEFAULT_MARGIN = 52.0  // ~18mm
    }

    val effectivePageWidth: Double get() = pageWidth ?: DEFAULT_PAGE_WIDTH
    val effectivePageHeight: Double get() = pageHeight ?: DEFAULT_PAGE_HEIGHT
    val effectiveFontSize: Double get() = defaultFontSize ?: DEFAULT_FONT_SIZE
    val effectiveLineHeight: Double get() = lineHeight ?: DEFAULT_LINE_HEIGHT
    val effectiveMarginTop: Double get() = margins?.top ?: DEFAULT_MARGIN
    val effectiveMarginBottom: Double get() = margins?.bottom ?: DEFAULT_MARGIN
    val effectiveMarginLeft: Double get() = margins?.left ?: DEFAULT_MARGIN
    val effectiveMarginRight: Double get() = margins?.right ?: DEFAULT_MARGIN
}

/**
 * 页面边距
 */
data class PageMargins(
    @SerializedName("top")
    val top: Double? = null,

    @SerializedName("bottom")
    val bottom: Double? = null,

    @SerializedName("left")
    val left: Double? = null,

    @SerializedName("right")
    val right: Double? = null
)
