package com.mokidor.atelierp.ui.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.mokidor.atelierp.domain.comfyui.DiscoveryContentFilterMatcher
import com.mokidor.atelierp.domain.comfyui.DiscoveryUrlBuilder
import com.mokidor.atelierp.domain.comfyui.ModelDirMapper
import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelFile
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryModelVersion
import com.mokidor.atelierp.domain.model.DiscoveryPeriod
import com.mokidor.atelierp.domain.model.DiscoverySiteCatalog
import com.mokidor.atelierp.domain.model.DiscoverySort
import com.mokidor.atelierp.domain.model.DuplicateResolutionAction
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.model.WorkflowFileClassifier
import com.mokidor.atelierp.domain.model.WorkflowFileInfo
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.domain.parser.WorkflowDependencyExtractor
import com.mokidor.atelierp.ui.theme.AtelierPMonoTextStyle
import java.util.Locale

@Composable
internal fun DiscoveryMediaSurface(
    url: String,
    isVideo: Boolean,
    isNsfw: Boolean,
    shouldBlur: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    mediaType: String = "",
    contentScale: ContentScale = ContentScale.Crop,
    showBlurLabel: Boolean = true,
) {
    val context = LocalContext.current
    val effectiveVideo = isVideo || DiscoveryUrlBuilder.isVideoMedia(mediaType, url)
    val effectiveBlur = isNsfw && shouldBlur

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        when {
            effectiveVideo -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceContainerHighest,
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayCircleOutline,
                            contentDescription = "视频预览",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(36.dp),
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = "视频预览",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
            url.isBlank() -> {
                Icon(
                    imageVector = Icons.Outlined.ImageNotSupported,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(32.dp),
                )
            }
            else -> {
                AsyncImage(
                    model = remember(url) {
                        ImageRequest.Builder(context)
                            .data(url)
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (effectiveBlur) Modifier.blur(20.dp) else Modifier),
                )
            }
        }

        if (effectiveBlur) {
            // Frosted veil ensures privacy even on API 26-30 where RenderEffect blur is unsupported.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                if (showBlurLabel) {
                    Surface(
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.86f),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.inverseOnSurface,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "隐私模糊",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ImageDetailBottomSheet(
    item: DiscoveryImageItem,
    globalBlurNsfw: Boolean,
    hideNsfw: Boolean = false,
    isPerformingAction: Boolean,
    actionProgressMessage: String? = null,
    collectedPromptId: String? = null,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
    onCollectOnly: () -> Unit,
    onCollectAndGenerate: () -> Unit,
    onOpenCollectedPrompt: (String) -> Unit = {},
    onRequestDeleteCollectedPrompt: (String) -> Unit = {},
    onFilterByBaseModel: (String) -> Unit = {},
    onFilterByAuthor: (String) -> Unit = {},
    onCopiedFeedback: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var localBlur by remember(item.id, globalBlurNsfw, hideNsfw) {
        mutableStateOf(if (hideNsfw) true else globalBlurNsfw)
    }
    val clipboard = LocalClipboardManager.current
    val isVideo = DiscoveryContentFilterMatcher.isVideo(item)
    val hasWorkflow = DiscoveryContentFilterMatcher.hasWorkflow(item)
    val effectiveBaseModel = remember(item.baseModel, item.meta?.baseModel) {
        item.baseModel.trim().ifBlank { item.meta?.baseModel?.trim().orEmpty() }
    }
    val workflowNodeCount = item.workflowNodeCount.takeIf { it > 0 }
        ?: item.meta?.workflowNodeCount
        ?: 0
    val parsedResources = remember(item) {
        val externalResources = MetaResourceExtractor.mergeResources(
            item.resources + item.meta?.resources.orEmpty() +
                item.meta?.loras.orEmpty().mapNotNull { lora ->
                    val name = lora.name.trim()
                    if (name.isEmpty()) {
                        null
                    } else {
                        PromptResource(
                            name = name,
                            type = "LORA",
                            weight = lora.strengthModel,
                            suggestedSubdir = ModelDirMapper.defaultDirForModelType("LORA"),
                        )
                    }
                },
        )
        val workflowApi = item.meta?.workflowApiJson?.takeIf { it.isNotBlank() }
        val workflowUi = item.meta?.workflowUiJson?.takeIf { it.isNotBlank() }
        val workflowDeps = if (workflowApi != null || workflowUi != null) {
            WorkflowDependencyExtractor.extract(
                workflowApiJson = workflowApi,
                workflowUiJson = workflowUi,
            )
        } else {
            emptyList()
        }
        WorkflowDependencyExtractor.mergeWithExternalResources(
            externalResources = externalResources,
            workflowResources = workflowDeps,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            // Preview container
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 220.dp, max = 380.dp)
                    .clip(RoundedCornerShape(16.dp)),
            ) {
                val aspect = if (item.width > 0 && item.height > 0) {
                    (item.width.toFloat() / item.height.toFloat()).coerceIn(0.65f, 1.85f)
                } else {
                    1f
                }
                DiscoveryMediaSurface(
                    url = item.url,
                    isVideo = isVideo,
                    isNsfw = item.isNsfw,
                    shouldBlur = if (hideNsfw) true else localBlur,
                    contentDescription = "作品预览",
                    mediaType = item.mediaType,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspect)
                        .heightIn(max = 380.dp),
                )

                // Top overlay badges
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (collectedPromptId != null) {
                        CollectedStatusBadge()
                    }
                    if (item.nsfwLevel.isNotBlank()) {
                        RatingPill(level = item.nsfwLevel, isNsfw = item.isNsfw)
                    }
                    if (isVideo) {
                        OverlayPill(text = "视频预览")
                    }
                    if (hasWorkflow) {
                        OverlayPill(
                            text = "含工作流",
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }

                // Local unblur toggle (disabled when hideNsfw safe mode is active)
                if (item.isNsfw && !hideNsfw) {
                    Surface(
                        onClick = { localBlur = !localBlur },
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = if (localBlur) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.inverseOnSurface,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (localBlur) "临时查看原图" else "恢复隐私模糊",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                            )
                        }
                    }
                }
            }

            // Creator, clickable baseModel, & stats row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (item.username.isNotBlank()) {
                            Surface(
                                onClick = { onFilterByAuthor(item.username) },
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = "@${item.username}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        } else {
                            Text(
                                text = "匿名创作者",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        if (effectiveBaseModel.isNotBlank()) {
                            Surface(
                                onClick = { onFilterByBaseModel(effectiveBaseModel) },
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = effectiveBaseModel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    val dimText = if (item.width > 0 && item.height > 0) {
                        "${item.width} × ${item.height}  ·  ID #${item.id}"
                    } else {
                        "ID #${item.id}"
                    }
                    Text(
                        text = dimText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FavoriteBorder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = formatCompactCount(item.statsLikes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            if (collectedPromptId != null) {
                CollectedEntryBanner(
                    enabled = !isPerformingAction,
                    onOpen = { onOpenCollectedPrompt(collectedPromptId) },
                    onDelete = { onRequestDeleteCollectedPrompt(collectedPromptId) },
                )
            }

            // Original ComfyUI Workflow Summary Card
            if (hasWorkflow) {
                WorkflowSummaryBanner(
                    nodeCount = workflowNodeCount,
                    hasApiJson = !item.meta?.workflowApiJson.isNullOrBlank(),
                    hasUiJson = !item.meta?.workflowUiJson.isNullOrBlank(),
                )
            }

            // Full Workflow Dependencies Preview (all 8 ComfyUI model categories)
            if (parsedResources.isNotEmpty()) {
                ParsedResourcesSection(resources = parsedResources)
            }

            // Metadata blocks
            MetadataDetailsSection(
                meta = item.meta,
                isVideo = isVideo,
                onCopyText = { label, text ->
                    clipboard.setText(AnnotatedString(text))
                    onCopiedFeedback("已复制$label")
                },
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            if (isPerformingAction && !actionProgressMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = actionProgressMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            // Action buttons
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onCollectAndGenerate,
                    enabled = !isPerformingAction,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 13.dp),
                ) {
                    if (isPerformingAction) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = actionProgressMessage ?: "正在补拉工作流并解析依赖…",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("收录并用原工作流生图")
                    }
                }

                FilledTonalButton(
                    onClick = onCollectOnly,
                    enabled = !isPerformingAction,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BookmarkAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isVideo) {
                            "收录（元数据 + 全量依赖 + 原工作流）"
                        } else {
                            "收录（含原图 + 全量依赖 + 原工作流）"
                        },
                    )
                }
            }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }
    }
}

