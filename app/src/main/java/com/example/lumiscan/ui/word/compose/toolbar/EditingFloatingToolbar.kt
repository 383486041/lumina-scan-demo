package com.example.lumiscan.ui.word.compose.toolbar

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 编辑时的浮动工具栏
 * 显示在页面底部，包含样式按钮和完成按钮
 */
@Composable
fun EditingFloatingToolbar(
    isVisible: Boolean,
    isBold: Boolean,
    isItalic: Boolean,
    isUnderline: Boolean,
    currentAlignment: String?,
    onBoldClick: () -> Unit,
    onItalicClick: () -> Unit,
    onUnderlineClick: () -> Unit,
    onAlignmentClick: () -> Unit,
    onDoneClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = isVisible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
        modifier = modifier
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(8.dp),
            color = Color.White,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 样式按钮组
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 加粗
                    StyleIconButton(
                        icon = Icons.Default.FormatBold,
                        contentDescription = "加粗",
                        isSelected = isBold,
                        onClick = onBoldClick
                    )

                    // 斜体
                    StyleIconButton(
                        icon = Icons.Default.FormatItalic,
                        contentDescription = "斜体",
                        isSelected = isItalic,
                        onClick = onItalicClick
                    )

                    // 下划线
                    StyleIconButton(
                        icon = Icons.Default.FormatUnderlined,
                        contentDescription = "下划线",
                        isSelected = isUnderline,
                        onClick = onUnderlineClick
                    )

                    // 分隔线
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(24.dp)
                            .background(Color(0xFFE0E0E0))
                    )
                    Spacer(modifier = Modifier.width(8.dp))

                    // 对齐方式
                    StyleIconButton(
                        icon = getAlignmentIcon(currentAlignment),
                        contentDescription = "对齐方式",
                        isSelected = false,
                        onClick = onAlignmentClick
                    )
                }

                // 完成按钮
                Button(
                    onClick = onDoneClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF2979FF)
                    ),
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "完成",
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

/**
 * 样式图标按钮
 */
@Composable
private fun StyleIconButton(
    icon: ImageVector,
    contentDescription: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(
                color = if (isSelected) Color(0xFFE3F2FD) else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isSelected) Color(0xFF2979FF) else Color(0xFF666666),
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * 根据对齐方式获取图标
 */
private fun getAlignmentIcon(alignment: String?): ImageVector {
    return when (alignment?.lowercase()) {
        "center" -> Icons.Default.FormatAlignCenter
        "right" -> Icons.Default.FormatAlignRight
        "justify" -> Icons.Default.FormatAlignJustify
        else -> Icons.Default.FormatAlignLeft
    }
}
