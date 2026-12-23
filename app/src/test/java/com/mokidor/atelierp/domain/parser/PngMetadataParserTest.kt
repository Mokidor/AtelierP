package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.model.LoraSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.Deflater

class PngMetadataParserTest {

    @Test
    fun `parses A1111 parameters from PNG tEXt chunk`() {
        val a1111Text = """
            masterpiece, best quality, 1girl, silver hair, <lora:anime_style:0.85>
            Negative prompt: lowres, bad anatomy, worst quality
            Steps: 28, Sampler: DPM++ 2M, Schedule type: Karras, CFG scale: 7.5, Seed: 9876543210987654321, Size: 832x1216, Model: illustriousXL_v10
        """.trimIndent()

        val pngBytes = buildSyntheticPng(
            width = 832,
            height = 1216,
            chunks = listOf(buildTextChunk("parameters", a1111Text)),
        )

        assertTrue(PngMetadataParser.isPng(pngBytes))
        assertEquals(832 to 1216, PngMetadataParser.extractImageDimensions(pngBytes))

        val parsed = PngMetadataParser.parse(pngBytes)
        assertNotNull(parsed)
        parsed!!
        assertEquals("masterpiece, best quality, 1girl, silver hair", parsed.positivePrompt)
        assertEquals("lowres, bad anatomy, worst quality", parsed.negativePrompt)
        assertEquals(28, parsed.steps)
        assertEquals("DPM++ 2M", parsed.sampler)
        assertEquals("Karras", parsed.scheduler)
        assertEquals(7.5, parsed.cfg!!, 0.0001)
        assertEquals("9876543210987654321", parsed.seed)
        assertEquals(832, parsed.width)
        assertEquals(1216, parsed.height)
        assertEquals("illustriousXL_v10", parsed.baseModel)
        assertEquals(listOf(LoraSpec("anime_style", 0.85f, 0.85f)), parsed.loras)
        assertEquals("png_a1111", parsed.rawFormat)
    }

    @Test
    fun `parses ComfyUI prompt JSON from uncompressed UTF-8 iTXt chunk`() {
        val comfyPromptJson = """
            {
              "1": {
                "class_type": "CheckpointLoaderSimple",
                "inputs": { "ckpt_name": "waiNSFWIllustrious_v14.safetensors" }
              },
              "2": {
                "class_type": "LoraLoader",
                "inputs": {
                  "model": ["1", 0],
                  "clip": ["1", 1],
                  "lora_name": "watercolor_v2.safetensors",
                  "strength_model": 0.75,
                  "strength_clip": 0.5
                }
              },
              "3": {
                "class_type": "CLIPTextEncode",
                "inputs": {
                  "text": "水彩插画, 1girl, lantern festival",
                  "clip": ["2", 1]
                }
              },
              "4": {
                "class_type": "CLIPTextEncode",
                "inputs": {
                  "text": "blurry, watermark",
                  "clip": ["2", 1]
                }
              },
              "5": {
                "class_type": "EmptyLatentImage",
                "inputs": { "width": 1024, "height": 1536, "batch_size": 1 }
              },
              "6": {
                "class_type": "KSampler",
                "inputs": {
                  "model": ["2", 0],
                  "positive": ["3", 0],
                  "negative": ["4", 0],
                  "latent_image": ["5", 0],
                  "seed": 1234567890123456789,
                  "steps": 30,
                  "cfg": 6.5,
                  "sampler_name": "euler_ancestral",
                  "scheduler": "karras",
                  "denoise": 1.0
                }
              }
            }
        """.trimIndent()

        val pngBytes = buildSyntheticPng(
            width = 1024,
            height = 1536,
            chunks = listOf(buildITXtChunk("prompt", comfyPromptJson, compressed = false)),
        )

        val parsed = PngMetadataParser.parse(pngBytes)
        assertNotNull(parsed)
        parsed!!
        assertEquals("水彩插画, 1girl, lantern festival", parsed.positivePrompt)
        assertEquals("blurry, watermark", parsed.negativePrompt)
        assertEquals("waiNSFWIllustrious_v14.safetensors", parsed.baseModel)
        assertEquals(listOf(LoraSpec("watercolor_v2.safetensors", 0.75f, 0.5f)), parsed.loras)
        assertEquals("1234567890123456789", parsed.seed)
        assertEquals(30, parsed.steps)
        assertEquals(6.5, parsed.cfg!!, 0.0001)
        assertEquals("euler_ancestral", parsed.sampler)
        assertEquals("karras", parsed.scheduler)
        assertEquals(1024, parsed.width)
        assertEquals(1536, parsed.height)
        assertEquals("comfyui_prompt", parsed.rawFormat)
    }

