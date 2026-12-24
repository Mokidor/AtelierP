package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.GenerationMode
import com.mokidor.atelierp.domain.model.GenerationRequest
import com.mokidor.atelierp.domain.model.LoraSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.random.Random

/**
 * Result of building a ComfyUI `/api/prompt` API graph, carrying both the JSON payload
 * and the exact resolved 64-bit seed string.
 */
data class BuiltComfyWorkflow(
    val promptGraph: JsonObject,
    val actualSeed: String,
) {
    fun toJsonString(): String = promptGraph.toString()
}

/**
 * Pure-Kotlin builder generating valid ComfyUI `/api/prompt` API graphs for all 5 AtelierP
 * generation modes, supporting both txt2img and img2img (with batch replication) and
 * sequential multi-LoRA chaining.
 */
object ComfyWorkflowBuilder {

    const val Z_IMAGE_TURBO_LOCKED_CFG: Double = 1.0
    const val DEFAULT_Z_IMAGE_SHIFT: Float = 3.0f
    const val DEFAULT_FLUX_GUIDANCE: Float = 3.5f
    const val DEFAULT_SAVE_PREFIX: String = "AtelierP"

    const val PLACEHOLDER_POSITIVE = "{{POSITIVE}}"
    const val PLACEHOLDER_NEGATIVE = "{{NEGATIVE}}"
    const val PLACEHOLDER_SEED = "{{SEED}}"
    const val PLACEHOLDER_WIDTH = "{{WIDTH}}"
    const val PLACEHOLDER_HEIGHT = "{{HEIGHT}}"
    const val PLACEHOLDER_STEPS = "{{STEPS}}"
    const val PLACEHOLDER_CFG = "{{CFG}}"
    const val PLACEHOLDER_BATCH_SIZE = "{{BATCH_SIZE}}"
    const val PLACEHOLDER_SAMPLER = "{{SAMPLER}}"
    const val PLACEHOLDER_SCHEDULER = "{{SCHEDULER}}"
    const val PLACEHOLDER_IMAGE = "{{IMAGE}}"
    const val PLACEHOLDER_DENOISE = "{{DENOISE}}"

    private val strictJson = Json {
        ignoreUnknownKeys = false
    }

    /**
     * Builds a ComfyUI `/api/prompt` API workflow for the given [request].
     *
     * @throws AppError.UiWorkflowFormatError when a custom template uses ComfyUI UI graph format (`nodes`/`links`).
     * @throws AppError.InvalidWorkflowJson when a custom template is missing or syntactically invalid JSON.
     */
    fun build(
        request: GenerationRequest,
        random: Random = Random.Default,
    ): BuiltComfyWorkflow {
        val actualSeed = resolveSeed(request.seed, random)
        val graph = when (request.mode) {
            GenerationMode.Z_IMAGE_TURBO -> buildZImageTurbo(request, actualSeed)
            GenerationMode.FLUX_KREA -> buildFluxKrea(request, actualSeed)
            GenerationMode.ANIME_SDXL_CHECKPOINT -> buildAnimeSdxlCheckpoint(request, actualSeed)
            GenerationMode.GENERIC_DIT -> buildGenericDit(request, actualSeed)
            GenerationMode.CUSTOM_TEMPLATE -> {
                val raw = request.customTemplateJson?.trim().orEmpty()
                if (raw.isNotEmpty() && !containsKnownPlaceholder(raw)) {
                    return ComfyWorkflowPatcher.patch(raw, request, random)
                }
                buildCustomTemplate(request, actualSeed)
            }
        }
        return BuiltComfyWorkflow(promptGraph = graph, actualSeed = actualSeed)
    }

    private fun containsKnownPlaceholder(template: String): Boolean =
        knownPlaceholders.any { template.contains(it) }

