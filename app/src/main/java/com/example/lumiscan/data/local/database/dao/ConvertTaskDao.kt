package com.example.lumiscan.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.lumiscan.data.local.database.entity.ConvertTaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConvertTaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: ConvertTaskEntity)

    @Update
    suspend fun update(task: ConvertTaskEntity)

    @Query("SELECT * FROM convert_tasks WHERE task_id = :taskId LIMIT 1")
    suspend fun getByTaskId(taskId: String): ConvertTaskEntity?

    @Query("SELECT * FROM convert_tasks WHERE task_id = :taskId LIMIT 1")
    fun observeByTaskId(taskId: String): Flow<ConvertTaskEntity?>

    @Query("SELECT * FROM convert_tasks WHERE status IN ('pending', 'processing', 'retry_waiting') ORDER BY created_at ASC")
    suspend fun getActiveTasks(): List<ConvertTaskEntity>

    @Query("SELECT * FROM convert_tasks ORDER BY updated_at DESC")
    fun observeAllTasks(): Flow<List<ConvertTaskEntity>>

    @Query("UPDATE convert_tasks SET notification_sent = :sent, updated_at = :updatedAt WHERE task_id = :taskId")
    suspend fun updateNotificationSent(
        taskId: String,
        sent: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    )
}

