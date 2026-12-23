package com.mokidor.atelierp.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.mokidor.atelierp.data.local.entity.ComfyServerEntity
import com.mokidor.atelierp.domain.model.ServerCapabilities
import kotlinx.coroutines.flow.Flow

@Dao
interface ComfyServerDao {

    @Query("SELECT * FROM comfy_servers ORDER BY isActive DESC, createdAt ASC, alias COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ComfyServerEntity>>

    @Query("SELECT * FROM comfy_servers WHERE isActive = 1 LIMIT 1")
    fun observeActive(): Flow<ComfyServerEntity?>

    @Query("SELECT * FROM comfy_servers ORDER BY isActive DESC, createdAt ASC, alias COLLATE NOCASE ASC")
    suspend fun getAllOnce(): List<ComfyServerEntity>

    @Query("SELECT * FROM comfy_servers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ComfyServerEntity?

    @Upsert
    suspend fun upsert(entity: ComfyServerEntity)

    @Query("UPDATE comfy_servers SET isActive = 0")
    suspend fun clearActive()

    @Query("UPDATE comfy_servers SET isActive = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markActive(id: String, updatedAt: Long)

    @Transaction
    suspend fun setActive(id: String, updatedAt: Long) {
        clearActive()
        markActive(id, updatedAt)
    }

    @Transaction
    suspend fun upsertAndActivate(entity: ComfyServerEntity) {
        clearActive()
        upsert(entity.copy(isActive = true))
    }

    @Query(
        "UPDATE comfy_servers SET capabilities = :capabilities, lastCheckedAt = :checkedAt, updatedAt = :checkedAt WHERE id = :id",
    )
    suspend fun updateCapabilities(
        id: String,
        capabilities: ServerCapabilities,
        checkedAt: Long,
    )

    @Query("DELETE FROM comfy_servers WHERE id = :id")
    suspend fun deleteById(id: String)
}
