package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.PromptResource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull

/**
 * Full-coverage ComfyUI workflow dependency extractor covering BOTH API prompt graphs
 * (`workflowApiJson`) and UI workflow graphs (`workflowUiJson`, including embedded
 * `nodes[].properties.models` Tier-1 URLs and `widgets_values` scans) across all 8 ComfyUI
 * model categories:
 * - `checkpoints`
 * - `diffusion_models`
 * - `text_encoders`
 * - `vae`
 * - `loras`
 * - `controlnet`
 * - `upscale_models`
 * - `clip_vision`
 */
object WorkflowDependencyExtractor {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val powerLoraKeyRegex = Regex("""^lora_(\d+)$""", RegexOption.IGNORE_CASE)
    private val indexedLoraNameKeyRegex = Regex("""^lora_name_(\d+)$""", RegexOption.IGNORE_CASE)

    private val workflowModelExtensions = listOf(
        ".safetensors",
        ".ckpt",
        ".gguf",
        ".pt",
        ".pth",
        ".bin",
    )

    private val clipInputKeys = listOf(
        "clip_name",
        "clip_name1",
        "clip_name2",
        "clip_name3",
        "clip_name4",
        "t5_name",
        "text_encoder",
        "text_encoder_name",
        "text_encoder1",
        "text_encoder2",
    )

    private val universalClipInputKeys = listOf(
        "clip_name1",
        "clip_name2",
        "clip_name3",
        "clip_name4",
        "t5_name",
        "text_encoder",
        "text_encoder_name",
    )

    private val ignoredModelValues = setOf(
        "",
        "none",
        "null",
        "undefined",
        "disabled",
        "baked vae",
        "baked_vae",
        "default",
    )

    /**
     * Extracts and merges all workflow dependencies from raw [workflowApiJson] and/or
     * [workflowUiJson], sanitizing non-standard JS literals (`undefined`, `NaN`, `Infinity`)
     * via [JsonSanitizer] before parsing.
     */
    fun extract(
        workflowApiJson: String? = null,
        workflowUiJson: String? = null,
    ): List<PromptResource> {
        var apiObj: JsonObject? = null
        var uiObj: JsonObject? = null

        if (!workflowApiJson.isNullOrBlank()) {
            val parsed = parseSanitizedJsonObject(workflowApiJson)
            if (parsed != null) {
                val unwrapped = unwrapGraphContainer(parsed)
                apiObj = unwrapped.first
                if (workflowUiJson.isNullOrBlank()) {
                    uiObj = unwrapped.second
                }
            }
        }

        if (!workflowUiJson.isNullOrBlank()) {
            val parsed = parseSanitizedJsonObject(workflowUiJson)
            if (parsed != null) {
                val unwrapped = unwrapGraphContainer(parsed)
                if (unwrapped.second != null) {
                    uiObj = unwrapped.second
                } else if (apiObj == null && unwrapped.first != null) {
                    apiObj = unwrapped.first
                }
            }
        }

        return extractGraphs(apiObj = apiObj, uiObj = uiObj)
    }

    /**
     * Extracts all workflow dependencies from an already-split [ExtractedComfyWorkflow].
     */
    fun extract(extractedWorkflow: ExtractedComfyWorkflow): List<PromptResource> {
        val apiObj = extractedWorkflow.apiGraphObject
            ?: extractedWorkflow.workflowApiJson?.let(::parseSanitizedJsonObject)?.let { unwrapGraphContainer(it).first }
        val uiObj = extractedWorkflow.uiGraphObject
            ?: extractedWorkflow.workflowUiJson?.let(::parseSanitizedJsonObject)?.let { unwrapGraphContainer(it).second }
        return extractGraphs(apiObj = apiObj, uiObj = uiObj)
    }

    /**
     * Extracts dependencies from a single raw ComfyUI JSON payload (API graph, UI graph,
     * or wrapped `{"prompt": ..., "workflow": ...}` container).
     */
    fun extractFromRawJson(rawJson: String): List<PromptResource> {
        if (rawJson.isBlank()) return emptyList()
        val parsed = parseSanitizedJsonObject(rawJson) ?: return emptyList()
        val (apiObj, uiObj) = unwrapGraphContainer(parsed)
        return extractGraphs(apiObj = apiObj, uiObj = uiObj)
    }

