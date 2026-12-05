package com.example.lumiscan.ui.word.compose.common

import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.lumiscan.ui.word.model.WordPaginatedMeta
import com.example.lumiscan.ui.word.model.WordPaginatedImage
import com.example.lumiscan.ui.word.model.WordPaginatedParagraph
import com.example.lumiscan.ui.word.model.WordPaginatedRun
import com.example.lumiscan.ui.word.model.WordPaginatedTabStop

/**
 * 富文本构建工具
 * 将段落转换为 AnnotatedString
 */
object AttributedTextBuilder {

    private const val NBSP = '\u00A0'
    private const val DEFAULT_TAB_INTERVAL_PT = 36.0
    private const val MIN_TAB_WIDTH_PT = 4.0
    private const val UNDERLINE_SPACE_KERN_RATIO = 0.1f

    data class TabLine(
        val segments: List<TabSegment>
    )

    sealed class TabSegment {
        data class Text(val text: String, val style: SpanStyle) : TabSegment()
        data class Tab(val width: Dp, val leader: String?, val color: Color) : TabSegment()
    }

    /**
     * 构建段落的富文本
     */
    fun build(
        paragraph: WordPaginatedParagraph,
        meta: WordPaginatedMeta,
        scale: Float
    ): AnnotatedString = buildAnnotatedString {
        paragraph.runs.forEach { run ->
            // 跳过图片类型的 run
            if (run.isImage) return@forEach

            val runTextStyle = buildRunTextStyle(run, meta, scale)
            val text = runTextStyle.text
            if (text.isEmpty()) return@forEach

            withStyle(
                runTextStyle.style
            ) {
                append(text)
            }
        }

        // 空段落保持可测量
        if (paragraph.runs.all { it.isImage || it.text.isEmpty() }) {
            withStyle(SpanStyle(color = Color.Transparent)) {
                append(" ")
            }
        }
    }

    /**
     * 构建多个Run的富文本（不含图片）
     */
    fun buildRunsText(
        runs: List<WordPaginatedRun>,
        meta: WordPaginatedMeta,
        scale: Float
    ): AnnotatedString = buildAnnotatedString {
        runs.forEach { run ->
            if (run.isImage) return@forEach
            val runTextStyle = buildRunTextStyle(run, meta, scale)
            val text = runTextStyle.text
            if (text.isEmpty()) return@forEach

            withStyle(
                runTextStyle.style
            ) {
                append(text)
            }
        }

        if (runs.all { it.isImage || it.text.isEmpty() }) {
            withStyle(SpanStyle(color = Color.Transparent)) {
                append(" ")
            }
        }
    }

    /**
     * 构建单个 Run 的富文本
     */
    fun buildRun(
        run: WordPaginatedRun,
        meta: WordPaginatedMeta,
        scale: Float
    ): AnnotatedString = buildAnnotatedString {
        if (run.isImage) return@buildAnnotatedString

        val runTextStyle = buildRunTextStyle(run, meta, scale)
        val text = runTextStyle.text
        if (text.isEmpty()) return@buildAnnotatedString

        withStyle(
            runTextStyle.style
        ) {
            append(text)
        }
    }

    /**
     * 获取段落对齐方式
     */
    fun getTextAlign(alignment: String?): TextAlign {
        return when (alignment?.lowercase()) {
            "center" -> TextAlign.Center
            "right" -> TextAlign.End
            "justify", "both" -> TextAlign.Justify
            else -> TextAlign.Start
        }
    }

    /**
     * 解析十六进制颜色
     */
    fun parseHexColor(hex: String): Color {
        val clean = hex.removePrefix("#")
        if (clean.length != 6) return Color.Black
        return try {
            Color(AndroidColor.parseColor("#$clean"))
        } catch (e: Exception) {
            Color.Black
        }
    }

    /**
     * Color 转十六进制字符串
     */
    fun colorToHex(color: Color): String {
        val r = (color.red * 255).toInt()
        val g = (color.green * 255).toInt()
        val b = (color.blue * 255).toInt()
        return String.format("#%02X%02X%02X", r, g, b)
    }

