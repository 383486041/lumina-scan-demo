package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.ui.activity.idphoto.IdPhotoEditActivity
import com.example.lumiscan.ui.adapter.DocumentFragmentAdapter
import com.example.lumiscan.ui.fragment.DocumentItem
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 分类文档列表页面
 * 用于展示按文件类型或用途筛选后的文档列表
 */
class CategoryDocumentListActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CATEGORY_TYPE = "extra_category_type"
        const val EXTRA_CATEGORY_NAME = "extra_category_name"

        // 文件类型分类
        const val CATEGORY_RECENT = "recent"           // 最近文件
        const val CATEGORY_PDF = "pdf"                 // PDF文件
        const val CATEGORY_WORD = "word"               // Word文件
        const val CATEGORY_EXCEL = "excel"             // Excel文件
        const val CATEGORY_IMAGE = "image"             // 图片文件

        // 用途分类
        const val CATEGORY_ID_CARD = "id_card"         // 证件照
        const val CATEGORY_CONTRACT = "contract"       // 合同文件
        const val CATEGORY_INVOICE = "invoice"         // 发票文件
        const val CATEGORY_HOMEWORK = "homework"       // 作业文件

        fun start(context: Context, categoryType: String, categoryName: String) {
            val intent = Intent(context, CategoryDocumentListActivity::class.java).apply {
                putExtra(EXTRA_CATEGORY_TYPE, categoryType)
                putExtra(EXTRA_CATEGORY_NAME, categoryName)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var tvTitle: TextView
    private lateinit var ivBack: ImageView
    private lateinit var rvDocuments: RecyclerView
    private lateinit var llEmptyState: LinearLayout
    private lateinit var documentAdapter: DocumentFragmentAdapter
    private lateinit var recentDocumentStore: RecentDocumentStore

    private var categoryType: String = CATEGORY_RECENT
    private var categoryName: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_category_document_list)

        categoryType = intent.getStringExtra(EXTRA_CATEGORY_TYPE) ?: CATEGORY_RECENT
        categoryName = intent.getStringExtra(EXTRA_CATEGORY_NAME) ?: ""

        recentDocumentStore = RecentDocumentStore.getInstance(this)

        initViews()
        setupListeners()
        observeDocuments()
    }

    private fun initViews() {
        tvTitle = findViewById(R.id.tv_title)
        ivBack = findViewById(R.id.iv_back)
        rvDocuments = findViewById(R.id.rv_documents)
        llEmptyState = findViewById(R.id.ll_empty_state)

        tvTitle.text = categoryName

        // 设置RecyclerView
        rvDocuments.layoutManager = LinearLayoutManager(this)
        documentAdapter = DocumentFragmentAdapter()
        rvDocuments.adapter = documentAdapter
    }

    private fun setupListeners() {
        ivBack.setOnClickListener {
            finish()
        }

        // 文档项点击事件
        documentAdapter.setOnItemClickListener { document, _ ->
            openDocumentDetail(document)
        }

        // 文档选择框点击事件
        documentAdapter.setOnSelectChangeListener { document, _, _ ->
            DocumentManagementActivity.start(this, document.stringId)
        }
    }

    private fun observeDocuments() {
        lifecycleScope.launch {
            recentDocumentStore.documents.collectLatest { allDocuments ->
                val filteredDocuments = filterDocuments(allDocuments)
                updateUI(filteredDocuments)
            }
        }
    }

    /**
     * 根据分类类型筛选文档
     */
    private fun filterDocuments(allDocuments: List<Document>): List<Document> {
        return when (categoryType) {
            // 文件类型分类
            CATEGORY_PDF -> allDocuments.filter { isPdfDocument(it) }
            CATEGORY_WORD -> allDocuments.filter { isWordDocument(it) }
            CATEGORY_EXCEL -> allDocuments.filter { isExcelDocument(it) }
            CATEGORY_IMAGE -> allDocuments.filter { isImageDocument(it) }
            CATEGORY_RECENT -> allDocuments.filter { isOtherDocument(it) }

            // 用途分类
            CATEGORY_ID_CARD -> allDocuments.filter { isIdCardDocument(it) }
            CATEGORY_CONTRACT -> allDocuments.filter { isContractDocument(it) }
            CATEGORY_INVOICE -> allDocuments.filter { isInvoiceDocument(it) }
            CATEGORY_HOMEWORK -> allDocuments.filter { isHomeworkDocument(it) }

            else -> allDocuments
        }
    }

    /**
     * 判断是否为PDF文档
     */
    private fun isPdfDocument(doc: Document): Boolean {
        return doc.docType == "pdf" ||
               doc.title.endsWith(".pdf", ignoreCase = true)
    }

    /**
     * 判断是否为Word文档
     */
    private fun isWordDocument(doc: Document): Boolean {
        return doc.docType == "word" ||
               doc.title.endsWith(".doc", ignoreCase = true) ||
               doc.title.endsWith(".docx", ignoreCase = true)
    }

    /**
     * 判断是否为Excel文档
     */
    private fun isExcelDocument(doc: Document): Boolean {
        return doc.docType == "excel" ||
               doc.title.endsWith(".xls", ignoreCase = true) ||
               doc.title.endsWith(".xlsx", ignoreCase = true)
    }

    /**
     * 判断是否为图片文档
     */
    private fun isImageDocument(doc: Document): Boolean {
        return doc.docType == "image" ||
               doc.documentType == DocumentType.NORMAL &&
               !isPdfDocument(doc) && !isWordDocument(doc) && !isExcelDocument(doc)
    }

    /**
     * 判断是否为其他类型文档（归入最近文件）
     */
    private fun isOtherDocument(doc: Document): Boolean {
        return !isPdfDocument(doc) && !isWordDocument(doc) && !isExcelDocument(doc)
    }

    /**
     * 判断是否为证件照文档
     */
    private fun isIdCardDocument(doc: Document): Boolean {
        return doc.documentType == DocumentType.ID_CARD ||
               doc.docType == "id_photo" ||
               doc.docType?.startsWith("certificate") == true ||
               doc.title.contains("证件") ||
               doc.title.contains("身份证") ||
               doc.title.contains("护照") ||
               doc.title.contains("驾照")
    }

    /**
     * 判断是否为合同文档
     */
    private fun isContractDocument(doc: Document): Boolean {
        return doc.folderId == "contracts" ||
               doc.title.contains("合同") ||
               doc.title.contains("协议")
    }

    /**
     * 判断是否为发票文档
     */
    private fun isInvoiceDocument(doc: Document): Boolean {
        return doc.folderId == "invoices" ||
               doc.title.contains("发票") ||
               doc.title.contains("报销") ||
               doc.title.contains("票据")
    }

    /**
     * 判断是否为作业文档
     */
    private fun isHomeworkDocument(doc: Document): Boolean {
        return doc.folderId == "homework" ||
               doc.title.contains("作业") ||
               doc.title.contains("试卷") ||
               doc.title.contains("练习")
    }

    private fun updateUI(documents: List<Document>) {
        if (documents.isEmpty()) {
            llEmptyState.visibility = View.VISIBLE
            rvDocuments.visibility = View.GONE
        } else {
            llEmptyState.visibility = View.GONE
            rvDocuments.visibility = View.VISIBLE

            val items = documents.map { doc ->
                val previewImages = buildList {
                    doc.pages
                        .sortedBy { it.order }
                        .mapNotNull { page ->
                            val path = page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                            path.takeIf { it.isNotBlank() }
                        }
                        .forEach { add(it) }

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
                    isFavorite = doc.isFavorite,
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
                    document.isFavorite,
                    document.docType
                )
                startActivity(intent)
            }
        }
    }

    private fun formatDate(timestamp: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(timestamp))
    }

    private fun formatTime(timestamp: Long): String {
        val sdf = java.text.SimpleDateFormat("HH:mm更新", java.util.Locale.getDefault())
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
}
