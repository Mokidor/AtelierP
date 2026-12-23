package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.model.ParsedMetadata
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.zip.Inflater

/**
 * Pure-Kotlin binary PNG metadata parser supporting `tEXt`, `iTXt` (uncompressed and zlib-compressed),
 * and `zTXt` chunks for A1111 `parameters` and ComfyUI `prompt` / `workflow` payloads.
 */
object PngMetadataParser {

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(),
        0x50, // P
        0x4E, // N
        0x47, // G
        0x0D, // \r
        0x0A, // \n
        0x1A, // EOF
        0x0A, // \n
    )

    const val MAX_CHUNK_DECOMPRESSED_BYTES: Int = 4 * 1024 * 1024 // 4 MiB per-chunk guard
    const val MAX_TOTAL_DECOMPRESSED_BYTES: Int = 8 * 1024 * 1024 // 8 MiB file-wide budget

    private data class DecodedTextChunk(
        val keyword: String,
        val value: String,
        val decodedByteCount: Int,
    )

    fun isPng(bytes: ByteArray): Boolean {
        if (bytes.size < PNG_SIGNATURE.size) return false
        for (i in PNG_SIGNATURE.indices) {
            if (bytes[i] != PNG_SIGNATURE[i]) return false
        }
        return true
    }

    /**
     * Extracts image width and height from the PNG `IHDR` chunk if present.
     */
    fun extractImageDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (!isPng(bytes)) return null
        var offset = PNG_SIGNATURE.size
        while (offset + 12 <= bytes.size) {
            val lengthLong = readUInt32BE(bytes, offset)
            val dataStart = offset + 8
            if (lengthLong < 0L || dataStart + lengthLong + 4L > bytes.size.toLong()) break
            val length = lengthLong.toInt()
            val chunkType = String(bytes, offset + 4, 4, StandardCharsets.US_ASCII)
            if (chunkType == "IHDR" && length >= 8) {
                val width = readUInt32BE(bytes, dataStart).toInt()
                val height = readUInt32BE(bytes, dataStart + 4).toInt()
                return if (width > 0 && height > 0) width to height else null
            }
            if (chunkType == "IEND") break
            offset = dataStart + length + 4
        }
        return null
    }

    /**
     * Extracts all textual metadata chunks (`tEXt`, `iTXt`, `zTXt`) keyed by chunk keyword,
     * enforcing both [MAX_CHUNK_DECOMPRESSED_BYTES] per chunk and [MAX_TOTAL_DECOMPRESSED_BYTES]
     * across the entire PNG file.
     */
    fun extractTextChunks(bytes: ByteArray): Map<String, String> {
        if (!isPng(bytes)) return emptyMap()

        val chunks = LinkedHashMap<String, String>()
        var remainingBudget = MAX_TOTAL_DECOMPRESSED_BYTES
        var offset = PNG_SIGNATURE.size

        while (offset + 12 <= bytes.size) {
            val lengthLong = readUInt32BE(bytes, offset)
            val dataStart = offset + 8
            if (lengthLong < 0L || dataStart + lengthLong + 4L > bytes.size.toLong()) {
                break
            }
            val length = lengthLong.toInt()
            val chunkType = String(bytes, offset + 4, 4, StandardCharsets.US_ASCII)

            if (chunkType == "IEND") break

            if (remainingBudget > 0 && (chunkType == "tEXt" || chunkType == "iTXt" || chunkType == "zTXt")) {
                val chunkLimit = minOf(MAX_CHUNK_DECOMPRESSED_BYTES, remainingBudget)
                val decoded = when (chunkType) {
                    "tEXt" -> parseTextChunk(bytes, dataStart, length, chunkLimit)
                    "iTXt" -> parseITXtChunk(bytes, dataStart, length, chunkLimit)
                    "zTXt" -> parseZTxtChunk(bytes, dataStart, length, chunkLimit)
                    else -> null
                }
                if (decoded != null) {
                    chunks[decoded.keyword] = decoded.value
                    remainingBudget = (remainingBudget - decoded.decodedByteCount).coerceAtLeast(0)
                }
            }

            offset = dataStart + length + 4
        }

        return chunks
    }

    /**
     * Parses AI generation metadata from raw PNG bytes.
     * Supports A1111 `parameters` and ComfyUI `prompt` + `workflow` dual extraction,
     * preserving raw `workflowApiJson`, `workflowUiJson`, `workflowNodeCount`, and extracted `resources`.
     */
    fun parse(bytes: ByteArray): ParsedMetadata? {
        val textChunks = extractTextChunks(bytes)
        if (textChunks.isEmpty()) return null

        val lowerMap = textChunks.entries.associate { it.key.lowercase() to it.value }
        val extractedWorkflow = ComfyMetaExtractor.extractFromPngChunks(
            promptChunk = lowerMap["prompt"],
            workflowChunk = lowerMap["workflow"],
        )

        val workflowResources = WorkflowDependencyExtractor.extract(extractedWorkflow)

        lowerMap["parameters"]?.takeIf { it.isNotBlank() }?.let { params ->
            val parsed = ParameterTextParser.parse(params, rawFormat = "png_a1111")
            val combinedResources = WorkflowDependencyExtractor.mergeWithExternalResources(
                externalResources = parsed.resources,
                workflowResources = workflowResources,
            )
            val enriched = parsed.copy(
                resources = combinedResources,
                workflowApiJson = extractedWorkflow.workflowApiJson,
                workflowUiJson = extractedWorkflow.workflowUiJson,
                workflowNodeCount = extractedWorkflow.workflowNodeCount,
            )
            if (!enriched.isEmpty) return enriched
        }

        extractedWorkflow.apiGraphObject?.let { apiObj ->
            val base = ComfyPromptGraphParser.parsePromptObject(apiObj)
                ?: ParsedMetadata(rawFormat = "comfyui_prompt")
            val inlineResources = MetaResourceExtractor.extractFromInlinePromptTags(base.positivePrompt)
            val combinedResources = WorkflowDependencyExtractor.mergeWithExternalResources(
                externalResources = base.resources + inlineResources,
                workflowResources = workflowResources,
            )
            return base.copy(
                resources = combinedResources,
                workflowApiJson = extractedWorkflow.workflowApiJson,
                workflowUiJson = extractedWorkflow.workflowUiJson,
                workflowNodeCount = extractedWorkflow.workflowNodeCount,
            )
        }

        extractedWorkflow.uiGraphObject?.let { uiObj ->
            val base = ComfyPromptGraphParser.parseWorkflowObject(uiObj)
                ?: ParsedMetadata(rawFormat = "comfyui_workflow")
            val inlineResources = MetaResourceExtractor.extractFromInlinePromptTags(base.positivePrompt)
            val combinedResources = WorkflowDependencyExtractor.mergeWithExternalResources(
                externalResources = base.resources + inlineResources,
                workflowResources = workflowResources,
            )
            return base.copy(
                resources = combinedResources,
                workflowApiJson = extractedWorkflow.workflowApiJson,
                workflowUiJson = extractedWorkflow.workflowUiJson,
                workflowNodeCount = extractedWorkflow.workflowNodeCount,
            )
        }

        // Fallback if raw prompt/workflow chunk was non-standard or partial
        lowerMap["prompt"]?.takeIf { it.isNotBlank() }?.let { promptJson ->
            ComfyPromptGraphParser.parsePromptJson(promptJson)?.let { return it }
        }

        lowerMap["workflow"]?.takeIf { it.isNotBlank() }?.let { workflowJson ->
            ComfyPromptGraphParser.parseWorkflowJson(workflowJson)?.let { return it }
        }

        return null
    }

    private fun parseTextChunk(
        bytes: ByteArray,
        start: Int,
        length: Int,
        maxDecodedBytes: Int,
    ): DecodedTextChunk? {
        val end = start + length
        val nullIdx = findNullByte(bytes, start, end)
        if (nullIdx <= start) return null
        val keywordLen = nullIdx - start
        val textStart = nullIdx + 1
        val textLen = (end - textStart).coerceAtLeast(0)
        if (textLen > maxDecodedBytes) return null
        val keyword = String(bytes, start, keywordLen, StandardCharsets.ISO_8859_1)
        val text = decodeUtf8OrIso88591(bytes, textStart, textLen)
        return DecodedTextChunk(
            keyword = keyword,
            value = text,
            decodedByteCount = keywordLen + textLen,
        )
    }

    private fun parseITXtChunk(
        bytes: ByteArray,
        start: Int,
        length: Int,
        maxDecodedBytes: Int,
    ): DecodedTextChunk? {
        val end = start + length
        val keywordEnd = findNullByte(bytes, start, end)
        if (keywordEnd <= start || keywordEnd + 2 >= end) return null

        val keywordLen = keywordEnd - start
        val keyword = String(bytes, start, keywordLen, StandardCharsets.ISO_8859_1)
        val compressionFlag = bytes[keywordEnd + 1].toInt() and 0xFF
        val compressionMethod = bytes[keywordEnd + 2].toInt() and 0xFF

        val langStart = keywordEnd + 3
        val langEnd = findNullByte(bytes, langStart, end)
        if (langEnd < 0 || langEnd >= end) return null

        val translatedStart = langEnd + 1
        val translatedEnd = findNullByte(bytes, translatedStart, end)
        if (translatedEnd < 0 || translatedEnd >= end) return null

        val textStart = translatedEnd + 1
        val textLen = (end - textStart).coerceAtLeast(0)

        val textBytes = if (compressionFlag == 1) {
            if (compressionMethod != 0) return null
            inflateZlib(bytes, textStart, textLen, maxDecodedBytes) ?: return null
        } else {
            if (textLen > maxDecodedBytes) return null
            bytes.copyOfRange(textStart, textStart + textLen)
        }

        return DecodedTextChunk(
            keyword = keyword,
            value = String(textBytes, StandardCharsets.UTF_8),
            decodedByteCount = keywordLen + textBytes.size,
        )
    }

    private fun parseZTxtChunk(
        bytes: ByteArray,
        start: Int,
        length: Int,
        maxDecodedBytes: Int,
    ): DecodedTextChunk? {
        val end = start + length
        val keywordEnd = findNullByte(bytes, start, end)
        if (keywordEnd <= start || keywordEnd + 1 >= end) return null

        val keywordLen = keywordEnd - start
        val keyword = String(bytes, start, keywordLen, StandardCharsets.ISO_8859_1)
        val compressionMethod = bytes[keywordEnd + 1].toInt() and 0xFF
        if (compressionMethod != 0) return null

        val compressedStart = keywordEnd + 2
        val compressedLen = (end - compressedStart).coerceAtLeast(0)
        val inflated = inflateZlib(bytes, compressedStart, compressedLen, maxDecodedBytes) ?: return null
        return DecodedTextChunk(
            keyword = keyword,
            value = decodeUtf8OrIso88591(inflated, 0, inflated.size),
            decodedByteCount = keywordLen + inflated.size,
        )
    }

    private fun decodeUtf8OrIso88591(bytes: ByteArray, offset: Int, length: Int): String {
        if (length <= 0) return ""
        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, offset, length, StandardCharsets.ISO_8859_1)
        }
    }

    private fun inflateZlib(
        source: ByteArray,
        offset: Int,
        length: Int,
        maxBytes: Int,
    ): ByteArray? {
        if (length <= 0) return ByteArray(0)
        if (maxBytes <= 0) return null
        val inflater = Inflater()
        return try {
            inflater.setInput(source, offset, length)
            val output = ByteArrayOutputStream(minOf(length * 2, 65536))
            val buffer = ByteArray(4096)
            var total = 0
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    total += count
                    if (total > maxBytes) return null
                    output.write(buffer, 0, count)
                }
            }
            output.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun findNullByte(bytes: ByteArray, fromIndex: Int, endExclusive: Int): Int {
        for (i in fromIndex until endExclusive) {
            if (bytes[i] == 0.toByte()) return i
        }
        return -1
    }

    private fun readUInt32BE(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 3].toLong() and 0xFFL)
}
