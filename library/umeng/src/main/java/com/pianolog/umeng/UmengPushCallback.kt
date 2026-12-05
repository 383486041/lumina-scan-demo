package com.pianolog.umeng

import android.content.Context
import android.content.Intent
import android.util.Log
import com.umeng.message.UmengNotificationClickHandler
import com.umeng.message.entity.UMessage

/**
 * 友盟推送通知点击回调
 * 处理用户点击通知后的行为
 */
class UmengPushCallback : UmengNotificationClickHandler() {

    companion object {
        private const val TAG = "UmengPushCallback"

        // 跳转类型常量
        const val EXTRA_PUSH_TYPE = "push_type"
        const val EXTRA_PUSH_DATA = "push_data"

        // 点击类型
        const val TYPE_OPEN_APP = "open_app"           // 打开应用
        const val TYPE_OPEN_DOCUMENT = "open_document" // 打开文档详情
        const val TYPE_OPEN_URL = "open_url"           // 打开H5页面
        const val TYPE_OPEN_ACTIVITY = "open_activity" // 打开指定页面
    }

    /**
     * 通知点击处理 - 打开应用
     */
    override fun launchApp(context: Context?, msg: UMessage?) {
        super.launchApp(context, msg)
        Log.d(TAG, "launchApp: title=${msg?.title}")
        // 默认行为：打开应用主页
    }

    /**
     * 点击通知自定义行为
     */
    override fun dealWithCustomAction(context: Context?, msg: UMessage?) {
        Log.d(TAG, "dealWithCustomAction: extra=${msg?.extra}")

        context ?: return
        msg ?: return

        // 解析 extra 参数
        val extras = msg.extra ?: emptyMap()
        val pushType = extras[EXTRA_PUSH_TYPE] ?: TYPE_OPEN_APP
        val pushData = extras[EXTRA_PUSH_DATA]

        when (pushType) {
            TYPE_OPEN_DOCUMENT -> {
                // 打开文档详情页
                openDocumentDetail(context, pushData)
            }
            TYPE_OPEN_URL -> {
                // 打开 H5 页面
                openWebUrl(context, pushData)
            }
            TYPE_OPEN_ACTIVITY -> {
                // 打开指定 Activity
                openTargetActivity(context, pushData)
            }
            else -> {
                // 默认打开主页
                launchApp(context, msg)
            }
        }
    }

    /**
     * 打开指定 URL
     */
    override fun openUrl(context: Context?, msg: UMessage?) {
        Log.d(TAG, "openUrl: url=${msg?.url}")
        super.openUrl(context, msg)
    }

    /**
     * 打开指定 Activity
     */
    override fun openActivity(context: Context?, msg: UMessage?) {
        Log.d(TAG, "openActivity: activity=${msg?.activity}")
        super.openActivity(context, msg)
    }

    /**
     * 打开文档详情页
     */
    private fun openDocumentDetail(context: Context, documentId: String?) {
        documentId ?: return
        try {
            val intent = Intent().apply {
                setClassName(context.packageName, "com.example.lumiscan.ui.activity.DocumentDetailActivity")
                putExtra("document_id", documentId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open document detail", e)
            // 降级打开主页
            launchMainActivity(context)
        }
    }

    /**
     * 打开 H5 页面
     */
    private fun openWebUrl(context: Context, url: String?) {
        url ?: return
        try {
            val intent = Intent().apply {
                setClassName(context.packageName, "com.example.lumiscan.ui.activity.WebBrowserActivity")
                putExtra("url", url)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open url", e)
            // 降级打开主页
            launchMainActivity(context)
        }
    }

    /**
     * 打开指定 Activity
     */
    private fun openTargetActivity(context: Context, activityPath: String?) {
        activityPath ?: return
        try {
            val intent = Intent().apply {
                setClassName(context.packageName, activityPath)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open activity: $activityPath", e)
            // 降级打开主页
            launchMainActivity(context)
        }
    }

    /**
     * 打开主页
     */
    private fun launchMainActivity(context: Context) {
        try {
            val intent = Intent().apply {
                setClassName(context.packageName, "com.example.lumiscan.ui.activity.MainActivity")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch main activity", e)
        }
    }
}
