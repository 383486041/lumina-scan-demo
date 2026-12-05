package com.example.lumiscan.data.repository

import android.content.Context
import com.example.lumiscan.core.manager.FileUploadManager
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.FavoriteDocumentStore
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.entity.PageEntity
import com.example.lumiscan.data.local.database.mapper.toDomain
import com.example.lumiscan.data.local.database.mapper.toEntity
import com.example.lumiscan.data.local.database.mapper.toPageEntities
import com.example.lumiscan.data.sync.DownloadManager
import com.example.lumiscan.data.remote.dto.CreatePageRequest
import com.example.lumiscan.data.remote.dto.DocumentDto
import com.example.lumiscan.data.remote.dto.ExportDto
import com.example.lumiscan.data.remote.dto.PageDto
import com.example.lumiscan.data.remote.dto.ReorderPagesRequest
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.domain.model.Document
import com.example.lumiscan.domain.model.Page
import com.example.lumiscan.domain.model.PageUpdateItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * 文档数据仓库
 * 负责处理文档相关的数据操作，包括从API获取数据和本地缓存
 */
class DocumentRepository(private val context: Context) {

    private val documentApi = RetrofitClient.getInstance().getDocumentApi()
    private val scanRepository = ScanRepository(context)
    private val favoriteStore = FavoriteDocumentStore.getInstance(context)
    private val appDatabase by lazy { AppDatabase.getDatabase(context) }
    private val documentDao by lazy { appDatabase.documentDao() }
    private val pageDao by lazy { appDatabase.pageDao() }
    private val localFileDao by lazy { appDatabase.localFileDao() }
    private val documentFormatsDao by lazy { appDatabase.documentFormatsDao() }
    private val ossManager by lazy { OSSManager.getInstance(context) }
    private val downloadManager by lazy { DownloadManager(context) }
    private val uploadManager by lazy { FileUploadManager.getInstance(context) }
    private val idPhotoRepository by lazy { IdPhotoRepository.getInstance(context) }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private suspend fun signUrlIfNeeded(url: String?): String? {
        if (url.isNullOrBlank()) return url
        if (!url.startsWith("http", ignoreCase = true)) return url
        // 已签名的URL直接返回，避免再次嵌套签名导致404
        val lower = url.lowercase(Locale.getDefault())
        if (lower.contains("ossaccesskeyid") && lower.contains("signature")) {
            return url
        }
        return runCatching { ossManager.generateSignedUrlWithAutoRefresh(url) }.getOrElse { url }
    }

    private suspend fun signPages(pages: List<Page>): List<Page> {
        if (pages.isEmpty()) return pages
        return pages.map { page ->
            val signedImage = signUrlIfNeeded(page.imagePath) ?: page.imagePath
            val signedThumb = signUrlIfNeeded(page.thumbPath)
            page.copy(imagePath = signedImage, thumbPath = signedThumb)
        }
    }

    private fun normalizeRemoteKey(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return url.substringBefore("?").trimEnd('/')
    }

    private fun extractImageName(url: String?): String? {
        val base = normalizeRemoteKey(url) ?: return null
        val lastSlash = maxOf(base.lastIndexOf('/'), base.lastIndexOf('\\'))
        val fileName = if (lastSlash >= 0) base.substring(lastSlash + 1) else base
        val nameWithoutExt = fileName.substringBeforeLast('.')
        return nameWithoutExt.ifBlank { fileName }
    }

    private fun isSameCloudImage(newUrl: String?, existingUrl: String?): Boolean {
        val newName = extractImageName(newUrl)
        val existingName = extractImageName(existingUrl)
        return !newName.isNullOrBlank() && newName == existingName
    }

    /**
     * 对 id_photo 文档优先保留本地标题，避免刷新时被远端默认标题（如“证件照”）覆盖。
     */
    private fun resolveMergedTitleForIdPhoto(
        incoming: DocumentEntity,
        existing: DocumentEntity?
    ): String {
        val isIdPhoto = incoming.docType == "id_photo" || existing?.docType == "id_photo"
        if (!isIdPhoto) return incoming.title

        val idPhotoId = incoming.idPhotoId ?: existing?.idPhotoId
        val customTitle = idPhotoId
            ?.let { idPhotoRepository.getCustomName(it) }
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (customTitle != null) {
            return customTitle
        }

        val localTitle = existing?.title?.trim().orEmpty()
        return if (localTitle.isNotBlank()) localTitle else incoming.title
    }

    private suspend fun cacheRemoteDocument(dto: DocumentDto): Document? {
        return runCatching {
            val entityFromDto = dto.toEntity()
            val incomingPages = dto.toPageEntities()

            android.util.Log.d("DocumentRepository", "========== 缓存远程文档 ${entityFromDto.id}: ${entityFromDto.title} ==========")
            android.util.Log.d("DocumentRepository", "  DTO pages 数量: ${dto.pages?.size ?: 0}")
            android.util.Log.d("DocumentRepository", "  转换后 pages 数量: ${incomingPages.size}")

            // 🔧 关键修复：检查是否已有相同 cloudId 的本地文档，避免重复记录
            val existingByCloudId = documentDao.getDocumentByCloudId(dto.id)
            val existingById = documentDao.getDocumentById(dto.id.toString())
            val existingByIdPhotoId = entityFromDto.idPhotoId?.let { idPhotoId ->
                documentDao.getDocumentByIdPhotoId(idPhotoId)
            }

            fun mergeLocalFormatCache(
                incoming: com.example.lumiscan.data.local.database.entity.DocumentEntity,
                existing: com.example.lumiscan.data.local.database.entity.DocumentEntity?
            ) = if (existing == null) {
                incoming
            } else {
                incoming.copy(
                    wordUrl = existing.wordUrl,
                    excelUrl = existing.excelUrl,
                    pdfUrl = existing.pdfUrl,
                    updatedAt = maxOf(incoming.updatedAt, existing.updatedAt)
                )
            }

            val entity = when {
                existingByCloudId != null -> {
                    // 找到了已上传的本地文档，复用其本地 ID，并保留 localFolderId
                    android.util.Log.d("DocumentRepository", "  🔗 找到已存在文档(by cloudId): ${existingByCloudId.id}, 保留localFolderId=${existingByCloudId.localFolderId}")
                    mergeLocalFormatCache(entityFromDto, existingByCloudId).copy(
                        id = existingByCloudId.id,
                        title = resolveMergedTitleForIdPhoto(entityFromDto, existingByCloudId),
                        localFolderId = existingByCloudId.localFolderId // 保留本地文件夹分类
                    )
                }
                existingById != null -> {
                    // 找到了同 ID 的文档，保留 localFolderId
                    android.util.Log.d("DocumentRepository", "  🔗 找到已存在文档(by id): ${existingById.id}, 保留localFolderId=${existingById.localFolderId}")
                    mergeLocalFormatCache(entityFromDto, existingById).copy(
                        title = resolveMergedTitleForIdPhoto(entityFromDto, existingById),
                        localFolderId = existingById.localFolderId // 保留本地文件夹分类
                    )
                }
                existingByIdPhotoId != null -> {
                    // 命中本地 id_photo 占位文档，复用该本地 ID，避免导出后出现两条记录
                    android.util.Log.d("DocumentRepository", "  🔗 找到已存在文档(by idPhotoId): ${existingByIdPhotoId.id}, idPhotoId=${existingByIdPhotoId.idPhotoId}")
                    mergeLocalFormatCache(entityFromDto, existingByIdPhotoId).copy(
                        id = existingByIdPhotoId.id,
                        title = resolveMergedTitleForIdPhoto(entityFromDto, existingByIdPhotoId),
                        localFolderId = existingByIdPhotoId.localFolderId
                    )
                }
                else -> {
                    // 新文档
                    android.util.Log.d("DocumentRepository", "  📄 新文档，使用 ID: ${entityFromDto.id}")
                    entityFromDto
                }
            }

            // 修正页面的 documentId 以匹配最终的文档 ID
            val fixedPages = incomingPages.map { it.copy(documentId = entity.id) }

            fixedPages.forEachIndexed { index, page ->
                android.util.Log.d("DocumentRepository", "    页面 ${index + 1}: id=${page.id}, docId=${page.documentId}, url=${page.imagePath.take(60)}")
            }

            // 🔧 查询现有页面：同时按 UUID id 和 cloudId 查询，避免遗漏旧数据
            val existingPagesByUUID = pageDao.getPagesByDocumentOnce(entity.id)
            val existingPagesByCloudId = if (entity.cloudId != null) {
                pageDao.getPagesByDocumentOnce(entity.cloudId.toString())
            } else {
                emptyList()
            }
            val existingPages = (existingPagesByUUID + existingPagesByCloudId).distinctBy { it.id }
            android.util.Log.d("DocumentRepository", "  已存在 pages 数量: ${existingPages.size} (byUUID=${existingPagesByUUID.size}, byCloudId=${existingPagesByCloudId.size})")

            // 合并：如果远端 URL 与已下载记录一致，保留本地路径；若 URL 变了，改用远端并重新下载
            val mergedPages = fixedPages.map { newPage ->
                val existing = existingPages.find { it.id == newPage.id || it.cloudId == newPage.cloudId }
                if (existing != null && existing.isDownloaded && !existing.imagePath.startsWith("http", ignoreCase = true)) {
                    val remoteUrl = newPage.ossUrl ?: newPage.imagePath
                    val existingRemote = existing.ossUrl ?: existing.imagePath.takeIf { it.startsWith("http", ignoreCase = true) }
                    val sameRemote = isSameCloudImage(remoteUrl, existingRemote) // 用文件名比对，避免签名变化导致误判
                    val normalizedRemote = normalizeRemoteKey(remoteUrl)
                    if (sameRemote) {
                        // URL 指向的远端文件未变，继续使用本地缓存，但更新远端URL字段
                        newPage.copy(
                            imagePath = existing.imagePath,
                            thumbPath = existing.thumbPath,
                            isDownloaded = true,
                            syncStatus = "synced",
                            isDirty = false,
                            ossUrl = normalizedRemote ?: existingRemote
                        )
                    } else {
                        // 远端有变动，改用新URL并触发重新下载
                        newPage.copy(
                            isDownloaded = false,
                            syncStatus = "pending",
                            isDirty = false,
                            ossUrl = normalizedRemote ?: remoteUrl
                        )
                    }
                } else {
                    val normalizedRemote = normalizeRemoteKey(newPage.ossUrl ?: newPage.imagePath)
                    newPage.copy(ossUrl = normalizedRemote ?: newPage.ossUrl)
                }
            }

            android.util.Log.d("DocumentRepository", "  合并后 pages 数量: ${mergedPages.size}")

            // 🔧 如果存在以 cloudId 为 id 的旧记录，删除它（避免重复）
            if (entity.cloudId != null && entity.id != entity.cloudId.toString()) {
                val oldDuplicateId = entity.cloudId.toString()
                val oldDuplicate = documentDao.getDocumentById(oldDuplicateId)
                if (oldDuplicate != null) {
                    android.util.Log.d("DocumentRepository", "  🗑️ 删除重复文档记录: $oldDuplicateId")
                    documentDao.deleteDocumentById(oldDuplicateId)
                }
            }

            documentDao.insertDocument(entity)
            android.util.Log.d("DocumentRepository", "  ✅ 已插入文档 ${entity.id} 到数据库")

            if (mergedPages.isNotEmpty()) {
                // 只有在远端给出了页面数据时才覆盖原有页面，避免列表接口返回 pages=null 时清空本地缓存
                // 🔧 同时删除 UUID id 和 cloudId 关联的旧页面，确保数据干净
                pageDao.deletePagesByDocument(entity.id)
                if (entity.cloudId != null) {
                    pageDao.deletePagesByDocument(entity.cloudId.toString())
                }
                pageDao.insertPages(mergedPages)
                android.util.Log.d("DocumentRepository", "  ✅ 已插入 ${mergedPages.size} 个页面到数据库")

                // 验证插入
                val verifyPages = pageDao.getPagesByDocumentOnce(entity.id)
                android.util.Log.d("DocumentRepository", "  🔍 验证：数据库中现有 ${verifyPages.size} 个页面")
            } else {
                android.util.Log.w("DocumentRepository", "  ⚠️ 远端未返回页面，保留现有本地页面缓存")
            }

            val domain = entity.toDomain(mergedPages)
            val signedPages = signPages(domain.pages)

            // 后台下载图片到本地，更新为本地路径
            val undownloadedCount = mergedPages.count { it.imagePath.startsWith("http", ignoreCase = true) && !it.isDownloaded }
            if (undownloadedCount > 0) {
                android.util.Log.d("DocumentRepository", "文档 ${entity.id} 有 $undownloadedCount 张图片需要下载，启动后台下载")
                ioScope.launch {
                    val result = downloadManager.downloadDocumentImages(entity.id)
                    result.onSuccess {
                        android.util.Log.d("DocumentRepository", "文档 ${entity.id} 图片下载完成")
                    }.onFailure { e ->
                        android.util.Log.e("DocumentRepository", "文档 ${entity.id} 图片下载失败: ${e.message}")
                    }
                }
            } else {
                android.util.Log.d("DocumentRepository", "文档 ${entity.id} 所有图片已下载")
            }

            val finalPageCount = if (entity.pageCount > 0) entity.pageCount else signedPages.size
            android.util.Log.d("DocumentRepository", "📊 文档 ${entity.id} 最终页数计算: " +
                "entity.pageCount=${entity.pageCount}, " +
                "signedPages.size=${signedPages.size}, " +
                "finalPageCount=$finalPageCount")

            if (finalPageCount == 0) {
                android.util.Log.e("DocumentRepository", "❌ 严重错误: 文档 ${entity.id} 最终页数为0! " +
                    "entity.pageCount=${entity.pageCount}, signedPages.size=${signedPages.size}")
            }

            domain.copy(
                pages = signedPages,
                pageCount = finalPageCount,
                isFavorite = resolveFavoriteState(entity.id, dto.isFavorite)
            )
        }.onFailure { e ->
            android.util.Log.e("DocumentRepository", "Failed to cache remote document ${dto.id}: ${e.message}", e)
        }.getOrNull()
    }

