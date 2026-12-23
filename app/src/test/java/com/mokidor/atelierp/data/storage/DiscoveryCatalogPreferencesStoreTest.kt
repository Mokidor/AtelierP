package com.mokidor.atelierp.data.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.mokidor.atelierp.data.local.DiscoveryCatalogPreferencesStore
import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class DiscoveryCatalogPreferencesStoreTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun perSiteIsolation_saveLoadUpdateClear_andBlankSiteIdHandling() = runTest {
        val prefsFile = File(tempDir.toFile(), "${DiscoveryCatalogPreferencesStore.DATASTORE_NAME}.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { prefsFile },
            )
            val store = DiscoveryCatalogPreferencesStore(dataStore)

            // Empty cache and blank siteId safely return null
            assertNull(store.getCachedCatalog("site-alpha"))
            assertNull(store.getCachedCatalog("   "))

            val catalogA = DiscoverySiteCatalog(
                siteId = "site-alpha",
                activeBaseModels = listOf("MOSS Image", "Krea 2", "ZImageTurbo"),
                allBaseModels = listOf("MOSS Image", "Krea 2", "ZImageTurbo", "SD 1.5"),
                modelTypes = listOf("Checkpoint", "LORA", "Workflows", "ComfyWorkflows"),
                popularTags = listOf("anime", "portrait", "workflow"),
                fetchedAtMs = 1_750_000_000_000L,
                isFallback = false,
            )
            val catalogB = DiscoverySiteCatalog(
                siteId = "site-beta",
                activeBaseModels = listOf("Anima", "Flux.1 D", "Illustrious"),
                allBaseModels = listOf("Anima", "Flux.1 D", "Illustrious", "SDXL 1.0"),
                modelTypes = listOf("Checkpoint", "LORA"),
                popularTags = listOf("cyberpunk", "landscape"),
                fetchedAtMs = 1_750_000_123_456L,
                isFallback = false,
            )

            store.saveCatalog(catalogA)
            store.saveCatalog(catalogB)

            // Both sites round-trip cleanly and remain completely isolated
            assertEquals(catalogA, store.getCachedCatalog("site-alpha"))
            assertEquals(catalogB, store.getCachedCatalog("site-beta"))

            // Updating site-alpha overwrites only site-alpha
            val catalogAUpdated = catalogA.copy(
                activeBaseModels = listOf("Krea 2 Turbo", "Qwen"),
                fetchedAtMs = 1_750_000_999_000L,
            )
            store.saveCatalog(catalogAUpdated)
            assertEquals(catalogAUpdated, store.getCachedCatalog("site-alpha"))
            assertEquals(catalogB, store.getCachedCatalog("site-beta"))

            // Clearing site-alpha leaves site-beta intact
            store.clearCatalog("site-alpha")
            assertNull(store.getCachedCatalog("site-alpha"))
            assertEquals(catalogB, store.getCachedCatalog("site-beta"))

            // Blank siteId save/clear are safe no-ops
            store.saveCatalog(catalogB.copy(siteId = "  "))
            store.clearCatalog("")
            assertEquals(catalogB, store.getCachedCatalog("site-beta"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun corruptCatalogJson_returnsNullSafelyWithoutAffectingOtherSites() = runTest {
        val prefsFile = File(tempDir.toFile(), "corrupt_catalog_cache.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { prefsFile },
            )
            val store = DiscoveryCatalogPreferencesStore(dataStore)
            val validCatalog = DiscoverySiteCatalog(
                siteId = "site-valid",
                activeBaseModels = listOf("Flux.2", "Chroma"),
                fetchedAtMs = 1_750_000_500_000L,
                isFallback = false,
            )
            store.saveCatalog(validCatalog)

            // Inject corrupt JSON directly under catalog_site-corrupt
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("catalog_site-corrupt")] = "{not-valid-catalog-json"
            }

            assertNull(store.getCachedCatalog("site-corrupt"))
            assertEquals(validCatalog, store.getCachedCatalog("site-valid"))
        } finally {
            scope.cancel()
        }
    }
}
