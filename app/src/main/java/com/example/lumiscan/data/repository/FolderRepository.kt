package com.example.lumiscan.data.repository

import android.content.Context
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.FolderEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.CreateFolderRequest
import com.example.lumiscan.data.remote.dto.FolderDto
import com.example.lumiscan.data.remote.dto.MoveDocumentRequest
import com.example.lumiscan.data.remote.dto.RenameFolderRequest
import com.example.lumiscan.domain.model.Folder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 文件夹数据仓库
 * 负责管理云端文件夹的数据操作，包括从API获取数据和本地缓存
 */
class FolderRepository(private val context: Context) {

    private val folderApi = RetrofitClient.getInstance().folderApi
    private val documentApi = RetrofitClient.getInstance().documentApi
    private val appDatabase by lazy { AppDatabase.getDatabase(context) }
    private val folderDao by lazy { appDatabase.folderDao() }
    private val documentDao by lazy { appDatabase.documentDao() }

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)

    /**
     * 获取文件夹列表（优先从云端获取，失败则使用缓存）
     */
    suspend fun getFolders(forceRefresh: Boolean = false): Result<List<Folder>> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)

                // 如果已登录，尝试从云端获取
                if (!token.isNullOrEmpty()) {
                    val remoteResult = fetchRemoteFolders(token)
                    if (remoteResult.isSuccess) {
                        return@withContext remoteResult
                    }
                    // 云端获取失败，使用缓存
                    android.util.Log.w("FolderRepository", "云端获取失败，使用本地缓存")
                }

                // 未登录或云端获取失败，使用本地缓存
                val cached = loadCachedFolders()
                Result.success(cached)
            } catch (e: Exception) {
                android.util.Log.e("FolderRepository", "获取文件夹失败: ${e.message}", e)
                // 出错时也返回缓存
                val cached = loadCachedFolders()
                if (cached.isNotEmpty()) {
                    Result.success(cached)
                } else {
                    Result.failure(e)
                }
            }
        }
    }

    /**
     * 获取文件夹列表 Flow（实时更新）
     */
    fun getFoldersFlow(): Flow<List<Folder>> {
        return folderDao.getAllFolders().map { entities ->
            entities.map { it.toFolder() }
        }
    }

    /**
     * 从云端获取文件夹列表
     */
    private suspend fun fetchRemoteFolders(token: String): Result<List<Folder>> {
        return try {
            val authHeader = "Bearer $token"
            val response = folderApi.getFolders(authHeader)

            if (response.isSuccessful && response.body()?.code == 0) {
                val remoteFolders = response.body()?.data?.items ?: emptyList()

                // 缓存到本地数据库
                cacheFolders(remoteFolders)

                val folders = remoteFolders.map { it.toFolder() }
                android.util.Log.d("FolderRepository", "获取到 ${folders.size} 个文件夹")
                Result.success(folders)
            } else {
                val errorMessage = response.body()?.message ?: "获取文件夹列表失败"
                android.util.Log.e("FolderRepository", "API错误: $errorMessage")
                Result.failure(Exception(errorMessage))
            }
        } catch (e: Exception) {
            android.util.Log.e("FolderRepository", "网络请求失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 缓存文件夹列表到本地数据库
     */
    private suspend fun cacheFolders(remoteFolders: List<FolderDto>) {
        val entities = remoteFolders.map { dto ->
            FolderEntity(
                id = dto.id.toString(),
                name = dto.name,
                parentId = dto.parentId?.toString(),
                createdAt = parseDate(dto.createdAt) ?: System.currentTimeMillis(),
                updatedAt = parseDate(dto.updatedAt) ?: System.currentTimeMillis(),
                documentCount = dto.documentCount,
                isSystemFolder = dto.isSystemFolder,
                isSynced = true,
                cloudUpdatedAt = parseDate(dto.updatedAt),
                color = dto.color ?: "#666666"
            )
        }

        // 清除旧数据并插入新数据
        folderDao.deleteAllFolders()
        folderDao.insertFolders(entities)

        android.util.Log.d("FolderRepository", "已缓存 ${entities.size} 个文件夹")
    }

    /**
     * 加载缓存的文件夹列表
     */
    private suspend fun loadCachedFolders(): List<Folder> {
        return folderDao.getAllFoldersOnce().map { it.toFolder() }
    }

    /**
     * 创建文件夹
     * @param name 文件夹名称
     * @param parentId 父文件夹ID
     * @param color 颜色值，如 "#666666"
     */
    suspend fun createFolder(name: String, parentId: Long? = null, color: String = "#666666"): Result<Folder> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)
                if (token.isNullOrEmpty()) {
                    return@withContext Result.failure(Exception("请先登录"))
                }

                val authHeader = "Bearer $token"
                val request = CreateFolderRequest(name, parentId, color)
                val response = folderApi.createFolder(authHeader, request)

                if (response.isSuccessful && response.body()?.code == 0) {
                    val data = response.body()?.data
                    if (data != null) {
                        val folder = Folder(
                            id = data.id.toString(),
                            name = data.name,
                            parentId = data.parentId?.toString(),
                            createdAt = parseDate(data.createdAt) ?: System.currentTimeMillis(),
                            documentCount = 0,
                            isSystemFolder = false,
                            color = data.color ?: color
                        )

                        // 缓存到本地（包含颜色信息）
                        folderDao.insertFolder(folder.toEntity())

                        Result.success(folder)
                    } else {
                        Result.failure(Exception("创建文件夹响应数据为空"))
                    }
                } else {
                    val errorMessage = response.body()?.message ?: "创建文件夹失败"
                    Result.failure(Exception(errorMessage))
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderRepository", "创建文件夹失败: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    /**
     * 重命名文件夹
     */
    suspend fun renameFolder(folderId: String, newName: String): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)
                if (token.isNullOrEmpty()) {
                    return@withContext Result.failure(Exception("请先登录"))
                }

                val cloudId = folderId.toLongOrNull()
                if (cloudId == null) {
                    return@withContext Result.failure(Exception("无效的文件夹ID"))
                }

                val authHeader = "Bearer $token"
                val request = RenameFolderRequest(newName)
                val response = folderApi.renameFolder(authHeader, cloudId, request)

                if (response.isSuccessful && response.body()?.code == 0) {
                    // 更新本地缓存
                    val existing = folderDao.getFolderById(folderId)
                    if (existing != null) {
                        folderDao.updateFolder(existing.copy(
                            name = newName,
                            updatedAt = System.currentTimeMillis()
                        ))
                    }
                    Result.success(Unit)
                } else {
                    val errorMessage = response.body()?.message ?: "重命名失败"
                    Result.failure(Exception(errorMessage))
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderRepository", "重命名文件夹失败: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    /**
     * 删除文件夹
     */
    suspend fun deleteFolder(folderId: String): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)
                if (token.isNullOrEmpty()) {
                    return@withContext Result.failure(Exception("请先登录"))
                }

                val cloudId = folderId.toLongOrNull()
                if (cloudId == null) {
                    return@withContext Result.failure(Exception("无效的文件夹ID"))
                }

                // 检查是否为系统文件夹
                val folder = folderDao.getFolderById(folderId)
                if (folder?.isSystemFolder == true) {
                    return@withContext Result.failure(Exception("系统文件夹不能删除"))
                }

                val authHeader = "Bearer $token"
                val response = folderApi.deleteFolder(authHeader, cloudId)

                if (response.isSuccessful && response.body()?.code == 0) {
                    // 删除本地缓存
                    folderDao.deleteFolderById(folderId)
                    Result.success(Unit)
                } else {
                    val errorMessage = response.body()?.message ?: "删除失败"
                    Result.failure(Exception(errorMessage))
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderRepository", "删除文件夹失败: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    /**
     * 移动文档到指定文件夹
     * @param documentIds 文档ID列表
     * @param targetFolderId 目标文件夹ID（null表示移动到根目录/未分类）
     */
    suspend fun moveDocumentsToFolder(documentIds: List<String>, targetFolderId: String?): Result<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                val token = SessionManager.token(context)
                if (token.isNullOrEmpty()) {
                    return@withContext Result.failure(Exception("请先登录"))
                }

                val authHeader = "Bearer $token"
                val targetId = targetFolderId?.toLongOrNull()

                var successCount = 0
                var failCount = 0

                for (documentId in documentIds) {
                    val cloudDocId = documentDao.getDocumentById(documentId)?.cloudId
                        ?: documentId.toLongOrNull()

                    if (cloudDocId == null) {
                        android.util.Log.w("FolderRepository", "跳过无效文档ID: $documentId")
                        failCount++
                        continue
                    }

                    try {
                        val request = MoveDocumentRequest(targetId)
                        val response = folderApi.moveDocument(authHeader, cloudDocId, request)

                        if (response.isSuccessful && response.body()?.code == 0) {
                            // 更新本地文档的 folderId
                            val doc = documentDao.getDocumentById(documentId)
                            if (doc != null) {
                                documentDao.insertDocument(doc.copy(
                                    folderId = targetFolderId,
                                    updatedAt = System.currentTimeMillis()
                                ))
                            }
                            successCount++
                        } else {
                            android.util.Log.w("FolderRepository", "移动文档 $documentId 失败: ${response.body()?.message}")
                            failCount++
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("FolderRepository", "移动文档 $documentId 异常: ${e.message}")
                        failCount++
                    }
                }

                android.util.Log.d("FolderRepository", "移动文档完成: 成功=$successCount, 失败=$failCount")

                if (failCount == 0) {
                    Result.success(Unit)
                } else if (successCount > 0) {
                    Result.success(Unit) // 部分成功也返回成功
                } else {
                    Result.failure(Exception("移动文档失败"))
                }
            } catch (e: Exception) {
                android.util.Log.e("FolderRepository", "移动文档失败: ${e.message}", e)
                Result.failure(e)
            }
        }
    }

    /**
     * 获取文件夹详情
     */
    suspend fun getFolderById(folderId: String): Folder? {
        return withContext(Dispatchers.IO) {
            folderDao.getFolderById(folderId)?.toFolder()
        }
    }

    /**
     * 刷新文件夹列表（强制从云端获取）
     */
    suspend fun refreshFolders(): Result<List<Folder>> {
        return getFolders(forceRefresh = true)
    }

    /**
     * 解析日期字符串
     */
    private fun parseDate(dateStr: String?): Long? {
        if (dateStr.isNullOrBlank()) return null
        return try {
            dateFormat.parse(dateStr)?.time
        } catch (e: Exception) {
            null
        }
    }

    /**
     * FolderDto 转换为 Folder
     */
    private fun FolderDto.toFolder(): Folder {
        return Folder(
            id = this.id.toString(),
            name = this.name,
            parentId = this.parentId?.toString(),
            createdAt = parseDate(this.createdAt) ?: System.currentTimeMillis(),
            documentCount = this.documentCount,
            isSystemFolder = this.isSystemFolder,
            color = this.color ?: "#666666"
        )
    }

    /**
     * FolderEntity 转换为 Folder
     */
    private fun FolderEntity.toFolder(): Folder {
        return Folder(
            id = this.id,
            name = this.name,
            parentId = this.parentId,
            createdAt = this.createdAt,
            documentCount = this.documentCount,
            isSystemFolder = this.isSystemFolder,
            color = this.color
        )
    }

    /**
     * Folder 转换为 FolderEntity
     */
    private fun Folder.toEntity(): FolderEntity {
        return FolderEntity(
            id = this.id,
            name = this.name,
            parentId = this.parentId,
            createdAt = this.createdAt,
            documentCount = this.documentCount,
            isSystemFolder = this.isSystemFolder,
            isSynced = true,
            color = this.color
        )
    }
}
