package com.example.lumiscan.ui.activity

import android.app.Activity
import android.app.ProgressDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.CreateFromFilesFile
import com.example.lumiscan.data.remote.dto.CreateFromFilesRequest
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.data.repository.FolderRepository
import com.example.lumiscan.data.service.PdfImportService
import com.example.lumiscan.data.service.WordImportService
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.example.lumiscan.domain.model.Folder
import com.example.lumiscan.ui.adapter.FolderDocumentAdapter
import com.example.lumiscan.ui.activity.idphoto.IdPhotoEditActivity
import com.example.lumiscan.ui.dialog.MoveToFolderDialog
import com.example.lumiscan.ui.dialog.WechatImportGuideDialog
import com.scwang.smart.refresh.layout.SmartRefreshLayout
import com.scwang.smart.refresh.layout.api.RefreshLayout
import com.scwang.smart.refresh.layout.listener.OnRefreshListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FolderDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FOLDER_ID = "extra_folder_id"
        const val EXTRA_FOLDER_NAME = "extra_folder_name"
        private const val COLOR_DISABLED = "#CCCCCC"
        private const val COLOR_ENABLED = "#333333"
    }

    private lateinit var tvTitle: TextView
    private lateinit var tvBack: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyView: View
    private lateinit var refreshLayout: SmartRefreshLayout
    private lateinit var etSearch: EditText

    // 保存完整的文档列表，用于搜索过滤
    private var allDocuments: List<Document> = emptyList()

    // 底部操作栏
    private lateinit var llActionMove: LinearLayout
    private lateinit var llActionCopy: LinearLayout
    private lateinit var llActionRename: LinearLayout
    private lateinit var llActionDelete: LinearLayout
    private lateinit var btnExport: Button
    private lateinit var ivActionMove: ImageView
    private lateinit var ivActionCopy: ImageView
    private lateinit var ivActionRename: ImageView
    private lateinit var ivActionDelete: ImageView
    private lateinit var tvActionMove: TextView
    private lateinit var tvActionCopy: TextView
    private lateinit var tvActionRename: TextView
    private lateinit var tvActionDelete: TextView

    private lateinit var documentRepository: DocumentRepository
    private lateinit var folderRepository: FolderRepository
    private lateinit var adapter: FolderDocumentAdapter

    private var folderId: String? = null

    // 导入相关
    private lateinit var llImportLocal: LinearLayout
    private lateinit var llImportAlbum: LinearLayout
    private lateinit var llImportWechat: LinearLayout
    private lateinit var uploadManager: FileUploadManager
    private lateinit var pdfImportService: PdfImportService
    private lateinit var wordImportService: WordImportService
    private val documentApi by lazy { RetrofitClient.getInstance().documentApi }

    // 文档选择器
    private lateinit var documentPickerLauncher: ActivityResultLauncher<Intent>

    // 图片选择器
    private lateinit var imagePickerLauncher: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_folder_detail)

        documentRepository = DocumentRepository(this)
        folderRepository = FolderRepository(this)
        uploadManager = FileUploadManager.getInstance(this)
        pdfImportService = PdfImportService.getInstance(this)
        wordImportService = WordImportService.getInstance(this)

        // 初始化文档选择器
        documentPickerLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    handleDocumentSelected(uri)
                }
            }
        }

        // 初始化图片选择器
        imagePickerLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    handleImageSelected(uri)
                } ?: run {
                    // 处理多张图片
                    result.data?.clipData?.let { clipData ->
                        val uris = mutableListOf<Uri>()
                        for (i in 0 until clipData.itemCount) {
                            uris.add(clipData.getItemAt(i).uri)
                        }
                        handleMultipleImagesSelected(uris)
                    }
                }
            }
        }

        initViews()
        setupData()
        setupListeners()
        loadDocuments()
    }

    override fun onResume() {
        super.onResume()
        // 每次返回时刷新文档列表
        loadDocuments()
    }

    private fun initViews() {
        tvTitle = findViewById<TextView>(R.id.tv_title)
        tvBack = findViewById<TextView>(R.id.tv_back)
        recyclerView = findViewById<RecyclerView>(R.id.rv_documents)
        emptyView = findViewById<View>(R.id.empty_view)
        refreshLayout = findViewById<SmartRefreshLayout>(R.id.refresh_layout)
        etSearch = findViewById<EditText>(R.id.et_search)

        // 设置搜索框监听
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filterDocuments(s?.toString() ?: "")
            }
        })

        // 底部操作栏
        llActionMove = findViewById<LinearLayout>(R.id.ll_action_move)
        llActionCopy = findViewById<LinearLayout>(R.id.ll_action_copy)
        llActionRename = findViewById<LinearLayout>(R.id.ll_action_rename)
        llActionDelete = findViewById<LinearLayout>(R.id.ll_action_delete)
        ivActionMove = findViewById<ImageView>(R.id.iv_action_move)
        ivActionCopy = findViewById<ImageView>(R.id.iv_action_copy)
        ivActionRename = findViewById<ImageView>(R.id.iv_action_rename)
        ivActionDelete = findViewById<ImageView>(R.id.iv_action_delete)
        tvActionMove = findViewById<TextView>(R.id.tv_action_move)
        tvActionCopy = findViewById<TextView>(R.id.tv_action_copy)
        tvActionRename = findViewById<TextView>(R.id.tv_action_rename)
        tvActionDelete = findViewById<TextView>(R.id.tv_action_delete)

        // 导入按钮
        llImportLocal = findViewById<LinearLayout>(R.id.ll_import_local)
        llImportAlbum = findViewById<LinearLayout>(R.id.ll_import_album)
        llImportWechat = findViewById<LinearLayout>(R.id.ll_import_wechat)

        // 导出按钮
        btnExport = findViewById<Button>(R.id.btn_export)

        // 设置下拉刷新
        refreshLayout.setOnRefreshListener {
            loadDocuments()
        }

        // 设置 RecyclerView
        adapter = FolderDocumentAdapter { document ->
            // 点击文档，跳转到文档详情
            openDocumentDetail(document)
        }
        adapter.setOnSelectChangeListener { _, _, _ ->
            updateActionBarState()
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter
        // 禁用 RecyclerView 自身滚动，交给 NestedScrollView 处理
        recyclerView.isNestedScrollingEnabled = false

        // 初始状态：操作栏禁用
        updateActionBarState()
    }

    private fun openDocumentDetail(document: Document) {
        if (document.docType == "id_photo" && document.idPhotoId != null) {
            val previewUrl = document.pages
                .sortedBy { it.order }
                .mapNotNull { page ->
                    val path = page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                    path.takeIf { it.isNotBlank() }
                }
                .firstOrNull()
                ?: document.thumbnailUrl?.takeIf { it.isNotBlank() }
            startActivity(
                Intent(this, IdPhotoEditActivity::class.java).apply {
                    putExtra("ID_PHOTO_ID", document.idPhotoId)
                    putExtra("PREVIEW_URL", previewUrl)
                }
            )
            return
        }

        val dateFormat = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        val date = Date(document.updatedAt)

        // 从 pages 中提取所有页面图片，用于文档详情页展示
        val previewImages = buildList {
            // 1. 优先从 pages 中提取所有页面图片
            document.pages
                .sortedBy { it.order }
                .mapNotNull { page ->
                    val path = page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                    path.takeIf { it.isNotBlank() }
                }
                .forEach { add(it) }

            // 2. 如果 pages 为空，使用文档级别的 thumbnailUrl 作为兜底
            if (isEmpty()) {
                document.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }

        // 根据文档类型决定跳转
        when (document.documentType) {
            DocumentType.TEXT_EXTRACT -> {
                // 文字提取文档：跳转到文字选择界面
                val text = document.ocrContent ?: ""
                val imagePath = previewImages.firstOrNull() ?: ""
                if (TextSelectionActivity.isPdfTextExtractResult(document.title, text)) {
                    TextSelectionActivity.startPdfTextResult(this, text, imagePath, document.id)
                } else {
                    TextSelectionActivity.start(this, text, imagePath, document.id)
                }
            }
            DocumentType.ID_CARD -> {
                // 证件扫描文档：跳转到证件预览界面
                IdCardPreviewActivity.start(
                    this,
                    document.id,
                    document.title
                )
            }
            DocumentType.WATERMARK_REMOVE -> {
                // 去水印文档：跳转到专属预览界面
                WatermarkPreviewActivity.start(this, document.id, document.title)
            }
            DocumentType.HANDWRITING_REMOVAL,
            DocumentType.PPT_SCAN,
            DocumentType.WHITEBOARD_SCAN,
            DocumentType.HANDWRITING_SCAN,
            DocumentType.NORMAL -> {
                // 普通文档/手写擦除文档/PPT扫描文档：跳转到文档详情界面
                val intent = DocumentDetailActivity.createIntent(
                    context = this,
                    id = document.id,
                    title = document.title,
                    date = dateFormat.format(date),
                    time = timeFormat.format(date),
                    size = formatFileSize(document.fileSize),
                    pageCount = document.pageCount,
                    previewImages = previewImages,
                    isFavorite = document.isFavorite,
                    docType = document.docType  // 传递文档类型，用于Word/Excel自动切换TAB
                )
                startActivity(intent)
            }
        }
    }

    private fun formatFileSize(size: Long): String {
        return when {
            size < 1024 -> "${size}B"
            size < 1024 * 1024 -> "${size / 1024}KB"
            else -> String.format("%.1fMB", size / (1024.0 * 1024.0))
        }
    }

    private fun setupData() {
        folderId = intent.getStringExtra(EXTRA_FOLDER_ID)
        val folderName = intent.getStringExtra(EXTRA_FOLDER_NAME) ?: "文件夹"
        tvTitle.text = folderName
        // folderId 直接使用云端文件夹ID
    }

    private fun setupListeners() {
        tvBack.setOnClickListener {
            finish()
        }

        // 移动操作
        llActionMove.setOnClickListener {
            val selectedDocuments = adapter.getSelectedDocuments()
            if (selectedDocuments.isNotEmpty()) {
                showMoveToFolderDialog(selectedDocuments)
            }
        }

        // 删除操作
        llActionDelete.setOnClickListener {
            val selectedDocuments = adapter.getSelectedDocuments()
            if (selectedDocuments.isNotEmpty()) {
                showDeleteConfirmDialog(selectedDocuments)
            }
        }

        // 重命名操作（仅支持单选）
        llActionRename.setOnClickListener {
            val selectedDocuments = adapter.getSelectedDocuments()
            if (selectedDocuments.size == 1) {
                showRenameDialog(selectedDocuments[0])
            } else if (selectedDocuments.size > 1) {
                Toast.makeText(this, "只能选择一个文档进行重命名", Toast.LENGTH_SHORT).show()
            }
        }

        // 复制操作（暂未实现）
        llActionCopy.setOnClickListener {
            val selectedDocuments = adapter.getSelectedDocuments()
            if (selectedDocuments.isNotEmpty()) {
                Toast.makeText(this, "复制功能开发中", Toast.LENGTH_SHORT).show()
            }
        }

        // 导入本地文档
        llImportLocal.setOnClickListener {
            if (!SessionManager.isLoggedIn(this)) {
                showLoginRequiredDialog()
            } else {
                openDocumentPicker()
            }
        }

        // 相册导入
        llImportAlbum.setOnClickListener {
            if (!SessionManager.isLoggedIn(this)) {
                showLoginRequiredDialog()
            } else {
                openImagePicker()
            }
        }

        // 微信导入
        llImportWechat.setOnClickListener {
            if (!SessionManager.isLoggedIn(this)) {
                showLoginRequiredDialog()
            } else {
                showWechatImportGuide()
            }
        }

        // 导出按钮
        btnExport.setOnClickListener {
            val selectedDocuments = adapter.getSelectedDocuments()
            if (selectedDocuments.isNotEmpty()) {
                handleExportDocuments(selectedDocuments)
            }
        }
    }

    private fun updateActionBarState() {
        val selectedCount = adapter.getSelectedCount()
        val hasSelection = selectedCount > 0

        val enabledColor = Color.parseColor(COLOR_ENABLED)
        val disabledColor = Color.parseColor(COLOR_DISABLED)

        // 更新移动按钮
        llActionMove.isEnabled = hasSelection
        ivActionMove.setColorFilter(if (hasSelection) enabledColor else disabledColor)
        tvActionMove.setTextColor(if (hasSelection) enabledColor else disabledColor)

        // 更新复制按钮
        llActionCopy.isEnabled = hasSelection
        ivActionCopy.setColorFilter(if (hasSelection) enabledColor else disabledColor)
        tvActionCopy.setTextColor(if (hasSelection) enabledColor else disabledColor)

        // 更新重命名按钮（仅支持单选）
        val canRename = selectedCount == 1
        llActionRename.isEnabled = canRename
        ivActionRename.setColorFilter(if (canRename) enabledColor else disabledColor)
        tvActionRename.setTextColor(if (canRename) enabledColor else disabledColor)

        // 更新删除按钮
        llActionDelete.isEnabled = hasSelection
        ivActionDelete.setColorFilter(if (hasSelection) enabledColor else disabledColor)
        tvActionDelete.setTextColor(if (hasSelection) enabledColor else disabledColor)
    }

    private fun showMoveToFolderDialog(selectedDocuments: List<Document>) {
        val dialog = MoveToFolderDialog()
        dialog.setOnFolderSelectedListener { targetFolder ->
            performMove(selectedDocuments, targetFolder)
        }
        // 获取云端文件夹列表
        lifecycleScope.launch {
            val result = folderRepository.getFolders()
            result.onSuccess { folders ->
                dialog.setFolders(folders)
                dialog.show(supportFragmentManager, "move_to_folder")
            }.onFailure { e ->
                Toast.makeText(this@FolderDetailActivity, "获取文件夹列表失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun performMove(selectedDocuments: List<Document>, targetFolder: Folder) {
        lifecycleScope.launch {
            val documentIds = selectedDocuments.map { it.id }
            // 使用云端文件夹ID
            val targetFolderId = targetFolder.id

            val result = folderRepository.moveDocumentsToFolder(documentIds, targetFolderId)
            result.onSuccess {
                Toast.makeText(this@FolderDetailActivity, "已移动 ${documentIds.size} 个文档到 ${targetFolder.name}", Toast.LENGTH_SHORT).show()
                adapter.clearSelection()
                // 从当前列表移除已移动的文档
                adapter.removeDocumentsByIds(documentIds)
                updateActionBarState()
            }.onFailure { e ->
                Toast.makeText(this@FolderDetailActivity, "移动失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showDeleteConfirmDialog(selectedDocuments: List<Document>) {
        ConfirmDialogs.showDelete(
            context = this,
            message = "确定要删除选中的 ${selectedDocuments.size} 个文档吗？"
        ) {
            performDelete(selectedDocuments)
        }
    }

    private fun performDelete(selectedDocuments: List<Document>) {
        lifecycleScope.launch {
            try {
                val documentIds = selectedDocuments.map { it.id }
                // 执行删除操作
                documentIds.forEach { id ->
                    documentRepository.deleteDocument(id)
                }
                Toast.makeText(this@FolderDetailActivity, "已删除 ${documentIds.size} 个文档", Toast.LENGTH_SHORT).show()
                adapter.clearSelection()
                adapter.removeDocumentsByIds(documentIds)
                updateActionBarState()
            } catch (e: Exception) {
                Toast.makeText(this@FolderDetailActivity, "删除失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showRenameDialog(document: Document) {
        val editText = android.widget.EditText(this).apply {
            setText(document.title)
            hint = "请输入新名称"
            setPadding(50, 30, 50, 30)
            selectAll()
        }

        AlertDialog.Builder(this)
            .setTitle("重命名文档")
            .setView(editText)
            .setPositiveButton("确定") { _, _ ->
                val newName = editText.text.toString().trim()
                if (newName.isNotEmpty() && newName != document.title) {
                    performRename(document, newName)
                } else if (newName.isEmpty()) {
                    Toast.makeText(this, "名称不能为空", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun performRename(document: Document, newName: String) {
        lifecycleScope.launch {
            val result = documentRepository.renameDocument(document.id, newName)
            result.onSuccess {
                Toast.makeText(this@FolderDetailActivity, "重命名成功", Toast.LENGTH_SHORT).show()
                adapter.clearSelection()
                loadDocuments() // 刷新列表
                updateActionBarState()
            }.onFailure { e ->
                Toast.makeText(this@FolderDetailActivity, "重命名失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadDocuments() {
        lifecycleScope.launch {
            try {
                android.util.Log.d("FolderDetail", "加载文件夹文档, folderId=$folderId")
                // 使用云端 folderId 获取特定文件夹的文档
                val documents = documentRepository.getDocumentsByCloudFolder(folderId)
                android.util.Log.d("FolderDetail", "查询到 ${documents.size} 个文档")

                // 保存完整文档列表
                allDocuments = documents

                // 根据当前搜索关键字过滤显示
                val keyword = etSearch.text?.toString() ?: ""
                val filteredDocuments = if (keyword.isBlank()) {
                    documents
                } else {
                    documents.filter { it.title.contains(keyword, ignoreCase = true) }
                }

                updateDocumentList(filteredDocuments)

                // 结束刷新
                refreshLayout.finishRefresh()
            } catch (e: Exception) {
                android.util.Log.e("FolderDetail", "加载文档失败", e)
                refreshLayout.finishRefresh(false) // 刷新失败
                Toast.makeText(this@FolderDetailActivity, "加载文档失败: ${e.message}", Toast.LENGTH_SHORT).show()
                // 如果是首次加载失败且列表为空，显示空视图
                if (adapter.itemCount == 0) {
                    recyclerView.visibility = View.GONE
                    emptyView.visibility = View.VISIBLE
                }
            }
        }
    }

    /**
     * 根据搜索关键字过滤文档列表
     */
    private fun filterDocuments(keyword: String) {
        val filteredDocuments = if (keyword.isBlank()) {
            allDocuments
        } else {
            allDocuments.filter { it.title.contains(keyword, ignoreCase = true) }
        }
        updateDocumentList(filteredDocuments)
    }

    /**
     * 更新文档列表显示
     */
    private fun updateDocumentList(documents: List<Document>) {
        if (documents.isEmpty()) {
            recyclerView.visibility = View.GONE
            emptyView.visibility = View.VISIBLE
        } else {
            recyclerView.visibility = View.VISIBLE
            emptyView.visibility = View.GONE
            adapter.submitList(documents)
        }
    }

    // ==================== 导入相关方法 ====================

    /**
     * 显示微信导入引导弹窗
     * 引导用户从微信分享文件到本应用
     * 传递当前文件夹ID，以便在接收分享时将文件导入到该文件夹
     */
    private fun showWechatImportGuide() {
        val folderName = tvTitle.text.toString()
        WechatImportGuideDialog.newInstance(folderId, folderName)
            .show(supportFragmentManager, WechatImportGuideDialog.TAG)
    }

    /**
     * 显示登录提示弹窗
     */
    private fun showLoginRequiredDialog() {
        ConfirmDialogs.showLoginRequired(this) {
            startActivity(Intent(this, PhoneLoginActivity::class.java))
        }
    }

    /**
     * 打开文档选择器
     */
    private fun openDocumentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            // 支持的文档类型
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/pdf",
                "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "text/plain"
            ))
        }
        // 添加转场动画
        val options = ActivityOptionsCompat.makeCustomAnimation(
            this,
            R.anim.right_in_activity,
            0
        )
        documentPickerLauncher.launch(intent, options)
    }

    /**
     * 打开图片选择器
     */
    private fun openImagePicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            // 允许选择多张图片
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        val chooserIntent = Intent.createChooser(intent, "选择图片")
        val options = ActivityOptionsCompat.makeCustomAnimation(
            this,
            R.anim.right_in_activity,
            0
        )
        imagePickerLauncher.launch(chooserIntent, options)
    }

    /**
     * 处理选中的文档
     */
    private fun handleDocumentSelected(uri: Uri) {
        val fileName = getFileName(uri)
        val mimeType = contentResolver.getType(uri)
        val fileExt = fileName.substringAfterLast('.', "").lowercase()

        // 判断文件类型
        val isPdf = mimeType == "application/pdf" || fileExt == "pdf"
        val isWord = mimeType in listOf(
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        ) || fileExt in listOf("doc", "docx")

        when {
            isPdf -> handlePdfDocumentImport(uri, fileName)
            isWord -> handleWordDocumentImport(uri, fileName)
            else -> handleOtherDocumentImport(uri, fileName)
        }
    }

    /**
     * 处理Word文档导入
     * 将Word转换为图片，然后走图片文档流程（无需AI增强）
     */
    private fun handleWordDocumentImport(uri: Uri, fileName: String) {
        val progressDialog = ProgressDialog(this).apply {
            setMessage("正在解析Word文件...")
            setCancelable(false)
            show()
        }

        val fileExt = fileName.substringAfterLast('.', "").uppercase().ifEmpty { "DOCX" }
        val importTitle = generateImportTitle(fileExt)

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    wordImportService.importWordAndCreateDocument(
                        wordUri = uri,
                        customTitle = importTitle,
                        folderId = folderId,
                        progressCallback = { progressMessage ->
                            lifecycleScope.launch(Dispatchers.Main) {
                                progressDialog.setMessage(progressMessage)
                            }
                        }
                    )
                }

                progressDialog.dismiss()

                result.onSuccess { document ->
                    Toast.makeText(this@FolderDetailActivity, "Word导入成功: ${document.title}", Toast.LENGTH_SHORT).show()
                    loadDocuments()
                    navigateToDocumentDetail(document)
                }.onFailure { error ->
                    Toast.makeText(this@FolderDetailActivity, "Word导入失败: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                progressDialog.dismiss()
                android.util.Log.e("FolderDetail", "Word import failed", e)
                Toast.makeText(this@FolderDetailActivity, "Word导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 处理PDF文档导入
     */
    private fun handlePdfDocumentImport(uri: Uri, fileName: String) {
        val progressDialog = ProgressDialog(this).apply {
            setMessage("正在解析PDF文件...")
            setCancelable(false)
            show()
        }

        // 生成导入标题：导入（PDF）时间
        val importTitle = generateImportTitle("PDF")

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    pdfImportService.importPdfAndCreateDocument(
                        pdfUri = uri,
                        customTitle = importTitle,
                        folderId = folderId, // 使用当前文件夹ID
                        progressCallback = { progressMessage ->
                            lifecycleScope.launch(Dispatchers.Main) {
                                progressDialog.setMessage(progressMessage)
                            }
                        }
                    )
                }

                progressDialog.dismiss()

                result.onSuccess { document ->
                    Toast.makeText(this@FolderDetailActivity, "PDF导入成功: ${document.title}", Toast.LENGTH_SHORT).show()
                    loadDocuments()
                    navigateToDocumentDetail(document)
                }.onFailure { error ->
                    Toast.makeText(this@FolderDetailActivity, "PDF导入失败: ${error.message}", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                progressDialog.dismiss()
                android.util.Log.e("FolderDetail", "PDF import failed", e)
                Toast.makeText(this@FolderDetailActivity, "PDF导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 跳转到文档详情页
     */
    private fun navigateToDocumentDetail(document: Document) {
        if (document.pages.isEmpty()) {
            Toast.makeText(this, "文档数据异常", Toast.LENGTH_SHORT).show()
            return
        }

        val previewImages = document.pages.map { it.imagePath }
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        val date = Date(document.createdAt)

        val intent = DocumentDetailActivity.createIntent(
            context = this,
            id = document.id,
            title = document.title,
            date = dateFormat.format(date),
            time = timeFormat.format(date),
            size = "",
            pageCount = document.pages.size,
            previewImages = previewImages,
            isFavorite = false,
            docType = document.docType  // 传递文档类型，用于Word/Excel自动切换TAB
        )
        startActivity(intent)
    }

    /**
     * 处理其他类型文档导入（非PDF）
     * Word/Excel等文件直接作为attachment保存，不需要转换
     */
    private fun handleOtherDocumentImport(uri: Uri, fileName: String) {
        lifecycleScope.launch {
            try {
                Toast.makeText(this@FolderDetailActivity, "正在导入文档: $fileName", Toast.LENGTH_SHORT).show()

                val localFile = saveUriToLocalFile(uri, fileName)
                if (localFile == null) {
                    Toast.makeText(this@FolderDetailActivity, "文件保存失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 从文件名获取文件格式和文档类型
                val fileExt = fileName.substringAfterLast('.', "").lowercase()
                val docType = getDocTypeFromExtension(fileExt)
                val mimeType = getMimeTypeFromExtension(fileExt)
                val importTitle = generateImportTitle(fileExt.uppercase().ifEmpty { "文档" })

                if (SessionManager.isLoggedIn(this@FolderDetailActivity)) {
                    val uploadResult = uploadManager.uploadFile(
                        localFilePath = localFile.absolutePath,
                        fileType = LocalFileEntity.TYPE_DOCUMENT
                    )

                    if (uploadResult.isSuccess) {
                        val result = uploadResult.getOrThrow()
                        createCloudDocument(importTitle, listOf(result.ossUrl), docType, mimeType)
                        Toast.makeText(this@FolderDetailActivity, "文档导入成功: $importTitle", Toast.LENGTH_SHORT).show()
                        loadDocuments()
                    } else {
                        Toast.makeText(this@FolderDetailActivity, OSSManager.getUserFriendlyError(uploadResult.exceptionOrNull()), Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(this@FolderDetailActivity, "请先登录以同步文档到云端", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderDetail", "Document import failed", e)
                Toast.makeText(this@FolderDetailActivity, OSSManager.getUserFriendlyError(e), Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 根据文件扩展名获取MIME类型
     */
    private fun getMimeTypeFromExtension(ext: String): String {
        return when (ext) {
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    /**
     * 根据文件扩展名获取文档类型
     */
    private fun getDocTypeFromExtension(ext: String): String {
        return when (ext) {
            "doc", "docx" -> "word"
            "xls", "xlsx" -> "excel"
            "pdf" -> "pdf"
            "txt" -> "file_other"
            else -> "file_other"
        }
    }

    /**
     * 处理选中的图片
     */
    private fun handleImageSelected(uri: Uri) {
        handleMultipleImagesSelected(listOf(uri))
    }

    /**
     * 处理选中的多张图片
     * 跳转到 ScanEditorActivity 进行AI增强处理
     */
    private fun handleMultipleImagesSelected(uris: List<Uri>) {
        lifecycleScope.launch {
            try {
                Toast.makeText(this@FolderDetailActivity, "正在准备 ${uris.size} 张图片...", Toast.LENGTH_SHORT).show()

                val localFiles = mutableListOf<File>()
                uris.forEach { uri ->
                    val fileName = getFileName(uri)
                    val localFile = saveUriToLocalFile(uri, fileName)
                    if (localFile != null) {
                        localFiles.add(localFile)
                    }
                }

                if (localFiles.isEmpty()) {
                    Toast.makeText(this@FolderDetailActivity, "图片保存失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 生成导入标题：导入（图片）时间
                val importTitle = generateImportTitle("图片")

                // 跳转到 ScanEditorActivity 进行AI增强处理
                val localPaths = localFiles.map { it.absolutePath }
                val intent = Intent(this@FolderDetailActivity, ScanEditorActivity::class.java).apply {
                    putStringArrayListExtra(
                        ScanEditorActivity.EXTRA_IMAGE_PATHS,
                        ArrayList(localPaths)
                    )
                    // 传递文件夹ID和导入标题
                    folderId?.let { putExtra(ScanEditorActivity.EXTRA_FOLDER_ID, it) }
                    putExtra(ScanEditorActivity.EXTRA_IMPORT_TITLE, importTitle)
                }
                startActivity(intent)
                overridePendingTransition(R.anim.right_in_activity, 0)

            } catch (e: Exception) {
                android.util.Log.e("FolderDetail", "Image import failed", e)
                Toast.makeText(this@FolderDetailActivity, "图片导入失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 生成导入文档标题
     * 格式：导入（文件格式）时间
     */
    private fun generateImportTitle(fileType: String): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        val timestamp = sdf.format(Date())
        return "导入（$fileType）$timestamp"
    }

    /**
     * 保存URI内容到本地文件
     */
    private fun saveUriToLocalFile(uri: Uri, fileName: String): File? {
        return try {
            val tempDir = File(FileUtil.getDocumentsDir(this), "temp")
            if (!tempDir.exists()) {
                tempDir.mkdirs()
            }

            val timestamp = System.currentTimeMillis()
            val safeFileName = fileName.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
            val localFile = File(tempDir, "${timestamp}_$safeFileName")

            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(localFile).use { output ->
                    input.copyTo(output)
                }
            }

            localFile
        } catch (e: Exception) {
            android.util.Log.e("FolderDetail", "Failed to save URI to local file", e)
            null
        }
    }

    /**
     * 创建云端文档
     * 使用 create-from-files API
     *
     * @param title 文档标题
     * @param fileUrls 文件URL列表
     * @param docType 文档类型：image, word, excel, pdf, file_other 等
     * @param mimeType 文件MIME类型，用于Word/Excel等附件类型文档
     */
    private suspend fun createCloudDocument(
        title: String,
        fileUrls: List<String>,
        docType: String = "file_other",
        mimeType: String? = null
    ) {
        try {
            val token = SessionManager.token(this)
            if (token.isNullOrEmpty()) {
                android.util.Log.e("FolderDetail", "Cannot create cloud document: No auth token")
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@FolderDetailActivity, "创建云端文档失败：未登录", Toast.LENGTH_SHORT).show()
                }
                return
            }

            val authHeader = "Bearer $token"

            // 判断是否为附件类型（Word/Excel等非图片文档需要使用attachment类型）
            val isAttachment = docType in listOf("word", "excel", "file_other")

            // 构建文件列表
            val files = fileUrls.mapIndexed { index, url ->
                CreateFromFilesFile(
                    url = url,
                    processedUrl = url,
                    pageNumber = index + 1,
                    type = if (isAttachment) "attachment" else "page",
                    mimeType = mimeType
                )
            }

            val request = CreateFromFilesRequest(
                docName = title,
                docType = docType,
                folderId = folderId?.toLongOrNull(),
                files = files
            )

            android.util.Log.d("FolderDetail", "创建云端文档: title=$title, docType=$docType, folderId=$folderId, files=${files.size}, type=${if (isAttachment) "attachment" else "page"}")

            val response = documentApi.createDocumentFromFiles(authHeader, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                android.util.Log.d("FolderDetail", "云端文档创建成功, documentId=${response.body()?.data?.documentId}")
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@FolderDetailActivity, "云端文档创建成功", Toast.LENGTH_SHORT).show()
                }
            } else {
                val errorMsg = response.body()?.message ?: response.errorBody()?.string() ?: "未知错误"
                android.util.Log.e("FolderDetail", "创建云端文档失败: $errorMsg")
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@FolderDetailActivity, "创建云端文档失败: $errorMsg", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("FolderDetail", "创建云端文档异常", e)
            withContext(Dispatchers.Main) {
                Toast.makeText(this@FolderDetailActivity, "创建云端文档异常: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 获取文件名
     */
    private fun getFileName(uri: Uri): String {
        var fileName = "未知文件"
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) {
                    fileName = cursor.getString(nameIndex)
                }
            }
        }
        return fileName
    }

    // ==================== 导出相关方法 ====================

    /**
     * 处理选中文档的导出
     * 根据文档类型执行不同的导出逻辑：
     * - 图片类型：跳转到 DocumentExportActivity
     * - 其他类型（Word/Excel/PDF等）：直接下载并分享文件
     */
    private fun handleExportDocuments(selectedDocuments: List<Document>) {
        if (selectedDocuments.isEmpty()) {
            Toast.makeText(this, "请选择要导出的文档", Toast.LENGTH_SHORT).show()
            return
        }

        // 只支持单个文档导出
        if (selectedDocuments.size > 1) {
            Toast.makeText(this, "请选择单个文档进行导出", Toast.LENGTH_SHORT).show()
            return
        }

        val document = selectedDocuments.first()
        val docType = document.docType

        // 判断文档类型
        when {
            // 图片类型或者docType为空（旧版本扫描文档）：进入导出页
            docType.isNullOrBlank() || docType == "image" -> {
                navigateToExportActivity(document)
            }
            // Word/Excel/PDF等文件类型：直接导出文件
            docType in listOf("word", "excel", "pdf", "file_other") -> {
                exportAttachmentFile(document)
            }
            // 其他情况：默认进入导出页
            else -> {
                navigateToExportActivity(document)
            }
        }
    }

    /**
     * 跳转到导出页面（用于图片类型文档）
     */
    private fun navigateToExportActivity(document: Document) {
        // 从 pages 中提取所有页面图片
        val previewImages = buildList {
            document.pages
                .sortedBy { it.order }
                .mapNotNull { page ->
                    val path = page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath
                    path.takeIf { it.isNotBlank() }
                }
                .forEach { add(it) }

            // 如果 pages 为空，使用文档级别的 thumbnailUrl 作为兜底
            if (isEmpty()) {
                document.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }

        if (previewImages.isEmpty()) {
            Toast.makeText(this, "没有可导出的图片", Toast.LENGTH_SHORT).show()
            return
        }

        val intent = DocumentExportActivity.createIntent(
            context = this,
            id = document.id,
            title = document.title,
            docType = document.docType,
            pageCount = document.pageCount,
            previewImages = previewImages
        )
        startActivity(intent)
        overridePendingTransition(R.anim.right_in_activity, 0)

        // 清除选中状态
        adapter.clearSelection()
        updateActionBarState()
    }

    /**
     * 导出附件文件（Word/Excel/PDF等）
     * 下载云端附件并通过系统分享面板分享
     */
    private fun exportAttachmentFile(document: Document) {
        val attachmentUrl = document.attachmentUrl
        val docType = document.docType

        // 对于附件类型文档，首先尝试从 attachmentUrl 获取
        // 如果没有 attachmentUrl，则从 pages 的 imagePath 获取（某些情况下附件URL存在这里）
        val fileUrl = attachmentUrl?.takeIf { it.isNotBlank() }
            ?: document.pages.firstOrNull()?.imagePath?.takeIf { it.isNotBlank() }

        if (fileUrl.isNullOrBlank()) {
            Toast.makeText(this, "无法获取文件地址", Toast.LENGTH_SHORT).show()
            return
        }

        // 检查 URL 是否是封面图标（PNG），如果是则说明没有真正的附件
        val lowerUrl = fileUrl.lowercase()
        if (lowerUrl.contains("/icons/") || (lowerUrl.endsWith(".png") && docType != "image") || lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg")) {
            // 这是封面图片，不是真正的附件，尝试跳转到导出页
            Toast.makeText(this, "此文档暂不支持直接导出，正在跳转导出页", Toast.LENGTH_SHORT).show()
            navigateToExportActivity(document)
            return
        }

        val progressDialog = ProgressDialog(this).apply {
            setMessage("正在准备文件...")
            setCancelable(false)
            show()
        }

        lifecycleScope.launch {
            try {
                val localFile = withContext(Dispatchers.IO) {
                    downloadAttachmentFile(fileUrl, document.title, docType ?: "file_other")
                }

                progressDialog.dismiss()

                if (localFile != null && localFile.exists()) {
                    shareLocalFile(localFile, docType ?: "file_other")
                    // 清除选中状态
                    adapter.clearSelection()
                    updateActionBarState()
                } else {
                    Toast.makeText(this@FolderDetailActivity, "文件下载失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                progressDialog.dismiss()
                android.util.Log.e("FolderDetail", "导出文件失败", e)
                Toast.makeText(this@FolderDetailActivity, "导出失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 下载附件文件到本地
     */
    private suspend fun downloadAttachmentFile(fileUrl: String, title: String, docType: String): File? {
        return withContext(Dispatchers.IO) {
            try {
                // 如果是本地文件，直接返回
                if (!fileUrl.startsWith("http", true)) {
                    val localFile = File(fileUrl)
                    if (localFile.exists()) {
                        return@withContext localFile
                    }
                }

                // 对 OSS URL 进行签名
                val signedUrl = if (fileUrl.contains("aliyuncs.com") || fileUrl.contains("oss-cn-")) {
                    try {
                        OSSManager.getInstance(this@FolderDetailActivity)
                            .generateSignedUrlWithAutoRefresh(fileUrl)
                    } catch (e: Exception) {
                        android.util.Log.e("FolderDetail", "签名URL失败: ${e.message}")
                        fileUrl
                    }
                } else {
                    fileUrl
                }

                // 确定文件扩展名
                val extension = when (docType) {
                    "word" -> "docx"
                    "excel" -> "xlsx"
                    "pdf" -> "pdf"
                    else -> fileUrl.substringAfterLast('.', "bin").take(10)
                }

                // 创建临时文件
                val safeTitle = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(32)
                val tempDir = File(cacheDir, "export_temp")
                if (!tempDir.exists()) {
                    tempDir.mkdirs()
                }
                val tempFile = File(tempDir, "${safeTitle}_${System.currentTimeMillis()}.$extension")

                // 下载文件
                val url = URL(signedUrl)
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 30000
                connection.readTimeout = 30000
                connection.requestMethod = "GET"

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    connection.inputStream.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    tempFile
                } else {
                    android.util.Log.e("FolderDetail", "下载失败: HTTP ${connection.responseCode}")
                    null
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderDetail", "下载文件异常", e)
                null
            }
        }
    }

    /**
     * 分享本地文件
     */
    private fun shareLocalFile(file: File, docType: String) {
        try {
            val mimeType = when (docType) {
                "word" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                "excel" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                "pdf" -> "application/pdf"
                else -> "*/*"
            }

            val uri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "导出文件"))
        } catch (e: Exception) {
            android.util.Log.e("FolderDetail", "分享文件失败", e)
            Toast.makeText(this, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
