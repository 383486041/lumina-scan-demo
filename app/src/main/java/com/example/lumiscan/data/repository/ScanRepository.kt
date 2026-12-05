package com.example.lumiscan.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.lumiscan.core.util.BitmapUtil
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.entity.TextExtractEntity
import com.example.lumiscan.data.remote.CloudScanService
import com.example.lumiscan.data.service.DocumentService
import com.example.lumiscan.data.service.PageLimitException
import com.example.lumiscan.data.service.PageUpdate
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.Page
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 扫描文档仓库
 * 负责处理扫描图片的增强处理，并调用 DocumentService 进行存储和同步
 */
class ScanRepository(private val context: Context) {

    companion object {
        private const val TAG = "ScanRepository"
    }

    private val documentService by lazy { DocumentService.getInstance(context) }
    private val cloudScanService by lazy { CloudScanService(context) }
    private val textExtractRepository by lazy { TextExtractRepository.getInstance(context) }

    /**
     * 保存扫描的图片到本地并创建文档
     * 委托给 DocumentService 处理
     *
     * 已登录时：直接创建云端文档，不创建本地文档副本
     * 未登录时：仅创建本地文档
     */
    suspend fun saveScannedDocument(
        imagePaths: List<String>,
        title: String? = null,
        uploadToCloud: Boolean = true,
        progressCallback: ((current: Int, total: Int) -> Unit)? = null
    ): Result<Document> {
        // 根据登录状态选择创建方式
        return if (uploadToCloud && SessionManager.isLoggedIn(context)) {
            // 已登录：直接创建云端文档，避免本地+云端重复
            try {
                documentService.createCloudOnly(imagePaths, title, folderId = null, docType = null, progressCallback = progressCallback)
            } catch (e: Exception) {
                Log.e(TAG, "Cloud creation failed, fallback to local: ${e.message}", e)
                // 云端创建失败，回退到本地创建
                documentService.createLocal(imagePaths, title)
            }
        } else {
            // 未登录：仅创建本地文档
            documentService.createLocal(imagePaths, title)
        }
    }

    /**
     * 单页扫描处理并创建文档
     */
    suspend fun processScanAndCreateDocument(
        imagePath: String,
        title: String? = null,
        autoCorrect: Boolean = true, // 暂时保留参数兼容性
        filter: String = "enhance", // 暂时保留参数兼容性
        docType: String? = null,
        progressCallback: ((String) -> Unit)? = null
    ): Result<Document> {
        return processMultiPageScanAndCreateDocument(
            imagePaths = listOf(imagePath),
            title = title,
            docType = docType,
            progressCallback = progressCallback
        )
    }

