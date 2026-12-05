package com.example.lumiscan.data.local.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.lumiscan.data.local.database.entity.ExportCacheEntity
import kotlinx.coroutines.flow.Flow

/**
 * 导出缓存数据访问对象
 */
@Dao
interface ExportCacheDao {

    // ========== 插入/更新 ==========

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(cache: ExportCacheEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(caches: List<ExportCacheEntity>)

    // ========== 查询 ==========

    @Query("SELECT * FROM export_cache WHERE id = :id")
    suspend fun getById(id: String): ExportCacheEntity?

    @Query("SELECT * FROM export_cache WHERE document_id = :documentId AND format = :format")
    suspend fun getByDocumentAndFormat(documentId: String, format: String): ExportCacheEntity?

    @Query("SELECT * FROM export_cache WHERE document_id = :documentId")
    suspend fun getByDocumentId(documentId: String): List<ExportCacheEntity>

    @Query("SELECT * FROM export_cache WHERE format = :format")
    suspend fun getByFormat(format: String): List<ExportCacheEntity>

    @Query("SELECT * FROM export_cache WHERE source_hash = :sourceHash AND format = :format")
    suspend fun getBySourceHashAndFormat(sourceHash: String, format: String): ExportCacheEntity?

    // ========== Flow查询 ==========

    @Query("SELECT * FROM export_cache WHERE document_id = :documentId")
    fun observeByDocumentId(documentId: String): Flow<List<ExportCacheEntity>>

    @Query("SELECT * FROM export_cache WHERE document_id = :documentId AND format = :format")
    fun observeByDocumentAndFormat(documentId: String, format: String): Flow<ExportCacheEntity?>

    // ========== 更新 ==========

    @Query("UPDATE export_cache SET last_accessed_at = :timestamp WHERE id = :id")
    suspend fun updateLastAccessed(id: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE export_cache SET source_hash = :sourceHash WHERE id = :id")
    suspend fun updateSourceHash(id: String, sourceHash: String)

    // ========== 删除 ==========

    @Delete
    suspend fun delete(cache: ExportCacheEntity)

    @Query("DELETE FROM export_cache WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM export_cache WHERE document_id = :documentId")
    suspend fun deleteByDocumentId(documentId: String)

    @Query("DELETE FROM export_cache WHERE document_id = :documentId AND format = :format")
    suspend fun deleteByDocumentAndFormat(documentId: String, format: String)

    // 获取过期缓存（未访问超过指定时间）
    @Query("SELECT * FROM export_cache WHERE last_accessed_at IS NOT NULL AND last_accessed_at < :beforeTimestamp")
    suspend fun getExpiredCache(beforeTimestamp: Long): List<ExportCacheEntity>

    // 删除过期缓存（未访问超过指定时间）
    @Query("DELETE FROM export_cache WHERE last_accessed_at IS NOT NULL AND last_accessed_at < :beforeTimestamp")
    suspend fun deleteExpired(beforeTimestamp: Long)

    // 删除所有缓存
    @Query("DELETE FROM export_cache")
    suspend fun deleteAll()

    // ========== 统计 ==========

    @Query("SELECT COUNT(*) FROM export_cache")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM export_cache WHERE document_id = :documentId")
    suspend fun countByDocumentId(documentId: String): Int

    @Query("SELECT COUNT(*) FROM export_cache WHERE format = :format")
    suspend fun countByFormat(format: String): Int

    @Query("SELECT SUM(file_size) FROM export_cache")
    suspend fun getTotalSize(): Long?

    @Query("SELECT SUM(file_size) FROM export_cache WHERE format = :format")
    suspend fun getTotalSizeByFormat(format: String): Long?

    // 获取所有本地路径（用于孤立文件检测）
    @Query("SELECT local_path FROM export_cache")
    suspend fun getAllLocalPaths(): List<String>

    // ========== 批量操作 ==========

    // 获取最近使用的缓存
    @Query("SELECT * FROM export_cache ORDER BY last_accessed_at DESC LIMIT :limit")
    suspend fun getRecentlyUsed(limit: Int = 10): List<ExportCacheEntity>

    // 获取最旧的缓存（用于清理）
    @Query("SELECT * FROM export_cache ORDER BY created_at ASC LIMIT :limit")
    suspend fun getOldest(limit: Int = 10): List<ExportCacheEntity>

    // 清理孤立缓存（没有关联文档的缓存）
    @Query("""
        DELETE FROM export_cache
        WHERE document_id NOT IN (SELECT id FROM documents)
    """)
    suspend fun deleteOrphanedCaches()
}