    private suspend fun cacheRemoteDocuments(dtos: List<DocumentDto>): List<Document> {
        if (dtos.isEmpty()) return emptyList()
        return dtos.mapNotNull { dto -> cacheRemoteDocument(dto) }
            .sortedByDescending { it.updatedAt }
    }

    private suspend fun loadCachedDocument(documentId: String): Document? {
        val cached = documentDao.getDocumentWithPages(documentId) ?: return null
        val domain = cached.toDomain()

        android.util.Log.d("DocumentRepository", "加载缓存文档 $documentId, 页面数: ${cached.pages.size}, pageCount: ${cached.document.pageCount}, cloudId: ${cached.document.cloudId}")

        // 🔧 优化缓存判断逻辑：
        // - 如果 pages 为空且 pageCount > 0，说明列表API没返回pages但文档有页面，需要从云端补全
        // - 如果 pages 为空且 pageCount == 0，说明文档确实没有页面（异常情况），也需要刷新
        // - 如果 pages 不为空，直接使用缓存
        val needFetchFromCloud = cached.pages.isEmpty() && cached.document.pageCount > 0

        if (needFetchFromCloud) {
            android.util.Log.w("DocumentRepository", "⚠️ 文档 $documentId 缓存页面为空但 pageCount=${cached.document.pageCount}，从云端补全")
            val token = SessionManager.token(context)
            if (!token.isNullOrEmpty()) {
                // 🔧 关键修复：使用 cloudId 调用 API（云端只认识 cloudId，不认识本地 UUID）
                val apiId = cached.document.cloudId?.toString() ?: documentId
                android.util.Log.d("DocumentRepository", "  使用 API ID: $apiId (cloudId=${cached.document.cloudId})")
                return fetchRemoteDocument(apiId, token)
            }
        }

        // 优先使用本地已下载的图片，避免每次都从云端加载
        val pages = domain.pages.mapIndexed { index, page ->
            val entity = cached.pages.getOrNull(index)
            android.util.Log.d("DocumentRepository", "  页面 ${page.order}: path=${page.imagePath.take(100)}, isDownloaded=${entity?.isDownloaded}, ossUrl=${entity?.ossUrl?.take(50)}")

            // 如果是本地路径，检查文件是否存在
            if (!page.imagePath.startsWith("http", ignoreCase = true)) {
                val localFile = File(page.imagePath)
                if (localFile.exists() && localFile.length() > 100) {
                    android.util.Log.d("DocumentRepository", "  ✅ 使用本地文件: ${page.imagePath}")
                    page
                } else {
                    android.util.Log.w("DocumentRepository", "  ⚠️ 本地文件不存在: ${page.imagePath}")
                    // 本地文件不存在，使用远程URL
                    val remoteUrl = entity?.ossUrl ?: page.imagePath
                    if (remoteUrl.startsWith("http", ignoreCase = true)) {
                        val signedUrl = signUrlIfNeeded(remoteUrl) ?: remoteUrl
                        page.copy(imagePath = signedUrl, thumbPath = signedUrl)
                    } else {
                        page
                    }
                }
            } else {
                // 如果是远程URL，签名后使用
                val signedImage = signUrlIfNeeded(page.imagePath) ?: page.imagePath
                val signedThumb = signUrlIfNeeded(page.thumbPath)
                android.util.Log.d("DocumentRepository", "  🌐 使用远程URL (已签名)")
                page.copy(imagePath = signedImage, thumbPath = signedThumb)
            }
        }

        // 始终触发下载检查（即使标记为已下载，也要验证文件是否真实存在）
        android.util.Log.d("DocumentRepository", "触发下载检查: $documentId")
        ioScope.launch {
            downloadManager.downloadDocumentImages(documentId)
        }

        val pageCount = if (domain.pageCount > 0) domain.pageCount else pages.size
        android.util.Log.d("DocumentRepository", "📊 加载缓存文档 $documentId 最终页数: " +
            "domain.pageCount=${domain.pageCount}, " +
            "pages.size=${pages.size}, " +
            "finalPageCount=$pageCount")

        if (pageCount == 0) {
            android.util.Log.e("DocumentRepository", "❌ 警告: 加载的文档 $documentId 页数为0!")
        }

        return domain.copy(
            pages = pages,
            pageCount = pageCount,
            isFavorite = resolveFavoriteState(domain.id)
        )
    }

    private suspend fun loadCachedDocuments(limit: Int): List<Document> {
        val cached = documentDao.getRecentDocumentsWithPages(limit)
        if (cached.isEmpty()) return emptyList()
        return cached.map { it.toDomain() }
            .map { doc ->
                val signed = signPages(doc.pages)
                val count = if (doc.pageCount > 0) doc.pageCount else signed.size
                doc.copy(
                    pages = signed,
                    pageCount = count,
                    isFavorite = resolveFavoriteState(doc.id)
                )
            }
            .sortedByDescending { it.updatedAt }
    }

    private suspend fun loadCachedDocumentsByFolder(folderId: String?): List<Document> {
        val flow = if (folderId == null) {
            documentDao.getAllDocumentsWithPages()
        } else {
            documentDao.getDocumentsWithPagesByFolder(folderId)
        }
        val cached = runCatching { flow.first() }.getOrDefault(emptyList())
        return cached.map { it.toDomain() }
            .map { doc ->
                val signed = signPages(doc.pages)
                val count = if (doc.pageCount > 0) doc.pageCount else signed.size
                doc.copy(
                    pages = signed,
                    pageCount = count,
                    isFavorite = resolveFavoriteState(doc.id)
                )
            }
            .sortedByDescending { it.updatedAt }
    }

    private suspend fun cacheLocalDocuments(documents: List<Document>) {
        if (documents.isEmpty()) return

        // 获取已存在的文档，保留其标题等用户修改的信息
        val existingDocs = documents.mapNotNull { doc ->
            documentDao.getDocumentById(doc.id)?.let { doc.id to it }
        }.toMap()

        val entities = documents.map { doc ->
            val existing = existingDocs[doc.id]
            val finalDoc = if (existing != null) {
                // 保留已存在文档的标题
                doc.copy(
                    title = existing.title,
                    isFavorite = favoriteStore.isFavorite(doc.id)
                )
            } else {
                doc.copy(isFavorite = favoriteStore.isFavorite(doc.id))
            }
            finalDoc.toEntity(syncStatus = "pending", isDirty = true)
        }
        val pages = documents.flatMap { doc ->
            doc.pages.map { page -> page.toEntity() }
        }

        documentDao.insertDocuments(entities)
        if (pages.isNotEmpty()) {
            pageDao.insertPages(pages)
        }
    }