    /**
     * Scans a ComfyUI API prompt graph (`{ nodeId: { class_type, inputs } }`) across all 8
     * dependency categories.
     */
    fun extractFromApiGraph(apiGraph: JsonObject): List<PromptResource> {
        val candidates = mutableListOf<PromptResource>()
        val sortedEntries = apiGraph.entries.sortedWith(
            compareBy<Map.Entry<String, JsonElement>>(
                { it.key.toLongOrNull() ?: Long.MAX_VALUE },
                { it.key },
            ),
        )

        for ((_, elem) in sortedEntries) {
            val node = elem as? JsonObject ?: continue
            val classType = node.strictString("class_type")
            val inputs = node["inputs"] as? JsonObject ?: continue
            extractFromNodeInputs(classType = classType, inputs = inputs, target = candidates)
        }

        return MetaResourceExtractor.mergeResources(candidates)
    }

    /**
     * Scans a ComfyUI UI workflow graph (`{ nodes: [...] }`), extracting BOTH:
     * 1. Embedded `nodes[].properties.models` (`{ name, url, directory }`) with `resolutionTier = 1`
     * 2. Standard Loader nodes' `widgets_values` (and `Power Lora Loader (rgthree)` widget objects)
     */
    fun extractFromUiGraph(uiGraph: JsonObject): List<PromptResource> {
        val candidates = mutableListOf<PromptResource>()
        val allNodes = collectUiNodes(uiGraph)

        for (node in allNodes) {
            val nodeType = node.strictString("type")
            val nodeTypeLower = nodeType.lowercase()

            // 1. Embedded official model metadata: nodes[].properties.models
            val props = node["properties"] as? JsonObject
            val propsModels = props?.get("models") as? JsonArray
            if (propsModels != null) {
                extractFromPropertiesModels(
                    modelsArray = propsModels,
                    enclosingNodeType = nodeType,
                    target = candidates,
                )
            }

            // 2. Loader widgets_values (array or object)
            val widgets = node["widgets_values"] ?: continue
            when (widgets) {
                is JsonArray -> extractFromUiWidgetsArray(
                    nodeType = nodeType,
                    nodeTypeLower = nodeTypeLower,
                    widgets = widgets,
                    target = candidates,
                )
                is JsonObject -> extractFromNodeInputs(
                    classType = nodeType,
                    inputs = widgets,
                    target = candidates,
                )
                else -> Unit
            }
        }

        return MetaResourceExtractor.mergeResources(candidates)
    }

    /**
     * Cross-source deduplication & merge between external metadata resources (e.g., Civitai-like
     * `civitaiResources`, `hashes`, `Lora_N`, inline prompt tags) and workflow-extracted resources.
     *
     * Rules:
     * - Deduplicates by `modelVersionId` -> `hash` -> normalized extension-less stem
     *   (ignoring subdirectory prefix & case).
     * - Workflow `UNETLoader*` (`diffusion_models` / `DiffusionModel`) ALWAYS overrides external
     *   `checkpoint` (`checkpoints`) mislabels.
     * - Preserves Tier-1 embedded `downloadUrl` (`resolutionTier = 1`) from UI `properties.models`.
     */
    fun mergeWithExternalResources(
        externalResources: List<PromptResource>,
        workflowResources: List<PromptResource>,
    ): List<PromptResource> {
        if (externalResources.isEmpty()) return MetaResourceExtractor.mergeResources(workflowResources)
        if (workflowResources.isEmpty()) return MetaResourceExtractor.mergeResources(externalResources)
        return MetaResourceExtractor.mergeResources(externalResources + workflowResources)
    }

    // --- Internal extraction helpers ---

    private fun extractGraphs(apiObj: JsonObject?, uiObj: JsonObject?): List<PromptResource> {
        if (apiObj == null && uiObj == null) return emptyList()
        val apiResources = apiObj?.let(::extractFromApiGraph).orEmpty()
        val uiResources = uiObj?.let(::extractFromUiGraph).orEmpty()
        return MetaResourceExtractor.mergeResources(apiResources + uiResources)
    }

