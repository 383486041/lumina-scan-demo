package com.example.lumiscan.data.local.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.lumiscan.data.local.database.entity.LocalResourceEntity
import kotlinx.coroutines.flow.Flow

/**
 * 本地资源数据访问对象
 */
@Dao
interface LocalResourceDao {

    // ========== 插入/更新 ==========

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(resource: LocalResourceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(resources: List<LocalResourceEntity>)

    @Update
    suspend fun update(resource: LocalResourceEntity)

    // ========== 查询 ==========

    @Query("SELECT * FROM local_resources WHERE id = :id")
    suspend fun getById(id: String): LocalResourceEntity?

    @Query("SELECT * FROM local_resources WHERE cloud_url = :cloudUrl")
    suspend fun getByCloudUrl(cloudUrl: String): LocalResourceEntity?

    @Query("SELECT * FROM local_resources WHERE local_path = :localPath")
    suspend fun getByLocalPath(localPath: String): LocalResourceEntity?

    @Query("SELECT * FROM local_resources WHERE related_document_id = :documentId")
    suspend fun getByDocumentId(documentId: String): List<LocalResourceEntity>

    @Query("SELECT * FROM local_resources WHERE related_document_id = :documentId AND resource_type = :type")
    suspend fun getByDocumentIdAndType(documentId: String, type: String): List<LocalResourceEntity>

    @Query("SELECT * FROM local_resources WHERE related_page_id = :pageId")
    suspend fun getByPageId(pageId: String): List<LocalResourceEntity>

    @Query("SELECT * FROM local_resources WHERE resource_type = :type")
    suspend fun getByType(type: String): List<LocalResourceEntity>

    @Query("SELECT * FROM local_resources WHERE status = :status")
    suspend fun getByStatus(status: String): List<LocalResourceEntity>

    // ========== Flow查询 ==========

    @Query("SELECT * FROM local_resources WHERE cloud_url = :cloudUrl")
    fun observeByCloudUrl(cloudUrl: String): Flow<LocalResourceEntity?>

    @Query("SELECT * FROM local_resources WHERE related_document_id = :documentId")
    fun observeByDocumentId(documentId: String): Flow<List<LocalResourceEntity>>

    @Query("SELECT * FROM local_resources WHERE status = :status")
    fun observeByStatus(status: String): Flow<List<LocalResourceEntity>>

    // ========== 状态更新 ==========

    @Query("UPDATE local_resources SET status = :status, download_progress = :progress WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, progress: Int = 0)

    @Query("UPDATE local_resources SET status = :status, error_message = :errorMessage, retry_count = retry_count + 1 WHERE id = :id")
    suspend fun updateError(id: String, status: String, errorMessage: String)

    @Query("UPDATE local_resources SET status = 'ready', downloaded_at = :downloadedAt, file_size = :fileSize, local_hash = :localHash WHERE id = :id")
    suspend fun markReady(id: String, downloadedAt: Long, fileSize: Long, localHash: String?)

    @Query("UPDATE local_resources SET last_accessed_at = :timestamp WHERE id = :id")
    suspend fun updateLastAccessed(id: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE local_resources SET last_validated_at = :timestamp WHERE id = :id")
    suspend fun updateLastValidated(id: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE local_resources SET cloud_updated_at = :cloudUpdatedAt, cloud_etag = :cloudETag WHERE id = :id")
    suspend fun updateCloudInfo(id: String, cloudUpdatedAt: Long?, cloudETag: String?)

    // ========== 删除 ==========

    @Delete
    suspend fun delete(resource: LocalResourceEntity)

    @Query("DELETE FROM local_resources WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM local_resources WHERE cloud_url = :cloudUrl")
    suspend fun deleteByCloudUrl(cloudUrl: String)

    @Query("DELETE FROM local_resources WHERE related_document_id = :documentId")
    suspend fun deleteByDocumentId(documentId: String)

    @Query("DELETE FROM local_resources WHERE related_page_id = :pageId")
    suspend fun deleteByPageId(pageId: String)

    @Query("DELETE FROM local_resources WHERE resource_type = :type")
    suspend fun deleteByType(type: String)

    // 删除过期资源（未访问超过指定时间）
    @Query("DELETE FROM local_resources WHERE last_accessed_at IS NOT NULL AND last_accessed_at < :beforeTimestamp")
    suspend fun deleteExpired(beforeTimestamp: Long)

    // 删除所有失败的资源
    @Query("DELETE FROM local_resources WHERE status = 'error' AND retry_count >= :maxRetry")
    suspend fun deleteFailedResources(maxRetry: Int = 3)

    // ========== 统计 ==========

    @Query("SELECT COUNT(*) FROM local_resources")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM local_resources WHERE status = :status")
    suspend fun countByStatus(status: String): Int

    @Query("SELECT COUNT(*) FROM local_resources WHERE related_document_id = :documentId")
    suspend fun countByDocumentId(documentId: String): Int

    @Query("SELECT SUM(file_size) FROM local_resources WHERE status = 'ready'")
    suspend fun getTotalSize(): Long?

    @Query("SELECT SUM(file_size) FROM local_resources WHERE resource_type = :type AND status = 'ready'")
    suspend fun getTotalSizeByType(type: String): Long?

    // 获取所有本地路径（用于孤立文件检测）
    @Query("SELECT local_path FROM local_resources")
    suspend fun getAllLocalPaths(): List<String>

    // 删除所有记录
    @Query("DELETE FROM local_resources")
    suspend fun deleteAll()

    // ========== 批量操作 ==========

    // 获取需要下载的资源
    @Query("SELECT * FROM local_resources WHERE status = 'pending' ORDER BY created_at ASC LIMIT :limit")
    suspend fun getPendingDownloads(limit: Int = 10): List<LocalResourceEntity>

    // 获取下载失败但可重试的资源
    @Query("SELECT * FROM local_resources WHERE status = 'error' AND retry_count < :maxRetry ORDER BY created_at ASC LIMIT :limit")
    suspend fun getRetryableDownloads(maxRetry: Int = 3, limit: Int = 10): List<LocalResourceEntity>

    // 重置所有下载中的状态（应用启动时）
    @Query("UPDATE local_resources SET status = 'pending' WHERE status = 'downloading'")
    suspend fun resetDownloadingStatus()

    // 清理孤立资源（没有关联文档的资源）
    @Query("""
        DELETE FROM local_resources
        WHERE related_document_id IS NOT NULL
        AND related_document_id NOT IN (SELECT id FROM documents)
    """)
    suspend fun deleteOrphanedResources()
}
