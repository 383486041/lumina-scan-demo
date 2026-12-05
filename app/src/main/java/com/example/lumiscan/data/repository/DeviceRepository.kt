package com.example.lumiscan.data.repository

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.DeviceDto
import com.example.lumiscan.util.DeviceInfoUtil
import com.pianolog.umeng.UmengClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 设备推送Token管理仓库
 * 负责设备推送Token的注册、注销和状态管理
 */
class DeviceRepository(private val context: Context) {

    companion object {
        private const val TAG = "DeviceRepository"
        private const val MAX_RETRY_COUNT = 3
        private const val RETRY_DELAY_MS = 1000L
    }

    private val deviceApi = RetrofitClient.getInstance().deviceApi

    /**
     * 注册设备推送Token到服务器
     * 带重试机制（最多3次），失败不影响登录流程
     */
    suspend fun registerDevice(): Result<DeviceDto.RegisterResponse> {
        return withContext(Dispatchers.IO) {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                Log.w(TAG, "注册设备Token失败: 用户未登录")
                return@withContext Result.failure(Exception("用户未登录"))
            }

            val deviceToken = UmengClient.getDeviceToken()
            if (deviceToken.isNullOrEmpty()) {
                Log.w(TAG, "注册设备Token失败: DeviceToken为空")
                return@withContext Result.failure(Exception("DeviceToken为空"))
            }

            val request = buildRegisterRequest(deviceToken)
            val authHeader = "Bearer $token"

            var lastException: Exception? = null

            for (attempt in 1..MAX_RETRY_COUNT) {
                try {
                    Log.d(TAG, "注册设备Token，尝试第 $attempt 次")
                    val response = deviceApi.registerDevice(authHeader, request)

                    if (response.isSuccessful && response.body()?.success == true) {
                        val data = response.body()?.data
                        Log.i(TAG, "设备Token注册成功: id=${data?.id}, platform=${data?.platform}")
                        return@withContext Result.success(data!!)
                    } else {
                        val errorMessage = response.body()?.message ?: "注册设备失败: ${response.code()}"
                        Log.w(TAG, "注册设备Token失败: $errorMessage")
                        lastException = Exception(errorMessage)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "注册设备Token异常 (第 $attempt 次): ${e.message}")
                    lastException = e
                }

                // 重试前等待
                if (attempt < MAX_RETRY_COUNT) {
                    delay(RETRY_DELAY_MS * attempt)
                }
            }

            Result.failure(lastException ?: Exception("注册设备失败"))
        }
    }

    /**
     * 注销设备推送Token
     * 失败不阻塞登出流程
     */
    suspend fun unregisterDevice(): Result<Unit> {
        return withContext(Dispatchers.IO) {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                Log.w(TAG, "注销设备Token失败: 用户未登录")
                return@withContext Result.failure(Exception("用户未登录"))
            }

            val deviceToken = UmengClient.getDeviceToken()
            if (deviceToken.isNullOrEmpty()) {
                Log.w(TAG, "注销设备Token失败: DeviceToken为空")
                return@withContext Result.failure(Exception("DeviceToken为空"))
            }

            try {
                val request = DeviceDto.UnregisterRequest(deviceToken)
                val authHeader = "Bearer $token"
                val response = deviceApi.unregisterDevice(authHeader, request)

                if (response.isSuccessful && response.body()?.success == true) {
                    Log.i(TAG, "设备Token注销成功")
                    return@withContext Result.success(Unit)
                } else {
                    val errorMessage = response.body()?.message ?: "注销设备失败: ${response.code()}"
                    Log.w(TAG, "注销设备Token失败: $errorMessage")
                    return@withContext Result.failure(Exception(errorMessage))
                }
            } catch (e: Exception) {
                Log.e(TAG, "注销设备Token异常: ${e.message}")
                return@withContext Result.failure(e)
            }
        }
    }

    /**
     * 获取当前用户的设备列表
     */
    suspend fun getDeviceList(): Result<DeviceDto.DeviceListResponse> {
        return withContext(Dispatchers.IO) {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("用户未登录"))
            }

            try {
                val authHeader = "Bearer $token"
                val response = deviceApi.getDeviceList(authHeader)

                if (response.isSuccessful && response.body()?.success == true) {
                    val data = response.body()?.data
                    Log.d(TAG, "获取设备列表成功: ${data?.total} 个设备")
                    return@withContext Result.success(data!!)
                } else {
                    val errorMessage = "获取设备列表失败: ${response.code()}"
                    Log.w(TAG, errorMessage)
                    return@withContext Result.failure(Exception(errorMessage))
                }
            } catch (e: Exception) {
                Log.e(TAG, "获取设备列表异常: ${e.message}")
                return@withContext Result.failure(e)
            }
        }
    }

    /**
     * 更新推送开关状态
     * @param enabled true-开启推送，false-关闭推送
     */
    suspend fun updatePushStatus(enabled: Boolean): Result<Unit> {
        return withContext(Dispatchers.IO) {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("用户未登录"))
            }

            val deviceToken = UmengClient.getDeviceToken()
            if (deviceToken.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("DeviceToken为空"))
            }

            try {
                val request = DeviceDto.UpdatePushStatusRequest(deviceToken, enabled)
                val authHeader = "Bearer $token"
                val response = deviceApi.updatePushStatus(authHeader, request)

                if (response.isSuccessful && response.body()?.success == true) {
                    Log.i(TAG, "推送状态更新成功: enabled=$enabled")
                    return@withContext Result.success(Unit)
                } else {
                    val errorMessage = response.body()?.message ?: "更新推送状态失败: ${response.code()}"
                    Log.w(TAG, errorMessage)
                    return@withContext Result.failure(Exception(errorMessage))
                }
            } catch (e: Exception) {
                Log.e(TAG, "更新推送状态异常: ${e.message}")
                return@withContext Result.failure(e)
            }
        }
    }

    /**
     * 构建设备注册请求
     */
    private fun buildRegisterRequest(deviceToken: String): DeviceDto.RegisterRequest {
        val deviceInfo = DeviceInfoUtil.getDeviceSummary(context)
        return DeviceDto.RegisterRequest(
            deviceToken = deviceToken,
            deviceId = deviceInfo.deviceId,
            platform = deviceInfo.platform,
            appVersion = deviceInfo.appVersion,
            osVersion = deviceInfo.osVersion,
            deviceModel = deviceInfo.deviceModel
        )
    }
}
