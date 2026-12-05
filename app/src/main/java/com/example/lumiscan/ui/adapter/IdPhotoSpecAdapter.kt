package com.example.lumiscan.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.IdPhotoSpec

/**
 * 证件照规格列表适配器（热门规格）
 */
class IdPhotoSpecAdapter(
    private val onSpecClick: (IdPhotoSpec) -> Unit,
    private val onTakePhotoClick: (IdPhotoSpec) -> Unit
) : RecyclerView.Adapter<IdPhotoSpecAdapter.SpecViewHolder>() {

    private val specs = mutableListOf<IdPhotoSpec>()

    fun submitList(newSpecs: List<IdPhotoSpec>) {
        specs.clear()
        specs.addAll(newSpecs)
        notifyDataSetChanged()
    }

    /**
     * 追加数据到列表末尾（用于分页加载）
     */
    fun appendList(newSpecs: List<IdPhotoSpec>) {
        val startPosition = specs.size
        specs.addAll(newSpecs)
        notifyItemRangeInserted(startPosition, newSpecs.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SpecViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_id_photo_spec, parent, false)
        return SpecViewHolder(view)
    }

    override fun onBindViewHolder(holder: SpecViewHolder, position: Int) {
        holder.bind(specs[position])
    }

    override fun getItemCount(): Int = specs.size

    inner class SpecViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val layoutPhotoArea: View = itemView.findViewById(R.id.layout_photo_area)
        private val ivPhoto: ImageView = itemView.findViewById(R.id.iv_photo)
        private val tvSpecName: TextView = itemView.findViewById(R.id.tv_spec_name)
        private val tvSpecSize: TextView = itemView.findViewById(R.id.tv_spec_size)
        private val btnTakePhoto: TextView = itemView.findViewById(R.id.btn_take_photo)

        fun bind(spec: IdPhotoSpec) {
            tvSpecName.text = spec.name
            tvSpecSize.text = spec.getSizeText()

            // 动态设置宽高比，实现瀑布流效果
            val params = layoutPhotoArea.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            val width = if (spec.widthMm > 0) spec.widthMm else 25f
            val height = if (spec.heightMm > 0) spec.heightMm else 35f
            params.dimensionRatio = "$width:$height"
            layoutPhotoArea.layoutParams = params

            // 加载规格示例图
            if (!spec.thumbnailUrl.isNullOrEmpty()) {
                Glide.with(itemView.context)
                    .load(spec.thumbnailUrl)
                    .placeholder(R.drawable.iv_sample_photo)
                    .error(R.drawable.iv_sample_photo)
                    .centerCrop()
                    .into(ivPhoto)
            } else {
                ivPhoto.setImageResource(R.drawable.iv_sample_photo)
            }

            itemView.setOnClickListener {
                onSpecClick(spec)
            }

            btnTakePhoto.setOnClickListener {
                onTakePhotoClick(spec)
            }
        }
    }
}
