package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptResource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Parses and formats A1111 / Civitai-style generation parameter text blocks and JSON metadata.
 */
object ParameterTextParser {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val inlineLoraRegex = Regex(
        pattern = """<(?:lora|lyco):([^:>]+)(?::(-?\d+(?:\.\d+)?))?(?::(-?\d+(?:\.\d+)?))?>""",
        option = RegexOption.IGNORE_CASE,
    )

    private val negativeHeaderRegex = Regex(
        pattern = """^Negative\s+prompt\s*:(.*)$""",
        option = RegexOption.IGNORE_CASE,
    )

    private val positiveHeaderRegex = Regex(
        pattern = """^Positive\s+prompt\s*:(.*)$|^Prompt\s*:(.*)$""",
        option = RegexOption.IGNORE_CASE,
    )

    private val sizeRegex = Regex("""(\d+)\s*[xX×]\s*(\d+)""")

    private val knownParamKeys = setOf(
        "steps",
        "sampler",
        "schedule type",
        "scheduler",
        "cfg scale",
        "cfg",
        "seed",
        "size",
        "width",
        "height",
        "model",
        "model hash",
        "checkpoint",
        "base model",
        "lora hashes",
        "loras",
        "clip skip",
        "denoising strength",
        "version",
        "hashes",
        "civitai resources",
        "resources",
        "distilled cfg scale",
        "guidance",
    )

    fun parse(rawText: String, rawFormat: String = "a1111"): ParsedMetadata {
        val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (normalized.isEmpty()) return ParsedMetadata(rawFormat = rawFormat)

        val lines = normalized.split("\n")
        val negIndex = lines.indexOfFirst { negativeHeaderRegex.matches(it.trim()) }
        val paramStartIndex = findParameterBlockStart(lines, if (negIndex >= 0) negIndex + 1 else 0)

        val positiveRaw = buildString {
            val end = when {
                negIndex >= 0 -> negIndex
                paramStartIndex >= 0 -> paramStartIndex
                else -> lines.size
            }
            for (i in 0 until end) {
                var line = lines[i]
                if (i == 0) {
                    val match = positiveHeaderRegex.matchEntire(line.trim())
                    if (match != null) {
                        line = (match.groupValues[1].ifEmpty { match.groupValues[2] }).trimStart()
                    }
                }
                if (isNotEmpty()) append('\n')
                append(line)
            }
        }.trim()

        val negativeRaw = if (negIndex >= 0) {
            val end = if (paramStartIndex > negIndex) paramStartIndex else lines.size
            buildString {
                val firstMatch = negativeHeaderRegex.matchEntire(lines[negIndex].trim())
                val firstRemainder = firstMatch?.groupValues?.get(1)?.trimStart().orEmpty()
                append(firstRemainder)
                for (i in (negIndex + 1) until end) {
                    if (isNotEmpty()) append('\n')
                    append(lines[i])
                }
            }.trim()
        } else {
            ""
        }

        val paramsRaw = if (paramStartIndex >= 0) {
            lines.subList(paramStartIndex, lines.size).joinToString("\n").trim()
        } else {
            ""
        }

        val extractedLoras = LinkedHashMap<String, LoraSpec>()
        val loraHashes = LinkedHashMap<String, String>()
        val cleanPositive = extractInlineLoras(positiveRaw, extractedLoras)
        val kv = if (paramsRaw.isNotEmpty()) splitKeyValuePairs(paramsRaw) else emptyMap()

        val steps = kv["steps"]?.toIntOrNull()
        val sampler = kv["sampler"]?.let(::stripWrappingQuotes).orEmpty()
        val scheduler = (kv["schedule type"] ?: kv["scheduler"])?.let(::stripWrappingQuotes).orEmpty()
        val cfg = (kv["cfg scale"] ?: kv["cfg"])?.toDoubleOrNull()
        val seed = sanitizeSeedString(kv["seed"].orEmpty())
        val baseModel = (kv["model"] ?: kv["checkpoint"] ?: kv["base model"])
            ?.let(::stripWrappingQuotes)
            .orEmpty()
        val modelHash = kv["model hash"]?.let(::stripWrappingQuotes)?.takeIf { it.isNotBlank() }

        var width: Int? = kv["width"]?.toIntOrNull()
        var height: Int? = kv["height"]?.toIntOrNull()
        kv["size"]?.let { sizeStr ->
            val m = sizeRegex.find(sizeStr)
            if (m != null) {
                width = m.groupValues[1].toIntOrNull()
                height = m.groupValues[2].toIntOrNull()
            }
        }

        kv["loras"]?.let { parseExplicitLorasField(it, extractedLoras) }
        kv["lora hashes"]?.let { parseLoraHashesField(it, extractedLoras, loraHashes) }
        (kv["civitai resources"] ?: kv["resources"])?.let { parseResourcesJsonString(it, extractedLoras) }

        val resources = buildResourcesFromTextMetadata(
            baseModel = baseModel,
            modelHash = modelHash,
            loras = extractedLoras.values.toList(),
            loraHashes = loraHashes,
        )

        return ParsedMetadata(
            positivePrompt = cleanPositive,
            negativePrompt = negativeRaw,
            baseModel = baseModel,
            loras = extractedLoras.values.toList(),
            seed = seed,
            steps = steps,
            cfg = cfg,
            sampler = sampler,
            scheduler = scheduler,
            width = width,
            height = height,
            rawFormat = rawFormat,
            resources = resources,
        )
    }

