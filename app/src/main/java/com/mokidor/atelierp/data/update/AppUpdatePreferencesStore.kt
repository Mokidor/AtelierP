package com.mokidor.atelierp.data.update

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mokidor.atelierp.domain.model.AppUpdateSettings
import com.mokidor.atelierp.domain.model.UpdateNetworkMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.appUpdateDataStore: DataStore<Preferences> by preferencesDataStore(
    name = AppUpdatePreferencesStore.DATASTORE_NAME,
)

/**
 * Jetpack DataStore Preferences store for non-sensitive AtelierP auto-update preferences.
 */
class AppUpdatePreferencesStore(
    private val dataStore: DataStore<Preferences>,
) {

    constructor(context: Context) : this(
        context.applicationContext.appUpdateDataStore,
    )

    private val safePreferences: Flow<Preferences> = dataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    val settings: Flow<AppUpdateSettings> = safePreferences
        .map { prefs ->
            val rawMode = prefs[KEY_NETWORK_MODE]
            val mode = UpdateNetworkMode.entries.firstOrNull { it.name == rawMode }
                ?: UpdateNetworkMode.AUTO
            AppUpdateSettings(
                autoCheckOnLaunch = prefs[KEY_AUTO_CHECK_ON_LAUNCH] ?: true,
                networkMode = mode,
                customCdnPrefix = prefs[KEY_CUSTOM_CDN_PREFIX].orEmpty(),
                ignoredVersionTag = prefs[KEY_IGNORED_VERSION_TAG].orEmpty(),
                lastCheckedAtMs = prefs[KEY_LAST_CHECKED_AT_MS] ?: 0L,
            )
        }
        .distinctUntilChanged()

    suspend fun getSettingsSnapshot(): AppUpdateSettings = settings.first()

    suspend fun setAutoCheckOnLaunch(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AUTO_CHECK_ON_LAUNCH] = enabled
        }
    }

    suspend fun setNetworkMode(mode: UpdateNetworkMode) {
        dataStore.edit { prefs ->
            prefs[KEY_NETWORK_MODE] = mode.name
        }
    }

    suspend fun setCustomCdnPrefix(prefix: String) {
        dataStore.edit { prefs ->
            prefs[KEY_CUSTOM_CDN_PREFIX] = prefix.trim()
        }
    }

    suspend fun setIgnoredVersionTag(tagName: String) {
        dataStore.edit { prefs ->
            prefs[KEY_IGNORED_VERSION_TAG] = tagName.trim()
        }
    }

    suspend fun clearIgnoredVersionTag() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_IGNORED_VERSION_TAG)
        }
    }

    suspend fun setLastCheckedAtMs(timestampMs: Long) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_CHECKED_AT_MS] = timestampMs
        }
    }

    companion object {
        const val DATASTORE_NAME: String = "atelierp_app_update_prefs"

        private val KEY_AUTO_CHECK_ON_LAUNCH = booleanPreferencesKey("auto_check_on_launch")
        private val KEY_NETWORK_MODE = stringPreferencesKey("network_mode")
        private val KEY_CUSTOM_CDN_PREFIX = stringPreferencesKey("custom_cdn_prefix")
        private val KEY_IGNORED_VERSION_TAG = stringPreferencesKey("ignored_version_tag")
        private val KEY_LAST_CHECKED_AT_MS = longPreferencesKey("last_checked_at_ms")
    }
}
