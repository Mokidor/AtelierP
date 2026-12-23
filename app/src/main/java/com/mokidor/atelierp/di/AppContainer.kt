package com.mokidor.atelierp.di

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import com.mokidor.atelierp.BuildConfig
import com.mokidor.atelierp.data.local.AppSettingsStore
import com.mokidor.atelierp.data.local.AtelierDatabase
import com.mokidor.atelierp.data.local.DependencySettingsPreferencesStore
import com.mokidor.atelierp.data.local.DiscoveryCatalogPreferencesStore
import com.mokidor.atelierp.data.local.DiscoveryFilterPreferencesStore
import com.mokidor.atelierp.data.local.EncryptedSecretStore
import com.mokidor.atelierp.data.local.LocalImageStoreImpl
import com.mokidor.atelierp.data.network.AtelierHttpClientFactory
import com.mokidor.atelierp.data.network.ComfyUiApiClient
import com.mokidor.atelierp.data.network.ComfyWebSocketClient
import com.mokidor.atelierp.data.network.DiscoveryApiClient
import com.mokidor.atelierp.data.repository.BackupRepositoryImpl
import com.mokidor.atelierp.data.repository.ComfyUiRepositoryImpl
import com.mokidor.atelierp.data.repository.DiscoveryRepositoryImpl
import com.mokidor.atelierp.data.repository.DiscoverySiteRepositoryImpl
import com.mokidor.atelierp.data.repository.PromptRepositoryImpl
import com.mokidor.atelierp.data.repository.ServerRepositoryImpl
import com.mokidor.atelierp.data.repository.WorkflowTemplateRepositoryImpl
import com.mokidor.atelierp.data.sync.ComfyModelSyncEngine
import com.mokidor.atelierp.data.sync.ModelDownloadUrlResolver
import com.mokidor.atelierp.data.sync.ModelSyncWorkerDependencies
import com.mokidor.atelierp.data.update.AppUpdatePreferencesStore
import com.mokidor.atelierp.data.update.AppUpdateRepositoryImpl
import com.mokidor.atelierp.data.update.ProxyDetector
import com.mokidor.atelierp.data.worker.GenerationOrchestrator
import com.mokidor.atelierp.data.worker.GenerationWorkerDependencies
import com.mokidor.atelierp.domain.model.GenerationJobState
import com.mokidor.atelierp.domain.model.GenerationRequest
import com.mokidor.atelierp.domain.repository.AppUpdateRepository
import com.mokidor.atelierp.domain.repository.BackupRepository
import com.mokidor.atelierp.domain.repository.ComfyUiRepository
import com.mokidor.atelierp.domain.repository.DependencySettingsStore
import com.mokidor.atelierp.domain.repository.DependencySyncGateway
import com.mokidor.atelierp.domain.repository.DiscoveryCatalogCacheStore
import com.mokidor.atelierp.domain.repository.DiscoveryFilterStore
import com.mokidor.atelierp.domain.repository.DiscoveryRepository
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.SecretStore
import com.mokidor.atelierp.domain.repository.ServerRepository
import com.mokidor.atelierp.domain.repository.WorkflowTemplateRepository
import com.mokidor.atelierp.ui.discover.DiscoverViewModel
import com.mokidor.atelierp.ui.library.LibraryViewModel
import com.mokidor.atelierp.ui.settings.SettingsViewModel
import com.mokidor.atelierp.ui.studio.StudioGenerationGateway
import com.mokidor.atelierp.ui.studio.StudioViewModel
import com.mokidor.atelierp.ui.update.AppUpdateViewModel
import kotlinx.coroutines.flow.StateFlow

/**
 * Manual application-scoped dependency container for AtelierP.
 * Owns Room, encrypted credential storage, DataStore preferences, shared OkHttp clients,
 * repositories, workflow dependency sync engine, in-app updater, background generation
 * orchestration, and ViewModel factories.
 */
class AppContainer(context: Context) : GenerationWorkerDependencies, ModelSyncWorkerDependencies {

    private val appContext: Context = context.applicationContext

    val database: AtelierDatabase = AtelierDatabase.create(appContext)
    val secretStore: SecretStore = EncryptedSecretStore(appContext)
    override val localImageStore: LocalImageStore = LocalImageStoreImpl(appContext)
    val appSettingsStore: AppSettingsStore = AppSettingsStore(appContext)
    val discoveryFilterStore: DiscoveryFilterStore = DiscoveryFilterPreferencesStore(appContext)
    val discoveryCatalogCacheStore: DiscoveryCatalogCacheStore = DiscoveryCatalogPreferencesStore(appContext)
    val dependencySettingsStore: DependencySettingsStore = DependencySettingsPreferencesStore(appContext)

    val comfyUiApiClient: ComfyUiApiClient = ComfyUiApiClient(
        baseClient = AtelierHttpClientFactory.sharedBaseClient,
    )
    val comfyWebSocketClient: ComfyWebSocketClient = ComfyWebSocketClient(
        baseClient = AtelierHttpClientFactory.sharedBaseClient,
    )
    val discoveryApiClient: DiscoveryApiClient = DiscoveryApiClient(
        baseClient = AtelierHttpClientFactory.sharedBaseClient,
    )

    override val promptRepository: PromptRepository = PromptRepositoryImpl(
        promptDao = database.promptDao(),
        localImageStore = localImageStore,
    )

