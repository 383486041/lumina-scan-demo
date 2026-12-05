package com.example.lumiscan.ui.word.model

import com.google.gson.annotations.SerializedName

/**
 * 分页信息
 */
data class WordPaginatedPage(
    @SerializedName("pageIndex")
    val pageIndex: Int,

    @SerializedName("blockIds")
    val blockIds: List<String>
)
