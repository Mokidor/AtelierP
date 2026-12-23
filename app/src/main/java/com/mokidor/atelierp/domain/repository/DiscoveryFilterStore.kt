package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import kotlinx.coroutines.flow.Flow

/**
 * Persists non-secret Discovery multi-dimensional content filter preferences and the
 * Global NSFW Safe Mode toggle (zero credentials or domains stored here).
 */
interface DiscoveryFilterStore {
    val filters: Flow<DiscoveryContentFilters>
    val hideNsfw: Flow<Boolean>

    suspend fun updateFilters(filters: DiscoveryContentFilters)
    suspend fun resetFilters()
    suspend fun setHideNsfw(enabled: Boolean)
}
