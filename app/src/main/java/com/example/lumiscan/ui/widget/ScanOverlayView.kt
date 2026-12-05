package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View

/**
 * 扫描遮罩视图
 * 绘制半透明背景，并在指定区域挖空
 */
class ScanOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val transparentRect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#99000000") // 半透明浅黑色
        style = Paint.Style.FILL
    }
    private val path = Path()

    /**
     * 设置透明区域
     */
    fun setTransparentRect(rect: RectF) {
        transparentRect.set(rect)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        
        path.reset()
        // 添加整个视图区域 (顺时针)
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        
        // 减去透明区域 (逆时针 - 形成挖空效果)
        if (!transparentRect.isEmpty) {
            path.addRect(transparentRect, Path.Direction.CCW)
        }
        
        canvas.drawPath(path, paint)
    }
}
