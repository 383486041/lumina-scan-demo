package com.example.lumiscan.ui.adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.IdPhotoSpec

/**
 * 证件照规格简单列表适配器
 * 用于编辑页的规格选择
 */
class IdPhotoSpecSimpleAdapter(
    private val onSpecClick: (IdPhotoSpec) -> Unit
) : RecyclerView.Adapter<IdPhotoSpecSimpleAdapter.SpecViewHolder>() {

    private val specs = mutableListOf<IdPhotoSpec>()
    private var selectedId: Int? = null

    private val selectedColor = Color.parseColor("#1E90FF")
    private val normalColor = Color.parseColor("#333333")
    private val subTextColor = Color.parseColor("#999999")

    fun submitList(newSpecs: List<IdPhotoSpec>) {
        specs.clear()
        specs.addAll(newSpecs)
        notifyDataSetChanged()
    }

    fun setSelectedId(id: Int?) {
        val oldSelectedPosition = specs.indexOfFirst { it.id == selectedId }
        val newSelectedPosition = specs.indexOfFirst { it.id == id }

        selectedId = id

        if (oldSelectedPosition >= 0) {
            notifyItemChanged(oldSelectedPosition)
        }
        if (newSelectedPosition >= 0 && newSelectedPosition != oldSelectedPosition) {
            notifyItemChanged(newSelectedPosition)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SpecViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_id_photo_spec_simple, parent, false)
        return SpecViewHolder(view)
    }

    override fun onBindViewHolder(holder: SpecViewHolder, position: Int) {
        holder.bind(specs[position])
    }

    override fun getItemCount(): Int = specs.size

    inner class SpecViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val layoutItem: LinearLayout = itemView.findViewById(R.id.layout_spec_item)
        private val tvSpecName: TextView = itemView.findViewById(R.id.tv_spec_name)
        private val tvSpecSize: TextView = itemView.findViewById(R.id.tv_spec_size)
        private val ivCheck: ImageView = itemView.findViewById(R.id.iv_check)

        fun bind(spec: IdPhotoSpec) {
            tvSpecName.text = spec.name
            tvSpecSize.text = "${spec.widthMm.toInt()}x${spec.heightMm.toInt()}mm"

            val isSelected = spec.id == selectedId

            // Update UI based on selection state
            if (isSelected) {
                layoutItem.setBackgroundResource(R.drawable.bg_blue_outline_solid_alpha)
                tvSpecName.setTextColor(selectedColor)
                tvSpecSize.setTextColor(selectedColor)
            } else {
                layoutItem.setBackgroundResource(R.drawable.bg_gray_rounded)
                tvSpecName.setTextColor(normalColor)
                tvSpecSize.setTextColor(subTextColor)
            }

            itemView.setOnClickListener {
                onSpecClick(spec)
            }
        }
    }
}
