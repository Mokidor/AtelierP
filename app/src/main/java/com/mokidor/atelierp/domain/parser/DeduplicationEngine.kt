package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.DuplicateMatch
import com.mokidor.atelierp.domain.model.DuplicateMatchReason
import com.mokidor.atelierp.domain.model.PromptEntry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Pure-Kotlin full-chain deduplication engine for Prompts, ComfyUI workflows/templates,
 * and remote ComfyUI userdata workflow files.
 *
 * Domain-agnostic: contains ZERO hardcoded hostnames, discovery domains, or API keys.
 */
object DeduplicationEngine {

    private const val MAX_REMOTE_WORKFLOW_FILENAME_LENGTH = 60

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val canonicalJson = Json {
        prettyPrint = false
        encodeDefaults = true
    }

    private val apiVersionPrefixRegex = Regex("""^/api/v\d+(?=/)""", RegexOption.IGNORE_CASE)
    private val canonicalPathRegex = Regex(
        pattern = """^/(images|models|posts|model-versions)/([^/]+)(?:/.*)?$""",
        option = RegexOption.IGNORE_CASE,
    )
    private val reservedPathSegments = setOf(
        "by-hash",
        "search",
        "create",
        "new",
        "edit",
        "feed",
        "tags",
    )

    private val collapseWhitespaceRegex = Regex("""\s+""")
    private val unsafeAsciiRegex = Regex("""[^A-Za-z0-9_-]+""")
    private val repeatedUnderscoreRegex = Regex("""_+""")

    /**
     * Extracts a domain-agnostic canonical identity key from a discovery/source URL so that
     * items fetched from different mirror or NSFW domains resolve to the same key:
     * - `/images/{id}` or `/api/v1/images/{id}` -> `"images:{id}"`
     * - `/models/{id}` or `/api/v1/models/{id}` -> `"models:{id}"`
     * - `/posts/{id}` or `/api/v1/posts/{id}` -> `"posts:{id}"`
     * - `/model-versions/{id}` or `/api/v1/model-versions/{id}` -> `"model-versions:{id}"`
     */
    fun extractCanonicalSourceKey(sourceUrl: String?): String? {
        val trimmed = sourceUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        val rawPath = extractPathComponent(trimmed) ?: return null
        val normalizedPath = rawPath
            .replace('\\', '/')
            .replace(Regex("""/+"""), "/")
            .let { if (it.startsWith('/')) it else "/$it" }
            .trimEnd('/')
        if (normalizedPath.isEmpty()) return null

        val effectivePath = normalizedPath.replaceFirst(apiVersionPrefixRegex, "")
        val match = canonicalPathRegex.matchEntire(effectivePath) ?: return null

        val resourceType = match.groupValues[1].lowercase()
        val itemId = match.groupValues[2].trim()
        if (itemId.isEmpty() || itemId.lowercase() in reservedPathSegments) return null

        return "$resourceType:$itemId"
    }

