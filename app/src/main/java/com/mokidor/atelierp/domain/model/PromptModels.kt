package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class LoraSpec(
    val name: String,
    val strengthModel: Float = 1.0f,
    val strengthClip: Float = 1.0f,
)

@Serializable
data class PromptResource(
    val name: String,
    val fileName: String = "",
    val type: String = "",
    val weight: Float? = null,
    val modelVersionId: String? = null,
    val hash: String? = null,
    val downloadUrl: String? = null,
    val suggestedSubdir: String? = null,
    val resolutionTier: Int? = null,
    val isUntrustedEmbeddedUrl: Boolean = false,
)

@Serializable
data class PromptEntry(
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
    val resources: List<PromptResource> = emptyList(),
    val isNsfw: Boolean = false,
    val canonicalSourceKey: String? = null,
    val workflowFingerprint: String? = null,
)

@Serializable
data class PromptSummary(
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

@Serializable
data class PromptImage(
    val id: String,
    val promptId: String,
    val localPath: String,
    val sourceRef: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val fileSize: Long = 0L,
    val isCover: Boolean = false,
    val createdAt: Long = 0L,
    val isNsfw: Boolean = false,
)

data class PromptWithImages(
    val prompt: PromptEntry,
    val images: List<PromptImage>,
) {
    val coverImage: PromptImage?
        get() = images.firstOrNull { it.id == prompt.coverImageId }
            ?: images.firstOrNull { it.isCover }
            ?: images.firstOrNull()

    val imageCount: Int
        get() = images.size
}

data class PromptSummaryWithImages(
    val prompt: PromptSummary,
    val images: List<PromptImage>,
) {
    val coverImage: PromptImage?
        get() = images.firstOrNull { it.id == prompt.coverImageId }
            ?: images.firstOrNull { it.isCover }
            ?: images.firstOrNull()

    val imageCount: Int
        get() = images.size

    val hasWorkflow: Boolean
        get() = prompt.hasWorkflow

    val resourceCount: Int
        get() = prompt.resourceCount
}

fun PromptEntry.toSummary(): PromptSummary = PromptSummary(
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
    hasWorkflow = !workflowApiJson.isNullOrBlank() || !workflowUiJson.isNullOrBlank(),
    resourceCount = resources.size,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isNsfw = isNsfw,
    canonicalSourceKey = canonicalSourceKey,
    workflowFingerprint = workflowFingerprint,
)

fun PromptWithImages.toSummaryWithImages(): PromptSummaryWithImages = PromptSummaryWithImages(
    prompt = prompt.toSummary(),
    images = images,
)

@Serializable
enum class PromptSortOrder {
    UPDATED_DESC,
    CREATED_DESC,
    IMAGE_COUNT_DESC,
    TITLE_ASC,
}

@Serializable
data class ParsedMetadata(
    val positivePrompt: String = "",
    val negativePrompt: String = "",
    val baseModel: String = "",
    val loras: List<LoraSpec> = emptyList(),
    val seed: String = "",
    val steps: Int? = null,
    val cfg: Double? = null,
    val sampler: String = "",
    val scheduler: String = "",
    val width: Int? = null,
    val height: Int? = null,
    val rawFormat: String = "",
    val resources: List<PromptResource> = emptyList(),
    val workflowApiJson: String? = null,
    val workflowUiJson: String? = null,
    val workflowNodeCount: Int = 0,
) {
    val isEmpty: Boolean
        get() = positivePrompt.isBlank() &&
            negativePrompt.isBlank() &&
            baseModel.isBlank() &&
            loras.isEmpty() &&
            seed.isBlank() &&
            steps == null &&
            cfg == null &&
            sampler.isBlank() &&
            scheduler.isBlank() &&
            width == null &&
            height == null &&
            resources.isEmpty() &&
            workflowApiJson.isNullOrBlank() &&
            workflowUiJson.isNullOrBlank()
}
