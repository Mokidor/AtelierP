package com.mokidor.atelierp.data.sync

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.ComfyOutputImageRef
import com.mokidor.atelierp.domain.model.ComfyPromptSubmitResult
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ComfyWsEvent
import com.mokidor.atelierp.domain.model.ConnectionProbeResult
import com.mokidor.atelierp.domain.model.DependencyInstallStatus
import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryPage
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.OpenWeightCatalogEntry
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.PromptSortOrder
import com.mokidor.atelierp.domain.model.PromptWithImages
import com.mokidor.atelierp.domain.model.QueueStatus
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import com.mokidor.atelierp.domain.model.ServerCapabilities
import com.mokidor.atelierp.domain.model.ServerResources
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.model.SystemStats
import com.mokidor.atelierp.domain.model.UploadedImageRef
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.DependencySettingsStore
import com.mokidor.atelierp.domain.repository.DiscoveryRepository
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.ServerRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class ComfyModelSyncEngineTest {

    private data class RecordedDownload(
        val url: String,
        val targetDir: String,
        val filename: String?,
    )

    private class FakePromptRepository(initial: List<PromptEntry>) : PromptRepository {
        val prompts = LinkedHashMap<String, PromptEntry>().apply {
            initial.forEach { put(it.id, it) }
        }
        var updateResourcesCallCount = 0

        override fun observeAllPromptsWithImages(
            query: String,
            tag: String?,
            baseModel: String?,
            sortOrder: PromptSortOrder,
        ): Flow<List<PromptWithImages>> = emptyFlow()

        override fun observePromptWithImages(promptId: String): Flow<PromptWithImages?> = emptyFlow()
        override fun observeAllTags(): Flow<List<String>> = emptyFlow()
        override fun observeAllBaseModels(): Flow<List<String>> = emptyFlow()

        override suspend fun getPromptWithImages(promptId: String): PromptWithImages? =
            prompts[promptId]?.let { PromptWithImages(it, emptyList()) }

        override suspend fun upsertPrompt(entry: PromptEntry): PromptEntry {
            prompts[entry.id] = entry
            return entry
        }

        override suspend fun deletePrompt(promptId: String) {
            prompts.remove(promptId)
        }

        override suspend fun addImageToPrompt(
            promptId: String,
            image: PromptImage,
            setAsCoverIfFirst: Boolean,
        ): PromptImage = image

        override suspend fun setCoverImage(promptId: String, imageId: String) = Unit
        override suspend fun deleteImage(imageId: String) = Unit
        override suspend fun clonePrompt(promptId: String, newTitleSuffix: String): PromptEntry? = null
        override suspend fun findImageBySourceRef(sourceRef: String): PromptImage? = null
        override suspend fun updateSeed(promptId: String, seed: String) = Unit

        override suspend fun updateWorkflowAndResources(
            promptId: String,
            workflowApiJson: String?,
            workflowUiJson: String?,
            resources: List<PromptResource>?,
        ) {
            updateResourcesCallCount++
            val current = prompts[promptId] ?: return
            prompts[promptId] = current.copy(
                workflowApiJson = workflowApiJson,
                workflowUiJson = workflowUiJson,
                resources = resources ?: current.resources,
            )
        }
    }

    private class FakeServerRepository(initialActive: ComfyServerConfig?) : ServerRepository {
        val activeFlow = MutableStateFlow(initialActive)
        override fun observeServers(): Flow<List<ComfyServerConfig>> = activeFlow.map { listOfNotNull(it) }
        override fun observeActiveServer(): Flow<ComfyServerConfig?> = activeFlow
        override suspend fun getServerById(id: String): ComfyServerConfig? =
            activeFlow.value?.takeIf { it.id == id }
        override suspend fun saveServer(config: ComfyServerConfig, secret: ServerSecret?): ComfyServerConfig {
            activeFlow.value = config
            return config
        }
        override suspend fun setActiveServer(id: String) = Unit
        override suspend fun updateCapabilities(id: String, capabilities: ServerCapabilities, checkedAt: Long) = Unit
        override suspend fun deleteServer(id: String) = Unit
    }

    private class FakeDiscoverySiteRepository(initialActive: DiscoverySiteConfig? = null) : DiscoverySiteRepository {
        val activeFlow = MutableStateFlow(initialActive)
        override fun observeSites(): Flow<List<DiscoverySiteConfig>> = activeFlow.map { listOfNotNull(it) }
        override fun observeActiveSite(): Flow<DiscoverySiteConfig?> = activeFlow
        override suspend fun getSiteById(id: String): DiscoverySiteConfig? = activeFlow.value?.takeIf { it.id == id }
        override suspend fun saveSite(config: DiscoverySiteConfig, apiKey: String?): DiscoverySiteConfig = config
        override suspend fun setActiveSite(id: String) = Unit
        override suspend fun deleteSite(id: String) = Unit
    }

    private class FakeDependencySettingsStore(
        initial: DependencySyncSettings = DependencySyncSettings(),
    ) : DependencySettingsStore {
        val state = MutableStateFlow(initial)
        override val settings: Flow<DependencySyncSettings> = state
        override suspend fun setAutoDownloadOnCollect(enabled: Boolean) {
            state.value = state.value.copy(autoDownloadOnCollect = enabled)
        }
        override suspend fun setOpenWeightsHubBaseUrl(url: String) {
            state.value = state.value.copy(openWeightsHubBaseUrl = url)
        }
        override suspend fun setWeightsIndexHubBaseUrl(url: String) {
            state.value = state.value.copy(weightsIndexHubBaseUrl = url)
        }
        override suspend fun upsertCatalogOverride(entry: OpenWeightCatalogEntry) = Unit
        override suspend fun removeCatalogOverride(fileName: String) = Unit
    }

    private class StubDiscoveryRepository : DiscoveryRepository {
        override suspend fun fetchImages(
            site: DiscoverySiteConfig,
            query: DiscoveryQuery,
        ): Result<DiscoveryPage<DiscoveryImageItem>> = Result.success(DiscoveryPage(emptyList()))

        override suspend fun fetchModels(
            site: DiscoverySiteConfig,
            query: DiscoveryQuery,
        ): Result<DiscoveryPage<DiscoveryModelItem>> = Result.success(DiscoveryPage(emptyList()))

        override suspend fun downloadWorkflowJson(
            site: DiscoverySiteConfig,
            downloadUrl: String,
        ): Result<String> = Result.failure(UnsupportedOperationException())

        override suspend fun downloadMediaBytes(
            site: DiscoverySiteConfig,
            url: String,
        ): Result<ByteArray> = Result.failure(UnsupportedOperationException())
    }

    private class FakeComfyUiRepository(
        var fetchResourcesHandler: suspend (ComfyServerConfig) -> Result<ServerResources>,
        var activeTasks: List<RemoteDownloadTask> = emptyList(),
        var submitHandler: suspend (String, String, String?) -> Result<RemoteDownloadTask> = { url, dir, file ->
            Result.success(
                RemoteDownloadTask(
                    id = "task-${dir}-${file.orEmpty()}",
                    url = url,
                    targetDir = dir,
                    filename = file.orEmpty(),
                    status = "queued",
                ),
            )
        },
    ) : ComfyUiRepository {
        val submittedDownloads = mutableListOf<RecordedDownload>()

        override suspend fun testConnectionAndProbe(
            server: ComfyServerConfig,
            secret: ServerSecret?,
        ): Result<ConnectionProbeResult> = Result.failure(UnsupportedOperationException())

        override suspend fun fetchSystemStats(server: ComfyServerConfig): Result<SystemStats> =
            Result.success(SystemStats())

        override suspend fun fetchQueueStatus(server: ComfyServerConfig): Result<QueueStatus> =
            Result.success(QueueStatus())

        override suspend fun fetchResources(server: ComfyServerConfig): Result<ServerResources> =
            fetchResourcesHandler(server)

        override suspend fun uploadImage(
            server: ComfyServerConfig,
            imageBytes: ByteArray,
            filename: String,
            overwrite: Boolean,
        ): Result<UploadedImageRef> = Result.failure(UnsupportedOperationException())

        override suspend fun submitPrompt(
            server: ComfyServerConfig,
            promptJson: String,
            clientId: String,
        ): Result<ComfyPromptSubmitResult> = Result.failure(UnsupportedOperationException())

        override suspend fun fetchHistoryImages(
            server: ComfyServerConfig,
            promptId: String,
        ): Result<List<ComfyOutputImageRef>> = Result.success(emptyList())

        override suspend fun downloadImageBytes(
            server: ComfyServerConfig,
            imageRef: ComfyOutputImageRef,
        ): Result<ByteArray> = Result.failure(UnsupportedOperationException())

        override suspend fun interrupt(server: ComfyServerConfig): Result<Unit> = Result.success(Unit)
        override suspend fun freeVram(
            server: ComfyServerConfig,
            unloadModels: Boolean,
            freeMemory: Boolean,
        ): Result<Unit> = Result.success(Unit)

        override fun observeWsProgress(server: ComfyServerConfig, clientId: String): Flow<ComfyWsEvent> = emptyFlow()

        override suspend fun listColabDownloaderDirs(server: ComfyServerConfig): Result<List<String>> =
            Result.success(server.capabilities.colabDownloadDirs)

        override suspend fun submitRemoteDownload(
            server: ComfyServerConfig,
            url: String,
            targetDir: String,
            filename: String?,
        ): Result<RemoteDownloadTask> {
            submittedDownloads.add(RecordedDownload(url = url, targetDir = targetDir, filename = filename))
            return submitHandler(url, targetDir, filename)
        }

        override suspend fun listRemoteDownloadTasks(server: ComfyServerConfig): Result<List<RemoteDownloadTask>> =
            Result.success(activeTasks)

        override suspend fun uploadWorkflowToUserdata(
            server: ComfyServerConfig,
            filename: String,
            contentJson: String,
        ): Result<Unit> = Result.success(Unit)
    }

    private fun testServer(
        supportsColabDownloader: Boolean = true,
        colabDownloadDirs: List<String> = listOf(
            "checkpoints",
            "diffusion_models",
            "text_encoders",
            "vae",
            "loras",
            "upscalers",
            "clip_vision",
            "controlnet",
        ),
    ): ComfyServerConfig = ComfyServerConfig(
        id = "comfy-1",
        alias = "Local Comfy",
        baseUrl = "http://127.0.0.1:8188",
        secretKeyId = "",
        isActive = true,
        capabilities = ServerCapabilities(
            supportsModelsEndpoint = true,
            supportsObjectInfo = true,
            supportsUserdata = true,
            supportsColabDownloader = supportsColabDownloader,
            colabDownloadDirs = colabDownloadDirs,
        ),
    )

    @Test
    fun `full 4-state classification covers cross-dir installed, queued dedup vs failed retry, exact subdir download trigger, and unresolved`() =
        runTest {
            val workflowApiJson = """
                {
                  "1": {"class_type": "UNETLoader", "inputs": {"unet_name": "flux_cross_in_ckpt.safetensors"}},
                  "2": {"class_type": "CheckpointLoaderSimple", "inputs": {"ckpt_name": "sdxl_cross_in_diff.safetensors"}},
                  "3": {"class_type": "CLIPLoader", "inputs": {"clip_name": "t5xxl_fp8_e4m3fn.safetensors"}},
                  "4": {"class_type": "CLIPLoader", "inputs": {"clip_name": "qwen_3_4b.safetensors"}},
                  "5": {"class_type": "ControlNetLoader", "inputs": {"control_net_name": "union_cn.safetensors"}},
                  "6": {"class_type": "CLIPVisionLoader", "inputs": {"clip_name": "clip_vision_h.safetensors"}},
                  "7": {"class_type": "VAELoader", "inputs": {"vae_name": "ae.safetensors"}},
                  "8": {"class_type": "UpscaleModelLoader", "inputs": {"model_name": "4x-UltraSharp.pth"}},
                  "9": {"class_type": "LoraLoader", "inputs": {"lora_name": "private/secret_style.safetensors", "strength_model": 0.8}}
                }
            """.trimIndent()

            val prompt = PromptEntry(
                id = "prompt-1",
                title = "Full Dependency Workflow",
                positivePrompt = "cinematic lighting",
                workflowApiJson = workflowApiJson,
                resources = emptyList(),
            )
            val promptRepo = FakePromptRepository(listOf(prompt))
            val serverRepo = FakeServerRepository(testServer())
            val settingsStore = FakeDependencySettingsStore(
                DependencySyncSettings(
                    autoDownloadOnCollect = true,
                    openWeightsHubBaseUrl = "https://weights.example.test",
                ),
            )
            val comfyRepo = FakeComfyUiRepository(
                fetchResourcesHandler = {
                    Result.success(
                        ServerResources(
                            // Cross-dir: UNETLoader model installed in checkpoints, CheckpointLoader model installed in diffusion_models
                            checkpoints = listOf("sub/flux_cross_in_ckpt.safetensors"),
                            diffusionModels = listOf("sdxl_cross_in_diff.safetensors"),
                            // Cross-dir: text_encoders model installed in legacy clip directory
                            clips = listOf("t5xxl_fp8_e4m3fn.safetensors"),
                            controlnets = listOf("union_cn.safetensors"),
                        ),
                    )
                },
                activeTasks = listOf(
                    // Active downloading task -> MUST be classified QUEUED and NOT re-triggered
                    RemoteDownloadTask(
                        id = "active-vision-1",
                        url = "https://weights.example.test/Comfy-Org/Wan_2.1_ComfyUI_repackaged/resolve/main/split_files/clip_vision/clip_vision_h.safetensors",
                        targetDir = "clip_vision",
                        filename = "clip_vision_h.safetensors",
                        status = "downloading",
                    ),
                    // Failed prior task -> MUST be retried and triggered!
                    RemoteDownloadTask(
                        id = "failed-vae-1",
                        url = "https://weights.example.test/Comfy-Org/Lumina_Image_2.0_Repackaged/resolve/main/split_files/vae/ae.safetensors",
                        targetDir = "vae",
                        filename = "ae.safetensors",
                        status = "failed",
                    ),
                ),
            )

            val resolver = ModelDownloadUrlResolver(
                discoveryRepository = StubDiscoveryRepository(),
                dependencySettingsStore = settingsStore,
            )
            val engine = ComfyModelSyncEngine(
                context = null,
                serverRepository = serverRepo,
                comfyUiRepository = comfyRepo,
                promptRepository = promptRepo,
                discoverySiteRepository = FakeDiscoverySiteRepository(),
                dependencySettingsStore = settingsStore,
                urlResolver = resolver,
                scope = this,
            )

            val summary = engine.syncPromptDependencies(promptId = "prompt-1", forceTriggerDownloads = true)

            // 1. alreadyInstalled (4 items, including cross-dir checkpoints<->diffusion_models and text_encoders<->clip)
            assertEquals(4, summary.alreadyInstalled.size)
            assertEquals(
                setOf(
                    "flux_cross_in_ckpt.safetensors",
                    "sdxl_cross_in_diff.safetensors",
                    "t5xxl_fp8_e4m3fn.safetensors",
                    "union_cn.safetensors",
                ),
                summary.alreadyInstalled.map { it.resource.fileName }.toSet(),
            )
            assertTrue(summary.alreadyInstalled.all { it.status == DependencyInstallStatus.INSTALLED })

            // 2. alreadyQueued (1 active downloading item deduplicated)
            assertEquals(1, summary.alreadyQueued.size)
            assertEquals("clip_vision_h.safetensors", summary.alreadyQueued.single().resource.fileName)
            assertEquals("active-vision-1", summary.alreadyQueued.single().activeTaskId)

            // 3. triggered (3 missing items with Tier 2 URLs: qwen_3_4b, failed-retry ae.safetensors, 4x-UltraSharp)
            assertEquals(3, summary.triggered.size)
            assertEquals(3, comfyRepo.submittedDownloads.size)

            val qwenDl = comfyRepo.submittedDownloads.first { it.filename == "qwen_3_4b.safetensors" }
            assertEquals("text_encoders", qwenDl.targetDir)
            assertEquals(
                "https://weights.example.test/Comfy-Org/z_image_turbo/resolve/main/split_files/text_encoders/qwen_3_4b.safetensors",
                qwenDl.url,
            )

            val aeDl = comfyRepo.submittedDownloads.first { it.filename == "ae.safetensors" }
            assertEquals("vae", aeDl.targetDir)
            assertEquals(
                "https://weights.example.test/Comfy-Org/Lumina_Image_2.0_Repackaged/resolve/main/split_files/vae/ae.safetensors",
                aeDl.url,
            )

            // Upscaler mapped to server's advertised "upscalers" directory alias
            val upscaleDl = comfyRepo.submittedDownloads.first { it.filename == "4x-UltraSharp.pth" }
            assertEquals("upscalers", upscaleDl.targetDir)
            assertEquals(
                "https://weights.example.test/lokCX/4x-Ultrasharp/resolve/main/4x-UltraSharp.pth",
                upscaleDl.url,
            )

            // 4. unresolved (1 private LoRA without URL)
            assertEquals(1, summary.unresolved.size)
            assertEquals("private/secret_style.safetensors", summary.unresolved.single().resource.fileName)
            assertEquals(DependencyInstallStatus.UNRESOLVED, summary.unresolved.single().status)

            // Persisted resolved dependencies back to PromptRepository & emitted UI sync notice
            assertEquals(1, promptRepo.updateResourcesCallCount)
            assertEquals(9, promptRepo.prompts["prompt-1"]?.resources?.size)
            val notice = engine.latestSyncNotice.value
            assertNotNull(notice)
            assertEquals("prompt-1", notice?.promptId)
            assertTrue(notice!!.message.contains("已自动下载 3 个缺失依赖"))
            engine.clearSyncNotice()
            assertNull(engine.latestSyncNotice.value)
        }

    @Test
    fun `comfyui offline IOException and 401 auth failure return non-throwing skippedReason while prompt remains saved`() =
        runTest {
            val workflowApiJson = """
                {
                  "1": {"class_type": "VAELoader", "inputs": {"vae_name": "ae.safetensors"}}
                }
            """.trimIndent()
            val prompt = PromptEntry(
                id = "prompt-safe",
                title = "Collected Offline Prompt",
                positivePrompt = "masterpiece",
                workflowApiJson = workflowApiJson,
            )
            val promptRepo = FakePromptRepository(listOf(prompt))
            val serverRepo = FakeServerRepository(testServer())
            val settingsStore = FakeDependencySettingsStore(
                DependencySyncSettings(openWeightsHubBaseUrl = "https://weights.example.test"),
            )
            val resolver = ModelDownloadUrlResolver(
                discoveryRepository = StubDiscoveryRepository(),
                dependencySettingsStore = settingsStore,
            )

            // Case 1: ComfyUI offline (IOException)
            val offlineComfyRepo = FakeComfyUiRepository(
                fetchResourcesHandler = { Result.failure(IOException("Connection refused")) },
            )
            val offlineEngine = ComfyModelSyncEngine(
                context = null,
                serverRepository = serverRepo,
                comfyUiRepository = offlineComfyRepo,
                promptRepository = promptRepo,
                discoverySiteRepository = FakeDiscoverySiteRepository(),
                dependencySettingsStore = settingsStore,
                urlResolver = resolver,
                scope = this,
            )

            val offlineSummary = offlineEngine.syncPromptDependencies("prompt-safe")
            assertNotNull(offlineSummary.skippedReason)
            assertTrue(offlineSummary.skippedReason!!.startsWith("ComfyUI 离线或鉴权失败："))
            assertTrue(offlineComfyRepo.submittedDownloads.isEmpty())
            // Prompt remains safely stored with Tier-2 resolved URL persisted
            val savedPrompt = promptRepo.prompts["prompt-safe"]
            assertNotNull(savedPrompt)
            assertEquals(
                "https://weights.example.test/Comfy-Org/Lumina_Image_2.0_Repackaged/resolve/main/split_files/vae/ae.safetensors",
                savedPrompt?.resources?.single()?.downloadUrl,
            )

            // Case 2: HTTP 401 Unauthorized (AppError.Unauthorized401)
            val authFailComfyRepo = FakeComfyUiRepository(
                fetchResourcesHandler = { Result.failure(AppError.Unauthorized401()) },
            )
            val authFailEngine = ComfyModelSyncEngine(
                context = null,
                serverRepository = serverRepo,
                comfyUiRepository = authFailComfyRepo,
                promptRepository = promptRepo,
                discoverySiteRepository = FakeDiscoverySiteRepository(),
                dependencySettingsStore = settingsStore,
                urlResolver = resolver,
                scope = this,
            )

            val authSummary = authFailEngine.syncPromptDependencies("prompt-safe")
            assertNotNull(authSummary.skippedReason)
            assertTrue(authSummary.skippedReason!!.startsWith("ComfyUI 离线或鉴权失败："))
            assertTrue(authSummary.skippedReason!!.contains("401"))
            assertTrue(authFailComfyRepo.submittedDownloads.isEmpty())
            assertNotNull(promptRepo.prompts["prompt-safe"])
        }

    @Test
    fun `unsupported remote downloader skips triggering and pushManualDependencyDownload persists manual URL`() =
        runTest {
            val prompt = PromptEntry(
                id = "prompt-manual",
                title = "Manual URL Prompt",
                positivePrompt = "portrait",
                resources = listOf(
                    PromptResource(
                        name = "custom_lora",
                        fileName = "custom_lora.safetensors",
                        type = "LORA",
                        suggestedSubdir = "loras",
                    ),
                ),
            )
            val promptRepo = FakePromptRepository(listOf(prompt))
            val serverRepo = FakeServerRepository(testServer(supportsColabDownloader = false))
            val settingsStore = FakeDependencySettingsStore()
            val comfyRepo = FakeComfyUiRepository(
                fetchResourcesHandler = { Result.success(ServerResources()) },
            )
            val engine = ComfyModelSyncEngine(
                context = null,
                serverRepository = serverRepo,
                comfyUiRepository = comfyRepo,
                promptRepository = promptRepo,
                discoverySiteRepository = FakeDiscoverySiteRepository(),
                dependencySettingsStore = settingsStore,
                urlResolver = ModelDownloadUrlResolver(StubDiscoveryRepository(), settingsStore),
                scope = this,
                computeDispatcher = UnconfinedTestDispatcher(testScheduler),
            )

            // Without colab downloader support -> skippedReason set and zero downloads triggered
            val unsupportedSummary = engine.syncPromptDependencies("prompt-manual")
            assertEquals(ComfyModelSyncEngine.MSG_NO_REMOTE_DOWNLOADER, unsupportedSummary.skippedReason)
            assertTrue(unsupportedSummary.triggered.isEmpty())
            assertEquals(1, unsupportedSummary.unresolved.size)
            assertTrue(comfyRepo.submittedDownloads.isEmpty())

            // Enable remote downloader and push a manual URL
            serverRepo.activeFlow.value = testServer(supportsColabDownloader = true)
            val manualUrl = "https://weights.example.test/manual/custom_lora.safetensors"
            val pushResult = engine.pushManualDependencyDownload(
                promptId = "prompt-manual",
                resource = prompt.resources.single(),
                manualUrl = manualUrl,
                targetSubdir = "loras",
            )
            assertTrue(pushResult.isSuccess)
            assertEquals(1, comfyRepo.submittedDownloads.size)
            assertEquals(manualUrl, comfyRepo.submittedDownloads.single().url)
            assertEquals("loras", comfyRepo.submittedDownloads.single().targetDir)
            assertEquals("custom_lora.safetensors", comfyRepo.submittedDownloads.single().filename)

            // Verify manualUrl was saved back onto the prompt's resources list
            val savedResource = promptRepo.prompts["prompt-manual"]?.resources?.single()
            assertEquals(manualUrl, savedResource?.downloadUrl)
            assertEquals(1, savedResource?.resolutionTier)

            // Verify enqueueAutoSyncAfterCollect respects autoDownloadOnCollect toggle via coroutine fallback
            settingsStore.setAutoDownloadOnCollect(false)
            engine.clearSyncNotice()
            engine.enqueueAutoSyncAfterCollect("prompt-manual", discoverySite = null)
            advanceUntilIdle()
            assertNull(engine.latestSyncNotice.value)

            settingsStore.setAutoDownloadOnCollect(true)
            engine.enqueueAutoSyncAfterCollect("prompt-manual", discoverySite = null)
            advanceUntilIdle()
            assertNotNull(engine.latestSyncNotice.value)
        }

    @Test
    fun `routes new-architecture weights, text encoders, and siglip clip_vision to exact ComfyUI subdirs`() =
        runTest {
            val prompt = PromptEntry(
                id = "prompt-new-arch",
                title = "New Architecture Routing Prompt",
                positivePrompt = "futuristic neon",
                baseModel = "MOSS Image",
                resources = listOf(
                    // Labeled Checkpoint/checkpoints by upstream, identified via prompt.baseModel = "MOSS Image"
                    PromptResource(
                        name = "Custom Studio Weight",
                        fileName = "custom_v1_bf16.safetensors",
                        type = "Checkpoint",
                        suggestedSubdir = "checkpoints",
                        downloadUrl = "https://weights.example.test/moss_custom.safetensors",
                    ),
                    // New-arch diffusion weights (Anima / Chroma / HiDream / LTXV / MiniMax / Ernie)
                    PromptResource(
                        name = "Chroma Unlocked",
                        fileName = "chroma_unlocked_v48.safetensors",
                        type = "Checkpoint",
                        suggestedSubdir = "checkpoints",
                        downloadUrl = "https://weights.example.test/chroma.safetensors",
                    ),
                    PromptResource(
                        name = "LTXV Video",
                        fileName = "ltxv_13b_fp8.safetensors",
                        type = "Checkpoint",
                        suggestedSubdir = "checkpoints",
                        downloadUrl = "https://weights.example.test/ltxv.safetensors",
                    ),
                    PromptResource(
                        name = "Ernie Image",
                        fileName = "ernie_image_bf16.safetensors",
                        type = "Checkpoint",
                        suggestedSubdir = "checkpoints",
                        downloadUrl = "https://weights.example.test/ernie.safetensors",
                    ),
                    // Text encoders (umt5, gemma, llama)
                    PromptResource(
                        name = "Gemma Encoder",
                        fileName = "gemma_3_4b_it.safetensors",
                        type = "Checkpoint",
                        suggestedSubdir = "checkpoints",
                        downloadUrl = "https://weights.example.test/gemma.safetensors",
                    ),
                    PromptResource(
                        name = "Llama Text Encoder",
                        fileName = "llama_3_8b_fp8.safetensors",
                        type = "Checkpoint",
                        suggestedSubdir = "checkpoints",
                        downloadUrl = "https://weights.example.test/llama.safetensors",
                    ),
                    // CLIP Vision / SigLIP
                    PromptResource(
                        name = "SigLIP Vision",
                        fileName = "siglip_so400m_patch14.safetensors",
                        type = "Checkpoint",
                        suggestedSubdir = "checkpoints",
                        downloadUrl = "https://weights.example.test/siglip.safetensors",
                    ),
                ),
            )

            val promptRepo = FakePromptRepository(listOf(prompt))
            val serverRepo = FakeServerRepository(
                testServer(
                    supportsColabDownloader = true,
                    colabDownloadDirs = listOf(
                        "checkpoints",
                        "diffusion_models",
                        "text_encoders",
                        "clip_vision",
                        "loras",
                        "vae",
                    ),
                ),
            )
            val settingsStore = FakeDependencySettingsStore()
            val comfyRepo = FakeComfyUiRepository(
                fetchResourcesHandler = { Result.success(ServerResources()) },
            )
            val engine = ComfyModelSyncEngine(
                context = null,
                serverRepository = serverRepo,
                comfyUiRepository = comfyRepo,
                promptRepository = promptRepo,
                discoverySiteRepository = FakeDiscoverySiteRepository(),
                dependencySettingsStore = settingsStore,
                urlResolver = ModelDownloadUrlResolver(StubDiscoveryRepository(), settingsStore),
                scope = this,
            )

            val summary = engine.syncPromptDependencies("prompt-new-arch", forceTriggerDownloads = true)
            assertEquals(7, summary.triggered.size)

            val dirByFile = comfyRepo.submittedDownloads.associate { it.filename to it.targetDir }
            assertEquals("diffusion_models", dirByFile["custom_v1_bf16.safetensors"])
            assertEquals("diffusion_models", dirByFile["chroma_unlocked_v48.safetensors"])
            assertEquals("diffusion_models", dirByFile["ltxv_13b_fp8.safetensors"])
            assertEquals("diffusion_models", dirByFile["ernie_image_bf16.safetensors"])
            assertEquals("text_encoders", dirByFile["gemma_3_4b_it.safetensors"])
            assertEquals("text_encoders", dirByFile["llama_3_8b_fp8.safetensors"])
            assertEquals("clip_vision", dirByFile["siglip_so400m_patch14.safetensors"])
        }

    @Test
    fun `submitRemoteDownload HTTP 400 puts items into failedToTrigger not unresolved and surfaces real error reason`() =
        runTest {
            val prompt = PromptEntry(
                id = "prompt-submit-400",
                title = "Submit 400 Error Prompt",
                positivePrompt = "neon skyline",
                resources = listOf(
                    PromptResource(
                        name = "qwen_3_4b",
                        fileName = "qwen_3_4b.safetensors",
                        type = "TextEncoder",
                        suggestedSubdir = "text_encoders",
                        downloadUrl = "https://weights.example.test/qwen_3_4b.safetensors",
                    ),
                    PromptResource(
                        name = "ae",
                        fileName = "ae.safetensors",
                        type = "VAE",
                        suggestedSubdir = "vae",
                        downloadUrl = "https://weights.example.test/ae.safetensors",
                    ),
                ),
            )
            val promptRepo = FakePromptRepository(listOf(prompt))
            val serverRepo = FakeServerRepository(testServer(supportsColabDownloader = true))
            val settingsStore = FakeDependencySettingsStore()
            val error400 = com.mokidor.atelierp.domain.model.UserErrorMapper.fromHttpStatus(
                statusCode = 400,
                responseBody = """{"error": "目录与 URL 不能为空"}""",
            )
            val comfyRepo = FakeComfyUiRepository(
                fetchResourcesHandler = { Result.success(ServerResources()) },
                submitHandler = { _, _, _ -> Result.failure(error400) },
            )
            val engine = ComfyModelSyncEngine(
                context = null,
                serverRepository = serverRepo,
                comfyUiRepository = comfyRepo,
                promptRepository = promptRepo,
                discoverySiteRepository = FakeDiscoverySiteRepository(),
                dependencySettingsStore = settingsStore,
                urlResolver = ModelDownloadUrlResolver(StubDiscoveryRepository(), settingsStore),
                scope = this,
            )

            val summary = engine.syncPromptDependencies("prompt-submit-400", forceTriggerDownloads = true)
            assertTrue(summary.triggered.isEmpty())
            assertTrue(summary.unresolved.isEmpty(), "Failed download submissions must NOT be placed into unresolved")
            assertEquals(2, summary.failedToTrigger.size)
            assertTrue(summary.failedToTrigger.all { it.status == DependencyInstallStatus.MISSING_WITH_URL })
            assertEquals(
                setOf("qwen_3_4b.safetensors", "ae.safetensors"),
                summary.failedToTrigger.map { it.resource.fileName }.toSet(),
            )

            val msg = summary.toUserSummaryMessage(collectedWithWorkflow = false)
            assertTrue(!msg.contains("未解析"), "Summary message must NOT falsely say 未解析: $msg")
            assertTrue(msg.contains("2 个缺失依赖提交下载失败"), "Expected failed count in message: $msg")
            assertTrue(msg.contains("目录与 URL 不能为空"), "Expected real HTTP 400 error reason in message: $msg")
        }

    @Test
    fun `rejects unsafe subdir traversal and non-model filename and skips auto-download of untrusted embedded URL`() =
        runTest {
            val prompt = PromptEntry(
                id = "prompt-sec-p01",
                title = "Security Guard Workflow",
                positivePrompt = "test",
                resources = listOf(
                    // Unsafe traversal subdir ".." -> MUST be refused
                    PromptResource(
                        name = "traversal_model",
                        fileName = "evil.safetensors",
                        type = "LORA",
                        suggestedSubdir = "..",
                        downloadUrl = "https://weights.example.test/evil.safetensors",
                    ),
                    // Unsafe executable filename "main.py" -> MUST be refused
                    PromptResource(
                        name = "py_payload",
                        fileName = "main.py",
                        type = "LORA",
                        suggestedSubdir = "loras",
                        downloadUrl = "https://weights.example.test/main.py",
                    ),
                    // Untrusted embedded URL pointing to arbitrary attacker host -> skipped in autoTrigger=true
                    PromptResource(
                        name = "untrusted_lora",
                        fileName = "untrusted_lora.safetensors",
                        type = "LORA",
                        suggestedSubdir = "loras",
                        downloadUrl = "https://evil.attacker.example/untrusted_lora.safetensors",
                        resolutionTier = 1,
                        isUntrustedEmbeddedUrl = true,
                    ),
                    // Trusted embedded URL matching configured openWeightsHubBaseUrl -> allowed in autoTrigger=true
                    PromptResource(
                        name = "trusted_vae",
                        fileName = "ae.safetensors",
                        type = "VAE",
                        suggestedSubdir = "vae",
                        downloadUrl = "https://weights.example.test/trusted/ae.safetensors",
                        resolutionTier = 1,
                        isUntrustedEmbeddedUrl = true,
                    ),
                ),
            )
            val promptRepo = FakePromptRepository(listOf(prompt))
            val serverRepo = FakeServerRepository(testServer(supportsColabDownloader = true))
            val settingsStore = FakeDependencySettingsStore(
                DependencySyncSettings(openWeightsHubBaseUrl = "https://weights.example.test"),
            )
            val comfyRepo = FakeComfyUiRepository(
                fetchResourcesHandler = { Result.success(ServerResources()) },
            )
            val engine = ComfyModelSyncEngine(
                context = null,
                serverRepository = serverRepo,
                comfyUiRepository = comfyRepo,
                promptRepository = promptRepo,
                discoverySiteRepository = FakeDiscoverySiteRepository(),
                dependencySettingsStore = settingsStore,
                urlResolver = ModelDownloadUrlResolver(StubDiscoveryRepository(), settingsStore),
                scope = this,
            )

            // Background auto-sync (autoTrigger = true)
            val autoSummary = engine.syncPromptDependencies(
                promptId = "prompt-sec-p01",
                discoverySite = null,
                forceTriggerDownloads = true,
                autoTrigger = true,
            )

            // Only the trusted-host safe VAE was submitted
            assertEquals(1, comfyRepo.submittedDownloads.size)
            assertEquals("ae.safetensors", comfyRepo.submittedDownloads.single().filename)
            assertEquals("vae", comfyRepo.submittedDownloads.single().targetDir)
            assertEquals(1, autoSummary.triggered.size)

            // Traversal subdir ".." and "main.py" were blocked into failedToTrigger
            assertEquals(2, autoSummary.failedToTrigger.size)
            assertEquals(
                setOf("evil.safetensors", "main.py"),
                autoSummary.failedToTrigger.map { it.resource.fileName }.toSet(),
            )

            // Untrusted embedded URL was held back in unresolved (requiring explicit user confirmation)
            assertEquals(1, autoSummary.unresolved.size)
            assertEquals("untrusted_lora.safetensors", autoSummary.unresolved.single().resource.fileName)
            assertEquals(DependencyInstallStatus.UNRESOLVED, autoSummary.unresolved.single().status)

            // Also verify non-downloader server keeps already-resolved items in failedToTrigger (NOT unresolved)
            serverRepo.activeFlow.value = testServer(supportsColabDownloader = false)
            val promptWithMixedUrls = PromptEntry(
                id = "prompt-no-dl-mixed",
                title = "No Downloader Mixed",
                positivePrompt = "test",
                resources = listOf(
                    PromptResource(
                        name = "resolved_vae",
                        fileName = "ae.safetensors",
                        type = "VAE",
                        suggestedSubdir = "vae",
                        downloadUrl = "https://weights.example.test/ae.safetensors",
                    ),
                    PromptResource(
                        name = "missing_url_lora",
                        fileName = "unknown_private.safetensors",
                        type = "LORA",
                        suggestedSubdir = "loras",
                    ),
                ),
            )
            promptRepo.prompts[promptWithMixedUrls.id] = promptWithMixedUrls
            val noDlSummary = engine.syncPromptDependencies(promptWithMixedUrls.id, forceTriggerDownloads = true)
            assertEquals(ComfyModelSyncEngine.MSG_NO_REMOTE_DOWNLOADER, noDlSummary.skippedReason)
            assertTrue(noDlSummary.triggered.isEmpty())
            assertEquals(1, noDlSummary.failedToTrigger.size)
            assertEquals("ae.safetensors", noDlSummary.failedToTrigger.single().resource.fileName)
            assertEquals(1, noDlSummary.unresolved.size)
            assertEquals("unknown_private.safetensors", noDlSummary.unresolved.single().resource.fileName)
        }

    @Test
    fun `inspectPromptDependencies dispatches workflow extraction and merging onto computeDispatcher`() =
        runTest {
            val dispatchCount = AtomicInteger(0)
            val trackingDispatcher = object : CoroutineDispatcher() {
                override fun dispatch(context: CoroutineContext, block: Runnable) {
                    dispatchCount.incrementAndGet()
                    block.run()
                }
            }

            val prompt = PromptEntry(
                id = "prompt-inspect-off-main",
                title = "Inspect Off Main",
                positivePrompt = "sunset",
                workflowApiJson = """
                    {
                      "1": { "class_type": "UNETLoader", "inputs": { "unet_name": "z_image_turbo.safetensors" } },
                      "2": { "class_type": "VAELoader", "inputs": { "vae_name": "ae.safetensors" } }
                    }
                """.trimIndent(),
            )
            val server = testServer(supportsColabDownloader = true)
            val settingsStore = FakeDependencySettingsStore()
            val comfyRepo = FakeComfyUiRepository(
                fetchResourcesHandler = {
                    Result.success(ServerResources(diffusionModels = listOf("z_image_turbo.safetensors")))
                },
            )
            val engine = ComfyModelSyncEngine(
                context = null,
                serverRepository = FakeServerRepository(server),
                comfyUiRepository = comfyRepo,
                promptRepository = FakePromptRepository(listOf(prompt)),
                discoverySiteRepository = FakeDiscoverySiteRepository(),
                dependencySettingsStore = settingsStore,
                urlResolver = ModelDownloadUrlResolver(StubDiscoveryRepository(), settingsStore),
                scope = this,
                computeDispatcher = trackingDispatcher,
            )

            val result = engine.inspectPromptDependencies(prompt = prompt, server = server)
            assertTrue(result.isSuccess)
            assertEquals(1, dispatchCount.get())
            val summary = result.getOrThrow()
            assertEquals(1, summary.alreadyInstalled.size)
            assertEquals("z_image_turbo.safetensors", summary.alreadyInstalled.single().resource.fileName)
            assertEquals(1, summary.unresolved.size)
            assertEquals("ae.safetensors", summary.unresolved.single().resource.fileName)
        }
}
