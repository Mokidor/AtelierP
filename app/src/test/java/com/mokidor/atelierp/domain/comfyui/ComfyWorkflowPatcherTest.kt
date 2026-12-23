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

        // LoadImage patched
        assertEquals("uploaded_ref.png", graph["6"]!!.jsonObject["inputs"]!!.jsonObject["image"]!!.jsonPrimitive.content)

        // KSampler patched
        val ksInputs = graph["7"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals("9007199254740997", ksInputs["seed"]!!.jsonPrimitive.content)
        assertFalse(ksInputs["seed"]!!.jsonPrimitive.isString)
        assertEquals(28, ksInputs["steps"]!!.jsonPrimitive.int)
        assertEquals(6.5, ksInputs["cfg"]!!.jsonPrimitive.double, 0.0001)
        assertEquals("dpmpp_2m", ksInputs["sampler_name"]!!.jsonPrimitive.content)
        assertEquals("karras", ksInputs["scheduler"]!!.jsonPrimitive.content)
        assertEquals(0.65, ksInputs["denoise"]!!.jsonPrimitive.double, 0.001)
    }

    @Test
    fun `patchOriginalWorkflow true updates RandomNoise and FluxGuidance positive chain without corrupting ConditioningZeroOut`() {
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
            customTemplateJson = fluxCustomGraph,
            patchOriginalWorkflow = true,
        )

        val built = ComfyWorkflowBuilder.build(request)
        val graph = built.promptGraph

        assertEquals("aurora over fjord", graph["2"]!!.jsonObject["inputs"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("9223372036854775800", graph["5"]!!.jsonObject["inputs"]!!.jsonObject["noise_seed"]!!.jsonPrimitive.content)
        assertFalse(graph["5"]!!.jsonObject["inputs"]!!.jsonObject["noise_seed"]!!.jsonPrimitive.isString)
        assertEquals("dpmpp_2m", graph["6"]!!.jsonObject["inputs"]!!.jsonObject["sampler_name"]!!.jsonPrimitive.content)
        assertEquals(24, graph["7"]!!.jsonObject["inputs"]!!.jsonObject["steps"]!!.jsonPrimitive.int)
        assertEquals("beta", graph["7"]!!.jsonObject["inputs"]!!.jsonObject["scheduler"]!!.jsonPrimitive.content)
        assertEquals(1152, graph["8"]!!.jsonObject["inputs"]!!.jsonObject["width"]!!.jsonPrimitive.int)
        assertEquals(896, graph["8"]!!.jsonObject["inputs"]!!.jsonObject["height"]!!.jsonPrimitive.int)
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
