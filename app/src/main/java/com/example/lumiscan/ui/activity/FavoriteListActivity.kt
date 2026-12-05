package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.example.lumiscan.R
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.ui.adapter.DocumentFragmentAdapter
import com.example.lumiscan.ui.activity.idphoto.IdPhotoEditActivity
import com.example.lumiscan.ui.fragment.DocumentItem
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 收藏列表界面
 */
class FavoriteListActivity : AppCompatActivity() {

    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var rvFavorites: RecyclerView
    private lateinit var emptyView: LinearLayout
    private lateinit var progressLoading: ProgressBar
    private lateinit var tvBack: TextView

    private lateinit var documentAdapter: DocumentFragmentAdapter
    private lateinit var documentRepository: DocumentRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_favorite_list)

        documentRepository = DocumentRepository(this)

        initViews()
        setupListeners()
        loadFavorites()
    }

    private fun initViews() {
        swipeRefreshLayout = findViewById(R.id.swipe_refresh_layout)
        rvFavorites = findViewById(R.id.rv_favorites)
        emptyView = findViewById(R.id.empty_view)
        progressLoading = findViewById(R.id.progress_loading)
        tvBack = findViewById(R.id.tv_back)

        // Setup RecyclerView with Grid layout (2 columns)
        documentAdapter = DocumentFragmentAdapter()
        documentAdapter.setGridMode(true) // Use grid mode for favorites
        rvFavorites.layoutManager = GridLayoutManager(this, 2)
        rvFavorites.adapter = documentAdapter

        // Setup SwipeRefreshLayout
        swipeRefreshLayout.setColorSchemeResources(
            android.R.color.holo_blue_bright,
            android.R.color.holo_green_light,
            android.R.color.holo_orange_light,
            android.R.color.holo_red_light
        )
    }

    private fun setupListeners() {
        tvBack.setOnClickListener { finish() }

        swipeRefreshLayout.setOnRefreshListener {
            loadFavorites()
        }

        // Document item click
        documentAdapter.setOnItemClickListener { document, _ ->
            openDocumentDetail(document)
        }

        // Selection checkbox click (navigate to management)
        documentAdapter.setOnSelectChangeListener { document, _, _ ->
            DocumentManagementActivity.start(this, document.stringId)
        }
    }

    private fun loadFavorites() {
        lifecycleScope.launch {
            if (!swipeRefreshLayout.isRefreshing) {
                progressLoading.visibility = View.VISIBLE
            }

            try {
                val favorites = documentRepository.getFavoriteDocuments()
                updateUI(favorites)
            } catch (e: Exception) {
                android.util.Log.e("FavoriteListActivity", "Load favorites failed", e)
                Toast.makeText(this@FavoriteListActivity, "加载失败: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                progressLoading.visibility = View.GONE
                swipeRefreshLayout.isRefreshing = false
            }
        }
    }

    private fun updateUI(favorites: List<Document>) {
        if (favorites.isEmpty()) {
            emptyView.visibility = View.VISIBLE
            rvFavorites.visibility = View.GONE
        } else {
            emptyView.visibility = View.GONE
            rvFavorites.visibility = View.VISIBLE

            val items = favorites.map { doc ->
                // 从 pages 中提取所有页面图片，用于文档详情页展示
                val previewImages = buildList {
                    // 1. 优先从 pages 中提取所有页面图片
                    doc.pages
                        .sortedBy { it.order }
                        .mapNotNull { page ->
                            val path = page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                            path.takeIf { it.isNotBlank() }
                        }
                        .forEach { add(it) }

                    // 2. 如果 pages 为空，使用文档级别的 thumbnailUrl 作为兜底
                    if (isEmpty()) {
                        doc.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }

                DocumentItem(
                    id = doc.id.toLongOrNull() ?: 0L,
                    stringId = doc.id,
                    title = doc.title,
                    date = formatDate(doc.updatedAt),
                    time = formatTime(doc.updatedAt),
                    size = formatFileSize(doc.fileSize),
                    pageCount = doc.pageCount,
                    previewImages = previewImages,
                    isFavorite = true,
                    documentType = doc.documentType,
                    ocrContent = doc.ocrContent,
                    docType = doc.docType,
                    idPhotoId = doc.idPhotoId
                )
            }
            documentAdapter.submitList(items)
        }
    }

    private fun openDocumentDetail(document: DocumentItem) {
        if (document.docType == "id_photo" && document.idPhotoId != null) {
            val previewUrl = document.previewImages.firstOrNull()
            startActivity(
                Intent(this, IdPhotoEditActivity::class.java).apply {
                    putExtra("ID_PHOTO_ID", document.idPhotoId)
                    putExtra("PREVIEW_URL", previewUrl)
                }
            )
            return
        }

        when (document.documentType) {
            DocumentType.TEXT_EXTRACT -> {
                val text = document.ocrContent ?: ""
                val imagePath = document.previewImages.firstOrNull() ?: ""
                if (TextSelectionActivity.isPdfTextExtractResult(document.title, text)) {
                    TextSelectionActivity.startPdfTextResult(this, text, imagePath, document.stringId)
                } else {
                    TextSelectionActivity.start(this, text, imagePath, document.stringId)
                }
            }
            DocumentType.ID_CARD -> {
                IdCardPreviewActivity.start(this, document.stringId, document.title)
            }
            DocumentType.WATERMARK_REMOVE -> {
                WatermarkPreviewActivity.start(this, document.stringId, document.title)
            }
            DocumentType.HANDWRITING_REMOVAL,
            DocumentType.PPT_SCAN,
            DocumentType.WHITEBOARD_SCAN,
            DocumentType.HANDWRITING_SCAN,
            DocumentType.NORMAL -> {
                val intent = DocumentDetailActivity.createIntent(
                    this,
                    document.stringId,
                    document.title,
                    document.date,
                    document.time,
                    document.size,
                    document.pageCount,
                    document.previewImages,
                    document.isFavorite
                )
                startActivity(intent)
            }
        }
    }

    private fun formatDate(timestamp: Long): String {
        val sdf = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

    private fun formatTime(timestamp: Long): String {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes <= 0 -> "0B"
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> String.format("%.1fKB", bytes / 1024.0)
            bytes < 1024 * 1024 * 1024 -> String.format("%.2fMB", bytes / (1024.0 * 1024.0))
            else -> String.format("%.2fGB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    override fun onResume() {
        super.onResume()
        // Refresh list when returning from detail page (favorite might be toggled)
        loadFavorites()
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, FavoriteListActivity::class.java))
        }
    }
}
