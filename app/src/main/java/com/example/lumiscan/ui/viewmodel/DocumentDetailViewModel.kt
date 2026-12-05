package com.example.lumiscan.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.lumiscan.core.manager.DocumentImageProvider
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.repository.DocumentRepository
import com.example.lumiscan.data.repository.ExportRepository
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.data.service.LocalOfficePreviewService
import com.example.lumiscan.data.service.PdfService
import com.example.lumiscan.domain.model.PageUpdateItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * UI State for Document Detail Screen
 */
data class DocumentDetailUiState(
    val isLoading: Boolean = false,
    val loadingMessage: String = "",
    val error: String? = null,
    val documentId: String = "",  // 文档ID（可能从本地UUID变为云端ID）
    val documentTitle: String = "",
    val previewImages: List<String> = emptyList(),
    val fullResolutionImages: List<String> = emptyList(),
    val currentTab: Int = 0, // 0: Image, 1: PDF, 2: Word, 3: Excel
    val isFavorite: Boolean = false,
    val isEnhancing: Boolean = false,
    val isFromScan: Boolean = false  // 标记是否来自扫描（同步完成后变为false）
)

class DocumentDetailViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "DocumentDetailViewModel"
    }

    private val _uiState = MutableLiveData(DocumentDetailUiState())
    val uiState: LiveData<DocumentDetailUiState> = _uiState

    // Repositories & Services
    private val documentRepository = DocumentRepository(application)
    private val recentDocumentStore = RecentDocumentStore.getInstance(application)
    private val pdfService = PdfService(application)
    private val exportRepository = ExportRepository(application)
    private val ossManager = OSSManager.getInstance(application)
    private val imageProvider = DocumentImageProvider.getInstance(application)
    private val localOfficePreviewService = LocalOfficePreviewService(application)
    private val documentDao = AppDatabase.getDatabase(application).documentDao()
    private val fileUploadManager = FileUploadManager.getInstance(application)

    // Internal State for Files
    var documentId: String = ""
    var docType: String? = null  // 文档类型：image, word, excel, pdf
    var currentPdfFile: File? = null
    var currentWordFile: File? = null
    var currentExcelFile: File? = null

    // Cache Directories
    private val pdfCacheDir by lazy { File(application.filesDir, "pdf_files").apply { mkdirs() } }
    private val wordCacheDir by lazy { File(application.filesDir, "word_files").apply { mkdirs() } }
    private val excelCacheDir by lazy { File(application.filesDir, "excel_files").apply { mkdirs() } }

    fun initData(
        id: String,
        title: String,
        images: List<String>,
        favorite: Boolean,
        needEnhance: Boolean,
        docType: String? = null,
        fromScan: Boolean = false
    ) {
        documentId = id
        this.docType = docType
        _uiState.value = _uiState.value?.copy(
            documentId = id,
            documentTitle = title,
            previewImages = images,
            fullResolutionImages = images, // Initially same as preview
            isFavorite = favorite,
            isFromScan = fromScan && needEnhance  // 只有从扫描进入且需要增强时才标记
        )

        // 不再自动开始增强处理，由 Activity 检查登录状态后手动调用
        // 登录检查逻辑移至 DocumentDetailActivity
        // 增强处理逻辑也已移至 DocumentDetailActivity.startBackgroundEnhance()
    }

    fun toggleFavorite() {
        if (documentId.isBlank()) return
        
        viewModelScope.launch {
            val result = documentRepository.toggleFavorite(documentId)
            result.onSuccess { newFavoriteState ->
                _uiState.value = _uiState.value?.copy(isFavorite = newFavoriteState)
                
                // Update Recent Store
                recentDocumentStore.updateFavoriteState(documentId, newFavoriteState)
            }
        }
    }

    fun updatePages(newImages: List<String>, newFullResolutionImages: List<String>) {
        val fullImages = if (newFullResolutionImages.isNotEmpty()) {
            newFullResolutionImages
        } else {
            newImages
        }
        _uiState.value = _uiState.value?.copy(
            previewImages = newImages,
            fullResolutionImages = fullImages
        )
        // Clear caches because content changed
        clearDocumentCache()
        
        viewModelScope.launch {
             val id = documentId.ifBlank { _uiState.value?.documentTitle ?: "" }
             documentRepository.updateDocumentPages(id, fullImages)
        }
    }

    /**
     * 更新页面列表。立即更新 UI 状态，DB + 云端同步在后台进行。
     * 页面数据以内存为准，不依赖本地 DB 读取。
     */
    fun updatePagesWithItems(items: List<PageUpdateItem>, deletedCloudIds: List<Long> = emptyList()) {
        val previewImages = items.map { it.thumbPath ?: it.imagePath }
        val fullImages = items.map { it.imagePath }
        _uiState.value = _uiState.value?.copy(
            previewImages = previewImages,
            fullResolutionImages = fullImages
        )
        clearDocumentCache()

        viewModelScope.launch {
            val id = documentId.ifBlank { _uiState.value?.documentTitle ?: "" }
            documentRepository.updateDocumentPagesWithItems(id, items, deletedCloudIds)
        }
    }
    
    fun updateEditedPage(index: Int, newPath: String) {
        val currentImages = _uiState.value?.previewImages?.toMutableList() ?: return
        val currentFullRes = _uiState.value?.fullResolutionImages?.toMutableList() ?: return
        
        if (index in currentImages.indices) {
            currentImages[index] = newPath
            if (index in currentFullRes.indices) {
                currentFullRes[index] = newPath
            } else {
                 // Sync size if needed
                 currentFullRes.addAll(currentImages)
            }
            
            _uiState.value = _uiState.value?.copy(
                previewImages = currentImages,
                fullResolutionImages = currentFullRes
            )
            
            clearDocumentCache()
            
             viewModelScope.launch {
                val targetId = documentId.ifBlank { _uiState.value?.documentTitle ?: "" }
                documentRepository.saveEditedPage(targetId, currentImages, index)
            }
        }
    }

    fun clearDocumentCache() {
        currentPdfFile = null
        currentWordFile = null
        currentExcelFile = null
        
        val docKey = documentId.ifBlank { _uiState.value?.documentTitle ?: "" }.hashCode()
        listOf(pdfCacheDir, wordCacheDir, excelCacheDir).forEach { cacheDir ->
            cacheDir.listFiles()?.filter { it.name.startsWith("${docKey}_") }?.forEach { file ->
                file.delete()
            }
        }
        
        if (documentId.isNotBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    documentDao.clearFormatUrls(documentId)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to clear format URLs", e)
                }
            }
        }
    }
    
    // PDF Generation
    /**
     * @param images 用于生成 PDF 的图片路径列表（调用方传入最新的图片列表，避免使用过时的 uiState）
     *               如果不传则回退到 uiState 中的 fullResolutionImages（兼容旧调用）
     */
    fun loadPdf(images: List<String>? = null, onSuccess: (File) -> Unit, onError: (String) -> Unit) {
        val resolvedImages = if (!images.isNullOrEmpty()) images else _uiState.value?.fullResolutionImages
        if (resolvedImages.isNullOrEmpty()) {
            onError("No images to generate PDF")
            return
        }

        // Check memory cache
        currentPdfFile?.let {
            onSuccess(it)
            return
        }

        // Check disk cache logic would be here... simplified for now

        _uiState.value = _uiState.value?.copy(isLoading = true, loadingMessage = "正在转换为PDF文档...")

        viewModelScope.launch {
            try {
                // Try OpenPDF with editable text layer first
                val result = pdfService.generatePdfWithEditableOcr(resolvedImages, _uiState.value?.documentTitle ?: "doc")
                result.onSuccess { pdfFile ->
                    currentPdfFile = pdfFile
                    _uiState.value = _uiState.value?.copy(isLoading = false)
                    onSuccess(pdfFile)
                    // 后台上传PDF到云端
                    uploadPdfToCloud(pdfFile)
                }.onFailure {
                    // Fallback to simple image PDF
                    val fallback = pdfService.generatePdfFromImages(resolvedImages, _uiState.value?.documentTitle ?: "doc")
                    fallback.onSuccess { pdfFile ->
                         currentPdfFile = pdfFile
                        _uiState.value = _uiState.value?.copy(isLoading = false)
                        onSuccess(pdfFile)
                        // 后台上传PDF到云端
                        uploadPdfToCloud(pdfFile)
                    }.onFailure { error ->
                        _uiState.value = _uiState.value?.copy(isLoading = false, error = error.message)
                        onError(error.message ?: "PDF generation failed")
                    }
                }
            } catch (e: Exception) {
                 _uiState.value = _uiState.value?.copy(isLoading = false, error = e.message)
                 onError(e.message ?: "PDF generation failed")
            }
        }
    }

    /**
     * 后台上传PDF到云端（不阻塞预览）
     */
    private fun uploadPdfToCloud(pdfFile: File) {
        if (!SessionManager.isLoggedIn(getApplication())) {
            Log.d(TAG, "未登录，跳过PDF云端上传")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                // 获取云端文档ID
                val cloudId = getDocumentCloudId()
                if (cloudId == null) {
                    Log.w(TAG, "无法获取云端文档ID，跳过PDF上传")
                    return@launch
                }

                Log.d(TAG, "☁️ [uploadPdfToCloud] 开始上传PDF到云端 (cloudId=$cloudId)")

                // 先保存到持久化目录
                val docKey = documentId.ifBlank { _uiState.value?.documentTitle ?: "" }.hashCode()
                val pageCount = _uiState.value?.fullResolutionImages?.size ?: 0
                val persistedFile = File(pdfCacheDir, "${docKey}_${pageCount}.pdf")

                if (pdfFile.absolutePath != persistedFile.absolutePath) {
                    pdfFile.copyTo(persistedFile, overwrite = true)
                }

                // 上传到云端
                val ossUrl = exportRepository.uploadFormatToCloud(
                    documentId = cloudId,
                    formatType = "pdf",
                    localFile = persistedFile
                )

                if (ossUrl != null) {
                    Log.d(TAG, "✅ [uploadPdfToCloud] PDF上传云端成功: $ossUrl")
                } else {
                    Log.w(TAG, "⚠️ [uploadPdfToCloud] PDF上传云端失败")
                }
            } catch (e: Exception) {
                Log.e(TAG, "❌ [uploadPdfToCloud] PDF上传云端异常: ${e.message}", e)
            }
        }
    }

    /**
     * 获取文档的云端ID
     */
    private suspend fun getDocumentCloudId(): String? {
        if (documentId.isBlank()) return null
        return withContext(Dispatchers.IO) {
            try {
                val entity = documentDao.getDocumentById(documentId)
                entity?.cloudId?.toString() ?: documentId.toLongOrNull()?.toString()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get document cloudId", e)
                documentId.toLongOrNull()?.toString()
            }
        }
    }
}
