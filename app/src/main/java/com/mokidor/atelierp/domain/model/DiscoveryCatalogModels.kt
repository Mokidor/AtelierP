package com.mokidor.atelierp.domain.model

import com.mokidor.atelierp.domain.comfyui.DiscoveryContentFilterMatcher
import kotlinx.serialization.Serializable

/**
 * Three-tier grouped view of a discovery site's base model catalog:
 * - [hotAndLatest]: prioritized latest/trending architectures from `activeBaseModels`
 * - [allActive]: remaining active base models not already listed in [hotAndLatest]
 * - [legacyExtended]: additional historical/extended base models from `allBaseModels` not in `activeBaseModels`
 */
@Serializable
data class GroupedBaseModels(
    val hotAndLatest: List<String> = emptyList(),
    val allActive: List<String> = emptyList(),
    val legacyExtended: List<String> = emptyList(),
)

/**
 * Dynamically fetched (or offline fallback) per-site Discovery catalog containing
 * canonical base models, model types, and popular tags.
 */
@Serializable
data class DiscoverySiteCatalog(
    val siteId: String,
    val activeBaseModels: List<String> = emptyList(),
    val allBaseModels: List<String> = emptyList(),
    val modelTypes: List<String> = emptyList(),
    val popularTags: List<String> = emptyList(),
    val fetchedAtMs: Long = 0L,
    val isFallback: Boolean = false,
) {
    /**
     * Partitions base models into [GroupedBaseModels] while preserving each server's exact
     * canonical base model names (never rewriting case or spacing).
     */
    fun groupedBaseModels(): GroupedBaseModels {
        val cleanActive = deduplicatePreservingOrder(activeBaseModels)
        val cleanAll = deduplicatePreservingOrder(allBaseModels)

        val matchedHot = mutableListOf<MatchedHotBaseModel>()
        val remainingActive = mutableListOf<String>()

        cleanActive.forEachIndexed { originalIndex, baseModel ->
            val match = matchHotPriority(baseModel)
            if (match != null) {
                matchedHot.add(
                    MatchedHotBaseModel(
                        name = baseModel,
                        priorityIndex = match.priorityIndex,
                        isExact = match.isExact,
                        originalIndex = originalIndex,
                    ),
                )
            } else {
                remainingActive.add(baseModel)
            }
        }

        val sortedHot = matchedHot
            .sortedWith(
                compareBy<MatchedHotBaseModel> { it.priorityIndex }
                    .thenByDescending { it.isExact }
                    .thenBy { it.originalIndex },
            )
            .map { it.name }

        val activeLowerSet = cleanActive.map { it.lowercase() }.toSet()
        val legacyExtended = cleanAll.filter { it.lowercase() !in activeLowerSet }

        return GroupedBaseModels(
            hotAndLatest = sortedHot,
            allActive = remainingActive,
            legacyExtended = legacyExtended,
        )
    }

    /**
     * Returns up to [maxCount] quick-access base model chips ordered by `hotAndLatest` first,
     * followed by `allActive`.
     */
    fun quickBaseModels(maxCount: Int = 12): List<String> {
        val limit = maxCount.coerceAtLeast(0)
        if (limit == 0) return emptyList()
        val grouped = groupedBaseModels()
        return (grouped.hotAndLatest + grouped.allActive).take(limit)
    }

    /**
     * Returns [modelTypes] excluding `Workflows` and `ComfyWorkflows` (case-insensitive),
     * suitable for the Models tab type selector.
     */
    fun nonWorkflowModelTypes(): List<String> =
        deduplicatePreservingOrder(modelTypes)
            .filterNot { it.lowercase() in workflowModelTypesLower }

    /**
     * Checks whether this catalog snapshot has exceeded its freshness TTL (default 30 minutes)
     * or is an offline fallback snapshot.
     */
    fun isExpired(
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = DEFAULT_TTL_MS,
    ): Boolean {
        if (isFallback || fetchedAtMs <= 0L) return true
        return (nowMs - fetchedAtMs) >= ttlMs.coerceAtLeast(0L)
    }

    private data class HotMatch(
        val priorityIndex: Int,
        val isExact: Boolean,
        val patternLength: Int,
    )

    private data class MatchedHotBaseModel(
        val name: String,
        val priorityIndex: Int,
        val isExact: Boolean,
        val originalIndex: Int,
    )

    private fun matchHotPriority(baseModel: String): HotMatch? {
        val lower = baseModel.lowercase()
        val norm = normalizeAlnum(baseModel)
        var best: HotMatch? = null

        hotAndLatestPriorityPatterns.forEachIndexed { idx, pattern ->
            val patternLower = pattern.lowercase()
            val patternNorm = normalizeAlnum(pattern)

            // Guard "Anima" against matching unrelated "AnimateDiff" / "Animation" / "Animal".
            if (patternLower == "anima" && (lower.contains("animate") || lower.contains("animal"))) {
                return@forEachIndexed
            }

            val isExact = lower == patternLower || (patternNorm.isNotEmpty() && norm == patternNorm)
            val isSubstring = !isExact && (
                lower.contains(patternLower) ||
                    (patternNorm.length >= 4 && norm.contains(patternNorm))
                )

            if (!isExact && !isSubstring) return@forEachIndexed

            val candidate = HotMatch(
                priorityIndex = idx,
                isExact = isExact,
                patternLength = pattern.length,
            )
            best = pickBetterHotMatch(best, candidate)
        }

        return best
    }

    private fun pickBetterHotMatch(current: HotMatch?, candidate: HotMatch): HotMatch {
        if (current == null) return candidate
        if (candidate.isExact != current.isExact) {
            return if (candidate.isExact) candidate else current
        }
        if (candidate.patternLength != current.patternLength) {
            return if (candidate.patternLength > current.patternLength) candidate else current
        }
        return if (candidate.priorityIndex < current.priorityIndex) candidate else current
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 30L * 60L * 1000L

        private val nonAlnumRegex = Regex("""[^a-z0-9]""")

        private val hotAndLatestPriorityPatterns: List<String> = listOf(
            "MOSS",
            "Krea 2",
            "Krea 2 Turbo",
            "Flux.1 Krea",
            "Flux.2",
            "Flux.3",
            "ZImageTurbo",
            "Anima",
            "Qwen",
            "Wan Video",
            "MiniMax",
            "LTXV",
            "Flux.1 D",
            "Flux.1 S",
            "Illustrious",
            "NoobAI",
            "Pony",
            "SDXL 1.0",
            "Chroma",
            "HiDream",
            "Lumina",
        )

        private val workflowModelTypesLower: Set<String> = setOf(
            "workflows",
            "comfyworkflows",
        )

        private fun normalizeAlnum(raw: String): String =
            raw.lowercase().replace(nonAlnumRegex, "")

        private fun deduplicatePreservingOrder(items: List<String>): List<String> {
            val seenLower = LinkedHashSet<String>()
            val result = mutableListOf<String>()
            for (raw in items) {
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) continue
                if (seenLower.add(trimmed.lowercase())) {
                    result.add(trimmed)
                }
            }
            return result
        }
    }
}

