package com.example.lumiscan.data.sync

import android.content.Context
import android.util.Log
import com.example.lumiscan.core.manager.ResourceManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.PageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 下载管理器
 * 将远程图片缓存到本地，使用ResourceManager统一管理资源
 *
 * 注意：此类保留向后兼容，内部实现已委托给ResourceManager
 */
class DownloadManager(private val context: Context) {

    companion object {
        private const val TAG = "DownloadManager"
    }

    private val database by lazy { AppDatabase.getDatabase(context) }
    private val pageDao by lazy { database.pageDao() }
    private val documentDao by lazy { database.documentDao() }
    private val resourceManager by lazy { ResourceManager.getInstance(context) }

    /**
     * 下载文档的所有图片到本地
     * 使用ResourceManager统一管理下载
     */
    suspend fun downloadDocumentImages(documentId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        return@withContext try {
            // 查询文档信息
            val document = documentDao.getDocumentById(documentId)
            if (document == null) {
                Log.w(TAG, "文档 $documentId 不存在")
                return@withContext Result.failure(Exception("文档不存在"))
            }

            val pages = pageDao.getPagesByDocumentOnce(documentId)
            if (pages.isEmpty()) {
                Log.w(TAG, "文档 $documentId 没有页面数据")
                return@withContext Result.success(true)
            }

            // 找出需要下载的页面
            val pagesToDownload = pages.filter { page ->
                needsDownload(page)
            }

            if (pagesToDownload.isEmpty()) {
                Log.d(TAG, "文档 $documentId 的所有图片已下载且文件存在")
                return@withContext Result.success(true)
            }

            Log.d(TAG, "开始下载文档 $documentId 的 ${pagesToDownload.size} 张图片")
            var successCount = 0
            var failCount = 0

            pagesToDownload.forEach { page ->
                runCatching {
                    val downloadUrl = getDownloadUrl(page)
                    if (downloadUrl == null) {
                        failCount++
                        Log.w(TAG, "❌ 页面 ${page.order} 无有效下载URL")
                        return@forEach
                    }

                    // 使用ResourceManager下载
                    val localPath = resourceManager.getLocalPath(
                        cloudUrl = downloadUrl,
                        type = ResourceManager.ResourceType.IMAGE,
                        documentId = documentId,
                        pageId = page.id
                    )

                    if (localPath != null) {
                        // 更新页面记录
                        val normalizedUrl = normalizeRemoteUrl(downloadUrl)
                        val updated = page.copy(
                            imagePath = localPath,
                            thumbPath = localPath,
                            isDownloaded = true,
                            syncStatus = "synced",
                            isDirty = false,
                            ossUrl = normalizedUrl
                        )
                        pageDao.insertPage(updated)
                        successCount++
                        Log.d(TAG, "✅ 页面 ${page.order} 下载成功: $localPath")
                    } else {
                        failCount++
                        Log.w(TAG, "❌ 页面 ${page.order} 下载失败")
                    }
                }.onFailure { e ->
                    failCount++
                    Log.e(TAG, "❌ 页面 ${page.order} 下载异常: ${e.message}", e)
                }
            }

            Log.d(TAG, "文档 $documentId 下载完成: 成功 $successCount, 失败 $failCount")
            Result.success(successCount > 0)
        } catch (e: Exception) {
            Log.e(TAG, "downloadDocumentImages error: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 预下载文档图片（后台静默下载）
     */
    suspend fun prefetchDocumentImages(documentId: String) = withContext(Dispatchers.IO) {
        resourceManager.prefetchDocumentPages(documentId)
    }

    /**
     * 检查页面是否需要下载
     */
    private fun needsDownload(page: PageEntity): Boolean {
        // 远程URL需要下载
        if (page.imagePath.startsWith("http", ignoreCase = true)) {
            return true
        }

        // 本地路径，检查文件是否真实存在
        val localFile = File(page.imagePath)
        if (!localFile.exists() || localFile.length() < 100) {
            Log.w(TAG, "页面 ${page.order} 标记为已下载，但文件不存在: ${page.imagePath}")
            // 有ossUrl可以重新下载
            return !page.ossUrl.isNullOrBlank()
        }

        return false
    }

    /**
     * 获取下载URL
     */
    private fun getDownloadUrl(page: PageEntity): String? {
        // 优先使用imagePath（如果是URL）
        if (page.imagePath.startsWith("http", ignoreCase = true)) {
            return page.imagePath
        }

        // 否则使用ossUrl
        if (!page.ossUrl.isNullOrBlank()) {
            return page.ossUrl
        }

        return null
    }

    /**
     * 规范化远程URL（去除签名参数）
     */
    private fun normalizeRemoteUrl(url: String?): String? {
        return url?.substringBefore("?")?.trim()
    }
}
