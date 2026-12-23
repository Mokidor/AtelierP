package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.PromptResource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull

/**
 * Extracts and deterministically deduplicates base models, LoRAs, VAEs, ControlNets,
 * and other AI model resources from ALL 7 known metadata sources:
 * 1. `meta["civitaiResources"]` (including entries with only `modelVersionId` + `weight`)
 * 2. `meta["additionalResources"]` (ComfyUI uploader format)
 * 3. `meta["Lora_N Model name"]`, `meta["Lora_N Strength model"]`, `meta["Lora_N Model hash"]`
 * 4. `meta["resources"]` and `meta["unmatchedResources"]`
 * 5. `meta["hashes"]` (`lora:*` and `model` / `vae` / `embed:*` keys)
 * 6. `meta["comfy"]` / `workflowApiJson` nodes (`LoraLoader`, `LoraLoaderModelOnly`,
 *    `Power Lora Loader (rgthree)`, `UNETLoader`, `CheckpointLoaderSimple`, `VAELoader`, etc.)
 * 7. Positive prompt inline `<lora:name:weight>` and `<lyco:name:weight>` tags
 */
object MetaResourceExtractor {

    private val loraIndexNameRegex = Regex("""^lora_(\d+)\s+model\s+name$""", RegexOption.IGNORE_CASE)
    private val loraIndexStrengthRegex = Regex("""^lora_(\d+)\s+strength\s+model$""", RegexOption.IGNORE_CASE)
    private val loraIndexHashRegex = Regex("""^lora_(\d+)\s+model\s+hash$""", RegexOption.IGNORE_CASE)
    private val powerLoraKeyRegex = Regex("""^lora_(\d+)$""", RegexOption.IGNORE_CASE)
    private val inlineLoraRegex = Regex(
        pattern = """<(?:lora|lyco):([^:>]+)(?::(-?\d+(?:\.\d+)?))?(?::(-?\d+(?:\.\d+)?))?>""",
        option = RegexOption.IGNORE_CASE,
    )
    private val placeholderNameRegex = Regex("""^[A-Za-z]+\s+#\d+$""")

    private val modelExtensions = listOf(
        ".safetensors",
        ".ckpt",
        ".pt",
        ".pth",
        ".bin",
        ".gguf",
        ".onnx",
    )

    private val loraTypes = setOf("lora", "locon", "dora", "lycoris", "loha", "lokr")

    fun extractAll(
        meta: JsonObject,
        extractedWorkflow: ExtractedComfyWorkflow? = null,
        rawPositivePrompt: String? = null,
    ): List<PromptResource> {
        val candidates = mutableListOf<PromptResource>()

        // Source 1: civitaiResources
        extractFromResourceArray(meta["civitaiResources"] as? JsonArray, defaultType = "", target = candidates)

        // Source 2: additionalResources
        extractFromAdditionalResources(meta["additionalResources"] as? JsonArray, target = candidates)

        // Source 3: Lora_N Model name / Strength model / Model hash
        extractFromSaveImageWithMetaDataKeys(meta, target = candidates)

        // Source 4: resources & unmatchedResources
        extractFromResourceArray(meta["resources"] as? JsonArray, defaultType = "", target = candidates)
        extractFromResourceArray(meta["unmatchedResources"] as? JsonArray, defaultType = "", target = candidates)

        // Source 5: hashes
        extractFromHashesObject(meta, target = candidates)

        // Source 6: comfy / workflowApiJson nodes
        val apiGraph = extractedWorkflow?.apiGraphObject
            ?: ComfyMetaExtractor.extractFromMeta(meta).apiGraphObject
        if (apiGraph != null) {
            candidates.addAll(extractFromComfyApiGraph(apiGraph))
        }

        // Source 7: positive prompt inline <lora:name:weight> / <lyco:name:weight>
        val promptText = rawPositivePrompt ?: meta.stringField("prompt")
        if (promptText.isNotBlank()) {
            candidates.addAll(extractFromInlinePromptTags(promptText))
        }

        return mergeResources(candidates)
    }