    private fun extractFromNodeInputs(
        classType: String,
        inputs: JsonObject,
        target: MutableList<PromptResource>,
    ) {
        val ctLower = classType.trim().lowercase()
        val consumedKeys = mutableSetOf<String>()

        when {
            isClipVisionNode(ctLower) -> {
                for (key in listOf("clip_name", "clip_vision_name", "vision_model", "model_name")) {
                    inputs.validModelString(key)?.let { file ->
                        consumedKeys.add(key)
                        target.add(buildWorkflowResource(file, "CLIPVision", "clip_vision"))
                    }
                }
            }
            isUpscaleModelNode(ctLower) -> {
                for (key in listOf("model_name", "upscale_model_name")) {
                    inputs.validModelString(key)?.let { file ->
                        consumedKeys.add(key)
                        target.add(buildWorkflowResource(file, "Upscaler", "upscale_models"))
                    }
                }
            }
            isLoraNode(ctLower) -> {
                inputs.validModelString("lora_name")?.let { file ->
                    consumedKeys.add("lora_name")
                    val weight = inputs.floatField("strength_model")
                        ?: inputs.floatField("lora_strength")
                        ?: inputs.floatField("strength")
                        ?: 1.0f
                    target.add(buildWorkflowResource(file, "LORA", "loras", weight = weight))
                }
                extractPowerLoraInputs(inputs, target, consumedKeys)
                extractIndexedLoraInputs(inputs, target, consumedKeys)
            }
            isTextEncoderNode(ctLower) -> {
                for (key in clipInputKeys + "model_name") {
                    inputs.validModelString(key)?.let { file ->
                        consumedKeys.add(key)
                        target.add(buildWorkflowResource(file, "TextEncoder", "text_encoders"))
                    }
                }
            }
            isDiffusionModelNode(ctLower) -> {
                for (key in listOf("unet_name", "diffusion_model", "model_name", "model_path")) {
                    inputs.validModelString(key)?.let { file ->
                        consumedKeys.add(key)
                        target.add(buildWorkflowResource(file, "DiffusionModel", "diffusion_models"))
                    }
                }
            }
            isCheckpointNode(ctLower) -> {
                for (key in listOf("ckpt_name", "checkpoint_name", "model_name")) {
                    inputs.validModelString(key)?.let { file ->
                        consumedKeys.add(key)
                        target.add(buildWorkflowResource(file, "Checkpoint", "checkpoints"))
                    }
                }
            }
            isVaeNode(ctLower) -> {
                for (key in listOf("vae_name", "model_name")) {
                    inputs.validModelString(key)?.let { file ->
                        consumedKeys.add(key)
                        target.add(buildWorkflowResource(file, "VAE", "vae"))
                    }
                }
            }
            isControlNetNode(ctLower) -> {
                for (key in listOf("control_net_name", "controlnet_name", "model_name")) {
                    inputs.validModelString(key)?.let { file ->
                        consumedKeys.add(key)
                        target.add(buildWorkflowResource(file, "ControlNet", "controlnet"))
                    }
                }
            }
        }

        // Universal fallback for custom / combo loader nodes exposing standard unambiguous keys
        if ("ckpt_name" !in consumedKeys) {
            inputs.validModelString("ckpt_name")?.let { file ->
                target.add(buildWorkflowResource(file, "Checkpoint", "checkpoints"))
            }
        }
        if ("unet_name" !in consumedKeys) {
            inputs.validModelString("unet_name")?.let { file ->
                target.add(buildWorkflowResource(file, "DiffusionModel", "diffusion_models"))
            }
        }
        if ("diffusion_model" !in consumedKeys) {
            inputs.validModelString("diffusion_model")?.let { file ->
                target.add(buildWorkflowResource(file, "DiffusionModel", "diffusion_models"))
            }
        }
        if (!isClipVisionNode(ctLower)) {
            for (key in universalClipInputKeys) {
                if (key !in consumedKeys) {
                    inputs.validModelString(key)?.let { file ->
                        target.add(buildWorkflowResource(file, "TextEncoder", "text_encoders"))
                    }
                }
            }
        }
        if ("vae_name" !in consumedKeys) {
            inputs.validModelString("vae_name")?.let { file ->
                target.add(buildWorkflowResource(file, "VAE", "vae"))
            }
        }
        if ("lora_name" !in consumedKeys) {
            inputs.validModelString("lora_name")?.let { file ->
                val weight = inputs.floatField("strength_model")
                    ?: inputs.floatField("lora_strength")
                    ?: inputs.floatField("strength")
                    ?: 1.0f
                target.add(buildWorkflowResource(file, "LORA", "loras", weight = weight))
            }
        }
        if ("control_net_name" !in consumedKeys) {
            inputs.validModelString("control_net_name")?.let { file ->
                target.add(buildWorkflowResource(file, "ControlNet", "controlnet"))
            }
        }
        if (inputs.keys.any { it !in consumedKeys && powerLoraKeyRegex.matches(it) }) {
            extractPowerLoraInputs(inputs, target, consumedKeys)
        }
    }

