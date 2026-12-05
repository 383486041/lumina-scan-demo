package com.example.lumiscan.ui.adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.domain.model.Folder

/**
 * 文件夹列表适配器
 */
class FolderAdapter(
    private val onFolderClick: (Folder) -> Unit,
    private val onFolderLongClick: (Folder) -> Unit,
    private val onSelectionChanged: (Int) -> Unit
) : RecyclerView.Adapter<FolderAdapter.FolderViewHolder>() {

    private val folders = mutableListOf<Folder>()
    private val selectedFolderIds = HashSet<String>()

    fun submitList(newFolders: List<Folder>) {
        folders.clear()
        folders.addAll(newFolders)
        notifyDataSetChanged()
    }

    fun toggleSelection(folder: Folder) {
        if (selectedFolderIds.contains(folder.id)) {
            selectedFolderIds.remove(folder.id)
        } else {
            selectedFolderIds.add(folder.id)
        }
        notifyDataSetChanged()
        onSelectionChanged(selectedFolderIds.size)
    }

    fun clearSelection() {
        selectedFolderIds.clear()
        notifyDataSetChanged()
        onSelectionChanged(0)
    }

    fun getSelectedFolders(): List<Folder> {
        return folders.filter { selectedFolderIds.contains(it.id) }
    }

    fun isSelectionMode(): Boolean {
        return selectedFolderIds.isNotEmpty()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_folder, parent, false)
        return FolderViewHolder(view)
    }

    override fun onBindViewHolder(holder: FolderViewHolder, position: Int) {
        holder.bind(folders[position])
    }

    override fun getItemCount(): Int = folders.size

    inner class FolderViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivDot: ImageView = itemView.findViewById(R.id.iv_dot)
        private val ivFolderIcon: ImageView = itemView.findViewById(R.id.iv_folder_icon)
        private val tvFolderName: TextView = itemView.findViewById(R.id.tv_folder_name)
        private val tvDocumentCount: TextView = itemView.findViewById(R.id.tv_document_count)
        private val ivSelectCircle: ImageView = itemView.findViewById(R.id.iv_select_circle)

        fun bind(folder: Folder) {
            tvFolderName.text = folder.name
            tvDocumentCount.text = "${folder.documentCount}个文档"

            // 解析颜色字符串并设置圆点颜色
            try {
                val color = Color.parseColor(folder.color)
                ivDot.setColorFilter(color)
            } catch (e: Exception) {
                // 解析失败使用默认灰色
                ivDot.setColorFilter(Color.parseColor("#666666"))
            }

            // 处理选中状态
            if (selectedFolderIds.contains(folder.id)) {
                ivSelectCircle.setImageResource(R.drawable.ic_check_circle)
                ivSelectCircle.setColorFilter(Color.parseColor("#2196F3")) // 选中蓝色
            } else {
                ivSelectCircle.setImageResource(R.drawable.ic_radio_button_unchecked)
                ivSelectCircle.setColorFilter(Color.parseColor("#CCCCCC")) // 未选中灰色
            }

            // 点击选择圈
            ivSelectCircle.setOnClickListener {
                toggleSelection(folder)
            }

            itemView.setOnClickListener {
                if (isSelectionMode()) {
                    toggleSelection(folder)
                } else {
                    onFolderClick(folder)
                }
            }

            itemView.setOnLongClickListener {
                if (!isSelectionMode()) {
                    toggleSelection(folder)
                } else {
                    onFolderLongClick(folder)
                }
                true
            }
        }
    }
}