    private suspend fun fetchRemoteRecentDocuments(limit: Int): List<Document> {
        val token = SessionManager.token(context) ?: return emptyList()
        return runCatching {
            val authHeader = "Bearer $token"
            val response = documentApi.getRecentDocuments(authHeader, limit)
            if (response.isSuccessful && response.body()?.code == 0) {
                val remoteList = response.body()?.data?.list ?: emptyList()
                cacheRemoteDocuments(remoteList)
            } else {
                emptyList()
            }
        }.getOrElse {
            it.printStackTrace()
            emptyList()
        }
    }

    private suspend fun fetchRemoteDocuments(
        folderId: String?,
        page: Int,
        pageSize: Int
    ): List<Document> {
        val token = SessionManager.token(context) ?: return emptyList()
        return runCatching {
            val authHeader = "Bearer $token"
            val response = documentApi.getDocuments(authHeader, folderId, page, pageSize)
            if (response.isSuccessful && response.body()?.code == 0) {
                val remoteList = response.body()?.data?.list ?: emptyList()
                cacheRemoteDocuments(remoteList)
            } else {
                emptyList()
            }
        }.getOrElse {
            it.printStackTrace()
            emptyList()
        }
    }

    /**
     * 分页获取云端所有文档（用于文档管理页面）
     * 直接调用 API，不混合本地数据，正确处理分页终止条件
     */
    suspend fun getAllDocumentsFromCloud(): List<Document> {
        val token = SessionManager.token(context) ?: return emptyList()
        val authHeader = "Bearer $token"
        val allDocuments = mutableListOf<Document>()
        var page = 1
        val pageSize = 50

        return runCatching {
            while (true) {
                val response = documentApi.getDocuments(authHeader, null, page, pageSize)
                if (response.isSuccessful && response.body()?.code == 0) {
                    val remoteList = response.body()?.data?.list ?: emptyList()
                    val pagination = response.body()?.data?.pagination

                    android.util.Log.d("DocumentRepository", "📥 第${page}页获取到 ${remoteList.size} 个文档 (总计: ${pagination?.total})")

                    // API 返回空列表，说明没有更多数据了
                    if (remoteList.isEmpty()) {
                        android.util.Log.d("DocumentRepository", "✅ API返回空列表，停止分页")
                        break
                    }

                    // 缓存到本地并转换为 Document
                    val documents = cacheRemoteDocuments(remoteList)
                    allDocuments.addAll(documents)

                    // 检查是否还有更多数据
                    val hasMore = pagination?.hasMore ?: (remoteList.size >= pageSize)
                    if (!hasMore) {
                        android.util.Log.d("DocumentRepository", "✅ 没有更多数据，停止分页")
                        break
                    }

                    page++
                } else {
                    android.util.Log.w("DocumentRepository", "⚠️ API请求失败: ${response.message()}")
                    break
                }
            }

            android.util.Log.d("DocumentRepository", "✅ 共获取 ${allDocuments.size} 个云端文档")
            allDocuments.sortedByDescending { it.updatedAt }
        }.getOrElse {
            android.util.Log.e("DocumentRepository", "获取所有云端文档失败: ${it.message}")
            emptyList()
        }
    }

    private suspend fun fetchRemoteDocument(id: String, token: String): Document? {
        android.util.Log.d("DocumentRepository", ">>> fetchRemoteDocument: 开始请求 GET /documents/$id")
        return runCatching {
            val authHeader = "Bearer $token"
            val response = documentApi.getDocument(authHeader, id)
            android.util.Log.d("DocumentRepository", "<<< fetchRemoteDocument: 响应码=${response.code()}, 成功=${response.isSuccessful}")
            if (response.isSuccessful && response.body()?.code == 0) {
                response.body()?.data?.let { dto ->
                    android.util.Log.d("DocumentRepository", "<<< fetchRemoteDocument: 获取到文档 id=${dto.id}, title=${dto.title}, pageCount=${dto.pageCount}, pages.size=${dto.pages?.size ?: 0}")
                    // 如果 pages 为空但 pageCount > 0，额外调用 /documents/:id/pages 获取页面列表
                    val finalDto = if (dto.pages.isNullOrEmpty() && dto.pageCount > 0) {
                        android.util.Log.d("DocumentRepository", ">>> fetchRemoteDocument: pages为空，额外请求 GET /documents/$id/pages")
                        val pagesResponse = documentApi.getDocumentPages(authHeader, id)
                        android.util.Log.d("DocumentRepository", "<<< fetchRemoteDocument: pages响应码=${pagesResponse.code()}")
                        if (pagesResponse.isSuccessful && pagesResponse.body()?.code == 0) {
                            val pagesData = pagesResponse.body()?.data
                            android.util.Log.d("DocumentRepository", "<<< fetchRemoteDocument: pagesData=${pagesData}, success=${pagesData?.success}, data.size=${pagesData?.data?.size ?: 0}")
                            val pages = pagesData?.pages  // 使用 pages 属性（内部返回 data 字段）
                            android.util.Log.d("DocumentRepository", "<<< fetchRemoteDocument: 获取到 ${pages?.size ?: 0} 个页面")
                            dto.copy(pages = pages)
                        } else {
                            android.util.Log.w("DocumentRepository", "获取页面列表失败: ${pagesResponse.body()?.message}")
                            dto
                        }
                    } else {
                        dto
                    }
                    cacheRemoteDocument(finalDto)
                }
            } else {
                android.util.Log.w("DocumentRepository", "<<< fetchRemoteDocument: 请求失败 code=${response.code()}, message=${response.body()?.message}")
                null
            }
        }.getOrElse {
            android.util.Log.e("DocumentRepository", "<<< fetchRemoteDocument: 异常 ${it.message}", it)
            null
        }
    }

    /**
     * 获取最近的文档列表（优先显示本地文档）
     */
    suspend fun getRecentDocuments(limit: Int = 10): List<Document> {
        return withContext(Dispatchers.IO) {
            // 1. 先加载缓存（Room）和本地文件夹中的文档
            val cached = loadCachedDocuments(limit)
            val localDocuments = scanRepository.getLocalDocuments().map { document ->
                document.copy(isFavorite = favoriteStore.isFavorite(document.id))
            }
            cacheLocalDocuments(localDocuments)
            val mergedLocal = (cached + localDocuments)
                .distinctBy { it.id }

            // 2. 尝试拉取远程数据并落库
            val remoteDocuments = fetchRemoteRecentDocuments(limit)

            // 3. 远程优先返回，否则使用本地缓存
            val combined = if (remoteDocuments.isNotEmpty()) {
                (remoteDocuments + mergedLocal)
                    .distinctBy { it.id }
                    .sortedByDescending { it.updatedAt }
            } else {
                mergedLocal.sortedByDescending { it.updatedAt }
            }

            combined.take(limit)
        }
    }

    /**
     * 仅获取本地文档列表
     */
    suspend fun getLocalDocuments(): List<Document> = withContext(Dispatchers.IO) {
        val cached = loadCachedDocuments(200)
        if (cached.isNotEmpty()) {
            return@withContext cached
        }

        val localDocuments = scanRepository.getLocalDocuments().map { document ->
            document.copy(isFavorite = favoriteStore.isFavorite(document.id))
        }
        cacheLocalDocuments(localDocuments)
        localDocuments
    }

    /**
     * 获取本地缓存中的全部文档（无数量限制）
     * 用于文档管理页等需要全量数据的场景。
     */
    suspend fun getAllCachedDocuments(): List<Document> = withContext(Dispatchers.IO) {
        val cached = runCatching { documentDao.getAllDocumentsWithPages().first() }
            .getOrDefault(emptyList())
        if (cached.isEmpty()) return@withContext emptyList()

        cached.map { it.toDomain() }
            .map { doc ->
                val signed = signPages(doc.pages)
                val count = if (doc.pageCount > 0) doc.pageCount else signed.size
                doc.copy(
                    pages = signed,
                    pageCount = count,
                    isFavorite = resolveFavoriteState(doc.id)
                )
            }
            .sortedByDescending { it.updatedAt }
    }

    /**
     * 获取文档列表
     */
    suspend fun getDocuments(folderId: String? = null, page: Int = 1, pageSize: Int = 20): List<Document> {
        return withContext(Dispatchers.IO) {
            val cached = loadCachedDocumentsByFolder(folderId)
            val remote = fetchRemoteDocuments(folderId, page, pageSize)

            val merged = if (remote.isNotEmpty()) {
                (remote + cached)
                    .distinctBy { it.id }
                    .sortedByDescending { it.updatedAt }
            } else {
                cached
            }

            if (pageSize > 0) merged.take(pageSize) else merged
        }
    }

    /**
     * 获取特定文件夹下的文档（使用 localFolderId，不受云端同步影响）
     * @param localFolderId 本地文件夹ID，null表示获取未分类的文档
     */
    suspend fun getDocumentsByFolder(localFolderId: String?): List<Document> {
        return withContext(Dispatchers.IO) {
            android.util.Log.d("DocumentRepository", "getDocumentsByFolder: localFolderId=$localFolderId")

            // 使用 localFolderId 查询（本地文件夹分类，不受云端同步影响）
            val cached = if (localFolderId != null) {
                documentDao.getDocumentsByLocalFolderOnce(localFolderId)
            } else {
                documentDao.getDocumentsByLocalFolderNullOnce()
            }

            android.util.Log.d("DocumentRepository", "getDocumentsByFolder: 查询到 ${cached.size} 条记录")
            cached.forEach { doc ->
                android.util.Log.d("DocumentRepository", "  - 文档: id=${doc.document.id}, title=${doc.document.title}, localFolderId=${doc.document.localFolderId}")
            }

            cached.map { it.toDomain() }
                .map { doc ->
                    val signed = signPages(doc.pages)
                    val count = if (doc.pageCount > 0) doc.pageCount else signed.size
                    doc.copy(
                        pages = signed,
                        pageCount = count,
                        isFavorite = resolveFavoriteState(doc.id)
                    )
                }
                .sortedByDescending { it.updatedAt }
        }
    }

