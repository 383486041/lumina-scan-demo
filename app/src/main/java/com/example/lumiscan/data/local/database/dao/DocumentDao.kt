package com.example.lumiscan.data.local.database.dao

import androidx.room.*
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.model.DocumentWithPages
import kotlinx.coroutines.flow.Flow

/**
 * 文档数据访问对象
 */
@Dao
interface DocumentDao {

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun getAllDocuments(): Flow<List<DocumentEntity>>

    @Transaction
    @Query("SELECT * FROM documents WHERE isDeleted = 0 ORDER BY updatedAt DESC")
    fun getAllDocumentsWithPages(): Flow<List<DocumentWithPages>>

    @Query("SELECT * FROM documents WHERE folderId = :folderId ORDER BY updatedAt DESC")
    fun getDocumentsByFolder(folderId: String?): Flow<List<DocumentEntity>>

    @Transaction
    @Query("SELECT * FROM documents WHERE folderId = :folderId AND isDeleted = 0 ORDER BY updatedAt DESC")
    fun getDocumentsWithPagesByFolder(folderId: String?): Flow<List<DocumentWithPages>>

    @Transaction
    @Query("SELECT * FROM documents WHERE folderId = :folderId AND isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getDocumentsWithPagesByFolderOnce(folderId: String?): List<DocumentWithPages>

    @Query("SELECT * FROM documents WHERE isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getAllDocumentsOnce(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getDocumentById(id: String): DocumentEntity?

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :id LIMIT 1")
    suspend fun getDocumentWithPages(id: String): DocumentWithPages?

    @Query("SELECT * FROM documents WHERE cloudId = :cloudId LIMIT 1")
    suspend fun getDocumentByCloudId(cloudId: Long): DocumentEntity?

    @Query("SELECT * FROM documents WHERE docType = 'id_photo' AND idPhotoId = :idPhotoId LIMIT 1")
    suspend fun getDocumentByIdPhotoId(idPhotoId: Int): DocumentEntity?

    @Query("SELECT * FROM documents WHERE docType = 'id_photo' AND idPhotoId = :idPhotoId")
    suspend fun getDocumentsByIdPhotoId(idPhotoId: Int): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE title LIKE '%' || :query || '%' ORDER BY updatedAt DESC")
    fun searchDocuments(query: String): Flow<List<DocumentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocuments(documents: List<DocumentEntity>)

    @Update
    suspend fun updateDocument(document: DocumentEntity)

    @Delete
    suspend fun deleteDocument(document: DocumentEntity)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocumentById(id: String)

    @Query("DELETE FROM documents WHERE id = :id")
    fun deleteDocumentByIdSync(id: String)

    @Query("SELECT * FROM documents WHERE isDeleted = 0 ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecentDocuments(limit: Int): List<DocumentEntity>

    @Transaction
    @Query("SELECT * FROM documents WHERE isDeleted = 0 ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecentDocumentsWithPages(limit: Int): List<DocumentWithPages>

    @Query("UPDATE documents SET isDeleted = 1, deletedAt = :deletedAt, isDirty = 1, syncStatus = 'pending' WHERE id = :id")
    suspend fun softDeleteDocument(id: String, deletedAt: Long)

    @Query("SELECT * FROM documents WHERE (isDirty = 1 OR syncStatus != 'synced') AND isDeleted = 0")
    suspend fun getPendingDocuments(): List<DocumentEntity>

    @Query(
        "UPDATE documents " +
            "SET syncStatus = :syncStatus, lastSyncedAt = :lastSyncedAt, isDirty = :isDirty, " +
            "syncError = :syncError, syncRetryCount = :syncRetryCount " +
            "WHERE id = :documentId"
    )
    suspend fun updateSyncState(
        documentId: String,
        syncStatus: String,
        lastSyncedAt: Long?,
        isDirty: Boolean,
        syncError: String?,
        syncRetryCount: Int
    )

    @Query("UPDATE documents SET syncStatus = :syncStatus, syncError = :error WHERE id = :id")
    suspend fun updateSyncStatus(id: String, syncStatus: String, error: String? = null)

    @Query("UPDATE documents SET folderId = :newFolderId WHERE id IN (:documentIds)")
    suspend fun moveDocuments(documentIds: List<String>, newFolderId: String?)

    // 本地文件夹分类相关查询（使用 localFolderId，不受云端同步影响）
    @Transaction
    @Query("SELECT * FROM documents WHERE localFolderId = :localFolderId AND isDeleted = 0 ORDER BY updatedAt DESC")
    fun getDocumentsByLocalFolder(localFolderId: String): Flow<List<DocumentWithPages>>

    @Transaction
    @Query("SELECT * FROM documents WHERE localFolderId IS NULL AND isDeleted = 0 ORDER BY updatedAt DESC")
    fun getDocumentsByLocalFolderNull(): Flow<List<DocumentWithPages>>

    @Transaction
    @Query("SELECT * FROM documents WHERE localFolderId = :localFolderId AND isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getDocumentsByLocalFolderOnce(localFolderId: String): List<DocumentWithPages>

    @Transaction
    @Query("SELECT * FROM documents WHERE localFolderId IS NULL AND isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getDocumentsByLocalFolderNullOnce(): List<DocumentWithPages>

    @Query("UPDATE documents SET localFolderId = :localFolderId WHERE id IN (:documentIds)")
    suspend fun moveDocumentsToLocalFolder(documentIds: List<String>, localFolderId: String?)

    // 云端文件夹分类相关查询（使用 folderId，与云端同步）
    @Transaction
    @Query("SELECT * FROM documents WHERE folderId = :folderId AND isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getDocumentsByCloudFolderOnce(folderId: String): List<DocumentWithPages>

    @Transaction
    @Query("SELECT * FROM documents WHERE folderId IS NULL AND isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getDocumentsByCloudFolderNullOnce(): List<DocumentWithPages>

    @Query("UPDATE documents SET folderId = :folderId, isDirty = 1, syncStatus = 'pending' WHERE id IN (:documentIds)")
    suspend fun moveDocumentsToCloudFolder(documentIds: List<String>, folderId: String?)

    // 收藏相关查询
    @Query("SELECT * FROM documents WHERE isFavorite = 1 AND isDeleted = 0 ORDER BY updatedAt DESC")
    fun getFavoriteDocuments(): Flow<List<DocumentEntity>>

    @Transaction
    @Query("SELECT * FROM documents WHERE isFavorite = 1 AND isDeleted = 0 ORDER BY updatedAt DESC")
    fun getFavoriteDocumentsWithPages(): Flow<List<DocumentWithPages>>

    @Query("SELECT * FROM documents WHERE isFavorite = 1 AND isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getFavoriteDocumentsOnce(): List<DocumentEntity>

    @Query("SELECT COUNT(*) FROM documents WHERE isFavorite = 1 AND isDeleted = 0")
    fun getFavoriteCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM documents WHERE isDeleted = 0")
    fun getDocumentCount(): Flow<Int>

    @Query("UPDATE documents SET isFavorite = :isFavorite WHERE id = :documentId")
    suspend fun updateFavoriteStatus(documentId: String, isFavorite: Boolean)

    // 格式缓存相关查询
    @Query("UPDATE documents SET wordUrl = :wordUrl WHERE id = :documentId")
    suspend fun updateWordUrl(documentId: String, wordUrl: String?)

    @Query("UPDATE documents SET excelUrl = :excelUrl WHERE id = :documentId")
    suspend fun updateExcelUrl(documentId: String, excelUrl: String?)

    @Query("UPDATE documents SET pdfUrl = :pdfUrl WHERE id = :documentId")
    suspend fun updatePdfUrl(documentId: String, pdfUrl: String?)

    @Query("UPDATE documents SET pdfUrl = :pdfUrl, updatedAt = :updatedAt, isDirty = 1, syncStatus = 'pending' WHERE id = :documentId")
    suspend fun updatePdfUrlAndMarkDirty(documentId: String, pdfUrl: String?, updatedAt: Long)

    @Query("UPDATE documents SET wordUrl = NULL, excelUrl = NULL, pdfUrl = NULL WHERE id = :documentId")
    suspend fun clearFormatUrls(documentId: String)

    @Query("SELECT COUNT(*) FROM documents WHERE docType = :docType AND isDeleted = 0")
    suspend fun getCountByDocType(docType: String): Int

    @Query("SELECT * FROM documents WHERE docType = :docType AND isDeleted = 0 ORDER BY updatedAt DESC")
    suspend fun getByDocType(docType: String): List<DocumentEntity>
}
