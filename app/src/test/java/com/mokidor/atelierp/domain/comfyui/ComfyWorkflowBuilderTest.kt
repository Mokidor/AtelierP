package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.GenerationMode
import com.mokidor.atelierp.domain.model.GenerationRequest
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.parser.ComfyPromptGraphParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class ComfyWorkflowBuilderTest {

    @Test
    fun `Z_IMAGE_TURBO locks cfg to 1_0 and wires lumina2, AuraFlow, and ConditioningZeroOut`() {
        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.Z_IMAGE_TURBO,
            positivePrompt = "ceramic tea set on oak table",
            negativePrompt = "this should be ignored by zero-out",
            unetName = "z_image_turbo_bf16.safetensors",
            clipName1 = "qwen_3_4b.safetensors",
            vaeName = "ae.safetensors",
            loras = listOf(LoraSpec("z_detail.safetensors", strengthModel = 0.7f)),
            seed = "9007199254740999",
            steps = 8,
            cfg = 7.5, // MUST be overridden to 1.0
            sampler = "euler",
            scheduler = "simple",
            width = 1024,
            height = 1024,
            shift = 3.5f,
        )

        val built = ComfyWorkflowBuilder.build(request)
        val graph = built.promptGraph
        assertEquals("9007199254740999", built.actualSeed)

        val unet = findSingleNode(graph, "UNETLoader")
        assertEquals("z_image_turbo_bf16.safetensors", unet.inputString("unet_name"))

        val clip = findSingleNode(graph, "CLIPLoader")
        assertEquals("qwen_3_4b.safetensors", clip.inputString("clip_name"))
        assertEquals("lumina2", clip.inputString("type"))

        val lora = findSingleNode(graph, "LoraLoaderModelOnly")
        assertEquals("z_detail.safetensors", lora.inputString("lora_name"))
        assertEquals(0.7, lora.inputDouble("strength_model"), 0.001)

        val aura = findSingleNode(graph, "ModelSamplingAuraFlow")
        assertEquals(3.5, aura.inputDouble("shift"), 0.001)

        val zeroOut = findSingleNode(graph, "ConditioningZeroOut")
        assertNotNull(zeroOut)

        val latent = findSingleNode(graph, "EmptySD3LatentImage")
        assertEquals(1024, latent.inputInt("width"))
        assertEquals(1024, latent.inputInt("height"))

        val sampler = findSingleNode(graph, "KSampler")
        assertEquals(1.0, sampler.inputDouble("cfg"), 0.0001)
        assertEquals("9007199254740999", sampler.inputs()["seed"]!!.jsonPrimitive.content)
        assertFalse(sampler.inputs()["seed"]!!.jsonPrimitive.isString)
        assertEquals(8, sampler.inputInt("steps"))
        assertEquals(1.0, sampler.inputDouble("denoise"), 0.0001)

        val save = findSingleNode(graph, "SaveImage")
        assertEquals("AtelierP", save.inputString("filename_prefix"))

        // Round-trip check via ComfyPromptGraphParser
        val parsed = ComfyPromptGraphParser.parsePromptJson(built.toJsonString())!!
        assertEquals("ceramic tea set on oak table", parsed.positivePrompt)
        assertEquals("", parsed.negativePrompt)
        assertEquals("9007199254740999", parsed.seed)
        assertEquals(1.0, parsed.cfg!!, 0.0001)
    }

    @Test
    fun `FLUX_KREA uses DualCLIPLoader(flux), FluxGuidance, ConditioningZeroOut, and multi-LoRA`() {
        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.FLUX_KREA,
            positivePrompt = "alpine cabin at dusk",
            unetName = "flux1-krea.safetensors",
            clipName1 = "clip_l.safetensors",
            clipName2 = "t5xxl_fp8.safetensors",
            vaeName = "ae.safetensors",
            loras = listOf(
                LoraSpec("lora_a.safetensors", 0.8f, 0.7f),
                LoraSpec("lora_b.safetensors", 0.5f, 0.5f),
            ),
            seed = "123456",
            steps = 20,
            cfg = 1.0,
            guidance = 3.8f,
            sampler = "euler",
            scheduler = "simple",
            width = 1152,
            height = 896,
        )

        val built = ComfyWorkflowBuilder.build(request)
        val graph = built.promptGraph

        val dualClip = findSingleNode(graph, "DualCLIPLoader")
        assertEquals("clip_l.safetensors", dualClip.inputString("clip_name1"))
        assertEquals("t5xxl_fp8.safetensors", dualClip.inputString("clip_name2"))
        assertEquals("flux", dualClip.inputString("type"))

        val loras = findNodes(graph, "LoraLoader")
        assertEquals(2, loras.size)
        assertEquals("lora_a.safetensors", loras[0].second.inputString("lora_name"))
        assertEquals("lora_b.safetensors", loras[1].second.inputString("lora_name"))
        // Verify second LoRA chains from first LoRA output
        assertEquals(loras[0].first, loras[1].second.inputLinkNodeId("model"))
        assertEquals(loras[0].first, loras[1].second.inputLinkNodeId("clip"))

        val guidance = findSingleNode(graph, "FluxGuidance")
        assertEquals(3.8, guidance.inputDouble("guidance"), 0.001)

        assertNotNull(findSingleNode(graph, "ConditioningZeroOut"))
        assertNotNull(findSingleNode(graph, "EmptySD3LatentImage"))
        assertNotNull(findSingleNode(graph, "VAEDecode"))
        assertEquals("AtelierP", findSingleNode(graph, "SaveImage").inputString("filename_prefix"))
    }

    @Test
    fun `ANIME_SDXL_CHECKPOINT wires CheckpointLoaderSimple, CLIPSetLastLayer, dual prompts, and chained LoRAs`() {
        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.ANIME_SDXL_CHECKPOINT,
            positivePrompt = "1girl, starlight library",
            negativePrompt = "lowres, worst quality",
            checkpointName = "illustrious_v1.safetensors",
            clipSkip = 2, // positive user input should normalize to -2 for ComfyUI
            loras = listOf(
                LoraSpec("lineart.safetensors", 0.9f, 0.8f),
                LoraSpec("lighting.safetensors", 0.4f, 0.2f),
            ),
            seed = "777",
            steps = 28,
            cfg = 6.5,
            sampler = "dpmpp_2m",
            scheduler = "karras",
            width = 832,
            height = 1216,
            batchSize = 2,
        )

        val built = ComfyWorkflowBuilder.build(request)
        val graph = built.promptGraph

        val ckpt = findNodes(graph, "CheckpointLoaderSimple").single()
        assertEquals("illustrious_v1.safetensors", ckpt.second.inputString("ckpt_name"))

        val loras = findNodes(graph, "LoraLoader")
        assertEquals(2, loras.size)
        assertEquals(ckpt.first, loras[0].second.inputLinkNodeId("model"))
        assertEquals(loras[0].first, loras[1].second.inputLinkNodeId("model"))
        assertEquals(0.9, loras[0].second.inputDouble("strength_model"), 0.001)
        assertEquals(0.8, loras[0].second.inputDouble("strength_clip"), 0.001)
        assertEquals(0.4, loras[1].second.inputDouble("strength_model"), 0.001)
        assertEquals(0.2, loras[1].second.inputDouble("strength_clip"), 0.001)

        val clipLayer = findSingleNode(graph, "CLIPSetLastLayer")
        assertEquals(-2, clipLayer.inputInt("stop_at_clip_layer"))
        assertEquals(loras[1].first, clipLayer.inputLinkNodeId("clip"))

        val encodes = findNodes(graph, "CLIPTextEncode")
        assertEquals(2, encodes.size)
        assertEquals("1girl, starlight library", encodes[0].second.inputString("text"))
        assertEquals("lowres, worst quality", encodes[1].second.inputString("text"))

        val emptyLatent = findSingleNode(graph, "EmptyLatentImage")
        assertEquals(832, emptyLatent.inputInt("width"))
        assertEquals(1216, emptyLatent.inputInt("height"))
        assertEquals(2, emptyLatent.inputInt("batch_size"))
    }

    @Test
    fun `GENERIC_DIT respects single vs dual clip, live clipType, optional shift, optional guidance, and negative toggle`() {
        val singleClipWithNeg = ComfyWorkflowBuilder.build(
            GenerationRequest(
                serverId = "srv-1",
                mode = GenerationMode.GENERIC_DIT,
                positivePrompt = "glass sculpture",
                negativePrompt = "noisy",
                useNegativePrompt = true,
                unetName = "custom_dit.safetensors",
                clipName1 = "qwen_enc.safetensors",
                useDualClip = false,
                clipType = "qwen_image",
                vaeName = "dit_vae.safetensors",
                shift = 2.5f,
                guidance = null,
                seed = "42",
                steps = 20,
                cfg = 4.0,
            ),
        ).promptGraph

        val singleClip = findSingleNode(singleClipWithNeg, "CLIPLoader")
        assertEquals("qwen_image", singleClip.inputString("type"))
        assertTrue(findNodes(singleClipWithNeg, "DualCLIPLoader").isEmpty())
        assertEquals(2.5, findSingleNode(singleClipWithNeg, "ModelSamplingAuraFlow").inputDouble("shift"), 0.001)
        assertTrue(findNodes(singleClipWithNeg, "FluxGuidance").isEmpty())
        assertEquals(2, findNodes(singleClipWithNeg, "CLIPTextEncode").size)
        assertTrue(findNodes(singleClipWithNeg, "ConditioningZeroOut").isEmpty())

        val dualClipNoNeg = ComfyWorkflowBuilder.build(
            GenerationRequest(
                serverId = "srv-1",
                mode = GenerationMode.GENERIC_DIT,
                positivePrompt = "glass sculpture",
                negativePrompt = "ignored",
                useNegativePrompt = false,
                unetName = "custom_dit.safetensors",
                clipName1 = "clip_l.safetensors",
                clipName2 = "t5.safetensors",
                useDualClip = true,
                clipType = "sd3",
                vaeName = "dit_vae.safetensors",
                shift = null,
                guidance = 3.2f,
                seed = "42",
                steps = 20,
                cfg = 1.0,
            ),
        ).promptGraph

        val dualClip = findSingleNode(dualClipNoNeg, "DualCLIPLoader")
        assertEquals("sd3", dualClip.inputString("type"))
        assertTrue(findNodes(dualClipNoNeg, "ModelSamplingAuraFlow").isEmpty())
        assertEquals(3.2, findSingleNode(dualClipNoNeg, "FluxGuidance").inputDouble("guidance"), 0.001)
        assertEquals(1, findNodes(dualClipNoNeg, "CLIPTextEncode").size)
        assertEquals(1, findNodes(dualClipNoNeg, "ConditioningZeroOut").size)
    }

    @Test
    fun `img2img inserts LoadImage, VAEEncode, and RepeatLatentBatch only when batchSize greater than 1`() {
        val baseReq = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.ANIME_SDXL_CHECKPOINT,
            positivePrompt = "remastered portrait",
            checkpointName = "sdxl.safetensors",
            uploadedImageName = "upload_ref.png",
            denoise = 0.62f,
            seed = "99",
            batchSize = 1,
        )

        val batchOneGraph = ComfyWorkflowBuilder.build(baseReq).promptGraph
        assertEquals("upload_ref.png", findSingleNode(batchOneGraph, "LoadImage").inputString("image"))
        assertNotNull(findSingleNode(batchOneGraph, "VAEEncode"))
        assertTrue(findNodes(batchOneGraph, "RepeatLatentBatch").isEmpty())
        assertTrue(findNodes(batchOneGraph, "EmptyLatentImage").isEmpty())
        assertEquals(0.62, findSingleNode(batchOneGraph, "KSampler").inputDouble("denoise"), 0.001)

        val batchFourGraph = ComfyWorkflowBuilder.build(baseReq.copy(batchSize = 4)).promptGraph
        val repeatNode = findNodes(batchFourGraph, "RepeatLatentBatch").single()
        assertEquals(4, repeatNode.second.inputInt("amount"))
        val sampler = findSingleNode(batchFourGraph, "KSampler")
        assertEquals(repeatNode.first, sampler.inputLinkNodeId("latent_image"))
    }

    @Test
    fun `CUSTOM_TEMPLATE replaces all 12 placeholders safely and escapes special characters`() {
        val template = """
            {
              "1": { "class_type": "CLIPTextEncode", "inputs": { "text": "{{POSITIVE}}", "clip": ["9", 1] } },
              "2": { "class_type": "CLIPTextEncode", "inputs": { "text": "prefix: {{NEGATIVE}}", "clip": ["9", 1] } },
              "3": { "class_type": "EmptyLatentImage", "inputs": { "width": {{WIDTH}}, "height": "{{HEIGHT}}", "batch_size": {{BATCH_SIZE}} } },
              "4": { "class_type": "LoadImage", "inputs": { "image": "{{IMAGE}}" } },
              "5": {
                "class_type": "KSampler",
                "inputs": {
                  "seed": "{{SEED}}",
                  "steps": {{STEPS}},
                  "cfg": "{{CFG}}",
                  "sampler_name": "{{SAMPLER}}",
                  "scheduler": "{{SCHEDULER}}",
                  "denoise": {{DENOISE}}
                }
              },
              "6": { "class_type": "SaveImage", "inputs": { "filename_prefix": "AtelierP_{{SEED}}" } }
            }
        """.trimIndent()

        val trickyPositive = "1girl, \"quoted\" \\path\\\nline2\t{{NEGATIVE}} 中文"
        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = trickyPositive,
            negativePrompt = "bad \"hands\"\nlowres",
            seed = "9007199254740995",
            width = 896,
            height = 1152,
            steps = 26,
            cfg = 6.25,
            batchSize = 3,
            sampler = "dpmpp_2m",
            scheduler = "karras",
            uploadedImageName = "ref_image.png",
            denoise = 0.55f,
            customTemplateJson = template,
        )

        val built = ComfyWorkflowBuilder.build(request)
        val graph = built.promptGraph

        assertEquals(trickyPositive, graph["1"]!!.jsonObject.inputString("text"))
        assertEquals("prefix: bad \"hands\"\nlowres", graph["2"]!!.jsonObject.inputString("text"))

        val latent = graph["3"]!!.jsonObject
        assertEquals(896, latent.inputInt("width"))
        assertFalse(latent.inputs()["width"]!!.jsonPrimitive.isString)
        assertEquals(1152, latent.inputInt("height"))
        assertFalse(latent.inputs()["height"]!!.jsonPrimitive.isString)
        assertEquals(3, latent.inputInt("batch_size"))

        assertEquals("ref_image.png", graph["4"]!!.jsonObject.inputString("image"))

        val ksampler = graph["5"]!!.jsonObject
        assertEquals("9007199254740995", ksampler.inputs()["seed"]!!.jsonPrimitive.content)
        assertFalse(ksampler.inputs()["seed"]!!.jsonPrimitive.isString)
        assertEquals(26, ksampler.inputInt("steps"))
        assertEquals(6.25, ksampler.inputDouble("cfg"), 0.0001)
        assertFalse(ksampler.inputs()["cfg"]!!.jsonPrimitive.isString)
        assertEquals("dpmpp_2m", ksampler.inputString("sampler_name"))
        assertEquals("karras", ksampler.inputString("scheduler"))
        assertEquals(0.55, ksampler.inputDouble("denoise"), 0.001)

        // Embedded numeric placeholder inside longer string stays a valid string
        assertEquals("AtelierP_9007199254740995", graph["6"]!!.jsonObject.inputString("filename_prefix"))
    }

    @Test
    fun `CUSTOM_TEMPLATE rejects ComfyUI UI workflow format with UiWorkflowFormatError`() {
        val uiWorkflowJson = """
            {
              "last_node_id": 9,
              "last_link_id": 9,
              "nodes": [
                { "id": 1, "type": "KSampler" }
              ],
              "links": []
            }
        """.trimIndent()

        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "test",
            customTemplateJson = uiWorkflowJson,
        )

        try {
            ComfyWorkflowBuilder.build(request)
            fail("Expected AppError.UiWorkflowFormatError to be thrown")
        } catch (e: AppError.UiWorkflowFormatError) {
            assertTrue(e.userMessage.contains("API Format"))
            assertTrue(e.userMessage.contains("nodes"))
        }
    }

    @Test
    fun `CUSTOM_TEMPLATE rejects malformed JSON with InvalidWorkflowJson`() {
        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "test",
            customTemplateJson = "{ not valid json",
        )

        try {
            ComfyWorkflowBuilder.build(request)
            fail("Expected AppError.InvalidWorkflowJson to be thrown")
        } catch (e: AppError.InvalidWorkflowJson) {
            assertTrue(e.userMessage.contains("无效"))
        }
    }

    @Test
    fun `resolveSeed handles random inputs and preserves explicit 64-bit seeds`() {
        val deterministic = Random(42)
        val generated1 = ComfyWorkflowBuilder.resolveSeed("", deterministic)
        val generated2 = ComfyWorkflowBuilder.resolveSeed("-1", deterministic)
        val generated3 = ComfyWorkflowBuilder.resolveSeed("random", deterministic)
        assertTrue(generated1.toLong() > 0L)
        assertTrue(generated2.toLong() > 0L)
        assertTrue(generated3.toLong() > 0L)

        assertEquals("18446744073709551615", ComfyWorkflowBuilder.resolveSeed("18446744073709551615"))
    }

    // --- Graph assertion helpers ---

    private fun findNodes(graph: JsonObject, classType: String): List<Pair<String, JsonObject>> =
        graph.entries.mapNotNull { (id, el) ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            if (obj["class_type"]?.jsonPrimitive?.content == classType) id to obj else null
        }

    private fun findSingleNode(graph: JsonObject, classType: String): JsonObject {
        val matches = findNodes(graph, classType)
        assertEquals("Expected exactly 1 node of type $classType", 1, matches.size)
        return matches.single().second
    }

    private fun JsonObject.inputs(): JsonObject = this["inputs"]!!.jsonObject
    private fun JsonObject.inputString(key: String): String = inputs()[key]!!.jsonPrimitive.content
    private fun JsonObject.inputInt(key: String): Int = inputs()[key]!!.jsonPrimitive.int
    private fun JsonObject.inputDouble(key: String): Double = inputs()[key]!!.jsonPrimitive.double
    private fun JsonObject.inputLinkNodeId(key: String): String? {
        val arr = inputs()[key] as? JsonArray ?: return null
        return (arr[0] as? JsonPrimitive)?.content
    }
}
