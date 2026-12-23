package com.mokidor.atelierp.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mokidor.atelierp.domain.comfyui.DiscoveryUrlBuilder
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.comfyui.OpenWeightsStandardCatalog
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ConnectionProbeResult
import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.ImportResult
import com.mokidor.atelierp.domain.model.OpenWeightCatalogEntry
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.repository.BackupRepository
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.DependencySettingsStore
import com.mokidor.atelierp.domain.repository.DiscoveryFilterStore
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import com.mokidor.atelierp.domain.repository.SecretStore
import com.mokidor.atelierp.domain.repository.ServerRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

data class SettingsUiState(
    val servers: List<ComfyServerConfig> = emptyList(),
    val discoverySites: List<DiscoverySiteConfig> = emptyList(),
    val hideNsfw: Boolean = true,
    val testingServerId: String? = null,
    val probeResults: Map<String, String> = emptyMap(),
    val probeSuccess: Map<String, Boolean> = emptyMap(),
    val isBackupBusy: Boolean = false,
    val statusMessage: String? = null,
)

class SettingsViewModel(
    private val serverRepository: ServerRepository,
    private val discoverySiteRepository: DiscoverySiteRepository,
    private val secretStore: SecretStore,
    private val comfyUiRepository: ComfyUiRepository,
    private val backupRepository: BackupRepository,
    private val discoveryFilterStore: DiscoveryFilterStore? = null,
    private val dependencySettingsStore: DependencySettingsStore? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _hideNsfw = MutableStateFlow(true)
    val hideNsfw: StateFlow<Boolean> = _hideNsfw.asStateFlow()

    private val _dependencySettings = MutableStateFlow(DependencySyncSettings())
    val dependencySettings: StateFlow<DependencySyncSettings> = _dependencySettings.asStateFlow()

    init {
        viewModelScope.launch {
            serverRepository.observeServers().collect { servers ->
                _uiState.update { it.copy(servers = servers) }
            }
        }
        viewModelScope.launch {
            discoverySiteRepository.observeSites().collect { sites ->
                _uiState.update { it.copy(discoverySites = sites) }
            }
        }
        discoveryFilterStore?.let { store ->
            viewModelScope.launch {
                store.hideNsfw
                    .catch { emit(true) }
                    .collect { enabled ->
                        _hideNsfw.value = enabled
                        _uiState.update { it.copy(hideNsfw = enabled) }
                    }
            }
        }
        dependencySettingsStore?.let { store ->
            viewModelScope.launch {
                store.settings.collect { settings ->
                    _dependencySettings.value = settings
                }
            }
        }
    }

    fun setHideNsfw(enabled: Boolean) {
        _hideNsfw.value = enabled
        _uiState.update { it.copy(hideNsfw = enabled) }
        viewModelScope.launch {
            runCatching { discoveryFilterStore?.setHideNsfw(enabled) }
        }
    }

    fun setAutoDownloadOnCollect(enabled: Boolean) {
        _dependencySettings.update { it.copy(autoDownloadOnCollect = enabled) }
        viewModelScope.launch {
            runCatching { dependencySettingsStore?.setAutoDownloadOnCollect(enabled) }
                .onFailure { err ->
                    postStatusMessage("保存自动下载开关失败：${UserErrorMapper.toUserMessage(err)}")
                }
        }
    }

    fun setOpenWeightsHubBaseUrl(url: String) {
        val normalized = normalizeServerUrl(url)
        if (normalized.isNotEmpty() && !isValidHttpUrl(normalized)) {
            postStatusMessage("开放权重 Hub 地址格式无效，必须以 http:// 或 https:// 开头")
            return
        }
        _dependencySettings.update { it.copy(openWeightsHubBaseUrl = normalized) }
        viewModelScope.launch {
            runCatching { dependencySettingsStore?.setOpenWeightsHubBaseUrl(normalized) }
                .onSuccess {
                    postStatusMessage(
                        if (normalized.isEmpty()) {
                            "已清空开放权重 Hub 地址"
                        } else {
                            "已保存开放权重 Hub 地址"
                        },
                    )
                }
                .onFailure { err ->
                    postStatusMessage("保存开放权重 Hub 地址失败：${UserErrorMapper.toUserMessage(err)}")
                }
        }
    }

    fun setWeightsIndexHubBaseUrl(url: String) {
        val normalized = normalizeServerUrl(url)
        if (normalized.isNotEmpty() && !isValidHttpUrl(normalized)) {
            postStatusMessage("公开权重索引源地址格式无效，必须以 http:// 或 https:// 开头")
            return
        }
        _dependencySettings.update { it.copy(weightsIndexHubBaseUrl = normalized) }
        viewModelScope.launch {
            runCatching { dependencySettingsStore?.setWeightsIndexHubBaseUrl(normalized) }
                .onSuccess {
                    postStatusMessage(
                        if (normalized.isEmpty()) {
                            "已关闭公开权重索引源"
                        } else {
                            "已保存公开权重索引源地址"
                        },
                    )
                }
                .onFailure { err ->
                    postStatusMessage("保存公开权重索引源地址失败：${UserErrorMapper.toUserMessage(err)}")
                }
        }
    }

    fun upsertCatalogOverride(entry: OpenWeightCatalogEntry) {
        val cleanFileName = entry.fileName.trim()
        if (cleanFileName.isEmpty()) {
            postStatusMessage("请输入权重文件名")
            return
        }
        val cleanDirectUrl = entry.directUrl?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRepoPath = entry.repoPath.trim().trimStart('/')
        if (cleanDirectUrl == null && cleanRepoPath.isEmpty()) {
            postStatusMessage("请至少填写直链 URL 或相对仓库路径")
            return
        }
        if (cleanDirectUrl != null && !isValidHttpUrl(cleanDirectUrl)) {
            postStatusMessage("直链 URL 必须以 http:// 或 https:// 开头")
            return
        }
        val normalizedSubdir = ModelDirMapper.normalizeSubdir(entry.suggestedSubdir)
            ?: entry.suggestedSubdir.trim().ifBlank {
                ModelDirMapper.defaultDirForModelType(entry.resourceType)
            }
        val cleanResourceType = entry.resourceType.trim().ifBlank {
            resourceTypeForSubdir(normalizedSubdir)
        }
        val cleaned = OpenWeightCatalogEntry(
            fileName = cleanFileName,
            suggestedSubdir = normalizedSubdir,
            resourceType = cleanResourceType,
            repoPath = cleanRepoPath,
            directUrl = cleanDirectUrl,
        )
        val targetBase = OpenWeightsStandardCatalog.normalizeBasename(cleanFileName)
        _dependencySettings.update { current ->
            val updated = current.customCatalogOverrides
                .filterNot { OpenWeightsStandardCatalog.normalizeBasename(it.fileName) == targetBase } + cleaned
            current.copy(customCatalogOverrides = updated)
        }
        viewModelScope.launch {
            runCatching { dependencySettingsStore?.upsertCatalogOverride(cleaned) }
                .onSuccess {
                    postStatusMessage("已保存自定义权重条目「$cleanFileName」")
                }
                .onFailure { err ->
                    postStatusMessage("保存自定义权重条目失败：${UserErrorMapper.toUserMessage(err)}")
                }
        }
    }

    fun removeCatalogOverride(fileName: String) {
        val targetBase = OpenWeightsStandardCatalog.normalizeBasename(fileName)
        if (targetBase.isEmpty()) return
        _dependencySettings.update { current ->
            current.copy(
                customCatalogOverrides = current.customCatalogOverrides.filterNot {
                    OpenWeightsStandardCatalog.normalizeBasename(it.fileName) == targetBase
                },
            )
        }
        viewModelScope.launch {
            runCatching { dependencySettingsStore?.removeCatalogOverride(fileName) }
                .onSuccess {
                    postStatusMessage("已移除自定义权重覆盖「$fileName」")
                }
                .onFailure { err ->
                    postStatusMessage("移除自定义权重覆盖失败：${UserErrorMapper.toUserMessage(err)}")
                }
        }
    }

    suspend fun loadServerSecret(secretKeyId: String): ServerSecret {
        if (secretKeyId.isBlank()) return ServerSecret()
        return runCatching { secretStore.getServerSecret(secretKeyId) }.getOrNull() ?: ServerSecret()
    }

    suspend fun loadSiteApiKey(secretKeyId: String): String {
        if (secretKeyId.isBlank()) return ""
        return runCatching { secretStore.getSiteApiKey(secretKeyId) }.getOrNull().orEmpty()
    }

    fun saveServer(
        editingServer: ComfyServerConfig?,
        alias: String,
        baseUrl: String,
        authType: AuthType,
        customHeaderName: String,
        token: String,
        username: String,
        password: String,
        headerValue: String,
        onSaved: () -> Unit = {},
    ) {
        val cleanAlias = alias.trim()
        val cleanUrl = normalizeServerUrl(baseUrl)
        val cleanHeaderName = customHeaderName.trim()

        if (cleanAlias.isEmpty()) {
            postStatusMessage("请输入服务器别名")
            return
        }
        if (!isValidHttpUrl(cleanUrl)) {
            postStatusMessage("服务器地址格式无效，必须以 http:// 或 https:// 开头")
            return
        }
        if (authType == AuthType.CUSTOM_HEADER && cleanHeaderName.isEmpty()) {
            postStatusMessage("自定义请求头鉴权必须填写 Header 名称")
            return
        }

        val resolvedSecret = buildSecretForAuth(
            authType = authType,
            token = token,
            username = username,
            password = password,
            headerName = cleanHeaderName,
            headerValue = headerValue,
        )

        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val serverId = editingServer?.id ?: UUID.randomUUID().toString()
                val secretKeyId = editingServer?.secretKeyId?.takeIf { it.isNotBlank() }
                    ?: "server_secret_$serverId"
                val shouldActivate = editingServer?.isActive
                    ?: _uiState.value.servers.none { it.isActive }

                val config = ComfyServerConfig(
                    id = serverId,
                    alias = cleanAlias,
                    baseUrl = cleanUrl,
                    authType = authType,
                    customHeaderName = if (authType == AuthType.CUSTOM_HEADER) cleanHeaderName else "",
                    secretKeyId = secretKeyId,
                    isActive = shouldActivate,
                    capabilities = editingServer?.capabilities
                        ?: com.mokidor.atelierp.domain.model.ServerCapabilities(),
                    lastCheckedAt = if (editingServer?.baseUrl == cleanUrl) editingServer.lastCheckedAt else null,
                    createdAt = editingServer?.createdAt?.takeIf { it > 0L } ?: now,
                    updatedAt = now,
                )

                val saved = serverRepository.saveServer(config, secret = null)
                if (authType == AuthType.NONE || resolvedSecret.isEmpty) {
                    secretStore.deleteServerSecret(saved.secretKeyId)
                } else {
                    secretStore.saveServerSecret(saved.secretKeyId, resolvedSecret)
                }

                if (shouldActivate) {
                    serverRepository.setActiveServer(saved.id)
                }
                saved
            }.onSuccess { saved ->
                postStatusMessage(
                    if (editingServer == null) {
                        "已添加服务器「${saved.alias}」"
                    } else {
                        "已更新服务器「${saved.alias}」"
                    },
                )
                onSaved()
            }.onFailure { err ->
                postStatusMessage("保存服务器失败：${UserErrorMapper.toUserMessage(err)}")
            }
        }
    }

    fun setActiveServer(serverId: String) {
        viewModelScope.launch {
            runCatching { serverRepository.setActiveServer(serverId) }
                .onFailure { err ->
                    postStatusMessage(UserErrorMapper.toUserMessage(err))
                }
        }
    }

    fun deleteServer(server: ComfyServerConfig) {
        viewModelScope.launch {
            runCatching {
                serverRepository.deleteServer(server.id)
                if (server.secretKeyId.isNotBlank()) {
                    secretStore.deleteServerSecret(server.secretKeyId)
                }
            }.onSuccess {
                _uiState.update { state ->
                    state.copy(
                        probeResults = state.probeResults - server.id,
                        probeSuccess = state.probeSuccess - server.id,
                        statusMessage = "已删除服务器「${server.alias}」",
                    )
                }
            }.onFailure { err ->
                postStatusMessage("删除服务器失败：${UserErrorMapper.toUserMessage(err)}")
            }
        }
    }

    fun testServerConnection(server: ComfyServerConfig) {
        if (_uiState.value.testingServerId != null) return
        viewModelScope.launch {
            _uiState.update { it.copy(testingServerId = server.id) }
            comfyUiRepository.testConnectionAndProbe(server)
                .onSuccess { probe ->
                    val now = System.currentTimeMillis()
                    runCatching {
                        serverRepository.updateCapabilities(
                            id = server.id,
                            capabilities = probe.capabilities,
                            checkedAt = now,
                        )
                    }
                    val summary = formatProbeResult(probe)
                    _uiState.update { state ->
                        state.copy(
                            testingServerId = null,
                            probeResults = state.probeResults + (server.id to summary),
                            probeSuccess = state.probeSuccess + (server.id to true),
                            statusMessage = "服务器「${server.alias}」连通成功",
                        )
                    }
                }
                .onFailure { err ->
                    val message = UserErrorMapper.toUserMessage(err)
                    _uiState.update { state ->
                        state.copy(
                            testingServerId = null,
                            probeResults = state.probeResults + (server.id to message),
                            probeSuccess = state.probeSuccess + (server.id to false),
                            statusMessage = "连通测试失败：$message",
                        )
                    }
                }
        }
    }

    fun saveDiscoverySite(
        editingSite: DiscoverySiteConfig?,
        name: String,
        baseUrl: String,
        nsfwEnabled: Boolean,
        blurNsfw: Boolean,
        apiKey: String,
        isNsfwSite: Boolean = false,
        adapterType: String = DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE,
        onSaved: () -> Unit = {},
    ) {
        val cleanName = name.trim()
        val rawUrl = baseUrl.trim()
        if (cleanName.isEmpty()) {
            postStatusMessage("请输入站点名称")
            return
        }
        if (!isValidHttpUrl(rawUrl)) {
            postStatusMessage("站点地址格式无效，必须以 http:// 或 https:// 开头")
            return
        }
        val normalizedUrl = runCatching { DiscoveryUrlBuilder.normalizeRootUrl(rawUrl) }
            .getOrElse {
                postStatusMessage("站点地址解析失败，请检查格式")
                return
            }
        val cleanApiKey = apiKey.trim()
        val cleanAdapterType = adapterType.trim().ifBlank { DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE }

        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val siteId = editingSite?.id ?: UUID.randomUUID().toString()
                val secretKeyId = editingSite?.secretKeyId?.takeIf { it.isNotBlank() }
                    ?: "site_key_$siteId"
                val shouldActivate = editingSite?.isActive
                    ?: _uiState.value.discoverySites.none { it.isActive }

                val config = DiscoverySiteConfig(
                    id = siteId,
                    name = cleanName,
                    baseUrl = normalizedUrl,
                    secretKeyId = secretKeyId,
                    nsfwEnabled = nsfwEnabled,
                    blurNsfw = blurNsfw,
                    isActive = shouldActivate,
                    createdAt = editingSite?.createdAt?.takeIf { it > 0L } ?: now,
                    updatedAt = now,
                    isNsfwSite = isNsfwSite,
                    adapterType = cleanAdapterType,
                )

                val saved = discoverySiteRepository.saveSite(config, apiKey = null)
                if (cleanApiKey.isEmpty()) {
                    secretStore.deleteSiteApiKey(saved.secretKeyId)
                } else {
                    secretStore.saveSiteApiKey(saved.secretKeyId, cleanApiKey)
                }

                if (shouldActivate) {
                    discoverySiteRepository.setActiveSite(saved.id)
                }
                saved
            }.onSuccess { saved ->
                postStatusMessage(
                    if (editingSite == null) {
                        "已添加发现榜站点「${saved.name}」"
                    } else {
                        "已更新发现榜站点「${saved.name}」"
                    },
                )
                onSaved()
            }.onFailure { err ->
                postStatusMessage("保存站点失败：${UserErrorMapper.toUserMessage(err)}")
            }
        }
    }

    fun setActiveDiscoverySite(siteId: String) {
        viewModelScope.launch {
            runCatching { discoverySiteRepository.setActiveSite(siteId) }
                .onFailure { err ->
                    postStatusMessage(UserErrorMapper.toUserMessage(err))
                }
        }
    }

    fun deleteDiscoverySite(site: DiscoverySiteConfig) {
        viewModelScope.launch {
            runCatching {
                discoverySiteRepository.deleteSite(site.id)
                if (site.secretKeyId.isNotBlank()) {
                    secretStore.deleteSiteApiKey(site.secretKeyId)
                }
            }.onSuccess {
                postStatusMessage("已删除站点「${site.name}」")
            }.onFailure { err ->
                postStatusMessage("删除站点失败：${UserErrorMapper.toUserMessage(err)}")
            }
        }
    }

    suspend fun exportBackupJson(): Result<String> {
        _uiState.update { it.copy(isBackupBusy = true) }
        return try {
            backupRepository.exportJson()
        } finally {
            _uiState.update { it.copy(isBackupBusy = false) }
        }
    }

    suspend fun importBackupJson(json: String): Result<ImportResult> {
        _uiState.update { it.copy(isBackupBusy = true) }
        return try {
            backupRepository.importJson(json)
        } finally {
            _uiState.update { it.copy(isBackupBusy = false) }
        }
    }

    fun postStatusMessage(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun buildSecretForAuth(
        authType: AuthType,
        token: String,
        username: String,
        password: String,
        headerName: String,
        headerValue: String,
    ): ServerSecret = when (authType) {
        AuthType.NONE -> ServerSecret()
        AuthType.BEARER, AuthType.X_API_KEY -> ServerSecret(token = token.trim())
        AuthType.BASIC -> ServerSecret(
            username = username.trim(),
            password = password,
        )
        AuthType.CUSTOM_HEADER -> ServerSecret(
            headerName = headerName.trim(),
            headerValue = headerValue.trim(),
        )
    }

    private fun normalizeServerUrl(raw: String): String =
        raw.trim().trimEnd('/')

    private fun isValidHttpUrl(url: String): Boolean {
        val lower = url.lowercase()
        return (lower.startsWith("http://") || lower.startsWith("https://")) &&
            url.substringAfter("://").isNotBlank()
    }

    private fun formatProbeResult(probe: ConnectionProbeResult): String {
        val stats = probe.systemStats
        val caps = probe.capabilities
        val parts = mutableListOf<String>()

        val primaryGpu = stats.devices.firstOrNull()
        if (primaryGpu != null) {
            val vramText = if (primaryGpu.vramTotal > 0L) {
                val totalGb = primaryGpu.vramTotal.toDouble() / (1024.0 * 1024.0 * 1024.0)
                val freeGb = primaryGpu.vramFree.toDouble() / (1024.0 * 1024.0 * 1024.0)
                String.format(Locale.US, " (可用 %.1f/%.1f GB)", freeGb, totalGb)
            } else {
                ""
            }
            parts.add("GPU：${primaryGpu.name.ifBlank { primaryGpu.type }}$vramText")
        }

        if (stats.comfyuiVersion.isNotBlank()) {
            parts.add("ComfyUI ${stats.comfyuiVersion}")
        }
        if (probe.latencyMs > 0L) {
            parts.add("延迟 ${probe.latencyMs} ms")
        }

        val capTags = buildList {
            if (caps.supportsModelsEndpoint) add("Models")
            if (caps.supportsObjectInfo) add("ObjectInfo")
            if (caps.supportsUserdata) add("Userdata")
            if (caps.supportsColabDownloader) {
                add("远程下载(${caps.colabDownloadDirs.size}目录)")
            }
        }
        if (capTags.isNotEmpty()) {
            parts.add("能力：${capTags.joinToString(" · ")}")
        }

        return parts.joinToString("\n").ifBlank { "连接正常（延迟 ${probe.latencyMs} ms）" }
    }

    private fun resourceTypeForSubdir(subdir: String): String = when (subdir) {
        "checkpoints" -> "Checkpoint"
        "diffusion_models" -> "DiffusionModel"
        "text_encoders" -> "TextEncoder"
        "vae" -> "VAE"
        "loras" -> "LORA"
        "controlnet" -> "ControlNet"
        "upscale_models" -> "Upscaler"
        "clip_vision" -> "CLIPVision"
        "embeddings" -> "Embedding"
        else -> "Model"
    }

    companion object {
        fun factory(
            serverRepository: ServerRepository,
            discoverySiteRepository: DiscoverySiteRepository,
            secretStore: SecretStore,
            comfyUiRepository: ComfyUiRepository,
            backupRepository: BackupRepository,
            discoveryFilterStore: DiscoveryFilterStore? = null,
            dependencySettingsStore: DependencySettingsStore? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(
                    serverRepository = serverRepository,
                    discoverySiteRepository = discoverySiteRepository,
                    secretStore = secretStore,
                    comfyUiRepository = comfyUiRepository,
                    backupRepository = backupRepository,
                    discoveryFilterStore = discoveryFilterStore,
                    dependencySettingsStore = dependencySettingsStore,
                ) as T
            }
        }
    }
}
