package com.mokidor.atelierp.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig

/**
 * Room entity for a user-configured Civitai-v1-compatible discovery site.
 * Security invariant: NEVER stores API keys. Credentials live solely in
 * EncryptedSecretStore keyed by [secretKeyId].
 */
@Entity(
    tableName = "discovery_sites",
    indices = [
        Index(value = ["isActive"]),
    ],
)
data class DiscoverySiteEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val baseUrl: String,
    val secretKeyId: String,
    val nsfwEnabled: Boolean = false,
    val blurNsfw: Boolean = true,
    val isActive: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val isNsfwSite: Boolean = false,
    val adapterType: String = DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE,
)

fun DiscoverySiteEntity.toDomain(): DiscoverySiteConfig = DiscoverySiteConfig(
    id = id,
    name = name,
    baseUrl = baseUrl,
    secretKeyId = secretKeyId,
    nsfwEnabled = nsfwEnabled,
    blurNsfw = blurNsfw,
    isActive = isActive,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isNsfwSite = isNsfwSite,
    adapterType = adapterType.ifBlank { DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE },
)

fun DiscoverySiteConfig.toEntity(): DiscoverySiteEntity = DiscoverySiteEntity(
    id = id,
    name = name,
    baseUrl = baseUrl,
    secretKeyId = secretKeyId,
    nsfwEnabled = nsfwEnabled,
    blurNsfw = blurNsfw,
    isActive = isActive,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isNsfwSite = isNsfwSite,
    adapterType = adapterType.trim().ifBlank { DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE },
)