/**
 * Dual workflow type filter for the Workflows tab (`Workflows` + `ComfyWorkflows`).
 */
@Serializable
enum class WorkflowTypeFilter(val displayLabelZh: String) {
    ALL("全部工作流"),
    COMFY_WORKFLOWS("仅 ComfyWorkflows"),
    WORKFLOWS("仅 Workflows"),
}

/**
 * Parsed smart search syntax for the Discovery Images tab.
 */
sealed class ImageSearchSyntax {
    object Empty : ImageSearchSyntax()
    data class Username(val username: String) : ImageSearchSyntax()
    data class ModelId(val modelId: String) : ImageSearchSyntax()
    data class Keyword(val keyword: String) : ImageSearchSyntax()
}

/**
 * Parses smart search input for Discovery Images:
 * - `@author` -> [ImageSearchSyntax.Username]
 * - `#12345` or `model:12345` / `model：12345` -> [ImageSearchSyntax.ModelId]
 * - plain text -> [ImageSearchSyntax.Keyword]
 */
object ImageSearchSyntaxParser {
    private val hashModelIdRegex = Regex("""^#(\d+)$""")
    private val prefixModelIdRegex = Regex("""^model\s*[:：]\s*(\d+)$""", RegexOption.IGNORE_CASE)

    fun parse(rawQuery: String): ImageSearchSyntax {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return ImageSearchSyntax.Empty

        if (trimmed.startsWith("@")) {
            val handle = trimmed.removePrefix("@").trim()
            return if (handle.isNotEmpty()) {
                ImageSearchSyntax.Username(handle)
            } else {
                ImageSearchSyntax.Empty
            }
        }

        hashModelIdRegex.matchEntire(trimmed)?.let { match ->
            return ImageSearchSyntax.ModelId(match.groupValues[1])
        }

        prefixModelIdRegex.matchEntire(trimmed)?.let { match ->
            return ImageSearchSyntax.ModelId(match.groupValues[1])
        }

        return ImageSearchSyntax.Keyword(trimmed)
    }
}

