package com.example.lumiscan.core.camera

import android.content.Context
import android.util.Log
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.lumiscan.core.util.FileUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 统一相机管理器
 * 封装 CameraX 的初始化、生命周期管理、模式切换等功能
 */
class CameraManager(private val context: Context) {

    companion object {
        private const val TAG = "CameraManager"
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var previewView: PreviewView? = null
    private var lifecycleOwner: LifecycleOwner? = null

    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val _isFlashOn = MutableStateFlow(false)
    val isFlashOn: StateFlow<Boolean> = _isFlashOn.asStateFlow()

    private val _isCameraReady = MutableStateFlow(false)
    val isCameraReady: StateFlow<Boolean> = _isCameraReady.asStateFlow()

    private var currentMode: CameraMode = CameraMode.DOCUMENT_SCAN
    private var imageAnalyzer: ImageAnalysis.Analyzer? = null
    private var currentCameraSelector: CameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

    /**
     * 初始化相机
     * @param lifecycleOwner 生命周期所有者
     * @param previewView 预览视图
     * @param mode 初始模式
     * @param onReady 相机就绪回调
     * @param onError 错误回调
     */
    fun initialize(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        mode: CameraMode,
        onReady: () -> Unit = {},
        onError: (Exception) -> Unit = {}
    ) {
        this.lifecycleOwner = lifecycleOwner
        this.previewView = previewView
        this.currentMode = mode

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                bindCamera(mode)
                _isCameraReady.value = true
                onReady()
            } catch (e: Exception) {
                Log.e(TAG, "Camera initialization failed", e)
                _isCameraReady.value = false
                onError(e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /**
     * 切换相机模式
     * 保持预览不中断，只切换 use case
     */
    fun switchMode(mode: CameraMode) {
        if (currentMode == mode) return

        val previousMode = currentMode
        currentMode = mode

        // 检查是否需要切换摄像头
        // 从其他模式切换到证件照模式时，使用前置摄像头
        // 从证件照模式切换到其他模式时，恢复后置摄像头
        val needsCameraSwitch = when {
            mode == CameraMode.ID_PHOTO && currentCameraSelector != CameraSelector.DEFAULT_FRONT_CAMERA -> {
                currentCameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                true
            }
            previousMode == CameraMode.ID_PHOTO && mode != CameraMode.ID_PHOTO -> {
                currentCameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                true
            }
            else -> false
        }

        // 如果 use case 类型相同（都是 ImageCapture 或者都是 ImageAnalysis），不需要重新绑定
        val needsRebind = when {
            needsCameraSwitch -> true // 摄像头切换需要重新绑定
            previousMode == CameraMode.QR_SCAN && mode != CameraMode.QR_SCAN -> true
            previousMode != CameraMode.QR_SCAN && mode == CameraMode.QR_SCAN -> true
            else -> false // 相同类型的模式之间切换不需要重新绑定相机
        }

        if (needsRebind) {
            rebindUseCases(mode)
        }
    }

    /**
     * 设置图像分析器（用于二维码扫描）
     */
    fun setImageAnalyzer(analyzer: ImageAnalysis.Analyzer?) {
        this.imageAnalyzer = analyzer
        // 如果当前是二维码模式，更新分析器
        if (currentMode == CameraMode.QR_SCAN) {
            imageAnalysis?.setAnalyzer(cameraExecutor, analyzer ?: return)
        }
    }

    /**
     * 重新绑定 use cases（保持 Preview 复用）
     * 用于在不同类型模式之间切换（ImageCapture <-> ImageAnalysis）
     */
    private fun rebindUseCases(mode: CameraMode) {
        val provider = cameraProvider ?: return
        val owner = lifecycleOwner ?: return
        val view = previewView ?: return

        try {
            // 解绑所有
            provider.unbindAll()

            // 复用或创建 Preview
            if (preview == null) {
                preview = Preview.Builder().build()
            }
            preview?.setSurfaceProvider(view.surfaceProvider)

            // 根据模式选择 use case
            val useCases = mutableListOf<UseCase>(preview!!)

            when (mode) {
                CameraMode.QR_SCAN -> {
                    // 二维码模式使用 ImageAnalysis
                    imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build().also { analysis ->
                            imageAnalyzer?.let { analyzer ->
                                analysis.setAnalyzer(cameraExecutor, analyzer)
                            }
                        }
                    useCases.add(imageAnalysis!!)
                }
                else -> {
                    // 其他模式使用 ImageCapture
                    if (imageCapture == null) {
                        imageCapture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                            .build()
                    }
                    useCases.add(imageCapture!!)
                }
            }

            camera = provider.bindToLifecycle(
                owner,
                currentCameraSelector,
                *useCases.toTypedArray()
            )

            // 恢复闪光灯状态
            if (_isFlashOn.value) {
                camera?.cameraControl?.enableTorch(true)
            }

            Log.d(TAG, "Camera rebound for mode: $mode")
        } catch (e: Exception) {
            Log.e(TAG, "Camera rebinding failed", e)
        }
    }

    private fun bindCamera(mode: CameraMode) {
        val provider = cameraProvider ?: return
        val owner = lifecycleOwner ?: return
        val view = previewView ?: return

        try {
            // 先解绑所有
            provider.unbindAll()

            // 创建预览
            preview = Preview.Builder().build().also {
                it.setSurfaceProvider(view.surfaceProvider)
            }

            // 根据模式选择 use case
            val useCases = mutableListOf<UseCase>(preview!!)

            when (mode) {
                CameraMode.QR_SCAN -> {
                    // 二维码模式使用 ImageAnalysis
                    imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build().also { analysis ->
                            imageAnalyzer?.let { analyzer ->
                                analysis.setAnalyzer(cameraExecutor, analyzer)
                            }
                        }
                    useCases.add(imageAnalysis!!)
                }
                else -> {
                    // 其他模式使用 ImageCapture
                    imageCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .build()
                    useCases.add(imageCapture!!)
                }
            }

            camera = provider.bindToLifecycle(
                owner,
                currentCameraSelector,
                *useCases.toTypedArray()
            )

            // 恢复闪光灯状态
            if (_isFlashOn.value) {
                camera?.cameraControl?.enableTorch(true)
            }

            Log.d(TAG, "Camera bound successfully for mode: $mode")
        } catch (e: Exception) {
            Log.e(TAG, "Camera binding failed", e)
        }
    }

    /**
     * 切换闪光灯
     */
    fun toggleFlash(): Boolean {
        val cam = camera ?: return false
        val newState = !_isFlashOn.value
        cam.cameraControl.enableTorch(newState)
        _isFlashOn.value = newState
        return newState
    }

    /**
     * 设置闪光灯状态
     */
    fun setFlashEnabled(enabled: Boolean) {
        val cam = camera ?: return
        cam.cameraControl.enableTorch(enabled)
        _isFlashOn.value = enabled
    }

    /**
     * 切换前后摄像头
     * @param cameraSelector 摄像头选择器
     */
    fun switchCamera(cameraSelector: CameraSelector) {
        if (currentCameraSelector == cameraSelector) return
        currentCameraSelector = cameraSelector
        bindCamera(currentMode)
    }

    /**
     * 拍照
     * @param onSuccess 成功回调，返回图片路径
     * @param onError 失败回调
     */
    fun takePhoto(
        onSuccess: (String) -> Unit,
        onError: (Exception) -> Unit
    ) {
        val capture = imageCapture ?: run {
            onError(IllegalStateException("ImageCapture not available in current mode"))
            return
        }

        val photoFile = File(
            FileUtil.getTempDir(context),
            FileUtil.generateUniqueFileName("IMG", "jpg")
        )

        val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    onSuccess(photoFile.absolutePath)
                }

                override fun onError(exception: ImageCaptureException) {
                    onError(exception)
                }
            }
        )
    }

    /**
     * 释放资源
     */
    fun release() {
        try {
            cameraProvider?.unbindAll()
            cameraExecutor.shutdown()
            _isCameraReady.value = false
            _isFlashOn.value = false
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing camera", e)
        }
    }

    /**
     * 暂停相机（解绑但不释放资源）
     */
    fun pause() {
        cameraProvider?.unbindAll()
    }

    /**
     * 恢复相机
     */
    fun resume() {
        if (cameraProvider != null && lifecycleOwner != null) {
            bindCamera(currentMode)
        }
    }
}
