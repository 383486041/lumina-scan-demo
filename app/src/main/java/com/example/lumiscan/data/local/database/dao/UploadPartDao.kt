package com.example.lumiscan.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.lumiscan.data.local.database.entity.UploadPartEntity

@Dao
interface UploadPartDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(parts: List<UploadPartEntity>)

    @Update
    suspend fun update(part: UploadPartEntity)

    @Query("SELECT * FROM upload_parts WHERE task_id = :taskId ORDER BY part_index ASC")
    suspend fun getByTaskId(taskId: Long): List<UploadPartEntity>

    @Query("SELECT * FROM upload_parts WHERE task_id = :taskId AND part_status != 'completed' ORDER BY part_index ASC")
    suspend fun getPendingParts(taskId: Long): List<UploadPartEntity>

    @Query("UPDATE upload_parts SET part_status = 'pending', updated_at = :updatedAt WHERE task_id = :taskId AND part_status = 'uploading'")
    suspend fun resetUploadingToPending(taskId: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM upload_parts WHERE task_id = :taskId AND part_status = 'completed'")
    suspend fun countCompletedParts(taskId: Long): Int

    @Query("DELETE FROM upload_parts WHERE task_id = :taskId")
    suspend fun deleteByTaskId(taskId: Long)
}

