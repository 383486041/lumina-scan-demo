package com.example.lumiscan.core.beauty.processor

import android.graphics.*
import com.example.lumiscan.core.beauty.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 美妆处理器
 * 使用 Canvas 绘制实现口红、腮红、眼影、眉毛、修容等效果
 */
class MakeupApplier {

    /**
     * 应用口红效果
     */
    suspend fun applyLipstick(
        bitmap: Bitmap,
        landmarks: FaceLandmarks,
        params: LipstickParams
    ): Bitmap = withContext(Dispatchers.Default) {
        if (params.intensity <= 0 || landmarks.upperLipTop.isEmpty()) {
            return@withContext bitmap
        }

        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)

        // 创建嘴唇路径
        val lipPath = createLipPath(landmarks)

        // 设置画笔
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = params.color
            alpha = (params.intensity * 2.55).toInt().coerceIn(0, 255)
            style = Paint.Style.FILL
            // 使用 OVERLAY 混合模式，让颜色与原图自然融合
            xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
        }

        // 绘制口红
        canvas.drawPath(lipPath, paint)

        // 可选：添加高光效果增加立体感
        if (params.intensity > 50) {
            addLipHighlight(canvas, landmarks, params.intensity)
        }

        result
    }

    /**
     * 创建嘴唇路径
     */
    private fun createLipPath(landmarks: FaceLandmarks): Path {
        val path = Path()

        // 外轮廓
        val outerContour = landmarks.getLipOuterContour()
        if (outerContour.isNotEmpty()) {
            path.moveTo(outerContour[0].x, outerContour[0].y)
            for (i in 1 until outerContour.size) {
                path.lineTo(outerContour[i].x, outerContour[i].y)
            }
            path.close()
        }

        return path
    }

    /**
     * 添加唇部高光
     */
    private fun addLipHighlight(canvas: Canvas, landmarks: FaceLandmarks, intensity: Int) {
        if (landmarks.lowerLipTop.isEmpty()) return

        // 在下唇中央添加高光
        val lowerLipCenter = landmarks.lowerLipTop[landmarks.lowerLipTop.size / 2]
        val highlightRadius = landmarks.boundingBox.width() * 0.03f

        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                lowerLipCenter.x,
                lowerLipCenter.y,
                highlightRadius,
                intArrayOf(
                    Color.argb(((intensity - 50) * 0.6).toInt(), 255, 255, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        canvas.drawCircle(lowerLipCenter.x, lowerLipCenter.y, highlightRadius, highlightPaint)
    }

    /**
     * 应用腮红效果
     */
    suspend fun applyBlush(
        bitmap: Bitmap,
        landmarks: FaceLandmarks,
        params: BlushParams
    ): Bitmap = withContext(Dispatchers.Default) {
        if (params.intensity <= 0) {
            return@withContext bitmap
        }

        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)

        // 获取腮红位置和大小
        val leftCheek = landmarks.getLeftCheekCenter()
        val rightCheek = landmarks.getRightCheekCenter()
        val blushRadius = landmarks.getBlushRadius()

        // 计算透明度
        val alpha = (params.intensity * 1.8).toInt().coerceIn(0, 180)

        // 绘制左脸颊腮红
        drawBlushCircle(canvas, leftCheek, blushRadius, params.color, alpha)

        // 绘制右脸颊腮红
        drawBlushCircle(canvas, rightCheek, blushRadius, params.color, alpha)

        result
    }

    /**
     * 绘制腮红圆形渐变
     */
    private fun drawBlushCircle(
        canvas: Canvas,
        center: PointF,
        radius: Float,
        color: Int,
        alpha: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                center.x,
                center.y,
                radius,
                intArrayOf(
                    Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)),
                    Color.argb(alpha / 2, Color.red(color), Color.green(color), Color.blue(color)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
        }

        // 绘制椭圆形腮红（横向稍宽）
        canvas.save()
        canvas.scale(1.3f, 1f, center.x, center.y)
        canvas.drawCircle(center.x, center.y, radius, paint)
        canvas.restore()
    }

    /**
     * 应用眼影效果
     */
    suspend fun applyEyeshadow(
        bitmap: Bitmap,
        landmarks: FaceLandmarks,
        params: EyeshadowParams
    ): Bitmap = withContext(Dispatchers.Default) {
        if (params.intensity <= 0 ||
            landmarks.leftEyeContour.isEmpty() ||
            landmarks.rightEyeContour.isEmpty()
        ) {
            return@withContext bitmap
        }

        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)

        val alpha = (params.intensity * 1.5).toInt().coerceIn(0, 150)

        // 绘制左眼眼影
        drawEyeshadow(canvas, landmarks.leftEyeContour, params.style, alpha, isLeftEye = true)

        // 绘制右眼眼影
        drawEyeshadow(canvas, landmarks.rightEyeContour, params.style, alpha, isLeftEye = false)

        result
    }

    /**
     * 绘制单只眼睛的眼影
     */
    private fun drawEyeshadow(
        canvas: Canvas,
        eyeContour: List<PointF>,
        style: EyeshadowStyle,
        alpha: Int,
        isLeftEye: Boolean
    ) {
        if (eyeContour.isEmpty()) return

        // 计算眼睛中心和大小
        val centerX = eyeContour.map { it.x }.average().toFloat()
        val centerY = eyeContour.map { it.y }.average().toFloat()
        val eyeWidth = eyeContour.maxOf { it.x } - eyeContour.minOf { it.x }
        val eyeHeight = eyeContour.maxOf { it.y } - eyeContour.minOf { it.y }

        // 眼影区域在眼睛上方
        val shadowCenterY = centerY - eyeHeight * 0.3f
        val shadowRadius = eyeWidth * 0.6f

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                centerX,
                shadowCenterY,
                shadowRadius,
                intArrayOf(
                    Color.argb(alpha, Color.red(style.primaryColor), Color.green(style.primaryColor), Color.blue(style.primaryColor)),
                    Color.argb(alpha / 2, Color.red(style.secondaryColor), Color.green(style.secondaryColor), Color.blue(style.secondaryColor)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
        }

        // 绘制椭圆形眼影
        canvas.save()
        canvas.scale(1.5f, 0.8f, centerX, shadowCenterY)
        canvas.drawCircle(centerX, shadowCenterY, shadowRadius, paint)
        canvas.restore()
    }

    /**
     * 应用眉毛效果
     */
    suspend fun applyEyebrow(
        bitmap: Bitmap,
        landmarks: FaceLandmarks,
        params: EyebrowParams
    ): Bitmap = withContext(Dispatchers.Default) {
        if (params.intensity <= 0 ||
            landmarks.leftEyebrowTop.isEmpty() ||
            landmarks.rightEyebrowTop.isEmpty()
        ) {
            return@withContext bitmap
        }

        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)

        val alpha = (params.intensity * 2).toInt().coerceIn(0, 200)

        // 绘制左眉毛
        drawEyebrow(canvas, landmarks.getLeftEyebrowContour(), params.color, alpha)

        // 绘制右眉毛
        drawEyebrow(canvas, landmarks.getRightEyebrowContour(), params.color, alpha)

        result
    }

    /**
     * 绘制单条眉毛
     */
    private fun drawEyebrow(
        canvas: Canvas,
        eyebrowContour: List<PointF>,
        color: Int,
        alpha: Int
    ) {
        if (eyebrowContour.size < 3) return

        val path = Path()
        path.moveTo(eyebrowContour[0].x, eyebrowContour[0].y)

        // 使用贝塞尔曲线绘制平滑的眉毛
        for (i in 1 until eyebrowContour.size - 1 step 2) {
            val ctrl = eyebrowContour[i]
            val end = eyebrowContour.getOrElse(i + 1) { eyebrowContour.last() }
            path.quadTo(ctrl.x, ctrl.y, end.x, end.y)
        }

        path.close()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.alpha = alpha
            style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        }

        canvas.drawPath(path, paint)
    }

    /**
     * 应用修容效果
     */
    suspend fun applyContour(
        bitmap: Bitmap,
        landmarks: FaceLandmarks,
        intensity: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        if (intensity <= 0 || landmarks.faceContour.isEmpty()) {
            return@withContext bitmap
        }

        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)

        val alpha = (intensity * 0.8).toInt().coerceIn(0, 80)
        val contourColor = 0xFF8B7355.toInt() // 修容色（棕色）

        // 在脸部两侧添加阴影
        drawFaceContour(canvas, landmarks, contourColor, alpha)

        // 在鼻梁两侧添加阴影
        if (landmarks.noseBridge.isNotEmpty()) {
            drawNoseContour(canvas, landmarks, contourColor, alpha)
        }

        result
    }

    /**
     * 绘制脸部轮廓阴影
     */
    private fun drawFaceContour(
        canvas: Canvas,
        landmarks: FaceLandmarks,
        color: Int,
        alpha: Int
    ) {
        val faceContour = landmarks.faceContour
        if (faceContour.size < 4) return

        // 左侧脸部阴影
        val leftPoints = faceContour.subList(0, faceContour.size / 3)
        drawContourShadow(canvas, leftPoints, color, alpha, isLeft = true)

        // 右侧脸部阴影
        val rightPoints = faceContour.subList(faceContour.size * 2 / 3, faceContour.size)
        drawContourShadow(canvas, rightPoints, color, alpha, isLeft = false)
    }

    /**
     * 绘制轮廓阴影
     */
    private fun drawContourShadow(
        canvas: Canvas,
        points: List<PointF>,
        color: Int,
        alpha: Int,
        isLeft: Boolean
    ) {
        if (points.size < 2) return

        val path = Path()
        path.moveTo(points[0].x, points[0].y)

        for (i in 1 until points.size) {
            path.lineTo(points[i].x, points[i].y)
        }

        // 向内偏移闭合路径
        val offsetX = if (isLeft) 30f else -30f
        for (i in points.size - 1 downTo 0) {
            path.lineTo(points[i].x + offsetX, points[i].y)
        }
        path.close()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.alpha = alpha
            style = Paint.Style.FILL
            maskFilter = BlurMaskFilter(20f, BlurMaskFilter.Blur.NORMAL)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        }

        canvas.drawPath(path, paint)
    }

    /**
     * 绘制鼻子轮廓阴影
     */
    private fun drawNoseContour(
        canvas: Canvas,
        landmarks: FaceLandmarks,
        color: Int,
        alpha: Int
    ) {
        val noseBridge = landmarks.noseBridge
        if (noseBridge.size < 2) return

        // 在鼻梁两侧绘制细长的阴影
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.alpha = alpha / 2
            style = Paint.Style.STROKE
            strokeWidth = 8f
            maskFilter = BlurMaskFilter(10f, BlurMaskFilter.Blur.NORMAL)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
        }

        // 左侧鼻影
        val leftPath = Path()
        leftPath.moveTo(noseBridge[0].x - 10f, noseBridge[0].y)
        for (point in noseBridge) {
            leftPath.lineTo(point.x - 10f, point.y)
        }
        canvas.drawPath(leftPath, paint)

        // 右侧鼻影
        val rightPath = Path()
        rightPath.moveTo(noseBridge[0].x + 10f, noseBridge[0].y)
        for (point in noseBridge) {
            rightPath.lineTo(point.x + 10f, point.y)
        }
        canvas.drawPath(rightPath, paint)
    }
}
