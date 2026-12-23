package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.GenerationRequest
import com.mokidor.atelierp.domain.parser.JsonSanitizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.random.Random

/**
 * In-place patcher and fast validator for captured original ComfyUI API workflow graphs
 * (`workflowApiJson`).
 *
 * - [validateWorkflowGraph] sanitizes and parses the JSON once, rejects ComfyUI UI graphs
 *   (`nodes`/`links`), verifies valid `class_type` node entries, and returns the node count
 *   without running full metadata parsing or re-serializing JSON.
 * - When [GenerationRequest.patchOriginalWorkflow] is `false`, validates and returns the
 *   original workflow graph 100% verbatim without mutating any node.
 * - When [GenerationRequest.patchOriginalWorkflow] is `true`, updates `seed`/`noise_seed`
 *   (`KSampler`, `KSamplerAdvanced`, `RandomNoise`, `Seed (rgthree)`), traced positive/negative
 *   text encoders (skipping `ConditioningZeroOut`, with fallback to the first non-negative
 *   `CLIPTextEncode`), `Empty*LatentImage` dimensions/batch size, and img2img `denoise`/
 *   `LoadImage` inputs in place, while preserving the original workflow's tuned `steps`, `cfg`,
 *   `sampler_name`, and `scheduler` as well as all custom nodes and connections.
 */
object ComfyWorkflowPatcher {

    private val strictJson = Json {
        ignoreUnknownKeys = false
    }

    private val emptyLatentNodeTypes = setOf(
        "EmptyLatentImage",
        "EmptySD3LatentImage",
        "EmptyFlux2LatentImage",
        "EmptyHunyuanLatentVideo",
    )

    private val schedulerNodeTypes = setOf(
        "BasicScheduler",
        "BetaSamplingScheduler",
        "AlignYourStepsScheduler",
    )

    private val negativePromptPrefixRegex = Regex(
        pattern = """^(lowres|worst quality|bad anatomy|nsfw)""",
        option = RegexOption.IGNORE_CASE,
    )

    private const val MAX_CONDITIONING_TRACE_DEPTH = 16

    /**
     * Fast validation-only helper for an API workflow JSON graph.
     *
     * Sanitizes and parses [rawJson] once, rejects UI-graph (`nodes`/`links`) via
     * [AppError.UiWorkflowFormatError], verifies it has valid node entries declaring a non-blank
     * string `class_type`, and returns the valid node count without running
     * `ComfyPromptGraphParser.parsePromptObject` or re-serializing the JSON.
     */
    fun validateWorkflowGraph(rawJson: String): Result<Int> = runCatching {
        val raw = rawJson.trim()
        if (raw.isEmpty()) {
            throw AppError.InvalidWorkflowJson(details = "工作流 JSON 内容为空")
        }
        val root = parseApiWorkflowObject(raw)
        val validNodeCount = countValidNodes(root)
        if (validNodeCount <= 0) {
            throw AppError.InvalidWorkflowJson(details = "工作流不包含带 class_type 的有效节点")
        }
        validNodeCount
    }

