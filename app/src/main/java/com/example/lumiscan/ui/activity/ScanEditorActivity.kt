package com.example.lumiscan.ui.activity

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.example.lumiscan.R
import com.example.lumiscan.core.scan.FilterProcessor
import com.example.lumiscan.core.util.BitmapUtil
import com.example.lumiscan.data.repository.ScanRepository
import com.example.lumiscan.data.service.DocumentService
import com.example.lumiscan.data.service.PageLimitException
import com.example.lumiscan.databinding.ActivityScanEditorBinding
import com.example.lumiscan.domain.model.FilterMode
import com.example.lumiscan.ui.adapter.ScanPageAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * 扫描编辑页面
 */
class ScanEditorActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_IMAGE_PATHS = "image_paths"
        const val ACTION_DOCUMENT_SAVED = "com.example.lumiscan.DOCUMENT_SAVED"
        const val EXTRA_PREPROCESSED_IMAGE_PATHS = "preprocessed_image_paths"
        const val EXTRA_EXISTING_DOCUMENT_TITLE = "extra_existing_document_title"
        const val EXTRA_EXISTING_DOCUMENT_ID = "extra_existing_document_id"
        const val EXTRA_FOLDER_ID = "extra_folder_id"
        const val EXTRA_IMPORT_TITLE = "extra_import_title"
        const val RESULT_UPDATED_DOCUMENT_ID = "result_updated_document_id"
    }

    private lateinit var binding: ActivityScanEditorBinding
    private lateinit var filterProcessor: FilterProcessor
    private lateinit var scanRepository: ScanRepository
    private lateinit var pageAdapter: ScanPageAdapter

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var imagePaths = mutableListOf<String>()
    private var preProcessedPaths = mutableListOf<String>()
    private var existingDocumentId: String? = null
    private var existingDocumentTitle: String? = null
    private var folderId: String? = null
    private var importTitle: String? = null
    private var currentFilterMode = FilterMode.NONE
    private val indicatorDots = mutableListOf<View>()

    // 防抖：防止重复点击保存按钮
    private var isSaving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 启用沉浸式全屏
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.BLACK

        binding = ActivityScanEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 为顶部工具栏添加状态栏高度的内边距
        ViewCompat.setOnApplyWindowInsetsListener(binding.toolbar) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, insets.top, v.paddingRight, v.paddingBottom)
            windowInsets
        }

        // 为底部工具栏添加导航栏高度的内边距
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomToolbar) { v, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val originalPaddingDp = 20
            val originalPaddingPx = (originalPaddingDp * resources.displayMetrics.density).toInt()
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, insets.bottom + originalPaddingPx)
            windowInsets
        }

        filterProcessor = FilterProcessor()
        scanRepository = ScanRepository(this)

        val paths = intent.getStringArrayListExtra(EXTRA_IMAGE_PATHS)
        if (paths != null) {
            imagePaths = ArrayList(paths)
        }
        existingDocumentId = intent.getStringExtra(EXTRA_EXISTING_DOCUMENT_ID)
        existingDocumentTitle = intent.getStringExtra(EXTRA_EXISTING_DOCUMENT_TITLE)
        folderId = intent.getStringExtra(EXTRA_FOLDER_ID)
        importTitle = intent.getStringExtra(EXTRA_IMPORT_TITLE)
        preProcessedPaths = intent.getStringArrayListExtra(EXTRA_PREPROCESSED_IMAGE_PATHS)
            ?.toMutableList()
            ?: mutableListOf()

        if (imagePaths.isEmpty()) {
            Toast.makeText(this, "没有图片数据", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setupViews()
        setupViewPager()
    }

    private fun setupViews() {
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.btnDelete.setOnClickListener { deleteCurrentPage() }
        binding.btnDone.setOnClickListener { saveAndFinish() }

        setupFilterRecyclerView()
    }

    private fun setupViewPager() {
        pageAdapter = ScanPageAdapter()
        pageAdapter.setImages(imagePaths)

        binding.viewPager.adapter = pageAdapter
        binding.viewPager.offscreenPageLimit = 1

        // 添加页面切换动画
        binding.viewPager.setPageTransformer(ZoomOutPageTransformer())

        // 页面切换监听
        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                updatePageIndicator(position)
                updateIndicatorDots(position)
            }
        })

        // 设置指示器
        if (imagePaths.size > 1) {
            binding.tvPageIndicator.visibility = View.VISIBLE
            binding.pageIndicatorContainer.visibility = View.VISIBLE
            setupIndicatorDots()
            updatePageIndicator(0)
        } else {
            binding.tvPageIndicator.visibility = View.GONE
            binding.pageIndicatorContainer.visibility = View.GONE
        }
    }

    private fun setupIndicatorDots() {
        binding.pageIndicatorContainer.removeAllViews()
        indicatorDots.clear()

        for (i in 0 until imagePaths.size) {
            val dot = View(this).apply {
                val size = resources.getDimensionPixelSize(R.dimen.indicator_dot_size)
                val margin = resources.getDimensionPixelSize(R.dimen.indicator_dot_margin)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = margin
                    marginEnd = margin
                }
                background = createDotDrawable(false)
            }
            indicatorDots.add(dot)
            binding.pageIndicatorContainer.addView(dot)
        }

        // 激活第一个点
        if (indicatorDots.isNotEmpty()) {
            indicatorDots[0].background = createDotDrawable(true)
        }
    }

    private fun createDotDrawable(isActive: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isActive) 0xFFFFFFFF.toInt() else 0x80FFFFFF.toInt())
        }
    }

    private fun updateIndicatorDots(position: Int) {
        indicatorDots.forEachIndexed { index, dot ->
            dot.background = createDotDrawable(index == position)
        }
    }

    private fun updatePageIndicator(position: Int) {
        if (binding.tvPageIndicator.visibility == View.VISIBLE) {
            val indicator = "${position + 1} / ${imagePaths.size}"
            binding.tvPageIndicator.text = indicator
        }
    }

    private fun deleteCurrentPage() {
        if (imagePaths.size <= 1) {
            // 删除最后一张，清空后返回
            imagePaths.clear()
            preProcessedPaths.clear()
            finish()
            return
        }

        val position = binding.viewPager.currentItem
        val removedPath = imagePaths.removeAt(position)
        preProcessedPaths.remove(removedPath)
        pageAdapter.removeAt(position)

        // 更新指示器
        if (imagePaths.size > 1) {
            setupIndicatorDots()
            val newPosition = if (position >= imagePaths.size) imagePaths.size - 1 else position
            updatePageIndicator(newPosition)
            updateIndicatorDots(newPosition)
        } else {
            binding.tvPageIndicator.visibility = View.GONE
            binding.pageIndicatorContainer.visibility = View.GONE
        }
    }

    private fun saveAndFinish() {
        // 防抖：如果正在保存中，直接返回
        if (isSaving) {
            return
        }
        isSaving = true
        showLoading(true)

        lifecycleScope.launch(Dispatchers.Main) {
            try {
                val isAppendMode = !existingDocumentId.isNullOrBlank() && preProcessedPaths.isNotEmpty()
                // 优先使用 importTitle（从文件夹导入时传入），其次使用 existingDocumentTitle
                val titleForSave = importTitle?.takeIf { it.isNotBlank() }
                    ?: existingDocumentTitle?.takeIf { it.isNotBlank() }

                val result = withContext(Dispatchers.IO) {
                    if (isAppendMode) {
                        scanRepository.processAndAppendToDocument(
                            existingDocumentId = existingDocumentId!!,
                            existingTitle = titleForSave ?: "",
                            existingImages = preProcessedPaths,
                            newImagePaths = imagePaths,
                            progressCallback = { _ -> }
                        )
                    } else {
                        scanRepository.processMultiPageScanAndCreateDocument(
                            imagePaths = imagePaths,
                            title = titleForSave,
                            folderId = folderId,
                            progressCallback = { _ -> }
                        )
                    }
                }

                showLoading(false)

                if (result.isSuccess) {
                    // 发送文档保存成功广播
                    sendBroadcast(Intent(ACTION_DOCUMENT_SAVED))

                    val document = result.getOrThrow()
                    if (isAppendMode) {
                        if (preProcessedPaths.size + imagePaths.size > DocumentService.MAX_PAGES_PER_DOCUMENT) {
                            Toast.makeText(this@ScanEditorActivity, "文档页数已达上限，超出部分已截取", Toast.LENGTH_SHORT).show()
                        }
                        setResult(
                            Activity.RESULT_OK,
                            Intent().putExtra(RESULT_UPDATED_DOCUMENT_ID, existingDocumentId)
                        )
                        finish()
                    } else {
                        // 跳转到文档详情页
                        navigateToDocumentDetail(document)
                    }
                } else {
                    isSaving = false // 失败时重置状态，允许重试
                    val error = result.exceptionOrNull()
                    Toast.makeText(
                        this@ScanEditorActivity,
                        if (error is PageLimitException) error.message else "保存失败: ${error?.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                showLoading(false)
                isSaving = false // 异常时重置状态，允许重试
                e.printStackTrace()
                Toast.makeText(
                    this@ScanEditorActivity,
                    "保存失败: ${e.message}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun setupFilterRecyclerView() {
        // TODO: 实现滤镜列表
        binding.filterRecyclerView.visibility = View.GONE
    }

    /**
     * 跳转到文档详情页
     */
    private fun navigateToDocumentDetail(document: com.example.lumiscan.domain.model.Document) {
        if (document.pages.isEmpty()) {
            Toast.makeText(this, "文档数据异常", Toast.LENGTH_SHORT).show()
            return
        }

        // 提取页面图片路径
        val previewImages = document.pages.map { it.imagePath }

        // 格式化日期和时间
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        val date = Date(document.createdAt)
        val dateStr = dateFormat.format(date)
        val timeStr = timeFormat.format(date)

        val intent = DocumentDetailActivity.createIntent(
            context = this,
            id = document.id,
            title = document.title,
            date = dateStr,
            time = timeStr,
            size = "",
            pageCount = document.pages.size,
            previewImages = previewImages,
            isFavorite = false,
            docType = null,
            fromScan = true  // 标记为从扫描进入的新文档
        )

        startActivity(intent)
        finish()
    }

    private fun showLoading(show: Boolean) {
        if (show) {
            binding.loadingContainer.visibility = View.VISIBLE
            Glide.with(this)
                .asGif()
                .load(R.drawable.loading)
                .into(binding.loadingGif)
        } else {
            binding.loadingContainer.visibility = View.GONE
            Glide.with(this).clear(binding.loadingGif)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        pageAdapter.release()
        executor.shutdownNow()
    }

    /**
     * 缩放淡出页面切换动画
     */
    inner class ZoomOutPageTransformer : ViewPager2.PageTransformer {
        private val MIN_SCALE = 0.85f
        private val MIN_ALPHA = 0.5f

        override fun transformPage(view: View, position: Float) {
            view.apply {
                val pageWidth = width
                val pageHeight = height
                when {
                    position < -1 -> { // [-Infinity,-1)
                        alpha = 0f
                    }
                    position <= 1 -> { // [-1,1]
                        val scaleFactor = MIN_SCALE.coerceAtLeast(1 - abs(position))
                        val vertMargin = pageHeight * (1 - scaleFactor) / 2
                        val horzMargin = pageWidth * (1 - scaleFactor) / 2
                        translationX = if (position < 0) {
                            horzMargin - vertMargin / 2
                        } else {
                            horzMargin + vertMargin / 2
                        }

                        scaleX = scaleFactor
                        scaleY = scaleFactor

                        alpha = (MIN_ALPHA +
                                (((scaleFactor - MIN_SCALE) / (1 - MIN_SCALE)) * (1 - MIN_ALPHA)))
                    }
                    else -> { // (1,+Infinity]
                        alpha = 0f
                    }
                }
            }
        }
    }
}
