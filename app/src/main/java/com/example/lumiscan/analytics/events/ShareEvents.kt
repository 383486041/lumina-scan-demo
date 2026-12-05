package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.analytics.enums.ShareChannel

/**
 * 分享模块埋点 (精简版 - 3个事件)
 */
object ShareEvents {

    /** 创建分享 */
    fun trackCreate(context: Context, docId: String) {
        AnalyticsService.track(context, EventIds.SHARE_CREATE, mapOf(
            ParamKeys.DOC_ID to docId
        ))
    }

    /** 复制链接 */
    fun trackCopyLink(context: Context, docId: String) {
        AnalyticsService.track(context, EventIds.SHARE_COPY_LINK, mapOf(
            ParamKeys.DOC_ID to docId
        ))
    }

    /** 系统分享 */
    fun trackSystem(context: Context, docId: String, channel: ShareChannel) {
        AnalyticsService.track(context, EventIds.SHARE_SYSTEM, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.SHARE_CHANNEL to channel.value
        ))
    }

    /** 系统分享（字符串参数） */
    fun trackSystem(context: Context, docId: String, channel: String) {
        AnalyticsService.track(context, EventIds.SHARE_SYSTEM, mapOf(
            ParamKeys.DOC_ID to docId,
            ParamKeys.SHARE_CHANNEL to channel
        ))
    }
}