/**
 * Curated genre/style category filter for Discovery Images.
 */
data class ImageGenreCategory(
    val id: String,
    val labelZh: String,
    val keywords: List<String> = emptyList(),
    val requiresVideo: Boolean = false,
    val requiresWorkflow: Boolean = false,
    val requiresLora: Boolean = false,
)

/**
 * Predefined genre categories and pure-Kotlin matcher for Discovery Images.
 */
object ImageGenreCategories {
    const val ALL_ID: String = "all"

    val all: List<ImageGenreCategory> = listOf(
        ImageGenreCategory(
            id = ALL_ID,
            labelZh = "全部",
        ),
        ImageGenreCategory(
            id = "anime",
            labelZh = "动漫",
            keywords = listOf(
                "anime",
                "manga",
                "cel shading",
                "cel-shaded",
                "2d",
                "chibi",
                "illustrious",
                "noobai",
                "pony",
                "waifu",
                "1girl",
                "1boy",
                "nijijourney",
                "二次元",
                "动漫",
                "插画",
                "日系",
            ),
        ),
        ImageGenreCategory(
            id = "portrait",
            labelZh = "写实人像",
            keywords = listOf(
                "photorealistic",
                "realistic",
                "photo",
                "photography",
                "portrait",
                "raw photo",
                "8k uhd",
                "dslr",
                "film grain",
                "bokeh",
                "headshot",
                "editorial",
                "skin texture",
                "写实",
                "人像",
                "摄影",
                "写真",
            ),
        ),
        ImageGenreCategory(
            id = "ancient_chinese",
            labelZh = "古风",
            keywords = listOf(
                "hanfu",
                "guofeng",
                "wuxia",
                "xianxia",
                "chinese style",
                "ink wash",
                "shuimo",
                "traditional chinese",
                "oriental",
                "kimono",
                "ukiyo-e",
                "pagoda",
                "dynasty",
                "古风",
                "汉服",
                "仙侠",
                "国风",
                "水墨",
                "武侠",
            ),
        ),
        ImageGenreCategory(
            id = "cyberpunk",
            labelZh = "赛博朋克",
            keywords = listOf(
                "cyberpunk",
                "neon",
                "sci-fi",
                "scifi",
                "futuristic",
                "mecha",
                "cyborg",
                "dystopian",
                "hologram",
                "android",
                "synthwave",
                "techwear",
                "blade runner",
                "赛博朋克",
                "科幻",
                "机甲",
                "霓虹",
            ),
        ),
        ImageGenreCategory(
            id = "landscape",
            labelZh = "风景建筑",
            keywords = listOf(
                "landscape",
                "scenery",
                "architecture",
                "building",
                "mountain",
                "forest",
                "ocean",
                "cityscape",
                "skyline",
                "sunset",
                "waterfall",
                "castle",
                "interior",
                "cathedral",
                "environment",
                "nature",
                "风景",
                "建筑",
                "自然",
                "场景",
            ),
        ),
        ImageGenreCategory(
            id = "concept_art",
            labelZh = "概念艺术",
            keywords = listOf(
                "concept art",
                "fantasy",
                "matte painting",
                "epic",
                "illustration",
                "digital painting",
                "oil painting",
                "watercolor",
                "surreal",
                "dark fantasy",
                "mythology",
                "dragon",
                "concept",
                "artstation",
                "概念艺术",
                "概念设计",
                "奇幻",
                "原画",
            ),
        ),
        ImageGenreCategory(
            id = "lora",
            labelZh = "LoRA",
            requiresLora = true,
        ),
        ImageGenreCategory(
            id = "video",
            labelZh = "视频",
            requiresVideo = true,
        ),
        ImageGenreCategory(
            id = "workflow",
            labelZh = "工作流",
            requiresWorkflow = true,
        ),
    )

