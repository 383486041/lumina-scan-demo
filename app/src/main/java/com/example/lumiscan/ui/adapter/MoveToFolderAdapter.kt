package com.example.lumiscan.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.domain.model.Folder

/**
 * 移动到文件夹弹窗适配器
 * 使用云端文件夹模型
 */
class MoveToFolderAdapter(
    private val onFolderClick: (Folder) -> Unit
) : RecyclerView.Adapter<MoveToFolderAdapter.ViewHolder>() {

    private val folders = mutableListOf<Folder>()

    fun submitList(newFolders: List<Folder>) {
        folders.clear()
        folders.addAll(newFolders)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_move_folder, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(folders[position])
    }

    override fun getItemCount(): Int = folders.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivFolderIcon: ImageView = itemView.findViewById(R.id.iv_folder_icon)
        private val tvFolderName: TextView = itemView.findViewById(R.id.tv_folder_name)
        private val tvSystemTag: TextView = itemView.findViewById(R.id.tv_system_tag)
        private val tvDescription: TextView = itemView.findViewById(R.id.tv_description)
        private val tvDocumentCount: TextView = itemView.findViewById(R.id.tv_document_count)

        fun bind(folder: Folder) {
            tvFolderName.text = folder.name
            tvDocumentCount.text = folder.documentCount.toString()

            // 使用默认文件夹图标
            ivFolderIcon.setImageResource(R.drawable.ic_folder)

            // 系统标签
            tvSystemTag.visibility = if (folder.isSystemFolder) View.VISIBLE else View.GONE

            // 隐藏描述（云端文件夹没有描述字段）
            tvDescription.visibility = View.GONE

            itemView.setOnClickListener {
                onFolderClick(folder)
            }
        }
    }
}
