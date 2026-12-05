package com.example.lumiscan.ui.fragment.camera

import android.Manifest
import android.app.Activity
import android.app.ProgressDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.dto.FeatureQuotaDto.FeatureKey
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.databinding.FragmentExamEraseBinding
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import com.example.lumiscan.data.repository.HandwritingRemovalRepository
import com.example.lumiscan.data.service.PageLimitException
import com.example.lumiscan.ui.activity.DocumentDetailActivity
import com.example.lumiscan.util.GlideEngine
import com.luck.picture.lib.basic.PictureSelector
import com.luck.picture.lib.config.SelectMimeType
import com.luck.picture.lib.entity.LocalMedia
import com.luck.picture.lib.interfaces.OnResultCallbackListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 试卷擦除 Fragment
 * 支持单页/多页模式
 * - 单页模式：拍摄后立即处理并跳转
 * - 多页模式：收集原图 → 点击完成 → 跳转详情页 → 后台逐张处理
 */
class ExamEraseFragment : BaseCameraFragment() {

    companion object {
        fun newInstance() = ExamEraseFragment()
    }

    private var _binding: FragmentExamEraseBinding? = null
    private val binding get() = _binding!!

    private val cloudScanService by lazy { CloudScanService(requireContext()) }
    private val handwritingRepository by lazy { HandwritingRemovalRepository.getInstance(requireContext()) }
    private var progressDialog: ProgressDialog? = null
    private var pageModeIndicatorReady = false
    private var hasAppliedPageModeState = false

    // 多页模式：收集的原图路径列表（不立即处理）
    private val pendingImagePaths = mutableListOf<String>()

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

