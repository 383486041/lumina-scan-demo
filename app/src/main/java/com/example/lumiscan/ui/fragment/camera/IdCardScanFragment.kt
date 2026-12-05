package com.example.lumiscan.ui.fragment.camera

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.lumiscan.R
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.databinding.FragmentIdCardScanBinding
import com.example.lumiscan.ui.activity.IdCardPreviewActivity
import com.example.lumiscan.ui.activity.IdCardScanHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.max
import kotlin.math.min

/**
 * 证件扫描 Fragment
 * 支持通用证件、身份证、银行卡、户口本
 */
class IdCardScanFragment : BaseCameraFragment() {

    companion object {
        private const val TAG = "IdCardScanFragment"
        // 裁剪时在引导框外保留的额外边距比例（10%）
        private const val CROP_PADDING_RATIO = 0.1f

        // 不同证件类型的宽高比（宽:高）
        private const val RATIO_GENERAL = "4:3"           // 通用证件 - 横向 4:3
        private const val RATIO_ID_CARD = "1.585:1"       // 身份证 - 85.6mm × 54mm
        private const val RATIO_BANK_CARD = "1.585:1"     // 银行卡 - 与身份证类似
        private const val RATIO_HOUSEHOLD = "1:1.42"      // 户口本 - 148mm × 210mm (纵向)

        // 不同证件类型的宽度占屏幕比例
        private const val WIDTH_PERCENT_CARD = 0.9f       // 卡片类（身份证、银行卡）
        private const val WIDTH_PERCENT_HOUSEHOLD = 0.85f // 户口本（纵向，稍窄以便更高）
        private const val WIDTH_PERCENT_GENERAL = 0.9f    // 通用证件

        fun newInstance() = IdCardScanFragment()
    }

    private var _binding: FragmentIdCardScanBinding? = null
    private val binding get() = _binding!!

    private lateinit var cloudScanService: CloudScanService
    private var scanHelper: IdCardScanHelper? = null

