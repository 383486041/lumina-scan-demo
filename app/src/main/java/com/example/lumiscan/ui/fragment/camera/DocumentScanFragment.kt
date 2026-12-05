package com.example.lumiscan.ui.fragment.camera

import android.Manifest
import android.app.Activity
import android.app.ProgressDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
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
import com.example.lumiscan.data.repository.ScanRepository
import com.example.lumiscan.data.service.DocumentService
import com.example.lumiscan.data.service.PageLimitException
import com.example.lumiscan.data.service.PdfImportService
import com.example.lumiscan.databinding.FragmentDocumentScanBinding
import com.example.lumiscan.ui.activity.DocumentDetailActivity
import com.example.lumiscan.ui.activity.ScanEditorActivity
import com.example.lumiscan.util.GlideEngine
import com.luck.picture.lib.basic.PictureSelector
import com.luck.picture.lib.config.SelectMimeType
import com.luck.picture.lib.entity.LocalMedia
import com.luck.picture.lib.interfaces.OnResultCallbackListener
import com.luck.picture.lib.interfaces.OnSelectLimitTipsListener
import com.luck.picture.lib.style.BottomNavBarStyle
import com.luck.picture.lib.style.PictureSelectorStyle
import com.luck.picture.lib.style.SelectMainStyle
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.ui.dialog.LoginBottomSheetDialogFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 文档扫描 Fragment
 * 支持单页/多页模式、PDF导入、相册导入
 */
class DocumentScanFragment : BaseCameraFragment() {

    companion object {
        fun newInstance() = DocumentScanFragment()
    }

    private var _binding: FragmentDocumentScanBinding? = null
    private val binding get() = _binding!!

    private lateinit var scanRepository: ScanRepository
    private lateinit var documentService: DocumentService
    private lateinit var pdfImportService: PdfImportService
    private var progressDialog: ProgressDialog? = null
    private var pageModeIndicatorReady = false
    private var hasAppliedPageModeState = false

    // 防抖：防止重复处理扫描
    private var isProcessing = false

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