    /**
     * Parses a structured JSON metadata object (e.g. from image discovery APIs),
     * invoking [ComfyMetaExtractor] and [MetaResourceExtractor] (all 7 sources) so the
     * result includes raw ComfyUI workflows, node counts, deduplicated resources, and synced LoRAs.
     */
    fun parseMetaJson(meta: JsonObject, rawFormat: String = "meta_json"): ParsedMetadata {
        val extractedComfy = ComfyMetaExtractor.extractFromMeta(meta)
        val comfyParsed = when {
            extractedComfy.apiGraphObject != null ->
                ComfyPromptGraphParser.parsePromptObject(extractedComfy.apiGraphObject)
            extractedComfy.uiGraphObject != null ->
                ComfyPromptGraphParser.parseWorkflowObject(extractedComfy.uiGraphObject)
            else -> null
        }

        val rawPrompt = meta.stringField("prompt")
        val extractedLoras = LinkedHashMap<String, LoraSpec>()
        val positivePrompt = if (rawPrompt.isNotBlank()) {
            extractInlineLoras(rawPrompt, extractedLoras)
        } else {
            comfyParsed?.positivePrompt.orEmpty()
        }

        val negativePrompt = meta.stringField("negativePrompt")
            .ifBlank { meta.stringField("negative_prompt") }
            .ifBlank { comfyParsed?.negativePrompt.orEmpty() }

        val seed = sanitizeSeedString(
            meta.rawPrimitiveField("seed")
                .ifBlank { meta.rawPrimitiveField("Seed") }
                .ifBlank { comfyParsed?.seed.orEmpty() },
        )

        val steps = meta.intField("steps")
            ?: meta.intField("Steps")
            ?: comfyParsed?.steps

        val cfg = meta.doubleField("cfgScale")
            ?: meta.doubleField("cfg")
            ?: meta.doubleField("CFG scale")
            ?: comfyParsed?.cfg

        val sampler = meta.stringField("sampler")
            .ifBlank { meta.stringField("Sampler") }
            .ifBlank { comfyParsed?.sampler.orEmpty() }

        val scheduler = meta.stringField("scheduler")
            .ifBlank { meta.stringField("Schedule type") }
            .ifBlank { meta.stringField("scheduleType") }
            .ifBlank { comfyParsed?.scheduler.orEmpty() }

        var baseModel = meta.stringField("Model")
            .ifBlank { meta.stringField("model") }
            .ifBlank { comfyParsed?.baseModel.orEmpty() }

        var width: Int? = meta.intField("width") ?: comfyParsed?.width
        var height: Int? = meta.intField("height") ?: comfyParsed?.height
        val sizeText = meta.stringField("Size").ifBlank { meta.stringField("size") }
        if (sizeText.isNotBlank()) {
            sizeRegex.find(sizeText)?.let { m ->
                width = m.groupValues[1].toIntOrNull() ?: width
                height = m.groupValues[2].toIntOrNull() ?: height
            }
        }

        val allResources = MetaResourceExtractor.extractAll(
            meta = meta,
            extractedWorkflow = extractedComfy,
            rawPositivePrompt = rawPrompt.ifBlank { comfyParsed?.positivePrompt.orEmpty() },
        )

        // Sync LoRAs from all 7 extracted resource sources while keeping inline LoRAs first.
        val seenLoraStems = extractedLoras.keys
            .map { MetaResourceExtractor.normalizeStemKey(it) }
            .filter { it.isNotEmpty() }
            .toMutableSet()

        for (resource in allResources) {
            if (!MetaResourceExtractor.isLoraType(resource.type)) continue
            val candidateName = resource.name.ifBlank { resource.fileName }
            if (candidateName.isBlank()) continue
            val stem = MetaResourceExtractor.normalizeStemKey(resource.fileName.ifBlank { candidateName })
            if (stem.isNotEmpty() && !seenLoraStems.add(stem)) continue
            val weight = resource.weight ?: 1.0f
            extractedLoras.putIfAbsent(
                candidateName,
                LoraSpec(name = candidateName, strengthModel = weight, strengthClip = weight),
            )
        }

        if (extractedLoras.isEmpty() && comfyParsed != null) {
            comfyParsed.loras.forEach { extractedLoras.putIfAbsent(it.name, it) }
        }

        if (baseModel.isBlank()) {
            baseModel = allResources
                .firstOrNull { it.type == "DiffusionModel" || it.type == "Checkpoint" }
                ?.let { it.fileName.ifBlank { it.name } }
                .orEmpty()
        }

        return ParsedMetadata(
            positivePrompt = positivePrompt,
            negativePrompt = negativePrompt,
            baseModel = baseModel,
            loras = extractedLoras.values.toList(),
            seed = seed,
            steps = steps,
            cfg = cfg,
            sampler = sampler,
            scheduler = scheduler,
            width = width,
            height = height,
            rawFormat = rawFormat,
            resources = allResources,
            workflowApiJson = extractedComfy.workflowApiJson,
            workflowUiJson = extractedComfy.workflowUiJson,
            workflowNodeCount = extractedComfy.workflowNodeCount,
        )
    }

