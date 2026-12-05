package com.example.lumiscan.ui.fragment.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.data.repository.WatermarkRepository
import com.example.lumiscan.ui.activity.WatermarkResultActivity
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.util.GlideEngine
import com.luck.picture.lib.basic.PictureSelector
import com.luck.picture.lib.config.SelectMimeType
import com.luck.picture.lib.entity.LocalMedia
import com.luck.picture.lib.interfaces.OnResultCallbackListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 去除水印 Fragment
 * 拍摄或选择图片后直接去水印，然后保存到云端
 */
class WatermarkRemoveFragment : BaseCameraFragment() {

    companion object {
        fun newInstance() = WatermarkRemoveFragment()
    }

    private lateinit var watermarkRepository: WatermarkRepository
    private lateinit var cloudScanService: CloudScanService

    // 权限请求后的待执行操作
    private var pendingActionAfterPermission: (() -> Unit)? = null

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.values.all { it }
        if (allGranted) {
            pendingActionAfterPermission?.invoke()
        } else {
            Toast.makeText(requireContext(), "需要存储权限才能访问相册", Toast.LENGTH_SHORT).show()
        }
        pendingActionAfterPermission = null
    }

    override fun getCameraMode() = CameraMode.WATERMARK_REMOVE

    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_simple

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        watermarkRepository = WatermarkRepository.getInstance(requireContext())
        cloudScanService = CloudScanService(requireContext())
        return FrameLayout(requireContext())
    }

    override fun setupCaptureControls(container: ViewGroup) {
        container.findViewById<View>(R.id.btnCapture)?.setOnClickListener {
            requireLoginThen { takePhoto() }
        }

        container.findViewById<View>(R.id.btnGallery)?.setOnClickListener {
            requireLoginThen { checkPermissionAndOpenGallery() }
        }
    }

    /**
     * 检查登录状态，如果未登录则弹出登录弹窗，登录成功后执行回调
     */
    private fun requireLoginThen(action: () -> Unit) {
        if (SessionManager.isLoggedIn(requireContext())) {
            action()
        } else {
            val loginDialog = LoginBottomSheetDialogFragment()
            loginDialog.onLoginSuccess = {
                action()
            }
            loginDialog.show(childFragmentManager, "LoginBottomSheetDialogFragment")
        }
    }

    override fun onPhotoTaken(path: String) {
        // 拍照完成后直接去水印，然后保存到云端
        processAndUpload(path)
    }

    /**
     * 检查存储权限并打开相册
     */
    private fun checkPermissionAndOpenGallery() {
        if (hasStoragePermission()) {
            openGallery()
        } else {
            pendingActionAfterPermission = { openGallery() }
            requestStoragePermission()
        }
    }

    /**
     * 检查是否有存储权限
     */
    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * 请求存储权限
     */
    private fun requestStoragePermission() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        storagePermissionLauncher.launch(permissions)
    }

    override fun onResume() {
        super.onResume()
        // 从设置界面返回后，检查权限是否已授予
        if (pendingActionAfterPermission != null && hasStoragePermission()) {
            pendingActionAfterPermission?.invoke()
            pendingActionAfterPermission = null
        }
    }

    private fun openGallery() {
        PictureSelector.create(requireActivity())
            .openGallery(SelectMimeType.ofImage())
            .setMaxSelectNum(1)
            .isDisplayCamera(false)
            .setImageEngine(GlideEngine.createGlideEngine())
            .forResult(object : OnResultCallbackListener<LocalMedia> {
                override fun onResult(result: ArrayList<LocalMedia>?) {
                    if (!result.isNullOrEmpty()) {
                        val media = result[0]
                        // 获取图片路径
                        val imagePath = media.realPath ?: media.path ?: ""
                        if (imagePath.isNotEmpty()) {
                            processAndUpload(imagePath)
                        }
                    }
                }

                override fun onCancel() {}
            })
    }

    /**
     * 去水印并保存到云端
     * 流程：加载图片 -> 去水印 -> 保存到云端 -> 跳转结果页
     */
    private fun processAndUpload(imagePath: String) {
        lifecycleScope.launch {
            try {
                // 1. 加载原图
                showLoading("正在处理...")
                val originalBitmap = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(imagePath)
                }

                if (originalBitmap == null) {
                    hideLoading()
                    Toast.makeText(requireContext(), "无法加载图片", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 2. 去水印
                showLoading("正在去除水印...")
                val processResult = withContext(Dispatchers.IO) {
                    cloudScanService.removeWatermarkWithRetry(originalBitmap)
                }

                if (processResult.isFailure) {
                    hideLoading()
                    Toast.makeText(requireContext(), "去水印失败: ${processResult.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val processedBitmap = processResult.getOrNull()!!

                // 3. 上传原图和处理后的图片到云端
                showLoading("正在保存到云端...")
                val uploadResult = withContext(Dispatchers.IO) {
                    watermarkRepository.saveWithOriginalAndProcessed(imagePath, processedBitmap)
                }

                hideLoading()

                if (uploadResult.isSuccess) {
                    val result = uploadResult.getOrNull()!!
                    // 上传成功，跳转到结果页面（传递去水印后的路径和原图路径）
                    WatermarkResultActivity.start(
                        context = requireContext(),
                        imagePath = result.localPath,
                        originalPath = imagePath,  // 原图路径
                        isProcessed = true
                    )
                    // 发送广播通知文档列表刷新
                    requireContext().sendBroadcast(Intent("com.example.lumiscan.DOCUMENT_SAVED"))
                } else {
                    // 上传失败但本地保存成功
                    val localPath = uploadResult.getOrNull()?.localPath
                    if (localPath != null) {
                        Toast.makeText(requireContext(), "已保存到本地，云端同步失败", Toast.LENGTH_SHORT).show()
                        WatermarkResultActivity.start(
                            context = requireContext(),
                            imagePath = localPath,
                            originalPath = imagePath,
                            isProcessed = true
                        )
                    } else {
                        hideLoading()
                        Toast.makeText(requireContext(), "保存失败", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(requireContext(), "处理失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun handleBackPressed(): Boolean = false
}
