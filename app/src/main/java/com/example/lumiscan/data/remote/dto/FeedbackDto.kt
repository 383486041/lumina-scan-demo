package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 反馈相关数据模型
 */
object FeedbackDto {

    /**
     * 提交反馈请求
     */
    data class SubmitRequest(
        @SerializedName("feedbackType")
        val type: String,
        val title: String,
        @SerializedName("feedbackContent")
        val content: String,
        @SerializedName("pictureUrls")
        val images: List<String>? = null,
        @SerializedName("contactInfo")
        val contact: String? = null
    )

    /**
     * 提交反馈响应
     */
    data class SubmitResponse(
        val id: Long,
        val status: String?
    )

    /**
     * 反馈类型
     */
    data class FeedbackType(
        val value: String,
        val label: String,
        val description: String? = null
    )

    /**
     * 反馈列表响应
     */
    data class ListResponse(
        val list: List<FeedbackItem>
    )

    /**
     * 单条反馈
     */
    data class FeedbackItem(
        val id: Long,
        @SerializedName("feedbackType")
        val type: String,
        val title: String,
        val status: String,
        val createdAt: String?
    )

    /**
     * 反馈详情
     */
    data class DetailResponse(
        val id: Long,
        @SerializedName("feedbackType")
        val type: String,
        val title: String,
        @SerializedName("feedbackContent")
        val content: String,
        @SerializedName("pictureUrls")
        val images: List<String>?,
        val status: String,
        val reply: String?,
        val createdAt: String?
    )
}
