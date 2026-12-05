package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.analytics.enums.DocSource
import com.example.lumiscan.analytics.enums.DocType
import com.example.lumiscan.analytics.enums.EntrySource
import com.example.lumiscan.analytics.enums.ViewType

/**
 * 文档模块埋点 (精简版 - 8个事件)
 */
object DocEvents {

    /** 创建文档 */
    fun trackCreate(context: Context, docType: DocType, pageCount: Int, source: DocSource) {
        AnalyticsService.track(context, EventIds.DOC_CREATE, mapOf(
            ParamKeys.DOC_TYPE to docType.value,
            ParamKeys.PAGE_COUNT to pageCount,
            ParamKeys.SOURCE to source.value
        ))
    }

    /** 创建文档（字符串参数） */
    fun trackCreate(context: Context, docType: String, pageCount: Int, source: String) {
        AnalyticsService.track(context, EventIds.DOC_CREATE, mapOf(
            ParamKeys.DOC_TYPE to docType,
            ParamKeys.PAGE_COUNT to pageCount,
            ParamKeys.SOURCE to source
        ))
    }

    /** 打开文档 */
    fun trackOpen(context: Context, docId: String, source: EntrySource) {
        AnalyticsService.track(context, EventIds.DOC_OPEN, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.ENTRY_SOURCE to source.value
        ))
    }

    /** 重命名 */
    fun trackRename(context: Context, docId: String) {
        AnalyticsService.track(context, EventIds.DOC_RENAME, mapOf(
            ParamKeys.DOC_ID to docId
        ))
    }

    /** 删除文档 */
    fun trackDelete(context: Context, docId: String, isBatch: Boolean = false) {
        AnalyticsService.track(context, EventIds.DOC_DELETE, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.IS_BATCH to isBatch
        ))
    }

    /** 移动文档 */
    fun trackMove(context: Context, docId: String) {
        AnalyticsService.track(context, EventIds.DOC_MOVE, mapOf(
            ParamKeys.DOC_ID to docId
        ))
    }

    /** 收藏切换 */
    fun trackFavorite(context: Context, docId: String, isFavorite: Boolean) {
        AnalyticsService.track(context, EventIds.DOC_FAVORITE_TOGGLE, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.IS_FAVORITE to isFavorite
        ))
    }

    /** 搜索文档 */
    fun trackSearch(context: Context, keyword: String, resultCount: Int) {
        AnalyticsService.track(context, EventIds.DOC_SEARCH, mapOf(
            ParamKeys.KEYWORD to keyword,
            ParamKeys.RESULT_COUNT to resultCount
        ))
    }

    /** 切换视图 */
    fun trackViewSwitch(context: Context, viewType: ViewType) {
        AnalyticsService.track(context, EventIds.DOC_VIEW_SWITCH, mapOf(
            ParamKeys.VIEW_TYPE to viewType.value
        ))
    }
}
