package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor

data class LoraMatchResult(
    val matchedLoras: List<LoraSpec>,
    val missingResources: List<PromptResource>,
)

/**
 * Matches a prompt's LoRA resources and LoRA specs against the online ComfyUI server's
 * `/api/models/loras` list via path normalization, extension stripping, case-insensitive
 * matching, and compact stem/token fuzzy matching.
 */
object LoraFuzzyMatcher {

    private val modelExtensions = listOf(
        ".safetensors",
        ".pt",
        ".pth",
        ".ckpt",
        ".bin",
        ".gguf",
    )

    private data class IndexedServerLora(
        val original: String,
        val normalizedPath: String,
        val basenameLower: String,
        val stemLower: String,
        val compactStem: String,
        val tokens: Set<String>,
    )

    private data class DesiredLora(
        val resource: PromptResource,
        val strengthModel: Float,
        val strengthClip: Float,
    )

    fun match(
        prompt: PromptEntry,
        serverLoras: List<String>,
    ): LoraMatchResult = match(
        promptResources = prompt.resources,
        promptLoras = prompt.loras,
        serverLoras = serverLoras,
    )

    fun match(
        promptResources: List<PromptResource>,
        promptLoras: List<LoraSpec>,
        serverLoras: List<String>,
    ): LoraMatchResult {
        val desired = collectDesiredLoras(promptResources, promptLoras)
        if (desired.isEmpty()) {
            return LoraMatchResult(matchedLoras = emptyList(), missingResources = emptyList())
        }

        val indexedServer = serverLoras
            .filter { it.isNotBlank() }
            .map(::indexServerLora)

        val matched = mutableListOf<LoraSpec>()
        val matchedServerPaths = LinkedHashSet<String>()
        val missing = mutableListOf<PromptResource>()

        for (item in desired) {
            val hit = findBestMatch(item.resource, indexedServer)
            if (hit != null) {
                if (matchedServerPaths.add(hit.original)) {
                    matched.add(
                        LoraSpec(
                            name = hit.original,
                            strengthModel = item.strengthModel,
                            strengthClip = item.strengthClip,
                        ),
                    )
                }
            } else {
                val res = item.resource.let {
                    if (it.suggestedSubdir.isNullOrBlank()) {
                        it.copy(suggestedSubdir = ModelDirMapper.defaultDirForModelType(it.type.ifBlank { "LORA" }))
                    } else {
                        it
                    }
                }
                missing.add(res)
            }
        }

        return LoraMatchResult(
            matchedLoras = matched,
            missingResources = missing,
        )
    }

    private fun collectDesiredLoras(
        promptResources: List<PromptResource>,
        promptLoras: List<LoraSpec>,
    ): List<DesiredLora> {
        val result = mutableListOf<DesiredLora>()
        val seenStems = LinkedHashSet<String>()

        val specByStem = LinkedHashMap<String, LoraSpec>()
        for (spec in promptLoras) {
            if (spec.name.isBlank()) continue
            val stem = compactStemOf(spec.name)
            if (stem.isNotEmpty()) specByStem.putIfAbsent(stem, spec)
        }

        for (res in promptResources) {
            if (!MetaResourceExtractor.isLoraType(res.type)) continue
            val candidateKey = compactStemOf(res.fileName.ifBlank { res.name })
            val matchingSpec = candidateKey.takeIf { it.isNotEmpty() }?.let { specByStem[it] }
                ?: compactStemOf(res.name).takeIf { it.isNotEmpty() }?.let { specByStem[it] }

            val modelStrength = res.weight ?: matchingSpec?.strengthModel ?: 1.0f
            val clipStrength = matchingSpec?.strengthClip ?: modelStrength

            if (candidateKey.isEmpty() || seenStems.add(candidateKey)) {
                result.add(
                    DesiredLora(
                        resource = res,
                        strengthModel = modelStrength,
                        strengthClip = clipStrength,
                    ),
                )
            }
        }

        for (spec in promptLoras) {
            val trimmed = spec.name.trim()
            if (trimmed.isEmpty()) continue
            val key = compactStemOf(trimmed)
            if (key.isNotEmpty() && !seenStems.add(key)) continue
            val res = PromptResource(
                name = MetaResourceExtractor.cleanDisplayName(trimmed),
                fileName = if (MetaResourceExtractor.hasModelExtension(trimmed)) trimmed else "",
                type = "LORA",
                weight = spec.strengthModel,
                suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
            )
            result.add(
                DesiredLora(
                    resource = res,
                    strengthModel = spec.strengthModel,
                    strengthClip = spec.strengthClip,
                ),
            )
        }

        return result
    }

