package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 翻译管理器 - 使用 MLKit 实现中英互译
 */
class TranslationManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "TranslationManager"

        @Volatile
        private var INSTANCE: TranslationManager? = null

        fun getInstance(context: Context): TranslationManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TranslationManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    // 中文 -> 英文翻译器
    private val zhToEnTranslator: Translator by lazy {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.CHINESE)
            .setTargetLanguage(TranslateLanguage.ENGLISH)
            .build()
        Translation.getClient(options)
    }

    // 英文 -> 中文翻译器
    private val enToZhTranslator: Translator by lazy {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.CHINESE)
            .build()
        Translation.getClient(options)
    }

    enum class TranslationDirection {
        ZH_TO_EN,
        EN_TO_ZH,
        AUTO
    }

    /**
     * 检测文本语言方向
     * 根据中文字符占比判断
     */
    fun detectLanguageDirection(text: String): TranslationDirection {
        val chineseCount = text.count { it.code in 0x4E00..0x9FFF }
        val totalChars = text.filter { !it.isWhitespace() }.length
        return if (totalChars > 0 && chineseCount.toFloat() / totalChars > 0.3) {
            TranslationDirection.ZH_TO_EN
        } else {
            TranslationDirection.EN_TO_ZH
        }
    }

    /**
     * 获取翻译方向标签
     */
    fun getDirectionLabel(direction: TranslationDirection): String {
        return when (direction) {
            TranslationDirection.ZH_TO_EN -> "中文 → 英文"
            TranslationDirection.EN_TO_ZH -> "英文 → 中文"
            TranslationDirection.AUTO -> "自动检测"
        }
    }

    /**
     * 下载翻译模型
     * @param direction 翻译方向
     * @param requireWifi 是否需要 WiFi（默认不需要，允许移动网络下载）
     */
    suspend fun downloadModel(direction: TranslationDirection, requireWifi: Boolean = false): Boolean {
        return suspendCancellableCoroutine { continuation ->
            val translator = when (direction) {
                TranslationDirection.ZH_TO_EN -> zhToEnTranslator
                TranslationDirection.EN_TO_ZH -> enToZhTranslator
                TranslationDirection.AUTO -> zhToEnTranslator
            }

            val conditionsBuilder = DownloadConditions.Builder()
            if (requireWifi) {
                conditionsBuilder.requireWifi()
            }
            val conditions = conditionsBuilder.build()

            Log.d(TAG, "开始下载翻译模型: $direction")
            translator.downloadModelIfNeeded(conditions)
                .addOnSuccessListener {
                    Log.d(TAG, "翻译模型下载成功: $direction")
                    continuation.resume(true)
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "翻译模型下载失败: $direction", e)
                    continuation.resumeWithException(e)
                }
        }
    }

    /**
     * 执行翻译
     * @param text 要翻译的文本
     * @param direction 翻译方向，AUTO 时自动检测
     */
    suspend fun translate(text: String, direction: TranslationDirection = TranslationDirection.AUTO): String {
        val actualDirection = if (direction == TranslationDirection.AUTO) {
            detectLanguageDirection(text)
        } else {
            direction
        }

        val translator = when (actualDirection) {
            TranslationDirection.ZH_TO_EN -> zhToEnTranslator
            TranslationDirection.EN_TO_ZH -> enToZhTranslator
            TranslationDirection.AUTO -> zhToEnTranslator
        }

        Log.d(TAG, "执行翻译: direction=$actualDirection, text=${text.take(50)}...")

        return suspendCancellableCoroutine { continuation ->
            translator.translate(text)
                .addOnSuccessListener { result ->
                    Log.d(TAG, "翻译成功: ${result.take(50)}...")
                    continuation.resume(result)
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "翻译失败", e)
                    continuation.resumeWithException(e)
                }
        }
    }

    /**
     * 翻译并返回完整结果（包含方向信息）
     */
    suspend fun translateWithInfo(text: String): TranslationResult {
        val direction = detectLanguageDirection(text)
        val translated = translate(text, direction)
        return TranslationResult(
            originalText = text,
            translatedText = translated,
            direction = direction,
            directionLabel = getDirectionLabel(direction)
        )
    }

    /**
     * 关闭翻译器释放资源
     */
    fun close() {
        zhToEnTranslator.close()
        enToZhTranslator.close()
    }

    /**
     * 翻译结果数据类
     */
    data class TranslationResult(
        val originalText: String,
        val translatedText: String,
        val direction: TranslationDirection,
        val directionLabel: String
    )
}
