package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * 证件照人脸引导蒙层 View
 * 绘制半透明黑色背景，中间镂空人脸形状，并画出辅助线
 */
class FaceGuideView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val maskColor = Color.parseColor("#99000000") // 半透明黑色背景
    private val guideLineColor = Color.parseColor("#FFFFFF") // 辅助线颜色
    private val activeLineColor = Color.parseColor("#FFD700") // 激活状态颜色（金色）

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = guideLineColor
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = guideLineColor
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
    }

    private val faceRect = RectF()
    private val shoulderPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 1. 绘制半透明遮罩 (使用离屏缓冲层以支持镂空)
        val sc = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        canvas.drawColor(maskColor)

        // 计算人脸区域大小 (根据屏幕比例动态调整)
        val faceWidth = width * 0.6f
        val faceHeight = faceWidth * 1.35f
        val centerX = width / 2f
        val centerY = height * 0.45f // 稍微偏上

        faceRect.set(
            centerX - faceWidth / 2,
            centerY - faceHeight / 2,
            centerX + faceWidth / 2,
            centerY + faceHeight / 2
        )

        // 2. 绘制镂空区域 (头部椭圆 + 肩膀)
        // 头部
        canvas.drawOval(faceRect, clearPaint)
        
        // 肩膀 (梯形/弧形)
        val shoulderTop = faceRect.bottom - faceHeight * 0.15f
        val shoulderWidth = width * 0.85f
        
        shoulderPath.reset()
        shoulderPath.moveTo(centerX - shoulderWidth / 2, height.toFloat()) // 左下角
        shoulderPath.lineTo(centerX - shoulderWidth / 2, height * 0.85f) // 左肩外侧
        
        // 左肩曲线连接到头部
        shoulderPath.cubicTo(
            centerX - shoulderWidth / 3, height * 0.80f, // 控制点1
            faceRect.left + faceWidth * 0.1f, shoulderTop, // 控制点2
            faceRect.left + faceWidth * 0.2f, shoulderTop // 终点
        )
        
        // 连接到右边
        shoulderPath.lineTo(faceRect.right - faceWidth * 0.2f, shoulderTop)
        
        // 右肩曲线
        shoulderPath.cubicTo(
            faceRect.right - faceWidth * 0.1f, shoulderTop,
            centerX + shoulderWidth / 3, height * 0.80f,
            centerX + shoulderWidth / 2, height * 0.85f
        )
        
        shoulderPath.lineTo(centerX + shoulderWidth / 2, height.toFloat()) // 右下角
        shoulderPath.close()
        
        canvas.drawPath(shoulderPath, clearPaint)

        canvas.restoreToCount(sc)

        // 3. 绘制辅助线
        // 头部轮廓线
        canvas.drawOval(faceRect, linePaint)
        
        // 中轴线 (虚线)
        val lineLength = 20f
        val gap = 10f
        canvas.drawLine(centerX, faceRect.top - 50, centerX, faceRect.bottom + 50, dashPaint)
        
        // 眼睛辅助线 (实线，稍微粗一点)
        val eyeLevel = faceRect.top + faceHeight * 0.45f
        val eyeWidth = faceWidth * 0.6f
        canvas.drawLine(centerX - eyeWidth/2, eyeLevel, centerX + eyeWidth/2, eyeLevel, linePaint)

        // 顶部留白提示线 (头顶位置)
        val headTop = faceRect.top + faceHeight * 0.1f
        dashPaint.color = Color.parseColor("#CCFFFFFF")
        canvas.drawLine(centerX - 40, headTop, centerX + 40, headTop, dashPaint)
        
        // 下巴位置提示
        val chinY = faceRect.bottom - faceHeight * 0.1f
        canvas.drawLine(centerX - 30, chinY, centerX + 30, chinY, dashPaint)
    }
}
