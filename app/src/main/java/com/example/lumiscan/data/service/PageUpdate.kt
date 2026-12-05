package com.example.lumiscan.data.service

/** 文档页数达到上限异常 */
class PageLimitException(message: String = "文档页数已达上限") : Exception(message)

/**
 * 页面更新操作的密封类
 * 用于描述对文档页面的各种操作
 */
sealed class PageUpdate {
    /**
     * 添加新页面
     * @param imagePath 图片本地路径
     * @param order 页面顺序（从1开始）
     */
    data class Add(
        val imagePath: String,
        val order: Int
    ) : PageUpdate()

    /**
     * 删除页面
     * @param pageId 页面ID
     */
    data class Delete(
        val pageId: String
    ) : PageUpdate()

    /**
     * 替换页面图片
     * @param pageId 页面ID
     * @param newImagePath 新图片路径
     */
    data class Replace(
        val pageId: String,
        val newImagePath: String
    ) : PageUpdate()

    /**
     * 移动页面位置
     * @param pageId 页面ID
     * @param newOrder 新的顺序位置
     */
    data class Move(
        val pageId: String,
        val newOrder: Int
    ) : PageUpdate()
}

/**
 * 同步结果
 */
data class SyncResult(
    val syncType: String = "",
    val documentCount: Int = 0,
    val pageCount: Int = 0,
    val success: Boolean = true,
    val duration: Long = 0,
    val errorMessage: String? = null
)