    /**
     * Formats a [PromptEntry] into a standard copyable A1111-compatible parameter text block.
     */
    fun formatParameterBlock(prompt: PromptEntry): String {
        val sb = StringBuilder()
        sb.append(prompt.positivePrompt.trim())

        if (prompt.negativePrompt.isNotBlank()) {
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append("Negative prompt: ")
            sb.append(prompt.negativePrompt.trim())
        }

        val metaParts = mutableListOf<String>()
        prompt.steps?.let { metaParts.add("Steps: $it") }
        if (prompt.sampler.isNotBlank()) metaParts.add("Sampler: ${prompt.sampler.trim()}")
        if (prompt.scheduler.isNotBlank()) metaParts.add("Schedule type: ${prompt.scheduler.trim()}")
        prompt.cfg?.let { metaParts.add("CFG scale: ${formatCleanDouble(it)}") }
        if (prompt.seed.isNotBlank()) metaParts.add("Seed: ${prompt.seed.trim()}")
        if (prompt.width != null && prompt.height != null) {
            metaParts.add("Size: ${prompt.width}x${prompt.height}")
        }
        if (prompt.baseModel.isNotBlank()) metaParts.add("Model: ${prompt.baseModel.trim()}")
        if (prompt.loras.isNotEmpty()) {
            val formattedLoras = prompt.loras.joinToString(", ") { lora ->
                val modelStr = formatCleanFloat(lora.strengthModel)
                if (lora.strengthClip == lora.strengthModel) {
                    "${lora.name}:$modelStr"
                } else {
                    "${lora.name}:$modelStr:${formatCleanFloat(lora.strengthClip)}"
                }
            }
            metaParts.add("Loras: \"$formattedLoras\"")
        }

        if (metaParts.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(metaParts.joinToString(", "))
        }

        return sb.toString()
    }

