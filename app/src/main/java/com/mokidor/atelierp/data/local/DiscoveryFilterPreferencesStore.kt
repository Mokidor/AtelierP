package com.mokidor.atelierp.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.MediaFilter
import com.mokidor.atelierp.domain.repository.DiscoveryFilterStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.discoveryFilterDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DiscoveryFilterPreferencesStore.DATASTORE_NAME,
)

/**
 * Jetpack DataStore Preferences implementation of [DiscoveryFilterStore].
 *
 * Stores ONLY non-sensitive UI filter preferences (`mediaFilter`, `onlyWithWorkflow`,
 * `onlyWithPrompt`, `onlyWithLora`, `onlyUncollected`) and the Global NSFW Safe Mode switch
 * (`hideNsfw`, defaulting to `false` so nothing is hidden until the user enables Safe Mode).
 * Never stores secrets, API keys, credentials, or server/site domains.
 */
class DiscoveryFilterPreferencesStore(
    private val dataStore: DataStore<Preferences>,
) : DiscoveryFilterStore {

    constructor(context: Context) : this(
        context.applicationContext.discoveryFilterDataStore,
    )

    private val safePreferences: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    override val filters: Flow<DiscoveryContentFilters> = safePreferences
        .map { prefs ->
            val rawMedia = prefs[KEY_MEDIA_FILTER]
            val mediaFilter = MediaFilter.entries.firstOrNull { it.name == rawMedia }
                ?: MediaFilter.ALL
            DiscoveryContentFilters(
                mediaFilter = mediaFilter,
                onlyWithWorkflow = prefs[KEY_ONLY_WITH_WORKFLOW] ?: false,
                onlyWithPrompt = prefs[KEY_ONLY_WITH_PROMPT] ?: false,
                onlyWithLora = prefs[KEY_ONLY_WITH_LORA] ?: false,
                onlyUncollected = prefs[KEY_ONLY_UNCOLLECTED] ?: false,
            )
        }
        .distinctUntilChanged()

    override val hideNsfw: Flow<Boolean> = safePreferences
        .map { prefs -> prefs[KEY_HIDE_NSFW] ?: false }
        .distinctUntilChanged()

    override suspend fun updateFilters(filters: DiscoveryContentFilters) {
        dataStore.edit { prefs ->
            prefs[KEY_MEDIA_FILTER] = filters.mediaFilter.name
            prefs[KEY_ONLY_WITH_WORKFLOW] = filters.onlyWithWorkflow
            prefs[KEY_ONLY_WITH_PROMPT] = filters.onlyWithPrompt
            prefs[KEY_ONLY_WITH_LORA] = filters.onlyWithLora
            prefs[KEY_ONLY_UNCOLLECTED] = filters.onlyUncollected
        }
    }

    override suspend fun resetFilters() {
        dataStore.edit { prefs ->
            prefs[KEY_MEDIA_FILTER] = MediaFilter.ALL.name
            prefs[KEY_ONLY_WITH_WORKFLOW] = false
            prefs[KEY_ONLY_WITH_PROMPT] = false
            prefs[KEY_ONLY_WITH_LORA] = false
            prefs[KEY_ONLY_UNCOLLECTED] = false
        }
    }

    override suspend fun setHideNsfw(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_HIDE_NSFW] = enabled
        }
    }

    companion object {
        const val DATASTORE_NAME: String = "atelierp_discovery_filters"

        private val KEY_MEDIA_FILTER = stringPreferencesKey("media_filter")
        private val KEY_ONLY_WITH_WORKFLOW = booleanPreferencesKey("only_with_workflow")
        private val KEY_ONLY_WITH_PROMPT = booleanPreferencesKey("only_with_prompt")
        private val KEY_ONLY_WITH_LORA = booleanPreferencesKey("only_with_lora")
        private val KEY_ONLY_UNCOLLECTED = booleanPreferencesKey("only_uncollected")
        private val KEY_HIDE_NSFW = booleanPreferencesKey("hide_nsfw")
    }
}
