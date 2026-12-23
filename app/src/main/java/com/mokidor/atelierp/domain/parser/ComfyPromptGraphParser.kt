package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptResource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Traverses ComfyUI API prompt graphs (and falls back to ComfyUI UI workflow graphs)
 * to extract prompts, sampler parameters, base model, LoRAs, dimensions, raw workflows,
 * and structured resources.
 */
object ComfyPromptGraphParser {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val powerLoraKeyRegex = Regex("""^lora_(\d+)$""", RegexOption.IGNORE_CASE)

    private val samplerPriority = listOf(
        "KSampler",
        "KSamplerAdvanced",
        "SamplerCustomAdvanced",
        "SamplerCustom",
    )

    fun parseJson(jsonText: String): ParsedMetadata? {
        val sanitized = JsonSanitizer.sanitizeNonStandardJson(jsonText.trim())
        val root = runCatching { lenientJson.parseToJsonElement(sanitized) }.getOrNull() as? JsonObject
            ?: return null

        if (root.containsKey("nodes") && root["nodes"] is JsonArray) {
            return parseWorkflowObject(root)
        }

        val maybeNestedPrompt = root["prompt"] as? JsonObject
        val promptObj = if (maybeNestedPrompt != null && !root.containsKey("class_type") && isPromptNodeMap(maybeNestedPrompt)) {
            maybeNestedPrompt
        } else {
            root
        }
        return parsePromptObject(promptObj)
    }

    fun parsePromptJson(jsonText: String): ParsedMetadata? {
        val sanitized = JsonSanitizer.sanitizeNonStandardJson(jsonText.trim())
        val root = runCatching { lenientJson.parseToJsonElement(sanitized) }.getOrNull() as? JsonObject
            ?: return null
        if (root.containsKey("nodes") && root["nodes"] is JsonArray) return null
        val promptObj = (root["prompt"] as? JsonObject)?.takeIf(::isPromptNodeMap) ?: root
        return parsePromptObject(promptObj)
    }

    fun parseWorkflowJson(jsonText: String): ParsedMetadata? {
        val sanitized = JsonSanitizer.sanitizeNonStandardJson(jsonText.trim())
        val root = runCatching { lenientJson.parseToJsonElement(sanitized) }.getOrNull() as? JsonObject
            ?: return null
        return parseWorkflowObject(root)
    }

    private fun isPromptNodeMap(obj: JsonObject): Boolean =
        obj.values.any { value ->
            value is JsonObject && value["class_type"] is JsonPrimitive
        }

