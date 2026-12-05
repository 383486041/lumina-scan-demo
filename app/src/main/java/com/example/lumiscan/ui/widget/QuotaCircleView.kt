package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * 配额圆形进度视图
 * 显示带进度环的圆形背景，根据剩余配额绘制弧形进度
 */
class QuotaCircleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var progress: Float = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFF4E6.toInt()
    }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = 0xFFEEEEEE.toInt()
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = 0xFFF5A623.toInt()
        strokeCap = Paint.Cap.ROUND
    }

    private val arcRect = RectF()

    /**
     * 设置进度
     * @param remaining 剩余次数，-1表示无限
     * @param limit 总次数上限，-1表示无限
     */
    fun setProgress(remaining: Int, limit: Int) {
        progress = when {
            limit == -1 || remaining == -1 -> 1f
            limit <= 0 -> 0f
            remaining >= limit -> 1f
            remaining <= 0 -> 0f
            else -> remaining.toFloat() / limit.toFloat()
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val strokeHalf = trackPaint.strokeWidth / 2f
        val radius = min(cx, cy) - strokeHalf

        // 背景圆
        canvas.drawCircle(cx, cy, radius, bgPaint)

        // 轨道环
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        canvas.drawArc(arcRect, 0f, 360f, false, trackPaint)

        // 进度弧
        if (progress > 0f) {
            val sweepAngle = 360f * progress
            canvas.drawArc(arcRect, -90f, sweepAngle, false, progressPaint)
        }
    }

    private fun dp(value: Float): Float {
        return value * context.resources.displayMetrics.density
    }
}
