package com.mokidor.atelierp.domain.parser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonSanitizerTest {

    @Test
    fun `sanitizes undefined, NaN, Infinity, -Infinity, and trailing commas outside strings`() {
        val dirty = """
            {
              "prompt": {
                "1": {
                  "class_type": "KSampler",
                  "inputs": {
                    "seed": 12345,
                    "badNan": NaN,
                    "posInf": Infinity,
                    "negInf": -Infinity,
                    "arr": [1, undefined, NaN, -Infinity, Infinity,],
                  },
                },
              },
              "workflow": undefined,
            }
        """.trimIndent()

        val clean = JsonSanitizer.sanitizeNonStandardJson(dirty)
        val parsed = Json.parseToJsonElement(clean).jsonObject

        assertEquals(JsonNull, parsed["workflow"])
        val inputs = parsed["prompt"]!!.jsonObject["1"]!!.jsonObject["inputs"]!!.jsonObject
        assertEquals(JsonNull, inputs["badNan"])
        assertEquals(JsonNull, inputs["posInf"])
        assertEquals(JsonNull, inputs["negInf"])
        assertEquals("12345", inputs["seed"]!!.jsonPrimitive.content)
    }

    @Test
    fun `preserves literal undefined, NaN, Infinity, and escaped quotes inside JSON strings`() {
        val dirty = """
            {
              "text": "Keep undefined, NaN, Infinity, -Infinity and escaped \"undefined\" \\\"NaN\\\" intact, }",
              "actualUndefined": undefined,
              "actualNan": NaN
            }
        """.trimIndent()

        val clean = JsonSanitizer.sanitizeNonStandardJson(dirty)
        val parsed = Json.parseToJsonElement(clean).jsonObject

        assertEquals(
            "Keep undefined, NaN, Infinity, -Infinity and escaped \"undefined\" \\\"NaN\\\" intact, }",
            parsed["text"]!!.jsonPrimitive.content,
        )
        assertEquals(JsonNull, parsed["actualUndefined"])
        assertEquals(JsonNull, parsed["actualNan"])
    }

    @Test
    fun `ComfyMetaExtractor splits prompt and handles undefined workflow in meta comfy string`() {
        val rawComfyString = """{"prompt":{"1":{"class_type":"UNETLoader","inputs":{"unet_name":"z_turbo.safetensors"}},"2":{"class_type":"KSampler","inputs":{"seed":999,"extra":NaN}}},"workflow":undefined}"""
        val metaJson = Json.parseToJsonElement(
            """{"comfy": ${Json.encodeToString(kotlinx.serialization.serializer(), rawComfyString)}}""",
        ).jsonObject

        val extracted = ComfyMetaExtractor.extractFromMeta(metaJson)
        assertTrue(extracted.hasWorkflow)
        assertNotNull(extracted.workflowApiJson)
        assertNull(extracted.workflowUiJson)
        assertEquals(2, extracted.workflowNodeCount)
        assertTrue(extracted.workflowApiJson!!.contains("z_turbo.safetensors"))
    }
}
