package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.example.lumiscan.domain.model.TextRegion

/**
 * 文字检测结果叠加层视图
 * 用于在 PDF 页面上显示检测到的文字区域
 * 支持两种显示模式：蓝色展示模式和红色删除模式
 */
class TextDetectionOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /**
     * 显示模式
     */
    enum class DisplayMode {
        DISPLAY_ONLY,   // 蓝色边框，仅展示，支持长按操作
        TEXT_REMOVAL    // 红色边框，可点击删除
    }

    // 当前显示模式
    private var displayMode: DisplayMode = DisplayMode.DISPLAY_ONLY

    // 文字区域列表
    private var textRegions: List<TextRegion> = emptyList()

    // 已删除的区域 ID 集合
    private val deletedRegionIds = mutableSetOf<String>()

    // Bitmap 尺寸（用于坐标转换）
    private var bitmapWidth: Int = 0
    private var bitmapHeight: Int = 0
    private var contentRect: RectF? = null

    // 区域点击监听器（用于删除模式）
    var onRegionClickListener: ((TextRegion) -> Unit)? = null

    // 区域长按监听器（用于展示模式的操作菜单）
    var onRegionLongPressListener: ((TextRegion, Float, Float) -> Unit)? = null

    private var touchEnabled = true

    fun setTouchEnabled(enabled: Boolean) {
        touchEnabled = enabled
    }

    // 长按检测相关
    private val handler = Handler(Looper.getMainLooper())
    private var longPressRunnable: Runnable? = null
    private var pendingLongPressRegion: TextRegion? = null
    private var pendingLongPressX: Float = 0f
    private var pendingLongPressY: Float = 0f
    private var isLongPressTriggered = false
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()

    // 蓝色虚线边框画笔（展示模式）
    private val blueStrokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        color = Color.parseColor("#2979FF")
        strokeWidth = dpToPx(1f)
        pathEffect = DashPathEffect(floatArrayOf(dpToPx(4f), dpToPx(3f)), 0f)
    }

    // 半透明蓝色背景画笔（展示模式）
    private val blueFillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = Color.parseColor("#102979FF") // 6% 透明度的蓝色
    }

    // 红色虚线边框画笔（删除模式）
    private val redStrokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        color = Color.parseColor("#FF0000")
        strokeWidth = dpToPx(1.2f)
        pathEffect = DashPathEffect(floatArrayOf(dpToPx(5f), dpToPx(3f)), 0f)
    }

    // 半透明红色背景画笔（删除模式）
    private val redFillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = Color.parseColor("#20FF0000") // 12.5% 透明度的红色
    }

    /**
     * 设置显示模式
     */
    fun setDisplayMode(mode: DisplayMode) {
        this.displayMode = mode
        invalidate()
    }

    /**
     * 获取当前显示模式
     */
    fun getDisplayMode(): DisplayMode = displayMode

    /**
     * 设置文字区域列表
     * @param regions 文字区域列表（Bitmap 坐标系）
     * @param bitmapWidth Bitmap 宽度
     * @param bitmapHeight Bitmap 高度
     */
    fun setTextRegions(
        regions: List<TextRegion>,
        bitmapWidth: Int,
        bitmapHeight: Int,
        contentRect: RectF?
    ) {
        this.textRegions = regions
        this.bitmapWidth = bitmapWidth
        this.bitmapHeight = bitmapHeight
        this.contentRect = contentRect
        this.deletedRegionIds.clear()
        invalidate()
    }

    /**
     * 标记区域为已删除（不再显示边框）
     * @param regionId 区域 ID
     */
    fun markRegionDeleted(regionId: String) {
        deletedRegionIds.add(regionId)
        textRegions.find { it.id == regionId }?.isDeleted = true
        invalidate()
    }

    /**
     * 清除所有区域
     */
    fun clearRegions() {
        textRegions = emptyList()
        deletedRegionIds.clear()
        bitmapWidth = 0
        bitmapHeight = 0
        contentRect = null
        cancelLongPressDetection()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (textRegions.isEmpty() || bitmapWidth <= 0 || bitmapHeight <= 0) {
            return
        }

        val drawRect = contentRect ?: RectF(0f, 0f, width.toFloat(), height.toFloat())
        if (drawRect.width() <= 0f || drawRect.height() <= 0f) {
            return
        }

        // 计算缩放比例（基于图片在 View 内的实际显示区域）
        val scaleX = drawRect.width() / bitmapWidth
        val scaleY = drawRect.height() / bitmapHeight
        val offsetX = drawRect.left
        val offsetY = drawRect.top

        // 根据模式选择画笔
        val strokePaint = if (displayMode == DisplayMode.TEXT_REMOVAL) redStrokePaint else blueStrokePaint
        val fillPaint = if (displayMode == DisplayMode.TEXT_REMOVAL) redFillPaint else blueFillPaint

        // 绘制每个未删除的区域
        for (region in textRegions) {
            if (region.isDeleted || deletedRegionIds.contains(region.id)) {
                continue
            }

            // 将 Bitmap 坐标转换为 View 坐标
            val viewRect = RectF(
                offsetX + region.originalBox.left * scaleX,
                offsetY + region.originalBox.top * scaleY,
                offsetX + region.originalBox.right * scaleX,
                offsetY + region.originalBox.bottom * scaleY
            )

            // 绘制半透明背景
            canvas.drawRect(viewRect, fillPaint)

            // 绘制虚线边框
            canvas.drawRect(viewRect, strokePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!touchEnabled) {
            return false
        }
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                val region = findRegionAt(event.x, event.y)
                if (region != null) {
                    // 开始长按检测（仅在展示模式且有长按监听器时）
                    if (displayMode == DisplayMode.DISPLAY_ONLY && onRegionLongPressListener != null) {
                        startLongPressDetection(region, event.x, event.y)
                    }
                    return true
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                // 如果移动距离过大，取消长按
                val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
                val dx = event.x - pendingLongPressX
                val dy = event.y - pendingLongPressY
                if (dx * dx + dy * dy > touchSlop * touchSlop) {
                    cancelLongPressDetection()
                }
            }
            MotionEvent.ACTION_UP -> {
                val wasLongPress = isLongPressTriggered
                cancelLongPressDetection()

                if (!wasLongPress) {
                    val clickedRegion = findRegionAt(event.x, event.y)
                    if (clickedRegion != null) {
                        // 仅在删除模式下响应点击
                        if (displayMode == DisplayMode.TEXT_REMOVAL) {
                            onRegionClickListener?.invoke(clickedRegion)
                        }
                        return true
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelLongPressDetection()
            }
        }
        return super.onTouchEvent(event)
    }

    private fun startLongPressDetection(region: TextRegion, x: Float, y: Float) {
        cancelLongPressDetection()
        pendingLongPressRegion = region
        pendingLongPressX = x
        pendingLongPressY = y
        isLongPressTriggered = false

        longPressRunnable = Runnable {
            isLongPressTriggered = true
            pendingLongPressRegion?.let { r ->
                onRegionLongPressListener?.invoke(r, pendingLongPressX, pendingLongPressY)
            }
        }
        handler.postDelayed(longPressRunnable!!, longPressTimeout)
    }

    private fun cancelLongPressDetection() {
        longPressRunnable?.let { handler.removeCallbacks(it) }
        longPressRunnable = null
        pendingLongPressRegion = null
        isLongPressTriggered = false
    }

    /**
     * 查找点击位置对应的区域
     */
    private fun findRegionAt(x: Float, y: Float): TextRegion? {
        if (bitmapWidth <= 0 || bitmapHeight <= 0) {
            return null
        }

        val drawRect = contentRect ?: RectF(0f, 0f, width.toFloat(), height.toFloat())
        if (drawRect.width() <= 0f || drawRect.height() <= 0f) {
            return null
        }

        val scaleX = drawRect.width() / bitmapWidth
        val scaleY = drawRect.height() / bitmapHeight
        val offsetX = drawRect.left
        val offsetY = drawRect.top

        for (region in textRegions.reversed()) { // 从上层开始查找
            if (region.isDeleted || deletedRegionIds.contains(region.id)) {
                continue
            }

            val viewRect = RectF(
                offsetX + region.originalBox.left * scaleX,
                offsetY + region.originalBox.top * scaleY,
                offsetX + region.originalBox.right * scaleX,
                offsetY + region.originalBox.bottom * scaleY
            )

            if (viewRect.contains(x, y)) {
                return region
            }
        }
        return null
    }

    private fun dpToPx(dp: Float): Float {
        return dp * context.resources.displayMetrics.density
    }
}
