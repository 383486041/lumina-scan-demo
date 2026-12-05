package com.example.lumiscan.ui.activity

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.Drawable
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
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.manager.WatermarkImageCache
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.databinding.ActivityWatermarkResultBinding
import com.example.lumiscan.ui.dialog.ExportBottomSheetDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * 去水印文档预览Activity
 * 用于从文档列表进入查看已保存的去水印文档
 */
class WatermarkPreviewActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_DOCUMENT_ID = "extra_document_id"
        private const val EXTRA_TITLE = "extra_title"

        fun start(context: Context, documentId: String, title: String) {
            val intent = Intent(context, WatermarkPreviewActivity::class.java).apply {
                putExtra(EXTRA_DOCUMENT_ID, documentId)
                putExtra(EXTRA_TITLE, title)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityWatermarkResultBinding
    private val ossManager by lazy { OSSManager.getInstance(this) }
    private val pageDao by lazy { AppDatabase.getDatabase(this).pageDao() }
    private val documentApi by lazy { com.example.lumiscan.data.remote.RetrofitClient.getInstance().documentApi }
    private val imageCache by lazy { WatermarkImageCache.getInstance(this) }

    private var documentId: String = ""
    private var currentBitmap: Bitmap? = null
    private var currentImagePath: String? = null
    private var isGlideBitmap: Boolean = false  // 标记 Bitmap 是否由 Glide 加载

    // 用于切换原图/处理后图片
    private var originalImageUrl: String? = null
    private var processedImageUrl: String? = null
    private var isShowingOriginal: Boolean = false  // 当前是否显示原图

    // 图片缓存（避免切换时重复加载）
    private var cachedOriginalBitmap: Bitmap? = null
    private var cachedProcessedBitmap: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityWatermarkResultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupStatusBar()

        documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID) ?: ""
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "去水印"

        if (documentId.isEmpty()) {
            Toast.makeText(this, "无效的文档ID", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // 设置标题
        binding.tvTitle.text = title

        setupClickListeners()
        loadDocument()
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
     * 切换显示原图或处理后的图片（带动画效果）
     */
    private fun toggleImageView() {
        if (originalImageUrl.isNullOrEmpty() || processedImageUrl.isNullOrEmpty()) {
            Toast.makeText(this, "原图不可用", Toast.LENGTH_SHORT).show()
            return
        }

        isShowingOriginal = !isShowingOriginal

        // 图标切换动画
        binding.ivToggleIcon.animate()
            .alpha(0f)
            .scaleX(0.8f)
            .scaleY(0.8f)
            .setDuration(100)
            .withEndAction {
                if (isShowingOriginal) {
                    // 显示原图
                    binding.ivToggleIcon.setImageResource(R.drawable.remark_removal_off)
                    binding.tvToggleText.text = "查看效果"
                    showImageWithCache(isOriginal = true)
                } else {
                    // 显示去水印后的图片
                    binding.ivToggleIcon.setImageResource(R.drawable.remark_removal_on)
                    binding.tvToggleText.text = "查看原图"
                    showImageWithCache(isOriginal = false)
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
    }

    /**
     * 使用缓存显示图片，如果没有缓存则从网络加载
     */
    private fun showImageWithCache(isOriginal: Boolean) {
        val url = if (isOriginal) originalImageUrl else processedImageUrl

        if (url.isNullOrEmpty()) return

        // 先检查内存缓存
        val memoryCache = if (isOriginal) cachedOriginalBitmap else cachedProcessedBitmap
        if (memoryCache != null) {
            currentBitmap = memoryCache
            binding.ivPreview.setImageBitmap(memoryCache)
            return
        }

        // 再检查持久化缓存
        lifecycleScope.launch {
            val diskCache = imageCache.get(url)
            if (diskCache != null) {
                // 使用持久化缓存
                currentBitmap = diskCache
                binding.ivPreview.setImageBitmap(diskCache)
                // 同步到内存缓存
                if (isOriginal) {
                    cachedOriginalBitmap = diskCache
                } else {
                    cachedProcessedBitmap = diskCache
                }
            } else {
                // 从网络加载
                loadImageFromUrl(url, cacheAs = if (isOriginal) CacheType.ORIGINAL else CacheType.PROCESSED)
            }
        }
    }

    private enum class CacheType {
        ORIGINAL, PROCESSED, NONE
    }

    /**
     * 显示切换按钮（当同时有原图和处理后图片时）
     */
    private fun showToggleButton() {
        if (!originalImageUrl.isNullOrEmpty() && !processedImageUrl.isNullOrEmpty()
            && originalImageUrl != processedImageUrl) {
            binding.btnToggleImage.visibility = View.VISIBLE
            // 默认显示去水印后的图片
            binding.ivToggleIcon.setImageResource(R.drawable.remark_removal_on)
            binding.tvToggleText.text = "查看原图"
        }
    }

    private fun loadDocument() {
        lifecycleScope.launch {
            try {
                showLoading("正在加载...")

                android.util.Log.d("WatermarkPreview", "📄 开始加载文档: documentId=$documentId")

                val documentDao = AppDatabase.getDatabase(this@WatermarkPreviewActivity).documentDao()

                // 1. 先尝试直接通过 ID 获取文档（无论是本地ID还是cloudId形式的ID）
                var document = withContext(Dispatchers.IO) {
                    documentDao.getDocumentById(documentId)
                }
                android.util.Log.d("WatermarkPreview", "📄 通过 documentId 查询文档: ${document?.id}, cloudId=${document?.cloudId}")

                // 2. 如果没找到，尝试把 documentId 当作旧的 cloudId 查询（文档可能被更新过cloudId）
                if (document == null) {
                    val cloudIdLong = documentId.toLongOrNull()
                    if (cloudIdLong != null) {
                        document = withContext(Dispatchers.IO) {
                            documentDao.getDocumentByCloudId(cloudIdLong)
                        }
                        android.util.Log.d("WatermarkPreview", "📄 通过旧 cloudId 查询文档: ${document?.id}, cloudId=${document?.cloudId}")
                    }
                }

                // 3. 获取页面数据
                val localDocId = document?.id ?: documentId
                var pages = withContext(Dispatchers.IO) {
                    pageDao.getPagesByDocumentOnce(localDocId)
                }
                android.util.Log.d("WatermarkPreview", "📄 查询到 ${pages.size} 个页面, localDocId=$localDocId")

                pages.forEach { page ->
                    android.util.Log.d("WatermarkPreview", "   - pageId=${page.id}, imagePath=${page.imagePath}, ossUrl=${page.ossUrl}")
                }

                if (pages.isEmpty()) {
                    // 4. 尝试从云端 API 获取页面数据
                    // 关键修复：使用文档的最新 cloudId，而不是传入的 documentId
                    val cloudId = document?.cloudId
                    if (cloudId != null) {
                        android.util.Log.d("WatermarkPreview", "📄 本地无页面，尝试从云端获取: cloudId=$cloudId (来自document.cloudId)")
                        val cloudPages = withContext(Dispatchers.IO) {
                            fetchPagesFromCloud(cloudId)
                        }
                        if (cloudPages.isNotEmpty()) {
                            val cloudPage = cloudPages.first()
                            android.util.Log.d("WatermarkPreview", "📄 从云端获取到页面: url=${cloudPage.imagePath}")
                            // 首次加载处理后的图片，并缓存
                            loadImageFromUrl(cloudPage.imagePath, cacheAs = CacheType.PROCESSED)
                            // 显示切换按钮（如果同时有原图和处理后图片）
                            showToggleButton()
                            return@launch
                        }
                    } else {
                        android.util.Log.d("WatermarkPreview", "📄 document 为空或 cloudId 为空，无法从云端获取")
                    }

                    // 5. 尝试从文档获取 thumbnailUrl 作为备用
                    android.util.Log.d("WatermarkPreview", "📄 文档信息: id=${document?.id}, thumbnailUrl=${document?.thumbnailUrl}")

                    if (document?.thumbnailUrl != null && document.thumbnailUrl!!.isNotEmpty()) {
                        // 使用文档的 thumbnailUrl（去水印后应该是处理后的图片 URL）
                        android.util.Log.d("WatermarkPreview", "📄 使用文档 thumbnailUrl 加载图片")
                        loadImageFromUrl(document.thumbnailUrl!!)
                        return@launch
                    }

                    hideLoading()
                    Toast.makeText(this@WatermarkPreviewActivity, "文档为空", Toast.LENGTH_SHORT).show()
                    finish()
                    return@launch
                }

                val page = pages.first()
                // 优先使用 ossUrl（云端 URL），其次使用 imagePath
                val imagePath = page.ossUrl?.takeIf { it.isNotBlank() } ?: page.imagePath

                android.util.Log.d("WatermarkPreview", "📄 使用图片路径: $imagePath")

                // 判断是本地路径还是远程URL
                if (imagePath.startsWith("http")) {
                    // 远程URL，需要签名后加载
                    val signedUrl = withContext(Dispatchers.IO) {
                        try {
                            ossManager.generateSignedUrlWithAutoRefresh(imagePath)
                        } catch (e: Exception) {
                            imagePath
                        }
                    }
                    loadImageFromUrl(signedUrl)
                } else {
                    // 本地路径
                    currentImagePath = imagePath
                    loadImageFromFile(imagePath)
                }
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@WatermarkPreviewActivity, "加载失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 从云端 API 获取页面数据
     */
    private suspend fun fetchPagesFromCloud(cloudId: Long): List<com.example.lumiscan.domain.model.Page> {
        return try {
            val token = com.example.lumiscan.data.local.SessionManager.token(this) ?: return emptyList()
            val authHeader = "Bearer $token"

            val response = documentApi.getDocumentPages(authHeader, cloudId.toString())
            if (response.isSuccessful && response.body()?.data != null) {
                val pagesDto = response.body()?.data?.data ?: emptyList()
                android.util.Log.d("WatermarkPreview", "📄 云端返回 ${pagesDto.size} 个页面")

                // 保存第一个页面的原图和处理后图片 URL（用于切换显示）
                if (pagesDto.isNotEmpty()) {
                    val firstPage = pagesDto.first()
                    originalImageUrl = firstPage.originalImage
                    processedImageUrl = firstPage.processedImage ?: firstPage.imageUrl
                    android.util.Log.d("WatermarkPreview", "📄 原图URL: $originalImageUrl, 处理后URL: $processedImageUrl")
                }

                pagesDto.map { dto ->
                    // 优先使用处理后的图片，其次使用原始图片
                    val imagePath = dto.processedImage ?: dto.imageUrl
                    com.example.lumiscan.domain.model.Page(
                        id = dto.id.toString(),
                        documentId = cloudId.toString(),
                        imagePath = imagePath,
                        thumbPath = dto.thumbnailUrl,
                        order = dto.order
                    )
                }
            } else {
                android.util.Log.e("WatermarkPreview", "📄 获取云端页面失败: ${response.code()}")
                emptyList()
            }
        } catch (e: Exception) {
            android.util.Log.e("WatermarkPreview", "📄 获取云端页面异常: ${e.message}")
            emptyList()
        }
    }

    private fun loadImageFromFile(path: String) {
        lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(path)
                }

                hideLoading()

                if (bitmap != null) {
                    currentBitmap = bitmap
                    isGlideBitmap = false  // 从文件加载，可以手动回收
                    binding.ivPreview.setImageBitmap(bitmap)
                } else {
                    Toast.makeText(this@WatermarkPreviewActivity, "无法加载图片", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@WatermarkPreviewActivity, "加载失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadImageFromUrl(url: String, retryCount: Int = 0, cacheAs: CacheType = CacheType.NONE) {
        showLoading("正在加载图片...")

        lifecycleScope.launch {
            try {
                // 对 OSS URL 进行签名
                val signedUrl = if (url.contains("aliyuncs.com")) {
                    withContext(Dispatchers.IO) {
                        try {
                            ossManager.generateSignedUrlWithAutoRefresh(url)
                        } catch (e: Exception) {
                            android.util.Log.e("WatermarkPreview", "签名URL失败: ${e.message}")
                            url
                        }
                    }
                } else {
                    url
                }

                android.util.Log.d("WatermarkPreview", "📄 加载签名后的URL: $signedUrl (retry: $retryCount, cacheAs: $cacheAs)")

                Glide.with(this@WatermarkPreviewActivity)
                    .asBitmap()
                    .load(signedUrl)
                    .timeout(30000)  // 设置30秒超时
                    .into(object : CustomTarget<Bitmap>() {
                        override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                            hideLoading()
                            currentBitmap = resource
                            isGlideBitmap = true  // Glide 管理的 Bitmap，不应手动回收
                            binding.ivPreview.setImageBitmap(resource)

                            // 内存缓存
                            when (cacheAs) {
                                CacheType.ORIGINAL -> cachedOriginalBitmap = resource
                                CacheType.PROCESSED -> cachedProcessedBitmap = resource
                                CacheType.NONE -> {}
                            }

                            // 持久化缓存（异步保存到磁盘）
                            if (cacheAs != CacheType.NONE) {
                                lifecycleScope.launch {
                                    imageCache.put(url, resource)
                                }
                            }
                        }

                        override fun onLoadCleared(placeholder: Drawable?) {}

                        override fun onLoadFailed(errorDrawable: Drawable?) {
                            android.util.Log.e("WatermarkPreview", "加载图片失败 (retry: $retryCount)")
                            // 最多重试2次
                            if (retryCount < 2) {
                                android.util.Log.d("WatermarkPreview", "正在重试...")
                                loadImageFromUrl(url, retryCount + 1, cacheAs)
                            } else {
                                hideLoading()
                                Toast.makeText(this@WatermarkPreviewActivity, "图片加载失败，请检查网络后重试", Toast.LENGTH_SHORT).show()
                            }
                        }
                    })
            } catch (e: Exception) {
                hideLoading()
                Toast.makeText(this@WatermarkPreviewActivity, "加载图片失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 跳转到文档导出分享页面
     * 将去水印文档当作图片类型文档处理
     */
    private fun navigateToExport() {
        // 获取要导出的图片路径：优先使用处理后的URL，其次使用当前图片路径
        val exportImagePath = processedImageUrl?.takeIf { it.isNotBlank() }
            ?: currentImagePath
            ?: return Toast.makeText(this, "图片路径无效", Toast.LENGTH_SHORT).run { show() }

        val title = binding.tvTitle.text?.toString() ?: "去水印图片"

        val intent = DocumentExportActivity.createIntent(
            context = this,
            id = documentId,  // 去水印文档有文档ID
            title = title,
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

    private fun saveToAlbum(bitmap: Bitmap) {
        lifecycleScope.launch {
            try {
                showOverlayLoading("正在保存...")

                val saved = withContext(Dispatchers.IO) {
                    saveToGallery(bitmap)
                }

                hideOverlayLoading()

                if (saved) {
                    Toast.makeText(this@WatermarkPreviewActivity, "已保存到相册", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@WatermarkPreviewActivity, "保存失败", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                hideOverlayLoading()
                Toast.makeText(this@WatermarkPreviewActivity, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun saveToGallery(bitmap: Bitmap): Boolean {
        val filename = "watermark_${System.currentTimeMillis()}.jpg"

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
                    val cacheDir = File(cacheDir, "share")
                    if (!cacheDir.exists()) cacheDir.mkdirs()

                    val file = File(cacheDir, "share_${System.currentTimeMillis()}.jpg")
                    FileOutputStream(file).use { outputStream ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
                    }

                    androidx.core.content.FileProvider.getUriForFile(
                        this@WatermarkPreviewActivity,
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
                Toast.makeText(this@WatermarkPreviewActivity, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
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
        // 只回收非 Glide 管理的 Bitmap，避免 "Cannot pool recycled bitmap" 异常
        if (!isGlideBitmap) {
            currentBitmap?.recycle()
        }
        currentBitmap = null
        // 清理缓存（Glide 管理的不需要手动回收）
        cachedOriginalBitmap = null
        cachedProcessedBitmap = null
    }
}
