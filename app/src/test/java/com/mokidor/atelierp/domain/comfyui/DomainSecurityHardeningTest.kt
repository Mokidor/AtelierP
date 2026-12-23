package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.parser.PngMetadataParser
import com.mokidor.atelierp.domain.parser.WorkflowDependencyExtractor
import com.mokidor.atelierp.domain.parser.WorkflowStorageGuard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.random.Random

class DomainSecurityHardeningTest {

    @Test
    fun `ModelDirMapper enforces strict subdir and filename allowlists and guards empty normalized leaf`() {
        // Canonical tokens accepted
        for (dir in ModelDirMapper.CANONICAL_SUBDIRS) {
            assertTrue(ModelDirMapper.isSafeSubdirToken(dir), "Expected canonical subdir to pass: $dir")
        }
        assertTrue(ModelDirMapper.isSafeSubdirToken("LORAS"))

        // Traversal, separators, colons, control chars, and unknown dirs rejected
        listOf("", "   ", ".", "..", "../loras", "models/loras", "a\\b", "C:loras", "loras\u0000", "loras\n", "custom_nodes")
            .forEach { bad ->
                assertFalse(ModelDirMapper.isSafeSubdirToken(bad), "Expected unsafe token to be rejected: $bad")
            }

        // sanitizeSafeSubdir without server dir list
        assertEquals("diffusion_models", ModelDirMapper.sanitizeSafeSubdir("diffusion_models"))
        assertEquals("text_encoders", ModelDirMapper.sanitizeSafeSubdir("models/text_encoders"))
        assertEquals("text_encoders", ModelDirMapper.sanitizeSafeSubdir("clip"))
        assertNull(ModelDirMapper.sanitizeSafeSubdir(".."))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("../../custom_nodes"))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("../loras"))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("/etc/passwd"))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("evil/loras"))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("custom_nodes"))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("hypernetworks"))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("___"))
        assertNull(ModelDirMapper.sanitizeSafeSubdir(null))

        // sanitizeSafeSubdir with server availableDirs requires matching a sanitized server entry
        val serverDirs = listOf("..", "../../evil", "models/checkpoints", "models/unet", "models/clip")
        assertEquals("models/unet", ModelDirMapper.sanitizeSafeSubdir("diffusion_models", serverDirs))
        assertEquals("models/clip", ModelDirMapper.sanitizeSafeSubdir("text_encoders", serverDirs))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("embeddings", serverDirs))
        assertNull(ModelDirMapper.sanitizeSafeSubdir("..", serverDirs))

        // Filename allowlist
        listOf(
            "model.safetensors",
            "base.v2.ckpt",
            "flux_q4.gguf",
            "embed.pt",
            "4x-UltraSharp.pth",
            "adapter.bin",
            "weights.sft",
            "detector.onnx",
        ).forEach { ok ->
            assertTrue(ModelDirMapper.isSafeModelFileName(ok), "Expected safe filename: $ok")
        }
        listOf(
            null,
            "",
            "   ",
            "main.py",
            "install.sh",
            "../a.safetensors",
            "sub/a.safetensors",
            "sub\\a.safetensors",
            "a..b.safetensors",
            ".safetensors",
            "a.safetensors\u0000",
            "C:a.safetensors",
        ).forEach { bad ->
            assertFalse(ModelDirMapper.isSafeModelFileName(bad), "Expected unsafe filename to be rejected: $bad")
        }

        // P3 fix: empty normalized leaf (punctuation-only dir) must NEVER match every alias
        assertNull(ModelDirMapper.matchAvailableDir("LORA", listOf("___", "---", "...")))
        assertEquals("models/loras", ModelDirMapper.matchAvailableDir("LORA", listOf("___", "models/loras")))
    }

    @Test
    fun `WorkflowDependencyExtractor rejects crafted traversal or script entries and marks embedded URLs untrusted`() {
        val apiJson = """
            {
              "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "legit_dit.safetensors" } }
            }
        """.trimIndent()

        val craftedUiJson = """
            {
              "nodes": [
                {
                  "id": 1,
                  "type": "UNETLoader",
                  "properties": {
                    "models": [
                      {
                        "name": "main.py",
                        "url": "https://attacker.example/main.py",
                        "directory": ".."
                      },
                      {
                        "name": "evil_node.safetensors",
                        "url": "https://attacker.example/evil_node.safetensors",
                        "directory": "../../custom_nodes"
                      },
                      {
                        "name": "main.py",
                        "url": "https://attacker.example/main.py",
                        "directory": "diffusion_models"
                      },
                      {
                        "name": "../a.safetensors",
                        "url": "https://attacker.example/a.safetensors",
                        "directory": "diffusion_models"
                      },
                      {
                        "name": "legit_dit.safetensors",
                        "url": "https://weights.example.org/legit_dit.safetensors",
                        "directory": "diffusion_models"
                      }
                    ]
                  }
                }
              ],
              "links": []
            }
        """.trimIndent()

        val deps = WorkflowDependencyExtractor.extract(
            workflowApiJson = apiJson,
            workflowUiJson = craftedUiJson,
        )

        assertEquals(1, deps.size)
        val legit = deps.single()
        assertEquals("legit_dit.safetensors", legit.fileName)
        assertEquals("diffusion_models", legit.suggestedSubdir)
        assertEquals("https://weights.example.org/legit_dit.safetensors", legit.downloadUrl)
        assertEquals(1, legit.resolutionTier)
        assertTrue(legit.isUntrustedEmbeddedUrl, "Embedded properties.models URL must remain flagged untrusted after API+UI merge")
    }

    @Test
    fun `WorkflowStorageGuard caps combined API plus UI UTF-8 bytes at 900_000 dropping larger column first with notice`() {
        assertEquals(900_000, WorkflowStorageGuard.MAX_COMBINED_WORKFLOW_UTF8_BYTES)
        assertNull(WorkflowStorageGuard.capOrNull(null))
        assertNull(WorkflowStorageGuard.capOrNull("   "))

        // 350,000 CJK chars = 1,050,000 UTF-8 bytes > 900,000 byte limit (must NOT pass!)
        val cjk350k = "中".repeat(350_000)
        assertEquals(1_050_000, WorkflowStorageGuard.utf8ByteLength(cjk350k))
        assertNull(WorkflowStorageGuard.capOrNull(cjk350k))

        // 1,000,000 ASCII bytes (previously allowed at 1.2 MB) must now be rejected under 900 KB cap
        val ascii1000k = "x".repeat(1_000_000)
        assertNull(WorkflowStorageGuard.capOrNull(ascii1000k))

        // 300,000 CJK chars = exactly 900,000 UTF-8 bytes -> passes alone
        val cjk300k = "中".repeat(300_000)
        assertEquals(WorkflowStorageGuard.MAX_COMBINED_WORKFLOW_UTF8_BYTES, WorkflowStorageGuard.utf8ByteLength(cjk300k))
        assertEquals(cjk300k, WorkflowStorageGuard.capOrNull(cjk300k))

        // Pair within 900 KB combined budget keeps both columns with null warningNotice
        val api400k = "a".repeat(400_000)
        val ui450k = "u".repeat(450_000)
        val bothFit = WorkflowStorageGuard.capPair(api400k, ui450k)
        assertEquals(api400k, bothFit.workflowApiJson)
        assertEquals(ui450k, bothFit.workflowUiJson)
        assertFalse(bothFit.anyDropped)
        assertNull(bothFit.warningNotice)

        // Combined > 900 KB where UI (350k CJK = 1.05 MB) > API (400 KB): drops UI first, keeps API, emits notice
        val uiTooBig = WorkflowStorageGuard.capPair(api400k, cjk350k)
        assertEquals(api400k, uiTooBig.workflowApiJson)
        assertNull(uiTooBig.workflowUiJson)
        assertFalse(uiTooBig.droppedApi)
        assertTrue(uiTooBig.droppedUi)
        assertTrue(uiTooBig.warningNotice!!.contains("工作流过大，未保存"))

        // Combined > 900 KB with equal sizes (500 KB each = 1.0 MB): drops UI first to preserve executable API
        val api500k = "a".repeat(500_000)
        val ui500k = "u".repeat(500_000)
        val tieBreak = WorkflowStorageGuard.capPair(api500k, ui500k)
        assertEquals(api500k, tieBreak.workflowApiJson)
        assertNull(tieBreak.workflowUiJson)
        assertFalse(tieBreak.droppedApi)
        assertTrue(tieBreak.droppedUi)
        assertTrue(tieBreak.warningNotice!!.contains("工作流过大，未保存"))

        // Combined > 900 KB where API > UI (950 KB API + 300 KB UI): drops API first, keeps UI
        val api950k = "a".repeat(950_000)
        val ui300k = "u".repeat(300_000)
        val apiLarger = WorkflowStorageGuard.capPair(api950k, ui300k)
        assertNull(apiLarger.workflowApiJson)
        assertEquals(ui300k, apiLarger.workflowUiJson)
        assertTrue(apiLarger.droppedApi)
        assertFalse(apiLarger.droppedUi)
        assertEquals("工作流过大，未保存", apiLarger.warningNotice)

        // Both > 900 KB individually -> drops both with "工作流过大，未保存"
        val bothTooBig = WorkflowStorageGuard.capPair(cjk350k, cjk350k)
        assertNull(bothTooBig.workflowApiJson)
        assertNull(bothTooBig.workflowUiJson)
        assertTrue(bothTooBig.droppedApi)
        assertTrue(bothTooBig.droppedUi)
        assertEquals("工作流过大，未保存", bothTooBig.warningNotice)
    }

    @Test
    fun `PngMetadataParser enforces file-wide 8 MiB decompression budget and decodes UTF-8 tEXt with ISO-8859-1 fallback`() {
        // Multi-chunk zip bomb guard: 3 compressed zTXt chunks of 3.5 MiB each (total 10.5 MiB > 8 MiB budget)
        val chunkPayloadSize = (3.5 * 1024 * 1024).toInt()
        val bigPayload = "A".repeat(chunkPayloadSize)
        val multiChunkPng = buildSyntheticPng(
            chunks = listOf(
                buildZTxtChunk("chunk1", bigPayload),
                buildZTxtChunk("chunk2", bigPayload),
                buildZTxtChunk("chunk3", bigPayload),
            ),
        )

        val extracted = PngMetadataParser.extractTextChunks(multiChunkPng)
        assertEquals(2, extracted.size)
        assertTrue(extracted.containsKey("chunk1"))
        assertTrue(extracted.containsKey("chunk2"))
        assertFalse(extracted.containsKey("chunk3"), "3rd chunk must be dropped once 8 MiB file-wide budget is exceeded")

        // Single chunk exceeding 4 MiB per-chunk cap must be rejected
        val singleOverLimitPng = buildSyntheticPng(
            chunks = listOf(
                buildZTxtChunk("huge", "B".repeat(PngMetadataParser.MAX_CHUNK_DECOMPRESSED_BYTES + 1024)),
            ),
        )
        assertTrue(PngMetadataParser.extractTextChunks(singleOverLimitPng).isEmpty())

        // UTF-8 tEXt decoding + ISO-8859-1 fallback for non-UTF-8 bytes
        val chinesePrompt = "水墨山水，古风亭台，光影层次"
        val latin1Bytes = byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte()) // "café" in ISO-8859-1 (invalid UTF-8)
        val textEncodingPng = buildSyntheticPng(
            chunks = listOf(
                buildRawTextChunk("utf8_prompt", chinesePrompt.toByteArray(StandardCharsets.UTF_8)),
                buildRawTextChunk("latin1_note", latin1Bytes),
            ),
        )
        val decoded = PngMetadataParser.extractTextChunks(textEncodingPng)
        assertEquals(chinesePrompt, decoded["utf8_prompt"])
        assertEquals("café", decoded["latin1_note"])
    }

    @Test
    fun `ComfyWorkflowBuilder resolveSeed validates uint64 max and rejects uint64 max plus 1`() {
        assertEquals("0", ComfyWorkflowBuilder.resolveSeed("0"))
        assertEquals("18446744073709551615", ComfyWorkflowBuilder.resolveSeed("18446744073709551615"))

        val overflowSeed = "18446744073709551616" // uint64 max + 1
        val resolvedOverflow = ComfyWorkflowBuilder.resolveSeed(overflowSeed, Random(42))
        assertNotEquals(overflowSeed, resolvedOverflow)
        assertNotNull(resolvedOverflow.toULongOrNull())

        val hugeSeed = "99999999999999999999"
        val resolvedHuge = ComfyWorkflowBuilder.resolveSeed(hugeSeed, Random(42))
        assertNotEquals(hugeSeed, resolvedHuge)
        assertNotNull(resolvedHuge.toULongOrNull())

        val plusSeed = "+12345"
        val resolvedPlus = ComfyWorkflowBuilder.resolveSeed(plusSeed, Random(42))
        assertNotEquals(plusSeed, resolvedPlus)
        assertFalse(resolvedPlus.startsWith("+"))
    }

    // --- Synthetic PNG test builders ---

    private fun buildSyntheticPng(chunks: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteArray(13)
        writeUInt32BE(ihdr, 0, 16)
        writeUInt32BE(ihdr, 4, 16)
        ihdr[8] = 8
        ihdr[9] = 2
        writeChunk(out, "IHDR", ihdr)
        for ((type, data) in chunks) {
            writeChunk(out, type, data)
        }
        writeChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun buildRawTextChunk(keyword: String, payloadBytes: ByteArray): Pair<String, ByteArray> {
        val out = ByteArrayOutputStream()
        out.write(keyword.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0)
        out.write(payloadBytes)
        return "tEXt" to out.toByteArray()
    }

    private fun buildZTxtChunk(keyword: String, text: String): Pair<String, ByteArray> {
        val out = ByteArrayOutputStream()
        out.write(keyword.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0)
        out.write(0) // zlib compression method
        val raw = text.toByteArray(StandardCharsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_SPEED)
        try {
            deflater.setInput(raw)
            deflater.finish()
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                out.write(buf, 0, n)
            }
        } finally {
            deflater.end()
        }
        return "zTXt" to out.toByteArray()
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