    private val knownPlaceholders = listOf(
        PLACEHOLDER_POSITIVE,
        PLACEHOLDER_NEGATIVE,
        PLACEHOLDER_SEED,
        PLACEHOLDER_WIDTH,
        PLACEHOLDER_HEIGHT,
        PLACEHOLDER_STEPS,
        PLACEHOLDER_CFG,
        PLACEHOLDER_BATCH_SIZE,
        PLACEHOLDER_SAMPLER,
        PLACEHOLDER_SCHEDULER,
        PLACEHOLDER_IMAGE,
        PLACEHOLDER_DENOISE,
    )

    /**
     * Resolves a user seed string into a valid unsigned 64-bit integer string (`0..18446744073709551615`).
     * Blank, `-1`, `"random"`, non-numeric, or uint64-overflow inputs produce a fresh random positive 63-bit seed.
     */
    fun resolveSeed(seedInput: String, random: Random = Random.Default): String {
        val trimmed = seedInput.trim()
        if (trimmed.isNotEmpty() &&
            trimmed != "-1" &&
            !trimmed.equals("random", ignoreCase = true) &&
            trimmed.all { it in '0'..'9' }
        ) {
            val parsed = trimmed.toULongOrNull()
            if (parsed != null) {
                return parsed.toString()
            }
        }
        return random.nextLong(1L, Long.MAX_VALUE).toString()
    }

    /**
     * Validates a custom API prompt template JSON before saving.
     * Rejects UI-format workflows containing top-level `nodes` or `links`.
     */
    fun validateCustomTemplate(templateJson: String): Result<Unit> = runCatching {
        val dummyRequest = GenerationRequest(
            serverId = "validation",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "test",
            negativePrompt = "",
            seed = "1",
            customTemplateJson = templateJson,
        )
        buildCustomTemplate(dummyRequest, "1")
        Unit
    }

    /**
     * Mode 1: Z-Image-Turbo
     * UNETLoader + CLIPLoader(type="lumina2") + VAELoader + ModelSamplingAuraFlow +
     * ConditioningZeroOut(negative) + LOCKED cfg = 1.0.
     */
    private fun buildZImageTurbo(request: GenerationRequest, actualSeed: String): JsonObject {
        val g = GraphBuilder()

        var modelRef = g.link(
            g.addNode("UNETLoader") {
                put("unet_name", request.unetName)
                put("weight_dtype", "default")
            },
            0,
        )
        val clipRef = g.link(
            g.addNode("CLIPLoader") {
                put("clip_name", request.clipName1)
                put("type", "lumina2")
                put("device", "default")
            },
            0,
        )
        val vaeRef = g.link(
            g.addNode("VAELoader") {
                put("vae_name", request.vaeName)
            },
            0,
        )

        modelRef = chainModelOnlyLoras(g, modelRef, request.loras)

        modelRef = g.link(
            g.addNode("ModelSamplingAuraFlow") {
                put("model", modelRef)
                put("shift", (request.shift?.takeIf { it.isFinite() } ?: DEFAULT_Z_IMAGE_SHIFT).toDouble())
            },
            0,
        )

        val positiveRef = g.link(
            g.addNode("CLIPTextEncode") {
                put("text", request.positivePrompt)
                put("clip", clipRef)
            },
            0,
        )
        val negativeRef = g.link(
            g.addNode("ConditioningZeroOut") {
                put("conditioning", positiveRef)
            },
            0,
        )

        val (latentRef, effectiveDenoise) = buildLatentInput(
            g = g,
            request = request,
            vaeRef = vaeRef,
            useSd3Latent = true,
        )

        val sampledRef = g.link(
            g.addNode("KSampler") {
                put("model", modelRef)
                put("positive", positiveRef)
                put("negative", negativeRef)
                put("latent_image", latentRef)
                put("seed", numericLiteral(actualSeed))
                put("steps", request.steps.coerceAtLeast(1))
                put("cfg", Z_IMAGE_TURBO_LOCKED_CFG)
                put("sampler_name", request.sampler)
                put("scheduler", request.scheduler)
                put("denoise", effectiveDenoise)
            },
            0,
        )

        appendDecodeAndSave(g, sampledRef, vaeRef)
        return g.build()
    }

