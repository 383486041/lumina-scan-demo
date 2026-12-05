package com.example.lumiscan.ui.viewmodel

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bumptech.glide.Glide
import com.example.lumiscan.core.idphoto.LayoutComposer
import com.example.lumiscan.data.remote.dto.ExportSize
import com.example.lumiscan.data.remote.dto.IdPhoto
import com.example.lumiscan.data.remote.dto.ExportAllResponse
import com.example.lumiscan.data.repository.IdPhotoException
import com.example.lumiscan.data.repository.IdPhotoRepository
import com.example.lumiscan.core.manager.OSSManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * 证件照导出页面ViewModel
 */
class IdPhotoExportViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "IdPhotoExportViewModel"
    }

    private val repository = IdPhotoRepository.getInstance(application)
    private val layoutComposer = LayoutComposer()

    // ===== UI状态 =====

    sealed class UiState {
        object Idle : UiState()
        data class Loading(val message: String = "处理中...") : UiState()
        data class ExportSuccess(val localPath: String) : UiState()
        data class Error(val message: String) : UiState()
    }

    sealed class UiEvent {
        object NavigateToLogin : UiEvent()
        data class ShowVipDialog(val message: String) : UiEvent()
        data class ShowToast(val message: String) : UiEvent()
        data class ShareToWeChat(val localPath: String) : UiEvent()
        data class ShareImage(val localPath: String) : UiEvent()
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _uiEvent = MutableSharedFlow<UiEvent>()
    val uiEvent: SharedFlow<UiEvent> = _uiEvent.asSharedFlow()

    // ===== 数据状态 =====

    private val _selectedQuality = MutableStateFlow("standard")
    val selectedQuality: StateFlow<String> = _selectedQuality.asStateFlow()

    private val _currentIdPhoto = MutableStateFlow<IdPhoto?>(null)
    val currentIdPhoto: StateFlow<IdPhoto?> = _currentIdPhoto.asStateFlow()

    private val _fourKExportSize = MutableStateFlow<ExportSize?>(null)
    val fourKExportSize: StateFlow<ExportSize?> = _fourKExportSize.asStateFlow()

    private val _savedToGallery = MutableStateFlow(false)
    val savedToGallery: StateFlow<Boolean> = _savedToGallery.asStateFlow()

    // 服务端生成的排版图URL
    private val _layoutUrl = MutableStateFlow<String?>(null)
    val layoutUrl: StateFlow<String?> = _layoutUrl.asStateFlow()

    // 缓存 export-all 结果，避免重复请求
    private var cachedExportAll: ExportAllResponse? = null

    // ===== 公开方法 =====

    /**
     * 设置当前证件照ID
     */
    fun setIdPhotoId(id: Int) {
        if (id <= 0) return
        _fourKExportSize.value = null
        viewModelScope.launch {
            val cached = repository.getCurrentIdPhoto()
            if (cached != null && cached.id == id) {
                _currentIdPhoto.value = cached
                return@launch
            }
            val detailResult = repository.getIdPhotoDetail(id)
            detailResult.onSuccess { detail ->
                _currentIdPhoto.value = detail
                repository.setCurrentIdPhoto(detail)
            }.onFailure { error ->
                Log.w(TAG, "setIdPhotoId load detail failed: id=$id", error)
                _currentIdPhoto.value = cached
            }
        }
    }

    /**
     * 设置当前证件照数据
     */
    fun setIdPhoto(idPhoto: IdPhoto) {
        _fourKExportSize.value = null
        _currentIdPhoto.value = idPhoto
        repository.setCurrentIdPhoto(idPhoto)
    }

    /**
     * 预取 export-all，获取服务端排版图URL用于预览
     */
    fun prefetchExportAll(idPhotoId: Int) {
        if (idPhotoId <= 0) return
        viewModelScope.launch {
            val result = ensureProcessedThenExportAll(idPhotoId)
            result.fold(
                onSuccess = { Log.d(TAG, "Prefetch export-all success, layoutUrl=${it.layout?.layoutUrl?.take(60)}") },
                onFailure = { Log.w(TAG, "Prefetch export-all failed", it) }
            )
        }
    }

    /**
     * 检查证件照是否已保存到证件夹
     */
    fun checkSavedStatus(idPhotoId: Int) {
        _savedToGallery.value = repository.isSavedToGallery(idPhotoId)
    }

    /**
     * 保存到证件夹
     */
    fun saveToGallery(idPhotoId: Int) {
        if (idPhotoId <= 0) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowToast("无效的证件照"))
            }
            return
        }
        repository.markAsSavedToGallery(idPhotoId)
        _savedToGallery.value = true
        viewModelScope.launch {
            _uiEvent.emit(UiEvent.ShowToast("已保存到证件夹"))
        }
    }

    fun renamePhoto(idPhotoId: Int, newName: String) {
        if (idPhotoId <= 0) return
        val safeName = newName.trim()
        if (safeName.isBlank()) return
        viewModelScope.launch {
            val result = repository.renameIdPhotoTitle(idPhotoId, safeName)
            result.onFailure { error ->
                Log.w(TAG, "renamePhoto sync failed: id=$idPhotoId", error)
                _uiEvent.emit(UiEvent.ShowToast("名称已修改，最近文档稍后同步"))
            }
        }
    }

    fun getCustomName(idPhotoId: Int): String? {
        return repository.getCustomName(idPhotoId)
    }

    /**
     * 选择导出质量
     * @param quality standard/hd/4k
     */
    fun selectQuality(quality: String) {
        _selectedQuality.value = quality
    }

    /**
     * 导出并保存到相册
     */
    fun exportAndSave(idPhotoId: Int) {
        if (idPhotoId < 0) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowToast("无效的证件照"))
            }
            return
        }

        viewModelScope.launch {
            _uiState.value = UiState.Loading("正在准备导出图片...")
            val exportUrlResult = ensureExportUrlForSelectedQuality(idPhotoId)
            exportUrlResult.fold(
                onSuccess = { exportUrl ->
                    _uiState.value = UiState.Loading("正在保存到相册...")
                    val sourceUrl = resolveExportSourceUrl(exportUrl, allowMattingOverride = true)
                    val saveResult = downloadAndSaveToGallery(sourceUrl)
                    saveResult.fold(
                        onSuccess = { localPath ->
                            _uiState.value = UiState.ExportSuccess(localPath)
                        },
                        onFailure = { error ->
                            _uiState.value = UiState.Error(error.message ?: "保存失败")
                        }
                    )
                },
                onFailure = { error ->
                    handleError(error)
                }
            )
        }
    }

    /**
     * 导出并分享
     */
    fun exportAndShare(idPhotoId: Int) {
        if (idPhotoId < 0) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowToast("无效的证件照"))
            }
            return
        }

        viewModelScope.launch {
            _uiState.value = UiState.Loading("正在准备分享...")
            val prepareResult = prepareShareImage(idPhotoId)
            prepareResult.fold(
                onSuccess = { localPath ->
                    _uiState.value = UiState.Idle
                    _uiEvent.emit(UiEvent.ShareImage(localPath))
                },
                onFailure = { error ->
                    if (error is IdPhotoException) {
                        handleError(error)
                    } else {
                        _uiState.value = UiState.Error(error.message ?: "分享失败")
                    }
                }
            )
        }
    }

    /**
     * 导出并分享到微信
     */
    fun exportAndShareToWeChat(idPhotoId: Int) {
        if (idPhotoId < 0) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowToast("无效的证件照"))
            }
            return
        }

        viewModelScope.launch {
            _uiState.value = UiState.Loading("正在准备分享...")
            val prepareResult = prepareShareImage(idPhotoId)
            prepareResult.fold(
                onSuccess = { localPath ->
                    _uiState.value = UiState.Idle
                    _uiEvent.emit(UiEvent.ShareToWeChat(localPath))
                },
                onFailure = { error ->
                    if (error is IdPhotoException) {
                        handleError(error)
                    } else {
                        _uiState.value = UiState.Error(error.message ?: "分享失败")
                    }
                }
            )
        }
    }

    /**
     * 复制分享链接到剪贴板
     */
    fun copyShareLink(idPhotoId: Int) {
        if (idPhotoId < 0) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowToast("无效的证件照"))
            }
            return
        }

        viewModelScope.launch {
            _uiState.value = UiState.Loading("正在生成链接...")
            val exportUrlResult = ensureExportUrlForSelectedQuality(idPhotoId)
            exportUrlResult.fold(
                onSuccess = { shareUrl ->
                    val finalUrl = resolveSignedUrlIfNeeded(shareUrl)
                    _uiState.value = UiState.Idle
                    // Copy to clipboard
                    val context = getApplication<Application>()
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("证件照链接", finalUrl)
                    clipboard.setPrimaryClip(clip)
                    _uiEvent.emit(UiEvent.ShowToast("链接已复制到剪贴板"))
                },
                onFailure = { error ->
                    handleError(error)
                }
            )
        }
    }

    /**
     * 导出指定文件大小范围的图片
     */
    fun exportWithKbRange(idPhotoId: Int, minKb: Int?, maxKb: Int?) {
        if (idPhotoId < 0) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowToast("无效的证件照"))
            }
            return
        }

        viewModelScope.launch {
            _uiState.value = UiState.Loading("正在压缩图片...")

            val result = if (_selectedQuality.value == "4k") {
                repository.exportPhotoDetailed(
                    idPhotoId = idPhotoId,
                    quality = "4k",
                    kbMin = minKb,
                    kbMax = maxKb
                ).map { exportResult ->
                    _fourKExportSize.value = exportResult.exportResponse.size
                    exportResult.idPhoto
                }
            } else {
                repository.exportPhoto(
                    idPhotoId = idPhotoId,
                    quality = _selectedQuality.value,
                    kbMin = minKb,
                    kbMax = maxKb
                )
            }

            result.fold(
                onSuccess = { idPhoto ->
                        _currentIdPhoto.value = idPhoto
                        _uiState.value = UiState.Loading("正在保存到相册...")

                        val exportUrl = getExportUrl(idPhoto)
                        if (exportUrl != null) {
                            val sourceUrl = resolveExportSourceUrl(exportUrl, allowMattingOverride = true)
                            val saveResult = downloadAndSaveToGallery(sourceUrl)
                        saveResult.fold(
                            onSuccess = { localPath ->
                                _uiState.value = UiState.ExportSuccess(localPath)
                            },
                            onFailure = { error ->
                                _uiState.value = UiState.Error(error.message ?: "保存失败")
                            }
                        )
                    } else {
                        _uiState.value = UiState.Error("导出URL为空")
                    }
                },
                onFailure = { error ->
                    handleError(error)
                }
            )
        }
    }

    /**
     * 导出全部产物（标清+高清+排版打印图）
     */
    fun exportAll(idPhotoId: Int) {
        if (idPhotoId < 0) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowToast("无效的证件照"))
            }
            return
        }

        viewModelScope.launch {
            _uiState.value = UiState.Loading("正在导出全部产物...")

            val result = ensureProcessedThenExportAll(idPhotoId)
            result.fold(
                onSuccess = { exportAllResponse ->
                    val standardUrl = exportAllResponse.standardExport?.exportUrl
                    if (standardUrl != null) {
                        _uiState.value = UiState.Loading("正在保存到相册...")
                        val sourceUrl = resolveExportSourceUrl(standardUrl, allowMattingOverride = true)
                        val saveResult = downloadAndSaveToGallery(sourceUrl)
                        saveResult.fold(
                            onSuccess = { localPath ->
                                _uiState.value = UiState.ExportSuccess(localPath)
                            },
                            onFailure = { error ->
                                _uiState.value = UiState.Error(error.message ?: "保存失败")
                            }
                        )
                    } else {
                        _uiState.value = UiState.Error("导出URL为空")
                    }
                },
                onFailure = { error ->
                    handleError(error)
                }
            )
        }
    }

    /**
     * 更新证件夹关联（服务端）
     * @param idPhotoId 证件照ID
     * @param addToFolder true=添加到证件夹, false=从证件夹移除
     */
    fun updateFolder(idPhotoId: Int, addToFolder: Boolean) {
        if (idPhotoId <= 0) return

        viewModelScope.launch {
            val result = repository.updateFolder(idPhotoId, addToFolder)
            result.fold(
                onSuccess = {
                    if (addToFolder) {
                        repository.markAsSavedToGallery(idPhotoId)
                        _savedToGallery.value = true
                        _uiEvent.emit(UiEvent.ShowToast("已保存到证件夹"))
                    } else {
                        repository.removeSavedToGallery(idPhotoId)
                        _savedToGallery.value = false
                        _uiEvent.emit(UiEvent.ShowToast("已从证件夹移除"))
                    }
                },
                onFailure = { error ->
                    Log.e(TAG, "Update folder failed", error)
                    _uiEvent.emit(UiEvent.ShowToast(error.message ?: "操作失败"))
                }
            )
        }
    }

    /**
     * 下载指定质量的证件照到相册
     * @param idPhotoId 证件照ID
     * @param quality standard/hd/4k/layout
     */
    fun downloadPhoto(idPhotoId: Int, quality: String, backgroundColor: String? = null) {
        if (idPhotoId < 0) {
            viewModelScope.launch {
                _uiEvent.emit(UiEvent.ShowToast("无效的证件照"))
            }
            return
        }

        viewModelScope.launch {
            _uiState.value = UiState.Loading("正在准备下载...")

            if (quality == "layout") {
                downloadLayoutLocal(idPhotoId, backgroundColor)
                return@launch
            }

            val exportUrlResult = ensureExportUrl(idPhotoId, quality)
            exportUrlResult.fold(
                onSuccess = { exportUrl ->
                    _uiState.value = UiState.Loading("正在保存到相册...")
                    val sourceUrl = resolveExportSourceUrl(exportUrl, allowMattingOverride = true)
                    val saveResult = downloadAndSaveToGallery(sourceUrl)
                    saveResult.fold(
                        onSuccess = { localPath ->
                            _uiState.value = UiState.ExportSuccess(localPath)
                        },
                        onFailure = { error ->
                            _uiState.value = UiState.Error(error.message ?: "保存失败")
                        }
                    )
                },
                onFailure = { error ->
                    handleError(error)
                }
            )
        }
    }

    /**
     * 本地合成排版照并保存到相册
     */
    private suspend fun downloadLayoutLocal(idPhotoId: Int, backgroundColor: String?) {
        try {
            val idPhoto = _currentIdPhoto.value
                ?: ensureLoadedIdPhoto(idPhotoId).getOrElse {
                    _uiState.value = UiState.Error("加载证件照失败")
                    return
                }
            val photoUrl = idPhoto.processedUrl ?: idPhoto.originalUrl
            if (photoUrl.isNullOrBlank()) {
                _uiState.value = UiState.Error("证件照URL为空")
                return
            }

            _uiState.value = UiState.Loading("正在生成排版照...")

            val context = getApplication<Application>()
            val ossManager = OSSManager.getInstance(context)
            val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(photoUrl) ?: photoUrl

            val photoBitmap = withContext(Dispatchers.IO) {
                Glide.with(context)
                    .asBitmap()
                    .load(signedUrl)
                    .submit()
                    .get()
            }

            val bgColor = backgroundColor ?: idPhoto.backgroundColor
            val layoutBitmap = layoutComposer.compose(photoBitmap, bgColor)

            _uiState.value = UiState.Loading("正在保存到相册...")
            val saveResult = saveBitmapToGallery(layoutBitmap, "Layout")
            layoutBitmap.recycle()

            saveResult.fold(
                onSuccess = { localPath ->
                    _uiState.value = UiState.ExportSuccess(localPath)
                },
                onFailure = { error ->
                    _uiState.value = UiState.Error(error.message ?: "保存失败")
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Download layout local failed", e)
            _uiState.value = UiState.Error("排版照生成失败")
        }
    }

    /**
     * 保存 Bitmap 到相册
     */
    private suspend fun saveBitmapToGallery(bitmap: Bitmap, tag: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val context = getApplication<Application>()
            val filename = "ID_Photo_${tag}_${System.currentTimeMillis()}.jpg"
            val outputStream: OutputStream?
            val savedPath: String

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LuminaIdPhoto")
                }
                val uri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    contentValues
                ) ?: return@withContext Result.failure(Exception("创建文件失败"))
                outputStream = context.contentResolver.openOutputStream(uri)
                savedPath = uri.toString()
            } else {
                val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val idPhotoDir = File(picturesDir, "LuminaIdPhoto")
                if (!idPhotoDir.exists()) idPhotoDir.mkdirs()
                val file = File(idPhotoDir, filename)
                outputStream = FileOutputStream(file)
                savedPath = file.absolutePath
            }

            outputStream?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
            }
            Log.d(TAG, "Layout image saved to: $savedPath")
            Result.success(savedPath)
        } catch (e: Exception) {
            Log.e(TAG, "Save layout to gallery failed", e)
            Result.failure(e)
        }
    }

    /**
     * 清除错误状态
     */
    fun clearError() {
        _uiState.value = UiState.Idle
    }

    // ===== 私有方法 =====

    private suspend fun ensureLoadedIdPhoto(idPhotoId: Int): Result<IdPhoto> {
        val cached = _currentIdPhoto.value ?: repository.getCurrentIdPhoto()
        if (cached != null && cached.id == idPhotoId) {
            _currentIdPhoto.value = cached
            repository.setCurrentIdPhoto(cached)
            return Result.success(cached)
        }

        val detailResult = repository.getIdPhotoDetail(idPhotoId)
        return detailResult.onSuccess { detail ->
            _currentIdPhoto.value = detail
            repository.setCurrentIdPhoto(detail)
        }
    }

    private suspend fun ensureProcessedThenExportAll(idPhotoId: Int): Result<ExportAllResponse> {
        // 有缓存直接返回
        cachedExportAll?.let { return Result.success(it) }

        val loaded = ensureLoadedIdPhoto(idPhotoId).getOrElse { return Result.failure(it) }
        if (loaded.processedUrl.isNullOrBlank()) {
            Log.d(TAG, "processedUrl is empty, skip server background API and continue export-all")
        }

        val exportAllResult = repository.exportAll(idPhotoId)
        exportAllResult.onSuccess { response ->
            cachedExportAll = response
            response.layout?.layoutUrl?.let { _layoutUrl.value = it }
            repository.getCurrentIdPhoto()?.let { latest ->
                _currentIdPhoto.value = latest
            }
        }
        return exportAllResult
    }

    private suspend fun ensureExportUrlForSelectedQuality(idPhotoId: Int): Result<String> {
        return ensureExportUrl(idPhotoId, _selectedQuality.value)
    }

    private suspend fun ensureExportUrl(idPhotoId: Int, quality: String): Result<String> {
        return if (quality == "4k") {
            val fourKResult = repository.exportPhotoDetailed(
                idPhotoId = idPhotoId,
                quality = "4k"
            )
            fourKResult.mapCatching { exportResult ->
                _currentIdPhoto.value = exportResult.idPhoto
                _fourKExportSize.value = exportResult.exportResponse.size
                exportResult.exportResponse.exportUrl ?: getExportUrl(exportResult.idPhoto, quality)
                    ?: throw IllegalStateException("导出URL为空")
            }
        } else {
            val allResult = ensureProcessedThenExportAll(idPhotoId)
            allResult.mapCatching { exportAll ->
                val url = when (quality) {
                    "hd" -> exportAll.hdExport?.exportUrl ?: exportAll.standardExport?.exportUrl
                    else -> exportAll.standardExport?.exportUrl ?: exportAll.hdExport?.exportUrl
                }
                url ?: throw IllegalStateException("导出URL为空")
            }
        }
    }

    private suspend fun prepareShareImage(idPhotoId: Int): Result<String> {
        val exportUrlResult = ensureExportUrlForSelectedQuality(idPhotoId)
        return exportUrlResult.fold(
            onSuccess = { exportUrl ->
                val sourceUrl = resolveExportSourceUrl(exportUrl, allowMattingOverride = true)
                downloadToCache(sourceUrl)
            },
            onFailure = { error ->
                Result.failure(error)
            }
        )
    }

    private fun getExportUrl(idPhoto: IdPhoto, quality: String = _selectedQuality.value): String? {
        val exportUrls = idPhoto.exportUrls ?: return idPhoto.processedUrl

        return when (quality) {
            "4k" -> exportUrls.fourK ?: exportUrls.hd ?: exportUrls.standard
            "hd" -> exportUrls.hd ?: exportUrls.standard
            else -> exportUrls.standard
        } ?: idPhoto.processedUrl
    }

    private suspend fun resolveSignedUrlIfNeeded(url: String): String = withContext(Dispatchers.IO) {
        val context = getApplication<Application>()
        val ossManager = OSSManager.getInstance(context)
        if (ossManager.isPrivateOssUrl(url)) {
            ossManager.generateSignedUrlWithAutoRefresh(url)
        } else {
            url
        }
    }

    private suspend fun downloadAndSaveToGallery(imageUrl: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val context = getApplication<Application>()
            val finalUrl = resolveSignedUrlIfNeeded(imageUrl)

            // Download image using Glide
            val bitmap = Glide.with(context)
                .asBitmap()
                .load(finalUrl)
                .submit()
                .get()
            val bgColor = _currentIdPhoto.value?.backgroundColor
            val outputBitmap = applyBackgroundIfNeeded(bitmap, bgColor)

            // Save to gallery
            val filename = "ID_Photo_${System.currentTimeMillis()}.jpg"

            val outputStream: OutputStream?
            val savedPath: String

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Android 10+ use MediaStore
                val contentValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LuminaIdPhoto")
                }

                val uri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    contentValues
                )

                if (uri == null) {
                    return@withContext Result.failure(Exception("创建文件失败"))
                }

                outputStream = context.contentResolver.openOutputStream(uri)
                savedPath = uri.toString()
            } else {
                // Android 9 and below
                val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val idPhotoDir = File(picturesDir, "LuminaIdPhoto")
                if (!idPhotoDir.exists()) {
                    idPhotoDir.mkdirs()
                }

                val file = File(idPhotoDir, filename)
                outputStream = FileOutputStream(file)
                savedPath = file.absolutePath
            }

            outputStream?.use { stream ->
                outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
            }

            Log.d(TAG, "Image saved to: $savedPath")
            Result.success(savedPath)
        } catch (e: Exception) {
            Log.e(TAG, "Save to gallery failed", e)
            Result.failure(e)
        }
    }

    private suspend fun downloadToCache(imageUrl: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val context = getApplication<Application>()
            val finalUrl = resolveSignedUrlIfNeeded(imageUrl)

            // Download image using Glide
            val bitmap = Glide.with(context)
                .asBitmap()
                .load(finalUrl)
                .submit()
                .get()
            val bgColor = _currentIdPhoto.value?.backgroundColor
            val outputBitmap = applyBackgroundIfNeeded(bitmap, bgColor)

            // Save to cache
            val filename = "share_${System.currentTimeMillis()}.jpg"
            val cacheDir = File(context.cacheDir, "id_photo_share")
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }

            val file = File(cacheDir, filename)
            FileOutputStream(file).use { stream ->
                outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream)
            }

            Log.d(TAG, "Image saved to cache: ${file.absolutePath}")
            Result.success(file.absolutePath)
        } catch (e: Exception) {
            Log.e(TAG, "Download to cache failed", e)
            Result.failure(e)
        }
    }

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
                    _uiEvent.emit(UiEvent.ShowVipDialog("今日免费次数已用完，升级VIP享无限次"))
                }
                else -> {
                    _uiState.value = UiState.Error(error.message ?: "操作失败")
                }
            }
        }
    }

    private fun resolveExportSourceUrl(
        exportUrl: String,
        allowMattingOverride: Boolean
    ): String {
        if (!allowMattingOverride) return exportUrl
        val current = _currentIdPhoto.value
        val photoId = current?.id ?: return exportUrl
        if (photoId <= 0) return exportUrl
        val mattingBaseMode =
            repository.getEditPreviewMode(photoId) == IdPhotoRepository.EditPreviewMode.MATTING
        if (!mattingBaseMode) return exportUrl
        val latest = repository.getCurrentIdPhoto()?.takeIf { it.id == photoId }
        val mattingSource = current.mattingUrl?.takeIf { it.isNotBlank() }
            ?: latest?.mattingUrl?.takeIf { it.isNotBlank() }
        if (mattingSource.isNullOrBlank()) return exportUrl
        if (latest != null && latest != current) {
            _currentIdPhoto.value = latest
        }
        return mattingSource
    }

    private fun applyBackgroundIfNeeded(bitmap: Bitmap, backgroundColor: String?): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val resolvedColor = try {
            Color.parseColor(backgroundColor ?: "#FFFFFF")
        } catch (e: Exception) {
            Color.WHITE
        }
        val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(resolvedColor)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        return output
    }
}