    private fun extractPowerLoraInputs(
        inputs: JsonObject,
        target: MutableList<PromptResource>,
        consumedKeys: MutableSet<String>,
    ) {
        val slots = inputs.entries
            .mapNotNull { (key, value) ->
                if (key in consumedKeys) return@mapNotNull null
                val idx = powerLoraKeyRegex.matchEntire(key)?.groupValues?.get(1)?.toIntOrNull()
                    ?: return@mapNotNull null
                val obj = value as? JsonObject ?: return@mapNotNull null
                Triple(idx, key, obj)
            }
            .sortedBy { it.first }

        for ((_, key, obj) in slots) {
            consumedKeys.add(key)
            extractPowerLoraSlotObject(obj, target)
        }
    }

    private fun extractIndexedLoraInputs(
        inputs: JsonObject,
        target: MutableList<PromptResource>,
        consumedKeys: MutableSet<String>,
    ) {
        val slots = inputs.entries
            .mapNotNull { (key, _) ->
                if (key in consumedKeys) return@mapNotNull null
                val idx = indexedLoraNameKeyRegex.matchEntire(key)?.groupValues?.get(1)?.toIntOrNull()
                    ?: return@mapNotNull null
                idx to key
            }
            .sortedBy { it.first }

        for ((idx, key) in slots) {
            consumedKeys.add(key)
            val switchVal = inputs.strictString("switch_$idx")
            if (switchVal.equals("off", ignoreCase = true)) continue
            val loraFile = inputs.validModelString(key) ?: continue
            val weight = inputs.floatField("model_weight_$idx")
                ?: inputs.floatField("lora_wt_$idx")
                ?: inputs.floatField("strength_$idx")
                ?: 1.0f
            target.add(buildWorkflowResource(loraFile, "LORA", "loras", weight = weight))
        }
    }

    private fun extractPowerLoraSlotObject(
        obj: JsonObject,
        target: MutableList<PromptResource>,
    ) {
        val onPrim = obj["on"] as? JsonPrimitive
        val enabled = onPrim?.booleanOrNull
            ?: onPrim?.contentOrNull?.toBooleanStrictOrNull()
            ?: true
        if (!enabled) return

        val loraFile = obj.validModelString("lora") ?: return
        val weight = obj.floatField("strength") ?: 1.0f
        target.add(buildWorkflowResource(loraFile, "LORA", "loras", weight = weight))
    }

    private fun extractFromPropertiesModels(
        modelsArray: JsonArray,
        enclosingNodeType: String,
        target: MutableList<PromptResource>,
    ) {
        val fallbackCategory = classifyNodeCategory(enclosingNodeType.lowercase())
        for (elem in modelsArray) {
            val obj = elem as? JsonObject ?: continue
            val rawName = obj.validModelString("name")
                ?: obj.validModelString("fileName")
                ?: obj.validModelString("filename")
                ?: continue

            if (!ModelDirMapper.isSafeModelFileName(rawName)) continue

            val rawUrl = obj.strictString("url")
                .ifBlank { obj.strictString("downloadUrl") }
                .takeIf(::isHttpUrl)

            val rawDir = obj.strictString("directory")
                .ifBlank { obj.strictString("dir") }
            val normalizedSubdir = if (rawDir.isNotBlank()) {
                ModelDirMapper.sanitizeSafeSubdir(rawDir) ?: continue
            } else {
                fallbackCategory?.second?.let { ModelDirMapper.sanitizeSafeSubdir(it) }
                    ?: "checkpoints"
            }

            val resourceType = resourceTypeForSubdir(normalizedSubdir)
                .ifBlank { fallbackCategory?.first.orEmpty() }

            target.add(
                PromptResource(
                    name = MetaResourceExtractor.cleanDisplayName(rawName),
                    fileName = rawName,
                    type = resourceType,
                    downloadUrl = rawUrl,
                    suggestedSubdir = normalizedSubdir,
                    resolutionTier = if (rawUrl != null) 1 else null,
                    isUntrustedEmbeddedUrl = rawUrl != null,
                ),
            )
        }
    }

