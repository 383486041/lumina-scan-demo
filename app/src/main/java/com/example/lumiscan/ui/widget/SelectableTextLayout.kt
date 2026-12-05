package com.example.lumiscan.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.flexbox.FlexWrap
import com.google.android.flexbox.FlexboxLayout
import com.example.lumiscan.R

/**
 * 可选择文字布局 - 用于选字模式
 * 将文本拆分为单个字符，每个字符可独立点击选中
 */
class SelectableTextLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FlexboxLayout(context, attrs, defStyleAttr) {

    private val selectedIndices = mutableSetOf<Int>()
    private var onSelectionChangedListener: ((String) -> Unit)? = null
    private var fullText: String = ""
    private val textViews = mutableListOf<TextView>()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var isDragging = false
    private var lastHitIndex = -1

    // 样式配置
    private val normalTextColor = ContextCompat.getColor(context, R.color.common_text_color)
    private val selectedTextColor = ContextCompat.getColor(context, R.color.white)

    init {
        flexWrap = FlexWrap.WRAP
    }

    /**
     * 设置文本内容
     */
    fun setText(text: String) {
        fullText = text
        selectedIndices.clear()
        textViews.clear()
        removeAllViews()

        text.forEachIndexed { index, char ->
            val charView = createCharView(char, index)
            textViews.add(charView)
            addView(charView)
        }
    }

    private fun createCharView(char: Char, index: Int): TextView {
        return TextView(context).apply {
            text = char.toString()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(normalTextColor)

            // 设置内边距
            val paddingPx = dpToPx(6)
            setPadding(paddingPx, paddingPx, paddingPx, paddingPx)

            isClickable = false
            isFocusable = false
            background = ContextCompat.getDrawable(context, R.drawable.bg_selectable_char)
        }
    }

    private fun toggleSelection(index: Int) {
        val charView = textViews.getOrNull(index) ?: return

        if (selectedIndices.contains(index)) {
            // 取消选中
            selectedIndices.remove(index)
            charView.setTextColor(normalTextColor)
            charView.background = ContextCompat.getDrawable(context, R.drawable.bg_selectable_char)
        } else {
            // 选中
            selectedIndices.add(index)
            charView.setTextColor(selectedTextColor)
            charView.background = ContextCompat.getDrawable(context, R.drawable.bg_selectable_char_selected)
        }

        notifySelectionChanged()
    }

    private fun selectIndex(index: Int) {
        val charView = textViews.getOrNull(index) ?: return
        if (selectedIndices.add(index)) {
            charView.setTextColor(selectedTextColor)
            charView.background = ContextCompat.getDrawable(context, R.drawable.bg_selectable_char_selected)
            notifySelectionChanged()
        }
    }

    private fun findHitIndex(x: Float, y: Float): Int {
        textViews.forEachIndexed { index, view ->
            if (x >= view.left && x <= view.right && y >= view.top && y <= view.bottom) {
                return index
            }
        }
        return -1
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                isDragging = false
                lastHitIndex = findHitIndex(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = kotlin.math.abs(event.x - downX)
                val dy = kotlin.math.abs(event.y - downY)
                if (!isDragging && (dx > touchSlop || dy > touchSlop)) {
                    isDragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    if (lastHitIndex >= 0) {
                        selectIndex(lastHitIndex)
                    }
                }

                val hitIndex = findHitIndex(event.x, event.y)
                if (hitIndex >= 0 && hitIndex != lastHitIndex) {
                    lastHitIndex = hitIndex
                    selectIndex(hitIndex)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isDragging && lastHitIndex >= 0) {
                    toggleSelection(lastHitIndex)
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                isDragging = false
                lastHitIndex = -1
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * 获取选中的文本
     */
    fun getSelectedText(): String {
        return selectedIndices.sorted()
            .mapNotNull { fullText.getOrNull(it) }
            .joinToString("")
    }

    /**
     * 清除所有选择
     */
    fun clearSelection() {
        selectedIndices.clear()
        textViews.forEach { charView ->
            charView.setTextColor(normalTextColor)
            charView.background = ContextCompat.getDrawable(context, R.drawable.bg_selectable_char)
        }
        notifySelectionChanged()
    }

    /**
     * 全选
     */
    fun selectAll() {
        selectedIndices.clear()
        textViews.forEachIndexed { index, charView ->
            selectedIndices.add(index)
            charView.setTextColor(selectedTextColor)
            charView.background = ContextCompat.getDrawable(context, R.drawable.bg_selectable_char_selected)
        }
        notifySelectionChanged()
    }

    /**
     * 获取选中字符数量
     */
    fun getSelectionCount(): Int = selectedIndices.size

    /**
     * 设置选择变化监听器
     */
    fun setOnSelectionChangedListener(listener: (String) -> Unit) {
        onSelectionChangedListener = listener
    }

    private fun notifySelectionChanged() {
        onSelectionChangedListener?.invoke(getSelectedText())
    }

    /**
     * 获取完整文本
     */
    fun getFullText(): String = fullText

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}
