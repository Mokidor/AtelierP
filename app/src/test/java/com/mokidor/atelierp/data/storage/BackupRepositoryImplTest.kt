package com.mokidor.atelierp.data.storage

import com.mokidor.atelierp.data.repository.BackupRepositoryImpl
import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.BackupPayload
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSortOrder
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.model.ServerCapabilities
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.SecretStore
import com.mokidor.atelierp.domain.repository.ServerRepository
import com.mokidor.atelierp.domain.repository.WorkflowTemplateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class BackupRepositoryImplTest {

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @Test
    fun exportJson_excludesAllSecretsPasswordsTokensAndSecretKeyIds() = runTest {
        val secretStore = FakeSecretStore()
        val promptRepo = FakePromptRepository()
        val serverRepo = FakeServerRepository(secretStore)
        val siteRepo = FakeDiscoverySiteRepository(secretStore)
        val templateRepo = FakeWorkflowTemplateRepository()

        val bearerSecretValue = "SUPER_SECRET_BEARER_TOKEN_998877"
        val basicUsername = "secret_admin_user"
        val basicPassword = "TOP_SECRET_BASIC_PASSWORD_445566"
        val customHeaderSecret = "CUSTOM_AUTH_SECRET_VALUE_112233"
        val siteApiKeySecret = "DISCOVERY_SITE_API_KEY_778899"

        serverRepo.saveServer(
            config = ComfyServerConfig(
                id = "srv-1",
                alias = "Studio GPU A",
                baseUrl = "https://studio-a.example",
                authType = AuthType.BEARER,
                secretKeyId = "sk_srv_1",
                isActive = true,
                capabilities = ServerCapabilities(
                    supportsModelsEndpoint = true,
                    supportsObjectInfo = true,
                    supportsUserdata = true,
                    supportsColabDownloader = true,
                    colabDownloadDirs = listOf("loras", "checkpoints"),
                ),
            ),
            secret = ServerSecret(token = bearerSecretValue),
        )
        serverRepo.saveServer(
            config = ComfyServerConfig(
                id = "srv-2",
                alias = "Studio GPU B",
                baseUrl = "https://studio-b.example",
                authType = AuthType.BASIC,
                secretKeyId = "sk_srv_2",
            ),
            secret = ServerSecret(username = basicUsername, password = basicPassword),
        )
        serverRepo.saveServer(
            config = ComfyServerConfig(
                id = "srv-3",
                alias = "Studio GPU C",
                baseUrl = "https://studio-c.example",
                authType = AuthType.CUSTOM_HEADER,
                customHeaderName = "X-Atelier-Gate",
                secretKeyId = "sk_srv_3",
            ),
            secret = ServerSecret(headerName = "X-Atelier-Gate", headerValue = customHeaderSecret),
        )

        siteRepo.saveSite(
            config = DiscoverySiteConfig(
                id = "site-1",
                name = "Reference Gallery",
                baseUrl = "https://gallery.example",
                secretKeyId = "sk_site_1",
                nsfwEnabled = false,
                blurNsfw = true,
                isActive = true,
            ),
            apiKey = siteApiKeySecret,
        )

        val backupRepo = BackupRepositoryImpl(
            promptRepository = promptRepo,
            serverRepository = serverRepo,
            discoverySiteRepository = siteRepo,
            workflowTemplateRepository = templateRepo,
            clock = { 1700000000000L },
        )

        val exported = backupRepo.exportJson().getOrThrow()

        assertFalse("Bearer token must never appear in backup JSON", exported.contains(bearerSecretValue))
        assertFalse("Basic username must never appear in backup JSON", exported.contains(basicUsername))
        assertFalse("Basic password must never appear in backup JSON", exported.contains(basicPassword))
        assertFalse("Custom header secret must never appear in backup JSON", exported.contains(customHeaderSecret))
        assertFalse("Site API key must never appear in backup JSON", exported.contains(siteApiKeySecret))
        assertFalse("secretKeyId field must never be exported", exported.contains("secretKeyId"))
        assertFalse("Opaque secret key IDs must never appear in backup JSON", exported.contains("sk_srv_1"))
        assertFalse("Opaque site secret key IDs must never appear in backup JSON", exported.contains("sk_site_1"))

        // Non-secret metadata must remain intact, and export uses compact JSON (no pretty-print indentation)
        assertFalse("Exported backup JSON should be compact without pretty-print indentation", exported.contains("\n  "))
        assertTrue(exported.contains("Studio GPU A"))
        assertTrue(exported.contains("https://studio-a.example"))
        assertTrue(exported.contains("X-Atelier-Gate"))
        assertTrue(exported.contains("Reference Gallery"))
        assertTrue(exported.contains("https://gallery.example"))
    }

    @Test
    fun exportAndImport_roundTripPreservesAllRecordsWorkflowsResourcesAnd64BitSeed() = runTest {
        val sourceSecretStore = FakeSecretStore()
        val srcPrompts = FakePromptRepository()
        val srcServers = FakeServerRepository(sourceSecretStore)
        val srcSites = FakeDiscoverySiteRepository(sourceSecretStore)
        val srcTemplates = FakeWorkflowTemplateRepository()

        val highPrecisionSeed = "18446744073709551614"
        val sampleWorkflowApi = """{"3":{"class_type":"KSampler","inputs":{"seed":18446744073709551614}}}"""
        val sampleWorkflowUi = """{"nodes":[{"id":3,"type":"KSampler"}],"links":[]}"""
        val sampleResources = listOf(
            PromptResource(
                name = "Neon Glow",
                fileName = "neon_glow.safetensors",
                type = "LORA",
                weight = 0.85f,
                modelVersionId = "10101",
                hash = "DEADBEEF12",
                downloadUrl = "https://files.example/download/10101",
                suggestedSubdir = "loras",
            ),
            PromptResource(
                name = "Flux Krea Dev",
                fileName = "flux-krea-dev.safetensors",
                type = "DiffusionModel",
                suggestedSubdir = "diffusion_models",
            ),
        )
        srcPrompts.upsertPrompt(
            PromptEntry(
                id = "prompt-1",
                title = "赛博雨夜人像",
                positivePrompt = "masterpiece, neon rain, cinematic portrait",
                negativePrompt = "blurry, lowres",
                tags = listOf("赛博朋克", "人像"),
                baseModel = "flux-krea-dev.safetensors",
                loras = listOf(LoraSpec("neon_glow.safetensors", 0.85f, 0.7f)),
                seed = highPrecisionSeed,
                steps = 28,
                cfg = 3.5,
                sampler = "euler",
                scheduler = "simple",
                width = 832,
                height = 1216,
                sourceUrl = "https://gallery.example/images/42",
                notes = "高光质感极佳",
                coverImageId = "local-img-99",
                createdAt = 1000L,
                updatedAt = 2000L,
                workflowApiJson = sampleWorkflowApi,
                workflowUiJson = sampleWorkflowUi,
                resources = sampleResources,
                isNsfw = true,
            ),
        )
        srcServers.saveServer(
            ComfyServerConfig(
                id = "srv-inactive",
                alias = "Backup Node",
                baseUrl = "https://node1.example",
                authType = AuthType.NONE,
                secretKeyId = "sk_1",
                isActive = false,
            ),
        )
        srcServers.saveServer(
            ComfyServerConfig(
                id = "srv-active",
                alias = "Primary GPU",
                baseUrl = "https://node2.example",
                authType = AuthType.X_API_KEY,
                secretKeyId = "sk_2",
                isActive = true,
                capabilities = ServerCapabilities(
                    supportsModelsEndpoint = true,
                    supportsObjectInfo = true,
                    supportsUserdata = true,
                    supportsColabDownloader = false,
                ),
            ),
            secret = ServerSecret(token = "DO_NOT_EXPORT_KEY"),
        )
        srcSites.saveSite(
            DiscoverySiteConfig(
                id = "site-1",
                name = "Community Index",
                baseUrl = "https://index.example",
                secretKeyId = "sk_site",
                nsfwEnabled = true,
                blurNsfw = true,
                isActive = true,
                isNsfwSite = true,
                adapterType = "custom-civitai-v1",
            ),
            apiKey = "DO_NOT_EXPORT_SITE_KEY",
        )
        srcTemplates.saveTemplate(
            WorkflowTemplate(
                id = "tpl-1",
                name = "自定义双编码工作流",
                description = "支持图生图占位符",
                apiPromptJson = """{"1":{"class_type":"CLIPTextEncode","inputs":{"text":"{{POSITIVE}}"}}}""",
                createdAt = 1100L,
                updatedAt = 2100L,
            ),
        )

        val srcBackupRepo = BackupRepositoryImpl(
            promptRepository = srcPrompts,
            serverRepository = srcServers,
            discoverySiteRepository = srcSites,
            workflowTemplateRepository = srcTemplates,
            clock = { 1700000100000L },
        )

        val exportedJson = srcBackupRepo.exportJson().getOrThrow()
        assertFalse(exportedJson.contains("DO_NOT_EXPORT_KEY"))
        assertFalse(exportedJson.contains("DO_NOT_EXPORT_SITE_KEY"))

        // Import into fresh target repositories
        val dstSecretStore = FakeSecretStore()
        val dstPrompts = FakePromptRepository()
        val dstServers = FakeServerRepository(dstSecretStore)
        val dstSites = FakeDiscoverySiteRepository(dstSecretStore)
        val dstTemplates = FakeWorkflowTemplateRepository()
        val dstBackupRepo = BackupRepositoryImpl(
            promptRepository = dstPrompts,
            serverRepository = dstServers,
            discoverySiteRepository = dstSites,
            workflowTemplateRepository = dstTemplates,
        )

        val importResult = dstBackupRepo.importJson(exportedJson).getOrThrow()

        assertEquals(1, importResult.promptsImported)
        assertEquals(0, importResult.promptsSkipped)
        assertEquals(2, importResult.serversImported)
        assertEquals(0, importResult.serversSkipped)
        assertEquals(1, importResult.discoverySitesImported)
        assertEquals(0, importResult.discoverySitesSkipped)
        assertEquals(1, importResult.templatesImported)
        assertEquals(0, importResult.templatesSkipped)
        assertEquals(5, importResult.totalImported)
        assertEquals(0, importResult.totalSkipped)

        val restoredPrompt = dstPrompts.getPromptWithImages("prompt-1")?.prompt
        assertEquals(highPrecisionSeed, restoredPrompt?.seed)
        assertEquals("赛博雨夜人像", restoredPrompt?.title)
        assertEquals(null, restoredPrompt?.coverImageId)
        assertEquals(1, restoredPrompt?.loras?.size)
        assertEquals("neon_glow.safetensors", restoredPrompt?.loras?.first()?.name)
        assertEquals(sampleWorkflowApi, restoredPrompt?.workflowApiJson)
        assertEquals(sampleWorkflowUi, restoredPrompt?.workflowUiJson)
        assertEquals(sampleResources, restoredPrompt?.resources)
        assertEquals(true, restoredPrompt?.isNsfw)

        val activeServer = dstServers.observeActiveServer().first()
        assertEquals("srv-active", activeServer?.id)
        assertEquals(null, dstSecretStore.getServerSecret(activeServer!!.secretKeyId))

        val restoredSite = dstSites.getSiteById("site-1")
        assertEquals("Community Index", restoredSite?.name)
        assertEquals(true, restoredSite?.isNsfwSite)
        assertEquals("custom-civitai-v1", restoredSite?.adapterType)
        assertEquals(null, dstSecretStore.getSiteApiKey(restoredSite!!.secretKeyId))

        val restoredTemplate = dstTemplates.getTemplateById("tpl-1")
        assertEquals("自定义双编码工作流", restoredTemplate?.name)
    }

    @Test
    fun reimportingSameJson_skipsAllDuplicatesCleanly() = runTest {
        val secretStore = FakeSecretStore()
        val promptRepo = FakePromptRepository()
        val serverRepo = FakeServerRepository(secretStore)
        val siteRepo = FakeDiscoverySiteRepository(secretStore)
        val templateRepo = FakeWorkflowTemplateRepository()

        promptRepo.upsertPrompt(
            PromptEntry(
                id = "p-1",
                title = "水彩建筑",
                positivePrompt = "watercolor architecture, morning sun",
                seed = "424242",
            ),
        )
        serverRepo.saveServer(
            ComfyServerConfig(
                id = "s-1",
                alias = "Main Box",
                baseUrl = "https://box.example",
                secretKeyId = "sk_s1",
                isActive = true,
            ),
        )
        siteRepo.saveSite(
            DiscoverySiteConfig(
                id = "d-1",
                name = "Gallery One",
                baseUrl = "https://one.example",
                secretKeyId = "sk_d1",
                isActive = true,
            ),
        )
        templateRepo.saveTemplate(
            WorkflowTemplate(
                id = "t-1",
                name = "Simple API Flow",
                apiPromptJson = """{"1":{"class_type":"KSampler"}}""",
            ),
        )

        val backupRepo = BackupRepositoryImpl(
            promptRepository = promptRepo,
            serverRepository = serverRepo,
            discoverySiteRepository = siteRepo,
            workflowTemplateRepository = templateRepo,
        )

        val exportedJson = backupRepo.exportJson().getOrThrow()

        // Re-importing the exact same JSON into the same repositories must skip everything
        val secondImport = backupRepo.importJson(exportedJson).getOrThrow()
        assertEquals(0, secondImport.totalImported)
        assertEquals(1, secondImport.promptsSkipped)
        assertEquals(1, secondImport.serversSkipped)
        assertEquals(1, secondImport.discoverySitesSkipped)
        assertEquals(1, secondImport.templatesSkipped)
        assertEquals(4, secondImport.totalSkipped)
    }

    @Test
    fun importJson_skipsDuplicatesByContentFingerprintEvenWhenIdsDiffer() = runTest {
        val secretStore = FakeSecretStore()
        val promptRepo = FakePromptRepository()
        val serverRepo = FakeServerRepository(secretStore)
        val siteRepo = FakeDiscoverySiteRepository(secretStore)
        val templateRepo = FakeWorkflowTemplateRepository()

        promptRepo.upsertPrompt(
            PromptEntry(
                id = "orig-p1",
                title = "Studio Portrait",
                positivePrompt = "soft rim light, 85mm lens",
                seed = "9007199254740993",
            ),
        )
        serverRepo.saveServer(
            ComfyServerConfig(
                id = "orig-s1",
                alias = "Local Rig",
                baseUrl = "http://192.168.1.50:8188",
                secretKeyId = "sk_s1",
                isActive = true,
            ),
        )
        siteRepo.saveSite(
            DiscoverySiteConfig(
                id = "orig-d1",
                name = "Art Hub",
                baseUrl = "https://arthub.example",
                secretKeyId = "sk_d1",
                isActive = true,
            ),
        )
        templateRepo.saveTemplate(
            WorkflowTemplate(
                id = "orig-t1",
                name = "Turbo Flow",
                apiPromptJson = """{"3":{"class_type":"KSampler","inputs":{"seed":"{{SEED}}"}}}""",
            ),
        )

        val backupRepo = BackupRepositoryImpl(
            promptRepository = promptRepo,
            serverRepository = serverRepo,
            discoverySiteRepository = siteRepo,
            workflowTemplateRepository = templateRepo,
        )

        val originalPayload = jsonCodec.decodeFromString(
            BackupPayload.serializer(),
            backupRepo.exportJson().getOrThrow(),
        )

        // Clone payload with brand new IDs, slight case/trailing-slash variations, PLUS 1 genuinely new prompt
        val mutatedPayload = originalPayload.copy(
            prompts = listOf(
                originalPayload.prompts.first().copy(
                    id = "new-p1-dup",
                    title = "  studio portrait  ",
                ),
                PromptEntry(
                    id = "brand-new-p2",
                    title = "Studio Portrait V2",
                    positivePrompt = "soft rim light, 85mm lens, editorial backdrop",
                    seed = "9007199254740994", // distinct title + prompt -> imported
                ),
            ),
            servers = listOf(
                originalPayload.servers.first().copy(
                    id = "new-s1-dup",
                    alias = "local rig",
                    baseUrl = "http://192.168.1.50:8188/",
                ),
            ),
            discoverySites = listOf(
                originalPayload.discoverySites.first().copy(
                    id = "new-d1-dup",
                    name = "ART HUB",
                    baseUrl = "https://arthub.example/",
                ),
            ),
            workflowTemplates = listOf(
                originalPayload.workflowTemplates.first().copy(
                    id = "new-t1-dup",
                    name = "turbo flow renamed",
                    apiPromptJson = """{"3":{"inputs":{"seed":"{{SEED}}"},"class_type":"KSampler"}}""",
                ),
            ),
        )

        val mutatedJson = jsonCodec.encodeToString(BackupPayload.serializer(), mutatedPayload)
        val result = backupRepo.importJson(mutatedJson).getOrThrow()

        assertEquals(1, result.promptsImported)
        assertEquals(1, result.promptsSkipped)
        assertEquals(0, result.serversImported)
        assertEquals(1, result.serversSkipped)
        assertEquals(0, result.discoverySitesImported)
        assertEquals(1, result.discoverySitesSkipped)
        assertEquals(0, result.templatesImported)
        assertEquals(1, result.templatesSkipped)
        assertEquals(2, promptRepo.observeAllPromptsWithImages().first().size)
    }

    @Test
    fun importJson_enforcesFourPriorityPromptDedupAndTemplateContentFingerprintDedup() = runTest {
        val secretStore = FakeSecretStore()
        val promptRepo = FakePromptRepository()
        val serverRepo = FakeServerRepository(secretStore)
        val siteRepo = FakeDiscoverySiteRepository(secretStore)
        val templateRepo = FakeWorkflowTemplateRepository()

        val wfApi = """{"1":{"class_type":"UNETLoader","inputs":{"unet_name":"flux_dev.safetensors"}},"2":{"class_type":"VAELoader","inputs":{"vae_name":"ae.safetensors"}}}"""
        val wfApiReordered = """{"2":{"inputs":{"vae_name":"ae.safetensors"},"class_type":"VAELoader"},"1":{"inputs":{"unet_name":"flux_dev.safetensors"},"class_type":"UNETLoader"}}"""

        promptRepo.upsertPrompt(
            PromptEntry(
                id = "ex-1",
                title = "Mirror Original",
                positivePrompt = "sunset valley",
                sourceUrl = "https://mirror-a.example/images/12345",
            ),
        )
        promptRepo.upsertPrompt(
            PromptEntry(
                id = "ex-2",
                title = "Blog Entry",
                positivePrompt = "ceramic teacup",
                sourceUrl = "https://blog.example/articles/teacup-guide/",
            ),
        )
        promptRepo.upsertPrompt(
            PromptEntry(
                id = "ex-3",
                title = "Workflow Original",
                positivePrompt = "glass prism",
                workflowApiJson = wfApi,
            ),
        )
        promptRepo.upsertPrompt(
            PromptEntry(
                id = "ex-4",
                title = "Rainy Alley",
                positivePrompt = "cyberpunk neon puddle",
            ),
        )
        templateRepo.saveTemplate(
            WorkflowTemplate(
                id = "tpl-ex-1",
                name = "Official Base Template",
                apiPromptJson = """{"1":{"class_type":"KSampler","inputs":{"seed":1,"steps":20}},"extra":{"ds":{"scale":1.2,"offset":[0,0]}}}""",
            ),
        )

        val backupRepo = BackupRepositoryImpl(
            promptRepository = promptRepo,
            serverRepository = serverRepo,
            discoverySiteRepository = siteRepo,
            workflowTemplateRepository = templateRepo,
        )

        val incomingPayload = BackupPayload(
            schemaVersion = BackupPayload.CURRENT_SCHEMA_VERSION,
            exportedAt = 1700000200000L,
            prompts = listOf(
                // Tier 1 duplicate: same canonicalSourceKey across different mirror domain
                PromptEntry(
                    id = "imp-dup-1",
                    title = "Totally Different Title",
                    positivePrompt = "different prompt text",
                    sourceUrl = "https://nsfw-mirror-b.example/api/v1/images/12345?utm_source=app",
                ),
                // Tier 2 duplicate: same normalized sourceUrl (case + default port + utm_* + fragment)
                PromptEntry(
                    id = "imp-dup-2",
                    title = "Renamed Blog Entry",
                    positivePrompt = "different prompt text 2",
                    sourceUrl = "https://BLOG.EXAMPLE:443/articles/teacup-guide?utm_medium=social#top",
                ),
                // Tier 3 duplicate: same workflowFingerprint (reordered JSON keys)
                PromptEntry(
                    id = "imp-dup-3",
                    title = "Re-uploaded Workflow",
                    positivePrompt = "another prompt text",
                    workflowApiJson = wfApiReordered,
                ),
                // Tier 4 duplicate: normalized title + positive (even with different seed & spacing)
                PromptEntry(
                    id = "imp-dup-4",
                    title = "  RAINY   alley  ",
                    positivePrompt = "  Cyberpunk  NEON   puddle ",
                    seed = "999999",
                ),
                // Genuinely new prompt
                PromptEntry(
                    id = "imp-new-1",
                    title = "Brand New Mountain",
                    positivePrompt = "snowy alpine peak at dawn",
                    sourceUrl = "https://mirror-a.example/images/99999",
                ),
                // Intra-backup duplicate of imp-new-1 via canonicalSourceKey across mirrors
                PromptEntry(
                    id = "imp-new-1-intra-dup",
                    title = "Mirror Copy In Same Backup",
                    positivePrompt = "different text",
                    sourceUrl = "https://mirror-c.example/images/99999",
                ),
            ),
            workflowTemplates = listOf(
                // Duplicate by contentFingerprint (different name, different ID, reordered keys, different extra.ds)
                WorkflowTemplate(
                    id = "tpl-dup-fp",
                    name = "Completely Different Name",
                    apiPromptJson = """{"extra":{"ds":{"scale":0.5,"offset":[50,80]}},"1":{"inputs":{"steps":20,"seed":1},"class_type":"KSampler"}}""",
                ),
                // Genuinely new template
                WorkflowTemplate(
                    id = "tpl-new-1",
                    name = "Brand New Upscale Flow",
                    apiPromptJson = """{"9":{"class_type":"UpscaleModelLoader","inputs":{"model_name":"4x-UltraSharp.pth"}}}""",
                ),
                // Intra-backup duplicate template by contentFingerprint
                WorkflowTemplate(
                    id = "tpl-new-1-intra-dup",
                    name = "Duplicate Upscale Flow",
                    apiPromptJson = """{"9":{"inputs":{"model_name":"4x-UltraSharp.pth"},"class_type":"UpscaleModelLoader"}}""",
                ),
            ),
        )

        val result = backupRepo.importJson(
            jsonCodec.encodeToString(BackupPayload.serializer(), incomingPayload),
        ).getOrThrow()

        assertEquals(1, result.promptsImported)
        assertEquals(5, result.promptsSkipped)
        assertEquals(1, result.templatesImported)
        assertEquals(2, result.templatesSkipped)

        val importedPrompt = promptRepo.getPromptWithImages("imp-new-1")?.prompt
        assertEquals("images:99999", importedPrompt?.canonicalSourceKey)
        val importedTemplate = templateRepo.getTemplateById("tpl-new-1")
        assertTrue(!importedTemplate?.contentFingerprint.isNullOrBlank())
    }

    @Test
    fun importJson_rejectsMalformedJsonAndUnsupportedSchemaVersion() = runTest {
        val secretStore = FakeSecretStore()
        val backupRepo = BackupRepositoryImpl(
            promptRepository = FakePromptRepository(),
            serverRepository = FakeServerRepository(secretStore),
            discoverySiteRepository = FakeDiscoverySiteRepository(secretStore),
            workflowTemplateRepository = FakeWorkflowTemplateRepository(),
        )

        val malformed = backupRepo.importJson("{not valid json")
        assertTrue(malformed.isFailure)
        assertTrue(malformed.exceptionOrNull() is AppError.ParseError)

        val futureSchema = backupRepo.importJson(
            """{"schemaVersion": 99, "exportedAt": 123456}""",
        )
        assertTrue(futureSchema.isFailure)
        assertTrue(futureSchema.exceptionOrNull() is AppError.ParseError)
    }

    // --- In-memory fakes implementing domain repository contracts ---

    private class FakeSecretStore : SecretStore {
        private val serverSecrets = mutableMapOf<String, ServerSecret>()
        private val siteKeys = mutableMapOf<String, String>()

        override suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret) {
            serverSecrets[secretKeyId] = secret
        }

        override suspend fun getServerSecret(secretKeyId: String): ServerSecret? =
            serverSecrets[secretKeyId]

        override suspend fun deleteServerSecret(secretKeyId: String) {
            serverSecrets.remove(secretKeyId)
        }

        override suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String) {
            siteKeys[secretKeyId] = apiKey
        }

        override suspend fun getSiteApiKey(secretKeyId: String): String? =
            siteKeys[secretKeyId]

        override suspend fun deleteSiteApiKey(secretKeyId: String) {
            siteKeys.remove(secretKeyId)
        }
    }

    private class FakePromptRepository : PromptRepository {
        private val prompts = MutableStateFlow<Map<String, PromptEntry>>(linkedMapOf())
        private val images = MutableStateFlow<Map<String, List<PromptImage>>>(linkedMapOf())

        override fun observeAllPromptsWithImages(
            query: String,
            tag: String?,
            baseModel: String?,
            sortOrder: PromptSortOrder,
        ): Flow<List<PromptWithImages>> = prompts.map { map ->
            map.values.map { entry ->
                PromptWithImages(entry, images.value[entry.id].orEmpty())
            }
        }

        override fun observePromptWithImages(promptId: String): Flow<PromptWithImages?> =
            prompts.map { map ->
                map[promptId]?.let { PromptWithImages(it, images.value[promptId].orEmpty()) }
            }

        override fun observeAllTags(): Flow<List<String>> = prompts.map { map ->
            map.values.flatMap { it.tags }.distinct()
        }

        override fun observeAllBaseModels(): Flow<List<String>> = prompts.map { map ->
            map.values.map { it.baseModel }.filter { it.isNotBlank() }.distinct()
        }

        override suspend fun getPromptWithImages(promptId: String): PromptWithImages? =
            prompts.value[promptId]?.let { PromptWithImages(it, images.value[promptId].orEmpty()) }

        override suspend fun upsertPrompt(entry: PromptEntry): PromptEntry {
            val id = entry.id.ifBlank { UUID.randomUUID().toString() }
            val saved = entry.copy(id = id)
            prompts.value = prompts.value.toMutableMap().apply { put(id, saved) }
            return saved
        }

        override suspend fun deletePrompt(promptId: String) {
            prompts.value = prompts.value.toMutableMap().apply { remove(promptId) }
            images.value = images.value.toMutableMap().apply { remove(promptId) }
        }

        override suspend fun addImageToPrompt(
            promptId: String,
            image: PromptImage,
            setAsCoverIfFirst: Boolean,
        ): PromptImage {
            val current = images.value[promptId].orEmpty()
            val saved = image.copy(promptId = promptId)
            images.value = images.value.toMutableMap().apply { put(promptId, current + saved) }
            return saved
        }

        override suspend fun setCoverImage(promptId: String, imageId: String) {
            val prompt = prompts.value[promptId] ?: return
            prompts.value = prompts.value.toMutableMap().apply {
                put(promptId, prompt.copy(coverImageId = imageId))
            }
        }

        override suspend fun deleteImage(imageId: String) {
            images.value = images.value.mapValues { (_, list) -> list.filterNot { it.id == imageId } }
        }

        override suspend fun clonePrompt(promptId: String, newTitleSuffix: String): PromptEntry? {
            val src = prompts.value[promptId] ?: return null
            val cloned = src.copy(
                id = UUID.randomUUID().toString(),
                title = src.title + newTitleSuffix,
                coverImageId = null,
            )
            return upsertPrompt(cloned)
        }

        override suspend fun findImageBySourceRef(sourceRef: String): PromptImage? =
            images.value.values.flatten().firstOrNull { it.sourceRef == sourceRef }

        override suspend fun updateSeed(promptId: String, seed: String) {
            val prompt = prompts.value[promptId] ?: return
            prompts.value = prompts.value.toMutableMap().apply {
                put(promptId, prompt.copy(seed = seed))
            }
        }
    }

    private class FakeServerRepository(
        private val secretStore: SecretStore,
    ) : ServerRepository {
        private val servers = MutableStateFlow<List<ComfyServerConfig>>(emptyList())

        override fun observeServers(): Flow<List<ComfyServerConfig>> = servers

        override fun observeActiveServer(): Flow<ComfyServerConfig?> =
            servers.map { list -> list.firstOrNull { it.isActive } }

        override suspend fun getServerById(id: String): ComfyServerConfig? =
            servers.value.firstOrNull { it.id == id }

        override suspend fun saveServer(
            config: ComfyServerConfig,
            secret: ServerSecret?,
        ): ComfyServerConfig {
            val id = config.id.ifBlank { UUID.randomUUID().toString() }
            val secretKeyId = config.secretKeyId.ifBlank { "comfy_server_$id" }
            val shouldBeActive = config.isActive || servers.value.isEmpty()
            val saved = config.copy(id = id, secretKeyId = secretKeyId, isActive = shouldBeActive)
            if (secret != null && !secret.isEmpty) {
                secretStore.saveServerSecret(secretKeyId, secret)
            }
            val updated = servers.value
                .filterNot { it.id == id }
                .map { if (shouldBeActive) it.copy(isActive = false) else it } + saved
            servers.value = updated
            return saved
        }

        override suspend fun setActiveServer(id: String) {
            servers.value = servers.value.map { it.copy(isActive = it.id == id) }
        }

        override suspend fun updateCapabilities(
            id: String,
            capabilities: ServerCapabilities,
            checkedAt: Long,
        ) {
            servers.value = servers.value.map {
                if (it.id == id) it.copy(capabilities = capabilities, lastCheckedAt = checkedAt) else it
            }
        }

        override suspend fun deleteServer(id: String) {
            val existing = servers.value.firstOrNull { it.id == id }
            servers.value = servers.value.filterNot { it.id == id }
            if (existing != null) {
                secretStore.deleteServerSecret(existing.secretKeyId)
            }
        }
    }

    private class FakeDiscoverySiteRepository(
        private val secretStore: SecretStore,
    ) : DiscoverySiteRepository {
        private val sites = MutableStateFlow<List<DiscoverySiteConfig>>(emptyList())

        override fun observeSites(): Flow<List<DiscoverySiteConfig>> = sites

        override fun observeActiveSite(): Flow<DiscoverySiteConfig?> =
            sites.map { list -> list.firstOrNull { it.isActive } }

        override suspend fun getSiteById(id: String): DiscoverySiteConfig? =
            sites.value.firstOrNull { it.id == id }

        override suspend fun saveSite(
            config: DiscoverySiteConfig,
            apiKey: String?,
        ): DiscoverySiteConfig {
            val id = config.id.ifBlank { UUID.randomUUID().toString() }
            val secretKeyId = config.secretKeyId.ifBlank { "discovery_site_$id" }
            val shouldBeActive = config.isActive || sites.value.isEmpty()
            val saved = config.copy(id = id, secretKeyId = secretKeyId, isActive = shouldBeActive)
            if (!apiKey.isNullOrBlank()) {
                secretStore.saveSiteApiKey(secretKeyId, apiKey)
            }
            val updated = sites.value
                .filterNot { it.id == id }
                .map { if (shouldBeActive) it.copy(isActive = false) else it } + saved
            sites.value = updated
            return saved
        }

        override suspend fun setActiveSite(id: String) {
            sites.value = sites.value.map { it.copy(isActive = it.id == id) }
        }

        override suspend fun deleteSite(id: String) {
            val existing = sites.value.firstOrNull { it.id == id }
            sites.value = sites.value.filterNot { it.id == id }
            if (existing != null) {
                secretStore.deleteSiteApiKey(existing.secretKeyId)
            }
        }
    }

    private class FakeWorkflowTemplateRepository : WorkflowTemplateRepository {
        private val templates = MutableStateFlow<List<WorkflowTemplate>>(emptyList())

        override fun observeTemplates(): Flow<List<WorkflowTemplate>> = templates

        override suspend fun getTemplateById(id: String): WorkflowTemplate? =
            templates.value.firstOrNull { it.id == id }

        override suspend fun saveTemplate(template: WorkflowTemplate): WorkflowTemplate {
            val id = template.id.ifBlank { UUID.randomUUID().toString() }
            val saved = template.copy(id = id)
            templates.value = templates.value.filterNot { it.id == id } + saved
            return saved
        }

        override suspend fun deleteTemplate(id: String) {
            templates.value = templates.value.filterNot { it.id == id }
        }
    }
}
