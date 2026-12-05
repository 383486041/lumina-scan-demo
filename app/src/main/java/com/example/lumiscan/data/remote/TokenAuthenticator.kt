package com.example.lumiscan.data.remote

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.lumiscan.SyncApplication
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.AuthDto
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException

/**
 * Token 自动刷新认证器
 * 当 API 返回 401 时，自动使用 refreshToken 获取新的 accessToken
 */
class TokenAuthenticator(private val context: Context) : Authenticator {

    companion object {
        private const val TAG = "TokenAuthenticator"
        private const val MAX_RETRY_COUNT = 1 // 最多重试一次刷新

        /** 设备被踢出的错误码（如果后端使用特定错误码） */
        private const val ERROR_CODE_DEVICE_KICKED = 4001

        /** 设备被踢出的关键词（用于检测message） */
        private val DEVICE_KICKED_KEYWORDS = listOf(
            "其他设备",
            "另一台设备",
            "被踢出",
            "kicked",
            "logged in elsewhere",
            "logged in on another device"
        )
    }

    // 用于同步刷新 token，避免多个请求同时刷新
    private val lock = Any()
    @Volatile
    private var isRefreshing = false

    override fun authenticate(route: Route?, response: Response): Request? {
        // 检查是否是认证相关的请求（登录、刷新 token 等），避免死循环
        val requestUrl = response.request.url.toString()
        if (requestUrl.contains("/auth/login") ||
            requestUrl.contains("/auth/refresh") ||
            requestUrl.contains("/auth/sms")) {
            Log.d(TAG, "跳过认证相关请求的 token 刷新")
            return null
        }

        // 检查重试次数，避免无限循环
        val retryCount = response.request.header("X-Retry-Count")?.toIntOrNull() ?: 0
        if (retryCount >= MAX_RETRY_COUNT) {
            Log.w(TAG, "Token 刷新重试次数已达上限，停止重试")
            // 检查响应体中是否包含设备踢出信息
            val errorCode = response.code
            val errorMessage = tryParseErrorMessage(response)
            if (isDeviceKicked(errorCode, errorMessage)) {
                handleDeviceKicked()
            } else {
                handleTokenExpired()
            }
            return null
        }

        Log.d(TAG, "收到 401 响应，尝试刷新 Token")

        synchronized(lock) {
            // 再次检查 token 是否已被其他请求刷新
            val currentToken = SessionManager.token(context)
            val requestToken = response.request.header("Authorization")?.removePrefix("Bearer ")

            if (currentToken != null && currentToken != requestToken) {
                // Token 已被其他请求刷新，使用新 token 重试
                Log.d(TAG, "Token 已被其他请求刷新，使用新 token 重试")
                return response.request.newBuilder()
                    .header("Authorization", "Bearer $currentToken")
                    .header("X-Retry-Count", (retryCount + 1).toString())
                    .build()
            }

            // 尝试刷新 token
            when (val result = refreshToken()) {
                is RefreshResult.Success -> {
                    Log.d(TAG, "Token 刷新成功，使用新 token 重试请求")
                    return response.request.newBuilder()
                        .header("Authorization", "Bearer ${result.token}")
                        .header("X-Retry-Count", (retryCount + 1).toString())
                        .build()
                }
                is RefreshResult.DeviceKicked -> {
                    Log.w(TAG, "设备被踢出，需要重新登录")
                    handleDeviceKicked()
                    return null
                }
                is RefreshResult.TokenExpired -> {
                    Log.w(TAG, "Token 过期，需要重新登录")
                    handleTokenExpired()
                    return null
                }
                is RefreshResult.NetworkError -> {
                    Log.w(TAG, "网络错误，无法刷新 Token")
                    // 网络错误时不清除登录状态，让用户重试
                    return null
                }
            }
        }
    }

    /**
     * Token刷新结果
     */
    private sealed class RefreshResult {
        data class Success(val token: String) : RefreshResult()
        data object TokenExpired : RefreshResult()
        data object DeviceKicked : RefreshResult()
        data object NetworkError : RefreshResult()
    }

