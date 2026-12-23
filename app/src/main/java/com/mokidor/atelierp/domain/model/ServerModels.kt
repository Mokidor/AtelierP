package com.mokidor.atelierp.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ServerCapabilities(
    val supportsModelsEndpoint: Boolean = false,
    val supportsObjectInfo: Boolean = false,
    val supportsUserdata: Boolean = false,
    val supportsColabDownloader: Boolean = false,
    val colabDownloadDirs: List<String> = emptyList(),
)

@Serializable
data class ComfyServerConfig(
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

@Serializable
data class GpuDeviceInfo(
    val name: String,
    val type: String,
    val vramTotal: Long,
    val vramFree: Long,
    val torchVramTotal: Long = 0L,
    val torchVramFree: Long = 0L,
)

@Serializable
data class SystemStats(
    val os: String = "",
    val comfyuiVersion: String = "",
    val pythonVersion: String = "",
    val devices: List<GpuDeviceInfo> = emptyList(),
)

@Serializable
data class QueueStatus(
    val runningCount: Int = 0,
    val pendingCount: Int = 0,
    val runningPromptIds: List<String> = emptyList(),
    val pendingPromptIds: List<String> = emptyList(),
)

@Serializable
data class ServerResources(
    val diffusionModels: List<String> = emptyList(),
    val checkpoints: List<String> = emptyList(),
    val textEncoders: List<String> = emptyList(),
    val clips: List<String> = emptyList(),
    val vaes: List<String> = emptyList(),
    val loras: List<String> = emptyList(),
    val samplers: List<String> = emptyList(),
    val schedulers: List<String> = emptyList(),
    val clipTypes: List<String> = emptyList(),
    val controlnets: List<String> = emptyList(),
    val upscaleModels: List<String> = emptyList(),
    val clipVisions: List<String> = emptyList(),
    val embeddings: List<String> = emptyList(),
)

@Serializable
data class RemoteDownloadTask(
    val id: String,
    val url: String,
    val targetDir: String,
    val filename: String = "",
    val status: String = "",
    val progress: Float = 0f,
    val message: String = "",
)

data class ConnectionProbeResult(
    val systemStats: SystemStats,
    val capabilities: ServerCapabilities,
    val latencyMs: Long = 0L,
)
