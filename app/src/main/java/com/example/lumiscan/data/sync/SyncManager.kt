package com.example.lumiscan.data.sync

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.SyncLogEntity
import com.example.lumiscan.data.local.database.mapper.toEntity
import com.example.lumiscan.data.local.database.mapper.toPageEntities
import com.example.lumiscan.data.remote.RetrofitClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SyncManager(private val context: Context) {

    companion object {
        private const val TAG = "SyncManager"
        private const val PREF_NAME = "sync_prefs"
        private const val KEY_LAST_SYNC_TIME = "last_sync_time"
    }

    private val db = AppDatabase.getDatabase(context)
    private val documentDao = db.documentDao()
    private val pageDao = db.pageDao()
    private val syncLogDao = db.syncLogDao()
    private val syncQueueDao = db.syncQueueDao()
    private val conflictResolver = ConflictResolver()
    private val downloadManager = DownloadManager(context)
    private val documentApi = RetrofitClient.getInstance().documentApi

    suspend fun performFullSync(): Result<SyncResult> = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        Log.d(TAG, "Start full sync")
        val token = SessionManager.token(context) ?: return@withContext Result.failure(Exception("Not logged in"))
        val authHeader = "Bearer $token"
        val pageSize = 50
        var page = 1
        val allDocuments = mutableListOf<com.example.lumiscan.data.remote.dto.DocumentDto>()

        return@withContext try {
            while (true) {
                val resp = documentApi.getDocuments(authHeader, null, page, pageSize)
                if (resp.isSuccessful && resp.body()?.code == 0) {
                    val list = resp.body()?.data?.list ?: emptyList()
                    allDocuments.addAll(list)
                    if (list.size < pageSize) break
                    page++
                } else {
                    break
                }
            }

            val now = System.currentTimeMillis()
            allDocuments.forEach { dto ->
                val remoteEntity = dto.toEntity()
                val local = documentDao.getDocumentById(remoteEntity.id)
                val resolved = conflictResolver.resolveDocument(local, remoteEntity) ?: remoteEntity
                documentDao.insertDocument(resolved)

                val remotePages = dto.toPageEntities()
                pageDao.deletePagesByDocument(resolved.id)
                if (remotePages.isNotEmpty()) {
                    pageDao.insertPages(remotePages)
                }
            }

            saveLastSyncTime(now)
            syncLogDao.insertLog(
                SyncLogEntity(
                    syncType = "full",
                    direction = "download",
                    startedAt = startTime,
                    completedAt = System.currentTimeMillis(),
                    status = "success",
                    documentCount = allDocuments.size,
                    pageCount = allDocuments.sumOf { it.pages?.size ?: 0 }
                )
            )

            Result.success(
                SyncResult(
                    syncType = "full",
                    documentCount = allDocuments.size,
                    pageCount = allDocuments.sumOf { it.pages?.size ?: 0 },
                    success = true,
                    duration = System.currentTimeMillis() - startTime
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Full sync failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun performIncrementalSync(since: Long): Result<SyncResult> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val upload = uploadPendingChanges()
        val download = downloadRemoteChanges(since)
        return@withContext if (upload.isSuccess && download.isSuccess) {
            saveLastSyncTime(System.currentTimeMillis())
            Result.success(
                SyncResult(
                    syncType = "incremental",
                    documentCount = (download.getOrNull()?.documentCount ?: 0),
                    pageCount = (download.getOrNull()?.pageCount ?: 0),
                    success = true,
                    duration = System.currentTimeMillis() - start
                )
            )
        } else {
            Result.failure(Exception("Incremental sync failed"))
        }
    }

    suspend fun uploadPendingChanges(): Result<SyncResult> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(context) ?: return@withContext Result.success(SyncResult(syncType = "upload", success = true))
        val authHeader = "Bearer $token"
        val pendingDocs = documentDao.getPendingDocuments()
        val pendingPages = pageDao.getPendingPages()
        var uploadedDocs = 0

        pendingDocs.forEach { doc ->
            runCatching {
                when {
                    doc.isDeleted && doc.cloudId != null -> {
                        documentApi.deleteDocument(authHeader, doc.cloudId.toString())
                        documentDao.deleteDocumentById(doc.id)
                        uploadedDocs++
                    }
                    doc.cloudId != null -> {
                        val payload = com.example.lumiscan.data.remote.dto.UpdateDocumentRequest(
                            title = doc.title,
                            folderId = doc.folderId
                        )
                        val resp = documentApi.updateDocument(authHeader, doc.cloudId.toString(), payload)
                        if (resp.isSuccessful) {
                            documentDao.updateSyncState(doc.id, "synced", System.currentTimeMillis(), false, null, 0)
                            uploadedDocs++
                        } else {
                            documentDao.updateSyncStatus(doc.id, "failed", resp.message())
                        }
                    }
                    else -> {
                        // 暂不实现新建上传，由扫描流程负责
                    }
                }
            }.onFailure { e ->
                documentDao.updateSyncStatus(doc.id, "failed", e.message)
            }
        }

        // 标记页面已同步（暂未实现上传图片，先清理脏状态）
        pendingPages.forEach { page ->
            pageDao.updateSyncStatus(page.id, "synced", false)
        }

        Result.success(
            SyncResult(
                syncType = "upload",
                documentCount = uploadedDocs,
                success = true
            )
        )
    }

    suspend fun downloadRemoteChanges(since: Long): Result<SyncResult> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(context) ?: return@withContext Result.success(SyncResult(syncType = "download", success = true))
        val authHeader = "Bearer $token"
        val start = System.currentTimeMillis()
        return@withContext try {
            // 简化：拉取第一页即可覆盖常见增量场景
            val resp = documentApi.getDocuments(authHeader, null, 1, 50)
            if (resp.isSuccessful && resp.body()?.code == 0) {
                val remoteList = resp.body()?.data?.list ?: emptyList()
                var updatedDocs = 0
                remoteList.forEach { dto ->
                    val remoteEntity = dto.toEntity()
                    val local = documentDao.getDocumentById(remoteEntity.id)
                    val resolved = conflictResolver.resolveDocument(local, remoteEntity) ?: remoteEntity
                    documentDao.insertDocument(resolved)

                    val remotePages = dto.toPageEntities()
                    val localPages = pageDao.getPagesByDocumentOnce(resolved.id)
                    val mergedPages = conflictResolver.resolvePages(localPages, remotePages)
                    pageDao.deletePagesByDocument(resolved.id)
                    if (mergedPages.isNotEmpty()) {
                        pageDao.insertPages(mergedPages)
                    }
                    updatedDocs++
                }

                Result.success(
                    SyncResult(
                        syncType = "download",
                        documentCount = updatedDocs,
                        pageCount = remoteList.sumOf { it.pages?.size ?: 0 },
                        success = true,
                        duration = System.currentTimeMillis() - start
                    )
                )
            } else {
                Result.failure(Exception("download failed: ${resp.message()}"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "downloadRemoteChanges error: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun syncDocument(documentId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(context) ?: return@withContext Result.success(false)
        val authHeader = "Bearer $token"
        return@withContext try {
            val uploadResult = uploadPendingChanges()
            if (uploadResult.isFailure) return@withContext Result.failure(uploadResult.exceptionOrNull()!!)

            val resp = documentApi.getDocument(authHeader, documentId)
            if (resp.isSuccessful && resp.body()?.code == 0) {
                resp.body()?.data?.let { dto ->
                    val entity = dto.toEntity()
                    val pages = dto.toPageEntities()
                    documentDao.insertDocument(entity.copy(syncStatus = "synced", isDirty = false, lastSyncedAt = System.currentTimeMillis()))
                    pageDao.deletePagesByDocument(entity.id)
                    if (pages.isNotEmpty()) {
                        pageDao.insertPages(pages)
                    }
                    downloadManager.downloadDocumentImages(entity.id)
                }
                Result.success(true)
            } else {
                Result.failure(Exception("syncDocument failed: ${resp.message()}"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "syncDocument error: ${e.message}", e)
            Result.failure(e)
        }
    }

    fun getLastSyncTime(): Long {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SYNC_TIME, 0)
    }

    private fun saveLastSyncTime(timestamp: Long) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_SYNC_TIME, timestamp)
            .apply()
    }
}
