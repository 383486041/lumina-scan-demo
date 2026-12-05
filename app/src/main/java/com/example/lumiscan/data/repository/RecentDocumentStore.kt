package com.example.lumiscan.data.repository

import android.content.Context
import com.example.lumiscan.data.service.DocumentService
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.DocumentType
import com.example.lumiscan.domain.model.Page
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * 统一维护"最近文档"数据的仓库，确保各个页面看到同一份列表。
 * 使用 DocumentService 作为唯一数据源，确保 ID 一致性。
 * 同时合并展示文字提取文档和证件扫描文档。
 */
class RecentDocumentStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val documentService = DocumentService.getInstance(appContext)
    private val documentRepository = DocumentRepository(appContext)
    private val textExtractRepository = TextExtractRepository.getInstance(appContext)
    private val idCardRepository = IdCardRepository.getInstance(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    // 使用线程安全的 Set，确保 markDeleted 和 refresh 之间不会有并发问题
    private val deletedIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val deletedIdPhotoIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val localUpdatedAtOverrides = ConcurrentHashMap<String, Long>()

    private val _documents = MutableStateFlow<List<Document>>(emptyList())
    val documents: StateFlow<List<Document>> = _documents.asStateFlow()

    init {
        loadPersistedDeletedState()
    }

    suspend fun refresh(limit: Int = DEFAULT_LIMIT) {
        // 1. 先获取文字提取文档（本地独立存储，不与云端交互）
        val textExtracts = textExtractRepository.getRecent(limit)
        val textExtractIds = textExtracts.map { it.id }.toSet()
        val textExtractDocs = textExtracts.map { entity ->
            Document(
                id = entity.id,
                title = entity.title,
                folderId = null,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt,
                pages = listOf(
                    Page(
                        id = "${entity.id}_page",
                        documentId = entity.id,
                        imagePath = entity.imagePath,
                        thumbPath = entity.thumbPath,
                        order = 1
                    )
                ),
                isFavorite = false,
                pageCount = 1,
                documentType = DocumentType.TEXT_EXTRACT,
                ocrContent = entity.ocrContent
            )
        }

        // 2. 获取证件扫描文档（本地独立存储，不与云端交互）
        val idCards = idCardRepository.getRecent(limit)
        val idCardIds = idCards.map { it.id }.toSet()
        val idCardDocs = idCards.map { entity ->
            val imagePaths = entity.getImagePathList()
            val thumbPaths = entity.getThumbPathList()
            Document(
                id = entity.id,
                title = entity.title,
                folderId = null,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt,
                pages = imagePaths.mapIndexed { index, imagePath ->
                    Page(
                        id = "${entity.id}_page_$index",
                        documentId = entity.id,
                        imagePath = imagePath,
                        thumbPath = thumbPaths.getOrNull(index),
                        order = index + 1
                    )
                },
                isFavorite = false,
                pageCount = entity.pageCount,
                fileSize = entity.fileSize,
                documentType = DocumentType.ID_CARD,
                ocrContent = null
            )
        }

        // 3. 获取普通文档（云端+本地）
        val result = documentService.list(pageSize = limit)
        val latest = result.getOrDefault(emptyList())

        // 4. 过滤掉普通文档中与文字提取文档和证件扫描文档重复的条目
        val localDocIds = textExtractIds + idCardIds
        val filteredLatest = latest.filterNot { doc -> localDocIds.contains(doc.id) }

        textExtractDocs.forEach { doc ->
            android.util.Log.d("RecentDocumentStore", "  📝 文字提取: id=${doc.id}, title=${doc.title}, type=${doc.documentType}")
        }
        idCardDocs.forEach { doc ->
            android.util.Log.d("RecentDocumentStore", "  🪪 证件扫描: id=${doc.id}, title=${doc.title}, type=${doc.documentType}, pages=${doc.pageCount}")
        }

        // 在锁内更新状态
        refreshMutex.withLock {
            // 如果本地有该文档，且本地页数更多，且新文档页数看起来像默认值(<=1)，则保留本地页数
            val currentDocs = _documents.value.associateBy { it.id }
            val mergedLatest = filteredLatest.map { doc: Document ->
                val localDoc = currentDocs[doc.id]
                val protectedUpdatedAt = maxOf(
                    doc.updatedAt,
                    localDoc?.updatedAt ?: 0L,
                    localUpdatedAtOverrides[doc.id] ?: 0L
                )
                val updatedDoc = if (protectedUpdatedAt > doc.updatedAt) {
                    doc.copy(updatedAt = protectedUpdatedAt)
                } else {
                    doc
                }

                if (localDoc != null && localDoc.pageCount > updatedDoc.pageCount && updatedDoc.pageCount <= 1) {
                    android.util.Log.d("RecentDocumentStore", "🔄 文档 ${doc.id}(${doc.title}) 页数保护: " +
                        "云端=${updatedDoc.pageCount}, 本地=${localDoc.pageCount} -> 保留本地值")
                    updatedDoc.copy(pageCount = localDoc.pageCount)
                } else {
                    if (updatedDoc.pageCount == 0) {
                        android.util.Log.w("RecentDocumentStore", "⚠️ 文档 ${doc.id}(${doc.title}) 页数为0! " +
                            "本地=${localDoc?.pageCount}, 云端=${updatedDoc.pageCount}")
                    }
                    updatedDoc
                }
            }

            // 5. 合并：文字提取文档和证件扫描文档优先（不会被覆盖），然后是普通文档，按更新时间排序
            val allDocs = (textExtractDocs + idCardDocs + mergedLatest)
                .sortedByDescending { it.updatedAt }
                .take(limit)

            android.util.Log.d("RecentDocumentStore", "📋 allDocs数量: ${allDocs.size}, deletedIds数量: ${deletedIds.size}")
            if (deletedIds.isNotEmpty()) {
                android.util.Log.d("RecentDocumentStore", "  deletedIds内容: $deletedIds")
            }

            val filtered = allDocs.filterNot { doc: Document -> shouldFilterAsDeleted(doc) }
            val latestIds = allDocs.map { doc: Document -> doc.id }.toSet()
            val idsChanged = deletedIds.retainAll(latestIds)
            if (idsChanged) {
                persistDeletedState()
            }
            _documents.value = filtered

            // 统计各类型文档数量
            val textExtractCount = filtered.count { it.documentType == com.example.lumiscan.domain.model.DocumentType.TEXT_EXTRACT }
            val idCardCount = filtered.count { it.documentType == com.example.lumiscan.domain.model.DocumentType.ID_CARD }
            val normalCount = filtered.count { it.documentType == com.example.lumiscan.domain.model.DocumentType.NORMAL }
            val watermarkCount = filtered.count { it.documentType == com.example.lumiscan.domain.model.DocumentType.WATERMARK_REMOVE }
            android.util.Log.d("RecentDocumentStore", "✅ 刷新完成，最终${filtered.size}个文档 (文字提取=$textExtractCount, 证件=$idCardCount, 普通=$normalCount, 水印=$watermarkCount)")

            // 🔍 额外日志：检查是否有水印文档
            val watermarkDocs = filtered.filter { it.documentType == com.example.lumiscan.domain.model.DocumentType.WATERMARK_REMOVE || it.docType == "watermark_removal" }
            if (watermarkDocs.isNotEmpty()) {
                android.util.Log.d("RecentDocumentStore", "🧹 水印文档详情:")
                watermarkDocs.forEach { doc ->
                    android.util.Log.d("RecentDocumentStore", "   - id=${doc.id}, title=${doc.title}, type=${doc.documentType}, docType=${doc.docType}")
                }
            }
        }
    }

    fun refreshAsync(limit: Int = DEFAULT_LIMIT) {
        scope.launch {
            refresh(limit)
        }
    }

    /**
     * 刷新所有文档（无数量限制），用于文档管理页面
     * 使用更大的 limit 一次性获取更多文档
     */
    suspend fun refreshAll() {
        android.util.Log.d("RecentDocumentStore", "🔄 开始刷新所有文档（无限制）")

        // 1. 先获取文字提取文档（本地独立存储）
        val textExtracts = textExtractRepository.getRecent(Int.MAX_VALUE)
        val textExtractIds = textExtracts.map { it.id }.toSet()
        val textExtractDocs = textExtracts.map { entity ->
            Document(
                id = entity.id,
                title = entity.title,
                folderId = null,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt,
                pages = listOf(
                    Page(
                        id = "${entity.id}_page",
                        documentId = entity.id,
                        imagePath = entity.imagePath,
                        thumbPath = entity.thumbPath,
                        order = 1
                    )
                ),
                isFavorite = false,
                pageCount = 1,
                documentType = DocumentType.TEXT_EXTRACT,
                ocrContent = entity.ocrContent
            )
        }

        // 2. 获取证件扫描文档
        val idCards = idCardRepository.getRecent(Int.MAX_VALUE)
        val idCardIds = idCards.map { it.id }.toSet()
        val idCardDocs = idCards.map { entity ->
            val imagePaths = entity.getImagePathList()
            val thumbPaths = entity.getThumbPathList()
            Document(
                id = entity.id,
                title = entity.title,
                folderId = null,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt,
                pages = imagePaths.mapIndexed { index, imagePath ->
                    Page(
                        id = "${entity.id}_page_$index",
                        documentId = entity.id,
                        imagePath = imagePath,
                        thumbPath = thumbPaths.getOrNull(index),
                        order = index + 1
                    )
                },
                isFavorite = false,
                pageCount = entity.pageCount,
                fileSize = entity.fileSize,
                documentType = DocumentType.ID_CARD,
                ocrContent = null
            )
        }

        // 3. 分页获取云端所有文档（使用 DocumentRepository 的新方法）
        val remoteDocs = documentRepository.getAllDocumentsFromCloud()

        // 4. 获取本地 documents 表全量缓存（补齐 id_photo 占位文档）
        val localCachedDocs = documentRepository.getAllCachedDocuments()

        // 5. 去重并合并：
        // - 文字提取/证件扫描（本地独立表）优先
        // - 云端文档优先覆盖同ID的本地 documents 记录
        val localDocIds = textExtractIds + idCardIds
        val remoteIds = remoteDocs.map { it.id }.toSet()
        val localSupplementDocs = localCachedDocs.filter { doc ->
            doc.id !in localDocIds && doc.id !in remoteIds
        }

        val mergedById = linkedMapOf<String, Document>()
        localSupplementDocs.forEach { mergedById[it.id] = it }
        remoteDocs.forEach { mergedById[it.id] = it }
        idCardDocs.forEach { mergedById[it.id] = it }
        textExtractDocs.forEach { mergedById[it.id] = it }

        val allDocs = mergedById.values
            .sortedByDescending { it.updatedAt }

        android.util.Log.d(
            "RecentDocumentStore",
            "📋 总计: remote=${remoteDocs.size}, localSupplement=${localSupplementDocs.size}, text=${textExtractDocs.size}, idCard=${idCardDocs.size}, merged=${allDocs.size}"
        )

        // 6. 应用删除过滤并刷新状态
        refreshMutex.withLock {
            val filtered = allDocs.filterNot { doc -> shouldFilterAsDeleted(doc) }
            val latestIds = allDocs.map { it.id }.toSet()
            val idsChanged = deletedIds.retainAll(latestIds)
            if (idsChanged) {
                persistDeletedState()
            }
            _documents.value = filtered

            android.util.Log.d("RecentDocumentStore", "✅ 刷新完成，共 ${filtered.size} 个文档")
        }
    }

    /**
     * 异步刷新所有文档（无数量限制）
     */
    fun refreshAllAsync() {
        scope.launch {
            refreshAll()
        }
    }

    fun updateFavoriteState(documentId: String, isFavorite: Boolean) {
        scope.launch {
            refreshMutex.withLock {
                val current = _documents.value
                if (current.isEmpty()) return@withLock
                val updated = current.map { document ->
                    if (document.id == documentId) document.copy(isFavorite = isFavorite) else document
                }
                _documents.value = updated
            }
        }
    }

    fun markDocumentUpdated(documentId: String, updatedAt: Long = System.currentTimeMillis()) {
        if (documentId.isBlank()) return
        localUpdatedAtOverrides[documentId] = updatedAt
        scope.launch {
            refreshMutex.withLock {
                val current = _documents.value
                if (current.isEmpty()) return@withLock
                _documents.value = current
                    .map { document ->
                        if (document.id == documentId) {
                            document.copy(updatedAt = maxOf(document.updatedAt, updatedAt))
                        } else {
                            document
                        }
                    }
                    .sortedByDescending { it.updatedAt }
            }
        }
    }

    fun markDeleted(stringIds: List<String>) {
        if (stringIds.isEmpty()) return
        // 同步更新 deletedIds，确保后续的 refresh 操作能正确过滤
        deletedIds.addAll(stringIds)
        // 同步更新 StateFlow，立即反映到 UI
        _documents.value = _documents.value.filterNot { stringIds.contains(it.id) }
        persistDeletedState()
        android.util.Log.d(
            "RecentDocumentStore",
            "🗑️ 标记删除: $stringIds, deletedIds=${deletedIds.size}, deletedIdPhotoIds=${deletedIdPhotoIds.size}"
        )
    }

    fun markIdPhotoDeleted(idPhotoId: Int, stringIds: List<String> = emptyList()) {
        if (idPhotoId <= 0 && stringIds.isEmpty()) return
        if (idPhotoId > 0) {
            deletedIdPhotoIds.add(idPhotoId)
        }
        if (stringIds.isNotEmpty()) {
            deletedIds.addAll(stringIds)
        }
        _documents.value = _documents.value.filterNot { shouldFilterAsDeleted(it) }
        persistDeletedState()
        android.util.Log.d(
            "RecentDocumentStore",
            "🗑️ 标记删除证件照: idPhotoId=$idPhotoId, stringIds=$stringIds, deletedIds=${deletedIds.size}, deletedIdPhotoIds=${deletedIdPhotoIds.size}"
        )
    }

    fun unmarkIdPhotoDeleted(idPhotoId: Int, stringId: String? = null) {
        if (idPhotoId <= 0 && stringId.isNullOrBlank()) return

        var changed = false
        if (idPhotoId > 0) {
            changed = deletedIdPhotoIds.remove(idPhotoId) || changed
        }
        if (!stringId.isNullOrBlank()) {
            changed = deletedIds.remove(stringId) || changed
        }
        if (changed) {
            persistDeletedState()
            android.util.Log.d(
                "RecentDocumentStore",
                "♻️ 取消删除标记: idPhotoId=$idPhotoId, stringId=$stringId, deletedIds=${deletedIds.size}, deletedIdPhotoIds=${deletedIdPhotoIds.size}"
            )
        }
    }

    /**
     * 更新文档标题
     */
    fun updateDocumentTitle(documentId: String, newTitle: String) {
        scope.launch {
            refreshMutex.withLock {
                val current = _documents.value
                if (current.isEmpty()) return@withLock

                val updated = current.map { document ->
                    if (document.id == documentId) {
                        document.copy(title = newTitle)
                    } else {
                        document
                    }
                }
                _documents.value = updated
            }
        }
    }

    /**
     * 更新文档的页面图片路径
     */
    fun updateDocumentPages(documentId: String, updatedImagePaths: List<String>) {
        scope.launch {
            refreshMutex.withLock {
                val current = _documents.value
                if (current.isEmpty()) return@withLock

                val updated = current.map { document ->
                    if (document.id == documentId) {
                        // 重构页面列表
                        val newPages = updatedImagePaths.mapIndexed { index, path ->
                            if (index < document.pages.size) {
                                // 保留已有页面的ID等信息
                                document.pages[index].copy(
                                    imagePath = path,
                                    thumbPath = path,
                                    order = index + 1
                                )
                            } else {
                                // 为新增页面创建临时对象
                                Page(
                                    id = "${documentId}_${System.currentTimeMillis()}_$index",
                                    documentId = documentId,
                                    imagePath = path,
                                    thumbPath = path,
                                    order = index + 1
                                )
                            }
                        }
                        document.copy(pages = newPages, pageCount = newPages.size)
                    } else {
                        document
                    }
                }
                _documents.value = updated
            }
        }
    }

    fun clear() {
        scope.launch {
            refreshMutex.withLock {
                deletedIds.clear()
                deletedIdPhotoIds.clear()
                persistDeletedState()
                _documents.value = emptyList()
            }
        }
    }

    /**
     * 同步清空文档列表，用于登出时确保立即清空
     */
    fun clearSync() {
        deletedIds.clear()
        deletedIdPhotoIds.clear()
        persistDeletedState()
        _documents.value = emptyList()
        android.util.Log.d("RecentDocumentStore", "✅ 同步清空文档列表完成")
    }

    private fun shouldFilterAsDeleted(document: Document): Boolean {
        if (deletedIds.contains(document.id)) return true
        val idPhotoId = resolveIdPhotoId(document) ?: return false
        return deletedIdPhotoIds.contains(idPhotoId)
    }

    private fun resolveIdPhotoId(document: Document): Int? {
        document.idPhotoId?.takeIf { it > 0 }?.let { return it }
        if (document.docType != "id_photo" && !document.id.startsWith(ID_PHOTO_DOC_PREFIX)) {
            return null
        }
        return document.id.removePrefix(ID_PHOTO_DOC_PREFIX).toIntOrNull()?.takeIf { it > 0 }
    }

    private fun loadPersistedDeletedState() {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val persistedDocIds = prefs.getStringSet(KEY_DELETED_DOC_IDS, emptySet()).orEmpty()
        val persistedIdPhotoIds = prefs.getStringSet(KEY_DELETED_ID_PHOTO_IDS, emptySet()).orEmpty()

        deletedIds.addAll(persistedDocIds.filter { it.isNotBlank() })
        deletedIdPhotoIds.addAll(
            persistedIdPhotoIds.mapNotNull { id -> id.toIntOrNull()?.takeIf { it > 0 } }
        )
    }

    private fun persistDeletedState() {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putStringSet(KEY_DELETED_DOC_IDS, deletedIds.toSet())
            .putStringSet(KEY_DELETED_ID_PHOTO_IDS, deletedIdPhotoIds.map { it.toString() }.toSet())
            .apply()
    }

    companion object {
        private var instance: RecentDocumentStore? = null
        const val DEFAULT_LIMIT = 50
        private const val PREFS_NAME = "recent_document_store"
        private const val KEY_DELETED_DOC_IDS = "deleted_doc_ids"
        private const val KEY_DELETED_ID_PHOTO_IDS = "deleted_id_photo_ids"
        private const val ID_PHOTO_DOC_PREFIX = "id_photo_"

        fun getInstance(context: Context): RecentDocumentStore {
            return instance ?: synchronized(this) {
                instance ?: RecentDocumentStore(context).also { instance = it }
            }
        }
    }
}
