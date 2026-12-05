package com.example.lumiscan.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.lumiscan.core.camera.CameraManager
import com.example.lumiscan.core.camera.CameraMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 统一相机 ViewModel
 * 管理相机状态和各模式的专属状态
 */
class UnifiedCameraViewModel(application: Application) : AndroidViewModel(application) {

    // 相机管理器
    val cameraManager = CameraManager(application)

    // 当前模式
    private val _currentMode = MutableStateFlow(CameraMode.DOCUMENT_SCAN)
    val currentMode: StateFlow<CameraMode> = _currentMode.asStateFlow()

    // 是否有权限
    private val _hasPermission = MutableStateFlow(false)
    val hasPermission: StateFlow<Boolean> = _hasPermission.asStateFlow()

    // 是否正在加载
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // 加载提示文字
    private val _loadingMessage = MutableStateFlow("")
    val loadingMessage: StateFlow<String> = _loadingMessage.asStateFlow()

    // ============ 文档扫描模式状态 ============

    private val _isMultiPageMode = MutableStateFlow(false)
    val isMultiPageMode: StateFlow<Boolean> = _isMultiPageMode.asStateFlow()

    private val _capturedImages = MutableStateFlow<List<String>>(emptyList())
    val capturedImages: StateFlow<List<String>> = _capturedImages.asStateFlow()

    // 继续添加模式（从文档详情页进入）
    private val _isScanOnlyMode = MutableStateFlow(false)
    val isScanOnlyMode: StateFlow<Boolean> = _isScanOnlyMode.asStateFlow()

    private val _isSignatureCaptureMode = MutableStateFlow(false)
    val isSignatureCaptureMode: StateFlow<Boolean> = _isSignatureCaptureMode.asStateFlow()

    private val _existingDocumentId = MutableStateFlow<String?>(null)
    val existingDocumentId: StateFlow<String?> = _existingDocumentId.asStateFlow()

    private val _existingDocumentTitle = MutableStateFlow<String?>(null)
    val existingDocumentTitle: StateFlow<String?> = _existingDocumentTitle.asStateFlow()

    private val _existingImages = MutableStateFlow<List<String>>(emptyList())
    val existingImages: StateFlow<List<String>> = _existingImages.asStateFlow()

    // ============ 证件扫描模式状态 ============

    // 证件类型: 0=单页证件, 1=身份证, 2=银行卡, 3=户口本
    private val _cardType = MutableStateFlow(1)
    val cardType: StateFlow<Int> = _cardType.asStateFlow()

    // 是否在拍摄模式（证件扫描有选择界面和拍摄界面）
    private val _isInCaptureMode = MutableStateFlow(false)
    val isInCaptureMode: StateFlow<Boolean> = _isInCaptureMode.asStateFlow()

    // 身份证拍摄面: 1=国徽面, 2=人像面
    private val _idCardSide = MutableStateFlow(1)
    val idCardSide: StateFlow<Int> = _idCardSide.asStateFlow()

    // 证件模式已拍摄的图片
    private val _idCardCapturedPaths = MutableStateFlow<List<String>>(emptyList())
    val idCardCapturedPaths: StateFlow<List<String>> = _idCardCapturedPaths.asStateFlow()

    // ============ 二维码扫描模式状态 ============

    private val _isQrProcessing = MutableStateFlow(false)
    val isQrProcessing: StateFlow<Boolean> = _isQrProcessing.asStateFlow()

    // ============ 文字提取模式状态 ============

    private val _isTextExtracting = MutableStateFlow(false)
    val isTextExtracting: StateFlow<Boolean> = _isTextExtracting.asStateFlow()

    // ============ 模式切换 ============

    /**
     * 切换相机模式
     */
    fun switchMode(mode: CameraMode) {
        if (_currentMode.value == mode) return
        _currentMode.value = mode
        cameraManager.switchMode(mode)
    }

    /**
     * 设置初始模式（不触发相机切换，用于初始化）
     */
    fun setInitialMode(mode: CameraMode) {
        _currentMode.value = mode
    }

    // ============ 权限状态 ============

    fun setHasPermission(hasPermission: Boolean) {
        _hasPermission.value = hasPermission
    }

    // ============ 加载状态 ============

    fun showLoading(message: String = "") {
        _loadingMessage.value = message
        _isLoading.value = true
    }

    fun hideLoading() {
        _isLoading.value = false
        _loadingMessage.value = ""
    }

    // ============ 文档扫描模式操作 ============

    fun togglePageMode() {
        _isMultiPageMode.value = !_isMultiPageMode.value
        // 切换模式时清空已拍摄的图片
        _capturedImages.value = emptyList()
    }

    fun setMultiPageMode(isMultiPage: Boolean) {
        _isMultiPageMode.value = isMultiPage
        if (!isMultiPage) {
            _capturedImages.value = emptyList()
        }
    }

    fun addCapturedImage(path: String) {
        _capturedImages.value = _capturedImages.value + path
    }

    fun clearCapturedImages() {
        _capturedImages.value = emptyList()
    }

    fun removeCapturedImage(path: String) {
        _capturedImages.value = _capturedImages.value.filter { it != path }
    }

    fun setScanOnlyMode(
        enabled: Boolean,
        documentId: String? = null,
        documentTitle: String? = null,
        existingImagePaths: List<String> = emptyList()
    ) {
        _isScanOnlyMode.value = enabled
        _existingDocumentId.value = documentId
        _existingDocumentTitle.value = documentTitle
        _existingImages.value = existingImagePaths
    }

    fun setSignatureCaptureMode(enabled: Boolean) {
        _isSignatureCaptureMode.value = enabled
    }

    // ============ 证件扫描模式操作 ============

    fun setCardType(type: Int) {
        _cardType.value = type
        // 切换证件类型时重置状态
        _idCardSide.value = 1
        _idCardCapturedPaths.value = emptyList()
    }

    fun enterCaptureMode() {
        _isInCaptureMode.value = true
        _idCardSide.value = 1
        _idCardCapturedPaths.value = emptyList()
    }

    fun exitCaptureMode() {
        _isInCaptureMode.value = false
        _idCardSide.value = 1
        _idCardCapturedPaths.value = emptyList()
    }

    fun addIdCardCapturedPath(path: String) {
        _idCardCapturedPaths.value = _idCardCapturedPaths.value + path
    }

    fun switchToIdCardSecondSide() {
        _idCardSide.value = 2
    }

    fun clearIdCardCapturedPaths() {
        _idCardCapturedPaths.value = emptyList()
    }

    // ============ 二维码扫描模式操作 ============

    fun setQrProcessing(processing: Boolean) {
        _isQrProcessing.value = processing
    }

    // ============ 文字提取模式操作 ============

    fun setTextExtracting(extracting: Boolean) {
        _isTextExtracting.value = extracting
    }

    // ============ 生命周期 ============

    override fun onCleared() {
        super.onCleared()
        cameraManager.release()
    }
}
