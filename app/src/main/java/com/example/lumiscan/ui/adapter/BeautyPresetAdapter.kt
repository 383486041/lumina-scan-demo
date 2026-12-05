package com.example.lumiscan.ui.adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.cardview.widget.CardView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.core.beauty.model.BeautyPreset
import com.example.lumiscan.core.beauty.processor.PresetProcessor

/**
 * 美颜预设卡片适配器
 */
class BeautyPresetAdapter(
    private val onPresetClick: (BeautyPreset) -> Unit
) : ListAdapter<PresetProcessor.PresetItem, BeautyPresetAdapter.ViewHolder>(DiffCallback()) {

    private var selectedPreset: BeautyPreset = BeautyPreset.NONE

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_beauty_preset, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(item, item.preset == selectedPreset)
    }

    fun setSelectedPreset(preset: BeautyPreset) {
        val oldSelected = selectedPreset
        selectedPreset = preset

        // 找到旧的和新的位置并更新
        currentList.forEachIndexed { index, item ->
            if (item.preset == oldSelected || item.preset == preset) {
                notifyItemChanged(index)
            }
        }
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val cardPreset: CardView = itemView.findViewById(R.id.card_preset)
        private val framePreset: FrameLayout = itemView.findViewById(R.id.frame_preset)
        private val ivPreset: ImageView = itemView.findViewById(R.id.iv_preset)
        private val tvPresetIcon: TextView = itemView.findViewById(R.id.tv_preset_icon)
        private val tvPresetName: TextView = itemView.findViewById(R.id.tv_preset_name)

        fun bind(item: PresetProcessor.PresetItem, isSelected: Boolean) {
            tvPresetName.text = item.name

            // 设置占位符图标（首字母）
            tvPresetIcon.text = item.name.firstOrNull()?.toString() ?: ""
            ivPreset.visibility = View.GONE
            tvPresetIcon.visibility = View.VISIBLE

            // 根据预设类型设置不同的背景色
            val bgColor = when (item.preset) {
                BeautyPreset.NONE -> Color.parseColor("#F5F5F5")
                BeautyPreset.NATURAL -> Color.parseColor("#FFF0E8")
                BeautyPreset.EXQUISITE -> Color.parseColor("#FFE8F0")
                BeautyPreset.VITALITY -> Color.parseColor("#FFF5E0")
                BeautyPreset.CHILDLIKE -> Color.parseColor("#F0E8FF")
            }

            // 设置选中状态
            if (isSelected) {
                framePreset.setBackgroundResource(R.drawable.bg_beauty_item_selected)
                tvPresetIcon.setTextColor(Color.WHITE)
                tvPresetName.setTextColor(Color.parseColor("#5B8DEF"))
                cardPreset.cardElevation = 4f
            } else {
                framePreset.setBackgroundColor(bgColor)
                tvPresetIcon.setTextColor(Color.parseColor("#666666"))
                tvPresetName.setTextColor(Color.parseColor("#666666"))
                cardPreset.cardElevation = 2f
            }

            itemView.setOnClickListener {
                onPresetClick(item.preset)
            }
        }
    }

    private class DiffCallback : DiffUtil.ItemCallback<PresetProcessor.PresetItem>() {
        override fun areItemsTheSame(
            oldItem: PresetProcessor.PresetItem,
            newItem: PresetProcessor.PresetItem
        ): Boolean {
            return oldItem.preset == newItem.preset
        }

        override fun areContentsTheSame(
            oldItem: PresetProcessor.PresetItem,
            newItem: PresetProcessor.PresetItem
        ): Boolean {
            return oldItem == newItem
        }
    }
}
