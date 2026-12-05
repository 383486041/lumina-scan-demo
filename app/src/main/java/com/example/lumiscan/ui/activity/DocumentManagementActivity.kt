package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.data.repository.IdCardRepository
import com.example.lumiscan.data.repository.IdPhotoRepository
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.data.repository.TextExtractRepository
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.databinding.ActivityDocumentManagementBinding
import com.example.lumiscan.ui.activity.idphoto.IdPhotoExportActivity
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.ui.adapter.DocumentFragmentAdapter
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.example.lumiscan.ui.dialog.MoveToFolderDialog
import com.example.lumiscan.ui.fragment.DocumentItem
import com.example.lumiscan.domain.model.Folder
import com.example.lumiscan.data.repository.FolderRepository
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DocumentManagementActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDocumentManagementBinding
    private lateinit var adapter: DocumentFragmentAdapter
    private lateinit var recentDocumentStore: RecentDocumentStore
    private lateinit var documentRepository: DocumentRepository
    private lateinit var folderRepository: FolderRepository
    private lateinit var textExtractRepository: TextExtractRepository
    private lateinit var idCardRepository: IdCardRepository
    private lateinit var idPhotoRepository: IdPhotoRepository

    private var initialSelectedDocumentId: String? = null
    private var isAllSelected = false

    // 保存完整的文档列表用于搜索过滤
    private var allDocumentItems: List<DocumentItem> = emptyList()
    private var currentSearchQuery: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDocumentManagementBinding.inflate(layoutInflater)
        setContentView(binding.root)

        initialSelectedDocumentId = intent.getStringExtra(EXTRA_INITIAL_SELECTED_ID)
        recentDocumentStore = RecentDocumentStore.getInstance(this)
        documentRepository = DocumentRepository(this)
        folderRepository = FolderRepository(this)
        textExtractRepository = TextExtractRepository.getInstance(this)
        idCardRepository = IdCardRepository.getInstance(this)
        idPhotoRepository = IdPhotoRepository.getInstance(this)

        setupRecyclerView()
        setupListeners()
        observeDocuments()

        // 文档管理页需要显示所有文档（无50个限制）
        recentDocumentStore.refreshAllAsync()
    }

    private fun setupRecyclerView() {
        adapter = DocumentFragmentAdapter()
        binding.rvDocuments.layoutManager = LinearLayoutManager(this)
        binding.rvDocuments.adapter = adapter

        // 点击Item切换选中状态
        adapter.setOnItemClickListener { document, position ->
            toggleDocumentSelection(document, position)
        }

        // 勾选框切换
        adapter.setOnSelectChangeListener { _, _, _ ->
            updateSelectionUI()
        }
    }

    private fun setupListeners() {
        binding.tvCancel.setOnClickListener {
            finish()
        }

        binding.tvSelectAll.setOnClickListener {
            toggleSelectAll()
        }

        // 搜索框实时搜索
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                currentSearchQuery = s?.toString()?.trim() ?: ""
                filterDocuments()
            }
        })

        // 键盘搜索按钮
        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                currentSearchQuery = binding.etSearch.text.toString().trim()
                filterDocuments()
                // 隐藏键盘
                binding.etSearch.clearFocus()
                true
            } else {
                false
            }
        }

        binding.llActionMove.setOnClickListener {
            val selected = adapter.getSelectedDocuments()
            if (selected.isNotEmpty()) {
                if (selected.any { isIdPhotoDocument(it) }) {
                    showToast("证件照不支持移动到文档文件夹")
                    return@setOnClickListener
                }
                showMoveToFolderDialog(selected)
            } else {
                showToast("请至少选择一个文档")
            }
        }

        binding.llActionCopy.setOnClickListener {
            showToast("复制功能开发中")
        }

        binding.llActionRename.setOnClickListener {
            val selected = adapter.getSelectedDocuments()
            if (selected.size == 1) {
                showRenameDialog(selected[0])
            } else {
                showToast("请选择一个文档进行重命名")
            }
        }

        binding.llActionDelete.setOnClickListener {
            val selected = adapter.getSelectedDocuments()
            if (selected.isNotEmpty()) {
                showDeleteConfirmDialog(selected)
            } else {
                showToast("请至少选择一个文档")
            }
        }

        binding.btnExport.setOnClickListener {
            val selected = adapter.getSelectedDocuments()
            if (selected.size != 1) {
                showToast("请选择一个文档进行导出")
                return@setOnClickListener
            }
            exportDocument(selected[0])
        }
    }

    private fun observeDocuments() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                recentDocumentStore.documents.collectLatest { documents ->
                    val documentItems = documents.sortedByDescending {
                        if (it.updatedAt > 0) it.updatedAt else it.createdAt
                    }.map { doc ->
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
                            isFavorite = doc.isFavorite,
                            isSelected = false, // 默认不选中
                            documentType = doc.documentType,
                            ocrContent = doc.ocrContent,
                            docType = doc.docType,
                            idPhotoId = doc.idPhotoId
                        )
                    }

                    // 如果是初次加载且有初始选中的ID
                    if (initialSelectedDocumentId != null) {
                        documentItems.forEach {
                            if (it.stringId == initialSelectedDocumentId) {
                                it.isSelected = true
                            }
                        }
                        initialSelectedDocumentId = null
                    }

                    // 保存完整列表
                    allDocumentItems = documentItems
                    // 应用搜索过滤
                    filterDocuments()
                }
            }
        }
    }

    private fun toggleDocumentSelection(document: DocumentItem, position: Int) {
        document.isSelected = !document.isSelected
        adapter.notifyItemChanged(position)
        updateSelectionUI()
    }

    private fun updateSelectionUI() {
        val selectedCount = adapter.getSelectedDocuments().size
        binding.tvSelectedCount.text = "已选择 $selectedCount 项"

        val allCount = adapter.itemCount
        isAllSelected = allCount > 0 && selectedCount == allCount
        binding.tvSelectAll.text = if (isAllSelected) "取消全选" else "全选"

        // 导出按钮：只有选中1个文件时才可点击
        binding.btnExport.isEnabled = selectedCount == 1
    }

    /**
     * 根据搜索关键字过滤文档列表
     */
    private fun filterDocuments() {
        val filteredList = if (currentSearchQuery.isEmpty()) {
            allDocumentItems
        } else {
            allDocumentItems.filter { document ->
                // 搜索标题
                document.title.contains(currentSearchQuery, ignoreCase = true) ||
                // 搜索 OCR 内容（如果有）
                (document.ocrContent?.contains(currentSearchQuery, ignoreCase = true) == true)
            }
        }
        adapter.submitList(filteredList)
        updateSelectionUI()

        // 显示/隐藏空状态（仅当无任何文档时显示）
        binding.llEmptyState.isVisible = filteredList.isEmpty() && allDocumentItems.isEmpty()
    }

    private fun toggleSelectAll() {
        if (isAllSelected) {
            adapter.selectAll(false)
        } else {
            adapter.selectAll(true)
        }
        isAllSelected = !isAllSelected
        updateSelectionUI()
    }

    private fun showDeleteConfirmDialog(selectedDocuments: List<DocumentItem>) {
        ConfirmDialogs.showDelete(
            context = this,
            message = "确定要删除选中的 ${selectedDocuments.size} 个文档吗？此操作不可恢复。"
        ) {
            performDelete(selectedDocuments)
        }
    }

    private fun performDelete(selectedDocuments: List<DocumentItem>) {
        lifecycleScope.launch {
            try {
                val deletedDocumentIds = mutableListOf<String>()
                var successCount = 0
                var failCount = 0

                val idPhotoDocs = selectedDocuments.filter { isIdPhotoDocument(it) }
                val nonIdPhotoDocs = selectedDocuments.filterNot { isIdPhotoDocument(it) }

                // 1. 删除证件照文档（仓库内统一执行远端删除+本地占位级联清理）
                if (idPhotoDocs.isNotEmpty()) {
                    idPhotoDocs.forEach { document ->
                        val idPhotoId = resolveIdPhotoId(document)
                        if (idPhotoId == null) {
                            failCount++
                            android.util.Log.w("DocumentManagement", "删除证件照失败：缺少有效ID, docId=${document.stringId}")
                            return@forEach
                        }

                        val deleteIdPhotoResult = idPhotoRepository.deleteIdPhoto(idPhotoId)
                        if (deleteIdPhotoResult.isSuccess) {
                            deletedDocumentIds.add(document.stringId)
                            successCount++
                        } else {
                            failCount++
                            android.util.Log.e(
                                "DocumentManagement",
                                "删除证件照失败: idPhotoId=$idPhotoId, reason=${deleteIdPhotoResult.exceptionOrNull()?.message}"
                            )
                        }
                    }
                }

                // 2. 区分普通文档、文字提取文档、证件扫描文档和去水印文档
                val textExtractDocs = nonIdPhotoDocs.filter { it.documentType == DocumentType.TEXT_EXTRACT }
                val idCardDocs = nonIdPhotoDocs.filter { it.documentType == DocumentType.ID_CARD }
                val watermarkDocs = nonIdPhotoDocs.filter { it.documentType == DocumentType.WATERMARK_REMOVE }
                val normalDocs = nonIdPhotoDocs.filter { it.documentType == DocumentType.NORMAL }

                // 删除文字提取文档（从本地 text_extracts 表和云端）
                if (textExtractDocs.isNotEmpty()) {
                    val textExtractIds = textExtractDocs.map { it.stringId }
                    android.util.Log.d("DocumentManagement", "🔵 删除文字提取文档: $textExtractIds")
                    val textResult = textExtractRepository.deleteByIds(textExtractIds)
                    if (textResult.isFailure) {
                        android.util.Log.w("DocumentManagement", "本地text_extracts表删除失败(可忽略): ${textResult.exceptionOrNull()?.message}")
                    }
                    val cloudResult = documentRepository.batchDeleteDocumentsByStringIds(textExtractIds)
                    if (cloudResult.isSuccess) {
                        deletedDocumentIds.addAll(textExtractIds)
                        successCount += textExtractIds.size
                    } else {
                        failCount += textExtractIds.size
                        android.util.Log.e("DocumentManagement", "删除文字提取云端文档失败: ${cloudResult.exceptionOrNull()?.message}")
                    }
                }

                // 删除证件扫描文档（从本地 id_cards 表和云端）
                if (idCardDocs.isNotEmpty()) {
                    val idCardIds = idCardDocs.map { it.stringId }
                    android.util.Log.d("DocumentManagement", "🟢 删除证件文档: $idCardIds")
                    val idCardResult = idCardRepository.deleteByIds(idCardIds)
                    if (idCardResult.isFailure) {
                        android.util.Log.w("DocumentManagement", "本地id_cards表删除失败(可忽略): ${idCardResult.exceptionOrNull()?.message}")
                    }
                    val cloudResult = documentRepository.batchDeleteDocumentsByStringIds(idCardIds)
                    if (cloudResult.isSuccess) {
                        deletedDocumentIds.addAll(idCardIds)
                        successCount += idCardIds.size
                    } else {
                        failCount += idCardIds.size
                        android.util.Log.e("DocumentManagement", "删除证件云端文档失败: ${cloudResult.exceptionOrNull()?.message}")
                    }
                }

                // 删除去水印文档（从 documents 表和云端）
                if (watermarkDocs.isNotEmpty()) {
                    val watermarkIds = watermarkDocs.map { it.stringId }
                    android.util.Log.d("DocumentManagement", "🟣 删除去水印文档: $watermarkIds")
                    val watermarkResult = documentRepository.batchDeleteDocumentsByStringIds(watermarkIds)
                    if (watermarkResult.isSuccess) {
                        deletedDocumentIds.addAll(watermarkIds)
                        successCount += watermarkIds.size
                    } else {
                        failCount += watermarkIds.size
                        android.util.Log.e("DocumentManagement", "删除去水印文档失败: ${watermarkResult.exceptionOrNull()?.message}")
                    }
                }

                // 删除普通文档（从 documents 表和云端）
                if (normalDocs.isNotEmpty()) {
                    val normalIds = normalDocs.map { it.stringId }
                    android.util.Log.d("DocumentManagement", "🟠 删除普通文档: $normalIds")
                    val normalResult = documentRepository.batchDeleteDocumentsByStringIds(normalIds)
                    if (normalResult.isSuccess) {
                        deletedDocumentIds.addAll(normalIds)
                        successCount += normalIds.size
                    } else {
                        failCount += normalIds.size
                        android.util.Log.e("DocumentManagement", "删除普通文档失败: ${normalResult.exceptionOrNull()?.message}")
                    }
                }

                if (deletedDocumentIds.isNotEmpty()) {
                    recentDocumentStore.markDeleted(deletedDocumentIds.distinct())
                }

                when {
                    successCount > 0 && failCount == 0 -> showToast("成功删除 $successCount 个文档")
                    successCount > 0 -> showToast("删除完成：成功 $successCount 个，失败 $failCount 个")
                    else -> showToast("删除失败，请重试")
                }

                recentDocumentStore.refreshAsync()
            } catch (e: Exception) {
                showToast("删除异常: ${e.message}")
            }
        }
    }
    
    private fun showRenameDialog(document: DocumentItem) {
        val dialogView = layoutInflater.inflate(com.example.lumiscan.R.layout.dialog_rename, null)
        val etName = dialogView.findViewById<android.widget.EditText>(com.example.lumiscan.R.id.et_name)
        val btnCancel = dialogView.findViewById<android.widget.Button>(com.example.lumiscan.R.id.btn_cancel)
        val btnConfirm = dialogView.findViewById<android.widget.Button>(com.example.lumiscan.R.id.btn_confirm)

        // 设置当前文档标题
        etName.setText(document.title)
        etName.setSelection(document.title.length)

        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        btnConfirm.setOnClickListener {
            val newName = etName.text.toString().trim()
            if (newName.isBlank()) {
                showToast("文件名不能为空")
                return@setOnClickListener
            }
            if (newName == document.title) {
                dialog.dismiss()
                return@setOnClickListener
            }

            // 执行重命名
            performRename(document, newName)
            dialog.dismiss()
        }

        dialog.show()
    }
    
    private fun performRename(document: DocumentItem, newName: String) {
        lifecycleScope.launch {
            try {
                val result = if (isIdPhotoDocument(document)) {
                    val idPhotoId = resolveIdPhotoId(document)
                    if (idPhotoId == null) {
                        Result.failure(Exception("证件照ID缺失，暂不支持重命名"))
                    } else {
                        idPhotoRepository.renameIdPhotoTitle(idPhotoId, newName)
                    }
                } else {
                    when (document.documentType) {
                        DocumentType.TEXT_EXTRACT -> {
                            // 文字提取文档重命名
                            textExtractRepository.rename(document.stringId, newName)
                        }
                        DocumentType.ID_CARD -> {
                            // 证件扫描文档重命名：优先本地 id_cards，找不到时回退到 documents（云端同步文档）
                            renameIdCardDocumentWithFallback(document.stringId, newName)
                        }
                        else -> {
                            // 普通文档重命名
                            documentRepository.renameDocument(document.stringId, newName)
                        }
                    }
                }

                result.onSuccess {
                    // 更新本地缓存
                    recentDocumentStore.updateDocumentTitle(document.stringId, newName)
                    showToast("重命名成功")
                }.onFailure { error ->
                    showToast(error.message ?: "重命名失败")
                }
            } catch (e: Exception) {
                showToast("重命名失败: ${e.message}")
            }
        }
    }

    private suspend fun renameIdCardDocumentWithFallback(documentId: String, newName: String): Result<Unit> {
        val localResult = idCardRepository.rename(documentId, newName)
        if (localResult.isSuccess) {
            return localResult
        }

        val localErrorMessage = localResult.exceptionOrNull()?.message.orEmpty()
        if (!localErrorMessage.contains("文档不存在")) {
            return localResult
        }

        android.util.Log.w("DocumentManagement", "证件文档不在本地id_cards，尝试云端重命名: id=$documentId")
        val cloudResult = documentRepository.renameDocument(documentId, newName)
        return cloudResult.fold(
            onSuccess = { Result.success(Unit) },
            onFailure = { cloudError ->
                val message = if (localErrorMessage.isNotBlank()) {
                    "本地重命名失败: $localErrorMessage；云端重命名失败: ${cloudError.message ?: "未知错误"}"
                } else {
                    cloudError.message ?: "重命名失败"
                }
                Result.failure(Exception(message, cloudError))
            }
        )
    }

    private fun formatDate(timestamp: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(timestamp))
    }

    private fun formatTime(timestamp: Long): String {
        val sdf = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        return sdf.format(java.util.Date(timestamp))
    }

    /**
     * 格式化文件大小（使用 API 返回的 file_size）
     */
    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes <= 0 -> "0B"
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> String.format("%.1fKB", bytes / 1024.0)
            bytes < 1024 * 1024 * 1024 -> String.format("%.2fMB", bytes / (1024.0 * 1024.0))
            else -> String.format("%.2fGB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    private fun showMoveToFolderDialog(selectedDocuments: List<DocumentItem>) {
        lifecycleScope.launch {
            // 获取云端文件夹列表
            val result = folderRepository.getFolders()
            result.onSuccess { folders ->
                val dialog = MoveToFolderDialog.newInstance()
                dialog.setFolders(folders)
                dialog.setOnFolderSelectedListener { folder ->
                    performMove(selectedDocuments, folder)
                }
                dialog.show(supportFragmentManager, MoveToFolderDialog.TAG)
            }.onFailure { e ->
                showToast("获取文件夹列表失败: ${e.message}")
            }
        }
    }

    private fun performMove(selectedDocuments: List<DocumentItem>, targetFolder: Folder) {
        lifecycleScope.launch {
            try {
                if (selectedDocuments.any { isIdPhotoDocument(it) }) {
                    showToast("证件照不支持移动到文档文件夹")
                    return@launch
                }
                val documentIds = selectedDocuments.map { it.stringId }
                // 使用云端文件夹ID
                val result = folderRepository.moveDocumentsToFolder(documentIds, targetFolder.id)
                if (result.isSuccess) {
                    showToast("已移动 ${selectedDocuments.size} 个文档到「${targetFolder.name}」")
                    // 取消选中状态
                    adapter.selectAll(false)
                    updateSelectionUI()
                    // 刷新文档列表
                    recentDocumentStore.refreshAsync()
                } else {
                    showToast("移动失败: ${result.exceptionOrNull()?.message}")
                }
            } catch (e: Exception) {
                showToast("移动异常: ${e.message}")
            }
        }
    }

    /**
     * 导出选中的文档
     */
    private fun exportDocument(document: DocumentItem) {
        // 检查登录状态
        if (!SessionManager.isLoggedIn(this)) {
            showLoginDialog {
                // 登录成功后执行导出
                navigateToExport(document)
            }
            return
        }
        navigateToExport(document)
    }

    /**
     * 显示登录对话框
     */
    private fun showLoginDialog(onSuccess: (() -> Unit)? = null) {
        val dialog = LoginBottomSheetDialogFragment()
        dialog.onLoginSuccess = {
            onSuccess?.invoke()
        }
        dialog.show(supportFragmentManager, "LoginBottomSheet")
    }

    /**
     * 跳转到导出界面
     * 如果 previewImages 数量不足（可能只有封面图），先从详情 API 获取完整的页面数据
     */
    private fun navigateToExport(document: DocumentItem) {
        if (isIdPhotoDocument(document)) {
            val idPhotoId = resolveIdPhotoId(document)
            if (idPhotoId == null) {
                showToast("证件照ID缺失，无法导出")
                return
            }
            startIdPhotoExportActivity(idPhotoId, document.previewImages.firstOrNull())
            return
        }

        // 检查是否有足够的图片：
        // - previewImages 不为空
        // - 且图片数量 >= pageCount（表示有完整的页面数据）
        // - 或者 pageCount <= 1（单页文档，一张图就够了）
        val hasEnoughImages = document.previewImages.isNotEmpty() &&
            (document.previewImages.size >= document.pageCount || document.pageCount <= 1)

        if (hasEnoughImages) {
            startExportActivity(document.stringId, document.title, document.pageCount, document.previewImages, document.docType)
            return
        }

        // previewImages 不足（可能只有封面图），需要先获取文档详情
        lifecycleScope.launch {
            try {
                val fullDocument = documentRepository.getDocument(document.stringId, forceRefresh = true)
                if (fullDocument != null && fullDocument.pages.isNotEmpty()) {
                    // 获取所有页面的图片路径
                    val previewImages = fullDocument.pages
                        .sortedBy { it.order }
                        .mapNotNull { page ->
                            // 优先使用缩略图，没有则使用原图
                            (page.thumbPath?.takeIf { it.isNotBlank() } ?: page.imagePath)
                                .takeIf { it.isNotBlank() }
                        }

                    if (previewImages.isNotEmpty()) {
                        startExportActivity(
                            document.stringId,
                            fullDocument.title.ifBlank { document.title },
                            fullDocument.pageCount.coerceAtLeast(previewImages.size),
                            previewImages,
                            fullDocument.docType
                        )
                    } else {
                        showToast("文档暂无可导出的图片")
                    }
                } else {
                    showToast("无法获取文档详情")
                }
            } catch (e: Exception) {
                android.util.Log.e("DocumentManagement", "获取文档详情失败", e)
                showToast("获取文档详情失败: ${e.message}")
            }
        }
    }

    /**
     * 启动导出界面
     */
    private fun startExportActivity(documentId: String, title: String, pageCount: Int, previewImages: List<String>, docType: String?) {
        val exportIntent = DocumentExportActivity.createIntent(
            this,
            documentId,
            title,
            docType = docType,
            pageCount = pageCount.coerceAtLeast(1),
            previewImages = previewImages
        )
        startActivity(exportIntent)
    }

    private fun startIdPhotoExportActivity(idPhotoId: Int, previewUrl: String?) {
        val exportIntent = Intent(this, IdPhotoExportActivity::class.java).apply {
            putExtra("ID_PHOTO_ID", idPhotoId)
            if (!previewUrl.isNullOrBlank()) {
                putExtra("PREVIEW_URL", previewUrl)
            }
        }
        startActivity(exportIntent)
    }

    private fun isIdPhotoDocument(document: DocumentItem): Boolean {
        return document.docType == "id_photo" || document.stringId.startsWith("id_photo_")
    }

    private fun resolveIdPhotoId(document: DocumentItem): Int? {
        document.idPhotoId?.takeIf { it > 0 }?.let { return it }
        val prefix = "id_photo_"
        if (!document.stringId.startsWith(prefix)) return null
        return document.stringId.removePrefix(prefix).toIntOrNull()?.takeIf { it > 0 }
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_INITIAL_SELECTED_ID = "extra_initial_selected_id"

        fun start(context: Context, initialSelectedId: String? = null) {
            val intent = Intent(context, DocumentManagementActivity::class.java)
            if (initialSelectedId != null) {
                intent.putExtra(EXTRA_INITIAL_SELECTED_ID, initialSelectedId)
            }
            context.startActivity(intent)
        }
    }
}