    data class ImageSize(
        val width: Dp,
        val height: Dp
    )

    fun calculateImageSize(
        run: WordPaginatedRun,
        image: WordPaginatedImage?,
        scale: Float,
        maxWidth: Dp
    ): ImageSize {
        val widthPt = run.width ?: image?.widthPt ?: 120.0
        val heightPt = run.height ?: image?.heightPt ?: 120.0
        var widthDp = TypographyScaling.pointsToDp(widthPt, scale)
        var heightDp = TypographyScaling.pointsToDp(heightPt, scale)

        if (maxWidth > 0.dp && widthDp > maxWidth) {
            val ratio = maxWidth.value / widthDp.value
            widthDp = maxWidth
            heightDp *= ratio
        }

        return ImageSize(width = widthDp, height = heightDp)
    }

    fun buildTabLines(
        runs: List<WordPaginatedRun>,
        meta: WordPaginatedMeta,
        scale: Float,
        tabStops: List<WordPaginatedTabStop>?,
        textMeasurer: TextMeasurer,
        density: Density
    ): List<TabLine> {
        val tokens = tokenizeRuns(runs, meta, scale)
        val tabStopPx = tabStops?.map { with(density) { TypographyScaling.pointsToDp(it.position, scale).toPx() } }.orEmpty()
        val defaultTabIntervalPx = with(density) { TypographyScaling.pointsToDp(DEFAULT_TAB_INTERVAL_PT, scale).toPx() }
        val minTabWidthPx = with(density) { TypographyScaling.pointsToDp(MIN_TAB_WIDTH_PT, scale).toPx() }
        val lines = mutableListOf<TabLine>()
        val currentSegments = mutableListOf<TabSegment>()
        var currentX = 0f
        var tabIndex = 0

        fun flushLine() {
            if (currentSegments.isNotEmpty()) {
                lines.add(TabLine(currentSegments.toList()))
                currentSegments.clear()
            }
        }

        tokens.forEachIndexed { index, token ->
            when {
                token.isNewline -> {
                    flushLine()
                    currentX = 0f
                    tabIndex = 0
                }
                token.isTab -> {
                    val stop = tabStops?.getOrNull(tabIndex)
                    val alignment = stop?.alignment?.lowercase()
                    val leader = stop?.leader?.lowercase()
                    val targetX = if (tabStopPx.isNotEmpty() && tabIndex < tabStopPx.size) {
                        tabStopPx[tabIndex]
                    } else {
                        kotlin.math.ceil((currentX + 0.001f) / defaultTabIntervalPx) * defaultTabIntervalPx
                    }
                    val lookaheadWidth = if (alignment == "right" || alignment == "center" || alignment == "decimal") {
                        measureLookaheadWidth(tokens, index + 1, textMeasurer)
                    } else {
                        0f
                    }
                    val adjust = when (alignment) {
                        "center" -> lookaheadWidth / 2f
                        "right", "decimal" -> lookaheadWidth
                        else -> 0f
                    }
                    val rawWidth = targetX - currentX - adjust
                    val tabWidth = if (rawWidth > minTabWidthPx) rawWidth else minTabWidthPx
                    val widthDp = with(density) { tabWidth.toDp() }
                    currentSegments.add(
                        TabSegment.Tab(
                            width = widthDp,
                            leader = leader,
                            color = token.style.color ?: Color.Black
                        )
                    )
                    currentX += tabWidth
                    tabIndex++
                }
                else -> {
                    if (token.text.isNotEmpty()) {
                        currentSegments.add(TabSegment.Text(token.text, token.style))
                        currentX += measureTextWidthPx(token.text, token.style, textMeasurer)
                    }
                }
            }
        }

        flushLine()
        return lines
    }

    private data class TextToken(
        val text: String,
        val style: SpanStyle,
        val isTab: Boolean = false,
        val isNewline: Boolean = false
    )