    // 身份证相册导入：第一张图片路径（国徽面）
    private var idCardGalleryFirstPath: String? = null

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { handleGalleryImage(it) }
    }

    override fun getCameraMode() = CameraMode.ID_CARD_SCAN

    override fun getCaptureControlLayoutId() = R.layout.layout_capture_controls_idcard

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentIdCardScanBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        cloudScanService = CloudScanService(requireContext())

        setupViews()
        observeState()
    }

    private fun setupViews() {
        // 证件类型选择
        binding.btnCardTypeGeneral.setOnClickListener { viewModel.setCardType(0) }
        binding.btnCardTypeIdCard.setOnClickListener { viewModel.setCardType(1) }
        binding.btnCardTypeBankCard.setOnClickListener { viewModel.setCardType(2) }
        binding.btnCardTypeHousehold.setOnClickListener { viewModel.setCardType(3) }

        // 立即拍摄按钮
        binding.btnStartCapture.setOnClickListener {
            viewModel.enterCaptureMode()
        }
    }

    override fun setupCaptureControls(container: ViewGroup) {
        // 拍摄按钮
        container.findViewById<View>(R.id.btnCapture)?.setOnClickListener {
            if (viewModel.isInCaptureMode.value) {
                takePhoto()
            } else {
                Toast.makeText(requireContext(), "请先选择证件类型", Toast.LENGTH_SHORT).show()
            }
        }

        // 返回按钮
        container.findViewById<View>(R.id.btnCaptureBack)?.setOnClickListener {
            viewModel.exitCaptureMode()
        }

        // 相册导入
        container.findViewById<View>(R.id.btnGallery)?.setOnClickListener {
            val cardType = viewModel.cardType.value
            if (cardType == 1) {
                // 身份证模式：提示导入国徽面
                if (idCardGalleryFirstPath == null) {
                    Toast.makeText(requireContext(), "请选择身份证国徽面", Toast.LENGTH_SHORT).show()
                }
            }
            pickImageLauncher.launch("image/*")
        }
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 观察证件类型
                launch {
                    viewModel.cardType.collectLatest { type ->
                        updateCardTypeUI(type)
                    }
                }

                // 观察拍摄模式
                launch {
                    viewModel.isInCaptureMode.collectLatest { isInCapture ->
                        updateCaptureMode(isInCapture)
                    }
                }

                // 观察身份证拍摄面
                launch {
                    viewModel.idCardSide.collectLatest { side ->
                        updateCaptureHint()
                    }
                }
            }
        }
    }

    private fun updateCardTypeUI(type: Int) {
        // 更新选中状态背景
        val views = listOf(
            binding.btnCardTypeGeneral,
            binding.btnCardTypeIdCard,
            binding.btnCardTypeBankCard,
            binding.btnCardTypeHousehold
        )

        views.forEachIndexed { index, view ->
            if (index == type) {
                view.setBackgroundResource(R.drawable.bg_primary_button)
                view.alpha = 1.0f
            } else {
                view.background = null
                view.alpha = 0.7f
            }
        }

        // 更新预览图片
        if (type == 0) {
            // 单页证件：显示白色背景 + 居中图标
            binding.ivCardPreview.visibility = View.GONE
            binding.singleIdContainer.visibility = View.VISIBLE
        } else {
            // 其他证件类型：显示对应预览图
            binding.ivCardPreview.visibility = View.VISIBLE
            binding.singleIdContainer.visibility = View.GONE
            val previewResId = when (type) {
                1 -> R.drawable.ic_id_card
                2 -> R.drawable.ic_bank_card
                3 -> R.drawable.ic_house_hold
                else -> R.drawable.ic_card_general
            }
            binding.ivCardPreview.setImageResource(previewResId)
        }
    }

    private fun updateCaptureMode(isInCapture: Boolean) {
        if (isInCapture) {
            binding.selectionLayout.visibility = View.GONE
            binding.captureGuideLayout.visibility = View.VISIBLE
            updateCaptureHint()
        } else {
            binding.selectionLayout.visibility = View.VISIBLE
            binding.captureGuideLayout.visibility = View.GONE
        }

        // 更新控制按钮
        val activity = requireActivity() as? com.example.lumiscan.ui.activity.UnifiedCameraActivity
        val container = activity?.getCaptureControlContainer() as? ViewGroup
        container?.let {
            it.findViewById<View>(R.id.btnCaptureBack)?.visibility =
                if (isInCapture) View.VISIBLE else View.GONE
        }
    }

    private fun updateCaptureHint() {
        val cardType = viewModel.cardType.value
        val idCardSide = viewModel.idCardSide.value

        var title = "证件拍摄 1/1 · 标准"
        var hint = "请将证件完整置于框内"

        binding.imgPortraitGuide.visibility = View.GONE

        when (cardType) {
            0 -> {
                title = "通用证件 1/1 · 标准"
                hint = "请将证件完整置于框内"
            }
            1 -> {
                // 身份证需要拍摄两面
                if (idCardSide == 1) {
                    title = "证件拍摄 1/2 · 国徽面"
                    hint = "请将国徽对准中央区域"
                } else {
                    title = "证件拍摄 2/2 · 人像面"
                    hint = "请将人像对准中央区域"
                    binding.imgPortraitGuide.visibility = View.VISIBLE
                }
            }
            2 -> {
                title = "银行卡 1/1 · 标准"
                hint = "请将银行卡完整置于框内"
            }
            3 -> {
                title = "户口本 1/1 · 标准"
                hint = "请将户口本完整置于框内"
            }
        }

        binding.txtCaptureTitle.text = title
        binding.txtCaptureHint.text = hint

        // 根据证件类型调整引导框尺寸
        updateGuideFrameSize(cardType)
    }

    /**
     * 根据证件类型动态调整引导框的尺寸和比例
     */
    private fun updateGuideFrameSize(cardType: Int) {
        val constraintLayout = binding.captureGuideLayout
        val guideFrame = binding.guideFrame

        // 根据证件类型获取比例和宽度百分比
        val (ratio, widthPercent) = when (cardType) {
            0 -> RATIO_GENERAL to WIDTH_PERCENT_GENERAL           // 通用证件
            1 -> RATIO_ID_CARD to WIDTH_PERCENT_CARD              // 身份证
            2 -> RATIO_BANK_CARD to WIDTH_PERCENT_CARD            // 银行卡
            3 -> RATIO_HOUSEHOLD to WIDTH_PERCENT_HOUSEHOLD       // 户口本
            else -> RATIO_GENERAL to WIDTH_PERCENT_GENERAL
        }

        // 使用 ConstraintSet 动态修改约束
        val constraintSet = ConstraintSet()
        constraintSet.clone(constraintLayout)

        // 设置宽度百分比
        constraintSet.constrainPercentWidth(guideFrame.id, widthPercent)

        // 设置宽高比（格式: "H,宽:高" 表示高度根据宽度计算）
        constraintSet.setDimensionRatio(guideFrame.id, "H,$ratio")

        // 应用约束
        constraintSet.applyTo(constraintLayout)

        Log.d(TAG, "Guide frame updated: cardType=$cardType, ratio=$ratio, widthPercent=$widthPercent")
    }

    override fun onPhotoTaken(path: String) {
        // 先根据引导框裁剪图片，减少后续处理的数据量
        val croppedPath = cropImageToGuideFrame(path)
        Log.d(TAG, "Photo taken: original=$path, cropped=$croppedPath")

        viewModel.addIdCardCapturedPath(croppedPath)

        val cardType = viewModel.cardType.value
        val idCardSide = viewModel.idCardSide.value

        // 如果是身份证模式且拍完第一面，切换到第二面
        if (cardType == 1 && idCardSide == 1) {
            viewModel.switchToIdCardSecondSide()
            Toast.makeText(requireContext(), "国徽面已拍摄，请拍摄人像面", Toast.LENGTH_SHORT).show()
        } else {
            // 其他模式或身份证第二面拍摄完成
            processAndNavigateToPreview()
        }
    }

    private fun processAndNavigateToPreview() {
        showLoading("正在处理图片...")

        viewLifecycleOwner.lifecycleScope.launch {
            val capturedPaths = viewModel.idCardCapturedPaths.value
            val cardType = viewModel.cardType.value

            val result = withContext(Dispatchers.IO) {
                processImages(capturedPaths, cardType)
            }

            result.onSuccess { enhancedPaths ->
                saveAndNavigate(enhancedPaths)
            }.onFailure { error ->
                hideLoading()
                Toast.makeText(
                    requireContext(),
                    "图片处理失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private suspend fun processImages(paths: List<String>, cardType: Int): Result<List<String>> {
        return try {
            val enhancedPaths = mutableListOf<String>()

            for (path in paths) {
                val originalBitmap = BitmapFactory.decodeFile(path) ?: continue

                // 调用图片增强
                val enhancedBitmap = cloudScanService.scanImageBlocking(originalBitmap, false)

                if (enhancedBitmap != null) {
                    val enhancedPath = path.replace(".jpg", "_enhanced.jpg")
                    val enhancedFile = File(enhancedPath)
                    FileOutputStream(enhancedFile).use { fos ->
                        enhancedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                    }
                    enhancedPaths.add(enhancedPath)
                    if (!enhancedBitmap.isRecycled) enhancedBitmap.recycle()
                } else {
                    enhancedPaths.add(path)
                }

                if (!originalBitmap.isRecycled) originalBitmap.recycle()
            }

            // 如果是身份证模式且有两张图片，生成拼接图
            if (cardType == 1 && enhancedPaths.size >= 2) {
                val bitmap1 = BitmapFactory.decodeFile(enhancedPaths[0])
                val bitmap2 = BitmapFactory.decodeFile(enhancedPaths[1])

                if (bitmap1 != null && bitmap2 != null) {
                    val mergedBitmap = mergeBitmapsVertical(bitmap1, bitmap2)

                    val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                    val mergedPath = File(
                        requireContext().getExternalFilesDir(null),
                        "${dateFormat.format(Date())}_merged.jpg"
                    ).absolutePath

                    FileOutputStream(File(mergedPath)).use { fos ->
                        mergedBitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                    }

                    enhancedPaths.add(mergedPath)

                    if (!mergedBitmap.isRecycled) mergedBitmap.recycle()
                    if (!bitmap1.isRecycled) bitmap1.recycle()
                    if (!bitmap2.isRecycled) bitmap2.recycle()
                }
            }

            Result.success(enhancedPaths)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun mergeBitmapsVertical(first: Bitmap, second: Bitmap): Bitmap {
        val width = maxOf(first.width, second.width)
        val height = first.height + second.height + 20

        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(result)
        canvas.drawColor(android.graphics.Color.WHITE)

        val left1 = (width - first.width) / 2
        canvas.drawBitmap(first, left1.toFloat(), 0f, null)

        val left2 = (width - second.width) / 2
        canvas.drawBitmap(second, left2.toFloat(), (first.height + 20).toFloat(), null)

        return result
    }

    private fun saveAndNavigate(enhancedPaths: List<String>) {
        if (scanHelper == null) {
            scanHelper = IdCardScanHelper(requireContext())
        }

        scanHelper?.processAndSave(enhancedPaths, viewModel.cardType.value) { success, docId ->
            hideLoading()

            if (success && docId != null) {
                IdCardPreviewActivity.start(requireActivity(), docId, "证件扫描")
                requireActivity().finish()
            } else {
                Toast.makeText(
                    requireContext(),
                    "保存失败: $docId",
                    Toast.LENGTH_SHORT
                ).show()
            }

            viewModel.exitCaptureMode()
        }
    }

    private fun handleGalleryImage(uri: android.net.Uri) {
        val cardType = viewModel.cardType.value

        // 身份证模式：需要导入两张图片
        if (cardType == 1) {
            handleIdCardGalleryImage(uri)
            return
        }

        // 其他证件模式：单张图片处理
        handleSingleGalleryImage(uri)
    }

    /**
     * 处理身份证相册导入（需要两张图片：国徽面+人像面）
     */
    private fun handleIdCardGalleryImage(uri: android.net.Uri) {
        showLoading("正在处理图片...")

        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val inputStream = requireContext().contentResolver.openInputStream(uri)
                    val originalBitmap = BitmapFactory.decodeStream(inputStream)
                    inputStream?.close()

                    if (originalBitmap == null) {
                        return@withContext Result.failure<String>(Exception("无法读取图片"))
                    }

                    // 保存原始图片
                    val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                    val suffix = if (idCardGalleryFirstPath == null) "front" else "back"
                    val originalPath = File(
                        requireContext().getExternalFilesDir(null),
                        "${dateFormat.format(Date())}_idcard_${suffix}.jpg"
                    ).absolutePath

                    FileOutputStream(File(originalPath)).use { fos ->
                        originalBitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                    }

                    // 增强图片
                    val enhancedBitmap = cloudScanService.scanImageBlocking(originalBitmap, false)
                    val finalPath = if (enhancedBitmap != null) {
                        val enhancedPath = originalPath.replace(".jpg", "_enhanced.jpg")
                        FileOutputStream(File(enhancedPath)).use { fos ->
                            enhancedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                        }
                        if (!enhancedBitmap.isRecycled) enhancedBitmap.recycle()
                        enhancedPath
                    } else {
                        originalPath
                    }

                    if (!originalBitmap.isRecycled) originalBitmap.recycle()

                    Result.success(finalPath)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            result.onSuccess { path ->
                hideLoading()
                if (idCardGalleryFirstPath == null) {
                    // 第一张图片（国徽面）保存成功，提示选择第二张
                    idCardGalleryFirstPath = path
                    Toast.makeText(requireContext(), "国徽面已选择，请继续选择人像面", Toast.LENGTH_SHORT).show()
                    // 自动弹出相册选择第二张
                    pickImageLauncher.launch("image/*")
                } else {
                    // 第二张图片（人像面）保存成功，开始合成处理
                    val firstPath = idCardGalleryFirstPath!!
                    idCardGalleryFirstPath = null // 重置状态
                    processIdCardGalleryImages(firstPath, path)
                }
            }.onFailure { error ->
                hideLoading()
                idCardGalleryFirstPath = null // 失败时重置状态
                Toast.makeText(
                    requireContext(),
                    "图片处理失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * 处理身份证相册导入的两张图片，生成合成图
     */
    private fun processIdCardGalleryImages(frontPath: String, backPath: String) {
        showLoading("正在合成身份证...")

        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val enhancedPaths = mutableListOf(frontPath, backPath)

                    // 生成拼接图
                    val bitmap1 = BitmapFactory.decodeFile(frontPath)
                    val bitmap2 = BitmapFactory.decodeFile(backPath)

                    if (bitmap1 != null && bitmap2 != null) {
                        val mergedBitmap = mergeBitmapsVertical(bitmap1, bitmap2)

                        val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                        val mergedPath = File(
                            requireContext().getExternalFilesDir(null),
                            "${dateFormat.format(Date())}_idcard_merged.jpg"
                        ).absolutePath

                        FileOutputStream(File(mergedPath)).use { fos ->
                            mergedBitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                        }

                        enhancedPaths.add(mergedPath)

                        if (!mergedBitmap.isRecycled) mergedBitmap.recycle()
                        if (!bitmap1.isRecycled) bitmap1.recycle()
                        if (!bitmap2.isRecycled) bitmap2.recycle()
                    }

                    Result.success(enhancedPaths)
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            result.onSuccess { paths ->
                saveAndNavigate(paths)
            }.onFailure { error ->
                hideLoading()
                Toast.makeText(
                    requireContext(),
                    "合成失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    /**
     * 处理单张相册图片（非身份证模式）
     */
    private fun handleSingleGalleryImage(uri: android.net.Uri) {
        showLoading("正在处理图片...")

        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val inputStream = requireContext().contentResolver.openInputStream(uri)
                    val originalBitmap = BitmapFactory.decodeStream(inputStream)
                    inputStream?.close()

                    if (originalBitmap == null) {
                        return@withContext Result.failure<List<String>>(Exception("无法读取图片"))
                    }

                    // 保存原始图片
                    val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                    val originalPath = File(
                        requireContext().getExternalFilesDir(null),
                        "${dateFormat.format(Date())}_gallery.jpg"
                    ).absolutePath

                    FileOutputStream(File(originalPath)).use { fos ->
                        originalBitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                    }

                    // 增强图片
                    val enhancedBitmap = cloudScanService.scanImageBlocking(originalBitmap, false)
                    val finalPath = if (enhancedBitmap != null) {
                        val enhancedPath = originalPath.replace(".jpg", "_enhanced.jpg")
                        FileOutputStream(File(enhancedPath)).use { fos ->
                            enhancedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                        }
                        if (!enhancedBitmap.isRecycled) enhancedBitmap.recycle()
                        enhancedPath
                    } else {
                        originalPath
                    }

                    if (!originalBitmap.isRecycled) originalBitmap.recycle()

                    Result.success(listOf(finalPath))
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }

            result.onSuccess { paths ->
                saveAndNavigate(paths)
            }.onFailure { error ->
                hideLoading()
                Toast.makeText(
                    requireContext(),
                    "图片处理失败: ${error.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun handleBackPressed(): Boolean {
        // 如果正在身份证相册导入流程中，取消并重置
        if (idCardGalleryFirstPath != null) {
            idCardGalleryFirstPath = null
            Toast.makeText(requireContext(), "已取消身份证导入", Toast.LENGTH_SHORT).show()
            return true
        }
        if (viewModel.isInCaptureMode.value) {
            viewModel.exitCaptureMode()
            return true
        }
        return false
    }

    /**
     * 根据引导框位置裁剪图片
     * 只保留引导框区域及其周围的少量边距，丢弃其他部分以提高处理效率
     *
     * @param imagePath 原始图片路径
     * @return 裁剪后的图片路径，如果裁剪失败则返回原路径
     */
    private fun cropImageToGuideFrame(imagePath: String): String {
        try {
            // 获取 PreviewView 和引导框
            val activity = requireActivity() as? com.example.lumiscan.ui.activity.UnifiedCameraActivity
            val previewView = activity?.getPreviewView() ?: return imagePath
            val guideFrame = binding.guideFrame

            // 确保引导框可见
            if (guideFrame.visibility != View.VISIBLE || guideFrame.width <= 0 || guideFrame.height <= 0) {
                Log.w(TAG, "Guide frame not visible or has invalid size")
                return imagePath
            }

            // 获取引导框在屏幕上的绝对位置
            val guideLocation = IntArray(2)
            guideFrame.getLocationOnScreen(guideLocation)
            val guideRect = Rect(
                guideLocation[0],
                guideLocation[1],
                guideLocation[0] + guideFrame.width,
                guideLocation[1] + guideFrame.height
            )

            // 获取 PreviewView 在屏幕上的绝对位置
            val previewLocation = IntArray(2)
            previewView.getLocationOnScreen(previewLocation)
            val previewRect = Rect(
                previewLocation[0],
                previewLocation[1],
                previewLocation[0] + previewView.width,
                previewLocation[1] + previewView.height
            )

            // 计算引导框相对于 PreviewView 的位置（比例）
            val relativeLeft = (guideRect.left - previewRect.left).toFloat() / previewView.width
            val relativeTop = (guideRect.top - previewRect.top).toFloat() / previewView.height
            val relativeRight = (guideRect.right - previewRect.left).toFloat() / previewView.width
            val relativeBottom = (guideRect.bottom - previewRect.top).toFloat() / previewView.height

            Log.d(TAG, "Guide frame relative position: left=$relativeLeft, top=$relativeTop, right=$relativeRight, bottom=$relativeBottom")

            // 加载原始图片获取尺寸
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imagePath, options)
            val imageWidth = options.outWidth
            val imageHeight = options.outHeight

            if (imageWidth <= 0 || imageHeight <= 0) {
                Log.w(TAG, "Invalid image dimensions")
                return imagePath
            }

            // CameraX 拍摄的图片可能是旋转的，需要考虑
            // 通常后置摄像头拍摄的图片是横向的（宽 > 高），而 PreviewView 是纵向的
            // 需要根据图片方向调整坐标映射
            val isImageRotated = imageWidth > imageHeight && previewView.width < previewView.height

            // 计算裁剪区域在图片中的位置
            val cropRect = if (isImageRotated) {
                // 图片是横向的，PreviewView 是纵向的
                // 需要旋转坐标：图片的 x 对应 PreviewView 的 y，图片的 y 对应 PreviewView 的 (1-x)
                calculateCropRectRotated(
                    imageWidth, imageHeight,
                    previewView.width, previewView.height,
                    relativeLeft, relativeTop, relativeRight, relativeBottom
                )
            } else {
                // 图片方向与 PreviewView 一致
                calculateCropRectNormal(
                    imageWidth, imageHeight,
                    previewView.width, previewView.height,
                    relativeLeft, relativeTop, relativeRight, relativeBottom
                )
            }

            Log.d(TAG, "Crop rect: $cropRect (image: ${imageWidth}x${imageHeight}, rotated: $isImageRotated)")

            // 验证裁剪区域
            if (cropRect.width() <= 0 || cropRect.height() <= 0) {
                Log.w(TAG, "Invalid crop rect")
                return imagePath
            }

            // 执行裁剪
            val croppedBitmap = cropBitmap(imagePath, cropRect, isImageRotated)
            if (croppedBitmap == null) {
                Log.w(TAG, "Failed to crop bitmap")
                return imagePath
            }

            // 保存裁剪后的图片
            val croppedPath = imagePath.replace(".jpg", "_cropped.jpg")
            FileOutputStream(File(croppedPath)).use { fos ->
                croppedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
            }

            Log.d(TAG, "Image cropped successfully: ${imageWidth}x${imageHeight} -> ${croppedBitmap.width}x${croppedBitmap.height}")

            if (!croppedBitmap.isRecycled) croppedBitmap.recycle()

            return croppedPath
        } catch (e: Exception) {
            Log.e(TAG, "Error cropping image", e)
            return imagePath
        }
    }

    /**
     * 计算裁剪区域（图片方向与预览一致的情况）
     */
    private fun calculateCropRectNormal(
        imageWidth: Int, imageHeight: Int,
        previewWidth: Int, previewHeight: Int,
        relativeLeft: Float, relativeTop: Float,
        relativeRight: Float, relativeBottom: Float
    ): Rect {
        // 计算 PreviewView 使用 FILL_CENTER 时的缩放和偏移
        val imageAspect = imageWidth.toFloat() / imageHeight
        val previewAspect = previewWidth.toFloat() / previewHeight

        val (scaleX, scaleY, offsetX, offsetY) = if (imageAspect > previewAspect) {
            // 图片更宽，高度填满，宽度被裁剪
            val scale = imageHeight.toFloat() / previewHeight
            val scaledWidth = previewWidth * scale
            val offset = (imageWidth - scaledWidth) / 2
            arrayOf(scale, scale, offset, 0f)
        } else {
            // 图片更高，宽度填满，高度被裁剪
            val scale = imageWidth.toFloat() / previewWidth
            val scaledHeight = previewHeight * scale
            val offset = (imageHeight - scaledHeight) / 2
            arrayOf(scale, scale, 0f, offset)
        }

        // 添加边距
        val paddingX = (relativeRight - relativeLeft) * CROP_PADDING_RATIO
        val paddingY = (relativeBottom - relativeTop) * CROP_PADDING_RATIO

        // 计算图片中的裁剪坐标
        val left = ((relativeLeft - paddingX) * previewWidth * scaleX + offsetX).toInt()
        val top = ((relativeTop - paddingY) * previewHeight * scaleY + offsetY).toInt()
        val right = ((relativeRight + paddingX) * previewWidth * scaleX + offsetX).toInt()
        val bottom = ((relativeBottom + paddingY) * previewHeight * scaleY + offsetY).toInt()

        return Rect(
            max(0, left),
            max(0, top),
            min(imageWidth, right),
            min(imageHeight, bottom)
        )
    }

    /**
     * 计算裁剪区域（图片旋转90度的情况）
     * CameraX 后置摄像头拍摄的图片通常是横向的，而手机是竖屏使用
     */
    private fun calculateCropRectRotated(
        imageWidth: Int, imageHeight: Int,
        previewWidth: Int, previewHeight: Int,
        relativeLeft: Float, relativeTop: Float,
        relativeRight: Float, relativeBottom: Float
    ): Rect {
        // 图片是横向的 (W > H)，预览是纵向的
        // 在 FILL_CENTER 模式下，图片会被旋转90度显示
        // 图片的宽对应预览的高，图片的高对应预览的宽

        val imageAspect = imageWidth.toFloat() / imageHeight  // > 1 (横向)
        val previewAspect = previewHeight.toFloat() / previewWidth  // > 1 (纵向，但这里用旋转后的比例)

        // 旋转后的图片尺寸
        val rotatedImageWidth = imageHeight
        val rotatedImageHeight = imageWidth

        val rotatedImageAspect = rotatedImageWidth.toFloat() / rotatedImageHeight

        val (scaleX, scaleY, offsetX, offsetY) = if (rotatedImageAspect > previewWidth.toFloat() / previewHeight) {
            // 旋转后的图片更宽
            val scale = rotatedImageHeight.toFloat() / previewHeight
            val scaledWidth = previewWidth * scale
            val offset = (rotatedImageWidth - scaledWidth) / 2
            arrayOf(scale, scale, offset, 0f)
        } else {
            // 旋转后的图片更高
            val scale = rotatedImageWidth.toFloat() / previewWidth
            val scaledHeight = previewHeight * scale
            val offset = (rotatedImageHeight - scaledHeight) / 2
            arrayOf(scale, scale, 0f, offset)
        }

        // 添加边距
        val paddingX = (relativeRight - relativeLeft) * CROP_PADDING_RATIO
        val paddingY = (relativeBottom - relativeTop) * CROP_PADDING_RATIO

        // 在旋转后的坐标系中计算
        val rotatedLeft = ((relativeLeft - paddingX) * previewWidth * scaleX + offsetX).toInt()
        val rotatedTop = ((relativeTop - paddingY) * previewHeight * scaleY + offsetY).toInt()
        val rotatedRight = ((relativeRight + paddingX) * previewWidth * scaleX + offsetX).toInt()
        val rotatedBottom = ((relativeBottom + paddingY) * previewHeight * scaleY + offsetY).toInt()

        // 将旋转后的坐标转换回原始图片坐标
        // 旋转90度顺时针: (x, y) -> (imageWidth - y, x) 对于原始图片
        // 但实际上我们需要反向转换
        val left = rotatedTop
        val top = rotatedImageWidth - rotatedRight
        val right = rotatedBottom
        val bottom = rotatedImageWidth - rotatedLeft

        return Rect(
            max(0, left),
            max(0, top),
            min(imageWidth, right),
            min(imageHeight, bottom)
        )
    }

    /**
     * 裁剪图片
     */
    private fun cropBitmap(imagePath: String, cropRect: Rect, needRotate: Boolean): Bitmap? {
        return try {
            // 使用采样率加载以节省内存
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(imagePath, options)

            // 计算合适的采样率
            val targetWidth = cropRect.width()
            val targetHeight = cropRect.height()
            options.inSampleSize = calculateInSampleSize(options, targetWidth, targetHeight)
            options.inJustDecodeBounds = false

            val originalBitmap = BitmapFactory.decodeFile(imagePath, options) ?: return null

            // 调整裁剪区域以匹配采样后的尺寸
            val sampleSize = options.inSampleSize
            val adjustedRect = Rect(
                cropRect.left / sampleSize,
                cropRect.top / sampleSize,
                cropRect.right / sampleSize,
                cropRect.bottom / sampleSize
            )

            // 确保裁剪区域在图片范围内
            val safeRect = Rect(
                max(0, adjustedRect.left),
                max(0, adjustedRect.top),
                min(originalBitmap.width, adjustedRect.right),
                min(originalBitmap.height, adjustedRect.bottom)
            )

            if (safeRect.width() <= 0 || safeRect.height() <= 0) {
                if (!originalBitmap.isRecycled) originalBitmap.recycle()
                return null
            }

            // 裁剪
            var croppedBitmap = Bitmap.createBitmap(
                originalBitmap,
                safeRect.left,
                safeRect.top,
                safeRect.width(),
                safeRect.height()
            )

            // 如果需要旋转，将图片旋转到正确方向
            if (needRotate) {
                val matrix = Matrix()
                matrix.postRotate(90f)
                val rotatedBitmap = Bitmap.createBitmap(
                    croppedBitmap, 0, 0,
                    croppedBitmap.width, croppedBitmap.height,
                    matrix, true
                )
                if (croppedBitmap != rotatedBitmap && !croppedBitmap.isRecycled) {
                    croppedBitmap.recycle()
                }
                croppedBitmap = rotatedBitmap
            }

            if (originalBitmap != croppedBitmap && !originalBitmap.isRecycled) {
                originalBitmap.recycle()
            }

            croppedBitmap
        } catch (e: Exception) {
            Log.e(TAG, "Error cropping bitmap", e)
            null
        }
    }

    /**
     * 计算采样率
     */
    private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2

            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }

        return inSampleSize
    }

    override fun onDestroyView() {
        super.onDestroyView()
        idCardGalleryFirstPath = null
        _binding = null
    }
}
