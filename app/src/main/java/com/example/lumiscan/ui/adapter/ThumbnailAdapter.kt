package com.example.lumiscan.ui.adapter

import android.content.Context
import android.graphics.Color
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.signature.ObjectKey
import com.example.lumiscan.R
import com.example.lumiscan.databinding.ItemThumbnailBinding

class ThumbnailAdapter(
    private val onThumbnailClick: (Int, String) -> Unit
) : RecyclerView.Adapter<ThumbnailAdapter.ThumbnailViewHolder>() {

    companion object {
        private const val TAG = "ThumbnailAdapter"
    }

    private fun Context.dpToPx(value: Float): Int {
        val density = resources.displayMetrics.density
        return (value * density + 0.5f).toInt()
    }

    private var items: List<String> = emptyList()
    private var selectedIndex: Int = 0

    // 编辑过的图片索引，需要跳过缓存
    private var editedIndices: Set<Int> = emptySet()

    // 正在加载（增强处理中）的图片索引
    private var loadingIndices: Set<Int> = emptySet()

    // Glide 请求选项，统一配置
    private val glideOptions = RequestOptions()
        .diskCacheStrategy(DiskCacheStrategy.ALL)
        .centerCrop()
        .placeholder(R.drawable.bg_image_placeholder)
        .error(R.drawable.bg_image_placeholder)

    // 跳过缓存的选项
    private val skipCacheOptions = RequestOptions()
        .diskCacheStrategy(DiskCacheStrategy.NONE)
        .skipMemoryCache(true)
        .centerCrop()
        .placeholder(R.drawable.bg_image_placeholder)
        .error(R.drawable.bg_image_placeholder)

    fun submitList(newItems: List<String>) {
        Log.d(TAG, "submitList: 收到 ${newItems.size} 张图片")
        newItems.forEachIndexed { index, url ->
            val isSigned = url.contains("Signature", ignoreCase = true) || url.contains("OSSAccessKeyId", ignoreCase = true)
            val isLocal = !url.startsWith("http", ignoreCase = true)
            Log.d(TAG, "submitList[$index]: isLocal=$isLocal, isSigned=$isSigned, url=${url.take(80)}...")
        }
        items = newItems
        notifyDataSetChanged()
    }

    fun setSelectedIndex(index: Int) {
        val oldIndex = selectedIndex
        selectedIndex = index
        notifyItemChanged(oldIndex)
        notifyItemChanged(selectedIndex)
    }

    /**
     * 设置编辑过的图片索引，这些索引的图片会跳过缓存重新加载
     */
    fun setEditedIndices(indices: Set<Int>) {
        val oldIndices = editedIndices
        editedIndices = indices
        // 刷新新增的编辑索引
        (indices - oldIndices).forEach { index ->
            if (index in items.indices) {
                notifyItemChanged(index)
            }
        }
    }

    /**
     * 设置正在加载（增强处理中）的图片索引
     * 这些图片会显示加载指示器
     */
    fun setLoadingIndices(indices: Set<Int>) {
        loadingIndices = indices
        notifyDataSetChanged()
    }

    /**
     * 移除单个加载索引（某张图片增强完成）
     */
    fun removeLoadingIndex(index: Int) {
        loadingIndices = loadingIndices - index
        if (index in items.indices) {
            notifyItemChanged(index)
        }
    }

    /**
     * 更新单个项目的图片路径（增强完成后调用）
     * 同时标记为已编辑以跳过缓存
     */
    fun updateItem(index: Int, newPath: String) {
        if (index in items.indices) {
            items = items.toMutableList().also { it[index] = newPath }
            editedIndices = editedIndices + index  // 标记为已编辑，跳过缓存
            notifyItemChanged(index)
        }
    }

    /**
     * 更新单个项目并移除加载状态（合并操作）
     */
    fun updateItemAndRemoveLoading(index: Int, newPath: String) {
        if (index in items.indices) {
            items = items.toMutableList().also { it[index] = newPath }
            editedIndices = editedIndices + index
            loadingIndices = loadingIndices - index
            notifyItemChanged(index)
        }
    }

    /**
     * 清除所有加载状态
     */
    fun clearLoadingIndices() {
        val oldIndices = loadingIndices
        loadingIndices = emptySet()
        oldIndices.forEach { index ->
            if (index in items.indices) {
                notifyItemChanged(index)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ThumbnailViewHolder {
        val binding = ItemThumbnailBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ThumbnailViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ThumbnailViewHolder, position: Int) {
        holder.bind(items[position], position == selectedIndex)
    }

    override fun getItemCount(): Int = items.size

    inner class ThumbnailViewHolder(
        private val binding: ItemThumbnailBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(path: String, isSelected: Boolean) {
            val position = bindingAdapterPosition
            val isSigned = path.contains("Signature", ignoreCase = true) || path.contains("OSSAccessKeyId", ignoreCase = true)
            val isLocal = !path.startsWith("http", ignoreCase = true)
            val skipCache = position in editedIndices
            val isLoading = position in loadingIndices
            Log.d(TAG, "bind[$position]: isLocal=$isLocal, isSigned=$isSigned, skipCache=$skipCache, isLoading=$isLoading, url=${path.take(80)}...")

            // 编辑过的图片跳过缓存，确保显示最新内容
            val options = if (skipCache) skipCacheOptions else glideOptions
            Glide.with(binding.ivThumbnail.context)
                .load(path)
                .apply(options)
                .into(binding.ivThumbnail)

            // 显示/隐藏加载指示器
            binding.loadingOverlay.visibility = if (isLoading) View.VISIBLE else View.GONE

            // 设置选中状态边框
            if (isSelected) {
                binding.cardView.strokeColor = Color.parseColor("#2979FF")
                binding.cardView.strokeWidth = binding.root.context.dpToPx(1.5f)
            } else {
                binding.cardView.strokeColor = Color.parseColor("#CCCCCC")
                binding.cardView.strokeWidth = binding.root.context.dpToPx(1f)
            }

            binding.root.setOnClickListener {
                onThumbnailClick(bindingAdapterPosition, path)
            }
        }
    }
}
