package com.mokidor.atelierp.ui.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mokidor.atelierp.data.update.AppUpdatePreferencesStore
import com.mokidor.atelierp.data.update.AppUpdateRepositoryImpl
import com.mokidor.atelierp.domain.model.AppUpdateCheckResult
import com.mokidor.atelierp.domain.model.AppUpdateDownloadState
import com.mokidor.atelierp.domain.model.AppUpdateSettings
import com.mokidor.atelierp.domain.model.UpdateNetworkMode
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.repository.AppUpdateRepository
import com.mokidor.atelierp.domain.update.AppUpdateVersionComparator
import com.mokidor.atelierp.domain.update.UpdateUrlRouter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppUpdateUiState(
    val currentVersion: String = "",
    val settings: AppUpdateSettings = AppUpdateSettings(),
    val proxyStatusDetail: String = "",
    val proxyDetected: Boolean = false,
    val isChecking: Boolean = false,
    val checkResult: AppUpdateCheckResult? = null,
    val showUpdateDialog: Boolean = false,
    val downloadState: AppUpdateDownloadState = AppUpdateDownloadState.Idle,
    val statusMessage: String? = null,
)

class AppUpdateViewModel(
    private val updateRepository: AppUpdateRepository,
    private val preferencesStore: AppUpdatePreferencesStore,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AppUpdateUiState(
            currentVersion = AppUpdateVersionComparator.normalizeVersion(
                updateRepository.currentVersionName,
            ),
        ),
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    private var hasRunStartupCheck: Boolean = false
    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    init {
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                (updateRepository as? AppUpdateRepositoryImpl)?.cleanupStaleApks()
            }
            refreshProxyStatusInternal()
        }
        viewModelScope.launch {
            preferencesStore.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
    }

    fun refreshProxyStatus() {
        viewModelScope.launch(ioDispatcher) {
            refreshProxyStatusInternal()
        }
    }

    private suspend fun refreshProxyStatusInternal() {
        val detection = withContext(ioDispatcher) {
            runCatching { updateRepository.inspectProxyStatus() }.getOrNull()
        }
        if (detection != null) {
            _uiState.update {
                it.copy(
                    proxyDetected = detection.hasProxyOrVpn,
                    proxyStatusDetail = detection.detail,
                )
            }
        }
    }

    /**
     * Performs a silent startup update check when `autoCheckOnLaunch` is enabled and at least
     * 6 hours have elapsed since the previous successful check. Opens the update dialog only when
     * a newer, non-ignored release is found.
     */
    fun checkOnStartupIfEligible() {
        if (hasRunStartupCheck || _uiState.value.isChecking) return
        hasRunStartupCheck = true

        checkJob = viewModelScope.launch {
            val settings = runCatching { preferencesStore.getSettingsSnapshot() }
                .getOrDefault(_uiState.value.settings)
            if (!settings.autoCheckOnLaunch) return@launch

            val elapsedMs = clockMs() - settings.lastCheckedAtMs
            if (settings.lastCheckedAtMs > 0L && elapsedMs in 0 until STARTUP_CHECK_INTERVAL_MS) {
                return@launch
            }

            refreshProxyStatusInternal()
            _uiState.update { it.copy(isChecking = true) }
            val result = runCatching { updateRepository.checkForUpdate(forceManual = false) }
                .getOrElse { Result.failure(it) }

            result.onSuccess { checkResult ->
                val release = checkResult.latestRelease
                val isIgnored = release != null &&
                    settings.ignoredVersionTag.isNotBlank() &&
                    release.tagName.equals(settings.ignoredVersionTag, ignoreCase = true)
                val shouldShowDialog = checkResult.hasUpdate && release != null && !isIgnored

                _uiState.update { state ->
                    state.copy(
                        isChecking = false,
                        checkResult = checkResult,
                        proxyDetected = checkResult.proxyDetected,
                        showUpdateDialog = state.showUpdateDialog || shouldShowDialog,
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update { it.copy(isChecking = false) }
            }
        }
    }

    /**
     * Triggered explicitly by the user from Settings: checks immediately and surfaces clear
     * feedback whether an update is available, already latest, or failed.
     */
    fun checkManually() {
        if (_uiState.value.isChecking) return
        checkJob?.cancel()

        checkJob = viewModelScope.launch {
            refreshProxyStatusInternal()
            _uiState.update { it.copy(isChecking = true, statusMessage = null) }
            val result = runCatching { updateRepository.checkForUpdate(forceManual = true) }
                .getOrElse { Result.failure(it) }

            result.onSuccess { checkResult ->
                val normalizedCurrent = AppUpdateVersionComparator.normalizeVersion(
                    checkResult.currentVersion,
                )
                if (checkResult.hasUpdate && checkResult.latestRelease != null) {
                    _uiState.update { state ->
                        val sameReadyRelease = (state.downloadState as? AppUpdateDownloadState.ReadyToInstall)
                            ?.release?.tagName == checkResult.latestRelease.tagName
                        state.copy(
                            isChecking = false,
                            checkResult = checkResult,
                            proxyDetected = checkResult.proxyDetected,
                            showUpdateDialog = true,
                            downloadState = if (sameReadyRelease) {
                                state.downloadState
                            } else {
                                AppUpdateDownloadState.Idle
                            },
                            statusMessage = null,
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            isChecking = false,
                            checkResult = checkResult,
                            proxyDetected = checkResult.proxyDetected,
                            statusMessage = "当前已是最新版本 v$normalizedCurrent",
                        )
                    }
                }
            }.onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isChecking = false,
                        statusMessage = UserErrorMapper.toUserMessage(err),
                    )
                }
            }
        }
    }

    fun startDownload() {
        val result = _uiState.value.checkResult
        val release = result?.latestRelease
        val asset = result?.matchedAsset
        if (release == null || asset == null) {
            _uiState.update {
                it.copy(
                    downloadState = AppUpdateDownloadState.Error(
                        "当前版本未找到适用于本设备架构的 APK 安装包，请前往 GitHub Releases 手动下载。",
                    ),
                )
            }
            return
        }

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            try {
                updateRepository.downloadAndVerifyApk(release, asset).collect { state ->
                    _uiState.update { it.copy(downloadState = state) }
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(downloadState = AppUpdateDownloadState.Idle) }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(downloadState = AppUpdateDownloadState.Error(UserErrorMapper.toUserMessage(e)))
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update { it.copy(downloadState = AppUpdateDownloadState.Idle) }
    }

    fun ignoreRelease(tagName: String) {
        val cleanTag = tagName.trim()
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update {
            it.copy(
                showUpdateDialog = false,
                downloadState = AppUpdateDownloadState.Idle,
                statusMessage = if (cleanTag.isNotEmpty()) "已跳过版本 $cleanTag" else null,
            )
        }
        if (cleanTag.isNotEmpty()) {
            viewModelScope.launch {
                runCatching { preferencesStore.setIgnoredVersionTag(cleanTag) }
            }
        }
    }

    fun dismissDialog() {
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun reopenUpdateDialog() {
        if (_uiState.value.checkResult?.hasUpdate == true &&
            _uiState.value.checkResult?.latestRelease != null
        ) {
            _uiState.update { it.copy(showUpdateDialog = true) }
        }
    }

    fun setAutoCheck(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(autoCheckOnLaunch = enabled)) }
        viewModelScope.launch {
            runCatching { preferencesStore.setAutoCheckOnLaunch(enabled) }
        }
    }

    fun setNetworkMode(mode: UpdateNetworkMode) {
        _uiState.update { it.copy(settings = it.settings.copy(networkMode = mode)) }
        viewModelScope.launch {
            runCatching { preferencesStore.setNetworkMode(mode) }
        }
    }

    fun setCustomCdnPrefix(prefix: String) {
        val trimmed = prefix.trim()
        if (trimmed.isNotEmpty()) {
            val normalized = UpdateUrlRouter.normalizeCdnPrefix(trimmed)
            if (normalized == null) {
                _uiState.update {
                    it.copy(statusMessage = "自定义 CDN 前缀格式无效，请输入 http:// 或 https:// 开头的前缀地址")
                }
                return
            }
            _uiState.update {
                it.copy(
                    settings = it.settings.copy(customCdnPrefix = normalized),
                    statusMessage = "已保存自定义 CDN 前缀",
                )
            }
            viewModelScope.launch {
                runCatching { preferencesStore.setCustomCdnPrefix(normalized) }
            }
        } else {
            _uiState.update {
                it.copy(
                    settings = it.settings.copy(customCdnPrefix = ""),
                    statusMessage = "已清除自定义 CDN 前缀，将使用内置公共加速列表",
                )
            }
            viewModelScope.launch {
                runCatching { preferencesStore.setCustomCdnPrefix("") }
            }
        }
    }

    fun postStatusMessage(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        checkJob?.cancel()
        downloadJob?.cancel()
        super.onCleared()
    }

    companion object {
        const val STARTUP_CHECK_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L

        fun factory(
            updateRepository: AppUpdateRepository,
            preferencesStore: AppUpdatePreferencesStore,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AppUpdateViewModel(
                    updateRepository = updateRepository,
                    preferencesStore = preferencesStore,
                ) as T
            }
        }
    }
}