    fun parsePromptObject(nodes: JsonObject): ParsedMetadata? {
        if (!isPromptNodeMap(nodes)) return null

        val primarySamplerEntry = findPrimarySampler(nodes)
        var positivePrompt = ""
        var negativePrompt = ""
        var seed = ""
        var steps: Int? = null
        var cfg: Double? = null
        var sampler = ""
        var scheduler = ""
        var baseModel = ""
        var width: Int? = null
        var height: Int? = null
        val loras = mutableListOf<LoraSpec>()

        if (primarySamplerEntry != null) {
            val (_, samplerNode) = primarySamplerEntry
            val classType = samplerNode.classType()
            val inputs = samplerNode.inputs()

            when (classType) {
                "KSampler", "KSamplerAdvanced" -> {
                    seed = resolveRawScalar(nodes, inputs["seed"] ?: inputs["noise_seed"])
                    steps = resolveInt(nodes, inputs["steps"])
                    cfg = resolveDouble(nodes, inputs["cfg"])
                    sampler = resolveString(nodes, inputs["sampler_name"])
                    scheduler = resolveString(nodes, inputs["scheduler"])

                    val posRes = traceConditioning(nodes, inputs["positive"])
                    positivePrompt = posRes.text
                    if (cfg == null && posRes.guidance != null) {
                        cfg = posRes.guidance
                    }
                    negativePrompt = traceConditioning(nodes, inputs["negative"]).text

                    val modelTrace = traceModelChain(nodes, inputs["model"])
                    baseModel = modelTrace.baseModel
                    loras.addAll(modelTrace.loras)

                    val dims = traceLatentDimensions(nodes, inputs["latent_image"])
                    width = dims?.first
                    height = dims?.second
                }
                "SamplerCustomAdvanced", "SamplerCustom" -> {
                    seed = resolveNoiseSeed(nodes, inputs["noise"] ?: inputs["noise_seed"])
                    sampler = resolveSamplerName(nodes, inputs["sampler"])

                    val sigmasInfo = resolveSigmasInfo(nodes, inputs["sigmas"])
                    steps = sigmasInfo.steps ?: resolveInt(nodes, inputs["steps"])
                    scheduler = sigmasInfo.scheduler

                    val guiderInfo = resolveGuiderInfo(nodes, inputs["guider"])
                    positivePrompt = guiderInfo.positivePrompt
                    negativePrompt = guiderInfo.negativePrompt
                    cfg = guiderInfo.cfg ?: resolveDouble(nodes, inputs["cfg"])

                    val modelLink = guiderInfo.modelLink ?: sigmasInfo.modelLink ?: inputs["model"]
                    val modelTrace = traceModelChain(nodes, modelLink)
                    baseModel = modelTrace.baseModel
                    loras.addAll(modelTrace.loras)

                    val dims = traceLatentDimensions(nodes, inputs["latent_image"])
                    width = dims?.first
                    height = dims?.second
                }
            }
        }

        // Fallbacks when sampler link traversal didn't reach loaders or dimensions
        if (baseModel.isBlank()) {
            baseModel = findFallbackBaseModel(nodes)
        }
        if (loras.isEmpty()) {
            loras.addAll(findFallbackLoras(nodes))
        }
        if (width == null || height == null) {
            val dims = findFallbackDimensions(nodes)
            if (width == null) width = dims?.first
            if (height == null) height = dims?.second
        }
        if (positivePrompt.isBlank()) {
            val encodeTexts = findAllClipTextEncodes(nodes)
            if (encodeTexts.isNotEmpty()) {
                positivePrompt = encodeTexts[0]
                if (negativePrompt.isBlank() && encodeTexts.size > 1) {
                    negativePrompt = encodeTexts[1]
                }
            }
        }

        val graphResources = MetaResourceExtractor.extractFromComfyApiGraph(nodes)
        val inlineResources = MetaResourceExtractor.extractFromInlinePromptTags(positivePrompt)
        val mergedResources = MetaResourceExtractor.mergeResources(graphResources + inlineResources)

        val parsed = ParsedMetadata(
            positivePrompt = positivePrompt.trim(),
            negativePrompt = negativePrompt.trim(),
            baseModel = baseModel.trim(),
            loras = loras.distinctBy { "${it.name}|${it.strengthModel}|${it.strengthClip}" },
            seed = seed.trim(),
            steps = steps,
            cfg = cfg,
            sampler = sampler.trim(),
            scheduler = scheduler.trim(),
            width = width,
            height = height,
            rawFormat = "comfyui_prompt",
            resources = mergedResources,
            workflowApiJson = nodes.toString(),
            workflowNodeCount = nodes.values.count { it is JsonObject },
        )
        return parsed.takeUnless { it.isEmpty }
    }

    private fun findPrimarySampler(nodes: JsonObject): Pair<String, JsonObject>? {
        for (preferredType in samplerPriority) {
            val found = nodes.entries.firstOrNull { (_, elem) ->
                (elem as? JsonObject)?.classType() == preferredType
            }
            if (found != null) return found.key to (found.value as JsonObject)
        }
        val fuzzy = nodes.entries.firstOrNull { (_, elem) ->
            val ct = (elem as? JsonObject)?.classType().orEmpty()
            ct.contains("KSampler", ignoreCase = true) || ct.contains("SamplerCustom", ignoreCase = true)
        }
        return fuzzy?.let { it.key to (it.value as JsonObject) }
    }

    private data class ConditioningTrace(
        val text: String = "",
        val guidance: Double? = null,
    )

