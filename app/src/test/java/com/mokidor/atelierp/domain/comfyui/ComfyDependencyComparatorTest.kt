package com.mokidor.atelierp.domain.comfyui

import com.mokidor.atelierp.domain.model.DependencyCheckItem
import com.mokidor.atelierp.domain.model.DependencyInstallStatus
import com.mokidor.atelierp.domain.model.ModelSyncSummary
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import com.mokidor.atelierp.domain.model.ServerResources
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ComfyDependencyComparatorTest {

    @Test
    fun `detects INSTALLED across subdirs, case, stem fallback, checkpoints-diffusion_models, and text_encoders-clip`() {
        val server = ServerResources(
            diffusionModels = listOf("flux\\Z_Image_Turbo_BF16.safetensors"),
            checkpoints = listOf("sdxl/illustrious_v1.safetensors"),
            textEncoders = listOf("qwen/qwen_3_4b.safetensors"),
            clips = listOf("flux\\T5XXL_FP8_E4M3FN.safetensors"),
            vaes = listOf("ae.safetensors"),
            loras = listOf("styles/ink_wash.safetensors"),
            controlnets = listOf("union_cn.safetensors"),
            upscaleModels = listOf("4x-UltraSharp.pth"),
            clipVisions = listOf("clip_vision_h.safetensors"),
            embeddings = listOf("EasyNegative.pt"),
        )

        val resources = listOf(
            // DiffusionModel installed in diffusionModels with backslash & different case
            PromptResource(
                name = "z_image_turbo_bf16",
                fileName = "z_image_turbo_bf16.safetensors",
                type = "DiffusionModel",
                suggestedSubdir = "diffusion_models",
            ),
            // Cross-dir: resource expects diffusion_models, installed in checkpoints
            PromptResource(
                name = "illustrious_v1",
                fileName = "illustrious_v1.safetensors",
                type = "DiffusionModel",
                suggestedSubdir = "diffusion_models",
            ),
            // Cross-dir: resource expects checkpoints, installed in diffusionModels
            PromptResource(
                name = "z_image_turbo_bf16",
                fileName = "sub/z_image_turbo_bf16.safetensors",
                type = "Checkpoint",
                suggestedSubdir = "checkpoints",
            ),
            // text_encoders matched in server.textEncoders
            PromptResource(
                name = "qwen_3_4b",
                fileName = "qwen_3_4b.safetensors",
                type = "TextEncoder",
                suggestedSubdir = "text_encoders",
            ),
            // Cross-dir: text_encoders matched in server.clips
            PromptResource(
                name = "t5xxl_fp8_e4m3fn",
                fileName = "t5xxl_fp8_e4m3fn.safetensors",
                type = "TextEncoder",
                suggestedSubdir = "text_encoders",
            ),
            // Stem fallback (no extension on metadata resource)
            PromptResource(
                name = "ae",
                fileName = "",
                type = "VAE",
                suggestedSubdir = "vae",
            ),
            PromptResource(
                name = "ink_wash",
                fileName = "anime\\INK_WASH.safetensors",
                type = "LORA",
                suggestedSubdir = "loras",
            ),
            PromptResource(
                name = "union_cn",
                fileName = "union_cn.safetensors",
                type = "ControlNet",
                suggestedSubdir = "controlnet",
            ),
            PromptResource(
                name = "4x-UltraSharp",
                fileName = "4x-UltraSharp.pth",
                type = "Upscaler",
                suggestedSubdir = "upscale_models",
            ),
            PromptResource(
                name = "clip_vision_h",
                fileName = "clip_vision_h.safetensors",
                type = "CLIPVision",
                suggestedSubdir = "clip_vision",
            ),
            PromptResource(
                name = "EasyNegative",
                fileName = "",
                type = "TextualInversion",
                suggestedSubdir = "embeddings",
            ),
        )

        val summary = ComfyDependencyComparator.classify(resources, server, emptyList())
        assertEquals(resources.size, summary.alreadyInstalled.size)
        assertTrue(summary.alreadyQueued.isEmpty())
        assertTrue(summary.triggered.isEmpty())
        assertTrue(summary.unresolved.isEmpty())
        assertTrue(summary.isAllInstalled)
        assertEquals("flux\\Z_Image_Turbo_BF16.safetensors", summary.alreadyInstalled[0].matchedInstalledName)
        assertEquals("sdxl/illustrious_v1.safetensors", summary.alreadyInstalled[1].matchedInstalledName)
        assertEquals("flux\\T5XXL_FP8_E4M3FN.safetensors", summary.alreadyInstalled[4].matchedInstalledName)
        assertEquals("ae.safetensors", summary.alreadyInstalled[5].matchedInstalledName)
    }

    @Test
    fun `deduplicates active QUEUED tasks by basename or URL while allowing retry of failed or cancelled tasks`() {
        val activeTasks = listOf(
            RemoteDownloadTask(
                id = "task-active-1",
                url = "https://weights.example.org/clip_l.safetensors",
                targetDir = "text_encoders",
                filename = "clip_l.safetensors",
                status = "downloading",
            ),
            RemoteDownloadTask(
                id = "task-active-2",
                url = "https://weights.example.org/custom/download?id=42",
                targetDir = "loras",
                filename = "",
                status = "queued",
            ),
            RemoteDownloadTask(
                id = "task-failed",
                url = "https://weights.example.org/ae.safetensors",
                targetDir = "vae",
                filename = "ae.safetensors",
                status = "failed",
            ),
            RemoteDownloadTask(
                id = "task-cancelled",
                url = "https://weights.example.org/4x-UltraSharp.pth",
                targetDir = "upscale_models",
                filename = "4x-UltraSharp.pth",
                status = "cancelled",
            ),
            RemoteDownloadTask(
                id = "task-error",
                url = "https://weights.example.org/union_cn.safetensors",
                targetDir = "controlnet",
                filename = "union_cn.safetensors",
                status = "Error: timeout",
            ),
        )

        val resources = listOf(
            // Matched by basename against downloading task -> QUEUED
            PromptResource(
                name = "clip_l",
                fileName = "flux/CLIP_L.safetensors",
                type = "TextEncoder",
                downloadUrl = "https://mirror.example.org/clip_l.safetensors",
                suggestedSubdir = "text_encoders",
            ),
            // Matched by downloadUrl against queued task -> QUEUED
            PromptResource(
                name = "mystery_lora",
                fileName = "mystery_lora.safetensors",
                type = "LORA",
                downloadUrl = "https://weights.example.org/custom/download?id=42",
                suggestedSubdir = "loras",
            ),
            // Prior task failed -> MUST be MISSING_WITH_URL (retriable!)
            PromptResource(
                name = "ae",
                fileName = "ae.safetensors",
                type = "VAE",
                downloadUrl = "https://weights.example.org/ae.safetensors",
                suggestedSubdir = "vae",
            ),
            // Prior task cancelled -> MUST be MISSING_WITH_URL
            PromptResource(
                name = "4x-UltraSharp",
                fileName = "4x-UltraSharp.pth",
                type = "Upscaler",
                downloadUrl = "https://weights.example.org/4x-UltraSharp.pth",
                suggestedSubdir = "upscale_models",
            ),
            // Prior task errored and no URL -> UNRESOLVED
            PromptResource(
                name = "union_cn",
                fileName = "union_cn.safetensors",
                type = "ControlNet",
                downloadUrl = null,
                suggestedSubdir = "controlnet",
            ),
        )

        val summary = ComfyDependencyComparator.classify(
            resources = resources,
            serverResources = ServerResources(),
            activeTasks = activeTasks,
        )

        assertTrue(summary.alreadyInstalled.isEmpty())
        assertEquals(2, summary.alreadyQueued.size)
        assertEquals("task-active-1", summary.alreadyQueued[0].activeTaskId)
        assertEquals(DependencyInstallStatus.QUEUED, summary.alreadyQueued[0].status)
        assertEquals("task-active-2", summary.alreadyQueued[1].activeTaskId)

        assertEquals(2, summary.triggered.size)
        assertTrue(summary.triggered.all { it.status == DependencyInstallStatus.MISSING_WITH_URL })
        assertEquals(listOf("ae.safetensors", "4x-UltraSharp.pth"), summary.triggered.map { it.resource.fileName })

        assertEquals(1, summary.unresolved.size)
        assertEquals(DependencyInstallStatus.UNRESOLVED, summary.unresolved.single().status)
        assertEquals("union_cn.safetensors", summary.unresolved.single().resource.fileName)
        assertEquals(5, summary.allItems.size)

        assertTrue(ComfyDependencyComparator.isFailedStatus("failed"))
        assertTrue(ComfyDependencyComparator.isFailedStatus("ERROR"))
        assertTrue(ComfyDependencyComparator.isFailedStatus("cancelled"))
        assertTrue(ComfyDependencyComparator.isFailedStatus("aborted"))
        assertFalse(ComfyDependencyComparator.isFailedStatus("queued"))
        assertFalse(ComfyDependencyComparator.isFailedStatus("downloading"))
        assertFalse(ComfyDependencyComparator.isFailedStatus("completed"))
        assertFalse(ComfyDependencyComparator.isFailedStatus(""))
    }

    @Test
    fun `ModelSyncSummary formats crisp Chinese user summary messages for all states`() {
        val triggeredItems = listOf(
            DependencyCheckItem(
                resource = PromptResource(name = "z_turbo", fileName = "z_turbo.safetensors", type = "DiffusionModel"),
                subdir = "diffusion_models",
                displayTypeZh = "扩散模型",
                status = DependencyInstallStatus.MISSING_WITH_URL,
            ),
            DependencyCheckItem(
                resource = PromptResource(name = "qwen_3_4b", fileName = "qwen_3_4b.safetensors", type = "TextEncoder"),
                subdir = "text_encoders",
                displayTypeZh = "文本编码器",
                status = DependencyInstallStatus.MISSING_WITH_URL,
            ),
            DependencyCheckItem(
                resource = PromptResource(name = "ae", fileName = "ae.safetensors", type = "VAE"),
                subdir = "vae",
                displayTypeZh = "VAE",
                status = DependencyInstallStatus.MISSING_WITH_URL,
            ),
            DependencyCheckItem(
                resource = PromptResource(name = "ink", fileName = "ink.safetensors", type = "LORA"),
                subdir = "loras",
                displayTypeZh = "LoRA",
                status = DependencyInstallStatus.MISSING_WITH_URL,
            ),
        )
        val installedItem = DependencyCheckItem(
            resource = PromptResource(name = "clip_l", fileName = "clip_l.safetensors", type = "TextEncoder"),
            subdir = "text_encoders",
            displayTypeZh = "文本编码器",
            status = DependencyInstallStatus.INSTALLED,
            matchedInstalledName = "clip_l.safetensors",
        )

        val summary = ModelSyncSummary(
            alreadyInstalled = listOf(installedItem),
            triggered = triggeredItems,
        )
        assertEquals(
            "已收录原工作流；已自动下载 4 个缺失依赖（扩散模型/文本编码器/VAE/LoRA），1 个已安装",
            summary.toUserSummaryMessage(collectedWithWorkflow = true),
        )
        assertEquals(
            "已自动下载 4 个缺失依赖（扩散模型/文本编码器/VAE/LoRA），1 个已安装",
            summary.toUserSummaryMessage(collectedWithWorkflow = false),
        )

        val withQueuedAndUnresolved = summary.copy(
            alreadyQueued = listOf(
                DependencyCheckItem(
                    resource = PromptResource(name = "cn", fileName = "cn.safetensors", type = "ControlNet"),
                    subdir = "controlnet",
                    displayTypeZh = "ControlNet",
                    status = DependencyInstallStatus.QUEUED,
                    activeTaskId = "t1",
                ),
            ),
            unresolved = listOf(
                DependencyCheckItem(
                    resource = PromptResource(name = "private_lora", fileName = "private_lora.safetensors", type = "LORA"),
                    subdir = "loras",
                    displayTypeZh = "LoRA",
                    status = DependencyInstallStatus.UNRESOLVED,
                ),
            ),
        )
        assertEquals(
            "已收录原工作流；已自动下载 4 个缺失依赖（扩散模型/文本编码器/VAE/LoRA），1 个下载中，1 个已安装，1 个未解析",
            withQueuedAndUnresolved.toUserSummaryMessage(collectedWithWorkflow = true),
        )

        val skipped = ModelSyncSummary(skippedReason = "未连接活跃 ComfyUI 服务器")
        assertEquals(
            "已收录原工作流；未连接活跃 ComfyUI 服务器",
            skipped.toUserSummaryMessage(collectedWithWorkflow = true),
        )
        assertEquals(
            "未连接活跃 ComfyUI 服务器",
            skipped.toUserSummaryMessage(collectedWithWorkflow = false),
        )
    }
}
