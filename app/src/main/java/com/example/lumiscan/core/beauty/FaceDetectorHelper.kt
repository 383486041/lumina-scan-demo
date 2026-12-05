package com.example.lumiscan.core.beauty

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.example.lumiscan.core.beauty.model.FaceLandmarks
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * ML Kit 人脸检测帮助类
 * 用于检测人脸关键点，支持美妆效果的精确定位
 */
class FaceDetectorHelper {

    private val detector: FaceDetector

    init {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.15f)
            .build()

        detector = FaceDetection.getClient(options)
    }

    /**
     * 检测人脸并返回关键点
     * @param bitmap 输入图片
     * @return 人脸关键点，如果未检测到人脸则返回null
     */
    suspend fun detectFace(bitmap: Bitmap): FaceLandmarks? {
        return suspendCancellableCoroutine { continuation ->
            val image = InputImage.fromBitmap(bitmap, 0)

            detector.process(image)
                .addOnSuccessListener { faces ->
                    if (faces.isNotEmpty()) {
                        // 取第一张人脸（证件照通常只有一张脸）
                        val face = faces[0]
                        val landmarks = convertToFaceLandmarks(face)
                        continuation.resume(landmarks)
                    } else {
                        continuation.resume(null)
                    }
                }
                .addOnFailureListener { _ ->
                    continuation.resume(null)
                }

            continuation.invokeOnCancellation {
                // 取消时不需要特殊处理
            }
        }
    }

    /**
     * 将 ML Kit Face 转换为 FaceLandmarks
     */
    private fun convertToFaceLandmarks(face: Face): FaceLandmarks {
        return FaceLandmarks(
            boundingBox = RectF(face.boundingBox),

            // 嘴唇轮廓
            upperLipTop = extractContourPoints(face, FaceContour.UPPER_LIP_TOP),
            upperLipBottom = extractContourPoints(face, FaceContour.UPPER_LIP_BOTTOM),
            lowerLipTop = extractContourPoints(face, FaceContour.LOWER_LIP_TOP),
            lowerLipBottom = extractContourPoints(face, FaceContour.LOWER_LIP_BOTTOM),

            // 眼睛轮廓
            leftEyeContour = extractContourPoints(face, FaceContour.LEFT_EYE),
            rightEyeContour = extractContourPoints(face, FaceContour.RIGHT_EYE),

            // 眉毛轮廓
            leftEyebrowTop = extractContourPoints(face, FaceContour.LEFT_EYEBROW_TOP),
            leftEyebrowBottom = extractContourPoints(face, FaceContour.LEFT_EYEBROW_BOTTOM),
            rightEyebrowTop = extractContourPoints(face, FaceContour.RIGHT_EYEBROW_TOP),
            rightEyebrowBottom = extractContourPoints(face, FaceContour.RIGHT_EYEBROW_BOTTOM),

            // 脸部轮廓
            faceContour = extractContourPoints(face, FaceContour.FACE),

            // 脸颊位置（基于脸部轮廓计算）
            leftCheek = calculateCheekPosition(face, isLeft = true),
            rightCheek = calculateCheekPosition(face, isLeft = false),

            // 鼻子轮廓
            noseBridge = extractContourPoints(face, FaceContour.NOSE_BRIDGE),
            noseBottom = extractContourPoints(face, FaceContour.NOSE_BOTTOM)
        )
    }

    /**
     * 提取指定类型的轮廓点
     */
    private fun extractContourPoints(face: Face, contourType: Int): List<PointF> {
        val contour = face.getContour(contourType)
        return contour?.points?.map { PointF(it.x, it.y) } ?: emptyList()
    }

    /**
     * 计算脸颊位置
     * 基于脸部轮廓和眼睛位置估算
     */
    private fun calculateCheekPosition(face: Face, isLeft: Boolean): PointF? {
        val faceContour = face.getContour(FaceContour.FACE)?.points ?: return null
        val eyeContour = face.getContour(
            if (isLeft) FaceContour.LEFT_EYE else FaceContour.RIGHT_EYE
        )?.points

        if (faceContour.isEmpty()) return null

        // 计算眼睛中心
        val eyeCenter = if (eyeContour != null && eyeContour.isNotEmpty()) {
            PointF(
                eyeContour.map { it.x }.average().toFloat(),
                eyeContour.map { it.y }.average().toFloat()
            )
        } else {
            // 如果没有眼睛轮廓，使用脸部轮廓估算
            val boundingBox = face.boundingBox
            val xOffset = if (isLeft) -0.15f else 0.15f
            PointF(
                boundingBox.centerX() + boundingBox.width() * xOffset,
                boundingBox.centerY() - boundingBox.height() * 0.1f
            )
        }

        // 找到脸颊对应的脸部轮廓点
        // 脸颊位置大约在脸部轮廓的 1/4 到 3/4 之间
        val facePointsOnSide = if (isLeft) {
            faceContour.subList(0, faceContour.size / 2)
        } else {
            faceContour.subList(faceContour.size / 2, faceContour.size)
        }

        val cheekAreaPoints = facePointsOnSide.filter { point ->
            point.y > eyeCenter.y && point.y < eyeCenter.y + face.boundingBox.height() * 0.3f
        }

        if (cheekAreaPoints.isEmpty()) {
            // 如果没有找到合适的点，使用估算位置
            val xOffset = if (isLeft) -0.2f else 0.2f
            return PointF(
                face.boundingBox.centerX() + face.boundingBox.width() * xOffset,
                eyeCenter.y + face.boundingBox.height() * 0.15f
            )
        }

        // 取脸颊区域的中心点
        val avgX = cheekAreaPoints.map { it.x }.average().toFloat()
        val avgY = cheekAreaPoints.map { it.y }.average().toFloat()

        // 向脸内侧偏移一点，让腮红更自然
        val centerX = face.boundingBox.centerX()
        val offsetX = (centerX - avgX) * 0.3f

        return PointF(avgX + offsetX, avgY)
    }

    /**
     * 释放资源
     */
    fun close() {
        detector.close()
    }
}