    override fun getCameraMode() = CameraMode.EXAM_ERASE

    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_exam_erase

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentExamEraseBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupViews()
        observeState()
    }

    private fun setupViews() {
        // 单页/多页切换
        binding.btnSinglePage.setOnClickListener { switchPageMode(false) }
        binding.btnMultiPage.setOnClickListener { switchPageMode(true) }

        // 浮动完成按钮
        binding.btnFloatingDone.setOnClickListener { finishMultiPageCapture() }

        // 浮动缩略图点击也可完成
        binding.floatingThumbnailContainer.setOnClickListener { finishMultiPageCapture() }

        // 仅扫描模式下隐藏单页/多页切换，默认多页模式
        if (viewModel.isScanOnlyMode.value) {
            binding.pageModeToggle.visibility = View.GONE
            viewModel.setMultiPageMode(true)
        }

        // 初始化UI状态
        updatePageModeUI()
        binding.pageModeToggle.doOnLayout {
            pageModeIndicatorReady = true
            updatePageModeUI(animate = false)
        }
    }

    override fun setupCaptureControls(container: ViewGroup) {
        container.findViewById<View>(R.id.btnCapture)?.setOnClickListener {
            requireLoginThen { takePhoto() }
        }

        container.findViewById<View>(R.id.btnGallery)?.setOnClickListener {
            requireLoginThen { checkPermissionAndOpenGallery() }
        }

        container.findViewById<View>(R.id.btnDone)?.setOnClickListener {
            finishMultiPageCapture()
        }

        // 更新右侧按钮显示状态
        updateRightButtonVisibility(container)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 观察多页模式状态
                launch {
                    viewModel.isMultiPageMode.collectLatest {
                        updatePageModeUI(
                            animate = hasAppliedPageModeState && pageModeIndicatorReady
                        )
                        hasAppliedPageModeState = true
                        updateCaptureControlsVisibility()
                    }
                }
            }
        }
    }

    private fun switchPageMode(isMultiPage: Boolean) {
        // 如果切换到单页模式且有待处理的图片，提示用户
        if (!isMultiPage && pendingImagePaths.isNotEmpty()) {
            Toast.makeText(requireContext(), "已选择的图片将被保留，点击完成可创建文档", Toast.LENGTH_SHORT).show()
        }
        viewModel.setMultiPageMode(isMultiPage)
    }

    private fun updatePageModeUI(animate: Boolean = false) {
        val isMultiPage = viewModel.isMultiPageMode.value

        updatePageModeIndicator(isMultiPage, animate)

        // 更新文字颜色
        binding.tvSinglePage.setTextColor(
            if (!isMultiPage) 0xFFFFFFFF.toInt() else 0x80FFFFFF.toInt()
        )
        binding.tvMultiPage.setTextColor(
            if (isMultiPage) 0xFFFFFFFF.toInt() else 0x80FFFFFF.toInt()
        )
    }

    private fun updatePageModeIndicator(isMultiPage: Boolean, animate: Boolean) {
        val selectedButton = if (isMultiPage) binding.btnMultiPage else binding.btnSinglePage
        updateSegmentedIndicator(
            toggle = binding.pageModeToggle,
            indicator = binding.pageModeIndicator,
            selectedButton = selectedButton,
            animate = animate
        )
    }

    private fun updateCaptureControlsVisibility() {
        val container = (requireActivity() as? com.example.lumiscan.ui.activity.UnifiedCameraActivity)
            ?.getCaptureControlContainer() as? ViewGroup ?: return
        updateRightButtonVisibility(container)
    }

    private fun updateRightButtonVisibility(container: ViewGroup) {
        val isMultiPage = viewModel.isMultiPageMode.value
        val hasImages = pendingImagePaths.isNotEmpty()

        val btnGallery = container.findViewById<View>(R.id.btnGallery)
        val btnDone = container.findViewById<View>(R.id.btnDone)

        if (isMultiPage && hasImages) {
            // 多页模式已拍摄图片时，隐藏底部完成按钮（使用浮动缩略图区域的完成按钮）
            btnGallery?.visibility = View.GONE
            btnDone?.visibility = View.GONE
        } else {
            btnGallery?.visibility = View.VISIBLE
            btnDone?.visibility = View.GONE
        }
    }

    private fun updateMultiPageUI() {
        val count = pendingImagePaths.size

        if (count > 0 && viewModel.isMultiPageMode.value) {
            binding.floatingThumbnailContainer.visibility = View.VISIBLE

            // 加载最新的缩略图
            val lastImagePath = pendingImagePaths.last()
            val bitmap = BitmapFactory.decodeFile(lastImagePath)
            binding.ivFloatingThumbnail.setImageBitmap(bitmap)
            binding.tvFloatingPhotoCount.text = count.toString()

            // 堆叠卡片效果
            binding.cardStack2.visibility = if (count >= 2) View.VISIBLE else View.GONE
            binding.cardStack3.visibility = if (count >= 3) View.VISIBLE else View.GONE
        } else {
            binding.floatingThumbnailContainer.visibility = View.GONE
        }

        // 更新右侧按钮
        updateCaptureControlsVisibility()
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
        if (viewModel.isMultiPageMode.value) {
            // 多页模式：只收集路径，不立即处理
            addPendingImage(path)
        } else {
            // 单页模式：处理并直接跳转
            processAndNavigateToDetail(path)
        }
    }

    /**
     * 多页模式：添加待处理的图片路径
     */
    private fun addPendingImage(path: String) {
        pendingImagePaths.add(path)
        updateMultiPageUI()
        Toast.makeText(
            requireContext(),
            "已添加${pendingImagePaths.size}张，继续拍摄或点击完成",
            Toast.LENGTH_SHORT
        ).show()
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
        val maxSelectNum = if (viewModel.isMultiPageMode.value) 99 else 1

        if (viewModel.isMultiPageMode.value) {
            Toast.makeText(requireContext(), "长按图片并拖动可快速多选", Toast.LENGTH_SHORT).show()
        }
        PictureSelector.create(requireActivity())
            .openGallery(SelectMimeType.ofImage())
            .setMaxSelectNum(maxSelectNum)
            .isFastSlidingSelect(viewModel.isMultiPageMode.value)
            .isDisplayCamera(false)
            .setImageEngine(GlideEngine.createGlideEngine())
            .forResult(object : OnResultCallbackListener<LocalMedia> {
                override fun onResult(result: ArrayList<LocalMedia>?) {
                    if (!result.isNullOrEmpty()) {
                        if (viewModel.isMultiPageMode.value) {
                            // 多页模式：收集所有选中的图片路径
                            val paths = result.mapNotNull { media ->
                                media.realPath ?: media.path
                            }
                            paths.forEach { addPendingImage(it) }
                        } else {
                            // 单页模式
                            val media = result[0]
                            val path = media.realPath ?: media.path ?: return
                            processAndNavigateToDetail(path)
                        }
                    }
                }

                override fun onCancel() {}
            })
    }

    /**
     * 多页模式：完成拍摄，先跳转详情页，后台处理
     */
    private fun finishMultiPageCapture() {
        if (pendingImagePaths.isEmpty()) {
            Toast.makeText(requireContext(), "请先拍摄图片", Toast.LENGTH_SHORT).show()
            return
        }

        val isScanOnlyMode = viewModel.isScanOnlyMode.value
        val existingDocumentId = viewModel.existingDocumentId.value

        lifecycleScope.launch {
            if (isScanOnlyMode && !existingDocumentId.isNullOrBlank()) {
                // 继续添加模式：向现有文档添加页面（仍需逐张处理）
                processAndAddToExistingDocumentInternal(existingDocumentId)
            } else {
                // 新建文档模式：先跳转，后台处理
                navigateToDetailWithPendingProcess()
            }
        }
    }

    /**
     * 跳转到详情页，让详情页后台处理手写擦除
     */
    private fun navigateToDetailWithPendingProcess() {
        val title = generateTitle()

        // 使用原图作为预览图片先跳转
        val intent = DocumentDetailActivity.createIntent(
            context = requireContext(),
            id = "", // 暂无ID，由详情页创建
            title = title,
            date = "",
            time = "",
            size = "",
            pageCount = pendingImagePaths.size,
            previewImages = pendingImagePaths.toList(),
            isFavorite = false,
            docType = "handwriting_removal",
            fromScan = true
        )
        // 添加待处理标记
        intent.putExtra(DocumentDetailActivity.EXTRA_PENDING_HANDWRITING_REMOVAL, true)
        intent.putStringArrayListExtra(
            DocumentDetailActivity.EXTRA_ORIGINAL_IMAGE_PATHS,
            ArrayList(pendingImagePaths)
        )

        startActivity(intent)

        // 清理并关闭相机页面
        pendingImagePaths.clear()
        requireActivity().finish()
    }

    /**
     * 继续添加模式：向现有文档添加页面（需逐张处理后添加）
     * 内部方法，由 finishMultiPageCapture 在配额检查通过后调用
     */
    private fun processAndAddToExistingDocumentInternal(documentId: String) {
        lifecycleScope.launch {
            try {
                showProgress("正在处理图片...")

                var successCount = 0
                val totalCount = pendingImagePaths.size

                for ((index, path) in pendingImagePaths.withIndex()) {
                    updateProgress("正在处理第${index + 1}/${totalCount}张...")

                    // 加载并处理图片
                    val originalBitmap = withContext(Dispatchers.IO) {
                        BitmapFactory.decodeFile(path)
                    } ?: continue

                    val result = withContext(Dispatchers.IO) {
                        cloudScanService.removeHandwritingWithRetry(originalBitmap)
                    }

                    if (result.isSuccess) {
                        val processedBitmap = result.getOrNull()
                        if (processedBitmap != null) {
                            updateProgress("正在添加第${index + 1}/${totalCount}张...")

                            val addResult = withContext(Dispatchers.IO) {
                                handwritingRepository.addPageToDocument(
                                    documentId,
                                    processedBitmap,
                                    originalBitmap
                                )
                            }

                            if (addResult.isSuccess) {
                                successCount++
                            }
                        }
                    }
                }

                hideProgress()

                if (successCount > 0) {
                    // 消耗配额（按成功处理的数量，关闭自动 Toast，合并提示信息）
                    FeatureQuotaManager.consumeAsync(
                        context = requireContext(),
                        featureKey = FeatureKey.HANDWRITING_ERASE,
                        count = successCount,
                        showToast = false  // 关闭自动 Toast，避免与下方 Toast 冲突
                    )
                    Toast.makeText(requireContext(), "已添加${successCount}张到文档", Toast.LENGTH_SHORT).show()
                    requireActivity().setResult(Activity.RESULT_OK)
                    requireActivity().finish()
                } else {
                    Toast.makeText(requireContext(), "添加失败", Toast.LENGTH_SHORT).show()
                }

            } catch (e: Exception) {
                hideProgress()
                Toast.makeText(
                    requireContext(),
                    "处理失败: ${e.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * 单页模式：处理图片并跳转到文档详情页
     * 支持"继续添加"模式：向现有文档添加页面
     */
    private fun processAndNavigateToDetail(imagePath: String) {
        lifecycleScope.launch {
            try {
                showProgress("正在加载图片...")

                // 1. 加载图片
                val originalBitmap = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(imagePath)
                }

                if (originalBitmap == null) {
                    hideProgress()
                    Toast.makeText(requireContext(), "无法加载图片", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 2. 调用手写擦除API
                updateProgress("正在擦除手写...")
                val result = withContext(Dispatchers.IO) {
                    cloudScanService.removeHandwritingWithRetry(originalBitmap)
                }

                if (result.isFailure) {
                    hideProgress()
                    Toast.makeText(
                        requireContext(),
                        "处理失败: ${result.exceptionOrNull()?.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }

                val processedBitmap = result.getOrNull()
                if (processedBitmap == null) {
                    hideProgress()
                    Toast.makeText(requireContext(), "处理结果为空", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 3. 检查是否为继续添加模式
                val isScanOnlyMode = viewModel.isScanOnlyMode.value
                val existingDocumentId = viewModel.existingDocumentId.value

                if (isScanOnlyMode && !existingDocumentId.isNullOrBlank()) {
                    // 继续添加模式：向现有文档添加页面
                    updateProgress("正在添加到文档...")
                    val addResult = withContext(Dispatchers.IO) {
                        handwritingRepository.addPageToDocument(existingDocumentId, processedBitmap, originalBitmap)
                    }

                    hideProgress()

                    if (addResult.isFailure) {
                        val error = addResult.exceptionOrNull()
                        Toast.makeText(
                            requireContext(),
                            if (error is PageLimitException) error.message else "添加失败: ${error?.message}",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@launch
                    }

                    Toast.makeText(requireContext(), "已添加到文档", Toast.LENGTH_SHORT).show()

                    // 设置返回结果并关闭
                    requireActivity().setResult(Activity.RESULT_OK)
                    requireActivity().finish()

                } else {
                    // 新建文档模式
                    updateProgress("正在保存...")
                    val saveResult = withContext(Dispatchers.IO) {
                        handwritingRepository.saveAndUploadToCloud(processedBitmap, originalBitmap)
                    }

                    hideProgress()

                    if (saveResult.isFailure) {
                        Toast.makeText(
                            requireContext(),
                            "保存失败: ${saveResult.exceptionOrNull()?.message}",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@launch
                    }

                    val docResult = saveResult.getOrNull()
                    if (docResult == null) {
                        Toast.makeText(requireContext(), "保存结果为空", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    // 跳转到文档详情页
                    val images = listOf(docResult.processedPath)
                    val intent = DocumentDetailActivity.createIntent(
                        context = requireContext(),
                        id = docResult.documentId ?: "",
                        title = docResult.documentTitle,
                        date = "",
                        time = "",
                        size = "",
                        pageCount = 1,
                        previewImages = images,
                        isFavorite = false,
                        docType = "handwriting_removal"
                    )
                    startActivity(intent)

                    // 关闭相机页面
                    requireActivity().finish()
                }

            } catch (e: Exception) {
                hideProgress()
                Toast.makeText(
                    requireContext(),
                    "处理失败: ${e.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * 生成默认文档标题
     */
    private fun generateTitle(): String {
        val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        return "试卷擦除_${dateFormat.format(Date())}"
    }

    private fun showProgress(message: String) {
        if (progressDialog == null) {
            progressDialog = ProgressDialog(requireContext()).apply {
                setCancelable(false)
                setCanceledOnTouchOutside(false)
            }
        }
        progressDialog?.setMessage(message)
        progressDialog?.show()
    }

    private fun updateProgress(message: String) {
        progressDialog?.setMessage(message)
    }

    private fun hideProgress() {
        progressDialog?.dismiss()
    }

    override fun handleBackPressed(): Boolean {
        // 如果有待处理的图片，询问用户是否放弃
        if (pendingImagePaths.isNotEmpty()) {
            pendingImagePaths.clear()
            updateMultiPageUI()
        }
        return false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        progressDialog?.dismiss()
        progressDialog = null
        pendingImagePaths.clear()
        _binding = null
    }
}