    /**
     * Normalizes [sourceUrl] by lowercasing scheme & host, stripping default ports (`:80`/`:443`),
     * stripping trailing slashes, removing `utm_*` tracking query parameters, and removing fragments.
     */
    fun normalizeSourceUrl(sourceUrl: String?): String {
        val trimmed = sourceUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""

        val parsed = runCatching { URI(trimmed) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase()
        val host = parsed?.host?.lowercase()

        if (scheme.isNullOrBlank() || host.isNullOrBlank()) {
            return normalizeFallbackUrl(trimmed)
        }

        val port = parsed.port
        val includePort = port != -1 && !((scheme == "http" && port == 80) || (scheme == "https" && port == 443))

        val rawPath = parsed.rawPath.orEmpty()
        val cleanPath = rawPath
            .replace(Regex("""/+"""), "/")
            .trimEnd('/')

        val filteredQuery = filterTrackingQuery(parsed.rawQuery)

        return buildString {
            append(scheme)
            append("://")
            if (!parsed.rawUserInfo.isNullOrEmpty()) {
                append(parsed.rawUserInfo)
                append('@')
            }
            append(host)
            if (includePort) {
                append(':')
                append(port)
            }
            append(cleanPath)
            if (filteredQuery.isNotEmpty()) {
                append('?')
                append(filteredQuery)
            }
        }
    }

    /**
     * Computes a deterministic lowercase SHA-256 fingerprint for a ComfyUI workflow.
     *
     * Prefers [workflowApiJson] and falls back to [workflowUiJson]. Sanitizes non-standard JSON
     * via [JsonSanitizer], recursively sorts ALL JSON object keys lexicographically, strips UI
     * viewport pan/zoom state (`extra.ds`, and removes `extra` if empty afterwards), and hashes
     * the canonical UTF-8 JSON bytes.
     */
    fun computeWorkflowFingerprint(
        workflowApiJson: String?,
        workflowUiJson: String?,
    ): String? {
        val parsed = parseSanitizedJsonElement(workflowApiJson)
            ?: parseSanitizedJsonElement(workflowUiJson)
            ?: return null

        val canonicalized = canonicalizeJsonElement(parsed, isRoot = true)
        val encoded = canonicalJson.encodeToString(JsonElement.serializer(), canonicalized)
        return sha256Hex(encoded)
    }

    /**
     * Convenience wrapper for hashing a single workflow/template JSON document.
     */
    fun computeContentFingerprint(rawJson: String?): String? =
        computeWorkflowFingerprint(workflowApiJson = rawJson, workflowUiJson = null)

    /**
     * Normalizes [title] and [positivePrompt] by trimming, collapsing internal whitespace, and
     * lowercasing.
     */
    fun normalizeTitleAndPositive(
        title: String,
        positivePrompt: String,
    ): Pair<String, String> = collapseAndLower(title) to collapseAndLower(positivePrompt)

    /**
     * Searches [existingPrompts] (excluding [excludeId]) for a duplicate of [candidate] using
     * strict 4-tier priority:
     * 1. `canonicalSourceKey` match (when non-blank)
     * 2. `normalizeSourceUrl(sourceUrl)` match (when non-blank)
     * 3. `workflowFingerprint` match (when non-blank)
     * 4. `normalizeTitleAndPositive(title, positivePrompt)` match (when positive is non-blank and
     *    normalized title + positive both match)
     */
    fun findDuplicateMatch(
        candidate: PromptEntry,
        existingPrompts: List<PromptEntry>,
        excludeId: String? = null,
    ): DuplicateMatch? {
        val pool = if (excludeId.isNullOrBlank()) {
            existingPrompts
        } else {
            existingPrompts.filter { it.id != excludeId }
        }
        if (pool.isEmpty()) return null

        // Tier 1: Canonical Source Key
        val candCanonicalKey = effectiveCanonicalSourceKey(candidate)
        if (!candCanonicalKey.isNullOrBlank()) {
            pool.firstOrNull { existing ->
                val exKey = effectiveCanonicalSourceKey(existing)
                !exKey.isNullOrBlank() && exKey.equals(candCanonicalKey, ignoreCase = true)
            }?.let { return DuplicateMatch(it, DuplicateMatchReason.CANONICAL_SOURCE_KEY) }
        }

        // Tier 2: Normalized Source URL
        val candNormUrl = normalizeSourceUrl(candidate.sourceUrl)
        if (candNormUrl.isNotBlank()) {
            pool.firstOrNull { existing ->
                val exUrl = normalizeSourceUrl(existing.sourceUrl)
                exUrl.isNotBlank() && exUrl == candNormUrl
            }?.let { return DuplicateMatch(it, DuplicateMatchReason.NORMALIZED_SOURCE_URL) }
        }

        // Tier 3: Workflow Fingerprint
        val candFingerprint = effectiveWorkflowFingerprint(candidate)
        if (!candFingerprint.isNullOrBlank()) {
            pool.firstOrNull { existing ->
                val exFp = effectiveWorkflowFingerprint(existing)
                !exFp.isNullOrBlank() && exFp.equals(candFingerprint, ignoreCase = true)
            }?.let { return DuplicateMatch(it, DuplicateMatchReason.WORKFLOW_FINGERPRINT) }
        }

        // Tier 4: Normalized Title & Positive Prompt
        val (candTitle, candPositive) = normalizeTitleAndPositive(candidate.title, candidate.positivePrompt)
        if (candPositive.isNotBlank()) {
            pool.firstOrNull { existing ->
                val (exTitle, exPositive) = normalizeTitleAndPositive(existing.title, existing.positivePrompt)
                exPositive == candPositive && exTitle == candTitle
            }?.let { return DuplicateMatch(it, DuplicateMatchReason.TITLE_AND_POSITIVE) }
        }

        return null
    }

    /**
     * Returns the canonical remote workflow prefix `"source_<cleanId>_"` for a remote item ID.
     */
    fun remoteWorkflowIdPrefix(remoteItemId: String): String {
        val cleanId = sanitizeAsciiToken(remoteItemId).ifEmpty { "item" }
        return "source_${cleanId}_"
    }

    /**
     * Builds a deterministic, filesystem-safe remote workflow filename
     * `"source_<cleanId>_<slug>.json"` bounded to ~60 characters.
     */
    fun buildRemoteWorkflowFileName(
        remoteItemId: String,
        slugOrTitle: String,
    ): String {
        val prefix = remoteWorkflowIdPrefix(remoteItemId)
        val withoutExt = slugOrTitle.trim().let { raw ->
            if (raw.lowercase().endsWith(".json")) raw.dropLast(5) else raw
        }
        val rawSlug = sanitizeAsciiToken(withoutExt).lowercase().ifEmpty { "workflow" }

        val suffix = ".json"
        val maxSlugLen = (MAX_REMOTE_WORKFLOW_FILENAME_LENGTH - prefix.length - suffix.length).coerceAtLeast(1)
        val boundedSlug = if (rawSlug.length > maxSlugLen) {
            rawSlug.take(maxSlugLen).trimEnd('_', '-').ifEmpty { rawSlug.take(maxSlugLen) }
        } else {
            rawSlug
        }

        return "$prefix$boundedSlug$suffix"
    }

    /**
     * Finds remote ComfyUI workflow files that conflict with [targetFileName] or share the same
     * item ID prefix (`source_<cleanId>_`).
     */
    fun findRemoteWorkflowConflicts(
        remoteFiles: List<ComfyRemoteWorkflowInfo>,
        remoteItemId: String,
        targetFileName: String,
    ): List<ComfyRemoteWorkflowInfo> {
        if (remoteFiles.isEmpty()) return emptyList()
        val targetLeaf = extractLeafName(targetFileName)
        val prefix = remoteItemId.trim()
            .takeIf { it.isNotEmpty() }
            ?.let(::remoteWorkflowIdPrefix)
            .orEmpty()

        return remoteFiles.filter { file ->
            val fileLeaf = extractLeafName(file.name).ifEmpty { extractLeafName(file.path) }
            if (fileLeaf.isEmpty()) return@filter false

            val exactNameMatch = targetLeaf.isNotEmpty() && fileLeaf.equals(targetLeaf, ignoreCase = true)
            val prefixMatch = prefix.isNotEmpty() && fileLeaf.startsWith(prefix, ignoreCase = true)
            exactNameMatch || prefixMatch
        }
    }

    // --- Internal helpers ---

    private fun effectiveCanonicalSourceKey(entry: PromptEntry): String? =
        entry.canonicalSourceKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractCanonicalSourceKey(entry.sourceUrl)

    private fun effectiveWorkflowFingerprint(entry: PromptEntry): String? =
        entry.workflowFingerprint?.trim()?.takeIf { it.isNotEmpty() }
            ?: computeWorkflowFingerprint(entry.workflowApiJson, entry.workflowUiJson)

    private fun extractPathComponent(rawUrl: String): String? {
        val parsed = runCatching { URI(rawUrl) }.getOrNull()
        val uriPath = parsed?.path
        if (!uriPath.isNullOrBlank()) return uriPath

        // Fallback when rawUrl contains unescaped query/fragment chars or is a bare path
        val noFragment = rawUrl.substringBefore('#')
        val noQuery = noFragment.substringBefore('?')
        val schemeIdx = noQuery.indexOf("://")
        return if (schemeIdx >= 0) {
            val slashAfterHost = noQuery.indexOf('/', startIndex = schemeIdx + 3)
            if (slashAfterHost >= 0) noQuery.substring(slashAfterHost) else ""
        } else {
            noQuery
        }
    }

    private fun normalizeFallbackUrl(rawUrl: String): String {
        val noFragment = rawUrl.substringBefore('#')
        val queryIdx = noFragment.indexOf('?')
        val base = (if (queryIdx >= 0) noFragment.substring(0, queryIdx) else noFragment).trimEnd('/')
        val query = if (queryIdx >= 0) filterTrackingQuery(noFragment.substring(queryIdx + 1)) else ""
        return if (query.isNotEmpty()) "$base?$query" else base
    }

    private fun filterTrackingQuery(rawQuery: String?): String {
        if (rawQuery.isNullOrBlank()) return ""
        return rawQuery
            .split('&')
            .filter { pair ->
                val trimmed = pair.trim()
                if (trimmed.isEmpty()) return@filter false
                val key = trimmed.substringBefore('=').lowercase()
                !key.startsWith("utm_")
            }
            .joinToString("&")
    }

    private fun parseSanitizedJsonElement(raw: String?): JsonElement? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val sanitized = JsonSanitizer.sanitizeNonStandardJson(trimmed)
        val parsed = runCatching { lenientJson.parseToJsonElement(sanitized) }.getOrNull() ?: return null
        return when (parsed) {
            is JsonObject -> if (parsed.isEmpty()) null else parsed
            is JsonArray -> if (parsed.isEmpty()) null else parsed
            else -> null
        }
    }