    private fun findBestMatch(
        resource: PromptResource,
        indexedServer: List<IndexedServerLora>,
    ): IndexedServerLora? {
        if (indexedServer.isEmpty()) return null

        val rawCandidates = listOf(resource.fileName, resource.name)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (rawCandidates.isEmpty()) return null

        // Pass 1: exact normalized path match (case-insensitive, backslash == forward slash)
        for (raw in rawCandidates) {
            val normPath = normalizePath(raw)
            indexedServer.firstOrNull { it.normalizedPath == normPath }?.let { return it }
        }

        // Pass 2: exact basename match (ignoring server directory prefixes)
        for (raw in rawCandidates) {
            val base = normalizePath(raw).substringAfterLast('/')
            indexedServer.firstOrNull { it.basenameLower == base }?.let { return it }
        }

        // Pass 3: exact stem match (ignoring directory prefix & extension, case-insensitive)
        for (raw in rawCandidates) {
            val stem = stemLowerOf(raw)
            if (stem.isEmpty()) continue
            indexedServer.firstOrNull { it.stemLower == stem }?.let { return it }
        }

        // Pass 4: compact alphanumeric stem match (ignoring _, -, spaces, dots)
        for (raw in rawCandidates) {
            val compact = compactStemOf(raw)
            if (compact.isEmpty()) continue
            indexedServer.firstOrNull { it.compactStem == compact }?.let { return it }
        }

        // Pass 5: token subset / containment fuzzy match for reasonably specific stems (>= 4 chars)
        for (raw in rawCandidates) {
            val compact = compactStemOf(raw)
            val tokens = tokensOf(raw)
            if (compact.length < 4) continue

            val tokenHits = indexedServer.filter { srv ->
                (tokens.size >= 2 && tokens.all { it in srv.tokens }) ||
                    (srv.tokens.size >= 2 && srv.tokens.all { it in tokens }) ||
                    (srv.compactStem.length >= 4 && (srv.compactStem.contains(compact) || compact.contains(srv.compactStem)))
            }
            if (tokenHits.isNotEmpty()) {
                return tokenHits.minByOrNull { kotlin.math.abs(it.compactStem.length - compact.length) }
            }
        }

        return null
    }

    private fun indexServerLora(path: String): IndexedServerLora {
        val normPath = normalizePath(path)
        val base = normPath.substringAfterLast('/')
        val stem = stripExtension(base)
        return IndexedServerLora(
            original = path,
            normalizedPath = normPath,
            basenameLower = base,
            stemLower = stem,
            compactStem = compactFromStem(stem),
            tokens = splitTokens(stem),
        )
    }

    private fun normalizePath(raw: String): String =
        raw.trim().replace('\\', '/').trimStart('/').lowercase()

    private fun stemLowerOf(raw: String): String =
        stripExtension(normalizePath(raw).substringAfterLast('/'))

    private fun compactStemOf(raw: String): String =
        compactFromStem(stemLowerOf(raw))

    private fun tokensOf(raw: String): Set<String> =
        splitTokens(stemLowerOf(raw))

    private fun stripExtension(basenameLower: String): String {
        for (ext in modelExtensions) {
            if (basenameLower.endsWith(ext) && basenameLower.length > ext.length) {
                return basenameLower.substring(0, basenameLower.length - ext.length)
            }
        }
        return basenameLower
    }

    private fun compactFromStem(stemLower: String): String =
        stemLower.replace(Regex("""[^a-z0-9\u4e00-\u9fff]"""), "")

    private fun splitTokens(stemLower: String): Set<String> =
        stemLower.split(Regex("""[^a-z0-9\u4e00-\u9fff]+"""))
            .filter { it.isNotEmpty() }
            .toSet()
}
