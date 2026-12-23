package com.mokidor.atelierp.data.repository

import com.mokidor.atelierp.data.local.AtelierTypeConverters
import com.mokidor.atelierp.data.local.dao.PromptDao
import com.mokidor.atelierp.data.local.entity.toDomain
import com.mokidor.atelierp.data.local.entity.toEntity
import com.mokidor.atelierp.domain.model.DuplicateMatch
import com.mokidor.atelierp.domain.model.DuplicateMatchReason
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptDedupIndex
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSortOrder
import com.mokidor.atelierp.domain.model.PromptSummary
import com.mokidor.atelierp.domain.model.PromptSummaryWithImages
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.parser.CappedWorkflowJson
import com.mokidor.atelierp.domain.parser.DeduplicationEngine
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.parser.WorkflowDependencyExtractor
import com.mokidor.atelierp.domain.parser.WorkflowStorageGuard
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.PromptRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import java.util.UUID

class PromptRepositoryImpl(
    private val promptDao: PromptDao,
    private val localImageStore: LocalImageStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : PromptRepository {

    private val typeConverters = AtelierTypeConverters()
    private val _storageWarnings = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val storageWarnings: Flow<String> = _storageWarnings.asSharedFlow()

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

    override fun observePromptDedupIndex(): Flow<List<PromptDedupIndex>> =
        promptDao.observePromptDedupIndex().map { rows ->
            rows.map { it.toDomain() }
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
            existing?.coverImageId != null -> resolveExistingCoverId(resolvedId, existing.coverImageId)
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

        val cleanSourceUrl = entry.sourceUrl.trim()
        val cappedWorkflow = capWorkflowPairAndWarn(entry.workflowApiJson, entry.workflowUiJson)
        val cleanWorkflowApi = cappedWorkflow.workflowApiJson
        val cleanWorkflowUi = cappedWorkflow.workflowUiJson
        val canonicalSourceKey = normalizeDedupKey(DeduplicationEngine.extractCanonicalSourceKey(cleanSourceUrl))
        val workflowFingerprint = normalizeDedupKey(
            DeduplicationEngine.computeWorkflowFingerprint(cleanWorkflowApi, cleanWorkflowUi),
        )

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
            sourceUrl = cleanSourceUrl,
            notes = entry.notes.trim(),
            coverImageId = resolvedCoverId,
            createdAt = resolvedCreatedAt,
            updatedAt = resolvedUpdatedAt,
            workflowApiJson = cleanWorkflowApi,
            workflowUiJson = cleanWorkflowUi,
            resources = normalizeResources(entry.resources),
            isNsfw = entry.isNsfw,
            canonicalSourceKey = canonicalSourceKey,
            workflowFingerprint = workflowFingerprint,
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

    override suspend fun deletePrompts(promptIds: Collection<String>) {
        val distinctIds = promptIds.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (distinctIds.isEmpty()) return

        val images = promptDao.getImagesForPrompts(distinctIds)
        promptDao.deletePromptsByIds(distinctIds)
        for (localPath in images.asSequence().map { it.localPath }.filter { it.isNotBlank() }.distinct()) {
            if (promptDao.countImagesByLocalPath(localPath) == 0) {
                localImageStore.deleteImage(localPath)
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

        val remaining = promptDao.getImagesForPrompt(image.promptId)
        val needsCoverSwitch = prompt != null && (
            prompt.coverImageId == imageId ||
                image.isCover ||
                (prompt.coverImageId != null && remaining.none { it.id == prompt.coverImageId })
            )

        if (needsCoverSwitch) {
            val nextCoverId = remaining.firstOrNull { !it.isNsfw }?.id
                ?: remaining.firstOrNull()?.id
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
        val cleanSourceUrl = source.sourceUrl.trim()
        val cappedWorkflow = capWorkflowPairAndWarn(source.workflowApiJson, source.workflowUiJson)
        val cleanWorkflowApi = cappedWorkflow.workflowApiJson
        val cleanWorkflowUi = cappedWorkflow.workflowUiJson
        val cloned = source.copy(
            id = UUID.randomUUID().toString(),
            title = baseTitle + newTitleSuffix,
            tags = normalizeTags(source.tags),
            loras = normalizeLoras(source.loras),
            sourceUrl = cleanSourceUrl,
            workflowApiJson = cleanWorkflowApi,
            workflowUiJson = cleanWorkflowUi,
            resources = normalizeResources(source.resources),
            coverImageId = null,
            createdAt = now,
            updatedAt = now,
            isNsfw = source.isNsfw,
            canonicalSourceKey = normalizeDedupKey(DeduplicationEngine.extractCanonicalSourceKey(cleanSourceUrl)),
            workflowFingerprint = normalizeDedupKey(
                DeduplicationEngine.computeWorkflowFingerprint(cleanWorkflowApi, cleanWorkflowUi),
            ),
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
        val cappedWorkflow = capWorkflowPairAndWarn(workflowApiJson, workflowUiJson)
        val cleanApi = cappedWorkflow.workflowApiJson
        val cleanUi = cappedWorkflow.workflowUiJson
        val workflowFingerprint = normalizeDedupKey(
            DeduplicationEngine.computeWorkflowFingerprint(cleanApi, cleanUi),
        )
        val cleanedResources = resources?.let { normalizeResources(it) }
        val encodedResources = cleanedResources?.let { AtelierTypeConverters.encodePromptResources(it) }
        val resourceCount = cleanedResources?.size

        promptDao.updateWorkflowAndResources(
            promptId = promptId,
            workflowApiJson = cleanApi,
            workflowUiJson = cleanUi,
            workflowFingerprint = workflowFingerprint,
            resourcesJson = encodedResources,
            resourceCount = resourceCount,
            updatedAt = clock(),
        )
    }

    override suspend fun findDuplicate(
        candidate: PromptEntry,
        excludeId: String?,
    ): DuplicateMatch? {
        val cleanExcludeId = excludeId?.trim()?.takeIf { it.isNotEmpty() }
        val candCanonicalKey = normalizeDedupKey(candidate.canonicalSourceKey)
            ?: normalizeDedupKey(DeduplicationEngine.extractCanonicalSourceKey(candidate.sourceUrl))
        val candNormUrl = DeduplicationEngine.normalizeSourceUrl(candidate.sourceUrl)
        val candFingerprint = normalizeDedupKey(candidate.workflowFingerprint)
            ?: normalizeDedupKey(
                DeduplicationEngine.computeWorkflowFingerprint(candidate.workflowApiJson, candidate.workflowUiJson),
            )

        // Fast indexed path for Tier 1 (highest priority) or Tier 3 when no sourceUrl exists.
        if (!candCanonicalKey.isNullOrBlank()) {
            val indexedKeyHit = promptDao.findByCanonicalSourceKey(candCanonicalKey)
                .firstOrNull { cleanExcludeId == null || it.id != cleanExcludeId }
            if (indexedKeyHit != null) {
                return DuplicateMatch(
                    existingPrompt = indexedKeyHit.toDomain(),
                    reason = DuplicateMatchReason.CANONICAL_SOURCE_KEY,
                )
            }
        } else if (candNormUrl.isBlank() && !candFingerprint.isNullOrBlank()) {
            val indexedFpHit = promptDao.findByWorkflowFingerprint(candFingerprint)
                .firstOrNull { cleanExcludeId == null || it.id != cleanExcludeId }
            if (indexedFpHit != null) {
                return DuplicateMatch(
                    existingPrompt = indexedFpHit.toDomain(),
                    reason = DuplicateMatchReason.WORKFLOW_FINGERPRINT,
                )
            }
        }

        // Full 4-tier priority fallback covering legacy v1 rows, normalized URL, fingerprint, and title+positive.
        val allExisting = promptDao.getAllPromptsOnce().map { it.toDomain() }
        return DeduplicationEngine.findDuplicateMatch(
            candidate = candidate,
            existingPrompts = allExisting,
            excludeId = cleanExcludeId,
        )
    }

    override suspend fun overwritePromptEnrichingWorkflow(
        existingId: String,
        incoming: PromptEntry,
    ): PromptEntry {
        val resolvedExistingId = existingId.trim()
        val existing = promptDao.getPromptById(resolvedExistingId)?.toDomain()
            ?: return upsertPrompt(incoming.copy(id = resolvedExistingId))

        val now = clock()
        val chosenApi = chooseRicherWorkflowJson(existing.workflowApiJson, incoming.workflowApiJson)
        val chosenUi = chooseRicherWorkflowJson(existing.workflowUiJson, incoming.workflowUiJson)
        val cappedWorkflow = WorkflowStorageGuard.capPair(chosenApi, chosenUi)
        val mergedWorkflowApi = cappedWorkflow.workflowApiJson
        val mergedWorkflowUi = cappedWorkflow.workflowUiJson

        val incomingApiOversized = !incoming.workflowApiJson.isNullOrBlank() &&
            WorkflowStorageGuard.capOrNull(incoming.workflowApiJson) == null &&
            mergedWorkflowApi == null
        val incomingUiOversized = !incoming.workflowUiJson.isNullOrBlank() &&
            WorkflowStorageGuard.capOrNull(incoming.workflowUiJson) == null &&
            mergedWorkflowUi == null
        val warningNotice = cappedWorkflow.warningNotice
            ?: when {
                incomingUiOversized && !incomingApiOversized && mergedWorkflowApi != null ->
                    "${WorkflowStorageGuard.WORKFLOW_TOO_LARGE_NOTICE}（已保留可执行 API 工作流）"
                incomingApiOversized || incomingUiOversized ->
                    WorkflowStorageGuard.WORKFLOW_TOO_LARGE_NOTICE
                else -> null
            }
        warningNotice?.let { _storageWarnings.tryEmit(it) }

        val combinedExternalResources = MetaResourceExtractor.mergeResources(
            normalizeResources(existing.resources) + normalizeResources(incoming.resources),
        )
        val extractedWorkflowResources = WorkflowDependencyExtractor.extract(
            workflowApiJson = mergedWorkflowApi,
            workflowUiJson = mergedWorkflowUi,
        )
        val mergedResources = normalizeResources(
            WorkflowDependencyExtractor.mergeWithExternalResources(
                externalResources = combinedExternalResources,
                workflowResources = extractedWorkflowResources,
            ),
        )

        val mergedBaseModel = incoming.baseModel.trim()
            .ifBlank { existing.baseModel.trim() }
            .ifBlank { inferBaseModelFromResources(mergedResources) }
        val mergedLoras = mergeLorasWithResources(
            existingLoras = existing.loras,
            incomingLoras = incoming.loras,
            mergedResources = mergedResources,
        )
        val mergedSourceUrl = incoming.sourceUrl.trim().ifBlank { existing.sourceUrl.trim() }
        val mergedCanonicalSourceKey = normalizeDedupKey(
            DeduplicationEngine.extractCanonicalSourceKey(mergedSourceUrl),
        ) ?: normalizeDedupKey(existing.canonicalSourceKey)
            ?: normalizeDedupKey(incoming.canonicalSourceKey)
        val mergedWorkflowFingerprint = normalizeDedupKey(
            DeduplicationEngine.computeWorkflowFingerprint(
                workflowApiJson = mergedWorkflowApi,
                workflowUiJson = mergedWorkflowUi,
            ),
        )
        val mergedCoverImageId = resolveExistingCoverId(resolvedExistingId, existing.coverImageId)
        val mergedCreatedAt = when {
            existing.createdAt > 0L -> existing.createdAt
            incoming.createdAt > 0L -> incoming.createdAt
            else -> now
        }

        val merged = PromptEntry(
            id = resolvedExistingId,
            title = incoming.title.trim().ifBlank { existing.title.trim() },
            positivePrompt = incoming.positivePrompt.trim().ifBlank { existing.positivePrompt.trim() },
            negativePrompt = incoming.negativePrompt.trim().ifBlank { existing.negativePrompt.trim() },
            tags = normalizeTags(existing.tags + incoming.tags),
            baseModel = mergedBaseModel,
            loras = mergedLoras,
            seed = incoming.seed.trim().ifBlank { existing.seed.trim() },
            steps = incoming.steps ?: existing.steps,
            cfg = incoming.cfg ?: existing.cfg,
            sampler = incoming.sampler.trim().ifBlank { existing.sampler.trim() },
            scheduler = incoming.scheduler.trim().ifBlank { existing.scheduler.trim() },
            width = incoming.width ?: existing.width,
            height = incoming.height ?: existing.height,
            sourceUrl = mergedSourceUrl,
            notes = incoming.notes.trim().ifBlank { existing.notes.trim() },
            coverImageId = mergedCoverImageId,
            createdAt = mergedCreatedAt,
            updatedAt = now,
            workflowApiJson = mergedWorkflowApi,
            workflowUiJson = mergedWorkflowUi,
            resources = mergedResources,
            isNsfw = existing.isNsfw || incoming.isNsfw,
            canonicalSourceKey = mergedCanonicalSourceKey,
            workflowFingerprint = mergedWorkflowFingerprint,
        )

        promptDao.upsertPrompt(merged.toEntity())
        return merged
    }

    override suspend fun clearPromptWorkflow(
        promptId: String,
        clearResources: Boolean,
    ) {
        promptDao.clearWorkflow(
            promptId = promptId,
            clearResources = clearResources,
            updatedAt = clock(),
        )
    }

    override suspend fun removePromptResource(
        promptId: String,
        resource: PromptResource,
    ) {
        val existing = promptDao.getPromptById(promptId) ?: return
        val currentResources = AtelierTypeConverters.decodePromptResources(existing.resourcesJson)
        if (currentResources.isEmpty()) return

        val remaining = if (currentResources.any { it == resource }) {
            currentResources.filterNot { it == resource }
        } else {
            currentResources.filterNot { candidate -> matchesResourceForRemoval(candidate, resource) }
        }
        if (remaining.size == currentResources.size) return

        val cleanedRemaining = normalizeResources(remaining)
        val cappedWorkflow = capWorkflowPairAndWarn(existing.workflowApiJson, existing.workflowUiJson)
        val cappedApi = cappedWorkflow.workflowApiJson
        val cappedUi = cappedWorkflow.workflowUiJson
        val workflowFingerprint = normalizeDedupKey(
            DeduplicationEngine.computeWorkflowFingerprint(cappedApi, cappedUi),
        )
        promptDao.updateWorkflowAndResources(
            promptId = promptId,
            workflowApiJson = cappedApi,
            workflowUiJson = cappedUi,
            workflowFingerprint = workflowFingerprint,
            resourcesJson = AtelierTypeConverters.encodePromptResources(cleanedRemaining),
            resourceCount = cleanedRemaining.size,
            updatedAt = clock(),
        )
    }

    private suspend fun resolveExistingCoverId(promptId: String, candidateCoverId: String?): String? {
        val trimmed = candidateCoverId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val existingCover = promptDao.getImageById(trimmed)
        return if (existingCover != null && existingCover.promptId == promptId) trimmed else null
    }

    private fun capWorkflowPairAndWarn(apiJson: String?, uiJson: String?): CappedWorkflowJson {
        val capped = WorkflowStorageGuard.capPair(apiJson, uiJson)
        capped.warningNotice?.let { notice ->
            _storageWarnings.tryEmit(notice)
        }
        return capped
    }

    private fun normalizeDedupKey(raw: String?): String? =
        raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun chooseRicherWorkflowJson(existingJson: String?, incomingJson: String?): String? {
        val ex = WorkflowStorageGuard.capOrNull(existingJson)
        val inc = WorkflowStorageGuard.capOrNull(incomingJson)
        if (ex == null) return inc
        if (inc == null) return ex

        val exDeps = WorkflowDependencyExtractor.extractFromRawJson(ex).size
        val incDeps = WorkflowDependencyExtractor.extractFromRawJson(inc).size
        return when {
            incDeps > exDeps -> inc
            exDeps > incDeps -> ex
            inc.length >= ex.length -> inc
            else -> ex
        }
    }

    private fun inferBaseModelFromResources(resources: List<PromptResource>): String {
        val preferred = resources.firstOrNull {
            it.type.equals("DiffusionModel", ignoreCase = true) ||
                it.suggestedSubdir.equals("diffusion_models", ignoreCase = true)
        } ?: resources.firstOrNull {
            it.type.equals("Checkpoint", ignoreCase = true) ||
                it.suggestedSubdir.equals("checkpoints", ignoreCase = true)
        } ?: return ""
        return preferred.fileName.trim().ifBlank { preferred.name.trim() }
    }

    private fun mergeLorasWithResources(
        existingLoras: List<LoraSpec>,
        incomingLoras: List<LoraSpec>,
        mergedResources: List<PromptResource>,
    ): List<LoraSpec> {
        val byKey = LinkedHashMap<String, LoraSpec>()
        for (spec in normalizeLoras(existingLoras)) {
            val key = loraIdentityKey(spec.name)
            if (key.isNotEmpty()) byKey[key] = spec
        }
        for (spec in normalizeLoras(incomingLoras)) {
            val key = loraIdentityKey(spec.name)
            if (key.isNotEmpty()) byKey[key] = spec
        }
        for (res in mergedResources) {
            if (!MetaResourceExtractor.isLoraType(res.type)) continue
            val candidateName = res.fileName.trim().ifBlank { res.name.trim() }
            if (candidateName.isEmpty()) continue
            val key = loraIdentityKey(candidateName)
            if (key.isNotEmpty() && key !in byKey) {
                val weight = res.weight ?: 1.0f
                byKey[key] = LoraSpec(
                    name = candidateName,
                    strengthModel = weight,
                    strengthClip = weight,
                )
            }
        }
        return byKey.values.toList()
    }

    private fun loraIdentityKey(rawName: String): String {
        val base = rawName.trim().replace('\\', '/').substringAfterLast('/').lowercase()
        val withoutExt = MODEL_EXTENSIONS.firstOrNull { ext -> base.endsWith(ext) && base.length > ext.length }
            ?.let { ext -> base.substring(0, base.length - ext.length) }
            ?: base
        return withoutExt.replace(NON_IDENTITY_CHAR_REGEX, "")
    }

    private fun matchesResourceForRemoval(candidate: PromptResource, target: PromptResource): Boolean {
        val candVer = candidate.modelVersionId?.trim().orEmpty()
        val targVer = target.modelVersionId?.trim().orEmpty()
        if (candVer.isNotEmpty() && targVer.isNotEmpty() && candVer.equals(targVer, ignoreCase = true)) {
            return true
        }

        val candHash = candidate.hash?.trim().orEmpty()
        val targHash = target.hash?.trim().orEmpty()
        if (candHash.isNotEmpty() && targHash.isNotEmpty() && candHash.equals(targHash, ignoreCase = true)) {
            return true
        }

        val candFile = candidate.fileName.trim().replace('\\', '/')
        val targFile = target.fileName.trim().replace('\\', '/')
        if (candFile.isNotEmpty() && targFile.isNotEmpty() && candFile.equals(targFile, ignoreCase = true)) {
            val candSubdir = candidate.suggestedSubdir?.trim().orEmpty()
            val targSubdir = target.suggestedSubdir?.trim().orEmpty()
            if (candSubdir.isEmpty() || targSubdir.isEmpty() || candSubdir.equals(targSubdir, ignoreCase = true)) {
                return true
            }
        }

        val candName = candidate.name.trim()
        val targName = target.name.trim()
        if (candName.isNotEmpty() && targName.isNotEmpty() && candName.equals(targName, ignoreCase = true)) {
            val sameType = candidate.type.trim().equals(target.type.trim(), ignoreCase = true)
            val sameSubdir = candidate.suggestedSubdir?.trim().orEmpty()
                .equals(target.suggestedSubdir?.trim().orEmpty(), ignoreCase = true)
            if (sameType && sameSubdir) {
                return true
            }
        }

        return false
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
        const val MAX_STORED_WORKFLOW_CHARS: Int = 512_000
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val NON_IDENTITY_CHAR_REGEX = Regex("""[^a-z0-9\u4e00-\u9fff]""")
        private val MODEL_EXTENSIONS = listOf(
            ".safetensors",
            ".ckpt",
            ".pt",
            ".pth",
            ".bin",
            ".gguf",
            ".onnx",
        )
    }
}