@Composable
private fun CollectedEntryBanner(
    enabled: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        color = BadgeCollectedTeal.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BadgeCollectedTeal.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = BadgeCollectedTeal,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "该作品已收录至本地提示词库",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onOpen,
                    enabled = enabled,
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("查看已收录", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onDelete,
                    enabled = enabled,
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("删除已收录条目", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun WorkflowSummaryBanner(
    nodeCount: Int,
    hasApiJson: Boolean,
    hasUiJson: Boolean,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Outlined.AccountTree,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (nodeCount > 0) {
                            "原 ComfyUI 工作流 · $nodeCount 节点"
                        } else {
                            "原 ComfyUI 工作流"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (hasApiJson) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(5.dp),
                        ) {
                            Text(
                                text = "API",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (hasUiJson) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(5.dp),
                        ) {
                            Text(
                                text = "UI",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                Text(
                    text = "收录后自动保存完整工作流 JSON，并自动检测与下载 ComfyUI 缺失依赖。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun ParsedResourcesSection(
    resources: List<PromptResource>,
) {
    val hasMissingUrls = remember(resources) {
        resources.any { it.downloadUrl.isNullOrBlank() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "工作流与模型依赖（${resources.size}）",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (hasMissingUrls) {
                Text(
                    text = "收录时自动反查与同步缺失依赖",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            resources.forEach { res ->
                val displayName = res.name.trim()
                    .ifBlank { res.fileName.trim() }
                    .ifBlank { res.modelVersionId?.let { "Version #$it" } ?: "未知依赖" }
                val canonicalSubdir = res.suggestedSubdir?.takeIf { it.isNotBlank() }
                    ?.let(ModelDirMapper::normalizeSubdir)
                    ?: ModelDirMapper.normalizeSubdir(res.type)
                    ?: res.suggestedSubdir?.trim().orEmpty()
                val typeLabelZh = ModelDirMapper.displayTypeZh(res.type, res.suggestedSubdir)
                val (badgeBg, badgeFg) = dependencyCategoryBadgeColors(canonicalSubdir)

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subInfo = buildList {
                                if (res.fileName.isNotBlank() && res.fileName != displayName) {
                                    add(res.fileName)
                                }
                                if (canonicalSubdir.isNotBlank()) {
                                    add("models/$canonicalSubdir")
                                }
                                if (!res.downloadUrl.isNullOrBlank()) {
                                    add("含直链")
                                } else if (!res.modelVersionId.isNullOrBlank()) {
                                    add("Version #${res.modelVersionId}")
                                } else if (!res.hash.isNullOrBlank()) {
                                    add("Hash ${res.hash.take(10)}")
                                }
                            }.joinToString(" · ")
                            if (subInfo.isNotBlank()) {
                                Text(
                                    text = subInfo,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            res.weight?.let { weight ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = String.format(Locale.US, "×%.2f", weight),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Surface(
                                color = badgeBg,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = typeLabelZh,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = badgeFg,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun dependencyCategoryBadgeColors(canonicalSubdir: String): Pair<Color, Color> = when (canonicalSubdir) {
    "checkpoints", "diffusion_models" ->
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    "text_encoders", "clip_vision" ->
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    "loras" ->
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    "vae" ->
        BadgeCollectedTeal.copy(alpha = 0.16f) to BadgeCollectedTeal
    "controlnet" ->
        FilterAmber.copy(alpha = 0.2f) to Color(0xFF92400E)
    "upscale_models" ->
        BadgeImportedBlue.copy(alpha = 0.16f) to BadgeImportedBlue
    else ->
        MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ModelDetailBottomSheet(
    model: DiscoveryModelItem,
    globalBlurNsfw: Boolean,
    hideNsfw: Boolean = false,
    activeComfyServer: ComfyServerConfig?,
    isPerformingAction: Boolean,
    collectedPromptId: String? = null,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
    onCollectSamplePrompt: (DiscoveryModelVersion, DiscoveryImageItem?) -> Unit,
    onPushRemoteDownload: (DiscoveryModelVersion, DiscoveryModelFile, String) -> Unit,
    onOpenCollectedPrompt: (String) -> Unit = {},
    onRequestDeleteCollectedPrompt: (String) -> Unit = {},
    onOpenExampleImages: (String) -> Unit = {},
    onFilterByBaseModel: (String) -> Unit = {},
    onFilterByAuthor: (String) -> Unit = {},
    onFilterByTag: (String) -> Unit = {},
    onOpenSettings: () -> Unit,
    onCopiedFeedback: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    var selectedVersionIdx by remember(model.id) { mutableIntStateOf(0) }
    val version = model.versions.getOrNull(selectedVersionIdx)
    val visiblePreviews = remember(version?.previewImages, hideNsfw) {
        val raw = version?.previewImages.orEmpty()
        if (hideNsfw) raw.filterNot { it.isNsfw } else raw
    }
    val hiddenNsfwPreviewCount = ((version?.previewImages?.size ?: 0) - visiblePreviews.size).coerceAtLeast(0)
    val initialPreviewIdx = remember(model.id, model.selectedPreview, selectedVersionIdx, visiblePreviews) {
        val target = if (selectedVersionIdx == 0) model.selectedPreview else null
        if (target == null || visiblePreviews.isEmpty()) {
            0
        } else {
            visiblePreviews.indexOfFirst {
                (target.id.isNotBlank() && it.id == target.id) || it.url == target.url
            }.takeIf { it >= 0 } ?: 0
        }
    }
    var selectedPreviewIdx by remember(model.id, selectedVersionIdx, initialPreviewIdx, hideNsfw) {
        mutableIntStateOf(initialPreviewIdx)
    }
    var localBlur by remember(model.id, globalBlurNsfw, hideNsfw) {
        mutableStateOf(if (hideNsfw) true else globalBlurNsfw)
    }

    val availableDirs = activeComfyServer?.capabilities?.colabDownloadDirs.orEmpty()
    val primaryFileName = remember(version) {
        version?.files?.firstOrNull { it.primary }?.name
            ?: version?.files?.firstOrNull()?.name.orEmpty()
    }
    val defaultResolvedDir = remember(model.type, model.name, version?.baseModel, primaryFileName, availableDirs) {
        ModelDirMapper.resolveTargetDir(
            modelType = model.type,
            availableDirs = availableDirs,
            fileName = primaryFileName,
            modelName = model.name,
            baseModel = version?.baseModel.orEmpty(),
        )
    }
    var selectedTargetDir by remember(model.id, selectedVersionIdx, defaultResolvedDir) {
        mutableStateOf(defaultResolvedDir)
    }
    var dirMenuExpanded by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            // Model Header
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (collectedPromptId != null) {
                        CollectedStatusBadge()
                    }
                    if (model.type.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = model.type,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    version?.baseModel?.takeIf { it.isNotBlank() }?.let { bm ->
                        Surface(
                            onClick = { onFilterByBaseModel(bm) },
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = bm,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    if (model.nsfw) {
                        RatingPill(level = model.nsfwLevel.ifBlank { "NSFW" }, isNsfw = true)
                    }
                }

                Text(
                    text = model.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    ) {
                        if (model.creatorName.isNotBlank()) {
                            Surface(
                                onClick = { onFilterByAuthor(model.creatorName) },
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(7.dp),
                            ) {
                                Text(
                                    text = "@${model.creatorName}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.align(Alignment.CenterVertically),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatCompactCount(model.downloadCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (model.rating > 0.0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.align(Alignment.CenterVertically),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.StarOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.tertiary,
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f", model.rating),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { onOpenExampleImages(model.id) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("示例图", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (model.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        model.tags.take(8).forEach { tag ->
                            val cleanTag = tag.trim()
                            if (cleanTag.isNotEmpty()) {
                                Surface(
                                    onClick = { onFilterByTag(cleanTag) },
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    shape = RoundedCornerShape(7.dp),
                                ) {
                                    Text(
                                        text = "#$cleanTag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Version selector
            if (model.versions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "模型版本",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(model.versions) { idx, ver ->
                            FilterChip(
                                selected = idx == selectedVersionIdx,
                                onClick = { selectedVersionIdx = idx },
                                label = {
                                    Text(
                                        text = ver.name.ifBlank { "v${idx + 1}" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (version != null) {
                // Trigger words
                if (version.trainedWords.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "触发词（点击复制）",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            TextButton(
                                onClick = {
                                    val allWords = version.trainedWords.joinToString(", ")
                                    clipboard.setText(AnnotatedString(allWords))
                                    onCopiedFeedback("已复制全部触发词")
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("复制全部", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            version.trainedWords.forEach { word ->
                                AssistChip(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(word))
                                        onCopiedFeedback("已复制触发词：$word")
                                    },
                                    label = {
                                        Text(
                                            text = word,
                                            style = AtelierPMonoTextStyle,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.ContentCopy,
                                            contentDescription = "复制",
                                            modifier = Modifier.size(14.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                // Preview gallery & sample prompt collection (filtered strictly by hideNsfw)
                val safePreviewIdx = selectedPreviewIdx.coerceIn(0, (visiblePreviews.size - 1).coerceAtLeast(0))
                val selectedPreview = visiblePreviews.getOrNull(safePreviewIdx)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "示例预览（${visiblePreviews.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!hideNsfw && visiblePreviews.any { it.isNsfw }) {
                            TextButton(
                                onClick = { localBlur = !localBlur },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Icon(
                                    imageVector = if (localBlur) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (localBlur) "临时解除模糊" else "恢复模糊",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        } else if (hideNsfw && hiddenNsfwPreviewCount > 0) {
                            Text(
                                text = "已隐藏 $hiddenNsfwPreviewCount 张 NSFW 预览",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (visiblePreviews.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(visiblePreviews) { idx, preview ->
                                val isSelected = idx == safePreviewIdx
                                Box(
                                    modifier = Modifier
                                        .size(width = 112.dp, height = 148.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                        .clickable { selectedPreviewIdx = idx },
                                ) {
                                    DiscoveryMediaSurface(
                                        url = preview.url,
                                        isVideo = preview.isVideo,
                                        isNsfw = preview.isNsfw,
                                        shouldBlur = if (hideNsfw) true else localBlur,
                                        contentDescription = "示例 ${idx + 1}",
                                        mediaType = preview.mediaType,
                                        showBlurLabel = false,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }

                        selectedPreview?.meta?.positivePrompt?.takeIf { it.isNotBlank() }?.let { samplePrompt ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = samplePrompt,
                                    style = AtelierPMonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }

                    FilledTonalButton(
                        onClick = { onCollectSamplePrompt(version, selectedPreview) },
                        enabled = !isPerformingAction,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (isPerformingAction) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("正在收录…")
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.BookmarkAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("收录示例提示词")
                        }
                    }

                    if (collectedPromptId != null) {
                        CollectedEntryBanner(
                            enabled = !isPerformingAction,
                            onOpen = { onOpenCollectedPrompt(collectedPromptId) },
                            onDelete = { onRequestDeleteCollectedPrompt(collectedPromptId) },
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                // ComfyUI Remote Download section
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "推送到 ComfyUI 远程下载",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    when {
                        activeComfyServer == null -> {
                            ServerGuideBanner(
                                message = "尚未配置激活的 ComfyUI 服务器，配置后可一键推送模型至远端目录下载。",
                                actionLabel = "前往配置",
                                onAction = onOpenSettings,
                            )
                        }
                        !activeComfyServer.capabilities.supportsColabDownloader -> {
                            ServerGuideBanner(
                                message = "当前服务器「${activeComfyServer.alias}」未探测到远程下载扩展能力。请先在设置中测试连接或确认服务端已安装兼容下载扩展。",
                                actionLabel = "检查服务器",
                                onAction = onOpenSettings,
                            )
                        }
                        else -> {
                            // Directory mapping pill with optional override menu
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "目标服务器：${activeComfyServer.alias}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Box {
                                    Surface(
                                        onClick = { if (availableDirs.isNotEmpty()) dirMenuExpanded = true },
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Folder,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Text(
                                                text = "目录：$selectedTargetDir",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = dirMenuExpanded,
                                        onDismissRequest = { dirMenuExpanded = false },
                                    ) {
                                        availableDirs.forEach { dir ->
                                            DropdownMenuItem(
                                                text = { Text(dir) },
                                                onClick = {
                                                    selectedTargetDir = dir
                                                    dirMenuExpanded = false
                                                },
                                            )
                                        }
                                    }
                                }
                            }

                            val files = version.files.ifEmpty {
                                if (version.downloadUrl.isNotBlank()) {
                                    listOf(
                                        DiscoveryModelFile(
                                            id = version.id,
                                            name = "${model.name}_${version.name}",
                                            downloadUrl = version.downloadUrl,
                                            sizeKb = 0.0,
                                            primary = true,
                                        ),
                                    )
                                } else {
                                    emptyList()
                                }
                            }

                            if (files.isEmpty()) {
                                Text(
                                    text = "该版本未提供可下载文件链接。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                files.forEach { file ->
                                    RemoteModelFileCard(
                                        file = file,
                                        targetDir = selectedTargetDir,
                                        enabled = !isPerformingAction,
                                        onPushDownload = {
                                            onPushRemoteDownload(version, file, selectedTargetDir)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun WorkflowDetailBottomSheet(
    model: DiscoveryModelItem,
    globalBlurNsfw: Boolean,
    hideNsfw: Boolean = false,
    activeComfyServer: ComfyServerConfig?,
    isPerformingAction: Boolean,
    actionProgressMessage: String? = null,
    collectedPromptId: String? = null,
    importedRemoteWorkflows: List<ComfyRemoteWorkflowInfo> = emptyList(),
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
    onImportToComfyUi: (DiscoveryModelVersion, DiscoveryModelFile) -> Unit,
    onCollectWorkflowToLibrary: (DiscoveryModelVersion, DiscoveryModelFile) -> Unit = { _, _ -> },
    onSaveAsLocalTemplate: (DiscoveryModelVersion, DiscoveryModelFile) -> Unit,
    onOpenCollectedPrompt: (String) -> Unit = {},
    onRequestDeleteCollectedPrompt: (String) -> Unit = {},
    onRequestDeleteRemoteWorkflow: (fileName: String) -> Unit = {},
    onOpenExampleImages: (String) -> Unit = {},
    onFilterByBaseModel: (String) -> Unit = {},
    onFilterByAuthor: (String) -> Unit = {},
    onFilterByTag: (String) -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedVersionIdx by remember(model.id) { mutableIntStateOf(0) }
    val version = model.versions.getOrNull(selectedVersionIdx)
    val workflowFileInfo = remember(model) { WorkflowFileClassifier.inspect(model) }
    val coverPreview = remember(model, version, selectedVersionIdx, hideNsfw) {
        val candidates = buildList {
            if (selectedVersionIdx == 0) model.selectedPreview?.let(::add)
            version?.previewImages?.let(::addAll)
            model.versions.firstOrNull()?.previewImages?.let(::addAll)
        }
        if (hideNsfw) {
            if (model.nsfw) null else candidates.firstOrNull { !it.isNsfw }
        } else {
            candidates.firstOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            if (coverPreview != null) {
                DiscoveryMediaSurface(
                    url = coverPreview.url,
                    isVideo = coverPreview.isVideo,
                    isNsfw = coverPreview.isNsfw || model.nsfw,
                    shouldBlur = if (hideNsfw) true else globalBlurNsfw,
                    contentDescription = model.name,
                    mediaType = coverPreview.mediaType,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(14.dp)),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (collectedPromptId != null) {
                        CollectedStatusBadge()
                    }
                    if (importedRemoteWorkflows.isNotEmpty()) {
                        ImportedComfyStatusBadge()
                    }
                    WorkflowFileTypeBadge(fileInfo = workflowFileInfo)
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = if (model.type.equals("ComfyWorkflows", ignoreCase = true)) {
                                "ComfyWorkflows"
                            } else {
                                "ComfyUI 工作流"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    version?.baseModel?.takeIf { it.isNotBlank() }?.let { bm ->
                        Surface(
                            onClick = { onFilterByBaseModel(bm) },
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = bm,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Text(
                    text = model.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    ) {
                        if (model.creatorName.isNotBlank()) {
                            Surface(
                                onClick = { onFilterByAuthor(model.creatorName) },
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(7.dp),
                            ) {
                                Text(
                                    text = "@${model.creatorName}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Text(
                            text = "下载 ${formatCompactCount(model.downloadCount)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                    }

                    OutlinedButton(
                        onClick = { onOpenExampleImages(model.id) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("示例图", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (model.tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        model.tags.take(8).forEach { tag ->
                            val cleanTag = tag.trim()
                            if (cleanTag.isNotEmpty()) {
                                Surface(
                                    onClick = { onFilterByTag(cleanTag) },
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    shape = RoundedCornerShape(7.dp),
                                ) {
                                    Text(
                                        text = "#$cleanTag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (collectedPromptId != null) {
                CollectedEntryBanner(
                    enabled = !isPerformingAction,
                    onOpen = { onOpenCollectedPrompt(collectedPromptId) },
                    onDelete = { onRequestDeleteCollectedPrompt(collectedPromptId) },
                )
            }

            if (importedRemoteWorkflows.isNotEmpty()) {
                ImportedRemoteWorkflowsBanner(
                    serverAlias = activeComfyServer?.alias.orEmpty(),
                    files = importedRemoteWorkflows,
                    enabled = !isPerformingAction,
                    onDeleteFile = onRequestDeleteRemoteWorkflow,
                )
            }

            if (model.versions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "工作流版本",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(model.versions) { idx, ver ->
                            FilterChip(
                                selected = idx == selectedVersionIdx,
                                onClick = { selectedVersionIdx = idx },
                                label = { Text(ver.name.ifBlank { "v${idx + 1}" }) },
                            )
                        }
                    }
                }
            }

            // Target server status
            if (activeComfyServer == null) {
                ServerGuideBanner(
                    message = "尚未选择激活的 ComfyUI 服务器。请先在「站点与服务器管理」中配置服务器以直接导入工作流。",
                    actionLabel = "选择服务器",
                    onAction = onOpenSettings,
                )
            } else {
                val userdataStatus = when {
                    activeComfyServer.capabilities.supportsUserdata ->
                        "已支持 Userdata 接口（可直接上传至 workflows/）"
                    activeComfyServer.lastCheckedAt == null ->
                        "尚未探测能力，点击导入时将直接尝试上传"
                    else ->
                        "上次探测未发现 /api/userdata 接口，上传可能会被拒绝"
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudUpload,
                            contentDescription = null,
                            tint = if (activeComfyServer.capabilities.supportsUserdata) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "目标服务器：${activeComfyServer.alias}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = userdataStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (isPerformingAction && !actionProgressMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = actionProgressMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            if (version != null) {
                val jsonFiles = remember(version) {
                    val all = version.files
                    val onlyJson = all.filter { it.name.endsWith(".json", ignoreCase = true) }
                    when {
                        onlyJson.isNotEmpty() -> onlyJson
                        all.isNotEmpty() -> all
                        version.downloadUrl.isNotBlank() -> listOf(
                            DiscoveryModelFile(
                                id = version.id,
                                name = "${model.name}.json",
                                downloadUrl = version.downloadUrl,
                                sizeKb = 0.0,
                                primary = true,
                            ),
                        )
                        else -> emptyList()
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "工作流文件（${jsonFiles.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    if (jsonFiles.isEmpty()) {
                        Text(
                            text = "该版本暂无可下载的工作流文件。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        jsonFiles.forEach { file ->
                            WorkflowFileCard(
                                file = file,
                                activeComfyServer = activeComfyServer,
                                isPerformingAction = isPerformingAction,
                                onImportToComfyUi = { onImportToComfyUi(version, file) },
                                onCollectToLibrary = { onCollectWorkflowToLibrary(version, file) },
                                onSaveAsLocalTemplate = { onSaveAsLocalTemplate(version, file) },
                            )
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "提示：社区工作流多为界面图格式（nodes/links），可直接导入 ComfyUI 服务器浏览器打开；若为 API 格式，也可保存为本地生图模板。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataDetailsSection(
    meta: ParsedMetadata?,
    isVideo: Boolean,
    onCopyText: (label: String, text: String) -> Unit,
) {
    if (meta == null || meta.isEmpty) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (isVideo) {
                    "该视频条目未附带生成参数，收录后将保留页面来源链接。"
                } else {
                    "该条目接口未返回完整生成参数；点击收录时将自动尝试从原图 PNG 元数据块补充解析。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (meta.positivePrompt.isNotBlank()) {
            PromptTextBlock(
                title = "正向提示词",
                content = meta.positivePrompt,
                onCopy = { onCopyText("正向提示词", meta.positivePrompt) },
            )
        }
        if (meta.negativePrompt.isNotBlank()) {
            PromptTextBlock(
                title = "负向提示词",
                content = meta.negativePrompt,
                onCopy = { onCopyText("负向提示词", meta.negativePrompt) },
            )
        }

        val paramItems = buildList {
            if (meta.baseModel.isNotBlank()) add("底模" to meta.baseModel)
            if (meta.sampler.isNotBlank()) add("采样器" to meta.sampler)
            if (meta.scheduler.isNotBlank()) add("调度器" to meta.scheduler)
            meta.steps?.let { add("步数" to it.toString()) }
            meta.cfg?.let { add("CFG" to formatCfg(it)) }
            if (meta.seed.isNotBlank()) add("Seed" to meta.seed)
            if (meta.width != null && meta.height != null) {
                add("尺寸" to "${meta.width}×${meta.height}")
            }
        }

        if (paramItems.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "采样与模型参数",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    paramItems.forEach { (label, value) ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (meta.loras.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "LoRA 列表",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    meta.loras.forEach { lora ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Layers,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "${lora.name} (${String.format(Locale.US, "%.2f", lora.strengthModel)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptTextBlock(
    title: String,
    content: String,
    onCopy: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "复制$title",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            SelectionContainer {
                Text(
                    text = content,
                    style = AtelierPMonoTextStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun RemoteModelFileCard(
    file: DiscoveryModelFile,
    targetDir: String,
    enabled: Boolean,
    onPushDownload: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = file.name.ifBlank { "模型文件" },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (file.sizeKb > 0) {
                            Text(
                                text = formatFileSizeKb(file.sizeKb),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = "→ $targetDir",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (file.primary) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "主文件",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Button(
                onClick = onPushDownload,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudDownload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("推送到 ComfyUI 远程下载")
            }
        }
    }
}

@Composable
private fun WorkflowFileCard(
    file: DiscoveryModelFile,
    activeComfyServer: ComfyServerConfig?,
    isPerformingAction: Boolean,
    onImportToComfyUi: () -> Unit,
    onCollectToLibrary: () -> Unit,
    onSaveAsLocalTemplate: () -> Unit,
) {
    val isJsonFile = remember(file.name, file.downloadUrl) {
        val nameLower = file.name.trim().lowercase()
        val urlPath = file.downloadUrl.trim().substringBefore('#').substringBefore('?').lowercase()
        nameLower.endsWith(".json") || urlPath.endsWith(".json") || (nameLower.isEmpty() && !urlPath.endsWith(".zip"))
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name.ifBlank { "workflow.json" },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (file.sizeKb > 0) {
                        Text(
                            text = formatFileSizeKb(file.sizeKb),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (file.primary) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "主文件",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onImportToComfyUi,
                    enabled = activeComfyServer != null && !isPerformingAction,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    if (isPerformingAction) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在处理…")
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (activeComfyServer != null) {
                                "导入到「${activeComfyServer.alias}」"
                            } else {
                                "导入到当前 ComfyUI 服务器"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isJsonFile) {
                    FilledTonalButton(
                        onClick = onCollectToLibrary,
                        enabled = !isPerformingAction,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "收入提示词库（解析依赖 + 自动补齐）",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onSaveAsLocalTemplate,
                    enabled = !isPerformingAction,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("保存为本地模板")
                }
            }
        }
    }
}

@Composable
private fun ServerGuideBanner(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onAction,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(actionLabel)
            }
        }
    }
}

@Composable
internal fun RatingPill(
    level: String,
    isNsfw: Boolean,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (isNsfw) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
    } else {
        MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.78f)
    }
    val fgColor = if (isNsfw) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.inverseOnSurface
    }
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Text(
            text = level,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fgColor,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun OverlayPill(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.78f),
    contentColor: Color = MaterialTheme.colorScheme.inverseOnSurface,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

internal val FilterEmerald = Color(0xFF10B981)
internal val FilterAmber = Color(0xFFF59E0B)
internal val FilterIndigo = Color(0xFF6366F1)
internal val BadgeCollectedTeal = Color(0xFF0D9488)
internal val BadgeImportedBlue = Color(0xFF4F46E5)

@Composable
internal fun CollectedStatusBadge(
    modifier: Modifier = Modifier,
) {
    CompactBadgePill(
        text = "已收录",
        icon = Icons.Outlined.CheckCircle,
        containerColor = BadgeCollectedTeal.copy(alpha = 0.94f),
        contentColor = Color.White,
        modifier = modifier,
    )
}

@Composable
internal fun ImportedComfyStatusBadge(
    modifier: Modifier = Modifier,
) {
    CompactBadgePill(
        text = "已导入 ComfyUI",
        icon = Icons.Outlined.CloudDone,
        containerColor = BadgeImportedBlue.copy(alpha = 0.94f),
        contentColor = Color.White,
        modifier = modifier,
    )
}

@Composable
private fun ImportedRemoteWorkflowsBanner(
    serverAlias: String,
    files: List<ComfyRemoteWorkflowInfo>,
    enabled: Boolean,
    onDeleteFile: (String) -> Unit,
) {
    Surface(
        color = BadgeImportedBlue.copy(alpha = 0.11f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, BadgeImportedBlue.copy(alpha = 0.42f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudDone,
                    contentDescription = null,
                    tint = BadgeImportedBlue,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (serverAlias.isNotBlank()) {
                        "已导入至 ComfyUI「$serverAlias」"
                    } else {
                        "已导入至当前 ComfyUI 服务器"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            files.forEach { file ->
                val leafName = file.name.ifBlank { file.path.substringAfterLast('/') }
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        ) {
                            Text(
                                text = leafName,
                                style = AtelierPMonoTextStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (file.sizeBytes > 0L) {
                                Text(
                                    text = formatFileSizeKb(file.sizeBytes / 1024.0),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(
                            onClick = { onDeleteFile(leafName) },
                            enabled = enabled,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("删除云端工作流", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DuplicateCollectConflictDialog(
    pending: PendingCollectDuplicate,
    onResolve: (DuplicateResolutionAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val existing = pending.match.existingPrompt
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = "提示词库中已存在重复条目",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "匹配依据：${pending.match.reason.displayLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = existing.title.ifBlank { "未命名条目" },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val existingMeta = buildList {
                            if (existing.baseModel.isNotBlank()) add(existing.baseModel)
                            if (!existing.workflowApiJson.isNullOrBlank() || !existing.workflowUiJson.isNullOrBlank()) {
                                add("含原工作流")
                            }
                            if (existing.resources.isNotEmpty()) add("${existing.resources.size} 项依赖")
                        }.joinToString(" · ")
                        if (existingMeta.isNotBlank()) {
                            Text(
                                text = existingMeta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onResolve(DuplicateResolutionAction.OPEN_EXISTING) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (pending.thenGenerate) "使用已有条目去生图" else "打开已有条目")
                    }

                    FilledTonalButton(
                        onClick = { onResolve(DuplicateResolutionAction.OVERWRITE_AND_ENRICH) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("覆盖更新已有条目并补全工作流与依赖")
                    }

                    OutlinedButton(
                        onClick = { onResolve(DuplicateResolutionAction.DELETE_EXISTING) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("删除已有条目")
                    }

                    OutlinedButton(
                        onClick = { onResolve(DuplicateResolutionAction.INSERT_AS_NEW) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("仍要作为新条目收录")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun RemoteWorkflowConflictDialog(
    pending: PendingRemoteWorkflowConflict,
    isPerformingAction: Boolean,
    onForceOverwrite: () -> Unit,
    onDeleteRemoteFile: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val existingFiles = pending.conflict.existingFiles
    val primaryFileToDelete = existingFiles.firstOrNull()?.let { file ->
        file.name.ifBlank { file.path.substringAfterLast('/') }
    } ?: pending.conflict.targetFileName

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.CloudDone,
                contentDescription = null,
                tint = BadgeImportedBlue,
            )
        },
        title = {
            Text(
                text = "工作流已存在于 ComfyUI",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "服务器「${pending.server.alias}」的 workflows/ 目录中已存在同一来源或同名的工作流文件，默认禁止静默覆盖。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "目标文件：${pending.conflict.targetFileName}",
                            style = AtelierPMonoTextStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (existingFiles.isNotEmpty()) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            )
                            Text(
                                text = "已存在的云端文件（${existingFiles.size}）：",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            existingFiles.forEach { file ->
                                val leaf = file.name.ifBlank { file.path.substringAfterLast('/') }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (file.sizeBytes > 0L) {
                                            "$leaf (${formatFileSizeKb(file.sizeBytes / 1024.0)})"
                                        } else {
                                            leaf
                                        },
                                        style = AtelierPMonoTextStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (existingFiles.size > 1) {
                                        IconButton(
                                            onClick = { onDeleteRemoteFile(leaf) },
                                            enabled = !isPerformingAction,
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = "删除 $leaf",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onForceOverwrite,
                        enabled = !isPerformingAction,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("强制覆盖重导")
                    }

                    OutlinedButton(
                        onClick = { onDeleteRemoteFile(primaryFileToDelete) },
                        enabled = !isPerformingAction,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("从 ComfyUI 删除该工作流")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun ContentFeatureBadgeStack(
    hasWorkflow: Boolean,
    hasPrompt: Boolean,
    loraCount: Int,
    isVideo: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!hasWorkflow && !hasPrompt && loraCount <= 0 && !isVideo) return

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (hasWorkflow) {
            CompactBadgePill(
                text = "含工作流",
                icon = Icons.Outlined.AccountTree,
                containerColor = FilterEmerald.copy(alpha = 0.92f),
                contentColor = Color.White,
            )
        }
        if (hasPrompt) {
            CompactBadgePill(
                text = "含 Prompt",
                icon = Icons.Outlined.Description,
                containerColor = FilterAmber.copy(alpha = 0.92f),
                contentColor = Color(0xFF1F1600),
            )
        }
        if (loraCount > 0) {
            CompactBadgePill(
                text = "$loraCount LoRA",
                icon = Icons.Outlined.Layers,
                containerColor = FilterIndigo.copy(alpha = 0.92f),
                contentColor = Color.White,
            )
        }
        if (isVideo) {
            CompactBadgePill(
                text = "视频",
                icon = Icons.Outlined.Videocam,
                containerColor = Color.Black.copy(alpha = 0.78f),
                contentColor = Color.White,
            )
        }
    }
}

@Composable
private fun CompactBadgePill(
    text: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(11.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

internal fun periodLabel(period: DiscoveryPeriod): String = when (period) {
    DiscoveryPeriod.DAY -> "日榜"
    DiscoveryPeriod.WEEK -> "周榜"
    DiscoveryPeriod.MONTH -> "月榜"
    DiscoveryPeriod.YEAR -> "年榜"
    DiscoveryPeriod.ALL_TIME -> "总榜"
}

internal fun sortLabel(sort: DiscoverySort): String = when (sort) {
    DiscoverySort.MOST_REACTIONS -> "最多互动"
    DiscoverySort.MOST_COMMENTS -> "最多评论"
    DiscoverySort.NEWEST -> "最新发布"
    DiscoverySort.HIGHEST_RATED -> "最高评分"
    DiscoverySort.MOST_DOWNLOADED -> "最多下载"
}

internal fun formatCompactCount(value: Int): String = when {
    value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 10_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}

internal fun formatFileSizeKb(sizeKb: Double): String = when {
    sizeKb >= 1_048_576.0 -> String.format(Locale.US, "%.2f GB", sizeKb / 1_048_576.0)
    sizeKb >= 1_024.0 -> String.format(Locale.US, "%.1f MB", sizeKb / 1_024.0)
    else -> String.format(Locale.US, "%.0f KB", sizeKb)
}

internal fun formatCfg(cfg: Double): String =
    if (cfg % 1.0 == 0.0) cfg.toInt().toString() else String.format(Locale.US, "%.1f", cfg)

@Composable
internal fun WorkflowFileTypeBadge(
    fileInfo: WorkflowFileInfo,
    modifier: Modifier = Modifier,
) {
    when {
        fileInfo.isDirectJson -> {
            CompactBadgePill(
                text = "JSON 直导",
                icon = Icons.Outlined.AccountTree,
                containerColor = FilterEmerald.copy(alpha = 0.94f),
                contentColor = Color.White,
                modifier = modifier,
            )
        }
        fileInfo.isArchiveZip -> {
            CompactBadgePill(
                text = "ZIP/压缩包",
                icon = Icons.Outlined.Inventory2,
                containerColor = FilterAmber.copy(alpha = 0.94f),
                contentColor = Color(0xFF1F1600),
                modifier = modifier,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BaseModelPickerBottomSheet(
    catalog: DiscoverySiteCatalog,
    selectedBaseModel: String,
    isLoadingCatalog: Boolean,
    onSelectBaseModel: (String) -> Unit,
    onRefreshCatalog: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filterText by remember { mutableStateOf("") }
    val grouped = remember(catalog) { catalog.groupedBaseModels() }
    val query = filterText.trim()

    val filteredHot = remember(grouped.hotAndLatest, query) {
        if (query.isEmpty()) grouped.hotAndLatest else grouped.hotAndLatest.filter { it.contains(query, ignoreCase = true) }
    }
    val filteredActive = remember(grouped.allActive, query) {
        if (query.isEmpty()) grouped.allActive else grouped.allActive.filter { it.contains(query, ignoreCase = true) }
    }
    val filteredLegacy = remember(grouped.legacyExtended, query) {
        if (query.isEmpty()) grouped.legacyExtended else grouped.legacyExtended.filter { it.contains(query, ignoreCase = true) }
    }
    val exactCatalogMatch = remember(grouped, query) {
        query.isNotEmpty() && (
            grouped.hotAndLatest.any { it.equals(query, ignoreCase = true) } ||
                grouped.allActive.any { it.equals(query, ignoreCase = true) } ||
                grouped.legacyExtended.any { it.equals(query, ignoreCase = true) }
            )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "全部底模",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (catalog.isFallback) {
                            "当前为内置最新底模目录，可点击右侧刷新站点枚举"
                        } else {
                            "已同步站点目录 · ${catalog.activeBaseModels.size} 活跃 / ${catalog.allBaseModels.size} 总计"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                FilledTonalButton(
                    onClick = onRefreshCatalog,
                    enabled = !isLoadingCatalog,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    if (isLoadingCatalog) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("刷新最新底模", style = MaterialTheme.typography.labelMedium)
                }
            }

            // Filter / custom input field
            OutlinedTextField(
                value = filterText,
                onValueChange = { filterText = it },
                singleLine = true,
                placeholder = { Text("筛选底模或输入自定义底模名称…") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (filterText.isNotEmpty()) {
                        IconButton(onClick = { filterText = "" }) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "清除筛选",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            // Quick reset / custom entry row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = selectedBaseModel.isBlank(),
                    onClick = {
                        onSelectBaseModel("")
                        onDismiss()
                    },
                    label = { Text("全部底模（不限）") },
                )
                if (query.isNotEmpty() && !exactCatalogMatch) {
                    FilledTonalButton(
                        onClick = {
                            onSelectBaseModel(query)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("筛选「$query」", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (filteredHot.isNotEmpty()) {
                BaseModelSectionBlock(
                    title = "热门与最新架构（${filteredHot.size}）",
                    items = filteredHot,
                    selectedBaseModel = selectedBaseModel,
                    onSelect = { bm ->
                        onSelectBaseModel(if (bm == selectedBaseModel) "" else bm)
                        onDismiss()
                    },
                )
            }

            if (filteredActive.isNotEmpty()) {
                BaseModelSectionBlock(
                    title = "全部活跃底模（${filteredActive.size}）",
                    items = filteredActive,
                    selectedBaseModel = selectedBaseModel,
                    onSelect = { bm ->
                        onSelectBaseModel(if (bm == selectedBaseModel) "" else bm)
                        onDismiss()
                    },
                )
            }

            if (filteredLegacy.isNotEmpty()) {
                BaseModelSectionBlock(
                    title = "历史扩展底模（${filteredLegacy.size}）",
                    items = filteredLegacy,
                    selectedBaseModel = selectedBaseModel,
                    onSelect = { bm ->
                        onSelectBaseModel(if (bm == selectedBaseModel) "" else bm)
                        onDismiss()
                    },
                )
            }

            if (filteredHot.isEmpty() && filteredActive.isEmpty() && filteredLegacy.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "未在目录中找到「$query」，可点击上方「筛选「$query」」直接按自定义底模查询。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BaseModelSectionBlock(
    title: String,
    items: List<String>,
    selectedBaseModel: String,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items.forEach { bm ->
                FilterChip(
                    selected = bm.equals(selectedBaseModel, ignoreCase = true),
                    onClick = { onSelect(bm) },
                    label = { Text(bm, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PopularTagsBottomSheet(
    tags: List<String>,
    selectedTag: String,
    isLoadingCatalog: Boolean,
    onSelectTag: (String) -> Unit,
    onRefreshCatalog: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filterText by remember { mutableStateOf("") }
    val query = filterText.trim().removePrefix("#").trim()
    val filteredTags = remember(tags, query) {
        if (query.isEmpty()) tags else tags.filter { it.contains(query, ignoreCase = true) }
    }
    val exactMatch = remember(tags, query) {
        query.isNotEmpty() && tags.any { it.equals(query, ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "热门分类标签（${tags.size}）",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "原生按站点 tag 参数直查，精准过滤模型与工作流分类",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onRefreshCatalog,
                    enabled = !isLoadingCatalog,
                ) {
                    if (isLoadingCatalog) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "刷新热门标签",
                        )
                    }
                }
            }

            OutlinedTextField(
                value = filterText,
                onValueChange = { filterText = it },
                singleLine = true,
                placeholder = { Text("筛选标签或输入任意 tag 名…") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Tag,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (filterText.isNotEmpty()) {
                        IconButton(onClick = { filterText = "" }) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "清除",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = selectedTag.isBlank(),
                    onClick = {
                        onSelectTag("")
                        onDismiss()
                    },
                    label = { Text("全部标签（不限）") },
                )
                if (query.isNotEmpty() && !exactMatch) {
                    FilledTonalButton(
                        onClick = {
                            onSelectTag(query)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("按 #$query 筛选", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (filteredTags.isEmpty()) {
                Text(
                    text = "未找到匹配「$query」的预设标签，可直接点击上方按钮按自定义标签查询。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    filteredTags.forEach { tag ->
                        FilterChip(
                            selected = tag.equals(selectedTag, ignoreCase = true),
                            onClick = {
                                onSelectTag(if (tag.equals(selectedTag, ignoreCase = true)) "" else tag)
                                onDismiss()
                            },
                            label = { Text("#$tag") },
                        )
                    }
                }
            }
        }
    }
}