    private fun extractFromUiWidgetsArray(
        nodeType: String,
        nodeTypeLower: String,
        widgets: JsonArray,
        target: MutableList<PromptResource>,
    ) {
        // First scan any embedded Power Lora Loader (rgthree) widget objects
        val isPowerLora = nodeTypeLower.contains("power lora loader") ||
            widgets.any { it is JsonObject && it.containsKey("lora") }
        if (isPowerLora) {
            for (elem in widgets) {
                val obj = elem as? JsonObject ?: continue
                if (obj.containsKey("lora")) {
                    extractPowerLoraSlotObject(obj, target)
                }
            }
        }

        val category = classifyNodeCategory(nodeTypeLower) ?: return
        val (resourceType, subdir) = category

        for (index in widgets.indices) {
            val prim = widgets[index] as? JsonPrimitive ?: continue
            if (!prim.isString) continue
            val rawValue = prim.content.trim()
            if (!isValidModelName(rawValue)) continue
            if (!hasWorkflowModelExtension(rawValue)) continue

            val weight = if (resourceType == "LORA") {
                val nextPrim = widgets.getOrNull(index + 1) as? JsonPrimitive
                if (nextPrim != null && !nextPrim.isString) {
                    nextPrim.floatOrNull ?: nextPrim.doubleOrNull?.toFloat()
                } else {
                    null
                }
            } else {
                null
            }

            target.add(
                buildWorkflowResource(
                    rawFileName = rawValue,
                    resourceType = resourceType,
                    subdir = subdir,
                    weight = weight,
                ),
            )
        }
    }

    private fun collectUiNodes(uiGraph: JsonObject): List<JsonObject> {
        val result = mutableListOf<JsonObject>()
        (uiGraph["nodes"] as? JsonArray)?.forEach { elem ->
            (elem as? JsonObject)?.let(result::add)
        }
        val definitions = uiGraph["definitions"] as? JsonObject
        val subgraphs = definitions?.get("subgraphs") as? JsonArray
        subgraphs?.forEach { sgElem ->
            val sgObj = sgElem as? JsonObject ?: return@forEach
            (sgObj["nodes"] as? JsonArray)?.forEach { elem ->
                (elem as? JsonObject)?.let(result::add)
            }
        }
        return result
    }

    private fun classifyNodeCategory(ctLower: String): Pair<String, String>? = when {
        isClipVisionNode(ctLower) -> "CLIPVision" to "clip_vision"
        isUpscaleModelNode(ctLower) -> "Upscaler" to "upscale_models"
        isLoraNode(ctLower) -> "LORA" to "loras"
        isTextEncoderNode(ctLower) -> "TextEncoder" to "text_encoders"
        isDiffusionModelNode(ctLower) -> "DiffusionModel" to "diffusion_models"
        isCheckpointNode(ctLower) -> "Checkpoint" to "checkpoints"
        isVaeNode(ctLower) -> "VAE" to "vae"
        isControlNetNode(ctLower) -> "ControlNet" to "controlnet"
        else -> null
    }

    private fun isClipVisionNode(ctLower: String): Boolean =
        ctLower.contains("clipvision") || ctLower.contains("clip_vision")

    private fun isUpscaleModelNode(ctLower: String): Boolean =
        ctLower.contains("upscalemodelloader") ||
            ctLower.contains("upscale_model_loader") ||
            ctLower.contains("upscalerloader")

    private fun isLoraNode(ctLower: String): Boolean =
        ctLower.contains("loraloader") ||
            ctLower.contains("lora_loader") ||
            ctLower.contains("power lora loader") ||
            (ctLower.contains("lora") && (ctLower.contains("loader") || ctLower.contains("stack")))

    private fun isTextEncoderNode(ctLower: String): Boolean {
        if (isClipVisionNode(ctLower)) return false
        return ctLower.contains("cliploader") ||
            ctLower.contains("clip_loader") ||
            ctLower.contains("textencoder") ||
            ctLower.contains("text_encoder") ||
            ctLower.contains("t5loader") ||
            (ctLower.contains("gguf") && (ctLower.contains("clip") || ctLower.contains("text") || ctLower.contains("t5")))
    }

