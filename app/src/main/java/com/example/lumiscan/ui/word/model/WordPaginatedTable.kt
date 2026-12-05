package com.example.lumiscan.ui.word.model

import com.google.gson.annotations.SerializedName

/**
 * 表格块
 */
data class WordPaginatedTable(
    @SerializedName("type")
    val type: String = "table",

    @SerializedName("rows")
    val rows: List<WordPaginatedTableRow>,

    @SerializedName("alignment")
    val alignment: String? = null,

    @SerializedName("tableWidth")
    val tableWidth: Double? = null,

    @SerializedName("grid")
    val grid: List<Double>? = null,

    @SerializedName("borders")
    val borders: TableBorders? = null
) {
    /**
     * 更新指定单元格的内容
     */
    fun updateCell(
        rowIndex: Int,
        cellIndex: Int,
        newText: String
    ): WordPaginatedTable {
        if (rowIndex < 0 || rowIndex >= rows.size) return this
        val row = rows[rowIndex]
        if (cellIndex < 0 || cellIndex >= row.cells.size) return this

        val newCells = row.cells.toMutableList()
        val cell = newCells[cellIndex]
        newCells[cellIndex] = cell.copy(runs = listOf(WordPaginatedRun(text = newText)))

        val newRows = rows.toMutableList()
        newRows[rowIndex] = row.copy(cells = newCells)

        return copy(rows = newRows)
    }
}

/**
 * 表格行
 */
data class WordPaginatedTableRow(
    @SerializedName("cells")
    val cells: List<WordPaginatedTableCell>,

    @SerializedName("height")
    val height: Double? = null,

    @SerializedName("heightRule")
    val heightRule: String? = null  // "auto", "exact", "atLeast"
)

/**
 * 表格单元格
 */
data class WordPaginatedTableCell(
    @SerializedName("runs")
    val runs: List<WordPaginatedRun>,

    @SerializedName("paragraphs")
    val paragraphs: List<CellParagraph>? = null,

    @SerializedName("width")
    val width: Double? = null,

    @SerializedName("gridSpan")
    val gridSpan: Int? = null,  // 水平合并列数

    @SerializedName("vMerge")
    val vMerge: String? = null,  // "restart", "continue"

    @SerializedName("vAlign")
    val vAlign: String? = null,  // "top", "center", "bottom"

    @SerializedName("borders")
    val borders: TableBorders? = null
) {
    /**
     * 获取单元格纯文本内容
     */
    val plainText: String
        get() = (paragraphs?.flatMap { it.runs } ?: runs)
            .filter { !it.isImage }
            .joinToString("") { it.text }

    /**
     * 判断是否为垂直合并的继续单元格（需要隐藏）
     */
    val isVerticalMergeContinue: Boolean
        get() = vMerge?.lowercase() == "continue"
}

/**
 * 单元格内段落
 */
data class CellParagraph(
    @SerializedName("runs")
    val runs: List<WordPaginatedRun>,

    @SerializedName("alignment")
    val alignment: String? = null,

    @SerializedName("indent")
    val indent: ParagraphIndent? = null,

    @SerializedName("spacing")
    val spacing: ParagraphSpacing? = null,

    @SerializedName("tabStops")
    val tabStops: List<WordPaginatedTabStop>? = null
)

/**
 * 表格边框
 */
data class TableBorders(
    @SerializedName("top")
    val top: Border? = null,

    @SerializedName("left")
    val left: Border? = null,

    @SerializedName("bottom")
    val bottom: Border? = null,

    @SerializedName("right")
    val right: Border? = null,

    @SerializedName("insideH")
    val insideH: Border? = null,  // 内部水平线

    @SerializedName("insideV")
    val insideV: Border? = null   // 内部垂直线
)

/**
 * 边框样式
 */
data class Border(
    @SerializedName("style")
    val style: String? = null,  // "single", "double", "dashed" 等

    @SerializedName("width")
    val width: Double? = null,  // 线宽 (points)

    @SerializedName("color")
    val color: String? = null   // 十六进制颜色
)
