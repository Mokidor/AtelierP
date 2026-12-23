package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.ServerSecret

/**
 * Encrypted local credential store for ComfyUI servers and discovery sites.
 * Secrets are keyed by opaque IDs and are never included in JSON backups.
 */
interface SecretStore {
    suspend fun saveServerSecret(secretKeyId: String, secret: ServerSecret)
    suspend fun getServerSecret(secretKeyId: String): ServerSecret?
    suspend fun deleteServerSecret(secretKeyId: String)

    suspend fun saveSiteApiKey(secretKeyId: String, apiKey: String)
    suspend fun getSiteApiKey(secretKeyId: String): String?
    suspend fun deleteSiteApiKey(secretKeyId: String)
}
