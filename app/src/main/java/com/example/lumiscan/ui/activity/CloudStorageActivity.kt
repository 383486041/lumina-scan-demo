package com.example.lumiscan.ui.activity

import android.os.Bundle
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.ResourceManager
import com.example.lumiscan.core.manager.WatermarkImageCache
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.log10
import kotlin.math.pow

/**
 * 存储管理页面
 * 统计本地文档大小
 * 非会员：最大存储上限10GB
 * 会员：最大存储上限100GB
 */
class CloudStorageActivity : AppCompatActivity() {

    // UI组件
    private lateinit var ivBack: ImageView
    private lateinit var pbStorageProgress: ProgressBar
    private lateinit var tvUsedPercent: TextView
    private lateinit var tvUsedStorage: TextView
    private lateinit var tvTotalStorage: TextView
    private lateinit var tvAvailableStorage: TextView
    private lateinit var tvDocumentSize: TextView
    private lateinit var tvDocumentCount: TextView
    private lateinit var tvImageSize: TextView
    private lateinit var tvImageCount: TextView
    private lateinit var tvCacheSize: TextView
    private lateinit var btnClearCache: TextView

    // 分类项
    private lateinit var llDocumentFiles: LinearLayout
    private lateinit var llImageCache: LinearLayout
    private lateinit var llTempCache: LinearLayout

    // 文档仓库
    private lateinit var recentDocumentStore: RecentDocumentStore

    // 资源管理器
    private val resourceManager by lazy { ResourceManager.getInstance(this) }
    // 去水印图片缓存
    private val watermarkImageCache by lazy { WatermarkImageCache.getInstance(this) }

    // 非会员存储上限10GB（字节）
    private val normalStorageLimit: Long = 10L * 1024 * 1024 * 1024
    // 会员存储上限100GB（字节）
    private val vipStorageLimit: Long = 100L * 1024 * 1024 * 1024

    // 当前用户的存储上限
    private val totalStorage: Long
        get() = if (SessionManager.isVip(this)) vipStorageLimit else normalStorageLimit

