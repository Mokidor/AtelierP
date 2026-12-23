package com.mokidor.atelierp.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.mokidor.atelierp.data.local.entity.PromptDedupIndexEntity
import com.mokidor.atelierp.data.local.entity.PromptEntity
import com.mokidor.atelierp.data.local.entity.PromptImageEntity
import com.mokidor.atelierp.data.local.entity.PromptSummaryWithImagesRelation
import com.mokidor.atelierp.data.local.entity.PromptWithImagesRelation
import kotlinx.coroutines.flow.Flow

@Dao
interface PromptDao {

    @Transaction
    @Query("SELECT * FROM prompts ORDER BY updatedAt DESC, createdAt DESC")
    fun observeAllPromptsWithImages(): Flow<List<PromptWithImagesRelation>>

    @Transaction
    @Query(
        """
        SELECT
            id,
            title,
            positivePrompt,
            negativePrompt,
            tags,
            baseModel,
            loras,
            seed,
            steps,
            cfg,
            sampler,
            scheduler,
            width,
            height,
            sourceUrl,
            notes,
            coverImageId,
            (CASE
                WHEN (workflowApiJson IS NOT NULL AND length(trim(workflowApiJson)) > 0)
                  OR (workflowUiJson IS NOT NULL AND length(trim(workflowUiJson)) > 0)
                THEN 1
                ELSE 0
            END) AS hasWorkflow,
            resourceCount,
            createdAt,
            updatedAt,
            isNsfw,
            canonicalSourceKey,
            workflowFingerprint
        FROM prompts
        ORDER BY updatedAt DESC, createdAt DESC
        """,
    )
    fun observePromptSummariesWithImages(): Flow<List<PromptSummaryWithImagesRelation>>

    @Query(
        """
        SELECT id, title, canonicalSourceKey, sourceUrl, workflowFingerprint
        FROM prompts
        ORDER BY updatedAt DESC, createdAt DESC
        """,
    )
    fun observePromptDedupIndex(): Flow<List<PromptDedupIndexEntity>>

    @Transaction
    @Query("SELECT * FROM prompts ORDER BY updatedAt DESC, createdAt DESC")
    suspend fun getAllPromptsWithImagesOnce(): List<PromptWithImagesRelation>

    @Query("SELECT * FROM prompts ORDER BY updatedAt DESC, createdAt DESC")
    suspend fun getAllPromptsOnce(): List<PromptEntity>

    @Transaction
    @Query("SELECT * FROM prompts WHERE id = :promptId LIMIT 1")
    fun observePromptWithImages(promptId: String): Flow<PromptWithImagesRelation?>

    @Transaction
    @Query("SELECT * FROM prompts WHERE id = :promptId LIMIT 1")
    suspend fun getPromptWithImages(promptId: String): PromptWithImagesRelation?

    @Query("SELECT * FROM prompts WHERE id = :promptId LIMIT 1")
    suspend fun getPromptById(promptId: String): PromptEntity?

    @Query(
        """
        SELECT * FROM prompts
        WHERE canonicalSourceKey = :canonicalSourceKey COLLATE NOCASE
        ORDER BY updatedAt DESC, createdAt DESC
        """,
    )
    suspend fun findByCanonicalSourceKey(canonicalSourceKey: String): List<PromptEntity>

    @Query(
        """
        SELECT * FROM prompts
        WHERE workflowFingerprint = :workflowFingerprint COLLATE NOCASE
        ORDER BY updatedAt DESC, createdAt DESC
        """,
    )
    suspend fun findByWorkflowFingerprint(workflowFingerprint: String): List<PromptEntity>

    @Query("SELECT tags FROM prompts WHERE tags != '' AND tags != '[]'")
    fun observeAllTagJsonRows(): Flow<List<String>>

    @Query("SELECT DISTINCT baseModel FROM prompts WHERE TRIM(baseModel) != '' ORDER BY baseModel COLLATE NOCASE ASC")
    fun observeAllBaseModels(): Flow<List<String>>

    @Upsert
    suspend fun upsertPrompt(prompt: PromptEntity)

    @Query("DELETE FROM prompts WHERE id = :promptId")
    suspend fun deletePrompt(promptId: String)

    @Query("DELETE FROM prompts WHERE id IN (:ids)")
    suspend fun deletePromptsByIdsChunk(ids: List<String>)

