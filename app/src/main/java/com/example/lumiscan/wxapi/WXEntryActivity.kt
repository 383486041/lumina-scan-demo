package com.example.lumiscan.wxapi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.example.lumiscan.BuildConfig
import com.tencent.mm.opensdk.constants.ConstantsAPI
import com.tencent.mm.opensdk.modelbase.BaseReq
import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler
import com.tencent.mm.opensdk.openapi.WXAPIFactory

/**
 * 微信分享回调Activity
 * 必须放在 {应用包名}.wxapi 目录下，类名必须为 WXEntryActivity
 */
class WXEntryActivity : Activity(), IWXAPIEventHandler {

    companion object {
        private const val TAG = "WXEntryActivity"

        // 分享结果广播Action
        const val ACTION_WECHAT_SHARE_RESULT = "com.example.lumiscan.WECHAT_SHARE_RESULT"
        const val EXTRA_SHARE_RESULT_CODE = "share_result_code"
        const val EXTRA_SHARE_ERROR_STR = "share_error_str"

        // 分享结果码
        const val SHARE_RESULT_SUCCESS = 0
        const val SHARE_RESULT_ERROR = -1
        const val SHARE_RESULT_CANCEL = -2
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

        // 处理分享响应
        if (resp?.type == ConstantsAPI.COMMAND_SENDMESSAGE_TO_WX) {
            val resultCode: Int
            val errorStr: String?

            when (resp.errCode) {
                BaseResp.ErrCode.ERR_OK -> {
                    Log.d(TAG, "WeChat share success")
                    resultCode = SHARE_RESULT_SUCCESS
                    errorStr = null
                }
                BaseResp.ErrCode.ERR_USER_CANCEL -> {
                    Log.d(TAG, "WeChat share cancelled by user")
                    resultCode = SHARE_RESULT_CANCEL
                    errorStr = "用户取消分享"
                }
                else -> {
                    Log.e(TAG, "WeChat share failed: ${resp.errCode}, ${resp.errStr}")
                    resultCode = SHARE_RESULT_ERROR
                    errorStr = resp.errStr ?: "分享失败"
                }
            }

            // 发送广播通知分享结果
            sendShareResultBroadcast(resultCode, errorStr)
        }

        // 关闭Activity
        finish()
    }

    private fun sendShareResultBroadcast(resultCode: Int, errorStr: String?) {
        val intent = Intent(ACTION_WECHAT_SHARE_RESULT).apply {
            setPackage(packageName)
            putExtra(EXTRA_SHARE_RESULT_CODE, resultCode)
            putExtra(EXTRA_SHARE_ERROR_STR, errorStr)
        }
        sendBroadcast(intent)
        Log.d(TAG, "Sent share result broadcast: resultCode=$resultCode, errorStr=$errorStr")
    }
}
