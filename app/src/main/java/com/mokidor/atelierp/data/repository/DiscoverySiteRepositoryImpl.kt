package com.mokidor.atelierp.data.repository

import com.mokidor.atelierp.data.local.dao.DiscoverySiteDao
import com.mokidor.atelierp.data.local.entity.toDomain
import com.mokidor.atelierp.data.local.entity.toEntity
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import com.mokidor.atelierp.domain.repository.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Manages Civitai-v1-compatible discovery site configs in Room while keeping API keys
 * isolated inside [SecretStore].
 */
class DiscoverySiteRepositoryImpl(
    private val siteDao: DiscoverySiteDao,
    private val secretStore: SecretStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : DiscoverySiteRepository {

    override fun observeSites(): Flow<List<DiscoverySiteConfig>> =
        siteDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeActiveSite(): Flow<DiscoverySiteConfig?> =
        siteDao.observeActive().map { it?.toDomain() }

    override suspend fun getSiteById(id: String): DiscoverySiteConfig? =
        siteDao.getById(id)?.toDomain()

    override suspend fun saveSite(
        config: DiscoverySiteConfig,
        apiKey: String?,
    ): DiscoverySiteConfig {
        val now = clock()
        val resolvedId = config.id.trim().ifBlank { UUID.randomUUID().toString() }
        val existing = siteDao.getById(resolvedId)
        val existingAll = siteDao.getAllOnce()

        val resolvedSecretKeyId = config.secretKeyId.trim()
            .ifBlank { existing?.secretKeyId.orEmpty() }
            .ifBlank { "discovery_site_$resolvedId" }

        val shouldBeActive = when {
            existingAll.isEmpty() -> true
            config.isActive -> true
            existing != null && existingAll.size == 1 -> true
            else -> false
        }

        val resolvedCreatedAt = when {
            config.createdAt > 0L -> config.createdAt
            existing != null && existing.createdAt > 0L -> existing.createdAt
            else -> now
        }
        val resolvedUpdatedAt = when {
            existing == null && config.updatedAt > 0L -> config.updatedAt
            else -> now
        }

        val normalized = config.copy(
            id = resolvedId,
            name = config.name.trim(),
            baseUrl = config.baseUrl.trim().trimEnd('/'),
            secretKeyId = resolvedSecretKeyId,
            isActive = shouldBeActive,
            createdAt = resolvedCreatedAt,
            updatedAt = resolvedUpdatedAt,
            isNsfwSite = config.isNsfwSite,
            adapterType = config.adapterType.trim().ifBlank { DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE },
        )

        if (apiKey != null) {
            val trimmedKey = apiKey.trim()
            if (trimmedKey.isEmpty()) {
                secretStore.deleteSiteApiKey(resolvedSecretKeyId)
            } else {
                secretStore.saveSiteApiKey(resolvedSecretKeyId, trimmedKey)
            }
        }

        if (normalized.isActive) {
            siteDao.upsertAndActivate(normalized.toEntity())
        } else {
            siteDao.upsert(normalized.toEntity())
        }

        return normalized
    }

    override suspend fun setActiveSite(id: String) {
        siteDao.setActive(id, clock())
    }

    override suspend fun deleteSite(id: String) {
        val existing = siteDao.getById(id)
        siteDao.deleteById(id)
        if (existing != null) {
            secretStore.deleteSiteApiKey(existing.secretKeyId)
            if (existing.isActive) {
                siteDao.getAllOnce().firstOrNull()?.let { next ->
                    siteDao.setActive(next.id, clock())
                }
            }
        }
    }
}
