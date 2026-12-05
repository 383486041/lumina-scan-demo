package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.analytics.enums.ExportFormat
import com.example.lumiscan.analytics.enums.QuotaType

/**
 * 导出模块埋点 (精简版 - 4个事件)
 */
object ExportEvents {

    /** 开始导出 */
    fun trackStart(context: Context, docId: String, format: ExportFormat, pageCount: Int = 0) {
        AnalyticsService.track(context, EventIds.EXPORT_START, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.FORMAT to format.value,
            ParamKeys.PAGE_COUNT to pageCount
        ))
    }

    /** 开始导出（字符串参数） */
    fun trackStart(context: Context, docId: String, format: String, pageCount: Int = 0) {
        AnalyticsService.track(context, EventIds.EXPORT_START, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.FORMAT to format,
            ParamKeys.PAGE_COUNT to pageCount
        ))
    }

    /** 导出成功 */
    fun trackSuccess(context: Context, docId: String, format: ExportFormat, fileSize: Long, durationMs: Long) {
        AnalyticsService.track(context, EventIds.EXPORT_SUCCESS, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.FORMAT to format.value,
            ParamKeys.FILE_SIZE to fileSize,
            ParamKeys.DURATION_MS to durationMs
        ))
    }

    /** 导出失败 */
    fun trackFail(context: Context, docId: String, format: ExportFormat, errorCode: String?, errorMsg: String?) {
        AnalyticsService.track(context, EventIds.EXPORT_FAIL, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.FORMAT to format.value,
            ParamKeys.ERROR_CODE to (errorCode ?: ""),
            ParamKeys.ERROR_MSG to (errorMsg ?: "")
        ))
    }

    /** 配额超限 */
    fun trackQuotaExceeded(context: Context, quotaType: QuotaType) {
        AnalyticsService.track(context, EventIds.EXPORT_QUOTA_EXCEEDED, mapOf(
            ParamKeys.QUOTA_TYPE to quotaType.value
        ))
    }

    /** 配额超限（字符串参数） */
    fun trackQuotaExceeded(context: Context, quotaType: String) {
        AnalyticsService.track(context, EventIds.EXPORT_QUOTA_EXCEEDED, mapOf(
            ParamKeys.QUOTA_TYPE to quotaType
        ))
    }
}
