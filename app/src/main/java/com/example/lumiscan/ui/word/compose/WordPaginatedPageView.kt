package com.example.lumiscan.ui.word.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.lumiscan.ui.word.compose.common.TypographyScaling
import com.example.lumiscan.ui.word.compose.paragraph.ParagraphInlineEditor
import com.example.lumiscan.ui.word.compose.paragraph.ParagraphView
import com.example.lumiscan.ui.word.compose.table.TableView
import com.example.lumiscan.ui.word.model.*

/**
 * 单页视图
 */
@Composable
fun WordPaginatedPageView(
    document: WordPaginatedDocument,
    page: WordPaginatedPage,
    pageWidth: Dp,
    maxScale: Float = 0.55f,
    activeParagraphBlockId: String?,
    activeCellId: String?,
    onParagraphClick: (String) -> Unit,
    onCellClick: (blockId: String, rowIndex: Int, cellIndex: Int) -> Unit,
    onParagraphTextChange: (String) -> Unit,
    onCellTextChange: (String) -> Unit,
    onBackgroundClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val meta = document.meta
    val density = LocalDensity.current

    // 计算页面尺寸
    val pageHeight = TypographyScaling.pageHeight(meta, pageWidth)
    val horizontalPadding = TypographyScaling.horizontalPadding(meta, pageWidth, paddingScale = 0.8f)
    val verticalPadding = TypographyScaling.verticalPadding(meta, pageWidth, paddingScale = 0.5f)
    val contentWidth = pageWidth - horizontalPadding * 2

    // 计算缩放比例，限制最大值以适应手机屏幕
    val pageWidthPx = with(density) { pageWidth.toPx() }
    val paddingPx = with(density) { (horizontalPadding * 2).toPx() }
    val scale = minOf(TypographyScaling.calculateScale(pageWidthPx, meta, paddingPx), maxScale)

    val scrollOffsetDp = remember(document, page, meta, scale) {
        calculateLeadingTrimOffset(document, page, meta, scale)
    }
    val blockPositions = remember { mutableStateMapOf<String, BlockPosition>() }

    Box(
        modifier = modifier
            .width(pageWidth)
            .height(pageHeight)
            .shadow(4.dp)
            .background(Color.White)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onBackgroundClick()
            }
    ) {
        val floatingBehind = document.getFloatingImagesBehind(page)
        if (floatingBehind.isNotEmpty()) {
            FloatingImagesLayer(
                images = floatingBehind,
                blockPositions = blockPositions,
                meta = meta,
                scale = scale,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                scrollOffset = scrollOffsetDp,
                zIndexValue = 0f
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = verticalPadding)
        ) {
            val blockIds = page.blockIds
            var leadingBlankCount = 0
            var trailingBlankCount = 0
            var hasSeenContent = false
            val lastContentIndex = run {
                var index = blockIds.size - 1
                while (index >= 0) {
                    val block = document.blocks[blockIds[index]]
                    val isBlankParagraph = block is WordPaginatedParagraph && isParagraphEffectivelyBlank(block)
                    if (!isBlankParagraph) {
                        return@run index
                    }
                    index--
                }
                -1
            }

            blockIds.forEachIndexed { index, blockId ->
                val block = document.blocks[blockId]
                val shouldSkip = when (block) {
                    is WordPaginatedParagraph -> {
                        val isBlank = isParagraphEffectivelyBlank(block)
                        val skipLeading = !hasSeenContent && isBlank && leadingBlankCount >= 1
                        val skipTrailing = index > lastContentIndex && isBlank && trailingBlankCount >= 1
                        if (!hasSeenContent && isBlank) {
                            leadingBlankCount++
                        } else if (!isBlank) {
                            hasSeenContent = true
                        }
                        if (index > lastContentIndex && isBlank) {
                            trailingBlankCount++
                        }
                        skipLeading || skipTrailing
                    }
                    null -> false
                    else -> {
                        if (!hasSeenContent) {
                            hasSeenContent = true
                        }
                        false
                    }
                }
                if (shouldSkip) {
                    return@forEachIndexed
                }
                val blockModifier = Modifier.onGloballyPositioned { coords ->
                    val offset = coords.positionInParent()
                    val x = with(density) { offset.x.toDp() }
                    val y = with(density) { offset.y.toDp() }
                    blockPositions[blockId] = BlockPosition(x = x, y = y)
                }

                when (block) {
                    is WordPaginatedParagraph -> {
                        val isEditing = blockId == activeParagraphBlockId

                        if (isEditing) {
                            ParagraphInlineEditor(
                                blockId = blockId,
                                paragraph = block,
                                meta = meta,
                                scale = scale,
                                initialText = block.plainText,
                                onTextChange = onParagraphTextChange,
                                onDone = onBackgroundClick,
                                contentWidth = contentWidth.value,
                                modifier = blockModifier
                            )
                        } else {
                            ParagraphView(
                                paragraph = block,
                                meta = meta,
                                scale = scale,
                                images = document.images,
                                contentWidth = contentWidth,
                                modifier = blockModifier,
                                isEditing = false,
                                onClick = { onParagraphClick(blockId) }
                            )
                        }
                    }

                    is WordPaginatedTable -> {
                        TableView(
                            table = block,
                            blockId = blockId,
                            meta = meta,
                            scale = scale,
                            contentWidth = contentWidth,
                            images = document.images,
                            modifier = blockModifier,
                            editingCellId = activeCellId,
                            onCellClick = { rowIndex, cellIndex ->
                                onCellClick(blockId, rowIndex, cellIndex)
                            },
                            onCellTextChange = onCellTextChange
                        )
                    }

                    // 处理 Map 类型（从 JSON 反序列化时可能是 LinkedTreeMap）
                    is Map<*, *> -> {
                        val type = block["type"] as? String
                        when (type) {
                            "paragraph" -> {
                                // 简化处理：显示纯文本
                                val runs = block["runs"] as? List<*>
                                val text = runs?.mapNotNull { run ->
                                    (run as? Map<*, *>)?.get("text") as? String
                                }?.joinToString("") ?: ""

                                if (text.isNotEmpty()) {
                                    androidx.compose.material3.Text(
                                        text = text,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onParagraphClick(blockId) }
                                            .padding(vertical = 2.dp)
                                    )
                                }
                            }
                            "table" -> {
                                // 简化处理：显示表格占位符
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .background(Color(0xFFF5F5F5))
                                        .padding(8.dp)
                                ) {
                                    androidx.compose.material3.Text(
                                        text = "[表格]",
                                        color = Color.Gray
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val floatingAbove = document.getFloatingImagesAbove(page)
        if (floatingAbove.isNotEmpty()) {
            FloatingImagesLayer(
                images = floatingAbove,
                blockPositions = blockPositions,
                meta = meta,
                scale = scale,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                scrollOffset = scrollOffsetDp,
                zIndexValue = 2f
            )
        }
    }
}

@Composable
private fun FloatingImagesLayer(
    images: List<WordPaginatedImage>,
    blockPositions: Map<String, BlockPosition>,
    meta: WordPaginatedMeta,
    scale: Float,
    pageWidth: Dp,
    pageHeight: Dp,
    scrollOffset: Dp,
    zIndexValue: Float
) {
    // 计算页面整体缩放比例，用于图片尺寸和位置计算
    val pageScale = pageWidth.value / meta.effectivePageWidth.toFloat()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(zIndexValue)
    ) {
        images.forEach { image ->
            val imageUrl = image.url ?: image.thumbnailUrl
            if (imageUrl.isNullOrBlank()) return@forEach

            val size = calculateFloatingImageSize(image, pageScale)
            val offset = calculateFloatingImageOffset(
                image = image,
                blockPositions = blockPositions,
                meta = meta,
                scale = scale,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                imageWidth = size.width,
                imageHeight = size.height,
                scrollOffset = scrollOffset
            )

            AsyncImage(
                model = imageUrl,
                contentDescription = image.altText ?: "图片",
                modifier = Modifier
                    .offset(x = offset.x, y = offset.y)
                    .width(size.width)
                    .height(size.height)
            )
        }
    }
}

private data class ImageOffset(val x: Dp, val y: Dp)

private data class ImageSizeDp(val width: Dp, val height: Dp)

private data class BlockPosition(val x: Dp, val y: Dp)

private fun calculateFloatingImageSize(image: WordPaginatedImage, scale: Float): ImageSizeDp {
    val widthPt = image.widthPt ?: 120.0
    val heightPt = image.heightPt ?: 120.0
    val width = TypographyScaling.pointsToDp(widthPt, scale)
    val height = TypographyScaling.pointsToDp(heightPt, scale)
    return ImageSizeDp(width, height)
}

private fun calculateFloatingImageOffset(
    image: WordPaginatedImage,
    blockPositions: Map<String, BlockPosition>,
    meta: WordPaginatedMeta,
    scale: Float,
    pageWidth: Dp,
    pageHeight: Dp,
    imageWidth: Dp,
    imageHeight: Dp,
    scrollOffset: Dp
): ImageOffset {
    // 计算页面整体缩放比例
    val pageScale = pageWidth.value / meta.effectivePageWidth.toFloat()

    // 原始文档的边距（pt）
    val originalMarginLeft = meta.effectiveMarginLeft
    val originalMarginTop = meta.effectiveMarginTop
    val originalMarginRight = meta.effectiveMarginRight
    val originalMarginBottom = meta.effectiveMarginBottom
    val originalContentWidth = meta.effectivePageWidth - originalMarginLeft - originalMarginRight
    val originalContentHeight = meta.effectivePageHeight - originalMarginTop - originalMarginBottom

    val posH = image.positionH
    val posV = image.positionV

    val hRelative = posH?.relativeFrom?.lowercase()
    val vRelative = posV?.relativeFrom?.lowercase()
    val anchor = image.anchorBlockId?.let { blockPositions[it] }

    // 计算原始文档中的绝对位置（从页面左上角开始，单位 pt）
    val originalAbsoluteX: Double = when {
        hRelative == "paragraph" && anchor != null -> {
            val base = anchor.x.value / pageScale
            base + (posH?.offset ?: 0.0)
        }
        posH?.align?.lowercase() == "left" -> if (hRelative == "page") 0.0 else originalMarginLeft
        posH?.align?.lowercase() == "center" -> if (hRelative == "page") {
            (meta.effectivePageWidth - (image.widthPt ?: 0.0)) / 2
        } else {
            originalMarginLeft + (originalContentWidth - (image.widthPt ?: 0.0)) / 2
        }
        posH?.align?.lowercase() == "right" -> if (hRelative == "page") {
            meta.effectivePageWidth - (image.widthPt ?: 0.0)
        } else {
            originalMarginLeft + originalContentWidth - (image.widthPt ?: 0.0)
        }
        else -> posH?.offset ?: 0.0
    }

    val originalAbsoluteYBase: Double = when {
        vRelative == "paragraph" && anchor != null -> {
            val base = anchor.y.value / pageScale
            base + (posV?.offset ?: 0.0)
        }
        posV?.align?.lowercase() == "top" -> if (vRelative == "page") 0.0 else originalMarginTop
        posV?.align?.lowercase() == "center" -> if (vRelative == "page") {
            (meta.effectivePageHeight - (image.heightPt ?: 0.0)) / 2
        } else {
            originalMarginTop + (originalContentHeight - (image.heightPt ?: 0.0)) / 2
        }
        posV?.align?.lowercase() == "bottom" -> if (vRelative == "page") {
            meta.effectivePageHeight - (image.heightPt ?: 0.0)
        } else {
            originalMarginTop + originalContentHeight - (image.heightPt ?: 0.0)
        }
        else -> posV?.offset ?: 0.0
    }
    val extraParagraphOffset = if (vRelative == "paragraph") (image.heightPt ?: 0.0) else 0.0
    val originalAbsoluteY = originalAbsoluteYBase + extraParagraphOffset

    // 直接使用页面缩放比例将绝对位置转换为 dp，保持图片在页面中的相对位置
    val offsetX = (originalAbsoluteX * pageScale).dp
    val offsetY = (originalAbsoluteY * pageScale).dp

    val adjustedOffsetY = if (vRelative == "paragraph") offsetY else offsetY - scrollOffset
    return ImageOffset(x = offsetX, y = adjustedOffsetY)
}

private fun isParagraphEffectivelyBlank(paragraph: WordPaginatedParagraph): Boolean {
    if (paragraph.runs.any { it.isImage }) return false
    return paragraph.plainText.isBlank()
}

private fun calculateLeadingTrimOffset(
    document: WordPaginatedDocument,
    page: WordPaginatedPage,
    meta: WordPaginatedMeta,
    scale: Float
): Dp {
    var leadingBlankCount = 0
    var hasSeenContent = false
    var offset = 0.dp

    for (blockId in page.blockIds) {
        val block = document.blocks[blockId]
        when (block) {
            is WordPaginatedParagraph -> {
                val isBlank = isParagraphEffectivelyBlank(block)
                if (!hasSeenContent && isBlank) {
                    if (leadingBlankCount >= 1) {
                        offset += estimateBlankParagraphHeight(block, meta, scale)
                    }
                    leadingBlankCount++
                } else if (!isBlank) {
                    hasSeenContent = true
                }
            }
            null -> Unit
            else -> {
                hasSeenContent = true
            }
        }
        if (hasSeenContent) {
            break
        }
    }

    return offset
}

private fun estimateBlankParagraphHeight(
    paragraph: WordPaginatedParagraph,
    meta: WordPaginatedMeta,
    scale: Float
): Dp {
    val spacingBefore = TypographyScaling.pointsToDp(
        paragraph.spacing?.before ?: 0.0,
        scale
    )
    val spacingAfter = TypographyScaling.pointsToDp(
        paragraph.spacing?.after ?: 0.0,
        scale
    )
    val baseHeight = TypographyScaling.emptyParagraphHeight(meta, scale)
    val verticalPadding = 2.dp
    return baseHeight + spacingBefore + spacingAfter + verticalPadding
}
