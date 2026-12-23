package com.mokidor.atelierp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.mokidor.atelierp.data.worker.GenerationNotificationHelper
import com.mokidor.atelierp.di.AppContainer
import com.mokidor.atelierp.ui.discover.DiscoverViewModel
import com.mokidor.atelierp.ui.library.LibraryViewModel
import com.mokidor.atelierp.ui.navigation.AtelierNavHost
import com.mokidor.atelierp.ui.settings.SettingsViewModel
import com.mokidor.atelierp.ui.studio.StudioViewModel
import com.mokidor.atelierp.ui.theme.AtelierPTheme
import com.mokidor.atelierp.ui.theme.ThemeMode
import com.mokidor.atelierp.ui.update.AppUpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val appContainer: AppContainer
        get() = (application as AtelierPApp).appContainer

    private val libraryViewModel: LibraryViewModel by viewModels {
        appContainer.libraryViewModelFactory
    }
    private val studioViewModel: StudioViewModel by viewModels {
        appContainer.studioViewModelFactory
    }
    private val discoverViewModel: DiscoverViewModel by viewModels {
        appContainer.discoverViewModelFactory
    }
    private val settingsViewModel: SettingsViewModel by viewModels {
        appContainer.settingsViewModelFactory
    }
    private val appUpdateViewModel: AppUpdateViewModel by viewModels {
        appContainer.appUpdateViewModelFactory
    }

    private val pendingOpenPromptId = MutableStateFlow<String?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Permission outcome is handled gracefully by GenerationNotificationHelper.canPostNotifications.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null) {
            requestNotificationPermissionIfNeededOnce()
            handleIncomingIntent(intent)
        }

        setContent {
            val settingsStore = appContainer.appSettingsStore
            val themeMode by settingsStore.themeMode.collectAsStateWithLifecycle()
            val dynamicColor by settingsStore.dynamicColor.collectAsStateWithLifecycle()
            val globalPrivacyBlur by settingsStore.globalPrivacyBlur.collectAsStateWithLifecycle()
            val pendingPromptId by pendingOpenPromptId.collectAsStateWithLifecycle()

            LaunchedEffect(libraryViewModel) {
                libraryViewModel.navigateToPromptEvent.collect { importedPromptId ->
                    if (importedPromptId.isNotBlank()) {
                        pendingOpenPromptId.value = importedPromptId
                    }
                }
            }

            val isDark = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                    ) { isDark },
                    navigationBarStyle = SystemBarStyle.auto(
                        LIGHT_NAV_SCRIM,
                        DARK_NAV_SCRIM,
                    ) { isDark },
                )
                onDispose {}
            }

            AtelierPTheme(
                themeMode = themeMode,
                dynamicColor = dynamicColor,
            ) {
                AtelierNavHost(
                    libraryViewModel = libraryViewModel,
                    studioViewModel = studioViewModel,
                    discoverViewModel = discoverViewModel,
                    settingsViewModel = settingsViewModel,
                    appUpdateViewModel = appUpdateViewModel,
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    globalPrivacyBlur = globalPrivacyBlur,
                    onThemeModeChange = settingsStore::setThemeMode,
                    onDynamicColorChange = settingsStore::setDynamicColor,
                    pendingNotificationPromptId = pendingPromptId,
                    onPendingNotificationPromptConsumed = {
                        pendingOpenPromptId.value = null
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun requestNotificationPermissionIfNeededOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return

        lifecycleScope.launch {
            val shouldRequest = withContext(Dispatchers.IO) {
                val prefs = applicationContext.getSharedPreferences(PREFS_ACTIVITY_FLAGS, MODE_PRIVATE)
                val alreadyRequested = prefs.getBoolean(KEY_NOTIF_PERM_REQUESTED, false)
                if (!alreadyRequested) {
                    prefs.edit().putBoolean(KEY_NOTIF_PERM_REQUESTED, true).apply()
                    true
                } else {
                    false
                }
            }
            if (shouldRequest) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return
        if ((incoming.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return

        val notificationPromptId = incoming
            .getStringExtra(GenerationNotificationHelper.EXTRA_PROMPT_ID)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        if (notificationPromptId != null) {
            pendingOpenPromptId.value = notificationPromptId
            incoming.removeExtra(GenerationNotificationHelper.EXTRA_PROMPT_ID)
            return
        }

        when (incoming.action) {
            Intent.ACTION_SEND -> {
                val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT)
                val uris = extractSingleSharedUris(incoming)
                if (!sharedText.isNullOrBlank() || uris.isNotEmpty()) {
                    libraryViewModel.importSharedPayload(
                        sharedText = sharedText,
                        sharedImageUris = uris,
                    )
                    setIntent(Intent(Intent.ACTION_MAIN))
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val sharedText = incoming.getStringExtra(Intent.EXTRA_TEXT)
                val uris = extractMultipleSharedUris(incoming)
                if (!sharedText.isNullOrBlank() || uris.isNotEmpty()) {
                    libraryViewModel.importSharedPayload(
                        sharedText = sharedText,
                        sharedImageUris = uris,
                    )
                    setIntent(Intent(Intent.ACTION_MAIN))
                }
            }
        }
    }

    private fun extractSingleSharedUris(intent: Intent): List<String> {
        val result = LinkedHashSet<String>()
        IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?.toString()
            ?.takeIf { it.isNotBlank() }
            ?.let(result::add)

        extractClipDataUris(intent, result)
        return result.toList()
    }

    private fun extractMultipleSharedUris(intent: Intent): List<String> {
        val result = LinkedHashSet<String>()
        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?.forEach { uri ->
                uri?.toString()?.takeIf { it.isNotBlank() }?.let(result::add)
            }

        extractClipDataUris(intent, result)
        return result.toList()
    }

    private fun extractClipDataUris(intent: Intent, target: MutableSet<String>) {
        val clip = intent.clipData ?: return
        for (index in 0 until clip.itemCount) {
            clip.getItemAt(index)?.uri?.toString()?.takeIf { it.isNotBlank() }?.let(target::add)
        }
    }

    companion object {
        private const val PREFS_ACTIVITY_FLAGS = "atelierp_activity_flags"
        private const val KEY_NOTIF_PERM_REQUESTED = "notif_perm_requested"
        private val LIGHT_NAV_SCRIM = Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
        private val DARK_NAV_SCRIM = Color.argb(0x80, 0x1B, 0x1B, 0x1B)
    }
}
