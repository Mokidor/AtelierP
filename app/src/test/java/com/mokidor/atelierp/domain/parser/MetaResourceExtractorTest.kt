package com.mokidor.atelierp.domain.parser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetaResourceExtractorTest {

    @Test
    fun `source 1 extracts civitaiResources including entries with only modelVersionId and weight`() {
        val meta = Json.parseToJsonElement(
            """
            {
              "civitaiResources": [
                { "type": "lora", "modelVersionId": 123456, "weight": 0.8 },
                { "type": "locon", "modelVersionId": 222333, "modelName": "InkLineart", "weight": 0.65 },
                { "type": "dora", "modelVersionId": 333444, "name": "ColorBoost", "weight": 0.5 },
                { "type": "checkpoint", "modelVersionId": 444555, "modelName": "IllustriousXL" },
                { "type": "diffusionmodel", "modelVersionId": 555666, "modelName": "FluxKrea" },
                { "type": "vae", "modelVersionId": 666777, "modelName": "FluxVAE" },
                { "type": "controlnet", "modelVersionId": 777888, "modelName": "UnionCN" },
                { "type": "embed", "modelVersionId": 888999, "modelName": "EasyNeg" },
                { "type": "upscaler", "modelVersionId": 999000, "modelName": "4xUltraSharp" }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val resources = MetaResourceExtractor.extractAll(meta)
        assertEquals(9, resources.size)

        val idOnly = resources.first { it.modelVersionId == "123456" }
        assertEquals("LORA", idOnly.type)
        assertEquals(0.8f, idOnly.weight!!, 0.001f)
        assertEquals("loras", idOnly.suggestedSubdir)
        assertTrue(idOnly.name.contains("123456"))

        assertEquals("loras", resources.first { it.modelVersionId == "222333" }.suggestedSubdir)
        assertEquals("loras", resources.first { it.modelVersionId == "333444" }.suggestedSubdir)
        assertEquals("checkpoints", resources.first { it.modelVersionId == "444555" }.suggestedSubdir)
        assertEquals("diffusion_models", resources.first { it.modelVersionId == "555666" }.suggestedSubdir)
        assertEquals("vae", resources.first { it.modelVersionId == "666777" }.suggestedSubdir)
        assertEquals("controlnet", resources.first { it.modelVersionId == "777888" }.suggestedSubdir)
        assertEquals("embeddings", resources.first { it.modelVersionId == "888999" }.suggestedSubdir)
        assertEquals("upscale_models", resources.first { it.modelVersionId == "999000" }.suggestedSubdir)
    }

    @Test
    fun `source 2 extracts additionalResources from ComfyUI uploader format`() {
        val meta = Json.parseToJsonElement(
            """
            {
              "additionalResources": [
                { "name": "studio_lighting.safetensors", "type": "lora", "strength": 0.72 },
                { "name": "film_stock", "type": "lora", "strengthModel": 0.4 }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val resources = MetaResourceExtractor.extractAll(meta)
        assertEquals(2, resources.size)
        assertEquals("studio_lighting", resources[0].name)
        assertEquals("studio_lighting.safetensors", resources[0].fileName)
        assertEquals(0.72f, resources[0].weight!!, 0.001f)
        assertEquals("film_stock", resources[1].name)
        assertEquals(0.4f, resources[1].weight!!, 0.001f)
    }

    @Test
    fun `source 3 extracts SaveImageWithMetaData Lora_N keys`() {
        val meta = Json.parseToJsonElement(
            """
            {
              "Lora_0 Model name": "styles/oil_paint.safetensors",
              "Lora_0 Strength model": 0.85,
              "Lora_0 Model hash": "ABCDEF1234",
              "Lora_1 Model name": "detail_tweaker.safetensors",
              "Lora_1 Strength model": "0.55",
              "Lora_1 Model hash": "9988776655"
            }
            """.trimIndent(),
        ).jsonObject

        val resources = MetaResourceExtractor.extractAll(meta)
        assertEquals(2, resources.size)
        assertEquals("oil_paint", resources[0].name)
        assertEquals("styles/oil_paint.safetensors", resources[0].fileName)
        assertEquals(0.85f, resources[0].weight!!, 0.001f)
        assertEquals("ABCDEF1234", resources[0].hash)
        assertEquals("detail_tweaker", resources[1].name)
        assertEquals(0.55f, resources[1].weight!!, 0.001f)
        assertEquals("9988776655", resources[1].hash)
    }

    @Test
    fun `source 4 and source 5 extract resources, unmatchedResources, and hashes`() {
        val meta = Json.parseToJsonElement(
            """
            {
              "Model": "animeBase_v2.safetensors",
              "resources": [
                { "name": "animeBase_v2", "type": "model", "hash": "1122334455" }
              ],
              "unmatchedResources": [
                { "name": "custom_brush_lora", "type": "lora", "weight": 0.6 }
              ],
              "hashes": {
                "model": "1122334455AABBCCDD",
                "lora:watercolor_wash": "FFEEDDCCBB",
                "LORA:custom_brush_lora": "0011223344"
              }
            }
            """.trimIndent(),
        ).jsonObject

        val resources = MetaResourceExtractor.extractAll(meta)
        assertEquals(3, resources.size)

        val base = resources.first { it.type == "Checkpoint" }
        assertEquals("animeBase_v2", base.name)
        assertEquals("1122334455AABBCCDD", base.hash) // prefers fuller SHA hash on merge

        val customBrush = resources.first { it.name == "custom_brush_lora" }
        assertEquals(0.6f, customBrush.weight!!, 0.001f)
        assertEquals("0011223344", customBrush.hash)

        val wash = resources.first { it.name == "watercolor_wash" }
        assertEquals("LORA", wash.type)
        assertEquals("FFEEDDCCBB", wash.hash)
    }

    @Test
    fun `source 6 extracts Power Lora Loader (rgthree), LoraLoader, UNETLoader, CheckpointLoader, and VAELoader`() {
        val comfyGraph = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "flux_krea_bf16.safetensors" } },
              "2": { "class_type": "VAELoader", "inputs": { "vae_name": "ae.safetensors" } },
              "3": {
                "class_type": "Power Lora Loader (rgthree)",
                "inputs": {
                  "model": ["1", 0],
                  "lora_1": { "on": true, "lora": "flux/cinematic_light.safetensors", "strength": 0.75 },
                  "lora_2": { "on": false, "lora": "disabled_lora.safetensors", "strength": 1.0 },
                  "lora_3": { "on": true, "lora": "film_grain.safetensors", "strength": 0.35 }
                }
              },
              "4": {
                "class_type": "LoraLoaderModelOnly",
                "inputs": { "model": ["3", 0], "lora_name": "sharpness_v1.safetensors", "strength_model": 0.5 }
              }
            }
        """.trimIndent()

        val meta = Json.parseToJsonElement(
            """{"comfy": {"prompt": $comfyGraph, "workflow": null}}""",
        ).jsonObject

        val resources = MetaResourceExtractor.extractAll(meta)
        val names = resources.map { it.name }
        assertTrue("flux_krea_bf16" in names)
        assertTrue("ae" in names)
        assertTrue("cinematic_light" in names)
        assertTrue("film_grain" in names)
        assertTrue("sharpness_v1" in names)
        assertTrue("disabled_lora" !in names)

        val rgthreeLora = resources.first { it.name == "cinematic_light" }
        assertEquals("flux/cinematic_light.safetensors", rgthreeLora.fileName)
        assertEquals(0.75f, rgthreeLora.weight!!, 0.001f)
        assertEquals("loras", rgthreeLora.suggestedSubdir)
    }

    @Test
    fun `source 7 and combined deduplication across all 7 sources through ParameterTextParser parseMetaJson`() {
        val comfyPrompt = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "z_image_turbo.safetensors" } },
              "2": { "class_type": "VAELoader", "inputs": { "vae_name": "ae.safetensors" } },
              "3": {
                "class_type": "Power Lora Loader (rgthree)",
                "inputs": {
                  "model": ["1", 0],
                  "lora_1": { "on": true, "lora": "anime/ink_style.safetensors", "strength": 0.8 }
                }
              },
              "4": { "class_type": "CLIPTextEncode", "inputs": { "text": "misty pagoda, <lora:ink_style:0.8>, <lora:moonlight:0.5>", "clip": ["9", 0] } },
              "5": { "class_type": "KSampler", "inputs": { "model": ["3", 0], "positive": ["4", 0], "seed": 777888999, "steps": 8, "cfg": 1.0, "sampler_name": "euler", "scheduler": "simple" } }
            }
        """.trimIndent()

        val meta = Json.parseToJsonElement(
            """
            {
              "prompt": "misty pagoda, <lora:ink_style:0.8>, <lora:moonlight:0.5>",
              "seed": 777888999,
              "civitaiResources": [
                { "type": "lora", "modelVersionId": 50001, "modelName": "ink_style", "weight": 0.8 },
                { "type": "lora", "modelVersionId": 50002, "weight": 0.6 }
              ],
              "Lora_0 Model name": "anime/ink_style.safetensors",
              "Lora_0 Strength model": 0.8,
              "Lora_0 Model hash": "DEAD123456",
              "hashes": {
                "lora:ink_style": "DEAD1234567890ABCDEF"
              },
              "comfy": {"prompt": $comfyPrompt, "workflow": null}
            }
            """.trimIndent(),
        ).jsonObject

        val parsed = ParameterTextParser.parseMetaJson(meta)
        assertNotNull(parsed.workflowApiJson)
        assertEquals(5, parsed.workflowNodeCount)
        assertEquals("z_image_turbo.safetensors", parsed.baseModel)

        // ink_style should be deduplicated into a single rich resource across civitaiResources, Lora_0, hashes, rgthree, and inline!
        val inkMatches = parsed.resources.filter { it.name == "ink_style" }
        assertEquals(1, inkMatches.size)
        val ink = inkMatches.single()
        assertEquals("50001", ink.modelVersionId)
        assertEquals("anime/ink_style.safetensors", ink.fileName)
        assertEquals("DEAD1234567890ABCDEF", ink.hash)
        assertEquals(0.8f, ink.weight!!, 0.001f)

        // Unresolved version-id-only LoRA and inline moonlight LoRA should both be present
        assertTrue(parsed.resources.any { it.modelVersionId == "50002" && it.weight == 0.6f })
        assertTrue(parsed.resources.any { it.name == "moonlight" && it.weight == 0.5f })
        assertTrue(parsed.resources.any { it.type == "DiffusionModel" && it.fileName == "z_image_turbo.safetensors" })
        assertTrue(parsed.resources.any { it.type == "VAE" && it.fileName == "ae.safetensors" })
        assertTrue(parsed.loras.any { it.name == "ink_style" })
        assertTrue(parsed.loras.any { it.name == "moonlight" })
    }

    @Test
    fun `rejects NaN and Infinity strings in ComfyPromptGraphParser cfg and LoRA strengths and MetaResourceExtractor weights`() {
        val nanApiGraph = """
            {
              "1": { "class_type": "CheckpointLoaderSimple", "inputs": { "ckpt_name": "base.safetensors" } },
              "2": {
                "class_type": "LoraLoader",
                "inputs": {
                  "model": ["1", 0],
                  "clip": ["1", 1],
                  "lora_name": "nan_lora.safetensors",
                  "strength_model": "NaN",
                  "strength_clip": "Infinity"
                }
              },
              "3": {
                "class_type": "Power Lora Loader (rgthree)",
                "inputs": {
                  "model": ["2", 0],
                  "lora_1": { "on": true, "lora": "inf_rgthree.safetensors", "strength": "-Infinity", "strengthTwo": "NaN" }
                }
              },
              "4": { "class_type": "CLIPTextEncode", "inputs": { "text": "test prompt", "clip": ["2", 1] } },
              "5": {
                "class_type": "KSampler",
                "inputs": {
                  "model": ["3", 0],
                  "positive": ["4", 0],
                  "seed": 42,
                  "steps": "NaN",
                  "cfg": "NaN",
                  "sampler_name": "euler",
                  "scheduler": "normal"
                }
              }
            }
        """.trimIndent()

        val parsedApi = ComfyPromptGraphParser.parsePromptJson(nanApiGraph)
        assertNotNull(parsedApi)
        parsedApi!!
        assertEquals(null, parsedApi.cfg)
        assertEquals(null, parsedApi.steps)
        assertEquals(2, parsedApi.loras.size)
        for (lora in parsedApi.loras) {
            assertTrue("strengthModel must be finite for ${lora.name}", lora.strengthModel.isFinite())
            assertTrue("strengthClip must be finite for ${lora.name}", lora.strengthClip.isFinite())
            assertEquals(1.0f, lora.strengthModel, 0.0001f)
            assertEquals(1.0f, lora.strengthClip, 0.0001f)
        }

        val nanUiWorkflow = """
            {
              "nodes": [
                { "id": 1, "type": "LoraLoader", "widgets_values": ["ui_nan.safetensors", "NaN", "Infinity"] },
                { "id": 2, "type": "KSampler", "widgets_values": [1234, "fixed", 20, "Infinity", "euler", "normal", 1] }
              ],
              "links": []
            }
        """.trimIndent()
        val parsedUi = ComfyPromptGraphParser.parseWorkflowJson(nanUiWorkflow)
        assertNotNull(parsedUi)
        parsedUi!!
        assertEquals(null, parsedUi.cfg)
        assertEquals(1, parsedUi.loras.size)
        assertEquals(1.0f, parsedUi.loras.single().strengthModel, 0.0001f)
        assertEquals(1.0f, parsedUi.loras.single().strengthClip, 0.0001f)

        val nanMeta = Json.parseToJsonElement(
            """
            {
              "civitaiResources": [
                { "type": "lora", "modelVersionId": 1001, "modelName": "nan_civitai", "weight": "NaN" },
                { "type": "lora", "modelVersionId": 1002, "modelName": "inf_civitai", "weight": "Infinity" }
              ],
              "additionalResources": [
                { "name": "neg_inf_add.safetensors", "type": "lora", "strength": "-Infinity" }
              ],
              "Lora_0 Model name": "nan_meta_key.safetensors",
              "Lora_0 Strength model": "NaN"
            }
            """.trimIndent(),
        ).jsonObject

        val resources = MetaResourceExtractor.extractAll(nanMeta)
        assertEquals(4, resources.size)
        for (res in resources) {
            assertTrue(
                "Resource ${res.name} weight must be null or finite, got ${res.weight}",
                res.weight == null || res.weight!!.isFinite(),
            )
            assertEquals(null, res.weight)
        }
    }
}
