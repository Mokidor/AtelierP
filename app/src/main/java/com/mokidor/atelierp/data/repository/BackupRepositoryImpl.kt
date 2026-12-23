package com.mokidor.atelierp.data.repository

import com.mokidor.atelierp.domain.model.AppError
import com.mokidor.atelierp.domain.model.BackupDiscoverySiteItem
import com.mokidor.atelierp.domain.model.BackupPayload
import com.mokidor.atelierp.domain.model.BackupServerItem
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.ImportResult
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.domain.model.toBackupItem
import com.mokidor.atelierp.domain.parser.DeduplicationEngine
import com.mokidor.atelierp.domain.repository.BackupRepository
import com.mokidor.atelierp.domain.repository.DiscoverySiteRepository
import com.mokidor.atelierp.domain.repository.PromptRepository
import com.mokidor.atelierp.domain.repository.ServerRepository
import com.mokidor.atelierp.domain.repository.WorkflowTemplateRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Secret-free JSON backup & idempotent restore repository.
 *
 * Security invariant: This class has NO access to `SecretStore`. Exported payloads
 * strictly contain prompts, workflow templates, and secret-free server/site metadata
 * (`BackupServerItem` / `BackupDiscoverySiteItem`), never API keys, tokens, or passwords.
 */
class BackupRepositoryImpl(
    private val promptRepository: PromptRepository,
    private val serverRepository: ServerRepository,
    private val discoverySiteRepository: DiscoverySiteRepository,
    private val workflowTemplateRepository: WorkflowTemplateRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : BackupRepository {

    override suspend fun exportJson(): Result<String> = runCatching {
        val prompts = promptRepository.observeAllPromptsWithImages()
            .first()
            .map { it.prompt.copy(coverImageId = null) }
        val servers = serverRepository.observeServers()
            .first()
            .map { it.toBackupItem() }
        val sites = discoverySiteRepository.observeSites()
            .first()
            .map { it.toBackupItem() }
        val templates = workflowTemplateRepository.observeTemplates()
            .first()

        val payload = BackupPayload(
            schemaVersion = BackupPayload.CURRENT_SCHEMA_VERSION,
            exportedAt = clock(),
            prompts = prompts,
            servers = servers,
            discoverySites = sites,
            workflowTemplates = templates,
        )
        exportJsonCodec.encodeToString(BackupPayload.serializer(), payload)
    }.recoverCatching { err ->
        throw UserErrorMapper.fromThrowable(err)
    }

    override suspend fun importJson(json: String): Result<ImportResult> = runCatching {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) {
            throw AppError.ParseError(details = "备份文件为空。")
        }

        val payload = try {
            importJsonCodec.decodeFromString(BackupPayload.serializer(), trimmed)
        } catch (e: Exception) {
            throw AppError.ParseError(
                details = "备份 JSON 格式无效或文件已损坏。",
                cause = e,
            )
        }

        if (payload.schemaVersion < 1 || payload.schemaVersion > BackupPayload.CURRENT_SCHEMA_VERSION) {
            throw AppError.ParseError(
                details = "不支持的备份版本（schemaVersion=${payload.schemaVersion}），请升级应用后重试。",
            )
        }

        // Snapshot existing state for ID and 4-priority / contentFingerprint deduplication
        val existingPrompts = promptRepository.observeAllPromptsWithImages()
            .first()
            .map { it.prompt }
            .toMutableList()
        val existingPromptIds = existingPrompts.mapTo(HashSet()) { it.id }

        val existingServers = serverRepository.observeServers().first()
        val existingServerIds = existingServers.mapTo(HashSet()) { it.id }
        val existingServerFingerprints = existingServers.mapTo(HashSet()) {
            serverFingerprint(it.baseUrl, it.alias)
        }
        val hadExistingActiveServer = existingServers.any { it.isActive }
        var activatedServerFromBackup = false

        val existingSites = discoverySiteRepository.observeSites().first()
        val existingSiteIds = existingSites.mapTo(HashSet()) { it.id }
        val existingSiteFingerprints = existingSites.mapTo(HashSet()) {
            siteFingerprint(it.baseUrl, it.name)
        }
        val hadExistingActiveSite = existingSites.any { it.isActive }
        var activatedSiteFromBackup = false

        val existingTemplates = workflowTemplateRepository.observeTemplates().first()
        val existingTemplateIds = existingTemplates.mapTo(HashSet()) { it.id }
        val existingTemplateContentFingerprints = existingTemplates.mapNotNullTo(HashSet()) {
            effectiveTemplateContentFingerprint(it)
        }
        val existingTemplateFallbackFingerprints = existingTemplates.mapTo(HashSet()) {
            templateFallbackFingerprint(it)
        }

        var promptsImported = 0
        var promptsSkipped = 0
        for (item in payload.prompts) {
            val cleanId = item.id.trim()
            val isDuplicate = (cleanId.isNotEmpty() && cleanId in existingPromptIds) ||
                DeduplicationEngine.findDuplicateMatch(
                    candidate = item,
                    existingPrompts = existingPrompts,
                ) != null
            if (isDuplicate) {
                promptsSkipped++
                continue
            }

            val resolvedId = cleanId.ifBlank { UUID.randomUUID().toString() }
            val saved = promptRepository.upsertPrompt(
                item.copy(
                    id = resolvedId,
                    coverImageId = null,
                    canonicalSourceKey = (
                        DeduplicationEngine.extractCanonicalSourceKey(item.sourceUrl)
                            ?: item.canonicalSourceKey
                        )?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                    workflowFingerprint = (
                        DeduplicationEngine.computeWorkflowFingerprint(
                            item.workflowApiJson,
                            item.workflowUiJson,
                        ) ?: item.workflowFingerprint
                        )?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                ),
            )
            existingPromptIds.add(saved.id)
            existingPrompts.add(saved)
            promptsImported++
        }

        var serversImported = 0
        var serversSkipped = 0
        for (item in payload.servers) {
            if (item.baseUrl.trim().isEmpty()) {
                serversSkipped++
                continue
            }
            val cleanId = item.id.trim()
            val fp = serverFingerprint(item.baseUrl, item.alias)
            val isDuplicate = (cleanId.isNotEmpty() && cleanId in existingServerIds) ||
                fp in existingServerFingerprints
            if (isDuplicate) {
                serversSkipped++
                continue
            }

            val resolvedId = cleanId.ifBlank { UUID.randomUUID().toString() }
            val shouldActivate = item.isActive && !hadExistingActiveServer && !activatedServerFromBackup
            val config = item.toDomainConfig(
                resolvedId = resolvedId,
                activate = shouldActivate,
            )
            val saved = serverRepository.saveServer(config = config, secret = null)
            if (shouldActivate) {
                activatedServerFromBackup = true
            }
            existingServerIds.add(saved.id)
            existingServerFingerprints.add(serverFingerprint(saved.baseUrl, saved.alias))
            serversImported++
        }

        var sitesImported = 0
        var sitesSkipped = 0
        for (item in payload.discoverySites) {
            if (item.baseUrl.trim().isEmpty()) {
                sitesSkipped++
                continue
            }
            val cleanId = item.id.trim()
            val fp = siteFingerprint(item.baseUrl, item.name)
            val isDuplicate = (cleanId.isNotEmpty() && cleanId in existingSiteIds) ||
                fp in existingSiteFingerprints
            if (isDuplicate) {
                sitesSkipped++
                continue
            }

            val resolvedId = cleanId.ifBlank { UUID.randomUUID().toString() }
            val shouldActivate = item.isActive && !hadExistingActiveSite && !activatedSiteFromBackup
            val config = item.toDomainConfig(
                resolvedId = resolvedId,
                activate = shouldActivate,
            )
            val saved = discoverySiteRepository.saveSite(config = config, apiKey = null)
            if (shouldActivate) {
                activatedSiteFromBackup = true
            }
            existingSiteIds.add(saved.id)
            existingSiteFingerprints.add(siteFingerprint(saved.baseUrl, saved.name))
            sitesImported++
        }

        var templatesImported = 0
        var templatesSkipped = 0
        for (item in payload.workflowTemplates) {
            if (item.apiPromptJson.trim().isEmpty()) {
                templatesSkipped++
                continue
            }
            val cleanId = item.id.trim()
            val contentFp = effectiveTemplateContentFingerprint(item)
            val fallbackFp = templateFallbackFingerprint(item)
            val isDuplicate = (cleanId.isNotEmpty() && cleanId in existingTemplateIds) ||
                (contentFp != null && contentFp in existingTemplateContentFingerprints) ||
                (contentFp == null && fallbackFp in existingTemplateFallbackFingerprints)
            if (isDuplicate) {
                templatesSkipped++
                continue
            }

            val resolvedId = cleanId.ifBlank { UUID.randomUUID().toString() }
            val saved = workflowTemplateRepository.saveTemplate(
                item.copy(
                    id = resolvedId,
                    contentFingerprint = contentFp,
                ),
            )
            existingTemplateIds.add(saved.id)
            effectiveTemplateContentFingerprint(saved)?.let(existingTemplateContentFingerprints::add)
            existingTemplateFallbackFingerprints.add(templateFallbackFingerprint(saved))
            templatesImported++
        }

        ImportResult(
            promptsImported = promptsImported,
            promptsSkipped = promptsSkipped,
            serversImported = serversImported,
            serversSkipped = serversSkipped,
            discoverySitesImported = sitesImported,
            discoverySitesSkipped = sitesSkipped,
            templatesImported = templatesImported,
            templatesSkipped = templatesSkipped,
        )
    }.recoverCatching { err ->
        throw UserErrorMapper.fromThrowable(err)
    }

    private fun BackupServerItem.toDomainConfig(
        resolvedId: String,
        activate: Boolean,
    ): ComfyServerConfig = ComfyServerConfig(
        id = resolvedId,
        alias = alias.trim(),
        baseUrl = baseUrl.trim().trimEnd('/'),
        authType = authType,
        customHeaderName = customHeaderName.trim(),
        secretKeyId = "comfy_server_$resolvedId",
        isActive = activate,
        capabilities = capabilities,
        lastCheckedAt = null,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun BackupDiscoverySiteItem.toDomainConfig(
        resolvedId: String,
        activate: Boolean,
    ): DiscoverySiteConfig = DiscoverySiteConfig(
        id = resolvedId,
        name = name.trim(),
        baseUrl = baseUrl.trim().trimEnd('/'),
        secretKeyId = "discovery_site_$resolvedId",
        nsfwEnabled = nsfwEnabled,
        blurNsfw = blurNsfw,
        isActive = activate,
        createdAt = createdAt,
        updatedAt = updatedAt,
        isNsfwSite = isNsfwSite,
        adapterType = adapterType.trim().ifBlank { DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE },
    )

    private fun serverFingerprint(baseUrl: String, alias: String): Pair<String, String> = Pair(
        normalizeUrl(baseUrl),
        alias.trim().lowercase(),
    )

    private fun siteFingerprint(baseUrl: String, name: String): Pair<String, String> = Pair(
        normalizeUrl(baseUrl),
        name.trim().lowercase(),
    )

    private fun effectiveTemplateContentFingerprint(template: WorkflowTemplate): String? =
        template.contentFingerprint?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()
            ?: DeduplicationEngine.computeContentFingerprint(template.apiPromptJson)?.lowercase()

    private fun templateFallbackFingerprint(template: WorkflowTemplate): Pair<String, String> = Pair(
        template.name.trim().lowercase(),
        template.apiPromptJson.trim(),
    )

    private fun normalizeUrl(raw: String): String =
        raw.trim().trimEnd('/').lowercase()

    companion object {
        private val exportJsonCodec = Json {
            prettyPrint = false
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

        private val importJsonCodec = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
