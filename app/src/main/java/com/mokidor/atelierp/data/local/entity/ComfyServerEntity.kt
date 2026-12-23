package com.mokidor.atelierp.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.ServerCapabilities

/**
 * Room entity for a user-configured ComfyUI server.
 * Security invariant: NEVER stores API keys, passwords, tokens, or header values.
 * Credentials are stored exclusively in EncryptedSecretStore and referenced by [secretKeyId].
 */
@Entity(
    tableName = "comfy_servers",
    indices = [
        Index(value = ["isActive"]),
    ],
)
data class ComfyServerEntity(
    @PrimaryKey
    val id: String,
    val alias: String,
    val baseUrl: String,
    val authType: AuthType = AuthType.NONE,
    val customHeaderName: String = "",
    val secretKeyId: String,
    val isActive: Boolean = false,
    val capabilities: ServerCapabilities = ServerCapabilities(),
    val lastCheckedAt: Long? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

fun ComfyServerEntity.toDomain(): ComfyServerConfig = ComfyServerConfig(
    id = id,
    alias = alias,
    baseUrl = baseUrl,
    authType = authType,
    customHeaderName = customHeaderName,
    secretKeyId = secretKeyId,
    isActive = isActive,
    capabilities = capabilities,
    lastCheckedAt = lastCheckedAt,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun ComfyServerConfig.toEntity(): ComfyServerEntity = ComfyServerEntity(
    id = id,
    alias = alias,
    baseUrl = baseUrl,
    authType = authType,
    customHeaderName = customHeaderName,
    secretKeyId = secretKeyId,
    isActive = isActive,
    capabilities = capabilities,
    lastCheckedAt = lastCheckedAt,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
