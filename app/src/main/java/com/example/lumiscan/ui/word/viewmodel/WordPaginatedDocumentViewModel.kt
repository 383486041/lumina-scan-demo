package com.example.lumiscan.ui.word.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.lumiscan.ui.word.model.*
import com.example.lumiscan.ui.word.repository.WordPaginatedRepository
import com.example.lumiscan.ui.word.session.EditSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Word 分页文档 ViewModel
 */
class WordPaginatedDocumentViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "WordPaginatedVM"
    }

    private val repository = WordPaginatedRepository(application)
    private var lastLoadedDocumentId: String? = null
    private var hasForcedParseForCurrentDoc = false

    // ========== Document State ==========

    private val _document = MutableStateFlow<WordPaginatedDocument?>(null)
    val document: StateFlow<WordPaginatedDocument?> = _document.asStateFlow()

    // ========== UI State ==========

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _successMessage = MutableStateFlow<String?>(null)
    val successMessage: StateFlow<String?> = _successMessage.asStateFlow()

    // ========== Navigation State ==========

    private val _currentPageIndex = MutableStateFlow(0)
    val currentPageIndex: StateFlow<Int> = _currentPageIndex.asStateFlow()

    // ========== Edit Session ==========

    val paragraphEditSession = EditSession()
    val cellEditSession = EditSession()

    private val _activeParagraphBlockId = MutableStateFlow<String?>(null)
    val activeParagraphBlockId: StateFlow<String?> = _activeParagraphBlockId.asStateFlow()

    private val _activeCellId = MutableStateFlow<String?>(null)  // "blockId:rowIndex:cellIndex"
    val activeCellId: StateFlow<String?> = _activeCellId.asStateFlow()

    // ========== Dirty Flag ==========

    private val _hasUnsavedChanges = MutableStateFlow(false)
    val hasUnsavedChanges: StateFlow<Boolean> = _hasUnsavedChanges.asStateFlow()

    // ========== Document Operations ==========

    /**
     * 加载文档
     */
    fun loadDocument(documentId: String, forceParse: Boolean = false) {
        viewModelScope.launch {
            if (documentId != lastLoadedDocumentId) {
                lastLoadedDocumentId = documentId
                hasForcedParseForCurrentDoc = false
            }
            _isLoading.value = true
            _errorMessage.value = null
            var shouldRetry = false

            repository.getOrParseDocument(documentId, forceParse)
                .onSuccess { doc ->
                    _document.value = doc
                    _currentPageIndex.value = 0
                    _hasUnsavedChanges.value = false
                    Log.d(TAG, "文档加载成功: ${doc.pageCount} 页")
                }
                .onFailure { error ->
                    if (!forceParse && !hasForcedParseForCurrentDoc && shouldForceParse(error)) {
                        hasForcedParseForCurrentDoc = true
                        shouldRetry = true
                        loadDocument(documentId, forceParse = true)
                        return@onFailure
                    }
                    _errorMessage.value = error.message ?: "加载失败"
                    Log.e(TAG, "文档加载失败", error)
                }

            if (!shouldRetry) {
                _isLoading.value = false
            }
        }
    }

    private fun shouldForceParse(error: Throwable): Boolean {
        val message = error.message ?: return false
        return message.contains("未找到分页编辑 JSON") || message.contains("解析文档失败")
    }

    /**
     * 保存文档
     */
    fun saveDocument(documentId: String) {
        val doc = _document.value ?: return

        viewModelScope.launch {
            _isSaving.value = true

            repository.saveDocument(documentId, doc)
                .onSuccess {
                    _hasUnsavedChanges.value = false
                    _successMessage.value = "保存成功"
                    Log.d(TAG, "文档保存成功")
                }
                .onFailure { error ->
                    _errorMessage.value = "保存失败: ${error.message}"
                    Log.e(TAG, "文档保存失败", error)
                }

            _isSaving.value = false
        }
    }

    /**
     * 重新分页
     */
    fun repaginate(documentId: String) {
        viewModelScope.launch {
            _isLoading.value = true

            repository.repaginate(documentId)
                .onSuccess { newPages ->
                    val doc = _document.value
                    if (doc != null) {
                        _document.value = doc.copy(pages = newPages)
                        _currentPageIndex.value = 0
                    }
                    _successMessage.value = "分页已更新"
                }
                .onFailure { error ->
                    _errorMessage.value = "分页失败: ${error.message}"
                }

            _isLoading.value = false
        }
    }

    // ========== Paragraph Operations ==========

    /**
     * 更新段落文本
     */
    fun updateParagraphText(blockId: String, newText: String) {
        val doc = _document.value ?: return
        val block = doc.blocks[blockId]
        if (block !is WordPaginatedParagraph) return

        val updatedParagraph = block.withNewText(newText)
        _document.value = doc.updateParagraph(blockId, updatedParagraph)
        _hasUnsavedChanges.value = true
    }

    /**
     * 更新段落对齐方式
     */
    fun updateParagraphAlignment(blockId: String, alignment: String) {
        val doc = _document.value ?: return
        val block = doc.blocks[blockId]
        if (block !is WordPaginatedParagraph) return

        val updatedParagraph = block.withAlignment(alignment)
        _document.value = doc.updateParagraph(blockId, updatedParagraph)
        _hasUnsavedChanges.value = true
    }

    /**
     * 更新段落 Run 样式
     */
    fun updateRunStyle(
        blockId: String,
        runIndex: Int,
        bold: Boolean? = null,
        italic: Boolean? = null,
        underline: Boolean? = null,
        color: String? = null,
        fontSize: Double? = null
    ) {
        val doc = _document.value ?: return
        val block = doc.blocks[blockId]
        if (block !is WordPaginatedParagraph) return

        val updatedParagraph = block.updateRunStyle(runIndex, bold, italic, underline, color, fontSize)
        _document.value = doc.updateParagraph(blockId, updatedParagraph)
        _hasUnsavedChanges.value = true
    }

    // ========== Table Operations ==========

    /**
     * 更新表格单元格文本
     */
    fun updateTableCellText(blockId: String, rowIndex: Int, cellIndex: Int, newText: String) {
        val doc = _document.value ?: return
        val block = doc.blocks[blockId]
        if (block !is WordPaginatedTable) return

        val updatedTable = block.updateCell(rowIndex, cellIndex, newText)
        _document.value = doc.updateTable(blockId, updatedTable)
        _hasUnsavedChanges.value = true
    }

    // ========== Edit Session Management ==========

    /**
     * 开始编辑段落
     */
    fun startParagraphEdit(blockId: String) {
        endAllEditing()
        _activeParagraphBlockId.value = blockId
        paragraphEditSession.begin(blockId)

        // 获取当前段落文本
        val doc = _document.value ?: return
        val block = doc.blocks[blockId]
        if (block is WordPaginatedParagraph) {
            paragraphEditSession.updateText(block.plainText)
        }
    }

    /**
     * 开始编辑表格单元格
     */
    fun startCellEdit(blockId: String, rowIndex: Int, cellIndex: Int) {
        endAllEditing()
        val cellId = "$blockId:$rowIndex:$cellIndex"
        _activeCellId.value = cellId
        cellEditSession.begin(cellId)

        // 获取当前单元格文本
        val doc = _document.value ?: return
        val block = doc.blocks[blockId]
        if (block is WordPaginatedTable) {
            val cell = block.rows.getOrNull(rowIndex)?.cells?.getOrNull(cellIndex)
            if (cell != null) {
                cellEditSession.updateText(cell.plainText)
            }
        }
    }

    /**
     * 结束所有编辑
     */
    fun endAllEditing() {
        // 保存段落编辑
        if (_activeParagraphBlockId.value != null) {
            val blockId = _activeParagraphBlockId.value!!
            val currentText = paragraphEditSession.currentText
            updateParagraphText(blockId, currentText)
            _activeParagraphBlockId.value = null
            paragraphEditSession.end()
        }

        // 保存单元格编辑
        if (_activeCellId.value != null) {
            val cellId = _activeCellId.value!!
            val currentText = cellEditSession.currentText
            val parts = cellId.split(":")
            if (parts.size == 3) {
                val blockId = parts[0]
                val rowIndex = parts[1].toIntOrNull() ?: return
                val cellIndex = parts[2].toIntOrNull() ?: return
                updateTableCellText(blockId, rowIndex, cellIndex, currentText)
            }
            _activeCellId.value = null
            cellEditSession.end()
        }
    }

    /**
     * 更新段落编辑中的文本
     */
    fun updateParagraphDraftText(text: String) {
        paragraphEditSession.updateText(text)
        val blockId = _activeParagraphBlockId.value ?: return
        val doc = _document.value ?: return
        val block = doc.blocks[blockId] as? WordPaginatedParagraph ?: return
        if (block.plainText == text) return

        val updatedParagraph = block.withNewText(text)
        _document.value = doc.updateParagraph(blockId, updatedParagraph)
        _hasUnsavedChanges.value = true
    }

    /**
     * 更新单元格编辑中的文本
     */
    fun updateCellDraftText(text: String) {
        cellEditSession.updateText(text)
        val cellId = _activeCellId.value ?: return
        val parts = cellId.split(":")
        if (parts.size != 3) return
        val blockId = parts[0]
        val rowIndex = parts[1].toIntOrNull() ?: return
        val cellIndex = parts[2].toIntOrNull() ?: return
        val doc = _document.value ?: return
        val block = doc.blocks[blockId] as? WordPaginatedTable ?: return
        val currentCell = block.rows.getOrNull(rowIndex)?.cells?.getOrNull(cellIndex) ?: return
        if (currentCell.plainText == text) return

        val updatedTable = block.updateCell(rowIndex, cellIndex, text)
        _document.value = doc.updateTable(blockId, updatedTable)
        _hasUnsavedChanges.value = true
    }

    // ========== Navigation ==========

    /**
     * 设置当前页码
     */
    fun setCurrentPage(index: Int) {
        val doc = _document.value ?: return
        _currentPageIndex.value = index.coerceIn(0, maxOf(0, doc.pages.size - 1))
    }

    /**
     * 下一页
     */
    fun nextPage() {
        val doc = _document.value ?: return
        if (_currentPageIndex.value < doc.pages.size - 1) {
            _currentPageIndex.value++
        }
    }

    /**
     * 上一页
     */
    fun previousPage() {
        if (_currentPageIndex.value > 0) {
            _currentPageIndex.value--
        }
    }

    // ========== Message Handling ==========

    /**
     * 清除错误消息
     */
    fun clearError() {
        _errorMessage.value = null
    }

    /**
     * 清除成功消息
     */
    fun clearSuccess() {
        _successMessage.value = null
    }

    // ========== Helper Methods ==========

    /**
     * 获取段落块
     */
    fun getParagraph(blockId: String): WordPaginatedParagraph? {
        val doc = _document.value ?: return null
        return doc.blocks[blockId] as? WordPaginatedParagraph
    }

    /**
     * 获取表格块
     */
    fun getTable(blockId: String): WordPaginatedTable? {
        val doc = _document.value ?: return null
        return doc.blocks[blockId] as? WordPaginatedTable
    }
}
