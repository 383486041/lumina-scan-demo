package com.example.lumiscan.core.manager

import android.content.Context
import android.util.Log
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.Page
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

/**
 * 文档图片提供者
 * 为UI层提供图片，封装所有加载逻辑
 *
 * 核心原则：
 * 1. UI层只使用本地路径
 * 2. 云端资源必须先下载到本地
 * 3. 通过Flow通知状态变化
 */
class DocumentImageProvider private constructor(private val context: Context) {

    companion object {
        private const val TAG = "DocumentImageProvider"

        @Volatile
        private var INSTANCE: DocumentImageProvider? = null

        fun getInstance(context: Context): DocumentImageProvider {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: DocumentImageProvider(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }

    private val resourceManager by lazy { ResourceManager.getInstance(context) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // 缓存图片状态
    private val imageStates = mutableMapOf<String, MutableStateFlow<ImageState>>()
    private val statesLock = Any()

    /**
     * 图片状态
     */
    sealed class ImageState {
        /** 加载中 */
        object Loading : ImageState()

        /** 本地已就绪 */
        data class LocalReady(val path: String) : ImageState()

        /** 下载中 */
        data class Downloading(val progress: Int, val placeholderPath: String? = null) : ImageState()

        /** 加载失败 */
        data class Error(val message: String) : ImageState()
    }

    /**
     * 获取页面图片状态Flow
     *
     * @param page 页面对象
     * @return 图片状态Flow
     */
    fun getPageImage(page: Page): Flow<ImageState> {
        val imageUrl = page.imagePath
        return getImageState(imageUrl, page.documentId, page.id, ResourceManager.ResourceType.IMAGE)
    }

    /**
     * 获取缩略图状态Flow
     */
    fun getThumbnail(page: Page): Flow<ImageState> {
        val thumbUrl = page.thumbPath ?: page.imagePath
        return getImageState(thumbUrl, page.documentId, page.id, ResourceManager.ResourceType.THUMBNAIL)
    }

    /**
     * 获取图片的本地路径（同步方式，优先返回缓存）
     * 如果本地没有，返回null并触发后台下载
     */
    fun getLocalPathOrNull(imageUrl: String, documentId: String? = null, pageId: String? = null): String? {
        if (imageUrl.isBlank()) return null

        // 本地路径直接返回
        if (!imageUrl.startsWith("http", ignoreCase = true)) {
            val file = File(imageUrl)
            return if (file.exists() && file.length() > 0) imageUrl else null
        }

        // 查询缓存状态
        val stateKey = normalizeUrl(imageUrl)
        val existingState = synchronized(statesLock) {
            imageStates[stateKey]?.value
        }

        return when (existingState) {
            is ImageState.LocalReady -> existingState.path
            else -> {
                // 触发后台下载
                scope.launch {
                    resourceManager.prefetch(
                        cloudUrl = imageUrl,
                        type = ResourceManager.ResourceType.IMAGE,
                        documentId = documentId,
                        pageId = pageId
                    )
                }
                null
            }
        }
    }

    /**
     * 立即获取本地路径（阻塞下载）
     * 用于需要立即使用图片的场景（如编辑、导出）
     */
    suspend fun getLocalPathBlocking(
        imageUrl: String,
        documentId: String? = null,
        pageId: String? = null
    ): String? {
        if (imageUrl.isBlank()) return null

        // 本地路径直接返回
        if (!imageUrl.startsWith("http", ignoreCase = true)) {
            val file = File(imageUrl)
            return if (file.exists() && file.length() > 0) imageUrl else null
        }

        return resourceManager.getLocalPath(
            cloudUrl = imageUrl,
            type = ResourceManager.ResourceType.IMAGE,
            documentId = documentId,
            pageId = pageId
        )
    }

    /**
     * 预加载文档所有页面
     */
    suspend fun preloadDocument(document: Document) {
        Log.d(TAG, "预加载文档: ${document.id}, ${document.pages.size} 页")
        document.pages.forEach { page ->
            // 预下载原图
            resourceManager.prefetch(
                cloudUrl = page.imagePath,
                type = ResourceManager.ResourceType.IMAGE,
                documentId = document.id,
                pageId = page.id
            )

            // 预下载缩略图
            page.thumbPath?.let { thumbUrl ->
                resourceManager.prefetch(
                    cloudUrl = thumbUrl,
                    type = ResourceManager.ResourceType.THUMBNAIL,
                    documentId = document.id,
                    pageId = page.id
                )
            }
        }
    }

    /**
     * 刷新指定图片（强制重新下载）
     */
    suspend fun refresh(imageUrl: String, documentId: String? = null, pageId: String? = null) {
        if (imageUrl.isBlank() || !imageUrl.startsWith("http", ignoreCase = true)) return

        val stateKey = normalizeUrl(imageUrl)
        getOrCreateStateFlow(stateKey).value = ImageState.Loading

        val localPath = resourceManager.getLocalPath(
            cloudUrl = imageUrl,
            type = ResourceManager.ResourceType.IMAGE,
            documentId = documentId,
            pageId = pageId,
            forceRefresh = true
        )

        getOrCreateStateFlow(stateKey).value = if (localPath != null) {
            ImageState.LocalReady(localPath)
        } else {
            ImageState.Error("刷新失败")
        }
    }

    /**
     * 清除指定图片的缓存状态
     */
    fun clearState(imageUrl: String) {
        val stateKey = normalizeUrl(imageUrl)
        synchronized(statesLock) {
            imageStates.remove(stateKey)
        }
    }

    /**
     * 清除所有缓存状态
     */
    fun clearAllStates() {
        synchronized(statesLock) {
            imageStates.clear()
        }
    }

    // ========== 内部方法 ==========

    /**
     * 获取图片状态Flow
     */
    private fun getImageState(
        imageUrl: String,
        documentId: String?,
        pageId: String?,
        type: ResourceManager.ResourceType
    ): Flow<ImageState> {
        if (imageUrl.isBlank()) {
            return MutableStateFlow(ImageState.Error("图片URL为空")).asStateFlow()
        }

        // 本地路径直接返回
        if (!imageUrl.startsWith("http", ignoreCase = true)) {
            val file = File(imageUrl)
            return if (file.exists() && file.length() > 0) {
                MutableStateFlow(ImageState.LocalReady(imageUrl)).asStateFlow()
            } else {
                MutableStateFlow(ImageState.Error("本地文件不存在")).asStateFlow()
            }
        }

        val stateKey = normalizeUrl(imageUrl)
        val stateFlow = getOrCreateStateFlow(stateKey)

        // 检查当前状态，如果已经是最终状态则不再重新加载
        val currentState = stateFlow.value
        if (currentState !is ImageState.LocalReady && currentState !is ImageState.Error) {
            // 只有非最终状态才启动加载
            scope.launch {
                loadImage(imageUrl, documentId, pageId, type, stateFlow)
            }
        }

        return stateFlow.asStateFlow()
    }

    /**
     * 加载图片
     */
    private suspend fun loadImage(
        imageUrl: String,
        documentId: String?,
        pageId: String?,
        type: ResourceManager.ResourceType,
        stateFlow: MutableStateFlow<ImageState>
    ) {
        // 设置加载中状态
        stateFlow.value = ImageState.Loading

        try {
            // 直接获取本地路径，不再使用无限订阅的 collect
            val localPath = resourceManager.getLocalPath(
                cloudUrl = imageUrl,
                type = type,
                documentId = documentId,
                pageId = pageId
            )
            if (localPath != null) {
                stateFlow.value = ImageState.LocalReady(localPath)
            } else {
                stateFlow.value = ImageState.Error("下载失败")
            }
        } catch (e: Exception) {
            Log.e(TAG, "加载图片失败: $imageUrl", e)
            stateFlow.value = ImageState.Error(e.message ?: "加载失败")
        }
    }

    /**
     * 获取或创建StateFlow
     */
    private fun getOrCreateStateFlow(key: String): MutableStateFlow<ImageState> {
        return synchronized(statesLock) {
            imageStates.getOrPut(key) { MutableStateFlow(ImageState.Loading) }
        }
    }

    /**
     * 规范化URL
     */
    private fun normalizeUrl(url: String): String {
        return url.substringBefore("?").trimEnd('/')
    }
}
