package com.mokidor.atelierp.data.repository

import com.mokidor.atelierp.data.local.dao.ComfyServerDao
import com.mokidor.atelierp.data.local.entity.toDomain
import com.mokidor.atelierp.data.local.entity.toEntity
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ServerCapabilities
import com.mokidor.atelierp.domain.model.ServerSecret
import com.mokidor.atelierp.domain.repository.SecretStore
import com.mokidor.atelierp.domain.repository.ServerRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Manages ComfyUI server configurations in Room while keeping all authentication
 * credentials isolated inside [SecretStore].
 */
class ServerRepositoryImpl(
    private val serverDao: ComfyServerDao,
    private val secretStore: SecretStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ServerRepository {

    override fun observeServers(): Flow<List<ComfyServerConfig>> =
        serverDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeActiveServer(): Flow<ComfyServerConfig?> =
        serverDao.observeActive().map { it?.toDomain() }

    override suspend fun getServerById(id: String): ComfyServerConfig? =
        serverDao.getById(id)?.toDomain()

    override suspend fun saveServer(
        config: ComfyServerConfig,
        secret: ServerSecret?,
    ): ComfyServerConfig {
        val now = clock()
        val resolvedId = config.id.trim().ifBlank { UUID.randomUUID().toString() }
        val existing = serverDao.getById(resolvedId)
        val existingAll = serverDao.getAllOnce()

        val resolvedSecretKeyId = config.secretKeyId.trim()
            .ifBlank { existing?.secretKeyId.orEmpty() }
            .ifBlank { "comfy_server_$resolvedId" }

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
            alias = config.alias.trim(),
            baseUrl = config.baseUrl.trim().trimEnd('/'),
            customHeaderName = config.customHeaderName.trim(),
            secretKeyId = resolvedSecretKeyId,
            isActive = shouldBeActive,
            createdAt = resolvedCreatedAt,
            updatedAt = resolvedUpdatedAt,
        )

        if (normalized.authType == AuthType.NONE) {
            secretStore.deleteServerSecret(resolvedSecretKeyId)
        } else if (secret != null) {
            if (secret.isEmpty) {
                secretStore.deleteServerSecret(resolvedSecretKeyId)
            } else {
                secretStore.saveServerSecret(resolvedSecretKeyId, secret)
            }
        }

        if (normalized.isActive) {
            serverDao.upsertAndActivate(normalized.toEntity())
        } else {
            serverDao.upsert(normalized.toEntity())
        }

        return normalized
    }

    override suspend fun setActiveServer(id: String) {
        serverDao.setActive(id, clock())
    }

    override suspend fun updateCapabilities(
        id: String,
        capabilities: ServerCapabilities,
        checkedAt: Long,
    ) {
        serverDao.updateCapabilities(id, capabilities, checkedAt)
    }

    override suspend fun deleteServer(id: String) {
        val existing = serverDao.getById(id)
        serverDao.deleteById(id)
        if (existing != null) {
            secretStore.deleteServerSecret(existing.secretKeyId)
            if (existing.isActive) {
                serverDao.getAllOnce().firstOrNull()?.let { next ->
                    serverDao.setActive(next.id, clock())
                }
            }
        }
    }
}