    /**
     * 获取云端文件夹下的文档（使用云端 folderId）
     * @param folderId 云端文件夹ID，null表示获取未分类的文档
     * @param forceRefresh 是否强制从云端刷新
     */
    suspend fun getDocumentsByCloudFolder(folderId: String?, forceRefresh: Boolean = false): List<Document> {
        return withContext(Dispatchers.IO) {
            android.util.Log.d("DocumentRepository", "getDocumentsByCloudFolder: folderId=$folderId, forceRefresh=$forceRefresh")

            val token = SessionManager.token(context)

            // 如果已登录，从云端获取文档
            if (!token.isNullOrEmpty()) {
                val remoteDocuments = fetchRemoteDocuments(folderId, 1, 100)
                if (remoteDocuments.isNotEmpty()) {
                    android.util.Log.d("DocumentRepository", "getDocumentsByCloudFolder: 从云端获取到 ${remoteDocuments.size} 个文档")
                    return@withContext remoteDocuments
                }
            }

            // 未登录或云端获取失败，使用本地缓存
            val cached = if (folderId != null) {
                documentDao.getDocumentsByCloudFolderOnce(folderId)
            } else {
                documentDao.getDocumentsByCloudFolderNullOnce()
            }

            android.util.Log.d("DocumentRepository", "getDocumentsByCloudFolder: 本地缓存查询到 ${cached.size} 条记录")

            cached.map { it.toDomain() }
                .map { doc ->
                    val signed = signPages(doc.pages)
                    val count = if (doc.pageCount > 0) doc.pageCount else signed.size
                    doc.copy(
                        pages = signed,
                        pageCount = count,
                        isFavorite = resolveFavoriteState(doc.id)
                    )
                }
                .sortedByDescending { it.updatedAt }
        }
    }

    /**
     * 获取文档详情
     * @param forceRefresh 是否强制从云端刷新
     */
    suspend fun getDocument(id: String, forceRefresh: Boolean = false): Document? {
        return withContext(Dispatchers.IO) {
            val token = SessionManager.token(context)

            // 🔧 先查询本地数据库获取 cloudId（用于 API 调用）
            val localEntity = documentDao.getDocumentById(id)
            val apiId = localEntity?.cloudId?.toString() ?: id
            android.util.Log.d("DocumentRepository", "getDocument: localId=$id, cloudId=${localEntity?.cloudId}, apiId=$apiId")

            // 如果强制刷新且有token，直接从云端拉取
            if (forceRefresh && !token.isNullOrEmpty()) {
                android.util.Log.d("DocumentRepository", "强制刷新文档: $id (apiId=$apiId)")
                return@withContext fetchRemoteDocument(apiId, token)
            }

            // 先尝试加载缓存
            val cached = loadCachedDocument(id)

            if (cached != null) {
                // 检查缓存是否过期（5分钟）
                val cacheAge = System.currentTimeMillis() - cached.updatedAt
                val CACHE_VALID_DURATION = 5 * 60 * 1000L // 5分钟

                // 🔧 关键修复：如果缓存的 pages 为空但 pageCount > 0，需要从云端获取完整数据
                val needFetchPages = cached.pages.isEmpty() && cached.pageCount > 0

                if (needFetchPages && !token.isNullOrEmpty()) {
                    // pages 为空，强制从云端获取完整数据
                    android.util.Log.d("DocumentRepository", "缓存 pages 为空 (pageCount=${cached.pageCount})，强制从云端获取: $id")
                    val remoteDoc = fetchRemoteDocument(apiId, token)
                    return@withContext remoteDoc ?: cached
                } else if (cacheAge < CACHE_VALID_DURATION) {
                    // 缓存新鲜且有完整数据，直接返回
                    android.util.Log.d("DocumentRepository", "使用新鲜缓存 (${cacheAge/1000}秒前): $id, pages=${cached.pages.size}")
                    return@withContext cached
                } else if (!token.isNullOrEmpty()) {
                    // 缓存过期，后台刷新（使用 apiId）
                    android.util.Log.d("DocumentRepository", "缓存过期 (${cacheAge/1000}秒前)，后台刷新: $id (apiId=$apiId)")
                    ioScope.launch {
                        fetchRemoteDocument(apiId, token)
                    }
                }
                return@withContext cached
            }

            // 没有缓存，从云端拉取
            if (token.isNullOrEmpty()) {
                android.util.Log.w("DocumentRepository", "无缓存且未登录: $id")
                return@withContext null
            }

            android.util.Log.d("DocumentRepository", "无缓存，从云端拉取: $id (apiId=$apiId)")
            fetchRemoteDocument(apiId, token)
        }
    }

    /**
     * 获取文档页面列表
     * 用于获取 Word/Excel/PDF 类型文档的原始文件 URL
     * @param documentId 文档ID（云端ID）
     * @return 页面列表，如果失败返回空列表
     */
    suspend fun getDocumentPages(documentId: String): List<com.example.lumiscan.data.remote.dto.PageDto> {
        return withContext(Dispatchers.IO) {
            val token = SessionManager.token(context)
            if (token.isNullOrEmpty()) {
                android.util.Log.w("DocumentRepository", "getDocumentPages: 未登录")
                return@withContext emptyList()
            }

            try {
                val authHeader = "Bearer $token"
                val response = documentApi.getDocumentPages(authHeader, documentId)
                if (response.isSuccessful && response.body()?.code == 0) {
                    val pages = response.body()?.data?.pages ?: emptyList()
                    android.util.Log.d("DocumentRepository", "getDocumentPages: 获取到 ${pages.size} 个页面")
                    pages.forEach { page ->
                        android.util.Log.d("DocumentRepository", "  - page ${page.id}: imageUrl=${page.imageUrl.take(80)}")
                    }
                    return@withContext pages
                } else {
                    android.util.Log.w("DocumentRepository", "getDocumentPages: 获取失败 - ${response.body()?.message}")
                    return@withContext emptyList()
                }
            } catch (e: Exception) {
                android.util.Log.e("DocumentRepository", "getDocumentPages: 异常 - ${e.message}", e)
                return@withContext emptyList()
            }
        }
    }

    /**
     * 创建文档
     */
    suspend fun createDocument(title: String, folderId: Long?, imageUrls: List<String>): Document? {
        android.util.Log.d(
            "DocumentRepository",
            "createDocument placeholder -> title=$title, folderId=$folderId, images=${imageUrls.size}"
        )
        // TODO: 实现创建文档逻辑
        // 1. 构建CreateDocumentRequest
        // 2. 调用API创建文档
        // 3. 返回创建的文档
        return null
    }

