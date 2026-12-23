package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog

/**
 * Local persistence cache for per-site Discovery catalogs (base models, model types, popular tags).
 * Stores zero credentials or hardcoded site domains.
 */
interface DiscoveryCatalogCacheStore {
    suspend fun getCachedCatalog(siteId: String): DiscoverySiteCatalog?
    suspend fun saveCatalog(catalog: DiscoverySiteCatalog)
    suspend fun clearCatalog(siteId: String)
}