    fun patch(
        workflowApiJson: String,
        request: GenerationRequest,
        random: Random = Random.Default,
    ): BuiltComfyWorkflow {
        val raw = workflowApiJson.trim()
        if (raw.isEmpty()) {
            throw AppError.InvalidWorkflowJson(details = "工作流 JSON 内容为空")
        }

        val root = parseApiWorkflowObject(raw)

        if (!request.patchOriginalWorkflow) {
            val originalSeed = extractOriginalSeedFast(root)
                ?.takeIf { it.isNotBlank() }
                ?: request.seed
            return BuiltComfyWorkflow(
                promptGraph = root,
                actualSeed = originalSeed,
            )
        }

        val actualSeed = ComfyWorkflowBuilder.resolveSeed(request.seed, random)
        val seedLiteral = strictJson.parseToJsonElement(actualSeed)

        val (positiveNodeIds, negativeNodeIds) = tracePromptEncoderNodes(root)
        val uploadedImage = request.uploadedImageName?.trim().orEmpty()
        val hasImg2Img = uploadedImage.isNotEmpty()
        val batchSize = request.batchSize.coerceAtLeast(1)
        val denoise = (if (request.denoise.isFinite()) request.denoise.toDouble() else 0.75)
            .coerceIn(0.0, 1.0)
        val hasPositivePrompt = request.positivePrompt.isNotBlank()
        val hasNegativePrompt = request.negativePrompt.isNotBlank()

        val patchedNodes = LinkedHashMap<String, JsonElement>(root.size)
        var patchedPositive = false

        for ((nodeId, element) in root) {
            val nodeObj = element as? JsonObject
            if (nodeObj == null) {
                patchedNodes[nodeId] = element
                continue
            }

            val classType = nodeObj.classType()
            val originalInputs = nodeObj["inputs"] as? JsonObject
            if (originalInputs == null) {
                patchedNodes[nodeId] = nodeObj
                continue
            }

            val newInputs = LinkedHashMap(originalInputs)
            var modified = false

            when {
                classType == "KSampler" || classType == "KSamplerAdvanced" -> {
                    if (patchIfNumber(newInputs, "seed", seedLiteral)) modified = true
                    if (patchIfNumber(newInputs, "noise_seed", seedLiteral)) modified = true
                    if (hasImg2Img && patchIfNumber(newInputs, "denoise", JsonPrimitive(denoise))) {
                        modified = true
                    }
                }
                classType == "RandomNoise" -> {
                    if (patchIfNumber(newInputs, "noise_seed", seedLiteral)) {
                        modified = true
                    } else if (patchIfNumber(newInputs, "seed", seedLiteral)) {
                        modified = true
                    }
                }
                classType == "Seed (rgthree)" -> {
                    if (patchIfNumber(newInputs, "seed", seedLiteral)) {
                        modified = true
                    }
                }
                classType in schedulerNodeTypes -> {
                    if (hasImg2Img && patchIfNumber(newInputs, "denoise", JsonPrimitive(denoise))) {
                        modified = true
                    }
                }
                nodeId in positiveNodeIds -> {
                    if (hasPositivePrompt && patchTextEncoderInputs(classType, newInputs, request.positivePrompt)) {
                        modified = true
                        patchedPositive = true
                    }
                }
                nodeId in negativeNodeIds -> {
                    if (hasNegativePrompt && patchTextEncoderInputs(classType, newInputs, request.negativePrompt)) {
                        modified = true
                    }
                }
                isEmptyLatentNode(classType) -> {
                    if (request.width > 0 && patchIfNumber(newInputs, "width", JsonPrimitive(request.width))) {
                        modified = true
                    }
                    if (request.height > 0 && patchIfNumber(newInputs, "height", JsonPrimitive(request.height))) {
                        modified = true
                    }
                    if (patchIfNumber(newInputs, "batch_size", JsonPrimitive(batchSize))) {
                        modified = true
                    }
                }
                classType == "LoadImage" -> {
                    if (hasImg2Img && patchIfString(newInputs, "image", uploadedImage)) {
                        modified = true
                    }
                }
            }

            if (modified) {
                val updatedNode = LinkedHashMap(nodeObj)
                updatedNode["inputs"] = JsonObject(newInputs)
                patchedNodes[nodeId] = JsonObject(updatedNode)
            } else {
                patchedNodes[nodeId] = nodeObj
            }
        }

        // Fallback for custom-sampler graphs where positive CLIPTextEncode isn't linked through a known sampler/guider.
        if (!patchedPositive && hasPositivePrompt) {
            patchFallbackPositiveClipTextEncode(
                patchedNodes = patchedNodes,
                negativeNodeIds = negativeNodeIds,
                positivePrompt = request.positivePrompt,
            )
        }

        return BuiltComfyWorkflow(
            promptGraph = JsonObject(patchedNodes),
            actualSeed = actualSeed,
        )
    }

    private fun patchFallbackPositiveClipTextEncode(
        patchedNodes: LinkedHashMap<String, JsonElement>,
        negativeNodeIds: Set<String>,
        positivePrompt: String,
    ) {
        var firstBlankCandidateId: String? = null
        for ((nodeId, element) in patchedNodes) {
            if (nodeId in negativeNodeIds) continue
            val nodeObj = element as? JsonObject ?: continue
            if (nodeObj.classType() != "CLIPTextEncode") continue
            val inputs = nodeObj["inputs"] as? JsonObject ?: continue
            val textElement = inputs["text"]
            if (!textElement.isJsonString()) continue
            val existingText = (textElement as JsonPrimitive).content.trim()
            if (existingText.isEmpty()) {
                if (firstBlankCandidateId == null) firstBlankCandidateId = nodeId
                continue
            }
            if (!negativePromptPrefixRegex.containsMatchIn(existingText)) {
                replaceClipTextInput(patchedNodes, nodeId, nodeObj, inputs, positivePrompt)
                return
            }
        }

        val fallbackId = firstBlankCandidateId ?: return
        val nodeObj = patchedNodes[fallbackId] as? JsonObject ?: return
        val inputs = nodeObj["inputs"] as? JsonObject ?: return
        replaceClipTextInput(patchedNodes, fallbackId, nodeObj, inputs, positivePrompt)
    }

