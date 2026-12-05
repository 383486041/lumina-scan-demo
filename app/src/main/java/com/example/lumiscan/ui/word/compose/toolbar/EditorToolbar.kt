package com.example.lumiscan.ui.word.compose.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 底部编辑工具栏
 */
@Composable
fun EditorToolbar(
    isSaving: Boolean,
    hasUnsavedChanges: Boolean,
    onPageSetup: () -> Unit,
    onFontStyle: () -> Unit,
    onAlignment: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shadowElevation = 8.dp,
        color = Color.White
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 页面设置
            ToolbarButton(
                icon = Icons.Default.Description,
                title = "页面",
                onClick = onPageSetup
            )

            // 字体样式
            ToolbarButton(
                icon = Icons.Default.TextFormat,
                title = "字体",
                onClick = onFontStyle
            )

            // 对齐方式
            ToolbarButton(
                icon = Icons.Default.FormatAlignLeft,
                title = "对齐",
                onClick = onAlignment
            )

            // 保存按钮
            ToolbarButton(
                icon = if (isSaving) Icons.Default.Sync else Icons.Default.Save,
                title = if (isSaving) "保存中" else "保存",
                onClick = onSave,
                enabled = !isSaving && hasUnsavedChanges,
                highlighted = hasUnsavedChanges
            )
        }
    }
}

/**
 * 工具栏按钮
 */
@Composable
private fun ToolbarButton(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    highlighted: Boolean = false
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(enabled = enabled) { onClick() }
            .padding(8.dp)
            .alpha(if (enabled) 1f else 0.5f)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (highlighted) Color(0xFF2979FF) else Color(0xFF333333),
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = title,
            fontSize = 11.sp,
            color = if (highlighted) Color(0xFF2979FF) else Color(0xFF333333)
        )
    }
}

/**
 * 对齐方式选择弹窗
 */
@Composable
fun AlignmentSheet(
    currentAlignment: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("对齐方式") },
        text = {
            Column {
                AlignmentOption(
                    icon = Icons.Default.FormatAlignLeft,
                    title = "左对齐",
                    isSelected = currentAlignment == "left" || currentAlignment == null,
                    onClick = { onSelect("left"); onDismiss() }
                )
                AlignmentOption(
                    icon = Icons.Default.FormatAlignCenter,
                    title = "居中",
                    isSelected = currentAlignment == "center",
                    onClick = { onSelect("center"); onDismiss() }
                )
                AlignmentOption(
                    icon = Icons.Default.FormatAlignRight,
                    title = "右对齐",
                    isSelected = currentAlignment == "right",
                    onClick = { onSelect("right"); onDismiss() }
                )
                AlignmentOption(
                    icon = Icons.Default.FormatAlignJustify,
                    title = "两端对齐",
                    isSelected = currentAlignment == "justify",
                    onClick = { onSelect("justify"); onDismiss() }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun AlignmentOption(
    icon: ImageVector,
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .background(if (isSelected) Color(0xFFE3F2FD) else Color.Transparent)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (isSelected) Color(0xFF2979FF) else Color(0xFF666666)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            color = if (isSelected) Color(0xFF2979FF) else Color(0xFF333333)
        )
        if (isSelected) {
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "已选择",
                tint = Color(0xFF2979FF)
            )
        }
    }
}

/**
 * 字体样式选择弹窗
 */
@Composable
fun FontStyleSheet(
    isBold: Boolean,
    isItalic: Boolean,
    isUnderline: Boolean,
    onBoldChange: (Boolean) -> Unit,
    onItalicChange: (Boolean) -> Unit,
    onUnderlineChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("字体样式") },
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    // 加粗
                    StyleToggleButton(
                        icon = Icons.Default.FormatBold,
                        title = "加粗",
                        isSelected = isBold,
                        onClick = { onBoldChange(!isBold) }
                    )
                    // 斜体
                    StyleToggleButton(
                        icon = Icons.Default.FormatItalic,
                        title = "斜体",
                        isSelected = isItalic,
                        onClick = { onItalicChange(!isItalic) }
                    )
                    // 下划线
                    StyleToggleButton(
                        icon = Icons.Default.FormatUnderlined,
                        title = "下划线",
                        isSelected = isUnderline,
                        onClick = { onUnderlineChange(!isUnderline) }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        }
    )
}

@Composable
private fun StyleToggleButton(
    icon: ImageVector,
    title: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable { onClick() }
            .background(
                if (isSelected) Color(0xFFE3F2FD) else Color.Transparent,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
            )
            .padding(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (isSelected) Color(0xFF2979FF) else Color(0xFF666666),
            modifier = Modifier.size(28.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = title,
            fontSize = 12.sp,
            color = if (isSelected) Color(0xFF2979FF) else Color(0xFF666666)
        )
    }
}
