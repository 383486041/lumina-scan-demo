package com.example.lumiscan.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.lumiscan.core.beauty.LocalBeautyManager
import com.example.lumiscan.core.beauty.model.*
import com.example.lumiscan.core.beauty.processor.PresetProcessor
import com.example.lumiscan.data.remote.dto.*
import com.example.lumiscan.data.repository.IdPhotoException
import com.example.lumiscan.data.repository.IdPhotoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 证件照编辑页面ViewModel
 * 管理编辑状态和业务逻辑
 */
class IdPhotoEditViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "IdPhotoEditViewModel"
        private const val BEAUTY_DEBOUNCE_MS = 100L  // 本地美颜防抖延迟（更短，因为是本地处理）
    }

    private val repository = IdPhotoRepository.getInstance(application)

    // ===== 本地美颜 =====
    private val localBeautyManager = LocalBeautyManager(application)
    private val presetProcessor = PresetProcessor()

    // ===== UI状态 =====

    /**
     * UI状态密封类
     */
    sealed class UiState {
        object Idle : UiState()
        data class Loading(
            val message: String = "处理中...",
            val progress: Int = -1,  // -1表示不确定进度，0-100表示确定进度
            val title: String = "证件照制作中"
        ) : UiState()
        data class Success(val idPhoto: IdPhoto) : UiState()
        data class Error(val message: String) : UiState()
    }

    /**
     * 一次性UI事件
     */
    sealed class UiEvent {
        object NavigateToLogin : UiEvent()
        object NavigateToExport : UiEvent()
        object ExitEditor : UiEvent()
        data class ShowVipDialog(val message: String) : UiEvent()
        data class ConfirmExitAfterSaveFailure(val message: String) : UiEvent()
        data class ShowToast(val message: String) : UiEvent()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _uiEvent = MutableSharedFlow<UiEvent>()
    val uiEvent: SharedFlow<UiEvent> = _uiEvent.asSharedFlow()

    // ===== 数据状态 =====

    // 当前证件照
    private val _currentIdPhoto = MutableStateFlow<IdPhoto?>(null)
    val currentIdPhoto: StateFlow<IdPhoto?> = _currentIdPhoto.asStateFlow()

    // 当前选中的规格
    private val _currentSpec = MutableStateFlow<IdPhotoSpec?>(null)
    val currentSpec: StateFlow<IdPhotoSpec?> = _currentSpec.asStateFlow()

    // 当前背景色
    private val _currentBackgroundColor = MutableStateFlow("#FFFFFF")
    val currentBackgroundColor: StateFlow<String> = _currentBackgroundColor.asStateFlow()

    // 当前美颜参数（服务端）
    private val _beautyParams = MutableStateFlow(BeautyParams())
    val beautyParams: StateFlow<BeautyParams> = _beautyParams.asStateFlow()

    // 一次 AI 调用守卫状态
    data class AiInvocationGuardState(
        val photoId: Int,
        val hasInvoked: Boolean,
        val blocked: Boolean
    )

    private val _aiInvocationGuardState = MutableStateFlow<AiInvocationGuardState?>(null)
    val aiInvocationGuardState: StateFlow<AiInvocationGuardState?> = _aiInvocationGuardState.asStateFlow()

    // ===== 本地美颜状态 =====

    // 本地美颜参数
    private val _localBeautyParams = MutableStateFlow(LocalBeautyParams())
    val localBeautyParams: StateFlow<LocalBeautyParams> = _localBeautyParams.asStateFlow()

    // 原始图片Bitmap（用于本地美颜处理）
    private var originalBitmap: Bitmap? = null

    // 美颜后的预览Bitmap
    private val _beautyPreviewBitmap = MutableStateFlow<Bitmap?>(null)
    val beautyPreviewBitmap: StateFlow<Bitmap?> = _beautyPreviewBitmap.asStateFlow()

    // 当前选中的预设
    private val _selectedPreset = MutableStateFlow(BeautyPreset.NONE)
    val selectedPreset: StateFlow<BeautyPreset> = _selectedPreset.asStateFlow()

    // 当前选中的淡妆子类型
    private val _selectedMakeupType = MutableStateFlow(MakeupSubType.LIPSTICK)
    val selectedMakeupType: StateFlow<MakeupSubType> = _selectedMakeupType.asStateFlow()

    // 当前选中的口红颜色
    private val _selectedLipstickColor = MutableStateFlow<Int?>(null)
    val selectedLipstickColor: StateFlow<Int?> = _selectedLipstickColor.asStateFlow()

    // 当前选中的腮红颜色
    private val _selectedBlushColor = MutableStateFlow<Int?>(null)
    val selectedBlushColor: StateFlow<Int?> = _selectedBlushColor.asStateFlow()

    // 当前选中的眼影风格
    private val _selectedEyeshadowStyle = MutableStateFlow<EyeshadowStyle?>(null)
    val selectedEyeshadowStyle: StateFlow<EyeshadowStyle?> = _selectedEyeshadowStyle.asStateFlow()

    // 当前选中的眉形
    private val _selectedEyebrowShape = MutableStateFlow<EyebrowShape?>(null)
    val selectedEyebrowShape: StateFlow<EyebrowShape?> = _selectedEyebrowShape.asStateFlow()

    // 当前选中的眉毛颜色
    private val _selectedEyebrowColor = MutableStateFlow<Int?>(null)
    val selectedEyebrowColor: StateFlow<Int?> = _selectedEyebrowColor.asStateFlow()

    // 选中的换装模板ID
    private val _selectedClothesId = MutableStateFlow<Int?>(null)
    val selectedClothesId: StateFlow<Int?> = _selectedClothesId.asStateFlow()

    // 换装模板列表
    private val _clothesList = MutableStateFlow<List<IdPhotoClothes>>(emptyList())
    val clothesList: StateFlow<List<IdPhotoClothes>> = _clothesList.asStateFlow()

    // 所有规格列表（用于尺寸选择）
    private val _specList = MutableStateFlow<List<IdPhotoSpec>>(emptyList())
    val specList: StateFlow<List<IdPhotoSpec>> = _specList.asStateFlow()

    // 上传进度
    private val _uploadProgress = MutableStateFlow(0)
    val uploadProgress: StateFlow<Int> = _uploadProgress.asStateFlow()

    // 初次创建证件照进行中（用于页面交互门禁）
    private val _isCreatingIdPhoto = MutableStateFlow(false)
    val isCreatingIdPhoto: StateFlow<Boolean> = _isCreatingIdPhoto.asStateFlow()

    // 本地美颜防抖Job
    private var localBeautyJob: Job? = null
    // 规格调整锚点ID：切换规格时始终基于该ID发起，避免链式二次裁切
    private var specResizeAnchorId: Int? = null
    private var isSpecResizeInProgress: Boolean = false
    private var pendingSpec: IdPhotoSpec? = null

    // ===== 公开方法 =====

    /**
     * 创建证件照（拍摄/导入后调用）
     * @param imagePath 本地图片路径
     * @param spec 选中的规格（可选）
     */
    fun createIdPhoto(imagePath: String, spec: IdPhotoSpec? = null) {
        viewModelScope.launch {
            _isCreatingIdPhoto.value = true
            try {
                _uiState.value = UiState.Loading(
                    message = "正在上传图片...",
                    progress = 0,
                    title = "证件照制作中"
                )
                _currentSpec.value = spec
                _uploadProgress.value = 0

                val result = repository.createIdPhoto(
                    imagePath = imagePath,
                    specId = spec?.id,
                    progressCallback = { progress ->
                        _uploadProgress.value = progress
                        // 上传占前50%进度，处理占后50%
                        val displayProgress = progress / 2
                        if (progress < 100) {
                            _uiState.value = UiState.Loading(
                                message = "正在上传图片...",
                                progress = displayProgress,
                                title = "证件照制作中"
                            )
                        } else {
                            _uiState.value = UiState.Loading(
                                message = "正在清理背景...",
                                progress = 50,
                                title = "证件照制作中"
                            )
                        }
                    }
                )

                result.fold(
                    onSuccess = { idPhoto ->
                        _currentIdPhoto.value = idPhoto
                        updateSpecResizeAnchor(idPhoto.id)
                        _currentBackgroundColor.value = idPhoto.backgroundColor ?: "#FFFFFF"
                        pendingSpec = null

                        if (idPhoto.id > 0) {
                            _aiInvocationGuardState.value = AiInvocationGuardState(
                                photoId = idPhoto.id,
                                hasInvoked = repository.hasAiInvoked(idPhoto.id),
                                blocked = false
                            )
                        }
                        _selectedClothesId.value = idPhoto.clothesId
                        idPhoto.beautyParams?.let { _beautyParams.value = it }
                        _uiState.value = UiState.Success(idPhoto)
                    },
                    onFailure = { error ->
                        handleError(error)
                    }
                )
            } finally {
                _isCreatingIdPhoto.value = false
            }
        }
    }

    /**
     * 设置已有的证件照ID（从证件夹选择时调用）
     * @param idPhotoId 证件照ID
     */
    fun setIdPhotoId(idPhotoId: Int) {
        viewModelScope.launch {
            val cachedPhoto = repository.getCachedIdPhoto(idPhotoId)
            if (cachedPhoto != null) {
                applyLoadedIdPhoto(cachedPhoto)
                refreshIdPhotoDetailSilently(idPhotoId, baseline = cachedPhoto)
                return@launch
            }

            _uiState.value = UiState.Loading("正在加载证件照...")
            val detailResult = repository.getIdPhotoDetail(idPhotoId, forceRefresh = true)
            detailResult.fold(
                onSuccess = { loaded ->
                    applyLoadedIdPhoto(loaded)
                },
                onFailure = { error ->
                    Log.w(TAG, "Load id photo detail failed: id=$idPhotoId", error)
                    if (isIdPhotoNotFoundError(error)) {
                        val cleanupResult = repository.deleteIdPhoto(idPhotoId)
                        cleanupResult.onFailure { cleanupError ->
                            Log.w(TAG, "Auto-cleanup missing id photo failed: id=$idPhotoId", cleanupError)
                        }
                        _currentIdPhoto.value = null
                        _uiState.value = UiState.Idle
                        _uiEvent.emit(UiEvent.ShowToast("该证件照已删除，已从文档列表移除"))
                        _uiEvent.emit(UiEvent.ExitEditor)
                        return@fold
                    }

                    val memoryPhoto = repository.getCurrentIdPhoto()
                    if (memoryPhoto != null && memoryPhoto.id == idPhotoId) {
                        applyLoadedIdPhoto(memoryPhoto)
                    } else {
                        // 兜底：允许进入编辑页，但部分操作可能受限
                        val tempPhoto = IdPhoto(
                            id = idPhotoId,
                            userId = 0,
                            originalUrl = ""
                        )
                        _currentIdPhoto.value = tempPhoto
                        updateSpecResizeAnchor(idPhotoId)
                        repository.setCurrentIdPhoto(tempPhoto)
                        _uiState.value = UiState.Idle
                        _uiEvent.emit(UiEvent.ShowToast("详情加载失败，已进入简化模式"))
                    }
                }
            )
        }
    }

    private fun isIdPhotoNotFoundError(error: Throwable): Boolean {
        if (error is IdPhotoException.NotFound) return true
        val message = error.message?.lowercase() ?: return false
        return message.contains("不存在") ||
            message.contains("not found") ||
            message.contains("not exist")
    }

    private fun refreshIdPhotoDetailSilently(idPhotoId: Int, baseline: IdPhoto?) {
        viewModelScope.launch {
            val refreshResult = repository.getIdPhotoDetail(idPhotoId, forceRefresh = true)
            refreshResult.onSuccess { latest ->
                val current = _currentIdPhoto.value
                if (current == null || current.id != idPhotoId) {
                    return@onSuccess
                }
                if (baseline != null && current != baseline) {
                    // 用户已经发生编辑，避免静默刷新覆盖当前编辑态
                    return@onSuccess
                }
                if (current != latest) {
                    applyLoadedIdPhoto(latest)
                }
            }.onFailure { error ->
                Log.d(TAG, "Silent refresh id photo detail failed: id=$idPhotoId", error)
            }
        }
    }

    /**
     * 设置已有的证件照数据（从证件夹选择时调用）
     * @param idPhoto 证件照对象
     */
    fun setIdPhoto(idPhoto: IdPhoto) {
        viewModelScope.launch {
            applyLoadedIdPhoto(idPhoto)
        }
    }

    /**
     * 更换背景色
     * @param backgroundColor 背景色（十六进制，如 #FFFFFF）
     */
    fun changeBackground(backgroundColor: String) {
        _currentBackgroundColor.value = backgroundColor
    }

    /**
     * AI换装
     * @param clothesId 换装模板ID
     */
    fun changeClothes(clothesId: Int) {
        val idPhoto = _currentIdPhoto.value ?: return

        viewModelScope.launch {
            _uiState.value = UiState.Loading("AI正在换装...")

            val result = repository.changeClothes(idPhoto.id, clothesId)

            result.fold(
                onSuccess = { newIdPhoto ->
                    _currentIdPhoto.value = newIdPhoto
                    updateSpecResizeAnchor(newIdPhoto.id)
                    _selectedClothesId.value = clothesId

                    _uiState.value = UiState.Success(newIdPhoto)
                },
                onFailure = { error ->
                    handleError(error)
                }
            )
        }
    }

    /**
     * AI 生成证件照（Seedream 4.5）
     * 支持一次性处理：去眼镜 + 背景色 + 换装
     * 失败即终止，不再回退到抠图/换装旧链路。
     */
    fun generateAiPhoto(
        removeGlasses: Boolean = false,
        backgroundColor: String = "#FFFFFF",
        clothesTemplateId: String? = null,
        retouchLevel: String = "medium"
    ) {
        val idPhoto = _currentIdPhoto.value ?: return
        val imageUrl = idPhoto.originalUrl ?: run {
            ""
        }

        viewModelScope.launch {
            if (idPhoto.id > 0) {
                if (repository.hasAiInvoked(idPhoto.id)) {
                    _aiInvocationGuardState.value = AiInvocationGuardState(
                        photoId = idPhoto.id,
                        hasInvoked = true,
                        blocked = true
                    )
                    val message = "当前证件照已调用过AI生成，如需重试请重新创建证件照"
                    _uiState.value = UiState.Error(message)
                    _uiEvent.emit(UiEvent.ShowToast(message))
                    return@launch
                }
                repository.markAiInvoked(idPhoto.id)
                _aiInvocationGuardState.value = AiInvocationGuardState(
                    photoId = idPhoto.id,
                    hasInvoked = true,
                    blocked = false
                )
            }

            _uiState.value = UiState.Loading("AI正在生成证件照...")
            val generateResult = if (imageUrl.isBlank()) {
                Result.failure(IdPhotoException.ProcessingError("原图URL不可用"))
            } else {
                repository.generateAiPhoto(
                    photoId = idPhoto.id,
                    imageUrl = imageUrl,
                    specId = _currentSpec.value?.id,
                    removeGlasses = removeGlasses,
                    clothesTemplateId = clothesTemplateId,
                    backgroundColor = backgroundColor,
                    retouchLevel = retouchLevel
                )
            }

            generateResult.fold(
                onSuccess = {
                    val latestPhoto = repository.getCurrentIdPhoto() ?: _currentIdPhoto.value
                    if (latestPhoto != null) {
                        _currentIdPhoto.value = latestPhoto
                        updateSpecResizeAnchor(latestPhoto.id)
                        _currentBackgroundColor.value = latestPhoto.backgroundColor ?: backgroundColor

                        _uiState.value = UiState.Success(latestPhoto)
                    } else {
                        _uiState.value = UiState.Error("AI生成失败：结果为空")
                    }
                },
                onFailure = { generateError ->
                    if (generateError is IdPhotoException.QuotaExceeded) {
                        // 配额不足：撤销 ViewModel 层的调用保护，允许升级后重试
                        val photoId = idPhoto.id
                        if (photoId > 0) {
                            _aiInvocationGuardState.value = AiInvocationGuardState(
                                photoId = photoId,
                                hasInvoked = false,
                                blocked = false
                            )
                        }
                        handleError(generateError)
                    } else if (generateError is IdPhotoException.AuthError) {
                        handleError(generateError)
                    } else {
                        val reason = generateError.message?.takeIf { it.isNotBlank() } ?: "AI生成失败"
                        val message = "$reason，请返回重新创建证件照后重试"
                        _uiState.value = UiState.Error(message)
                        _uiEvent.emit(UiEvent.ShowToast(message))
                    }
                }
            )
        }
    }

    /**
     * 更改规格尺寸
     * @param spec 目标规格
     */
    fun changeSpec(spec: IdPhotoSpec): Boolean {
        pendingSpec = spec
        _currentSpec.value = spec
        viewModelScope.launch {
            applyPendingSpec(showLoading = true)
        }
        return true
    }

    /**
     * 设置当前规格（不调用API，仅更新状态）
     */
    fun setCurrentSpec(spec: IdPhotoSpec) {
        _currentSpec.value = spec
        pendingSpec = spec
    }

    private suspend fun applyPendingSpec(showLoading: Boolean): Boolean {
        val targetSpec = pendingSpec ?: _currentSpec.value ?: return true
        val idPhoto = _currentIdPhoto.value ?: return false
        val currentSpecId = idPhoto.specId ?: idPhoto.spec?.id
        if (currentSpecId == targetSpec.id) {
            pendingSpec = null
            return true
        }
        if (isSpecResizeInProgress) {
            return false
        }

        val requestBaseId = (specResizeAnchorId ?: idPhoto.id).takeIf { it > 0 } ?: return false
        isSpecResizeInProgress = true
        if (showLoading) {
            _uiState.value = UiState.Loading("正在调整尺寸...")
        }
        return try {
            val result = repository.resizeSpec(requestBaseId, targetSpec.id)
            result.fold(
                onSuccess = { newIdPhoto ->
                    _currentIdPhoto.value = newIdPhoto
                    _currentSpec.value = targetSpec
                    pendingSpec = null
                    updateSpecResizeAnchor(newIdPhoto.id)

                    _uiState.value = UiState.Success(newIdPhoto)
                    true
                },
                onFailure = { error ->
                    handleError(error)
                    false
                }
            )
        } finally {
            isSpecResizeInProgress = false
        }
    }

    /**
     * 加载换装模板列表
     * @param category 分类筛选（可选）：male/female/student/child
     */
    fun loadClothesList(category: String? = null) {
        viewModelScope.launch {
            val result = repository.getClothesList(category)
            result.onSuccess { list ->
                _clothesList.value = list
            }.onFailure { error ->
                Log.e(TAG, "Load clothes list failed", error)
            }
        }
    }

    /**
     * 加载规格列表
     */
    fun loadSpecList() {
        viewModelScope.launch {
            val result = repository.getSpecs()
            result.onSuccess { response ->
                _specList.value = response.list
            }.onFailure { error ->
                Log.e(TAG, "Load spec list failed", error)
            }
        }
    }

    /**
     * 获取当前预览图片URL
     * 优先返回处理后的URL，其次是抠图URL，最后是原图URL
     */
    fun getPreviewUrl(): String? {
        val idPhoto = _currentIdPhoto.value ?: return null
        return idPhoto.clothesUrl
            ?: idPhoto.processedUrl
            ?: idPhoto.mattingUrl
            ?: idPhoto.originalUrl
    }

    /**
     * 准备导出
     * 检查条件后跳转到导出页面
     */
    fun prepareExport() {
        viewModelScope.launch {
            val idPhoto = _currentIdPhoto.value
            if (idPhoto == null) {
                _uiEvent.emit(UiEvent.ShowToast("请先拍摄或导入照片"))
                return@launch
            }

            val latest = _currentIdPhoto.value ?: idPhoto
            if (latest.status != 1) {
                val hasPreview =
                    !latest.clothesUrl.isNullOrBlank() ||
                    !latest.processedUrl.isNullOrBlank() ||
                    !latest.exportUrls?.standard.isNullOrBlank()
                if (hasPreview) {
                    _uiEvent.emit(UiEvent.NavigateToExport)
                } else {
                    _uiEvent.emit(UiEvent.ShowToast("照片正在处理中，请稍候"))
                }
                return@launch
            }

            _uiEvent.emit(UiEvent.NavigateToExport)
        }
    }

    suspend fun flushPendingChangesBeforeExport(): Boolean {
        return applyPendingSpec(showLoading = true)
    }

    fun requestExitWithSave() {
        viewModelScope.launch {
            if (_currentIdPhoto.value == null) {
                _uiEvent.emit(UiEvent.ExitEditor)
                return@launch
            }
            val flushed = flushPendingChangesBeforeExport()
            if (flushed) {
                _uiEvent.emit(UiEvent.ExitEditor)
            } else {
                _uiEvent.emit(UiEvent.ConfirmExitAfterSaveFailure("当前修改未保存，不保存并退出即可"))
            }
        }
    }

    /**
     * 清除错误状态
     */
    fun clearError() {
        val currentPhoto = _currentIdPhoto.value
        _uiState.value = if (currentPhoto != null) {
            UiState.Success(currentPhoto)
        } else {
            UiState.Idle
        }
    }

    /**
     * 重置所有状态
     */
    fun reset() {
        _currentIdPhoto.value = null
        _currentSpec.value = null
        _currentBackgroundColor.value = "#FFFFFF"
        _beautyParams.value = BeautyParams()
        _selectedClothesId.value = null
        _uploadProgress.value = 0
        _isCreatingIdPhoto.value = false
        _uiState.value = UiState.Idle
        _aiInvocationGuardState.value = null
        specResizeAnchorId = null
        isSpecResizeInProgress = false
        pendingSpec = null
    }

    private fun applyLoadedIdPhoto(idPhoto: IdPhoto) {
        _currentIdPhoto.value = idPhoto
        idPhoto.spec?.let { _currentSpec.value = it }
        updateSpecResizeAnchor(idPhoto.id)
        _currentBackgroundColor.value = idPhoto.backgroundColor ?: "#FFFFFF"
        pendingSpec = null
        if (idPhoto.id > 0) {
            _aiInvocationGuardState.value = AiInvocationGuardState(
                photoId = idPhoto.id,
                hasInvoked = repository.hasAiInvoked(idPhoto.id),
                blocked = false
            )
        }
        _beautyParams.value = idPhoto.beautyParams ?: BeautyParams()
        _selectedClothesId.value = idPhoto.clothesId
        repository.setCurrentIdPhoto(idPhoto)
        _uiState.value = UiState.Success(idPhoto)
    }

    private fun updateSpecResizeAnchor(id: Int?) {
        id?.takeIf { it > 0 }?.let { specResizeAnchorId = it }
    }

    // ===== 私有方法 =====

    /**
     * 处理错误
     */
    private fun handleError(error: Throwable) {
        viewModelScope.launch {
            when (error) {
                is IdPhotoException.AuthError -> {
                    _uiState.value = UiState.Error(error.message ?: "登录已过期")
                    _uiEvent.emit(UiEvent.NavigateToLogin)
                }
                is IdPhotoException.VipRequired -> {
                    _uiState.value = UiState.Error(error.message ?: "VIP专属功能")
                    _uiEvent.emit(UiEvent.ShowVipDialog(error.message ?: "该功能为VIP专属"))
                }
                is IdPhotoException.QuotaExceeded -> {
                    _uiState.value = UiState.Error(error.message ?: "次数已用完")
                    _uiEvent.emit(UiEvent.ShowVipDialog("该功能需要开通VIP"))
                }
                else -> {
                    _uiState.value = UiState.Error(error.message ?: "操作失败")
                }
            }
        }
    }

    // ===== 本地美颜方法 =====

    /**
     * 设置原始图片（用于本地美颜处理）
     */
    fun setOriginalBitmap(bitmap: Bitmap) {
        originalBitmap = bitmap
        val params = _localBeautyParams.value
        if (hasActiveLocalBeautyEffect(params)) {
            applyLocalBeauty(params)
        } else {
            _beautyPreviewBitmap.value = bitmap
        }
    }

    /**
     * 从文件路径加载原始图片
     */
    fun loadOriginalBitmap(imagePath: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    val bitmap = BitmapFactory.decodeFile(imagePath)
                    if (bitmap != null) {
                        originalBitmap = bitmap
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load original bitmap", e)
                }
            }
        }
    }

    /**
     * 应用预设
     */
    fun applyPreset(preset: BeautyPreset) {
        _selectedPreset.value = preset
        val params = preset.toParams()
        _localBeautyParams.value = params
        applyLocalBeauty(params)

    }

    /**
     * 获取预设列表
     */
    fun getPresetItems(): List<PresetProcessor.PresetItem> {
        return presetProcessor.getPresetItems(_selectedPreset.value)
    }

    /**
     * 更新磨皮强度
     */
    fun updateSmoothing(intensity: Int) {
        val params = _localBeautyParams.value.copy(
            preset = BeautyPreset.NONE,
            smoothing = intensity
        )
        _localBeautyParams.value = params
        _selectedPreset.value = BeautyPreset.NONE
        applyLocalBeautyDebounced(params)

    }

    /**
     * 更新美白强度
     */
    fun updateWhitening(intensity: Int) {
        val params = _localBeautyParams.value.copy(
            preset = BeautyPreset.NONE,
            whitening = intensity
        )
        _localBeautyParams.value = params
        _selectedPreset.value = BeautyPreset.NONE
        applyLocalBeautyDebounced(params)

    }

    /**
     * 选择淡妆子类型
     */
    fun selectMakeupType(type: MakeupSubType) {
        _selectedMakeupType.value = type
    }

    /**
     * 更新口红
     */
    fun updateLipstick(color: Int, intensity: Int) {
        _selectedLipstickColor.value = color
        val lipstick = if (intensity > 0) LipstickParams(color, intensity) else null
        val params = _localBeautyParams.value.copy(
            preset = BeautyPreset.NONE,
            lipstick = lipstick
        )
        _localBeautyParams.value = params
        _selectedPreset.value = BeautyPreset.NONE
        applyLocalBeautyDebounced(params)

    }

    /**
     * 更新腮红
     */
    fun updateBlush(color: Int, intensity: Int) {
        _selectedBlushColor.value = color
        val blush = if (intensity > 0) BlushParams(color, intensity) else null
        val params = _localBeautyParams.value.copy(
            preset = BeautyPreset.NONE,
            blush = blush
        )
        _localBeautyParams.value = params
        _selectedPreset.value = BeautyPreset.NONE
        applyLocalBeautyDebounced(params)

    }

    /**
     * 更新眼影
     */
    fun updateEyeshadow(style: EyeshadowStyle, intensity: Int) {
        _selectedEyeshadowStyle.value = style
        val eyeshadow = if (intensity > 0) EyeshadowParams(style, intensity) else null
        val params = _localBeautyParams.value.copy(
            preset = BeautyPreset.NONE,
            eyeshadow = eyeshadow
        )
        _localBeautyParams.value = params
        _selectedPreset.value = BeautyPreset.NONE
        applyLocalBeautyDebounced(params)

    }

    /**
     * 更新眉毛
     */
    fun updateEyebrow(shape: EyebrowShape, color: Int, intensity: Int) {
        _selectedEyebrowShape.value = shape
        _selectedEyebrowColor.value = color
        val eyebrow = if (intensity > 0) EyebrowParams(shape, color, intensity) else null
        val params = _localBeautyParams.value.copy(
            preset = BeautyPreset.NONE,
            eyebrow = eyebrow
        )
        _localBeautyParams.value = params
        _selectedPreset.value = BeautyPreset.NONE
        applyLocalBeautyDebounced(params)

    }

    /**
     * 更新修容
     */
    fun updateContour(style: ContourStyle, intensity: Int) {
        val contour = if (intensity > 0) ContourParams(style, intensity) else null
        val params = _localBeautyParams.value.copy(
            preset = BeautyPreset.NONE,
            contour = contour
        )
        _localBeautyParams.value = params
        _selectedPreset.value = BeautyPreset.NONE
        applyLocalBeautyDebounced(params)

    }

    /**
     * 重置本地美颜
     */
    fun resetLocalBeauty() {
        _localBeautyParams.value = LocalBeautyParams()
        _selectedPreset.value = BeautyPreset.NONE
        _selectedLipstickColor.value = null
        _selectedBlushColor.value = null
        _selectedEyeshadowStyle.value = null
        _selectedEyebrowShape.value = null
        _selectedEyebrowColor.value = null
        _beautyPreviewBitmap.value = originalBitmap
    }

    /**
     * 应用本地美颜（带防抖）
     */
    private fun applyLocalBeautyDebounced(params: LocalBeautyParams) {
        localBeautyJob?.cancel()
        localBeautyJob = viewModelScope.launch {
            delay(BEAUTY_DEBOUNCE_MS)
            applyLocalBeauty(params)
        }
    }

    /**
     * 应用本地美颜
     */
    private fun applyLocalBeauty(params: LocalBeautyParams) {
        val bitmap = originalBitmap ?: return

        viewModelScope.launch {
            try {
                val result = localBeautyManager.applyBeauty(bitmap, params)
                _beautyPreviewBitmap.value = result
            } catch (e: Exception) {
                Log.e(TAG, "Failed to apply local beauty", e)
            }
        }
    }

    private fun hasActiveLocalBeautyEffect(params: LocalBeautyParams): Boolean {
        if (params.preset != BeautyPreset.NONE) return true
        if (params.smoothing > 0 || params.whitening > 0) return true
        if ((params.lipstick?.intensity ?: 0) > 0) return true
        if ((params.blush?.intensity ?: 0) > 0) return true
        if ((params.eyeshadow?.intensity ?: 0) > 0) return true
        if ((params.eyebrow?.intensity ?: 0) > 0) return true
        if ((params.contour?.intensity ?: 0) > 0) return true
        return false
    }

    private fun isNeutralLocalBeauty(params: LocalBeautyParams): Boolean {
        return !hasActiveLocalBeautyEffect(params)
    }

    /**
     * 获取当前美颜后的Bitmap
     */
    fun getBeautyBitmap(): Bitmap? {
        return _beautyPreviewBitmap.value
    }

    override fun onCleared() {
        super.onCleared()
        localBeautyJob?.cancel()
        localBeautyManager.release()
    }
}

/**
 * 淡妆子类型
 */
enum class MakeupSubType {
    LIPSTICK,   // 口红
    BLUSH,      // 腮红
    EYESHADOW,  // 眼影
    EYEBROW,    // 眉毛
    CONTOUR     // 修容
}