    /**
     * Mode 2: FLUX Krea
     * UNETLoader + DualCLIPLoader(type="flux") + VAELoader + FluxGuidance + ConditioningZeroOut.
     */
    private fun buildFluxKrea(request: GenerationRequest, actualSeed: String): JsonObject {
        val g = GraphBuilder()

        var modelRef = g.link(
            g.addNode("UNETLoader") {
                put("unet_name", request.unetName)
                put("weight_dtype", "default")
            },
            0,
        )
        var clipRef = g.link(
            g.addNode("DualCLIPLoader") {
                put("clip_name1", request.clipName1)
                put("clip_name2", request.clipName2)
                put("type", "flux")
                put("device", "default")
            },
            0,
        )
        val vaeRef = g.link(
            g.addNode("VAELoader") {
                put("vae_name", request.vaeName)
            },
            0,
        )

        val chained = chainModelAndClipLoras(g, modelRef, clipRef, request.loras)
        modelRef = chained.first
        clipRef = chained.second

        request.shift?.takeIf { it.isFinite() }?.let { shiftVal ->
            modelRef = g.link(
                g.addNode("ModelSamplingAuraFlow") {
                    put("model", modelRef)
                    put("shift", shiftVal.toDouble())
                },
                0,
            )
        }

        val posEncodedRef = g.link(
            g.addNode("CLIPTextEncode") {
                put("text", request.positivePrompt)
                put("clip", clipRef)
            },
            0,
        )
        val positiveRef = g.link(
            g.addNode("FluxGuidance") {
                put("conditioning", posEncodedRef)
                put("guidance", (request.guidance?.takeIf { it.isFinite() } ?: DEFAULT_FLUX_GUIDANCE).toDouble())
            },
            0,
        )
        val negativeRef = g.link(
            g.addNode("ConditioningZeroOut") {
                put("conditioning", posEncodedRef)
            },
            0,
        )

        val (latentRef, effectiveDenoise) = buildLatentInput(
            g = g,
            request = request,
            vaeRef = vaeRef,
            useSd3Latent = true,
        )

        val sampledRef = g.link(
            g.addNode("KSampler") {
                put("model", modelRef)
                put("positive", positiveRef)
                put("negative", negativeRef)
                put("latent_image", latentRef)
                put("seed", numericLiteral(actualSeed))
                put("steps", request.steps.coerceAtLeast(1))
                put("cfg", finiteDouble(request.cfg, 1.0))
                put("sampler_name", request.sampler)
                put("scheduler", request.scheduler)
                put("denoise", effectiveDenoise)
            },
            0,
        )

        appendDecodeAndSave(g, sampledRef, vaeRef)
        return g.build()
    }

    /**
     * Mode 3: Anime / SDXL Checkpoint
     * CheckpointLoaderSimple + optional VAELoader + chained LoraLoader + CLIPSetLastLayer +
     * full positive & negative CLIPTextEncode.
     */
    private fun buildAnimeSdxlCheckpoint(request: GenerationRequest, actualSeed: String): JsonObject {
        val g = GraphBuilder()

        val ckptNodeId = g.addNode("CheckpointLoaderSimple") {
            put("ckpt_name", request.checkpointName)
        }
        var modelRef = g.link(ckptNodeId, 0)
        var clipRef = g.link(ckptNodeId, 1)
        var vaeRef = g.link(ckptNodeId, 2)

        if (request.vaeName.isNotBlank()) {
            vaeRef = g.link(
                g.addNode("VAELoader") {
                    put("vae_name", request.vaeName)
                },
                0,
            )
        }

        val chained = chainModelAndClipLoras(g, modelRef, clipRef, request.loras)
        modelRef = chained.first
        clipRef = chained.second

        clipRef = g.link(
            g.addNode("CLIPSetLastLayer") {
                put("clip", clipRef)
                put("stop_at_clip_layer", normalizeClipSkip(request.clipSkip))
            },
            0,
        )

        val positiveRef = g.link(
            g.addNode("CLIPTextEncode") {
                put("text", request.positivePrompt)
                put("clip", clipRef)
            },
            0,
        )
        val negativeRef = g.link(
            g.addNode("CLIPTextEncode") {
                put("text", request.negativePrompt)
                put("clip", clipRef)
            },
            0,
        )

        val (latentRef, effectiveDenoise) = buildLatentInput(
            g = g,
            request = request,
            vaeRef = vaeRef,
            useSd3Latent = false,
        )

        val sampledRef = g.link(
            g.addNode("KSampler") {
                put("model", modelRef)
                put("positive", positiveRef)
                put("negative", negativeRef)
                put("latent_image", latentRef)
                put("seed", numericLiteral(actualSeed))
                put("steps", request.steps.coerceAtLeast(1))
                put("cfg", finiteDouble(request.cfg, 7.0))
                put("sampler_name", request.sampler)
                put("scheduler", request.scheduler)
                put("denoise", effectiveDenoise)
            },
            0,
        )

        appendDecodeAndSave(g, sampledRef, vaeRef)
        return g.build()
    }

