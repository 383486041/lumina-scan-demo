package com.example.lumiscan.util

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.SessionManager

/**
 * 调试辅助类
 */
object DebugHelper {
    private const val TAG = "LUMINA_DEBUG"

    /**
     * 打印当前登录状态
     */
    fun printSessionInfo(context: Context) {
        Log.d(TAG, "========== Session Info ==========")
        Log.d(TAG, "Is Logged In: ${SessionManager.isLoggedIn(context)}")
        Log.d(TAG, "Token: ${SessionManager.token(context)?.take(20)}...")
        Log.d(TAG, "User ID: ${SessionManager.getUserId(context)}")
        Log.d(TAG, "Phone: ${SessionManager.getUserPhone(context)}")
        Log.d(TAG, "Nickname: ${SessionManager.getUserNickname(context)}")
        Log.d(TAG, "==================================")
    }

    /**
     * 打印API错误信息
     */
    fun printApiError(tag: String, code: Int, message: String, error: Throwable? = null) {
        Log.e(TAG, "========== API Error ==========")
        Log.e(TAG, "Tag: $tag")
        Log.e(TAG, "Code: $code")
        Log.e(TAG, "Message: $message")
        error?.let {
            Log.e(TAG, "Exception: ${it.message}")
            it.printStackTrace()
        }
        Log.e(TAG, "===============================")
    }
}

