package com.example.lumiscan.ui.word.compose.paragraph

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.lumiscan.ui.word.compose.common.AttributedTextBuilder
import com.example.lumiscan.ui.word.compose.common.TabbedText
import com.example.lumiscan.ui.word.compose.common.TypographyScaling
import com.example.lumiscan.ui.word.model.WordPaginatedImage
import com.example.lumiscan.ui.word.model.WordPaginatedMeta
import com.example.lumiscan.ui.word.model.WordPaginatedParagraph

/**
 * 段落视图（只读模式）
 */
@Composable
fun ParagraphView(
    paragraph: WordPaginatedParagraph,
    meta: WordPaginatedMeta,
    scale: Float,
    images: Map<String, WordPaginatedImage>?,
    contentWidth: Dp,
    modifier: Modifier = Modifier,
    isEditing: Boolean = false,
    onClick: () -> Unit = {}
) {
    val textAlign = AttributedTextBuilder.getTextAlign(paragraph.alignment)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    // 判断是否为空白段落
    val isBlankParagraph = paragraph.runs.none { it.isImage } && paragraph.plainText.isBlank()

    // 计算行高，空白行缩小到一半
    val firstTextRun = paragraph.runs.firstOrNull { !it.isImage }
    val fontSize = TypographyScaling.scaledFontSize(
        firstTextRun?.fontSize,
        meta,
        scale
    )
    val lineHeight = (fontSize * meta.effectiveLineHeight.toFloat() * if (isBlankParagraph) 0.5f else 1f).sp

    // 计算缩进
    val leftIndent = TypographyScaling.pointsToDp(
        paragraph.indent?.left ?: 0.0,
        scale
    )
    val rightIndent = TypographyScaling.pointsToDp(
        paragraph.indent?.right ?: 0.0,
        scale
    )
    val firstLineIndent = TypographyScaling.pointsToDp(
        paragraph.indent?.firstLine ?: 0.0,
        scale
    )

    // 计算间距
    val spacingBefore = TypographyScaling.pointsToDp(
        paragraph.spacing?.before ?: 0.0,
        scale
    )
    val spacingAfter = TypographyScaling.pointsToDp(
        paragraph.spacing?.after ?: 0.0,
        scale
    )

    val maxWidth = (contentWidth - leftIndent - rightIndent).coerceAtLeast(0.dp)
    val segments = splitRuns(paragraph.runs, images)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = leftIndent, end = rightIndent)
            .padding(top = spacingBefore, bottom = spacingAfter)
            .then(
                if (isEditing) {
                    Modifier.border(1.5.dp, Color(0xFF2979FF), RoundedCornerShape(2.dp))
                } else {
                    Modifier.clickable { onClick() }
                }
            )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            segments.forEach { segment ->
                when (segment) {
                    is ParagraphSegment.TextSegment -> {
                        val hasTabs = segment.runs.any { it.text.contains("\t") }
                        val tabStops = paragraph.tabStops
                        val tabLines = if (hasTabs || !tabStops.isNullOrEmpty()) {
                            AttributedTextBuilder.buildTabLines(
                                runs = segment.runs,
                                meta = meta,
                                scale = scale,
                                tabStops = tabStops,
                                textMeasurer = textMeasurer,
                                density = density
                            )
                        } else {
                            null
                        }
                        if (tabLines != null) {
                            TabbedText(
                                lines = tabLines,
                                lineHeight = lineHeight,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 1.dp)
                            )
                        } else {
                            Text(
                                text = AttributedTextBuilder.buildRunsText(segment.runs, meta, scale),
                                textAlign = textAlign,
                                lineHeight = lineHeight,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    lineHeightStyle = LineHeightStyle(
                                        alignment = LineHeightStyle.Alignment.Proportional,
                                        trim = LineHeightStyle.Trim.Both
                                    )
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 1.dp)
                            )
                        }
                    }
                    is ParagraphSegment.ImageSegment -> {
                        val imageInfo = segment.run.imageId?.let { images?.get(it) }
                        val imageUrl = imageInfo?.url ?: imageInfo?.thumbnailUrl
                        if (!imageUrl.isNullOrBlank()) {
                            val size = AttributedTextBuilder.calculateImageSize(
                                segment.run,
                                imageInfo,
                                scale,
                                maxWidth
                            )
                            AsyncImage(
                                model = imageUrl,
                                contentDescription = imageInfo?.altText ?: segment.run.altText ?: "图片",
                                modifier = Modifier
                                    .width(size.width)
                                    .height(size.height)
                                    .padding(vertical = 2.dp)
                            )
                        } else {
                            Text(
                                text = "[图片]",
                                textAlign = textAlign,
                                lineHeight = lineHeight,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed class ParagraphSegment {
    data class TextSegment(val runs: List<com.example.lumiscan.ui.word.model.WordPaginatedRun>) : ParagraphSegment()
    data class ImageSegment(val run: com.example.lumiscan.ui.word.model.WordPaginatedRun) : ParagraphSegment()
}

private fun splitRuns(
    runs: List<com.example.lumiscan.ui.word.model.WordPaginatedRun>,
    images: Map<String, WordPaginatedImage>?
): List<ParagraphSegment> {
    if (runs.isEmpty()) return emptyList()
    val segments = mutableListOf<ParagraphSegment>()
    val buffer = mutableListOf<com.example.lumiscan.ui.word.model.WordPaginatedRun>()

    fun flushBuffer() {
        if (buffer.isNotEmpty()) {
            segments.add(ParagraphSegment.TextSegment(buffer.toList()))
            buffer.clear()
        }
    }

    runs.forEach { run ->
        if (run.isImage) {
            val imageInfo = run.imageId?.let { images?.get(it) }
            if (imageInfo?.layoutType == "anchor" &&
                (imageInfo.positionH != null || imageInfo.positionV != null)
            ) {
                return@forEach
            }
            flushBuffer()
            segments.add(ParagraphSegment.ImageSegment(run))
        } else {
            buffer.add(run)
        }
    }
    flushBuffer()
    return segments
}

/**
 * 段落内联编辑器
 * 使用固定高度避免编辑时布局抖动
 */
@Composable
fun ParagraphInlineEditor(
    blockId: String,
    paragraph: WordPaginatedParagraph,
    meta: WordPaginatedMeta,
    scale: Float,
    initialText: String,
    onTextChange: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    contentWidth: Float = 0f  // 用于计算固定高度
) {
    var textFieldValue by remember(blockId) { mutableStateOf(TextFieldValue(initialText)) }
    val focusRequester = remember { FocusRequester() }

    // 使用传入的 scale 保持与预览模式一致
    val firstTextRun = paragraph.runs.firstOrNull { !it.isImage }
    val fontSize = TypographyScaling.scaledFontSize(
        firstTextRun?.fontSize,
        meta,
        scale
    )
    val isBold = firstTextRun?.bold == true
    val isItalic = firstTextRun?.italic == true
    val isUnderline = firstTextRun?.underline == true

    // 计算缩进（使用传入的 scale 保持一致）
    val leftIndent = TypographyScaling.pointsToDp(
        paragraph.indent?.left ?: 0.0,
        scale
    )
    val rightIndent = TypographyScaling.pointsToDp(
        paragraph.indent?.right ?: 0.0,
        scale
    )

    // 计算固定高度（基于初始文本，避免编辑时布局抖动）
    val fixedHeight = remember(blockId, scale, contentWidth) {
        calculateParagraphHeight(paragraph, meta, scale, contentWidth)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = leftIndent, end = rightIndent)
            .then(
                if (fixedHeight > 0) Modifier.heightIn(min = fixedHeight.dp) else Modifier
            )
            .border(1.5.dp, Color(0xFF2979FF), RoundedCornerShape(2.dp))
            .background(Color.White)
            .padding(4.dp)
    ) {
        BasicTextField(
            value = textFieldValue,
            onValueChange = { newValue ->
                textFieldValue = newValue
                onTextChange(newValue.text)
            },
            textStyle = TextStyle(
                fontSize = fontSize.sp,
                fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (isItalic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                color = Color.Black,
                lineHeight = (fontSize * meta.effectiveLineHeight.toFloat()).sp,
                textDecoration = if (isUnderline) androidx.compose.ui.text.style.TextDecoration.Underline else null
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
        )
    }

    // 自动获取焦点（延迟以避免布局抖动）
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        focusRequester.requestFocus()
    }
}

/**
 * 计算段落高度（用于固定高度避免抖动）
 */
private fun calculateParagraphHeight(
    paragraph: WordPaginatedParagraph,
    meta: WordPaginatedMeta,
    scale: Float,
    contentWidth: Float
): Float {
    if (contentWidth <= 0) return 0f

    val fontSize = TypographyScaling.scaledFontSize(
        paragraph.runs.firstOrNull()?.fontSize,
        meta,
        scale
    )
    val lineHeight = fontSize * (meta.lineHeight?.toFloat() ?: 1.15f)
    val text = paragraph.plainText

    // 估算行数
    val estimatedLines = if (text.isEmpty()) {
        1
    } else {
        maxOf(1, (text.length * fontSize / contentWidth).toInt() + 1)
    }

    return maxOf(lineHeight, estimatedLines * lineHeight)
}
