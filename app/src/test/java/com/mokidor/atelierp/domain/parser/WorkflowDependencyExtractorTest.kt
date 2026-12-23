package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.PromptResource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.Deflater

class WorkflowDependencyExtractorTest {

    @Test
    fun `hybrid API plus UI workflow extracts all 8 distinct dependencies with exact subdirs and Tier 1 URLs`() {
        val apiJson = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "z_image_turbo_bf16.safetensors", "weight_dtype": "default" } },
              "2": {
                "class_type": "DualCLIPLoader",
                "inputs": {
                  "clip_name1": "clip_l.safetensors",
                  "clip_name2": "t5xxl_fp8_e4m3fn.safetensors",
                  "type": "flux"
                }
              },
              "3": { "class_type": "VAELoader", "inputs": { "vae_name": "ae.safetensors" } },
              "4": {
                "class_type": "LoraLoaderModelOnly",
                "inputs": { "model": ["1", 0], "lora_name": "styles/ink_wash_v2.safetensors", "strength_model": 0.75 }
              },
              "5": { "class_type": "ControlNetLoader", "inputs": { "control_net_name": "union_controlnet_pro.safetensors" } },
              "6": { "class_type": "UpscaleModelLoader", "inputs": { "model_name": "4x-UltraSharp.pth" } },
              "7": { "class_type": "CLIPVisionLoader", "inputs": { "clip_name": "clip_vision_h.safetensors" } },
              "8": { "class_type": "CLIPTextEncode", "inputs": { "text": "misty mountain temple", "clip": ["2", 0] } },
              "9": {
                "class_type": "KSampler",
                "inputs": { "model": ["4", 0], "positive": ["8", 0], "seed": 123456, "steps": 20, "cfg": 1.0 }
              }
            }
        """.trimIndent()

        val uiJson = """
            {
              "nodes": [
                {
                  "id": 1,
                  "type": "UNETLoader",
                  "properties": {
                    "models": [
                      {
                        "name": "z_image_turbo_bf16.safetensors",
                        "url": "https://weights.example.org/org/z_image_turbo/z_image_turbo_bf16.safetensors",
                        "directory": "diffusion_models"
                      }
                    ]
                  },
                  "widgets_values": ["z_image_turbo_bf16.safetensors", "default"]
                },
                {
                  "id": 2,
                  "type": "DualCLIPLoader",
                  "properties": {
                    "models": [
                      {
                        "name": "clip_l.safetensors",
                        "url": "https://weights.example.org/org/text_encoders/clip_l.safetensors",
                        "directory": "text_encoders"
                      },
                      {
                        "name": "t5xxl_fp8_e4m3fn.safetensors",
                        "url": "https://weights.example.org/org/text_encoders/t5xxl_fp8_e4m3fn.safetensors",
                        "directory": "clip"
                      }
                    ]
                  },
                  "widgets_values": ["clip_l.safetensors", "t5xxl_fp8_e4m3fn.safetensors", "flux"]
                },
                {
                  "id": 7,
                  "type": "CLIPVisionLoader",
                  "properties": {
                    "models": [
                      {
                        "name": "clip_vision_h.safetensors",
                        "url": "https://weights.example.org/org/clip_vision/clip_vision_h.safetensors",
                        "directory": "clip_vision"
                      }
                    ]
                  },
                  "widgets_values": ["clip_vision_h.safetensors"]
                }
              ],
              "links": []
            }
        """.trimIndent()

        val deps = WorkflowDependencyExtractor.extract(
            workflowApiJson = apiJson,
            workflowUiJson = uiJson,
        )

        assertEquals(8, deps.size)

        val byFile = deps.associateBy { it.fileName }
        val unet = byFile["z_image_turbo_bf16.safetensors"]!!
        assertEquals("diffusion_models", unet.suggestedSubdir)
        assertEquals("DiffusionModel", unet.type)
        assertEquals("https://weights.example.org/org/z_image_turbo/z_image_turbo_bf16.safetensors", unet.downloadUrl)
        assertEquals(1, unet.resolutionTier)

        val clipL = byFile["clip_l.safetensors"]!!
        assertEquals("text_encoders", clipL.suggestedSubdir)
        assertEquals("TextEncoder", clipL.type)
        assertEquals(1, clipL.resolutionTier)

        val t5 = byFile["t5xxl_fp8_e4m3fn.safetensors"]!!
        assertEquals("text_encoders", t5.suggestedSubdir)
        assertEquals("TextEncoder", t5.type)
        assertEquals("https://weights.example.org/org/text_encoders/t5xxl_fp8_e4m3fn.safetensors", t5.downloadUrl)
        assertEquals(1, t5.resolutionTier)

        val vae = byFile["ae.safetensors"]!!
        assertEquals("vae", vae.suggestedSubdir)
        assertEquals("VAE", vae.type)
        assertNull(vae.downloadUrl)

        val lora = byFile["styles/ink_wash_v2.safetensors"]!!
        assertEquals("loras", lora.suggestedSubdir)
        assertEquals("LORA", lora.type)
        assertEquals(0.75f, lora.weight!!, 0.001f)

        val controlNet = byFile["union_controlnet_pro.safetensors"]!!
        assertEquals("controlnet", controlNet.suggestedSubdir)
        assertEquals("ControlNet", controlNet.type)

        val upscaler = byFile["4x-UltraSharp.pth"]!!
        assertEquals("upscale_models", upscaler.suggestedSubdir)
        assertEquals("Upscaler", upscaler.type)

        val clipVision = byFile["clip_vision_h.safetensors"]!!
        assertEquals("clip_vision", clipVision.suggestedSubdir)
        assertEquals("CLIPVision", clipVision.type)
        assertEquals("https://weights.example.org/org/clip_vision/clip_vision_h.safetensors", clipVision.downloadUrl)
        assertEquals(1, clipVision.resolutionTier)
    }

    @Test
    fun `API scan handles GGUF UNET vs GGUF CLIP, Nunchaku, QuadrupleCLIPLoader, Power Lora Loader, and ignores links and None`() {
        val apiJson = """
            {
              "1": { "class_type": "UnetLoaderGGUF", "inputs": { "unet_name": "flux1-dev-Q4_K_S.gguf" } },
              "2": { "class_type": "NunchakuFluxDiTLoader", "inputs": { "model_name": "svdq-int4-flux.safetensors" } },
              "3": { "class_type": "CLIPLoaderGGUF", "inputs": { "clip_name": "t5-v1_1-xxl-encoder-Q5_K_M.gguf" } },
              "4": {
                "class_type": "QuadrupleCLIPLoader",
                "inputs": {
                  "clip_name1": "clip_1.safetensors",
                  "clip_name2": "clip_2.safetensors",
                  "clip_name3": "None",
                  "clip_name4": ["99", 0]
                }
              },
              "5": { "class_type": "CustomTextEncoderLoader", "inputs": { "t5_name": "umt5_xxl.safetensors", "text_encoder_name": "" } },
              "6": { "class_type": "CheckpointLoaderSimple", "inputs": { "ckpt_name": "illustrious_v1.safetensors" } },
              "7": { "class_type": "VAELoader", "inputs": { "vae_name": "Baked VAE" } },
              "8": {
                "class_type": "Power Lora Loader (rgthree)",
                "inputs": {
                  "model": ["1", 0],
                  "lora_1": { "on": true, "lora": "anime/neon_glow.safetensors", "strength": 0.65 },
                  "lora_2": { "on": false, "lora": "turned_off.safetensors", "strength": 1.0 },
                  "lora_3": { "on": true, "lora": "None", "strength": 0.5 }
                }
              },
              "9": { "class_type": "LoraLoader", "inputs": { "model": ["8", 0], "lora_name": ["99", 0] } }
            }
        """.trimIndent()

        val deps = WorkflowDependencyExtractor.extract(workflowApiJson = apiJson)
        val byFile = deps.associateBy { it.fileName }

        assertEquals("diffusion_models", byFile["flux1-dev-Q4_K_S.gguf"]?.suggestedSubdir)
        assertEquals("diffusion_models", byFile["svdq-int4-flux.safetensors"]?.suggestedSubdir)
        assertEquals("text_encoders", byFile["t5-v1_1-xxl-encoder-Q5_K_M.gguf"]?.suggestedSubdir)
        assertEquals("text_encoders", byFile["clip_1.safetensors"]?.suggestedSubdir)
        assertEquals("text_encoders", byFile["clip_2.safetensors"]?.suggestedSubdir)
        assertEquals("text_encoders", byFile["umt5_xxl.safetensors"]?.suggestedSubdir)
        assertEquals("checkpoints", byFile["illustrious_v1.safetensors"]?.suggestedSubdir)
        assertEquals("loras", byFile["anime/neon_glow.safetensors"]?.suggestedSubdir)
        assertEquals(0.65f, byFile["anime/neon_glow.safetensors"]!!.weight!!, 0.001f)

        // Ignored entries must not appear
        assertFalse(deps.any { it.fileName.equals("None", ignoreCase = true) })
        assertFalse(deps.any { it.fileName.equals("Baked VAE", ignoreCase = true) })
        assertFalse(deps.any { it.fileName.contains("turned_off") })
        assertFalse(deps.any { it.fileName == "99" })
        assertEquals(8, deps.size)
    }

    @Test
    fun `UI-only widgets_values scan extracts all standard loader types and rgthree Power Lora objects`() {
        val uiOnlyJson = """
            {
              "nodes": [
                { "id": 1, "type": "CheckpointLoaderSimple", "widgets_values": ["sdxl_base.ckpt"] },
                { "id": 2, "type": "UNETLoader", "widgets_values": ["flux_dev.gguf", "fp8_e4m3fn"] },
                { "id": 3, "type": "DualCLIPLoader", "widgets_values": ["clip_l.safetensors", "t5xxl.safetensors", "flux", "default"] },
                { "id": 4, "type": "VAELoader", "widgets_values": ["ae.safetensors"] },
                { "id": 5, "type": "LoraLoader", "widgets_values": ["detail_lora.safetensors", 0.85, 0.85] },
                { "id": 6, "type": "ControlNetLoader", "widgets_values": ["canny_cn.bin"] },
                { "id": 7, "type": "UpscaleModelLoader", "widgets_values": ["RealESRGAN_x4plus.pth"] },
                { "id": 8, "type": "CLIPVisionLoader", "widgets_values": ["sigclip_vision_patch14_384.pt"] },
                {
                  "id": 9,
                  "type": "Power Lora Loader (rgthree)",
                  "widgets_values": [
                    {},
                    { "type": "PowerLoraLoaderHeaderWidget" },
                    { "on": true, "lora": "rgthree/cinematic.safetensors", "strength": 0.6 },
                    { "on": false, "lora": "rgthree/skipped.safetensors", "strength": 1.0 }
                  ]
                }
              ],
              "links": []
            }
        """.trimIndent()

        val deps = WorkflowDependencyExtractor.extract(workflowUiJson = uiOnlyJson)
        val byFile = deps.associateBy { it.fileName }

        assertEquals(10, deps.size)
        assertEquals("checkpoints", byFile["sdxl_base.ckpt"]?.suggestedSubdir)
        assertEquals("diffusion_models", byFile["flux_dev.gguf"]?.suggestedSubdir)
        assertEquals("text_encoders", byFile["clip_l.safetensors"]?.suggestedSubdir)
        assertEquals("text_encoders", byFile["t5xxl.safetensors"]?.suggestedSubdir)
        assertEquals("vae", byFile["ae.safetensors"]?.suggestedSubdir)
        assertEquals("loras", byFile["detail_lora.safetensors"]?.suggestedSubdir)
        assertEquals(0.85f, byFile["detail_lora.safetensors"]!!.weight!!, 0.001f)
        assertEquals("controlnet", byFile["canny_cn.bin"]?.suggestedSubdir)
        assertEquals("upscale_models", byFile["RealESRGAN_x4plus.pth"]?.suggestedSubdir)
        assertEquals("clip_vision", byFile["sigclip_vision_patch14_384.pt"]?.suggestedSubdir)
        assertEquals("loras", byFile["rgthree/cinematic.safetensors"]?.suggestedSubdir)
        assertEquals(0.6f, byFile["rgthree/cinematic.safetensors"]!!.weight!!, 0.001f)
        assertFalse(byFile.containsKey("rgthree/skipped.safetensors"))
    }

    @Test
    fun `sanitizes non-standard undefined, NaN, and Infinity literals before extracting dependencies`() {
        val dirtyWrappedJson = """
            {
              "prompt": {
                "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "qwen_image_fp8.safetensors", "extra": NaN } },
                "2": { "class_type": "CLIPLoader", "inputs": { "clip_name": "qwen_2.5_vl_7b_fp8_scaled.safetensors", "max": Infinity } },
                "3": { "class_type": "VAELoader", "inputs": { "vae_name": "qwen_image_vae.safetensors", "min": -Infinity } },
              },
              "workflow": undefined,
            }
        """.trimIndent()

        val deps = WorkflowDependencyExtractor.extract(workflowApiJson = dirtyWrappedJson)
        assertEquals(3, deps.size)
        assertTrue(deps.any { it.fileName == "qwen_image_fp8.safetensors" && it.suggestedSubdir == "diffusion_models" })
        assertTrue(deps.any { it.fileName == "qwen_2.5_vl_7b_fp8_scaled.safetensors" && it.suggestedSubdir == "text_encoders" })
        assertTrue(deps.any { it.fileName == "qwen_image_vae.safetensors" && it.suggestedSubdir == "vae" })
    }

    @Test
    fun `mergeWithExternalResources overrides external Checkpoint mislabel with workflow UNETLoader diffusion_models and preserves Tier 1 URL`() {
        val externalResources = listOf(
            PromptResource(
                name = "z_image_turbo_bf16",
                fileName = "z_image_turbo_bf16.safetensors",
                type = "Checkpoint",
                modelVersionId = "777001",
                hash = "AABBCCDDEE1122334455",
                downloadUrl = "https://external.example.test/api/download/777001",
                suggestedSubdir = "checkpoints",
            ),
            PromptResource(
                name = "ink_wash",
                fileName = "",
                type = "LORA",
                weight = 0.8f,
                modelVersionId = "888002",
                suggestedSubdir = "loras",
            ),
        )

        val workflowResources = listOf(
            PromptResource(
                name = "z_image_turbo_bf16",
                fileName = "flux/Z_Image_Turbo_BF16.safetensors",
                type = "DiffusionModel",
                downloadUrl = "https://weights.example.org/Comfy-Org/z_image_turbo/z_image_turbo_bf16.safetensors",
                suggestedSubdir = "diffusion_models",
                resolutionTier = 1,
            ),
            PromptResource(
                name = "ink_wash",
                fileName = "styles/ink_wash.safetensors",
                type = "LORA",
                weight = 0.8f,
                suggestedSubdir = "loras",
            ),
            PromptResource(
                name = "qwen_3_4b",
                fileName = "qwen_3_4b.safetensors",
                type = "TextEncoder",
                suggestedSubdir = "text_encoders",
            ),
        )

        val merged = WorkflowDependencyExtractor.mergeWithExternalResources(externalResources, workflowResources)
        assertEquals(3, merged.size)

        val unet = merged.first { it.modelVersionId == "777001" }
        assertEquals("DiffusionModel", unet.type)
        assertEquals("diffusion_models", unet.suggestedSubdir)
        assertEquals("AABBCCDDEE1122334455", unet.hash)
        assertEquals("https://weights.example.org/Comfy-Org/z_image_turbo/z_image_turbo_bf16.safetensors", unet.downloadUrl)
        assertEquals(1, unet.resolutionTier)

        val lora = merged.first { it.modelVersionId == "888002" }
        assertEquals("styles/ink_wash.safetensors", lora.fileName)
        assertEquals("loras", lora.suggestedSubdir)

        val textEnc = merged.first { it.fileName == "qwen_3_4b.safetensors" }
        assertEquals("TextEncoder", textEnc.type)
        assertEquals("text_encoders", textEnc.suggestedSubdir)
    }

    @Test
    fun `MetaResourceExtractor extractAll wires WorkflowDependencyExtractor for both API and UI properties models`() {
        val meta = Json.parseToJsonElement(
            """
            {
              "civitaiResources": [
                { "type": "checkpoint", "modelVersionId": 10001, "modelName": "z_image_turbo_bf16" }
              ],
              "comfy": {
                "prompt": {
                  "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "z_image_turbo_bf16.safetensors" } },
                  "2": { "class_type": "CLIPLoader", "inputs": { "clip_name": "qwen_3_4b.safetensors", "type": "lumina2" } },
                  "3": { "class_type": "CLIPVisionLoader", "inputs": { "clip_name": "clip_vision_h.safetensors" } }
                },
                "workflow": {
                  "nodes": [
                    {
                      "id": 2,
                      "type": "CLIPLoader",
                      "properties": {
                        "models": [
                          {
                            "name": "qwen_3_4b.safetensors",
                            "url": "https://weights.example.org/qwen_3_4b.safetensors",
                            "directory": "text_encoders"
                          }
                        ]
                      }
                    }
                  ],
                  "links": []
                }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val resources = MetaResourceExtractor.extractAll(meta)
        assertEquals(3, resources.size)

        val unet = resources.first { it.modelVersionId == "10001" }
        assertEquals("DiffusionModel", unet.type)
        assertEquals("diffusion_models", unet.suggestedSubdir)
        assertEquals("z_image_turbo_bf16.safetensors", unet.fileName)

        val encoder = resources.first { it.fileName == "qwen_3_4b.safetensors" }
        assertEquals("text_encoders", encoder.suggestedSubdir)
        assertEquals("https://weights.example.org/qwen_3_4b.safetensors", encoder.downloadUrl)
        assertEquals(1, encoder.resolutionTier)

        val vision = resources.first { it.fileName == "clip_vision_h.safetensors" }
        assertEquals("CLIPVision", vision.type)
        assertEquals("clip_vision", vision.suggestedSubdir)
    }

    @Test
    fun `PngMetadataParser binary fallback extracts all 8 dependency categories plus Tier 1 UI properties models`() {
        val promptChunk = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "flux_krea_bf16.safetensors" } },
              "2": { "class_type": "DualCLIPLoader", "inputs": { "clip_name1": "clip_l.safetensors", "clip_name2": "t5xxl_fp8_e4m3fn.safetensors", "type": "flux" } },
              "3": { "class_type": "VAELoader", "inputs": { "vae_name": "ae.safetensors" } },
              "4": { "class_type": "LoraLoaderModelOnly", "inputs": { "model": ["1", 0], "lora_name": "ink_style.safetensors", "strength_model": 0.8 } },
              "5": { "class_type": "ControlNetLoader", "inputs": { "control_net_name": "flux_union_cn.safetensors" } },
              "6": { "class_type": "UpscaleModelLoader", "inputs": { "model_name": "4x-UltraSharp.pth" } },
              "7": { "class_type": "CLIPVisionLoader", "inputs": { "clip_name": "clip_vision_h.safetensors" } },
              "8": { "class_type": "CLIPTextEncode", "inputs": { "text": "jade bridge at sunrise", "clip": ["2", 0] } },
              "9": { "class_type": "KSampler", "inputs": { "model": ["4", 0], "positive": ["8", 0], "seed": 42, "steps": 16, "cfg": 1.0 } }
            }
        """.trimIndent()

        val workflowChunk = """
            {
              "nodes": [
                {
                  "id": 1,
                  "type": "UNETLoader",
                  "properties": {
                    "models": [
                      {
                        "name": "flux_krea_bf16.safetensors",
                        "url": "https://weights.example.org/flux_krea_bf16.safetensors",
                        "directory": "diffusion_models"
                      }
                    ]
                  }
                }
              ],
              "links": []
            }
        """.trimIndent()

        val pngBytes = buildSyntheticPng(
            width = 1024,
            height = 1024,
            chunks = listOf(
                buildITXtChunk("prompt", promptChunk, compressed = false),
                buildITXtChunk("workflow", workflowChunk, compressed = true),
            ),
        )

        val parsed = PngMetadataParser.parse(pngBytes)
        assertNotNull(parsed)
        parsed!!

        assertEquals(8, parsed.resources.size)
        val bySubdir = parsed.resources.groupBy { it.suggestedSubdir }
        assertEquals(1, bySubdir["diffusion_models"]?.size)
        assertEquals(2, bySubdir["text_encoders"]?.size)
        assertEquals(1, bySubdir["vae"]?.size)
        assertEquals(1, bySubdir["loras"]?.size)
        assertEquals(1, bySubdir["controlnet"]?.size)
        assertEquals(1, bySubdir["upscale_models"]?.size)
        assertEquals(1, bySubdir["clip_vision"]?.size)

        val unet = bySubdir["diffusion_models"]!!.single()
        assertEquals("https://weights.example.org/flux_krea_bf16.safetensors", unet.downloadUrl)
        assertEquals(1, unet.resolutionTier)
    }

    @Test
    fun `ModelDirMapper maps clip_vision, text_encoders, and all Chinese display badges accurately`() {
        assertEquals("clip_vision", ModelDirMapper.defaultDirForModelType("CLIPVision"))
        assertEquals("clip_vision", ModelDirMapper.defaultDirForModelType("clip_vision"))
        assertEquals("clip_vision", ModelDirMapper.defaultDirForModelType("clipvision"))
        assertEquals("text_encoders", ModelDirMapper.defaultDirForModelType("TextEncoder"))
        assertEquals("text_encoders", ModelDirMapper.defaultDirForModelType("text_encoder"))
        assertEquals("text_encoders", ModelDirMapper.defaultDirForModelType("text_encoders"))
        assertEquals("text_encoders", ModelDirMapper.defaultDirForModelType("CLIP"))
        assertEquals("text_encoders", ModelDirMapper.defaultDirForModelType("clip"))
        assertEquals("text_encoders", ModelDirMapper.defaultDirForModelType("t5"))

        // Ensure text_encoders never hijacks clip_vision when matching server dirs
        assertNull(ModelDirMapper.matchAvailableDir("text_encoders", listOf("models/clip_vision", "models/loras")))
        assertEquals("models/clip_vision", ModelDirMapper.matchAvailableDir("CLIPVision", listOf("models/clip", "models/clip_vision")))
        assertEquals("models/clip", ModelDirMapper.matchAvailableDir("TextEncoder", listOf("models/clip", "models/clip_vision")))

        assertEquals("底模", ModelDirMapper.displayTypeZh("Checkpoint", "checkpoints"))
        assertEquals("扩散模型", ModelDirMapper.displayTypeZh("DiffusionModel", "diffusion_models"))
        assertEquals("文本编码器", ModelDirMapper.displayTypeZh("TextEncoder", "text_encoders"))
        assertEquals("文本编码器", ModelDirMapper.displayTypeZh("", "clip"))
        assertEquals("VAE", ModelDirMapper.displayTypeZh("VAE", "vae"))
        assertEquals("LoRA", ModelDirMapper.displayTypeZh("LORA", "loras"))
        assertEquals("ControlNet", ModelDirMapper.displayTypeZh("ControlNet", "controlnet"))
        assertEquals("放大模型", ModelDirMapper.displayTypeZh("Upscaler", "upscale_models"))
        assertEquals("CLIP Vision", ModelDirMapper.displayTypeZh("CLIPVision", "clip_vision"))
        assertEquals("Embedding", ModelDirMapper.displayTypeZh("TextualInversion", "embeddings"))
    }

    // --- Synthetic PNG helpers ---

    private fun buildSyntheticPng(
        width: Int,
        height: Int,
        chunks: List<Pair<String, ByteArray>>,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteArray(13)
        writeUInt32BE(ihdr, 0, width)
        writeUInt32BE(ihdr, 4, height)
        ihdr[8] = 8
        ihdr[9] = 2
        writeChunk(out, "IHDR", ihdr)

        for ((type, data) in chunks) {
            writeChunk(out, type, data)
        }

        writeChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun buildITXtChunk(keyword: String, text: String, compressed: Boolean): Pair<String, ByteArray> {
        val out = ByteArrayOutputStream()
        out.write(keyword.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0)
        out.write(if (compressed) 1 else 0)
        out.write(0)
        out.write(0)
        out.write(0)
        val utf8Bytes = text.toByteArray(StandardCharsets.UTF_8)
        if (compressed) {
            val deflater = Deflater()
            try {
                deflater.setInput(utf8Bytes)
                deflater.finish()
                val buf = ByteArray(1024)
                while (!deflater.finished()) {
                    val n = deflater.deflate(buf)
                    out.write(buf, 0, n)
                }
            } finally {
                deflater.end()
            }
        } else {
            out.write(utf8Bytes)
        }
        return "iTXt" to out.toByteArray()
    }

    private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val lenBytes = ByteArray(4)
        writeUInt32BE(lenBytes, 0, data.size)
        val typeBytes = type.toByteArray(StandardCharsets.US_ASCII)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        val crcBytes = ByteArray(4)
        writeUInt32BE(crcBytes, 0, crc.value.toInt())
        out.write(lenBytes)
        out.write(typeBytes)
        out.write(data)
        out.write(crcBytes)
    }

    private fun writeUInt32BE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }
}
