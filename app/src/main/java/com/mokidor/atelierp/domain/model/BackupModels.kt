package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

/**
 * Secret-free server configuration included in JSON backup exports.
 */
@Serializable
data class BackupServerItem(
    val id: String,
    val alias: String,
    val baseUrl: String,
    val authType: AuthType = AuthType.NONE,
    val customHeaderName: String = "",
    val isActive: Boolean = false,
    val capabilities: ServerCapabilities = ServerCapabilities(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/**
 * Secret-free discovery site configuration included in JSON backup exports.
 */
@Serializable
data class BackupDiscoverySiteItem(
    val id: String,
    val name: String,
    val baseUrl: String,
    val nsfwEnabled: Boolean = false,
    val blurNsfw: Boolean = true,
    val isActive: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val isNsfwSite: Boolean = false,
    val adapterType: String = DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE,
)

/**
 * Portable JSON backup container. Credentials and API keys are never exported.
 */
@Serializable
data class BackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: Long,
    val prompts: List<PromptEntry> = emptyList(),
    val servers: List<BackupServerItem> = emptyList(),
    val discoverySites: List<BackupDiscoverySiteItem> = emptyList(),
    val workflowTemplates: List<WorkflowTemplate> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

@Serializable
data class ImportResult(
    val promptsImported: Int = 0,
    val promptsSkipped: Int = 0,
    val serversImported: Int = 0,
    val serversSkipped: Int = 0,
    val discoverySitesImported: Int = 0,
    val discoverySitesSkipped: Int = 0,
    val templatesImported: Int = 0,
    val templatesSkipped: Int = 0,
) {
    val totalImported: Int
        get() = promptsImported + serversImported + discoverySitesImported + templatesImported

    val totalSkipped: Int
        get() = promptsSkipped + serversSkipped + discoverySitesSkipped + templatesSkipped
}

fun ComfyServerConfig.toBackupItem(): BackupServerItem = BackupServerItem(
    id = id,
    alias = alias,
    baseUrl = baseUrl,
    authType = authType,
    customHeaderName = customHeaderName,
    isActive = isActive,
    capabilities = capabilities,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun DiscoverySiteConfig.toBackupItem(): BackupDiscoverySiteItem = BackupDiscoverySiteItem(
    id = id,
    name = name,
    baseUrl = baseUrl,
    nsfwEnabled = nsfwEnabled,
    blurNsfw = blurNsfw,
    isActive = isActive,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isNsfwSite = isNsfwSite,
    adapterType = adapterType,
)
