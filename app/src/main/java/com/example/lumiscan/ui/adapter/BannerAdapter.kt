package com.example.lumiscan.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.BannerDto

/**
 * Banner 轮播图适配器（用于 ViewPager2）
 */
class BannerAdapter : RecyclerView.Adapter<BannerAdapter.BannerViewHolder>() {

    private val banners = mutableListOf<BannerDto.BannerItem>()
    private var onItemClickListener: ((BannerDto.BannerItem) -> Unit)? = null

    fun submitList(newBanners: List<BannerDto.BannerItem>) {
        banners.clear()
        banners.addAll(newBanners)
        notifyDataSetChanged()
    }

    fun setOnItemClickListener(listener: (BannerDto.BannerItem) -> Unit) {
        onItemClickListener = listener
    }

    fun getItem(position: Int): BannerDto.BannerItem? {
        return banners.getOrNull(position)
    }

    override fun getItemCount(): Int = banners.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BannerViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_banner, parent, false)
        return BannerViewHolder(view)
    }

    override fun onBindViewHolder(holder: BannerViewHolder, position: Int) {
        val banner = banners[position]
        Glide.with(holder.itemView.context)
            .load(banner.imageUrl)
            .transform(RoundedCorners(24))
            .into(holder.ivBanner)

        holder.itemView.setOnClickListener {
            onItemClickListener?.invoke(banner)
        }
    }

    class BannerViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val ivBanner: ImageView = itemView.findViewById(R.id.iv_banner)
    }
}
