package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.GenerationRequest
import com.mokidor.atelierp.domain.parser.ComfyPromptGraphParser
import com.mokidor.atelierp.domain.parser.JsonSanitizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.random.Random

/**
 * In-place patcher for captured original ComfyUI API workflow graphs (`workflowApiJson`).
 *
 * - When [GenerationRequest.patchOriginalWorkflow] is `false`, validates and returns the
 *   original workflow graph 100% verbatim without mutating any node.
 * - When [GenerationRequest.patchOriginalWorkflow] is `true`, updates seed, sampler params,
 *   traced positive/negative text encoders, empty latent dimensions/batch size, and img2img
 *   `LoadImage` inputs in place while preserving all custom nodes and connections.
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
            val originalSeed = ComfyPromptGraphParser.parsePromptObject(root)?.seed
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
        val steps = request.steps.coerceAtLeast(1)
        val denoise = request.denoise.toDouble().coerceIn(0.0, 1.0)

        val patchedNodes = LinkedHashMap<String, JsonElement>(root.size)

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

            when (classType) {
                "KSampler", "KSamplerAdvanced" -> {
                    if (patchIfScalar(newInputs, "seed", seedLiteral)) modified = true
                    if (patchIfScalar(newInputs, "noise_seed", seedLiteral)) modified = true
                    if (patchIfScalar(newInputs, "steps", JsonPrimitive(steps))) modified = true
                    if (patchIfScalar(newInputs, "cfg", JsonPrimitive(request.cfg))) modified = true
                    if (request.sampler.isNotBlank() &&
                        patchIfScalar(newInputs, "sampler_name", JsonPrimitive(request.sampler))
                    ) {
                        modified = true
                    }
                    if (request.scheduler.isNotBlank() &&
                        patchIfScalar(newInputs, "scheduler", JsonPrimitive(request.scheduler))
                    ) {
                        modified = true
                    }
                    if (hasImg2Img && patchIfScalar(newInputs, "denoise", JsonPrimitive(denoise))) {
                        modified = true
                    }
                }
                "RandomNoise" -> {
                    if (patchIfScalar(newInputs, "noise_seed", seedLiteral)) {
                        modified = true
                    } else if (patchIfScalar(newInputs, "seed", seedLiteral)) {
                        modified = true
                    }
                }
                "KSamplerSelect" -> {
                    if (request.sampler.isNotBlank() &&
                        patchIfScalar(newInputs, "sampler_name", JsonPrimitive(request.sampler))
                    ) {
                        modified = true
                    }
                }
                in schedulerNodeTypes -> {
                    if (patchIfScalar(newInputs, "steps", JsonPrimitive(steps))) modified = true
                    if (request.scheduler.isNotBlank() &&
                        patchIfScalar(newInputs, "scheduler", JsonPrimitive(request.scheduler))
                    ) {
                        modified = true
                    }
                    if (hasImg2Img && patchIfScalar(newInputs, "denoise", JsonPrimitive(denoise))) {
                        modified = true
                    }
                }
                "CLIPTextEncode", "CLIPTextEncodeFlux", "CLIPTextEncodeSDXL" -> {
                    val targetText = when {
                        nodeId in positiveNodeIds -> request.positivePrompt
                        nodeId in negativeNodeIds -> request.negativePrompt
                        else -> null
                    }
                    if (targetText != null) {
                        modified = patchTextEncoderInputs(classType, newInputs, targetText) || modified
                    }
                }
                in emptyLatentNodeTypes -> {
                    if (patchIfScalar(newInputs, "width", JsonPrimitive(request.width))) modified = true
                    if (patchIfScalar(newInputs, "height", JsonPrimitive(request.height))) modified = true
                    if (patchIfScalar(newInputs, "batch_size", JsonPrimitive(batchSize))) modified = true
                }
                "LoadImage" -> {
                    if (hasImg2Img && patchIfScalar(newInputs, "image", JsonPrimitive(uploadedImage))) {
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

        return BuiltComfyWorkflow(
            promptGraph = JsonObject(patchedNodes),
            actualSeed = actualSeed,
        )
    }

    private fun parseApiWorkflowObject(raw: String): JsonObject {
        val parsed = runCatching { strictJson.parseToJsonElement(raw) }.getOrElse { firstErr ->
            val sanitized = JsonSanitizer.sanitizeNonStandardJson(raw)
            runCatching { strictJson.parseToJsonElement(sanitized) }.getOrElse { secondErr ->
                throw AppError.InvalidWorkflowJson(
                    details = (secondErr.message ?: firstErr.message)?.take(160).orEmpty(),
                    cause = secondErr,
                )
            }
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
    ) {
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
                collectTextEncoderNodes(root, inputs["conditioning"], targetIds, visited)
            }
            "ConditioningCombine", "ConditioningConcat", "ConditioningAverage" -> {
                collectTextEncoderNodes(root, inputs["conditioning_1"] ?: inputs["conditioning_to"], targetIds, visited)
                collectTextEncoderNodes(root, inputs["conditioning_2"] ?: inputs["conditioning_from"], targetIds, visited)
            }
            "ControlNetApply", "ControlNetApplyAdvanced" -> {
                collectTextEncoderNodes(root, inputs["conditioning"] ?: inputs["positive"], targetIds, visited)
            }
            else -> {
                val upstream = inputs["conditioning"] ?: inputs["conditioning_1"]
                if (upstream != null) {
                    collectTextEncoderNodes(root, upstream, targetIds, visited)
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
        val primitive = JsonPrimitive(text)
        when (classType) {
            "CLIPTextEncode" -> {
                if (patchIfScalar(inputs, "text", primitive)) modified = true
            }
            "CLIPTextEncodeFlux" -> {
                if (patchIfScalar(inputs, "t5xxl", primitive)) modified = true
                if (patchIfScalar(inputs, "clip_l", primitive)) modified = true
            }
            "CLIPTextEncodeSDXL" -> {
                if (patchIfScalar(inputs, "text_g", primitive)) modified = true
                if (patchIfScalar(inputs, "text_l", primitive)) modified = true
            }
        }
        return modified
    }

    private fun patchIfScalar(
        inputs: MutableMap<String, JsonElement>,
        key: String,
        newValue: JsonElement,
    ): Boolean {
        val current = inputs[key] ?: return false
        if (current is JsonArray) return false // Never break node link arrays ["nodeId", slot]
        inputs[key] = newValue
        return true
    }

    private fun extractLinkNodeId(element: JsonElement?): String? {
        val arr = element as? JsonArray ?: return null
        if (arr.size < 2) return null
        return (arr[0] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
    }

    private fun JsonObject.classType(): String =
        (this["class_type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