    /**
     * 删除文档
     */
    suspend fun deleteDocument(id: String): Boolean {
        return try {
            val token = SessionManager.token(context) ?: return false
            val authHeader = "Bearer $token"
            val response = documentApi.deleteDocument(authHeader, id)
            response.isSuccessful && response.body()?.code == 0
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /**
     * 切换文档收藏状态
     */
    suspend fun toggleFavorite(documentId: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            val token = SessionManager.token(context)
            val remoteId = documentId.toLongOrNull()
            if (!token.isNullOrEmpty() && remoteId != null) {
                try {
                    val authHeader = "Bearer $token"
                    val response = documentApi.toggleFavorite(authHeader, documentId)
                    if (response.isSuccessful && response.body()?.code == 0) {
                        val newState = response.body()?.data?.isFavorite ?: false
                        favoriteStore.setFavorite(documentId, newState)
                        // 同步更新本地数据库
                        documentDao.updateFavoriteStatus(documentId, newState)
                        Result.success(newState)
                    } else {
                        Result.failure(Exception(response.body()?.message ?: "收藏操作失败"))
                    }
                } catch (e: Exception) {
                    Result.failure(e)
                }
            } else {
                val newState = favoriteStore.toggleLocalFavorite(documentId)
                // 同步更新本地数据库
                documentDao.updateFavoriteStatus(documentId, newState)
                Result.success(newState)
            }
        }
    }

    /**
     * 获取收藏文档列表（优先从云端获取，解决本地只缓存50个文档的限制问题）
     */
    suspend fun getFavoriteDocuments(): List<Document> {
        return withContext(Dispatchers.IO) {
            // 1. 优先尝试从云端获取收藏列表
            val remoteFavorites = fetchRemoteFavoriteDocuments()
            if (remoteFavorites.isNotEmpty()) {
                android.util.Log.d("DocumentRepository", "✅ 从云端获取到 ${remoteFavorites.size} 个收藏文档")
                return@withContext remoteFavorites
            }

            // 2. 云端获取失败时，使用本地缓存
            android.util.Log.d("DocumentRepository", "⚠️ 云端获取失败，使用本地缓存")
            val cached = documentDao.getFavoriteDocumentsOnce()
            if (cached.isEmpty()) return@withContext emptyList()

            cached.map { entity ->
                val pages = pageDao.getPagesByDocumentOnce(entity.id)
                val domain = entity.toDomain(pages)
                val signedPages = signPages(domain.pages)
                val count = if (domain.pageCount > 0) domain.pageCount else signedPages.size

                // 优先使用本地已下载的第一页作为封面（持久化）
                val localThumbnail = pages.sortedBy { it.order }.firstOrNull()?.let { firstPage ->
                    if (firstPage.isDownloaded && !firstPage.imagePath.startsWith("http", ignoreCase = true)) {
                        val file = File(firstPage.imagePath)
                        if (file.exists() && file.length() > 0) {
                            firstPage.thumbPath ?: firstPage.imagePath
                        } else null
                    } else null
                }

                domain.copy(
                    pages = signedPages,
                    pageCount = count,
                    isFavorite = true,
                    thumbnailUrl = localThumbnail ?: domain.thumbnailUrl
                )
            }.sortedByDescending { it.updatedAt }
        }
    }

    /**
     * 从云端获取收藏文档列表
     * 使用 isFavorite=true 参数过滤，支持分页获取所有收藏
     */
    private suspend fun fetchRemoteFavoriteDocuments(): List<Document> {
        val token = SessionManager.token(context) ?: return emptyList()
        return runCatching {
            val authHeader = "Bearer $token"
            val allFavorites = mutableListOf<Document>()
            var page = 1
            val pageSize = 50

            // 分页获取所有收藏文档
            while (true) {
                val response = documentApi.getDocuments(
                    authorization = authHeader,
                    folderId = null,
                    page = page,
                    pageSize = pageSize,
                    isFavorite = true
                )

                if (response.isSuccessful && response.body()?.code == 0) {
                    val remoteList = response.body()?.data?.list ?: emptyList()
                    if (remoteList.isEmpty()) break

                    // 缓存到本地并转换为 Document
                    val documents = cacheRemoteDocuments(remoteList)
                    allFavorites.addAll(documents.map { it.copy(isFavorite = true) })

                    // 如果返回数量少于请求数量，说明没有更多了
                    if (remoteList.size < pageSize) break
                    page++
                } else {
                    break
                }
            }

            allFavorites.sortedByDescending { it.updatedAt }
        }.getOrElse {
            android.util.Log.e("DocumentRepository", "获取云端收藏失败: ${it.message}")
            emptyList()
        }
    }

    /**
     * 获取收藏文档数量的 Flow
     */
    fun getFavoriteCountFlow(): kotlinx.coroutines.flow.Flow<Int> {
        return documentDao.getFavoriteCount()
    }
    
    /**
     * 批量删除文档（使用字符串ID，支持本地和云端）
     * @param documentIds 文档ID列表（字符串格式）
     * @return 操作结果
     */
    suspend fun batchDeleteDocumentsByStringIds(documentIds: List<String>): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                android.util.Log.d("DocumentRepository", "==================== 批量删除文档 ====================")
                android.util.Log.d("DocumentRepository", "📄 删除数量: ${documentIds.size}")
                android.util.Log.d("DocumentRepository", "📋 文档IDs: $documentIds")
                
                var cloudDeleteSuccess = false
                
                // 1. 尝试删除云端文档（如果已登录）
                // 只删除可以转换为Long的ID（云端文档）
                val cloudDocumentIds = documentIds.mapNotNull { it.toLongOrNull() }
                val token = SessionManager.token(context)
                
                // 如果有云端文档ID，必须先成功删除云端才能继续
                if (cloudDocumentIds.isNotEmpty()) {
                    if (token.isNullOrEmpty()) {
                        android.util.Log.e("DocumentRepository", "❌ 未登录，无法删除云端文档")
                        return@withContext Result.failure(Exception("Cloud delete requires login"))
                    }

                    try {
                        val authHeader = "Bearer $token"
                        val request = com.example.lumiscan.data.remote.dto.BatchDeleteRequest(cloudDocumentIds)

                        android.util.Log.d("DocumentRepository", "📡 尝试删除云端文档: $cloudDocumentIds")
                        val response = documentApi.batchDeleteDocuments(authHeader, request)

                        if (response.isSuccessful && response.body()?.code == 0) {
                            android.util.Log.d("DocumentRepository", "✅ 云端文档删除成功")
                            cloudDeleteSuccess = true
                        } else {
                            val errorMessage = response.body()?.message ?: "HTTP ${response.code()}"
                            android.util.Log.e("DocumentRepository", "❌ 云端删除失败: $errorMessage")
                            return@withContext Result.failure(Exception("Cloud delete failed: $errorMessage"))
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("DocumentRepository", "❌ 云端删除异常: ${e.message}")
                        return@withContext Result.failure(Exception("Cloud delete failed: ${e.message}"))
                    }
                } else {
                    android.util.Log.d("DocumentRepository", "ℹ️  没有云端文档ID，仅删除本地")
                }

                // 2. 删除本地文件和数据库记录（云端已成功或无云端ID）
                android.util.Log.d("DocumentRepository", "🗑️  开始清理本地数据...")
                
                documentIds.forEach { stringId ->
                    try {
                        val longId = stringId.toLongOrNull()
                        
                        // 2.1 如果是数字ID，查找并删除关联的本地文件
                        if (longId != null) {
                            val localFiles = localFileDao.getFilesByDocumentId(longId)
                            android.util.Log.d("DocumentRepository", "  - 文档 $stringId: 找到 ${localFiles.size} 个本地文件")
                            
                            localFiles.forEach { localFile ->
                                // 删除物理文件
                                val file = File(localFile.localPath)
                                if (file.exists()) {
                                    val deleted = file.delete()
                                    android.util.Log.d("DocumentRepository", "    删除文件: ${file.name} ${if (deleted) "✅" else "❌"}")
                                }
                                
                                // 删除数据库记录
                                localFileDao.delete(localFile)
                            }
                        }
                        
                        // 2.2 删除文档目录（通过文档标题/ID查找）
                        deleteDocumentDirectoryByStringId(stringId)
                        
                        // 2.3 删除数据库中的文档记录
                        documentDao.deleteDocumentById(stringId)
                        android.util.Log.d("DocumentRepository", "  - 文档 $stringId: 本地数据已清理 ✅")
                        
                    } catch (e: Exception) {
                        android.util.Log.e("DocumentRepository", "  - 文档 $stringId: 本地清理失败 - ${e.message}")
                    }
                }
                
                android.util.Log.d("DocumentRepository", "====================================================")
                android.util.Log.d("DocumentRepository", "✅ 删除完成")
                Result.success(Unit)
                
            } catch (e: Exception) {
                android.util.Log.e("DocumentRepository", "❌ 批量删除异常: ${e.message}", e)
                android.util.Log.d("DocumentRepository", "====================================================")
                Result.failure(e)
            }
        }
    }
    
    /**
     * 批量删除文档（支持本地和云端）- 旧方法，保留兼容性
     * @param documentIds 文档ID列表
     * @return 操作结果
     */
    @Deprecated("Use batchDeleteDocumentsByStringIds instead")
    suspend fun batchDeleteDocuments(documentIds: List<Long>): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                android.util.Log.d("DocumentRepository", "==================== 批量删除文档 ====================")
                android.util.Log.d("DocumentRepository", "📄 删除数量: ${documentIds.size}")
                android.util.Log.d("DocumentRepository", "📋 文档IDs: $documentIds")
                
                var cloudDeleteSuccess = false
                
                // 1. 尝试删除云端文档（如果已登录）
                val token = SessionManager.token(context)
                if (!token.isNullOrEmpty()) {
                    try {
                        val authHeader = "Bearer $token"
                        val request = com.example.lumiscan.data.remote.dto.BatchDeleteRequest(documentIds)
                        
                        android.util.Log.d("DocumentRepository", "📡 尝试删除云端文档...")
                        val response = documentApi.batchDeleteDocuments(authHeader, request)
                        
                        if (response.isSuccessful && response.body()?.code == 0) {
                            android.util.Log.d("DocumentRepository", "✅ 云端文档删除成功")
                            cloudDeleteSuccess = true
                        } else {
                            val errorMessage = response.body()?.message ?: "云端删除失败"
                            android.util.Log.w("DocumentRepository", "⚠️  云端删除失败: $errorMessage")
                        }
                    } catch (e: Exception) {
                        android.util.Log.w("DocumentRepository", "⚠️  云端删除异常: ${e.message}")
                    }
                } else {
                    android.util.Log.d("DocumentRepository", "ℹ️  未登录，跳过云端删除")
                }
                
                // 2. 删除本地文件和数据库记录（无论云端是否成功）
                android.util.Log.d("DocumentRepository", "🗑️  开始清理本地数据...")
                
                documentIds.forEach { docId ->
                    try {
                        // 2.1 查找并删除关联的本地文件
                        val localFiles = localFileDao.getFilesByDocumentId(docId)
                        android.util.Log.d("DocumentRepository", "  - 文档 $docId: 找到 ${localFiles.size} 个本地文件")
                        
                        localFiles.forEach { localFile ->
                            // 删除物理文件
                            val file = File(localFile.localPath)
                            if (file.exists()) {
                                val deleted = file.delete()
                                android.util.Log.d("DocumentRepository", "    删除文件: ${file.name} ${if (deleted) "✅" else "❌"}")
                            }
                            
                            // 删除数据库记录
                            localFileDao.delete(localFile)
                        }
                        
                        // 2.2 删除文档目录（如果存在）
                        deleteDocumentDirectory(docId)
                        
                        // 2.3 删除数据库中的文档记录
                        documentDao.deleteDocumentById(docId.toString())
                        android.util.Log.d("DocumentRepository", "  - 文档 $docId: 本地数据已清理 ✅")
                        
                    } catch (e: Exception) {
                        android.util.Log.e("DocumentRepository", "  - 文档 $docId: 本地清理失败 - ${e.message}")
                    }
                }
                
                android.util.Log.d("DocumentRepository", "====================================================")
                
                // 3. 返回结果
                if (cloudDeleteSuccess || token.isNullOrEmpty()) {
                    // 云端删除成功 或 未登录（仅本地删除）
                    android.util.Log.d("DocumentRepository", "✅ 删除完成")
                    Result.success(Unit)
                } else {
                    // 云端删除失败但本地已清理
                    android.util.Log.w("DocumentRepository", "⚠️  云端删除失败，但本地已清理")
                    Result.success(Unit) // 仍然返回成功，因为本地已删除
                }
                
            } catch (e: Exception) {
                android.util.Log.e("DocumentRepository", "❌ 批量删除异常: ${e.message}", e)
                android.util.Log.d("DocumentRepository", "====================================================")
                Result.failure(e)
            }
        }
    }
    
    /**
     * 删除文档目录（通过字符串ID）
     * 支持数字ID和文档标题字符串
     */
    private fun deleteDocumentDirectoryByStringId(documentId: String) {
        fun tryDelete(root: File?): Boolean {
            if (root == null || !root.exists()) return false

            val directMatchDir = File(root, documentId)
            if (directMatchDir.exists() && directMatchDir.isDirectory) {
                deleteRecursively(directMatchDir)
                android.util.Log.d("DocumentRepository", "    删除目录(直接匹配): ${directMatchDir.absolutePath} ✅")
                return true
            }

            root.listFiles()?.forEach { dir ->
                if (!dir.isDirectory) return@forEach
                val hasDocFiles = dir.listFiles()?.any { file -> file.name.startsWith("page_") } ?: false
                if (hasDocFiles && (dir.name == documentId || dir.name.contains(documentId))) {
                    deleteRecursively(dir)
                    android.util.Log.d("DocumentRepository", "    删除目录: ${dir.absolutePath} ✅")
                    return true
                }
            }
            return false
        }

        try {
            val internalRemoved = tryDelete(FileUtil.getDocumentsDir(context))
            val externalRemoved = tryDelete(context.getExternalFilesDir("Documents"))
            if (!internalRemoved && !externalRemoved) {
                android.util.Log.w("DocumentRepository", "未找到需要删除的目录: $documentId")
            }
        } catch (e: Exception) {
            android.util.Log.e("DocumentRepository", "删除文档目录失败: ${e.message}", e)
        }
    }

    
    /**
     * 删除文档目录（通过Long ID）- 旧方法
     */
    private fun deleteDocumentDirectory(documentId: Long) {
        deleteDocumentDirectoryByStringId(documentId.toString())
    }
    
    /**
     * 递归删除目录
     */
    private fun deleteRecursively(file: File) {
        if (file.isDirectory) {
            file.listFiles()?.forEach { child ->
                deleteRecursively(child)
            }
        }
        file.delete()
    }

    /**
     * 统一处理收藏状态：如果有服务端值，则以服务端为准，并同步本地收藏集
     */
    private fun resolveFavoriteState(documentId: String, serverValue: Boolean? = null): Boolean {
        return if (serverValue != null) {
            favoriteStore.setFavorite(documentId, serverValue)
            serverValue
        } else {
            favoriteStore.isFavorite(documentId)
        }
    }

    /**
     * 更新文档页面顺序和内容（仅本地）
     */
        /**
     * ??????????????+???
     */
    suspend fun updateDocumentPages(documentId: String, newImagePaths: List<String>): Boolean {
        val items = newImagePaths.map { path ->
            PageUpdateItem(
                cloudId = null,
                imagePath = path,
                thumbPath = path,
                originalImagePath = null
            )
        }
        return updateDocumentPagesWithItems(documentId, items)
    }

    /**
     * 更新页面：先立即写入本地 DB（调用方 await），再后台同步云端。
     * 返回后本地 DB 已是最新状态，onResume 读库不会回退。
     */
    suspend fun updateDocumentPagesWithItems(
        documentId: String,
        items: List<PageUpdateItem>,
        deletedCloudIds: List<Long> = emptyList()
    ): Boolean {
        return withContext(Dispatchers.IO) {
            android.util.Log.w("PAGE_TRACE", "【R0.updatePages】文档=$documentId, 新页数=${items.size}, 调用方传入待删cloudIds=$deletedCloudIds")

            val document = documentDao.getDocumentById(documentId)

            // ── 第一步：更新本地 DB（快速） ──

            scanRepository.updateDocumentPages(documentId, items.map { it.imagePath })

            val pageEntities = items.mapIndexed { index, item ->
                val imagePath = item.imagePath
                val thumbPath = item.thumbPath ?: imagePath
                val pageId = item.cloudId?.toString() ?: "${documentId}_${index + 1}"
                PageEntity(
                    id = pageId,
                    documentId = documentId,
                    imagePath = imagePath,
                    thumbPath = thumbPath,
                    order = index + 1,
                    cloudId = item.cloudId,
                    isDownloaded = !imagePath.startsWith("http", ignoreCase = true),
                    syncStatus = if (item.cloudId != null) "synced" else "pending",
                    isDirty = item.cloudId == null,
                    originalImagePath = item.originalImagePath
                )
            }

            pageDao.replacePagesByDocument(documentId, pageEntities)

            if (document != null) {
                documentDao.insertDocument(document.copy(
                    pageCount = pageEntities.size,
                    updatedAt = System.currentTimeMillis(),
                    isDirty = true,
                    syncStatus = "pending"
                ))
            }

            // ── 第二步：后台同步云端 ──

            val cloudDocumentId = document?.cloudId ?: documentId.toLongOrNull()
            if (document != null && SessionManager.isLoggedIn(context) && cloudDocumentId != null) {
                syncPagesToCloudInBackground(document, cloudDocumentId, items, pageEntities, deletedCloudIds)
            }

            true
        }
    }

    /**
     * 后台同步页面变更到云端：上传新页面、删除已移除页面、同步排序。
     * 失败不影响本地状态，下次同步时会重试。
     */
    private fun syncPagesToCloudInBackground(
        document: DocumentEntity,
        cloudDocumentId: Long,
        items: List<PageUpdateItem>,
        pageEntities: List<PageEntity>,
        deletedCloudIds: List<Long>
    ) {
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            try {
                android.util.Log.w("PAGE_TRACE", "【R1.后台云端同步开始】docCloudId=$cloudDocumentId, 当前页数=${items.size}, 待删cloudIds=$deletedCloudIds")

                val token = SessionManager.token(context)
                val authHeader = token?.let { "Bearer $it" }
                val updatedDoc = document.copy(cloudId = cloudDocumentId)

                // ── 1. 直接用 cloudId 调用云端删除 API（不依赖本地 DB） ──
                if (deletedCloudIds.isNotEmpty() && authHeader != null) {
                    for (pageCloudId in deletedCloudIds) {
                        val resp = runCatching {
                            documentApi.deletePage(authHeader, cloudDocumentId.toString(), pageCloudId.toString())
                        }
                        val success = resp.getOrNull()?.let { it.isSuccessful && it.body()?.code == 0 } ?: false
                        android.util.Log.w("PAGE_TRACE", "【R2.删除页面】cloudId=$pageCloudId, 成功=$success, 异常=${resp.exceptionOrNull()?.message}")
                    }
                }

                // ── 2. 为没有 cloudId 的页面创建云端记录 ──
                val updatedItems = ensureCloudPages(cloudDocumentId, items)
                val newCloudIds = updatedItems.mapNotNull { it.cloudId }
                if (newCloudIds.size > items.mapNotNull { it.cloudId }.size) {
                    val refreshedEntities = updatedItems.mapIndexed { index, item ->
                        val pageId = item.cloudId?.toString() ?: "${document.id}_${index + 1}"
                        PageEntity(
                            id = pageId,
                            documentId = document.id,
                            imagePath = item.imagePath,
                            thumbPath = item.thumbPath ?: item.imagePath,
                            order = index + 1,
                            cloudId = item.cloudId,
                            isDownloaded = !item.imagePath.startsWith("http", ignoreCase = true),
                            syncStatus = if (item.cloudId != null) "synced" else "pending",
                            isDirty = item.cloudId == null,
                            originalImagePath = item.originalImagePath
                        )
                    }
                    pageDao.replacePagesByDocument(document.id, refreshedEntities)
                }

                // ── 3. 同步页面排序到云端 ──
                val latestPages = pageDao.getPagesByDocumentOnce(document.id)
                val reorderResult = runCatching { syncPageOrderToCloud(updatedDoc, latestPages) }
                android.util.Log.w("PAGE_TRACE", "【R3.云端排序结果】成功=${reorderResult.isSuccess}, 异常=${reorderResult.exceptionOrNull()?.message}")

                android.util.Log.w("PAGE_TRACE", "【R4.后台云端同步完成】")
            } catch (e: Exception) {
                android.util.Log.w("PAGE_TRACE", "【R5.云端同步失败】${e.message}")
            }
        }
    }

    private suspend fun ensureCloudPages(
        cloudDocumentId: Long,
        items: List<PageUpdateItem>
    ): List<PageUpdateItem> {
        if (items.isEmpty()) return items
        val token = SessionManager.token(context) ?: return items
        val updated = items.toMutableList()
        for (index in updated.indices) {
            val item = updated[index]
            if (item.cloudId != null) continue

            val processedUrl = resolveRemoteUrl(item.imagePath) ?: continue
            val originalUrl = resolveRemoteUrl(item.originalImagePath) ?: processedUrl
            val addResponse = documentApi.addPage(
                "Bearer $token",
                cloudDocumentId.toString(),
                CreatePageRequest(
                    imageUrl = processedUrl,
                    order = -1,
                    originalImageUrl = originalUrl,
                    processedUrl = processedUrl,
                    thumbnailUrl = processedUrl
                )
            )

            if (addResponse.isSuccessful && addResponse.body()?.code == 0) {
                val pageId = addResponse.body()?.data?.data?.pageId
                if (pageId != null) {
                    updated[index] = item.copy(
                        cloudId = pageId,
                        originalImagePath = originalUrl
                    )
                }
            } else {
                android.util.Log.w("DocumentRepository", "新增页面失败: code=${addResponse.code()}, message=${addResponse.body()?.message}")
            }
        }
        return updated
    }

    private suspend fun resolveRemoteUrl(path: String?): String? {
        if (path.isNullOrBlank()) return null
        if (path.startsWith("http", ignoreCase = true)) {
            return normalizeRemoteKey(path) ?: path
        }
        val uploadResult = uploadManager.uploadFile(path, LocalFileEntity.TYPE_IMAGE)
        if (uploadResult.isFailure) {
            android.util.Log.w("DocumentRepository", "上传页面图片失败: ${uploadResult.exceptionOrNull()?.message}")
            return null
        }
        return uploadResult.getOrThrow().ossUrl
    }

    private suspend fun fetchServerPagesForDocument(
        documentId: String,
        cloudDocumentId: Long
    ): List<PageEntity> {
        val token = SessionManager.token(context) ?: return emptyList()
        return try {
            val authHeader = "Bearer $token"
            val response = documentApi.getDocumentPages(authHeader, cloudDocumentId.toString())
            if (!response.isSuccessful || response.body()?.code != 0) {
                android.util.Log.w(
                    "DocumentRepository",
                    "获取云端页面失败: code=${response.code()}, message=${response.body()?.message}"
                )
                emptyList()
            } else {
                val serverPages = response.body()?.data?.pages ?: emptyList()
                serverPages.mapNotNull { page ->
                    page.toEntity(documentId)?.copy(
                        originalImagePath = page.originalImage,
                        ossThumbnailUrl = page.thumbnailUrl
                    )
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("DocumentRepository", "获取云端页面异常: ${e.message}")
            emptyList()
        }
    }

    /**
     * 保存单页编辑结果，并同步到云端（若已登录且有云端ID）
     */
    suspend fun saveEditedPage(
        documentId: String,
        imagePaths: List<String>,
        editedIndex: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val targetId = documentId.ifBlank { return@withContext Result.failure(Exception("文档ID为空")) }
        if (editedIndex !in imagePaths.indices) {
            return@withContext Result.failure(Exception("无效的页面索引"))
        }

        val existingPages = pageDao.getPagesByDocumentOnce(targetId)
        val document = documentDao.getDocumentById(targetId)
            ?: return@withContext Result.failure(Exception("文档不存在"))

        val pageEntities = imagePaths.mapIndexed { index, path ->
            val existing = existingPages.getOrNull(index)
            val changed = index == editedIndex || (existing != null && existing.imagePath != path)
            (existing ?: PageEntity(
                id = "${targetId}_${index + 1}",
                documentId = targetId,
                imagePath = path,
                thumbPath = path,
                order = index + 1
            )).copy(
                imagePath = path,
                thumbPath = path,
                order = index + 1,
                isDirty = changed,
                syncStatus = if (changed) "pending" else existing?.syncStatus ?: "pending",
                isDownloaded = true
            )
        }

        pageDao.deletePagesByDocument(targetId)
        pageDao.insertPages(pageEntities)

        val updatedEntity = document.copy(
            pageCount = imagePaths.size,
            updatedAt = System.currentTimeMillis(),
            isDirty = true,
            syncStatus = "pending"
        )
        documentDao.insertDocument(updatedEntity)

        val needCloudSync = SessionManager.isLoggedIn(context) && updatedEntity.cloudId != null
        val cloudSynced = if (needCloudSync) {
            syncEditedPageToCloud(updatedEntity, pageEntities, editedIndex)
        } else {
            false
        }

        if (needCloudSync && !cloudSynced) {
            Result.failure(Exception("云端同步失败"))
        } else {
            Result.success(Unit)
        }
    }

    private suspend fun syncEditedPageToCloud(
        document: DocumentEntity,
        updatedPages: List<PageEntity>,
        editedIndex: Int
    ): Boolean {
        val token = SessionManager.token(context) ?: return false
        val cloudDocumentId = document.cloudId ?: document.id.toLongOrNull() ?: return false
        val targetPage = updatedPages.getOrNull(editedIndex) ?: return false
        val authHeader = "Bearer $token"
        val targetOrder = editedIndex + 1 // 1-indexed order

        android.util.Log.d("DocumentRepository", "=== 同步编辑页面到云端 ===")
        android.util.Log.d("DocumentRepository", "文档ID: $cloudDocumentId, 编辑索引: $editedIndex, 目标order: $targetOrder")

        // 1. 先从服务器获取当前文档的页面列表，找到要替换的页面的真实cloudId
        // 注意：getDocument API 不返回 pages，需要调用 getDocumentPages API
        val pagesResponse = documentApi.getDocumentPages(authHeader, cloudDocumentId.toString())
        if (!pagesResponse.isSuccessful) {
            android.util.Log.e("DocumentRepository", "获取服务器页面列表失败 (HTTP ${pagesResponse.code()})，中止同步以避免重复页面")
            return false
        }
        val apiResponse = pagesResponse.body()
        if (apiResponse?.code != 0) {
            android.util.Log.e("DocumentRepository", "获取服务器页面列表失败 (code=${apiResponse?.code}, message=${apiResponse?.message})，中止同步以避免重复页面")
            return false
        }
        // ApiResponse.data 是 DocumentPagesResponse，它的 pages 属性返回页面列表
        val serverPages = apiResponse.data?.pages ?: emptyList()

        android.util.Log.d("DocumentRepository", "服务器页面数: ${serverPages.size}")
        serverPages.forEachIndexed { idx, p ->
            android.util.Log.d("DocumentRepository", "  服务器页面[$idx]: id=${p.id}, order=${p.order}")
        }

        // 找到服务器上order等于targetOrder的页面，或者按索引匹配
        var serverPageToReplace = serverPages.find { it.order == targetOrder }

        // 如果按order找不到，尝试按索引匹配（服务器可能使用0-indexed或1-indexed）
        if (serverPageToReplace == null && serverPages.isNotEmpty()) {
            // 尝试按索引匹配
            serverPageToReplace = serverPages.getOrNull(editedIndex)
            if (serverPageToReplace != null) {
                android.util.Log.d("DocumentRepository", "按order未找到，使用索引匹配: index=$editedIndex, pageId=${serverPageToReplace.id}")
            }
        }

        // 确定要删除的页面ID - 必须从服务器获取，不能使用本地数据
        val realCloudPageId = serverPageToReplace?.id

        android.util.Log.d("DocumentRepository", "要替换的页面 cloudId: $realCloudPageId (服务器页面: ${serverPageToReplace?.id})")

        // 关键检查：必须找到要删除的页面ID，否则中止操作以避免重复页面
        if (realCloudPageId == null) {
            android.util.Log.e("DocumentRepository", "无法确定要替换的页面ID，中止同步以避免重复页面")
            return false
        }

        // 2. 上传新图片到OSS
        val uploadResult = uploadManager.uploadFile(
            localFilePath = targetPage.imagePath,
            fileType = LocalFileEntity.TYPE_IMAGE
        )
        if (uploadResult.isFailure) {
            android.util.Log.e("DocumentRepository", "图片上传失败: ${uploadResult.exceptionOrNull()?.message}")
            return false
        }
        val ossUrl = uploadResult.getOrThrow().ossUrl
        android.util.Log.d("DocumentRepository", "图片上传成功: $ossUrl")

        // 3. 先删除旧页面（必须先删除，否则order会冲突）
        android.util.Log.d("DocumentRepository", "删除旧页面: $realCloudPageId")
        val deleteResponse = documentApi.deletePage(authHeader, cloudDocumentId.toString(), realCloudPageId.toString())
        if (!deleteResponse.isSuccessful || deleteResponse.body()?.code != 0) {
            val errorCode = deleteResponse.code()
            val errorMessage = deleteResponse.body()?.message ?: deleteResponse.message()
            android.util.Log.e("DocumentRepository", "删除旧页面失败: code=$errorCode, message=$errorMessage")
            // 只有当页面确实不存在时（404）才继续，其他错误应该中止
            if (errorCode != 404) {
                android.util.Log.e("DocumentRepository", "删除失败且非404，中止同步以避免重复页面")
                return false
            }
            android.util.Log.w("DocumentRepository", "页面可能已不存在(404)，继续添加新页面")
        } else {
            android.util.Log.d("DocumentRepository", "删除旧页面成功")
            // 等待服务器数据库事务完成，避免 order 唯一键冲突
            kotlinx.coroutines.delay(300)
        }

        // 4. 添加新页面（使用目标order）
        android.util.Log.d("DocumentRepository", "添加新页面，order: $targetOrder")
        val addResponse = documentApi.addPage(
            authHeader,
            cloudDocumentId.toString(),
            CreatePageRequest(imageUrl = ossUrl, order = targetOrder)
        )
        if (!addResponse.isSuccessful || addResponse.body()?.code != 0) {
            android.util.Log.e("DocumentRepository", "添加新页面失败: ${addResponse.body()?.message}, error: ${addResponse.errorBody()?.string()}")
            return false
        }
        val addData = addResponse.body()?.data
        val newPageId = addData?.data?.pageId
        android.util.Log.d("DocumentRepository", "添加新页面成功，新pageId: $newPageId")

        val now = System.currentTimeMillis()

        val finalPages = updatedPages.mapIndexed { index, page ->
            if (index == editedIndex) {
                page.copy(
                    id = newPageId?.toString() ?: page.id,
                    cloudId = newPageId ?: page.id.toLongOrNull(),
                    ossUrl = ossUrl,
                    ossThumbnailUrl = ossUrl,
                    syncStatus = "synced",
                    isDirty = false,
                    isDownloaded = true,
                    cloudUpdatedAt = now,
                    order = targetOrder
                )
            } else {
                page.copy(order = index + 1)
            }
        }

        pageDao.deletePagesByDocument(document.id)
        pageDao.insertPages(finalPages)

        documentDao.insertDocument(
            document.copy(
                updatedAt = now,
                lastSyncedAt = now,
                cloudUpdatedAt = now,
                syncStatus = "synced",
                isDirty = false
            )
        )
        android.util.Log.d("DocumentRepository", "=== 同步完成 ===")
        return true
    }

    private suspend fun syncPageOrderToCloud(
        document: DocumentEntity,
        pages: List<PageEntity>
    ): Boolean {
        val token = SessionManager.token(context) ?: return false
        val cloudDocumentId = document.cloudId ?: document.id.toLongOrNull() ?: return false
        val authHeader = "Bearer $token"

        android.util.Log.d("DocumentRepository", "=== 同步页面排序到云端 ===")
        android.util.Log.d("DocumentRepository", "文档ID: $cloudDocumentId, 页面数: ${pages.size}")

        // 先尝试从本地获取 cloudId
        var pageIds = pages.mapNotNull { it.cloudId }

        // 如果本地页面缺少 cloudId，从服务器获取真实的 cloudId
        if (pageIds.size != pages.size) {
            android.util.Log.d("DocumentRepository", "本地页面缺少 cloudId，从服务器获取...")
            val pageKeyToCloudId = fetchServerPageIdMap(authHeader, cloudDocumentId)

            android.util.Log.d("DocumentRepository", "服务器页面数: ${pageKeyToCloudId.size}")

            // 根据 ossUrl 匹配获取 cloudId，按新排序顺序构建 pageIds
            pageIds = pages.mapNotNull { page ->
                page.cloudId ?: buildPageKeys(page).firstNotNullOfOrNull { key ->
                    pageKeyToCloudId[key]
                }
            }

            android.util.Log.d("DocumentRepository", "匹配后的 pageIds: $pageIds")
        }

        if (pageIds.size != pages.size) {
            android.util.Log.w("DocumentRepository", "无法获取所有页面的 cloudId，跳过云端同步")
            return false
        }

        val response = documentApi.reorderPages(
            authHeader,
            cloudDocumentId.toString(),
            ReorderPagesRequest(pageIds)
        )

        android.util.Log.d("DocumentRepository", "reorderPages 响应: ${response.isSuccessful}, code: ${response.body()?.code}")

        if (response.isSuccessful && response.body()?.code == 0) {
            val now = System.currentTimeMillis()
            pageDao.insertPages(pages.map { it.copy(isDirty = false, syncStatus = "synced") })
            documentDao.insertDocument(
                document.copy(
                    lastSyncedAt = now,
                    cloudUpdatedAt = now,
                    syncStatus = "synced",
                    isDirty = false,
                    updatedAt = now
                )
            )
            android.util.Log.d("DocumentRepository", "=== 页面排序同步完成 ===")
            return true
        }
        return false
    }

    private suspend fun syncDeletedPagesToCloud(
        document: DocumentEntity,
        removedPages: List<PageEntity>
    ): Boolean {
        if (removedPages.isEmpty()) {
            return true
        }

        val token = SessionManager.token(context) ?: return false
        val cloudDocumentId = document.cloudId ?: document.id.toLongOrNull() ?: return false
        val authHeader = "Bearer $token"

        val pageKeyToCloudId = if (removedPages.any { it.cloudId == null }) {
            fetchServerPageIdMap(authHeader, cloudDocumentId)
        } else {
            emptyMap()
        }

        var allDeleted = true
        removedPages.forEach { page ->
            val pageId = page.cloudId ?: buildPageKeys(page).firstNotNullOfOrNull { key ->
                pageKeyToCloudId[key]
            }

            if (pageId == null) {
                android.util.Log.w("DocumentRepository", "删除页面失败：无法匹配 cloudId, path=${page.imagePath}")
                allDeleted = false
                return@forEach
            }

            val response = documentApi.deletePage(
                authHeader,
                cloudDocumentId.toString(),
                pageId.toString()
            )
            val success = response.isSuccessful && response.body()?.code == 0
            if (!success) {
                android.util.Log.w("DocumentRepository", "删除页面失败：pageId=$pageId, code=${response.body()?.code}")
                allDeleted = false
            }
        }

        return allDeleted
    }

    private fun buildServerPageIdMap(pages: List<PageDto>): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        pages.forEach { page ->
            buildServerPageKeys(page).forEach { key ->
                result.putIfAbsent(key, page.id)
            }
        }
        return result
    }

    private fun buildServerPageKeys(page: PageDto): Set<String> {
        return listOfNotNull(
            page.imageUrl.takeIf { it.isNotBlank() },
            page.processedImage?.takeIf { it.isNotBlank() },
            page.aiOptimizedImage?.takeIf { it.isNotBlank() },
            page.originalImage?.takeIf { it.isNotBlank() },
            page.thumbnailUrl?.takeIf { it.isNotBlank() }
        ).mapNotNull { normalizeRemoteKey(it) }.toSet()
    }

    private fun buildFormatPageIdMap(pages: List<ExportDto.FormatPageDto>): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        pages.forEach { page ->
            buildFormatPageKeys(page).forEach { key ->
                result.putIfAbsent(key, page.id)
            }
        }
        return result
    }

    private fun buildFormatPageKeys(page: ExportDto.FormatPageDto): Set<String> {
        return listOfNotNull(
            page.processedImage?.takeIf { it.isNotBlank() },
            page.aiOptimizedImage?.takeIf { it.isNotBlank() },
            page.originalImage?.takeIf { it.isNotBlank() },
            page.thumbnail?.takeIf { it.isNotBlank() }
        ).mapNotNull { normalizeRemoteKey(it) }.toSet()
    }

    private suspend fun fetchServerPageIdMap(
        authHeader: String,
        cloudDocumentId: Long
    ): Map<String, Long> {
        val formatsResponse = documentApi.getDocumentFormats(
            authHeader,
            cloudDocumentId.toString(),
            true
        )
        if (formatsResponse.isSuccessful && formatsResponse.body()?.code == 0) {
            val formatPages = formatsResponse.body()?.data?.getPages().orEmpty()
            if (formatPages.isNotEmpty()) {
                return buildFormatPageIdMap(formatPages)
            }
        }

        val serverDocResponse = documentApi.getDocument(authHeader, cloudDocumentId.toString())
        if (serverDocResponse.isSuccessful && serverDocResponse.body()?.code == 0) {
            val serverPages = serverDocResponse.body()?.data?.pages ?: emptyList()
            if (serverPages.isNotEmpty()) {
                return buildServerPageIdMap(serverPages)
            }
        }

        return emptyMap()
    }

    private fun buildPageKeys(page: PageEntity): Set<String> {
        return listOfNotNull(
            page.imagePath.takeIf { it.isNotBlank() },
            page.ossUrl?.takeIf { it.isNotBlank() },
            page.thumbPath?.takeIf { it.isNotBlank() },
            page.ossThumbnailUrl?.takeIf { it.isNotBlank() }
        ).mapNotNull { normalizeRemoteKey(it) }.toSet()
    }

    private suspend fun syncFormatsCacheTitleAfterRename(
        localDocumentId: String,
        cloudDocumentId: String?,
        newTitle: String
    ) {
        val targetIds = linkedSetOf<String>()
        if (localDocumentId.isNotBlank()) {
            targetIds.add(localDocumentId)
        }
        if (!cloudDocumentId.isNullOrBlank()) {
            targetIds.add(cloudDocumentId)
        }
        if (targetIds.isEmpty()) return

        val updatedAt = System.currentTimeMillis()
        targetIds.forEach { targetId ->
            documentFormatsDao.updateTitle(
                documentId = targetId,
                newTitle = newTitle,
                updatedAt = updatedAt
            )
        }
    }

    /**
     * 重命名文档
     * @param documentId 文档ID
     * @param newTitle 新标题
     * @return 操作结果
     */
    suspend fun renameDocument(documentId: String, newTitle: String): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                // 更新本地数据库
                val document = documentDao.getDocumentById(documentId)
                if (document != null) {
                    val updatedDocument = document.copy(
                        title = newTitle,
                        updatedAt = System.currentTimeMillis(),
                        isDirty = true,
                        syncStatus = "pending"
                    )
                    documentDao.insertDocument(updatedDocument)
                }

                // 如果已登录且有云端ID，同步到云端
                val token = SessionManager.token(context)
                val cloudId = document?.cloudId ?: documentId.toLongOrNull()
                syncFormatsCacheTitleAfterRename(
                    localDocumentId = documentId,
                    cloudDocumentId = cloudId?.toString(),
                    newTitle = newTitle
                )

                if (!token.isNullOrEmpty() && cloudId != null) {
                    try {
                        val authHeader = "Bearer $token"
                        val request = com.example.lumiscan.data.remote.dto.UpdateDocumentRequest(title = newTitle)
                        // 使用 cloudId 调用云端API（云端只认识 cloudId，不认识本地 UUID）
                        val response = documentApi.updateDocument(authHeader, cloudId.toString(), request)

                        if (response.isSuccessful && response.body()?.code == 0) {
                            // 更新同步状态
                            document?.let {
                                val syncedDocument = it.copy(
                                    title = newTitle,
                                    updatedAt = System.currentTimeMillis(),
                                    lastSyncedAt = System.currentTimeMillis(),
                                    isDirty = false,
                                    syncStatus = "synced"
                                )
                                documentDao.insertDocument(syncedDocument)
                            }
                            android.util.Log.d("DocumentRepository", "文档重命名成功(云端同步): $documentId -> $newTitle")
                        } else {
                            android.util.Log.w("DocumentRepository", "云端重命名失败: ${response.body()?.message}")
                        }
                    } catch (e: Exception) {
                        android.util.Log.w("DocumentRepository", "云端重命名异常: ${e.message}")
                    }
                }

                Result.success(newTitle)
            } catch (e: Exception) {
                android.util.Log.e("DocumentRepository", "重命名失败: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    /**
     * 移动文档到指定本地文件夹（使用 localFolderId，不受云端同步影响）
     * @param documentIds 文档ID列表
     * @param localFolderId 目标本地文件夹ID（null表示未分类）
     * @return 操作结果
     */
    suspend fun moveDocuments(documentIds: List<String>, localFolderId: String?): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                android.util.Log.d("DocumentRepository", "移动文档: ${documentIds.size}个 -> 本地文件夹 $localFolderId")
                android.util.Log.d("DocumentRepository", "文档IDs: $documentIds")

                // 使用 localFolderId 更新本地数据库（不影响云端同步的 folderId）
                documentDao.moveDocumentsToLocalFolder(documentIds, localFolderId)

                // 验证更新是否成功
                documentIds.forEach { docId ->
                    val doc = documentDao.getDocumentById(docId)
                    android.util.Log.d("DocumentRepository", "验证: 文档 $docId 的 localFolderId = ${doc?.localFolderId}")
                }

                android.util.Log.d("DocumentRepository", "文档移动成功（本地文件夹分类）")
                Result.success(Unit)
            } catch (e: Exception) {
                android.util.Log.e("DocumentRepository", "移动文档失败: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    /**
     * 获取指定文件夹下的文档数量
     * @param folderId 文件夹ID
     * @return 文档数量
     */
    suspend fun getDocumentCountByFolder(folderId: String?): Int {
        return withContext(Dispatchers.IO) {
            try {
                val documents = documentDao.getDocumentsWithPagesByFolderOnce(folderId)
                documents.size
            } catch (e: Exception) {
                android.util.Log.e("DocumentRepository", "获取文档数量失败: ${e.message}", e)
                0
            }
        }
    }

    /**
     * 获取所有本地文件夹的文档数量（使用 localFolderId）
     * @return 本地文件夹ID到文档数量的映射
     */
    suspend fun getAllFolderDocumentCounts(): Map<String, Int> {
        return withContext(Dispatchers.IO) {
            try {
                val allDocuments = documentDao.getAllDocumentsOnce()
                allDocuments.groupBy { it.localFolderId ?: "uncategorized" }
                    .mapValues { it.value.size }
            } catch (e: Exception) {
                android.util.Log.e("DocumentRepository", "获取文件夹文档数量失败: ${e.message}", e)
                emptyMap()
            }
        }
    }
}
