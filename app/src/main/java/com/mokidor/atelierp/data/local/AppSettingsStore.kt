package com.mokidor.atelierp.data.local

import android.content.Context
import android.content.SharedPreferences
import com.mokidor.atelierp.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Private SharedPreferences store for non-sensitive UI preferences.
 * Never stores secrets, credentials, server URLs, or API keys.
 */
class AppSettingsStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val _themeMode = MutableStateFlow(readThemeMode())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _dynamicColor = MutableStateFlow(prefs.getBoolean(KEY_DYNAMIC_COLOR, false))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    private val _globalPrivacyBlur = MutableStateFlow(prefs.getBoolean(KEY_GLOBAL_PRIVACY_BLUR, false))
    val globalPrivacyBlur: StateFlow<Boolean> = _globalPrivacyBlur.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        if (_themeMode.value == mode) return
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun setDynamicColor(enabled: Boolean) {
        if (_dynamicColor.value == enabled) return
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
        _dynamicColor.value = enabled
    }

    fun setGlobalPrivacyBlur(enabled: Boolean) {
        if (_globalPrivacyBlur.value == enabled) return
        prefs.edit().putBoolean(KEY_GLOBAL_PRIVACY_BLUR, enabled).apply()
        _globalPrivacyBlur.value = enabled
    }

    private fun readThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, null) ?: return ThemeMode.SYSTEM
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    companion object {
        private const val PREFS_NAME = "atelierp_ui_settings"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_GLOBAL_PRIVACY_BLUR = "global_privacy_blur"
    }
}