    /**
     * Mode 4: Generic DiT
     * UNETLoader + CLIPLoader or DualCLIPLoader (using server's live clipType) + VAELoader +
     * optional ModelSamplingAuraFlow(shift) + optional FluxGuidance(guidance) +
     * negative prompt toggle (CLIPTextEncode vs ConditioningZeroOut).
     */
    private fun buildGenericDit(request: GenerationRequest, actualSeed: String): JsonObject {
        val g = GraphBuilder()

        var modelRef = g.link(
            g.addNode("UNETLoader") {
                put("unet_name", request.unetName)
                put("weight_dtype", "default")
            },
            0,
        )

        val resolvedClipType = request.clipType.ifBlank { "sd3" }
        var clipRef = if (request.useDualClip) {
            g.link(
                g.addNode("DualCLIPLoader") {
                    put("clip_name1", request.clipName1)
                    put("clip_name2", request.clipName2)
                    put("type", resolvedClipType)
                    put("device", "default")
                },
                0,
            )
        } else {
            g.link(
                g.addNode("CLIPLoader") {
                    put("clip_name", request.clipName1)
                    put("type", resolvedClipType)
                    put("device", "default")
                },
                0,
            )
        }

        val vaeRef = g.link(
            g.addNode("VAELoader") {
                put("vae_name", request.vaeName)
            },
            0,
        )

        val chained = chainModelAndClipLoras(g, modelRef, clipRef, request.loras)
        modelRef = chained.first
        clipRef = chained.second

        request.shift?.takeIf { it.isFinite() }?.let { shiftVal ->
            modelRef = g.link(
                g.addNode("ModelSamplingAuraFlow") {
                    put("model", modelRef)
                    put("shift", shiftVal.toDouble())
                },
                0,
            )
        }

        val posEncodedRef = g.link(
            g.addNode("CLIPTextEncode") {
                put("text", request.positivePrompt)
                put("clip", clipRef)
            },
            0,
        )

        val validGuidance = request.guidance?.takeIf { it.isFinite() }
        val positiveRef = if (validGuidance != null) {
            g.link(
                g.addNode("FluxGuidance") {
                    put("conditioning", posEncodedRef)
                    put("guidance", validGuidance.toDouble())
                },
                0,
            )
        } else {
            posEncodedRef
        }

        val negativeRef = if (request.useNegativePrompt) {
            g.link(
                g.addNode("CLIPTextEncode") {
                    put("text", request.negativePrompt)
                    put("clip", clipRef)
                },
                0,
            )
        } else {
            g.link(
                g.addNode("ConditioningZeroOut") {
                    put("conditioning", posEncodedRef)
                },
                0,
            )
        }

        val (latentRef, effectiveDenoise) = buildLatentInput(
            g = g,
            request = request,
            vaeRef = vaeRef,
            useSd3Latent = true,
        )

        val sampledRef = g.link(
            g.addNode("KSampler") {
                put("model", modelRef)
                put("positive", positiveRef)
                put("negative", negativeRef)
                put("latent_image", latentRef)
                put("seed", numericLiteral(actualSeed))
                put("steps", request.steps.coerceAtLeast(1))
                put("cfg", finiteDouble(request.cfg, 1.0))
                put("sampler_name", request.sampler)
                put("scheduler", request.scheduler)
                put("denoise", effectiveDenoise)
            },
            0,
        )

        appendDecodeAndSave(g, sampledRef, vaeRef)
        return g.build()
    }

