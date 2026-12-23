package com.mokidor.atelierp.data.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.mokidor.atelierp.data.local.DependencySettingsPreferencesStore
import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.OpenWeightCatalogEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class DependencySettingsPreferencesStoreTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun defaults_updates_normalization_andCatalogOverrideCrudPersistCleanly() = runTest {
        val prefsFile = File(tempDir.toFile(), "${DependencySettingsPreferencesStore.DATASTORE_NAME}.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { prefsFile },
            )
            val store = DependencySettingsPreferencesStore(dataStore)

            // 1. Defaults match domain contract (autoDownload=true, HF default hub, empty index hub, no overrides)
            val initial = store.settings.first()
            assertTrue(initial.autoDownloadOnCollect)
            assertEquals(DependencySyncSettings.DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL, initial.openWeightsHubBaseUrl)
            assertEquals("https://huggingface.co", initial.openWeightsHubBaseUrl)
            assertEquals("", initial.weightsIndexHubBaseUrl)
            assertTrue(initial.customCatalogOverrides.isEmpty())

            // 2. Update toggles and hub base URLs (trimming whitespace and trailing slashes)
            store.setAutoDownloadOnCollect(false)
            store.setOpenWeightsHubBaseUrl("  https://mirror-hub.example///  ")
            store.setWeightsIndexHubBaseUrl("  https://weights-index.example/  ")

            val updated = store.settings.first()
            assertFalse(updated.autoDownloadOnCollect)
            assertEquals("https://mirror-hub.example", updated.openWeightsHubBaseUrl)
            assertEquals("https://weights-index.example", updated.weightsIndexHubBaseUrl)

            // 3. Upsert custom catalog overrides (including case/path-insensitive replacement by basename)
            val entryA = OpenWeightCatalogEntry(
                fileName = "  qwen_3_4b.safetensors ",
                suggestedSubdir = " text_encoders ",
                resourceType = " TextEncoder ",
                repoPath = "/org/repo/resolve/main/qwen_3_4b.safetensors",
                directUrl = "  ",
            )
            val entryB = OpenWeightCatalogEntry(
                fileName = "custom_vae.safetensors",
                suggestedSubdir = "vae",
                resourceType = "VAE",
                directUrl = "https://cdn.example/files/custom_vae.safetensors",
            )
            store.upsertCatalogOverride(entryA)
            store.upsertCatalogOverride(entryB)

            val afterAdd = store.settings.first()
            assertEquals(2, afterAdd.customCatalogOverrides.size)
            assertEquals("qwen_3_4b.safetensors", afterAdd.customCatalogOverrides[0].fileName)
            assertEquals("org/repo/resolve/main/qwen_3_4b.safetensors", afterAdd.customCatalogOverrides[0].repoPath)
            assertEquals(null, afterAdd.customCatalogOverrides[0].directUrl)
            assertEquals("https://cdn.example/files/custom_vae.safetensors", afterAdd.customCatalogOverrides[1].directUrl)

            // Replacing entryA using different case & subdir prefix updates in place without duplicating
            val updatedEntryA = OpenWeightCatalogEntry(
                fileName = "split_files/QWEN_3_4B.SAFETENSORS",
                suggestedSubdir = "text_encoders",
                resourceType = "TextEncoder",
                directUrl = "https://mirror-hub.example/direct/qwen_3_4b.safetensors",
            )
            store.upsertCatalogOverride(updatedEntryA)

            val afterReplace = store.settings.first()
            assertEquals(2, afterReplace.customCatalogOverrides.size)
            assertEquals(
                "https://mirror-hub.example/direct/qwen_3_4b.safetensors",
                afterReplace.customCatalogOverrides[0].directUrl,
            )

            // Removing override matches case-insensitively by basename
            store.removeCatalogOverride("CUSTOM_VAE.SAFETENSORS")
            val afterRemoveOne = store.settings.first()
            assertEquals(1, afterRemoveOne.customCatalogOverrides.size)
            assertEquals("split_files/QWEN_3_4B.SAFETENSORS", afterRemoveOne.customCatalogOverrides.first().fileName)

            store.removeCatalogOverride("qwen_3_4b.safetensors")
            assertTrue(store.settings.first().customCatalogOverrides.isEmpty())

            // Blank hub URL resets openWeightsHubBaseUrl back to default and disables weightsIndexHubBaseUrl
            store.setOpenWeightsHubBaseUrl("   ")
            store.setWeightsIndexHubBaseUrl("")
            store.setAutoDownloadOnCollect(true)

            val reset = store.settings.first()
            assertTrue(reset.autoDownloadOnCollect)
            assertEquals("https://huggingface.co", reset.openWeightsHubBaseUrl)
            assertEquals("", reset.weightsIndexHubBaseUrl)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun corruptedOverridesJson_fallsBackToEmptyListWithoutThrowing() = runTest {
        val prefsFile = File(tempDir.toFile(), "corrupt_dependency_sync.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { prefsFile },
            )
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("custom_catalog_overrides")] = "{not-valid-json"
            }

            val store = DependencySettingsPreferencesStore(dataStore)
            val loaded = store.settings.first()
            assertTrue(loaded.autoDownloadOnCollect)
            assertEquals("https://huggingface.co", loaded.openWeightsHubBaseUrl)
            assertTrue(loaded.customCatalogOverrides.isEmpty())
        } finally {
            scope.cancel()
        }
    }
}