    /**
     * 刷新 Token
     * @return RefreshResult 刷新结果
     */
    private fun refreshToken(): RefreshResult {
        if (isRefreshing) {
            Log.d(TAG, "正在刷新中，等待...")
            return RefreshResult.NetworkError
        }

        isRefreshing = true
        try {
            val refreshToken = SessionManager.refreshToken(context)
            if (refreshToken.isNullOrEmpty()) {
                Log.w(TAG, "没有 refreshToken，无法刷新")
                return RefreshResult.TokenExpired
            }

            Log.d(TAG, "开始刷新 Token...")

            val authApi = RetrofitClient.getInstance().authApi
            val request = AuthDto.RefreshTokenRequest(refreshToken)
            val call = authApi.refreshToken(request)

            val response: retrofit2.Response<ApiResponse<AuthDto.RefreshTokenResponse>>
            try {
                response = call.execute()
            } catch (e: IOException) {
                Log.e(TAG, "刷新 Token 网络请求失败: ${e.message}")
                return RefreshResult.NetworkError
            }

            val responseBody = response.body()
            if (response.isSuccessful && responseBody?.code == 0) {
                val newToken = responseBody.data?.token
                if (!newToken.isNullOrEmpty()) {
                    // 保存新 token
                    SessionManager.saveToken(context, newToken)
                    Log.d(TAG, "Token 刷新成功并已保存")
                    return RefreshResult.Success(newToken)
                }
            }

            // 检查是否是设备被踢出
            val errorCode = responseBody?.code ?: response.code()
            val errorMsg = responseBody?.message ?: ""

            Log.e(TAG, "刷新 Token 失败: code=$errorCode, message=$errorMsg")

            return if (isDeviceKicked(errorCode, errorMsg)) {
                Log.w(TAG, "检测到设备被踢出")
                RefreshResult.DeviceKicked
            } else {
                RefreshResult.TokenExpired
            }
        } finally {
            isRefreshing = false
        }
    }

    /**
     * 尝试从响应中解析错误信息
     */
    private fun tryParseErrorMessage(response: Response): String {
        return try {
            // 注意：OkHttp Response body只能读取一次，这里使用peekBody
            val bodyString = response.peekBody(1024).string()
            // 简单解析JSON中的message字段
            val messagePattern = """"message"\s*:\s*"([^"]*)"""".toRegex()
            messagePattern.find(bodyString)?.groupValues?.get(1) ?: ""
        } catch (e: Exception) {
            Log.w(TAG, "解析错误信息失败: ${e.message}")
            ""
        }
    }

    /**
     * 检测是否是设备被踢出
     */
    private fun isDeviceKicked(errorCode: Int, errorMessage: String): Boolean {
        // 检查特定错误码
        if (errorCode == ERROR_CODE_DEVICE_KICKED) {
            return true
        }

        // 检查错误消息中是否包含踢出关键词
        val lowerMessage = errorMessage.lowercase()
        return DEVICE_KICKED_KEYWORDS.any { keyword ->
            lowerMessage.contains(keyword.lowercase())
        }
    }

    /**
     * 处理 Token 过期（刷新失败）
     * 清除登录状态并发送广播通知应用
     */
    private fun handleTokenExpired() {
        Log.w(TAG, "Token 已过期且无法刷新，清除登录状态")
        clearLoginStateAndNotify(SyncApplication.ACTION_TOKEN_EXPIRED)
    }

    /**
     * 处理设备被踢出
     * 清除登录状态并发送设备踢出广播通知应用
     */
    private fun handleDeviceKicked() {
        Log.w(TAG, "设备被踢出，清除登录状态")
        clearLoginStateAndNotify(SyncApplication.ACTION_DEVICE_KICKED)
    }

    /**
     * 清除登录状态并发送广播通知
     * @param action 广播Action
     */
    private fun clearLoginStateAndNotify(action: String) {
        // 清除登录状态
        SessionManager.setLoggedIn(context, false)
        SessionManager.saveToken(context, null)
        SessionManager.saveRefreshToken(context, null)

        // 发送广播通知应用需要重新登录
        val intent = Intent(action)
        context.sendBroadcast(intent)
    }
}
