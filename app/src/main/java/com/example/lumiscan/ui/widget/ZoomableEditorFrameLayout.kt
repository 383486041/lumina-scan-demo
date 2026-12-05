package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import kotlin.math.max
import kotlin.math.min

/**
 * 图片编辑页的可缩放容器。
 *
 * 负责对内部编辑内容做双指缩放、单指拖动画布，以及把覆盖层坐标反算到内容坐标。
 */
class ZoomableEditorFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var gestureEnabled: Boolean = true
    var onTransformStateChanged: ((Boolean) -> Unit)? = null

    private val minScale = 1f
    private val maxScale = 4f
    private var currentScale = 1f
    private var contentTranslateX = 0f
    private var contentTranslateY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false
    private var isTransforming = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            notifyTransforming(true)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val oldScale = currentScale
            currentScale = (currentScale * detector.scaleFactor).coerceIn(minScale, maxScale)
            val factor = currentScale / oldScale

            contentTranslateX = detector.focusX - (detector.focusX - contentTranslateX) * factor
            contentTranslateY = detector.focusY - (detector.focusY - contentTranslateY) * factor
            clampTranslation()
            applyTransform()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            if (currentScale <= minScale + 0.01f) {
                resetTransform()
            }
            notifyTransforming(false)
        }
    })

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!gestureEnabled) {
            return super.dispatchTouchEvent(event)
        }

        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                isDragging = currentScale > minScale
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                isDragging = true
                notifyTransforming(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && currentScale > minScale && !scaleDetector.isInProgress) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    contentTranslateX += dx
                    contentTranslateY += dy
                    clampTranslation()
                    applyTransform()
                    lastTouchX = event.x
                    lastTouchY = event.y
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                notifyTransforming(false)
            }
        }

        return if (scaleDetector.isInProgress || event.pointerCount > 1) {
            true
        } else {
            super.dispatchTouchEvent(event)
        }
    }

    fun resetTransform() {
        currentScale = minScale
        contentTranslateX = 0f
        contentTranslateY = 0f
        applyTransform()
        notifyTransforming(false)
    }

    fun mapPointToContent(x: Float, y: Float): PointF {
        return PointF(
            (x - contentTranslateX) / currentScale,
            (y - contentTranslateY) / currentScale
        )
    }

    fun mapRectToContent(rect: RectF): RectF {
        val leftTop = mapPointToContent(rect.left, rect.top)
        val rightBottom = mapPointToContent(rect.right, rect.bottom)
        return RectF(leftTop.x, leftTop.y, rightBottom.x, rightBottom.y).apply { sort() }
    }

    private fun applyTransform() {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.pivotX = 0f
            child.pivotY = 0f
            child.scaleX = currentScale
            child.scaleY = currentScale
            child.translationX = contentTranslateX
            child.translationY = contentTranslateY
        }
    }

    private fun clampTranslation() {
        if (currentScale <= minScale) {
            contentTranslateX = 0f
            contentTranslateY = 0f
            return
        }
        val maxX = width * (currentScale - 1f)
        val maxY = height * (currentScale - 1f)
        contentTranslateX = min(0f, max(-maxX, contentTranslateX))
        contentTranslateY = min(0f, max(-maxY, contentTranslateY))
    }

    private fun notifyTransforming(transforming: Boolean) {
        if (isTransforming == transforming) return
        isTransforming = transforming
        onTransformStateChanged?.invoke(transforming)
    }
}
