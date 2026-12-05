package com.example.lumiscan.ui.activity

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.WindowInsetsController
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.databinding.ActivityWatermarkResultBinding
import com.example.lumiscan.ui.dialog.ExportBottomSheetDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 去水印结果预览Activity
 * 显示去水印处理后的图片，提供切换查看原图和导出功能
 *
 * 流程：
 * 1. 从相机获取图片后，去水印处理和保存已由 WatermarkRemoveFragment 完成
 * 2. 本页面默认显示去水印后的图片
 * 3. 用户可以通过底部按钮切换查看原图
 * 4. 导出时保存当前显示的图片
 */
class WatermarkResultActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "WatermarkResultActivity"
        private const val EXTRA_IMAGE_PATH = "extra_image_path"
        private const val EXTRA_ORIGINAL_PATH = "extra_original_path"
        private const val EXTRA_IS_PROCESSED = "extra_is_processed"

        /**
         * 启动去水印结果页面
         * @param context 上下文
         * @param imagePath 去水印后的图片路径
         * @param originalPath 原图路径（用于切换显示）
         * @param isProcessed 是否已经去过水印
         */
        fun start(context: Context, imagePath: String, originalPath: String? = null, isProcessed: Boolean = false) {
            val intent = Intent(context, WatermarkResultActivity::class.java).apply {
                putExtra(EXTRA_IMAGE_PATH, imagePath)
                putExtra(EXTRA_ORIGINAL_PATH, originalPath)
                putExtra(EXTRA_IS_PROCESSED, isProcessed)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityWatermarkResultBinding

    private var currentBitmap: Bitmap? = null
    private var processedBitmap: Bitmap? = null  // 去水印后的图片
    private var originalBitmap: Bitmap? = null   // 原图
    private var imagePath: String = ""           // 去水印后的图片路径
    private var originalPath: String = ""        // 原图路径
    private var isProcessed: Boolean = false     // 标记是否已去水印
    private var isShowingProcessed: Boolean = true  // 当前是否显示去水印后的图片

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityWatermarkResultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupStatusBar()

        imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH) ?: ""
        originalPath = intent.getStringExtra(EXTRA_ORIGINAL_PATH) ?: ""
        isProcessed = intent.getBooleanExtra(EXTRA_IS_PROCESSED, false)

        Log.d(TAG, "📥 onCreate: imagePath=$imagePath, originalPath=$originalPath, isProcessed=$isProcessed")

        setupClickListeners()
        loadImage()
    }

    private fun setupStatusBar() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.post {
                window.insetsController?.setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                )
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
    }

    private fun setupClickListeners() {
        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.btnToggleImage.setOnClickListener {
            toggleImageView()
        }

        binding.btnExport.setOnClickListener {
            navigateToExport()
        }
    }

    /**
     * 切换显示原图/去水印图
     */
    private fun toggleImageView() {
        if (originalPath.isEmpty() || originalBitmap == null) {
            Toast.makeText(this, "原图不可用", Toast.LENGTH_SHORT).show()
            return
        }

        isShowingProcessed = !isShowingProcessed
        updateImageDisplay()
    }

    /**
     * 更新图片显示和切换按钮状态（带动画效果）
     */
    private fun updateImageDisplay() {
        // 图标切换动画
        binding.ivToggleIcon.animate()
            .alpha(0f)
            .scaleX(0.8f)
            .scaleY(0.8f)
            .setDuration(100)
            .withEndAction {
                if (isShowingProcessed) {
                    // 显示去水印后的图片
                    currentBitmap = processedBitmap
                    binding.ivPreview.setImageBitmap(processedBitmap)
                    binding.ivToggleIcon.setImageResource(R.drawable.remark_removal_on)
                    binding.tvToggleText.text = "查看原图"
                } else {
                    // 显示原图
                    currentBitmap = originalBitmap
                    binding.ivPreview.setImageBitmap(originalBitmap)
                    binding.ivToggleIcon.setImageResource(R.drawable.remark_removal_off)
                    binding.tvToggleText.text = "查看效果"
                }
                // 图标淡入动画
                binding.ivToggleIcon.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(150)
                    .start()
            }
            .start()

        // 预览图片切换动画
        binding.ivPreview.animate()
            .alpha(0.7f)
            .setDuration(100)
            .withEndAction {
                binding.ivPreview.animate()
                    .alpha(1f)
                    .setDuration(150)
                    .start()
            }
            .start()
    }

    /**
     * 加载图片（去水印后的图片和原图）
     */
    private fun loadImage() {
        if (imagePath.isEmpty()) {
            Toast.makeText(this, "图片路径无效", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        lifecycleScope.launch {
            try {
                showLoading("正在加载图片...")

                // 加载去水印后的图片
                val processed = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(imagePath)
                }

                // 加载原图（如果有）
                val original = if (originalPath.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        BitmapFactory.decodeFile(originalPath)
                    }
                } else null

                hideLoading()

                if (processed != null) {
                    processedBitmap = processed
                    originalBitmap = original
                    currentBitmap = processed
                    isShowingProcessed = true

                    binding.ivPreview.setImageBitmap(processed)

                    // 更新切换按钮状态
                    updateToggleButtonVisibility()
                } else {
                    Toast.makeText(this@WatermarkResultActivity, "无法加载图片", Toast.LENGTH_SHORT).show()
                    finish()
                }
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@WatermarkResultActivity, "加载图片失败: ${e.message}", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    /**
     * 更新切换按钮的可见性
     * 如果没有原图，则隐藏切换按钮
     */
    private fun updateToggleButtonVisibility() {
        if (originalPath.isEmpty() || originalBitmap == null) {
            binding.btnToggleImage.visibility = View.GONE
        } else {
            binding.btnToggleImage.visibility = View.VISIBLE
            // 默认显示去水印后的图片，按钮显示"查看原图"
            binding.ivToggleIcon.setImageResource(R.drawable.remark_removal_on)
            binding.tvToggleText.text = "查看原图"
        }
    }

    /**
     * 跳转到文档导出分享页面
     * 将去水印后的图片当作图片类型文档处理
     */
    private fun navigateToExport() {
        if (imagePath.isEmpty()) {
            Toast.makeText(this, "图片路径无效", Toast.LENGTH_SHORT).show()
            return
        }

        // 根据当前显示状态选择要导出的图片路径
        val exportImagePath = if (isShowingProcessed) imagePath else originalPath.ifEmpty { imagePath }

        val intent = DocumentExportActivity.createIntent(
            context = this,
            id = "",  // 去水印图片没有文档ID
            title = "去水印图片",
            docType = "image",  // 作为图片类型处理
            pageCount = 1,
            previewImages = listOf(exportImagePath)
        )
        startActivity(intent)
    }

    private fun showExportDialog() {
        val bitmap = currentBitmap ?: return

        ExportBottomSheetDialog.show(
            fragmentManager = supportFragmentManager,
            onSaveToAlbum = { saveToAlbum(bitmap) },
            onShareImage = { shareImage(bitmap) }
        )
    }

    /**
     * 保存到相册（不再重复上传云端，因为已经上传过了）
     */
    private fun saveToAlbum(bitmap: Bitmap) {
        lifecycleScope.launch {
            try {
                showOverlayLoading("正在保存...")

                val savedToAlbum = withContext(Dispatchers.IO) {
                    saveToGallery(bitmap)
                }

                hideOverlayLoading()

                if (savedToAlbum) {
                    Toast.makeText(this@WatermarkResultActivity, "已保存到相册", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@WatermarkResultActivity, "保存到相册失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideOverlayLoading()
                Toast.makeText(this@WatermarkResultActivity, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveToGallery(bitmap: Bitmap): Boolean {
        val filename = "watermark_removed_${System.currentTimeMillis()}.jpg"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LuminaScan")
            }

            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            uri?.let {
                contentResolver.openOutputStream(it)?.use { outputStream ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
                }
                true
            } ?: false
        } else {
            val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val appDir = File(picturesDir, "LuminaScan")
            if (!appDir.exists()) appDir.mkdirs()

            val file = File(appDir, filename)
            FileOutputStream(file).use { outputStream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
            }

            // 通知媒体库
            val mediaScanIntent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE)
            mediaScanIntent.data = Uri.fromFile(file)
            sendBroadcast(mediaScanIntent)
            true
        }
    }

    private fun shareImage(bitmap: Bitmap) {
        lifecycleScope.launch {
            try {
                showOverlayLoading("正在准备分享...")

                val uri = withContext(Dispatchers.IO) {
                    // 保存到缓存目录
                    val cacheDir = File(cacheDir, "share")
                    if (!cacheDir.exists()) cacheDir.mkdirs()

                    val file = File(cacheDir, "share_${System.currentTimeMillis()}.jpg")
                    FileOutputStream(file).use { outputStream ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
                    }

                    androidx.core.content.FileProvider.getUriForFile(
                        this@WatermarkResultActivity,
                        "${packageName}.fileprovider",
                        file
                    )
                }

                hideOverlayLoading()

                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, "分享图片"))
            } catch (e: Exception) {
                hideOverlayLoading()
                Toast.makeText(this@WatermarkResultActivity, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showLoading(text: String) {
        binding.layoutLoading.visibility = View.VISIBLE
        binding.tvLoadingText.text = text
    }

    private fun hideLoading() {
        binding.layoutLoading.visibility = View.GONE
    }

    private fun showOverlayLoading(text: String) {
        binding.loadingOverlay.visibility = View.VISIBLE
        binding.tvOverlayLoadingText.text = text
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(binding.ivLoadingGif)
    }

    private fun hideOverlayLoading() {
        binding.loadingOverlay.visibility = View.GONE
    }

    override fun onDestroy() {
        super.onDestroy()
        currentBitmap = null
        processedBitmap = null
        originalBitmap = null
    }
}
