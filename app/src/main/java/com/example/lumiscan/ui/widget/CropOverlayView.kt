package com.example.lumiscan.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 裁剪覆盖层视图
 * 支持拖动和调整裁剪区域
 */
class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    // 裁剪区域
    private val cropRect = RectF()

    // 图片在视图中的实际显示区域
    private val imageRect = RectF()

    // 最小裁剪尺寸
    private val minCropSize = 100f

    // 触摸边缘检测阈值
    private val touchThreshold = 48f

    // 画笔
    private val overlayPaint = Paint().apply {
        color = Color.parseColor("#80000000")
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
        isAntiAlias = true
    }

    private val gridPaint = Paint().apply {
        color = Color.parseColor("#80FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 1f
        isAntiAlias = true
    }

    private val cornerPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 6f
        isAntiAlias = true
        strokeCap = Paint.Cap.ROUND
    }

    // 触摸相关
    private var touchMode = TouchMode.NONE
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    // 裁剪区域变化监听器
    var onCropRectChanged: ((RectF) -> Unit)? = null

    // 固定宽高比，null 表示自由裁剪
    private var fixedAspectRatio: Float? = null

    private enum class TouchMode {
        NONE,
        DRAG,           // 拖动整个裁剪框
        RESIZE_LEFT,
        RESIZE_RIGHT,
        RESIZE_TOP,
        RESIZE_BOTTOM,
        RESIZE_TOP_LEFT,
        RESIZE_TOP_RIGHT,
        RESIZE_BOTTOM_LEFT,
        RESIZE_BOTTOM_RIGHT
    }

    /**
     * 设置图片显示区域（用于限制裁剪框范围）
     */
    fun setImageRect(rect: RectF) {
        imageRect.set(rect)
        // 初始化裁剪区域为图片区域
        if (cropRect.isEmpty) {
            cropRect.set(rect)
        }
        invalidate()
    }

    /**
     * 获取裁剪区域（相对于图片的比例）
     */
    fun getCropRectRatio(): RectF {
        if (imageRect.isEmpty) return RectF(0f, 0f, 1f, 1f)

        return RectF(
            (cropRect.left - imageRect.left) / imageRect.width(),
            (cropRect.top - imageRect.top) / imageRect.height(),
            (cropRect.right - imageRect.left) / imageRect.width(),
            (cropRect.bottom - imageRect.top) / imageRect.height()
        )
    }

    fun getCropRectInView(): RectF {
        return RectF(cropRect)
    }

    /**
     * 按图片比例恢复裁剪区域。
     */
    fun setCropRectRatio(ratio: RectF) {
        if (imageRect.isEmpty) return

        val leftRatio = ratio.left.coerceIn(0f, 1f)
        val topRatio = ratio.top.coerceIn(0f, 1f)
        val rightRatio = ratio.right.coerceIn(leftRatio, 1f)
        val bottomRatio = ratio.bottom.coerceIn(topRatio, 1f)

        cropRect.set(
            imageRect.left + imageRect.width() * leftRatio,
            imageRect.top + imageRect.height() * topRatio,
            imageRect.left + imageRect.width() * rightRatio,
            imageRect.top + imageRect.height() * bottomRatio
        )
        invalidate()
        onCropRectChanged?.invoke(cropRect)
    }

    fun setFixedAspectRatio(ratio: Float?) {
        fixedAspectRatio = ratio?.takeIf { it > 0f }
    }

    fun setCropRectForAspectRatio(ratio: Float) {
        if (imageRect.isEmpty || ratio <= 0f) return
        fixedAspectRatio = ratio

        val maxWidth = imageRect.width() * 0.86f
        val maxHeight = imageRect.height() * 0.86f
        var targetWidth = maxWidth
        var targetHeight = targetWidth / ratio
        if (targetHeight > maxHeight) {
            targetHeight = maxHeight
            targetWidth = targetHeight * ratio
        }
        setCropRectCentered(targetWidth, targetHeight)
    }

    fun resetCropRectWithInset(horizontalInsetRatio: Float, verticalInsetRatio: Float) {
        fixedAspectRatio = null
        if (imageRect.isEmpty) return
        cropRect.set(
            imageRect.left + imageRect.width() * horizontalInsetRatio.coerceIn(0f, 0.45f),
            imageRect.top + imageRect.height() * verticalInsetRatio.coerceIn(0f, 0.45f),
            imageRect.right - imageRect.width() * horizontalInsetRatio.coerceIn(0f, 0.45f),
            imageRect.bottom - imageRect.height() * verticalInsetRatio.coerceIn(0f, 0.45f)
        )
        invalidate()
        onCropRectChanged?.invoke(cropRect)
    }

    /**
     * 重置裁剪区域到图片区域
     */
    fun resetCropRect() {
        fixedAspectRatio = null
        cropRect.set(imageRect)
        invalidate()
        onCropRectChanged?.invoke(cropRect)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (cropRect.isEmpty) return

        // 绘制半透明遮罩（裁剪区域外部）
        drawOverlay(canvas)

        // 绘制裁剪框边框
        canvas.drawRect(cropRect, borderPaint)

        // 绘制网格线（三分法）
        drawGrid(canvas)

        // 绘制四个角的拖动手柄
        drawCorners(canvas)
    }

    private fun drawOverlay(canvas: Canvas) {
        val path = Path()
        // 添加整个视图区域
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        // 减去裁剪区域
        path.addRect(cropRect, Path.Direction.CCW)
        canvas.drawPath(path, overlayPaint)
    }

    private fun drawGrid(canvas: Canvas) {
        val thirdWidth = cropRect.width() / 3
        val thirdHeight = cropRect.height() / 3

        // 垂直线
        canvas.drawLine(
            cropRect.left + thirdWidth, cropRect.top,
            cropRect.left + thirdWidth, cropRect.bottom,
            gridPaint
        )
        canvas.drawLine(
            cropRect.left + thirdWidth * 2, cropRect.top,
            cropRect.left + thirdWidth * 2, cropRect.bottom,
            gridPaint
        )

        // 水平线
        canvas.drawLine(
            cropRect.left, cropRect.top + thirdHeight,
            cropRect.right, cropRect.top + thirdHeight,
            gridPaint
        )
        canvas.drawLine(
            cropRect.left, cropRect.top + thirdHeight * 2,
            cropRect.right, cropRect.top + thirdHeight * 2,
            gridPaint
        )
    }

    private fun drawCorners(canvas: Canvas) {
        val cornerLength = 30f

        // 左上角
        canvas.drawLine(cropRect.left, cropRect.top, cropRect.left + cornerLength, cropRect.top, cornerPaint)
        canvas.drawLine(cropRect.left, cropRect.top, cropRect.left, cropRect.top + cornerLength, cornerPaint)

        // 右上角
        canvas.drawLine(cropRect.right, cropRect.top, cropRect.right - cornerLength, cropRect.top, cornerPaint)
        canvas.drawLine(cropRect.right, cropRect.top, cropRect.right, cropRect.top + cornerLength, cornerPaint)

        // 左下角
        canvas.drawLine(cropRect.left, cropRect.bottom, cropRect.left + cornerLength, cropRect.bottom, cornerPaint)
        canvas.drawLine(cropRect.left, cropRect.bottom, cropRect.left, cropRect.bottom - cornerLength, cornerPaint)

        // 右下角
        canvas.drawLine(cropRect.right, cropRect.bottom, cropRect.right - cornerLength, cropRect.bottom, cornerPaint)
        canvas.drawLine(cropRect.right, cropRect.bottom, cropRect.right, cropRect.bottom - cornerLength, cornerPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                touchMode = detectTouchMode(x, y)
                lastTouchX = x
                lastTouchY = y
                return touchMode != TouchMode.NONE
            }

            MotionEvent.ACTION_MOVE -> {
                if (touchMode != TouchMode.NONE) {
                    val dx = x - lastTouchX
                    val dy = y - lastTouchY

                    handleMove(dx, dy)

                    lastTouchX = x
                    lastTouchY = y
                    invalidate()
                    onCropRectChanged?.invoke(cropRect)
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchMode = TouchMode.NONE
            }
        }

        return super.onTouchEvent(event)
    }

    private fun detectTouchMode(x: Float, y: Float): TouchMode {
        // 检测四个角
        if (isNearPoint(x, y, cropRect.left, cropRect.top)) return TouchMode.RESIZE_TOP_LEFT
        if (isNearPoint(x, y, cropRect.right, cropRect.top)) return TouchMode.RESIZE_TOP_RIGHT
        if (isNearPoint(x, y, cropRect.left, cropRect.bottom)) return TouchMode.RESIZE_BOTTOM_LEFT
        if (isNearPoint(x, y, cropRect.right, cropRect.bottom)) return TouchMode.RESIZE_BOTTOM_RIGHT

        // 检测四条边
        if (isNearEdge(x, cropRect.left) && y > cropRect.top && y < cropRect.bottom) return TouchMode.RESIZE_LEFT
        if (isNearEdge(x, cropRect.right) && y > cropRect.top && y < cropRect.bottom) return TouchMode.RESIZE_RIGHT
        if (isNearEdge(y, cropRect.top) && x > cropRect.left && x < cropRect.right) return TouchMode.RESIZE_TOP
        if (isNearEdge(y, cropRect.bottom) && x > cropRect.left && x < cropRect.right) return TouchMode.RESIZE_BOTTOM

        // 检测是否在裁剪区域内（拖动）
        if (cropRect.contains(x, y)) return TouchMode.DRAG

        return TouchMode.NONE
    }

    private fun isNearPoint(x: Float, y: Float, px: Float, py: Float): Boolean {
        return abs(x - px) < touchThreshold && abs(y - py) < touchThreshold
    }

    private fun isNearEdge(value: Float, edge: Float): Boolean {
        return abs(value - edge) < touchThreshold
    }

    private fun handleMove(dx: Float, dy: Float) {
        if (fixedAspectRatio != null && handleFixedAspectMove(dx, dy)) {
            return
        }

        when (touchMode) {
            TouchMode.DRAG -> {
                var newLeft = cropRect.left + dx
                var newTop = cropRect.top + dy
                var newRight = cropRect.right + dx
                var newBottom = cropRect.bottom + dy

                // 边界检查
                if (newLeft < imageRect.left) {
                    newRight += (imageRect.left - newLeft)
                    newLeft = imageRect.left
                }
                if (newRight > imageRect.right) {
                    newLeft -= (newRight - imageRect.right)
                    newRight = imageRect.right
                }
                if (newTop < imageRect.top) {
                    newBottom += (imageRect.top - newTop)
                    newTop = imageRect.top
                }
                if (newBottom > imageRect.bottom) {
                    newTop -= (newBottom - imageRect.bottom)
                    newBottom = imageRect.bottom
                }

                cropRect.set(newLeft, newTop, newRight, newBottom)
            }

            TouchMode.RESIZE_LEFT -> {
                val newLeft = max(imageRect.left, min(cropRect.right - minCropSize, cropRect.left + dx))
                cropRect.left = newLeft
            }

            TouchMode.RESIZE_RIGHT -> {
                val newRight = min(imageRect.right, max(cropRect.left + minCropSize, cropRect.right + dx))
                cropRect.right = newRight
            }

            TouchMode.RESIZE_TOP -> {
                val newTop = max(imageRect.top, min(cropRect.bottom - minCropSize, cropRect.top + dy))
                cropRect.top = newTop
            }

            TouchMode.RESIZE_BOTTOM -> {
                val newBottom = min(imageRect.bottom, max(cropRect.top + minCropSize, cropRect.bottom + dy))
                cropRect.bottom = newBottom
            }

            TouchMode.RESIZE_TOP_LEFT -> {
                val newLeft = max(imageRect.left, min(cropRect.right - minCropSize, cropRect.left + dx))
                val newTop = max(imageRect.top, min(cropRect.bottom - minCropSize, cropRect.top + dy))
                cropRect.left = newLeft
                cropRect.top = newTop
            }

            TouchMode.RESIZE_TOP_RIGHT -> {
                val newRight = min(imageRect.right, max(cropRect.left + minCropSize, cropRect.right + dx))
                val newTop = max(imageRect.top, min(cropRect.bottom - minCropSize, cropRect.top + dy))
                cropRect.right = newRight
                cropRect.top = newTop
            }

            TouchMode.RESIZE_BOTTOM_LEFT -> {
                val newLeft = max(imageRect.left, min(cropRect.right - minCropSize, cropRect.left + dx))
                val newBottom = min(imageRect.bottom, max(cropRect.top + minCropSize, cropRect.bottom + dy))
                cropRect.left = newLeft
                cropRect.bottom = newBottom
            }

            TouchMode.RESIZE_BOTTOM_RIGHT -> {
                val newRight = min(imageRect.right, max(cropRect.left + minCropSize, cropRect.right + dx))
                val newBottom = min(imageRect.bottom, max(cropRect.top + minCropSize, cropRect.bottom + dy))
                cropRect.right = newRight
                cropRect.bottom = newBottom
            }

            TouchMode.NONE -> {}
        }
    }

    private fun handleFixedAspectMove(dx: Float, dy: Float): Boolean {
        val ratio = fixedAspectRatio ?: return false
        if (cropRect.isEmpty || imageRect.isEmpty) return false

        when (touchMode) {
            TouchMode.RESIZE_TOP_LEFT -> resizeFixedFromAnchor(
                anchorX = cropRect.right,
                anchorY = cropRect.bottom,
                candidateX = cropRect.left + dx,
                candidateY = cropRect.top + dy,
                movingLeft = true,
                movingTop = true,
                ratio = ratio
            )
            TouchMode.RESIZE_TOP_RIGHT -> resizeFixedFromAnchor(
                anchorX = cropRect.left,
                anchorY = cropRect.bottom,
                candidateX = cropRect.right + dx,
                candidateY = cropRect.top + dy,
                movingLeft = false,
                movingTop = true,
                ratio = ratio
            )
            TouchMode.RESIZE_BOTTOM_LEFT -> resizeFixedFromAnchor(
                anchorX = cropRect.right,
                anchorY = cropRect.top,
                candidateX = cropRect.left + dx,
                candidateY = cropRect.bottom + dy,
                movingLeft = true,
                movingTop = false,
                ratio = ratio
            )
            TouchMode.RESIZE_BOTTOM_RIGHT -> resizeFixedFromAnchor(
                anchorX = cropRect.left,
                anchorY = cropRect.top,
                candidateX = cropRect.right + dx,
                candidateY = cropRect.bottom + dy,
                movingLeft = false,
                movingTop = false,
                ratio = ratio
            )
            TouchMode.RESIZE_LEFT -> resizeFixedHorizontalEdge(
                anchorX = cropRect.right,
                candidateX = cropRect.left + dx,
                movingLeft = true,
                ratio = ratio
            )
            TouchMode.RESIZE_RIGHT -> resizeFixedHorizontalEdge(
                anchorX = cropRect.left,
                candidateX = cropRect.right + dx,
                movingLeft = false,
                ratio = ratio
            )
            TouchMode.RESIZE_TOP -> resizeFixedVerticalEdge(
                anchorY = cropRect.bottom,
                candidateY = cropRect.top + dy,
                movingTop = true,
                ratio = ratio
            )
            TouchMode.RESIZE_BOTTOM -> resizeFixedVerticalEdge(
                anchorY = cropRect.top,
                candidateY = cropRect.bottom + dy,
                movingTop = false,
                ratio = ratio
            )
            else -> return false
        }
        return true
    }

    private fun resizeFixedFromAnchor(
        anchorX: Float,
        anchorY: Float,
        candidateX: Float,
        candidateY: Float,
        movingLeft: Boolean,
        movingTop: Boolean,
        ratio: Float
    ) {
        val maxWidth = if (movingLeft) anchorX - imageRect.left else imageRect.right - anchorX
        val maxHeight = if (movingTop) anchorY - imageRect.top else imageRect.bottom - anchorY
        if (maxWidth <= 0f || maxHeight <= 0f) return

        val candidateWidth = abs(candidateX - anchorX).coerceIn(minCropSize, maxWidth)
        val candidateHeight = abs(candidateY - anchorY).coerceIn(minCropSize, maxHeight)
        val oldWidth = cropRect.width()
        val widthDriven = abs(candidateWidth - oldWidth) >= abs(candidateHeight * ratio - oldWidth)

        var targetWidth = if (widthDriven) candidateWidth else candidateHeight * ratio
        var targetHeight = targetWidth / ratio
        if (targetHeight > maxHeight) {
            targetHeight = maxHeight
            targetWidth = targetHeight * ratio
        }
        if (targetWidth > maxWidth) {
            targetWidth = maxWidth
            targetHeight = targetWidth / ratio
        }
        targetWidth = targetWidth.coerceAtLeast(minCropSize).coerceAtMost(maxWidth)
        targetHeight = (targetWidth / ratio).coerceAtLeast(minCropSize).coerceAtMost(maxHeight)

        val left = if (movingLeft) anchorX - targetWidth else anchorX
        val right = if (movingLeft) anchorX else anchorX + targetWidth
        val top = if (movingTop) anchorY - targetHeight else anchorY
        val bottom = if (movingTop) anchorY else anchorY + targetHeight
        cropRect.set(left, top, right, bottom)
    }

    private fun resizeFixedHorizontalEdge(anchorX: Float, candidateX: Float, movingLeft: Boolean, ratio: Float) {
        val centerY = cropRect.centerY()
        val maxWidth = if (movingLeft) anchorX - imageRect.left else imageRect.right - anchorX
        val maxHeight = min(centerY - imageRect.top, imageRect.bottom - centerY) * 2f
        if (maxWidth <= 0f || maxHeight <= 0f) return

        var targetWidth = abs(candidateX - anchorX).coerceIn(minCropSize, maxWidth)
        var targetHeight = targetWidth / ratio
        if (targetHeight > maxHeight) {
            targetHeight = maxHeight
            targetWidth = targetHeight * ratio
        }

        val left = if (movingLeft) anchorX - targetWidth else anchorX
        val right = if (movingLeft) anchorX else anchorX + targetWidth
        cropRect.set(left, centerY - targetHeight / 2f, right, centerY + targetHeight / 2f)
    }

    private fun resizeFixedVerticalEdge(anchorY: Float, candidateY: Float, movingTop: Boolean, ratio: Float) {
        val centerX = cropRect.centerX()
        val maxHeight = if (movingTop) anchorY - imageRect.top else imageRect.bottom - anchorY
        val maxWidth = min(centerX - imageRect.left, imageRect.right - centerX) * 2f
        if (maxWidth <= 0f || maxHeight <= 0f) return

        var targetHeight = abs(candidateY - anchorY).coerceIn(minCropSize, maxHeight)
        var targetWidth = targetHeight * ratio
        if (targetWidth > maxWidth) {
            targetWidth = maxWidth
            targetHeight = targetWidth / ratio
        }

        val top = if (movingTop) anchorY - targetHeight else anchorY
        val bottom = if (movingTop) anchorY else anchorY + targetHeight
        cropRect.set(centerX - targetWidth / 2f, top, centerX + targetWidth / 2f, bottom)
    }

    private fun setCropRectCentered(width: Float, height: Float, centerX: Float = imageRect.centerX(), centerY: Float = imageRect.centerY()) {
        var targetWidth = width
        var targetHeight = height
        val maxWidth = min(imageRect.width(), min(centerX - imageRect.left, imageRect.right - centerX) * 2f)
        val maxHeight = min(imageRect.height(), min(centerY - imageRect.top, imageRect.bottom - centerY) * 2f)
        if (targetWidth > maxWidth) targetWidth = maxWidth
        if (targetHeight > maxHeight) {
            targetHeight = maxHeight
        }
        val halfWidth = targetWidth / 2f
        val halfHeight = targetHeight / 2f
        cropRect.set(
            centerX - halfWidth,
            centerY - halfHeight,
            centerX + halfWidth,
            centerY + halfHeight
        )
        offsetIntoImageBounds()
        invalidate()
        onCropRectChanged?.invoke(cropRect)
    }

    private fun offsetIntoImageBounds() {
        var dx = 0f
        var dy = 0f
        if (cropRect.left < imageRect.left) dx = imageRect.left - cropRect.left
        if (cropRect.right > imageRect.right) dx = imageRect.right - cropRect.right
        if (cropRect.top < imageRect.top) dy = imageRect.top - cropRect.top
        if (cropRect.bottom > imageRect.bottom) dy = imageRect.bottom - cropRect.bottom
        cropRect.offset(dx, dy)
    }
}
