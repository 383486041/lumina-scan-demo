package com.example.lumiscan.domain.model

import android.graphics.Rect
import android.graphics.RectF

/**
 * 文字区域数据模型
 * 用于表示 OCR 检测到的文字区域
 */
data class TextRegion(
    val id: String,              // 唯一标识符
    val boundingBox: RectF,      // View 坐标系下的边界框
    val originalBox: Rect,       // Bitmap 坐标系下的原始边界框
    val text: String,            // 识别出的文字内容
    var isDeleted: Boolean = false  // 是否已被删除
)
