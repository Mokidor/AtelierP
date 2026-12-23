package com.mokidor.atelierp.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mokidor.atelierp.domain.model.PromptImage

/**
 * Room entity for a locally stored image belonging to a [PromptEntity].
 * Indexed on [promptId] for fast relation queries and [sourceRef] for idempotent
 * deduplication (e.g., `comfyui://<promptId>/<filename>`).
 */
@Entity(
    tableName = "prompt_images",
    foreignKeys = [
        ForeignKey(
            entity = PromptEntity::class,
            parentColumns = ["id"],
            childColumns = ["promptId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["promptId"]),
        Index(value = ["sourceRef"]),
    ],
)
data class PromptImageEntity(
    @PrimaryKey
    val id: String,
    val promptId: String,
    val localPath: String,
    val sourceRef: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val fileSize: Long = 0L,
    val isCover: Boolean = false,
    val createdAt: Long = 0L,
    val isNsfw: Boolean = false,
)

fun PromptImageEntity.toDomain(): PromptImage = PromptImage(
    id = id,
    promptId = promptId,
    localPath = localPath,
    sourceRef = sourceRef,
    width = width,
    height = height,
    fileSize = fileSize,
    isCover = isCover,
    createdAt = createdAt,
    isNsfw = isNsfw,
)

fun PromptImage.toEntity(): PromptImageEntity = PromptImageEntity(
    id = id,
    promptId = promptId,
    localPath = localPath,
    sourceRef = sourceRef,
    width = width,
    height = height,
    fileSize = fileSize,
    isCover = isCover,
    createdAt = createdAt,
    isNsfw = isNsfw,
)
