package com.example.lumiscan.domain.model

import android.graphics.PointF

/**
 * 扫描结果模型
 */
data class ScanResult(
    val imagePath: String,
    val detectedEdges: List<PointF>?,
    val confidence: Float = 0f
)