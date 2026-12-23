package com.mokidor.atelierp.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mokidor.atelierp.domain.comfyui.OpenWeightsStandardCatalog
import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.OpenWeightCatalogEntry
import com.mokidor.atelierp.domain.repository.DependencySettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.dependencySyncDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DependencySettingsPreferencesStore.DATASTORE_NAME,
)

/**
 * Jetpack DataStore Preferences implementation of [DependencySettingsStore].
 *
 * Persists non-sensitive dependency auto-sync preferences:
 * - `autoDownloadOnCollect` (defaults to `true`)
 * - `openWeightsHubBaseUrl` (defaults to [DependencySyncSettings.DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL])
 * - `weightsIndexHubBaseUrl` (defaults to `""`, disabled until user configures a hub URL)
 * - `customCatalogOverrides` (serialized JSON list of [OpenWeightCatalogEntry])
 *
 * Never stores secrets, API keys, credentials, or private server tokens.
 */
class DependencySettingsPreferencesStore(
    private val dataStore: DataStore<Preferences>,
) : DependencySettingsStore {

    constructor(context: Context) : this(
        context.applicationContext.dependencySyncDataStore,
    )

    private val safePreferences: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    override val settings: Flow<DependencySyncSettings> = safePreferences
        .map { prefs ->
            val autoDownload = prefs[KEY_AUTO_DOWNLOAD_ON_COLLECT] ?: true
            val openWeightsHub = prefs[KEY_OPEN_WEIGHTS_HUB_BASE_URL]
                ?.trim()
                ?.trimEnd('/')
                ?.takeIf { it.isNotEmpty() }
                ?: DependencySyncSettings.DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL
            val weightsIndexHub = prefs[KEY_WEIGHTS_INDEX_HUB_BASE_URL]
                ?.trim()
                ?.trimEnd('/')
                .orEmpty()
            val overrides = decodeOverrides(prefs[KEY_CUSTOM_CATALOG_OVERRIDES])

            DependencySyncSettings(
                autoDownloadOnCollect = autoDownload,
                openWeightsHubBaseUrl = openWeightsHub,
                weightsIndexHubBaseUrl = weightsIndexHub,
                customCatalogOverrides = overrides,
            )
        }
        .distinctUntilChanged()

    override suspend fun setAutoDownloadOnCollect(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AUTO_DOWNLOAD_ON_COLLECT] = enabled
        }
    }

    override suspend fun setOpenWeightsHubBaseUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        dataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(KEY_OPEN_WEIGHTS_HUB_BASE_URL)
            } else {
                prefs[KEY_OPEN_WEIGHTS_HUB_BASE_URL] = cleaned
            }
        }
    }

    override suspend fun setWeightsIndexHubBaseUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        dataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(KEY_WEIGHTS_INDEX_HUB_BASE_URL)
            } else {
                prefs[KEY_WEIGHTS_INDEX_HUB_BASE_URL] = cleaned
            }
        }
    }

    override suspend fun upsertCatalogOverride(entry: OpenWeightCatalogEntry) {
        val cleanFileName = entry.fileName.trim()
        val targetKey = OpenWeightsStandardCatalog.normalizeBasename(cleanFileName)
        if (targetKey.isEmpty()) return

        val normalized = entry.copy(
            fileName = cleanFileName,
            suggestedSubdir = entry.suggestedSubdir.trim(),
            resourceType = entry.resourceType.trim(),
            repoPath = entry.repoPath.trim().trimStart('/'),
            directUrl = entry.directUrl?.trim()?.takeIf { it.isNotEmpty() },
        )

        dataStore.edit { prefs ->
            val current = decodeOverrides(prefs[KEY_CUSTOM_CATALOG_OVERRIDES]).toMutableList()
            val existingIdx = current.indexOfFirst {
                OpenWeightsStandardCatalog.normalizeBasename(it.fileName) == targetKey
            }
            if (existingIdx >= 0) {
                current[existingIdx] = normalized
            } else {
                current.add(normalized)
            }
            prefs[KEY_CUSTOM_CATALOG_OVERRIDES] = encodeOverrides(current)
        }
    }

    override suspend fun removeCatalogOverride(fileName: String) {
        val targetKey = OpenWeightsStandardCatalog.normalizeBasename(fileName)
        if (targetKey.isEmpty()) return

        dataStore.edit { prefs ->
            val current = decodeOverrides(prefs[KEY_CUSTOM_CATALOG_OVERRIDES])
            val remaining = current.filterNot {
                OpenWeightsStandardCatalog.normalizeBasename(it.fileName) == targetKey
            }
            if (remaining.isEmpty()) {
                prefs.remove(KEY_CUSTOM_CATALOG_OVERRIDES)
            } else {
                prefs[KEY_CUSTOM_CATALOG_OVERRIDES] = encodeOverrides(remaining)
            }
        }
    }

    private fun encodeOverrides(entries: List<OpenWeightCatalogEntry>): String =
        jsonCodec.encodeToString(overridesSerializer, entries)

    private fun decodeOverrides(raw: String?): List<OpenWeightCatalogEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            jsonCodec.decodeFromString(overridesSerializer, raw)
        }.getOrDefault(emptyList())
    }

    companion object {
        const val DATASTORE_NAME: String = "atelierp_dependency_sync"

        private val KEY_AUTO_DOWNLOAD_ON_COLLECT = booleanPreferencesKey("auto_download_on_collect")
        private val KEY_OPEN_WEIGHTS_HUB_BASE_URL = stringPreferencesKey("open_weights_hub_base_url")
        private val KEY_WEIGHTS_INDEX_HUB_BASE_URL = stringPreferencesKey("weights_index_hub_base_url")
        private val KEY_CUSTOM_CATALOG_OVERRIDES = stringPreferencesKey("custom_catalog_overrides")

        private val overridesSerializer = ListSerializer(OpenWeightCatalogEntry.serializer())

        private val jsonCodec = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
