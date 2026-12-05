package com.example.lumiscan.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * Banner 轮播图相关数据模型
 * API: GET /banners?position=home
 */
object BannerDto {

    /**
     * Banner 列表响应
     */
    data class BannerListResponse(
        @SerializedName("list")
        val list: List<BannerItem>
    )

    /**
     * 单个 Banner 数据
     */
    data class BannerItem(
        @SerializedName("id")
        val id: Long,

        @SerializedName("title")
        val title: String,

        /** 图片 OSS 路径 */
        @SerializedName("imageUrl")
        val imageUrl: String,

        /** 跳转类型: url / internal / none */
        @SerializedName("linkType")
        val linkType: String,

        /** 跳转值: URL 或内部路由标识 */
        @SerializedName("linkValue")
        val linkValue: String?,

        /** 展示位置 */
        @SerializedName("position")
        val position: String
    )
}