    /**
     * Mode 5: Custom API Prompt Template
     * Rejects UI workflow JSON (`nodes` / `links`) and safely substitutes all 12 placeholders.
     */
    private fun buildCustomTemplate(request: GenerationRequest, actualSeed: String): JsonObject {
        val rawTemplate = request.customTemplateJson?.trim().orEmpty()
        if (rawTemplate.isEmpty()) {
            throw AppError.InvalidWorkflowJson(details = "自定义模板内容为空")
        }

        if (!rawTemplate.contains("{{")) {
            val parsed = try {
                strictJson.parseToJsonElement(rawTemplate)
            } catch (e: Exception) {
                throw AppError.InvalidWorkflowJson(
                    details = e.message?.take(160).orEmpty(),
                    cause = e,
                )
            }
            val rootObj = parsed as? JsonObject
                ?: throw AppError.InvalidWorkflowJson(details = "根节点必须是 JSON 对象（以节点 ID 为键）")
            if (isUiWorkflowObject(rootObj)) {
                throw AppError.UiWorkflowFormatError()
            }
            if (rootObj.isEmpty()) {
                throw AppError.InvalidWorkflowJson(details = "工作流模板不包含任何节点")
            }
            return rootObj
        }

        // Fast-check when raw template is already parseable JSON to catch UI format immediately.
        runCatching { strictJson.parseToJsonElement(rawTemplate) }.getOrNull()?.let { preParsed ->
            if (preParsed is JsonObject && isUiWorkflowObject(preParsed)) {
                throw AppError.UiWorkflowFormatError()
            }
        }

        val stringValues = mapOf(
            PLACEHOLDER_POSITIVE to request.positivePrompt,
            PLACEHOLDER_NEGATIVE to request.negativePrompt,
            PLACEHOLDER_SAMPLER to request.sampler,
            PLACEHOLDER_SCHEDULER to request.scheduler,
            PLACEHOLDER_IMAGE to request.uploadedImageName.orEmpty(),
        )

        val safeDenoise = finiteDouble(request.denoise.toDouble(), 1.0).coerceIn(0.0, 1.0)
        val numericValues = mapOf(
            PLACEHOLDER_SEED to actualSeed,
            PLACEHOLDER_WIDTH to request.width.toString(),
            PLACEHOLDER_HEIGHT to request.height.toString(),
            PLACEHOLDER_STEPS to request.steps.coerceAtLeast(1).toString(),
            PLACEHOLDER_CFG to formatJsonDouble(request.cfg),
            PLACEHOLDER_BATCH_SIZE to request.batchSize.coerceAtLeast(1).toString(),
            PLACEHOLDER_DENOISE to formatJsonDouble(safeDenoise),
        )

        val substituted = substitutePlaceholdersJsonAware(
            template = rawTemplate,
            stringValues = stringValues,
            numericValues = numericValues,
        )

        val parsed = try {
            strictJson.parseToJsonElement(substituted)
        } catch (e: Exception) {
            throw AppError.InvalidWorkflowJson(
                details = e.message?.take(160).orEmpty(),
                cause = e,
            )
        }

        val rootObj = parsed as? JsonObject
            ?: throw AppError.InvalidWorkflowJson(details = "根节点必须是 JSON 对象（以节点 ID 为键）")

        if (isUiWorkflowObject(rootObj)) {
            throw AppError.UiWorkflowFormatError()
        }

        if (rootObj.isEmpty()) {
            throw AppError.InvalidWorkflowJson(details = "工作流模板不包含任何节点")
        }

        return rootObj
    }