    /**
     * Source 6 standalone extractor for ComfyUI API prompt graphs (e.g. PNG `prompt` chunks).
     */
    fun extractFromComfyApiGraph(apiGraph: JsonObject): List<PromptResource> {
        val candidates = mutableListOf<PromptResource>()
        val sortedEntries = apiGraph.entries.sortedWith(
            compareBy<Map.Entry<String, kotlinx.serialization.json.JsonElement>>(
                { it.key.toLongOrNull() ?: Long.MAX_VALUE },
                { it.key },
            ),
        )

        for ((_, elem) in sortedEntries) {
            val node = elem as? JsonObject ?: continue
            val classType = node.stringField("class_type")
            val inputs = node["inputs"] as? JsonObject ?: continue

            when (classType) {
                "LoraLoader", "LoraLoaderModelOnly" -> {
                    val rawFile = inputs.stringField("lora_name")
                    if (isValidModelName(rawFile)) {
                        val weight = inputs.floatField("strength_model") ?: 1.0f
                        candidates.add(
                            buildResource(
                                rawName = rawFile,
                                rawFileName = rawFile,
                                rawType = "LORA",
                                weight = weight,
                            ),
                        )
                    }
                }
                "UNETLoader", "DiffusionModelLoader", "UnetLoaderGGUF" -> {
                    val rawFile = inputs.stringField("unet_name")
                    if (isValidModelName(rawFile)) {
                        candidates.add(
                            buildResource(
                                rawName = rawFile,
                                rawFileName = rawFile,
                                rawType = "DiffusionModel",
                            ),
                        )
                    }
                }
                "CheckpointLoaderSimple", "CheckpointLoader", "CheckpointLoaderNF4" -> {
                    val rawFile = inputs.stringField("ckpt_name")
                    if (isValidModelName(rawFile)) {
                        candidates.add(
                            buildResource(
                                rawName = rawFile,
                                rawFileName = rawFile,
                                rawType = "Checkpoint",
                            ),
                        )
                    }
                }
                "VAELoader" -> {
                    val rawFile = inputs.stringField("vae_name")
                    if (isValidModelName(rawFile)) {
                        candidates.add(
                            buildResource(
                                rawName = rawFile,
                                rawFileName = rawFile,
                                rawType = "VAE",
                            ),
                        )
                    }
                }
                "ControlNetLoader" -> {
                    val rawFile = inputs.stringField("control_net_name")
                    if (isValidModelName(rawFile)) {
                        candidates.add(
                            buildResource(
                                rawName = rawFile,
                                rawFileName = rawFile,
                                rawType = "ControlNet",
                            ),
                        )
                    }
                }
                "UpscaleModelLoader" -> {
                    val rawFile = inputs.stringField("model_name")
                    if (isValidModelName(rawFile)) {
                        candidates.add(
                            buildResource(
                                rawName = rawFile,
                                rawFileName = rawFile,
                                rawType = "Upscaler",
                            ),
                        )
                    }
                }
                else -> {
                    if (classType.contains("Power Lora Loader", ignoreCase = true) ||
                        (classType.contains("Lora", ignoreCase = true) && inputs.keys.any { powerLoraKeyRegex.matches(it) })
                    ) {
                        extractPowerLoraNode(inputs, candidates)
                    }
                }
            }
        }

        return mergeResources(candidates)
    }

    /**
     * Source 7 standalone extractor for `<lora:name:weight>` and `<lyco:name:weight>` prompt tags.
     */
    fun extractFromInlinePromptTags(promptText: String): List<PromptResource> {
        if (promptText.isBlank()) return emptyList()
        val result = mutableListOf<PromptResource>()
        for (match in inlineLoraRegex.findAll(promptText)) {
            val rawName = match.groupValues[1].trim()
            if (!isValidModelName(rawName)) continue
            val weight = match.groupValues[2].toFloatOrNull() ?: 1.0f
            result.add(
                buildResource(
                    rawName = rawName,
                    rawFileName = if (hasModelExtension(rawName)) rawName else "",
                    rawType = "LORA",
                    weight = weight,
                ),
            )
        }
        return result
    }

