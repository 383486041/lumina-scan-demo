package com.example.lumiscan.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.util.OssImageLoader
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 证件文档列表项
 */
data class CertificateItem(
    val id: String,
    val title: String,
    val thumbnailPath: String?,
    val updatedAt: Long,
    val pageCount: Int,
    val fileSize: Long,
    val isCloud: Boolean
)

/**
 * 证件文档列表适配器
 * 复用 item_document_list.xml 布局，与首页文档列表外观一致
 */
class CertificateListAdapter(
    private val onItemClick: (CertificateItem) -> Unit
) : ListAdapter<CertificateItem, CertificateListAdapter.ViewHolder>(DIFF_CALLBACK) {

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<CertificateItem>() {
            override fun areItemsTheSame(oldItem: CertificateItem, newItem: CertificateItem): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: CertificateItem, newItem: CertificateItem): Boolean {
                return oldItem == newItem
            }
        }

        private val dateFormat = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
        private const val PLACEHOLDER_RES = R.drawable.bg_document_thumbnail_placeholder
    }

    class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val ivThumbnail: ImageView = itemView.findViewById(R.id.iv_document_thumbnail)
        val tvTitle: TextView = itemView.findViewById(R.id.tv_document_title)
        val tvInfo: TextView = itemView.findViewById(R.id.tv_document_info)
        val cbSelect: CheckBox = itemView.findViewById(R.id.cb_select)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_document_list, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)

        // 隐藏选择框
        holder.cbSelect.visibility = View.GONE

        // 标题
        holder.tvTitle.text = item.title

        // 信息：日期 + 页数 + 大小
        val dateStr = dateFormat.format(Date(item.updatedAt))
        val sizeStr = formatFileSize(item.fileSize)
        holder.tvInfo.text = "${dateStr}更新  ·  ${item.pageCount}页  ·  $sizeStr"

        // 缩略图
        val thumbnail = item.thumbnailPath
        if (!thumbnail.isNullOrBlank()) {
            val isLocalFile = !thumbnail.startsWith("http") && File(thumbnail).exists()
            if (isLocalFile) {
                Glide.with(holder.itemView.context)
                    .load(File(thumbnail))
                    .centerCrop()
                    .placeholder(PLACEHOLDER_RES)
                    .error(PLACEHOLDER_RES)
                    .into(holder.ivThumbnail)
            } else {
                OssImageLoader.load(
                    context = holder.itemView.context,
                    imageUrl = thumbnail,
                    imageView = holder.ivThumbnail,
                    placeholder = PLACEHOLDER_RES
                )
            }
        } else {
            holder.ivThumbnail.setImageResource(PLACEHOLDER_RES)
        }

        // 点击事件
        holder.itemView.setOnClickListener {
            onItemClick(item)
        }
    }

    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> "${bytes / 1024}KB"
            else -> String.format(Locale.getDefault(), "%.1fMB", bytes / (1024.0 * 1024.0))
        }
    }
}
