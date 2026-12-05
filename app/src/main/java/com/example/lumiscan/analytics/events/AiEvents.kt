package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.analytics.enums.ScanMode

/**
 * AI增强模块埋点 (精简版 - 3个事件)
 */
object AiEvents {

    /** 开始AI增强 */
    fun trackEnhanceStart(context: Context, scanMode: ScanMode) {
        AnalyticsService.track(context, EventIds.AI_ENHANCE_START, mapOf(
            ParamKeys.SCAN_MODE to scanMode.value
        ))
    }

    /** 开始AI增强（字符串参数） */
    fun trackEnhanceStart(context: Context, scanMode: String) {
        AnalyticsService.track(context, EventIds.AI_ENHANCE_START, mapOf(
            ParamKeys.SCAN_MODE to scanMode
        ))
    }

    /** AI增强成功 */
    fun trackEnhanceSuccess(context: Context, durationMs: Long) {
        AnalyticsService.track(context, EventIds.AI_ENHANCE_SUCCESS, mapOf(
            ParamKeys.DURATION_MS to durationMs
        ))
    }

    /** AI增强失败 */
    fun trackEnhanceFail(context: Context, errorCode: String?, errorMsg: String?) {
        AnalyticsService.track(context, EventIds.AI_ENHANCE_FAIL, mapOf(
            ParamKeys.ERROR_CODE to (errorCode ?: ""),
            ParamKeys.ERROR_MSG to (errorMsg ?: "")
        ))
    }
}