    override val serverRepository: ServerRepository = ServerRepositoryImpl(
        serverDao = database.comfyServerDao(),
        secretStore = secretStore,
    )

    override val discoverySiteRepository: DiscoverySiteRepository = DiscoverySiteRepositoryImpl(
        siteDao = database.discoverySiteDao(),
        secretStore = secretStore,
    )

    val workflowTemplateRepository: WorkflowTemplateRepository = WorkflowTemplateRepositoryImpl(
        templateDao = database.workflowTemplateDao(),
    )

    val backupRepository: BackupRepository = BackupRepositoryImpl(
        promptRepository = promptRepository,
        serverRepository = serverRepository,
        discoverySiteRepository = discoverySiteRepository,
        workflowTemplateRepository = workflowTemplateRepository,
    )

    override val comfyUiRepository: ComfyUiRepository = ComfyUiRepositoryImpl(
        apiClient = comfyUiApiClient,
        webSocketClient = comfyWebSocketClient,
        secretStore = secretStore,
    )

    val discoveryRepository: DiscoveryRepository = DiscoveryRepositoryImpl(
        apiClient = discoveryApiClient,
        secretStore = secretStore,
        catalogCacheStore = discoveryCatalogCacheStore,
    )

    val modelDownloadUrlResolver: ModelDownloadUrlResolver = ModelDownloadUrlResolver(
        discoveryRepository = discoveryRepository,
        dependencySettingsStore = dependencySettingsStore,
        httpClient = AtelierHttpClientFactory.sharedBaseClient,
    )

    val comfyModelSyncEngine: ComfyModelSyncEngine = ComfyModelSyncEngine(
        context = appContext,
        serverRepository = serverRepository,
        comfyUiRepository = comfyUiRepository,
        promptRepository = promptRepository,
        discoverySiteRepository = discoverySiteRepository,
        dependencySettingsStore = dependencySettingsStore,
        urlResolver = modelDownloadUrlResolver,
    )

    override val dependencySyncGateway: DependencySyncGateway = comfyModelSyncEngine

    val proxyDetector: ProxyDetector = ProxyDetector(appContext)
    val appUpdatePreferencesStore: AppUpdatePreferencesStore = AppUpdatePreferencesStore(appContext)
    val appUpdateRepository: AppUpdateRepository = AppUpdateRepositoryImpl(
        context = appContext,
        httpClient = AtelierHttpClientFactory.sharedBaseClient,
        proxyStatusProvider = proxyDetector,
        preferencesStore = appUpdatePreferencesStore,
        currentVersionName = BuildConfig.VERSION_NAME,
    )

    override val generationOrchestrator: GenerationOrchestrator = GenerationOrchestrator(
        context = appContext,
        serverRepository = serverRepository,
        comfyUiRepository = comfyUiRepository,
        promptRepository = promptRepository,
        localImageStore = localImageStore,
        workflowTemplateRepository = workflowTemplateRepository,
    )

    val studioGenerationGateway: StudioGenerationGateway = object : StudioGenerationGateway {
        override val activeJobState: StateFlow<GenerationJobState>
            get() = generationOrchestrator.activeJobState

        override suspend fun submitGeneration(request: GenerationRequest): Result<String> =
            generationOrchestrator.submitGeneration(request)

        override suspend fun interruptActiveJob(): Result<Unit> =
            generationOrchestrator.interruptActiveJob()
    }

    val libraryViewModelFactory: ViewModelProvider.Factory by lazy {
        LibraryViewModel.createFactory(
            promptRepository = promptRepository,
            localImageStore = localImageStore,
            serverRepository = serverRepository,
            comfyUiRepository = comfyUiRepository,
            discoveryFilterStore = discoveryFilterStore,
            dependencySyncGateway = dependencySyncGateway,
        )
    }

    val studioViewModelFactory: ViewModelProvider.Factory by lazy {
        StudioViewModel.factory(
            serverRepository = serverRepository,
            comfyUiRepository = comfyUiRepository,
            promptRepository = promptRepository,
            templateRepository = workflowTemplateRepository,
            localImageStore = localImageStore,
            generationGateway = studioGenerationGateway,
            discoveryFilterStore = discoveryFilterStore,
            dependencySyncGateway = dependencySyncGateway,
        )
    }

    val discoverViewModelFactory: ViewModelProvider.Factory by lazy {
        DiscoverViewModel.factory(
            discoverySiteRepository = discoverySiteRepository,
            discoveryRepository = discoveryRepository,
            promptRepository = promptRepository,
            localImageStore = localImageStore,
            serverRepository = serverRepository,
            comfyUiRepository = comfyUiRepository,
            workflowTemplateRepository = workflowTemplateRepository,
            discoveryFilterStore = discoveryFilterStore,
            dependencySyncGateway = dependencySyncGateway,
        )
    }

    val settingsViewModelFactory: ViewModelProvider.Factory by lazy {
        SettingsViewModel.factory(
            serverRepository = serverRepository,
            discoverySiteRepository = discoverySiteRepository,
            secretStore = secretStore,
            comfyUiRepository = comfyUiRepository,
            backupRepository = backupRepository,
            discoveryFilterStore = discoveryFilterStore,
            dependencySettingsStore = dependencySettingsStore,
        )
    }

    val appUpdateViewModelFactory: ViewModelProvider.Factory by lazy {
        AppUpdateViewModel.factory(
            updateRepository = appUpdateRepository,
            preferencesStore = appUpdatePreferencesStore,
        )
    }
}
