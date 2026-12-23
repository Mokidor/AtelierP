package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSortOrder
import com.mokidor.atelierp.domain.model.PromptSummaryWithImages
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.model.toSummaryWithImages
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface PromptRepository {
    fun observeAllPromptsWithImages(
        query: String = "",
        tag: String? = null,
        baseModel: String? = null,
        sortOrder: PromptSortOrder = PromptSortOrder.UPDATED_DESC,
    ): Flow<List<PromptWithImages>>

    fun observePromptSummariesWithImages(
        query: String = "",
        tag: String? = null,
        baseModel: String? = null,
        sortOrder: PromptSortOrder = PromptSortOrder.UPDATED_DESC,
    ): Flow<List<PromptSummaryWithImages>> =
        observeAllPromptsWithImages(query, tag, baseModel, sortOrder).map { list ->
            list.map { it.toSummaryWithImages() }
        }

    fun observePromptWithImages(promptId: String): Flow<PromptWithImages?>
    fun observeAllTags(): Flow<List<String>>
    fun observeAllBaseModels(): Flow<List<String>>

    suspend fun getPromptWithImages(promptId: String): PromptWithImages?
    suspend fun upsertPrompt(entry: PromptEntry): PromptEntry
    suspend fun deletePrompt(promptId: String)
    suspend fun addImageToPrompt(
        promptId: String,
        image: PromptImage,
        setAsCoverIfFirst: Boolean = true,
    ): PromptImage
    suspend fun setCoverImage(promptId: String, imageId: String)
    suspend fun deleteImage(imageId: String)
    suspend fun clonePrompt(promptId: String, newTitleSuffix: String = " (副本)"): PromptEntry?
    suspend fun findImageBySourceRef(sourceRef: String): PromptImage?
    suspend fun updateSeed(promptId: String, seed: String)

    suspend fun updateWorkflowAndResources(
        promptId: String,
        workflowApiJson: String?,
        workflowUiJson: String?,
        resources: List<PromptResource>?,
    ) {}
}
