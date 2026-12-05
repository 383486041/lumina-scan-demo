package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys

/**
 * 页面浏览模块埋点 (精简版 - 10个事件)
 */
object PageEvents {

    /** 页面进入（通用方法） */
    fun enter(context: Context, pageId: String, params: Map<String, Any>? = null) {
        AnalyticsService.trackPageEnter(context, pageId, params)
    }

    /** 页面离开 */
    fun leave(pageId: String) {
        AnalyticsService.trackPageLeave(pageId)
    }

    // ========== 便捷方法 ==========

    /** 首页浏览 */
    fun trackHome(context: Context) {
        enter(context, EventIds.PAGE_HOME, null)
    }

    /** 文档页浏览 */
    fun trackDoc(context: Context) {
        enter(context, EventIds.PAGE_DOC, null)
    }

    /** 工具页浏览 */
    fun trackTools(context: Context) {
        enter(context, EventIds.PAGE_TOOLS, null)
    }

    /** 我的页浏览 */
    fun trackMy(context: Context) {
        enter(context, EventIds.PAGE_MY, null)
    }

    /** 扫描拍摄页浏览 */
    fun trackScanCapture(context: Context, scanMode: String? = null) {
        val params = scanMode?.let { mapOf(ParamKeys.SCAN_MODE to it) }
        enter(context, EventIds.PAGE_SCAN_CAPTURE, params)
    }

    /** 扫描编辑页浏览 */
    fun trackScanEdit(context: Context) {
        enter(context, EventIds.PAGE_SCAN_EDIT, null)
    }

    /** 文档详情页浏览 */
    fun trackDocDetail(context: Context, docId: String) {
        enter(context, EventIds.PAGE_DOC_DETAIL, mapOf(
            ParamKeys.DOC_ID to docId
        ))
    }

    /** 付费墙浏览 */
    fun trackPaywall(context: Context, source: String? = null) {
        val params = source?.let { mapOf(ParamKeys.ENTRY_SOURCE to it) }
        enter(context, EventIds.PAGE_PAYWALL, params)
    }

    /** 登录页浏览 */
    fun trackLogin(context: Context) {
        enter(context, EventIds.PAGE_LOGIN, null)
    }

    /** 格式转换页浏览 */
    fun trackConvert(context: Context, convertType: String? = null) {
        val params = convertType?.let { mapOf(ParamKeys.TARGET_FORMAT to it) }
        enter(context, EventIds.PAGE_CONVERT, params)
    }
}
