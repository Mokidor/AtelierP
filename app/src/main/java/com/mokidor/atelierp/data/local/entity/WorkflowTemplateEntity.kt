package com.mokidor.atelierp.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mokidor.atelierp.domain.model.WorkflowTemplate

/**
 * Room entity for a user-saved custom ComfyUI API-format workflow template.
 */
@Entity(
    tableName = "workflow_templates",
    indices = [
        Index(value = ["updatedAt"]),
        Index(value = ["contentFingerprint"]),
    ],
)
data class WorkflowTemplateEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val description: String = "",
    val apiPromptJson: String,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val contentFingerprint: String? = null,
)

fun WorkflowTemplateEntity.toDomain(): WorkflowTemplate = WorkflowTemplate(
    id = id,
    name = name,
    description = description,
    apiPromptJson = apiPromptJson,
    createdAt = createdAt,
    updatedAt = updatedAt,
    contentFingerprint = contentFingerprint,
)

fun WorkflowTemplate.toEntity(): WorkflowTemplateEntity = WorkflowTemplateEntity(
    id = id,
    name = name,
    description = description,
    apiPromptJson = apiPromptJson,
    createdAt = createdAt,
    updatedAt = updatedAt,
    contentFingerprint = contentFingerprint?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
)
