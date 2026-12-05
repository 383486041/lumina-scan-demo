package com.example.lumiscan.ui.adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.cardview.widget.CardView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R

/**
 * 美妆颜色选择适配器
 */
class MakeupColorAdapter(
    private val onColorClick: (ColorItem) -> Unit
) : ListAdapter<MakeupColorAdapter.ColorItem, MakeupColorAdapter.ViewHolder>(DiffCallback()) {

    private var selectedColor: Int? = null

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_makeup_color, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(item, item.color == selectedColor)
    }

    fun setSelectedColor(color: Int?) {
        val oldSelected = selectedColor
        selectedColor = color

        currentList.forEachIndexed { index, item ->
            if (item.color == oldSelected || item.color == color) {
                notifyItemChanged(index)
            }
        }
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val viewBorder: View = itemView.findViewById(R.id.view_border)
        private val cardColor: CardView = itemView.findViewById(R.id.card_color)
        private val viewColor: View = itemView.findViewById(R.id.view_color)
        private val ivPreview: ImageView = itemView.findViewById(R.id.iv_preview)
        private val ivCheck: ImageView = itemView.findViewById(R.id.iv_check)

        fun bind(item: ColorItem, isSelected: Boolean) {
            if (item.imageRes != 0) {
                // 显示效果预览图（如眼影）
                viewColor.visibility = View.GONE
                ivPreview.visibility = View.VISIBLE
                ivPreview.setImageResource(item.imageRes)
            } else {
                // 显示纯色卡片
                viewColor.visibility = View.VISIBLE
                ivPreview.visibility = View.GONE
                viewColor.setBackgroundColor(item.color)
            }

            // 根据颜色深浅设置对勾颜色
            val isLightColor = isLightColor(item.color)
            ivCheck.setColorFilter(if (isLightColor) Color.parseColor("#333333") else Color.WHITE)

            // 设置选中状态
            if (isSelected) {
                viewBorder.visibility = View.VISIBLE
                ivCheck.visibility = View.VISIBLE
            } else {
                viewBorder.visibility = View.GONE
                ivCheck.visibility = View.GONE
            }

            itemView.setOnClickListener {
                onColorClick(item)
            }
        }

        private fun isLightColor(color: Int): Boolean {
            val red = Color.red(color)
            val green = Color.green(color)
            val blue = Color.blue(color)
            val luminance = (0.299 * red + 0.587 * green + 0.114 * blue) / 255
            return luminance > 0.6
        }
    }

    /**
     * 颜色项数据类
     */
    data class ColorItem(
        val name: String,
        val color: Int,
        val imageRes: Int = 0
    )

    private class DiffCallback : DiffUtil.ItemCallback<ColorItem>() {
        override fun areItemsTheSame(oldItem: ColorItem, newItem: ColorItem): Boolean {
            return oldItem.color == newItem.color
        }

        override fun areContentsTheSame(oldItem: ColorItem, newItem: ColorItem): Boolean {
            return oldItem == newItem
        }
    }
}
