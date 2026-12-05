package com.example.lumiscan.ui.fragment.camera

import android.Manifest
import android.app.Activity
import android.content.Intent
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
import com.example.lumiscan.data.repository.ScanRepository
import com.example.lumiscan.data.service.DocumentService
import com.example.lumiscan.data.service.PageLimitException
import com.example.lumiscan.databinding.FragmentPptScanBinding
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
import java.io.File
import java.io.FileOutputStream

/**
 * PPT扫描 Fragment
 * 与文档扫描一致，但增加PPT基准框引导，文档类型为scan_ppt
 */
class PptScanFragment : BaseCameraFragment() {

    companion object {
        private const val DOC_TYPE = "scan_ppt"
        fun newInstance() = PptScanFragment()
    }

    private var _binding: FragmentPptScanBinding? = null
    private val binding get() = _binding!!

    private lateinit var scanRepository: ScanRepository
    private lateinit var documentService: DocumentService

    private var isProcessing = false
    private var pageModeIndicatorReady = false
    private var hasAppliedPageModeState = false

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

    override fun getCameraMode() = CameraMode.PPT_SCAN

    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_document

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPptScanBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        scanRepository = ScanRepository(requireContext())
        documentService = DocumentService.getInstance(requireContext())

        setupViews()
        observeState()
    }

    private fun setupViews() {
        binding.btnSinglePage.setOnClickListener { switchPageMode(false) }
        binding.btnMultiPage.setOnClickListener { switchPageMode(true) }
        binding.btnFloatingDone.setOnClickListener { finishMultiPageCapture() }
        binding.floatingThumbnailContainer.setOnClickListener { previewCapturedImages() }

        if (viewModel.isScanOnlyMode.value) {
            binding.pageModeToggle.visibility = View.GONE
            viewModel.setMultiPageMode(true)
        }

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

        // PPT扫描不需要PDF导入
        container.findViewById<View>(R.id.btnImportPdf)?.visibility = View.GONE

        container.findViewById<View>(R.id.btnGallery)?.setOnClickListener {
            checkPermissionAndOpenGallery()
        }

        container.findViewById<View>(R.id.btnDone)?.setOnClickListener {
            finishMultiPageCapture()
        }

        updateRightButtonVisibility(container)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.isMultiPageMode.collectLatest {
                        updatePageModeUI(
                            animate = hasAppliedPageModeState && pageModeIndicatorReady
                        )
                        hasAppliedPageModeState = true
                        updateCaptureControlsVisibility()
                    }
                }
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
            btnGallery?.visibility = View.GONE
            btnDone?.visibility = View.GONE
            btnImportPdf?.visibility = View.GONE
        } else {
            btnGallery?.visibility = View.VISIBLE
            btnDone?.visibility = View.GONE
            btnImportPdf?.visibility = View.GONE
        }
    }

    private fun updateMultiPageUI(images: List<String>) {
        val count = images.size

        if (count > 0 && viewModel.isMultiPageMode.value) {
            binding.floatingThumbnailContainer.visibility = View.VISIBLE

            val lastImagePath = images.last()
            val bitmap = BitmapFactory.decodeFile(lastImagePath)
            binding.ivFloatingThumbnail.setImageBitmap(bitmap)
            binding.tvFloatingPhotoCount.text = count.toString()

            binding.cardStack2.visibility = if (count >= 2) View.VISIBLE else View.GONE
            binding.cardStack3.visibility = if (count >= 3) View.VISIBLE else View.GONE
        } else {
            binding.floatingThumbnailContainer.visibility = View.GONE
        }

        updateCaptureControlsVisibility()
    }

    override fun onPhotoTaken(path: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            val croppedPath = withContext(Dispatchers.IO) { cropToGuideFrame(path) }
            if (viewModel.isMultiPageMode.value) {
                viewModel.addCapturedImage(croppedPath)
                Toast.makeText(
                    requireContext(),
                    "已拍摄${viewModel.capturedImages.value.size}张，继续拍摄或点击完成",
                    Toast.LENGTH_SHORT
                ).show()
            } else if (viewModel.isScanOnlyMode.value) {
                navigateToEditor(listOf(croppedPath))
            } else {
                processScanAndNavigate(croppedPath)
            }
        }
    }

    /**
     * 按引导框区域裁剪拍摄图片（加5%余量）
     */
    private fun cropToGuideFrame(imagePath: String): String {
        try {
            val bitmap = BitmapFactory.decodeFile(imagePath) ?: return imagePath

            // 预览区域尺寸（fragment根视图 = 相机预览区域）
            val containerW = binding.root.width.toFloat()
            val containerH = binding.root.height.toFloat()
            if (containerW <= 0 || containerH <= 0) return imagePath

            // 引导框尺寸（311x235dp）
            val density = resources.displayMetrics.density
            val guideW = 311f * density
            val guideH = 235f * density

            // 加5%余量
            val margin = 0.05f
            val cropW = guideW * (1 + 2 * margin)
            val cropH = guideH * (1 + 2 * margin)

            // 引导框居中，计算在预览区中的比例
            val leftRatio = ((containerW - cropW) / 2f / containerW).coerceIn(0f, 1f)
            val topRatio = ((containerH - cropH) / 2f / containerH).coerceIn(0f, 1f)
            val wRatio = (cropW / containerW).coerceIn(0f, 1f)
            val hRatio = (cropH / containerH).coerceIn(0f, 1f)

            // 映射到实际图片像素
            val imgW = bitmap.width
            val imgH = bitmap.height
            val x = (imgW * leftRatio).toInt().coerceIn(0, imgW - 1)
            val y = (imgH * topRatio).toInt().coerceIn(0, imgH - 1)
            val w = (imgW * wRatio).toInt().coerceAtMost(imgW - x)
            val h = (imgH * hRatio).toInt().coerceAtMost(imgH - y)

            if (w <= 0 || h <= 0) return imagePath

            val cropped = Bitmap.createBitmap(bitmap, x, y, w, h)
            // 覆盖原文件
            FileOutputStream(imagePath).use { out ->
                cropped.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            if (cropped !== bitmap) cropped.recycle()
            bitmap.recycle()
        } catch (e: Exception) {
            // 裁剪失败不影响正常流程，使用原图
        }
        return imagePath
    }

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
                    filter = "enhance",
                    docType = DOC_TYPE
                )
            }

            hideLoading()
            isProcessing = false

            result.onSuccess { document ->
                val intent = DocumentDetailActivity.createIntent(
                    context = requireContext(),
                    id = document.id,
                    title = document.title,
                    date = "",
                    time = "",
                    size = "",
                    pageCount = document.pageCount,
                    previewImages = document.pages.map { it.imagePath },
                    docType = "scan_ppt",
                    fromScan = true
                )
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
                scanRepository.processMultiPageScanAndCreateDocument(imagePaths, docType = DOC_TYPE)
            }

            hideLoading()

            result.onSuccess { document ->
                viewModel.clearCapturedImages()
                val intent = DocumentDetailActivity.createIntent(
                    context = requireContext(),
                    id = document.id,
                    title = document.title,
                    date = "",
                    time = "",
                    size = "",
                    pageCount = document.pageCount,
                    previewImages = document.pages.map { it.imagePath },
                    docType = "scan_ppt",
                    fromScan = true
                )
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
        navigateToEditor(images)
    }

    private fun checkPermissionAndOpenGallery() {
        if (hasStoragePermission()) {
            openGalleryForMultipleImages()
        } else {
            pendingActionAfterPermission = { openGalleryForMultipleImages() }
            requestStoragePermission()
        }
    }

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
        if (pendingActionAfterPermission != null && hasStoragePermission()) {
            pendingActionAfterPermission?.invoke()
            pendingActionAfterPermission = null
        }
    }

    private fun openGalleryForMultipleImages() {
        val maxSelectNum = 9

        val mainStyle = SelectMainStyle().apply {
            setSelectNumberStyle(true)
            setSelectBackground(R.drawable.bg_picture_num_selector)
            setAdapterSelectTextColor(0xFFFFFFFF.toInt())
            setSelectText(R.string.ps_send_num)
        }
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
                Toast.makeText(context, "最多只能选择9张图片", Toast.LENGTH_SHORT).show()
                true
            })
            .forResult(object : OnResultCallbackListener<LocalMedia> {
                override fun onResult(result: ArrayList<LocalMedia>?) {
                    val imagePaths = result?.mapNotNull { media ->
                        media.realPath ?: media.path
                    } ?: emptyList()
                    handleGalleryImagePaths(imagePaths)
                }

                override fun onCancel() {}
            })
    }

    private fun handleGalleryImagePaths(imagePaths: List<String>) {
        if (imagePaths.isEmpty()) return

        if (viewModel.isScanOnlyMode.value) {
            appendImagesToDocument(imagePaths)
        } else {
            createDocumentAndNavigateFast(imagePaths)
        }
    }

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

    private fun createDocumentAndNavigateFast(imagePaths: List<String>) {
        if (isProcessing) return
        isProcessing = true

        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在创建文档...")

            val result = withContext(Dispatchers.IO) {
                documentService.createLocal(imagePaths, docType = DOC_TYPE)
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
                    putExtra(DocumentDetailActivity.EXTRA_DOC_TYPE, DOC_TYPE)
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

    override fun handleBackPressed(): Boolean {
        if (viewModel.capturedImages.value.isNotEmpty()) {
            viewModel.clearCapturedImages()
        }
        return false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
