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
import android.view.View
import android.view.WindowInsetsController
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.data.repository.HandwritingRemovalRepository
import com.example.lumiscan.databinding.ActivityHandwritingRemovalResultBinding
import com.example.lumiscan.ui.dialog.ExportBottomSheetDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 手写擦除结果预览Activity
 * 自动开始处理，显示擦除后的图片，提供重试和导出功能
 */
class HandwritingRemovalResultActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_IMAGE_PATH = "extra_image_path"

        /**
         * 启动手写擦除结果页面
         * @param context 上下文
         * @param imagePath 原始图片路径
         */
        fun start(context: Context, imagePath: String) {
            val intent = Intent(context, HandwritingRemovalResultActivity::class.java).apply {
                putExtra(EXTRA_IMAGE_PATH, imagePath)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityHandwritingRemovalResultBinding
    private lateinit var cloudScanService: CloudScanService
    private lateinit var handwritingRepository: HandwritingRemovalRepository

    private var originalBitmap: Bitmap? = null
    private var resultBitmap: Bitmap? = null
    private var imagePath: String = ""
    private var isProcessed: Boolean = false
    private var processFailed: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityHandwritingRemovalResultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupStatusBar()

        imagePath = intent.getStringExtra(EXTRA_IMAGE_PATH) ?: ""
        cloudScanService = CloudScanService(this)
        handwritingRepository = HandwritingRemovalRepository.getInstance(this)

        setupClickListeners()
        loadAndProcessImage()  // 加载并自动开始处理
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

        binding.btnRetry.setOnClickListener {
            // 重试处理
            originalBitmap?.let { bitmap ->
                processFailed = false
                binding.btnRetry.visibility = View.GONE
                processImage(bitmap)
            }
        }

        binding.btnExport.setOnClickListener {
            showExportDialog()
        }
    }

    /**
     * 加载图片并自动开始处理
     */
    private fun loadAndProcessImage() {
        if (imagePath.isEmpty()) {
            Toast.makeText(this, "图片路径无效", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        lifecycleScope.launch {
            try {
                showLoading("正在加载图片...")

                val bitmap = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(imagePath)
                }

                if (bitmap != null) {
                    originalBitmap = bitmap
                    binding.ivPreview.setImageBitmap(bitmap)

                    // 自动开始擦除处理
                    processImage(bitmap)
                } else {
                    hideLoading()
                    Toast.makeText(this@HandwritingRemovalResultActivity, "无法加载图片", Toast.LENGTH_SHORT).show()
                    finish()
                }
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@HandwritingRemovalResultActivity, "加载图片失败: ${e.message}", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun processImage(bitmap: Bitmap) {
        lifecycleScope.launch {
            try {
                showLoading("正在擦除手写...")

                val result = withContext(Dispatchers.IO) {
                    cloudScanService.removeHandwritingWithRetry(bitmap)
                }

                if (result.isSuccess) {
                    resultBitmap = result.getOrNull()
                    binding.ivPreview.setImageBitmap(resultBitmap)
                    isProcessed = true
                    processFailed = false

                    // 擦除成功后自动保存到云端
                    val processedBitmap = resultBitmap
                    val origBitmap = originalBitmap
                    if (processedBitmap != null && origBitmap != null) {
                        showLoading("正在保存到云端...")
                        saveToCloud(processedBitmap, origBitmap)
                    } else {
                        hideLoading()
                        Toast.makeText(this@HandwritingRemovalResultActivity, "擦除手写完成", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    hideLoading()
                    processFailed = true
                    binding.btnRetry.visibility = View.VISIBLE
                    Toast.makeText(
                        this@HandwritingRemovalResultActivity,
                        "处理失败: ${result.exceptionOrNull()?.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                hideLoading()
                processFailed = true
                binding.btnRetry.visibility = View.VISIBLE
                Toast.makeText(this@HandwritingRemovalResultActivity, "处理失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 擦除成功后自动保存到云端
     */
    private fun saveToCloud(processedBitmap: Bitmap, originalBitmap: Bitmap) {
        lifecycleScope.launch {
            try {
                val uploadResult = withContext(Dispatchers.IO) {
                    handwritingRepository.saveAndUploadToCloud(processedBitmap, originalBitmap)
                }

                hideLoading()

                if (uploadResult.isSuccess) {
                    val result = uploadResult.getOrNull()
                    if (result?.isUploaded == true) {
                        Toast.makeText(this@HandwritingRemovalResultActivity, "擦除手写完成，已同步到云端", Toast.LENGTH_SHORT).show()
                        // 发送广播通知文档列表刷新
                        sendBroadcast(Intent("com.example.lumiscan.DOCUMENT_SAVED"))
                    } else {
                        Toast.makeText(this@HandwritingRemovalResultActivity, "擦除手写完成（未登录，未同步云端）", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(this@HandwritingRemovalResultActivity, "擦除手写完成，云端保存失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@HandwritingRemovalResultActivity, "擦除手写完成，保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showExportDialog() {
        val bitmap = resultBitmap ?: originalBitmap ?: return

        ExportBottomSheetDialog.show(
            fragmentManager = supportFragmentManager,
            onSaveToAlbum = { saveToAlbumAndCloud(bitmap) },
            onShareImage = { shareImage(bitmap) }
        )
    }

    /**
     * 保存到相册并同步到云端
     */
    private fun saveToAlbumAndCloud(bitmap: Bitmap) {
        lifecycleScope.launch {
            try {
                showOverlayLoading("正在保存...")

                // 1. 保存到相册
                val savedToAlbum = withContext(Dispatchers.IO) {
                    saveToGallery(bitmap)
                }

                if (!savedToAlbum) {
                    hideOverlayLoading()
                    Toast.makeText(this@HandwritingRemovalResultActivity, "保存到相册失败", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // 2. 如果还没上传过，上传到云端
                val origBitmap = originalBitmap
                if (!isProcessed || origBitmap == null) {
                    hideOverlayLoading()
                    Toast.makeText(this@HandwritingRemovalResultActivity, "已保存到相册", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                showOverlayLoading("正在同步到云端...")

                val uploadResult = withContext(Dispatchers.IO) {
                    handwritingRepository.saveAndUploadToCloud(bitmap, origBitmap)
                }

                hideOverlayLoading()

                if (uploadResult.isSuccess) {
                    val result = uploadResult.getOrNull()
                    if (result?.isUploaded == true) {
                        Toast.makeText(this@HandwritingRemovalResultActivity, "已保存到相册并同步到云端", Toast.LENGTH_SHORT).show()
                        sendBroadcast(Intent("com.example.lumiscan.DOCUMENT_SAVED"))
                    } else {
                        Toast.makeText(this@HandwritingRemovalResultActivity, "已保存到相册（未登录，未同步云端）", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(this@HandwritingRemovalResultActivity, "已保存到相册，云端同步失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideOverlayLoading()
                Toast.makeText(this@HandwritingRemovalResultActivity, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveToGallery(bitmap: Bitmap): Boolean {
        val filename = "handwriting_removed_${System.currentTimeMillis()}.jpg"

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
                        this@HandwritingRemovalResultActivity,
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
                Toast.makeText(this@HandwritingRemovalResultActivity, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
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
        // 不回收原始bitmap，因为可能被复用
        // resultBitmap如果和originalBitmap不同，才回收
        if (resultBitmap != null && resultBitmap != originalBitmap) {
            resultBitmap?.recycle()
        }
    }
}