    private fun canonicalizeJsonElement(element: JsonElement, isRoot: Boolean): JsonElement =
        when (element) {
            is JsonObject -> {
                val sorted = LinkedHashMap<String, JsonElement>(element.size)
                val sortedKeys = element.keys.sorted()
                for (key in sortedKeys) {
                    val value = element[key] ?: continue
                    if (isRoot && key == "extra" && value is JsonObject) {
                        val strippedExtra = stripViewportDs(value)
                        if (strippedExtra.isNotEmpty()) {
                            sorted[key] = canonicalizeJsonElement(strippedExtra, isRoot = false)
                        }
                    } else {
                        sorted[key] = canonicalizeJsonElement(value, isRoot = false)
                    }
                }
                JsonObject(sorted)
            }
            is JsonArray -> JsonArray(element.map { canonicalizeJsonElement(it, isRoot = false) })
            else -> element
        }

    private fun stripViewportDs(extraObj: JsonObject): JsonObject {
        if (!extraObj.containsKey("ds")) return extraObj
        val filtered = LinkedHashMap<String, JsonElement>(extraObj.size)
        for ((k, v) in extraObj) {
            if (k != "ds") {
                filtered[k] = v
            }
        }
        return JsonObject(filtered)
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val v = byte.toInt() and 0xFF
            hex.append(HEX_CHARS[v ushr 4])
            hex.append(HEX_CHARS[v and 0x0F])
        }
        return hex.toString()
    }

    private fun collapseAndLower(raw: String): String =
        raw.trim().replace(collapseWhitespaceRegex, " ").lowercase()

    private fun sanitizeAsciiToken(raw: String): String =
        raw.trim()
            .replace(unsafeAsciiRegex, "_")
            .replace(repeatedUnderscoreRegex, "_")
            .trim('_', '-')

    private fun extractLeafName(rawPath: String): String =
        rawPath.trim().replace('\\', '/').trimEnd('/').substringAfterLast('/')

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
    )
}
