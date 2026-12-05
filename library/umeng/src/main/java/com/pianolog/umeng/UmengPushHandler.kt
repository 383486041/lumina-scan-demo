package com.pianolog.umeng

import android.app.Notification
import android.content.Context
import android.util.Log
import com.umeng.message.UmengMessageHandler
import com.umeng.message.entity.UMessage

/**
 * 友盟推送消息处理器
 * 处理通知展示、自定义消息等
 */
class UmengPushHandler : UmengMessageHandler() {

    companion object {
        private const val TAG = "UmengPushHandler"
    }

    /**
     * 通知消息展示回调
     * 可自定义通知样式，返回 null 则使用系统默认样式
     */
    override fun getNotification(context: Context?, msg: UMessage?): Notification? {
        Log.d(TAG, "getNotification: title=${msg?.title}, text=${msg?.text}")
        // 返回 null 使用默认通知样式
        // 如需自定义样式，可在此处构建 Notification
        return super.getNotification(context, msg)
    }

    /**
     * 自定义消息处理（透传消息）
     * 用于应用内消息处理，不会弹出通知栏
     */
    override fun dealWithCustomMessage(context: Context?, msg: UMessage?) {
        Log.d(TAG, "dealWithCustomMessage: custom=${msg?.custom}")
        // 处理透传消息
        // 例如：更新应用内数据、触发特定逻辑等
        msg?.custom?.let { custom ->
            // 解析自定义消息内容，根据业务逻辑处理
            // 可以发送广播或通过 EventBus 通知应用
        }
    }
}