    private fun buildResourcesFromTextMetadata(
        baseModel: String,
        modelHash: String?,
        loras: List<LoraSpec>,
        loraHashes: Map<String, String>,
    ): List<PromptResource> {
        val list = mutableListOf<PromptResource>()
        if (baseModel.isNotBlank()) {
            list.add(
                PromptResource(
                    name = MetaResourceExtractor.cleanDisplayName(baseModel),
                    fileName = if (MetaResourceExtractor.hasModelExtension(baseModel)) baseModel else "",
                    type = "Checkpoint",
                    hash = modelHash,
                    suggestedSubdir = ModelDirMapper.defaultDirForModelType("Checkpoint"),
                ),
            )
        }
        for (lora in loras) {
            val hash = loraHashes[lora.name]
                ?: loraHashes.entries.firstOrNull {
                    MetaResourceExtractor.normalizeStemKey(it.key) == MetaResourceExtractor.normalizeStemKey(lora.name)
                }?.value
            list.add(
                PromptResource(
                    name = MetaResourceExtractor.cleanDisplayName(lora.name),
                    fileName = if (MetaResourceExtractor.hasModelExtension(lora.name)) lora.name else "",
                    type = "LORA",
                    weight = lora.strengthModel,
                    hash = hash,
                    suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
                ),
            )
        }
        return MetaResourceExtractor.mergeResources(list)
    }

