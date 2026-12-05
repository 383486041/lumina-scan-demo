package com.example.lumiscan.ui.fragment.camera

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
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
import com.example.lumiscan.databinding.FragmentDocumentScanBinding
import com.example.lumiscan.ui.activity.DocumentDetailActivity
import com.example.lumiscan.ui.activity.ScanEditorActivity
import com.example.lumiscan.ui.activity.SignatureScanCropActivity
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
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
 * 手写板扫描 Fragment
 * 布局与文档扫描一致，文档类型为scan_handwriting
 */
class HandwritingScanFragment : BaseCameraFragment() {

    companion object {
        private const val DOC_TYPE = "scan_handwriting"
        fun newInstance() = HandwritingScanFragment()
    }

    private var _binding: FragmentDocumentScanBinding? = null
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
        if (permissions.values.all { it }) {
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

    private val signatureCropLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            requireActivity().setResult(Activity.RESULT_OK, result.data)
            requireActivity().finish()
        }
    }

    override fun getCameraMode() = CameraMode.HANDWRITING_SCAN
    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_document

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentDocumentScanBinding.inflate(inflater, container, false)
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
        val isSignatureCaptureMode = viewModel.isSignatureCaptureMode.value
        val captureSubjectType = resolveCaptureSubjectType()
        binding.signatureGuideOverlay.visibility = if (isSignatureCaptureMode) View.VISIBLE else View.GONE
        binding.signatureGuideOverlay.setGuidePreset(captureSubjectType.guidePreset)
        binding.signatureGuideOverlay.setGuideHintText(
            if (captureSubjectType == SignatureScanCropActivity.SubjectType.STAMP) {
                "对准印章扫描提取"
            } else {
                "对准签名扫描提取"
            }
        )
        binding.tvSignatureGuideHint.visibility = View.GONE
        binding.btnSinglePage.setOnClickListener { switchPageMode(false) }
        binding.btnMultiPage.setOnClickListener { switchPageMode(true) }
        binding.btnFloatingDone.setOnClickListener { finishMultiPageCapture() }
        binding.floatingThumbnailContainer.setOnClickListener { previewCapturedImages() }
        if (viewModel.isScanOnlyMode.value || isSignatureCaptureMode) {
            binding.pageModeToggle.visibility = View.GONE
            viewModel.setMultiPageMode(!isSignatureCaptureMode)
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
        container.findViewById<View>(R.id.btnImportPdf)?.visibility = View.GONE
        if (viewModel.isSignatureCaptureMode.value) {
            container.findViewById<View>(R.id.btnGallery)?.visibility = View.GONE
        } else {
            container.findViewById<View>(R.id.btnGallery)?.setOnClickListener {
                checkPermissionAndOpenGallery()
            }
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
                launch { viewModel.capturedImages.collectLatest { updateMultiPageUI(it) } }
            }
        }
    }

    private fun switchPageMode(isMultiPage: Boolean) { viewModel.setMultiPageMode(isMultiPage) }

    private fun updatePageModeUI(animate: Boolean = false) {
        val m = viewModel.isMultiPageMode.value
        updatePageModeIndicator(m, animate)
        binding.tvSinglePage.setTextColor(if (!m) 0xFFFFFFFF.toInt() else 0x80FFFFFF.toInt())
        binding.tvMultiPage.setTextColor(if (m) 0xFFFFFFFF.toInt() else 0x80FFFFFF.toInt())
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
        if (viewModel.isSignatureCaptureMode.value) {
            container.findViewById<View>(R.id.btnGallery)?.visibility = View.GONE
            container.findViewById<View>(R.id.btnDone)?.visibility = View.GONE
            container.findViewById<View>(R.id.btnImportPdf)?.visibility = View.GONE
            return
        }
        val hasImages = viewModel.isMultiPageMode.value && viewModel.capturedImages.value.isNotEmpty()
        container.findViewById<View>(R.id.btnGallery)?.visibility = if (hasImages) View.GONE else View.VISIBLE
        container.findViewById<View>(R.id.btnDone)?.visibility = View.GONE
        container.findViewById<View>(R.id.btnImportPdf)?.visibility = View.GONE
    }

    private fun updateMultiPageUI(images: List<String>) {
        val count = images.size
        if (count > 0 && viewModel.isMultiPageMode.value) {
            binding.floatingThumbnailContainer.visibility = View.VISIBLE
            binding.ivFloatingThumbnail.setImageBitmap(decodeThumbnail(images.last()))
            binding.tvFloatingPhotoCount.text = count.toString()
            binding.cardStack2.visibility = if (count >= 2) View.VISIBLE else View.GONE
            binding.cardStack3.visibility = if (count >= 3) View.VISIBLE else View.GONE
        } else {
            binding.floatingThumbnailContainer.visibility = View.GONE
        }
        updateCaptureControlsVisibility()
    }

    override fun onPhotoTaken(path: String) {
        if (viewModel.isSignatureCaptureMode.value) {
            signatureCropLauncher.launch(
                SignatureScanCropActivity.createIntent(
                    requireContext(),
                    path,
                    resolveCaptureSubjectType()
                )
            )
        } else if (viewModel.isMultiPageMode.value) {
            viewModel.addCapturedImage(path)
            Toast.makeText(requireContext(), "已拍摄${viewModel.capturedImages.value.size}张，继续拍摄或点击完成", Toast.LENGTH_SHORT).show()
        } else if (viewModel.isScanOnlyMode.value) {
            navigateToEditor(listOf(path))
        } else {
            processScanAndNavigate(path)
        }
    }

    private fun resolveCaptureSubjectType(): SignatureScanCropActivity.SubjectType {
        val rawValue = requireActivity().intent
            .getStringExtra(UnifiedCameraActivity.EXTRA_SIGNATURE_SUBJECT_TYPE)
            .orEmpty()
        return runCatching {
            SignatureScanCropActivity.SubjectType.valueOf(rawValue)
        }.getOrDefault(SignatureScanCropActivity.SubjectType.SIGNATURE)
    }

    private fun requireLoginThen(action: () -> Unit) {
        if (SessionManager.isLoggedIn(requireContext())) action()
        else LoginBottomSheetDialogFragment().also { it.onLoginSuccess = { action() } }.show(childFragmentManager, "login")
    }

    private fun processScanAndNavigate(imagePath: String) {
        if (isProcessing) return; isProcessing = true
        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在处理...")
            val result = withContext(Dispatchers.IO) { scanRepository.processScanAndCreateDocument(imagePath, autoCorrect = true, filter = "enhance", docType = DOC_TYPE) }
            hideLoading(); isProcessing = false
            result.onSuccess { doc ->
                startActivity(DocumentDetailActivity.createIntent(requireContext(), doc.id, doc.title, "", "", "", doc.pageCount, doc.pages.map { it.imagePath }, docType = DOC_TYPE, fromScan = true))
                requireActivity().finish()
            }.onFailure { Toast.makeText(requireContext(), "处理失败: ${it.message}", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun finishMultiPageCapture() {
        val images = viewModel.capturedImages.value
        if (images.isEmpty()) { Toast.makeText(requireContext(), "请先拍摄图片", Toast.LENGTH_SHORT).show(); return }
        if (viewModel.isScanOnlyMode.value) navigateToEditor(images) else createDocumentAndNavigate(images)
    }

    private fun navigateToEditor(imagePaths: List<String>) {
        val intent = Intent(requireContext(), ScanEditorActivity::class.java)
        intent.putStringArrayListExtra(ScanEditorActivity.EXTRA_IMAGE_PATHS, ArrayList(imagePaths))
        if (viewModel.isScanOnlyMode.value) {
            intent.putStringArrayListExtra(ScanEditorActivity.EXTRA_PREPROCESSED_IMAGE_PATHS, ArrayList(viewModel.existingImages.value))
            intent.putExtra(ScanEditorActivity.EXTRA_EXISTING_DOCUMENT_ID, viewModel.existingDocumentId.value)
            intent.putExtra(ScanEditorActivity.EXTRA_EXISTING_DOCUMENT_TITLE, viewModel.existingDocumentTitle.value)
        }
        scanEditorLauncher.launch(intent)
    }

    private fun createDocumentAndNavigate(imagePaths: List<String>) {
        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在创建文档...")
            val result = withContext(Dispatchers.IO) { scanRepository.processMultiPageScanAndCreateDocument(imagePaths, docType = DOC_TYPE) }
            hideLoading()
            result.onSuccess { doc ->
                viewModel.clearCapturedImages()
                startActivity(DocumentDetailActivity.createIntent(requireContext(), doc.id, doc.title, "", "", "", doc.pageCount, doc.pages.map { it.imagePath }, docType = DOC_TYPE, fromScan = true))
                requireActivity().finish()
            }.onFailure { Toast.makeText(requireContext(), "创建文档失败: ${it.message}", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun previewCapturedImages() { val images = viewModel.capturedImages.value; if (images.isNotEmpty()) navigateToEditor(images) }

    private fun checkPermissionAndOpenGallery() {
        if (hasStoragePermission()) openGalleryForMultipleImages()
        else { pendingActionAfterPermission = { openGalleryForMultipleImages() }; requestStoragePermission() }
    }

    private fun hasStoragePermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
    else ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestStoragePermission() {
        storagePermissionLauncher.launch(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.READ_MEDIA_IMAGES) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
    }

    override fun onResume() { super.onResume(); if (pendingActionAfterPermission != null && hasStoragePermission()) { pendingActionAfterPermission?.invoke(); pendingActionAfterPermission = null } }

    private fun openGalleryForMultipleImages() {
        val style = PictureSelectorStyle().apply {
            setSelectMainStyle(SelectMainStyle().apply { setSelectNumberStyle(true); setSelectBackground(R.drawable.bg_picture_num_selector); setAdapterSelectTextColor(0xFFFFFFFF.toInt()); setSelectText(R.string.ps_send_num) })
            setBottomBarStyle(BottomNavBarStyle().apply { setBottomSelectNumTextSize(14); setBottomSelectNumTextColor(0xFFFFFFFF.toInt()); setCompleteCountTips(true) })
        }
        Toast.makeText(requireContext(), "长按图片并拖动可快速多选", Toast.LENGTH_SHORT).show()
        PictureSelector.create(requireActivity()).openGallery(SelectMimeType.ofImage()).setMaxSelectNum(9).isFastSlidingSelect(true).isDisplayCamera(false).setImageEngine(GlideEngine.createGlideEngine()).setSelectorUIStyle(style)
            .setSelectLimitTipsListener(OnSelectLimitTipsListener { ctx, _, _, _ -> Toast.makeText(ctx, "最多只能选择9张图片", Toast.LENGTH_SHORT).show(); true })
            .forResult(object : OnResultCallbackListener<LocalMedia> {
                override fun onResult(result: ArrayList<LocalMedia>?) { handleGalleryImagePaths(result?.mapNotNull { it.realPath ?: it.path } ?: emptyList()) }
                override fun onCancel() {}
            })
    }

    private fun handleGalleryImagePaths(imagePaths: List<String>) {
        if (imagePaths.isEmpty()) return
        if (viewModel.isScanOnlyMode.value) appendImagesToDocument(imagePaths) else createDocumentAndNavigateFast(imagePaths)
    }

    private fun appendImagesToDocument(imagePaths: List<String>) {
        if (isProcessing) return; isProcessing = true
        val documentId = viewModel.existingDocumentId.value ?: return
        val existingImages = viewModel.existingImages.value
        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在处理图片...")
            val result = withContext(Dispatchers.IO) { scanRepository.processAndAppendToDocument(documentId, viewModel.existingDocumentTitle.value ?: "", existingImages, imagePaths, null) }
            hideLoading(); isProcessing = false
            result.onSuccess { doc ->
                if (existingImages.size + imagePaths.size > DocumentService.MAX_PAGES_PER_DOCUMENT) Toast.makeText(requireContext(), "文档页数已达上限，超出部分已截取", Toast.LENGTH_SHORT).show()
                viewModel.clearCapturedImages()
                requireActivity().setResult(Activity.RESULT_OK, Intent().putExtra(ScanEditorActivity.RESULT_UPDATED_DOCUMENT_ID, doc.id))
                requireActivity().finish()
            }.onFailure { Toast.makeText(requireContext(), if (it is PageLimitException) it.message else "追加图片失败: ${it.message}", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun createDocumentAndNavigateFast(imagePaths: List<String>) {
        if (isProcessing) return; isProcessing = true
        viewLifecycleOwner.lifecycleScope.launch {
            showLoading("正在创建文档...")
            val result = withContext(Dispatchers.IO) { documentService.createLocal(imagePaths, docType = DOC_TYPE) }
            hideLoading(); isProcessing = false
            result.onSuccess { doc ->
                viewModel.clearCapturedImages()
                startActivity(Intent(requireContext(), DocumentDetailActivity::class.java).apply {
                    putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_ID, doc.id)
                    putExtra(DocumentDetailActivity.EXTRA_DOCUMENT_TITLE, doc.title)
                    putExtra(DocumentDetailActivity.EXTRA_FROM_SCAN, true)
                    putExtra(DocumentDetailActivity.EXTRA_NEED_ENHANCE, true)
                    putExtra(DocumentDetailActivity.EXTRA_DOC_TYPE, DOC_TYPE)
                    putStringArrayListExtra(DocumentDetailActivity.EXTRA_DOCUMENT_PREVIEW_IMAGES, ArrayList(doc.pages.map { it.imagePath }))
                    putStringArrayListExtra(DocumentDetailActivity.EXTRA_ORIGINAL_IMAGE_PATHS, ArrayList(doc.pages.map { it.imagePath }))
                })
                requireActivity().finish()
            }.onFailure { Toast.makeText(requireContext(), "创建文档失败: ${it.message}", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun decodeThumbnail(path: String): android.graphics.Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        var sample = 1
        while (opts.outWidth / sample > 200 && opts.outHeight / sample > 200) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    override fun handleBackPressed(): Boolean { if (viewModel.capturedImages.value.isNotEmpty()) viewModel.clearCapturedImages(); return false }
    override fun onDestroyView() { super.onDestroyView(); _binding = null }
}
