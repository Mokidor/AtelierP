package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.ImageGenreCategories
import com.mokidor.atelierp.domain.model.MediaFilter
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor

/**
 * Pure-Kotlin multi-dimensional filter and multi-preview selection engine for Discovery
 * images, models, and workflows.
 */
object DiscoveryContentFilterMatcher {

    const val DEFAULT_MAX_MODEL_PREVIEWS: Int = 8

    private val whitespaceRegex = Regex("""\s+""")

    fun isVideo(image: DiscoveryImageItem): Boolean =
        image.isVideo || DiscoveryUrlBuilder.isVideoMedia(image.mediaType, image.url)

    fun hasWorkflow(image: DiscoveryImageItem): Boolean =
        image.hasWorkflow ||
            image.workflowNodeCount > 0 ||
            !image.meta?.workflowApiJson.isNullOrBlank() ||
            !image.meta?.workflowUiJson.isNullOrBlank() ||
            (image.meta?.workflowNodeCount ?: 0) > 0

    /**
     * Strictly checks for a real non-blank positive prompt in image metadata.
     */
    fun hasPrompt(image: DiscoveryImageItem): Boolean =
        !image.meta?.positivePrompt.isNullOrBlank()

    /**
     * Counts distinct LoRAs from 7-source [DiscoveryImageItem.resources], `meta.resources`,
     * `meta.loras`, and precomputed [DiscoveryImageItem.loraCount].
     */
    fun loraCount(image: DiscoveryImageItem): Int {
        val seenKeys = LinkedHashSet<String>()
        var anonymousCount = 0

        fun recordResource(name: String, fileName: String, modelVersionId: String?, hash: String?) {
            val idKey = modelVersionId?.trim()?.takeIf { it.isNotEmpty() }?.let { "id:$it" }
            val hashKey = hash?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()?.take(10)?.let { "h:$it" }
            val stemSource = fileName.ifBlank { name }
            val stemKey = MetaResourceExtractor.normalizeStemKey(stemSource)
                .takeIf { it.isNotEmpty() }
                ?.let { "s:$it" }

            val key = idKey ?: stemKey ?: hashKey
            if (key != null) {
                seenKeys.add(key)
            } else {
                anonymousCount++
            }
        }

        val combinedResources = MetaResourceExtractor.mergeResources(
            image.resources + image.meta?.resources.orEmpty(),
        )
        for (res in combinedResources) {
            if (!MetaResourceExtractor.isLoraType(res.type)) continue
            recordResource(res.name, res.fileName, res.modelVersionId, res.hash)
        }

        for (spec in image.meta?.loras.orEmpty()) {
            if (spec.name.isBlank()) continue
            val stemKey = MetaResourceExtractor.normalizeStemKey(spec.name)
                .takeIf { it.isNotEmpty() }
                ?.let { "s:$it" }
            if (stemKey != null) {
                val alreadyRepresented = seenKeys.contains(stemKey) ||
                    combinedResources.any { res ->
                        MetaResourceExtractor.isLoraType(res.type) &&
                            (
                                MetaResourceExtractor.normalizeStemKey(res.fileName) ==
                                    MetaResourceExtractor.normalizeStemKey(spec.name) ||
                                    MetaResourceExtractor.normalizeStemKey(res.name) ==
                                    MetaResourceExtractor.normalizeStemKey(spec.name)
                                )
                    }
                if (!alreadyRepresented) {
                    seenKeys.add(stemKey)
                }
            }
        }

        return maxOf(seenKeys.size + anonymousCount, image.loraCount.coerceAtLeast(0))
    }

    fun hasLora(image: DiscoveryImageItem): Boolean = loraCount(image) > 0

    fun matchesMediaFilter(image: DiscoveryImageItem, mediaFilter: MediaFilter): Boolean =
        when (mediaFilter) {
            MediaFilter.ALL -> true
            MediaFilter.IMAGE -> !isVideo(image)
            MediaFilter.VIDEO -> isVideo(image)
        }

    fun matchesImage(
        image: DiscoveryImageItem,
        filters: DiscoveryContentFilters,
    ): Boolean {
        if (!matchesMediaFilter(image, filters.mediaFilter)) return false
        if (filters.onlyWithWorkflow && !hasWorkflow(image)) return false
        if (filters.onlyWithPrompt && !hasPrompt(image)) return false
        if (filters.onlyWithLora && !hasLora(image)) return false
        return true
    }