    private fun findParameterBlockStart(lines: List<String>, searchFrom: Int): Int {
        for (i in searchFrom until lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) continue
            val colonIdx = trimmed.indexOf(':')
            if (colonIdx <= 0) continue
            val firstKey = trimmed.substring(0, colonIdx).trim().lowercase()
            if (firstKey == "steps") return i
            if (firstKey in knownParamKeys) {
                val remainder = lines.subList(i, lines.size).joinToString("\n")
                val pairs = splitKeyValuePairs(remainder)
                val matchedKnown = pairs.keys.count { it in knownParamKeys }
                if (matchedKnown >= 2) return i
            }
        }
        return -1
    }

    private fun extractInlineLoras(
        rawPrompt: String,
        target: MutableMap<String, LoraSpec>,
    ): String {
        val matches = inlineLoraRegex.findAll(rawPrompt).toList()
        if (matches.isEmpty()) return rawPrompt.trim()

        for (match in matches) {
            val name = match.groupValues[1].trim()
            if (name.isEmpty()) continue
            val modelWeight = match.groupValues[2].toFloatOrNull() ?: 1.0f
            val clipWeight = match.groupValues[3].toFloatOrNull() ?: modelWeight
            target[name] = LoraSpec(
                name = name,
                strengthModel = modelWeight,
                strengthClip = clipWeight,
            )
        }

        val stripped = inlineLoraRegex.replace(rawPrompt, "")
        return stripped
            .split("\n")
            .joinToString("\n") { line ->
                line.replace(Regex("""\s*,\s*,\s*"""), ", ")
                    .replace(Regex("""^[,\s]+"""), "")
                    .replace(Regex("""[,\s]+$"""), "")
                    .replace(Regex("""[ \t]{2,}"""), " ")
                    .trim()
            }
            .trim()
    }

    private fun splitKeyValuePairs(paramText: String): Map<String, String> {
        val segments = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var braceDepth = 0
        var bracketDepth = 0
        var escaped = false

        for (ch in paramText) {
            if (escaped) {
                current.append(ch)
                escaped = false
                continue
            }
            if (ch == '\\' && inQuotes) {
                current.append(ch)
                escaped = true
                continue
            }
            when (ch) {
                '"' -> {
                    inQuotes = !inQuotes
                    current.append(ch)
                }
                '{' -> {
                    if (!inQuotes) braceDepth++
                    current.append(ch)
                }
                '}' -> {
                    if (!inQuotes && braceDepth > 0) braceDepth--
                    current.append(ch)
                }
                '[' -> {
                    if (!inQuotes) bracketDepth++
                    current.append(ch)
                }
                ']' -> {
                    if (!inQuotes && bracketDepth > 0) bracketDepth--
                    current.append(ch)
                }
                ',', '\n' -> {
                    if (!inQuotes && braceDepth == 0 && bracketDepth == 0) {
                        val token = current.toString().trim()
                        if (token.isNotEmpty()) segments.add(token)
                        current.clear()
                    } else {
                        current.append(ch)
                    }
                }
                else -> current.append(ch)
            }
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty()) segments.add(tail)

        val result = LinkedHashMap<String, String>()
        var lastKey: String? = null
        for (segment in segments) {
            val colonIdx = segment.indexOf(':')
            if (colonIdx > 0) {
                val rawKey = segment.substring(0, colonIdx).trim().lowercase()
                val rawVal = segment.substring(colonIdx + 1).trim()
                if (rawKey.isNotEmpty() && rawKey.length <= 40 && !rawKey.contains('"')) {
                    result[rawKey] = rawVal
                    lastKey = rawKey
                    continue
                }
            }
            if (lastKey != null) {
                result[lastKey] = "${result[lastKey]}, $segment"
            }
        }
        return result
    }

    private fun parseExplicitLorasField(raw: String, target: MutableMap<String, LoraSpec>) {
        val unquoted = stripWrappingQuotes(raw)
        if (unquoted.isBlank()) return
        for (entry in unquoted.split(",")) {
            val trimmed = entry.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(":")
            val name = parts[0].trim()
            if (name.isEmpty()) continue
            val modelStrength = parts.getOrNull(1)?.trim()?.toFloatOrNull() ?: 1.0f
            val clipStrength = parts.getOrNull(2)?.trim()?.toFloatOrNull() ?: modelStrength
            target[name] = LoraSpec(
                name = name,
                strengthModel = modelStrength,
                strengthClip = clipStrength,
            )
        }
    }

    private fun parseLoraHashesField(
        raw: String,
        target: MutableMap<String, LoraSpec>,
        hashesTarget: MutableMap<String, String>,
    ) {
        val unquoted = stripWrappingQuotes(raw)
        if (unquoted.isBlank()) return
        for (entry in unquoted.split(",")) {
            val trimmed = entry.trim()
            val colonIdx = trimmed.indexOf(':')
            val name = if (colonIdx > 0) trimmed.substring(0, colonIdx).trim() else trimmed
            val hash = if (colonIdx > 0) trimmed.substring(colonIdx + 1).trim() else ""
            if (name.isNotEmpty()) {
                if (hash.isNotEmpty()) hashesTarget[name] = hash
                if (!target.containsKey(name)) {
                    target[name] = LoraSpec(name = name, strengthModel = 1.0f, strengthClip = 1.0f)
                }
            }
        }
    }

    private fun parseResourcesJsonString(raw: String, target: MutableMap<String, LoraSpec>) {
        val parsed = runCatching { lenientJson.parseToJsonElement(raw.trim()) }.getOrNull()
        val array = parsed as? JsonArray ?: return
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val type = obj.stringField("type").lowercase()
            if (type !in setOf("lora", "locon", "dora", "lycoris")) continue
            val name = obj.stringField("modelName")
                .ifBlank { obj.stringField("name") }
                .ifBlank { obj.stringField("modelVersionName") }
            if (name.isBlank()) continue
            val weight = obj.doubleField("weight")?.toFloat() ?: 1.0f
            target.putIfAbsent(name, LoraSpec(name = name, strengthModel = weight, strengthClip = weight))
        }
    }

    private fun stripWrappingQuotes(value: String): String {
        val trimmed = value.trim()
        return if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
            trimmed.substring(1, trimmed.length - 1).trim()
        } else {
            trimmed
        }
    }

    private fun sanitizeSeedString(raw: String): String {
        val cleaned = stripWrappingQuotes(raw).trim()
        if (cleaned.isEmpty()) return ""
        return if (cleaned.matches(Regex("""^-?\d+$"""))) cleaned else cleaned
    }

    private fun formatCleanDouble(value: Double): String {
        val asLong = value.toLong()
        return if (value == asLong.toDouble()) "$asLong.0" else value.toString()
    }

    private fun formatCleanFloat(value: Float): String {
        val asInt = value.toInt()
        return if (value == asInt.toFloat()) "$asInt.0" else value.toString()
    }

    private fun JsonObject.stringField(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.rawPrimitiveField(key: String): String =
        (this[key] as? JsonPrimitive)?.content?.trim().orEmpty()

    private fun JsonObject.intField(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull
            ?: (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull()

    private fun JsonObject.doubleField(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull
            ?: (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toDoubleOrNull()
}