    private fun tokenizeRuns(
        runs: List<WordPaginatedRun>,
        meta: WordPaginatedMeta,
        scale: Float
    ): List<TextToken> {
        val tokens = mutableListOf<TextToken>()
        runs.forEach { run ->
            if (run.isImage) return@forEach
            val runTextStyle = buildRunTextStyle(run, meta, scale)
            val text = runTextStyle.text
            if (text.isEmpty()) return@forEach
            val style = runTextStyle.style

            val buffer = StringBuilder()
            fun flushBuffer() {
                if (buffer.isNotEmpty()) {
                    tokens.add(TextToken(text = buffer.toString(), style = style))
                    buffer.clear()
                }
            }

            text.forEach { ch ->
                when (ch) {
                    '\n' -> {
                        flushBuffer()
                        tokens.add(TextToken(text = "", style = style, isNewline = true))
                    }
                    '\t' -> {
                        flushBuffer()
                        tokens.add(TextToken(text = "", style = style, isTab = true))
                    }
                    else -> buffer.append(ch)
                }
            }
            flushBuffer()
        }
        return tokens
    }

    private fun measureLookaheadWidth(
        tokens: List<TextToken>,
        startIndex: Int,
        textMeasurer: TextMeasurer
    ): Float {
        var width = 0f
        for (i in startIndex until tokens.size) {
            val token = tokens[i]
            if (token.isTab || token.isNewline) break
            width += measureTextWidthPx(token.text, token.style, textMeasurer)
        }
        return width
    }

    private fun measureTextWidthPx(
        text: String,
        style: SpanStyle,
        textMeasurer: TextMeasurer
    ): Float {
        if (text.isEmpty()) return 0f
        val layout = textMeasurer.measure(
            text = AnnotatedString(text),
            style = TextStyle(
                fontSize = style.fontSize,
                fontWeight = style.fontWeight,
                fontStyle = style.fontStyle,
                textDecoration = style.textDecoration,
                color = style.color
            )
        )
        return layout.size.width.toFloat()
    }

    private data class RunTextStyle(
        val text: String,
        val style: SpanStyle
    )

    private fun buildRunTextStyle(
        run: WordPaginatedRun,
        meta: WordPaginatedMeta,
        scale: Float
    ): RunTextStyle {
        val raw = run.text
        if (raw.isEmpty()) {
            val fontSize = TypographyScaling.scaledFontSize(run.fontSize, meta, scale)
            val color = run.color?.let { parseHexColor(it) } ?: Color.Black
            return RunTextStyle(
                text = if (run.underline == true) NBSP.toString() else raw,
                style = SpanStyle(fontSize = fontSize.sp, color = color)
            )
        }

        val isPureUnderlineSpaces = run.underline == true &&
            raw.all { it == ' ' } &&
            raw != "\t"

        val fontSize = TypographyScaling.scaledFontSize(run.fontSize, meta, scale)
        val fontWeight = if (run.bold == true) FontWeight.Bold else FontWeight.Normal
        val fontStyle = if (run.italic == true) FontStyle.Italic else FontStyle.Normal
        val color = run.color?.let { parseHexColor(it) } ?: Color.Black
        val letterSpacing = if (isPureUnderlineSpaces) {
            -(fontSize * UNDERLINE_SPACE_KERN_RATIO).sp
        } else {
            TextUnit.Unspecified
        }

        val textDecoration = if (isPureUnderlineSpaces) null else if (run.underline == true) TextDecoration.Underline else null
        val text = if (isPureUnderlineSpaces) {
            "_".repeat(raw.length)
        } else if (run.underline == true) {
            raw.replace(" ", NBSP.toString())
        } else {
            raw
        }

        return RunTextStyle(
            text = text,
            style = SpanStyle(
                fontSize = fontSize.sp,
                fontWeight = fontWeight,
                fontStyle = fontStyle,
                textDecoration = textDecoration,
                color = color,
                letterSpacing = letterSpacing
            )
        )
    }

}
