package com.mokidor.atelierp.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mokidor.atelierp.data.local.entity.WorkflowTemplateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowTemplateDao {

    @Query("SELECT * FROM workflow_templates ORDER BY updatedAt DESC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<WorkflowTemplateEntity>>

    @Query("SELECT * FROM workflow_templates ORDER BY updatedAt DESC, name COLLATE NOCASE ASC")
    suspend fun getAllOnce(): List<WorkflowTemplateEntity>

    @Query("SELECT * FROM workflow_templates WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): WorkflowTemplateEntity?

    @Query(
        """
        SELECT * FROM workflow_templates
        WHERE contentFingerprint = :fingerprint COLLATE NOCASE
        ORDER BY updatedAt DESC, name COLLATE NOCASE ASC
        """,
    )
    suspend fun findByContentFingerprint(fingerprint: String): List<WorkflowTemplateEntity>

    @Upsert
    suspend fun upsert(entity: WorkflowTemplateEntity)

    @Query("DELETE FROM workflow_templates WHERE id = :id")
    suspend fun deleteById(id: String)
}
