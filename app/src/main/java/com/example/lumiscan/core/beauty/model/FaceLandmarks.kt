package com.example.lumiscan.core.beauty.model

import android.graphics.PointF
import android.graphics.RectF

/**
 * 人脸关键点数据模型
 * 用于美妆效果的精确定位
 */
data class FaceLandmarks(
    // 人脸边界框
    val boundingBox: RectF,

    // 嘴唇轮廓（用于口红）
    val upperLipTop: List<PointF>,
    val upperLipBottom: List<PointF>,
    val lowerLipTop: List<PointF>,
    val lowerLipBottom: List<PointF>,

    // 眼睛轮廓（用于眼影）
    val leftEyeContour: List<PointF>,
    val rightEyeContour: List<PointF>,

    // 眉毛轮廓
    val leftEyebrowTop: List<PointF>,
    val leftEyebrowBottom: List<PointF>,
    val rightEyebrowTop: List<PointF>,
    val rightEyebrowBottom: List<PointF>,

    // 脸部轮廓（用于腮红和修容）
    val faceContour: List<PointF>,

    // 脸颊位置（用于腮红）
    val leftCheek: PointF?,
    val rightCheek: PointF?,

    // 鼻子轮廓（用于修容）
    val noseBridge: List<PointF>,
    val noseBottom: List<PointF>
) {
    /**
     * 获取完整的嘴唇轮廓路径点
     * 顺序：上唇外缘 -> 右角 -> 下唇外缘 -> 左角 -> 闭合
     */
    fun getLipOuterContour(): List<PointF> {
        val points = mutableListOf<PointF>()
        points.addAll(upperLipTop)
        points.addAll(lowerLipBottom.reversed())
        return points
    }

    /**
     * 获取嘴唇内轮廓（用于更精确的口红效果）
     */
    fun getLipInnerContour(): List<PointF> {
        val points = mutableListOf<PointF>()
        points.addAll(upperLipBottom)
        points.addAll(lowerLipTop.reversed())
        return points
    }

    /**
     * 计算左脸颊中心（如果没有直接检测到）
     */
    fun getLeftCheekCenter(): PointF {
        if (leftCheek != null) return leftCheek

        // 基于脸部轮廓和左眼估算
        val faceLeft = faceContour.minByOrNull { it.x }?.x ?: boundingBox.left
        val leftEyeCenter = if (leftEyeContour.isNotEmpty()) {
            PointF(
                leftEyeContour.map { it.x }.average().toFloat(),
                leftEyeContour.map { it.y }.average().toFloat()
            )
        } else {
            PointF(boundingBox.centerX() - boundingBox.width() * 0.15f, boundingBox.centerY())
        }

        // 脸颊位置：眼睛下方，脸部外侧
        return PointF(
            (faceLeft + leftEyeCenter.x) / 2,
            leftEyeCenter.y + boundingBox.height() * 0.15f
        )
    }

    /**
     * 计算右脸颊中心
     */
    fun getRightCheekCenter(): PointF {
        if (rightCheek != null) return rightCheek

        val faceRight = faceContour.maxByOrNull { it.x }?.x ?: boundingBox.right
        val rightEyeCenter = if (rightEyeContour.isNotEmpty()) {
            PointF(
                rightEyeContour.map { it.x }.average().toFloat(),
                rightEyeContour.map { it.y }.average().toFloat()
            )
        } else {
            PointF(boundingBox.centerX() + boundingBox.width() * 0.15f, boundingBox.centerY())
        }

        return PointF(
            (faceRight + rightEyeCenter.x) / 2,
            rightEyeCenter.y + boundingBox.height() * 0.15f
        )
    }

    /**
     * 计算腮红区域大小（基于脸部大小）
     */
    fun getBlushRadius(): Float {
        return boundingBox.width() * 0.12f
    }

    /**
     * 获取左眉毛完整轮廓
     */
    fun getLeftEyebrowContour(): List<PointF> {
        val points = mutableListOf<PointF>()
        points.addAll(leftEyebrowTop)
        points.addAll(leftEyebrowBottom.reversed())
        return points
    }

    /**
     * 获取右眉毛完整轮廓
     */
    fun getRightEyebrowContour(): List<PointF> {
        val points = mutableListOf<PointF>()
        points.addAll(rightEyebrowTop)
        points.addAll(rightEyebrowBottom.reversed())
        return points
    }

    companion object {
        /**
         * 创建空的关键点对象（用于检测失败时）
         */
        fun empty(): FaceLandmarks {
            return FaceLandmarks(
                boundingBox = RectF(),
                upperLipTop = emptyList(),
                upperLipBottom = emptyList(),
                lowerLipTop = emptyList(),
                lowerLipBottom = emptyList(),
                leftEyeContour = emptyList(),
                rightEyeContour = emptyList(),
                leftEyebrowTop = emptyList(),
                leftEyebrowBottom = emptyList(),
                rightEyebrowTop = emptyList(),
                rightEyebrowBottom = emptyList(),
                faceContour = emptyList(),
                leftCheek = null,
                rightCheek = null,
                noseBridge = emptyList(),
                noseBottom = emptyList()
            )
        }
    }
}