    private fun traceConditioning(
        nodes: JsonObject,
        input: JsonElement?,
        visited: MutableSet<String> = mutableSetOf(),
    ): ConditioningTrace {
        val nodeId = extractLinkNodeId(input) ?: return ConditioningTrace()
        if (!visited.add(nodeId)) return ConditioningTrace()

        val node = nodes[nodeId] as? JsonObject ?: return ConditioningTrace()
        val classType = node.classType()
        val inputs = node.inputs()

        return when (classType) {
            "ConditioningZeroOut" -> ConditioningTrace(text = "")
            "CLIPTextEncode" -> {
                val text = resolveString(nodes, inputs["text"])
                ConditioningTrace(text = text)
            }
            "CLIPTextEncodeSDXL" -> {
                val textG = resolveString(nodes, inputs["text_g"])
                val textL = resolveString(nodes, inputs["text_l"])
                val combined = when {
                    textG.isNotBlank() && textL.isNotBlank() && textG != textL -> "$textG, $textL"
                    textG.isNotBlank() -> textG
                    else -> textL
                }
                ConditioningTrace(text = combined)
            }
            "CLIPTextEncodeFlux" -> {
                val t5 = resolveString(nodes, inputs["t5xxl"])
                val clipL = resolveString(nodes, inputs["clip_l"])
                val guidance = resolveDouble(nodes, inputs["guidance"])
                ConditioningTrace(text = t5.ifBlank { clipL }, guidance = guidance)
            }
            "FluxGuidance" -> {
                val inner = traceConditioning(nodes, inputs["conditioning"], visited)
                val guidance = resolveDouble(nodes, inputs["guidance"]) ?: inner.guidance
                inner.copy(guidance = guidance)
            }
            else -> {
                val directText = inputs["text"]?.let { resolveString(nodes, it) }.orEmpty()
                if (directText.isNotBlank() && classType.contains("TextEncode", ignoreCase = true)) {
                    return ConditioningTrace(text = directText)
                }
                val upstream = inputs["conditioning"]
                    ?: inputs["conditioning_1"]
                    ?: inputs["conditioning_to"]
                    ?: inputs["positive"]
                if (upstream != null) {
                    traceConditioning(nodes, upstream, visited)
                } else {
                    ConditioningTrace()
                }
            }
        }
    }

    private data class ModelTrace(
        val baseModel: String = "",
        val loras: List<LoraSpec> = emptyList(),
    )

    private fun traceModelChain(
        nodes: JsonObject,
        input: JsonElement?,
    ): ModelTrace {
        val visited = mutableSetOf<String>()
        val collectedLorasReversed = mutableListOf<LoraSpec>()
        var baseModel = ""
        var currentInput = input

        while (currentInput != null) {
            val nodeId = extractLinkNodeId(currentInput) ?: break
            if (!visited.add(nodeId)) break

            val node = nodes[nodeId] as? JsonObject ?: break
            val classType = node.classType()
            val inputs = node.inputs()

            when (classType) {
                "CheckpointLoaderSimple", "CheckpointLoader", "CheckpointLoaderNF4" -> {
                    baseModel = resolveString(nodes, inputs["ckpt_name"])
                    break
                }
                "UNETLoader", "DiffusionModelLoader", "UnetLoaderGGUF" -> {
                    baseModel = resolveString(nodes, inputs["unet_name"])
                    break
                }
                "LoraLoader" -> {
                    val name = resolveString(nodes, inputs["lora_name"])
                    val strengthModel = resolveFloat(nodes, inputs["strength_model"]) ?: 1.0f
                    val strengthClip = resolveFloat(nodes, inputs["strength_clip"]) ?: strengthModel
                    if (name.isNotBlank() && !name.equals("none", ignoreCase = true)) {
                        collectedLorasReversed.add(
                            LoraSpec(name = name, strengthModel = strengthModel, strengthClip = strengthClip),
                        )
                    }
                    currentInput = inputs["model"]
                }
                "LoraLoaderModelOnly" -> {
                    val name = resolveString(nodes, inputs["lora_name"])
                    val strengthModel = resolveFloat(nodes, inputs["strength_model"]) ?: 1.0f
                    if (name.isNotBlank() && !name.equals("none", ignoreCase = true)) {
                        collectedLorasReversed.add(
                            LoraSpec(name = name, strengthModel = strengthModel, strengthClip = strengthModel),
                        )
                    }
                    currentInput = inputs["model"]
                }
                else -> {
                    if (classType.contains("Lora", ignoreCase = true)) {
                        val nodeLoras = mutableListOf<LoraSpec>()
                        extractPowerLoras(inputs, nodeLoras)
                        // Add in reverse so final asReversed() preserves lora_1, lora_2, ... order
                        collectedLorasReversed.addAll(nodeLoras.asReversed())
                    }
                    val ckpt = inputs["ckpt_name"]?.let { resolveString(nodes, it) }.orEmpty()
                    val unet = inputs["unet_name"]?.let { resolveString(nodes, it) }.orEmpty()
                    if (ckpt.isNotBlank()) {
                        baseModel = ckpt
                        break
                    }
                    if (unet.isNotBlank()) {
                        baseModel = unet
                        break
                    }
                    currentInput = inputs["model"]
                }
            }
        }

        return ModelTrace(
            baseModel = baseModel,
            loras = collectedLorasReversed.asReversed(),
        )
    }

