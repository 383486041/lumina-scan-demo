package com.example.lumiscan.wxapi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.ui.activity.MainActivity
import com.tencent.mm.opensdk.constants.ConstantsAPI
import com.tencent.mm.opensdk.modelbase.BaseReq
import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler
import com.tencent.mm.opensdk.openapi.WXAPIFactory

/**
 * 微信支付回调Activity
 * 必须放在 {应用包名}.wxapi 目录下，类名必须为 WXPayEntryActivity
 */
class WXPayEntryActivity : Activity(), IWXAPIEventHandler {

    companion object {
        private const val TAG = "WXPayEntryActivity"

        // 支付结果广播Action
        const val ACTION_WECHAT_PAY_RESULT = "com.example.lumiscan.WECHAT_PAY_RESULT"
        const val EXTRA_PAY_RESULT_CODE = "pay_result_code"
        const val EXTRA_PAY_ERROR_STR = "pay_error_str"

        // 支付结果码
        const val PAY_RESULT_SUCCESS = 0
        const val PAY_RESULT_ERROR = -1
        const val PAY_RESULT_CANCEL = -2
    }

    private lateinit var api: IWXAPI

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "onCreate")

        api = WXAPIFactory.createWXAPI(this, BuildConfig.WX_APP_ID, false)
        api.handleIntent(intent, this)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        Log.d(TAG, "onNewIntent")
        setIntent(intent)
        api.handleIntent(intent, this)
    }

    override fun onReq(req: BaseReq?) {
        Log.d(TAG, "onReq: ${req?.type}")
    }

    override fun onResp(resp: BaseResp?) {
        Log.d(TAG, "onResp: errCode=${resp?.errCode}, errStr=${resp?.errStr}, type=${resp?.type}")

        if (resp?.type == ConstantsAPI.COMMAND_PAY_BY_WX) {
            val resultCode: Int
            val errorStr: String?

            when (resp.errCode) {
                BaseResp.ErrCode.ERR_OK -> {
                    // 支付成功
                    Log.d(TAG, "WeChat payment success")
                    resultCode = PAY_RESULT_SUCCESS
                    errorStr = null
                }
                BaseResp.ErrCode.ERR_USER_CANCEL -> {
                    // 用户取消
                    Log.d(TAG, "WeChat payment cancelled by user")
                    resultCode = PAY_RESULT_CANCEL
                    errorStr = "用户取消支付"
                }
                else -> {
                    // 支付失败
                    Log.e(TAG, "WeChat payment failed: ${resp.errCode}, ${resp.errStr}")
                    resultCode = PAY_RESULT_ERROR
                    errorStr = resp.errStr ?: "支付失败"
                }
            }

            // 发送广播通知支付结果
            sendPayResultBroadcast(resultCode, errorStr)
            ensureHostTaskAvailable(resultCode, errorStr)
        }

        // 关闭Activity
        finish()
    }

    private fun sendPayResultBroadcast(resultCode: Int, errorStr: String?) {
        val intent = Intent(ACTION_WECHAT_PAY_RESULT).apply {
            setPackage(packageName)
            putExtra(EXTRA_PAY_RESULT_CODE, resultCode)
            putExtra(EXTRA_PAY_ERROR_STR, errorStr)
        }
        sendBroadcast(intent)
        Log.d(TAG, "Sent pay result broadcast: resultCode=$resultCode, errorStr=$errorStr")
    }

    private fun ensureHostTaskAvailable(resultCode: Int, errorStr: String?) {
        if (!isTaskRoot) {
            Log.d(TAG, "WXPayEntryActivity is not task root, keep returning to existing task")
            return
        }

        Log.w(TAG, "WXPayEntryActivity became task root, relaunch MainActivity to avoid returning to launcher")
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_PAY_RESULT_CODE, resultCode)
                putExtra(EXTRA_PAY_ERROR_STR, errorStr)
            }
        )
    }
}
