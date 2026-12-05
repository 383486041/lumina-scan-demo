package com.example.lumiscan.ui.word.compose.table

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.lumiscan.ui.word.compose.common.AttributedTextBuilder
import com.example.lumiscan.ui.word.compose.common.TabbedText
import com.example.lumiscan.ui.word.compose.common.TypographyScaling
import com.example.lumiscan.ui.word.model.*

/**
 * 简化版表格视图
 */
@Composable
fun TableView(
    table: WordPaginatedTable,
    blockId: String,
    meta: WordPaginatedMeta,
    scale: Float,
    contentWidth: Dp,
    images: Map<String, WordPaginatedImage>?,
    editingCellId: String?,
    onCellClick: (rowIndex: Int, cellIndex: Int) -> Unit,
    onCellTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = Color(0xFF000000)
    val columnLayout = calculateColumnWidths(table, contentWidth, scale)
    val columnWidths = columnLayout.columns
    val tableWidth = columnLayout.tableWidth
    val colCount = if (columnWidths.isNotEmpty()) columnWidths.size else getColumnCount(table)
    val fallbackColWidth = if (colCount > 0) contentWidth / colCount else contentWidth
    val tableAlignment = when (table.alignment?.lowercase()) {
        "center" -> Alignment.TopCenter
        "right" -> Alignment.TopEnd
        else -> Alignment.TopStart
    }

    Box(
        modifier = modifier
            .width(contentWidth)
    ) {
        Column(
            modifier = Modifier
                .width(tableWidth)
                .align(tableAlignment)
                .border(1.dp, borderColor)
        ) {
            table.rows.forEachIndexed { rowIndex, row ->
                val rowHeight = getRowHeight(row, scale)
                var colIndex = 0

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                ) {
                    row.cells.forEachIndexed { cellIndex, cell ->
                        val cellSpan = cell.gridSpan ?: 1
                        val cellWidth = if (columnWidths.isNotEmpty() && colIndex < columnWidths.size) {
                            val endIndex = (colIndex + cellSpan).coerceAtMost(columnWidths.size)
                            columnWidths.subList(colIndex, endIndex).fold(0.dp) { acc, width -> acc + width }
                        } else {
                            fallbackColWidth * cellSpan
                        }
                        val cellId = "$blockId:$rowIndex:$cellIndex"
                        val isEditing = cellId == editingCellId

                        if (cell.vMerge?.lowercase() != "continue") {
                            SimpleCellView(
                                cell = cell,
                                meta = meta,
                                scale = scale,
                                width = cellWidth,
                                images = images,
                                isEditing = isEditing,
                                onClick = { onCellClick(rowIndex, cellIndex) },
                                onTextChange = onCellTextChange,
                                modifier = Modifier.border(0.5.dp, borderColor)
                            )
                        }
                        colIndex += cellSpan
                    }
                }
            }
        }
    }
}

/**
 * 获取列数
 */
private fun getColumnCount(table: WordPaginatedTable): Int {
    return table.rows.maxOfOrNull { row ->
        row.cells.sumOf { it.gridSpan ?: 1 }
    } ?: 1
}

/**
 * 获取行高
 */
private fun getRowHeight(row: WordPaginatedTableRow, scale: Float): Dp {
    val minHeight = (24 * scale).dp
    val definedHeight = row.height?.let { (it.toFloat() * scale).dp }
    return definedHeight ?: minHeight
}

private data class TableColumnLayout(
    val columns: List<Dp>,
    val tableWidth: Dp
)

private fun calculateColumnWidths(
    table: WordPaginatedTable,
    contentWidth: Dp,
    scale: Float
): TableColumnLayout {
    val gridWidths = table.grid
        ?.filter { it > 0 }
        ?.map { TypographyScaling.pointsToDp(it, scale) }
        .orEmpty()

    if (gridWidths.isEmpty()) {
        return TableColumnLayout(emptyList(), contentWidth)
    }

    val rawWidth = gridWidths.fold(0.dp) { acc, width -> acc + width }
    if (rawWidth <= 0.dp) {
        return TableColumnLayout(emptyList(), contentWidth)
    }

    val scaleFactor = if (rawWidth > contentWidth) {
        contentWidth.value / rawWidth.value
    } else {
        1f
    }
    val adjustedWidths = if (scaleFactor == 1f) {
        gridWidths
    } else {
        gridWidths.map { it * scaleFactor }
    }
    val tableWidth = adjustedWidths.fold(0.dp) { acc, width -> acc + width }
    return TableColumnLayout(adjustedWidths, tableWidth)
}

