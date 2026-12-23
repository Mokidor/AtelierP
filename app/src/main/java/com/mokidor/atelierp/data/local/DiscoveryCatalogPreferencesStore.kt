package com.mokidor.atelierp.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog
import com.mokidor.atelierp.domain.repository.DiscoveryCatalogCacheStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.io.IOException

private val Context.discoveryCatalogCacheDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DiscoveryCatalogPreferencesStore.DATASTORE_NAME,
)

/**
 * Jetpack DataStore Preferences implementation of [DiscoveryCatalogCacheStore].
 *
 * Persists per-site [DiscoverySiteCatalog] JSON snapshots under `catalog_<siteId>`.
 * Never stores secrets, API keys, credentials, or hardcoded site domains.
 * Corrupted JSON entries degrade safely to `null`.
 */
class DiscoveryCatalogPreferencesStore(
    private val dataStore: DataStore<Preferences>,
) : DiscoveryCatalogCacheStore {

    constructor(context: Context) : this(
        context.applicationContext.discoveryCatalogCacheDataStore,
    )

    private val safePreferences: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    override suspend fun getCachedCatalog(siteId: String): DiscoverySiteCatalog? {
        val cleanSiteId = siteId.trim()
        if (cleanSiteId.isEmpty()) return null
        val raw = safePreferences.first()[catalogKey(cleanSiteId)]
        if (raw.isNullOrBlank()) return null
        return runCatching {
            jsonCodec.decodeFromString(DiscoverySiteCatalog.serializer(), raw)
        }.getOrNull()
    }

    override suspend fun saveCatalog(catalog: DiscoverySiteCatalog) {
        val cleanSiteId = catalog.siteId.trim()
        if (cleanSiteId.isEmpty()) return
        val normalized = if (catalog.siteId == cleanSiteId) catalog else catalog.copy(siteId = cleanSiteId)
        val encoded = jsonCodec.encodeToString(DiscoverySiteCatalog.serializer(), normalized)
        dataStore.edit { prefs ->
            prefs[catalogKey(cleanSiteId)] = encoded
        }
    }

    override suspend fun clearCatalog(siteId: String) {
        val cleanSiteId = siteId.trim()
        if (cleanSiteId.isEmpty()) return
        dataStore.edit { prefs ->
            prefs.remove(catalogKey(cleanSiteId))
        }
    }

    companion object {
        const val DATASTORE_NAME: String = "atelierp_discovery_catalog_cache"

        internal fun catalogKey(siteId: String): Preferences.Key<String> =
            stringPreferencesKey("catalog_$siteId")

        private val jsonCodec = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
