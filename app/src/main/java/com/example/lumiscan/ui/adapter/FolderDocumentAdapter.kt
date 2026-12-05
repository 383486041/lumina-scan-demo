package com.example.lumiscan.ui.adapter

import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.signature.ObjectKey
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.DocumentImageProvider
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件夹内文档列表项数据
 */
data class FolderDocumentItem(
    val document: Document,
    var isSelected: Boolean = false
)

/**
 * 文件夹内文档列表适配器
 */
class FolderDocumentAdapter(
    private val onDocumentClick: (Document) -> Unit
) : RecyclerView.Adapter<FolderDocumentAdapter.ViewHolder>() {

    companion object {
        // 签名URL缓存（全局共享，跨页面保持）
        // 缓存最多200个签名URL，避免重复签名请求
        private val signedUrlCache = LruCache<String, String>(200)

        /**
         * 清除签名URL缓存
         */
        fun clearSignedUrlCache() {
            signedUrlCache.evictAll()
        }
    }

    private val items = mutableListOf<FolderDocumentItem>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var onSelectChangeListener: ((FolderDocumentItem, Int, Boolean) -> Unit)? = null

    fun submitList(newDocuments: List<Document>) {
        items.clear()
        items.addAll(newDocuments.map { FolderDocumentItem(it) })
        notifyDataSetChanged()
    }

    fun setOnSelectChangeListener(listener: (FolderDocumentItem, Int, Boolean) -> Unit) {
        onSelectChangeListener = listener
    }

    /**
     * 获取所有选中的文档
     */
    fun getSelectedDocuments(): List<Document> {
        return items.filter { it.isSelected }.map { it.document }
    }

    /**
     * 获取选中的文档数量
     */
    fun getSelectedCount(): Int {
        return items.count { it.isSelected }
    }

    /**
     * 清除所有选中状态
     */
    fun clearSelection() {
        items.forEach { it.isSelected = false }
        notifyDataSetChanged()
    }

    /**
     * 全选或取消全选
     */
    fun selectAll(isSelected: Boolean) {
        items.forEach { it.isSelected = isSelected }
        notifyDataSetChanged()
    }

    /**
     * 获取所有数据项
     */
    fun getItems(): List<FolderDocumentItem> {
        return items.toList()
    }

    /**
     * 根据文档ID移除指定的文档
     */
    fun removeDocumentsByIds(documentIds: List<String>) {
        if (documentIds.isEmpty()) return
        items.removeAll { item -> documentIds.contains(item.document.id) }
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_folder_document, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position], position)
    }

    override fun getItemCount(): Int = items.size

    /**
     * 获取图片文档占位图资源ID（与主页保持一致）
     */
    private fun getImagePlaceholderRes(): Int = R.drawable.bg_document_thumbnail_placeholder

    private fun applyIconThumbnail(imageView: ImageView, resId: Int) {
        imageView.setImageResource(resId)
        imageView.scaleType = ImageView.ScaleType.CENTER_INSIDE
        imageView.scaleX = 1.08f
        imageView.scaleY = 1.08f
    }

    private fun resetThumbnailScale(imageView: ImageView) {
        imageView.scaleX = 1f
        imageView.scaleY = 1f
        imageView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivThumbnail: ImageView = itemView.findViewById(R.id.iv_thumbnail)
        private val ivDocType: ImageView = itemView.findViewById(R.id.iv_doc_type)
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_title)
        private val tvInfo: TextView = itemView.findViewById(R.id.tv_info)
        private val cbSelect: CheckBox = itemView.findViewById(R.id.cb_select)

        fun bind(item: FolderDocumentItem, position: Int) {
            val document = item.document
            tvTitle.text = document.title

            // 格式化日期和页数信息
            val dateStr = formatDate(document.updatedAt)
            val pageInfo = "${document.pageCount}页"
            tvInfo.text = "$dateStr · $pageInfo"

            // 设置选中状态
            cbSelect.isChecked = item.isSelected

            // 根据选中状态设置透明度
            if (item.isSelected) {
                itemView.alpha = 0.6f
            } else {
                itemView.alpha = 1.0f
            }

            // 加载缩略图 - Word/Excel/PDF/Text类型显示专用图标
            resetThumbnailScale(ivThumbnail)
            when (document.docType) {
                "word" -> {
                    ivThumbnail.setBackgroundColor(0xFFEAF3FF.toInt())
                    applyIconThumbnail(ivThumbnail, R.mipmap.word_list_icon)
                }
                "excel" -> {
                    ivThumbnail.setBackgroundColor(0xFFE8F7F2.toInt())
                    applyIconThumbnail(ivThumbnail, R.mipmap.excel_list_icon)
                }
                "pdf" -> {
                    ivThumbnail.setBackgroundColor(0xFFFFECEC.toInt())
                    applyIconThumbnail(ivThumbnail, R.mipmap.pdf_list_icon)
                }
                "text" -> {
                    ivThumbnail.setBackgroundColor(0xFFFFF4E3.toInt())
                    applyIconThumbnail(ivThumbnail, R.mipmap.text_list_icon)
                }
                else -> {
                    resetThumbnailScale(ivThumbnail)
                    ivThumbnail.scaleType = ImageView.ScaleType.CENTER_CROP
                    // 优先使用 thumbnailUrl，其次从 pages 中提取
                    val thumbnailPath = document.thumbnailUrl?.takeIf { it.isNotBlank() }
                        ?: document.pages.firstOrNull()?.let { page ->
                            page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                        }

                    if (!thumbnailPath.isNullOrBlank()) {
                        loadThumbnail(thumbnailPath, document.id)
                    } else {
                        ivThumbnail.setImageResource(getImagePlaceholderRes())
                    }
                }
            }

            // 设置文档类型图标
            when (document.documentType) {
                DocumentType.ID_CARD -> {
                    ivDocType.setImageResource(R.drawable.cert_scan_icon)
                    ivDocType.visibility = View.VISIBLE
                }
                DocumentType.TEXT_EXTRACT -> {
                    ivDocType.setImageResource(R.drawable.extract_words_icon)
                    ivDocType.visibility = View.VISIBLE
                }
                DocumentType.PPT_SCAN -> {
                    ivDocType.setImageResource(R.mipmap.ic_doc_type_ppt)
                    ivDocType.visibility = View.VISIBLE
                }
                DocumentType.WHITEBOARD_SCAN -> {
                    ivDocType.setImageResource(R.mipmap.ic_doc_type_whiteboard)
                    ivDocType.visibility = View.VISIBLE
                }
                DocumentType.HANDWRITING_SCAN -> {
                    ivDocType.setImageResource(R.mipmap.ic_doc_type_handwriting)
                    ivDocType.visibility = View.VISIBLE
                }
                DocumentType.NORMAL, DocumentType.WATERMARK_REMOVE, DocumentType.HANDWRITING_REMOVAL -> {
                    ivDocType.visibility = View.GONE
                }
            }

            // 整个item点击事件
            itemView.setOnClickListener {
                onDocumentClick(document)
            }

            // 选择框点击事件
            cbSelect.setOnClickListener {
                val isChecked = cbSelect.isChecked
                item.isSelected = isChecked
                onSelectChangeListener?.invoke(item, position, isChecked)

                // 更新透明度
                if (isChecked) {
                    itemView.alpha = 0.6f
                } else {
                    itemView.alpha = 1.0f
                }
            }
        }

        private fun formatDate(timestamp: Long): String {
            val sdf = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
            return sdf.format(Date(timestamp))
        }

        /**
         * 加载缩略图 - 本地优先策略（带缓存）
         * 1. 本地路径且文件存在：直接加载
         * 2. 远程URL：尝试获取本地缓存，无缓存则签名后加载远程
         */
        private fun loadThumbnail(thumbnailPath: String, documentId: String) {
            val imageProvider = DocumentImageProvider.getInstance(itemView.context)
            val placeholderRes = getImagePlaceholderRes()

            // 检查是否为本地路径
            if (!thumbnailPath.startsWith("http", ignoreCase = true)) {
                val file = File(thumbnailPath)
                if (file.exists() && file.length() > 0) {
                    // 本地文件存在，直接加载
                    Glide.with(itemView.context)
                        .load(file)
                        .placeholder(placeholderRes)
                        .error(placeholderRes)
                        .signature(ObjectKey(file.lastModified()))
                        .centerCrop()
                        .into(ivThumbnail)
                } else {
                    ivThumbnail.setImageResource(placeholderRes)
                }
                return
            }

            // 远程URL：尝试获取本地缓存
            val localPath = imageProvider.getLocalPathOrNull(thumbnailPath, documentId)
            if (localPath != null) {
                // 有本地缓存，加载本地文件
                val file = File(localPath)
                Glide.with(itemView.context)
                    .load(file)
                    .placeholder(placeholderRes)
                    .error(placeholderRes)
                    .signature(ObjectKey(file.lastModified()))
                    .centerCrop()
                    .into(ivThumbnail)
                return
            }

            // 检查签名URL缓存
            val cachedSignedUrl = signedUrlCache.get(thumbnailPath)
            if (cachedSignedUrl != null) {
                // 有缓存的签名URL，直接加载
                Glide.with(itemView.context)
                    .load(cachedSignedUrl)
                    .placeholder(placeholderRes)
                    .error(placeholderRes)
                    .centerCrop()
                    .into(ivThumbnail)
                return
            }

            // 无缓存，先显示占位图，然后签名后加载远程URL
            ivThumbnail.setImageResource(placeholderRes)

            // 在协程中签名并加载
            scope.launch {
                try {
                    val ossManager = OSSManager.getInstance(itemView.context)
                    val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(thumbnailPath)

                    // 存入缓存
                    signedUrlCache.put(thumbnailPath, signedUrl)

                    // 回到主线程加载图片
                    if (itemView.isAttachedToWindow) {
                        Glide.with(itemView.context)
                            .load(signedUrl)
                            .placeholder(placeholderRes)
                            .error(placeholderRes)
                            .centerCrop()
                            .into(ivThumbnail)
                    }
                } catch (e: Exception) {
                    // 签名失败，保持占位图
                    android.util.Log.e("FolderDocumentAdapter", "签名缩略图URL失败: ${e.message}")
                }
            }
        }
    }
}
