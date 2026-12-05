package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

class SignatureGuideOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class GuidePreset {
        SIGNATURE,
        STAMP
    }

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66000000
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2f
    }

    private var guidePreset: GuidePreset = GuidePreset.SIGNATURE
    private var hintText: String = ""

    fun setGuidePreset(preset: GuidePreset) {
        guidePreset = preset
        invalidate()
    }

    fun setGuideHintText(text: String) {
        hintText = text
        contentDescription = text
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        val frameWidth = width * 0.72f
        val frameHeight = if (guidePreset == GuidePreset.STAMP) height * 0.28f else height * 0.18f
        val left = (width - frameWidth) / 2f
        val top = (height - frameHeight) / 2f
        val rect = RectF(left, top, left + frameWidth, top + frameHeight)
        canvas.drawRoundRect(rect, 24f, 24f, strokePaint)
    }
}
