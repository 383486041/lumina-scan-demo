package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 色相选择条 - 显示彩虹渐变，可拖动选择颜色
 */
class HueSeekBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var gradientRect = RectF()
    private var thumbX = 0f
    private var thumbRadius = 0f
    private var barHeight = 0f
    private var currentHue = 0f // 0-360

    var onColorChanged: ((Int) -> Unit)? = null

    init {
        thumbStrokePaint.style = Paint.Style.STROKE
        thumbStrokePaint.color = Color.WHITE
        thumbStrokePaint.strokeWidth = 6f
        thumbStrokePaint.setShadowLayer(4f, 0f, 2f, Color.parseColor("#40000000"))

        thumbPaint.style = Paint.Style.FILL
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)

        thumbRadius = h / 2f - 4f
        barHeight = h * 0.5f

        val barTop = (h - barHeight) / 2f
        val barBottom = barTop + barHeight
        val padding = thumbRadius + 8f

        gradientRect.set(padding, barTop, w - padding, barBottom)

        // 创建彩虹渐变
        val colors = intArrayOf(
            Color.RED,
            Color.YELLOW,
            Color.GREEN,
            Color.CYAN,
            Color.BLUE,
            Color.MAGENTA,
            Color.RED
        )

        val shader = LinearGradient(
            gradientRect.left, 0f, gradientRect.right, 0f,
            colors, null, Shader.TileMode.CLAMP
        )
        gradientPaint.shader = shader

        // 初始化滑块位置
        thumbX = gradientRect.left + (currentHue / 360f) * gradientRect.width()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 绘制渐变条（圆角矩形）
        val cornerRadius = barHeight / 2f
        canvas.drawRoundRect(gradientRect, cornerRadius, cornerRadius, gradientPaint)

        // 绘制滑块
        val thumbY = height / 2f
        thumbPaint.color = getColorAtPosition(thumbX)

        // 外圈白色边框
        canvas.drawCircle(thumbX, thumbY, thumbRadius, thumbStrokePaint)
        // 内部填充当前颜色
        canvas.drawCircle(thumbX, thumbY, thumbRadius - 3f, thumbPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                thumbX = event.x.coerceIn(gradientRect.left, gradientRect.right)
                currentHue = ((thumbX - gradientRect.left) / gradientRect.width()) * 360f

                val color = getColorAtPosition(thumbX)
                onColorChanged?.invoke(color)

                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun getColorAtPosition(x: Float): Int {
        val hue = ((x - gradientRect.left) / gradientRect.width()) * 360f
        return Color.HSVToColor(floatArrayOf(hue.coerceIn(0f, 360f), 1f, 1f))
    }

    /**
     * 设置当前颜色
     */
    fun setColor(color: Int) {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        currentHue = hsv[0]

        if (gradientRect.width() > 0) {
            thumbX = gradientRect.left + (currentHue / 360f) * gradientRect.width()
            invalidate()
        }
    }

    /**
     * 获取当前选中的颜色
     */
    fun getColor(): Int {
        return Color.HSVToColor(floatArrayOf(currentHue, 1f, 1f))
    }
}
