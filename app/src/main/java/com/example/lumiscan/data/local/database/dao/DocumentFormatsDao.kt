package com.example.lumiscan.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.lumiscan.data.local.database.entity.DocumentFormatsEntity
import kotlinx.coroutines.flow.Flow

/**
 * 文档格式缓存 DAO
 * 提供对 document_formats_cache 表的 CRUD 操作
 */
@Dao
interface DocumentFormatsDao {

    /**
     * 根据文档ID获取缓存
     */
    @Query("SELECT * FROM document_formats_cache WHERE document_id = :documentId")
    suspend fun getByDocumentId(documentId: String): DocumentFormatsEntity?

    /**
     * 获取有效的缓存（未过期）
     */
    @Query("SELECT * FROM document_formats_cache WHERE document_id = :documentId AND cache_expires_at > :currentTime")
    suspend fun getValidCache(documentId: String, currentTime: Long = System.currentTimeMillis()): DocumentFormatsEntity?

    /**
     * 监听文档格式缓存变化
     */
    @Query("SELECT * FROM document_formats_cache WHERE document_id = :documentId")
    fun observeByDocumentId(documentId: String): Flow<DocumentFormatsEntity?>

    /**
     * 插入或更新缓存
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DocumentFormatsEntity)

    /**
     * 更新缓存
     */
    @Update
    suspend fun update(entity: DocumentFormatsEntity)

    /**
     * 删除指定文档的缓存
     */
    @Query("DELETE FROM document_formats_cache WHERE document_id = :documentId")
    suspend fun deleteByDocumentId(documentId: String)

    /**
     * 删除所有过期缓存
     */
    @Query("DELETE FROM document_formats_cache WHERE cache_expires_at < :timestamp")
    suspend fun deleteExpired(timestamp: Long = System.currentTimeMillis())

    /**
     * 清空所有缓存
     */
    @Query("DELETE FROM document_formats_cache")
    suspend fun deleteAll()

    /**
     * 获取缓存数量
     */
    @Query("SELECT COUNT(*) FROM document_formats_cache")
    suspend fun getCount(): Int

    /**
     * 获取有效缓存数量
     */
    @Query("SELECT COUNT(*) FROM document_formats_cache WHERE cache_expires_at > :currentTime")
    suspend fun getValidCount(currentTime: Long = System.currentTimeMillis()): Int

    /**
     * 刷新缓存过期时间
     */
    @Query("UPDATE document_formats_cache SET cache_expires_at = :newExpiration, updated_at = :updatedAt WHERE document_id = :documentId")
    suspend fun refreshExpiration(
        documentId: String,
        newExpiration: Long = System.currentTimeMillis() + DocumentFormatsEntity.CACHE_DURATION_MS,
        updatedAt: Long = System.currentTimeMillis()
    )

    /**
     * 更新缓存中的文档标题（用于重命名后避免详情页显示旧标题）
     */
    @Query("UPDATE document_formats_cache SET title = :newTitle, updated_at = :updatedAt WHERE document_id = :documentId")
    suspend fun updateTitle(
        documentId: String,
        newTitle: String,
        updatedAt: Long = System.currentTimeMillis()
    )
}
