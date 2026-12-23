package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.DiscoveryCatalogDefaults
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryPage
import com.mokidor.atelierp.domain.model.DiscoveryQuery
import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.ResolvedModelVersion

interface DiscoveryRepository {
    suspend fun fetchImages(
        site: DiscoverySiteConfig,
        query: DiscoveryQuery,
    ): Result<DiscoveryPage<DiscoveryImageItem>>

    suspend fun fetchModels(
        site: DiscoverySiteConfig,
        query: DiscoveryQuery,
    ): Result<DiscoveryPage<DiscoveryModelItem>>

    suspend fun downloadWorkflowJson(
        site: DiscoverySiteConfig,
        downloadUrl: String,
    ): Result<String>

    suspend fun downloadMediaBytes(
        site: DiscoverySiteConfig,
        url: String,
    ): Result<ByteArray>

    suspend fun fetchImageByPostId(
        site: DiscoverySiteConfig,
        postId: String,
        targetImageId: String,
    ): Result<DiscoveryImageItem?> = Result.success(null)

    suspend fun resolveModelVersionById(
        site: DiscoverySiteConfig,
        modelVersionId: String,
    ): Result<ResolvedModelVersion?> = Result.success(null)

    suspend fun resolveModelVersionByHash(
        site: DiscoverySiteConfig,
        hash: String,
    ): Result<ResolvedModelVersion?> = Result.success(null)

    suspend fun enrichResources(
        site: DiscoverySiteConfig,
        resources: List<PromptResource>,
    ): List<PromptResource> = resources

    suspend fun searchModelsByFilename(
        site: DiscoverySiteConfig,
        fileName: String,
    ): Result<List<ResolvedModelVersion>> = Result.success(emptyList())

    suspend fun fetchSiteCatalog(
        site: DiscoverySiteConfig,
        forceRefresh: Boolean = false,
    ): DiscoverySiteCatalog = DiscoveryCatalogDefaults.fallbackCatalog(site.id)
}
