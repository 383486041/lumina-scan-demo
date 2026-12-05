package com.example.lumiscan.ui.adapter

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.core.util.BitmapUtil
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 扫描页面适配器 - 用于 ViewPager2
 */
class ScanPageAdapter : RecyclerView.Adapter<ScanPageAdapter.PageViewHolder>() {

    private val imagePaths = mutableListOf<String>()
    private val bitmapCache = mutableMapOf<Int, Bitmap>()
    private val executor: ExecutorService = Executors.newFixedThreadPool(2)

    fun setImages(paths: List<String>) {
        // 清除旧的缓存
        bitmapCache.values.forEach { if (!it.isRecycled) it.recycle() }
        bitmapCache.clear()

        imagePaths.clear()
        imagePaths.addAll(paths)
        notifyDataSetChanged()
    }

    fun updateImage(position: Int, path: String) {
        if (position in 0 until imagePaths.size) {
            imagePaths[position] = path
            // 清除该位置的缓存
            bitmapCache[position]?.let { if (!it.isRecycled) it.recycle() }
            bitmapCache.remove(position)
            notifyItemChanged(position)
        }
    }

    fun removeAt(position: Int) {
        if (position in 0 until imagePaths.size) {
            imagePaths.removeAt(position)
            // 清除缓存
            bitmapCache[position]?.let { if (!it.isRecycled) it.recycle() }
            bitmapCache.remove(position)
            notifyItemRemoved(position)
            // 更新后续位置的缓存键
            val newCache = mutableMapOf<Int, Bitmap>()
            bitmapCache.forEach { (key, value) ->
                if (key > position) {
                    newCache[key - 1] = value
                } else {
                    newCache[key] = value
                }
            }
            bitmapCache.clear()
            bitmapCache.putAll(newCache)
        }
    }

    fun getImagePath(position: Int): String? {
        return if (position in 0 until imagePaths.size) imagePaths[position] else null
    }

    fun getAllPaths(): List<String> = imagePaths.toList()

    override fun getItemCount(): Int = imagePaths.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_scan_page, parent, false)
        return PageViewHolder(view)
    }

    override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
        val path = imagePaths[position]

        // 检查缓存
        val cachedBitmap = bitmapCache[position]
        if (cachedBitmap != null && !cachedBitmap.isRecycled) {
            holder.imageView.setImageBitmap(cachedBitmap)
            return
        }

        // 异步加载图片
        holder.imageView.setImageBitmap(null)
        executor.execute {
            val bitmap = BitmapUtil.loadFromFile(path, 2048, 2048)
            if (bitmap != null) {
                bitmapCache[position] = bitmap
                holder.imageView.post {
                    if (holder.bindingAdapterPosition == position) {
                        holder.imageView.setImageBitmap(bitmap)
                    }
                }
            }
        }
    }

    override fun onViewRecycled(holder: PageViewHolder) {
        super.onViewRecycled(holder)
        holder.imageView.setImageBitmap(null)
    }

    fun release() {
        executor.shutdownNow()
        bitmapCache.values.forEach { if (!it.isRecycled) it.recycle() }
        bitmapCache.clear()
    }

    class PageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val imageView: ImageView = itemView.findViewById(R.id.ivPageImage)
    }
}
