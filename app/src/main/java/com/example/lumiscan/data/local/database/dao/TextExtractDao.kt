package com.example.lumiscan.data.local.database.dao

import androidx.room.*
import com.example.lumiscan.data.local.database.entity.TextExtractEntity
import kotlinx.coroutines.flow.Flow

/**
 * 文字提取文档数据访问对象
 */
@Dao
interface TextExtractDao {

    @Query("SELECT * FROM text_extracts ORDER BY updatedAt DESC")
    fun getAll(): Flow<List<TextExtractEntity>>

    @Query("SELECT * FROM text_extracts ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<TextExtractEntity>

    @Query("SELECT * FROM text_extracts ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<TextExtractEntity>

    @Query("SELECT * FROM text_extracts WHERE id = :id")
    suspend fun getById(id: String): TextExtractEntity?

    @Query("SELECT * FROM text_extracts WHERE title LIKE '%' || :query || '%' ORDER BY updatedAt DESC")
    fun search(query: String): Flow<List<TextExtractEntity>>

    @Query("SELECT * FROM text_extracts WHERE title LIKE '%' || :query || '%' OR ocrContent LIKE '%' || :query || '%' ORDER BY updatedAt DESC")
    fun searchWithContent(query: String): Flow<List<TextExtractEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TextExtractEntity)

    @Update
    suspend fun update(entity: TextExtractEntity)

    @Delete
    suspend fun delete(entity: TextExtractEntity)

    @Query("DELETE FROM text_extracts WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM text_extracts WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("SELECT COUNT(*) FROM text_extracts")
    suspend fun getCount(): Int
}
