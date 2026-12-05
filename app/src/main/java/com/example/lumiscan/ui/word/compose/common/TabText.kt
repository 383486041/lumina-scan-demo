package com.example.lumiscan.ui.word.compose.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text

@Composable
fun TabbedText(
    lines: List<AttributedTextBuilder.TabLine>,
    lineHeight: TextUnit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val lineHeightDp = with(density) { lineHeight.toDp() }

    Column(modifier = modifier) {
        lines.forEach { line ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(lineHeightDp),
                verticalAlignment = Alignment.Top
            ) {
                line.segments.forEach { segment ->
                    when (segment) {
                        is AttributedTextBuilder.TabSegment.Text -> {
                            Text(
                                text = segment.text,
                                style = TextStyle(
                                    fontSize = segment.style.fontSize,
                                    fontWeight = segment.style.fontWeight,
                                    fontStyle = segment.style.fontStyle,
                                    textDecoration = segment.style.textDecoration,
                                    color = segment.style.color,
                                    letterSpacing = segment.style.letterSpacing,
                                    lineHeight = lineHeight,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    lineHeightStyle = LineHeightStyle(
                                        alignment = LineHeightStyle.Alignment.Proportional,
                                        trim = LineHeightStyle.Trim.Both
                                    )
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        is AttributedTextBuilder.TabSegment.Tab -> {
                            TabLeader(
                                width = segment.width,
                                height = lineHeightDp,
                                leader = segment.leader,
                                color = segment.color
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabLeader(
    width: Dp,
    height: Dp,
    leader: String?,
    color: Color
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
    ) {
        if (leader.isNullOrBlank() || leader == "none") {
            Spacer(modifier = Modifier.fillMaxSize())
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 1.dp.toPx()
                val y = size.height * 0.75f
                val pathEffect = when (leader) {
                    "dot" -> PathEffect.dashPathEffect(floatArrayOf(0f, 6f), 0f)
                    "hyphen" -> PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    "underscore" -> null
                    else -> null
                }
                drawLine(
                    color = color,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                    pathEffect = pathEffect
                )
            }
        }
    }
}
