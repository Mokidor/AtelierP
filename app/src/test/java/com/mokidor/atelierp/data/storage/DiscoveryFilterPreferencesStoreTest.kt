package com.mokidor.atelierp.data.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.mokidor.atelierp.data.local.DiscoveryFilterPreferencesStore
import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.MediaFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DiscoveryFilterPreferencesStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun defaults_update_reset_andHideNsfwPersistenceWorkIndependently() = runTest {
        val prefsFile = File(tempFolder.newFolder("ds"), "atelierp_discovery_filters.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { prefsFile },
            )
            val store = DiscoveryFilterPreferencesStore(dataStore)

            // Defaults: ALL media, all toggles false, hideNsfw = false
            assertEquals(DiscoveryContentFilters(), store.filters.first())
            assertFalse(store.hideNsfw.first())

            // Update all 4 filter dimensions + enable hideNsfw
            val customFilters = DiscoveryContentFilters(
                mediaFilter = MediaFilter.VIDEO,
                onlyWithWorkflow = true,
                onlyWithPrompt = true,
                onlyWithLora = true,
            )
            store.updateFilters(customFilters)
            store.setHideNsfw(true)

            assertEquals(customFilters, store.filters.first())
            assertTrue(store.hideNsfw.first())

            // Resetting content filters must preserve Global NSFW Safe Mode (hideNsfw = true)
            store.resetFilters()
            assertEquals(DiscoveryContentFilters(), store.filters.first())
            assertTrue(store.hideNsfw.first())

            // Turning off hideNsfw persists cleanly
            store.setHideNsfw(false)
            assertFalse(store.hideNsfw.first())
        } finally {
            scope.cancel()
        }
    }
}