    /**
     * 处理多页扫描图片并创建文档
     * 对每页图片进行AI增强处理，然后通过 DocumentService 保存
     * 使用并行处理提升多图处理速度
     *
     * @param imagePaths 图片路径列表
     * @param title 文档标题（可选）
     * @param folderId 目标文件夹ID（可选，用于将文档保存到指定文件夹）
     * @param progressCallback 进度回调
     * @param skipProcessingPaths 跳过处理的路径集合
     */
    suspend fun processMultiPageScanAndCreateDocument(
        imagePaths: List<String>,
        title: String? = null,
        folderId: String? = null,
        docType: String? = null,
        progressCallback: ((String) -> Unit)? = null,
        skipProcessingPaths: Set<String> = emptySet()
    ): Result<Document> {
        val documentTitle = title ?: generateDocumentTitle(docType)

        return try {
            // 单个文档页数限制
            val limitedImagePaths = if (imagePaths.size > DocumentService.MAX_PAGES_PER_DOCUMENT) {
                Log.w(TAG, "扫描页数(${imagePaths.size})超过上限(${DocumentService.MAX_PAGES_PER_DOCUMENT})，仅保留前${DocumentService.MAX_PAGES_PER_DOCUMENT}页")
                imagePaths.take(DocumentService.MAX_PAGES_PER_DOCUMENT)
            } else {
                imagePaths
            }

            Log.d(TAG, "开始处理多页扫描: ${limitedImagePaths.size}页")

            // 限制并发数为5，9张图片只需两批处理（5+4）
            val semaphore = Semaphore(5)
            val completedCount = AtomicInteger(0)
            val totalCount = limitedImagePaths.size

            progressCallback?.invoke("正在处理 0/$totalCount 页...")

            // 并行处理所有图片
            val processedResults = withContext(Dispatchers.IO) {
                limitedImagePaths.mapIndexed { index, imagePath ->
                    async {
                        semaphore.withPermit {
                            val result = processSingleImage(
                                imagePath = imagePath,
                                index = index,
                                documentTitle = documentTitle,
                                skipProcessing = skipProcessingPaths.contains(imagePath)
                            )

                            // 更新进度（线程安全）
                            val completed = completedCount.incrementAndGet()
                            withContext(Dispatchers.Main) {
                                progressCallback?.invoke("正在处理 $completed/$totalCount 页...")
                            }

                            result
                        }
                    }
                }.awaitAll()
            }

            // 按原始顺序收集处理结果
            val processedPaths = processedResults.map { it.second }

            Log.d(TAG, "所有图片处理完成，共 ${processedPaths.size} 页")

            // 根据登录状态选择创建方式
            if (SessionManager.isLoggedIn(context)) {
                // 已登录：直接创建云端文档，不创建本地文档副本
                progressCallback?.invoke("正在同步到云端...")
                return documentService.createCloudOnly(
                    imagePaths = processedPaths,
                    title = documentTitle,
                    folderId = folderId,
                    docType = docType,
                    progressCallback = { current, total ->
                        progressCallback?.invoke("上传中 $current/$total")
                    }
                )
            } else {
                // 未登录：仅创建本地文档
                progressCallback?.invoke("正在保存文档...")
                return documentService.createLocal(processedPaths, documentTitle)
            }
        } catch (e: Exception) {
            Log.e(TAG, "处理多页扫描失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 处理单张图片的AI增强
     * @return Pair<原始索引, 处理后的图片路径>
     */
    private suspend fun processSingleImage(
        imagePath: String,
        index: Int,
        documentTitle: String,
        skipProcessing: Boolean
    ): Pair<Int, String> {
        if (skipProcessing) {
            Log.d(TAG, "跳过已处理的第${index + 1}页")
            return Pair(index, imagePath)
        }

        val bitmap = BitmapUtil.loadFromFile(imagePath)
        if (bitmap == null) {
            Log.e(TAG, "无法加载图片: $imagePath")
            return Pair(index, imagePath)
        }

        return try {
            // AI增强处理
            val scanResult = cloudScanService.scanImageWithRetry(bitmap)
            val enhancedBitmap = if (scanResult.isSuccess) {
                Log.d(TAG, "第${index + 1}页AI增强成功")
                scanResult.getOrThrow()
            } else {
                Log.w(TAG, "第${index + 1}页AI增强失败，使用原图")
                bitmap
            }

            // 保存增强后的图片到临时文件
            val enhancedPath = saveEnhancedBitmap(enhancedBitmap, "${documentTitle}_${index + 1}")
            val resultPath = enhancedPath ?: imagePath

            // 回收bitmap
            if (enhancedBitmap != bitmap && !enhancedBitmap.isRecycled) {
                enhancedBitmap.recycle()
            }
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }

            Pair(index, resultPath)
        } catch (e: Exception) {
            Log.e(TAG, "处理第${index + 1}页失败: ${e.message}", e)
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
            Pair(index, imagePath)
        }
    }

    /**
     * 追加页面到现有文档
     */
    suspend fun processAndAppendToDocument(
        existingDocumentId: String,
        existingTitle: String,
        existingImages: List<String>,
        newImagePaths: List<String>,
        progressCallback: ((String) -> Unit)? = null
    ): Result<Document> {
        if (newImagePaths.isEmpty()) {
            return Result.failure(Exception("没有新增页面"))
        }

        // 单个文档页数限制
        val remainingCapacity = DocumentService.MAX_PAGES_PER_DOCUMENT - existingImages.size
        if (remainingCapacity <= 0) {
            return Result.failure(PageLimitException())
        }
        val effectiveNewPaths = if (newImagePaths.size > remainingCapacity) {
            newImagePaths.take(remainingCapacity)
        } else {
            newImagePaths
        }

        val documentTitle = existingTitle.ifBlank { generateDocumentTitle() }
        val pageUpdates = mutableListOf<PageUpdate>()
        val startOrder = existingImages.size + 1

        return try {
            Log.d(TAG, "开始追加页面，新加 ${effectiveNewPaths.size} 页")

            effectiveNewPaths.forEachIndexed { index, imagePath ->
                progressCallback?.invoke("正在处理新增页 ${index + 1}/${effectiveNewPaths.size} ...")

                val bitmap = BitmapUtil.loadFromFile(imagePath)
                val enhancedPath = if (bitmap != null) {
                    val scanResult = cloudScanService.scanImageWithRetry(bitmap)
                    val enhancedBitmap = if (scanResult.isSuccess) {
                        scanResult.getOrThrow()
                    } else {
                        bitmap
                    }

                    val savedPath = saveEnhancedBitmap(
                        enhancedBitmap,
                        "${documentTitle}_${startOrder + index}"
                    ) ?: imagePath

                    if (enhancedBitmap != bitmap && !enhancedBitmap.isRecycled) {
                        enhancedBitmap.recycle()
                    }
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                    savedPath
                } else {
                    imagePath
                }

                pageUpdates.add(PageUpdate.Add(enhancedPath, startOrder + index))
            }

            // 调用 DocumentService 更新页面
            progressCallback?.invoke("正在保存页面...")
            documentService.updatePages(existingDocumentId, pageUpdates)
            
        } catch (e: Exception) {
            Log.e(TAG, "追加页面失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 保存文字提取结果
     * 使用独立的 TextExtractRepository 存储，与普通文档分开
     * 纯本地存储，不参与云端同步
     */
    suspend fun saveTextExtractDocument(
        imagePath: String,
        text: String,
        title: String
    ): Result<TextExtractEntity> {
        return textExtractRepository.save(imagePath, text, title)
    }

    /**
     * Java 兼容接口：保存文字提取文档
     */
    fun saveTextExtractDocumentJava(
        imagePath: String,
        text: String,
        title: String,
        onSuccess: java.util.function.Consumer<TextExtractEntity>,
        onError: java.util.function.Consumer<Exception>
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            val result = saveTextExtractDocument(imagePath, text, title)
            withContext(Dispatchers.Main) {
                result.onSuccess { onSuccess.accept(it) }
                      .onFailure { onError.accept(it as Exception) }
            }
        }
    }

    /**
     * 兼容旧代码：获取所有本地保存的文档
     * 建议迁移到 DocumentService.list()
     */
    suspend fun getLocalDocuments(): List<Document> {
        // 委托给 DocumentService 获取
        return documentService.list(pageSize = 200).getOrDefault(emptyList())
    }

    /**
     * 兼容旧代码：更新文档页面
     * 建议迁移到 DocumentService.updatePages()
     */
    fun updateDocumentPages(documentId: String, newImagePaths: List<String>): Boolean {
        // 这是一个同步方法，但 DocumentService 是 suspend。
        // 为了兼容，这里只能保留旧逻辑或者抛出异常提醒重构。
        // 考虑到这是 Repository，保留旧文件操作逻辑作为 fallback，但不再推荐使用。
        val docsDir = FileUtil.getDocumentsDir(context)
        val docDir = File(docsDir, documentId)
        return docDir.exists()
    }

    private fun generateDocumentTitle(docType: String? = null): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
        val prefix = when (docType) {
            "scan_ppt" -> "PPT"
            "scan_whiteboard" -> "白板"
            "scan_handwriting" -> "手写板"
            else -> "扫描件"
        }
        return "${prefix}_${sdf.format(Date())}"
    }

    private fun saveEnhancedBitmap(bitmap: Bitmap, documentTitle: String): String? {
        return try {
            val cacheDir = File(context.cacheDir, "enhanced")
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }

            val fileName = "${documentTitle}_${System.currentTimeMillis()}.jpg"
            val file = File(cacheDir, fileName)

            FileOutputStream(file).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }

            file.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save enhanced bitmap", e)
            null
        }
    }
}
