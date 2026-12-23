package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaFilter {
    ALL,
    IMAGE,
    VIDEO,
}

@Serializable
data class DiscoveryContentFilters(
    val mediaFilter: MediaFilter = MediaFilter.ALL,
    val onlyWithWorkflow: Boolean = false,
    val onlyWithPrompt: Boolean = false,
    val onlyWithLora: Boolean = false,
    val onlyUncollected: Boolean = false,
) {
    val isActive: Boolean
        get() = mediaFilter != MediaFilter.ALL ||
            onlyWithWorkflow ||
            onlyWithPrompt ||
            onlyWithLora

    val hasUncollectedFilter: Boolean
        get() = onlyUncollected

    val hasAnyFilter: Boolean
        get() = isActive || onlyUncollected

    val isSparseImageFilter: Boolean
        get() = onlyWithWorkflow ||
            onlyWithLora ||
            mediaFilter == MediaFilter.VIDEO
}

@Serializable
data class DiscoverySiteConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val secretKeyId: String,
    val nsfwEnabled: Boolean = false,
    val blurNsfw: Boolean = true,
    val isActive: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val isNsfwSite: Boolean = false,
    val adapterType: String = DEFAULT_ADAPTER_TYPE,
) {
    companion object {
        const val DEFAULT_ADAPTER_TYPE: String = "civitai-compatible"
    }
}

@Serializable
enum class DiscoveryTab {
    IMAGES,
    MODELS,
    WORKFLOWS,
}

@Serializable
enum class DiscoveryPeriod(val apiValue: String) {
    DAY("Day"),
    WEEK("Week"),
    MONTH("Month"),
    YEAR("Year"),
    ALL_TIME("AllTime"),
}

@Serializable
enum class DiscoverySort(val apiValue: String) {
    MOST_REACTIONS("Most Reactions"),
    MOST_COMMENTS("Most Comments"),
    NEWEST("Newest"),
    HIGHEST_RATED("Highest Rated"),
    MOST_DOWNLOADED("Most Downloaded"),
}

@Serializable
data class DiscoveryImageItem(
    val id: String,
    val url: String,
    val width: Int,
    val height: Int,
    val isVideo: Boolean,
    val nsfwLevel: String,
    val isNsfw: Boolean,
    val username: String,
    val statsLikes: Int,
    val meta: ParsedMetadata?,
    val sourcePageUrl: String,
    val postId: String? = null,
    val hasWorkflow: Boolean = false,
    val workflowNodeCount: Int = 0,
    val resources: List<PromptResource> = emptyList(),
    val loraCount: Int = 0,
    val mediaType: String = "",
    val baseModel: String = "",
) {
    val hasPrompt: Boolean
        get() = !meta?.positivePrompt.isNullOrBlank()
}

@Serializable
data class ResolvedModelVersion(
    val modelVersionId: String,
    val modelName: String = "",
    val versionName: String = "",
    val modelType: String = "",
    val baseModel: String = "",
    val fileName: String = "",
    val downloadUrl: String = "",
    val sha256OrAutoV2Hash: String = "",
    val suggestedSubdir: String = "",
    val trainedWords: List<String> = emptyList(),
)

@Serializable
data class DiscoveryModelFile(
    val id: String,
    val name: String,
    val downloadUrl: String,
    val sizeKb: Double,
    val primary: Boolean,
)

@Serializable
data class DiscoveryModelVersion(
    val id: String,
    val name: String,
    val baseModel: String,
    val trainedWords: List<String>,
    val downloadUrl: String,
    val files: List<DiscoveryModelFile>,
    val previewImages: List<DiscoveryImageItem>,
)

@Serializable
data class DiscoveryModelItem(
    val id: String,
    val name: String,
    val type: String,
    val nsfw: Boolean,
    val nsfwLevel: String,
    val creatorName: String,
    val downloadCount: Int,
    val rating: Double,
    val tags: List<String>,
    val versions: List<DiscoveryModelVersion>,
    val sourcePageUrl: String,
    val selectedPreview: DiscoveryImageItem? = null,
    val hasWorkflow: Boolean = false,
    val hasPrompt: Boolean = false,
    val loraCount: Int = 0,
    val hasVideo: Boolean = false,
)

@Serializable
data class DiscoveryPage<T>(
    val items: List<T>,
    val nextCursor: String? = null,
    val nextPageUrl: String? = null,
    val scannedCount: Int = items.size,
    val scannedPages: Int = 1,
)

@Serializable
data class DiscoveryQuery(
    val tab: DiscoveryTab,
    val period: DiscoveryPeriod = DiscoveryPeriod.WEEK,
    val sort: DiscoverySort = DiscoverySort.MOST_REACTIONS,
    val baseModel: String = "",
    val modelType: String = "",
    val query: String = "",
    val cursor: String? = null,
    val limit: Int = 24,
    val nsfw: Boolean = false,
    val filters: DiscoveryContentFilters = DiscoveryContentFilters(),
    val seenIds: Set<Long> = emptySet(),
    val tag: String = "",
    val username: String = "",
    val modelId: String = "",
    val workflowTypeFilter: WorkflowTypeFilter = WorkflowTypeFilter.ALL,
    val genreCategoryId: String = "",
    val onlyUncollected: Boolean = false,
)
