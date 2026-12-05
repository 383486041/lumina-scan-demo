package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.GradientDrawable
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.databinding.ActivityImageEditorBinding
import ja.burhanrashid52.photoeditor.OnPhotoEditorListener
import ja.burhanrashid52.photoeditor.PhotoEditor
import ja.burhanrashid52.photoeditor.ViewType
import ja.burhanrashid52.photoeditor.shape.ShapeBuilder
import ja.burhanrashid52.photoeditor.shape.ShapeAndPaint
import ja.burhanrashid52.photoeditor.shape.ShapeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * 图片编辑页面
 * 支持：旋转、裁剪、亮度调节、橡皮擦除、增强
 */
class ImageEditorActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "ImageEditorActivity"
        const val EXTRA_IMAGE_PATH = "extra_image_path"
        const val EXTRA_IMAGE_INDEX = "extra_image_index"
        const val RESULT_IMAGE_PATH = "result_image_path"
        const val RESULT_IMAGE_INDEX = "result_image_index"

        fun createIntent(context: Context, imagePath: String, imageIndex: Int = 0): Intent {
            return Intent(context, ImageEditorActivity::class.java).apply {
                putExtra(EXTRA_IMAGE_PATH, imagePath)
                putExtra(EXTRA_IMAGE_INDEX, imageIndex)
            }
        }
    }

    private lateinit var binding: ActivityImageEditorBinding
    private lateinit var photoEditor: PhotoEditor

    private var imagePath: String = ""
    private var imageIndex: Int = 0
    private var currentBitmap: Bitmap? = null
    private var originalBitmap: Bitmap? = null
    private var currentRotation: Float = 0f
    private var currentBrightness: Float = 0f
    private var currentContrast: Float = 1f
    private var isEraserMode: Boolean = false
    private var isCropMode: Boolean = false  // 裁剪模式
    private var hasDrawingOperations: Boolean = false  // 跟踪是否有绘制操作
    private var photoEditorRedoDepth: Int = 0
    private var currentEraserSize: Float = 50f
    private var currentEraserColor: Int = Color.WHITE
    private var pendingEraserColor: Int = Color.WHITE
    private var isPickingEraserColor: Boolean = false

    // 增强模式
    private var currentEnhanceMode: EnhanceMode = EnhanceMode.NONE

    enum class EnhanceMode {
        NONE,           // 无增强
        AUTO,           // 自动增强
        GRAYSCALE,      // 灰度
        BLACK_WHITE,    // 黑白（高对比度）
        SHARPEN         // 锐化
    }

    // 撤销/重做栈
    private val undoStack = mutableListOf<EditState>()
    private val redoStack = mutableListOf<EditState>()

    data class EditState(
        val rotation: Float,
        val brightness: Float,
        val contrast: Float,
        val enhanceMode: EnhanceMode
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.BLACK

        binding = ActivityImageEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 为顶部工具栏添加状态栏高度的内边距
        ViewCompat.setOnApplyWindowInsetsListener(binding.topToolbar) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, insets.top, v.paddingRight, v.paddingBottom)
            windowInsets
        }

        // 为底部工具栏添加导航栏高度的内边距
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomToolbar) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val originalPaddingDp = 12
            val originalPaddingPx = (originalPaddingDp * resources.displayMetrics.density).toInt()
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, insets.bottom + originalPaddingPx)
            windowInsets
        }

        imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH).orEmpty()
        imageIndex = intent.getIntExtra(EXTRA_IMAGE_INDEX, 0)

        if (imagePath.isBlank()) {
            finish()
            return
        }

        setupPhotoEditor()
        setupLoadingAnimation()
        loadImage()
        setupListeners()
    }

    /**
     * 初始化加载动画（使用 loading.gif）
     */
    private fun setupLoadingAnimation() {
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(binding.ivLoading)
    }

    private fun setupPhotoEditor() {
        photoEditor = PhotoEditor.Builder(this, binding.photoEditorView)
            .setPinchTextScalable(true)
            .build()
        photoEditor.setOnPhotoEditorListener(object : OnPhotoEditorListener {
            override fun onEditTextChangeListener(rootView: View?, text: String?, colorCode: Int) = Unit

            override fun onAddViewListener(viewType: ViewType?, numberOfAddedViews: Int) {
                if (viewType == ViewType.BRUSH_DRAWING) {
                    photoEditorRedoDepth = 0
                    syncDrawingState()
                }
            }

            override fun onRemoveViewListener(viewType: ViewType?, numberOfAddedViews: Int) {
                if (viewType == ViewType.BRUSH_DRAWING) {
                    syncDrawingState()
                }
            }

            override fun onStartViewChangeListener(viewType: ViewType?) = Unit

            override fun onStopViewChangeListener(viewType: ViewType?) {
                if (viewType == ViewType.BRUSH_DRAWING) {
                    syncDrawingState()
                }
            }

            override fun onTouchSourceImage(event: MotionEvent?) = Unit
        })
        binding.editorViewport.onTransformStateChanged = { isTransforming ->
            if (isEraserMode && !isPickingEraserColor) {
                photoEditor.setBrushDrawingMode(!isTransforming)
                if (!isTransforming) {
                    applyEraserShape()
                }
            }
        }
    }

    private fun loadImage() {
        binding.loadingContainer.isVisible = true
        lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    if (imagePath.startsWith("content://")) {
                        val uri = Uri.parse(imagePath)
                        contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it)
                        }
                    } else {
                        BitmapFactory.decodeFile(imagePath)
                    }
                }

                if (bitmap != null) {
                    originalBitmap = bitmap.copy(bitmap.config ?: Bitmap.Config.ARGB_8888, true)
                    currentBitmap = bitmap
                    binding.photoEditorView.source.setImageBitmap(bitmap)
                    binding.editorViewport.resetTransform()
                } else {
                    finish()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load image", e)
                finish()
            } finally {
                binding.loadingContainer.isVisible = false
            }
        }
    }

    /**
     * 应用裁剪结果
     */
    private fun applyCroppedBitmap(bitmap: Bitmap) {
        // 清除之前的绘制操作
        photoEditor.clearAllViews()
        hasDrawingOperations = false
        photoEditorRedoDepth = 0

        // 更新原始图片为裁剪后的图片
        originalBitmap?.recycle()
        originalBitmap = bitmap.copy(bitmap.config ?: Bitmap.Config.ARGB_8888, true)
        currentBitmap?.recycle()
        currentBitmap = bitmap

        // 重置旋转和亮度
        currentRotation = 0f
        currentBrightness = 0f
        currentContrast = 1f
        currentEnhanceMode = EnhanceMode.NONE

        binding.photoEditorView.source.setImageBitmap(bitmap)
        binding.editorViewport.resetTransform()
        binding.photoEditorView.setLayerType(View.LAYER_TYPE_NONE, null)
        binding.seekBrightness.progress = 100

        saveState()
    }

    private fun setupListeners() {
        // 顶部工具栏
        binding.btnClose.setOnClickListener { finish() }
        binding.btnUndo.setOnClickListener { undo() }
        binding.btnRedo.setOnClickListener { redo() }
        binding.btnSave.setOnClickListener { saveImage() }

        // 底部工具
        binding.toolRotate.setOnClickListener { showRotateControl() }
        binding.toolCrop.setOnClickListener { startCrop() }
        binding.toolBrightness.setOnClickListener { showBrightnessControl() }
        binding.toolEraser.setOnClickListener { toggleEraserMode() }
        binding.toolEnhance.setOnClickListener { showEnhanceOptions() }
        binding.btnPickEraserColor.setOnClickListener { toggleEraserColorPicking() }
        binding.btnResetEraserColor.setOnClickListener { resetEraserColor() }
        binding.btnConfirmEraserColor.setOnClickListener { confirmEraserColorPicking() }
        binding.eraserColorPickerOverlay.setOnTouchListener { _, event ->
            handleEraserColorPickTouch(event)
        }

        // 旋转控制
        binding.btnRotateLeft.setOnClickListener { rotate(-90f) }
        binding.btnRotateRight.setOnClickListener { rotate(90f) }

        // 裁剪控制
        binding.btnCropCancel.setOnClickListener { cancelCrop() }
        binding.btnCropReset.setOnClickListener { resetCrop() }
        binding.btnCropConfirm.setOnClickListener { confirmCrop() }

        // 亮度调节
        binding.seekBrightness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val brightness = (progress - 100) / 100f  // -1.0 to 1.0
                    applyBrightness(brightness)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                saveState()
            }
        })
        updateUndoRedoButtons()
    }

    /**
     * 启动裁剪模式
     */
    private fun startCrop() {
        // 先关闭擦除模式
        if (isEraserMode) {
            toggleEraserMode()
        }

        if (currentBitmap == null && originalBitmap == null) {
            return
        }

        binding.editorViewport.resetTransform()
        binding.editorViewport.gestureEnabled = true
        isCropMode = true

        binding.photoEditorView.post {
            val imageRect = getImageDisplayRect()
            if (imageRect == null || imageRect.isEmpty) {
                isCropMode = false
                return@post
            }

            // 设置裁剪覆盖层
            binding.cropOverlayView.setImageRect(imageRect)
            binding.cropOverlayView.resetCropRect()
            binding.cropOverlayView.isVisible = true

            // 显示裁剪控制面板
            binding.toolOptionsContainer.isVisible = true
            binding.cropControl.isVisible = true
            binding.rotateControl.isVisible = false
            binding.brightnessControl.isVisible = false
            binding.eraserControl.isVisible = false
            binding.enhanceControl.isVisible = false
            binding.toolOptionsContainer.translationY = 0f

            binding.bottomToolbar.isVisible = false

            // 裁剪模式下禁用保存按钮，防止误操作
            binding.btnSave.isEnabled = false
            binding.btnSave.alpha = 0.5f
        }
    }

    private fun getImageDisplayRect(): RectF? {
        val imageView = binding.photoEditorView.source
        val drawable = imageView.drawable ?: return null
        val rect = RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        imageView.imageMatrix.mapRect(rect)
        rect.offset(imageView.left.toFloat(), imageView.top.toFloat())
        rect.offset(imageView.paddingLeft.toFloat(), imageView.paddingTop.toFloat())
        return rect
    }

    /**
     * 取消裁剪
     */
    private fun cancelCrop() {
        isCropMode = false
        binding.editorViewport.gestureEnabled = true
        binding.cropOverlayView.isVisible = false
        binding.toolOptionsContainer.isVisible = false
        binding.bottomToolbar.isVisible = true
        binding.toolOptionsContainer.translationY = 0f

        // 恢复保存按钮
        binding.btnSave.isEnabled = true
        binding.btnSave.alpha = 1.0f
    }

    /**
     * 重置裁剪区域
     */
    private fun resetCrop() {
        binding.cropOverlayView.resetCropRect()
        binding.editorViewport.resetTransform()
    }

    /**
     * 确认裁剪
     */
    private fun confirmCrop() {
        binding.loadingContainer.isVisible = true

        lifecycleScope.launch {
            try {
                val cropRatio = getCropRectRatioForCurrentTransform() ?: return@launch
                val sourceBitmap = if (hasDrawingOperations) {
                    saveWithDrawingOperations()
                } else {
                    saveWithoutDrawingOperations()
                }

                val croppedBitmap = withContext(Dispatchers.Default) {
                    // 计算实际裁剪像素
                    val cropX = (cropRatio.left * sourceBitmap.width).toInt().coerceIn(0, sourceBitmap.width - 1)
                    val cropY = (cropRatio.top * sourceBitmap.height).toInt().coerceIn(0, sourceBitmap.height - 1)
                    val cropWidth = (cropRatio.width() * sourceBitmap.width).toInt().coerceIn(1, sourceBitmap.width - cropX)
                    val cropHeight = (cropRatio.height() * sourceBitmap.height).toInt().coerceIn(1, sourceBitmap.height - cropY)

                    val cropped = Bitmap.createBitmap(sourceBitmap, cropX, cropY, cropWidth, cropHeight)
                    if (cropped !== sourceBitmap) {
                        sourceBitmap.recycle()
                    }
                    cropped
                }

                // 退出裁剪模式
                isCropMode = false
                binding.editorViewport.gestureEnabled = true
                binding.cropOverlayView.isVisible = false
                binding.toolOptionsContainer.isVisible = false
                binding.bottomToolbar.isVisible = true
                binding.toolOptionsContainer.translationY = 0f

                // 恢复保存按钮
                binding.btnSave.isEnabled = true
                binding.btnSave.alpha = 1.0f

                // 应用裁剪结果
                applyCroppedBitmap(croppedBitmap)

            } catch (e: Exception) {
                isCropMode = false
                binding.editorViewport.gestureEnabled = true
                Log.e(TAG, "Failed to crop image", e)
            } finally {
                binding.loadingContainer.isVisible = false
            }
        }
    }

    private fun getCropRectRatioForCurrentTransform(): RectF? {
        val imageRect = getImageDisplayRect() ?: return null
        if (imageRect.width() <= 0f || imageRect.height() <= 0f) {
            return null
        }

        val cropRectInContent = binding.editorViewport.mapRectToContent(
            binding.cropOverlayView.getCropRectInView()
        )
        val ratio = RectF(
            (cropRectInContent.left - imageRect.left) / imageRect.width(),
            (cropRectInContent.top - imageRect.top) / imageRect.height(),
            (cropRectInContent.right - imageRect.left) / imageRect.width(),
            (cropRectInContent.bottom - imageRect.top) / imageRect.height()
        )
        ratio.sort()

        val clamped = RectF(
            ratio.left.coerceIn(0f, 1f),
            ratio.top.coerceIn(0f, 1f),
            ratio.right.coerceIn(0f, 1f),
            ratio.bottom.coerceIn(0f, 1f)
        )
        return clamped.takeIf { it.width() > 0f && it.height() > 0f }
    }

    /**
     * 切换擦除模式
     */
    private fun toggleEraserMode() {
        isEraserMode = !isEraserMode

        if (isEraserMode) {
            // 取消裁剪模式
            if (isCropMode) {
                cancelCrop()
            }
            binding.editorViewport.gestureEnabled = true
            // 启用擦除模式
            photoEditor.setBrushDrawingMode(true)

            // 橡皮擦除使用当前画笔颜色覆盖涂抹区域，可通过取色适配彩色背景。
            applyEraserShape()

            // 高亮显示擦除工具
            binding.toolEraser.alpha = 1f

            // 显示擦除控制面板
            showEraserControl()
        } else {
            // 关闭擦除模式
            finishEraserColorPicking(restoreBrush = false)
            photoEditor.setBrushDrawingMode(false)
            binding.toolEraser.alpha = 0.7f
            hideToolOptions()
        }
    }

    /**
     * 显示擦除控制面板（画笔大小）
     */
    private fun showEraserControl() {
        binding.bottomToolbar.isVisible = true
        binding.toolOptionsContainer.isVisible = true
        binding.toolOptionsContainer.translationY = 0f
        binding.rotateControl.isVisible = false
        binding.brightnessControl.isVisible = false
        binding.enhanceControl.isVisible = false
        binding.cropControl.isVisible = false
        binding.eraserControl.isVisible = true
        binding.btnConfirmEraserColor.isVisible = isPickingEraserColor

        // 设置当前擦除大小
        binding.seekEraserSize.progress = currentEraserSize.toInt()
        binding.tvEraserSize.text = "${currentEraserSize.toInt()}px"
        updateEraserColorPreview()

        binding.seekEraserSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    currentEraserSize = progress.coerceIn(10, 100).toFloat()
                    binding.tvEraserSize.text = "${currentEraserSize.toInt()}px"
                    applyEraserShape()
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun applyEraserShape() {
        val shapeBuilder = ShapeBuilder()
            .withShapeType(ShapeType.Brush)
            .withShapeSize(currentEraserSize)
            .withShapeColor(currentEraserColor)
            .withShapeOpacity(255)
        photoEditor.setShape(shapeBuilder)
    }

    private fun syncDrawingState() {
        hasDrawingOperations = getDrawingShapesSnapshot().isNotEmpty()
        updateUndoRedoButtons()
    }

    private fun getDrawingShapesSnapshot(): List<ShapeAndPaint> {
        return try {
            val drawingView = binding.photoEditorView.javaClass
                .getMethod("getDrawingView\$photoeditor_release")
                .invoke(binding.photoEditorView)
                ?: return emptyList()
            val paths = drawingView.javaClass.getMethod("getDrawingPath").invoke(drawingView)
                    as? android.util.Pair<*, *>
                ?: return emptyList()
            val drawingStack = paths.first as? Iterable<*> ?: return emptyList()
            drawingStack.mapNotNull { it as? ShapeAndPaint }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read drawing paths", e)
            emptyList()
        }
    }

    private fun toggleEraserColorPicking() {
        if (isPickingEraserColor) {
            finishEraserColorPicking()
            return
        }

        if (!isEraserMode) {
            return
        }

        pendingEraserColor = currentEraserColor
        isPickingEraserColor = true
        binding.editorViewport.gestureEnabled = false
        photoEditor.setBrushDrawingMode(false)
        binding.eraserColorPickerOverlay.isVisible = true
        binding.eraserColorSampleCircle.isVisible = false
        binding.btnPickEraserColor.text = getString(R.string.cancel_pick_color)
        binding.btnConfirmEraserColor.isVisible = true
        updateEraserColorPreview(pendingEraserColor)
    }

    private fun finishEraserColorPicking(restoreBrush: Boolean = true) {
        isPickingEraserColor = false
        binding.editorViewport.gestureEnabled = true
        binding.eraserColorPickerOverlay.isVisible = false
        binding.eraserColorSampleCircle.isVisible = false
        binding.btnPickEraserColor.text = getString(R.string.pick_color)
        binding.btnConfirmEraserColor.isVisible = false
        updateEraserColorPreview()
        if (restoreBrush && isEraserMode) {
            photoEditor.setBrushDrawingMode(true)
            applyEraserShape()
        }
    }

    private fun confirmEraserColorPicking() {
        if (!isPickingEraserColor) {
            return
        }

        currentEraserColor = pendingEraserColor
        finishEraserColorPicking()
    }

    private fun resetEraserColor() {
        currentEraserColor = Color.WHITE
        pendingEraserColor = currentEraserColor
        updateEraserColorPreview()
        updateEraserSampleColor(currentEraserColor)
        applyEraserShape()
        if (isPickingEraserColor) {
            finishEraserColorPicking()
        }
    }

    private fun handleEraserColorPickTouch(event: MotionEvent): Boolean {
        if (!isPickingEraserColor) {
            return false
        }

        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val pickedColor = sampleColorFromPickerPoint(event.x, event.y)
                if (pickedColor != null) {
                    pendingEraserColor = pickedColor
                    updateEraserColorPreview(pendingEraserColor)
                    moveEraserColorSampleCircle(event.x, event.y, pendingEraserColor)
                }
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                finishEraserColorPicking()
                true
            }
            else -> true
        }
    }

    private fun sampleColorFromPickerPoint(touchX: Float, touchY: Float): Int? {
        val contentPoint = binding.editorViewport.mapPointToContent(touchX, touchY)
        return sampleColorFromDisplayedImage(contentPoint.x, contentPoint.y)
    }

    private fun sampleColorFromDisplayedImage(touchX: Float, touchY: Float): Int? {
        val bitmap = currentBitmap ?: originalBitmap ?: return null
        val imageView = binding.photoEditorView.source
        val drawable = imageView.drawable ?: return null
        val imageRect = getImageDisplayRect() ?: return null

        if (!imageRect.contains(touchX, touchY)) {
            return null
        }

        val inverseMatrix = Matrix()
        if (!imageView.imageMatrix.invert(inverseMatrix)) {
            return null
        }

        val points = floatArrayOf(
            touchX - imageView.left - imageView.paddingLeft,
            touchY - imageView.top - imageView.paddingTop
        )
        inverseMatrix.mapPoints(points)

        val drawableWidth = drawable.intrinsicWidth
        val drawableHeight = drawable.intrinsicHeight
        if (drawableWidth <= 0 || drawableHeight <= 0) {
            return null
        }
        if (points[0] < 0f || points[1] < 0f || points[0] > drawableWidth || points[1] > drawableHeight) {
            return null
        }

        val pixelX = (points[0] / drawableWidth * bitmap.width)
            .roundToInt()
            .coerceIn(0, bitmap.width - 1)
        val pixelY = (points[1] / drawableHeight * bitmap.height)
            .roundToInt()
            .coerceIn(0, bitmap.height - 1)
        val pixel = bitmap.getPixel(pixelX, pixelY)

        return Color.rgb(Color.red(pixel), Color.green(pixel), Color.blue(pixel))
    }

    private fun updateEraserColorPreview(color: Int = currentEraserColor) {
        binding.viewEraserColor.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dpToPx(1), Color.WHITE)
        }
    }

    private fun moveEraserColorSampleCircle(centerX: Float, centerY: Float, color: Int) {
        val circle = binding.eraserColorSampleCircle
        val size = if (circle.width > 0) circle.width else dpToPx(40)
        val halfSize = size / 2f

        circle.x = centerX - halfSize
        circle.y = centerY - halfSize
        circle.isVisible = true
        updateEraserSampleColor(color)
    }

    private fun updateEraserSampleColor(color: Int) {
        binding.eraserColorSampleFill.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dpToPx(2), Color.WHITE)
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).roundToInt()
    }

    /**
     * 显示增强选项
     */
    private fun showEnhanceOptions() {
        if (isEraserMode) {
            toggleEraserMode()
        }
        if (isCropMode) {
            cancelCrop()
        }

        binding.bottomToolbar.isVisible = true
        binding.toolOptionsContainer.isVisible = true
        binding.toolOptionsContainer.translationY = 0f
        binding.rotateControl.isVisible = false
        binding.brightnessControl.isVisible = false
        binding.cropControl.isVisible = false
        binding.eraserControl.isVisible = false
        binding.enhanceControl.isVisible = true

        // 设置增强选项点击事件
        binding.btnEnhanceAuto.setOnClickListener { applyEnhance(EnhanceMode.AUTO) }
        binding.btnEnhanceGrayscale.setOnClickListener { applyEnhance(EnhanceMode.GRAYSCALE) }
        binding.btnEnhanceBw.setOnClickListener { applyEnhance(EnhanceMode.BLACK_WHITE) }
        binding.btnEnhanceSharpen.setOnClickListener { applyEnhance(EnhanceMode.SHARPEN) }
        binding.btnEnhanceReset.setOnClickListener { applyEnhance(EnhanceMode.NONE) }

        // 更新选中状态
        updateEnhanceSelection()
    }

    /**
     * 更新增强按钮的选中状态
     */
    private fun updateEnhanceSelection() {
        val buttons = listOf(
            binding.btnEnhanceAuto to EnhanceMode.AUTO,
            binding.btnEnhanceGrayscale to EnhanceMode.GRAYSCALE,
            binding.btnEnhanceBw to EnhanceMode.BLACK_WHITE,
            binding.btnEnhanceSharpen to EnhanceMode.SHARPEN,
            binding.btnEnhanceReset to EnhanceMode.NONE
        )

        buttons.forEach { (button, mode) ->
            button.alpha = if (currentEnhanceMode == mode) 1f else 0.6f
        }
    }

    /**
     * 应用增强效果
     */
    private fun applyEnhance(mode: EnhanceMode) {
        currentEnhanceMode = mode
        updateEnhanceSelection()

        lifecycleScope.launch {
            binding.loadingContainer.isVisible = true
            try {
                val enhanced = withContext(Dispatchers.Default) {
                    val source = originalBitmap ?: return@withContext null

                    // 先应用旋转
                    var bitmap = if (currentRotation != 0f) {
                        val matrix = Matrix()
                        matrix.postRotate(currentRotation)
                        Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
                    } else {
                        source.copy(source.config ?: Bitmap.Config.ARGB_8888, true)
                    }

                    // 应用增强效果
                    val enhancedBitmap = when (mode) {
                        EnhanceMode.NONE -> bitmap
                        EnhanceMode.AUTO -> applyAutoEnhance(bitmap)
                        EnhanceMode.GRAYSCALE -> applyGrayscale(bitmap)
                        EnhanceMode.BLACK_WHITE -> applyBlackWhite(bitmap)
                        EnhanceMode.SHARPEN -> applySharpen(bitmap)
                    }

                    // 回收中间的旋转bitmap（如果增强创建了新的bitmap）
                    if (enhancedBitmap != bitmap) {
                        bitmap.recycle()
                    }

                    enhancedBitmap
                }

                if (enhanced != null) {
                    currentBitmap?.recycle()
                    currentBitmap = enhanced
                    binding.photoEditorView.source.setImageBitmap(enhanced)
                    binding.editorViewport.resetTransform()

                    // 应用亮度（如果有）
                    if (currentBrightness != 0f) {
                        applyBrightnessFilter()
                    } else {
                        binding.photoEditorView.source.colorFilter = null
                    }

                    saveState()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to enhance image", e)
            } finally {
                binding.loadingContainer.isVisible = false
            }
        }
    }

    /**
     * 自动增强 - 增加对比度和饱和度
     */
    private fun applyAutoEnhance(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        // 计算直方图，找到最小和最大亮度值
        var minBrightness = 255
        var maxBrightness = 0

        for (pixel in pixels) {
            val r = (pixel shr 16) and 0xff
            val g = (pixel shr 8) and 0xff
            val b = pixel and 0xff
            val brightness = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            if (brightness < minBrightness) minBrightness = brightness
            if (brightness > maxBrightness) maxBrightness = brightness
        }

        // 自动色阶调整
        val range = maxBrightness - minBrightness
        if (range > 0) {
            val scale = 255f / range
            for (i in pixels.indices) {
                val pixel = pixels[i]
                val a = (pixel shr 24) and 0xff
                var r = (pixel shr 16) and 0xff
                var g = (pixel shr 8) and 0xff
                var b = pixel and 0xff

                r = ((r - minBrightness) * scale).toInt().coerceIn(0, 255)
                g = ((g - minBrightness) * scale).toInt().coerceIn(0, 255)
                b = ((b - minBrightness) * scale).toInt().coerceIn(0, 255)

                // 轻微增加饱和度
                val gray = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
                val saturationBoost = 1.2f
                r = (gray + (r - gray) * saturationBoost).toInt().coerceIn(0, 255)
                g = (gray + (g - gray) * saturationBoost).toInt().coerceIn(0, 255)
                b = (gray + (b - gray) * saturationBoost).toInt().coerceIn(0, 255)

                pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val result = Bitmap.createBitmap(width, height, source.config ?: Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }

    /**
     * 灰度效果
     */
    private fun applyGrayscale(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        for (i in pixels.indices) {
            val pixel = pixels[i]
            val a = (pixel shr 24) and 0xff
            val r = (pixel shr 16) and 0xff
            val g = (pixel shr 8) and 0xff
            val b = pixel and 0xff

            val gray = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            pixels[i] = (a shl 24) or (gray shl 16) or (gray shl 8) or gray
        }

        val result = Bitmap.createBitmap(width, height, source.config ?: Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }

    /**
     * 黑白效果（高对比度，适合文档）
     */
    private fun applyBlackWhite(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        // 使用 Otsu 方法计算最佳阈值
        val histogram = IntArray(256)
        for (pixel in pixels) {
            val r = (pixel shr 16) and 0xff
            val g = (pixel shr 8) and 0xff
            val b = pixel and 0xff
            val gray = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            histogram[gray]++
        }

        val total = pixels.size
        var sum = 0
        for (i in 0 until 256) {
            sum += i * histogram[i]
        }

        var sumB = 0
        var wB = 0
        var maxVariance = 0.0
        var threshold = 128

        for (t in 0 until 256) {
            wB += histogram[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break

            sumB += t * histogram[t]
            val mB = sumB.toDouble() / wB
            val mF = (sum - sumB).toDouble() / wF
            val variance = wB.toDouble() * wF * (mB - mF) * (mB - mF)

            if (variance > maxVariance) {
                maxVariance = variance
                threshold = t
            }
        }

        // 应用阈值
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val a = (pixel shr 24) and 0xff
            val r = (pixel shr 16) and 0xff
            val g = (pixel shr 8) and 0xff
            val b = pixel and 0xff

            val gray = (0.299 * r + 0.587 * g + 0.114 * b).toInt()
            val bw = if (gray > threshold) 255 else 0
            pixels[i] = (a shl 24) or (bw shl 16) or (bw shl 8) or bw
        }

        val result = Bitmap.createBitmap(width, height, source.config ?: Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }

    /**
     * 锐化效果
     */
    private fun applySharpen(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height

        // 锐化卷积核
        val kernel = floatArrayOf(
            0f, -1f, 0f,
            -1f, 5f, -1f,
            0f, -1f, 0f
        )

        val srcPixels = IntArray(width * height)
        source.getPixels(srcPixels, 0, width, 0, 0, width, height)
        val dstPixels = IntArray(width * height)

        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var sumR = 0f
                var sumG = 0f
                var sumB = 0f

                for (ky in -1..1) {
                    for (kx in -1..1) {
                        val pixel = srcPixels[(y + ky) * width + (x + kx)]
                        val weight = kernel[(ky + 1) * 3 + (kx + 1)]
                        sumR += ((pixel shr 16) and 0xff) * weight
                        sumG += ((pixel shr 8) and 0xff) * weight
                        sumB += (pixel and 0xff) * weight
                    }
                }

                val a = (srcPixels[y * width + x] shr 24) and 0xff
                val r = sumR.toInt().coerceIn(0, 255)
                val g = sumG.toInt().coerceIn(0, 255)
                val b = sumB.toInt().coerceIn(0, 255)
                dstPixels[y * width + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        // 复制边缘像素
        for (x in 0 until width) {
            dstPixels[x] = srcPixels[x]
            dstPixels[(height - 1) * width + x] = srcPixels[(height - 1) * width + x]
        }
        for (y in 0 until height) {
            dstPixels[y * width] = srcPixels[y * width]
            dstPixels[y * width + width - 1] = srcPixels[y * width + width - 1]
        }

        val result = Bitmap.createBitmap(width, height, source.config ?: Bitmap.Config.ARGB_8888)
        result.setPixels(dstPixels, 0, width, 0, 0, width, height)
        return result
    }

    private fun showRotateControl() {
        if (isEraserMode) {
            toggleEraserMode()
        }
        if (isCropMode) {
            cancelCrop()
        }
        binding.bottomToolbar.isVisible = true
        binding.toolOptionsContainer.isVisible = true
        binding.toolOptionsContainer.translationY = 0f
        binding.rotateControl.isVisible = true
        binding.brightnessControl.isVisible = false
        binding.eraserControl.isVisible = false
        binding.enhanceControl.isVisible = false
        binding.cropControl.isVisible = false
    }

    private fun showBrightnessControl() {
        if (isEraserMode) {
            toggleEraserMode()
        }
        if (isCropMode) {
            cancelCrop()
        }
        binding.bottomToolbar.isVisible = true
        binding.toolOptionsContainer.isVisible = true
        binding.toolOptionsContainer.translationY = 0f
        binding.brightnessControl.isVisible = true
        binding.rotateControl.isVisible = false
        binding.eraserControl.isVisible = false
        binding.enhanceControl.isVisible = false
        binding.cropControl.isVisible = false
        // 恢复当前亮度值
        binding.seekBrightness.progress = ((currentBrightness * 100) + 100).toInt()
    }

    private fun hideToolOptions() {
        binding.bottomToolbar.isVisible = true
        binding.toolOptionsContainer.isVisible = false
        binding.toolOptionsContainer.translationY = 0f
        binding.rotateControl.isVisible = false
        binding.brightnessControl.isVisible = false
        binding.eraserControl.isVisible = false
        binding.enhanceControl.isVisible = false
        binding.cropControl.isVisible = false
    }

    private fun rotate(degrees: Float) {
        // 关闭擦除模式
        if (isEraserMode) {
            toggleEraserMode()
        }

        currentRotation = (currentRotation + degrees) % 360
        applyTransformations()
        saveState()
    }

    private fun applyBrightness(brightness: Float) {
        currentBrightness = brightness
        applyBrightnessFilter()
    }

    private fun applyBrightnessFilter() {
        if (currentBrightness != 0f) {
            val colorMatrix = ColorMatrix()
            val brightnessValue = currentBrightness * 255
            colorMatrix.set(floatArrayOf(
                1f, 0f, 0f, 0f, brightnessValue,
                0f, 1f, 0f, 0f, brightnessValue,
                0f, 0f, 1f, 0f, brightnessValue,
                0f, 0f, 0f, 1f, 0f
            ))
            val filter = ColorMatrixColorFilter(colorMatrix)
            // 对整个 PhotoEditorView 应用 ColorFilter，让擦除的白色也随亮度变化
            binding.photoEditorView.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = filter })
        } else {
            binding.photoEditorView.setLayerType(View.LAYER_TYPE_NONE, null)
        }
    }

    private fun applyTransformations() {
        val original = originalBitmap ?: return

        lifecycleScope.launch {
            val transformed = withContext(Dispatchers.Default) {
                var bitmap: Bitmap? = null
                var rotatedBitmap: Bitmap? = null

                try {
                    // 应用旋转
                    if (currentRotation != 0f) {
                        val matrix = Matrix()
                        matrix.postRotate(currentRotation)
                        rotatedBitmap = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
                        bitmap = rotatedBitmap
                    } else {
                        bitmap = original.copy(original.config ?: Bitmap.Config.ARGB_8888, true)
                    }

                    // 如果有增强模式，也要应用
                    if (currentEnhanceMode != EnhanceMode.NONE && bitmap != null) {
                        val enhancedBitmap = when (currentEnhanceMode) {
                            EnhanceMode.AUTO -> applyAutoEnhance(bitmap)
                            EnhanceMode.GRAYSCALE -> applyGrayscale(bitmap)
                            EnhanceMode.BLACK_WHITE -> applyBlackWhite(bitmap)
                            EnhanceMode.SHARPEN -> applySharpen(bitmap)
                            else -> bitmap
                        }
                        // 回收中间的旋转bitmap（如果增强创建了新的bitmap）
                        if (enhancedBitmap != bitmap && bitmap != original) {
                            bitmap.recycle()
                        }
                        bitmap = enhancedBitmap
                    }

                    bitmap
                } catch (e: Exception) {
                    // 发生异常时回收已创建的bitmap
                    if (rotatedBitmap != null && rotatedBitmap != bitmap) {
                        rotatedBitmap.recycle()
                    }
                    bitmap?.recycle()
                    null
                }
            }

            if (transformed != null) {
                currentBitmap?.recycle()
                currentBitmap = transformed
                binding.photoEditorView.source.setImageBitmap(transformed)
                binding.editorViewport.resetTransform()
            }

            // 应用亮度
            applyBrightnessFilter()
        }
    }

    private fun saveState() {
        undoStack.add(EditState(currentRotation, currentBrightness, currentContrast, currentEnhanceMode))
        redoStack.clear()
        updateUndoRedoButtons()
    }

    private fun undo() {
        // 先尝试撤销PhotoEditor的操作（擦除等）
        if (photoEditor.undo()) {
            photoEditorRedoDepth++
            syncDrawingState()
            return
        }

        if (undoStack.size > 1) {
            val current = undoStack.removeLast()
            redoStack.add(current)
            val previous = undoStack.last()
            restoreState(previous)
        } else if (undoStack.size == 1) {
            val current = undoStack.removeLast()
            redoStack.add(current)
            // 恢复到初始状态
            currentRotation = 0f
            currentBrightness = 0f
            currentContrast = 1f
            currentEnhanceMode = EnhanceMode.NONE
            applyTransformations()
            binding.seekBrightness.progress = 100
        }
        updateUndoRedoButtons()
    }

    private fun redo() {
        // 先尝试重做PhotoEditor的操作
        if (photoEditor.redo()) {
            photoEditorRedoDepth = (photoEditorRedoDepth - 1).coerceAtLeast(0)
            syncDrawingState()
            return
        }

        if (redoStack.isNotEmpty()) {
            val state = redoStack.removeLast()
            undoStack.add(state)
            restoreState(state)
            updateUndoRedoButtons()
        }
    }

    private fun restoreState(state: EditState) {
        currentRotation = state.rotation
        currentBrightness = state.brightness
        currentContrast = state.contrast
        currentEnhanceMode = state.enhanceMode
        applyTransformations()
        binding.seekBrightness.progress = ((currentBrightness * 100) + 100).toInt()
    }

    private fun updateUndoRedoButtons() {
        val canUndo = hasDrawingOperations || undoStack.isNotEmpty()
        val canRedo = photoEditorRedoDepth > 0 || redoStack.isNotEmpty()
        binding.btnUndo.alpha = if (canUndo) 1f else 0.5f
        binding.btnRedo.alpha = if (canRedo) 1f else 0.5f
        binding.btnUndo.isEnabled = canUndo
        binding.btnRedo.isEnabled = canRedo
    }

    private fun saveImage() {
        binding.loadingContainer.isVisible = true

        // 保存前只暂停画笔，不改变工具面板和画布尺寸，避免绘制层坐标错位。
        val shouldRestoreEraser = isEraserMode
        if (isPickingEraserColor) {
            finishEraserColorPicking(restoreBrush = false)
        }
        if (isEraserMode) {
            photoEditor.setBrushDrawingMode(false)
        }

        lifecycleScope.launch {
            try {
                val finalBitmap: Bitmap

                if (hasDrawingOperations) {
                    // 有绘制操作，需要合并 PhotoEditor 的绘制层
                    finalBitmap = saveWithDrawingOperations()
                } else {
                    // 没有绘制操作，直接处理 currentBitmap
                    finalBitmap = saveWithoutDrawingOperations()
                }

                // 保存最终结果
                val outputPath = withContext(Dispatchers.IO) {
                    val outputFile = if (imagePath.startsWith("content://")) {
                        File(cacheDir, "edited_${System.currentTimeMillis()}.jpg")
                    } else {
                        // 覆盖原文件
                        File(imagePath)
                    }

                    FileOutputStream(outputFile).use { out ->
                        finalBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                    }

                    finalBitmap.recycle()
                    outputFile.absolutePath
                }

                // 返回结果
                val resultIntent = Intent().apply {
                    putExtra(RESULT_IMAGE_PATH, outputPath)
                    putExtra(RESULT_IMAGE_INDEX, imageIndex)
                }
                setResult(RESULT_OK, resultIntent)
                finish()

            } catch (e: Exception) {
                Log.e(TAG, "Failed to save image", e)
                if (shouldRestoreEraser && !isFinishing) {
                    photoEditor.setBrushDrawingMode(true)
                    applyEraserShape()
                }
            } finally {
                binding.loadingContainer.isVisible = false
            }
        }
    }

    /**
     * 保存时处理没有绘制操作的情况
     * 直接使用 currentBitmap，应用亮度后返回
     */
    private suspend fun saveWithoutDrawingOperations(): Bitmap = withContext(Dispatchers.Default) {
        var bitmap = currentBitmap?.copy(Bitmap.Config.ARGB_8888, true)
            ?: originalBitmap?.copy(Bitmap.Config.ARGB_8888, true)
            ?: throw Exception("No bitmap available")

        // 应用亮度（如果有）
        if (currentBrightness != 0f) {
            bitmap = applyBrightnessToBitmap(bitmap, currentBrightness)
        }

        bitmap
    }

    /**
     * 保存时处理有绘制操作的情况
     * 将绘制路径按图片显示区域映射回位图像素，避免保存结果被 UI 尺寸、缩放或工具栏裁切影响。
     */
    private suspend fun saveWithDrawingOperations(): Bitmap = withContext(Dispatchers.Main) {
        val imageRect = getImageDisplayRect()
            ?: throw Exception("No image display rect")
        val drawingShapes = getDrawingShapesSnapshot()
        val baseBitmap = saveWithoutDrawingOperations()

        if (drawingShapes.isEmpty() || imageRect.width() <= 0f || imageRect.height() <= 0f) {
            return@withContext baseBitmap
        }

        withContext(Dispatchers.Default) {
            val canvas = Canvas(baseBitmap)
            val imageToBitmapMatrix = Matrix().apply {
                postTranslate(-imageRect.left, -imageRect.top)
                postScale(
                    baseBitmap.width / imageRect.width(),
                    baseBitmap.height / imageRect.height()
                )
            }

            canvas.save()
            canvas.concat(imageToBitmapMatrix)
            drawingShapes.forEach { shapeAndPaint ->
                val paint = Paint(shapeAndPaint.paint)
                if (currentBrightness != 0f) {
                    paint.color = applyBrightnessToColor(paint.color, currentBrightness)
                }
                shapeAndPaint.shape.draw(canvas, paint)
            }
            canvas.restore()
            baseBitmap
        }
    }

    /**
     * 将亮度应用到 Bitmap
     */
    private fun applyBrightnessToBitmap(source: Bitmap, brightness: Float): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        val brightnessValue = (brightness * 255).toInt()
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val a = (pixel shr 24) and 0xff
            var r = ((pixel shr 16) and 0xff) + brightnessValue
            var g = ((pixel shr 8) and 0xff) + brightnessValue
            var b = (pixel and 0xff) + brightnessValue

            r = r.coerceIn(0, 255)
            g = g.coerceIn(0, 255)
            b = b.coerceIn(0, 255)

            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        val result = Bitmap.createBitmap(width, height, source.config ?: Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        source.recycle()
        return result
    }

    private fun applyBrightnessToColor(color: Int, brightness: Float): Int {
        val brightnessValue = (brightness * 255).toInt()
        return Color.argb(
            Color.alpha(color),
            (Color.red(color) + brightnessValue).coerceIn(0, 255),
            (Color.green(color) + brightnessValue).coerceIn(0, 255),
            (Color.blue(color) + brightnessValue).coerceIn(0, 255)
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        currentBitmap?.recycle()
        originalBitmap?.recycle()
    }
}
