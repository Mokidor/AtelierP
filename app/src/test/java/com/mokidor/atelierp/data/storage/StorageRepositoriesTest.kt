package com.mokidor.atelierp.data.storage

import com.mokidor.atelierp.data.local.AtelierTypeConverters
import com.mokidor.atelierp.data.local.dao.ComfyServerDao
import com.mokidor.atelierp.data.local.dao.DiscoverySiteDao
import com.mokidor.atelierp.data.local.dao.PromptDao
import com.mokidor.atelierp.data.local.entity.ComfyServerEntity
import com.mokidor.atelierp.data.local.entity.DiscoverySiteEntity
import com.mokidor.atelierp.data.local.entity.PromptEntity
import com.mokidor.atelierp.data.local.entity.PromptImageEntity
import com.mokidor.atelierp.data.local.entity.PromptSummaryEntity
import com.mokidor.atelierp.data.local.entity.PromptSummaryWithImagesRelation
import com.mokidor.atelierp.data.local.entity.PromptWithImagesRelation
import com.mokidor.atelierp.data.repository.DiscoverySiteRepositoryImpl
import com.mokidor.atelierp.data.repository.PromptRepositoryImpl
import com.mokidor.atelierp.data.repository.ServerRepositoryImpl
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSortOrder
import com.mokidor.atelierp.domain.model.ServerCapabilities
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.SecretStore
import com.mokidor.atelierp.domain.repository.StoredImageFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
                    )
                    PromptSummaryWithImagesRelation(
                        prompt = summary,
                        images = images.value.values.filter { it.promptId == p.id },
                    )
                }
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
            resourcesJson: String?,
            resourceCount: Int?,
            updatedAt: Long,
        ) {
            val current = prompts.value[promptId] ?: return
            upsertPrompt(
                current.copy(
                    workflowApiJson = workflowApiJson,
                    workflowUiJson = workflowUiJson,
                    resourcesJson = resourcesJson ?: current.resourcesJson,
                    resourceCount = resourceCount ?: current.resourceCount,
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
