package com.example.lumiscan.data.repository

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.dao.DocumentFormatsDao
import com.example.lumiscan.data.local.database.entity.DocumentFormatsEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.api.DocumentApi
import com.example.lumiscan.data.remote.dto.ExportDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * 文档格式数据仓库
 * 实现「本地优先 + 服务端更新」的缓存策略
 *
 * 功能：
 * 1. 统一获取文档格式信息（formats API with includePages=true）
 * 2. 本地缓存管理（5分钟过期）
 * 3. 减少重复 API 调用
 */
class DocumentFormatsRepository(private val context: Context) {

    companion object {
        private const val TAG = "DocumentFormatsRepo"
    }

    private val documentApi: DocumentApi = RetrofitClient.getInstance().getDocumentApi()
    private val formatsDao: DocumentFormatsDao by lazy {
        AppDatabase.getDatabase(context).documentFormatsDao()
    }
    private val gson = Gson()

    /**
     * 文档格式数据（统一返回结构）
     */
    data class DocumentFormatsData(
        val documentId: String,
        val title: String?,
        val docType: String?,
        val pageCount: Int,
        val originalFileUrl: String?,
        val pdfFormat: FormatInfo?,
        val wordFormat: FormatInfo?,
        val excelFormat: FormatInfo?,
        val pages: List<PageInfo>
    )

    /**
     * 格式信息
     */
    data class FormatInfo(
        val url: String?,
        val status: String,  // success, processing, failed, pending
        val fileSize: Long? = null
    ) {
        /**
         * 格式是否已就绪
         */
        fun isReady(): Boolean = status == "success" && !url.isNullOrBlank()
    }

    /**
     * 页面信息
     */
    data class PageInfo(
        val id: Long,
        val pageNumber: Int,
        val imageUrl: String,
        val thumbnailUrl: String?,
        val order: Int,
        val width: Int?,
        val height: Int?,
        val fileSize: Long?,
        val rotation: Int,
        val ocrText: String?,
        val ocrStatus: String?,
        val originalImageUrl: String? = null  // 原图URL（用于手写擦除等需要保留原图的场景）
    )

    /**
     * 获取文档格式信息（本地优先 + 服务端更新）
     *
     * @param documentId 文档ID（云端ID）
     * @param forceRefresh 是否强制刷新（跳过缓存）
     * @return DocumentFormatsData 包含文档信息、格式列表、页面列表
     */
    suspend fun getDocumentFormats(
        documentId: String,
        forceRefresh: Boolean = false
    ): Result<DocumentFormatsData> = withContext(Dispatchers.IO) {
        Log.d(TAG, "getDocumentFormats: documentId=$documentId, forceRefresh=$forceRefresh")

        // 1. 如果不强制刷新，先检查本地缓存
        if (!forceRefresh) {
            val cached = getFromCache(documentId)
            if (cached != null) {
                Log.d(TAG, "getDocumentFormats: 使用本地缓存")
                return@withContext Result.success(cached)
            }
        }

        // 2. 从服务端获取
        val serverData = fetchFromServer(documentId)
        if (serverData != null) {
            // 3. 保存到本地缓存
            saveToCache(documentId, serverData)
            Log.d(TAG, "getDocumentFormats: 从服务端获取成功，已缓存")
            return@withContext Result.success(serverData)
        }

        // 4. 服务端获取失败，尝试返回过期的缓存
        val expiredCache = getExpiredCache(documentId)
        if (expiredCache != null) {
            Log.w(TAG, "getDocumentFormats: 服务端获取失败，使用过期缓存")
            return@withContext Result.success(expiredCache)
        }

        Log.e(TAG, "getDocumentFormats: 获取失败，无缓存可用")
        return@withContext Result.failure(Exception("获取文档格式信息失败"))
    }

    /**
     * 获取缓存的格式信息（不检查过期，用于同步场景）
     */
    suspend fun getCachedFormats(documentId: String): DocumentFormatsData? = withContext(Dispatchers.IO) {
        val entity = formatsDao.getByDocumentId(documentId) ?: return@withContext null
        return@withContext entityToData(entity)
    }

    /**
     * 清除指定文档的缓存
     */
    suspend fun clearCache(documentId: String) = withContext(Dispatchers.IO) {
        formatsDao.deleteByDocumentId(documentId)
        Log.d(TAG, "clearCache: 已清除 $documentId 的缓存")
    }

    /**
     * 清除所有过期缓存
     */
    suspend fun clearExpiredCache() = withContext(Dispatchers.IO) {
        formatsDao.deleteExpired()
        Log.d(TAG, "clearExpiredCache: 已清除过期缓存")
    }

    /**
     * 刷新缓存过期时间（延长有效期）
     */
    suspend fun refreshCacheExpiration(documentId: String) = withContext(Dispatchers.IO) {
        formatsDao.refreshExpiration(documentId)
        Log.d(TAG, "refreshCacheExpiration: 已刷新 $documentId 的缓存过期时间")
    }

    // ========== 私有方法 ==========

    /**
     * 从本地缓存获取（仅返回有效缓存）
     */
    private suspend fun getFromCache(documentId: String): DocumentFormatsData? {
        val entity = formatsDao.getValidCache(documentId) ?: return null
        return entityToData(entity)
    }

    /**
     * 获取过期的缓存（用于服务端失败时的降级）
     */
    private suspend fun getExpiredCache(documentId: String): DocumentFormatsData? {
        val entity = formatsDao.getByDocumentId(documentId) ?: return null
        return entityToData(entity)
    }

