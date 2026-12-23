package com.mokidor.atelierp.data.local.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.mokidor.atelierp.data.local.AtelierTypeConverters
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptDedupIndex
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptSummary
import com.mokidor.atelierp.domain.model.PromptSummaryWithImages
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.parser.DeduplicationEngine

/**
 * Room entity for an offline prompt entry.
 * Stores [seed] as [String] to preserve full 64-bit integer precision.
 * Stores optional captured ComfyUI API/UI workflows and serialized model/LoRA resource metadata
 * in dedicated columns so lightweight list projections can exclude large JSON payloads.
 * Stores indexed deduplication keys ([canonicalSourceKey], [workflowFingerprint]) for fast
 * full-chain duplicate detection without reading workflow JSON blobs.
 * Never stores any authentication credentials or secrets.
 */
@Entity(
    tableName = "prompts",
    indices = [
        Index(value = ["updatedAt"]),
        Index(value = ["createdAt"]),
        Index(value = ["baseModel"]),
        Index(value = ["canonicalSourceKey"]),
        Index(value = ["workflowFingerprint"]),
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
    val canonicalSourceKey: String? = null,
    val workflowFingerprint: String? = null,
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
    val canonicalSourceKey: String? = null,
    val workflowFingerprint: String? = null,
)

/**
 * Ultra-lightweight SQL projection of [PromptEntity] containing only deduplication identifiers
 * so Discover/Library screens can check collected status without loading prompt text or workflows.
 */
data class PromptDedupIndexEntity(
    val id: String,
    val title: String,
    val canonicalSourceKey: String? = null,
    val sourceUrl: String = "",
    val workflowFingerprint: String? = null,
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
    canonicalSourceKey = canonicalSourceKey,
    workflowFingerprint = workflowFingerprint,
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
    canonicalSourceKey = canonicalSourceKey,
    workflowFingerprint = workflowFingerprint,
)

fun PromptDedupIndexEntity.toDomain(): PromptDedupIndex = PromptDedupIndex(
    id = id,
    title = title,
    canonicalSourceKey = canonicalSourceKey?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        ?: DeduplicationEngine.extractCanonicalSourceKey(sourceUrl)?.lowercase(),
    normalizedSourceUrl = DeduplicationEngine.normalizeSourceUrl(sourceUrl),
    workflowFingerprint = workflowFingerprint?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
)

fun PromptEntry.toEntity(): PromptEntity {
    val cappedWorkflow = com.mokidor.atelierp.domain.parser.WorkflowStorageGuard.capPair(
        apiJson = workflowApiJson,
        uiJson = workflowUiJson,
    )
    return PromptEntity(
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
        workflowApiJson = cappedWorkflow.workflowApiJson,
        workflowUiJson = cappedWorkflow.workflowUiJson,
        resourcesJson = AtelierTypeConverters.encodePromptResources(resources),
        resourceCount = resources.size,
        isNsfw = isNsfw,
        canonicalSourceKey = canonicalSourceKey?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
        workflowFingerprint = workflowFingerprint?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
    )
}
