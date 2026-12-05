package com.example.lumiscan.ui.activity

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.databinding.ActivityImageProcessBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 图片处理Activity
 * 用于去水印和去手写功能
 */
class ImageProcessActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PROCESS_TYPE = "process_type"
        private const val REQUEST_CAMERA_PERMISSION = 100
        const val TYPE_REMOVE_WATERMARK = "watermark"
        const val TYPE_REMOVE_HANDWRITING = "handwriting"

        fun start(context: Context, processType: String) {
            val intent = Intent(context, ImageProcessActivity::class.java).apply {
                putExtra(EXTRA_PROCESS_TYPE, processType)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityImageProcessBinding
    private lateinit var cloudScanService: CloudScanService

    private var processType: String = TYPE_REMOVE_WATERMARK
    private var originalBitmap: Bitmap? = null
    private var resultBitmap: Bitmap? = null
    private var cameraImageUri: Uri? = null
    private var pendingPermissionAction: (() -> Unit)? = null

    private lateinit var cameraLauncher: ActivityResultLauncher<Uri>
    private lateinit var albumLauncher: ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityImageProcessBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupStatusBar()

        processType = intent.getStringExtra(EXTRA_PROCESS_TYPE) ?: TYPE_REMOVE_WATERMARK
        cloudScanService = CloudScanService(this)

        setupUI()
        setupLaunchers()
        setupClickListeners()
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

    private fun setupUI() {
        when (processType) {
            TYPE_REMOVE_WATERMARK -> {
                binding.tvMainTitle.text = "去除水印"
                binding.tvSubtitle.text = "智能识别并去除图片中的水印"
            }
            TYPE_REMOVE_HANDWRITING -> {
                binding.tvMainTitle.text = "去除手写"
                binding.tvSubtitle.text = "智能识别并去除图片中的手写内容"
            }
        }
    }

    private fun setupLaunchers() {
        cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            if (success) {
                cameraImageUri?.let { uri ->
                    loadImageFromUri(uri)
                }
            }
        }

        albumLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { loadImageFromUri(it) }
        }
    }

    private fun setupClickListeners() {
        binding.btnBack.setOnClickListener { finish() }

        binding.llCamera.setOnClickListener {
            if (checkCameraPermission()) {
                openCamera()
            } else {
                pendingPermissionAction = { openCamera() }
                requestCameraPermission()
            }
        }

        binding.llAlbum.setOnClickListener {
            openAlbum()
        }

        binding.btnSave.setOnClickListener {
            resultBitmap?.let { saveImage(it) }
        }

        binding.btnReselect.setOnClickListener {
            resetState()
        }
    }

    private fun checkCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestCameraPermission() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.CAMERA),
            REQUEST_CAMERA_PERMISSION
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CAMERA_PERMISSION) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // 权限授予后执行之前保存的操作
                pendingPermissionAction?.invoke()
            } else {
                Toast.makeText(this, "需要相机权限才能拍照", Toast.LENGTH_SHORT).show()
            }
            pendingPermissionAction = null
        }
    }

    private fun openCamera() {
        val photoFile = File(cacheDir, "camera_${System.currentTimeMillis()}.jpg")
        cameraImageUri = FileProvider.getUriForFile(
            this,
            "${packageName}.fileprovider",
            photoFile
        )
        cameraLauncher.launch(cameraImageUri)
    }

    private fun openAlbum() {
        albumLauncher.launch("image/*")
    }

    private fun loadImageFromUri(uri: Uri) {
        lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { inputStream ->
                        BitmapFactory.decodeStream(inputStream)
                    }
                }

                if (bitmap != null) {
                    originalBitmap = bitmap
                    showPreview()
                    processImage(bitmap)
                } else {
                    Toast.makeText(this@ImageProcessActivity, "无法加载图片", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this@ImageProcessActivity, "加载图片失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showPreview() {
        binding.emptyView.visibility = View.GONE
        binding.cardPreview.visibility = View.VISIBLE
        binding.ivOriginal.setImageBitmap(originalBitmap)
        binding.llProcessing.visibility = View.VISIBLE
        binding.ivResult.setImageDrawable(null)
        binding.btnSave.visibility = View.GONE
        binding.btnReselect.visibility = View.GONE
    }

    private fun processImage(bitmap: Bitmap) {
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    when (processType) {
                        TYPE_REMOVE_WATERMARK -> cloudScanService.removeWatermarkWithRetry(bitmap)
                        TYPE_REMOVE_HANDWRITING -> cloudScanService.removeHandwritingWithRetry(bitmap)
                        else -> cloudScanService.removeWatermarkWithRetry(bitmap)
                    }
                }

                if (result.isSuccess) {
                    resultBitmap = result.getOrNull()
                    binding.llProcessing.visibility = View.GONE
                    binding.ivResult.setImageBitmap(resultBitmap)
                    binding.btnSave.visibility = View.VISIBLE
                    binding.btnReselect.visibility = View.VISIBLE
                } else {
                    binding.llProcessing.visibility = View.GONE
                    Toast.makeText(
                        this@ImageProcessActivity,
                        "处理失败: ${result.exceptionOrNull()?.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                    binding.btnReselect.visibility = View.VISIBLE
                }
            } catch (e: Exception) {
                binding.llProcessing.visibility = View.GONE
                Toast.makeText(this@ImageProcessActivity, "处理失败: ${e.message}", Toast.LENGTH_SHORT).show()
                binding.btnReselect.visibility = View.VISIBLE
            }
        }
    }

    private fun saveImage(bitmap: Bitmap) {
        lifecycleScope.launch {
            try {
                showLoading("正在保存...")

                val saved = withContext(Dispatchers.IO) {
                    saveToGallery(bitmap)
                }

                hideLoading()

                if (saved) {
                    Toast.makeText(this@ImageProcessActivity, "图片已保存到相册", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@ImageProcessActivity, "保存失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@ImageProcessActivity, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveToGallery(bitmap: Bitmap): Boolean {
        val filename = when (processType) {
            TYPE_REMOVE_WATERMARK -> "watermark_removed_${System.currentTimeMillis()}.jpg"
            TYPE_REMOVE_HANDWRITING -> "handwriting_removed_${System.currentTimeMillis()}.jpg"
            else -> "processed_${System.currentTimeMillis()}.jpg"
        }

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

    private fun resetState() {
        originalBitmap?.recycle()
        resultBitmap?.recycle()
        originalBitmap = null
        resultBitmap = null

        binding.emptyView.visibility = View.VISIBLE
        binding.cardPreview.visibility = View.GONE
        binding.btnSave.visibility = View.GONE
        binding.btnReselect.visibility = View.GONE
        binding.llProcessing.visibility = View.GONE
        binding.ivOriginal.setImageDrawable(null)
        binding.ivResult.setImageDrawable(null)
    }

    private fun showLoading(text: String) {
        binding.loadingContainer.visibility = View.VISIBLE
        binding.tvLoadingText.text = text
        Glide.with(this)
            .asGif()
            .load(R.drawable.loading)
            .into(binding.loadingGif)
    }

    private fun hideLoading() {
        binding.loadingContainer.visibility = View.GONE
    }

    override fun onDestroy() {
        super.onDestroy()
        originalBitmap?.recycle()
        resultBitmap?.recycle()
    }
}
