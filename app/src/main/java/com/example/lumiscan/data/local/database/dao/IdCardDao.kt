package com.example.lumiscan.data.local.database.dao

import androidx.room.*
import com.example.lumiscan.data.local.database.entity.IdCardEntity
import kotlinx.coroutines.flow.Flow

/**
 * 证件扫描文档数据访问对象
 */
@Dao
interface IdCardDao {

    @Query("SELECT * FROM id_cards ORDER BY updatedAt DESC")
    fun getAll(): Flow<List<IdCardEntity>>

    @Query("SELECT * FROM id_cards ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<IdCardEntity>

    @Query("SELECT * FROM id_cards ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<IdCardEntity>

    @Query("SELECT * FROM id_cards WHERE id = :id")
    suspend fun getById(id: String): IdCardEntity?

    @Query("SELECT * FROM id_cards WHERE title LIKE '%' || :query || '%' ORDER BY updatedAt DESC")
    fun search(query: String): Flow<List<IdCardEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: IdCardEntity)

    @Update
    suspend fun update(entity: IdCardEntity)

    @Delete
    suspend fun delete(entity: IdCardEntity)

    @Query("DELETE FROM id_cards WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM id_cards WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("SELECT COUNT(*) FROM id_cards")
    suspend fun getCount(): Int

    @Query("SELECT * FROM id_cards WHERE cardType = :cardType ORDER BY updatedAt DESC")
    suspend fun getByCardType(cardType: String): List<IdCardEntity>

    @Query("SELECT COUNT(*) FROM id_cards WHERE cardType = :cardType")
    suspend fun getCountByCardType(cardType: String): Int
}
