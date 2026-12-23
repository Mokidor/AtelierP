package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoveryTab
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class BuiltRequestUrl(
    val endpoint: String,
    val queryParams: Map<String, String>,
    val fullUrl: String,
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
     * Builds a `GET /api/v1/images` request.
     *
     * Rules enforced:
     * - NEVER sends `browsingLevel`.
     * - ALWAYS sends `withMeta=true`.
     * - ALWAYS sends `nsfw=true` or `nsfw=false` (never string rating levels).
     */
    fun buildImagesRequest(baseUrl: String, query: DiscoveryQuery): BuiltRequestUrl {
        val endpoint = "${apiV1BaseUrl(baseUrl)}/images"
        val params = LinkedHashMap<String, String>()
        params["limit"] = query.limit.coerceIn(1, 200).toString()
        params["sort"] = query.sort.apiValue
        params["period"] = query.period.apiValue
        params["nsfw"] = if (query.nsfw) "true" else "false"
        params["withMeta"] = "true"

        query.cursor?.trim()?.takeIf { it.isNotEmpty() }?.let { cursor ->
            params["cursor"] = cursor
        }

        return BuiltRequestUrl(
            endpoint = endpoint,
            queryParams = params,
            fullUrl = composeUrl(endpoint, params),
        )
    }

    /**
     * Builds a `GET /api/v1/models` request (covering both Models and Workflows tabs).
     *
     * Rules enforced:
     * - NEVER sends `browsingLevel`.
     * - Sends `nsfw=true` or `nsfw=false`.
     * - When [DiscoveryQuery.query] is non-blank, OMITS `period`.
     * - For [DiscoveryTab.WORKFLOWS], sets `types=Workflows`.
     */
    fun buildModelsRequest(baseUrl: String, query: DiscoveryQuery): BuiltRequestUrl {
        val endpoint = "${apiV1BaseUrl(baseUrl)}/models"
        val params = LinkedHashMap<String, String>()
        params["limit"] = query.limit.coerceIn(1, 100).toString()
        params["sort"] = query.sort.apiValue
        params["nsfw"] = if (query.nsfw) "true" else "false"

        val searchQuery = query.query.trim()
        if (searchQuery.isNotEmpty()) {
            params["query"] = searchQuery
        } else {
            params["period"] = query.period.apiValue
        }

        when {
            query.tab == DiscoveryTab.WORKFLOWS -> params["types"] = "Workflows"
            query.modelType.isNotBlank() -> params["types"] = query.modelType.trim()
        }

        if (query.baseModel.isNotBlank()) {
            params["baseModels"] = query.baseModel.trim()
        }

        query.cursor?.trim()?.takeIf { it.isNotEmpty() }?.let { cursor ->
            params["cursor"] = cursor
        }

        return BuiltRequestUrl(
            endpoint = endpoint,
            queryParams = params,
            fullUrl = composeUrl(endpoint, params),
        )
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
        val params = LinkedHashMap<String, String>()
        params["postId"] = cleanPostId
        params["withMeta"] = "true"
        params["nsfw"] = if (nsfw) "true" else "false"
        return BuiltRequestUrl(
            endpoint = endpoint,
            queryParams = params,
            fullUrl = composeUrl(endpoint, params),
        )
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

    private fun composeUrl(endpoint: String, params: Map<String, String>): String {
        if (params.isEmpty()) return endpoint
        val queryString = params.entries.joinToString("&") { (k, v) ->
            "${encodeComponent(k)}=${encodeComponent(v)}"
        }
        return "$endpoint?$queryString"
    }

    private fun encodeComponent(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