    @Test
    fun `parses zlib-compressed iTXt ComfyUI graph with ConditioningZeroOut and FluxGuidance`() {
        val fluxPromptJson = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "flux1-krea-dev.safetensors", "weight_dtype": "default" } },
              "2": { "class_type": "LoraLoaderModelOnly", "inputs": { "model": ["1", 0], "lora_name": "cinematic_v1.safetensors", "strength_model": 0.9 } },
              "3": { "class_type": "CLIPTextEncode", "inputs": { "text": "cinematic portrait of a cyberpunk florist", "clip": ["99", 0] } },
              "4": { "class_type": "FluxGuidance", "inputs": { "conditioning": ["3", 0], "guidance": 3.5 } },
              "5": { "class_type": "ConditioningZeroOut", "inputs": { "conditioning": ["3", 0] } },
              "6": { "class_type": "EmptySD3LatentImage", "inputs": { "width": 1152, "height": 896, "batch_size": 1 } },
              "7": {
                "class_type": "KSampler",
                "inputs": {
                  "model": ["2", 0],
                  "positive": ["4", 0],
                  "negative": ["5", 0],
                  "latent_image": ["6", 0],
                  "seed": 9007199254740993,
                  "steps": 24,
                  "cfg": 1.0,
                  "sampler_name": "euler",
                  "scheduler": "simple",
                  "denoise": 1.0
                }
              }
            }
        """.trimIndent()

        val pngBytes = buildSyntheticPng(
            width = 1152,
            height = 896,
            chunks = listOf(buildITXtChunk("prompt", fluxPromptJson, compressed = true)),
        )

        val parsed = PngMetadataParser.parse(pngBytes)
        assertNotNull(parsed)
        parsed!!
        assertEquals("cinematic portrait of a cyberpunk florist", parsed.positivePrompt)
        assertEquals("", parsed.negativePrompt)
        assertEquals("flux1-krea-dev.safetensors", parsed.baseModel)
        assertEquals(listOf(LoraSpec("cinematic_v1.safetensors", 0.9f, 0.9f)), parsed.loras)
        assertEquals("9007199254740993", parsed.seed)
        assertEquals(24, parsed.steps)
        assertEquals(1.0, parsed.cfg!!, 0.0001)
        assertEquals("euler", parsed.sampler)
        assertEquals("simple", parsed.scheduler)
        assertEquals(1152, parsed.width)
        assertEquals(896, parsed.height)
    }

    @Test
    fun `parses SamplerCustomAdvanced graph from compressed iTXt`() {
        val advancedGraph = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "dit_v2.safetensors" } },
              "2": { "class_type": "CLIPTextEncode", "inputs": { "text": "neon alley in rain", "clip": ["10", 0] } },
              "3": { "class_type": "FluxGuidance", "inputs": { "conditioning": ["2", 0], "guidance": 4.0 } },
              "4": { "class_type": "BasicGuider", "inputs": { "model": ["1", 0], "conditioning": ["3", 0] } },
              "5": { "class_type": "RandomNoise", "inputs": { "noise_seed": 4242424242424242 } },
              "6": { "class_type": "KSamplerSelect", "inputs": { "sampler_name": "dpmpp_2m" } },
              "7": { "class_type": "BasicScheduler", "inputs": { "model": ["1", 0], "scheduler": "beta", "steps": 22, "denoise": 1.0 } },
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

        val pngBytes = buildSyntheticPng(
            width = 1024,
            height = 1024,
            chunks = listOf(buildITXtChunk("prompt", advancedGraph, compressed = true)),
        )

        val parsed = PngMetadataParser.parse(pngBytes)
        assertNotNull(parsed)
        parsed!!
        assertEquals("neon alley in rain", parsed.positivePrompt)
        assertEquals("dit_v2.safetensors", parsed.baseModel)
        assertEquals("4242424242424242", parsed.seed)
        assertEquals(22, parsed.steps)
        assertEquals(4.0, parsed.cfg!!, 0.0001)
        assertEquals("dpmpp_2m", parsed.sampler)
        assertEquals("beta", parsed.scheduler)
        assertEquals(1024, parsed.width)
        assertEquals(1024, parsed.height)
    }

    @Test
    fun `falls back to ComfyUI workflow chunk when prompt chunk is absent`() {
        val workflowJson = """
            {
              "nodes": [
                { "id": 1, "type": "CheckpointLoaderSimple", "widgets_values": ["anime_v3.safetensors"] },
                { "id": 2, "type": "CLIPTextEncode", "widgets_values": ["starry sky over castle"] },
                { "id": 3, "type": "CLIPTextEncode", "widgets_values": ["low quality"] },
                { "id": 4, "type": "EmptyLatentImage", "widgets_values": [768, 1024, 1] },
                { "id": 5, "type": "KSampler", "widgets_values": [555666777888, "fixed", 25, 7.0, "euler", "normal", 1] }
              ],
              "links": []
            }
        """.trimIndent()

        val pngBytes = buildSyntheticPng(
            width = 768,
            height = 1024,
            chunks = listOf(buildTextChunk("workflow", workflowJson)),
        )

        val parsed = PngMetadataParser.parse(pngBytes)
        assertNotNull(parsed)
        parsed!!
        assertEquals("starry sky over castle", parsed.positivePrompt)
        assertEquals("low quality", parsed.negativePrompt)
        assertEquals("anime_v3.safetensors", parsed.baseModel)
        assertEquals("555666777888", parsed.seed)
        assertEquals(25, parsed.steps)
        assertEquals(7.0, parsed.cfg!!, 0.0001)
        assertEquals("euler", parsed.sampler)
        assertEquals("normal", parsed.scheduler)
        assertEquals(768, parsed.width)
        assertEquals(1024, parsed.height)
        assertEquals("comfyui_workflow", parsed.rawFormat)
    }

    @Test
    fun `returns null safely for invalid or non-PNG bytes`() {
        assertFalse(PngMetadataParser.isPng(ByteArray(0)))
        assertNull(PngMetadataParser.parse(ByteArray(0)))

        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        assertFalse(PngMetadataParser.isPng(jpegBytes))
        assertNull(PngMetadataParser.parse(jpegBytes))
        assertNull(PngMetadataParser.extractImageDimensions(jpegBytes))

        val truncatedPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x50, // declares 80 bytes but ends immediately
            0x74, 0x45, 0x58, 0x74,
        )
        assertTrue(PngMetadataParser.isPng(truncatedPng))
        assertEquals(emptyMap<String, String>(), PngMetadataParser.extractTextChunks(truncatedPng))
        assertNull(PngMetadataParser.parse(truncatedPng))
    }

    @Test
    fun `dual-captures both prompt API JSON and workflow UI JSON plus rgthree resources from PNG`() {
        val promptChunk = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "z_turbo_fp8.safetensors" } },
              "2": { "class_type": "VAELoader", "inputs": { "vae_name": "ae.safetensors" } },
              "3": {
                "class_type": "Power Lora Loader (rgthree)",
                "inputs": {
                  "model": ["1", 0],
                  "lora_1": { "on": true, "lora": "styles/ukiyoe_v2.safetensors", "strength": 0.7 }
                }
              },
              "4": { "class_type": "CLIPTextEncode", "inputs": { "text": "great wave woodblock print", "clip": ["9", 0] } },
              "5": { "class_type": "KSampler", "inputs": { "model": ["3", 0], "positive": ["4", 0], "seed": 888999, "steps": 12, "cfg": 1.0, "sampler_name": "euler", "scheduler": "simple" } }
            }
        """.trimIndent()
        val workflowChunk = """
            {
              "nodes": [
                { "id": 1, "type": "UNETLoader" },
                { "id": 2, "type": "VAELoader" },
                { "id": 3, "type": "Power Lora Loader (rgthree)" },
                { "id": 4, "type": "CLIPTextEncode" },
                { "id": 5, "type": "KSampler" }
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
        assertNotNull(parsed.workflowApiJson)
        assertNotNull(parsed.workflowUiJson)
        assertEquals(5, parsed.workflowNodeCount)
        assertTrue(parsed.workflowApiJson!!.contains("z_turbo_fp8.safetensors"))
        assertTrue(parsed.workflowUiJson!!.contains("\"nodes\""))
        assertEquals("z_turbo_fp8.safetensors", parsed.baseModel)
        assertTrue(parsed.resources.any { it.type == "DiffusionModel" && it.fileName == "z_turbo_fp8.safetensors" })
        assertTrue(parsed.resources.any { it.type == "VAE" && it.fileName == "ae.safetensors" })
        assertTrue(parsed.resources.any { it.type == "LORA" && it.fileName == "styles/ukiyoe_v2.safetensors" && it.weight == 0.7f })
        assertEquals(listOf(LoraSpec("styles/ukiyoe_v2.safetensors", 0.7f, 0.7f)), parsed.loras)
    }

    // --- Pure binary PNG test builders ---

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
        ihdr[8] = 8 // bit depth
        ihdr[9] = 2 // RGB
        writeChunk(out, "IHDR", ihdr)

        for ((type, data) in chunks) {
            writeChunk(out, type, data)
        }

        writeChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun buildTextChunk(keyword: String, text: String): Pair<String, ByteArray> {
        val out = ByteArrayOutputStream()
        out.write(keyword.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0)
        out.write(text.toByteArray(StandardCharsets.ISO_8859_1))
        return "tEXt" to out.toByteArray()
    }

    private fun buildITXtChunk(
        keyword: String,
        text: String,
        compressed: Boolean,
        languageTag: String = "",
        translatedKeyword: String = "",
    ): Pair<String, ByteArray> {
        val out = ByteArrayOutputStream()
        out.write(keyword.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0)
        out.write(if (compressed) 1 else 0)
        out.write(0) // zlib compression method
        out.write(languageTag.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0)
        out.write(translatedKeyword.toByteArray(StandardCharsets.UTF_8))
        out.write(0)
        val utf8Bytes = text.toByteArray(StandardCharsets.UTF_8)
        if (compressed) {
            out.write(deflateZlib(utf8Bytes))
        } else {
            out.write(utf8Bytes)
        }
        return "iTXt" to out.toByteArray()
    }

    private fun deflateZlib(input: ByteArray): ByteArray {
        val deflater = Deflater()
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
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
