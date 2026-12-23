package com.mokidor.atelierp.data.local.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.mokidor.atelierp.data.local.AtelierTypeConverters
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptSummary
import com.mokidor.atelierp.domain.model.PromptSummaryWithImages
import com.mokidor.atelierp.domain.model.PromptWithImages

/**
 * Room entity for an offline prompt entry.
 * Stores [seed] as [String] to preserve full 64-bit integer precision.
 * Stores optional captured ComfyUI API/UI workflows and serialized model/LoRA resource metadata
 * in dedicated columns so lightweight list projections can exclude large JSON payloads.
 * Never stores any authentication credentials or secrets.
 */
@Entity(
    tableName = "prompts",
    indices = [
        Index(value = ["updatedAt"]),
        Index(value = ["createdAt"]),
        Index(value = ["baseModel"]),
    ],
)
data class PromptEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val positivePrompt: String,
    val negativePrompt: String = "",
    val tags: List<String> = emptyList(),
    val baseModel: String = "",
    val loras: List<LoraSpec> = emptyList(),
    val seed: String = "",
    val steps: Int? = null,
    val cfg: Double? = null,
    val sampler: String = "",
    val scheduler: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val sourceUrl: String = "",
    val notes: String = "",
    val coverImageId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val workflowApiJson: String? = null,
    val workflowUiJson: String? = null,
    val resourcesJson: String = "[]",
    val resourceCount: Int = 0,
    val isNsfw: Boolean = false,
)

/**
 * Lightweight SQL projection of [PromptEntity] for library listing screens.
 * Explicitly excludes `workflowApiJson`, `workflowUiJson`, and `resourcesJson` so large
 * workflow JSON blobs are never loaded into list memory.
 */
data class PromptSummaryEntity(
    val id: String,
    val title: String,
    val positivePrompt: String,
    val negativePrompt: String = "",
    val tags: List<String> = emptyList(),
    val baseModel: String = "",
    val loras: List<LoraSpec> = emptyList(),
    val seed: String = "",
    val steps: Int? = null,
    val cfg: Double? = null,
    val sampler: String = "",
    val scheduler: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val sourceUrl: String = "",
    val notes: String = "",
    val coverImageId: String? = null,
    val hasWorkflow: Boolean = false,
    val resourceCount: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val isNsfw: Boolean = false,
)

data class PromptWithImagesRelation(
    @Embedded
    val prompt: PromptEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "promptId",
    )
    val images: List<PromptImageEntity>,
) {
    fun toDomain(): PromptWithImages = PromptWithImages(
        prompt = prompt.toDomain(),
        images = images
            .sortedWith(compareBy<PromptImageEntity> { it.createdAt }.thenBy { it.id })
            .map { it.toDomain() },
    )
}

data class PromptSummaryWithImagesRelation(
    @Embedded
    val prompt: PromptSummaryEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "promptId",
    )
    val images: List<PromptImageEntity>,
) {
    fun toDomain(): PromptSummaryWithImages = PromptSummaryWithImages(
        prompt = prompt.toDomain(),
        images = images
            .sortedWith(compareBy<PromptImageEntity> { it.createdAt }.thenBy { it.id })
            .map { it.toDomain() },
    )
}

fun PromptEntity.toDomain(): PromptEntry = PromptEntry(
    id = id,
    title = title,
    positivePrompt = positivePrompt,
    negativePrompt = negativePrompt,
    tags = tags,
    baseModel = baseModel,
    loras = loras,
    seed = seed,
    steps = steps,
    cfg = cfg,
    sampler = sampler,
    scheduler = scheduler,
    width = width,
    height = height,
    sourceUrl = sourceUrl,
    notes = notes,
    coverImageId = coverImageId,
    createdAt = createdAt,
    updatedAt = updatedAt,
    workflowApiJson = workflowApiJson,
    workflowUiJson = workflowUiJson,
    resources = AtelierTypeConverters.decodePromptResources(resourcesJson),
    isNsfw = isNsfw,
)

fun PromptSummaryEntity.toDomain(): PromptSummary = PromptSummary(
    id = id,
    title = title,
    positivePrompt = positivePrompt,
    negativePrompt = negativePrompt,
    tags = tags,
    baseModel = baseModel,
    loras = loras,
    seed = seed,
    steps = steps,
    cfg = cfg,
    sampler = sampler,
    scheduler = scheduler,
    width = width,
    height = height,
    sourceUrl = sourceUrl,
    notes = notes,
    coverImageId = coverImageId,
    hasWorkflow = hasWorkflow,
    resourceCount = resourceCount,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isNsfw = isNsfw,
)

fun PromptEntry.toEntity(): PromptEntity = PromptEntity(
    id = id,
    title = title,
    positivePrompt = positivePrompt,
    negativePrompt = negativePrompt,
    tags = tags,
    baseModel = baseModel,
    loras = loras,
    seed = seed,
    steps = steps,
    cfg = cfg,
    sampler = sampler,
    scheduler = scheduler,
    width = width,
    height = height,
    sourceUrl = sourceUrl,
    notes = notes,
    coverImageId = coverImageId,
    createdAt = createdAt,
    updatedAt = updatedAt,
    workflowApiJson = workflowApiJson?.trim()?.takeIf { it.isNotEmpty() },
    workflowUiJson = workflowUiJson?.trim()?.takeIf { it.isNotEmpty() },
    resourcesJson = AtelierTypeConverters.encodePromptResources(resources),
    resourceCount = resources.size,
    isNsfw = isNsfw,
)
