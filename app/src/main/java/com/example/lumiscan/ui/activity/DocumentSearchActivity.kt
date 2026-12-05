package com.example.lumiscan.ui.activity

import android.content.Intent
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.example.lumiscan.R
import com.example.lumiscan.data.local.DocumentSearchHistoryManager
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.ui.adapter.DocumentSelectAdapter
import com.example.lumiscan.ui.activity.idphoto.IdPhotoEditActivity
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 文档搜索页面：提供搜索输入、历史记录以及入口逻辑。
 */
class DocumentSearchActivity : AppCompatActivity() {

    private lateinit var searchInput: EditText
    private lateinit var chipGroupHistory: ChipGroup
    private lateinit var historyHeader: LinearLayout
    private lateinit var clearHistoryButton: View
    private lateinit var searchContainer: View
    private lateinit var tvResultTitle: TextView
    private lateinit var rvSearchResults: RecyclerView
    private lateinit var emptyResultLayout: View

    private lateinit var historyManager: DocumentSearchHistoryManager
    private lateinit var recentDocumentStore: RecentDocumentStore
    private lateinit var resultAdapter: DocumentSelectAdapter

    private var allDocuments: List<Document> = emptyList()
    private var currentKeyword: String = ""
    private var isDataReady: Boolean = false
    private val idPhotoDocPrefix = "id_photo_"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_document_search)

        historyManager = DocumentSearchHistoryManager(this)
        recentDocumentStore = RecentDocumentStore.getInstance(this)

        initViews()
        setupResultList()
        setupListeners()
        filterDocuments("")
        renderHistory()
        loadDocuments()
        requestSearchFocus()
    }

    private fun initViews() {
        findViewById<View>(R.id.fl_search_back).setOnClickListener {
            hideKeyboard()
            finish()
        }
        searchContainer = findViewById(R.id.ll_search)
        searchInput = findViewById(R.id.et_document_search)
        chipGroupHistory = findViewById(R.id.chip_group_history)
        historyHeader = findViewById(R.id.layout_history_header)
        clearHistoryButton = findViewById(R.id.fl_clear_history)
        tvResultTitle = findViewById(R.id.tv_result_title)
        rvSearchResults = findViewById(R.id.rv_search_results)
        emptyResultLayout = findViewById(R.id.layout_empty_result)
    }

    private fun setupResultList() {
        resultAdapter = DocumentSelectAdapter { _ -> }
        resultAdapter.setOnItemClickListener { document ->
            openDocument(document)
        }
        rvSearchResults.apply {
            layoutManager = LinearLayoutManager(this@DocumentSearchActivity)
            adapter = resultAdapter
        }
    }

    private fun setupListeners() {
        searchContainer.setOnClickListener {
            if (!searchInput.isFocused) {
                searchInput.requestFocus()
            }
            showKeyboard()
        }

        clearHistoryButton.setOnClickListener {
            if (!clearHistoryButton.isEnabled) {
                return@setOnClickListener
            }
            ConfirmDialogs.showConfirm(
                context = this,
                message = getString(R.string.document_search_history_clear_confirm)
            ) {
                historyManager.clearHistory()
                Toast.makeText(
                    this,
                    R.string.document_search_history_cleared,
                    Toast.LENGTH_SHORT
                ).show()
                renderHistory()
            }
        }

        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch(searchInput.text.toString())
                true
            } else {
                false
            }
        }

        searchInput.doAfterTextChanged {
            filterDocuments(it?.toString().orEmpty())
        }
    }

    private fun renderHistory() {
        val history = historyManager.getHistory()
        val hasHistory = history.isNotEmpty()

        clearHistoryButton.isEnabled = hasHistory
        clearHistoryButton.alpha = if (hasHistory) 1f else 0.4f

        chipGroupHistory.removeAllViews()

        if (hasHistory) {
            history.forEach { keyword ->
                chipGroupHistory.addView(createHistoryChip(keyword))
            }
            historyHeader.visibility = View.VISIBLE
        } else {
            // 无历史时隐藏历史区域
            historyHeader.visibility = View.GONE
        }
    }

    private fun performSearch(rawKeyword: String) {
        val keyword = rawKeyword.trim()
        if (keyword.isEmpty()) {
            Toast.makeText(
                this,
                R.string.document_search_keyword_empty,
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        hideKeyboard()
        historyManager.saveKeyword(keyword)
        renderHistory()
        filterDocuments(keyword)
    }

    private fun createHistoryChip(keyword: String): Chip {
        return Chip(this).apply {
            text = keyword
            isClickable = true
            isCheckable = false
            isFocusable = false
            isCloseIconVisible = false
            setEnsureMinTouchTargetSize(false)
            chipBackgroundColor = ColorStateList.valueOf(
                ContextCompat.getColor(
                    this@DocumentSearchActivity,
                    R.color.document_history_chip_bg
                )
            )
            setTextColor(Color.parseColor("#6F717C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            rippleColor = ColorStateList.valueOf(Color.TRANSPARENT)
            setOnClickListener { performSearch(keyword) }
        }
    }

    private fun loadDocuments() {
        // 触发刷新所有文档（包括云端）
        lifecycleScope.launch {
            try {
                recentDocumentStore.refreshAll()
            } catch (e: Exception) {
                Toast.makeText(
                    this@DocumentSearchActivity,
                    "加载文档失败：${e.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        // 观察文档变化
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                recentDocumentStore.documents.collectLatest { documents ->
                    allDocuments = documents
                    isDataReady = true
                    filterDocuments(currentKeyword)
                }
            }
        }
    }

    private fun filterDocuments(keywordInput: String) {
        currentKeyword = keywordInput
        val trimmedKeyword = keywordInput.trim()
        if (!isDataReady) {
            updateResultSection(emptyList(), trimmedKeyword, false)
            return
        }

        val filtered = if (trimmedKeyword.isEmpty()) {
            allDocuments
        } else {
            allDocuments.filter {
                it.title.contains(trimmedKeyword, ignoreCase = true)
            }
        }
        updateResultSection(filtered, trimmedKeyword, true)
    }

    private fun updateResultSection(
        documents: List<Document>,
        keyword: String,
        dataReady: Boolean
    ) {
        if (!dataReady) {
            tvResultTitle.visibility = View.VISIBLE
            tvResultTitle.text = getString(R.string.document_search_loading_local)
            rvSearchResults.visibility = View.GONE
            emptyResultLayout.visibility = View.GONE
            return
        }

        val count = documents.size
        val title = if (keyword.isBlank()) {
            getString(R.string.document_search_result_title_all_with_count, count)
        } else {
            getString(R.string.document_search_result_title_keyword, count, keyword)
        }
        tvResultTitle.text = title
        tvResultTitle.visibility = View.VISIBLE

        if (count == 0) {
            rvSearchResults.visibility = View.GONE
            emptyResultLayout.visibility = View.VISIBLE
            resultAdapter.submitList(emptyList())
        } else {
            emptyResultLayout.visibility = View.GONE
            rvSearchResults.visibility = View.VISIBLE
            resultAdapter.submitList(documents)
        }
    }

    private fun openDocument(document: Document) {
        val resolvedIdPhotoId = resolveIdPhotoId(document)
        if (resolvedIdPhotoId != null) {
            val previewUrl = document.pages
                .sortedBy { it.order }
                .mapNotNull { page ->
                    page.thumbPath?.takeIf { it.isNotBlank() }
                        ?: page.imagePath.takeIf { it.isNotBlank() }
                }
                .firstOrNull()
                ?: document.thumbnailUrl?.takeIf { it.isNotBlank() }
            startActivity(
                Intent(this, IdPhotoEditActivity::class.java).apply {
                    putExtra("ID_PHOTO_ID", resolvedIdPhotoId)
                    putExtra("PREVIEW_URL", previewUrl)
                }
            )
            return
        }

        when (document.documentType) {
            DocumentType.TEXT_EXTRACT -> {
                val text = document.ocrContent ?: ""
                val imagePath = document.pages.firstOrNull()?.imagePath ?: ""
                if (TextSelectionActivity.isPdfTextExtractResult(document.title, text)) {
                    TextSelectionActivity.startPdfTextResult(this, text, imagePath, document.id)
                } else {
                    TextSelectionActivity.start(this, text, imagePath, document.id)
                }
            }
            DocumentType.ID_CARD -> {
                IdCardPreviewActivity.start(this, document.id, document.title)
            }
            DocumentType.WATERMARK_REMOVE -> {
                WatermarkPreviewActivity.start(this, document.id, document.title)
            }
            DocumentType.HANDWRITING_REMOVAL,
            DocumentType.PPT_SCAN,
            DocumentType.WHITEBOARD_SCAN,
            DocumentType.HANDWRITING_SCAN,
            DocumentType.NORMAL -> {
                val previewImages = document.pages
                    .sortedBy { it.order }
                    .mapNotNull { page ->
                        page.thumbPath?.takeIf { it.isNotBlank() }
                            ?: page.imagePath.takeIf { it.isNotBlank() }
                    }

                val intent = DocumentDetailActivity.createIntent(
                    this,
                    document.id,
                    document.title,
                    formatDate(document.updatedAt),
                    formatTime(document.updatedAt),
                    formatFileSize(document.fileSize),
                    document.pageCount,
                    previewImages,
                    document.isFavorite,
                    document.docType
                )
                startActivity(intent)
            }
        }
    }

    private fun resolveIdPhotoId(document: Document): Int? {
        document.idPhotoId?.takeIf { it > 0 }?.let { return it }
        if (document.docType != "id_photo" && !document.id.startsWith(idPhotoDocPrefix)) {
            return null
        }
        return parseIdPhotoIdFromStringId(document.id)
    }

    private fun parseIdPhotoIdFromStringId(stringId: String): Int? {
        if (!stringId.startsWith(idPhotoDocPrefix)) return null
        return stringId.removePrefix(idPhotoDocPrefix).toIntOrNull()?.takeIf { it > 0 }
    }

    private fun formatDate(timestamp: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(timestamp))
    }

    private fun formatTime(timestamp: Long): String {
        val sdf = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(timestamp))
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

    private fun requestSearchFocus() {
        searchInput.requestFocus()
        searchInput.post { showKeyboard() }
    }

    private fun showKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }
}
