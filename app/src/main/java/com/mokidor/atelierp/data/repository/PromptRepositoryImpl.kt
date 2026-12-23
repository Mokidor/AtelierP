package com.mokidor.atelierp.data.repository

import com.mokidor.atelierp.data.local.AtelierTypeConverters
import com.mokidor.atelierp.data.local.dao.PromptDao
import com.mokidor.atelierp.data.local.entity.toDomain
import com.mokidor.atelierp.data.local.entity.toEntity
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSortOrder
import com.mokidor.atelierp.domain.model.PromptSummary
import com.mokidor.atelierp.domain.model.PromptSummaryWithImages
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.PromptRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class PromptRepositoryImpl(
    private val promptDao: PromptDao,
    private val localImageStore: LocalImageStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : PromptRepository {

    private val typeConverters = AtelierTypeConverters()

    override fun observeAllPromptsWithImages(
        query: String,
        tag: String?,
        baseModel: String?,
        sortOrder: PromptSortOrder,
    ): Flow<List<PromptWithImages>> {
        val tokens = tokenizeQuery(query)
        val normalizedTag = tag?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedBaseModel = baseModel?.trim()?.takeIf { it.isNotEmpty() }

        return promptDao.observeAllPromptsWithImages().map { relations ->
            val filtered = relations
                .asSequence()
                .map { it.toDomain() }
                .filter { item ->
                    matchesFilter(
                        title = item.prompt.title,
                        positivePrompt = item.prompt.positivePrompt,
                        negativePrompt = item.prompt.negativePrompt,
                        baseModel = item.prompt.baseModel,
                        seed = item.prompt.seed,
                        sampler = item.prompt.sampler,
                        scheduler = item.prompt.scheduler,
                        notes = item.prompt.notes,
                        sourceUrl = item.prompt.sourceUrl,
                        tags = item.prompt.tags,
                        loras = item.prompt.loras,
                        tokens = tokens,
                        tag = normalizedTag,
                        filterBaseModel = normalizedBaseModel,
                    )
                }
                .toList()

            sortPrompts(filtered, sortOrder)
        }
    }

    override fun observePromptSummariesWithImages(
        query: String,
        tag: String?,
        baseModel: String?,
        sortOrder: PromptSortOrder,
    ): Flow<List<PromptSummaryWithImages>> {
        val tokens = tokenizeQuery(query)
        val normalizedTag = tag?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedBaseModel = baseModel?.trim()?.takeIf { it.isNotEmpty() }

        return promptDao.observePromptSummariesWithImages().map { relations ->
            val filtered = relations
                .asSequence()
                .map { it.toDomain() }
                .filter { item -> matchesSummaryFilter(item.prompt, tokens, normalizedTag, normalizedBaseModel) }
                .toList()

            sortPromptSummaries(filtered, sortOrder)
        }
    }

    override fun observePromptWithImages(promptId: String): Flow<PromptWithImages?> =
        promptDao.observePromptWithImages(promptId).map { it?.toDomain() }

    override fun observeAllTags(): Flow<List<String>> =
        promptDao.observeAllTagJsonRows().map { rawRows ->
            val seenLower = LinkedHashSet<String>()
            val uniqueTags = mutableListOf<String>()
            for (raw in rawRows) {
                for (tag in typeConverters.toStringList(raw)) {
                    val trimmed = tag.trim()
                    if (trimmed.isNotEmpty() && seenLower.add(trimmed.lowercase())) {
                        uniqueTags.add(trimmed)
                    }
                }
            }
            uniqueTags.sortWith(String.CASE_INSENSITIVE_ORDER)
            uniqueTags
        }

    override fun observeAllBaseModels(): Flow<List<String>> =
        promptDao.observeAllBaseModels().map { rows ->
            val seenLower = LinkedHashSet<String>()
            val uniqueModels = mutableListOf<String>()
            for (raw in rows) {
                val trimmed = raw.trim()
                if (trimmed.isNotEmpty() && seenLower.add(trimmed.lowercase())) {
                    uniqueModels.add(trimmed)
                }
            }
            uniqueModels.sortWith(String.CASE_INSENSITIVE_ORDER)
            uniqueModels
        }

    override suspend fun getPromptWithImages(promptId: String): PromptWithImages? =
        promptDao.getPromptWithImages(promptId)?.toDomain()

    override suspend fun upsertPrompt(entry: PromptEntry): PromptEntry {
        val now = clock()
        val resolvedId = entry.id.trim().ifBlank { UUID.randomUUID().toString() }
        val existing = promptDao.getPromptById(resolvedId)

        val resolvedCoverId = when {
            !entry.coverImageId.isNullOrBlank() -> entry.coverImageId.trim()
            existing?.coverImageId != null -> {
                val existingCover = promptDao.getImageById(existing.coverImageId)
                if (existingCover != null && existingCover.promptId == resolvedId) {
                    existing.coverImageId
                } else {
                    null
                }
            }
            else -> null
        }

        val resolvedCreatedAt = when {
            entry.createdAt > 0L -> entry.createdAt
            existing != null && existing.createdAt > 0L -> existing.createdAt
            else -> now
        }
        val resolvedUpdatedAt = when {
            existing == null && entry.updatedAt > 0L -> entry.updatedAt
            else -> now
        }

        val normalized = entry.copy(
            id = resolvedId,
            title = entry.title.trim(),
            positivePrompt = entry.positivePrompt.trim(),
            negativePrompt = entry.negativePrompt.trim(),
            tags = normalizeTags(entry.tags),
            baseModel = entry.baseModel.trim(),
            loras = normalizeLoras(entry.loras),
            seed = entry.seed.trim(),
            sampler = entry.sampler.trim(),
            scheduler = entry.scheduler.trim(),
            sourceUrl = entry.sourceUrl.trim(),
            notes = entry.notes.trim(),
            coverImageId = resolvedCoverId,
            createdAt = resolvedCreatedAt,
            updatedAt = resolvedUpdatedAt,
            workflowApiJson = entry.workflowApiJson?.trim()?.takeIf { it.isNotEmpty() },
            workflowUiJson = entry.workflowUiJson?.trim()?.takeIf { it.isNotEmpty() },
            resources = normalizeResources(entry.resources),
            isNsfw = entry.isNsfw,
        )

        promptDao.upsertPrompt(normalized.toEntity())
        return normalized
    }

    override suspend fun deletePrompt(promptId: String) {
        val images = promptDao.getImagesForPrompt(promptId)
        promptDao.deletePrompt(promptId)
        for (image in images) {
            if (promptDao.countImagesByLocalPath(image.localPath) == 0) {
                localImageStore.deleteImage(image.localPath)
            }
        }
    }

    override suspend fun addImageToPrompt(
        promptId: String,
        image: PromptImage,
        setAsCoverIfFirst: Boolean,
    ): PromptImage {
        val now = clock()
        val prompt = promptDao.getPromptById(promptId)
        val existingImages = promptDao.getImagesForPrompt(promptId)
        val resolvedImageId = image.id.trim().ifBlank { UUID.randomUUID().toString() }
        val resolvedCreatedAt = if (image.createdAt > 0L) image.createdAt else now

        val shouldBeCover = image.isCover ||
            (setAsCoverIfFirst && (prompt?.coverImageId.isNullOrBlank() || existingImages.isEmpty()))

        val savedImage = image.copy(
            id = resolvedImageId,
            promptId = promptId,
            sourceRef = image.sourceRef?.trim()?.takeIf { it.isNotEmpty() },
            isCover = shouldBeCover,
            createdAt = resolvedCreatedAt,
            isNsfw = image.isNsfw,
        )

        promptDao.upsertImage(savedImage.toEntity())
        if (shouldBeCover) {
            promptDao.setCoverImageTransaction(
                promptId = promptId,
                imageId = savedImage.id,
                updatedAt = now,
            )
        } else {
            promptDao.touchPromptUpdatedAt(promptId, now)
        }
        return savedImage
    }

    override suspend fun setCoverImage(promptId: String, imageId: String) {
        val image = promptDao.getImageById(imageId) ?: return
        if (image.promptId != promptId) return
        promptDao.setCoverImageTransaction(
            promptId = promptId,
            imageId = imageId,
            updatedAt = clock(),
        )
    }

    override suspend fun deleteImage(imageId: String) {
        val image = promptDao.getImageById(imageId) ?: return
        val prompt = promptDao.getPromptById(image.promptId)
        val now = clock()

        promptDao.deleteImage(imageId)

        if (prompt != null && (prompt.coverImageId == imageId || image.isCover)) {
            val remaining = promptDao.getImagesForPrompt(image.promptId)
            val nextCoverId = remaining.firstOrNull()?.id
            promptDao.setCoverImageTransaction(
                promptId = image.promptId,
                imageId = nextCoverId,
                updatedAt = now,
            )
        } else {
            promptDao.touchPromptUpdatedAt(image.promptId, now)
        }

        if (promptDao.countImagesByLocalPath(image.localPath) == 0) {
            localImageStore.deleteImage(image.localPath)
        }
    }

    override suspend fun clonePrompt(promptId: String, newTitleSuffix: String): PromptEntry? {
        val source = promptDao.getPromptById(promptId)?.toDomain() ?: return null
        val now = clock()
        val baseTitle = source.title.trim().ifBlank { "未命名提示词" }
        val cloned = source.copy(
            id = UUID.randomUUID().toString(),
            title = baseTitle + newTitleSuffix,
            tags = normalizeTags(source.tags),
            loras = normalizeLoras(source.loras),
            workflowApiJson = source.workflowApiJson?.trim()?.takeIf { it.isNotEmpty() },
            workflowUiJson = source.workflowUiJson?.trim()?.takeIf { it.isNotEmpty() },
            resources = normalizeResources(source.resources),
            coverImageId = null,
            createdAt = now,
            updatedAt = now,
            isNsfw = source.isNsfw,
        )
        promptDao.upsertPrompt(cloned.toEntity())
        return cloned
    }

    override suspend fun findImageBySourceRef(sourceRef: String): PromptImage? {
        val trimmed = sourceRef.trim()
        if (trimmed.isEmpty()) return null
        return promptDao.findImageBySourceRef(trimmed)?.toDomain()
    }

    override suspend fun updateSeed(promptId: String, seed: String) {
        promptDao.updateSeed(
            promptId = promptId,
            seed = seed.trim(),
            updatedAt = clock(),
        )
    }

    override suspend fun updateWorkflowAndResources(
        promptId: String,
        workflowApiJson: String?,
        workflowUiJson: String?,
        resources: List<PromptResource>?,
    ) {
        val cleanApi = workflowApiJson?.trim()?.takeIf { it.isNotEmpty() }
        val cleanUi = workflowUiJson?.trim()?.takeIf { it.isNotEmpty() }
        val cleanedResources = resources?.let { normalizeResources(it) }
        val encodedResources = cleanedResources?.let { AtelierTypeConverters.encodePromptResources(it) }
        val resourceCount = cleanedResources?.size

        promptDao.updateWorkflowAndResources(
            promptId = promptId,
            workflowApiJson = cleanApi,
            workflowUiJson = cleanUi,
            resourcesJson = encodedResources,
            resourceCount = resourceCount,
            updatedAt = clock(),
        )
    }

    private fun tokenizeQuery(query: String): List<String> =
        query.trim()
            .takeIf { it.isNotEmpty() }
            ?.split(WHITESPACE_REGEX)
            ?.filter { it.isNotEmpty() }
            ?.map { it.lowercase() }
            ?: emptyList()

    private fun matchesSummaryFilter(
        prompt: PromptSummary,
        tokens: List<String>,
        tag: String?,
        baseModel: String?,
    ): Boolean = matchesFilter(
        title = prompt.title,
        positivePrompt = prompt.positivePrompt,
        negativePrompt = prompt.negativePrompt,
        baseModel = prompt.baseModel,
        seed = prompt.seed,
        sampler = prompt.sampler,
        scheduler = prompt.scheduler,
        notes = prompt.notes,
        sourceUrl = prompt.sourceUrl,
        tags = prompt.tags,
        loras = prompt.loras,
        tokens = tokens,
        tag = tag,
        filterBaseModel = baseModel,
    )

    private fun matchesFilter(
        title: String,
        positivePrompt: String,
        negativePrompt: String,
        baseModel: String,
        seed: String,
        sampler: String,
        scheduler: String,
        notes: String,
        sourceUrl: String,
        tags: List<String>,
        loras: List<LoraSpec>,
        tokens: List<String>,
        tag: String?,
        filterBaseModel: String?,
    ): Boolean {
        if (tag != null && tags.none { it.equals(tag, ignoreCase = true) }) {
            return false
        }
        if (filterBaseModel != null && !baseModel.trim().equals(filterBaseModel, ignoreCase = true)) {
            return false
        }
        if (tokens.isEmpty()) return true

        val searchable = buildString {
            append(title).append('\n')
            append(positivePrompt).append('\n')
            append(negativePrompt).append('\n')
            append(baseModel).append('\n')
            append(seed).append('\n')
            append(sampler).append('\n')
            append(scheduler).append('\n')
            append(notes).append('\n')
            append(sourceUrl).append('\n')
            for (t in tags) {
                append(t).append(' ')
            }
            append('\n')
            for (lora in loras) {
                append(lora.name).append(' ')
            }
        }.lowercase()

        return tokens.all { token -> searchable.contains(token) }
    }

    private fun sortPrompts(
        items: List<PromptWithImages>,
        sortOrder: PromptSortOrder,
    ): List<PromptWithImages> = when (sortOrder) {
        PromptSortOrder.UPDATED_DESC -> items.sortedWith(
            compareByDescending<PromptWithImages> { it.prompt.updatedAt }
                .thenByDescending { it.prompt.createdAt }
                .thenBy { it.prompt.id },
        )
        PromptSortOrder.CREATED_DESC -> items.sortedWith(
            compareByDescending<PromptWithImages> { it.prompt.createdAt }
                .thenByDescending { it.prompt.updatedAt }
                .thenBy { it.prompt.id },
        )
        PromptSortOrder.IMAGE_COUNT_DESC -> items.sortedWith(
            compareByDescending<PromptWithImages> { it.imageCount }
                .thenByDescending { it.prompt.updatedAt }
                .thenBy { it.prompt.id },
        )
        PromptSortOrder.TITLE_ASC -> items.sortedWith(
            compareBy<PromptWithImages> { it.prompt.title.lowercase() }
                .thenByDescending { it.prompt.updatedAt }
                .thenBy { it.prompt.id },
        )
    }

    private fun sortPromptSummaries(
        items: List<PromptSummaryWithImages>,
        sortOrder: PromptSortOrder,
    ): List<PromptSummaryWithImages> = when (sortOrder) {
        PromptSortOrder.UPDATED_DESC -> items.sortedWith(
            compareByDescending<PromptSummaryWithImages> { it.prompt.updatedAt }
                .thenByDescending { it.prompt.createdAt }
                .thenBy { it.prompt.id },
        )
        PromptSortOrder.CREATED_DESC -> items.sortedWith(
            compareByDescending<PromptSummaryWithImages> { it.prompt.createdAt }
                .thenByDescending { it.prompt.updatedAt }
                .thenBy { it.prompt.id },
        )
        PromptSortOrder.IMAGE_COUNT_DESC -> items.sortedWith(
            compareByDescending<PromptSummaryWithImages> { it.imageCount }
                .thenByDescending { it.prompt.updatedAt }
                .thenBy { it.prompt.id },
        )
        PromptSortOrder.TITLE_ASC -> items.sortedWith(
            compareBy<PromptSummaryWithImages> { it.prompt.title.lowercase() }
                .thenByDescending { it.prompt.updatedAt }
                .thenBy { it.prompt.id },
        )
    }

    private fun normalizeTags(tags: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>(tags.size)
        for (raw in tags) {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) continue
            if (seen.add(cleaned.lowercase())) {
                result.add(cleaned)
            }
        }
        return result
    }

    private fun normalizeLoras(loras: List<LoraSpec>): List<LoraSpec> =
        loras.mapNotNull { spec ->
            val trimmedName = spec.name.trim()
            if (trimmedName.isEmpty()) null else spec.copy(name = trimmedName)
        }

    private fun normalizeResources(resources: List<PromptResource>): List<PromptResource> =
        resources.mapNotNull { res ->
            val normalized = res.copy(
                name = res.name.trim(),
                fileName = res.fileName.trim(),
                type = res.type.trim(),
                modelVersionId = res.modelVersionId?.trim()?.takeIf { it.isNotEmpty() },
                hash = res.hash?.trim()?.takeIf { it.isNotEmpty() },
                downloadUrl = res.downloadUrl?.trim()?.takeIf { it.isNotEmpty() },
                suggestedSubdir = res.suggestedSubdir?.trim()?.takeIf { it.isNotEmpty() },
            )
            val hasIdentity = normalized.name.isNotEmpty() ||
                normalized.fileName.isNotEmpty() ||
                normalized.modelVersionId != null ||
                normalized.hash != null ||
                normalized.downloadUrl != null
            if (hasIdentity) normalized else null
        }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