    private fun replaceClipTextInput(
        patchedNodes: LinkedHashMap<String, JsonElement>,
        nodeId: String,
        nodeObj: JsonObject,
        inputs: JsonObject,
        positivePrompt: String,
    ) {
        val newInputs = LinkedHashMap(inputs)
        newInputs["text"] = JsonPrimitive(positivePrompt)
        val updatedNode = LinkedHashMap(nodeObj)
        updatedNode["inputs"] = JsonObject(newInputs)
        patchedNodes[nodeId] = JsonObject(updatedNode)
    }

    private fun parseApiWorkflowObject(raw: String): JsonObject {
        val sanitized = JsonSanitizer.sanitizeNonStandardJson(raw)
        val parsed = try {
            strictJson.parseToJsonElement(sanitized)
        } catch (e: Exception) {
            throw AppError.InvalidWorkflowJson(
                details = e.message?.take(160).orEmpty(),
                cause = e,
            )
        }

        val root = parsed as? JsonObject
            ?: throw AppError.InvalidWorkflowJson(details = "根节点必须是 JSON 对象（以节点 ID 为键）")

        if (root.containsKey("nodes") || root.containsKey("links")) {
            throw AppError.UiWorkflowFormatError()
        }

        if (root.isEmpty()) {
            throw AppError.InvalidWorkflowJson(details = "工作流不包含任何节点")
        }

        return root
    }

    private fun countValidNodes(root: JsonObject): Int =
        root.values.count { value ->
            val nodeObj = value as? JsonObject ?: return@count false
            val classType = nodeObj["class_type"] as? JsonPrimitive ?: return@count false
            classType.isString && !classType.contentOrNull.isNullOrBlank()
        }

    private fun extractOriginalSeedFast(root: JsonObject): String? {
        var fallbackSeed: String? = null
        for ((_, element) in root) {
            val node = element as? JsonObject ?: continue
            val classType = node.classType()
            val inputs = node["inputs"] as? JsonObject ?: continue
            when (classType) {
                "KSampler", "KSamplerAdvanced" -> {
                    val direct = resolveSeedScalarFast(root, inputs["seed"] ?: inputs["noise_seed"])
                    if (!direct.isNullOrBlank()) return direct
                }
                "RandomNoise" -> {
                    if (fallbackSeed == null) {
                        fallbackSeed = resolveSeedScalarFast(root, inputs["noise_seed"] ?: inputs["seed"])
                    }
                }
                "Seed (rgthree)" -> {
                    if (fallbackSeed == null) {
                        fallbackSeed = resolveSeedScalarFast(root, inputs["seed"])
                    }
                }
            }
        }
        return fallbackSeed
    }

    private fun resolveSeedScalarFast(
        root: JsonObject,
        element: JsonElement?,
        visited: MutableSet<String> = mutableSetOf(),
    ): String? {
        if (element == null) return null
        if (element is JsonPrimitive) return element.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val linkedId = extractLinkNodeId(element) ?: return null
        if (!visited.add(linkedId)) return null
        val node = root[linkedId] as? JsonObject ?: return null
        val inputs = node["inputs"] as? JsonObject ?: return null
        val candidate = inputs["seed"]
            ?: inputs["noise_seed"]
            ?: inputs["value"]
            ?: inputs["int"]
            ?: inputs["number"]
        return resolveSeedScalarFast(root, candidate, visited)
    }

    private fun isEmptyLatentNode(classType: String): Boolean =
        classType in emptyLatentNodeTypes ||
            (classType.startsWith("Empty") && classType.endsWith("LatentImage"))

    private fun tracePromptEncoderNodes(root: JsonObject): Pair<Set<String>, Set<String>> {
        val positiveIds = LinkedHashSet<String>()
        val negativeIds = LinkedHashSet<String>()

        for ((_, elem) in root) {
            val node = elem as? JsonObject ?: continue
            val classType = node.classType()
            val inputs = node["inputs"] as? JsonObject ?: continue

            when (classType) {
                "KSampler", "KSamplerAdvanced" -> {
                    collectTextEncoderNodes(root, inputs["positive"], positiveIds)
                    collectTextEncoderNodes(root, inputs["negative"], negativeIds)
                }
                "CFGGuider", "DualCFGGuider" -> {
                    collectTextEncoderNodes(root, inputs["positive"], positiveIds)
                    collectTextEncoderNodes(root, inputs["negative"], negativeIds)
                }
                "BasicGuider" -> {
                    collectTextEncoderNodes(root, inputs["conditioning"], positiveIds)
                }
                "SamplerCustom", "SamplerCustomAdvanced" -> {
                    val guiderId = extractLinkNodeId(inputs["guider"])
                    val guider = guiderId?.let { root[it] as? JsonObject }
                    if (guider != null) {
                        val gInputs = guider["inputs"] as? JsonObject ?: JsonObject(emptyMap())
                        when (guider.classType()) {
                            "BasicGuider" -> collectTextEncoderNodes(root, gInputs["conditioning"], positiveIds)
                            else -> {
                                collectTextEncoderNodes(root, gInputs["positive"] ?: gInputs["conditioning"], positiveIds)
                                collectTextEncoderNodes(root, gInputs["negative"], negativeIds)
                            }
                        }
                    } else {
                        collectTextEncoderNodes(root, inputs["positive"], positiveIds)
                        collectTextEncoderNodes(root, inputs["negative"], negativeIds)
                    }
                }
            }
        }

        // Prevent a node reached by both branches from being overwritten by negative text.
        negativeIds.removeAll(positiveIds)
        return positiveIds to negativeIds
    }