    private fun extractPowerLoras(inputs: JsonObject, target: MutableList<LoraSpec>) {
        val simpleName = (inputs["lora_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (simpleName.isNotBlank() && !simpleName.equals("none", ignoreCase = true)) {
            val sm = inputs["strength_model"].finiteFloatOrNull() ?: 1.0f
            val sc = inputs["strength_clip"].finiteFloatOrNull() ?: sm
            target.add(LoraSpec(name = simpleName, strengthModel = sm, strengthClip = sc))
            return
        }
        val indexed = inputs.entries
            .mapNotNull { (key, value) ->
                val idx = powerLoraKeyRegex.matchEntire(key)?.groupValues?.get(1)?.toIntOrNull()
                    ?: return@mapNotNull null
                val obj = value as? JsonObject ?: return@mapNotNull null
                idx to obj
            }
            .sortedBy { it.first }

        for ((_, obj) in indexed) {
            val enabled = (obj["on"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: true
            if (!enabled) continue
            val name = (obj["lora"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (name.isBlank() || name.equals("none", ignoreCase = true)) continue
            val strength = obj["strength"].finiteFloatOrNull() ?: 1.0f
            val strengthTwo = obj["strengthTwo"].finiteFloatOrNull() ?: strength
            target.add(LoraSpec(name = name, strengthModel = strength, strengthClip = strengthTwo))
        }
    }

    private fun traceLatentDimensions(
        nodes: JsonObject,
        input: JsonElement?,
        visited: MutableSet<String> = mutableSetOf(),
    ): Pair<Int, Int>? {
        val nodeId = extractLinkNodeId(input) ?: return null
        if (!visited.add(nodeId)) return null

        val node = nodes[nodeId] as? JsonObject ?: return null
        val inputs = node.inputs()

        val w = resolveInt(nodes, inputs["width"])
        val h = resolveInt(nodes, inputs["height"])
        if (w != null && h != null && w > 0 && h > 0) {
            return w to h
        }

        val upstream = inputs["samples"] ?: inputs["latent"] ?: inputs["latent_image"]
        return if (upstream != null) traceLatentDimensions(nodes, upstream, visited) else null
    }

    private fun resolveNoiseSeed(nodes: JsonObject, input: JsonElement?): String {
        val direct = resolveRawScalar(nodes, input)
        if (direct.isNotBlank()) return direct
        val nodeId = extractLinkNodeId(input) ?: return ""
        val node = nodes[nodeId] as? JsonObject ?: return ""
        val inputs = node.inputs()
        return resolveRawScalar(nodes, inputs["noise_seed"] ?: inputs["seed"])
    }

    private fun resolveSamplerName(nodes: JsonObject, input: JsonElement?): String {
        val direct = resolveString(nodes, input)
        if (direct.isNotBlank()) return direct
        val nodeId = extractLinkNodeId(input) ?: return ""
        val node = nodes[nodeId] as? JsonObject ?: return ""
        return resolveString(nodes, node.inputs()["sampler_name"])
    }

    private data class SigmasInfo(
        val steps: Int? = null,
        val scheduler: String = "",
        val modelLink: JsonElement? = null,
    )

    private fun resolveSigmasInfo(nodes: JsonObject, input: JsonElement?): SigmasInfo {
        val nodeId = extractLinkNodeId(input) ?: return SigmasInfo()
        val node = nodes[nodeId] as? JsonObject ?: return SigmasInfo()
        val inputs = node.inputs()
        return SigmasInfo(
            steps = resolveInt(nodes, inputs["steps"]),
            scheduler = resolveString(nodes, inputs["scheduler"]),
            modelLink = inputs["model"],
        )
    }

    private data class GuiderInfo(
        val positivePrompt: String = "",
        val negativePrompt: String = "",
        val cfg: Double? = null,
        val modelLink: JsonElement? = null,
    )

    private fun resolveGuiderInfo(nodes: JsonObject, input: JsonElement?): GuiderInfo {
        val nodeId = extractLinkNodeId(input) ?: return GuiderInfo()
        val node = nodes[nodeId] as? JsonObject ?: return GuiderInfo()
        val inputs = node.inputs()

        val posTrace = traceConditioning(nodes, inputs["positive"] ?: inputs["conditioning"])
        val negTrace = traceConditioning(nodes, inputs["negative"])
        val cfg = resolveDouble(nodes, inputs["cfg"]) ?: posTrace.guidance
        return GuiderInfo(
            positivePrompt = posTrace.text,
            negativePrompt = negTrace.text,
            cfg = cfg,
            modelLink = inputs["model"],
        )
    }

    private fun findFallbackBaseModel(nodes: JsonObject): String {
        for (value in nodes.values) {
            val node = value as? JsonObject ?: continue
            val inputs = node.inputs()
            when (node.classType()) {
                "CheckpointLoaderSimple", "CheckpointLoader", "CheckpointLoaderNF4" -> {
                    val ckpt = resolveString(nodes, inputs["ckpt_name"])
                    if (ckpt.isNotBlank()) return ckpt
                }
                "UNETLoader", "DiffusionModelLoader", "UnetLoaderGGUF" -> {
                    val unet = resolveString(nodes, inputs["unet_name"])
                    if (unet.isNotBlank()) return unet
                }
            }
        }
        return ""
    }

    private fun findFallbackLoras(nodes: JsonObject): List<LoraSpec> {
        val result = mutableListOf<LoraSpec>()
        for (value in nodes.values) {
            val node = value as? JsonObject ?: continue
            val ct = node.classType()
            val inputs = node.inputs()
            when (ct) {
                "LoraLoader" -> {
                    val name = resolveString(nodes, inputs["lora_name"])
                    if (name.isNotBlank() && !name.equals("none", ignoreCase = true)) {
                        val sm = resolveFloat(nodes, inputs["strength_model"]) ?: 1.0f
                        val sc = resolveFloat(nodes, inputs["strength_clip"]) ?: sm
                        result.add(LoraSpec(name = name, strengthModel = sm, strengthClip = sc))
                    }
                }
                "LoraLoaderModelOnly" -> {
                    val name = resolveString(nodes, inputs["lora_name"])
                    if (name.isNotBlank() && !name.equals("none", ignoreCase = true)) {
                        val sm = resolveFloat(nodes, inputs["strength_model"]) ?: 1.0f
                        result.add(LoraSpec(name = name, strengthModel = sm, strengthClip = sm))
                    }
                }
                else -> {
                    if (ct.contains("Lora", ignoreCase = true)) {
                        extractPowerLoras(inputs, result)
                    }
                }
            }
        }
        return result
    }

    private fun findFallbackDimensions(nodes: JsonObject): Pair<Int, Int>? {
        for (value in nodes.values) {
            val node = value as? JsonObject ?: continue
            val ct = node.classType()
            if (ct == "EmptyLatentImage" || ct == "EmptySD3LatentImage" || ct == "EmptyFlux2LatentImage") {
                val inputs = node.inputs()
                val w = resolveInt(nodes, inputs["width"])
                val h = resolveInt(nodes, inputs["height"])
                if (w != null && h != null && w > 0 && h > 0) return w to h
            }
        }
        return null
    }

    private fun findAllClipTextEncodes(nodes: JsonObject): List<String> =
        nodes.values.mapNotNull { value ->
            val node = value as? JsonObject ?: return@mapNotNull null
            if (node.classType() == "CLIPTextEncode") {
                resolveString(nodes, node.inputs()["text"]).takeIf { it.isNotBlank() }
            } else {
                null
            }
        }

    /**
     * Best-effort parser for ComfyUI UI-format workflow JSON (`nodes` + `links`).
     */
    fun parseWorkflowObject(root: JsonObject): ParsedMetadata? {
        val nodesArray = root["nodes"] as? JsonArray ?: return null
        var positivePrompt = ""
        var negativePrompt = ""
        var baseModel = ""
        var seed = ""
        var steps: Int? = null
        var cfg: Double? = null
        var sampler = ""
        var scheduler = ""
        var width: Int? = null
        var height: Int? = null
        val loras = mutableListOf<LoraSpec>()
        val resources = mutableListOf<PromptResource>()
        val textEncodes = mutableListOf<String>()

        for (elem in nodesArray) {
            val node = elem as? JsonObject ?: continue
            val type = (node["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val widgets = node["widgets_values"] as? JsonArray ?: continue

            when (type) {
                "CheckpointLoaderSimple", "CheckpointLoader" -> {
                    val name = (widgets.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (name.isNotBlank()) {
                        if (baseModel.isBlank()) baseModel = name
                        resources.add(
                            PromptResource(
                                name = MetaResourceExtractor.cleanDisplayName(name),
                                fileName = name,
                                type = "Checkpoint",
                                suggestedSubdir = ModelDirMapper.defaultDirForModelType("Checkpoint"),
                            ),
                        )
                    }
                }
                "UNETLoader", "DiffusionModelLoader" -> {
                    val name = (widgets.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (name.isNotBlank()) {
                        if (baseModel.isBlank()) baseModel = name
                        resources.add(
                            PromptResource(
                                name = MetaResourceExtractor.cleanDisplayName(name),
                                fileName = name,
                                type = "DiffusionModel",
                                suggestedSubdir = ModelDirMapper.defaultDirForModelType("DiffusionModel"),
                            ),
                        )
                    }
                }
                "VAELoader" -> {
                    val name = (widgets.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (name.isNotBlank()) {
                        resources.add(
                            PromptResource(
                                name = MetaResourceExtractor.cleanDisplayName(name),
                                fileName = name,
                                type = "VAE",
                                suggestedSubdir = ModelDirMapper.defaultDirForModelType("VAE"),
                            ),
                        )
                    }
                }
                "LoraLoader" -> {
                    val name = (widgets.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val sm = widgets.getOrNull(1).finiteFloatOrNull() ?: 1.0f
                    val sc = widgets.getOrNull(2).finiteFloatOrNull() ?: sm
                    if (name.isNotBlank()) {
                        loras.add(LoraSpec(name, sm, sc))
                        resources.add(
                            PromptResource(
                                name = MetaResourceExtractor.cleanDisplayName(name),
                                fileName = name,
                                type = "LORA",
                                weight = sm,
                                suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
                            ),
                        )
                    }
                }
                "LoraLoaderModelOnly" -> {
                    val name = (widgets.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val sm = widgets.getOrNull(1).finiteFloatOrNull() ?: 1.0f
                    if (name.isNotBlank()) {
                        loras.add(LoraSpec(name, sm, sm))
                        resources.add(
                            PromptResource(
                                name = MetaResourceExtractor.cleanDisplayName(name),
                                fileName = name,
                                type = "LORA",
                                weight = sm,
                                suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
                            ),
                        )
                    }
                }
                "EmptyLatentImage", "EmptySD3LatentImage", "EmptyFlux2LatentImage" -> {
                    val w = (widgets.getOrNull(0) as? JsonPrimitive)?.intOrNull
                    val h = (widgets.getOrNull(1) as? JsonPrimitive)?.intOrNull
                    if (w != null && h != null && width == null) {
                        width = w
                        height = h
                    }
                }
                "KSampler" -> {
                    if (seed.isBlank()) {
                        seed = (widgets.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    }
                    if (steps == null) {
                        steps = (widgets.getOrNull(2) as? JsonPrimitive)?.intOrNull
                    }
                    if (cfg == null) {
                        cfg = widgets.getOrNull(3).finiteDoubleOrNull()
                    }
                    if (sampler.isBlank()) {
                        sampler = (widgets.getOrNull(4) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    }
                    if (scheduler.isBlank()) {
                        scheduler = (widgets.getOrNull(5) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    }
                }
                "CLIPTextEncode" -> {
                    val text = (widgets.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (text.isNotBlank()) textEncodes.add(text)
                }
            }
        }

        if (textEncodes.isNotEmpty()) {
            positivePrompt = textEncodes[0]
            if (textEncodes.size > 1) negativePrompt = textEncodes[1]
        }

        val uiWorkflowResources = WorkflowDependencyExtractor.extractFromUiGraph(root)
        val mergedUiResources = WorkflowDependencyExtractor.mergeWithExternalResources(
            externalResources = resources,
            workflowResources = uiWorkflowResources,
        )

        val parsed = ParsedMetadata(
            positivePrompt = positivePrompt.trim(),
            negativePrompt = negativePrompt.trim(),
            baseModel = baseModel.trim(),
            loras = loras,
            seed = seed.trim(),
            steps = steps,
            cfg = cfg,
            sampler = sampler.trim(),
            scheduler = scheduler.trim(),
            width = width,
            height = height,
            rawFormat = "comfyui_workflow",
            resources = mergedUiResources,
            workflowUiJson = root.toString(),
            workflowNodeCount = nodesArray.size,
        )
        return parsed.takeUnless { it.isEmpty }
    }

    private fun extractLinkNodeId(element: JsonElement?): String? {
        val arr = element as? JsonArray ?: return null
        if (arr.size < 2) return null
        val first = arr[0] as? JsonPrimitive ?: return null
        return first.contentOrNull?.takeIf { it.isNotBlank() }
    }

    private fun resolveRawScalar(
        nodes: JsonObject,
        element: JsonElement?,
        visited: MutableSet<String> = mutableSetOf(),
    ): String {
        if (element == null) return ""
        if (element is JsonPrimitive) return element.contentOrNull.orEmpty()
        val linkedId = extractLinkNodeId(element) ?: return ""
        if (!visited.add(linkedId)) return ""
        val node = nodes[linkedId] as? JsonObject ?: return ""
        val inputs = node.inputs()
        val candidate = inputs["seed"]
            ?: inputs["noise_seed"]
            ?: inputs["value"]
            ?: inputs["text"]
            ?: inputs["string"]
            ?: inputs["int"]
            ?: inputs["number"]
        return resolveRawScalar(nodes, candidate, visited)
    }

    private fun resolveString(nodes: JsonObject, element: JsonElement?): String =
        resolveRawScalar(nodes, element)

    private fun resolveInt(nodes: JsonObject, element: JsonElement?): Int? {
        val raw = resolveRawScalar(nodes, element)
        return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()
    }

    private fun resolveDouble(nodes: JsonObject, element: JsonElement?): Double? =
        resolveRawScalar(nodes, element).toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun resolveFloat(nodes: JsonObject, element: JsonElement?): Float? =
        resolveDouble(nodes, element)?.toFloat()?.takeIf { it.isFinite() }

    private fun JsonElement?.finiteFloatOrNull(): Float? =
        (this as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() }

    private fun JsonElement?.finiteDoubleOrNull(): Double? =
        (this as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }

    private fun JsonObject.classType(): String =
        (this["class_type"] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.inputs(): JsonObject =
        (this["inputs"] as? JsonObject) ?: JsonObject(emptyMap())
}
