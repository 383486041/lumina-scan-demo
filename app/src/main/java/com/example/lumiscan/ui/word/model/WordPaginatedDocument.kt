package com.example.lumiscan.ui.word.model

import com.google.gson.annotations.SerializedName

/**
 * 分页Word文档模型
 * 对应服务端 WordPaginatedDocument 结构
 */
data class WordPaginatedDocument(
    @SerializedName("meta")
    val meta: WordPaginatedMeta,

    @SerializedName("pages")
    val pages: List<WordPaginatedPage>,

    @SerializedName("blocks")
    val blocks: Map<String, Any>,  // 可以是 WordPaginatedParagraph 或 WordPaginatedTable

    @SerializedName("blockOrder")
    val blockOrder: List<String>? = null,

    @SerializedName("images")
    val images: Map<String, WordPaginatedImage>? = null,

    @SerializedName("alignmentHints")
    val alignmentHints: AlignmentHints? = null
) {
    /**
     * 获取指定页面的浮动图片（在文字下方）
     */
    fun getFloatingImagesBehind(page: WordPaginatedPage): List<WordPaginatedImage> {
        val imageMap = images ?: return emptyList()
        return page.blockIds.flatMap { blockId ->
            imageMap.values.filter { img ->
                img.layoutType == "anchor" &&
                img.anchorBlockId == blockId &&
                img.behindDoc == true
            }
        }
    }

    /**
     * 获取指定页面的浮动图片（在文字上方）
     */
    fun getFloatingImagesAbove(page: WordPaginatedPage): List<WordPaginatedImage> {
        val imageMap = images ?: return emptyList()
        return page.blockIds.flatMap { blockId ->
            imageMap.values.filter { img ->
                img.layoutType == "anchor" &&
                img.anchorBlockId == blockId &&
                (img.behindDoc == false || img.behindDoc == null)
            }
        }
    }

    /**
     * 更新段落块
     */
    fun updateParagraph(blockId: String, newParagraph: WordPaginatedParagraph): WordPaginatedDocument {
        val newBlocks = blocks.toMutableMap()
        newBlocks[blockId] = newParagraph
        return copy(blocks = newBlocks)
    }

    /**
     * 更新表格块
     */
    fun updateTable(blockId: String, newTable: WordPaginatedTable): WordPaginatedDocument {
        val newBlocks = blocks.toMutableMap()
        newBlocks[blockId] = newTable
        return copy(blocks = newBlocks)
    }

    /**
     * 更新元信息
     */
    fun updateMeta(newMeta: WordPaginatedMeta): WordPaginatedDocument {
        return copy(meta = newMeta)
    }

    /**
     * 获取总页数
     */
    val pageCount: Int
        get() = pages.size
}

/**
 * 对齐提示
 */
data class AlignmentHints(
    @SerializedName("detectTableAlignment")
    val detectTableAlignment: Boolean? = null
)