    fun isLoraType(type: String): Boolean =
        type.trim().lowercase().replace(Regex("[^a-z0-9]"), "") in loraTypes

    fun normalizeResourceType(rawType: String, defaultType: String = ""): String {
        val cleaned = rawType.trim().lowercase().replace(Regex("[^a-z0-9]"), "")
        return when (cleaned) {
            "" -> defaultType
            "lora", "locon", "dora", "lycoris", "loha", "lokr" -> "LORA"
            "checkpoint", "checkpoints", "ckpt", "model" -> "Checkpoint"
            "diffusionmodel", "diffusionmodels", "diffusion", "unet", "dit" -> "DiffusionModel"
            "vae", "vaes" -> "VAE"
            "controlnet", "controlnets", "t2iadapter" -> "ControlNet"
            "embed", "embedding", "embeddings", "textualinversion", "ti" -> "TextualInversion"
            "upscaler", "upscalers", "upscale", "esrgan" -> "Upscaler"
            "textencoder", "clip" -> "TextEncoder"
            else -> rawType.trim()
        }
    }

    /**
     * Deterministically merges and deduplicates resource candidates by `modelVersionId`,
     * `hash` (exact or >=10-char AutoV2/SHA256 prefix), or normalized filename/stem.
     */
    fun mergeResources(candidates: List<PromptResource>): List<PromptResource> {
        val merged = mutableListOf<PromptResource>()
        for (incoming in candidates) {
            val normalizedIncoming = ensureSuggestedSubdir(incoming)
            if (normalizedIncoming.name.isBlank() &&
                normalizedIncoming.fileName.isBlank() &&
                normalizedIncoming.modelVersionId.isNullOrBlank() &&
                normalizedIncoming.hash.isNullOrBlank()
            ) {
                continue
            }

            val existingIdx = merged.indexOfFirst { isSameResource(it, normalizedIncoming) }
            if (existingIdx >= 0) {
                merged[existingIdx] = combineResources(merged[existingIdx], normalizedIncoming)
            } else {
                merged.add(normalizedIncoming)
            }
        }
        return merged
    }

    private fun extractFromResourceArray(
        array: JsonArray?,
        defaultType: String,
        target: MutableList<PromptResource>,
    ) {
        if (array == null) return
        for (elem in array) {
            val obj = elem as? JsonObject ?: continue
            val type = normalizeResourceType(obj.stringField("type"), defaultType = defaultType)
            val modelVersionId = obj.rawPrimitiveField("modelVersionId")
                .ifBlank { obj.rawPrimitiveField("versionId") }
                .takeIf { it.isNotBlank() }
            val rawName = obj.stringField("modelName")
                .ifBlank { obj.stringField("name") }
                .ifBlank { obj.stringField("modelVersionName") }
            val rawFileName = obj.stringField("fileName")
                .ifBlank { obj.stringField("filename") }
                .ifBlank { if (hasModelExtension(rawName)) rawName else "" }
            val weight = obj.floatField("weight")
                ?: obj.floatField("strength")
                ?: obj.floatField("strengthModel")
            val hash = obj.stringField("hash").takeIf { it.isNotBlank() }
            val downloadUrl = obj.stringField("downloadUrl").takeIf { it.isNotBlank() }

            if (rawName.isBlank() && rawFileName.isBlank() && modelVersionId.isNullOrBlank() && hash.isNullOrBlank()) {
                continue
            }

            val displayName = when {
                rawName.isNotBlank() -> cleanDisplayName(rawName)
                rawFileName.isNotBlank() -> cleanDisplayName(rawFileName)
                !modelVersionId.isNullOrBlank() -> "${type.ifBlank { "Resource" }} #$modelVersionId"
                else -> "${type.ifBlank { "Resource" }} #${hash!!.take(10)}"
            }

            target.add(
                PromptResource(
                    name = displayName,
                    fileName = rawFileName,
                    type = type,
                    weight = weight,
                    modelVersionId = modelVersionId,
                    hash = hash,
                    downloadUrl = downloadUrl,
                    suggestedSubdir = type.takeIf { it.isNotBlank() }?.let(ModelDirMapper::defaultDirForModelType),
                ),
            )
        }
    }

