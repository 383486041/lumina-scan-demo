package com.example.lumiscan.core.beauty

import android.content.Context
import android.graphics.Bitmap
import com.example.lumiscan.core.beauty.model.*
import com.example.lumiscan.core.beauty.processor.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 本地美颜管理器
 * 协调各处理器，提供统一的美颜处理接口
 */
class LocalBeautyManager(private val context: Context) {

    // 人脸检测器
    private val faceDetector = FaceDetectorHelper()

    // 各处理器
    private val skinSmoother = SkinSmoother()
    private val skinWhitener = SkinWhitener()
    private val makeupApplier = MakeupApplier()
    private val presetProcessor = PresetProcessor()

    // 缓存的人脸关键点（避免重复检测）
    private var cachedLandmarks: FaceLandmarks? = null
    private var cachedBitmapHash: Int = 0

    /**
     * 应用美颜效果
     * @param bitmap 输入图片
     * @param params 美颜参数
     * @return 处理后的图片
     */
    suspend fun applyBeauty(bitmap: Bitmap, params: LocalBeautyParams): Bitmap = withContext(Dispatchers.Default) {
        var result = bitmap

        // 如果设置了预设，使用预设参数
        val effectiveParams = if (params.preset != BeautyPreset.NONE) {
            params.preset.toParams()
        } else {
            params
        }

        // 1. 应用磨皮
        if (effectiveParams.smoothing > 0) {
            result = skinSmoother.smooth(result, effectiveParams.smoothing)
        }

        // 2. 应用美白
        if (effectiveParams.whitening > 0) {
            result = skinWhitener.whiten(result, effectiveParams.whitening)
        }

        // 3. 应用美妆（需要人脸检测）
        val needsMakeup = effectiveParams.lipstick != null ||
                effectiveParams.blush != null ||
                effectiveParams.eyeshadow != null ||
                effectiveParams.eyebrow != null ||
                effectiveParams.contour != null

        if (needsMakeup) {
            val landmarks = detectFaceWithCache(bitmap)
            if (landmarks != null) {
                // 应用口红
                effectiveParams.lipstick?.let {
                    result = makeupApplier.applyLipstick(result, landmarks, it)
                }

                // 应用腮红
                effectiveParams.blush?.let {
                    result = makeupApplier.applyBlush(result, landmarks, it)
                }

                // 应用眼影
                effectiveParams.eyeshadow?.let {
                    result = makeupApplier.applyEyeshadow(result, landmarks, it)
                }

                // 应用眉毛
                effectiveParams.eyebrow?.let {
                    result = makeupApplier.applyEyebrow(result, landmarks, it)
                }

                // 应用修容
                effectiveParams.contour?.let {
                    if (it.intensity > 0) {
                        result = makeupApplier.applyContour(result, landmarks, it.intensity)
                    }
                }
            }
        }

        result
    }

    /**
     * 快速预览单个效果
     * @param bitmap 输入图片
     * @param effectType 效果类型
     * @param intensity 强度
     * @return 处理后的图片
     */
    suspend fun applyQuickPreview(
        bitmap: Bitmap,
        effectType: BeautyEffectType,
        intensity: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        when (effectType) {
            BeautyEffectType.SMOOTHING -> skinSmoother.smooth(bitmap, intensity)
            BeautyEffectType.WHITENING -> skinWhitener.whiten(bitmap, intensity)
            else -> bitmap
        }
    }

    /**
     * 应用预设
     */
    suspend fun applyPreset(bitmap: Bitmap, preset: BeautyPreset): Bitmap {
        val params = presetProcessor.getPresetParams(preset)
        return applyBeauty(bitmap, params)
    }

    /**
     * 获取预设列表
     */
    fun getPresetItems(selectedPreset: BeautyPreset = BeautyPreset.NONE): List<PresetProcessor.PresetItem> {
        return presetProcessor.getPresetItems(selectedPreset)
    }

    /**
     * 检测人脸（带缓存）
     */
    private suspend fun detectFaceWithCache(bitmap: Bitmap): FaceLandmarks? {
        val bitmapHash = bitmap.hashCode()
        if (bitmapHash == cachedBitmapHash && cachedLandmarks != null) {
            return cachedLandmarks
        }

        val landmarks = faceDetector.detectFace(bitmap)
        if (landmarks != null) {
            cachedLandmarks = landmarks
            cachedBitmapHash = bitmapHash
        }
        return landmarks
    }

    /**
     * 检测人脸
     */
    suspend fun detectFace(bitmap: Bitmap): FaceLandmarks? {
        return faceDetector.detectFace(bitmap)
    }

    /**
     * 清除缓存
     */
    fun clearCache() {
        cachedLandmarks = null
        cachedBitmapHash = 0
    }

    /**
     * 释放资源
     */
    fun release() {
        faceDetector.close()
        clearCache()
    }
}

/**
 * 美颜效果类型
 */
enum class BeautyEffectType {
    SMOOTHING,      // 磨皮
    WHITENING,      // 美白
    LIPSTICK,       // 口红
    BLUSH,          // 腮红
    EYESHADOW,      // 眼影
    EYEBROW,        // 眉毛
    CONTOUR         // 修容
}
