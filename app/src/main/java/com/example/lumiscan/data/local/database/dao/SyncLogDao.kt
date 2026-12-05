package com.example.lumiscan.data.local.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.lumiscan.data.local.database.entity.SyncLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: SyncLogEntity): Long

    @Query("SELECT * FROM sync_logs ORDER BY startedAt DESC")
    fun observeLogs(): Flow<List<SyncLogEntity>>

    @Query("DELETE FROM sync_logs")
    suspend fun clearAll()
}
