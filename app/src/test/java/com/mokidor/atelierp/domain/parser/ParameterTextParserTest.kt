package com.mokidor.atelierp.domain.parser

import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptEntry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ParameterTextParserTest {

    @Test
    fun `parses full A1111 parameter block with multiline prompts, inline LoRAs, and Lora hashes`() {
        val raw = """
            masterpiece, best quality, 1girl, <lora:style_ink:0.8>,
            standing in misty bamboo forest, <lora:detail_xl:0.6:0.4>
            Negative prompt: lowres, bad hands,
            extra digits, watermark
            Steps: 32, Sampler: DPM++ 2M SDE, Schedule type: Karras, CFG scale: 6.5, Seed: 18446744073709551615, Size: 896x1152, Model hash: 0123456789, Model: animeMix_v5, Lora hashes: "style_ink: aabbcc11, lighting_v2: ddeeff22", Clip skip: 2
        """.trimIndent()

        val parsed = ParameterTextParser.parse(raw)
        assertEquals(
            "masterpiece, best quality, 1girl\nstanding in misty bamboo forest",
            parsed.positivePrompt,
        )
        assertEquals("lowres, bad hands,\nextra digits, watermark", parsed.negativePrompt)
        assertEquals(32, parsed.steps)
        assertEquals("DPM++ 2M SDE", parsed.sampler)
        assertEquals("Karras", parsed.scheduler)
        assertEquals(6.5, parsed.cfg!!, 0.0001)
        assertEquals("18446744073709551615", parsed.seed)
        assertEquals(896, parsed.width)
        assertEquals(1152, parsed.height)
        assertEquals("animeMix_v5", parsed.baseModel)
        assertEquals(
            listOf(
                LoraSpec("style_ink", 0.8f, 0.8f),
                LoraSpec("detail_xl", 0.6f, 0.4f),
                LoraSpec("lighting_v2", 1.0f, 1.0f),
            ),
            parsed.loras,
        )
    }

    @Test
    fun `preserves 64-bit seed string precision above 2^53`() {
        val hugeSeed = "9007199254740997" // > 2^53 (9007199254740992), would round in Double
        val text = """
            landscape painting
            Steps: 20, Sampler: euler, CFG scale: 5.0, Seed: $hugeSeed, Size: 1024x1024
        """.trimIndent()

        val parsed = ParameterTextParser.parse(text)
        assertEquals(hugeSeed, parsed.seed)
        assertEquals(20, parsed.steps)
        assertEquals(1024, parsed.width)
        assertEquals(1024, parsed.height)
    }

    @Test
    fun `parses structured discovery meta JSON with high-precision seed and LoRA resources`() {
        val metaJson = Json.parseToJsonElement(
            """
            {
              "prompt": "sunlit botanical greenhouse, <lora:botanical_v1:0.7>",
              "negativePrompt": "ugly, blurry",
              "seed": 9876543210987654321,
              "steps": 25,
              "cfgScale": 4.5,
              "sampler": "dpmpp_2m",
              "Schedule type": "beta",
              "Size": "1024x1536",
              "Model": "flux_krea_fp8",
              "civitaiResources": [
                { "type": "lora", "modelName": "film_grain_pro", "weight": 0.45 }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val parsed = ParameterTextParser.parseMetaJson(metaJson)
        assertEquals("sunlit botanical greenhouse", parsed.positivePrompt)
        assertEquals("ugly, blurry", parsed.negativePrompt)
        assertEquals("9876543210987654321", parsed.seed)
        assertEquals(25, parsed.steps)
        assertEquals(4.5, parsed.cfg!!, 0.0001)
        assertEquals("dpmpp_2m", parsed.sampler)
        assertEquals("beta", parsed.scheduler)
        assertEquals(1024, parsed.width)
        assertEquals(1536, parsed.height)
        assertEquals("flux_krea_fp8", parsed.baseModel)
        assertEquals(
            listOf(
                LoraSpec("botanical_v1", 0.7f, 0.7f),
                LoraSpec("film_grain_pro", 0.45f, 0.45f),
            ),
            parsed.loras,
        )
    }

    @Test
    fun `formatParameterBlock round-trips losslessly through parse`() {
        val original = PromptEntry(
            id = "p-1",
            title = "Studio Portrait",
            positivePrompt = "editorial portrait, dramatic rim light, 85mm lens",
            negativePrompt = "lowres, oversaturated, plastic skin",
            baseModel = "sdxl_base_v1.safetensors",
            loras = listOf(
                LoraSpec("lighting_lora", 0.8f, 0.8f),
                LoraSpec("skin_texture", 0.55f, 0.35f),
            ),
            seed = "9223372036854775801",
            steps = 30,
            cfg = 7.0,
            sampler = "dpmpp_2m",
            scheduler = "karras",
            width = 832,
            height = 1216,
        )

        val formatted = ParameterTextParser.formatParameterBlock(original)
        val reparsed = ParameterTextParser.parse(formatted)

        assertEquals(original.positivePrompt, reparsed.positivePrompt)
        assertEquals(original.negativePrompt, reparsed.negativePrompt)
        assertEquals(original.baseModel, reparsed.baseModel)
        assertEquals(original.loras, reparsed.loras)
        assertEquals(original.seed, reparsed.seed)
        assertEquals(original.steps, reparsed.steps)
        assertEquals(original.cfg!!, reparsed.cfg!!, 0.0001)
        assertEquals(original.sampler, reparsed.sampler)
        assertEquals(original.scheduler, reparsed.scheduler)
        assertEquals(original.width, reparsed.width)
        assertEquals(original.height, reparsed.height)
    }
}
