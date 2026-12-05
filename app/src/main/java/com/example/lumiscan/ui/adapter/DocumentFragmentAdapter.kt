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
import com.example.lumiscan.ui.fragment.DocumentItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * 文档Fragment的列表适配器
 */
class DocumentFragmentAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val VIEW_TYPE_LIST = 0
        private const val VIEW_TYPE_GRID = 1
        private val ZERO_SIZE_REGEX = Regex("^0+(\\.0+)?(B|KB|MB|GB)$")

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

    private val documents = mutableListOf<DocumentItem>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var onItemClickListener: ((DocumentItem, Int) -> Unit)? = null
    private var onSelectChangeListener: ((DocumentItem, Int, Boolean) -> Unit)? = null
    private var isGridMode = false

    fun setGridMode(gridMode: Boolean) {
        if (isGridMode != gridMode) {
            isGridMode = gridMode
            notifyDataSetChanged()
        }
    }

    fun submitList(newDocuments: List<DocumentItem>) {
        documents.clear()
        documents.addAll(newDocuments)
        notifyDataSetChanged()
    }

    fun setOnItemClickListener(listener: (DocumentItem, Int) -> Unit) {
        onItemClickListener = listener
    }

    fun setOnSelectChangeListener(listener: (DocumentItem, Int, Boolean) -> Unit) {
        onSelectChangeListener = listener
    }

    /**
     * 获取所有选中的文档
     */
    fun getSelectedDocuments(): List<DocumentItem> {
        return documents.filter { it.isSelected }
    }

    /**
     * 清除所有选中状态
     */
    fun clearSelection() {
        documents.forEach { it.isSelected = false }
        notifyDataSetChanged()
    }

    /**
     * 全选或取消全选
     */
    fun selectAll(isSelected: Boolean) {
        documents.forEach { it.isSelected = isSelected }
        notifyDataSetChanged()
    }

    /**
     * 获取所有数据项
     */
    fun getItems(): List<DocumentItem> {
        return documents.toList()
    }

    /**
     * 根据字符串ID移除指定的文档
     */
    fun removeDocumentsByStringIds(documentStringIds: List<String>) {
        if (documentStringIds.isEmpty()) return
        documents.removeAll { doc -> documentStringIds.contains(doc.stringId) }
        notifyDataSetChanged()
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
                .inflate(R.layout.item_document_list, parent, false)
            ListViewHolder(view)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val document = documents[position]
        when (holder) {
            is ListViewHolder -> holder.bind(document, position)
            is GridViewHolder -> holder.bind(document, position)
        }
    }

    override fun getItemCount(): Int = documents.size

    /**
     * 获取图片文档占位图资源ID
     */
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
        private val tvDocumentTitle: TextView = itemView.findViewById(R.id.tv_document_title)
        private val tvDocumentInfo: TextView = itemView.findViewById(R.id.tv_document_info)
        private val cbSelect: CheckBox = itemView.findViewById(R.id.cb_select)

        fun bind(document: DocumentItem, position: Int) {
            // 设置数据
            tvDocumentTitle.text = document.title
            // 设置日期、时间和大小信息
            val infoText = buildListInfoText(document)
            tvDocumentInfo.text = infoText
            tvDocumentInfo.visibility = if (infoText.isBlank()) View.GONE else View.VISIBLE
            // 加载缩略图 - 特殊类型显示专用图标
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
                else -> {
                    resetThumbnailScale(ivDocumentThumbnail)
                    ivDocumentThumbnail.scaleType = ImageView.ScaleType.CENTER_CROP
                    if (document.previewImages.isNotEmpty()) {
                        val thumbnailPath = document.previewImages[0]
                        loadThumbnail(thumbnailPath, document.stringId)
                    } else {
                        ivDocumentThumbnail.setImageResource(getImagePlaceholderRes())
                    }
                }
            }

            cbSelect.isChecked = document.isSelected

            // 根据选中状态设置背景
            if (document.isSelected) {
                itemView.alpha = 0.6f
            } else {
                itemView.alpha = 1.0f
            }

            // 整个item点击事件
            itemView.setOnClickListener {
                onItemClickListener?.invoke(document, position)
            }

            // 选择框点击事件
            cbSelect.setOnClickListener {
                val isChecked = cbSelect.isChecked
                document.isSelected = isChecked
                onSelectChangeListener?.invoke(document, position, isChecked)

                // 更新背景
                if (isChecked) {
                    itemView.alpha = 0.6f
                } else {
                    itemView.alpha = 1.0f
                }
            }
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
                // 有缓存的签名URL，直接加载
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
                    android.util.Log.e("DocumentAdapter", "签名缩略图URL失败: ${e.message}")
                }
            }
        }
    }

    inner class GridViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivDocumentThumbnail: ImageView = itemView.findViewById(R.id.iv_document_thumbnail)
        private val tvDocumentTitle: TextView = itemView.findViewById(R.id.tv_document_title)
        private val tvDocumentTime: TextView = itemView.findViewById(R.id.tv_document_time)
        private val tvPageCount: TextView = itemView.findViewById(R.id.tv_page_count)
        private val cbSelect: CheckBox = itemView.findViewById(R.id.cb_select)

        fun bind(document: DocumentItem, position: Int) {
            // 设置数据
            tvDocumentTitle.text = document.title
            tvDocumentTime.text = "${document.date} ${document.time}"
            tvPageCount.text = "${document.pageCount}页"

            // 加载缩略图 - 特殊类型显示专用图标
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
                else -> {
                    resetThumbnailScale(ivDocumentThumbnail)
                    ivDocumentThumbnail.scaleType = ImageView.ScaleType.CENTER_CROP
                    if (document.previewImages.isNotEmpty()) {
                        val thumbnailPath = document.previewImages[0]
                        loadThumbnail(thumbnailPath, document.stringId)
                    } else {
                        ivDocumentThumbnail.setImageResource(getImagePlaceholderRes())
                    }
                }
            }

            cbSelect.isChecked = document.isSelected

            // 根据选中状态设置透明度
            if (document.isSelected) {
                itemView.alpha = 0.6f
            } else {
                itemView.alpha = 1.0f
            }

            // 整个item点击事件
            itemView.setOnClickListener {
                onItemClickListener?.invoke(document, position)
            }

            // 选择框点击事件
            cbSelect.setOnClickListener {
                val isChecked = cbSelect.isChecked
                document.isSelected = isChecked
                onSelectChangeListener?.invoke(document, position, isChecked)

                // 更新透明度
                if (isChecked) {
                    itemView.alpha = 0.6f
                } else {
                    itemView.alpha = 1.0f
                }
            }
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
                        .into(ivDocumentThumbnail)
                } else {
                    ivDocumentThumbnail.setImageResource(placeholderRes)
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
                    .into(ivDocumentThumbnail)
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
                    .into(ivDocumentThumbnail)
                return
            }

            // 无缓存，先显示占位图，然后签名后加载远程URL
            ivDocumentThumbnail.setImageResource(placeholderRes)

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
                            .into(ivDocumentThumbnail)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("DocumentAdapter", "签名缩略图URL失败: ${e.message}")
                }
            }
        }
    }

    private fun buildListInfoText(document: DocumentItem): String {
        val dateTime = listOf(document.date.trim(), document.time.trim())
            .filter { it.isNotEmpty() }
            .joinToString("  ")

        val parts = mutableListOf<String>()
        if (dateTime.isNotEmpty()) {
            parts.add(dateTime)
        }
        if (!isZeroOrBlankSize(document.size)) {
            parts.add(document.size.trim())
        }
        return parts.joinToString("  •  ")
    }

    private fun isZeroOrBlankSize(sizeText: String?): Boolean {
        val compact = sizeText?.trim()
            ?.uppercase()
            ?.replace(" ", "")
            .orEmpty()
        return compact.isEmpty() || ZERO_SIZE_REGEX.matches(compact)
    }
}
