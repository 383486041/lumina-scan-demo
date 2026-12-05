package com.example.lumiscan.ui.widget

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.*
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import com.example.lumiscan.R
import java.util.Stack

/**
 * PDF 编辑画布视图
 * 支持签名、涂鸦、文字标注等功能
 */
class PdfEditCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class EditMode {
        NONE,           // 无编辑模式
        @Deprecated("Use DRAW instead. Signature and Draw are now merged.")
        SIGNATURE,      // 签名模式（已合并到DRAW）
        DRAW,           // 签名/涂鸦模式
        TEXT,           // 文字模式
        STAMP,          // 图章模式
        TEXT_REMOVAL    // 文字删除模式
    }

    // 当前编辑模式
    var editMode: EditMode = EditMode.NONE
        set(value) {
            field = value
            invalidate()
        }

    // 画笔颜色
    var strokeColor: Int = Color.BLACK
        set(value) {
            field = value
            currentPaint.color = value
        }

    // 画笔宽度
    var strokeWidth: Float = 5f
        set(value) {
            field = value
            currentPaint.strokeWidth = value
        }

    // 文字颜色
    var textColor: Int = Color.BLACK

    // 文字大小
    var textSize: Float = 40f

    // 当前绘制路径
    private var currentPath = Path()

    // 当前画笔
    private val currentPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = strokeColor
        strokeWidth = this@PdfEditCanvasView.strokeWidth
    }

    // 所有绘制的元素
    private val drawElements = mutableListOf<DrawElement>()

    // 撤销栈
    private val undoStack = Stack<DrawElement>()

    // 重做栈
    private val redoStack = Stack<DrawElement>()

    // 状态变化监听器
    var onStateChangeListener: OnStateChangeListener? = null

    // 文字点击监听器
    var onTextClickListener: OnTextClickListener? = null

    // 文字元素手势监听器
    var onTextElementGestureListener: OnTextElementGestureListener? = null
    var onStampDeleteRequestListener: OnStampDeleteRequestListener? = null
    var onStampInteractionListener: OnStampInteractionListener? = null

    // 图章列表
    private val stamps = mutableListOf<StampElement>()

    // 文字列表
    private val texts = mutableListOf<TextElement>()

    private var activeStamp: StampElement? = null
    private var stampOffsetX = 0f
    private var stampOffsetY = 0f
    private var activeText: TextElement? = null
    private var textOffsetX = 0f
    private var textOffsetY = 0f
    private var selectedText: TextElement? = null
    private var longPressTriggered = false
    private var longPressCandidate: TextElement? = null
    private var scalingText: TextElement? = null
    private var scalingStamp: StampElement? = null
    private var isScalingGesture = false
    private var allowMoveSelectedTextInNone = false
    private var moveHandleEnabled = false
    private var moveHandleLongPressTriggered = false
    private var moveHandleStartX = 0f
    private var moveHandleStartY = 0f
    private var moveHandleTextStartX = 0f
    private var moveHandleTextStartY = 0f
    private val moveHandleRadius = 14f
    private val moveHandleTouchRadius = 22f
    private val moveHandleLongPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val moveHandleHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var moveHandleRunnable: Runnable? = null

    // 印章选中状态
    private var selectedStamp: StampElement? = null
    private var activeStampHandle = StampHandle.NONE
    private var stampHandleStartDist = 0f
    private var stampHandleStartScale = 1f
    private var stampHandleStartRotation = 0f
    private var stampHandleStartAngle = 0f
    private var stampHandleStartX = 0f
    private var stampHandleStartY = 0f
    private var stampElementStartX = 0f
    private var stampElementStartY = 0f

    // 控制点相关常量
    private val scaleHandleTouchRadius = 24f  // 控制点触摸区域半径 (dp)
    private val selectionBorderWidth = 2f  // 选中框线宽 (dp)
    private val stampHandleDrawSize = 24f

    private val minTextSize = 12f
    private val maxTextSize = 200f
    private val minStampScale = 0.05f
    private val maxStampScale = 3.0f
    private val deleteHandleBitmap by lazy(LazyThreadSafetyMode.NONE) {
        BitmapFactory.decodeResource(resources, R.drawable.ic_pdf_edit_stamp_delete_handle)
    }
    private val moveHandleBitmap by lazy(LazyThreadSafetyMode.NONE) {
        BitmapFactory.decodeResource(resources, R.drawable.ic_pdf_edit_stamp_move_handle)
    }
    private val rotateHandleBitmap by lazy(LazyThreadSafetyMode.NONE) {
        BitmapFactory.decodeResource(resources, R.drawable.ic_pdf_edit_stamp_rotate_handle)
    }
    private val resizeHandleBitmap by lazy(LazyThreadSafetyMode.NONE) {
        BitmapFactory.decodeResource(resources, R.drawable.ic_pdf_edit_stamp_resize_handle)
    }

    private val textGestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            longPressTriggered = false
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val target = longPressCandidate ?: return
            longPressTriggered = true
            onTextElementGestureListener?.onTextElementLongPress(target, e.x, e.y)
        }
    })

    private val scaleGestureDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            if (!canHandleScale()) return false
            val focusX = detector.focusX
            val focusY = detector.focusY
            scalingText = null
            scalingStamp = null
            isScalingGesture = false

            if (editMode == EditMode.TEXT || editMode == EditMode.NONE) {
                val target = selectedText?.takeIf { isPointInsideText(it, focusX, focusY) } ?: findTextAt(focusX, focusY)
                if (target != null) {
                    scalingText = target
                    setSelectedTextInternal(target)
                    isScalingGesture = true
                    return true
                }
            }

            if (editMode == EditMode.STAMP || editMode == EditMode.NONE) {
                val target = findStampAt(focusX, focusY)
                if (target != null) {
                    scalingStamp = target
                    isScalingGesture = true
                    return true
                }
            }
            return false
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val scaleFactor = detector.scaleFactor
            when {
                scalingText != null -> {
                    val element = scalingText ?: return false
                    val beforeBounds = getTextBounds(element)
                    val targetSize = (element.size * scaleFactor).coerceIn(minTextSize, maxTextSize)
                    if (beforeBounds != null && targetSize != element.size) {
                        val centerX = beforeBounds.centerX()
                        val centerY = beforeBounds.centerY()
                        element.size = targetSize
                        val afterBounds = getTextBounds(element)
                        if (afterBounds != null) {
                            element.x += centerX - afterBounds.centerX()
                            element.y += centerY - afterBounds.centerY()
                        }
                    }
                    invalidate()
                    return true
                }
                scalingStamp != null -> {
                    val element = scalingStamp ?: return false
                    val bitmap = element.bitmap ?: return false
                    val currentWidth = bitmap.width * element.scale
                    val currentHeight = bitmap.height * element.scale
                    val centerX = element.x + currentWidth / 2f
                    val centerY = element.y + currentHeight / 2f
                    val targetScale = (element.scale * scaleFactor).coerceIn(minStampScale, maxStampScale)
                    if (targetScale != element.scale) {
                        element.scale = targetScale
                        val newWidth = bitmap.width * element.scale
                        val newHeight = bitmap.height * element.scale
                        element.x = centerX - newWidth / 2f
                        element.y = centerY - newHeight / 2f
                    }
                    invalidate()
                    return true
                }
                else -> return false
            }
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            scalingText = null
            scalingStamp = null
            if (isScalingGesture) {
                notifyStateChange()
            }
            isScalingGesture = false
        }
    })

    interface OnStateChangeListener {
        fun onCanUndoChanged(canUndo: Boolean)
        fun onCanRedoChanged(canRedo: Boolean)
        fun onContentChanged(hasContent: Boolean)
    }

    interface OnTextClickListener {
        fun onTextClick(x: Float, y: Float)
    }

    interface OnTextElementGestureListener {
        fun onTextElementLongPress(element: TextElement, x: Float, y: Float)
        fun onTextElementSelectionChanged(element: TextElement?)
    }

    interface OnStampDeleteRequestListener {
        fun onStampDeleteRequest(element: StampElement)
    }

    interface OnStampInteractionListener {
        fun onStampInteractionChanged(active: Boolean)
    }

    private enum class StampHandle {
        NONE,
        DELETE,
        MOVE,
        ROTATE,
        SCALE
    }

    private fun notifyStampInteractionChanged() {
        onStampInteractionListener?.onStampInteractionChanged(
            selectedStamp != null || activeStampHandle != StampHandle.NONE
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // 绘制所有已保存的元素
        for (element in drawElements) {
            when (element) {
                is PathElement -> {
                    canvas.drawPath(element.path, element.paint)
                }
                is TextElement -> {
                    if (element.isHidden) continue
                    val paint = Paint().apply {
                        isAntiAlias = true
                        color = element.color
                        textSize = element.size
                        isFakeBoldText = element.isBold
                    }
                    canvas.drawText(element.text, element.x, element.y, paint)
                }
                is StampElement -> {
                    drawStamp(canvas, element)
                }
                is TextRemovalElement -> {
                    if (element.inpaintedBitmap != null && !element.inpaintedBitmap.isRecycled) {
                        // 使用 inpainting 修复后的位图
                        canvas.drawBitmap(element.inpaintedBitmap, null, element.rect, null)
                    } else {
                        // 回退到背景色填充
                        val paint = Paint().apply {
                            isAntiAlias = true
                            style = Paint.Style.FILL
                            color = element.fillColor
                        }
                        canvas.drawRect(element.rect, paint)
                    }
                }
            }
        }

        selectedText?.takeIf { !it.isHidden }?.let { element ->
            val paint = Paint().apply {
                isAntiAlias = true
                style = Paint.Style.STROKE
                color = Color.parseColor("#2979FF")
                strokeWidth = dpToPx(1.5f)
                pathEffect = DashPathEffect(floatArrayOf(dpToPx(6f), dpToPx(4f)), 0f)
            }
            val bounds = getTextBounds(element)
            if (bounds != null) {
                canvas.drawRect(bounds, paint)
            }
        }

        // 绘制印章选中框和控制点
        selectedStamp?.let { stamp ->
            drawStampSelection(canvas, stamp)
        }

        // 绘制文字移动控制点（仅在移动模式）
        if (moveHandleEnabled) {
            selectedText?.takeIf { !it.isHidden }?.let { element ->
                val bounds = getTextBounds(element)
                if (bounds != null) {
                    drawMoveHandle(canvas, bounds)
                }
            }
        }

        // 绘制当前正在画的路径
        if (editMode == EditMode.DRAW || editMode == EditMode.SIGNATURE) {
            canvas.drawPath(currentPath, currentPaint)
        }
    }

    /**
     * 绘制印章选中框和控制点
     */
    private fun drawStampSelection(canvas: Canvas, stamp: StampElement) {
        if (stamp.bitmap == null) return
        val corners = getStampCornerPoints(stamp)
        if (corners.size != 4) return
        val borderPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            color = Color.parseColor("#2979FF")
            strokeWidth = dpToPx(selectionBorderWidth)
        }
        val borderPath = Path().apply {
            moveTo(corners[0].x, corners[0].y)
            lineTo(corners[1].x, corners[1].y)
            lineTo(corners[3].x, corners[3].y)
            lineTo(corners[2].x, corners[2].y)
            close()
        }
        canvas.drawPath(borderPath, borderPaint)
        drawStampHandle(canvas, corners[0], deleteHandleBitmap)
        drawStampHandle(canvas, corners[1], moveHandleBitmap)
        drawStampHandle(canvas, corners[2], rotateHandleBitmap)
        drawStampHandle(canvas, corners[3], resizeHandleBitmap)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        scaleGestureDetector.onTouchEvent(event)
        if (isScalingGesture) {
            invalidate()
            return true
        }

        // 在控制点拖动模式下优先处理
        if (activeStampHandle != StampHandle.NONE) {
            handleStampTouch(event, x, y)
            invalidate()
            return true
        }

        return when (editMode) {
            EditMode.DRAW, EditMode.SIGNATURE -> {
                handleDrawTouch(event, x, y)
                invalidate()
                true
            }
            EditMode.TEXT -> {
                handleTextTouch(event, x, y, allowAdd = true, allowMove = true)
                invalidate()
                true
            }
            EditMode.STAMP -> {
                handleStampTouch(event, x, y)
                invalidate()
                true
            }
            EditMode.NONE -> {
                if (handleMoveHandleTouch(event, x, y)) {
                    invalidate()
                    return true
                }
                // 先检查是否点击了印章或其控制点
                val stampHandled = handleStampTouchInNoneMode(event, x, y)
                if (stampHandled) {
                    invalidate()
                    return true
                }
                // 然后处理文字
                val handled = handleTextTouch(
                    event,
                    x,
                    y,
                    allowAdd = false,
                    allowMove = allowMoveSelectedTextInNone
                )
                if (handled) {
                    invalidate()
                }
                handled
            }
            else -> false
        }
    }

    /**
     * 在 NONE 模式下处理印章触摸（允许选中和控制点操作）
     */
    private fun handleStampTouchInNoneMode(event: MotionEvent, x: Float, y: Float): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                selectedStamp?.let { stamp ->
                    val handle = findTouchedStampHandle(stamp, x, y)
                    if (handle != StampHandle.NONE) {
                        beginStampHandleInteraction(stamp, handle, x, y)
                        return true
                    }
                }

                // 检查是否点击了印章
                val target = findStampAt(x, y)
                if (target != null) {
                    activeStamp = target
                    selectedStamp = target
                    stampOffsetX = x - target.x
                    stampOffsetY = y - target.y
                    notifyStampInteractionChanged()
                    return true
                } else {
                    activeStamp = null
                    selectedStamp = null
                    notifyStampInteractionChanged()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeStampHandle != StampHandle.NONE) {
                    updateStampHandleInteraction(x, y)
                    return true
                } else if (!isScalingGesture) {
                    activeStamp?.let { stamp ->
                        stamp.x = x - stampOffsetX
                        stamp.y = y - stampOffsetY
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (activeStampHandle != StampHandle.NONE) {
                    finishStampHandleInteraction(x, y)
                    return true
                } else if (activeStamp != null) {
                    activeStamp = null
                    notifyStateChange()
                    return true
                }
                activeStamp = null
            }
        }
        return false
    }

    private fun handleDrawTouch(event: MotionEvent, x: Float, y: Float) {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                currentPath.reset()
                currentPath.moveTo(x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                currentPath.lineTo(x, y)
            }
            MotionEvent.ACTION_UP -> {
                // 保存当前路径
                val pathCopy = Path(currentPath)
                val paintCopy = Paint(currentPaint)
                val element = PathElement(pathCopy, paintCopy)
                drawElements.add(element)
                undoStack.push(element)
                redoStack.clear()

                currentPath.reset()
                notifyStateChange()
            }
        }
    }

    private fun handleTextTouch(
        event: MotionEvent,
        x: Float,
        y: Float,
        allowAdd: Boolean,
        allowMove: Boolean
    ): Boolean {
        textGestureDetector.onTouchEvent(event)
        var handled = true
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                val target = findTextAt(x, y)
                if (target != null) {
                    activeText = target
                    longPressCandidate = target
                    if (allowMove) {
                        textOffsetX = x - target.x
                        textOffsetY = y - target.y
                    }
                    setSelectedTextInternal(target)
                } else {
                    activeText = null
                    longPressCandidate = null
                    setSelectedTextInternal(null)
                    handled = allowAdd
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!longPressTriggered && allowMove && !isScalingGesture) {
                    activeText?.let { text ->
                        text.x = x - textOffsetX
                        text.y = y - textOffsetY
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!longPressTriggered && !isScalingGesture && allowAdd && activeText == null) {
                    onTextClickListener?.onTextClick(x, y)
                }
                if (allowMoveSelectedTextInNone && allowMove && activeText != null) {
                    allowMoveSelectedTextInNone = false
                    notifyStateChange()
                }
                activeText = null
                longPressCandidate = null
                longPressTriggered = false
            }
            MotionEvent.ACTION_CANCEL -> {
                activeText = null
                longPressCandidate = null
                longPressTriggered = false
            }
        }
        return handled
    }

    private fun findTextAt(x: Float, y: Float): TextElement? {
        for (i in drawElements.size - 1 downTo 0) {
            val element = drawElements[i]
            if (element is TextElement) {
                if (element.isHidden) continue
                val bounds = getTextBounds(element) ?: continue
                val left = bounds.left
                val right = bounds.right
                val top = bounds.top
                val bottom = bounds.bottom
                if (x in left..right && y in top..bottom) {
                    return element
                }
            }
        }
        return null
    }

    private fun getTextBounds(element: TextElement): RectF? {
        val paint = Paint().apply {
            isAntiAlias = true
            textSize = element.size
        }
        val textWidth = paint.measureText(element.text)
        val fontMetrics = paint.fontMetrics
        val left = element.x
        val right = element.x + textWidth
        val top = element.y + fontMetrics.ascent
        val bottom = element.y + fontMetrics.descent
        return RectF(left, top, right, bottom)
    }

    private fun drawMoveHandle(canvas: Canvas, bounds: RectF) {
        val radius = dpToPx(moveHandleRadius)
        val centerX = bounds.right
        val centerY = bounds.top
        val bgPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        val borderPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            color = Color.parseColor("#2979FF")
            strokeWidth = dpToPx(1.5f)
        }
        canvas.drawCircle(centerX, centerY, radius, bgPaint)
        canvas.drawCircle(centerX, centerY, radius, borderPaint)

        val arrowPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            color = Color.parseColor("#2979FF")
            strokeWidth = dpToPx(1.5f)
            strokeCap = Paint.Cap.ROUND
        }
        val arrowHalf = radius * 0.55f
        val tip = dpToPx(3f)
        // 横向箭头
        canvas.drawLine(centerX - arrowHalf, centerY, centerX + arrowHalf, centerY, arrowPaint)
        canvas.drawLine(centerX - arrowHalf, centerY, centerX - arrowHalf + tip, centerY - tip, arrowPaint)
        canvas.drawLine(centerX - arrowHalf, centerY, centerX - arrowHalf + tip, centerY + tip, arrowPaint)
        canvas.drawLine(centerX + arrowHalf, centerY, centerX + arrowHalf - tip, centerY - tip, arrowPaint)
        canvas.drawLine(centerX + arrowHalf, centerY, centerX + arrowHalf - tip, centerY + tip, arrowPaint)
        // 纵向箭头
        canvas.drawLine(centerX, centerY - arrowHalf, centerX, centerY + arrowHalf, arrowPaint)
        canvas.drawLine(centerX, centerY - arrowHalf, centerX - tip, centerY - arrowHalf + tip, arrowPaint)
        canvas.drawLine(centerX, centerY - arrowHalf, centerX + tip, centerY - arrowHalf + tip, arrowPaint)
        canvas.drawLine(centerX, centerY + arrowHalf, centerX - tip, centerY + arrowHalf - tip, arrowPaint)
        canvas.drawLine(centerX, centerY + arrowHalf, centerX + tip, centerY + arrowHalf - tip, arrowPaint)
    }

    private fun handleMoveHandleTouch(event: MotionEvent, x: Float, y: Float): Boolean {
        if (!moveHandleEnabled) return false
        val target = selectedText ?: return false
        if (target.isHidden) return false
        val bounds = getTextBounds(target) ?: return false
        val centerX = bounds.right
        val centerY = bounds.top
        val touchRadius = dpToPx(moveHandleTouchRadius)
        val dx = x - centerX
        val dy = y - centerY
        val inHandle = dx * dx + dy * dy <= touchRadius * touchRadius

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (!inHandle) return false
                moveHandleStartX = x
                moveHandleStartY = y
                moveHandleTextStartX = target.x
                moveHandleTextStartY = target.y
                moveHandleLongPressTriggered = false
                moveHandleRunnable?.let { moveHandleHandler.removeCallbacks(it) }
                moveHandleRunnable = Runnable {
                    moveHandleLongPressTriggered = true
                }
                moveHandleHandler.postDelayed(moveHandleRunnable!!, moveHandleLongPressTimeout)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!inHandle && !moveHandleLongPressTriggered) {
                    val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
                    if (kotlin.math.abs(x - moveHandleStartX) > touchSlop) {
                        cancelMoveHandleLongPress()
                    }
                    return true
                }
                if (moveHandleLongPressTriggered) {
                    val deltaX = x - moveHandleStartX
                    val deltaY = y - moveHandleStartY
                    target.x = moveHandleTextStartX + deltaX
                    target.y = moveHandleTextStartY + deltaY
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasMoving = moveHandleLongPressTriggered
                cancelMoveHandleLongPress()
                if (wasMoving) {
                    notifyStateChange()
                }
                return true
            }
        }
        return false
    }

    private fun cancelMoveHandleLongPress() {
        moveHandleRunnable?.let { moveHandleHandler.removeCallbacks(it) }
        moveHandleRunnable = null
        moveHandleLongPressTriggered = false
    }

    private fun handleStampTouch(event: MotionEvent, x: Float, y: Float) {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                selectedStamp?.let { stamp ->
                    val handle = findTouchedStampHandle(stamp, x, y)
                    if (handle != StampHandle.NONE) {
                        beginStampHandleInteraction(stamp, handle, x, y)
                        return
                    }
                }

                // 检查是否点击了印章
                val target = findStampAt(x, y)
                if (target != null) {
                    activeStamp = target
                    selectedStamp = target
                    stampOffsetX = x - target.x
                    stampOffsetY = y - target.y
                    notifyStampInteractionChanged()
                } else {
                    activeStamp = null
                    selectedStamp = null
                    notifyStampInteractionChanged()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeStampHandle != StampHandle.NONE) {
                    updateStampHandleInteraction(x, y)
                } else if (!isScalingGesture) {
                    activeStamp?.let { stamp ->
                        stamp.x = x - stampOffsetX
                        stamp.y = y - stampOffsetY
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (activeStampHandle != StampHandle.NONE) {
                    finishStampHandleInteraction(x, y)
                } else if (activeStamp != null) {
                    notifyStateChange()
                }
                activeStamp = null
            }
        }
    }

    private fun findTouchedStampHandle(stamp: StampElement, x: Float, y: Float): StampHandle {
        val touchRadius = dpToPx(scaleHandleTouchRadius)
        return getStampHandleCenters(stamp).entries.firstOrNull { (_, point) ->
            val dx = x - point.x
            val dy = y - point.y
            dx * dx + dy * dy <= touchRadius * touchRadius
        }?.key ?: StampHandle.NONE
    }

    private fun beginStampHandleInteraction(stamp: StampElement, handle: StampHandle, x: Float, y: Float) {
        activeStampHandle = handle
        stampHandleStartX = x
        stampHandleStartY = y
        stampElementStartX = stamp.x
        stampElementStartY = stamp.y
        stampHandleStartScale = stamp.scale
        stampHandleStartRotation = stamp.rotation
        val bounds = getStampBounds(stamp) ?: return
        val centerX = bounds.centerX()
        val centerY = bounds.centerY()
        stampHandleStartDist = distance(centerX, centerY, x, y)
        stampHandleStartAngle = angle(centerX, centerY, x, y)
        notifyStampInteractionChanged()
    }

    private fun updateStampHandleInteraction(x: Float, y: Float) {
        val stamp = selectedStamp ?: return
        val bounds = getStampBounds(stamp) ?: return
        val centerX = bounds.centerX()
        val centerY = bounds.centerY()
        when (activeStampHandle) {
            StampHandle.MOVE -> {
                stamp.x = stampElementStartX + (x - stampHandleStartX)
                stamp.y = stampElementStartY + (y - stampHandleStartY)
            }
            StampHandle.SCALE -> {
                if (stampHandleStartDist > 0f) {
                    val scaleFactor = distance(centerX, centerY, x, y) / stampHandleStartDist
                    updateStampScaleKeepingCenter(
                        stamp,
                        (stampHandleStartScale * scaleFactor).coerceIn(minStampScale, maxStampScale)
                    )
                }
            }
            StampHandle.ROTATE -> {
                val deltaAngle = angle(centerX, centerY, x, y) - stampHandleStartAngle
                stamp.rotation = stampHandleStartRotation + deltaAngle
            }
            else -> Unit
        }
    }

    private fun finishStampHandleInteraction(x: Float, y: Float) {
        val stamp = selectedStamp
        if (activeStampHandle == StampHandle.DELETE && stamp != null) {
            if (findTouchedStampHandle(stamp, x, y) == StampHandle.DELETE) {
                onStampDeleteRequestListener?.onStampDeleteRequest(stamp)
            }
        } else if (activeStampHandle != StampHandle.NONE) {
            notifyStateChange()
        }
        activeStampHandle = StampHandle.NONE
        notifyStampInteractionChanged()
    }

    private fun updateStampScaleKeepingCenter(stamp: StampElement, newScale: Float) {
        val bitmap = stamp.bitmap ?: return
        val oldWidth = bitmap.width * stamp.scale
        val oldHeight = bitmap.height * stamp.scale
        val centerX = stamp.x + oldWidth / 2f
        val centerY = stamp.y + oldHeight / 2f
        stamp.scale = newScale
        val newWidth = bitmap.width * stamp.scale
        val newHeight = bitmap.height * stamp.scale
        stamp.x = centerX - newWidth / 2f
        stamp.y = centerY - newHeight / 2f
    }

    private fun getStampHandleCenters(stamp: StampElement): Map<StampHandle, PointF> {
        val corners = getStampCornerPoints(stamp)
        if (corners.size < 4) return emptyMap()
        return mapOf(
            StampHandle.DELETE to corners[0],
            StampHandle.MOVE to corners[1],
            StampHandle.ROTATE to corners[2],
            StampHandle.SCALE to corners[3]
        )
    }

    private fun getStampCornerPoints(stamp: StampElement): List<PointF> {
        val bitmap = stamp.bitmap ?: return emptyList()
        val width = bitmap.width * stamp.scale
        val height = bitmap.height * stamp.scale
        val centerX = stamp.x + width / 2f
        val centerY = stamp.y + height / 2f
        return listOf(
            rotatePoint(-width / 2f, -height / 2f, stamp.rotation, centerX, centerY),
            rotatePoint(width / 2f, -height / 2f, stamp.rotation, centerX, centerY),
            rotatePoint(-width / 2f, height / 2f, stamp.rotation, centerX, centerY),
            rotatePoint(width / 2f, height / 2f, stamp.rotation, centerX, centerY)
        )
    }

    private fun rotatePoint(localX: Float, localY: Float, degrees: Float, centerX: Float, centerY: Float): PointF {
        val radians = Math.toRadians(degrees.toDouble())
        val cosValue = kotlin.math.cos(radians).toFloat()
        val sinValue = kotlin.math.sin(radians).toFloat()
        return PointF(
            centerX + localX * cosValue - localY * sinValue,
            centerY + localX * sinValue + localY * cosValue
        )
    }

    private fun angle(centerX: Float, centerY: Float, x: Float, y: Float): Float {
        return Math.toDegrees(kotlin.math.atan2((y - centerY).toDouble(), (x - centerX).toDouble())).toFloat()
    }

    private fun distance(centerX: Float, centerY: Float, x: Float, y: Float): Float {
        return kotlin.math.sqrt((x - centerX) * (x - centerX) + (y - centerY) * (y - centerY))
    }

    private fun canHandleScale(): Boolean {
        return editMode == EditMode.TEXT || editMode == EditMode.STAMP || editMode == EditMode.NONE
    }

    private fun drawStampHandle(canvas: Canvas, center: PointF, bitmap: Bitmap?) {
        if (bitmap == null) return
        val halfSize = dpToPx(stampHandleDrawSize) / 2f
        val dest = RectF(
            center.x - halfSize,
            center.y - halfSize,
            center.x + halfSize,
            center.y + halfSize
        )
        canvas.drawBitmap(bitmap, null, dest, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            isDither = true
        })
    }

    private fun isPointInsideText(element: TextElement, x: Float, y: Float): Boolean {
        if (element.isHidden) return false
        val bounds = getTextBounds(element) ?: return false
        return x >= bounds.left && x <= bounds.right && y >= bounds.top && y <= bounds.bottom
    }

    private fun getStampBounds(element: StampElement): RectF? {
        val bitmap = element.bitmap ?: return null
        val width = bitmap.width * element.scale
        val height = bitmap.height * element.scale
        val centerX = element.x + width / 2f
        val centerY = element.y + height / 2f
        val corners = listOf(
            rotatePoint(-width / 2f, -height / 2f, element.rotation, centerX, centerY),
            rotatePoint(width / 2f, -height / 2f, element.rotation, centerX, centerY),
            rotatePoint(-width / 2f, height / 2f, element.rotation, centerX, centerY),
            rotatePoint(width / 2f, height / 2f, element.rotation, centerX, centerY)
        )
        return RectF(
            corners.minOf { it.x },
            corners.minOf { it.y },
            corners.maxOf { it.x },
            corners.maxOf { it.y }
        )
    }

    private fun drawStamp(canvas: Canvas, element: StampElement) {
        val bitmap = element.bitmap ?: return
        val width = bitmap.width * element.scale
        val height = bitmap.height * element.scale
        val centerX = element.x + width / 2f
        val centerY = element.y + height / 2f
        val dest = RectF(-width / 2f, -height / 2f, width / 2f, height / 2f)
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(element.rotation)
        canvas.drawBitmap(bitmap, null, dest, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            isDither = true
        })
        canvas.restore()
    }

    private fun findStampAt(x: Float, y: Float): StampElement? {
        for (i in drawElements.size - 1 downTo 0) {
            val element = drawElements[i]
            if (element is StampElement) {
                if (isPointInsideStamp(element, x, y)) {
                    return element
                }
            }
        }
        return null
    }

    private fun isPointInsideStamp(element: StampElement, x: Float, y: Float): Boolean {
        val bitmap = element.bitmap ?: return false
        val width = bitmap.width * element.scale
        val height = bitmap.height * element.scale
        val centerX = element.x + width / 2f
        val centerY = element.y + height / 2f
        val radians = Math.toRadians((-element.rotation).toDouble())
        val cosValue = kotlin.math.cos(radians).toFloat()
        val sinValue = kotlin.math.sin(radians).toFloat()
        val localX = (x - centerX) * cosValue - (y - centerY) * sinValue
        val localY = (x - centerX) * sinValue + (y - centerY) * cosValue
        return localX in (-width / 2f)..(width / 2f) && localY in (-height / 2f)..(height / 2f)
    }

    /**
     * 添加文字
     */
    fun addText(text: String, x: Float, y: Float) {
        addText(text, x, y, isBold = false)
    }

    /**
     * 添加文字（支持加粗）
     */
    fun addText(text: String, x: Float, y: Float, isBold: Boolean) {
        addText(text, x, y, isBold, textSize)
    }

    /**
     * 添加文字（支持加粗和自定义字体大小）
     */
    fun addText(text: String, x: Float, y: Float, isBold: Boolean, size: Float) {
        addTextAndReturn(text, x, y, isBold, size)
    }

    /**
     * 添加文字并返回元素（用于后续立即编辑）
     */
    fun addTextAndReturn(text: String, x: Float, y: Float, isBold: Boolean, size: Float): TextElement {
        val element = TextElement(text, x, y, textColor, size, isBold)
        drawElements.add(element)
        undoStack.push(element)
        redoStack.clear()
        notifyStateChange()
        invalidate()
        return element
    }

    /**
     * 切换文字加粗状态
     */
    fun toggleTextBold(element: TextElement) {
        element.isBold = !element.isBold
        notifyStateChange()
        invalidate()
    }

    /**
     * 获取所有文字元素
     */
    fun getAllTextElements(): List<TextElement> {
        return drawElements.filterIsInstance<TextElement>()
    }

    /**
     * 全选所有文字（选中第一个文字元素）
     */
    fun selectAllTexts() {
        val textElements = getAllTextElements()
        if (textElements.isNotEmpty()) {
            setSelectedTextInternal(textElements.first())
            invalidate()
        }
    }

    /**
     * 添加图章
     */
    fun addStamp(bitmap: Bitmap, x: Float, y: Float, initialScale: Float = 1f, rotation: Float = 0f) {
        val element = StampElement(
            bitmap = bitmap,
            x = x - (bitmap.width * initialScale) / 2f,
            y = y - (bitmap.height * initialScale) / 2f,
            scale = initialScale,
            rotation = rotation
        )
        drawElements.add(element)
        undoStack.push(element)
        redoStack.clear()
        selectedStamp = element
        notifyStampInteractionChanged()
        notifyStateChange()
        invalidate()
    }

    fun deleteStamp(element: StampElement) {
        drawElements.remove(element)
        undoStack.remove(element)
        redoStack.remove(element)
        if (selectedStamp == element) {
            selectedStamp = null
        }
        if (activeStamp == element) {
            activeStamp = null
        }
        activeStampHandle = StampHandle.NONE
        notifyStampInteractionChanged()
        notifyStateChange()
        invalidate()
    }

    /**
     * 添加文字删除元素（用背景色填充指定区域）
     */
    fun addTextRemoval(element: TextRemovalElement) {
        drawElements.add(element)
        undoStack.push(element)
        redoStack.clear()
        notifyStateChange()
        invalidate()
    }

    /**
     * 撤销
     */
    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false

        val element = undoStack.pop()
        drawElements.remove(element)
        redoStack.push(element)
        notifyStateChange()
        invalidate()
        return true
    }

    /**
     * 重做
     */
    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false

        val element = redoStack.pop()
        drawElements.add(element)
        undoStack.push(element)
        notifyStateChange()
        invalidate()
        return true
    }

    /**
     * 清除所有内容
     */
    fun clear() {
        drawElements.clear()
        undoStack.clear()
        redoStack.clear()
        currentPath.reset()
        activeStamp = null
        activeText = null
        selectedText = null
        selectedStamp = null
        activeStampHandle = StampHandle.NONE
        notifyStateChange()
        invalidate()
    }

    fun snapshotElements(): List<DrawElement> {
        return drawElements.map { element ->
            when (element) {
                is PathElement -> PathElement(Path(element.path), Paint(element.paint))
                is TextElement -> TextElement(
                    element.text,
                    element.x,
                    element.y,
                    element.color,
                    element.size,
                    element.isBold,
                    element.isHidden
                )
                is StampElement -> StampElement(element.bitmap, element.x, element.y, element.scale, element.rotation)
                is TextRemovalElement -> TextRemovalElement(
                    element.regionId,
                    element.fillColor,
                    RectF(element.rect),
                    Rect(element.originalRect),
                    element.sourceWidth,
                    element.sourceHeight,
                    element.inpaintedBitmap  // 保持 inpainting 结果的引用
                )
            }
        }
    }

    fun restoreElements(elements: List<DrawElement>) {
        drawElements.clear()
        undoStack.clear()
        redoStack.clear()
        currentPath.reset()
        activeStamp = null
        activeText = null
        selectedText = null
        selectedStamp = null
        activeStampHandle = StampHandle.NONE

        elements.forEach { element ->
            val copy = when (element) {
                is PathElement -> PathElement(Path(element.path), Paint(element.paint))
                is TextElement -> TextElement(
                    element.text,
                    element.x,
                    element.y,
                    element.color,
                    element.size,
                    element.isBold,
                    element.isHidden
                )
                is StampElement -> StampElement(element.bitmap, element.x, element.y, element.scale, element.rotation)
                is TextRemovalElement -> TextRemovalElement(
                    element.regionId,
                    element.fillColor,
                    RectF(element.rect),
                    Rect(element.originalRect),
                    element.sourceWidth,
                    element.sourceHeight,
                    element.inpaintedBitmap  // 保持 inpainting 结果的引用
                )
            }
            drawElements.add(copy)
            undoStack.push(copy)
        }

        notifyStateChange()
        invalidate()
    }

    /**
     * 是否可以撤销
     */
    fun canUndo(): Boolean = undoStack.isNotEmpty()

    /**
     * 是否可以重做
     */
    fun canRedo(): Boolean = redoStack.isNotEmpty()

    /**
     * 是否有内容
     */
    fun hasContent(): Boolean = drawElements.isNotEmpty()

    /**
     * 获取绘制的位图（用于保存）
     * 只绘制编辑元素到透明背景上
     */
    fun getDrawingBitmap(): Bitmap? {
        if (!hasContent()) return null

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 直接绘制所有元素，不调用 View.draw() 以避免绘制背景
        for (element in drawElements) {
            when (element) {
                is PathElement -> {
                    canvas.drawPath(element.path, element.paint)
                }
                is TextElement -> {
                    val paint = Paint().apply {
                        isAntiAlias = true
                        color = element.color
                        textSize = element.size
                        isFakeBoldText = element.isBold
                    }
                    canvas.drawText(element.text, element.x, element.y, paint)
                }
                is StampElement -> {
                    drawStamp(canvas, element)
                }
                is TextRemovalElement -> {
                    if (element.inpaintedBitmap != null && !element.inpaintedBitmap.isRecycled) {
                        canvas.drawBitmap(element.inpaintedBitmap, null, element.rect, null)
                    } else {
                        val paint = Paint().apply {
                            isAntiAlias = true
                            style = Paint.Style.FILL
                            color = element.fillColor
                        }
                        canvas.drawRect(element.rect, paint)
                    }
                }
            }
        }
        return bitmap
    }

    /**
     * 将绘制内容合并到背景图上
     */
    fun mergeWithBackground(background: Bitmap, contentRect: RectF? = null): Bitmap {
        val result = background.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)

        val drawRect = contentRect?.takeIf { it.width() > 0f && it.height() > 0f }
        if (drawRect == null) {
            // 回退：按整个 View 缩放（兼容旧调用）
            val scaleX = background.width.toFloat() / width.coerceAtLeast(1)
            val scaleY = background.height.toFloat() / height.coerceAtLeast(1)
            canvas.save()
            canvas.scale(scaleX, scaleY)

            for (element in drawElements) {
                when (element) {
                    is PathElement -> {
                        canvas.drawPath(element.path, element.paint)
                    }
                    is TextElement -> {
                        val paint = Paint().apply {
                            isAntiAlias = true
                            color = element.color
                            textSize = element.size
                            isFakeBoldText = element.isBold
                        }
                        canvas.drawText(element.text, element.x, element.y, paint)
                    }
                    is StampElement -> {
                        drawStamp(canvas, element)
                    }
                    is TextRemovalElement -> {
                        if (element.inpaintedBitmap != null && !element.inpaintedBitmap.isRecycled) {
                            canvas.drawBitmap(element.inpaintedBitmap, null, element.rect, null)
                        } else {
                            val paint = Paint().apply {
                                isAntiAlias = true
                                style = Paint.Style.FILL
                                color = element.fillColor
                            }
                            canvas.drawRect(element.rect, paint)
                        }
                    }
                }
            }
            canvas.restore()
            return result
        }

        val scaleX = background.width.toFloat() / drawRect.width()
        val scaleY = background.height.toFloat() / drawRect.height()

        for (element in drawElements) {
            when (element) {
                is PathElement -> {
                    val transformedPath = Path()
                    val matrix = Matrix().apply {
                        setTranslate(-drawRect.left, -drawRect.top)
                        postScale(scaleX, scaleY)
                    }
                    element.path.transform(matrix, transformedPath)
                    val transformedPaint = Paint(element.paint).apply {
                        strokeWidth = element.paint.strokeWidth * scaleX
                    }
                    canvas.drawPath(transformedPath, transformedPaint)
                }
                is TextElement -> {
                    val transformedX = (element.x - drawRect.left) * scaleX
                    val transformedY = (element.y - drawRect.top) * scaleY
                    val transformedSize = element.size * scaleY
                    val paint = Paint().apply {
                        isAntiAlias = true
                        color = element.color
                        textSize = transformedSize
                        isFakeBoldText = element.isBold
                    }
                    canvas.drawText(element.text, transformedX, transformedY, paint)
                }
                is StampElement -> {
                    element.bitmap?.let { stampBitmap ->
                        val transformedX = (element.x - drawRect.left) * scaleX
                        val transformedY = (element.y - drawRect.top) * scaleY
                        val transformedWidth = stampBitmap.width * element.scale * scaleX
                        val transformedHeight = stampBitmap.height * element.scale * scaleY
                        val centerX = transformedX + transformedWidth / 2f
                        val centerY = transformedY + transformedHeight / 2f
                        val destRect = RectF(
                            -transformedWidth / 2f,
                            -transformedHeight / 2f,
                            transformedWidth / 2f,
                            transformedHeight / 2f
                        )
                        canvas.save()
                        canvas.translate(centerX, centerY)
                        canvas.rotate(element.rotation)
                        canvas.drawBitmap(
                            stampBitmap,
                            null,
                            destRect,
                            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                isDither = true
                            }
                        )
                        canvas.restore()
                    }
                }
                is TextRemovalElement -> {
                    val targetRect = if (element.sourceWidth > 0 && element.sourceHeight > 0) {
                        val removalScaleX = background.width.toFloat() / element.sourceWidth.toFloat()
                        val removalScaleY = background.height.toFloat() / element.sourceHeight.toFloat()
                        RectF(
                            element.originalRect.left * removalScaleX,
                            element.originalRect.top * removalScaleY,
                            element.originalRect.right * removalScaleX,
                            element.originalRect.bottom * removalScaleY
                        )
                    } else {
                        RectF(
                            (element.rect.left - drawRect.left) * scaleX,
                            (element.rect.top - drawRect.top) * scaleY,
                            (element.rect.right - drawRect.left) * scaleX,
                            (element.rect.bottom - drawRect.top) * scaleY
                        )
                    }

                    if (element.inpaintedBitmap != null && !element.inpaintedBitmap.isRecycled) {
                        canvas.drawBitmap(element.inpaintedBitmap, null, targetRect, null)
                    } else {
                        val paint = Paint().apply {
                            isAntiAlias = true
                            style = Paint.Style.FILL
                            color = element.fillColor
                        }
                        canvas.drawRect(targetRect, paint)
                    }
                }
            }
        }
        return result
    }

    fun updateTextElement(target: TextElement, newText: String) {
        target.text = newText
        notifyStateChange()
        invalidate()
    }

    fun removeTextElement(target: TextElement) {
        drawElements.remove(target)
        undoStack.remove(target)
        redoStack.remove(target)
        if (activeText == target) {
            activeText = null
        }
        if (selectedText == target) {
            setSelectedTextInternal(null)
        }
        notifyStateChange()
        invalidate()
    }

    fun clearTextSelection() {
        setSelectedTextInternal(null)
        moveHandleEnabled = false
        invalidate()
    }

    fun selectTextElement(element: TextElement?) {
        setSelectedTextInternal(element)
        invalidate()
    }

    fun findTextElementAt(x: Float, y: Float): TextElement? {
        return findTextAt(x, y)
    }

    fun startMoveSelectedText() {
        if (selectedText == null) return
        allowMoveSelectedTextInNone = false
        moveHandleEnabled = true
        invalidate()
    }

    /**
     * 清除印章选中状态
     */
    fun clearStampSelection() {
        selectedStamp = null
        activeStampHandle = StampHandle.NONE
        invalidate()
    }

    /**
     * 获取当前是否有选中的印章
     */
    fun hasSelectedStamp(): Boolean = selectedStamp != null

    private fun notifyStateChange() {
        onStateChangeListener?.apply {
            onCanUndoChanged(canUndo())
            onCanRedoChanged(canRedo())
            onContentChanged(hasContent())
        }
    }

    // 绘制元素基类
    sealed class DrawElement

    // 路径元素
    data class PathElement(
        val path: Path,
        val paint: Paint
    ) : DrawElement()

    // 文字元素
    data class TextElement(
        var text: String,
        var x: Float,
        var y: Float,
        val color: Int,
        var size: Float,
        var isBold: Boolean = false,  // 是否加粗
        var isHidden: Boolean = false  // 编辑时暂时隐藏，避免重影
    ) : DrawElement()

    // 图章元素
    data class StampElement(
        val bitmap: Bitmap?,
        var x: Float,
        var y: Float,
        var scale: Float = 1f,
        var rotation: Float = 0f
    ) : DrawElement()

    // 文字删除元素（支持 inpainting 结果或回退到背景色填充）
    data class TextRemovalElement(
        val regionId: String,
        val fillColor: Int,        // 回退用的背景色
        val rect: RectF,           // View 坐标系（用于显示）
        val originalRect: Rect,    // Bitmap 坐标系（用于保存）
        val sourceWidth: Int,      // 原始 Bitmap 宽度（用于保存时缩放）
        val sourceHeight: Int,     // 原始 Bitmap 高度（用于保存时缩放）
        val inpaintedBitmap: Bitmap? = null  // Inpainting 修复后的区域位图（如果可用）
    ) : DrawElement()

    private fun setSelectedTextInternal(element: TextElement?) {
        if (selectedText == element) return
        selectedText = element
        if (element == null) {
            moveHandleEnabled = false
        }
        onTextElementGestureListener?.onTextElementSelectionChanged(element)
    }

    private fun dpToPx(dp: Float): Float {
        return dp * context.resources.displayMetrics.density
    }
}
