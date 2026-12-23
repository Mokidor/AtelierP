package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoveryTab
import com.mokidor.atelierp.domain.model.ImageSearchSyntax
import com.mokidor.atelierp.domain.model.ImageSearchSyntaxParser
import com.mokidor.atelierp.domain.model.WorkflowTypeFilter
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class BuiltRequestUrl(
    val endpoint: String,
    val queryParams: Map<String, String>,
    val fullUrl: String,
    val queryPairs: List<Pair<String, String>> = queryParams.entries.map { it.key to it.value },
)

/**
 * Builds API v1 request URLs and query parameter maps for arbitrary user-configured discovery sites.
 * Contains zero hardcoded domains or API keys.
 */
object DiscoveryUrlBuilder {

    private val apiV1SuffixRegex = Regex("""/api/v1$""", RegexOption.IGNORE_CASE)

    /**
     * Normalizes a user-supplied base URL to the site root (trailing slashes and `/api/v1` stripped).
     */
    fun normalizeRootUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "Discovery site baseUrl must not be blank" }
        return trimmed.replace(apiV1SuffixRegex, "").trimEnd('/')
    }

    /**
     * Returns `<normalizedRoot>/api/v1` regardless of whether [baseUrl] included `/api/v1`.
     */
    fun apiV1BaseUrl(baseUrl: String): String = "${normalizeRootUrl(baseUrl)}/api/v1"

    /**
     * Builds `<apiV1>/enums` for fetching a discovery site's dynamic base models and model types.
     */
    fun buildEnumsUrl(baseUrl: String): String = "${apiV1BaseUrl(baseUrl)}/enums"

    /**
     * Builds `<apiV1>/tags?limit=<limit>` for fetching a discovery site's popular tags.
     */
    fun buildTagsUrl(baseUrl: String, limit: Int = 40): String =
        "${apiV1BaseUrl(baseUrl)}/tags?limit=${limit.coerceIn(1, 200)}"

    /**
     * Builds a `GET /api/v1/images` request.
     *
     * Rules enforced:
     * - NEVER sends `browsingLevel`.
     * - ALWAYS sends `withMeta=true`.
     * - ALWAYS sends `nsfw=true` or `nsfw=false` (never string rating levels).
     * - Emits `baseModels` when [DiscoveryQuery.baseModel] is non-blank.
     * - Resolves smart syntax (`@author`, `#12345`, `model:12345`) and explicit `username`/`modelId`,
     *   omitting `period` whenever `username` or `modelId` is present.
     */
    fun buildImagesRequest(baseUrl: String, query: DiscoveryQuery): BuiltRequestUrl {
        val endpoint = "${apiV1BaseUrl(baseUrl)}/images"
        val pairs = mutableListOf<Pair<String, String>>()
        pairs.add("limit" to query.limit.coerceIn(1, 200).toString())
        pairs.add("sort" to query.sort.apiValue)

        val parsedSyntax = ImageSearchSyntaxParser.parse(query.query)
        val resolvedUsername = query.username.trim().removePrefix("@").trim().ifBlank {
            (parsedSyntax as? ImageSearchSyntax.Username)?.username.orEmpty()
        }
        val resolvedModelId = query.modelId.trim().removePrefix("#").trim().ifBlank {
            (parsedSyntax as? ImageSearchSyntax.ModelId)?.modelId.orEmpty()
        }

        if (resolvedUsername.isNotEmpty()) {
            pairs.add("username" to resolvedUsername)
        }
        if (resolvedModelId.isNotEmpty()) {
            pairs.add("modelId" to resolvedModelId)
        }
        if (resolvedUsername.isEmpty() && resolvedModelId.isEmpty()) {
            pairs.add("period" to query.period.apiValue)
        }

        pairs.add("nsfw" to if (query.nsfw) "true" else "false")
        pairs.add("withMeta" to "true")

        if (query.baseModel.isNotBlank()) {
            pairs.add("baseModels" to query.baseModel.trim())
        }

        query.cursor?.trim()?.takeIf { it.isNotEmpty() }?.let { cursor ->
            pairs.add("cursor" to cursor)
        }

        return buildResult(endpoint, pairs)
    }

    /**
     * Builds a `GET /api/v1/models` request (covering both Models and Workflows tabs).
     *
     * Rules enforced:
     * - NEVER sends `browsingLevel`.
     * - Sends `nsfw=true` or `nsfw=false`.
     * - When [DiscoveryQuery.query] is non-blank, OMITS `period`.
     * - Emits `tag` when [DiscoveryQuery.tag] is non-blank.
     * - For [DiscoveryTab.WORKFLOWS], emits `Workflows` and/or `ComfyWorkflows` per
     *   [DiscoveryQuery.workflowTypeFilter] (preserving repeated `types=` keys in `queryPairs` and `fullUrl`).
     */
    fun buildModelsRequest(baseUrl: String, query: DiscoveryQuery): BuiltRequestUrl {
        val endpoint = "${apiV1BaseUrl(baseUrl)}/models"
        val pairs = mutableListOf<Pair<String, String>>()
        pairs.add("limit" to query.limit.coerceIn(1, 100).toString())
        pairs.add("sort" to query.sort.apiValue)
        pairs.add("nsfw" to if (query.nsfw) "true" else "false")

        val searchQuery = query.query.trim()
        if (searchQuery.isNotEmpty()) {
            pairs.add("query" to searchQuery)
        } else {
            pairs.add("period" to query.period.apiValue)
        }

        val cleanUsername = query.username.trim().removePrefix("@").trim()
        if (cleanUsername.isNotEmpty()) {
            pairs.add("username" to cleanUsername)
        }

        if (query.tag.isNotBlank()) {
            pairs.add("tag" to query.tag.trim())
        }

        when {
            query.tab == DiscoveryTab.WORKFLOWS -> {
                when (query.workflowTypeFilter) {
                    WorkflowTypeFilter.ALL -> {
                        pairs.add("types" to "Workflows")
                        pairs.add("types" to "ComfyWorkflows")
                    }
                    WorkflowTypeFilter.COMFY_WORKFLOWS -> {
                        pairs.add("types" to "ComfyWorkflows")
                    }
                    WorkflowTypeFilter.WORKFLOWS -> {
                        pairs.add("types" to "Workflows")
                    }
                }
            }
            query.modelType.isNotBlank() -> pairs.add("types" to query.modelType.trim())
        }

        if (query.baseModel.isNotBlank()) {
            pairs.add("baseModels" to query.baseModel.trim())
        }

        query.cursor?.trim()?.takeIf { it.isNotEmpty() }?.let { cursor ->
            pairs.add("cursor" to cursor)
        }

        return buildResult(endpoint, pairs)
    }

    /**
     * Builds a `GET /api/v1/images?postId=...&withMeta=true&nsfw=...` request for fetching
     * full metadata for a specific post/image. NEVER sends `browsingLevel`.
     */
    fun buildPostImagesRequest(
        baseUrl: String,
        postId: String,
        nsfw: Boolean,
    ): BuiltRequestUrl {
        val cleanPostId = postId.trim()
        require(cleanPostId.isNotEmpty()) { "postId must not be blank" }
        val endpoint = "${apiV1BaseUrl(baseUrl)}/images"
        val pairs = listOf(
            "postId" to cleanPostId,
            "withMeta" to "true",
            "nsfw" to if (nsfw) "true" else "false",
        )
        return buildResult(endpoint, pairs)
    }

    /**
     * Builds `<apiV1>/model-versions/{modelVersionId}` for resolving resource metadata.
     */
    fun buildModelVersionByIdUrl(baseUrl: String, modelVersionId: String): String {
        val cleanId = modelVersionId.trim()
        require(cleanId.isNotEmpty()) { "modelVersionId must not be blank" }
        return "${apiV1BaseUrl(baseUrl)}/model-versions/${encodeComponent(cleanId)}"
    }

    /**
     * Builds `<apiV1>/model-versions/by-hash/{hash}` for resolving resource metadata by hash.
     */
    fun buildModelVersionByHashUrl(baseUrl: String, hash: String): String {
        val cleanHash = hash.trim()
        require(cleanHash.isNotEmpty()) { "hash must not be blank" }
        return "${apiV1BaseUrl(baseUrl)}/model-versions/by-hash/${encodeComponent(cleanHash)}"
    }

    fun buildImagePageUrl(baseUrl: String, imageId: String): String =
        "${normalizeRootUrl(baseUrl)}/images/${imageId.trim()}"

    fun buildModelPageUrl(baseUrl: String, modelId: String): String =
        "${normalizeRootUrl(baseUrl)}/models/${imageIdOrTrim(modelId)}"

    private fun imageIdOrTrim(value: String): String = value.trim()

    /**
     * Detects `.mp4`, `.webm`, and `.mov` media URLs (case-insensitive, ignoring query/fragment parts).
     */
    fun isVideoUrl(url: String): Boolean {
        val pathOnly = url.trim()
            .substringBefore('#')
            .substringBefore('?')
            .lowercase()
        return pathOnly.endsWith(".mp4") ||
            pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".mov")
    }

    /**
     * Determines whether a discovery media item is a video from either the API `type` field
     * (e.g. `"video"`) or the media URL extension (`.mp4` / `.webm` / `.mov`).
     */
    fun isVideoMedia(mediaType: String?, url: String): Boolean {
        if (mediaType?.trim()?.equals("video", ignoreCase = true) == true) return true
        return isVideoUrl(url)
    }

    private fun buildResult(
        endpoint: String,
        pairs: List<Pair<String, String>>,
    ): BuiltRequestUrl {
        val params = LinkedHashMap<String, String>()
        for ((key, value) in pairs) {
            params.putIfAbsent(key, value)
        }
        return BuiltRequestUrl(
            endpoint = endpoint,
            queryParams = params,
            fullUrl = composeUrl(endpoint, pairs),
            queryPairs = pairs.toList(),
        )
    }

    private fun composeUrl(endpoint: String, pairs: List<Pair<String, String>>): String {
        if (pairs.isEmpty()) return endpoint
        val queryString = pairs.joinToString("&") { (k, v) ->
            "${encodeComponent(k)}=${encodeComponent(v)}"
        }
        return "$endpoint?$queryString"
    }

    private fun encodeComponent(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
