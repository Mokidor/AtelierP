package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.GenerationMode
import com.mokidor.atelierp.domain.model.GenerationRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ComfyWorkflowPatcherTest {

    private val sampleApiWorkflow = """
        {
          "1": {
            "class_type": "CheckpointLoaderSimple",
            "inputs": { "ckpt_name": "original_ckpt.safetensors" }
          },
          "2": {
            "class_type": "CustomStyleNode",
            "inputs": { "model": ["1", 0], "custom_param": "keep_me_intact" }
          },
          "3": {
            "class_type": "CLIPTextEncode",
            "inputs": { "text": "original positive", "clip": ["1", 1] }
          },
          "4": {
            "class_type": "CLIPTextEncode",
            "inputs": { "text": "original negative", "clip": ["1", 1] }
          },
          "5": {
            "class_type": "EmptySD3LatentImage",
            "inputs": { "width": 512, "height": 512, "batch_size": 1 }
          },
          "6": {
            "class_type": "LoadImage",
            "inputs": { "image": "old_input.png", "upload": "image" }
          },
          "7": {
            "class_type": "KSampler",
            "inputs": {
              "model": ["2", 0],
              "positive": ["3", 0],
              "negative": ["4", 0],
              "latent_image": ["5", 0],
              "seed": 111111,
              "steps": 15,
              "cfg": 5.0,
              "sampler_name": "euler",
              "scheduler": "normal",
              "denoise": 1.0
            }
          },
          "8": {
            "class_type": "VAEDecode",
            "inputs": { "samples": ["7", 0], "vae": ["1", 2] }
          },
          "9": {
            "class_type": "SaveImage",
            "inputs": { "images": ["8", 0], "filename_prefix": "Orig" }
          }
        }
    """.trimIndent()

    @Test
    fun `patchOriginalWorkflow true updates KSampler, traced pos and neg CLIPTextEncode, EmptySD3LatentImage, and LoadImage in place`() {
        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "new sunlit meadow",
            negativePrompt = "new blurry",
            seed = "9007199254740997",
            steps = 28,
            cfg = 6.5,
            sampler = "dpmpp_2m",
            scheduler = "karras",
            width = 1024,
            height = 1536,
            batchSize = 2,
            uploadedImageName = "uploaded_ref.png",
            denoise = 0.65f,
            customTemplateJson = sampleApiWorkflow,
            patchOriginalWorkflow = true,
        )

        val built = ComfyWorkflowPatcher.patch(sampleApiWorkflow, request)
        val graph = built.promptGraph
        assertEquals("9007199254740997", built.actualSeed)

        // Custom node & connections untouched
        assertEquals("keep_me_intact", graph["2"]!!.jsonObject["inputs"]!!.jsonObject["custom_param"]!!.jsonPrimitive.content)
        assertEquals("original_ckpt.safetensors", graph["1"]!!.jsonObject["inputs"]!!.jsonObject["ckpt_name"]!!.jsonPrimitive.content)

        // Traced positive & negative encoders patched accurately
        assertEquals("new sunlit meadow", graph["3"]!!.jsonObject["inputs"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("new blurry", graph["4"]!!.jsonObject["inputs"]!!.jsonObject["text"]!!.jsonPrimitive.content)

        // EmptySD3LatentImage patched
        val latentInputs = graph["5"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals(1024, latentInputs["width"]!!.jsonPrimitive.int)
        assertEquals(1536, latentInputs["height"]!!.jsonPrimitive.int)
        assertEquals(2, latentInputs["batch_size"]!!.jsonPrimitive.int)

        // LoadImage patched (img2img)
        assertEquals("uploaded_ref.png", graph["6"]!!.jsonObject["inputs"]!!.jsonObject["image"]!!.jsonPrimitive.content)

        // KSampler patches seed & img2img denoise while preserving original tuned steps/cfg/sampler/scheduler
        val ksInputs = graph["7"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals("9007199254740997", ksInputs["seed"]!!.jsonPrimitive.content)
        assertFalse(ksInputs["seed"]!!.jsonPrimitive.isString)
        assertEquals(15, ksInputs["steps"]!!.jsonPrimitive.int)
        assertEquals(5.0, ksInputs["cfg"]!!.jsonPrimitive.double, 0.0001)
        assertEquals("euler", ksInputs["sampler_name"]!!.jsonPrimitive.content)
        assertEquals("normal", ksInputs["scheduler"]!!.jsonPrimitive.content)
        assertEquals(0.65, ksInputs["denoise"]!!.jsonPrimitive.double, 0.001)
    }

    @Test
    fun `patchOriginalWorkflow true updates RandomNoise and FluxGuidance positive chain while preserving tuned sampler and scheduler`() {
        val fluxCustomGraph = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "flux.safetensors" } },
              "2": { "class_type": "CLIPTextEncode", "inputs": { "text": "old flux prompt", "clip": ["10", 0] } },
              "3": { "class_type": "FluxGuidance", "inputs": { "conditioning": ["2", 0], "guidance": 3.5 } },
              "4": { "class_type": "BasicGuider", "inputs": { "model": ["1", 0], "conditioning": ["3", 0] } },
              "5": { "class_type": "RandomNoise", "inputs": { "noise_seed": 42 } },
              "6": { "class_type": "KSamplerSelect", "inputs": { "sampler_name": "euler" } },
              "7": { "class_type": "BasicScheduler", "inputs": { "model": ["1", 0], "scheduler": "simple", "steps": 20, "denoise": 1.0 } },
              "8": { "class_type": "EmptySD3LatentImage", "inputs": { "width": 1024, "height": 1024, "batch_size": 1 } },
              "9": {
                "class_type": "SamplerCustomAdvanced",
                "inputs": {
                  "noise": ["5", 0],
                  "guider": ["4", 0],
                  "sampler": ["6", 0],
                  "sigmas": ["7", 0],
                  "latent_image": ["8", 0]
                }
              }
            }
        """.trimIndent()

        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "aurora over fjord",
            negativePrompt = "should not overwrite node 2",
            seed = "9223372036854775800",
            steps = 24,
            sampler = "dpmpp_2m",
            scheduler = "beta",
            width = 1152,
            height = 896,
            denoise = 0.5f,
            customTemplateJson = fluxCustomGraph,
            patchOriginalWorkflow = true,
        )

        val built = ComfyWorkflowBuilder.build(request)
        val graph = built.promptGraph

        assertEquals("aurora over fjord", graph["2"]!!.jsonObject["inputs"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("9223372036854775800", graph["5"]!!.jsonObject["inputs"]!!.jsonObject["noise_seed"]!!.jsonPrimitive.content)
        assertFalse(graph["5"]!!.jsonObject["inputs"]!!.jsonObject["noise_seed"]!!.jsonPrimitive.isString)
        // Original workflow's tuned sampler, steps, scheduler, and txt2img denoise are preserved
        assertEquals("euler", graph["6"]!!.jsonObject["inputs"]!!.jsonObject["sampler_name"]!!.jsonPrimitive.content)
        assertEquals(20, graph["7"]!!.jsonObject["inputs"]!!.jsonObject["steps"]!!.jsonPrimitive.int)
        assertEquals("simple", graph["7"]!!.jsonObject["inputs"]!!.jsonObject["scheduler"]!!.jsonPrimitive.content)
        assertEquals(1.0, graph["7"]!!.jsonObject["inputs"]!!.jsonObject["denoise"]!!.jsonPrimitive.double, 0.0001)
        assertEquals(1152, graph["8"]!!.jsonObject["inputs"]!!.jsonObject["width"]!!.jsonPrimitive.int)
        assertEquals(896, graph["8"]!!.jsonObject["inputs"]!!.jsonObject["height"]!!.jsonPrimitive.int)
    }

    @Test
    fun `patchOriginalWorkflow true supports Seed (rgthree), skips ConditioningZeroOut, preserves LoadImage and denoise in txt2img`() {
        val rgthreeSeedGraph = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "z_image_turbo.safetensors" } },
              "2": { "class_type": "CLIPTextEncode", "inputs": { "text": "old turbo prompt", "clip": ["10", 0] } },
              "3": { "class_type": "ConditioningZeroOut", "inputs": { "conditioning": ["2", 0] } },
              "4": { "class_type": "Seed (rgthree)", "inputs": { "seed": 777777 } },
              "5": { "class_type": "LoadImage", "inputs": { "image": "controlnet_pose.png" } },
              "6": { "class_type": "EmptyAuraFlowLatentImage", "inputs": { "width": 768, "height": 768, "batch_size": 1 } },
              "7": {
                "class_type": "KSampler",
                "inputs": {
                  "model": ["1", 0],
                  "positive": ["2", 0],
                  "negative": ["3", 0],
                  "latent_image": ["6", 0],
                  "seed": ["4", 0],
                  "steps": 8,
                  "cfg": 1.0,
                  "sampler_name": "res_multistep",
                  "scheduler": "simple",
                  "denoise": 0.85
                }
              }
            }
        """.trimIndent()

        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "ink wash mountain village",
            negativePrompt = "bad anatomy, lowres",
            seed = "12345678901234567",
            steps = 20,
            cfg = 7.0,
            sampler = "euler",
            scheduler = "normal",
            width = 1024,
            height = 1280,
            batchSize = 2,
            uploadedImageName = null, // txt2img!
            denoise = 0.4f,
            customTemplateJson = rgthreeSeedGraph,
            patchOriginalWorkflow = true,
        )

        val built = ComfyWorkflowPatcher.patch(rgthreeSeedGraph, request)
        val graph = built.promptGraph

        // Seed (rgthree) patched while KSampler's linked ["4", 0] seed reference stays intact
        val seedInputs = graph["4"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals("12345678901234567", seedInputs["seed"]!!.jsonPrimitive.content)
        assertFalse(seedInputs["seed"]!!.jsonPrimitive.isString)
        assertEquals("""["4",0]""", graph["7"]!!.jsonObject["inputs"]!!.jsonObject["seed"]!!.toString())

        // Positive CLIPTextEncode patched; ConditioningZeroOut untouched
        assertEquals("ink wash mountain village", graph["2"]!!.jsonObject["inputs"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("""["2",0]""", graph["3"]!!.jsonObject["inputs"]!!.jsonObject["conditioning"]!!.toString())

        // Empty*LatentImage patched
        val latentInputs = graph["6"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals(1024, latentInputs["width"]!!.jsonPrimitive.int)
        assertEquals(1280, latentInputs["height"]!!.jsonPrimitive.int)
        assertEquals(2, latentInputs["batch_size"]!!.jsonPrimitive.int)

        // txt2img preserves LoadImage and KSampler tuned params (steps, cfg, sampler, scheduler, denoise)
        assertEquals("controlnet_pose.png", graph["5"]!!.jsonObject["inputs"]!!.jsonObject["image"]!!.jsonPrimitive.content)
        val ksInputs = graph["7"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals(8, ksInputs["steps"]!!.jsonPrimitive.int)
        assertEquals(1.0, ksInputs["cfg"]!!.jsonPrimitive.double, 0.0001)
        assertEquals("res_multistep", ksInputs["sampler_name"]!!.jsonPrimitive.content)
        assertEquals("simple", ksInputs["scheduler"]!!.jsonPrimitive.content)
        assertEquals(0.85, ksInputs["denoise"]!!.jsonPrimitive.double, 0.0001)

        // Verbatim mode extracts original seed from linked Seed (rgthree)
        val verbatim = ComfyWorkflowPatcher.patch(rgthreeSeedGraph, request.copy(patchOriginalWorkflow = false))
        assertEquals("777777", verbatim.actualSeed)
    }

    @Test
    fun `patchOriginalWorkflow true falls back to first non-negative CLIPTextEncode and checks scalar types`() {
        val customSamplerGraph = """
            {
              "1": { "class_type": "CLIPTextEncode", "inputs": { "text": "lowres, worst quality, bad anatomy" } },
              "2": { "class_type": "CLIPTextEncode", "inputs": { "text": "original scenic forest" } },
              "3": { "class_type": "Seed (rgthree)", "inputs": { "seed": "not_a_number" } },
              "4": { "class_type": "EmptyLatentImage", "inputs": { "width": "1024", "height": true, "batch_size": 1 } },
              "5": { "class_type": "ThirdPartyCustomSampler", "inputs": { "pos": ["2", 0], "neg": ["1", 0] } }
            }
        """.trimIndent()

        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "starlit desert dunes",
            seed = "55555",
            width = 896,
            height = 1152,
            batchSize = 3,
            customTemplateJson = customSamplerGraph,
            patchOriginalWorkflow = true,
        )

        val graph = ComfyWorkflowPatcher.patch(customSamplerGraph, request).promptGraph

        // Node 1 looks negative ("lowres..."), so fallback patches Node 2
        assertEquals("lowres, worst quality, bad anatomy", graph["1"]!!.jsonObject["inputs"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("starlit desert dunes", graph["2"]!!.jsonObject["inputs"]!!.jsonObject["text"]!!.jsonPrimitive.content)

        // Non-numeric seed/width/height must NOT be overwritten; numeric batch_size IS patched
        assertEquals("not_a_number", graph["3"]!!.jsonObject["inputs"]!!.jsonObject["seed"]!!.jsonPrimitive.content)
        assertTrue(graph["3"]!!.jsonObject["inputs"]!!.jsonObject["seed"]!!.jsonPrimitive.isString)
        val latentInputs = graph["4"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals("1024", latentInputs["width"]!!.jsonPrimitive.content)
        assertTrue(latentInputs["width"]!!.jsonPrimitive.isString)
        assertEquals("true", latentInputs["height"]!!.jsonPrimitive.content)
        assertEquals(3, latentInputs["batch_size"]!!.jsonPrimitive.int)
    }

    @Test
    fun `validateWorkflowGraph sanitizes once, returns node count, and rejects UI graphs and non-node objects`() {
        val validResult = ComfyWorkflowPatcher.validateWorkflowGraph(sampleApiWorkflow)
        assertTrue(validResult.isSuccess)
        assertEquals(9, validResult.getOrNull())

        val dirtyValidApi = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "flux.safetensors", "extra": NaN, }, },
              "2": { "class_type": "KSampler", "inputs": { "seed": 123, "bad": undefined, "inf": Infinity }, },
            }
        """.trimIndent()
        val sanitizedResult = ComfyWorkflowPatcher.validateWorkflowGraph(dirtyValidApi)
        assertTrue(sanitizedResult.isSuccess)
        assertEquals(2, sanitizedResult.getOrNull())

        val uiJson = """{"nodes":[{"id":1,"type":"KSampler"}],"links":[]}"""
        val uiResult = ComfyWorkflowPatcher.validateWorkflowGraph(uiJson)
        assertTrue(uiResult.isFailure)
        assertTrue(uiResult.exceptionOrNull() is AppError.UiWorkflowFormatError)

        val noClassTypeResult = ComfyWorkflowPatcher.validateWorkflowGraph("""{"foo":"bar","nested":{"a":1}}""")
        assertTrue(noClassTypeResult.isFailure)
        assertTrue(noClassTypeResult.exceptionOrNull() is AppError.InvalidWorkflowJson)

        val blankClassTypeResult = ComfyWorkflowPatcher.validateWorkflowGraph("""{"1":{"class_type":"  ","inputs":{}}}""")
        assertTrue(blankClassTypeResult.isFailure)
        assertTrue(blankClassTypeResult.exceptionOrNull() is AppError.InvalidWorkflowJson)

        val emptyResult = ComfyWorkflowPatcher.validateWorkflowGraph("   ")
        assertTrue(emptyResult.isFailure)
        assertTrue(emptyResult.exceptionOrNull() is AppError.InvalidWorkflowJson)
    }

    @Test
    fun `patchOriginalWorkflow false submits workflow 100 percent verbatim`() {
        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "MUST NOT BE APPLIED",
            negativePrompt = "MUST NOT BE APPLIED",
            seed = "999999999",
            steps = 50,
            cfg = 9.0,
            width = 2048,
            height = 2048,
            uploadedImageName = "should_not_patch.png",
            customTemplateJson = sampleApiWorkflow,
            patchOriginalWorkflow = false,
        )

        val built = ComfyWorkflowBuilder.build(request)
        val expectedOriginal = Json.parseToJsonElement(sampleApiWorkflow).jsonObject

        assertEquals(expectedOriginal, built.promptGraph)
        assertEquals("111111", built.actualSeed)
    }

    @Test
    fun `rejects UI graph format even when patchOriginalWorkflow is false`() {
        val uiJson = """{"nodes":[{"id":1,"type":"KSampler"}],"links":[]}"""
        val request = GenerationRequest(
            serverId = "srv-1",
            mode = GenerationMode.CUSTOM_TEMPLATE,
            positivePrompt = "test",
            customTemplateJson = uiJson,
            patchOriginalWorkflow = false,
        )

        try {
            ComfyWorkflowPatcher.patch(uiJson, request)
            fail("Expected AppError.UiWorkflowFormatError")
        } catch (e: AppError.UiWorkflowFormatError) {
            assertTrue(e.userMessage.contains("API Format"))
        }
    }
}