    /**
     * 从服务端获取
     */
    private suspend fun fetchFromServer(documentId: String): DocumentFormatsData? {
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            Log.w(TAG, "fetchFromServer: 未登录")
            return null
        }

        try {
            Log.d(TAG, "fetchFromServer: 请求 GET /documents/$documentId/formats?includePages=true")
            val response = documentApi.getDocumentFormats(
                authorization = "Bearer $token",
                id = documentId,
                includePages = true
            )

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                if (data != null) {
                    Log.d(TAG, "fetchFromServer: 成功获取，pageCount=${data.pageCount}, formats=${data.formats?.keys}")
                    return apiResponseToData(documentId, data)
                }
            } else {
                Log.w(TAG, "fetchFromServer: 请求失败 - code=${response.code()}, message=${response.body()?.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "fetchFromServer: 异常 - ${e.message}", e)
        }

        return null
    }

    /**
     * 保存到本地缓存
     */
    private suspend fun saveToCache(documentId: String, data: DocumentFormatsData) {
        val entity = dataToEntity(documentId, data)
        formatsDao.insert(entity)
    }

    /**
     * API 响应转换为 Data 对象
     */
    private fun apiResponseToData(
        documentId: String,
        response: ExportDto.DocumentFormatsMapResponse
    ): DocumentFormatsData {
        val formats = response.formats ?: emptyMap()

        // 提取 PDF 格式信息
        val pdfFormat = formats["pdf"]?.let {
            FormatInfo(
                url = it.fileUrl,
                status = it.convertStatus ?: "unknown",
                fileSize = it.fileSize
            )
        }

        // 提取 Word 格式信息
        val wordFormat = formats["word"]?.let {
            FormatInfo(
                url = it.fileUrl,
                status = it.convertStatus ?: "unknown",
                fileSize = it.fileSize
            )
        }

        // 提取 Excel 格式信息
        val excelFormat = formats["excel"]?.let {
            FormatInfo(
                url = it.fileUrl,
                status = it.convertStatus ?: "unknown",
                fileSize = it.fileSize
            )
        }

        // 提取页面列表
        val pages = response.getSortedPages().map { page ->
            PageInfo(
                id = page.id,
                pageNumber = page.pageNumber,
                imageUrl = page.getBestImageUrl() ?: "",
                thumbnailUrl = page.getThumbnailUrl(),
                order = page.sortOrder,
                width = page.width,
                height = page.height,
                fileSize = page.fileSize,
                rotation = page.rotation,
                ocrText = page.ocrText,
                ocrStatus = page.ocrStatus,
                originalImageUrl = page.originalImage
            )
        }

        return DocumentFormatsData(
            documentId = documentId,
            title = response.title,
            docType = response.docType,
            pageCount = response.pageCount ?: pages.size,
            originalFileUrl = response.originalFileUrl,
            pdfFormat = pdfFormat,
            wordFormat = wordFormat,
            excelFormat = excelFormat,
            pages = pages
        )
    }

    /**
     * Data 对象转换为 Entity（用于缓存）
     */
    private fun dataToEntity(documentId: String, data: DocumentFormatsData): DocumentFormatsEntity {
        // 将 pages 序列化为 JSON
        val pagesJson = try {
            gson.toJson(data.pages)
        } catch (e: Exception) {
            Log.e(TAG, "dataToEntity: pages 序列化失败", e)
            null
        }

        return DocumentFormatsEntity(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            title = data.title,
            docType = data.docType,
            pageCount = data.pageCount,
            originalFileUrl = data.originalFileUrl,
            pdfUrl = data.pdfFormat?.url,
            pdfStatus = data.pdfFormat?.status,
            pdfFileSize = data.pdfFormat?.fileSize,
            wordUrl = data.wordFormat?.url,
            wordStatus = data.wordFormat?.status,
            wordFileSize = data.wordFormat?.fileSize,
            excelUrl = data.excelFormat?.url,
            excelStatus = data.excelFormat?.status,
            excelFileSize = data.excelFormat?.fileSize,
            pagesJson = pagesJson
        )
    }

    /**
     * Entity 转换为 Data 对象
     */
    private fun entityToData(entity: DocumentFormatsEntity): DocumentFormatsData {
        // 反序列化 pages JSON
        val pages: List<PageInfo> = try {
            if (!entity.pagesJson.isNullOrBlank()) {
                val type = object : TypeToken<List<PageInfo>>() {}.type
                gson.fromJson(entity.pagesJson, type)
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            Log.e(TAG, "entityToData: pages 反序列化失败", e)
            emptyList()
        }

        return DocumentFormatsData(
            documentId = entity.documentId,
            title = entity.title,
            docType = entity.docType,
            pageCount = entity.pageCount,
            originalFileUrl = entity.originalFileUrl,
            pdfFormat = entity.pdfStatus?.let {
                FormatInfo(
                    url = entity.pdfUrl,
                    status = it,
                    fileSize = entity.pdfFileSize
                )
            },
            wordFormat = entity.wordStatus?.let {
                FormatInfo(
                    url = entity.wordUrl,
                    status = it,
                    fileSize = entity.wordFileSize
                )
            },
            excelFormat = entity.excelStatus?.let {
                FormatInfo(
                    url = entity.excelUrl,
                    status = it,
                    fileSize = entity.excelFileSize
                )
            },
            pages = pages
        )
    }
}
