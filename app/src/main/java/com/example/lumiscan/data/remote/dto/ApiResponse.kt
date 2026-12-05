package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * 标准API响应包装
 * 符合API规范的响应格式
 */
data class ApiResponse<T>(
    @SerializedName("code")
    val code: Int,

    @SerializedName("message")
    val message: String,

    @SerializedName("data")
    val data: T?,

    @SerializedName("timestamp")
    val timestamp: Long? = null
)