    private fun extractFromAdditionalResources(
        array: JsonArray?,
        target: MutableList<PromptResource>,
    ) {
        if (array == null) return
        for (elem in array) {
            val obj = elem as? JsonObject ?: continue
            val type = normalizeResourceType(obj.stringField("type"), defaultType = "LORA")
            val rawName = obj.stringField("name")
                .ifBlank { obj.stringField("modelName") }
                .ifBlank { obj.stringField("fileName") }
            val rawFileName = obj.stringField("fileName")
                .ifBlank { obj.stringField("filename") }
                .ifBlank { if (hasModelExtension(rawName)) rawName else "" }
            val weight = obj.floatField("strength")
                ?: obj.floatField("strengthModel")
                ?: obj.floatField("strength_model")
                ?: obj.floatField("weight")
            val hash = obj.stringField("hash").takeIf { it.isNotBlank() }
            val modelVersionId = obj.rawPrimitiveField("modelVersionId").takeIf { it.isNotBlank() }

            if (rawName.isBlank() && rawFileName.isBlank() && modelVersionId.isNullOrBlank()) continue
            target.add(
                PromptResource(
                    name = cleanDisplayName(rawName.ifBlank { rawFileName }),
                    fileName = rawFileName,
                    type = type,
                    weight = weight,
                    modelVersionId = modelVersionId,
                    hash = hash,
                    suggestedSubdir = ModelDirMapper.defaultDirForModelType(type),
                ),
            )
        }
    }

