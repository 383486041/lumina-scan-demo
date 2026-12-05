package com.example.lumiscan.ui.adapter

import android.animation.ValueAnimator
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.animation.doOnEnd
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.IdPhotoSpec

/**
 * 证件照规格列表适配器（可展开样式）
 */
class IdPhotoSpecExpandableAdapter(
    private val onTakePhotoClick: (IdPhotoSpec) -> Unit
) : RecyclerView.Adapter<IdPhotoSpecExpandableAdapter.SpecViewHolder>() {

    companion object {
        private const val PAYLOAD_EXPANSION_STATE = "payload_expansion_state"
        private const val ANIMATION_DURATION_MS = 200L
    }

    private val specs = mutableListOf<IdPhotoSpec>()
    private var expandedPosition = 0 // 默认展开第一项
    private var isExpansionTransitionRunning = false

    fun submitList(newSpecs: List<IdPhotoSpec>) {
        specs.clear()
        specs.addAll(newSpecs)
        expandedPosition = if (newSpecs.isNotEmpty()) 0 else -1
        isExpansionTransitionRunning = false
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SpecViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_id_photo_spec_expandable, parent, false)
        return SpecViewHolder(view)
    }

    override fun onBindViewHolder(holder: SpecViewHolder, position: Int) {
        holder.bind(specs[position], position == expandedPosition)
    }

    override fun onBindViewHolder(
        holder: SpecViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.contains(PAYLOAD_EXPANSION_STATE)) {
            holder.updateExpansion(position == expandedPosition, animate = true)
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun getItemCount(): Int = specs.size

    inner class SpecViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val layoutHeader: ConstraintLayout = itemView.findViewById(R.id.layout_header)
        private val tvSpecName: TextView = itemView.findViewById(R.id.tv_spec_name)
        private val ivExpandArrow: ImageView = itemView.findViewById(R.id.iv_expand_arrow)
        private val layoutExpandContent: LinearLayout = itemView.findViewById(R.id.layout_expand_content)
        private val tvSizeMm: TextView = itemView.findViewById(R.id.tv_size_mm)
        private val tvSizePx: TextView = itemView.findViewById(R.id.tv_size_px)
        private val tvDpi: TextView = itemView.findViewById(R.id.tv_dpi)
        private val tvFileSize: TextView = itemView.findViewById(R.id.tv_file_size)
        private val btnTakePhoto: TextView = itemView.findViewById(R.id.btn_take_photo)
        private var expansionAnimator: ValueAnimator? = null

        fun bind(spec: IdPhotoSpec, isExpanded: Boolean) {
            tvSpecName.text = spec.name
            tvSizeMm.text = "${spec.widthMm.toInt()}x${spec.heightMm.toInt()}mm"
            tvSizePx.text = "${spec.widthPx}x${spec.heightPx} px"
            tvDpi.text = "${spec.dpi}dpi"

            // 文件大小限制
            val requirements = spec.getRequirements()
            tvFileSize.text = if (requirements?.kbMin != null || requirements?.kbMax != null) {
                val min = requirements.kbMin ?: 0
                val max = requirements.kbMax ?: 0
                if (max > 0) "${min}-${max}KB" else "无限制"
            } else {
                "无限制"
            }

            updateExpansion(isExpanded, animate = false)

            // 点击头部展开/收起
            layoutHeader.setOnClickListener {
                val currentPosition = adapterPosition
                if (currentPosition == RecyclerView.NO_POSITION || isExpansionTransitionRunning) {
                    return@setOnClickListener
                }

                val previousExpanded = expandedPosition
                if (expandedPosition == currentPosition) {
                    isExpansionTransitionRunning = true
                    expandedPosition = -1
                    notifyItemChanged(currentPosition, PAYLOAD_EXPANSION_STATE)
                    itemView.postDelayed(
                        { isExpansionTransitionRunning = false },
                        ANIMATION_DURATION_MS
                    )
                } else {
                    isExpansionTransitionRunning = true
                    expandedPosition = currentPosition
                    notifyItemChanged(currentPosition, PAYLOAD_EXPANSION_STATE)
                    if (previousExpanded >= 0 && previousExpanded < specs.size) {
                        notifyItemChanged(previousExpanded, PAYLOAD_EXPANSION_STATE)
                    } else {
                    }
                    itemView.postDelayed(
                        { isExpansionTransitionRunning = false },
                        ANIMATION_DURATION_MS
                    )
                }
            }

            // 去拍摄按钮
            btnTakePhoto.setOnClickListener {
                onTakePhotoClick(spec)
            }
        }

        fun updateExpansion(isExpanded: Boolean, animate: Boolean) {
            expansionAnimator?.cancel()

            if (!animate) {
                val lp = layoutExpandContent.layoutParams
                lp.height = if (isExpanded) ViewGroup.LayoutParams.WRAP_CONTENT else 0
                layoutExpandContent.layoutParams = lp
                layoutExpandContent.visibility = if (isExpanded) View.VISIBLE else View.GONE
                layoutExpandContent.alpha = if (isExpanded) 1f else 0f
                ivExpandArrow.rotation = if (isExpanded) 180f else 0f
                return
            }

            if (isExpanded) {
                expandContent()
            } else {
                collapseContent()
            }
        }

        private fun expandContent() {
            layoutExpandContent.measure(
                View.MeasureSpec.makeMeasureSpec(itemView.width, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val targetHeight = layoutExpandContent.measuredHeight
            if (targetHeight <= 0) {
                layoutExpandContent.visibility = View.VISIBLE
                layoutExpandContent.alpha = 1f
                ivExpandArrow.animate().rotation(180f).setDuration(ANIMATION_DURATION_MS).start()
                return
            }

            layoutExpandContent.visibility = View.VISIBLE
            layoutExpandContent.alpha = 1f
            val lp = layoutExpandContent.layoutParams
            lp.height = 0
            layoutExpandContent.layoutParams = lp

            expansionAnimator = ValueAnimator.ofInt(0, targetHeight).apply {
                duration = ANIMATION_DURATION_MS
                addUpdateListener { animator ->
                    val height = animator.animatedValue as Int
                    val params = layoutExpandContent.layoutParams
                    params.height = height
                    layoutExpandContent.layoutParams = params
                }
                start()
            }
            ivExpandArrow.animate().rotation(180f).setDuration(ANIMATION_DURATION_MS).start()
        }

        private fun collapseContent() {
            val initialHeight = layoutExpandContent.height
            if (initialHeight <= 0) {
                layoutExpandContent.visibility = View.GONE
                layoutExpandContent.alpha = 0f
                ivExpandArrow.animate().rotation(0f).setDuration(ANIMATION_DURATION_MS).start()
                return
            }

            val lp = layoutExpandContent.layoutParams
            lp.height = initialHeight
            layoutExpandContent.layoutParams = lp

            expansionAnimator = ValueAnimator.ofInt(initialHeight, 0).apply {
                duration = ANIMATION_DURATION_MS
                addUpdateListener { animator ->
                    val height = animator.animatedValue as Int
                    val params = layoutExpandContent.layoutParams
                    params.height = height
                    layoutExpandContent.layoutParams = params
                }
                doOnEnd {
                    layoutExpandContent.visibility = View.GONE
                    layoutExpandContent.alpha = 0f
                    val params = layoutExpandContent.layoutParams
                    params.height = 0
                    layoutExpandContent.layoutParams = params
                }
                start()
            }
            ivExpandArrow.animate().rotation(0f).setDuration(ANIMATION_DURATION_MS).start()
        }
    }
}
