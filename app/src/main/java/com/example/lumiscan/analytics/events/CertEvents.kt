package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.analytics.enums.CertSide
import com.example.lumiscan.analytics.enums.CertType

/**
 * 证件扫描模块埋点 (精简版 - 3个事件)
 */
object CertEvents {

    /** 开始证件扫描 */
    fun trackScanStart(context: Context, certType: CertType) {
        AnalyticsService.track(context, EventIds.CERT_SCAN_START, mapOf(
            ParamKeys.CERT_TYPE to certType.value
        ))
    }

    /** 开始证件扫描（字符串参数） */
    fun trackScanStart(context: Context, certType: String) {
        AnalyticsService.track(context, EventIds.CERT_SCAN_START, mapOf(
            ParamKeys.CERT_TYPE to certType
        ))
    }

    /** 拍摄证件面 */
    fun trackSideCapture(context: Context, certType: CertType, side: CertSide) {
        AnalyticsService.track(context, EventIds.CERT_SIDE_CAPTURE, mapOf(
            ParamKeys.CERT_TYPE to certType.value,
            ParamKeys.SIDE to side.value
        ))
    }

    /** 保存证件完成 */
    fun trackSaveComplete(context: Context, certType: CertType) {
        AnalyticsService.track(context, EventIds.CERT_SAVE_COMPLETE, mapOf(
            ParamKeys.CERT_TYPE to certType.value
        ))
    }

    /** 保存证件完成（字符串参数） */
    fun trackSaveComplete(context: Context, certType: String) {
        AnalyticsService.track(context, EventIds.CERT_SAVE_COMPLETE, mapOf(
            ParamKeys.CERT_TYPE to certType
        ))
    }
}
