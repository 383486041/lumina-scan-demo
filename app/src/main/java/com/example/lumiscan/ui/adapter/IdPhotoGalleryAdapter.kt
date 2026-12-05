package com.example.lumiscan.ui.adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.IdPhoto
import com.example.lumiscan.data.remote.dto.IdPhotoSpec
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 证件夹列表适配器
 */
class IdPhotoGalleryAdapter(
    private val onItemClick: (IdPhoto) -> Unit,
    private val onItemLongClick: (IdPhoto) -> Unit,
    private val onSelectionChanged: (Int) -> Unit
) : ListAdapter<IdPhoto, IdPhotoGalleryAdapter.ViewHolder>(DiffCallback()) {

    private val selectedIds = HashSet<Int>()
    private var isSelectionMode = false
    private val payloadSelection = "payload_selection"

    // 规格ID到规格名称的映射
    private var specNameMap: Map<Int, String> = emptyMap()
    private var specMap: Map<Int, IdPhotoSpec> = emptyMap()
    private var customNameMap: Map<Int, String> = emptyMap()

    /**
     * 设置规格名称映射
     */
    fun setSpecNameMap(map: Map<Int, String>) {
        specNameMap = map
        notifyItemRangeChanged(0, itemCount)
    }

    fun setSpecMap(map: Map<Int, IdPhotoSpec>) {
        specMap = map
        notifyItemRangeChanged(0, itemCount)
    }

    fun setCustomNameMap(map: Map<Int, String>) {
        customNameMap = map
        notifyItemRangeChanged(0, itemCount)
    }

    fun setSelectionMode(enabled: Boolean) {
        if (isSelectionMode != enabled) {
            isSelectionMode = enabled
            if (!enabled) {
                selectedIds.clear()
            }
            notifyItemRangeChanged(0, itemCount, payloadSelection)
        }
    }

    fun isSelectionMode(): Boolean = isSelectionMode

    fun toggleSelection(idPhoto: IdPhoto) {
        if (selectedIds.contains(idPhoto.id)) {
            selectedIds.remove(idPhoto.id)
        } else {
            selectedIds.add(idPhoto.id)
        }
        val position = currentList.indexOfFirst { it.id == idPhoto.id }
        if (position >= 0) {
            notifyItemChanged(position, payloadSelection)
        }
        onSelectionChanged(selectedIds.size)
    }

    fun clearSelection() {
        selectedIds.clear()
        isSelectionMode = false
        notifyItemRangeChanged(0, itemCount, payloadSelection)
        onSelectionChanged(0)
    }

    fun getSelectedIds(): List<Int> = selectedIds.toList()

    fun getSelectedPhotos(): List<IdPhoto> {
        return currentList.filter { selectedIds.contains(it.id) }
    }

    fun selectAll() {
        selectedIds.clear()
        currentList.forEach { selectedIds.add(it.id) }
        notifyItemRangeChanged(0, itemCount, payloadSelection)
        onSelectionChanged(selectedIds.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_id_photo_gallery, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(payloadSelection)) {
            holder.bindSelection(getItem(position))
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val cardRoot: MaterialCardView = itemView.findViewById(R.id.card_root)
        private val ivCheck: ImageView = itemView.findViewById(R.id.iv_check)
        private val viewSelectedOverlay: View = itemView.findViewById(R.id.view_selected_overlay)
        private val tvSpecName: TextView = itemView.findViewById(R.id.tv_spec_name)
        private val tvPhotoMeta: TextView = itemView.findViewById(R.id.tv_photo_meta)
        private val tvCreateTime: TextView = itemView.findViewById(R.id.tv_create_time)

        fun bind(idPhoto: IdPhoto) {
            // 显示规格名称
            val customName = customNameMap[idPhoto.id]
            val specName = idPhoto.specId?.let { specNameMap[it] }
            tvSpecName.text = customName ?: specName ?: "证件照"

            // 只显示像素大小
            val spec = idPhoto.specId?.let { specMap[it] }
            tvPhotoMeta.text = if (spec != null) {
                "${spec.widthPx}x${spec.heightPx}px"
            } else {
                ""
            }

            // 显示时间
            val date = idPhoto.updatedAt ?: idPhoto.createdAt
            tvCreateTime.text = formatDate(date)

            bindSelection(idPhoto)

            // 点击事件
            itemView.setOnClickListener {
                if (isSelectionMode) {
                    toggleSelection(idPhoto)
                } else {
                    onItemClick(idPhoto)
                }
            }

            itemView.setOnLongClickListener {
                if (!isSelectionMode) {
                    isSelectionMode = true
                    toggleSelection(idPhoto)
                } else {
                    onItemLongClick(idPhoto)
                }
                true
            }
        }

        fun bindSelection(idPhoto: IdPhoto) {
            val isSelected = selectedIds.contains(idPhoto.id)
            ivCheck.visibility = if (isSelectionMode) View.VISIBLE else View.GONE
            viewSelectedOverlay.visibility = if (isSelected) View.VISIBLE else View.GONE
            if (isSelected) {
                cardRoot.strokeWidth = dp(2)
                cardRoot.strokeColor = Color.parseColor("#3F7CFF")
                ivCheck.setImageResource(R.drawable.ic_check_circle)
            } else {
                cardRoot.strokeWidth = dp(1)
                cardRoot.strokeColor = Color.parseColor("#E9EDF3")
                ivCheck.setImageResource(R.drawable.ic_radio_button_unchecked)
            }
        }

        private fun dp(value: Int): Int {
            val density = itemView.resources.displayMetrics.density
            return (value * density + 0.5f).toInt()
        }

        private fun formatDate(dateString: String?): String {
            if (dateString.isNullOrEmpty()) return ""
            return try {
                // 假设服务端返回 ISO 8601 格式
                val inputFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault())
                val outputFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                val date = inputFormat.parse(dateString)
                date?.let { outputFormat.format(it) } ?: dateString.take(10)
            } catch (e: Exception) {
                dateString.take(10)
            }
        }
    }

    class DiffCallback : DiffUtil.ItemCallback<IdPhoto>() {
        override fun areItemsTheSame(oldItem: IdPhoto, newItem: IdPhoto): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: IdPhoto, newItem: IdPhoto): Boolean {
            return oldItem == newItem
        }
    }
}
