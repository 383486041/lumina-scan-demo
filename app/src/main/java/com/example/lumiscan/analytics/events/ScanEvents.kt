package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.analytics.enums.EntrySource
import com.example.lumiscan.analytics.enums.FilterType
import com.example.lumiscan.analytics.enums.ScanMode

/**
 * 扫描模块埋点 (精简版 - 10个事件)
 */
object ScanEvents {

    /** 开始扫描 */
    fun trackStart(context: Context, mode: ScanMode, source: EntrySource) {
        AnalyticsService.track(context, EventIds.SCAN_START, mapOf(
            ParamKeys.SCAN_MODE to mode.value,
            ParamKeys.ENTRY_SOURCE to source.value
        ))
    }

    /** 拍摄照片 */
    fun trackCapture(context: Context) {
        AnalyticsService.trackCount(context, EventIds.SCAN_CAPTURE)
    }

    /** 相册导入 */
    fun trackAlbumImport(context: Context) {
        AnalyticsService.trackCount(context, EventIds.SCAN_ALBUM_IMPORT)
    }

    /** 文件导入 */
    fun trackFileImport(context: Context) {
        AnalyticsService.trackCount(context, EventIds.SCAN_FILE_IMPORT)
    }

    /** 边缘检测 */
    fun trackEdgeDetect(context: Context, durationMs: Long) {
        AnalyticsService.track(context, EventIds.SCAN_EDGE_DETECT, mapOf(
            ParamKeys.DURATION_MS to durationMs
        ))
    }

    /** 应用滤镜 */
    fun trackFilterApply(context: Context, filterType: FilterType) {
        AnalyticsService.track(context, EventIds.SCAN_FILTER_APPLY, mapOf(
            ParamKeys.FILTER_TYPE to filterType.value
        ))
    }

    /** 旋转图片 */
    fun trackRotate(context: Context) {
        AnalyticsService.trackCount(context, EventIds.SCAN_ROTATE)
    }

    /** 扫描完成 */
    fun trackComplete(context: Context, pageCount: Int, durationMs: Long) {
        AnalyticsService.track(context, EventIds.SCAN_COMPLETE, mapOf(
            ParamKeys.PAGE_COUNT to pageCount,
            ParamKeys.DURATION_MS to durationMs
        ))
    }

    /** 取消扫描 */
    fun trackCancel(context: Context) {
        AnalyticsService.trackCount(context, EventIds.SCAN_CANCEL)
    }

    /** 重拍 */
    fun trackRetake(context: Context) {
        AnalyticsService.trackCount(context, EventIds.SCAN_RETAKE)
    }
}