    fun byId(id: String): ImageGenreCategory? {
        val clean = id.trim()
        if (clean.isEmpty()) return null
        return all.firstOrNull { it.id.equals(clean, ignoreCase = true) }
    }

    /**
     * Evaluates whether [image] matches [category].
     *
     * Note: Keyword matching intentionally excludes `negativePrompt` so photorealistic images
     * whose negative prompt contains `"anime, 2d"` are not misclassified as anime.
     */
    fun matches(image: DiscoveryImageItem, category: ImageGenreCategory): Boolean {
        if (category.requiresVideo && !DiscoveryContentFilterMatcher.isVideo(image)) return false
        if (category.requiresWorkflow && !DiscoveryContentFilterMatcher.hasWorkflow(image)) return false
        if (category.requiresLora && !DiscoveryContentFilterMatcher.hasLora(image)) return false
        if (category.keywords.isEmpty()) return true

        val corpusLower = buildGenreCorpus(image).lowercase()
        if (corpusLower.isBlank()) return false

        return category.keywords.any { keyword ->
            containsGenreKeyword(corpusLower, keyword.lowercase())
        }
    }

    private fun buildGenreCorpus(image: DiscoveryImageItem): String = buildString {
        image.meta?.positivePrompt?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        image.baseModel.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
        image.meta?.baseModel?.takeIf { it.isNotBlank() }?.let { append(it).append(' ') }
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

    private fun containsGenreKeyword(haystackLower: String, keywordLower: String): Boolean {
        if (keywordLower.isEmpty()) return false
        val isShortAsciiToken = keywordLower.length <= 3 &&
            keywordLower.all { it in 'a'..'z' || it in '0'..'9' }
        if (!isShortAsciiToken) {
            return haystackLower.contains(keywordLower)
        }
        val boundaryRegex = Regex("""(?<![a-z0-9])${Regex.escape(keywordLower)}(?![a-z0-9])""")
        return boundaryRegex.containsMatchIn(haystackLower)
    }
}

/**
 * Classification of a workflow model's downloadable asset in its latest version.
 */
data class WorkflowFileInfo(
    val isDirectJson: Boolean,
    val isArchiveZip: Boolean,
    val primaryFile: DiscoveryModelFile?,
)

/**
 * Inspects a workflow [DiscoveryModelItem]'s latest version files to distinguish directly
 * importable `.json` workflows from packaged `.zip`/`.7z`/`.rar`/`.tar.gz` archives.
 */
object WorkflowFileClassifier {
    private val archiveExtensions = listOf(
        ".tar.gz",
        ".tgz",
        ".zip",
        ".7z",
        ".rar",
        ".tar",
        ".gz",
    )

    fun inspect(model: DiscoveryModelItem): WorkflowFileInfo {
        val latestFiles = model.versions.firstOrNull()?.files.orEmpty()
        if (latestFiles.isEmpty()) {
            return WorkflowFileInfo(
                isDirectJson = false,
                isArchiveZip = false,
                primaryFile = null,
            )
        }

        val directJsonFile = latestFiles.firstOrNull { isJsonFile(it) && it.primary }
            ?: latestFiles.firstOrNull { isJsonFile(it) }
        val archiveFile = latestFiles.firstOrNull { isArchiveFile(it) && it.primary }
            ?: latestFiles.firstOrNull { isArchiveFile(it) }

        val primaryFile = directJsonFile
            ?: latestFiles.firstOrNull { it.primary }
            ?: archiveFile
            ?: latestFiles.firstOrNull()

        return WorkflowFileInfo(
            isDirectJson = directJsonFile != null,
            isArchiveZip = directJsonFile == null && archiveFile != null,
            primaryFile = primaryFile,
        )
    }

