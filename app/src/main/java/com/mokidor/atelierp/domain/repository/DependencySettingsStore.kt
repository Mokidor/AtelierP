package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.OpenWeightCatalogEntry
import kotlinx.coroutines.flow.Flow

/**
 * Persists user-configurable dependency auto-sync preferences, open-weights hub base URLs,
 * and custom open-weights catalog overrides (no hardcoded site domains or credentials).
 */
interface DependencySettingsStore {
    val settings: Flow<DependencySyncSettings>

    suspend fun setAutoDownloadOnCollect(enabled: Boolean)
    suspend fun setOpenWeightsHubBaseUrl(url: String)
    suspend fun setWeightsIndexHubBaseUrl(url: String)
    suspend fun upsertCatalogOverride(entry: OpenWeightCatalogEntry)
    suspend fun removeCatalogOverride(fileName: String)
}