/**
 * 简化版单元格视图
 */
@Composable
private fun SimpleCellView(
    cell: WordPaginatedTableCell,
    meta: WordPaginatedMeta,
    scale: Float,
    width: Dp,
    images: Map<String, WordPaginatedImage>?,
    isEditing: Boolean,
    onClick: () -> Unit,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val padding = (4 * scale).dp
    val maxContentWidth = (width - padding - padding).coerceAtLeast(0.dp)
    val contentAlignment = when (cell.vAlign?.lowercase()) {
        "center" -> Alignment.CenterStart
        "bottom" -> Alignment.BottomStart
        else -> Alignment.TopStart
    }

    Box(
        modifier = modifier
            .width(width)
            .fillMaxHeight()
            .then(
                if (isEditing) {
                    Modifier
                        .background(Color(0xFFF0F8FF))
                        .border(1.5.dp, Color(0xFF2979FF), RoundedCornerShape(0.dp))
                } else {
                    Modifier
                        .background(Color.White)
                        .clickable { onClick() }
                }
            )
            .padding(padding),
        contentAlignment = contentAlignment
    ) {
        if (isEditing) {
            CellEditor(
                initialText = cell.plainText,
                meta = meta,
                scale = scale,
                onTextChange = onTextChange
            )
        } else {
            CellContent(
                cell = cell,
                meta = meta,
                scale = scale,
                images = images,
                maxWidth = maxContentWidth
            )
        }
    }
}

/**
 * 单元格内容（只读）
 */
@Composable
private fun CellContent(
    cell: WordPaginatedTableCell,
    meta: WordPaginatedMeta,
    scale: Float,
    images: Map<String, WordPaginatedImage>?,
    maxWidth: Dp
) {
    val paragraphs = cell.paragraphs ?: listOf(CellParagraph(runs = cell.runs))
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseFontSize = (meta.effectiveFontSize * scale).sp
    val lineHeight = (baseFontSize.value * meta.effectiveLineHeight.toFloat()).sp

    Column {
        paragraphs.forEach { para ->
            val segments = splitRuns(para.runs, images)
            segments.forEach { segment ->
                val textAlign = AttributedTextBuilder.getTextAlign(para.alignment)
                when (segment) {
                    is ParagraphSegment.TextSegment -> {
                        val hasTabs = segment.runs.any { it.text.contains("\t") }
                        val tabStops = para.tabStops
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
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                text = AttributedTextBuilder.buildRunsText(segment.runs, meta, scale),
                                textAlign = textAlign,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    lineHeightStyle = LineHeightStyle(
                                        alignment = LineHeightStyle.Alignment.Proportional,
                                        trim = LineHeightStyle.Trim.Both
                                    )
                                ),
                                modifier = Modifier.fillMaxWidth()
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
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed class ParagraphSegment {
    data class TextSegment(val runs: List<WordPaginatedRun>) : ParagraphSegment()
    data class ImageSegment(val run: WordPaginatedRun) : ParagraphSegment()
}

private fun splitRuns(
    runs: List<WordPaginatedRun>,
    images: Map<String, WordPaginatedImage>?
): List<ParagraphSegment> {
    if (runs.isEmpty()) return emptyList()
    val segments = mutableListOf<ParagraphSegment>()
    val buffer = mutableListOf<WordPaginatedRun>()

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
 * 单元格编辑器
 */
@Composable
private fun CellEditor(
    initialText: String,
    meta: WordPaginatedMeta,
    scale: Float,
    onTextChange: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialText) }
    val focusRequester = remember { FocusRequester() }
    // 编辑模式使用较小的固定 scale，整体缩小显示
    val editScale = 0.6f
    val fontSize = TypographyScaling.scaledFontSize(null, meta, editScale)

    BasicTextField(
        value = text,
        onValueChange = { newValue ->
            text = newValue
            onTextChange(newValue)
        },
        textStyle = TextStyle(
            fontSize = fontSize.sp,
            color = Color.Black
        ),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
    )

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        focusRequester.requestFocus()
    }
}

/**
 * 构建单元格文本
 */
