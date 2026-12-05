package com.example.lumiscan.domain.model

import android.graphics.PointF

/**
 * 文档页面领域模型
 */
data class Page(
    val id: String,
    val documentId: String,
    val imagePath: String,
    val thumbPath: String?,
    val order: Int,
    val filterMode: FilterMode = FilterMode.NONE,
    val polygon: List<PointF>? = null,  // 四个角点坐标
    val originalImagePath: String? = null  // 原图路径（用于手写擦除等需要保留原图的场景）
)