    @Transaction
    suspend fun deletePromptsByIds(ids: List<String>) {
        val distinctIds = ids.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (distinctIds.isEmpty()) return
        distinctIds.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
            deletePromptsByIdsChunk(chunk)
        }
    }

    @Query("UPDATE prompts SET coverImageId = :coverImageId, updatedAt = :updatedAt WHERE id = :promptId")
    suspend fun updateCoverImage(promptId: String, coverImageId: String?, updatedAt: Long)

    @Query("UPDATE prompts SET seed = :seed, updatedAt = :updatedAt WHERE id = :promptId")
    suspend fun updateSeed(promptId: String, seed: String, updatedAt: Long)

    @Query(
        """
        UPDATE prompts
        SET workflowApiJson = :workflowApiJson,
            workflowUiJson = :workflowUiJson,
            workflowFingerprint = :workflowFingerprint,
            resourcesJson = COALESCE(:resourcesJson, resourcesJson),
            resourceCount = COALESCE(:resourceCount, resourceCount),
            updatedAt = :updatedAt
        WHERE id = :promptId
        """,
    )
    suspend fun updateWorkflowAndResources(
        promptId: String,
        workflowApiJson: String?,
        workflowUiJson: String?,
        workflowFingerprint: String?,
        resourcesJson: String?,
        resourceCount: Int?,
        updatedAt: Long,
    )

    @Query(
        """
        UPDATE prompts
        SET workflowApiJson = NULL,
            workflowUiJson = NULL,
            workflowFingerprint = NULL,
            resourcesJson = CASE WHEN :clearResources = 1 THEN '[]' ELSE resourcesJson END,
            resourceCount = CASE WHEN :clearResources = 1 THEN 0 ELSE resourceCount END,
            updatedAt = :updatedAt
        WHERE id = :promptId
        """,
    )
    suspend fun clearWorkflow(
        promptId: String,
        clearResources: Boolean,
        updatedAt: Long,
    )

    @Query("UPDATE prompts SET updatedAt = :updatedAt WHERE id = :promptId")
    suspend fun touchPromptUpdatedAt(promptId: String, updatedAt: Long)

    @Upsert
    suspend fun upsertImage(image: PromptImageEntity)

    @Query("SELECT * FROM prompt_images WHERE id = :imageId LIMIT 1")
    suspend fun getImageById(imageId: String): PromptImageEntity?

    @Query("SELECT * FROM prompt_images WHERE promptId = :promptId ORDER BY createdAt ASC, id ASC")
    suspend fun getImagesForPrompt(promptId: String): List<PromptImageEntity>

    @Query("SELECT * FROM prompt_images WHERE promptId IN (:promptIds) ORDER BY createdAt ASC, id ASC")
    suspend fun getImagesForPromptsChunk(promptIds: List<String>): List<PromptImageEntity>

    @Transaction
    suspend fun getImagesForPrompts(promptIds: List<String>): List<PromptImageEntity> {
        val distinctIds = promptIds.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (distinctIds.isEmpty()) return emptyList()
        return distinctIds.chunked(SQLITE_BIND_CHUNK_SIZE).flatMap { chunk ->
            getImagesForPromptsChunk(chunk)
        }
    }

    @Query("SELECT * FROM prompt_images WHERE sourceRef = :sourceRef LIMIT 1")
    suspend fun findImageBySourceRef(sourceRef: String): PromptImageEntity?

    @Query("SELECT COUNT(*) FROM prompt_images WHERE localPath = :localPath")
    suspend fun countImagesByLocalPath(localPath: String): Int

    @Query("UPDATE prompt_images SET isCover = 0 WHERE promptId = :promptId")
    suspend fun clearCoverFlagsForPrompt(promptId: String)

    @Query("UPDATE prompt_images SET isCover = 1 WHERE id = :imageId AND promptId = :promptId")
    suspend fun markImageAsCover(promptId: String, imageId: String)

    @Query("DELETE FROM prompt_images WHERE id = :imageId")
    suspend fun deleteImage(imageId: String)

    @Transaction
    suspend fun setCoverImageTransaction(
        promptId: String,
        imageId: String?,
        updatedAt: Long,
    ) {
        clearCoverFlagsForPrompt(promptId)
        if (!imageId.isNullOrBlank()) {
            markImageAsCover(promptId, imageId)
        }
        updateCoverImage(promptId, imageId, updatedAt)
    }

    companion object {
        private const val SQLITE_BIND_CHUNK_SIZE = 500
    }
}
