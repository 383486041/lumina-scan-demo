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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * 文档选择适配器
 */
class DocumentSelectAdapter(
    private val onSelectionChanged: (Document?) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val VIEW_TYPE_LIST = 0
        private const val VIEW_TYPE_GRID = 1

        // 签名URL缓存（全局共享）
        private val signedUrlCache = LruCache<String, String>(200)
    }

    private val documents = mutableListOf<Document>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var isGridMode = false
    private var selectedDocumentId: String? = null
    private var onItemClickListener: ((Document) -> Unit)? = null

    /**
     * 设置点击监听器（用于打开文档）
     */
    fun setOnItemClickListener(listener: (Document) -> Unit) {
        onItemClickListener = listener
    }

    fun setGridMode(gridMode: Boolean) {
        if (isGridMode != gridMode) {
            isGridMode = gridMode
            notifyDataSetChanged()
        }
    }

    fun submitList(newDocuments: List<Document>) {
        documents.clear()
        documents.addAll(newDocuments)
        // 维持已选项，若不存在则清空选择
        if (selectedDocumentId != null && documents.none { it.id == selectedDocumentId }) {
            selectedDocumentId = null
            onSelectionChanged.invoke(null)
        }
        notifyDataSetChanged()
    }

    fun getSelectedDocument(): Document? {
        val id = selectedDocumentId ?: return null
        return documents.firstOrNull { it.id == id }
    }

    override fun getItemViewType(position: Int): Int {
        return if (isGridMode) VIEW_TYPE_GRID else VIEW_TYPE_LIST
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return if (viewType == VIEW_TYPE_GRID) {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_document_grid, parent, false)
            GridViewHolder(view)
        } else {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_document_select, parent, false)
            ListViewHolder(view)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val document = documents[position]
        when (holder) {
            is ListViewHolder -> holder.bind(document)
            is GridViewHolder -> holder.bind(document)
        }
    }

    override fun getItemCount(): Int = documents.size

    private fun getImagePlaceholderRes(): Int = R.drawable.bg_document_thumbnail_placeholder

    private fun applyIconThumbnail(imageView: ImageView, resId: Int, backgroundColor: Int? = null) {
        imageView.setImageResource(resId)
        imageView.scaleType = ImageView.ScaleType.CENTER_INSIDE
        imageView.scaleX = 1.08f
        imageView.scaleY = 1.08f
        imageView.setBackgroundColor(backgroundColor ?: android.graphics.Color.TRANSPARENT)
    }

    private fun resetThumbnailScale(imageView: ImageView) {
        imageView.scaleX = 1f
        imageView.scaleY = 1f
        imageView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }

    inner class ListViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivDocumentThumbnail: ImageView = itemView.findViewById(R.id.iv_document_thumbnail)
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_document_title)
        private val tvInfo: TextView = itemView.findViewById(R.id.tv_document_info)
        private val cbSelect: CheckBox = itemView.findViewById(R.id.cb_select)

        fun bind(document: Document) {
            tvTitle.text = document.title
            tvInfo.text = formatDate(document.updatedAt)

            // 加载缩略图 - 根据 docType 显示对应图标
            resetThumbnailScale(ivDocumentThumbnail)
            when (document.docType) {
                "word" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.word_list_icon, 0xFFEAF3FF.toInt())
                }
                "excel" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.excel_list_icon, 0xFFE8F7F2.toInt())
                }
                "pdf" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.pdf_list_icon, 0xFFFFECEC.toInt())
                }
                "text" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.text_list_icon, 0xFFFFF4E3.toInt())
                }
                "scan_ppt" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.ic_doc_type_ppt, 0xFFFCE4DE.toInt())
                }
                "scan_whiteboard" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.ic_doc_type_whiteboard, 0xFFE9F5FF.toInt())
                }
                "scan_handwriting" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.ic_doc_type_handwriting, 0xFFFFE7DE.toInt())
                }
                "file_other" -> {
                    if (isTxtAttachment(document)) {
                        applyIconThumbnail(ivDocumentThumbnail, R.drawable.ic_txt)
                    } else {
                        resetThumbnailScale(ivDocumentThumbnail)
                        ivDocumentThumbnail.scaleType = ImageView.ScaleType.CENTER_CROP
                        val thumbnailPath = getThumbnailPath(document)
                        if (!thumbnailPath.isNullOrBlank()) {
                            loadThumbnail(thumbnailPath, document.id)
                        } else {
                            ivDocumentThumbnail.setImageResource(getImagePlaceholderRes())
                        }
                    }
                }
                else -> {
                    resetThumbnailScale(ivDocumentThumbnail)
                    ivDocumentThumbnail.scaleType = ImageView.ScaleType.CENTER_CROP
                    val thumbnailPath = getThumbnailPath(document)
                    if (!thumbnailPath.isNullOrBlank()) {
                        loadThumbnail(thumbnailPath, document.id)
                    } else {
                        ivDocumentThumbnail.setImageResource(getImagePlaceholderRes())
                    }
                }
            }

            cbSelect.isChecked = document.id == selectedDocumentId

            // 根据选中状态设置透明度
            itemView.alpha = if (document.id == selectedDocumentId) 0.6f else 1.0f

            // 点击事件：优先调用 onItemClickListener，否则切换选择
            itemView.setOnClickListener {
                onItemClickListener?.invoke(document) ?: toggleSelection(document)
            }
            cbSelect.setOnClickListener { toggleSelection(document) }
        }

        /**
         * 加载缩略图 - 本地优先策略（带缓存）
         */
        private fun loadThumbnail(thumbnailPath: String, documentId: String) {
            val imageProvider = DocumentImageProvider.getInstance(itemView.context)
            val placeholderRes = getImagePlaceholderRes()

            // 检查是否为本地路径
            if (!thumbnailPath.startsWith("http", ignoreCase = true)) {
                val file = File(thumbnailPath)
                if (file.exists() && file.length() > 0) {
                    Glide.with(itemView.context)
                        .load(file)
                        .placeholder(placeholderRes)
                        .error(placeholderRes)
                        .signature(ObjectKey(file.lastModified()))
                        .centerCrop()
                        .into(ivDocumentThumbnail)
                } else {
                    ivDocumentThumbnail.setImageResource(placeholderRes)
                }
                return
            }

            // 远程URL：尝试获取本地缓存
            val localPath = imageProvider.getLocalPathOrNull(thumbnailPath, documentId)
            if (localPath != null) {
                val file = File(localPath)
                Glide.with(itemView.context)
                    .load(file)
                    .placeholder(placeholderRes)
                    .error(placeholderRes)
                    .signature(ObjectKey(file.lastModified()))
                    .centerCrop()
                    .into(ivDocumentThumbnail)
                return
            }

            // 检查签名URL缓存
            val cachedSignedUrl = signedUrlCache.get(thumbnailPath)
            if (cachedSignedUrl != null) {
                Glide.with(itemView.context)
                    .load(cachedSignedUrl)
                    .placeholder(placeholderRes)
                    .error(placeholderRes)
                    .centerCrop()
                    .into(ivDocumentThumbnail)
                return
            }

            // 无缓存，先显示占位图，然后签名后加载远程URL
            ivDocumentThumbnail.setImageResource(placeholderRes)

            scope.launch {
                try {
                    val ossManager = OSSManager.getInstance(itemView.context)
                    val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(thumbnailPath)

                    // 存入缓存
                    signedUrlCache.put(thumbnailPath, signedUrl)

                    if (itemView.isAttachedToWindow) {
                        Glide.with(itemView.context)
                            .load(signedUrl)
                            .placeholder(placeholderRes)
                            .error(placeholderRes)
                            .centerCrop()
                            .into(ivDocumentThumbnail)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("DocumentSelectAdapter", "签名缩略图URL失败: ${e.message}")
                }
            }
        }

        private fun formatDate(timestamp: Long): String {
            val sdf = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
            return sdf.format(Date(timestamp))
        }
    }

    inner class GridViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivDocumentThumbnail: ImageView = itemView.findViewById(R.id.iv_document_thumbnail)
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_document_title)
        private val tvTime: TextView = itemView.findViewById(R.id.tv_document_time)
        private val tvPageCount: TextView? = itemView.findViewById(R.id.tv_page_count)
        private val cbSelect: CheckBox = itemView.findViewById(R.id.cb_select)

        fun bind(document: Document) {
            tvTitle.text = document.title
            tvTime.text = formatDate(document.updatedAt)
            tvPageCount?.visibility = View.GONE
            cbSelect.isChecked = document.id == selectedDocumentId

            // 根据选中状态设置透明度
            itemView.alpha = if (document.id == selectedDocumentId) 0.6f else 1.0f

            // 加载缩略图 - 根据 docType 显示对应图标
            resetThumbnailScale(ivDocumentThumbnail)
            when (document.docType) {
                "word" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.word_list_icon, 0xFFEAF3FF.toInt())
                }
                "excel" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.excel_list_icon, 0xFFE8F7F2.toInt())
                }
                "pdf" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.pdf_list_icon, 0xFFFFECEC.toInt())
                }
                "text" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.text_list_icon, 0xFFFFF4E3.toInt())
                }
                "scan_ppt" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.ic_doc_type_ppt, 0xFFFCE4DE.toInt())
                }
                "scan_whiteboard" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.ic_doc_type_whiteboard, 0xFFE9F5FF.toInt())
                }
                "scan_handwriting" -> {
                    applyIconThumbnail(ivDocumentThumbnail, R.mipmap.ic_doc_type_handwriting, 0xFFFFE7DE.toInt())
                }
                "file_other" -> {
                    if (isTxtAttachment(document)) {
                        applyIconThumbnail(ivDocumentThumbnail, R.drawable.ic_txt)
                    } else {
                        resetThumbnailScale(ivDocumentThumbnail)
                        ivDocumentThumbnail.scaleType = ImageView.ScaleType.CENTER_CROP
                        val thumbnailPath = getThumbnailPath(document)
                        if (!thumbnailPath.isNullOrBlank()) {
                            loadThumbnail(thumbnailPath, document.id)
                        } else {
                            ivDocumentThumbnail.setImageResource(getImagePlaceholderRes())
                        }
                    }
                }
                else -> {
                    resetThumbnailScale(ivDocumentThumbnail)
                    ivDocumentThumbnail.scaleType = ImageView.ScaleType.CENTER_CROP
                    val thumbnailPath = getThumbnailPath(document)
                    if (!thumbnailPath.isNullOrBlank()) {
                        loadThumbnail(thumbnailPath, document.id)
                    } else {
                        ivDocumentThumbnail.setImageResource(getImagePlaceholderRes())
                    }
                }
            }

            // 点击事件：优先调用 onItemClickListener，否则切换选择
            itemView.setOnClickListener {
                onItemClickListener?.invoke(document) ?: toggleSelection(document)
            }
            cbSelect.setOnClickListener { toggleSelection(document) }
        }

        /**
         * 加载缩略图 - 本地优先策略（带缓存）
         */
        private fun loadThumbnail(thumbnailPath: String, documentId: String) {
            val imageProvider = DocumentImageProvider.getInstance(itemView.context)
            val placeholderRes = getImagePlaceholderRes()

            // 检查是否为本地路径
            if (!thumbnailPath.startsWith("http", ignoreCase = true)) {
                val file = File(thumbnailPath)
                if (file.exists() && file.length() > 0) {
                    Glide.with(itemView.context)
                        .load(file)
                        .placeholder(placeholderRes)
                        .error(placeholderRes)
                        .signature(ObjectKey(file.lastModified()))
                        .centerCrop()
                        .into(ivDocumentThumbnail)
                } else {
                    ivDocumentThumbnail.setImageResource(placeholderRes)
                }
                return
            }

            // 远程URL：尝试获取本地缓存
            val localPath = imageProvider.getLocalPathOrNull(thumbnailPath, documentId)
            if (localPath != null) {
                val file = File(localPath)
                Glide.with(itemView.context)
                    .load(file)
                    .placeholder(placeholderRes)
                    .error(placeholderRes)
                    .signature(ObjectKey(file.lastModified()))
                    .centerCrop()
                    .into(ivDocumentThumbnail)
                return
            }

            // 检查签名URL缓存
            val cachedSignedUrl = signedUrlCache.get(thumbnailPath)
            if (cachedSignedUrl != null) {
                Glide.with(itemView.context)
                    .load(cachedSignedUrl)
                    .placeholder(placeholderRes)
                    .error(placeholderRes)
                    .centerCrop()
                    .into(ivDocumentThumbnail)
                return
            }

            // 无缓存，先显示占位图，然后签名后加载远程URL
            ivDocumentThumbnail.setImageResource(placeholderRes)

            scope.launch {
                try {
                    val ossManager = OSSManager.getInstance(itemView.context)
                    val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(thumbnailPath)

                    // 存入缓存
                    signedUrlCache.put(thumbnailPath, signedUrl)

                    if (itemView.isAttachedToWindow) {
                        Glide.with(itemView.context)
                            .load(signedUrl)
                            .placeholder(placeholderRes)
                            .error(placeholderRes)
                            .centerCrop()
                            .into(ivDocumentThumbnail)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("DocumentSelectAdapter", "签名缩略图URL失败: ${e.message}")
                }
            }
        }

        private fun formatDate(timestamp: Long): String {
            val sdf = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
            return sdf.format(Date(timestamp))
        }
    }

    private fun toggleSelection(document: Document) {
        val previousId = selectedDocumentId
        selectedDocumentId = if (document.id == selectedDocumentId) null else document.id

        if (previousId != null) {
            val previousIndex = documents.indexOfFirst { it.id == previousId }
            if (previousIndex != -1) {
                notifyItemChanged(previousIndex)
            }
        }
        val currentIndex = documents.indexOfFirst { it.id == document.id }
        if (currentIndex != -1) {
            notifyItemChanged(currentIndex)
        }

        onSelectionChanged.invoke(getSelectedDocument())
    }

    /**
     * 获取文档的缩略图路径
     * 优先使用 thumbnailUrl，其次从 pages 中获取
     */
    private fun getThumbnailPath(document: Document): String? {
        // 1. 优先使用文档级别的 thumbnailUrl
        document.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { return it }

        // 2. 从 pages 中提取第一页的缩略图
        val firstPage = document.pages.sortedBy { it.order }.firstOrNull()
        return firstPage?.thumbPath?.takeIf { it.isNotBlank() }
            ?: firstPage?.imagePath?.takeIf { it.isNotBlank() }
    }

    private fun isTxtAttachment(document: Document): Boolean {
        if (document.docType != "file_other") return false
        if (isTxtPath(document.title)) return true
        if (isTxtPath(document.attachmentUrl)) return true
        return document.pages.any { page ->
            isTxtPath(page.imagePath) || isTxtPath(page.thumbPath)
        }
    }

    private fun isTxtPath(path: String?): Boolean {
        val lower = path?.lowercase() ?: return false
        return lower.endsWith(".txt") || lower.contains(".txt?")
    }
}
