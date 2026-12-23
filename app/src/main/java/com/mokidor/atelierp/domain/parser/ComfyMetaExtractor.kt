package com.mokidor.atelierp.domain.parser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class ExtractedComfyWorkflow(
    val workflowApiJson: String? = null,
    val workflowUiJson: String? = null,
    val workflowNodeCount: Int = 0,
    val apiGraphObject: JsonObject? = null,
    val uiGraphObject: JsonObject? = null,
) {
    val hasWorkflow: Boolean
        get() = !workflowApiJson.isNullOrBlank() || !workflowUiJson.isNullOrBlank()
}

/**
 * Extracts and splits ComfyUI API prompt graphs (`workflowApiJson`) and UI graphs
 * (`workflowUiJson`) from discovery `meta.comfy` payloads or PNG metadata chunks,
 * sanitizing non-standard JS JSON literals (`undefined`, `NaN`, `Infinity`) before parsing.
 */
object ComfyMetaExtractor {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun extractFromMeta(meta: JsonObject): ExtractedComfyWorkflow {
        val comfyElem = meta["comfy"] ?: return ExtractedComfyWorkflow()
        return when (comfyElem) {
            is JsonPrimitive -> {
                val raw = comfyElem.contentOrNull?.trim().orEmpty()
                if (raw.isEmpty()) ExtractedComfyWorkflow() else extractFromRawComfy(raw)
            }
            is JsonObject -> extractFromComfyObject(comfyElem)
            else -> ExtractedComfyWorkflow()
        }
    }

    fun extractFromRawComfy(rawComfy: String): ExtractedComfyWorkflow {
        val trimmed = rawComfy.trim()
        if (trimmed.isEmpty()) return ExtractedComfyWorkflow()
        val sanitized = JsonSanitizer.sanitizeNonStandardJson(trimmed)
        val parsed = runCatching { lenientJson.parseToJsonElement(sanitized) }.getOrNull() as? JsonObject
            ?: return ExtractedComfyWorkflow()
        return extractFromComfyObject(parsed)
    }

    fun extractFromComfyObject(comfyObj: JsonObject): ExtractedComfyWorkflow {
        val promptObj = parseNestedJsonObject(comfyObj["prompt"])?.takeIf(::isValidApiNodeGraph)
        val workflowObj = parseNestedJsonObject(comfyObj["workflow"])?.takeIf(::isValidUiWorkflowGraph)

        if (promptObj != null || workflowObj != null) {
            return buildResult(apiObj = promptObj, uiObj = workflowObj)
        }

        // Direct un-wrapped API prompt graph stored directly under meta["comfy"]
        if (isValidApiNodeGraph(comfyObj)) {
            return buildResult(apiObj = comfyObj, uiObj = null)
        }

        // Direct un-wrapped UI workflow graph stored directly under meta["comfy"]
        if (isValidUiWorkflowGraph(comfyObj)) {
            return buildResult(apiObj = null, uiObj = comfyObj)
        }

        return ExtractedComfyWorkflow()
    }

    fun extractFromPngChunks(
        promptChunk: String?,
        workflowChunk: String?,
    ): ExtractedComfyWorkflow {
        val apiObj = promptChunk
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(::parseSanitizedJsonObject)
            ?.takeIf(::isValidApiNodeGraph)

        val uiObj = workflowChunk
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(::parseSanitizedJsonObject)
            ?.takeIf(::isValidUiWorkflowGraph)

        return buildResult(apiObj = apiObj, uiObj = uiObj)
    }

    fun isValidApiNodeGraph(obj: JsonObject): Boolean {
        if (obj.isEmpty()) return false
        if (obj.containsKey("nodes") || obj.containsKey("links")) return false
        return obj.values.any { value ->
            value is JsonObject && value["class_type"] is JsonPrimitive
        }
    }

    fun isValidUiWorkflowGraph(obj: JsonObject): Boolean {
        if (obj.isEmpty()) return false
        return obj["nodes"] is JsonArray
    }

    private fun buildResult(apiObj: JsonObject?, uiObj: JsonObject?): ExtractedComfyWorkflow {
        val nodeCount = when {
            apiObj != null -> apiObj.values.count { it is JsonObject }
            uiObj != null -> (uiObj["nodes"] as? JsonArray)?.size ?: 0
            else -> 0
        }
        return ExtractedComfyWorkflow(
            workflowApiJson = apiObj?.toString(),
            workflowUiJson = uiObj?.toString(),
            workflowNodeCount = nodeCount,
            apiGraphObject = apiObj,
            uiGraphObject = uiObj,
        )
    }

    private fun parseNestedJsonObject(element: JsonElement?): JsonObject? {
        if (element == null || element is JsonNull) return null
        return when (element) {
            is JsonObject -> element
            is JsonPrimitive -> {
                val raw = element.contentOrNull?.trim().orEmpty()
                if (raw.isEmpty() || raw == "null" || raw == "undefined") null else parseSanitizedJsonObject(raw)
            }
            else -> null
        }
    }

    private fun parseSanitizedJsonObject(raw: String): JsonObject? {
        val sanitized = JsonSanitizer.sanitizeNonStandardJson(raw)
        return runCatching { lenientJson.parseToJsonElement(sanitized) }.getOrNull() as? JsonObject
    }
}
