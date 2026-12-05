package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 轻量手写签名板，只负责采集透明背景签名位图。
 */
class SignaturePadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val paths = mutableListOf<Path>()
    private var currentPath = Path()

    private val drawPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = Color.BLACK
        strokeWidth = dpToPx(3f)
    }

    fun setStrokeColor(color: Int) {
        drawPaint.color = color
        invalidate()
    }

    fun setStrokeWidth(widthPx: Float) {
        drawPaint.strokeWidth = widthPx
        invalidate()
    }

    private val guideTextPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = Color.parseColor("#F3F4F6")
        textAlign = Paint.Align.CENTER
    }

    fun clear() {
        paths.clear()
        currentPath.reset()
        invalidate()
    }

    fun hasSignature(): Boolean = paths.isNotEmpty() || !currentPath.isEmpty

    fun exportTrimmedBitmap(): Bitmap? {
        if (!hasSignature() || width <= 0 || height <= 0) return null

        val fullBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(fullBitmap)
        drawContent(canvas, drawGuide = false)

        val bounds = RectF()
        var hasBounds = false
        (paths + currentPath).forEach { path ->
            if (path.isEmpty) return@forEach
            val pathBounds = RectF()
            path.computeBounds(pathBounds, true)
            if (!hasBounds) {
                bounds.set(pathBounds)
                hasBounds = true
            } else {
                bounds.union(pathBounds)
            }
        }
        if (!hasBounds) {
            fullBitmap.recycle()
            return null
        }

        val padding = dpToPx(12f).toInt()
        val left = (bounds.left - padding).toInt().coerceAtLeast(0)
        val top = (bounds.top - padding).toInt().coerceAtLeast(0)
        val right = (bounds.right + padding).toInt().coerceAtMost(fullBitmap.width)
        val bottom = (bounds.bottom + padding).toInt().coerceAtMost(fullBitmap.height)
        val cropped = Bitmap.createBitmap(fullBitmap, left, top, right - left, bottom - top)
        fullBitmap.recycle()
        return cropped
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawContent(canvas, drawGuide = true)
    }

    private fun drawContent(canvas: Canvas, drawGuide: Boolean) {
        if (drawGuide) {
            val centerX = width / 2f
            val centerY = height / 2f
            val targetTextSize = height * 0.35f
            guideTextPaint.textSize = targetTextSize
            val maxTextWidth = width - dpToPx(32f)
            val measuredWidth = guideTextPaint.measureText("签名区域")
            if (measuredWidth > maxTextWidth && measuredWidth > 0f) {
                guideTextPaint.textSize *= maxTextWidth / measuredWidth
            }
            val baselineY = centerY - (guideTextPaint.fontMetrics.ascent + guideTextPaint.fontMetrics.descent) / 2f
            canvas.drawText("签名区域", centerX, baselineY, guideTextPaint)
        }
        paths.forEach { canvas.drawPath(it, drawPaint) }
        if (!currentPath.isEmpty) {
            canvas.drawPath(currentPath, drawPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                currentPath = Path().apply { moveTo(event.x, event.y) }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                currentPath.lineTo(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!currentPath.isEmpty) {
                    paths.add(Path(currentPath))
                    currentPath.reset()
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dpToPx(dp: Float): Float = dp * resources.displayMetrics.density
}
