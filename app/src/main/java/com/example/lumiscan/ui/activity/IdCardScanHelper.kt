package com.example.lumiscan.ui.activity

import android.content.Context
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.repository.IdCardRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Helper class to bridge IdCardScanActivity (Java) with IdCardRepository (Kotlin/Coroutines)
 * 支持本地保存和云端同步
 */
class IdCardScanHelper(private val context: Context) {
    private val idCardRepository = IdCardRepository.getInstance(context)
    private val scope = CoroutineScope(Dispatchers.Main)

    fun interface ScanCallback {
        fun onResult(success: Boolean, docId: String?)
    }

    /**
     * 证件类型映射
     * @param cardType 相机界面的证件类型 0:通用 1:身份证 2:银行卡 3:户口本
     * @return API需要的证件类型字符串
     */
    private fun mapCardType(cardType: Int): String {
        return when (cardType) {
            1 -> "certificate_id"
            2 -> "certificate_bank"
            3 -> "certificate_household"
            else -> "certificate_general"
        }
    }

    /**
     * 生成证件文档标题
     */
    private fun generateTitle(cardType: Int): String {
        val prefix = when (cardType) {
            1 -> "身份证"
            2 -> "银行卡"
            3 -> "户口本"
            else -> "证件扫描"
        }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return "${prefix}_$timestamp"
    }

    /**
     * 处理并保存证件扫描（原有方法，兼容旧调用）
     */
    fun processAndSave(
        imagePaths: List<String>,
        callback: ScanCallback
    ) {
        // 默认使用通用证件类型，仅本地保存
        processAndSave(imagePaths, 0, callback)
    }

    /**
     * 处理并保存证件扫描
     * @param imagePaths 图片路径列表
     * @param cardType 证件类型 0:通用 1:身份证 2:银行卡 3:户口本
     * @param callback 回调
     */
    fun processAndSave(
        imagePaths: List<String>,
        cardType: Int,
        callback: ScanCallback
    ) {
        scope.launch {
            try {
                val title = generateTitle(cardType)
                val docType = mapCardType(cardType)

                // 根据登录状态决定是否上传云端
                val isLoggedIn = SessionManager.isLoggedIn(context)

                val result = withContext(Dispatchers.IO) {
                    if (isLoggedIn) {
                        // 已登录：保存并上传到云端
                        idCardRepository.saveAndUploadToCloud(
                            imagePaths = imagePaths,
                            title = title,
                            cardType = docType
                        )
                    } else {
                        // 未登录：仅保存到本地
                        idCardRepository.save(
                            imagePaths = imagePaths,
                            title = title,
                            cardType = docType
                        )
                    }
                }

                result.onSuccess { entity ->
                    callback.onResult(true, entity.id)
                }.onFailure { e ->
                    callback.onResult(false, e.message)
                }
            } catch (e: Exception) {
                callback.onResult(false, e.message)
            }
        }
    }
}
