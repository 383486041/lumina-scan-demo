package com.example.lumiscan.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.lumiscan.data.local.database.entity.UploadTaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UploadTaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: UploadTaskEntity): Long

    @Update
    suspend fun update(task: UploadTaskEntity)

    @Query("SELECT * FROM upload_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getById(taskId: Long): UploadTaskEntity?

    @Query("SELECT * FROM upload_tasks WHERE batch_id = :batchId ORDER BY id ASC")
    suspend fun getByBatchId(batchId: String): List<UploadTaskEntity>

    @Query("SELECT * FROM upload_tasks WHERE batch_id = :batchId ORDER BY id ASC")
    fun observeByBatchId(batchId: String): Flow<List<UploadTaskEntity>>

    @Query(
        """
        SELECT * FROM upload_tasks
        WHERE batch_id = :batchId
          AND upload_status IN ('pending', 'uploading', 'retry_waiting')
        ORDER BY id ASC
        """
    )
    suspend fun getRunnableTasksByBatchId(batchId: String): List<UploadTaskEntity>

    @Query("UPDATE upload_tasks SET upload_status = 'pending', updated_at = :updatedAt WHERE batch_id = :batchId AND upload_status = 'uploading'")
    suspend fun resetUploadingToPending(batchId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM upload_tasks WHERE batch_id = :batchId")
    suspend fun countByBatch(batchId: String): Int

    @Query("SELECT COUNT(*) FROM upload_tasks WHERE batch_id = :batchId AND upload_status = :status")
    suspend fun countByBatchAndStatus(batchId: String, status: String): Int

    @Query(
        """
        SELECT DISTINCT batch_id FROM upload_tasks
        WHERE upload_status IN ('pending', 'uploading', 'retry_waiting')
        """
    )
    suspend fun getActiveBatchIds(): List<String>
}
