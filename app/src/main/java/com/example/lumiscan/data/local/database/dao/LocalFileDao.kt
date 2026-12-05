package com.example.lumiscan.data.local.database.dao

import androidx.room.*
import com.example.lumiscan.data.local.database.entity.LocalFileEntity

/**
 * 本地文件数据访问对象
 */
@Dao
interface LocalFileDao {

    /**
     * 插入文件记录
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(file: LocalFileEntity): Long

    /**
     * 批量插入文件记录
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(files: List<LocalFileEntity>): List<Long>

    /**
     * 更新文件记录
     */
    @Update
    suspend fun update(file: LocalFileEntity)

    /**
     * 删除文件记录
     */
    @Delete
    suspend fun delete(file: LocalFileEntity)

    /**
     * 根据ID查询文件
     */
    @Query("SELECT * FROM local_files WHERE id = :id")
    suspend fun getById(id: Long): LocalFileEntity?

    /**
     * 根据本地路径查询文件
     */
    @Query("SELECT * FROM local_files WHERE local_path = :localPath LIMIT 1")
    suspend fun getByLocalPath(localPath: String): LocalFileEntity?

    /**
     * 根据OSS URL查询文件
     */
    @Query("SELECT * FROM local_files WHERE oss_url = :ossUrl LIMIT 1")
    suspend fun getByOssUrl(ossUrl: String): LocalFileEntity?

    /**
     * 获取所有待上传的文件
     */
    @Query("SELECT * FROM local_files WHERE upload_status = :status ORDER BY created_at ASC")
    suspend fun getFilesByStatus(status: String): List<LocalFileEntity>

    /**
     * 获取所有上传失败的文件
     */
    @Query("SELECT * FROM local_files WHERE upload_status = 'failed' ORDER BY updated_at DESC")
    suspend fun getFailedFiles(): List<LocalFileEntity>

    /**
     * 获取指定文档的所有文件
     */
    @Query("SELECT * FROM local_files WHERE document_id = :documentId ORDER BY created_at ASC")
    suspend fun getFilesByDocumentId(documentId: Long): List<LocalFileEntity>

    /**
     * 更新上传状态
     */
    @Query("UPDATE local_files SET upload_status = :status, upload_progress = :progress, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateUploadStatus(id: Long, status: String, progress: Int, updatedAt: Long = System.currentTimeMillis())

    /**
     * 更新OSS URL
     */
    @Query("UPDATE local_files SET oss_url = :ossUrl, upload_status = 'completed', upload_progress = 100, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateOssUrl(id: Long, ossUrl: String, updatedAt: Long = System.currentTimeMillis())

    /**
     * 更新错误信息
     */
    @Query("UPDATE local_files SET error_message = :errorMessage, upload_status = 'failed', updated_at = :updatedAt WHERE id = :id")
    suspend fun updateError(id: Long, errorMessage: String, updatedAt: Long = System.currentTimeMillis())

    /**
     * 关联文档ID
     */
    @Query("UPDATE local_files SET document_id = :documentId, updated_at = :updatedAt WHERE id = :id")
    suspend fun linkToDocument(id: Long, documentId: Long, updatedAt: Long = System.currentTimeMillis())

    /**
     * 删除指定文档的所有文件
     */
    @Query("DELETE FROM local_files WHERE document_id = :documentId")
    suspend fun deleteByDocumentId(documentId: Long)

    /**
     * 清理已完成且超过指定天数的记录
     */
    @Query("DELETE FROM local_files WHERE upload_status = 'completed' AND updated_at < :beforeTime")
    suspend fun cleanupOldRecords(beforeTime: Long)

    /**
     * 获取所有文件记录数量
     */
    @Query("SELECT COUNT(*) FROM local_files")
    suspend fun getCount(): Int

    /**
     * 获取指定状态的文件数量
     */
    @Query("SELECT COUNT(*) FROM local_files WHERE upload_status = :status")
    suspend fun getCountByStatus(status: String): Int
}