    private fun collectTextEncoderNodes(
        root: JsonObject,
        input: JsonElement?,
        targetIds: MutableSet<String>,
        visited: MutableSet<String> = mutableSetOf(),
        depth: Int = 0,
    ) {
        if (depth > MAX_CONDITIONING_TRACE_DEPTH) return
        val nodeId = extractLinkNodeId(input) ?: return
        if (!visited.add(nodeId)) return
        val node = root[nodeId] as? JsonObject ?: return
        val classType = node.classType()
        val inputs = node["inputs"] as? JsonObject ?: return

        when (classType) {
            "ConditioningZeroOut" -> return
            "CLIPTextEncode", "CLIPTextEncodeFlux", "CLIPTextEncodeSDXL" -> {
                targetIds.add(nodeId)
            }
            "FluxGuidance", "ConditioningSetArea", "ConditioningSetMask", "ConditioningSetTimestepRange" -> {
                collectTextEncoderNodes(root, inputs["conditioning"], targetIds, visited, depth + 1)
            }
            "ConditioningCombine", "ConditioningConcat", "ConditioningAverage" -> {
                collectTextEncoderNodes(root, inputs["conditioning_1"] ?: inputs["conditioning_to"], targetIds, visited, depth + 1)
                collectTextEncoderNodes(root, inputs["conditioning_2"] ?: inputs["conditioning_from"], targetIds, visited, depth + 1)
            }
            "ControlNetApply", "ControlNetApplyAdvanced" -> {
                collectTextEncoderNodes(root, inputs["conditioning"] ?: inputs["positive"], targetIds, visited, depth + 1)
            }
            else -> {
                if (inputs["text"].isJsonString() || inputs["prompt"].isJsonString()) {
                    targetIds.add(nodeId)
                } else {
                    val upstream = inputs["conditioning"] ?: inputs["conditioning_1"]
                    if (upstream != null) {
                        collectTextEncoderNodes(root, upstream, targetIds, visited, depth + 1)
                    }
                }
            }
        }
    }

    private fun patchTextEncoderInputs(
        classType: String,
        inputs: MutableMap<String, JsonElement>,
        text: String,
    ): Boolean {
        var modified = false
        when (classType) {
            "CLIPTextEncode" -> {
                if (patchIfString(inputs, "text", text)) modified = true
            }
            "CLIPTextEncodeFlux" -> {
                if (patchIfString(inputs, "t5xxl", text)) modified = true
                if (patchIfString(inputs, "clip_l", text)) modified = true
            }
            "CLIPTextEncodeSDXL" -> {
                if (patchIfString(inputs, "text_g", text)) modified = true
                if (patchIfString(inputs, "text_l", text)) modified = true
            }
            else -> {
                if (patchIfString(inputs, "text", text)) {
                    modified = true
                } else if (patchIfString(inputs, "prompt", text)) {
                    modified = true
                }
            }
        }
        return modified
    }

    private fun patchIfNumber(
        inputs: MutableMap<String, JsonElement>,
        key: String,
        newValue: JsonElement,
    ): Boolean {
        if (!inputs[key].isJsonNumber()) return false
        inputs[key] = newValue
        return true
    }

    private fun patchIfString(
        inputs: MutableMap<String, JsonElement>,
        key: String,
        newValue: String,
    ): Boolean {
        if (!inputs[key].isJsonString()) return false
        inputs[key] = JsonPrimitive(newValue)
        return true
    }

    private fun JsonElement?.isJsonNumber(): Boolean {
        val prim = this as? JsonPrimitive ?: return false
        if (prim.isString || prim is JsonNull) return false
        return prim.longOrNull != null || prim.doubleOrNull?.isFinite() == true
    }

    private fun JsonElement?.isJsonString(): Boolean {
        val prim = this as? JsonPrimitive ?: return false
        return prim.isString && prim !is JsonNull
    }

    private fun extractLinkNodeId(element: JsonElement?): String? {
        val arr = element as? JsonArray ?: return null
        if (arr.size < 2) return null
        return (arr[0] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.classType(): String =
        (this["class_type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