    private fun isDiffusionModelNode(ctLower: String): Boolean {
        if (isTextEncoderNode(ctLower) || isLoraNode(ctLower) || isClipVisionNode(ctLower)) {
            return false
        }
        return ctLower.contains("unetloader") ||
            ctLower.contains("unet_loader") ||
            ctLower.contains("diffusionmodelloader") ||
            ctLower.contains("diffusion_model_loader") ||
            ctLower.contains("nunchaku") ||
            (ctLower.contains("gguf") && (ctLower.contains("unet") || ctLower.contains("diffusion")))
    }

    private fun isCheckpointNode(ctLower: String): Boolean =
        ctLower.contains("checkpointloader") || ctLower.contains("checkpoint_loader")

    private fun isVaeNode(ctLower: String): Boolean =
        ctLower.contains("vaeloader") || ctLower.contains("vae_loader")

    private fun isControlNetNode(ctLower: String): Boolean =
        ctLower.contains("controlnetloader") || ctLower.contains("control_net_loader")

    private fun resourceTypeForSubdir(subdir: String): String = when (subdir) {
        "checkpoints" -> "Checkpoint"
        "diffusion_models" -> "DiffusionModel"
        "text_encoders", "clip" -> "TextEncoder"
        "vae" -> "VAE"
        "loras" -> "LORA"
        "controlnet" -> "ControlNet"
        "upscale_models" -> "Upscaler"
        "clip_vision" -> "CLIPVision"
        "embeddings" -> "TextualInversion"
        else -> ""
    }

    private fun buildWorkflowResource(
        rawFileName: String,
        resourceType: String,
        subdir: String,
        weight: Float? = null,
    ): PromptResource {
        val trimmed = rawFileName.trim()
        return PromptResource(
            name = MetaResourceExtractor.cleanDisplayName(trimmed),
            fileName = trimmed,
            type = resourceType,
            weight = weight,
            suggestedSubdir = subdir,
        )
    }

    private fun parseSanitizedJsonObject(raw: String): JsonObject? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val sanitized = JsonSanitizer.sanitizeNonStandardJson(trimmed)
        return runCatching { lenientJson.parseToJsonElement(sanitized) }.getOrNull() as? JsonObject
    }

    private fun unwrapGraphContainer(obj: JsonObject): Pair<JsonObject?, JsonObject?> {
        val nestedPrompt = parseNestedObject(obj["prompt"])?.takeIf(ComfyMetaExtractor::isValidApiNodeGraph)
        val nestedWorkflow = parseNestedObject(obj["workflow"])?.takeIf(ComfyMetaExtractor::isValidUiWorkflowGraph)
        if (nestedPrompt != null || nestedWorkflow != null) {
            return nestedPrompt to nestedWorkflow
        }
        if (ComfyMetaExtractor.isValidApiNodeGraph(obj)) {
            return obj to null
        }
        if (ComfyMetaExtractor.isValidUiWorkflowGraph(obj)) {
            return null to obj
        }
        return null to null
    }

    private fun parseNestedObject(element: JsonElement?): JsonObject? = when (element) {
        is JsonObject -> element
        is JsonPrimitive -> {
            val raw = element.contentOrNull?.trim().orEmpty()
            if (raw.isEmpty() || raw == "null" || raw == "undefined") null else parseSanitizedJsonObject(raw)
        }
        else -> null
    }

    private fun isValidModelName(raw: String): Boolean {
        val norm = raw.trim().lowercase()
        return norm !in ignoredModelValues
    }

    private fun hasWorkflowModelExtension(raw: String): Boolean {
        val lower = raw.trim().lowercase()
        return workflowModelExtensions.any { ext -> lower.endsWith(ext) && lower.length > ext.length }
    }

    private fun isHttpUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("https://") || lower.startsWith("http://")
    }

    private fun JsonObject.strictString(key: String): String {
        val prim = this[key] as? JsonPrimitive ?: return ""
        return if (prim.isString) prim.content.trim() else ""
    }

    private fun JsonObject.validModelString(key: String): String? {
        val value = strictString(key)
        return value.takeIf(::isValidModelName)
    }

    private fun JsonObject.floatField(key: String): Float? {
        val prim = this[key] as? JsonPrimitive ?: return null
        return prim.floatOrNull
            ?: prim.doubleOrNull?.toFloat()
            ?: prim.contentOrNull?.trim()?.toFloatOrNull()
    }
}
