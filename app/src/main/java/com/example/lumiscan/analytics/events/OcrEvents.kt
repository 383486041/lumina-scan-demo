package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys

/**
 * OCR模块埋点 (精简版 - 4个事件)
 */
object OcrEvents {

    /** 开始OCR识别 */
    fun trackStart(context: Context, docId: String) {
        AnalyticsService.track(context, EventIds.OCR_START, mapOf(
            ParamKeys.DOC_ID to docId
        ))
    }

    /** OCR识别成功 */
    fun trackSuccess(context: Context, docId: String, charCount: Int, durationMs: Long) {
        AnalyticsService.track(context, EventIds.OCR_SUCCESS, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.CHAR_COUNT to charCount,
            ParamKeys.DURATION_MS to durationMs
        ))
    }

    /** OCR识别失败 */
    fun trackFail(context: Context, docId: String, errorCode: String?, errorMsg: String?) {
        AnalyticsService.track(context, EventIds.OCR_FAIL, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.ERROR_CODE to (errorCode ?: ""),
            ParamKeys.ERROR_MSG to (errorMsg ?: "")
        ))
    }

    /** 复制文字 */
    fun trackTextCopy(context: Context, charCount: Int) {
        AnalyticsService.track(context, EventIds.OCR_TEXT_COPY, mapOf(
            ParamKeys.CHAR_COUNT to charCount
        ))
    }
}
