package com.mokidor.atelierp.domain.repository

import com.mokidor.atelierp.domain.model.WorkflowTemplate
import kotlinx.coroutines.flow.Flow

interface WorkflowTemplateRepository {
    fun observeTemplates(): Flow<List<WorkflowTemplate>>
    suspend fun getTemplateById(id: String): WorkflowTemplate?
    suspend fun saveTemplate(template: WorkflowTemplate): WorkflowTemplate
    suspend fun deleteTemplate(id: String)

    suspend fun findDuplicateByContent(
        apiPromptJson: String,
        excludeId: String? = null,
    ): WorkflowTemplate? = null
}