    private val pickPdfLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        handlePdfImport(uri)
    }

    private val scanEditorLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            requireActivity().setResult(Activity.RESULT_OK, result.data)
            requireActivity().finish()
        } else {
            viewModel.clearCapturedImages()
        }
    }

    override fun getCameraMode() = CameraMode.DOCUMENT_SCAN

    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_document

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDocumentScanBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        scanRepository = ScanRepository(requireContext())
        documentService = DocumentService.getInstance(requireContext())
        pdfImportService = PdfImportService.getInstance(requireContext())

        setupViews()
        observeState()
    }

    private fun setupViews() {
        // 单页/多页切换
        binding.btnSinglePage.setOnClickListener { switchPageMode(false) }
        binding.btnMultiPage.setOnClickListener { switchPageMode(true) }

        // 浮动完成按钮
        binding.btnFloatingDone.setOnClickListener { finishMultiPageCapture() }

        // 浮动缩略图点击预览
        binding.floatingThumbnailContainer.setOnClickListener { previewCapturedImages() }

        // 继续添加/签名拍摄模式下隐藏页数切换。
        if (viewModel.isScanOnlyMode.value || viewModel.isSignatureCaptureMode.value) {
            binding.pageModeToggle.visibility = View.GONE
            viewModel.setMultiPageMode(false)
        }

        // 初始化UI状态
        updatePageModeUI()
        binding.pageModeToggle.doOnLayout {
            pageModeIndicatorReady = true
            updatePageModeUI(animate = false)
        }
    }

    override fun setupCaptureControls(container: ViewGroup) {
        // 拍摄按钮
        container.findViewById<View>(R.id.btnCapture)?.setOnClickListener {
            requireLoginThen { takePhoto() }
        }

        // PDF导入按钮 - 继续添加/签名拍摄模式下隐藏
        val btnImportPdf = container.findViewById<View>(R.id.btnImportPdf)
        if (viewModel.isScanOnlyMode.value || viewModel.isSignatureCaptureMode.value) {
            btnImportPdf?.visibility = View.GONE
        } else {
            btnImportPdf?.setOnClickListener {
                pickPdfLauncher.launch("application/pdf")
            }
        }

        // 相册导入按钮
        container.findViewById<View>(R.id.btnGallery)?.setOnClickListener {
            checkPermissionAndOpenGallery()
        }

        // 完成按钮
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
                    viewModel.isMultiPageMode.collectLatest { isMultiPage ->
                        updatePageModeUI(
                            animate = hasAppliedPageModeState && pageModeIndicatorReady
                        )
                        hasAppliedPageModeState = true
                        updateCaptureControlsVisibility()
                    }
                }

                // 观察已拍摄图片
                launch {
                    viewModel.capturedImages.collectLatest { images ->
                        updateMultiPageUI(images)
                    }
                }
            }
        }
    }

    private fun switchPageMode(isMultiPage: Boolean) {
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
        val hasImages = viewModel.capturedImages.value.isNotEmpty()

        val btnGallery = container.findViewById<View>(R.id.btnGallery)
        val btnDone = container.findViewById<View>(R.id.btnDone)
        val btnImportPdf = container.findViewById<View>(R.id.btnImportPdf)

        if (isMultiPage && hasImages) {
            // 多页模式已拍摄图片时，隐藏底部完成按钮和PDF导入按钮（使用浮动缩略图区域的完成按钮）
            btnGallery?.visibility = View.GONE
            btnDone?.visibility = View.GONE
            btnImportPdf?.visibility = View.GONE
        } else {
            btnGallery?.visibility = View.VISIBLE
            btnDone?.visibility = View.GONE
            // PDF导入按钮在普通文档扫描模式下显示
            if (!viewModel.isScanOnlyMode.value && !viewModel.isSignatureCaptureMode.value) {
                btnImportPdf?.visibility = View.VISIBLE
            }
        }
    }

    private fun updateMultiPageUI(images: List<String>) {
        val count = images.size

        if (count > 0 && viewModel.isMultiPageMode.value) {
            binding.floatingThumbnailContainer.visibility = View.VISIBLE

            // 加载最新的缩略图
            val lastImagePath = images.last()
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

    override fun onPhotoTaken(path: String) {
        if (viewModel.isMultiPageMode.value) {
            viewModel.addCapturedImage(path)
            Toast.makeText(
                requireContext(),
                "已拍摄${viewModel.capturedImages.value.size}张，继续拍摄或点击完成",
                Toast.LENGTH_SHORT
            ).show()
        } else if (viewModel.isScanOnlyMode.value) {
            // 继续添加模式：跳转到编辑器预览
            navigateToEditor(listOf(path))
        } else {
            // 单页模式：自动发送到API处理并跳转
            processScanAndNavigate(path)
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

    private fun processScanAndNavigate(imagePath: String) {
        if (isProcessing) return
        isProcessing = true

        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在处理...")

            val result = withContext(Dispatchers.IO) {
                scanRepository.processScanAndCreateDocument(
                    imagePath = imagePath,
                    autoCorrect = true,
                    filter = "enhance"
                )
            }

            hideLoading()
            isProcessing = false

            result.onSuccess { document ->
                val intent = Intent(requireContext(), DocumentDetailActivity::class.java)
                intent.putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_ID, document.id)
                startActivity(intent)
                requireActivity().finish()
            }.onFailure { error ->
                Toast.makeText(
                    requireContext(),
                    "处理失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun finishMultiPageCapture() {
        val images = viewModel.capturedImages.value
        if (images.isEmpty()) {
            Toast.makeText(requireContext(), "请先拍摄图片", Toast.LENGTH_SHORT).show()
            return
        }

        if (viewModel.isScanOnlyMode.value) {
            navigateToEditor(images)
        } else {
            createDocumentAndNavigate(images)
        }
    }

    private fun navigateToEditor(imagePaths: List<String>) {
        val intent = Intent(requireContext(), ScanEditorActivity::class.java)
        intent.putStringArrayListExtra(ScanEditorActivity.EXTRA_IMAGE_PATHS, ArrayList(imagePaths))

        if (viewModel.isScanOnlyMode.value) {
            intent.putStringArrayListExtra(
                ScanEditorActivity.EXTRA_PREPROCESSED_IMAGE_PATHS,
                ArrayList(viewModel.existingImages.value)
            )
            intent.putExtra(
                ScanEditorActivity.EXTRA_EXISTING_DOCUMENT_ID,
                viewModel.existingDocumentId.value
            )
            intent.putExtra(
                ScanEditorActivity.EXTRA_EXISTING_DOCUMENT_TITLE,
                viewModel.existingDocumentTitle.value
            )
        }

        scanEditorLauncher.launch(intent)
    }

    private fun createDocumentAndNavigate(imagePaths: List<String>) {
        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在创建文档...")

            val result = withContext(Dispatchers.IO) {
                scanRepository.processMultiPageScanAndCreateDocument(imagePaths)
            }

            hideLoading()

            result.onSuccess { document ->
                viewModel.clearCapturedImages()
                val intent = Intent(requireContext(), DocumentDetailActivity::class.java)
                intent.putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_ID, document.id)
                startActivity(intent)
                requireActivity().finish()
            }.onFailure { error ->
                Toast.makeText(
                    requireContext(),
                    "创建文档失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun previewCapturedImages() {
        val images = viewModel.capturedImages.value
        if (images.isEmpty()) return

        // 跳转到编辑器预览
        navigateToEditor(images)
    }

    /**
     * 检查存储权限并打开相册
     */
    private fun checkPermissionAndOpenGallery() {
        if (hasStoragePermission()) {
            openGalleryForMultipleImages()
        } else {
            pendingActionAfterPermission = { openGalleryForMultipleImages() }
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

    private fun openGalleryForMultipleImages() {
        // 相册导入不受单页/多页限制，统一最多可选 50 张图片。
        val maxSelectNum = DocumentService.MAX_PAGES_PER_DOCUMENT

        // 配置选择器样式，显示数字选择计数器 (1, 2, 3...)
        val mainStyle = SelectMainStyle().apply {
            setSelectNumberStyle(true)
            setSelectBackground(R.drawable.bg_picture_num_selector)
            setAdapterSelectTextColor(0xFFFFFFFF.toInt())
            // 设置底部确定按钮文字格式，显示 "已选 1/50"
            setSelectText(R.string.ps_send_num)
        }
        // 配置底部栏样式，显示选中数量
        val bottomStyle = BottomNavBarStyle().apply {
            setBottomSelectNumTextSize(14)
            setBottomSelectNumTextColor(0xFFFFFFFF.toInt())
            setCompleteCountTips(true)
        }
        val selectorStyle = PictureSelectorStyle().apply {
            setSelectMainStyle(mainStyle)
            setBottomBarStyle(bottomStyle)
        }

        Toast.makeText(requireContext(), "长按图片并拖动可快速多选", Toast.LENGTH_SHORT).show()
        PictureSelector.create(requireActivity())
            .openGallery(SelectMimeType.ofImage())
            .setMaxSelectNum(maxSelectNum)
            .isFastSlidingSelect(true)
            .isDisplayCamera(false)
            .setImageEngine(GlideEngine.createGlideEngine())
            .setSelectorUIStyle(selectorStyle)
            .setSelectLimitTipsListener(OnSelectLimitTipsListener { context, _, _, _ ->
                Toast.makeText(context, "最多只能选择${DocumentService.MAX_PAGES_PER_DOCUMENT}张图片", Toast.LENGTH_SHORT).show()
                true
            })
            .forResult(object : OnResultCallbackListener<LocalMedia> {
                override fun onResult(result: ArrayList<LocalMedia>?) {
                    val imagePaths = result?.mapNotNull { media ->
                        media.realPath ?: media.path
                    } ?: emptyList()
                    handleGalleryImagePaths(imagePaths)
                }

                override fun onCancel() {
                    // 用户取消
                }
            })
    }

    private fun handleGalleryImagePaths(imagePaths: List<String>) {
        if (imagePaths.isEmpty()) return

        if (viewModel.isScanOnlyMode.value) {
            // 继续添加模式：直接追加图片，不进入预览确认界面
            appendImagesToDocument(imagePaths)
        } else {
            // 相册导入：先用原图快速创建文档并跳转，后台再进行AI增强
            createDocumentAndNavigateFast(imagePaths)
        }
    }

    /**
     * 直接追加图片到现有文档（继续添加模式）
     * 跳过预览确认界面，直接进行AI增强并追加
     */
    private fun appendImagesToDocument(imagePaths: List<String>) {
        if (isProcessing) return
        isProcessing = true

        val documentId = viewModel.existingDocumentId.value ?: return
        val documentTitle = viewModel.existingDocumentTitle.value ?: ""
        val existingImages = viewModel.existingImages.value

        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在处理图片...")

            val result = withContext(Dispatchers.IO) {
                scanRepository.processAndAppendToDocument(
                    existingDocumentId = documentId,
                    existingTitle = documentTitle,
                    existingImages = existingImages,
                    newImagePaths = imagePaths,
                    progressCallback = null
                )
            }

            hideLoading()
            isProcessing = false

            result.onSuccess { document ->
                if (existingImages.size + imagePaths.size > DocumentService.MAX_PAGES_PER_DOCUMENT) {
                    Toast.makeText(requireContext(), "文档页数已达上限，超出部分已截取", Toast.LENGTH_SHORT).show()
                }
                viewModel.clearCapturedImages()
                val resultIntent = Intent().apply {
                    putExtra(ScanEditorActivity.RESULT_UPDATED_DOCUMENT_ID, document.id)
                }
                requireActivity().setResult(Activity.RESULT_OK, resultIntent)
                requireActivity().finish()
            }.onFailure { error ->
                Toast.makeText(
                    requireContext(),
                    if (error is PageLimitException) error.message else "追加图片失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * 快速创建文档并跳转到详情页
     * 先用原图创建本地文档，立即跳转给用户反馈，然后在详情页后台进行AI增强
     * 传递原图路径用于后台增强处理（类似去手写模式）
     */
    private fun createDocumentAndNavigateFast(imagePaths: List<String>) {
        if (isProcessing) return
        isProcessing = true

        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在创建文档...")

            // 用原图快速创建本地文档（不进行AI增强）
            val result = withContext(Dispatchers.IO) {
                documentService.createLocal(imagePaths)
            }

            hideLoading()
            isProcessing = false

            result.onSuccess { document ->
                viewModel.clearCapturedImages()

                val intent = Intent(requireContext(), DocumentDetailActivity::class.java).apply {
                    putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_ID, document.id)
                    putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_TITLE, document.title)
                    putExtra(DocumentDetailActivity.EXTRA_FROM_SCAN, true)
                    putExtra(DocumentDetailActivity.EXTRA_NEED_ENHANCE, true)
                    putStringArrayListExtra(
                        DocumentDetailActivity.EXTRA_DOCUMENT_PREVIEW_IMAGES,
                        ArrayList(document.pages.map { it.imagePath })
                    )
                    putStringArrayListExtra(
                        DocumentDetailActivity.EXTRA_ORIGINAL_IMAGE_PATHS,
                        ArrayList(document.pages.map { it.imagePath })
                    )
                }
                startActivity(intent)
                requireActivity().finish()
            }.onFailure { error ->
                Toast.makeText(
                    requireContext(),
                    "创建文档失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun handlePdfImport(uri: Uri?) {
        uri?.let { pdfUri ->
            if (isProcessing) return

            isProcessing = true

            viewLifecycleOwner.lifecycleScope.launch {
                showLoading("正在解析PDF...")

                val result = withContext(Dispatchers.IO) {
                    pdfImportService.importPdfAndCreateDocument(pdfUri) { message ->
                        // 进度回调
                    }
                }

                hideLoading()
                isProcessing = false

                result.onSuccess { document ->
                    val intent = Intent(requireContext(), DocumentDetailActivity::class.java)
                    intent.putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_ID, document.id)
                    startActivity(intent)
                    requireActivity().finish()
                }.onFailure { error ->
                    Toast.makeText(
                        requireContext(),
                        "PDF导入失败: ${error.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun handleBackPressed(): Boolean {
        // 如果有已拍摄的图片，询问用户是否放弃
        if (viewModel.capturedImages.value.isNotEmpty()) {
            // 可以在这里添加确认对话框
            viewModel.clearCapturedImages()
        }
        return false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
