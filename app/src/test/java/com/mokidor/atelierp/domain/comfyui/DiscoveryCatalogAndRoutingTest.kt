package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DiscoveryCatalogDefaults
import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelFile
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryModelVersion
import com.mokidor.atelierp.domain.model.DiscoveryPeriod
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog
import com.mokidor.atelierp.domain.model.DiscoverySort
import com.mokidor.atelierp.domain.model.DiscoveryTab
import com.mokidor.atelierp.domain.model.ImageGenreCategories
import com.mokidor.atelierp.domain.model.ImageSearchSyntax
import com.mokidor.atelierp.domain.model.ImageSearchSyntaxParser
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.WorkflowFileClassifier
import com.mokidor.atelierp.domain.model.WorkflowTypeFilter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiscoveryCatalogAndRoutingTest {

    @Test
    fun `DiscoverySiteCatalog groups base models into 3 tiers preserving canonical names, filters workflow types, and checks 30-min TTL`() {
        val catalog = DiscoverySiteCatalog(
            siteId = "site-1",
            activeBaseModels = listOf(
                "SD 1.5",
                "Lumina 2",
                "Flux.1 S",
                "AnimateDiff",
                "Wan Video 2.1",
                "Krea 2 Turbo",
                "Krea 2",
                "MOSS Image",
                "Anima 1.0",
                "Flux.2 Dev",
                "Flux.1 Krea",
                "ZImageTurbo",
                "Qwen-Image",
                "AuraFlow",
                "Illustrious",
                "Pony",
                "SDXL 1.0",
            ),
            allBaseModels = listOf(
                "MOSS Image",
                "SD 1.5",
                "SD 1.4",
                "SD 2.1",
                "Playground v2",
            ),
            modelTypes = listOf(
                "Checkpoint",
                "LORA",
                "Workflows",
                "ComfyWorkflows",
                "VAE",
                "Controlnet",
            ),
            popularTags = listOf("anime", "portrait"),
            fetchedAtMs = 1_000_000L,
            isFallback = false,
        )

        val grouped = catalog.groupedBaseModels()
        assertEquals(
            listOf(
                "MOSS Image",
                "Krea 2",
                "Krea 2 Turbo",
                "Flux.1 Krea",
                "Flux.2 Dev",
                "ZImageTurbo",
                "Anima 1.0",
                "Qwen-Image",
                "Wan Video 2.1",
                "Flux.1 S",
                "Illustrious",
                "Pony",
                "SDXL 1.0",
                "Lumina 2",
            ),
            grouped.hotAndLatest,
        )
        // AnimateDiff must NOT be misclassified under Anima
        assertEquals(listOf("SD 1.5", "AnimateDiff", "AuraFlow"), grouped.allActive)
        assertEquals(listOf("SD 1.4", "SD 2.1", "Playground v2"), grouped.legacyExtended)

        // quickBaseModels caps at maxCount taking hotAndLatest first then allActive
        assertEquals(grouped.hotAndLatest.take(5), catalog.quickBaseModels(maxCount = 5))
        assertEquals(15, catalog.quickBaseModels(maxCount = 15).size)
        assertEquals("SD 1.5", catalog.quickBaseModels(maxCount = 15).last())

        // nonWorkflowModelTypes excludes both Workflows and ComfyWorkflows (case-insensitive)
        assertEquals(
            listOf("Checkpoint", "LORA", "VAE", "Controlnet"),
            catalog.nonWorkflowModelTypes(),
        )

        // 30-minute TTL checks
        assertEquals(30L * 60L * 1000L, DiscoverySiteCatalog.DEFAULT_TTL_MS)
        assertFalse(catalog.isExpired(nowMs = 1_000_000L + 29L * 60L * 1000L + 59_000L))
        assertTrue(catalog.isExpired(nowMs = 1_000_000L + 30L * 60L * 1000L))

        val fallback = DiscoveryCatalogDefaults.fallbackCatalog("site-offline")
        assertTrue(fallback.isFallback)
        assertTrue(fallback.isExpired(nowMs = 1_000L))
        assertTrue(fallback.modelTypes.contains("Workflows"))
        assertTrue(fallback.modelTypes.contains("ComfyWorkflows"))
        assertTrue(fallback.activeBaseModels.contains("MOSS Image"))
        assertTrue(fallback.popularTags.contains("cyberpunk"))
    }

    @Test
    fun `ImageSearchSyntaxParser parses empty, username, modelId variants, and regular keywords`() {
        assertEquals(ImageSearchSyntax.Empty, ImageSearchSyntaxParser.parse(""))
        assertEquals(ImageSearchSyntax.Empty, ImageSearchSyntaxParser.parse("   "))
        assertEquals(ImageSearchSyntax.Empty, ImageSearchSyntaxParser.parse("@"))
        assertEquals(ImageSearchSyntax.Empty, ImageSearchSyntaxParser.parse("  @   "))

        assertEquals(
            ImageSearchSyntax.Username("alice_art"),
            ImageSearchSyntaxParser.parse("@alice_art"),
        )
        assertEquals(
            ImageSearchSyntax.Username("bob"),
            ImageSearchSyntaxParser.parse("  @ bob  "),
        )

        assertEquals(
            ImageSearchSyntax.ModelId("12345"),
            ImageSearchSyntaxParser.parse("#12345"),
        )
        assertEquals(
            ImageSearchSyntax.ModelId("12345"),
            ImageSearchSyntaxParser.parse("model:12345"),
        )
        assertEquals(
            ImageSearchSyntax.ModelId("987"),
            ImageSearchSyntaxParser.parse("model：987"),
        )
        assertEquals(
            ImageSearchSyntax.ModelId("4200"),
            ImageSearchSyntaxParser.parse("  MODEL : 4200 "),
        )

        assertEquals(
            ImageSearchSyntax.Keyword("cyberpunk neon"),
            ImageSearchSyntaxParser.parse("  cyberpunk neon  "),
        )
        assertEquals(
            ImageSearchSyntax.Keyword("#anime"),
            ImageSearchSyntaxParser.parse("#anime"),
        )
        assertEquals(
            ImageSearchSyntax.Keyword("model:flux"),
            ImageSearchSyntaxParser.parse("model:flux"),
        )
    }

    @Test
    fun `DiscoveryUrlBuilder upgrades Images, Models, Workflows dual types, and enums-tags URLs without browsingLevel`() {
        // Images with baseModels passthrough
        val baseModelImgReq = DiscoveryUrlBuilder.buildImagesRequest(
            baseUrl = "https://example.invalid",
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                period = DiscoveryPeriod.WEEK,
                sort = DiscoverySort.MOST_REACTIONS,
                baseModel = "Flux.2",
                nsfw = false,
            ),
        )
        assertEquals("Flux.2", baseModelImgReq.queryParams["baseModels"])
        assertEquals("Week", baseModelImgReq.queryParams["period"])
        assertEquals("true", baseModelImgReq.queryParams["withMeta"])
        assertEquals("false", baseModelImgReq.queryParams["nsfw"])
        assertFalse(baseModelImgReq.queryParams.containsKey("browsingLevel"))
        assertFalse(baseModelImgReq.fullUrl.contains("browsingLevel", ignoreCase = true))
        assertTrue(baseModelImgReq.fullUrl.contains("baseModels=Flux.2"))

        // Images with @author emits username and omits period
        val authorImgReq = DiscoveryUrlBuilder.buildImagesRequest(
            baseUrl = "https://example.invalid",
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                period = DiscoveryPeriod.MONTH,
                query = "@creator_alpha",
                nsfw = true,
            ),
        )
        assertEquals("creator_alpha", authorImgReq.queryParams["username"])
        assertNull(authorImgReq.queryParams["period"])
        assertFalse(authorImgReq.fullUrl.contains("period="))
        assertFalse(authorImgReq.fullUrl.contains("browsingLevel", ignoreCase = true))

        // Images with #12345 emits modelId and omits period
        val modelIdImgReq = DiscoveryUrlBuilder.buildImagesRequest(
            baseUrl = "https://example.invalid",
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                period = DiscoveryPeriod.DAY,
                query = "#12345",
                nsfw = false,
            ),
        )
        assertEquals("12345", modelIdImgReq.queryParams["modelId"])
        assertNull(modelIdImgReq.queryParams["period"])
        assertFalse(modelIdImgReq.fullUrl.contains("period="))

        // Images with full-width model：987 syntax emits modelId and omits period
        val fullWidthModelReq = DiscoveryUrlBuilder.buildImagesRequest(
            baseUrl = "https://example.invalid",
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                query = "model：987",
            ),
        )
        assertEquals("987", fullWidthModelReq.queryParams["modelId"])
        assertNull(fullWidthModelReq.queryParams["period"])

        // Images with regular keyword keeps period and omits username/modelId
        val keywordImgReq = DiscoveryUrlBuilder.buildImagesRequest(
            baseUrl = "https://example.invalid",
            query = DiscoveryQuery(
                tab = DiscoveryTab.IMAGES,
                period = DiscoveryPeriod.WEEK,
                query = "watercolor landscape",
            ),
        )
        assertEquals("Week", keywordImgReq.queryParams["period"])
        assertNull(keywordImgReq.queryParams["username"])
        assertNull(keywordImgReq.queryParams["modelId"])

        // Models with tag passthrough
        val tagModelsReq = DiscoveryUrlBuilder.buildModelsRequest(
            baseUrl = "https://mock.test",
            query = DiscoveryQuery(
                tab = DiscoveryTab.MODELS,
                tag = "cyberpunk",
                modelType = "LORA",
                baseModel = "Illustrious",
                nsfw = false,
            ),
        )
        assertEquals("cyberpunk", tagModelsReq.queryParams["tag"])
        assertEquals("LORA", tagModelsReq.queryParams["types"])
        assertEquals("Illustrious", tagModelsReq.queryParams["baseModels"])
        assertFalse(tagModelsReq.queryParams.containsKey("browsingLevel"))
        assertTrue(tagModelsReq.fullUrl.contains("tag=cyberpunk"))

        // Workflows ALL emits BOTH types=Workflows and types=ComfyWorkflows
        val allWfReq = DiscoveryUrlBuilder.buildModelsRequest(
            baseUrl = "https://mock.test",
            query = DiscoveryQuery(
                tab = DiscoveryTab.WORKFLOWS,
                workflowTypeFilter = WorkflowTypeFilter.ALL,
            ),
        )
        assertEquals(
            listOf("Workflows", "ComfyWorkflows"),
            allWfReq.queryPairs.filter { it.first == "types" }.map { it.second },
        )
        assertTrue(allWfReq.fullUrl.contains("types=Workflows&types=ComfyWorkflows"))
        assertFalse(allWfReq.fullUrl.contains("browsingLevel", ignoreCase = true))

        // Workflows COMFY_WORKFLOWS individual mode
        val comfyOnlyReq = DiscoveryUrlBuilder.buildModelsRequest(
            baseUrl = "https://mock.test",
            query = DiscoveryQuery(
                tab = DiscoveryTab.WORKFLOWS,
                workflowTypeFilter = WorkflowTypeFilter.COMFY_WORKFLOWS,
            ),
        )
        assertEquals(
            listOf("ComfyWorkflows"),
            comfyOnlyReq.queryPairs.filter { it.first == "types" }.map { it.second },
        )
        assertTrue(comfyOnlyReq.fullUrl.contains("types=ComfyWorkflows"))
        assertFalse(comfyOnlyReq.fullUrl.contains("types=Workflows"))

        // Workflows WORKFLOWS individual mode
        val legacyWfOnlyReq = DiscoveryUrlBuilder.buildModelsRequest(
            baseUrl = "https://mock.test",
            query = DiscoveryQuery(
                tab = DiscoveryTab.WORKFLOWS,
                workflowTypeFilter = WorkflowTypeFilter.WORKFLOWS,
            ),
        )
        assertEquals(
            listOf("Workflows"),
            legacyWfOnlyReq.queryPairs.filter { it.first == "types" }.map { it.second },
        )
        assertTrue(legacyWfOnlyReq.fullUrl.contains("types=Workflows"))
        assertFalse(legacyWfOnlyReq.fullUrl.contains("types=ComfyWorkflows"))

        // Enums & Tags endpoints
        assertEquals(
            "https://example.invalid/api/v1/enums",
            DiscoveryUrlBuilder.buildEnumsUrl("https://example.invalid/"),
        )
        assertEquals(
            "https://example.invalid/api/v1/enums",
            DiscoveryUrlBuilder.buildEnumsUrl("https://example.invalid/api/v1"),
        )
        assertEquals(
            "https://mock.test/api/v1/tags?limit=40",
            DiscoveryUrlBuilder.buildTagsUrl("https://mock.test"),
        )
        assertEquals(
            "https://mock.test/api/v1/tags?limit=60",
            DiscoveryUrlBuilder.buildTagsUrl("https://mock.test/api/v1/", limit = 60),
        )
    }

    @Test
    fun `WorkflowFileClassifier distinguishes direct JSON from archive packages`() {
        val jsonFile = DiscoveryModelFile(
            id = "f-json",
            name = "zimage_turbo_workflow.json",
            downloadUrl = "https://example.invalid/download/101",
            sizeKb = 24.5,
            primary = true,
        )
        val zipFile = DiscoveryModelFile(
            id = "f-zip",
            name = "comfy_pack.zip",
            downloadUrl = "https://example.invalid/download/102",
            sizeKb = 512.0,
            primary = true,
        )
        val tarGzFile = DiscoveryModelFile(
            id = "f-tgz",
            name = "pipeline_bundle.tar.gz",
            downloadUrl = "https://example.invalid/download/103",
            sizeKb = 840.0,
            primary = true,
        )
        val sevenZFile = DiscoveryModelFile(
            id = "f-7z",
            name = "workflow_suite.7z",
            downloadUrl = "https://example.invalid/download/104",
            sizeKb = 320.0,
            primary = false,
        )

        val directInfo = WorkflowFileClassifier.inspect(makeWorkflowModel(files = listOf(jsonFile)))
        assertTrue(directInfo.isDirectJson)
        assertFalse(directInfo.isArchiveZip)
        assertEquals(jsonFile, directInfo.primaryFile)

        val zipInfo = WorkflowFileClassifier.inspect(makeWorkflowModel(files = listOf(zipFile)))
        assertFalse(zipInfo.isDirectJson)
        assertTrue(zipInfo.isArchiveZip)
        assertEquals(zipFile, zipInfo.primaryFile)

        val tarInfo = WorkflowFileClassifier.inspect(makeWorkflowModel(files = listOf(tarGzFile)))
        assertFalse(tarInfo.isDirectJson)
        assertTrue(tarInfo.isArchiveZip)
        assertEquals(tarGzFile, tarInfo.primaryFile)

        val sevenZInfo = WorkflowFileClassifier.inspect(makeWorkflowModel(files = listOf(sevenZFile)))
        assertFalse(sevenZInfo.isDirectJson)
        assertTrue(sevenZInfo.isArchiveZip)
        assertEquals(sevenZFile, sevenZInfo.primaryFile)

        // When both JSON and archive exist, JSON direct import takes precedence
        val mixedInfo = WorkflowFileClassifier.inspect(makeWorkflowModel(files = listOf(zipFile, jsonFile)))
        assertTrue(mixedInfo.isDirectJson)
        assertFalse(mixedInfo.isArchiveZip)
        assertEquals(jsonFile, mixedInfo.primaryFile)

        val emptyInfo = WorkflowFileClassifier.inspect(makeWorkflowModel(files = emptyList()))
        assertFalse(emptyInfo.isDirectJson)
        assertFalse(emptyInfo.isArchiveZip)
        assertNull(emptyInfo.primaryFile)

        // ComfyWorkflows model is also recognized as an intrinsic workflow in matchAndSelectModel
        val comfyWfModel = makeWorkflowModel(type = "ComfyWorkflows", files = listOf(jsonFile))
        val matched = DiscoveryContentFilterMatcher.matchAndSelectModel(
            comfyWfModel,
            DiscoveryContentFilters(onlyWithWorkflow = true),
        )
        assertNotNull(matched)
        assertTrue(matched!!.hasWorkflow)
    }

    @Test
    fun `ImageGenreCategories and matchesImageSearchAndGenre match prompts, negativePrompt, baseModel, LoRA, author, and genre flags`() {
        assertEquals(10, ImageGenreCategories.all.size)
        assertNotNull(ImageGenreCategories.byId("anime"))
        assertNotNull(ImageGenreCategories.byId("PORTRAIT"))
        assertNotNull(ImageGenreCategories.byId("ancient_chinese"))
        assertNotNull(ImageGenreCategories.byId("cyberpunk"))
        assertNotNull(ImageGenreCategories.byId("landscape"))
        assertNotNull(ImageGenreCategories.byId("concept_art"))
        assertNotNull(ImageGenreCategories.byId("lora"))
        assertNotNull(ImageGenreCategories.byId("video"))
        assertNotNull(ImageGenreCategories.byId("workflow"))

        val cyberpunkImage = makeImage(
            id = "img-1",
            username = "NeonCreator",
            baseModel = "Flux.2",
            meta = ParsedMetadata(
                positivePrompt = "futuristic neon rain alleyway, cyberpunk detective",
                negativePrompt = "blurry, watermark, lowres",
                baseModel = "Flux.2",
                loras = listOf(LoraSpec("rain_glow_v2", 0.8f, 0.8f)),
                workflowApiJson = """{"1":{"class_type":"KSampler","inputs":{}}}""",
                workflowNodeCount = 1,
            ),
            hasWorkflow = true,
            workflowNodeCount = 1,
            resources = listOf(
                PromptResource(
                    name = "CyberStreet Style",
                    fileName = "cyberstreet_flux2.safetensors",
                    type = "LORA",
                ),
            ),
        )

        val photorealPortraitWithAnimeNeg = makeImage(
            id = "img-2",
            username = "StudioLens",
            baseModel = "SDXL 1.0",
            meta = ParsedMetadata(
                positivePrompt = "editorial portrait photography, natural skin texture, 85mm bokeh",
                negativePrompt = "anime, 2d, manga, cartoon",
            ),
        )

        val videoImage = makeImage(
            id = "img-3",
            url = "https://example.invalid/media/clip.mp4",
            mediaType = "video",
            username = "MotionLab",
            baseModel = "Wan Video",
        )

        // Genre category matching
        assertTrue(ImageGenreCategories.matches(cyberpunkImage, ImageGenreCategories.byId("cyberpunk")!!))
        assertTrue(ImageGenreCategories.matches(cyberpunkImage, ImageGenreCategories.byId("workflow")!!))
        assertTrue(ImageGenreCategories.matches(cyberpunkImage, ImageGenreCategories.byId("lora")!!))
        assertFalse(ImageGenreCategories.matches(cyberpunkImage, ImageGenreCategories.byId("video")!!))

        // Photorealistic portrait with "anime, 2d" in negativePrompt must match portrait and NOT anime
        assertTrue(ImageGenreCategories.matches(photorealPortraitWithAnimeNeg, ImageGenreCategories.byId("portrait")!!))
        assertFalse(ImageGenreCategories.matches(photorealPortraitWithAnimeNeg, ImageGenreCategories.byId("anime")!!))

        assertTrue(ImageGenreCategories.matches(videoImage, ImageGenreCategories.byId("video")!!))

        // Multi-word keyword matching across positivePrompt, negativePrompt, baseModel, username, resources, meta.loras
        assertTrue(
            DiscoveryContentFilterMatcher.matchesImageSearchAndGenre(
                image = cyberpunkImage,
                keyword = "detective watermark flux.2 neoncreator rain_glow_v2 cyberstreet_flux2",
                genreCategoryId = "cyberpunk",
            ),
        )
        assertFalse(
            DiscoveryContentFilterMatcher.matchesImageSearchAndGenre(
                image = cyberpunkImage,
                keyword = "detective watercolor",
                genreCategoryId = "cyberpunk",
            ),
        )
        assertFalse(
            DiscoveryContentFilterMatcher.matchesImageSearchAndGenre(
                image = cyberpunkImage,
                keyword = "detective",
                genreCategoryId = "video",
            ),
        )

        // DiscoveryContentFilters.onlyUncollected preserves existing isActive contract while exposing dedicated flags
        val uncollectedOnly = DiscoveryContentFilters(onlyUncollected = true)
        assertFalse(uncollectedOnly.isActive)
        assertTrue(uncollectedOnly.hasUncollectedFilter)
        assertTrue(uncollectedOnly.hasAnyFilter)
    }

    @Test
    fun `ModelDirMapper inferSubdirFromMetadata, resolveTargetDir, and ComfyDependencyComparator route new architectures accurately`() {
        // New-architecture diffusion weights -> diffusion_models
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "moss_image_bf16.safetensors", baseModel = "MOSS Image"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "anima_v1_fp8.safetensors", baseModel = "Anima"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "chroma_unlocked_v30.safetensors", baseModel = "Chroma"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "hidream_i1_dev_fp8.safetensors", baseModel = "HiDream"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "lumina_2_model_bf16.safetensors", baseModel = "Lumina"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "ltxv_13b_0.9.7_fp8.safetensors", baseModel = "LTXV"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "minimax_video_01.safetensors", baseModel = "MiniMax"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "ernie_image_bf16.safetensors", baseModel = "Ernie"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "flux2_dev_fp8.safetensors", baseModel = "Flux.2"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "flux3_pro.safetensors", baseModel = "Flux.3"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "flux1_krea_dev.safetensors", baseModel = "Flux.1 Krea"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "z_image_turbo_bf16.safetensors", baseModel = "ZImageTurbo"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "wan2.1_t2v_14B_fp8.safetensors", baseModel = "Wan Video"),
        )
        assertEquals(
            "diffusion_models",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "qwen_image_fp8.safetensors", baseModel = "Qwen"),
        )

        // Text Encoders -> text_encoders
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "custom_text_encoder_fp8.safetensors"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "umt5_xxl_fp8_e4m3fn_scaled.safetensors", baseModel = "Wan Video"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "t5xxl_fp8_e4m3fn.safetensors"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "t5_xxl_fp16.safetensors"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "qwen_3_4b.safetensors", baseModel = "ZImageTurbo"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "qwen_2.5_vl_7b_fp8_scaled.safetensors", baseModel = "Qwen"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "qwen2_7b_fp8.safetensors"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "gemma_2_2b_it_fp16.safetensors", baseModel = "Lumina"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "llama_3.1_8b_instruct.safetensors", baseModel = "HiDream"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "clip_l.safetensors"),
        )
        assertEquals(
            "text_encoders",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "clip_g.safetensors"),
        )

        // CLIP Vision -> clip_vision (takes priority over generic clip/text_encoder!)
        assertEquals(
            "clip_vision",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "clip_vision_h.safetensors"),
        )
        assertEquals(
            "clip_vision",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "siglip_so400m_patch14_384.safetensors"),
        )
        assertEquals(
            "clip_vision",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "sigclip_vision_patch14_384.safetensors"),
        )

        // Priority guards: LoRAs & VAEs for new architectures stay in loras / vae; standard checkpoints stay in checkpoints
        assertEquals(
            "loras",
            ModelDirMapper.inferSubdirFromMetadata(type = "LORA", fileName = "moss_cyberpunk_style.safetensors", baseModel = "MOSS Image"),
        )
        assertEquals(
            "vae",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "wan_2.1_vae.safetensors", baseModel = "Wan Video"),
        )
        assertEquals(
            "vae",
            ModelDirMapper.inferSubdirFromMetadata(type = "Other", fileName = "ae.safetensors", baseModel = "Flux.1 D"),
        )
        assertEquals(
            "checkpoints",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "illustrious_v2_bakedvae.safetensors", baseModel = "Illustrious"),
        )
        assertEquals(
            "checkpoints",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "pony_diffusion_v6_xl.safetensors", baseModel = "Pony"),
        )
        assertEquals(
            "checkpoints",
            ModelDirMapper.inferSubdirFromMetadata(type = "Checkpoint", fileName = "floral_pandora_sdxl.safetensors", baseModel = "SD 2.1 Unclip"),
        )

        // resolveTargetDir maps new architectures onto server's available directories
        val serverDirs = listOf(
            "models/checkpoints",
            "models/diffusion_models",
            "models/text_encoders",
            "models/clip_vision",
            "models/loras",
        )
        assertEquals(
            "models/diffusion_models",
            ModelDirMapper.resolveTargetDir(
                modelType = "Checkpoint",
                availableDirs = serverDirs,
                fileName = "moss_image_bf16.safetensors",
                baseModel = "MOSS Image",
            ),
        )
        assertEquals(
            "models/text_encoders",
            ModelDirMapper.resolveTargetDir(
                modelType = "Other",
                availableDirs = serverDirs,
                fileName = "umt5_xxl_fp8.safetensors",
            ),
        )
        assertEquals(
            "models/clip_vision",
            ModelDirMapper.resolveTargetDir(
                modelType = "Other",
                availableDirs = serverDirs,
                fileName = "siglip_so400m.safetensors",
            ),
        )

        // ComfyDependencyComparator.resolveSubdir automatically routes new-arch resources
        assertEquals(
            "diffusion_models",
            ComfyDependencyComparator.resolveSubdir(
                PromptResource(name = "hidream_i1_dev", fileName = "hidream_i1_dev_fp8.safetensors", type = "Checkpoint", suggestedSubdir = "checkpoints"),
            ),
        )
        assertEquals(
            "text_encoders",
            ComfyDependencyComparator.resolveSubdir(
                PromptResource(name = "gemma_2_2b", fileName = "gemma_2_2b_it_fp16.safetensors", type = "Checkpoint"),
            ),
        )
        assertEquals(
            "clip_vision",
            ComfyDependencyComparator.resolveSubdir(
                PromptResource(name = "siglip_384", fileName = "siglip_so400m_384.safetensors", type = ""),
            ),
        )
        assertEquals(
            "checkpoints",
            ComfyDependencyComparator.resolveSubdir(
                PromptResource(name = "sdxl_base", fileName = "sdxl_base_1.0.safetensors", type = "Checkpoint", suggestedSubdir = "checkpoints"),
            ),
        )
    }

    private fun makeImage(
        id: String,
        url: String = "https://example.invalid/media/$id.png",
        mediaType: String = "image",
        username: String = "tester",
        baseModel: String = "",
        meta: ParsedMetadata? = null,
        hasWorkflow: Boolean = false,
        workflowNodeCount: Int = 0,
        resources: List<PromptResource> = emptyList(),
    ): DiscoveryImageItem = DiscoveryImageItem(
        id = id,
        url = url,
        width = 1024,
        height = 1024,
        isVideo = DiscoveryUrlBuilder.isVideoMedia(mediaType, url),
        nsfwLevel = "PG",
        isNsfw = false,
        username = username,
        statsLikes = 42,
        meta = meta,
        sourcePageUrl = "https://example.invalid/images/$id",
        hasWorkflow = hasWorkflow,
        workflowNodeCount = workflowNodeCount,
        resources = resources,
        mediaType = mediaType,
        baseModel = baseModel,
    )

    private fun makeWorkflowModel(
        type: String = "Workflows",
        files: List<DiscoveryModelFile>,
    ): DiscoveryModelItem = DiscoveryModelItem(
        id = "wf-1",
        name = "Sample Workflow",
        type = type,
        nsfw = false,
        nsfwLevel = "PG",
        creatorName = "maker",
        downloadCount = 250,
        rating = 4.9,
        tags = listOf("workflow"),
        versions = listOf(
            DiscoveryModelVersion(
                id = "wf-v1",
                name = "v1.0",
                baseModel = "Flux.2",
                trainedWords = emptyList(),
                downloadUrl = "https://example.invalid/download/wf-v1",
                files = files,
                previewImages = emptyList(),
            ),
        ),
        sourcePageUrl = "https://example.invalid/models/wf-1",
    )
}