    private fun isUiWorkflowObject(obj: JsonObject): Boolean =
        obj.containsKey("nodes") || obj.containsKey("links")

    /**
     * Single-pass JSON-aware placeholder substitution:
     * - Inside a JSON string literal:
     *   - If the entire string literal matches a numeric placeholder (e.g. `"{{SEED}}"`),
     *     emits an unquoted JSON number so ComfyUI receives a numeric type.
     *   - Otherwise replaces any placeholders inside the string using RFC-8259 JSON string escaping.
     * - Outside a JSON string literal:
     *   - Replaces numeric placeholders with raw JSON numbers.
     *   - Replaces string placeholders with full JSON-quoted escaped strings.
     */
    private fun substitutePlaceholdersJsonAware(
        template: String,
        stringValues: Map<String, String>,
        numericValues: Map<String, String>,
    ): String {
        val out = StringBuilder(template.length + 128)
        var i = 0
        val len = template.length

        while (i < len) {
            val ch = template[i]
            if (ch == '"') {
                val contentStart = i + 1
                var j = contentStart
                var escaped = false
                while (j < len) {
                    val c = template[j]
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        break
                    }
                    j++
                }
                if (j >= len) {
                    // Unterminated string; emit rest and let strict JSON parser throw InvalidWorkflowJson.
                    out.append(template, i, len)
                    break
                }
                val rawInner = template.substring(contentStart, j)
                val wholeNumeric = numericValues[rawInner]
                if (wholeNumeric != null) {
                    out.append(wholeNumeric)
                } else {
                    out.append('"')
                    out.append(replaceInlineInsideJsonString(rawInner, stringValues, numericValues))
                    out.append('"')
                }
                i = j + 1
            } else if (ch == '{' && i + 1 < len && template[i + 1] == '{') {
                val closeIdx = template.indexOf("}}", startIndex = i + 2)
                if (closeIdx > i) {
                    val token = template.substring(i, closeIdx + 2)
                    val numVal = numericValues[token]
                    val strVal = stringValues[token]
                    when {
                        numVal != null -> {
                            out.append(numVal)
                            i = closeIdx + 2
                        }
                        strVal != null -> {
                            out.append(Json.encodeToString(strVal))
                            i = closeIdx + 2
                        }
                        else -> {
                            out.append(ch)
                            i++
                        }
                    }
                } else {
                    out.append(ch)
                    i++
                }
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    private val placeholderTokenRegex = Regex("""\{\{[A-Z_]+\}\}""")

    private fun replaceInlineInsideJsonString(
        rawInner: String,
        stringValues: Map<String, String>,
        numericValues: Map<String, String>,
    ): String {
        if (!rawInner.contains("{{")) return rawInner
        return placeholderTokenRegex.replace(rawInner) { match ->
            val token = match.value
            when {
                stringValues.containsKey(token) -> escapeForJsonStringContent(stringValues.getValue(token))
                numericValues.containsKey(token) -> numericValues.getValue(token)
                else -> token
            }
        }
    }

    private fun escapeForJsonStringContent(value: String): String {
        val quoted = Json.encodeToString(value)
        return quoted.substring(1, quoted.length - 1)
    }

    private fun chainModelAndClipLoras(
        g: GraphBuilder,
        initialModel: JsonArray,
        initialClip: JsonArray,
        loras: List<LoraSpec>,
    ): Pair<JsonArray, JsonArray> {
        var modelRef = initialModel
        var clipRef = initialClip
        for (lora in loras) {
            val name = lora.name.trim()
            if (name.isEmpty()) continue
            val nodeId = g.addNode("LoraLoader") {
                put("model", modelRef)
                put("clip", clipRef)
                put("lora_name", name)
                put("strength_model", finiteDouble(lora.strengthModel.toDouble(), 1.0))
                put("strength_clip", finiteDouble(lora.strengthClip.toDouble(), 1.0))
            }
            modelRef = g.link(nodeId, 0)
            clipRef = g.link(nodeId, 1)
        }
        return modelRef to clipRef
    }

    private fun chainModelOnlyLoras(
        g: GraphBuilder,
        initialModel: JsonArray,
        loras: List<LoraSpec>,
    ): JsonArray {
        var modelRef = initialModel
        for (lora in loras) {
            val name = lora.name.trim()
            if (name.isEmpty()) continue
            val nodeId = g.addNode("LoraLoaderModelOnly") {
                put("model", modelRef)
                put("lora_name", name)
                put("strength_model", finiteDouble(lora.strengthModel.toDouble(), 1.0))
            }
            modelRef = g.link(nodeId, 0)
        }
        return modelRef
    }

    private fun buildLatentInput(
        g: GraphBuilder,
        request: GenerationRequest,
        vaeRef: JsonArray,
        useSd3Latent: Boolean,
    ): Pair<JsonArray, Double> {
        val batchSize = request.batchSize.coerceAtLeast(1)
        val uploadedImage = request.uploadedImageName?.trim().orEmpty()

        return if (uploadedImage.isNotEmpty()) {
            val loadImageId = g.addNode("LoadImage") {
                put("image", uploadedImage)
                put("upload", "image")
            }
            val encodeId = g.addNode("VAEEncode") {
                put("pixels", g.link(loadImageId, 0))
                put("vae", vaeRef)
            }
            val latentRef = if (batchSize > 1) {
                val repeatId = g.addNode("RepeatLatentBatch") {
                    put("samples", g.link(encodeId, 0))
                    put("amount", batchSize)
                }
                g.link(repeatId, 0)
            } else {
                g.link(encodeId, 0)
            }
            latentRef to finiteDouble(request.denoise.toDouble(), 1.0).coerceIn(0.0, 1.0)
        } else {
            val nodeClass = if (useSd3Latent) "EmptySD3LatentImage" else "EmptyLatentImage"
            val emptyId = g.addNode(nodeClass) {
                put("width", request.width)
                put("height", request.height)
                put("batch_size", batchSize)
            }
            g.link(emptyId, 0) to 1.0
        }
    }

    private fun appendDecodeAndSave(
        g: GraphBuilder,
        sampledLatentRef: JsonArray,
        vaeRef: JsonArray,
    ) {
        val decodeId = g.addNode("VAEDecode") {
            put("samples", sampledLatentRef)
            put("vae", vaeRef)
        }
        g.addNode("SaveImage") {
            put("images", g.link(decodeId, 0))
            put("filename_prefix", DEFAULT_SAVE_PREFIX)
        }
    }

    private fun normalizeClipSkip(clipSkip: Int): Int =
        if (clipSkip == 0) -1 else -abs(clipSkip)

    private fun numericLiteral(rawNumber: String): JsonElement =
        strictJson.parseToJsonElement(rawNumber)

    private fun finiteDouble(value: Double, fallback: Double): Double =
        if (value.isFinite()) value else fallback

    private fun formatJsonDouble(value: Double): String =
        finiteDouble(value, 1.0).toString()

    private class GraphBuilder {
        private var nextId = 1
        private val nodes = LinkedHashMap<String, JsonObject>()

        fun addNode(classType: String, inputsBlock: JsonObjectBuilder.() -> Unit): String {
            val id = (nextId++).toString()
            nodes[id] = buildJsonObject {
                put("class_type", classType)
                put("inputs", buildJsonObject(inputsBlock))
            }
            return id
        }

        fun link(nodeId: String, outputIndex: Int = 0): JsonArray = buildJsonArray {
            add(strictJson.parseToJsonElement(Json.encodeToString(nodeId)))
            add(strictJson.parseToJsonElement(outputIndex.toString()))
        }

        fun build(): JsonObject = JsonObject(nodes)
    }
}
