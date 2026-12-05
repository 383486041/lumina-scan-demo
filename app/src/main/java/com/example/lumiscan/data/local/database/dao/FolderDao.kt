package com.example.lumiscan.data.local.database.dao

import androidx.room.*
import com.example.lumiscan.data.local.database.entity.FolderEntity
import kotlinx.coroutines.flow.Flow

/**
 * 文件夹数据访问对象
 */
@Dao
interface FolderDao {

    @Query("SELECT * FROM folders ORDER BY isSystemFolder DESC, createdAt DESC")
    fun getAllFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY isSystemFolder DESC, createdAt DESC")
    suspend fun getAllFoldersOnce(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE parentId = :parentId ORDER BY isSystemFolder DESC, createdAt DESC")
    fun getFoldersByParent(parentId: String?): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE parentId IS NULL ORDER BY isSystemFolder DESC, createdAt DESC")
    fun getRootFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE parentId IS NULL ORDER BY isSystemFolder DESC, createdAt DESC")
    suspend fun getRootFoldersOnce(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun getFolderById(id: String): FolderEntity?

    @Query("SELECT * FROM folders WHERE isSystemFolder = 1 ORDER BY createdAt DESC")
    suspend fun getSystemFolders(): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: FolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolders(folders: List<FolderEntity>)

    @Update
    suspend fun updateFolder(folder: FolderEntity)

    @Delete
    suspend fun deleteFolder(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteFolderById(id: String)

    @Query("DELETE FROM folders WHERE isSystemFolder = 0")
    suspend fun deleteAllUserFolders()

    @Query("DELETE FROM folders")
    suspend fun deleteAllFolders()

    @Query("UPDATE folders SET documentCount = :count WHERE id = :folderId")
    suspend fun updateDocumentCount(folderId: String, count: Int)
}