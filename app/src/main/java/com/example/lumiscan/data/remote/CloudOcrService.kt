package com.example.lumiscan.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.lumiscan.data.remote.dto.CloudOCRInfo

/**
 * 文字识别服务（示例实现）
 *
 * 原工程通过第三方云端接口识别，本开源版不内置该能力，避免公开他人私有接口。
 * 想接入识别能力，只需要实现 recognize()：可接入 ML Kit、自建服务或其它 OCR SDK。
 */
class CloudOcrService(private val context: Context) {

    companion object {
        private const val TAG = "CloudOcrService"

        @Volatile
        private var instance: CloudOcrService? = null

        fun getInstance(context: Context): CloudOcrService =
            instance ?: synchronized(this) {
                instance ?: CloudOcrService(context.applicationContext).also { instance = it }
            }
    }

    /**
     * 识别一张图片中的文字。
     * 示例返回空列表，请在这里接入你自己的 OCR 实现。
     */
    suspend fun recognize(bitmap: Bitmap): List<CloudOCRInfo> = withContext(Dispatchers.IO) {
        Log.w(TAG, "OCR provider not configured, returning empty result")
        emptyList()
    }

    /** 把识别结果拼成纯文本 */
    fun extractText(ocrInfos: List<CloudOCRInfo>): String {
        return ocrInfos.joinToString("\n") { info ->
            info.text ?: info.detail?.mapNotNull { it.value }?.joinToString("") ?: ""
        }
    }
}
