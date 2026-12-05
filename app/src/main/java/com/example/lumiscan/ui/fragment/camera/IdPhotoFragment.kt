package com.example.lumiscan.ui.fragment.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.dto.IdPhotoSpec
import com.example.lumiscan.databinding.FragmentIdPhotoBinding
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.ui.activity.idphoto.IdPhotoClothesSelectActivity
import com.example.lumiscan.ui.activity.idphoto.IdPhotoHomeActivity
import com.example.lumiscan.util.GlideEngine
import com.luck.picture.lib.basic.PictureSelector
import com.luck.picture.lib.config.SelectMimeType
import com.luck.picture.lib.entity.LocalMedia
import com.luck.picture.lib.interfaces.OnResultCallbackListener
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 证件照 Fragment
 * 支持人脸引导框、规格选择、前后摄像头切换
 */
class IdPhotoFragment : BaseCameraFragment() {

    companion object {
        fun newInstance() = IdPhotoFragment()
    }

    private var _binding: FragmentIdPhotoBinding? = null
    private val binding get() = _binding!!

    // 当前是否使用前置摄像头
    private var isFrontCamera = true

    // 当前选择的规格
    private var selectedSpec: IdPhotoSpec? = null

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

    override fun getCameraMode() = CameraMode.ID_PHOTO

    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_idphoto

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentIdPhotoBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupViews()
        // 默认使用前置摄像头
        switchToFrontCamera()
        // 检查是否有传入的规格信息
        loadSelectedSpec()
    }

    /**
     * 加载从 IdPhotoHomeActivity 传递过来的规格信息
     */
    private fun loadSelectedSpec() {
        val specJson = activity?.intent?.getStringExtra(UnifiedCameraActivity.EXTRA_SELECTED_SPEC_JSON)
        if (!specJson.isNullOrEmpty()) {
            try {
                val spec = Gson().fromJson(specJson, IdPhotoSpec::class.java)
                selectedSpec = spec
                updateSpecDisplay(spec)
                return
            } catch (e: Exception) {
                // 解析失败，使用默认规格
            }
        }
        // 没有传递规格或解析失败，使用默认的一寸照规格
        setDefaultSpec()
    }

    /**
     * 设置默认的一寸照规格
     */
    private fun setDefaultSpec() {
        val defaultSpec = IdPhotoSpec(
            id = 1,
            name = "一寸照",
            category = "common",
            widthMm = 25f,
            heightMm = 35f,
            widthPx = 295,
            heightPx = 413,
            isHot = true
        )
        selectedSpec = defaultSpec
        updateSpecDisplay(defaultSpec)
    }

    private fun setupViews() {
        // 规格选择器点击 - 跳转到规格模板页面
        binding.llSpecSelector.setOnClickListener {
            navigateToSpecSelector()
        }

    }

    override fun setupCaptureControls(container: ViewGroup) {
        // 拍摄按钮
        container.findViewById<View>(R.id.btnCapture)?.setOnClickListener {
            requireLoginThen { takePhoto() }
        }

        // 镜头翻转按钮
        container.findViewById<View>(R.id.btnFlip)?.setOnClickListener {
            toggleCamera()
        }

        // 相册导入按钮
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

    /**
     * 切换到前置摄像头
     */
    private fun switchToFrontCamera() {
        isFrontCamera = true
        viewModel.cameraManager.switchCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
    }

    /**
     * 切换摄像头
     */
    private fun toggleCamera() {
        isFrontCamera = !isFrontCamera
        val selector = if (isFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        viewModel.cameraManager.switchCamera(selector)
    }

    /**
     * 跳转到规格模板页面选择规格
     */
    private fun navigateToSpecSelector() {
        val intent = android.content.Intent(requireContext(), IdPhotoHomeActivity::class.java)
        // 传递标记，让 IdPhotoHomeActivity 知道需要直接打开规格模板 TAB
        intent.putExtra(IdPhotoHomeActivity.EXTRA_OPEN_SPECS_TAB, true)
        // 传递标记，表示是从拍摄页进入的，选择后需要返回拍摄
        intent.putExtra(IdPhotoHomeActivity.EXTRA_SELECT_FOR_CAMERA, true)
        startActivity(intent)
        // 关闭当前的相机页面
        activity?.finish()
    }

    /**
     * 更新规格显示
     */
    private fun updateSpecDisplay(spec: IdPhotoSpec) {
        // 更新规格选择器的文字显示
        binding.tvCurrentSpec.text = "${spec.name} (${spec.widthMm.toInt()}x${spec.heightMm.toInt()}mm)"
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

    /**
     * 打开相册选择图片
     */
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
                        val path = media.realPath ?: media.path ?: return
                        navigateToEdit(path)
                    }
                }

                override fun onCancel() {}
            })
    }

    override fun onPhotoTaken(path: String) {
        navigateToEdit(path)
    }

    /**
     * 跳转到编辑页面
     */
    private fun navigateToEdit(imagePath: String) {
        val intent = android.content.Intent(requireContext(), IdPhotoClothesSelectActivity::class.java)
        intent.putExtra("IMAGE_PATH", imagePath)
        // 传递选中的规格信息
        selectedSpec?.let { spec ->
            intent.putExtra("SPEC_JSON", Gson().toJson(spec))
        }
        startActivity(intent)
    }

    override fun onResume() {
        super.onResume()
        // 从设置界面返回后，检查权限是否已授予
        if (pendingActionAfterPermission != null && hasStoragePermission()) {
            pendingActionAfterPermission?.invoke()
            pendingActionAfterPermission = null
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
