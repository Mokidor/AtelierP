package com.mokidor.atelierp.data.repository

import com.mokidor.atelierp.data.local.dao.WorkflowTemplateDao
import com.mokidor.atelierp.data.local.entity.toDomain
import com.mokidor.atelierp.data.local.entity.toEntity
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.domain.parser.DeduplicationEngine
import com.mokidor.atelierp.domain.repository.WorkflowTemplateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class WorkflowTemplateRepositoryImpl(
    private val templateDao: WorkflowTemplateDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : WorkflowTemplateRepository {

    override fun observeTemplates(): Flow<List<WorkflowTemplate>> =
        templateDao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getTemplateById(id: String): WorkflowTemplate? =
        templateDao.getById(id)?.toDomain()

    override suspend fun saveTemplate(template: WorkflowTemplate): WorkflowTemplate {
        val now = clock()
        val resolvedId = template.id.trim().ifBlank { UUID.randomUUID().toString() }
        val existing = templateDao.getById(resolvedId)

        val resolvedCreatedAt = when {
            template.createdAt > 0L -> template.createdAt
            existing != null && existing.createdAt > 0L -> existing.createdAt
            else -> now
        }
        val resolvedUpdatedAt = when {
            existing == null && template.updatedAt > 0L -> template.updatedAt
            else -> now
        }

        val cleanJson = template.apiPromptJson.trim()
        val computedFingerprint = DeduplicationEngine.computeContentFingerprint(cleanJson)?.lowercase()

        val normalized = template.copy(
            id = resolvedId,
            name = template.name.trim(),
            description = template.description.trim(),
            apiPromptJson = cleanJson,
            createdAt = resolvedCreatedAt,
            updatedAt = resolvedUpdatedAt,
            contentFingerprint = computedFingerprint,
        )
        templateDao.upsert(normalized.toEntity())
        return normalized
    }

    override suspend fun deleteTemplate(id: String) {
        templateDao.deleteById(id)
    }

    override suspend fun findDuplicateByContent(
        apiPromptJson: String,
        excludeId: String?,
    ): WorkflowTemplate? {
        val targetFingerprint = DeduplicationEngine.computeContentFingerprint(apiPromptJson)
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val cleanExcludeId = excludeId?.trim()?.takeIf { it.isNotEmpty() }

        val indexedHit = templateDao.findByContentFingerprint(targetFingerprint)
            .firstOrNull { cleanExcludeId == null || it.id != cleanExcludeId }
        if (indexedHit != null) {
            return indexedHit.toDomain()
        }

        // Legacy fallback for pre-migration v1 rows whose contentFingerprint column is still NULL.
        return templateDao.getAllOnce()
            .asSequence()
            .filter { cleanExcludeId == null || it.id != cleanExcludeId }
            .filter { it.contentFingerprint.isNullOrBlank() }
            .firstOrNull { existing ->
                DeduplicationEngine.computeContentFingerprint(existing.apiPromptJson)
                    ?.equals(targetFingerprint, ignoreCase = true) == true
            }
            ?.toDomain()
    }
}
