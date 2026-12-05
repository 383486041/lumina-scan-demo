package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys

/**
 * 格式转换模块埋点 (精简版 - 3个事件)
 */
object ConvertEvents {

    /** 开始转换 */
    fun trackStart(context: Context, sourceFormat: String, targetFormat: String) {
        AnalyticsService.track(context, EventIds.CONVERT_START, mapOf(
            ParamKeys.SOURCE_FORMAT to sourceFormat,
            ParamKeys.TARGET_FORMAT to targetFormat
        ))
    }

    /** 转换成功 */
    fun trackSuccess(context: Context, sourceFormat: String, targetFormat: String, durationMs: Long, fileSize: Long = 0) {
        AnalyticsService.track(context, EventIds.CONVERT_SUCCESS, mapOf(
            ParamKeys.SOURCE_FORMAT to sourceFormat,
            ParamKeys.TARGET_FORMAT to targetFormat,
            ParamKeys.DURATION_MS to durationMs,
            ParamKeys.FILE_SIZE to fileSize
        ))
    }

    /** 转换失败 */
    fun trackFail(context: Context, sourceFormat: String, targetFormat: String, errorCode: String?, errorMsg: String?) {
        AnalyticsService.track(context, EventIds.CONVERT_FAIL, mapOf(
            ParamKeys.SOURCE_FORMAT to sourceFormat,
            ParamKeys.TARGET_FORMAT to targetFormat,
            ParamKeys.ERROR_CODE to (errorCode ?: ""),
            ParamKeys.ERROR_MSG to (errorMsg ?: "")
        ))
    }
}
