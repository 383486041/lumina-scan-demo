package com.example.lumiscan.ui.activity.idphoto

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.google.gson.Gson
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.util.BitmapUtil
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.remote.dto.IdPhoto
import com.example.lumiscan.util.OssImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

class IdPhotoCompressActivity : AppCompatActivity() {

    private lateinit var ivPreview: ImageView
    private lateinit var tvCurrentSize: TextView
    private lateinit var tvCurrentInfo: TextView
    private lateinit var etMinKb: EditText
    private lateinit var etMaxKb: EditText
    private lateinit var loadingOverlay: FrameLayout
    private lateinit var tvLoadingMessage: TextView

    private var idPhotoId: Int = -1
    private var idPhoto: IdPhoto? = null
    private var previewUrl: String? = null
    private var cachedBitmap: Bitmap? = null
    private var originalSizeKb: Float = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_id_photo_compress)

        val bgColor = Color.parseColor("#F7F7F7")
        window.statusBarColor = bgColor
        window.navigationBarColor = bgColor
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        idPhotoId = intent.getIntExtra("ID_PHOTO_ID", -1)
        idPhoto = intent.getStringExtra("ID_PHOTO_JSON")?.let {
            runCatching { Gson().fromJson(it, IdPhoto::class.java) }.getOrNull()
        }
        previewUrl = resolvePreviewUrl(idPhoto)

        initViews()
        setupListeners()
        bindPreview()
        loadSourceImage()
    }

    private fun initViews() {
        ivPreview = findViewById(R.id.iv_preview)
        tvCurrentSize = findViewById(R.id.tv_current_size)
        tvCurrentInfo = findViewById(R.id.tv_current_info)
        etMinKb = findViewById(R.id.et_min_kb)
        etMaxKb = findViewById(R.id.et_max_kb)
        loadingOverlay = findViewById(R.id.loading_overlay)
        tvLoadingMessage = findViewById(R.id.tv_loading_message)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_reselect).setOnClickListener {
            val intent = Intent(this, IdPhotoGalleryActivity::class.java)
            intent.putExtra("EDIT_ACTION", "compress")
            startActivity(intent)
            finish()
        }
        findViewById<View>(R.id.btn_export).setOnClickListener {
            compressLocally()
        }
    }

    private fun bindPreview() {
        if (previewUrl.isNullOrBlank()) return
        OssImageLoader.load(
            context = this,
            imageUrl = previewUrl!!,
            imageView = ivPreview,
            placeholder = R.drawable.bg_gray_rounded
        )
    }

    /**
     * 通过签名URL下载源图，获取原始大小并缓存Bitmap
     */
    private fun loadSourceImage() {
        val url = previewUrl
        if (url.isNullOrBlank()) return

        val spec = idPhoto?.spec
        val sizeText = if (spec != null) {
            "${spec.widthMm.toInt()}x${spec.heightMm.toInt()}mm"
        } else {
            "--"
        }

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // 先获取签名URL
                    val ossManager = OSSManager.getInstance(this@IdPhotoCompressActivity)
                    val downloadUrl = if (ossManager.isPrivateOssUrl(url)) {
                        ossManager.generateSignedUrlWithAutoRefresh(url)
                    } else url

                    // 下载原始bytes计算文件大小
                    val bytes = URL(downloadUrl).openStream().use { it.readBytes() }
                    val sizeKb = bytes.size / 1024f

                    // 解码为Bitmap用于后续压缩
                    val bitmap = BitmapUtil.decodeFromBytes(bytes)
                    Pair(sizeKb, bitmap)
                }.getOrNull()
            }

            if (result != null) {
                originalSizeKb = result.first
                cachedBitmap = result.second
                tvCurrentSize.text = "当前文件大小"
                tvCurrentInfo.text = "$sizeText   |   ${String.format("%.1fkb", originalSizeKb)}"
            } else {
                tvCurrentSize.text = "当前文件大小"
                tvCurrentInfo.text = "$sizeText   |   --"
            }
        }
    }

    private fun compressLocally() {
        val minKb = etMinKb.text.toString().trim().toIntOrNull()
        val maxKb = etMaxKb.text.toString().trim().toIntOrNull()

        if (minKb == null && maxKb == null) {
            Toast.makeText(this, "请至少输入一个目标文件大小", Toast.LENGTH_SHORT).show()
            return
        }
        if ((minKb != null && minKb <= 0) || (maxKb != null && maxKb <= 0)) {
            Toast.makeText(this, "文件大小需大于0", Toast.LENGTH_SHORT).show()
            return
        }
        if (minKb != null && maxKb != null && minKb > maxKb) {
            Toast.makeText(this, "最小值不能大于最大值", Toast.LENGTH_SHORT).show()
            return
        }

        val bitmap = cachedBitmap
        if (bitmap == null) {
            Toast.makeText(this, "图片加载中，请稍候再试", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            showLoading("正在压缩...")
            val outputFile = withContext(Dispatchers.IO) {
                val file = File(
                    FileUtil.getExportDir(this@IdPhotoCompressActivity),
                    "ID_Photo_Compress_${System.currentTimeMillis()}.jpg"
                )
                val success = BitmapUtil.compressToKbRange(bitmap, file, minKb, maxKb)
                if (success && file.exists()) file else null
            }
            hideLoading()

            if (outputFile == null) {
                Toast.makeText(this@IdPhotoCompressActivity, "压缩失败，无法达到目标大小范围", Toast.LENGTH_SHORT).show()
                return@launch
            }

            val intent = Intent(this@IdPhotoCompressActivity, IdPhotoCompressResultActivity::class.java)
            intent.putExtra("COMPRESSED_FILE_PATH", outputFile.absolutePath)
            intent.putExtra("ORIGINAL_SIZE_KB", originalSizeKb)
            intent.putExtra("COMPRESSED_SIZE_KB", outputFile.length() / 1024f)
            intent.putExtra("ID_PHOTO_ID", idPhotoId)
            intent.putExtra("ID_PHOTO_JSON", Gson().toJson(idPhoto))
            startActivity(intent)
        }
    }

    private fun showLoading(message: String) {
        tvLoadingMessage.text = message
        loadingOverlay.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        loadingOverlay.visibility = View.GONE
    }

    private fun resolvePreviewUrl(photo: IdPhoto?): String? {
        if (photo == null) return null
        return when {
            !photo.clothesUrl.isNullOrBlank() -> photo.clothesUrl
            !photo.processedUrl.isNullOrBlank() -> photo.processedUrl
            !photo.mattingUrl.isNullOrBlank() -> photo.mattingUrl
            !photo.exportUrls?.standard.isNullOrBlank() -> photo.exportUrls?.standard
            else -> photo.originalUrl
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // 不回收cachedBitmap，因为压缩可能仍在进行
    }
}
