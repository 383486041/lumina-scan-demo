package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys

/**
 * 文件夹模块埋点 (精简版 - 3个事件)
 */
object FolderEvents {

    /** 创建文件夹 */
    fun trackCreate(context: Context, folderName: String) {
        AnalyticsService.track(context, EventIds.FOLDER_CREATE, mapOf(
            ParamKeys.FOLDER_NAME to folderName
        ))
    }

    /** 删除文件夹 */
    fun trackDelete(context: Context, folderId: String) {
        AnalyticsService.track(context, EventIds.FOLDER_DELETE, mapOf(
            ParamKeys.FOLDER_ID to folderId
        ))
    }

    /** 打开文件夹 */
    fun trackOpen(context: Context, folderId: String) {
        AnalyticsService.track(context, EventIds.FOLDER_OPEN, mapOf(
            ParamKeys.FOLDER_ID to folderId
        ))
    }
}
