package com.example.lumiscan.ui.word.compose.common

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.lumiscan.ui.word.model.WordPaginatedMeta

/**
 * 排版缩放计算工具
 * 将 Word 文档（以 points 为单位）适配到移动设备屏幕
 */
object TypographyScaling {

    /**
     * 计算缩放比例
     * @param containerWidthPx 容器宽度（像素）
     * @param meta 文档元信息
     * @param contentHorizontalPaddingPx 内容区水平内边距总和（像素）
     * @return 缩放比例
     */
    fun calculateScale(
        containerWidthPx: Float,
        meta: WordPaginatedMeta,
        contentHorizontalPaddingPx: Float = 0f
    ): Float {
        val pageWidth = meta.effectivePageWidth.toFloat()
        val marginLeft = meta.effectiveMarginLeft.toFloat()
        val marginRight = meta.effectiveMarginRight.toFloat()

        // 原文档内容区域宽度
        val docContentWidth = maxOf(10f, pageWidth - marginLeft - marginRight)

        // 设备内容区域宽度
        val deviceContentWidth = maxOf(10f, containerWidthPx - contentHorizontalPaddingPx)

        // 计算缩放比例
        val scale = deviceContentWidth / docContentWidth

        // 限制在合理范围内
        return scale.coerceIn(0.3f, 2.0f)
    }

    /**
     * 计算缩放后的字号
     * @param fontSize 原始字号（points），null则使用默认值
     * @param meta 文档元信息
     * @param scale 缩放比例
     * @return 缩放后的字号
     */
    fun scaledFontSize(
        fontSize: Double?,
        meta: WordPaginatedMeta,
        scale: Float
    ): Float {
        val base = fontSize?.toFloat() ?: meta.effectiveFontSize.toFloat()
        return base * scale
    }

    /**
     * Points 转 Dp
     * @param points 点数
     * @param scale 缩放比例
     * @return Dp 值
     */
    fun pointsToDp(points: Double, scale: Float): Dp {
        return (points * scale).dp
    }

    /**
     * Points 转 Dp（无缩放）
     */
    fun pointsToDp(points: Double): Dp {
        return points.dp
    }

    /**
     * 计算空段落高度
     */
    fun emptyParagraphHeight(meta: WordPaginatedMeta, scale: Float): Dp {
        val fontSize = meta.effectiveFontSize.toFloat() * scale
        val lineHeight = meta.effectiveLineHeight.toFloat()
        return maxOf(1f, fontSize * lineHeight).dp
    }

    /**
     * 计算页面内容区域宽度
     */
    fun contentWidth(meta: WordPaginatedMeta, pageWidthDp: Dp): Dp {
        val pageWidthPt = meta.effectivePageWidth
        val marginLeft = meta.effectiveMarginLeft
        val marginRight = meta.effectiveMarginRight
        val contentRatio = (pageWidthPt - marginLeft - marginRight) / pageWidthPt
        return pageWidthDp * contentRatio.toFloat()
    }

    /**
     * 计算页面高度（保持宽高比）
     */
    fun pageHeight(meta: WordPaginatedMeta, pageWidthDp: Dp): Dp {
        val aspectRatio = meta.effectivePageHeight / meta.effectivePageWidth
        return pageWidthDp * aspectRatio.toFloat()
    }

    /**
     * 计算水平边距
     * @param paddingScale 边距缩放因子，默认0.5表示缩小到原来的一半
     */
    fun horizontalPadding(meta: WordPaginatedMeta, pageWidthDp: Dp, paddingScale: Float = 0.5f): Dp {
        val pageWidthPt = meta.effectivePageWidth
        val marginLeft = meta.effectiveMarginLeft
        val ratio = marginLeft / pageWidthPt
        return pageWidthDp * ratio.toFloat() * paddingScale
    }

    /**
     * 计算垂直边距
     * @param paddingScale 边距缩放因子，默认0.5表示缩小到原来的一半
     */
    fun verticalPadding(meta: WordPaginatedMeta, pageWidthDp: Dp, paddingScale: Float = 0.5f): Dp {
        val pageWidthPt = meta.effectivePageWidth
        val marginTop = meta.effectiveMarginTop
        val ratio = marginTop / pageWidthPt
        return pageWidthDp * ratio.toFloat() * paddingScale
    }
}
