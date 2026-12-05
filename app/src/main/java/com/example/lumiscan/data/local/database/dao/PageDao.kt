package com.example.lumiscan.data.local.database.dao

import androidx.room.*
import com.example.lumiscan.data.local.database.entity.PageEntity
import kotlinx.coroutines.flow.Flow

/**
 * 页面数据访问对象
 */
@Dao
interface PageDao {

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY `order` ASC")
    fun getPagesByDocument(documentId: String): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY `order` ASC")
    suspend fun getPagesByDocumentOnce(documentId: String): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun getPageById(id: String): PageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPage(page: PageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPages(pages: List<PageEntity>)

    @Update
    suspend fun updatePage(page: PageEntity)

    @Delete
    suspend fun deletePage(page: PageEntity)

    @Query("DELETE FROM pages WHERE id = :id")
    suspend fun deletePageById(id: String)

    @Query("DELETE FROM pages WHERE id IN (:pageIds)")
    suspend fun deletePagesByIds(pageIds: List<String>)

    @Query("DELETE FROM pages WHERE documentId = :documentId")
    suspend fun deletePagesByDocument(documentId: String)

    @Query("DELETE FROM pages WHERE documentId = :documentId")
    fun deletePagesByDocumentIdSync(documentId: String)

    /**
     * 原子性地替换文档的所有页面：先删除旧页面，再插入新页面。
     * 使用 @Transaction 保证中间不会出现 0 页面的状态。
     */
    @Transaction
    suspend fun replacePagesByDocument(documentId: String, newPages: List<PageEntity>) {
        deletePagesByDocument(documentId)
        insertPages(newPages)
    }

    @Query("SELECT * FROM pages WHERE isDirty = 1 OR syncStatus != 'synced'")
    suspend fun getPendingPages(): List<PageEntity>

    @Query("UPDATE pages SET syncStatus = :syncStatus, isDirty = :isDirty WHERE id = :pageId")
    suspend fun updateSyncStatus(pageId: String, syncStatus: String, isDirty: Boolean)
}
