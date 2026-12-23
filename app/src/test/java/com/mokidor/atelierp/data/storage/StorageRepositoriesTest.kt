package com.mokidor.atelierp.data.storage

import androidx.sqlite.db.SupportSQLiteDatabase
import com.mokidor.atelierp.data.local.AtelierDatabase
import com.mokidor.atelierp.data.local.AtelierTypeConverters
import com.mokidor.atelierp.data.local.dao.ComfyServerDao
import com.mokidor.atelierp.data.local.dao.DiscoverySiteDao
import com.mokidor.atelierp.data.local.dao.PromptDao
import com.mokidor.atelierp.data.local.dao.WorkflowTemplateDao
import com.mokidor.atelierp.data.local.entity.ComfyServerEntity
import com.mokidor.atelierp.data.local.entity.DiscoverySiteEntity
import com.mokidor.atelierp.data.local.entity.PromptDedupIndexEntity
import com.mokidor.atelierp.data.local.entity.PromptEntity
import com.mokidor.atelierp.data.local.entity.PromptImageEntity
import com.mokidor.atelierp.data.local.entity.PromptSummaryEntity
import com.mokidor.atelierp.data.local.entity.PromptSummaryWithImagesRelation
import com.mokidor.atelierp.data.local.entity.PromptWithImagesRelation
import com.mokidor.atelierp.data.local.entity.WorkflowTemplateEntity
import com.mokidor.atelierp.data.repository.DiscoverySiteRepositoryImpl
import com.mokidor.atelierp.data.repository.PromptRepositoryImpl
import com.mokidor.atelierp.data.repository.ServerRepositoryImpl
import com.mokidor.atelierp.data.repository.WorkflowTemplateRepositoryImpl
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.DuplicateMatchReason
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSortOrder
import com.mokidor.atelierp.domain.model.ServerCapabilities
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.domain.parser.DeduplicationEngine
import com.mokidor.atelierp.domain.parser.WorkflowStorageGuard
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.SecretStore
import com.mokidor.atelierp.domain.repository.StoredImageFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class StorageRepositoriesTest {

    @Test
    fun promptRepository_normalizesTags_managesCovers_clonesCleanly_andSearchesMultiWord() = runTest {
        var now = 1000L
        val dao = InMemoryPromptDao()
        val imageStore = FakeLocalImageStore()
        val repo = PromptRepositoryImpl(dao, imageStore, clock = { now += 100; now })

        val sampleApiJson = """{"1":{"class_type":"KSampler","inputs":{"seed":1}}}"""
        val sampleUiJson = """{"nodes":[{"id":1}],"links":[]}"""
        val sampleResources = listOf(
            PromptResource(
                name = "  Glow V2  ",
                fileName = " glow_v2.safetensors ",
                type = "LORA",
                weight = 0.8f,
                modelVersionId = "12345",
                suggestedSubdir = "loras",
            ),
        )

        val saved = repo.upsertPrompt(
            PromptEntry(
                id = "",
                title = "  Neon Alley  ",
                positivePrompt = "cyberpunk rain, glowing reflections",
                tags = listOf(" Cyberpunk ", "anime", "CYBERPUNK", "", "  Rain  "),
                baseModel = "Flux.1 D",
                loras = listOf(LoraSpec("  glow_v2.safetensors ", 0.8f, 0.8f), LoraSpec("   ")),
                seed = "18446744073709551615",
                workflowApiJson = sampleApiJson,
                workflowUiJson = sampleUiJson,
                resources = sampleResources,
                isNsfw = true,
            ),
        )

        assertTrue(saved.id.isNotBlank())
        assertEquals("Neon Alley", saved.title)
        assertEquals(listOf("Cyberpunk", "anime", "Rain"), saved.tags)
        assertEquals(1, saved.loras.size)
        assertEquals("glow_v2.safetensors", saved.loras.first().name)
        assertEquals("18446744073709551615", saved.seed)
        assertEquals(sampleApiJson, saved.workflowApiJson)
        assertEquals(sampleUiJson, saved.workflowUiJson)
        assertEquals(1, saved.resources.size)
        assertEquals("Glow V2", saved.resources.first().name)
        assertEquals("glow_v2.safetensors", saved.resources.first().fileName)
        assertTrue(saved.isNsfw)

        // Entity stores resourceCount and isNsfw accurately
        val storedEntity = dao.getPromptById(saved.id)!!
        assertEquals(1, storedEntity.resourceCount)
        assertEquals(sampleApiJson, storedEntity.workflowApiJson)
        assertEquals(sampleUiJson, storedEntity.workflowUiJson)
        assertTrue(storedEntity.isNsfw)

        // First added image automatically becomes cover and preserves isNsfw
        val img1 = repo.addImageToPrompt(
            promptId = saved.id,
            image = PromptImage(
                id = "img-1",
                promptId = saved.id,
                localPath = "/gallery/p1/1.png",
                sourceRef = "comfyui://job1/out_001.png",
                isNsfw = true,
            ),
        )
        val img2 = repo.addImageToPrompt(
            promptId = saved.id,
            image = PromptImage(
                id = "img-2",
                promptId = saved.id,
                localPath = "/gallery/p1/2.png",
                sourceRef = "comfyui://job1/out_002.png",
                isNsfw = false,
            ),
        )

        val withImages = repo.getPromptWithImages(saved.id)!!
        assertEquals(img1.id, withImages.prompt.coverImageId)
        assertEquals(img1.id, withImages.coverImage?.id)
        assertTrue(withImages.coverImage!!.isNsfw)
        assertEquals(2, withImages.imageCount)
        assertNotNull(repo.findImageBySourceRef("comfyui://job1/out_001.png"))

        // Deleting cover automatically promotes remaining image and deletes local file
        repo.deleteImage(img1.id)
        val afterDeleteCover = repo.getPromptWithImages(saved.id)!!
        assertEquals(img2.id, afterDeleteCover.prompt.coverImageId)
        assertFalse(afterDeleteCover.coverImage!!.isNsfw)
        assertEquals(listOf("/gallery/p1/1.png"), imageStore.deletedPaths)

        // Clone copies metadata + workflows + resources + isNsfw cleanly without sharing image files
        val cloned = repo.clonePrompt(saved.id)!!
        assertNotEquals(saved.id, cloned.id)
        assertEquals("Neon Alley (副本)", cloned.title)
        assertNull(cloned.coverImageId)
        assertEquals(sampleApiJson, cloned.workflowApiJson)
        assertEquals(sampleUiJson, cloned.workflowUiJson)
        assertEquals(saved.resources, cloned.resources)
        assertTrue(cloned.isNsfw)
        assertEquals(0, repo.getPromptWithImages(cloned.id)!!.imageCount)

        // Multi-word search across fields + sort by image count
        val searchHits = repo.observeAllPromptsWithImages(
            query = "cyberpunk glow_v2",
            tag = "rain",
            baseModel = "flux.1 d",
            sortOrder = PromptSortOrder.IMAGE_COUNT_DESC,
        ).first()
        assertEquals(2, searchHits.size)
        assertEquals(saved.id, searchHits.first().prompt.id)

        // Updating seed preserves exact 64-bit string
        repo.updateSeed(saved.id, "9223372036854775807")
        assertEquals("9223372036854775807", repo.getPromptWithImages(saved.id)!!.prompt.seed)

        // Deleting prompt removes remaining image file
        repo.deletePrompt(saved.id)
        assertTrue("/gallery/p1/2.png" in imageStore.deletedPaths)
    }

    @Test
    fun promptRepository_observePromptSummariesUsesLightweightProjectionAndUpdateWorkflowPreservesOrReplacesResources() =
        runTest {
            var now = 5000L
            val dao = InMemoryPromptDao()
            val imageStore = FakeLocalImageStore()
            val repo = PromptRepositoryImpl(dao, imageStore, clock = { now += 100; now })

            val pWithWorkflow = repo.upsertPrompt(
                PromptEntry(
                    id = "p-wf",
                    title = "Beta Workflow Scene",
                    positivePrompt = "lush forest waterfall, dramatic sunlight",
                    tags = listOf("landscape", "nature"),
                    baseModel = "SDXL 1.0",
                    workflowApiJson = """{"10":{"class_type":"CheckpointLoaderSimple"}}""",
                    resources = listOf(
                        PromptResource(name = "Forest LoRA", fileName = "forest.safetensors", type = "LORA"),
                        PromptResource(name = "SDXL Base", fileName = "sdxl.safetensors", type = "Checkpoint"),
                    ),
                    isNsfw = true,
                ),
            )
            val pPlain = repo.upsertPrompt(
                PromptEntry(
                    id = "p-plain",
                    title = "Alpha Minimal Portrait",
                    positivePrompt = "clean studio portrait, dramatic lighting",
                    tags = listOf("portrait"),
                    baseModel = "Flux.1 D",
                    workflowApiJson = null,
                    workflowUiJson = null,
                    resources = emptyList(),
                    isNsfw = false,
                ),
            )
            repo.addImageToPrompt(
                pPlain.id,
                PromptImage(id = "img-a", promptId = pPlain.id, localPath = "/gallery/a.png"),
            )

            // Verify observePromptSummariesWithImages queries ONLY the lightweight projection DAO method
            val summariesTitleAsc = repo.observePromptSummariesWithImages(
                sortOrder = PromptSortOrder.TITLE_ASC,
            ).first()
            assertEquals(0, dao.fullObserveCallCount)
            assertEquals(1, dao.summaryObserveCallCount)
            assertEquals(listOf("p-plain", "p-wf"), summariesTitleAsc.map { it.prompt.id })

            val plainSummary = summariesTitleAsc[0]
            assertFalse(plainSummary.hasWorkflow)
            assertFalse(plainSummary.prompt.isNsfw)
            assertEquals(0, plainSummary.resourceCount)
            assertEquals(1, plainSummary.imageCount)

            val wfSummary = summariesTitleAsc[1]
            assertTrue(wfSummary.hasWorkflow)
            assertTrue(wfSummary.prompt.isNsfw)
            assertEquals(2, wfSummary.resourceCount)
            assertEquals(0, wfSummary.imageCount)

            // Verify multi-word search + tag + baseModel filter + IMAGE_COUNT_DESC on summaries
            val filtered = repo.observePromptSummariesWithImages(
                query = "dramatic waterfall",
                tag = "NATURE",
                baseModel = "sdxl 1.0",
                sortOrder = PromptSortOrder.IMAGE_COUNT_DESC,
            ).first()
            assertEquals(1, filtered.size)
            assertEquals(pWithWorkflow.id, filtered.first().prompt.id)

            // Verify updateWorkflowAndResources with resources == null preserves existing resources
            repo.updateWorkflowAndResources(
                promptId = pWithWorkflow.id,
                workflowApiJson = """{"10":{"class_type":"UNETLoader"}}""",
                workflowUiJson = """{"nodes":[],"links":[]}""",
                resources = null,
            )
            val afterWfOnly = repo.getPromptWithImages(pWithWorkflow.id)!!.prompt
            assertEquals("""{"10":{"class_type":"UNETLoader"}}""", afterWfOnly.workflowApiJson)
            assertEquals("""{"nodes":[],"links":[]}""", afterWfOnly.workflowUiJson)
            assertEquals(2, afterWfOnly.resources.size)

            // Verify updateWorkflowAndResources with new resources updates both JSON and count
            repo.updateWorkflowAndResources(
                promptId = pPlain.id,
                workflowApiJson = null,
                workflowUiJson = """{"nodes":[{"id":1}],"links":[]}""",
                resources = listOf(
                    PromptResource(name = "Studio Light", fileName = "studio_light.safetensors", type = "LORA"),
                ),
            )
            val updatedPlainSummary = repo.observePromptSummariesWithImages().first()
                .first { it.prompt.id == pPlain.id }
            assertTrue(updatedPlainSummary.hasWorkflow)
            assertEquals(1, updatedPlainSummary.resourceCount)
        }

    @Test
    fun serverAndSiteRepositories_cleanupSecretsOnDeleteAndPromoteActive() = runTest {
        val secretStore = InMemorySecretStore()
        val serverDao = InMemoryComfyServerDao()
        val siteDao = InMemoryDiscoverySiteDao()
        val serverRepo = ServerRepositoryImpl(serverDao, secretStore)
        val siteRepo = DiscoverySiteRepositoryImpl(siteDao, secretStore)

        val srv1 = serverRepo.saveServer(
            config = ComfyServerConfig(
                id = "srv-1",
                alias = "Primary",
                baseUrl = "https://primary.example/",
                authType = AuthType.BEARER,
                secretKeyId = "",
            ),
            secret = ServerSecret(token = "secret-token-1"),
        )
        val srv2 = serverRepo.saveServer(
            config = ComfyServerConfig(
                id = "srv-2",
                alias = "Secondary",
                baseUrl = "https://secondary.example",
                authType = AuthType.NONE,
                secretKeyId = "",
            ),
        )

        assertTrue(srv1.isActive)
        assertEquals("https://primary.example", srv1.baseUrl)
        assertEquals("secret-token-1", secretStore.getServerSecret(srv1.secretKeyId)?.token)

        // Deleting active server removes its encrypted secret and promotes secondary
        serverRepo.deleteServer(srv1.id)
        assertNull(secretStore.getServerSecret(srv1.secretKeyId))
        assertEquals(srv2.id, serverRepo.observeActiveServer().first()?.id)

        // Discovery site saves isNsfwSite + adapterType and cleans up API key on delete
        val site1 = siteRepo.saveSite(
            config = DiscoverySiteConfig(
                id = "site-1",
                name = "Gallery A",
                baseUrl = "https://gallery-a.example/",
                secretKeyId = "",
                isNsfwSite = true,
                adapterType = "  custom-adapter  ",
            ),
            apiKey = "api-key-alpha",
        )
        val site2 = siteRepo.saveSite(
            config = DiscoverySiteConfig(
                id = "site-2",
                name = "Gallery B",
                baseUrl = "https://gallery-b.example",
                secretKeyId = "",
                isNsfwSite = false,
                adapterType = "   ",
            ),
            apiKey = "api-key-beta",
        )

        assertTrue(site1.isActive)
        assertTrue(site1.isNsfwSite)
        assertEquals("custom-adapter", site1.adapterType)
        assertFalse(site2.isNsfwSite)
        assertEquals(DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE, site2.adapterType)
        assertEquals("api-key-alpha", secretStore.getSiteApiKey(site1.secretKeyId))

        val loadedSite1 = siteRepo.getSiteById(site1.id)!!
        assertTrue(loadedSite1.isNsfwSite)
        assertEquals("custom-adapter", loadedSite1.adapterType)

        siteRepo.deleteSite(site1.id)
        assertNull(secretStore.getSiteApiKey(site1.secretKeyId))
        assertEquals(site2.id, siteRepo.observeActiveSite().first()?.id)
    }

    @Test
    fun promptRepository_dedupIndex_andFourPriorityFindDuplicate_respectsStrictPriorityAndExcludeId() = runTest {
        var now = 10_000L
        val dao = InMemoryPromptDao()
        val imageStore = FakeLocalImageStore()
        val repo = PromptRepositoryImpl(dao, imageStore, clock = { now += 100; now })

        val wfApiA = """{"1":{"class_type":"UNETLoader","inputs":{"unet_name":"flux_dev.safetensors"}},"2":{"class_type":"VAELoader","inputs":{"vae_name":"ae.safetensors"}}}"""
        val wfApiAReordered = """{"2":{"inputs":{"vae_name":"ae.safetensors"},"class_type":"VAELoader"},"1":{"inputs":{"unet_name":"flux_dev.safetensors"},"class_type":"UNETLoader"}}"""

        val pCanonical = repo.upsertPrompt(
            PromptEntry(
                id = "p-canonical",
                title = "Mirror Gallery Shot",
                positivePrompt = "golden hour mountain ridge",
                sourceUrl = "https://mirror-one.example/images/998877?utm_source=share",
                workflowApiJson = wfApiA,
            ),
        )
        val pNormUrl = repo.upsertPrompt(
            PromptEntry(
                id = "p-url",
                title = "Blog Showcase",
                positivePrompt = "minimalist ceramic vase on linen",
                sourceUrl = "https://Blog.Example:443/showcase/vase-01/?utm_campaign=fall#hero",
            ),
        )
        val pWorkflowOnly = repo.upsertPrompt(
            PromptEntry(
                id = "p-wf",
                title = "Graph Only",
                positivePrompt = "abstract glass sculpture",
                workflowUiJson = """{"nodes":[{"id":1,"type":"VAELoader","widgets_values":["ae.safetensors"]}],"extra":{"ds":{"scale":1.2,"offset":[10,20]}}}""",
            ),
        )
        val pTitlePos = repo.upsertPrompt(
            PromptEntry(
                id = "p-title-pos",
                title = "Rainy Tokyo Street",
                positivePrompt = "neon reflections, wet asphalt, 35mm film",
            ),
        )

        // Auto-computed canonicalSourceKey & workflowFingerprint persisted on upsert & exposed in lightweight dedup index
        assertEquals("images:998877", pCanonical.canonicalSourceKey)
        assertNotNull(pCanonical.workflowFingerprint)
        assertNull(pNormUrl.canonicalSourceKey)
        assertNotNull(pWorkflowOnly.workflowFingerprint)

        val dedupIndex = repo.observePromptDedupIndex().first()
        assertEquals(0, dao.fullObserveCallCount)
        assertEquals(4, dedupIndex.size)
        val canonicalIdx = dedupIndex.first { it.id == "p-canonical" }
        assertEquals("images:998877", canonicalIdx.canonicalSourceKey)
        assertEquals("https://mirror-one.example/images/998877", canonicalIdx.normalizedSourceUrl)
        assertEquals(pCanonical.workflowFingerprint, canonicalIdx.workflowFingerprint)

        // Priority 1: CANONICAL_SOURCE_KEY wins across different mirror/NSFW domains even if URL/title/prompt match others
        val matchTier1 = repo.findDuplicate(
            PromptEntry(
                id = "cand-1",
                title = "Rainy Tokyo Street",
                positivePrompt = "neon reflections, wet asphalt, 35mm film",
                sourceUrl = "https://nsfw-mirror.example/api/v1/images/998877",
            ),
        )
        assertNotNull(matchTier1)
        assertEquals(DuplicateMatchReason.CANONICAL_SOURCE_KEY, matchTier1!!.reason)
        assertEquals("p-canonical", matchTier1.existingPrompt.id)

        // Priority 2: NORMALIZED_SOURCE_URL wins over workflow/title+positive when canonical key absent
        val matchTier2 = repo.findDuplicate(
            PromptEntry(
                id = "cand-2",
                title = "Rainy Tokyo Street",
                positivePrompt = "neon reflections, wet asphalt, 35mm film",
                sourceUrl = "https://blog.example/showcase/vase-01?utm_medium=social",
                workflowApiJson = wfApiAReordered,
            ),
        )
        assertNotNull(matchTier2)
        assertEquals(DuplicateMatchReason.NORMALIZED_SOURCE_URL, matchTier2!!.reason)
        assertEquals("p-url", matchTier2.existingPrompt.id)

        // Priority 3: WORKFLOW_FINGERPRINT matches reordered JSON keys & ignores extra.ds viewport state
        val matchTier3Api = repo.findDuplicate(
            PromptEntry(
                id = "cand-3a",
                title = "Rainy Tokyo Street",
                positivePrompt = "neon reflections, wet asphalt, 35mm film",
                workflowApiJson = wfApiAReordered,
            ),
        )
        assertNotNull(matchTier3Api)
        assertEquals(DuplicateMatchReason.WORKFLOW_FINGERPRINT, matchTier3Api!!.reason)
        assertEquals("p-canonical", matchTier3Api.existingPrompt.id)

        val matchTier3Ui = repo.findDuplicate(
            PromptEntry(
                id = "cand-3b",
                title = "Different Title",
                positivePrompt = "different prompt",
                workflowUiJson = """{"extra":{"ds":{"scale":0.5,"offset":[999,-400]}},"nodes":[{"type":"VAELoader","id":1,"widgets_values":["ae.safetensors"]}]}""",
            ),
        )
        assertNotNull(matchTier3Ui)
        assertEquals(DuplicateMatchReason.WORKFLOW_FINGERPRINT, matchTier3Ui!!.reason)
        assertEquals("p-wf", matchTier3Ui.existingPrompt.id)

        // Priority 4: Normalized TITLE_AND_POSITIVE when Tiers 1-3 do not match
        val matchTier4 = repo.findDuplicate(
            PromptEntry(
                id = "cand-4",
                title = "  rainy   TOKYO street ",
                positivePrompt = "  NEON reflections,   wet asphalt, 35mm film  ",
            ),
        )
        assertNotNull(matchTier4)
        assertEquals(DuplicateMatchReason.TITLE_AND_POSITIVE, matchTier4!!.reason)
        assertEquals("p-title-pos", matchTier4.existingPrompt.id)

        // excludeId excludes self cleanly during editing
        assertNull(repo.findDuplicate(pCanonical, excludeId = pCanonical.id))
        assertNull(repo.findDuplicate(pTitlePos, excludeId = pTitlePos.id))

        // Legacy v1 migrated row (canonicalSourceKey == null, workflowFingerprint == null in DB) is still matched
        dao.upsertPrompt(
            PromptEntity(
                id = "p-legacy-v1",
                title = "Legacy Entry",
                positivePrompt = "legacy prompt",
                sourceUrl = "https://legacy-host.example/models/5511",
                canonicalSourceKey = null,
                workflowFingerprint = null,
            ),
        )
        val legacyMatch = repo.findDuplicate(
            PromptEntry(
                id = "cand-legacy",
                title = "Different",
                positivePrompt = "different",
                sourceUrl = "https://another-mirror.example/models/5511",
            ),
        )
        assertNotNull(legacyMatch)
        assertEquals(DuplicateMatchReason.CANONICAL_SOURCE_KEY, legacyMatch!!.reason)
        assertEquals("p-legacy-v1", legacyMatch.existingPrompt.id)
    }

    @Test
    fun promptRepository_overwritePromptEnrichingWorkflow_mergesRicherWorkflowResourcesAndPreservesIdentity() = runTest {
        var now = 20_000L
        val dao = InMemoryPromptDao()
        val imageStore = FakeLocalImageStore()
        val repo = PromptRepositoryImpl(dao, imageStore, clock = { now += 100; now })

        // Existing prompt has saved cover image, createdAt, existing tag, external mislabeled Checkpoint, NO workflow
        val existing = repo.upsertPrompt(
            PromptEntry(
                id = "p-existing",
                title = "Original Draft",
                positivePrompt = "old prompt",
                tags = listOf("Favorites", "portrait"),
                baseModel = "",
                sourceUrl = "https://mirror-a.example/images/321",
                resources = listOf(
                    PromptResource(
                        name = "flux_krea_dev",
                        fileName = "flux_krea_dev.safetensors",
                        type = "Checkpoint",
                        modelVersionId = "8888",
                        downloadUrl = "https://files.example/download/8888",
                        suggestedSubdir = "checkpoints",
                        resolutionTier = 3,
                    ),
                ),
                isNsfw = false,
                createdAt = 12_345L,
            ),
        )
        val coverImg = repo.addImageToPrompt(
            promptId = existing.id,
            image = PromptImage(id = "img-keep", promptId = existing.id, localPath = "/gallery/keep.png"),
        )

        val richApiWorkflow = """
            {
              "1": {"class_type": "UNETLoader", "inputs": {"unet_name": "flux_krea_dev.safetensors"}},
              "2": {"class_type": "CLIPLoader", "inputs": {"clip_name": "qwen_3_4b.safetensors"}},
              "3": {"class_type": "LoraLoader", "inputs": {"lora_name": "cinematic_light.safetensors", "strength_model": 0.75}}
            }
        """.trimIndent()
        val richUiWorkflow = """
            {
              "nodes": [
                {
                  "id": 2,
                  "type": "CLIPLoader",
                  "properties": {
                    "models": [
                      {
                        "name": "qwen_3_4b.safetensors",
                        "url": "https://open-weights.example/qwen_3_4b.safetensors",
                        "directory": "text_encoders"
                      }
                    ]
                  }
                }
              ],
              "links": []
            }
        """.trimIndent()

        // Incoming overwrites text, enriches with full API+UI workflow & sets isNsfw = true
        val enriched = repo.overwritePromptEnrichingWorkflow(
            existingId = existing.id,
            incoming = PromptEntry(
                id = "incoming-ignored-id",
                title = "Enriched Cinema Portrait",
                positivePrompt = "cinematic lighting, 85mm portrait",
                negativePrompt = "blurry",
                tags = listOf("cinema", "PORTRAIT"),
                sourceUrl = "https://mirror-b.example/images/321",
                workflowApiJson = richApiWorkflow,
                workflowUiJson = richUiWorkflow,
                isNsfw = true,
                createdAt = 99_999L,
            ),
        )

        assertEquals(existing.id, enriched.id)
        assertEquals(12_345L, enriched.createdAt)
        assertTrue(enriched.updatedAt > existing.updatedAt)
        assertEquals(coverImg.id, enriched.coverImageId)
        assertEquals("Enriched Cinema Portrait", enriched.title)
        assertEquals("cinematic lighting, 85mm portrait", enriched.positivePrompt)
        assertEquals(listOf("Favorites", "portrait", "cinema"), enriched.tags)
        assertTrue(enriched.isNsfw)
        assertEquals("images:321", enriched.canonicalSourceKey)
        assertEquals(
            DeduplicationEngine.computeWorkflowFingerprint(richApiWorkflow, richUiWorkflow),
            enriched.workflowFingerprint,
        )
        assertEquals(richApiWorkflow, enriched.workflowApiJson)
        assertEquals(richUiWorkflow, enriched.workflowUiJson)

        // UNETLoader DiffusionModel overrode external Checkpoint mislabel while keeping downloadUrl & modelVersionId
        val baseRes = enriched.resources.first { it.fileName == "flux_krea_dev.safetensors" }
        assertEquals("DiffusionModel", baseRes.type)
        assertEquals("diffusion_models", baseRes.suggestedSubdir)
        assertEquals("8888", baseRes.modelVersionId)
        assertEquals("https://files.example/download/8888", baseRes.downloadUrl)

        // Tier-1 UI embedded URL preserved for text encoder
        val clipRes = enriched.resources.first { it.fileName == "qwen_3_4b.safetensors" }
        assertEquals("https://open-weights.example/qwen_3_4b.safetensors", clipRes.downloadUrl)
        assertEquals(1, clipRes.resolutionTier)

        // Backfilled baseModel & loras from merged workflow dependencies
        assertEquals("flux_krea_dev.safetensors", enriched.baseModel)
        assertTrue(enriched.loras.any { it.name == "cinematic_light.safetensors" && it.strengthModel == 0.75f })

        // Existing images preserved untouched
        assertEquals(1, repo.getPromptWithImages(existing.id)!!.imageCount)

        // Second overwrite with NO workflow & isNsfw=false must NOT wipe existing rich workflow or isNsfw=true
        val secondOverwrite = repo.overwritePromptEnrichingWorkflow(
            existingId = existing.id,
            incoming = PromptEntry(
                id = "incoming-no-wf",
                title = "Updated Title Only",
                positivePrompt = "",
                workflowApiJson = null,
                workflowUiJson = null,
                isNsfw = false,
            ),
        )
        assertEquals("Updated Title Only", secondOverwrite.title)
        assertEquals("cinematic lighting, 85mm portrait", secondOverwrite.positivePrompt)
        assertEquals(richApiWorkflow, secondOverwrite.workflowApiJson)
        assertEquals(richUiWorkflow, secondOverwrite.workflowUiJson)
        assertTrue(secondOverwrite.isNsfw)
    }

    @Test
    fun promptRepository_batchDelete_clearWorkflow_removeResource_andCoverNsfwSwitchWorkCleanly() = runTest {
        var now = 30_000L
        val dao = InMemoryPromptDao()
        val imageStore = FakeLocalImageStore()
        val repo = PromptRepositoryImpl(dao, imageStore, clock = { now += 100; now })

        val wfApi = """{"1":{"class_type":"VAELoader","inputs":{"vae_name":"ae.safetensors"}}}"""
        val resVae = PromptResource(name = "ae", fileName = "ae.safetensors", type = "VAE", suggestedSubdir = "vae")
        val resLora = PromptResource(
            name = "detail_lora",
            fileName = "detail_lora.safetensors",
            type = "LORA",
            modelVersionId = "5050",
            suggestedSubdir = "loras",
        )

        val p1 = repo.upsertPrompt(
            PromptEntry(
                id = "p-1",
                title = "Prompt One",
                positivePrompt = "cat",
                workflowApiJson = wfApi,
                resources = listOf(resVae, resLora),
            ),
        )
        val p2 = repo.upsertPrompt(PromptEntry(id = "p-2", title = "Prompt Two", positivePrompt = "dog"))
        val p3 = repo.upsertPrompt(PromptEntry(id = "p-3", title = "Prompt Three", positivePrompt = "bird"))

        // p1 has 3 images: cover (img-1a), nsfw (img-1b), non-nsfw (img-1c)
        val img1a = repo.addImageToPrompt(p1.id, PromptImage("img-1a", p1.id, "/gallery/p1/a.png", isNsfw = false))
        val img1b = repo.addImageToPrompt(p1.id, PromptImage("img-1b", p1.id, "/gallery/p1/b.png", isNsfw = true))
        val img1c = repo.addImageToPrompt(p1.id, PromptImage("img-1c", p1.id, "/gallery/p1/c.png", isNsfw = false))
        // p2 and p3 share a file path to verify shared file is preserved when only p2 is deleted
        repo.addImageToPrompt(p2.id, PromptImage("img-2a", p2.id, "/gallery/p2/only_p2.png"))
        repo.addImageToPrompt(p2.id, PromptImage("img-2-shared", p2.id, "/gallery/shared.png"))
        repo.addImageToPrompt(p3.id, PromptImage("img-3-shared", p3.id, "/gallery/shared.png"))

        // Deleting cover img-1a skips NSFW img-1b and auto-switches coverImageId to non-NSFW img-1c
        repo.deleteImage(img1a.id)
        val afterDeleteCover = repo.getPromptWithImages(p1.id)!!
        assertEquals(img1c.id, afterDeleteCover.prompt.coverImageId)
        assertTrue("/gallery/p1/a.png" in imageStore.deletedPaths)

        // removePromptResource removes matched resource and updates resourceCount + workflowFingerprint + updatedAt
        val beforeRemoveUpdatedAt = repo.getPromptWithImages(p1.id)!!.prompt.updatedAt
        repo.removePromptResource(p1.id, resLora)
        val afterRemove = repo.getPromptWithImages(p1.id)!!.prompt
        assertEquals(listOf(resVae), afterRemove.resources)
        assertEquals(1, dao.getPromptById(p1.id)!!.resourceCount)
        assertNotNull(afterRemove.workflowFingerprint)
        assertTrue(afterRemove.updatedAt > beforeRemoveUpdatedAt)

        // clearPromptWorkflow(clearResources = false) clears workflow + fingerprint, keeps resources
        repo.clearPromptWorkflow(p1.id, clearResources = false)
        val afterClearWfOnly = repo.getPromptWithImages(p1.id)!!.prompt
        assertNull(afterClearWfOnly.workflowApiJson)
        assertNull(afterClearWfOnly.workflowUiJson)
        assertNull(afterClearWfOnly.workflowFingerprint)
        assertEquals(1, afterClearWfOnly.resources.size)
        assertEquals(1, dao.getPromptById(p1.id)!!.resourceCount)

        // clearPromptWorkflow(clearResources = true) also clears resources & sets resourceCount = 0
        repo.clearPromptWorkflow(p1.id, clearResources = true)
        val afterClearAll = repo.getPromptWithImages(p1.id)!!.prompt
        assertNull(afterClearAll.workflowFingerprint)
        assertTrue(afterClearAll.resources.isEmpty())
        assertEquals(0, dao.getPromptById(p1.id)!!.resourceCount)

        // Batch deletePrompts(listOf(p1, p2)) deletes both in one batch transaction & removes their unshared local files
        repo.deletePrompts(listOf(p1.id, p2.id, p1.id))
        assertEquals(1, dao.batchDeleteCallCount)
        assertNull(repo.getPromptWithImages(p1.id))
        assertNull(repo.getPromptWithImages(p2.id))
        assertNotNull(repo.getPromptWithImages(p3.id))
        assertTrue("/gallery/p1/b.png" in imageStore.deletedPaths)
        assertTrue("/gallery/p1/c.png" in imageStore.deletedPaths)
        assertTrue("/gallery/p2/only_p2.png" in imageStore.deletedPaths)
        assertFalse("/gallery/shared.png" in imageStore.deletedPaths)
        assertNotNull(img1b.id)
    }

    @Test
    fun workflowTemplateRepository_computesContentFingerprintAndDetectsDuplicatesIgnoringKeyOrderAndViewport() = runTest {
        var now = 40_000L
        val dao = InMemoryWorkflowTemplateDao()
        val repo = WorkflowTemplateRepositoryImpl(dao, clock = { now += 100; now })

        val originalJson = """{"1":{"class_type":"KSampler","inputs":{"seed":42,"steps":20}},"extra":{"ds":{"scale":1.5,"offset":[10,20]}}}"""
        val equivalentJson = """{"extra":{"ds":{"scale":0.7,"offset":[-99,500]}},"1":{"inputs":{"steps":20,"seed":42},"class_type":"KSampler"}}"""
        val differentJson = """{"1":{"class_type":"KSampler","inputs":{"seed":42,"steps":30}}}"""

        val saved = repo.saveTemplate(
            WorkflowTemplate(
                id = "tpl-1",
                name = "Fast KSampler",
                apiPromptJson = originalJson,
            ),
        )
        assertNotNull(saved.contentFingerprint)
        assertEquals(DeduplicationEngine.computeContentFingerprint(originalJson), saved.contentFingerprint)

        // Equivalent canonical JSON matches via indexed fingerprint lookup
        val found = repo.findDuplicateByContent(equivalentJson)
        assertNotNull(found)
        assertEquals("tpl-1", found!!.id)

        // excludeId ignores self
        assertNull(repo.findDuplicateByContent(equivalentJson, excludeId = "tpl-1"))

        // Different workflow content returns null
        assertNull(repo.findDuplicateByContent(differentJson))

        // Legacy v1 template row with NULL contentFingerprint is still detected
        dao.upsert(
            WorkflowTemplateEntity(
                id = "tpl-legacy",
                name = "Legacy Template",
                apiPromptJson = differentJson,
                contentFingerprint = null,
            ),
        )
        val legacyHit = repo.findDuplicateByContent("""{"1":{"inputs":{"steps":30,"seed":42},"class_type":"KSampler"}}""")
        assertNotNull(legacyHit)
        assertEquals("tpl-legacy", legacyHit!!.id)
    }

    @Test
    fun atelierDatabase_migration1To2_executesExactLosslessDdlMatchingRoomSchemas() {
        val migration = AtelierDatabase.MIGRATION_1_2
        assertEquals(1, migration.startVersion)
        assertEquals(2, migration.endVersion)

        val executedSql = mutableListOf<String>()
        val recordingDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
                return@newProxyInstance null
            }
            when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                else -> null
            }
        } as SupportSQLiteDatabase

        migration.migrate(recordingDb)

        assertEquals(
            listOf(
                "ALTER TABLE prompts ADD COLUMN canonicalSourceKey TEXT",
                "ALTER TABLE prompts ADD COLUMN workflowFingerprint TEXT",
                "CREATE INDEX IF NOT EXISTS index_prompts_canonicalSourceKey ON prompts(canonicalSourceKey)",
                "CREATE INDEX IF NOT EXISTS index_prompts_workflowFingerprint ON prompts(workflowFingerprint)",
                "ALTER TABLE workflow_templates ADD COLUMN contentFingerprint TEXT",
                "CREATE INDEX IF NOT EXISTS index_workflow_templates_contentFingerprint ON workflow_templates(contentFingerprint)",
            ),
            executedSql,
        )

        // Verify exported Room schema files 1.json (intact) and 2.json (matching v2 columns & indices)
        val schemaDir = listOf(
            File("schemas/com.mokidor.atelierp.data.local.AtelierDatabase"),
            File("app/schemas/com.mokidor.atelierp.data.local.AtelierDatabase"),
        ).firstOrNull { it.isDirectory }
        assertNotNull("Expected Room schema directory to exist", schemaDir)

        val v1Json = File(schemaDir!!, "1.json").readText()
        val v2Json = File(schemaDir, "2.json").readText()

        assertTrue(v1Json.contains("\"version\": 1"))
        assertFalse(v1Json.contains("canonicalSourceKey"))
        assertFalse(v1Json.contains("workflowFingerprint"))
        assertFalse(v1Json.contains("contentFingerprint"))

        assertTrue(v2Json.contains("\"version\": 2"))
        assertTrue(v2Json.contains("\"columnName\": \"canonicalSourceKey\""))
        assertTrue(v2Json.contains("\"columnName\": \"workflowFingerprint\""))
        assertTrue(v2Json.contains("\"name\": \"index_prompts_canonicalSourceKey\""))
        assertTrue(v2Json.contains("\"name\": \"index_prompts_workflowFingerprint\""))
        assertTrue(v2Json.contains("\"columnName\": \"contentFingerprint\""))
        assertTrue(v2Json.contains("\"name\": \"index_workflow_templates_contentFingerprint\""))

        // Verify MIGRATION_2_3 idempotently lowercases existing canonicalSourceKey values and matches 3.json
        val migration23 = AtelierDatabase.MIGRATION_2_3
        assertEquals(2, migration23.startVersion)
        assertEquals(3, migration23.endVersion)
        val executedSql23 = mutableListOf<String>()
        val recordingDb23 = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql23.add(args[0] as String)
                return@newProxyInstance null
            }
            when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                else -> null
            }
        } as SupportSQLiteDatabase

        migration23.migrate(recordingDb23)
        assertEquals(
            listOf(
                "UPDATE prompts SET canonicalSourceKey = lower(canonicalSourceKey) " +
                    "WHERE canonicalSourceKey IS NOT NULL AND canonicalSourceKey != lower(canonicalSourceKey)",
            ),
            executedSql23,
        )

        val v3Json = File(schemaDir, "3.json").readText()
        assertTrue(v3Json.contains("\"version\": 3"))
        assertTrue(v3Json.contains("\"columnName\": \"canonicalSourceKey\""))
        assertTrue(v3Json.contains("\"name\": \"index_prompts_canonicalSourceKey\""))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun promptRepository_capsCombinedWorkflowUtf8BytesAt1_2Mb_emitsWarning_andNormalizesDedupKeysToLowercase() = runTest {
        var now = 50_000L
        val dao = InMemoryPromptDao()
        val imageStore = FakeLocalImageStore()
        val repo = PromptRepositoryImpl(dao, imageStore, clock = { now += 100; now })
        val warnings = mutableListOf<String>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repo.storageWarnings.collect { warnings.add(it) }
        }

        val validSmallApi = """{"1":{"class_type":"VAELoader","inputs":{"vae_name":"ae.safetensors"}}}"""
        // 450,000 CJK chars is < 512,000 chars, but ~1.35 MB in UTF-8 bytes (> 1.2 MB combined limit!)
        val oversizedCjkUi = """{"nodes":[{"note":"""" + "测".repeat(450_000) + """"}]}"""
        assertTrue(oversizedCjkUi.length < 512_000)
        assertTrue(WorkflowStorageGuard.utf8ByteLength(oversizedCjkUi) > WorkflowStorageGuard.MAX_COMBINED_WORKFLOW_UTF8_BYTES)

        // upsertPrompt drops >1.2MB UTF-8 CJK workflowUiJson while preserving executable API & emitting warning
        val saved = repo.upsertPrompt(
            PromptEntry(
                id = "p-cap",
                title = "Huge CJK UI Workflow",
                positivePrompt = "clean portrait",
                sourceUrl = "https://Mirror.Example/images/AbC_98765",
                workflowApiJson = validSmallApi,
                workflowUiJson = oversizedCjkUi,
            ),
        )
        assertEquals(validSmallApi, saved.workflowApiJson)
        assertNull(saved.workflowUiJson)
        assertEquals("images:abc_98765", saved.canonicalSourceKey)
        assertNotNull(saved.workflowFingerprint)
        assertEquals(saved.workflowFingerprint!!.lowercase(), saved.workflowFingerprint)
        assertTrue(warnings.any { it.contains(WorkflowStorageGuard.WORKFLOW_TOO_LARGE_NOTICE) })

        // Combined API (~500 KB) + UI (~800 KB) exceeds 1.2 MB combined -> drops larger UI, keeps API, emits warning
        warnings.clear()
        val api500Kb = """{"1":{"class_type":"CLIPTextEncode","inputs":{"text":"""" + "a".repeat(500_000) + """"}}}"""
        val ui800Kb = """{"nodes":[{"note":"""" + "b".repeat(800_000) + """"}]}"""
        val savedCombined = repo.upsertPrompt(
            PromptEntry(
                id = "p-combined",
                title = "Combined Over Limit",
                positivePrompt = "landscape",
                workflowApiJson = api500Kb,
                workflowUiJson = ui800Kb,
            ),
        )
        assertEquals(api500Kb, savedCombined.workflowApiJson)
        assertNull(savedCombined.workflowUiJson)
        assertEquals(1, warnings.size)
        assertTrue(warnings.first().contains("工作流过大，未保存"))

        // Exact binary index query (no COLLATE NOCASE) matches mixed-case candidate URL cleanly
        val dupHit = repo.findDuplicate(
            PromptEntry(
                id = "cand-mixed-case",
                title = "Different",
                positivePrompt = "different",
                sourceUrl = "https://other-host.example/IMAGES/ABC_98765",
            ),
        )
        assertNotNull(dupHit)
        assertEquals(DuplicateMatchReason.CANONICAL_SOURCE_KEY, dupHit!!.reason)
        assertEquals("p-cap", dupHit.existingPrompt.id)

        // overwritePromptEnrichingWorkflow preserves existing valid workflow when incoming workflow exceeds 1.2 MB
        warnings.clear()
        val afterOversizedOverwrite = repo.overwritePromptEnrichingWorkflow(
            existingId = saved.id,
            incoming = PromptEntry(
                id = "inc",
                title = "Huge UI Workflow V2",
                positivePrompt = "clean portrait",
                workflowApiJson = oversizedCjkUi,
                workflowUiJson = oversizedCjkUi,
            ),
        )
        assertEquals(validSmallApi, afterOversizedOverwrite.workflowApiJson)
        assertNull(afterOversizedOverwrite.workflowUiJson)
        assertTrue(warnings.any { it.contains("工作流过大，未保存") })

        // updateWorkflowAndResources caps oversized JSON safely to null and emits notice
        warnings.clear()
        repo.updateWorkflowAndResources(
            promptId = saved.id,
            workflowApiJson = oversizedCjkUi,
            workflowUiJson = oversizedCjkUi,
            resources = null,
        )
        val afterOversizedUpdate = repo.getPromptWithImages(saved.id)!!.prompt
        assertNull(afterOversizedUpdate.workflowApiJson)
        assertNull(afterOversizedUpdate.workflowUiJson)
        assertNull(afterOversizedUpdate.workflowFingerprint)
        assertTrue(warnings.any { it == WorkflowStorageGuard.WORKFLOW_TOO_LARGE_NOTICE })

        // clonePrompt also caps any legacy oversized entity row before re-saving
        dao.upsertPrompt(
            PromptEntity(
                id = "p-legacy-huge",
                title = "Legacy Huge",
                positivePrompt = "forest",
                sourceUrl = "https://mirror.example/models/XyZ_12",
                workflowApiJson = oversizedCjkUi,
                workflowUiJson = validSmallApi,
            ),
        )
        val cloned = repo.clonePrompt("p-legacy-huge")!!
        assertNull(cloned.workflowApiJson)
        assertEquals(validSmallApi, cloned.workflowUiJson)
        assertEquals("models:xyz_12", cloned.canonicalSourceKey)

        collector.cancel()
    }

    // --- Fakes ---

    private class FakeLocalImageStore : LocalImageStore {
        val deletedPaths = mutableListOf<String>()

        override suspend fun importImageBytes(bytes: ByteArray, extension: String) =
            StoredImageFile("/gallery/imported/fake.$extension")

        override suspend fun saveGeneratedImage(bytes: ByteArray, fileNameHint: String?) =
            StoredImageFile("/gallery/generated/fake.png")

        override suspend fun copyFromUriString(uriString: String) =
            StoredImageFile("/gallery/imported/uri.png")

        override suspend fun deleteImage(localPath: String): Boolean {
            deletedPaths.add(localPath)
            return true
        }

        override suspend fun exportToSystemGallery(localPath: String, displayName: String?) =
            Result.success("content://media/fake")

        override suspend fun readImageBytes(localPath: String): ByteArray? = null
    }

    private class InMemorySecretStore : SecretStore {
        private val servers = mutableMapOf<String, ServerSecret>()
        private val sites = mutableMapOf<String, String>()

        override suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret) {
            servers[secretKeyId] = secret
        }

        override suspend fun getServerSecret(secretKeyId: String): ServerSecret? = servers[secretKeyId]

        override suspend fun deleteServerSecret(secretKeyId: String) {
            servers.remove(secretKeyId)
        }

        override suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String) {
            sites[secretKeyId] = apiKey
        }

        override suspend fun getSiteApiKey(secretKeyId: String): String? = sites[secretKeyId]

        override suspend fun deleteSiteApiKey(secretKeyId: String) {
            sites.remove(secretKeyId)
        }
    }

    private class InMemoryPromptDao : PromptDao {
        private val converters = AtelierTypeConverters()
        private val prompts = MutableStateFlow<Map<String, PromptEntity>>(linkedMapOf())
        private val images = MutableStateFlow<Map<String, PromptImageEntity>>(linkedMapOf())
        var fullObserveCallCount: Int = 0
        var summaryObserveCallCount: Int = 0
        var batchDeleteCallCount: Int = 0

        override fun observeAllPromptsWithImages(): Flow<List<PromptWithImagesRelation>> {
            fullObserveCallCount++
            return prompts.map { map ->
                map.values.map { p ->
                    PromptWithImagesRelation(p, images.value.values.filter { it.promptId == p.id })
                }
            }
        }

        override fun observePromptSummariesWithImages(): Flow<List<PromptSummaryWithImagesRelation>> {
            summaryObserveCallCount++
            return prompts.map { map ->
                map.values.map { p ->
                    val summary = PromptSummaryEntity(
                        id = p.id,
                        title = p.title,
                        positivePrompt = p.positivePrompt,
                        negativePrompt = p.negativePrompt,
                        tags = p.tags,
                        baseModel = p.baseModel,
                        loras = p.loras,
                        seed = p.seed,
                        steps = p.steps,
                        cfg = p.cfg,
                        sampler = p.sampler,
                        scheduler = p.scheduler,
                        width = p.width,
                        height = p.height,
                        sourceUrl = p.sourceUrl,
                        notes = p.notes,
                        coverImageId = p.coverImageId,
                        hasWorkflow = !p.workflowApiJson.isNullOrBlank() || !p.workflowUiJson.isNullOrBlank(),
                        resourceCount = p.resourceCount,
                        createdAt = p.createdAt,
                        updatedAt = p.updatedAt,
                        isNsfw = p.isNsfw,
                        canonicalSourceKey = p.canonicalSourceKey,
                        workflowFingerprint = p.workflowFingerprint,
                    )
                    PromptSummaryWithImagesRelation(
                        prompt = summary,
                        images = images.value.values.filter { it.promptId == p.id },
                    )
                }
            }
        }

        override fun observePromptDedupIndex(): Flow<List<PromptDedupIndexEntity>> =
            prompts.map { map ->
                map.values.map { p ->
                    PromptDedupIndexEntity(
                        id = p.id,
                        title = p.title,
                        canonicalSourceKey = p.canonicalSourceKey,
                        sourceUrl = p.sourceUrl,
                        workflowFingerprint = p.workflowFingerprint,
                    )
                }
            }

        override suspend fun getAllPromptsWithImagesOnce(): List<PromptWithImagesRelation> =
            observeAllPromptsWithImages().first()

        override suspend fun getAllPromptsOnce(): List<PromptEntity> = prompts.value.values.toList()

        override fun observePromptWithImages(promptId: String): Flow<PromptWithImagesRelation?> =
            prompts.map { map ->
                map[promptId]?.let { p ->
                    PromptWithImagesRelation(p, images.value.values.filter { it.promptId == p.id })
                }
            }

        override suspend fun getPromptWithImages(promptId: String): PromptWithImagesRelation? =
            prompts.value[promptId]?.let { p ->
                PromptWithImagesRelation(p, images.value.values.filter { it.promptId == p.id })
            }

        override suspend fun getPromptById(promptId: String): PromptEntity? = prompts.value[promptId]

        override suspend fun findByCanonicalSourceKey(canonicalSourceKey: String): List<PromptEntity> =
            prompts.value.values.filter { it.canonicalSourceKey == canonicalSourceKey }

        override suspend fun findByWorkflowFingerprint(workflowFingerprint: String): List<PromptEntity> =
            prompts.value.values.filter { it.workflowFingerprint == workflowFingerprint }

        override fun observeAllTagJsonRows(): Flow<List<String>> =
            prompts.map { map -> map.values.map { converters.fromStringList(it.tags) } }

        override fun observeAllBaseModels(): Flow<List<String>> =
            prompts.map { map -> map.values.map { it.baseModel }.filter { it.isNotBlank() }.distinct() }

        override suspend fun upsertPrompt(prompt: PromptEntity) {
            prompts.value = prompts.value.toMutableMap().apply { put(prompt.id, prompt) }
        }

        override suspend fun deletePrompt(promptId: String) {
            prompts.value = prompts.value.toMutableMap().apply { remove(promptId) }
            images.value = images.value.filterValues { it.promptId != promptId }
        }

        override suspend fun deletePromptsByIdsChunk(ids: List<String>) {
            batchDeleteCallCount++
            val idSet = ids.toSet()
            prompts.value = prompts.value.filterKeys { it !in idSet }
            images.value = images.value.filterValues { it.promptId !in idSet }
        }

        override suspend fun updateCoverImage(promptId: String, coverImageId: String?, updatedAt: Long) {
            val current = prompts.value[promptId] ?: return
            upsertPrompt(current.copy(coverImageId = coverImageId, updatedAt = updatedAt))
        }

        override suspend fun updateSeed(promptId: String, seed: String, updatedAt: Long) {
            val current = prompts.value[promptId] ?: return
            upsertPrompt(current.copy(seed = seed, updatedAt = updatedAt))
        }

        override suspend fun updateWorkflowAndResources(
            promptId: String,
            workflowApiJson: String?,
            workflowUiJson: String?,
            workflowFingerprint: String?,
            resourcesJson: String?,
            resourceCount: Int?,
            updatedAt: Long,
        ) {
            val current = prompts.value[promptId] ?: return
            upsertPrompt(
                current.copy(
                    workflowApiJson = workflowApiJson,
                    workflowUiJson = workflowUiJson,
                    workflowFingerprint = workflowFingerprint,
                    resourcesJson = resourcesJson ?: current.resourcesJson,
                    resourceCount = resourceCount ?: current.resourceCount,
                    updatedAt = updatedAt,
                ),
            )
        }

        override suspend fun clearWorkflow(
            promptId: String,
            clearResources: Boolean,
            updatedAt: Long,
        ) {
            val current = prompts.value[promptId] ?: return
            upsertPrompt(
                current.copy(
                    workflowApiJson = null,
                    workflowUiJson = null,
                    workflowFingerprint = null,
                    resourcesJson = if (clearResources) "[]" else current.resourcesJson,
                    resourceCount = if (clearResources) 0 else current.resourceCount,
                    updatedAt = updatedAt,
                ),
            )
        }

        override suspend fun touchPromptUpdatedAt(promptId: String, updatedAt: Long) {
            val current = prompts.value[promptId] ?: return
            upsertPrompt(current.copy(updatedAt = updatedAt))
        }

        override suspend fun upsertImage(image: PromptImageEntity) {
            images.value = images.value.toMutableMap().apply { put(image.id, image) }
        }

        override suspend fun getImageById(imageId: String): PromptImageEntity? = images.value[imageId]

        override suspend fun getImagesForPrompt(promptId: String): List<PromptImageEntity> =
            images.value.values
                .filter { it.promptId == promptId }
                .sortedWith(compareBy<PromptImageEntity> { it.createdAt }.thenBy { it.id })

        override suspend fun getImagesForPromptsChunk(promptIds: List<String>): List<PromptImageEntity> {
            val idSet = promptIds.toSet()
            return images.value.values
                .filter { it.promptId in idSet }
                .sortedWith(compareBy<PromptImageEntity> { it.createdAt }.thenBy { it.id })
        }

        override suspend fun findImageBySourceRef(sourceRef: String): PromptImageEntity? =
            images.value.values.firstOrNull { it.sourceRef == sourceRef }

        override suspend fun countImagesByLocalPath(localPath: String): Int =
            images.value.values.count { it.localPath == localPath }

        override suspend fun clearCoverFlagsForPrompt(promptId: String) {
            images.value = images.value.mapValues { (_, img) ->
                if (img.promptId == promptId) img.copy(isCover = false) else img
            }
        }

        override suspend fun markImageAsCover(promptId: String, imageId: String) {
            images.value = images.value.mapValues { (_, img) ->
                if (img.promptId == promptId && img.id == imageId) img.copy(isCover = true) else img
            }
        }

        override suspend fun deleteImage(imageId: String) {
            images.value = images.value.toMutableMap().apply { remove(imageId) }
        }
    }

    private class InMemoryWorkflowTemplateDao : WorkflowTemplateDao {
        private val items = MutableStateFlow<List<WorkflowTemplateEntity>>(emptyList())

        override fun observeAll(): Flow<List<WorkflowTemplateEntity>> = items

        override suspend fun getAllOnce(): List<WorkflowTemplateEntity> = items.value

        override suspend fun getById(id: String): WorkflowTemplateEntity? = items.value.firstOrNull { it.id == id }

        override suspend fun findByContentFingerprint(fingerprint: String): List<WorkflowTemplateEntity> =
            items.value.filter { it.contentFingerprint == fingerprint }

        override suspend fun upsert(entity: WorkflowTemplateEntity) {
            items.value = items.value.filterNot { it.id == entity.id } + entity
        }

        override suspend fun deleteById(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }
    }

    private class InMemoryComfyServerDao : ComfyServerDao {
        private val items = MutableStateFlow<List<ComfyServerEntity>>(emptyList())

        override fun observeAll(): Flow<List<ComfyServerEntity>> = items

        override fun observeActive(): Flow<ComfyServerEntity?> =
            items.map { list -> list.firstOrNull { it.isActive } }

        override suspend fun getAllOnce(): List<ComfyServerEntity> = items.value

        override suspend fun getById(id: String): ComfyServerEntity? = items.value.firstOrNull { it.id == id }

        override suspend fun upsert(entity: ComfyServerEntity) {
            items.value = items.value.filterNot { it.id == entity.id } + entity
        }

        override suspend fun clearActive() {
            items.value = items.value.map { it.copy(isActive = false) }
        }

        override suspend fun markActive(id: String, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(isActive = true, updatedAt = updatedAt) else it
            }
        }

        override suspend fun updateCapabilities(
            id: String,
            capabilities: ServerCapabilities,
            checkedAt: Long,
        ) {
            items.value = items.value.map {
                if (it.id == id) it.copy(capabilities = capabilities, lastCheckedAt = checkedAt) else it
            }
        }

        override suspend fun deleteById(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }
    }

    private class InMemoryDiscoverySiteDao : DiscoverySiteDao {
        private val items = MutableStateFlow<List<DiscoverySiteEntity>>(emptyList())

        override fun observeAll(): Flow<List<DiscoverySiteEntity>> = items

        override fun observeActive(): Flow<DiscoverySiteEntity?> =
            items.map { list -> list.firstOrNull { it.isActive } }

        override suspend fun getAllOnce(): List<DiscoverySiteEntity> = items.value

        override suspend fun getById(id: String): DiscoverySiteEntity? = items.value.firstOrNull { it.id == id }

        override suspend fun upsert(entity: DiscoverySiteEntity) {
            items.value = items.value.filterNot { it.id == entity.id } + entity
        }

        override suspend fun clearActive() {
            items.value = items.value.map { it.copy(isActive = false) }
        }

        override suspend fun markActive(id: String, updatedAt: Long) {
            items.value = items.value.map {
                if (it.id == id) it.copy(isActive = true, updatedAt = updatedAt) else it
            }
        }

        override suspend fun deleteById(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }
    }
}
