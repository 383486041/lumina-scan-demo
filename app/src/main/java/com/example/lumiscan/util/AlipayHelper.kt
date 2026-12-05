package com.example.lumiscan.util

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import com.alipay.sdk.app.PayTask

/**
 * 支付宝支付帮助类
 * 封装支付宝 SDK 调用逻辑
 */
object AlipayHelper {

    private const val TAG = "AlipayHelper"

    // 支付结果消息
    private const val SDK_PAY_FLAG = 1

    /**
     * 支付结果回调
     */
    interface AlipayCallback {
        /**
         * 支付成功
         * @param resultInfo 支付结果信息
         */
        fun onSuccess(resultInfo: String?)

        /**
         * 支付取消
         */
        fun onCancel()

        /**
         * 支付失败
         * @param errorCode 错误码
         * @param errorMsg 错误信息
         */
        fun onFailure(errorCode: String?, errorMsg: String?)
    }

    /**
     * 支付结果数据类
     */
    data class PayResult(
        val resultStatus: String?,   // 结果码
        val result: String?,         // 结果信息
        val memo: String?            // 备注信息
    ) {
        companion object {
            /**
             * 从支付宝返回的 Map 解析结果
             */
            fun fromMap(rawResult: Map<String, String>): PayResult {
                return PayResult(
                    resultStatus = rawResult["resultStatus"],
                    result = rawResult["result"],
                    memo = rawResult["memo"]
                )
            }
        }

        /**
         * 判断支付是否成功
         * 9000 - 订单支付成功
         */
        fun isSuccess(): Boolean = resultStatus == "9000"

        /**
         * 判断用户是否取消支付
         * 6001 - 用户中途取消
         */
        fun isCancelled(): Boolean = resultStatus == "6001"

        /**
         * 判断支付是否正在处理中
         * 8000 - 正在处理中，支付结果未知（有可能已经支付成功）
         */
        fun isProcessing(): Boolean = resultStatus == "8000"

        /**
         * 判断网络连接出错
         * 6002 - 网络连接出错
         */
        fun isNetworkError(): Boolean = resultStatus == "6002"

        /**
         * 判断支付结果未知
         * 6004 - 支付结果未知（有可能已经支付成功）
         */
        fun isResultUnknown(): Boolean = resultStatus == "6004"

        /**
         * 获取错误描述
         */
        fun getErrorMessage(): String {
            return when (resultStatus) {
                "9000" -> "支付成功"
                "8000" -> "正在处理中"
                "4000" -> "订单支付失败"
                "5000" -> "重复请求"
                "6001" -> "用户中途取消"
                "6002" -> "网络连接出错"
                "6004" -> "支付结果未知"
                else -> memo ?: "未知错误"
            }
        }
    }

    /**
     * 调起支付宝支付
     *
     * @param activity 当前 Activity
     * @param orderInfo 服务端返回的订单信息字符串（已签名）
     * @param callback 支付结果回调
     */
    fun pay(activity: Activity, orderInfo: String, callback: AlipayCallback) {
        Log.d(TAG, "Starting Alipay with orderInfo length: ${orderInfo.length}")

        // 创建 Handler 处理支付结果（必须在主线程回调）
        val handler = object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    SDK_PAY_FLAG -> {
                        @Suppress("UNCHECKED_CAST")
                        val rawResult = msg.obj as? Map<String, String>
                        if (rawResult != null) {
                            val payResult = PayResult.fromMap(rawResult)
                            Log.d(TAG, "Alipay result: status=${payResult.resultStatus}, memo=${payResult.memo}")

                            when {
                                payResult.isSuccess() -> {
                                    Log.d(TAG, "Alipay payment success")
                                    callback.onSuccess(payResult.result)
                                }
                                payResult.isCancelled() -> {
                                    Log.d(TAG, "Alipay payment cancelled")
                                    callback.onCancel()
                                }
                                payResult.isProcessing() || payResult.isResultUnknown() -> {
                                    // 处理中或结果未知，可能已支付成功，需要查询订单确认
                                    Log.d(TAG, "Alipay payment processing or unknown")
                                    callback.onSuccess(payResult.result)
                                }
                                else -> {
                                    Log.e(TAG, "Alipay payment failed: ${payResult.resultStatus}")
                                    callback.onFailure(payResult.resultStatus, payResult.getErrorMessage())
                                }
                            }
                        } else {
                            Log.e(TAG, "Alipay result is null")
                            callback.onFailure(null, "支付结果解析失败")
                        }
                    }
                }
            }
        }

        // 在子线程中调用支付宝支付（支付宝 SDK 要求）
        Thread {
            try {
                val payTask = PayTask(activity)
                // 调用支付接口，获取支付结果
                val result = payTask.payV2(orderInfo, true)
                Log.d(TAG, "PayTask.payV2 returned")

                // 发送消息到主线程处理
                val msg = Message.obtain()
                msg.what = SDK_PAY_FLAG
                msg.obj = result
                handler.sendMessage(msg)
            } catch (e: Exception) {
                Log.e(TAG, "Alipay error", e)
                // 发送错误到主线程
                handler.post {
                    callback.onFailure(null, e.message ?: "支付异常")
                }
            }
        }.start()
    }

    /**
     * 获取支付宝 SDK 版本
     */
    fun getVersion(activity: Activity): String {
        return try {
            val payTask = PayTask(activity)
            payTask.version
        } catch (e: Exception) {
            Log.e(TAG, "Get Alipay SDK version error", e)
            "unknown"
        }
    }
}