    private fun extractFromSaveImageWithMetaDataKeys(
        meta: JsonObject,
        target: MutableList<PromptResource>,
    ) {
        val namesByIdx = LinkedHashMap<Int, String>()
        val strengthsByIdx = LinkedHashMap<Int, Float>()
        val hashesByIdx = LinkedHashMap<Int, String>()

        for ((key, value) in meta) {
            val trimmedKey = key.trim()
            loraIndexNameRegex.matchEntire(trimmedKey)?.let { m ->
                val idx = m.groupValues[1].toIntOrNull() ?: return@let
                val name = (value as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (isValidModelName(name)) namesByIdx[idx] = name
                return@let
            }
            loraIndexStrengthRegex.matchEntire(trimmedKey)?.let { m ->
                val idx = m.groupValues[1].toIntOrNull() ?: return@let
                val weight = (value as? JsonPrimitive)?.floatOrNull
                    ?: (value as? JsonPrimitive)?.contentOrNull?.trim()?.toFloatOrNull()
                if (weight != null) strengthsByIdx[idx] = weight
                return@let
            }
            loraIndexHashRegex.matchEntire(trimmedKey)?.let { m ->
                val idx = m.groupValues[1].toIntOrNull() ?: return@let
                val hash = (value as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (hash.isNotBlank()) hashesByIdx[idx] = hash
                return@let
            }
        }

        val allIndices = (namesByIdx.keys + strengthsByIdx.keys + hashesByIdx.keys).sorted()
        for (idx in allIndices) {
            val rawName = namesByIdx[idx].orEmpty()
            val hash = hashesByIdx[idx]
            val weight = strengthsByIdx[idx]
            if (rawName.isBlank() && hash.isNullOrBlank()) continue
            target.add(
                PromptResource(
                    name = if (rawName.isNotBlank()) cleanDisplayName(rawName) else "LORA #${hash!!.take(10)}",
                    fileName = if (hasModelExtension(rawName)) rawName else rawName,
                    type = "LORA",
                    weight = weight,
                    hash = hash,
                    suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
                ),
            )
        }
    }

    private fun extractFromHashesObject(
        meta: JsonObject,
        target: MutableList<PromptResource>,
    ) {
        val hashesObj = meta["hashes"] as? JsonObject ?: return
        val metaModelName = meta.stringField("Model").ifBlank { meta.stringField("model") }

        for ((rawKey, value) in hashesObj) {
            val hash = (value as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (hash.isBlank()) continue
            val key = rawKey.trim()

            when {
                key.startsWith("lora:", ignoreCase = true) -> {
                    val loraName = key.substring(5).trim()
                    if (isValidModelName(loraName)) {
                        target.add(
                            PromptResource(
                                name = cleanDisplayName(loraName),
                                fileName = if (hasModelExtension(loraName)) loraName else "",
                                type = "LORA",
                                hash = hash,
                                suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
                            ),
                        )
                    }
                }
                key.equals("model", ignoreCase = true) -> {
                    val displayName = if (metaModelName.isNotBlank()) cleanDisplayName(metaModelName) else "Checkpoint"
                    target.add(
                        PromptResource(
                            name = displayName,
                            fileName = if (hasModelExtension(metaModelName)) metaModelName else "",
                            type = "Checkpoint",
                            hash = hash,
                            suggestedSubdir = ModelDirMapper.defaultDirForModelType("Checkpoint"),
                        ),
                    )
                }
                key.startsWith("vae:", ignoreCase = true) || key.equals("vae", ignoreCase = true) -> {
                    val vaeName = if (key.contains(':')) {
                        key.substringAfter(':').trim()
                    } else {
                        meta.stringField("VAE").ifBlank { meta.stringField("vae") }.ifBlank { "VAE" }
                    }
                    target.add(
                        PromptResource(
                            name = cleanDisplayName(vaeName),
                            fileName = if (hasModelExtension(vaeName)) vaeName else "",
                            type = "VAE",
                            hash = hash,
                            suggestedSubdir = ModelDirMapper.defaultDirForModelType("VAE"),
                        ),
                    )
                }
                key.startsWith("embed:", ignoreCase = true) -> {
                    val embedName = key.substringAfter(':').trim()
                    if (embedName.isNotBlank()) {
                        target.add(
                            PromptResource(
                                name = cleanDisplayName(embedName),
                                fileName = if (hasModelExtension(embedName)) embedName else "",
                                type = "TextualInversion",
                                hash = hash,
                                suggestedSubdir = ModelDirMapper.defaultDirForModelType("TextualInversion"),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun extractPowerLoraNode(
        inputs: JsonObject,
        target: MutableList<PromptResource>,
    ) {
        val entries = inputs.entries
            .mapNotNull { (key, value) ->
                val idx = powerLoraKeyRegex.matchEntire(key)?.groupValues?.get(1)?.toIntOrNull()
                    ?: return@mapNotNull null
                val obj = value as? JsonObject ?: return@mapNotNull null
                idx to obj
            }
            .sortedBy { it.first }

        for ((_, obj) in entries) {
            val enabled = (obj["on"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: true
            if (!enabled) continue
            val loraFile = obj.stringField("lora")
            if (!isValidModelName(loraFile)) continue
            val weight = obj.floatField("strength") ?: 1.0f
            target.add(
                buildResource(
                    rawName = loraFile,
                    rawFileName = loraFile,
                    rawType = "LORA",
                    weight = weight,
                ),
            )
        }
    }

    private fun buildResource(
        rawName: String,
        rawFileName: String,
        rawType: String,
        weight: Float? = null,
    ): PromptResource {
        val type = normalizeResourceType(rawType)
        return PromptResource(
            name = cleanDisplayName(rawName),
            fileName = rawFileName.trim(),
            type = type,
            weight = weight,
            suggestedSubdir = type.takeIf { it.isNotBlank() }?.let(ModelDirMapper::defaultDirForModelType),
        )
    }

    private fun ensureSuggestedSubdir(resource: PromptResource): PromptResource {
        val normalizedType = normalizeResourceType(resource.type)
        val subdir = resource.suggestedSubdir?.takeIf { it.isNotBlank() }
            ?: normalizedType.takeIf { it.isNotBlank() }?.let(ModelDirMapper::defaultDirForModelType)
        return resource.copy(type = normalizedType, suggestedSubdir = subdir)
    }

    private fun isSameResource(a: PromptResource, b: PromptResource): Boolean {
        val idA = a.modelVersionId?.trim().orEmpty()
        val idB = b.modelVersionId?.trim().orEmpty()
        if (idA.isNotEmpty() && idB.isNotEmpty() && idA.equals(idB, ignoreCase = true)) {
            return true
        }

        val hashA = a.hash?.trim().orEmpty()
        val hashB = b.hash?.trim().orEmpty()
        if (hashA.isNotEmpty() && hashB.isNotEmpty() && hashesMatch(hashA, hashB)) {
            return typesCompatible(a.type, b.type, allowBaseModelCrossMatch = true)
        }

        if (!typesCompatible(a.type, b.type, allowBaseModelCrossMatch = false)) {
            return false
        }

        val keysA = candidateIdentityKeys(a)
        val keysB = candidateIdentityKeys(b)
        return keysA.isNotEmpty() && keysB.isNotEmpty() && keysA.any { it in keysB }
    }

    private fun combineResources(existing: PromptResource, incoming: PromptResource): PromptResource {
        val mergedType = when {
            existing.type == "DiffusionModel" || incoming.type == "DiffusionModel" -> "DiffusionModel"
            existing.type.isNotBlank() -> existing.type
            else -> incoming.type
        }
        val mergedName = chooseBetterName(existing.name, incoming.name)
        val mergedFileName = chooseBetterFileName(existing.fileName, incoming.fileName)
        val mergedWeight = existing.weight ?: incoming.weight
        val mergedVersionId = existing.modelVersionId?.takeIf { it.isNotBlank() }
            ?: incoming.modelVersionId?.takeIf { it.isNotBlank() }
        val mergedHash = chooseBetterHash(existing.hash, incoming.hash)
        val mergedDownloadUrl = existing.downloadUrl?.takeIf { it.isNotBlank() }
            ?: incoming.downloadUrl?.takeIf { it.isNotBlank() }
        val mergedSubdir = mergedType.takeIf { it.isNotBlank() }?.let(ModelDirMapper::defaultDirForModelType)
            ?: existing.suggestedSubdir
            ?: incoming.suggestedSubdir

        return PromptResource(
            name = mergedName,
            fileName = mergedFileName,
            type = mergedType,
            weight = mergedWeight,
            modelVersionId = mergedVersionId,
            hash = mergedHash,
            downloadUrl = mergedDownloadUrl,
            suggestedSubdir = mergedSubdir,
        )
    }

    private fun chooseBetterName(existing: String, incoming: String): String {
        val eTrim = existing.trim()
        val iTrim = incoming.trim()
        if (eTrim.isEmpty()) return iTrim
        if (iTrim.isEmpty()) return eTrim
        val eGeneric = isGenericOrPlaceholderName(eTrim)
        val iGeneric = isGenericOrPlaceholderName(iTrim)
        if (eGeneric && !iGeneric) return iTrim
        if (!eGeneric && iGeneric) return eTrim
        return eTrim
    }

    private fun chooseBetterFileName(existing: String, incoming: String): String {
        val eTrim = existing.trim()
        val iTrim = incoming.trim()
        if (eTrim.isEmpty()) return iTrim
        if (iTrim.isEmpty()) return eTrim
        val eHasExt = hasModelExtension(eTrim)
        val iHasExt = hasModelExtension(iTrim)
        if (!eHasExt && iHasExt) return iTrim
        if (eHasExt && !iHasExt) return eTrim
        return if (iTrim.length > eTrim.length) iTrim else eTrim
    }

    private fun chooseBetterHash(existing: String?, incoming: String?): String? {
        val eTrim = existing?.trim().orEmpty()
        val iTrim = incoming?.trim().orEmpty()
        if (eTrim.isEmpty()) return iTrim.ifEmpty { null }
        if (iTrim.isEmpty()) return eTrim
        return if (iTrim.length > eTrim.length) iTrim else eTrim
    }

    private fun isGenericOrPlaceholderName(name: String): Boolean =
        placeholderNameRegex.matches(name) ||
            name.equals("Checkpoint", ignoreCase = true) ||
            name.equals("Model", ignoreCase = true) ||
            name.equals("VAE", ignoreCase = true)

    private fun typesCompatible(typeA: String, typeB: String, allowBaseModelCrossMatch: Boolean): Boolean {
        if (typeA.isBlank() || typeB.isBlank()) return true
        if (typeA.equals(typeB, ignoreCase = true)) return true
        if (allowBaseModelCrossMatch) {
            val baseTypes = setOf("Checkpoint", "DiffusionModel")
            if (typeA in baseTypes && typeB in baseTypes) return true
        }
        return false
    }

    private fun hashesMatch(hashA: String, hashB: String): Boolean {
        if (hashA.equals(hashB, ignoreCase = true)) return true
        val minLen = minOf(hashA.length, hashB.length)
        return minLen >= 10 &&
            (hashA.startsWith(hashB, ignoreCase = true) || hashB.startsWith(hashA, ignoreCase = true))
    }

    private fun candidateIdentityKeys(resource: PromptResource): Set<String> {
        val keys = LinkedHashSet<String>()
        if (resource.name.isNotBlank() && !isGenericOrPlaceholderName(resource.name)) {
            normalizeStemKey(resource.name).takeIf { it.isNotEmpty() }?.let(keys::add)
        }
        if (resource.fileName.isNotBlank()) {
            normalizeStemKey(resource.fileName).takeIf { it.isNotEmpty() }?.let(keys::add)
        }
        return keys
    }

    internal fun normalizeStemKey(raw: String): String {
        val base = raw.trim().replace('\\', '/').substringAfterLast('/')
        val withoutExt = stripModelExtension(base)
        return withoutExt.lowercase().replace(Regex("""[^a-z0-9\u4e00-\u9fff]"""), "")
    }

    internal fun cleanDisplayName(raw: String): String {
        val base = raw.trim().replace('\\', '/').substringAfterLast('/')
        return stripModelExtension(base).trim()
    }

    internal fun stripModelExtension(name: String): String {
        val lower = name.lowercase()
        for (ext in modelExtensions) {
            if (lower.endsWith(ext) && name.length > ext.length) {
                return name.substring(0, name.length - ext.length)
            }
        }
        return name
    }

    internal fun hasModelExtension(name: String): Boolean {
        val lower = name.trim().lowercase()
        return modelExtensions.any { lower.endsWith(it) }
    }

    private fun isValidModelName(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotEmpty() && !trimmed.equals("none", ignoreCase = true)
    }

    private fun JsonObject.stringField(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.rawPrimitiveField(key: String): String =
        (this[key] as? JsonPrimitive)?.content?.trim().orEmpty()

    private fun JsonObject.floatField(key: String): Float? =
        (this[key] as? JsonPrimitive)?.floatOrNull
            ?: (this[key] as? JsonPrimitive)?.doubleOrNull?.toFloat()
            ?: (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toFloatOrNull()
}
