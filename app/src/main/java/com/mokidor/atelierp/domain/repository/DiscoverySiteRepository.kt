package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import kotlinx.coroutines.flow.Flow

interface DiscoverySiteRepository {
    fun observeSites(): Flow<List<DiscoverySiteConfig>>
    fun observeActiveSite(): Flow<DiscoverySiteConfig?>
    suspend fun getSiteById(id: String): DiscoverySiteConfig?
    suspend fun saveSite(config: DiscoverySiteConfig, apiKey: String? = null): DiscoverySiteConfig
    suspend fun setActiveSite(id: String)
    suspend fun deleteSite(id: String)
}
