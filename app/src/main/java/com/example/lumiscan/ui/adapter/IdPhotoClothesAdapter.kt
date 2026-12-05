package com.example.lumiscan.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.IdPhotoClothes

/**
 * 换装模板列表适配器
 */
class IdPhotoClothesAdapter(
    private val onClothesClick: (IdPhotoClothes) -> Unit
) : RecyclerView.Adapter<IdPhotoClothesAdapter.ClothesViewHolder>() {

    private val clothesList = mutableListOf<IdPhotoClothes>()
    private var selectedId: Int? = null

    fun submitList(newList: List<IdPhotoClothes>) {
        clothesList.clear()
        clothesList.addAll(newList)
        notifyDataSetChanged()
    }

    fun setSelectedId(id: Int?) {
        val oldSelectedPosition = clothesList.indexOfFirst { it.id == selectedId }
        val newSelectedPosition = clothesList.indexOfFirst { it.id == id }

        selectedId = id

        if (oldSelectedPosition >= 0) {
            notifyItemChanged(oldSelectedPosition)
        }
        if (newSelectedPosition >= 0) {
            notifyItemChanged(newSelectedPosition)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ClothesViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_id_photo_clothes, parent, false)
        return ClothesViewHolder(view)
    }

    override fun onBindViewHolder(holder: ClothesViewHolder, position: Int) {
        holder.bind(clothesList[position])
    }

    override fun getItemCount(): Int = clothesList.size

    inner class ClothesViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivClothes: ImageView = itemView.findViewById(R.id.iv_clothes)
        private val tvClothesName: TextView = itemView.findViewById(R.id.tv_clothes_name)
        private val ivVipBadge: ImageView = itemView.findViewById(R.id.iv_vip_badge)
        private val viewSelected: View = itemView.findViewById(R.id.view_selected)

        fun bind(clothes: IdPhotoClothes) {
            tvClothesName.text = clothes.name

            // "不换装"虚拟项使用特殊图标
            if (clothes.id == -1) {
                ivClothes.setImageResource(R.drawable.ic_no_clothes)
                ivClothes.scaleType = ImageView.ScaleType.CENTER
                ivClothes.setBackgroundResource(R.drawable.bg_gray_rounded)
            } else {
                ivClothes.scaleType = ImageView.ScaleType.CENTER_CROP
                val thumbnailUrl = clothes.thumbnailUrl ?: clothes.templateUrl
                Glide.with(itemView.context)
                    .load(thumbnailUrl)
                    .placeholder(R.drawable.bg_gray_rounded)
                    .error(R.drawable.bg_gray_rounded)
                    .centerCrop()
                    .into(ivClothes)
            }

            // VIP badge - 不显示皇冠
            ivVipBadge.visibility = View.GONE

            // Selected state
            val isSelected = clothes.id == selectedId
            viewSelected.visibility = if (isSelected) View.VISIBLE else View.GONE
            tvClothesName.setTextColor(
                itemView.context.getColor(
                    if (isSelected) R.color.colorPrimary else R.color.text_secondary
                )
            )

            itemView.setOnClickListener {
                onClothesClick(clothes)
            }
        }
    }
}