    private fun isJsonFile(file: DiscoveryModelFile): Boolean {
        val nameLower = cleanFilename(file.name)
        if (nameLower.endsWith(".json")) return true
        val urlPathLower = cleanUrlPath(file.downloadUrl)
        return urlPathLower.endsWith(".json")
    }

    private fun isArchiveFile(file: DiscoveryModelFile): Boolean {
        val nameLower = cleanFilename(file.name)
        if (archiveExtensions.any { nameLower.endsWith(it) }) return true
        val urlPathLower = cleanUrlPath(file.downloadUrl)
        return archiveExtensions.any { urlPathLower.endsWith(it) }
    }

    private fun cleanFilename(raw: String): String =
        raw.trim().lowercase()

    private fun cleanUrlPath(rawUrl: String): String =
        rawUrl.trim().substringBefore('#').substringBefore('?').lowercase()
}

/**
 * Built-in offline fallback Discovery catalog (zero hardcoded site domains or secrets).
 */
object DiscoveryCatalogDefaults {

    val defaultActiveBaseModels: List<String> = listOf(
        "MOSS Image",
        "Krea 2",
        "Krea 2 Turbo",
        "Flux.1 Krea",
        "Flux.2",
        "Flux.3",
        "ZImageTurbo",
        "Anima",
        "Qwen",
        "Wan Video",
        "MiniMax",
        "LTXV",
        "Flux.1 D",
        "Flux.1 S",
        "Illustrious",
        "NoobAI",
        "Pony",
        "SDXL 1.0",
        "Chroma",
        "HiDream",
        "Lumina",
        "SD 3.5",
        "SD 3.5 Large",
        "SD 1.5",
        "Hunyuan Video",
        "Hunyuan 1",
        "CogVideoX",
        "Mochi",
        "PixArt a",
        "PixArt E",
        "Kolors",
        "AuraFlow",
    )

    val defaultAllBaseModels: List<String> = defaultActiveBaseModels + listOf(
        "SDXL Turbo",
        "SDXL Lightning",
        "SDXL Hyper",
        "SDXL Distilled",
        "SD 1.4",
        "SD 1.5 LCM",
        "SD 1.5 Hyper",
        "SD 2.0",
        "SD 2.0 768",
        "SD 2.1",
        "SD 2.1 768",
        "SD 2.1 Unclip",
        "SD 3",
        "SD 3.5 Medium",
        "Playground v2",
        "Stable Cascade",
        "SVD",
        "SVD XT",
        "Pony V7",
        "Other",
    )

    val defaultModelTypes: List<String> = listOf(
        "Checkpoint",
        "LORA",
        "LoCon",
        "DoRA",
        "TextualInversion",
        "Hypernetwork",
        "AestheticGradient",
        "Controlnet",
        "Upscaler",
        "MotionModule",
        "VAE",
        "Poses",
        "Wildcards",
        "Workflows",
        "ComfyWorkflows",
        "Detection",
        "Other",
    )

    val defaultPopularTags: List<String> = listOf(
        "anime",
        "portrait",
        "photorealistic",
        "concept",
        "landscape",
        "cyberpunk",
        "character",
        "style",
        "clothing",
        "fantasy",
        "architecture",
        "scifi",
        "background",
        "workflow",
        "video",
        "poses",
    )

    fun fallbackCatalog(siteId: String): DiscoverySiteCatalog = DiscoverySiteCatalog(
        siteId = siteId,
        activeBaseModels = defaultActiveBaseModels,
        allBaseModels = defaultAllBaseModels,
        modelTypes = defaultModelTypes,
        popularTags = defaultPopularTags,
        fetchedAtMs = 0L,
        isFallback = true,
    )
}