    /**
     * Evaluates local keyword search (multi-word case-insensitive match across `positivePrompt`,
     * `negativePrompt`, `baseModel`, `username`, `resources`, and `meta.loras`) together with
     * an optional [genreCategoryId] from [ImageGenreCategories].
     */
    fun matchesImageSearchAndGenre(
        image: DiscoveryImageItem,
        keyword: String,
        genreCategoryId: String,
    ): Boolean {
        val cleanGenreId = genreCategoryId.trim()
        if (cleanGenreId.isNotEmpty() && !cleanGenreId.equals(ImageGenreCategories.ALL_ID, ignoreCase = true)) {
            val category = ImageGenreCategories.byId(cleanGenreId)
            if (category != null && !ImageGenreCategories.matches(image, category)) {
                return false
            }
        }

        val cleanKeyword = keyword.trim()
        if (cleanKeyword.isEmpty()) return true

        val tokens = cleanKeyword
            .split(whitespaceRegex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return true

        val corpus = buildImageSearchCorpus(image)
        return tokens.all { token -> corpus.contains(token, ignoreCase = true) }
    }

    private fun buildImageSearchCorpus(image: DiscoveryImageItem): String = buildString {
        image.meta?.positivePrompt?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        image.meta?.negativePrompt?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        image.baseModel.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        image.meta?.baseModel?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        image.username.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        for (res in image.resources) {
            if (res.name.isNotBlank()) append(res.name).append(' ')
            if (res.fileName.isNotBlank()) append(res.fileName).append(' ')
        }
        for (res in image.meta?.resources.orEmpty()) {
            if (res.name.isNotBlank()) append(res.name).append(' ')
            if (res.fileName.isNotBlank()) append(res.fileName).append(' ')
        }
        for (lora in image.meta?.loras.orEmpty()) {
            if (lora.name.isNotBlank()) append(lora.name).append(' ')
        }
    }

    /**
     * Evaluates a model against [filters] using the latest version's first [maxPreviews] (default 8)
     * preview images and selects the first matching preview as [DiscoveryModelItem.selectedPreview].
     *
     * Strict rule: [DiscoveryContentFilters.onlyWithPrompt] ONLY accepts previews with a real
     * non-blank `preview.meta?.positivePrompt` — `trainedWords` are NEVER counted as a prompt.
     */
    fun matchAndSelectModel(
        model: DiscoveryModelItem,
        filters: DiscoveryContentFilters,
        maxPreviews: Int = DEFAULT_MAX_MODEL_PREVIEWS,
    ): DiscoveryModelItem? {
        val latestVersion = model.versions.firstOrNull()
        val previews = latestVersion?.previewImages
            .orEmpty()
            .take(maxPreviews.coerceAtLeast(0))

        val isWorkflowModel = model.type.equals("Workflows", ignoreCase = true) ||
            model.type.equals("Workflow", ignoreCase = true) ||
            model.type.equals("ComfyWorkflows", ignoreCase = true) ||
            model.type.equals("ComfyWorkflow", ignoreCase = true)
        val isLoraModel = MetaResourceExtractor.isLoraType(model.type)

        if (!filters.isActive) {
            val firstPreview = previews.firstOrNull()
            return model.copy(
                selectedPreview = firstPreview,
                hasWorkflow = isWorkflowModel || previews.any(::hasWorkflow),
                hasPrompt = previews.any(::hasPrompt),
                loraCount = maxOf(
                    if (isLoraModel) 1 else 0,
                    previews.maxOfOrNull(::loraCount) ?: 0,
                ),
                hasVideo = firstPreview?.let(::isVideo) ?: false,
            )
        }

        val requirePreviewWorkflow = filters.onlyWithWorkflow && !isWorkflowModel
        val requirePreviewPrompt = filters.onlyWithPrompt
        val requirePreviewLora = filters.onlyWithLora && !isLoraModel

        val bestPreview = previews.firstOrNull { preview ->
            matchesMediaFilter(preview, filters.mediaFilter) &&
                (!requirePreviewWorkflow || hasWorkflow(preview)) &&
                (!requirePreviewPrompt || hasPrompt(preview)) &&
                (!requirePreviewLora || hasLora(preview))
        }

        if (bestPreview != null) {
            return model.copy(
                selectedPreview = bestPreview,
                hasWorkflow = isWorkflowModel || hasWorkflow(bestPreview),
                hasPrompt = hasPrompt(bestPreview),
                loraCount = maxOf(loraCount(bestPreview), if (isLoraModel) 1 else 0),
                hasVideo = isVideo(bestPreview),
            )
        }

        // Allow models with 0 previews ONLY when filters are completely satisfied by intrinsic
        // model properties (e.g. Workflows model with onlyWithWorkflow, or LoRA model with onlyWithLora,
        // and no mediaFilter/onlyWithPrompt requirement).
        val satisfiedIntrinsicallyWithoutPreviews = previews.isEmpty() &&
            filters.mediaFilter == MediaFilter.ALL &&
            !filters.onlyWithPrompt &&
            (!filters.onlyWithWorkflow || isWorkflowModel) &&
            (!filters.onlyWithLora || isLoraModel)

        return if (satisfiedIntrinsicallyWithoutPreviews) {
            model.copy(
                selectedPreview = null,
                hasWorkflow = isWorkflowModel,
                hasPrompt = false,
                loraCount = if (isLoraModel) 1 else 0,
                hasVideo = false,
            )
        } else {
            null
        }
    }
}