    // 存储统计数据
    private var documentSize: Long = 0L
    private var documentCount: Int = 0
    private var imageSize: Long = 0L
    private var imageCount: Int = 0
    private var cacheSize: Long = 0L
    // 持久化缓存（OCR文本缓存 + 图片缓存）- 计入文档大小
    private var persistentCacheSize: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_cloud_storage)

        recentDocumentStore = RecentDocumentStore.getInstance(this)

        initViews()
        setupListeners()
        loadStorageData()
        observeDocuments()
    }

    /**
     * 初始化UI组件
     */
    private fun initViews() {
        ivBack = findViewById(R.id.ivBack)
        pbStorageProgress = findViewById(R.id.pbStorageProgress)
        tvUsedPercent = findViewById(R.id.tvUsedPercent)
        tvUsedStorage = findViewById(R.id.tvUsedStorage)
        tvTotalStorage = findViewById(R.id.tvTotalStorage)
        tvAvailableStorage = findViewById(R.id.tvAvailableStorage)
        tvDocumentSize = findViewById(R.id.tvDocumentSize)
        tvDocumentCount = findViewById(R.id.tvDocumentCount)
        tvImageSize = findViewById(R.id.tvImageSize)
        tvImageCount = findViewById(R.id.tvImageCount)
        tvCacheSize = findViewById(R.id.tvCacheSize)
        btnClearCache = findViewById(R.id.btnClearCache)

        llDocumentFiles = findViewById(R.id.llDocumentFiles)
        llImageCache = findViewById(R.id.llImageCache)
        llTempCache = findViewById(R.id.llTempCache)
    }

    /**
     * 设置点击监听
     */
    private fun setupListeners() {
        // 返回按钮
        ivBack.setOnClickListener { finish() }

        // 文档文件点击 - 跳转到文档管理界面
        llDocumentFiles.setOnClickListener {
            DocumentManagementActivity.start(this)
        }

        // 图片缓存点击
        llImageCache.setOnClickListener {
            showClearImageCacheDialog()
        }

        // 临时缓存点击
        llTempCache.setOnClickListener {
            showClearCacheDialog()
        }

        // 清理缓存按钮
        btnClearCache.setOnClickListener {
            showClearCacheDialog()
        }
    }

    /**
     * 显示清理缓存确认对话框
     */
    private fun showClearCacheDialog() {
        if (cacheSize <= 0) {
            showToast("暂无可清理的缓存")
            return
        }

        ConfirmDialogs.showConfirm(
            context = this,
            title = "清理缓存",
            message = "确定要清理 ${formatSize(cacheSize)} 的临时缓存吗？",
            positiveText = "清理",
            negativeText = getString(R.string.common_cancel)
        ) {
            clearCache()
        }
    }

    /**
     * 清理缓存
     */
    private fun clearCache() {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    // 清理临时目录
                    val tempDir = FileUtil.getTempDir(this@CloudStorageActivity)
                    FileUtil.deleteRecursively(tempDir)
                    tempDir.mkdirs()

                    // 清理上传目录
                    val uploadDir = FileUtil.getUploadDir(this@CloudStorageActivity)
                    FileUtil.deleteRecursively(uploadDir)
                    uploadDir.mkdirs()

                    // 清理系统缓存目录
                    cacheDir.listFiles()?.forEach { file ->
                        if (file.isDirectory) {
                            FileUtil.deleteRecursively(file)
                        } else {
                            file.delete()
                        }
                    }
                }

                showToast("缓存清理完成")
                // 重新加载数据
                loadStorageData()
            } catch (e: Exception) {
                e.printStackTrace()
                showToast("清理缓存失败")
            }
        }
    }

    /**
     * 加载存储数据
     */
    private fun loadStorageData() {
        // 刷新文档列表以获取最新数据（文档大小和数量由 observeDocuments() 计算）
        recentDocumentStore.refreshAsync()

        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val documentsDir = FileUtil.getDocumentsDir(this@CloudStorageActivity)

                    // 计算图片缓存（包括页面图片和缩略图）
                    var imgSize = 0L
                    var imgCount = 0
                    documentsDir.listFiles()?.forEach { docDir ->
                        if (docDir.isDirectory) {
                            val pagesDir = File(docDir, "pages")
                            val thumbsDir = File(docDir, "thumbs")
                            if (pagesDir.exists()) {
                                val stats = calculateImageStats(pagesDir)
                                imgSize += stats.first
                                imgCount += stats.second
                            }
                            if (thumbsDir.exists()) {
                                val stats = calculateImageStats(thumbsDir)
                                imgSize += stats.first
                                imgCount += stats.second
                            }
                        }
                    }

                    // 加上 ResourceManager 管理的图片缓存
                    val resourceStats = resourceManager.getImageCacheStats()
                    imgSize += resourceStats.first
                    imgCount += resourceStats.second

                    // 加上 PDF/Word/Excel 预览缓存
                    val pdfCacheDir = File(cacheDir, "pdf_cache")
                    val wordCacheDir = File(cacheDir, "word_cache")
                    val excelCacheDir = File(cacheDir, "excel_cache")
                    imgSize += calculateDirSize(pdfCacheDir)
                    imgSize += calculateDirSize(wordCacheDir)
                    imgSize += calculateDirSize(excelCacheDir)
                    imgCount += countFiles(pdfCacheDir) + countFiles(wordCacheDir) + countFiles(excelCacheDir)

                    // 加上去水印图片缓存
                    imgSize += watermarkImageCache.getCacheSize()
                    imgCount += watermarkImageCache.getCacheCount()

                    imageSize = imgSize
                    imageCount = imgCount

                    // 计算持久化缓存大小（OCR文本缓存 + 图片缓存）
                    // 这些缓存是文档的重要组成部分，计入文档大小
                    var persistentSize = 0L

                    // OCR文本缓存: documents/ocr_cache/
                    val ocrCacheDir = File(documentsDir, "ocr_cache")
                    if (ocrCacheDir.exists()) {
                        persistentSize += calculateDirSize(ocrCacheDir)
                    }

                    // 图片持久化缓存: files/documents/image_cache/
                    val imageCacheDir = File(filesDir, "documents/image_cache")
                    if (imageCacheDir.exists()) {
                        persistentSize += calculateDirSize(imageCacheDir)
                    }

                    persistentCacheSize = persistentSize

                    // 计算临时缓存大小（不包括预览缓存目录）
                    val tempDir = FileUtil.getTempDir(this@CloudStorageActivity)
                    val uploadDir = FileUtil.getUploadDir(this@CloudStorageActivity)
                    var tempCacheSize = calculateDirSize(tempDir) + calculateDirSize(uploadDir)

                    // 统计 cacheDir 下的文件，但排除预览缓存目录
                    cacheDir.listFiles()?.forEach { file ->
                        if (file.name !in listOf("pdf_cache", "word_cache", "excel_cache")) {
                            tempCacheSize += if (file.isDirectory) calculateDirSize(file) else file.length()
                        }
                    }
                    cacheSize = tempCacheSize
                }

                // 更新UI
                updateStorageUI()

            } catch (e: Exception) {
                e.printStackTrace()
                showToast("加载存储数据失败")
            }
        }
    }

    /**
     * 观察文档列表变化，计算文档总大小
     */
    private fun observeDocuments() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                recentDocumentStore.documents.collectLatest { documents ->
                    // 计算所有文档的fileSize总和
                    documentSize = documents.sumOf { it.fileSize }
                    documentCount = documents.size
                    // 更新UI
                    updateStorageUI()
                }
            }
        }
    }

    /**
     * 计算目录统计信息（大小和文件/文件夹数量）
     */
    private fun calculateDirStats(dir: File): Pair<Long, Int> {
        var totalSize = 0L
        var count = 0

        if (!dir.exists()) return Pair(0L, 0)

        dir.listFiles()?.forEach { file ->
            if (file.isDirectory) {
                count++ // 每个子目录算一个文档
                totalSize += calculateDirSize(file)
            } else {
                totalSize += file.length()
            }
        }

        return Pair(totalSize, count)
    }

    /**
     * 计算图片文件统计
     */
    private fun calculateImageStats(dir: File): Pair<Long, Int> {
        var totalSize = 0L
        var count = 0

        if (!dir.exists()) return Pair(0L, 0)

        dir.listFiles()?.forEach { file ->
            if (file.isFile && isImageFile(file.name)) {
                totalSize += file.length()
                count++
            }
        }

        return Pair(totalSize, count)
    }

    /**
     * 判断是否为图片文件
     */
    private fun isImageFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in listOf("jpg", "jpeg", "png", "gif", "bmp", "webp")
    }

    /**
     * 计算目录大小
     */
    private fun calculateDirSize(dir: File): Long {
        if (!dir.exists()) return 0L

        var size = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                size += file.length()
            }
        }
        return size
    }

    /**
     * 计算目录内文件数量
     */
    private fun countFiles(dir: File): Int {
        if (!dir.exists()) return 0
        return dir.listFiles()?.count { it.isFile } ?: 0
    }

    /**
     * 显示清理图片缓存确认对话框
     */
    private fun showClearImageCacheDialog() {
        if (imageSize <= 0) {
            showToast("暂无可清理的图片缓存")
            return
        }

        ConfirmDialogs.showConfirm(
            context = this,
            title = "清理图片缓存",
            message = "确定要清理 ${formatSize(imageSize)} 的图片缓存吗？\n\n清理后，预览图片和文档会重新从云端下载。",
            positiveText = "清理",
            negativeText = getString(R.string.common_cancel)
        ) {
            clearImageCache()
        }
    }

    /**
     * 清理图片缓存
     * 包括：
     * 1. ResourceManager 管理的图片和缩略图
     * 2. PDF/Word/Excel 预览缓存
     * 3. 文档目录下的 pages 和 thumbs
     * 4. 去水印图片缓存
     */
    private fun clearImageCache() {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    // 1. 清理 ResourceManager 管理的图片缓存
                    resourceManager.clearAllImageCache()

                    // 2. 清理 PDF/Word/Excel 预览缓存
                    val pdfCacheDir = File(cacheDir, "pdf_cache")
                    val wordCacheDir = File(cacheDir, "word_cache")
                    val excelCacheDir = File(cacheDir, "excel_cache")
                    FileUtil.deleteRecursively(pdfCacheDir)
                    FileUtil.deleteRecursively(wordCacheDir)
                    FileUtil.deleteRecursively(excelCacheDir)
                    pdfCacheDir.mkdirs()
                    wordCacheDir.mkdirs()
                    excelCacheDir.mkdirs()

                    // 3. 清理文档目录下的 pages 和 thumbs
                    val documentsDir = FileUtil.getDocumentsDir(this@CloudStorageActivity)
                    documentsDir.listFiles()?.forEach { docDir ->
                        if (docDir.isDirectory) {
                            val pagesDir = File(docDir, "pages")
                            val thumbsDir = File(docDir, "thumbs")
                            if (pagesDir.exists()) {
                                FileUtil.deleteRecursively(pagesDir)
                                pagesDir.mkdirs()
                            }
                            if (thumbsDir.exists()) {
                                FileUtil.deleteRecursively(thumbsDir)
                                thumbsDir.mkdirs()
                            }
                        }
                    }

                    // 4. 清理去水印图片缓存
                    watermarkImageCache.clearAll()
                }

                showToast("图片缓存清理完成")
                // 重新加载数据
                loadStorageData()
            } catch (e: Exception) {
                e.printStackTrace()
                showToast("清理图片缓存失败")
            }
        }
    }

    /**
     * 更新存储UI显示
     */
    private fun updateStorageUI() {
        // 文档总大小 = 文档本身大小 + 持久化缓存（OCR文本 + 图片缓存）
        val totalDocumentSize = documentSize + persistentCacheSize
        val usedStorage = totalDocumentSize + cacheSize

        // 更新进度条
        val progress = ((usedStorage.toDouble() / totalStorage.toDouble()) * 100).toInt()
            .coerceIn(0, 100)
        pbStorageProgress.progress = progress

        // 更新百分比显示
        tvUsedPercent.text = "${progress}%"

        // 更新存储容量文本
        tvUsedStorage.text = formatSize(usedStorage)
        tvTotalStorage.text = formatSize(totalStorage)
        tvAvailableStorage.text = formatSize((totalStorage - usedStorage).coerceAtLeast(0))

        // 更新文档统计（包含持久化缓存）
        tvDocumentSize.text = formatSize(totalDocumentSize)
        tvDocumentCount.text = "${documentCount} 个文档"

        // 更新图片统计
        tvImageSize.text = formatSize(imageSize)
        tvImageCount.text = "${imageCount} 张图片"

        // 更新缓存大小
        tvCacheSize.text = formatSize(cacheSize)

        // 更新按钮状态
        if (cacheSize > 0) {
            btnClearCache.text = "清理缓存 (${formatSize(cacheSize)})"
            btnClearCache.alpha = 1f
            btnClearCache.isEnabled = true
        } else {
            btnClearCache.text = "暂无可清理的缓存"
            btnClearCache.alpha = 0.5f
            btnClearCache.isEnabled = false
        }
    }

    /**
     * 格式化文件大小
     */
    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt()
            .coerceAtMost(units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return if (digitGroups == 0) {
            "${bytes.toInt()} ${units[0]}"
        } else {
            String.format("%.1f %s", value, units[digitGroups])
        }
    }

    /**
     * 显示Toast提示
     */
    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
