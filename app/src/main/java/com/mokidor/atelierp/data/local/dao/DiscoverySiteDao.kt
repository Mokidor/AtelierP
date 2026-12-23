package com.mokidor.atelierp.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.mokidor.atelierp.data.local.entity.DiscoverySiteEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DiscoverySiteDao {

    @Query("SELECT * FROM discovery_sites ORDER BY isActive DESC, createdAt ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<DiscoverySiteEntity>>

    @Query("SELECT * FROM discovery_sites WHERE isActive = 1 LIMIT 1")
    fun observeActive(): Flow<DiscoverySiteEntity?>

    @Query("SELECT * FROM discovery_sites ORDER BY isActive DESC, createdAt ASC, name COLLATE NOCASE ASC")
    suspend fun getAllOnce(): List<DiscoverySiteEntity>

    @Query("SELECT * FROM discovery_sites WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DiscoverySiteEntity?

    @Upsert
    suspend fun upsert(entity: DiscoverySiteEntity)

    @Query("UPDATE discovery_sites SET isActive = 0")
    suspend fun clearActive()

    @Query("UPDATE discovery_sites SET isActive = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markActive(id: String, updatedAt: Long)

    @Transaction
    suspend fun setActive(id: String, updatedAt: Long) {
        clearActive()
        markActive(id, updatedAt)
    }

    @Transaction
    suspend fun upsertAndActivate(entity: DiscoverySiteEntity) {
        clearActive()
        upsert(entity.copy(isActive = true))
    }

    @Query("DELETE FROM discovery_sites WHERE id = :id")
    suspend fun deleteById(id: String)
}
