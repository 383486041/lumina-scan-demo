package com.example.lumiscan.ui.word.model

import com.google.gson.annotations.SerializedName

/**
 * 段落块
 */
data class WordPaginatedParagraph(
    @SerializedName("type")
    val type: String = "paragraph",

    @SerializedName("runs")
    val runs: List<WordPaginatedRun>,

    @SerializedName("style")
    val style: String? = null,

    @SerializedName("alignment")
    val alignment: String? = null,  // "left", "center", "right", "justify"

    @SerializedName("list")
    val list: ListInfo? = null,

    @SerializedName("indent")
    val indent: ParagraphIndent? = null,

    @SerializedName("spacing")
    val spacing: ParagraphSpacing? = null,

    @SerializedName("tabStops")
    val tabStops: List<WordPaginatedTabStop>? = null,

    @SerializedName("keepNext")
    val keepNext: Boolean? = null,

    @SerializedName("keepLines")
    val keepLines: Boolean? = null,

    @SerializedName("pageBreakBefore")
    val pageBreakBefore: Boolean? = null,

    @SerializedName("pageBreakAfter")
    val pageBreakAfter: Boolean? = null
) {
    /**
     * 获取段落纯文本内容
     */
    val plainText: String
        get() = runs.filter { !it.isImage }.joinToString("") { it.text }

    /**
     * 使用新文本创建更新后的段落（保持第一个Run的样式）
     */
    fun withNewText(newText: String): WordPaginatedParagraph {
        val templateRun = runs.firstOrNull { !it.isImage } ?: WordPaginatedRun(text = "")
        return copy(runs = listOf(templateRun.copy(text = newText)))
    }

    /**
     * 更新指定索引的 Run 文本
     */
    fun updateRunText(runIndex: Int, newText: String): WordPaginatedParagraph {
        if (runIndex < 0 || runIndex >= runs.size) return this
        val newRuns = runs.toMutableList()
        newRuns[runIndex] = newRuns[runIndex].copy(text = newText)
        return copy(runs = newRuns)
    }

    /**
     * 更新指定索引的 Run 样式
     */
    fun updateRunStyle(
        runIndex: Int,
        bold: Boolean? = null,
        italic: Boolean? = null,
        underline: Boolean? = null,
        color: String? = null,
        fontSize: Double? = null
    ): WordPaginatedParagraph {
        if (runIndex < 0 || runIndex >= runs.size) return this
        val run = runs[runIndex]
        val newRuns = runs.toMutableList()
        newRuns[runIndex] = run.copy(
            bold = bold ?: run.bold,
            italic = italic ?: run.italic,
            underline = underline ?: run.underline,
            color = color ?: run.color,
            fontSize = fontSize ?: run.fontSize
        )
        return copy(runs = newRuns)
    }

    /**
     * 更新段落对齐方式
     */
    fun withAlignment(newAlignment: String): WordPaginatedParagraph {
        return copy(alignment = newAlignment)
    }
}

/**
 * 列表信息
 */
data class ListInfo(
    @SerializedName("numId")
    val numId: String,

    @SerializedName("level")
    val level: Int
)

/**
 * 段落缩进
 */
data class ParagraphIndent(
    @SerializedName("left")
    val left: Double? = null,

    @SerializedName("right")
    val right: Double? = null,

    @SerializedName("firstLine")
    val firstLine: Double? = null,

    @SerializedName("hanging")
    val hanging: Double? = null
)

/**
 * 段落间距
 */
data class ParagraphSpacing(
    @SerializedName("before")
    val before: Double? = null,

    @SerializedName("after")
    val after: Double? = null,

    @SerializedName("line")
    val line: Double? = null,

    @SerializedName("lineRule")
    val lineRule: String? = null,  // "auto", "exact", "atLeast"

    @SerializedName("lineHeightMultiple")
    val lineHeightMultiple: Double? = null
)

/**
 * 段落 Tab Stop
 */
data class WordPaginatedTabStop(
    @SerializedName("position")
    val position: Double,

    @SerializedName("alignment")
    val alignment: String? = null,  // "left", "right", "center", "decimal"

    @SerializedName("leader")
    val leader: String? = null      // "dot", "hyphen", "underscore"
)
