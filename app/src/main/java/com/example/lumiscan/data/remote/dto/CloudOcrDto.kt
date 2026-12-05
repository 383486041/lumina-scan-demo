package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 文字识别的通用数据结构
 *
 * 这里刻意保持与常见 OCR 服务一致的字段命名（Text / Detail / Value），
 * 方便你把自己的识别服务结果直接映射进来。
 */
data class CloudOCRDetail(
    @SerializedName("Type")
    val type: String?,

    @SerializedName("Value")
    val value: String?,

    @SerializedName("Confidence")
    val confidence: Double?,

    @SerializedName("InGraph")
    val inGraph: Boolean?,

    @SerializedName("ColumnIndex")
    val columnIndex: Int?,

    @SerializedName("RowIndex")
    val rowIndex: Int?,

    @SerializedName("ColumnSpan")
    val columnSpan: Int?,

    @SerializedName("RowSpan")
    val rowSpan: Int?
)

data class CloudOCRInfo(
    @SerializedName("Text")
    val text: String?,

    @SerializedName("Detail")
    val detail: List<CloudOCRDetail>?
)

data class CloudOCRDataContainer(
    @SerializedName("OcrInfo")
    val ocrInfo: List<CloudOCRInfo>?
)
