package com.mokidor.atelierp.ui.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mokidor.atelierp.domain.comfyui.DiscoveryContentFilterMatcher
import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.DiscoveryContentFilters
import com.mokidor.atelierp.domain.model.DiscoveryImageItem
import com.mokidor.atelierp.domain.model.DiscoveryModelFile
import com.mokidor.atelierp.domain.model.DiscoveryModelItem
import com.mokidor.atelierp.domain.model.DiscoveryModelVersion
import com.mokidor.atelierp.domain.model.DiscoveryPeriod
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.DiscoverySort
import com.mokidor.atelierp.domain.model.DiscoveryTab
import com.mokidor.atelierp.domain.model.ImageGenreCategories
import com.mokidor.atelierp.domain.model.ImageSearchSyntax
import com.mokidor.atelierp.domain.model.MediaFilter
import com.mokidor.atelierp.domain.model.WorkflowFileClassifier
import com.mokidor.atelierp.domain.model.WorkflowTypeFilter
import kotlinx.coroutines.launch
import java.util.Locale

private sealed interface PendingDiscoverQuickDelete {
    data class CollectedPrompt(
        val promptId: String,
        val label: String,
    ) : PendingDiscoverQuickDelete

    data class RemoteWorkflow(
        val fileName: String,
        val serverAlias: String,
    ) : PendingDiscoverQuickDelete
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    onOpenSettings: () -> Unit,
    onOpenPromptDetail: (promptId: String) -> Unit = {},
    onCollectAndGenerate: (promptId: String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val sheetSnackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var showBaseModelPickerSheet by remember { mutableStateOf(false) }
    var showPopularTagsSheet by remember { mutableStateOf(false) }
    var pendingQuickDelete by remember { mutableStateOf<PendingDiscoverQuickDelete?>(null) }

    LaunchedEffect(uiState.actionMessage, uiState.lastCollectedPromptId) {
        val message = uiState.actionMessage ?: return@LaunchedEffect
        val collectedId = uiState.lastCollectedPromptId
        val isSheetOpen = uiState.selectedImage != null || uiState.selectedModel != null
        val targetHost = if (isSheetOpen) sheetSnackbarHostState else snackbarHostState
        val result = targetHost.showSnackbar(
            message = message,
            actionLabel = if (collectedId != null) "查看" else null,
            duration = SnackbarDuration.Short,
        )
        viewModel.consumeActionMessage()
        if (result == SnackbarResult.ActionPerformed && collectedId != null) {
            viewModel.dismissImageDetail()
            viewModel.dismissModelDetail()
            onOpenPromptDetail(collectedId)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            DiscoverTopBar(
                sites = uiState.sites,
                hiddenNsfwSiteCount = uiState.hiddenNsfwSiteCount,
                activeSite = uiState.activeSite,
                hideNsfw = uiState.hideNsfw,
                blurNsfw = uiState.blurNsfw,
                isLoading = uiState.isLoading,
                onSelectSite = viewModel::selectSite,
                onToggleHideNsfw = viewModel::toggleHideNsfw,
                onToggleBlur = viewModel::toggleBlurNsfw,
                onRefresh = viewModel::refresh,
                onOpenSettings = onOpenSettings,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                uiState.allSitesHiddenBySafeMode -> {
                    SafeModeAllSitesHiddenState(
                        hiddenCount = uiState.hiddenNsfwSiteCount,
                        onDisableHideNsfw = { viewModel.setHideNsfw(false) },
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                uiState.sites.isEmpty() -> {
                    NoDiscoverySiteEmptyState(
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                uiState.activeSite == null -> {
                    PickActiveSiteState(
                        sites = uiState.sites,
                        onSelectSite = viewModel::selectSite,
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                else -> {
                    DiscoverSearchBar(
                        query = uiState.query,
                        tab = uiState.tab,
                        imageSearchSyntax = uiState.imageSearchSyntax,
                        onQueryChange = viewModel::updateQuery,
                        onSubmit = viewModel::submitSearch,
                        onClear = viewModel::clearSearch,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )

                    DiscoverTabRow(
                        selectedTab = uiState.tab,
                        onSelectTab = viewModel::selectTab,
                    )

                    DiscoverFilterStrip(
                        uiState = uiState,
                        onSelectPeriod = viewModel::selectPeriod,
                        onSelectSort = viewModel::selectSort,
                        onSelectBaseModel = viewModel::selectBaseModel,
                        onSelectModelType = viewModel::selectModelType,
                        onSelectTag = viewModel::selectTag,
                        onSelectGenre = viewModel::selectGenreCategory,
                        onSelectWorkflowTypeFilter = viewModel::selectWorkflowTypeFilter,
                        onOpenAllBaseModels = { showBaseModelPickerSheet = true },
                        onOpenMoreTags = { showPopularTagsSheet = true },
                        onRefreshCatalog = viewModel::refreshSiteCatalog,
                    )

                    DiscoverContentFilterBar(
                        filters = uiState.contentFilters,
                        isScanningSearchOrGenre = uiState.isScanningSearchOrGenre,
                        totalScannedCount = uiState.totalScannedCount,
                        totalScannedPages = uiState.totalScannedPages,
                        matchedCount = uiState.matchedCount,
                        onSelectMediaFilter = viewModel::setMediaFilter,
                        onToggleWorkflow = viewModel::toggleOnlyWithWorkflow,
                        onTogglePrompt = viewModel::toggleOnlyWithPrompt,
                        onToggleLora = viewModel::toggleOnlyWithLora,
                        onToggleOnlyUncollected = viewModel::toggleOnlyUncollected,
                        onClearContentFilters = viewModel::clearContentFilters,
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )

                    DiscoverFeedContent(
                        uiState = uiState,
                        onRetry = viewModel::refresh,
                        onLoadMore = viewModel::loadMore,
                        onOpenSettings = onOpenSettings,
                        onClearContentFilters = viewModel::clearContentFilters,
                        onClearAllFilters = {
                            viewModel.clearContentFilters()
                            viewModel.clearSearch()
                            viewModel.selectBaseModel("")
                            viewModel.selectModelType("")
                            viewModel.selectTag("")
                            viewModel.selectGenreCategory(ImageGenreCategories.ALL_ID)
                            viewModel.selectWorkflowTypeFilter(WorkflowTypeFilter.ALL)
                        },
                        onClickImage = viewModel::openImageDetail,
                        onClickModel = viewModel::openModelDetail,
                        onOpenCollectedPrompt = onOpenPromptDetail,
                        onRequestDeleteCollectedPrompt = { promptId, label ->
                            pendingQuickDelete = PendingDiscoverQuickDelete.CollectedPrompt(
                                promptId = promptId,
                                label = label,
                            )
                        },
                        onRequestDeleteRemoteWorkflow = { fileName ->
                            pendingQuickDelete = PendingDiscoverQuickDelete.RemoteWorkflow(
                                fileName = fileName,
                                serverAlias = uiState.activeComfyServer?.alias.orEmpty(),
                            )
                        },
                        onOpenModelExampleImages = viewModel::openModelExampleImages,
                        onFilterByBaseModel = viewModel::filterByBaseModelInPlace,
                        onFilterByAuthor = viewModel::filterByAuthorInPlace,
                        onFilterByTag = viewModel::filterByTagInPlace,
                        onCollectWorkflowJson = { model, version, file ->
                            viewModel.collectWorkflowIntoLibrary(model, version, file)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (showBaseModelPickerSheet) {
        BaseModelPickerBottomSheet(
            catalog = uiState.catalog,
            selectedBaseModel = uiState.baseModel,
            isLoadingCatalog = uiState.isLoadingCatalog,
            onSelectBaseModel = viewModel::selectBaseModel,
            onRefreshCatalog = viewModel::refreshSiteCatalog,
            onDismiss = { showBaseModelPickerSheet = false },
        )
    }

    if (showPopularTagsSheet) {
        PopularTagsBottomSheet(
            tags = uiState.catalog.popularTags,
            selectedTag = uiState.selectedTag,
            isLoadingCatalog = uiState.isLoadingCatalog,
            onSelectTag = viewModel::selectTag,
            onRefreshCatalog = viewModel::refreshSiteCatalog,
            onDismiss = { showPopularTagsSheet = false },
        )
    }

    uiState.selectedImage?.let { selectedImage ->
        val collectedId = remember(
            selectedImage.id,
            selectedImage.sourcePageUrl,
            uiState.collectedPromptIndex,
            uiState.activeSite?.baseUrl,
        ) {
            uiState.collectedPromptIdForImage(selectedImage)
        }
        ImageDetailBottomSheet(
            item = selectedImage,
            globalBlurNsfw = uiState.blurNsfw,
            hideNsfw = uiState.hideNsfw,
            isPerformingAction = uiState.isPerformingAction,
            actionProgressMessage = uiState.actionProgressMessage,
            collectedPromptId = collectedId,
            snackbarHostState = sheetSnackbarHostState,
            onDismiss = viewModel::dismissImageDetail,
            onCollectOnly = {
                viewModel.collectImage(
                    item = selectedImage,
                    thenGenerate = false,
                )
            },
            onCollectAndGenerate = {
                viewModel.collectImage(
                    item = selectedImage,
                    thenGenerate = true,
                    onCollected = { promptId, thenGen ->
                        if (thenGen) {
                            onCollectAndGenerate(promptId)
                        }
                    },
                )
            },
            onOpenCollectedPrompt = { promptId ->
                viewModel.dismissImageDetail()
                onOpenPromptDetail(promptId)
            },
            onRequestDeleteCollectedPrompt = { promptId ->
                pendingQuickDelete = PendingDiscoverQuickDelete.CollectedPrompt(
                    promptId = promptId,
                    label = selectedImage.username.ifBlank { "作品 #${selectedImage.id}" },
                )
            },
            onFilterByBaseModel = viewModel::filterByBaseModelInPlace,
            onFilterByAuthor = viewModel::filterByAuthorInPlace,
            onCopiedFeedback = { feedback ->
                coroutineScope.launch {
                    sheetSnackbarHostState.showSnackbar(feedback, duration = SnackbarDuration.Short)
                }
            },
        )
    }

    uiState.selectedModel?.let { selectedModel ->
        val isWorkflow = uiState.tab == DiscoveryTab.WORKFLOWS ||
            selectedModel.type.equals("Workflows", ignoreCase = true) ||
            selectedModel.type.equals("ComfyWorkflows", ignoreCase = true)
        val collectedId = remember(
            selectedModel.id,
            selectedModel.sourcePageUrl,
            uiState.collectedPromptIndex,
            uiState.activeSite?.baseUrl,
        ) {
            uiState.collectedPromptIdForModel(selectedModel)
        }
        if (isWorkflow) {
            val importedFiles = remember(selectedModel.id, uiState.remoteWorkflows) {
                uiState.importedRemoteWorkflowsFor(selectedModel.id)
            }
            WorkflowDetailBottomSheet(
                model = selectedModel,
                globalBlurNsfw = uiState.blurNsfw,
                hideNsfw = uiState.hideNsfw,
                activeComfyServer = uiState.activeComfyServer,
                isPerformingAction = uiState.isPerformingAction,
                actionProgressMessage = uiState.actionProgressMessage,
                collectedPromptId = collectedId,
                importedRemoteWorkflows = importedFiles,
                snackbarHostState = sheetSnackbarHostState,
                onDismiss = viewModel::dismissModelDetail,
                onImportToComfyUi = { version, file ->
                    viewModel.importWorkflowToComfyUi(selectedModel, version, file)
                },
                onCollectWorkflowToLibrary = { version, file ->
                    viewModel.collectWorkflowIntoLibrary(selectedModel, version, file)
                },
                onSaveAsLocalTemplate = { version, file ->
                    viewModel.downloadAndSaveWorkflowAsLocalTemplate(selectedModel, version, file)
                },
                onOpenCollectedPrompt = { promptId ->
                    viewModel.dismissModelDetail()
                    onOpenPromptDetail(promptId)
                },
                onRequestDeleteCollectedPrompt = { promptId ->
                    pendingQuickDelete = PendingDiscoverQuickDelete.CollectedPrompt(
                        promptId = promptId,
                        label = selectedModel.name.ifBlank { "工作流 #${selectedModel.id}" },
                    )
                },
                onRequestDeleteRemoteWorkflow = { fileName ->
                    pendingQuickDelete = PendingDiscoverQuickDelete.RemoteWorkflow(
                        fileName = fileName,
                        serverAlias = uiState.activeComfyServer?.alias.orEmpty(),
                    )
                },
                onOpenExampleImages = viewModel::openModelExampleImages,
                onFilterByBaseModel = viewModel::filterByBaseModelInPlace,
                onFilterByAuthor = viewModel::filterByAuthorInPlace,
                onFilterByTag = viewModel::filterByTagInPlace,
                onOpenSettings = {
                    viewModel.dismissModelDetail()
                    onOpenSettings()
                },
            )
        } else {
            ModelDetailBottomSheet(
                model = selectedModel,
                globalBlurNsfw = uiState.blurNsfw,
                hideNsfw = uiState.hideNsfw,
                activeComfyServer = uiState.activeComfyServer,
                isPerformingAction = uiState.isPerformingAction,
                collectedPromptId = collectedId,
                snackbarHostState = sheetSnackbarHostState,
                onDismiss = viewModel::dismissModelDetail,
                onCollectSamplePrompt = { version, preview ->
                    viewModel.collectModelSamplePrompt(
                        model = selectedModel,
                        version = version,
                        preview = preview,
                    )
                },
                onPushRemoteDownload = { version, file, targetDir ->
                    viewModel.pushModelRemoteDownload(
                        model = selectedModel,
                        version = version,
                        file = file,
                        targetDirOverride = targetDir,
                    )
                },
                onOpenCollectedPrompt = { promptId ->
                    viewModel.dismissModelDetail()
                    onOpenPromptDetail(promptId)
                },
                onRequestDeleteCollectedPrompt = { promptId ->
                    pendingQuickDelete = PendingDiscoverQuickDelete.CollectedPrompt(
                        promptId = promptId,
                        label = selectedModel.name.ifBlank { "模型 #${selectedModel.id}" },
                    )
                },
                onOpenExampleImages = viewModel::openModelExampleImages,
                onFilterByBaseModel = viewModel::filterByBaseModelInPlace,
                onFilterByAuthor = viewModel::filterByAuthorInPlace,
                onFilterByTag = viewModel::filterByTagInPlace,
                onOpenSettings = {
                    viewModel.dismissModelDetail()
                    onOpenSettings()
                },
                onCopiedFeedback = { feedback ->
                    coroutineScope.launch {
                        sheetSnackbarHostState.showSnackbar(feedback, duration = SnackbarDuration.Short)
                    }
                },
            )
        }
    }

    uiState.pendingDuplicateConflict?.let { pending ->
        DuplicateCollectConflictDialog(
            pending = pending,
            onResolve = { action ->
                viewModel.resolveDuplicateCollect(
                    action = action,
                    onOpenExisting = onOpenPromptDetail,
                )
            },
            onDismiss = viewModel::dismissDuplicateConflict,
        )
    }

    uiState.pendingRemoteWorkflowConflict?.let { pending ->
        RemoteWorkflowConflictDialog(
            pending = pending,
            isPerformingAction = uiState.isPerformingAction,
            onForceOverwrite = viewModel::forceOverwriteRemoteWorkflow,
            onDeleteRemoteFile = viewModel::deleteConflictingRemoteWorkflow,
            onDismiss = viewModel::dismissRemoteWorkflowConflict,
        )
    }

    pendingQuickDelete?.let { request ->
        when (request) {
            is PendingDiscoverQuickDelete.CollectedPrompt -> {
                AlertDialog(
                    onDismissRequest = { pendingQuickDelete = null },
                    title = { Text("删除已收录条目") },
                    text = {
                        Text(
                            text = "确定删除已收录的「${request.label}」及其关联的本地图片文件吗？此操作无法撤销。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                viewModel.deleteCollectedPrompt(request.promptId)
                                pendingQuickDelete = null
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                        ) {
                            Text("确认删除")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingQuickDelete = null }) {
                            Text("取消")
                        }
                    },
                )
            }
            is PendingDiscoverQuickDelete.RemoteWorkflow -> {
                val serverLabel = request.serverAlias.ifBlank { "当前 ComfyUI 服务器" }
                AlertDialog(
                    onDismissRequest = { pendingQuickDelete = null },
                    title = { Text("删除 ComfyUI 云端工作流") },
                    text = {
                        Text(
                            text = "确定从「$serverLabel」的 workflows/ 目录永久删除「${request.fileName}」吗？",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                viewModel.deleteImportedRemoteWorkflow(request.fileName)
                                pendingQuickDelete = null
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                        ) {
                            Text("确认删除")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingQuickDelete = null }) {
                            Text("取消")
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscoverTopBar(
    sites: List<DiscoverySiteConfig>,
    hiddenNsfwSiteCount: Int,
    activeSite: DiscoverySiteConfig?,
    hideNsfw: Boolean,
    blurNsfw: Boolean,
    isLoading: Boolean,
    onSelectSite: (String) -> Unit,
    onToggleHideNsfw: () -> Unit,
    onToggleBlur: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var siteMenuExpanded by remember { mutableStateOf(false) }

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
        ),
        title = {
            if (sites.isEmpty()) {
                Text(
                    text = "发现榜",
                    style = MaterialTheme.typography.titleLarge,
                )
            } else {
                Box {
                    Surface(
                        onClick = { siteMenuExpanded = true },
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            Text(
                                text = activeSite?.name?.ifBlank { "选择站点" } ?: "选择站点",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.Outlined.ArrowDropDown,
                                contentDescription = "切换发现榜站点",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = siteMenuExpanded,
                        onDismissRequest = { siteMenuExpanded = false },
                    ) {
                        sites.forEach { site ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            text = site.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (site.id == activeSite?.id) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                        Text(
                                            text = site.baseUrl,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                                trailingIcon = {
                                    if (site.id == activeSite?.id) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                                onClick = {
                                    siteMenuExpanded = false
                                    onSelectSite(site.id)
                                },
                            )
                        }
                        if (hiddenNsfwSiteCount > 0) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "已隐藏 $hiddenNsfwSiteCount 个 NSFW 站点（点击关闭开关）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                onClick = {
                                    siteMenuExpanded = false
                                    onToggleHideNsfw()
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("管理站点源…") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                siteMenuExpanded = false
                                onOpenSettings()
                            },
                        )
                    }
                }
            }
        },
        actions = {
            // Quick NSFW Safe Mode toggle pill
            Surface(
                onClick = onToggleHideNsfw,
                color = if (hideNsfw) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
                shape = RoundedCornerShape(999.dp),
                border = if (hideNsfw) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                } else {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                },
                modifier = Modifier.padding(end = 2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = if (hideNsfw) "NSFW 隐藏已开启" else "NSFW 隐藏已关闭",
                        tint = if (hideNsfw) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (hideNsfw) "NSFW隐藏" else "安全模式",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (hideNsfw) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (hideNsfw) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            if (activeSite != null) {
                IconButton(onClick = onToggleBlur) {
                    Icon(
                        imageVector = if (blurNsfw) {
                            Icons.Outlined.VisibilityOff
                        } else {
                            Icons.Outlined.Visibility
                        },
                        contentDescription = if (blurNsfw) "隐私模糊已开启（点击临时关闭）" else "隐私模糊已关闭（点击开启）",
                        tint = if (blurNsfw) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                    )
                }
                IconButton(onClick = onRefresh, enabled = !isLoading) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "刷新榜单",
                    )
                }
            }
        },
    )
}

@Composable
private fun DiscoverSearchBar(
    query: String,
    tab: DiscoveryTab,
    imageSearchSyntax: ImageSearchSyntax,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val placeholder = when (tab) {
        DiscoveryTab.IMAGES -> "搜索提示词 / @作者 / #模型ID / model:ID"
        DiscoveryTab.MODELS -> "搜索模型名称、@作者或关键词…"
        DiscoveryTab.WORKFLOWS -> "搜索工作流名称、@作者或关键词…"
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            placeholder = {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = "搜索",
                    modifier = Modifier.size(20.dp),
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        onClear()
                        focusManager.clearFocus()
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "清除搜索",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focusManager.clearFocus()
                    onSubmit()
                },
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        // Live syntax feedback pill
        val syntaxBadge: Pair<String, Color>? = when {
            tab == DiscoveryTab.IMAGES && imageSearchSyntax is ImageSearchSyntax.Username ->
                "直查作者 @${imageSearchSyntax.username}" to MaterialTheme.colorScheme.primaryContainer
            tab == DiscoveryTab.IMAGES && imageSearchSyntax is ImageSearchSyntax.ModelId ->
                "直查模型 #${imageSearchSyntax.modelId}" to MaterialTheme.colorScheme.tertiaryContainer
            tab == DiscoveryTab.IMAGES && imageSearchSyntax is ImageSearchSyntax.Keyword ->
                "多页关键词扫描" to MaterialTheme.colorScheme.secondaryContainer
            tab != DiscoveryTab.IMAGES && query.trim().startsWith("@") && query.trim().length > 1 ->
                "直查作者 @${query.trim().removePrefix("@").trim()}" to MaterialTheme.colorScheme.primaryContainer
            else -> null
        }

        if (syntaxBadge != null) {
            val (badgeText, containerColor) = syntaxBadge
            val contentColor = when (containerColor) {
                MaterialTheme.colorScheme.primaryContainer -> MaterialTheme.colorScheme.onPrimaryContainer
                MaterialTheme.colorScheme.tertiaryContainer -> MaterialTheme.colorScheme.onTertiaryContainer
                else -> MaterialTheme.colorScheme.onSecondaryContainer
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 2.dp),
            ) {
                Surface(
                    color = containerColor,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = contentColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
                if (tab == DiscoveryTab.IMAGES && imageSearchSyntax is ImageSearchSyntax.Keyword) {
                    Text(
                        text = "支持多词检索提示词、底模、LoRA 与作者",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscoverTabRow(
    selectedTab: DiscoveryTab,
    onSelectTab: (DiscoveryTab) -> Unit,
) {
    val tabs = listOf(
        Triple(DiscoveryTab.IMAGES, "图片榜", Icons.Outlined.Image),
        Triple(DiscoveryTab.MODELS, "模型榜", Icons.Outlined.ViewInAr),
        Triple(DiscoveryTab.WORKFLOWS, "工作流榜", Icons.Outlined.AccountTree),
    )
    val selectedIndex = tabs.indexOfFirst { it.first == selectedTab }.coerceAtLeast(0)

    PrimaryTabRow(
        selectedTabIndex = selectedIndex,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        tabs.forEach { (tab, title, icon) ->
            Tab(
                selected = selectedTab == tab,
                onClick = { onSelectTab(tab) },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun DiscoverFilterStrip(
    uiState: DiscoverUiState,
    onSelectPeriod: (DiscoveryPeriod) -> Unit,
    onSelectSort: (DiscoverySort) -> Unit,
    onSelectBaseModel: (String) -> Unit,
    onSelectModelType: (String) -> Unit,
    onSelectTag: (String) -> Unit,
    onSelectGenre: (String) -> Unit,
    onSelectWorkflowTypeFilter: (WorkflowTypeFilter) -> Unit,
    onOpenAllBaseModels: () -> Unit,
    onOpenMoreTags: () -> Unit,
    onRefreshCatalog: () -> Unit,
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var typeMenuExpanded by remember { mutableStateOf(false) }
    val allowedSorts = remember(uiState.tab) { DiscoverViewModel.availableSortsFor(uiState.tab) }
    val quickBaseModels = remember(uiState.catalog) { uiState.catalog.quickBaseModels(12) }
    val nonWorkflowModelTypes = remember(uiState.catalog) { uiState.catalog.nonWorkflowModelTypes() }
    val quickTags = remember(uiState.catalog) { uiState.catalog.popularTags.take(12) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Row 1: Sort + Period chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Sort dropdown chip
            Box {
                FilterChip(
                    selected = true,
                    onClick = { sortMenuExpanded = true },
                    label = { Text(sortLabel(uiState.sort)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Sort,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                ) {
                    allowedSorts.forEach { sortOption ->
                        DropdownMenuItem(
                            text = { Text(sortLabel(sortOption)) },
                            trailingIcon = {
                                if (sortOption == uiState.sort) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onSelectSort(sortOption)
                            },
                        )
                    }
                }
            }

            if (uiState.isPeriodIgnoredBySearch) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = "直查时自动忽略周期",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            DiscoveryPeriod.entries.forEach { period ->
                FilterChip(
                    selected = !uiState.isPeriodIgnoredBySearch && uiState.period == period,
                    enabled = !uiState.isPeriodIgnoredBySearch,
                    onClick = { onSelectPeriod(period) },
                    label = { Text(periodLabel(period)) },
                )
            }
        }

        // Row 2: Dynamic BaseModel Bar on ALL 3 TABS + ModelType (Models) / WorkflowTypeFilter (Workflows)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (uiState.tab == DiscoveryTab.MODELS) {
                Box {
                    FilterChip(
                        selected = uiState.modelType.isNotBlank(),
                        onClick = { typeMenuExpanded = true },
                        label = {
                            Text(uiState.modelType.ifBlank { "全部类型" })
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Category,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                    DropdownMenu(
                        expanded = typeMenuExpanded,
                        onDismissRequest = { typeMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("全部类型") },
                            trailingIcon = {
                                if (uiState.modelType.isBlank()) {
                                    Icon(Icons.Outlined.Check, contentDescription = null)
                                }
                            },
                            onClick = {
                                typeMenuExpanded = false
                                onSelectModelType("")
                            },
                        )
                        nonWorkflowModelTypes.forEach { type ->
                            DropdownMenuItem(
                                text = { Text(type) },
                                trailingIcon = {
                                    if (uiState.modelType.equals(type, ignoreCase = true)) {
                                        Icon(Icons.Outlined.Check, contentDescription = null)
                                    }
                                },
                                onClick = {
                                    typeMenuExpanded = false
                                    onSelectModelType(type)
                                },
                            )
                        }
                    }
                }
            }

            if (uiState.tab == DiscoveryTab.WORKFLOWS) {
                WorkflowTypeFilter.entries.forEach { wfType ->
                    FilterChip(
                        selected = uiState.workflowTypeFilter == wfType,
                        onClick = { onSelectWorkflowTypeFilter(wfType) },
                        label = { Text(wfType.displayLabelZh) },
                    )
                }
            }

            // "全部底模" opens the 3-section grouped BaseModel Bottom Sheet
            FilterChip(
                selected = uiState.baseModel.isBlank(),
                onClick = onOpenAllBaseModels,
                label = { Text("全部底模") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )

            // Active custom/non-quick baseModel pill with quick clear
            val isSelectedOutsideQuick = uiState.baseModel.isNotBlank() &&
                quickBaseModels.none { it.equals(uiState.baseModel, ignoreCase = true) }
            if (isSelectedOutsideQuick) {
                FilterChip(
                    selected = true,
                    onClick = { onSelectBaseModel("") },
                    label = { Text(uiState.baseModel) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "清除底模筛选",
                            modifier = Modifier.size(14.dp),
                        )
                    },
                )
            }

            quickBaseModels.forEach { bm ->
                val isSelected = uiState.baseModel.equals(bm, ignoreCase = true)
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        onSelectBaseModel(if (isSelected) "" else bm)
                    },
                    label = { Text(bm) },
                )
            }

            // Refresh latest base models catalog chip
            FilterChip(
                selected = false,
                enabled = !uiState.isLoadingCatalog,
                onClick = onRefreshCatalog,
                label = { Text("刷新最新底模") },
                leadingIcon = {
                    if (uiState.isLoadingCatalog) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                },
            )
        }

        // Row 3: Images -> Genre Category capsules; Models & Workflows -> Native Popular Tag capsules
        if (uiState.tab == DiscoveryTab.IMAGES) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ImageGenreCategories.all.forEach { genre ->
                    val isSelected = uiState.selectedGenreId.equals(genre.id, ignoreCase = true)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            val nextId = if (isSelected && genre.id != ImageGenreCategories.ALL_ID) {
                                ImageGenreCategories.ALL_ID
                            } else {
                                genre.id
                            }
                            onSelectGenre(nextId)
                        },
                        label = { Text(genre.labelZh) },
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = uiState.selectedTag.isBlank(),
                    onClick = { onSelectTag("") },
                    label = { Text("全部标签") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Tag,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                    },
                )

                val isSelectedTagOutsideQuick = uiState.selectedTag.isNotBlank() &&
                    quickTags.none { it.equals(uiState.selectedTag, ignoreCase = true) }
                if (isSelectedTagOutsideQuick) {
                    FilterChip(
                        selected = true,
                        onClick = { onSelectTag("") },
                        label = { Text("#${uiState.selectedTag}") },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "清除标签筛选",
                                modifier = Modifier.size(14.dp),
                            )
                        },
                    )
                }

                quickTags.forEach { tag ->
                    val isSelected = uiState.selectedTag.equals(tag, ignoreCase = true)
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectTag(if (isSelected) "" else tag) },
                        label = { Text("#$tag") },
                    )
                }

                FilterChip(
                    selected = false,
                    onClick = onOpenMoreTags,
                    label = { Text("展开更多标签") },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun DiscoverContentFilterBar(
    filters: DiscoveryContentFilters,
    isScanningSearchOrGenre: Boolean,
    totalScannedCount: Int,
    totalScannedPages: Int,
    matchedCount: Int,
    onSelectMediaFilter: (MediaFilter) -> Unit,
    onToggleWorkflow: () -> Unit,
    onTogglePrompt: () -> Unit,
    onToggleLora: () -> Unit,
    onToggleOnlyUncollected: () -> Unit,
    onClearContentFilters: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            // Media type filter group
            item(key = "media_all") {
                FilterChip(
                    selected = filters.mediaFilter == MediaFilter.ALL,
                    onClick = { onSelectMediaFilter(MediaFilter.ALL) },
                    label = { Text("全部") },
                )
            }
            item(key = "media_image") {
                FilterChip(
                    selected = filters.mediaFilter == MediaFilter.IMAGE,
                    onClick = { onSelectMediaFilter(MediaFilter.IMAGE) },
                    label = { Text("仅图片") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Image,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
            item(key = "media_video") {
                FilterChip(
                    selected = filters.mediaFilter == MediaFilter.VIDEO,
                    onClick = { onSelectMediaFilter(MediaFilter.VIDEO) },
                    label = { Text("仅视频") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Videocam,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }

            item(key = "filter_sep") {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(20.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                )
            }

            // Content feature multi-select chips
            item(key = "feature_uncollected") {
                FeatureFilterChip(
                    label = "仅看未收录",
                    icon = Icons.Outlined.FilterAlt,
                    selected = filters.onlyUncollected,
                    accentColor = BadgeCollectedTeal,
                    onClick = onToggleOnlyUncollected,
                )
            }
            item(key = "feature_workflow") {
                FeatureFilterChip(
                    label = "有工作流",
                    icon = Icons.Outlined.AccountTree,
                    selected = filters.onlyWithWorkflow,
                    accentColor = FilterEmerald,
                    onClick = onToggleWorkflow,
                )
            }
            item(key = "feature_prompt") {
                FeatureFilterChip(
                    label = "有提示词",
                    icon = Icons.Outlined.Description,
                    selected = filters.onlyWithPrompt,
                    accentColor = FilterAmber,
                    onClick = onTogglePrompt,
                )
            }
            item(key = "feature_lora") {
                FeatureFilterChip(
                    label = "有 LoRA",
                    icon = Icons.Outlined.Layers,
                    selected = filters.onlyWithLora,
                    accentColor = FilterIndigo,
                    onClick = onToggleLora,
                )
            }
        }

        if (filters.hasAnyFilter || isScanningSearchOrGenre) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val pagesSuffix = if (totalScannedPages > 1) "（$totalScannedPages 页）" else ""
                Text(
                    text = "已扫 $totalScannedCount 条 · 命中 $matchedCount 条$pagesSuffix",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (filters.hasAnyFilter || isScanningSearchOrGenre) {
                    TextButton(
                        onClick = onClearContentFilters,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = "清除筛选",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureFilterChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accentColor.copy(alpha = 0.18f),
            selectedLabelColor = MaterialTheme.colorScheme.onSurface,
            selectedLeadingIconColor = accentColor,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            selectedBorderColor = accentColor,
            selectedBorderWidth = 1.2.dp,
        ),
    )
}

@Composable
private fun DiscoverFeedContent(
    uiState: DiscoverUiState,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenSettings: () -> Unit,
    onClearContentFilters: () -> Unit,
    onClearAllFilters: () -> Unit,
    onClickImage: (DiscoveryImageItem) -> Unit,
    onClickModel: (DiscoveryModelItem) -> Unit,
    onOpenCollectedPrompt: (String) -> Unit,
    onRequestDeleteCollectedPrompt: (promptId: String, label: String) -> Unit,
    onRequestDeleteRemoteWorkflow: (fileName: String) -> Unit,
    onOpenModelExampleImages: (modelId: String) -> Unit,
    onFilterByBaseModel: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
    onFilterByTag: (String) -> Unit,
    onCollectWorkflowJson: (DiscoveryModelItem, DiscoveryModelVersion, DiscoveryModelFile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleImages = uiState.visibleImages
    val visibleModels = uiState.visibleModels
    val isCurrentEmpty = when (uiState.tab) {
        DiscoveryTab.IMAGES -> visibleImages.isEmpty()
        DiscoveryTab.MODELS, DiscoveryTab.WORKFLOWS -> visibleModels.isEmpty()
    }

    Box(modifier = modifier.fillMaxWidth()) {
        when {
            uiState.isLoading && isCurrentEmpty -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = if (uiState.isFilterActive) {
                            "正在多页扫描筛选榜单…"
                        } else {
                            "正在加载发现榜…"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            uiState.errorMessage != null && isCurrentEmpty -> {
                DiscoverErrorState(
                    message = uiState.errorMessage,
                    onRetry = onRetry,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            isCurrentEmpty && uiState.isFilterActive -> {
                DiscoverFilteredEmptyState(
                    totalScannedCount = uiState.totalScannedCount,
                    hasMore = uiState.hasMore,
                    isLoadingMore = uiState.isLoadingMore,
                    onContinueScanning = onLoadMore,
                    onClearFilters = onClearContentFilters,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            isCurrentEmpty -> {
                DiscoverEmptyResultsState(
                    hasActiveFilters = uiState.query.isNotBlank() ||
                        uiState.baseModel.isNotBlank() ||
                        uiState.modelType.isNotBlank() ||
                        uiState.selectedTag.isNotBlank() ||
                        uiState.selectedGenreId != ImageGenreCategories.ALL_ID ||
                        uiState.workflowTypeFilter != WorkflowTypeFilter.ALL ||
                        uiState.onlyUncollected,
                    onClearFilters = onClearAllFilters,
                    onRefresh = onRetry,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            uiState.tab == DiscoveryTab.IMAGES -> {
                ImageStaggeredFeed(
                    items = visibleImages,
                    uiState = uiState,
                    blurNsfw = uiState.blurNsfw,
                    isFilterActive = uiState.isFilterActive,
                    hasMore = uiState.hasMore,
                    isLoadingMore = uiState.isLoadingMore,
                    onLoadMore = onLoadMore,
                    onClickImage = onClickImage,
                    onOpenCollectedPrompt = onOpenCollectedPrompt,
                    onRequestDeleteCollectedPrompt = onRequestDeleteCollectedPrompt,
                    onFilterByBaseModel = onFilterByBaseModel,
                    onFilterByAuthor = onFilterByAuthor,
                )
            }
            else -> {
                ModelGridFeed(
                    items = visibleModels,
                    uiState = uiState,
                    isWorkflowTab = uiState.tab == DiscoveryTab.WORKFLOWS,
                    blurNsfw = uiState.blurNsfw,
                    isFilterActive = uiState.isFilterActive,
                    hasMore = uiState.hasMore,
                    isLoadingMore = uiState.isLoadingMore,
                    onLoadMore = onLoadMore,
                    onClickModel = onClickModel,
                    onOpenCollectedPrompt = onOpenCollectedPrompt,
                    onRequestDeleteCollectedPrompt = onRequestDeleteCollectedPrompt,
                    onRequestDeleteRemoteWorkflow = onRequestDeleteRemoteWorkflow,
                    onOpenModelExampleImages = onOpenModelExampleImages,
                    onFilterByBaseModel = onFilterByBaseModel,
                    onFilterByAuthor = onFilterByAuthor,
                    onFilterByTag = onFilterByTag,
                    onCollectWorkflowJson = onCollectWorkflowJson,
                )
            }
        }
    }
}

@Composable
private fun ImageStaggeredFeed(
    items: List<DiscoveryImageItem>,
    uiState: DiscoverUiState,
    blurNsfw: Boolean,
    isFilterActive: Boolean,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    onLoadMore: () -> Unit,
    onClickImage: (DiscoveryImageItem) -> Unit,
    onOpenCollectedPrompt: (String) -> Unit,
    onRequestDeleteCollectedPrompt: (promptId: String, label: String) -> Unit,
    onFilterByBaseModel: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
) {
    val gridState = rememberLazyStaggeredGridState()

    val shouldTriggerLoadMore by remember(items.size, hasMore, isLoadingMore, isFilterActive) {
        derivedStateOf {
            // Filtered mode disables auto-scroll pagination to avoid rate-limit storms.
            if (isFilterActive || !hasMore || isLoadingMore || items.isEmpty()) return@derivedStateOf false
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= items.size - 4
        }
    }

    LaunchedEffect(shouldTriggerLoadMore) {
        if (shouldTriggerLoadMore) {
            onLoadMore()
        }
    }

    LazyVerticalStaggeredGrid(
        state = gridState,
        columns = StaggeredGridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalItemSpacing = 10.dp,
        modifier = Modifier.fillMaxSize(),
    ) {
        items(items = items, key = { it.id }) { item ->
            val collectedPromptId = remember(
                item.id,
                item.sourcePageUrl,
                uiState.collectedPromptIndex,
                uiState.activeSite?.baseUrl,
            ) {
                uiState.collectedPromptIdForImage(item)
            }
            ImageFeedCard(
                item = item,
                blurNsfw = blurNsfw,
                collectedPromptId = collectedPromptId,
                onClick = { onClickImage(item) },
                onOpenCollectedPrompt = onOpenCollectedPrompt,
                onRequestDeleteCollectedPrompt = { promptId ->
                    onRequestDeleteCollectedPrompt(
                        promptId,
                        item.username.ifBlank { "作品 #${item.id}" },
                    )
                },
                onFilterByBaseModel = onFilterByBaseModel,
                onFilterByAuthor = onFilterByAuthor,
            )
        }

        if (hasMore || isLoadingMore) {
            item(span = StaggeredGridItemSpan.FullLine, key = "images_load_more_footer") {
                LoadMoreFooter(
                    isFilterActive = isFilterActive,
                    isLoadingMore = isLoadingMore,
                    onLoadMore = onLoadMore,
                )
            }
        }
    }
}

@Composable
private fun ImageFeedCard(
    item: DiscoveryImageItem,
    blurNsfw: Boolean,
    collectedPromptId: String?,
    onClick: () -> Unit,
    onOpenCollectedPrompt: (String) -> Unit,
    onRequestDeleteCollectedPrompt: (String) -> Unit,
    onFilterByBaseModel: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
) {
    var quickMenuExpanded by remember { mutableStateOf(false) }

    val aspect = remember(item.width, item.height) {
        if (item.width > 0 && item.height > 0) {
            (item.width.toFloat() / item.height.toFloat()).coerceIn(0.65f, 1.45f)
        } else {
            0.82f
        }
    }

    val hasWorkflow = DiscoveryContentFilterMatcher.hasWorkflow(item)
    val hasPrompt = DiscoveryContentFilterMatcher.hasPrompt(item)
    val effectiveLoraCount = remember(item) { DiscoveryContentFilterMatcher.loraCount(item) }
    val isVideo = DiscoveryContentFilterMatcher.isVideo(item)
    val effectiveBaseModel = remember(item.baseModel, item.meta?.baseModel) {
        item.baseModel.trim().ifBlank { item.meta?.baseModel?.trim().orEmpty() }
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect),
        ) {
            DiscoveryMediaSurface(
                url = item.url,
                isVideo = isVideo,
                isNsfw = item.isNsfw,
                shouldBlur = blurNsfw,
                contentDescription = item.username.ifBlank { "发现作品" },
                mediaType = item.mediaType,
                modifier = Modifier.fillMaxSize(),
            )

            // Top-start status, rating & clickable baseModel pills
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (collectedPromptId != null) {
                    CollectedStatusBadge()
                }
                if (item.nsfwLevel.isNotBlank()) {
                    RatingPill(
                        level = item.nsfwLevel,
                        isNsfw = item.isNsfw,
                    )
                }
                if (effectiveBaseModel.isNotBlank()) {
                    Surface(
                        onClick = { onFilterByBaseModel(effectiveBaseModel) },
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = effectiveBaseModel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            // Top-end consistent feature badges (含工作流 / 含 Prompt / N LoRA / 视频)
            ContentFeatureBadgeStack(
                hasWorkflow = hasWorkflow,
                hasPrompt = hasPrompt,
                loraCount = effectiveLoraCount,
                isVideo = isVideo,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            )

            // Bottom gradient info strip with clickable @author
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.74f)),
                        ),
                    )
                    .padding(horizontal = 9.dp, vertical = 7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.username.isNotBlank()) {
                        Surface(
                            onClick = { onFilterByAuthor(item.username) },
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            Text(
                                text = "@${item.username}",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    } else {
                        Text(
                            text = "#${item.id}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FavoriteBorder,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = formatCompactCount(item.statsLikes),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                        if (collectedPromptId != null) {
                            Box {
                                IconButton(
                                    onClick = { quickMenuExpanded = true },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.MoreVert,
                                        contentDescription = "已收录快捷操作",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = quickMenuExpanded,
                                    onDismissRequest = { quickMenuExpanded = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("查看已收录条目") },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        },
                                        onClick = {
                                            quickMenuExpanded = false
                                            onOpenCollectedPrompt(collectedPromptId)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "删除已收录条目",
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        },
                                        onClick = {
                                            quickMenuExpanded = false
                                            onRequestDeleteCollectedPrompt(collectedPromptId)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelGridFeed(
    items: List<DiscoveryModelItem>,
    uiState: DiscoverUiState,
    isWorkflowTab: Boolean,
    blurNsfw: Boolean,
    isFilterActive: Boolean,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    onLoadMore: () -> Unit,
    onClickModel: (DiscoveryModelItem) -> Unit,
    onOpenCollectedPrompt: (String) -> Unit,
    onRequestDeleteCollectedPrompt: (promptId: String, label: String) -> Unit,
    onRequestDeleteRemoteWorkflow: (fileName: String) -> Unit,
    onOpenModelExampleImages: (modelId: String) -> Unit,
    onFilterByBaseModel: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
    onFilterByTag: (String) -> Unit,
    onCollectWorkflowJson: (DiscoveryModelItem, DiscoveryModelVersion, DiscoveryModelFile) -> Unit,
) {
    val gridState = rememberLazyGridState()

    val shouldTriggerLoadMore by remember(items.size, hasMore, isLoadingMore, isFilterActive) {
        derivedStateOf {
            // Filtered mode disables auto-scroll pagination to avoid rate-limit storms.
            if (isFilterActive || !hasMore || isLoadingMore || items.isEmpty()) return@derivedStateOf false
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= items.size - 4
        }
    }

    LaunchedEffect(shouldTriggerLoadMore) {
        if (shouldTriggerLoadMore) {
            onLoadMore()
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(items = items, key = { it.id }) { model ->
            val collectedPromptId = remember(
                model.id,
                model.sourcePageUrl,
                uiState.collectedPromptIndex,
                uiState.activeSite?.baseUrl,
            ) {
                uiState.collectedPromptIdForModel(model)
            }
            val importedRemoteWorkflow = remember(model.id, uiState.remoteWorkflows) {
                uiState.importedRemoteWorkflowFor(model.id)
            }
            ModelFeedCard(
                model = model,
                isWorkflowTab = isWorkflowTab,
                blurNsfw = blurNsfw,
                hideNsfw = uiState.hideNsfw,
                collectedPromptId = collectedPromptId,
                importedRemoteWorkflow = importedRemoteWorkflow,
                onClick = { onClickModel(model) },
                onOpenCollectedPrompt = onOpenCollectedPrompt,
                onRequestDeleteCollectedPrompt = { promptId ->
                    onRequestDeleteCollectedPrompt(
                        promptId,
                        model.name.ifBlank { "模型 #${model.id}" },
                    )
                },
                onRequestDeleteRemoteWorkflow = onRequestDeleteRemoteWorkflow,
                onOpenModelExampleImages = onOpenModelExampleImages,
                onFilterByBaseModel = onFilterByBaseModel,
                onFilterByAuthor = onFilterByAuthor,
                onFilterByTag = onFilterByTag,
                onCollectWorkflowJson = onCollectWorkflowJson,
            )
        }

        if (hasMore || isLoadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "models_load_more_footer") {
                LoadMoreFooter(
                    isFilterActive = isFilterActive,
                    isLoadingMore = isLoadingMore,
                    onLoadMore = onLoadMore,
                )
            }
        }
    }
}

@Composable
private fun ModelFeedCard(
    model: DiscoveryModelItem,
    isWorkflowTab: Boolean,
    blurNsfw: Boolean,
    hideNsfw: Boolean,
    collectedPromptId: String?,
    importedRemoteWorkflow: ComfyRemoteWorkflowInfo?,
    onClick: () -> Unit,
    onOpenCollectedPrompt: (String) -> Unit,
    onRequestDeleteCollectedPrompt: (String) -> Unit,
    onRequestDeleteRemoteWorkflow: (String) -> Unit,
    onOpenModelExampleImages: (String) -> Unit,
    onFilterByBaseModel: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
    onFilterByTag: (String) -> Unit,
    onCollectWorkflowJson: (DiscoveryModelItem, DiscoveryModelVersion, DiscoveryModelFile) -> Unit,
) {
    var quickMenuExpanded by remember { mutableStateOf(false) }

    val firstVersion = model.versions.firstOrNull()
    val cover = if (hideNsfw) {
        model.selectedPreview?.takeUnless { it.isNsfw }
            ?: firstVersion?.previewImages?.firstOrNull { !it.isNsfw }
    } else {
        model.selectedPreview ?: firstVersion?.previewImages?.firstOrNull()
    }
    val effectiveNsfw = model.nsfw || (cover?.isNsfw == true)
    val isWorkflowItem = isWorkflowTab ||
        model.type.equals("Workflows", ignoreCase = true) ||
        model.type.equals("ComfyWorkflows", ignoreCase = true)
    val workflowFileInfo = remember(model, isWorkflowItem) {
        if (isWorkflowItem) WorkflowFileClassifier.inspect(model) else null
    }
    val coverHasWorkflow = model.hasWorkflow || (cover?.let(DiscoveryContentFilterMatcher::hasWorkflow) == true)
    val coverHasPrompt = model.hasPrompt || (cover?.let(DiscoveryContentFilterMatcher::hasPrompt) == true)
    val coverLoraCount = maxOf(
        model.loraCount,
        cover?.let(DiscoveryContentFilterMatcher::loraCount) ?: 0,
    )
    val coverIsVideo = model.hasVideo || (cover?.let(DiscoveryContentFilterMatcher::isVideo) == true)
    val importedFileName = importedRemoteWorkflow?.let { info ->
        info.name.ifBlank { info.path.substringAfterLast('/') }
    }
    val directCollectFile = if (isWorkflowItem && workflowFileInfo?.isDirectJson == true && firstVersion != null) {
        workflowFileInfo.primaryFile
    } else {
        null
    }
    val hasQuickMenuActions = collectedPromptId != null || importedFileName != null || directCollectFile != null

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.85f),
            ) {
                DiscoveryMediaSurface(
                    url = cover?.url.orEmpty(),
                    isVideo = coverIsVideo,
                    isNsfw = effectiveNsfw,
                    shouldBlur = blurNsfw,
                    contentDescription = model.name,
                    mediaType = cover?.mediaType.orEmpty(),
                    modifier = Modifier.fillMaxSize(),
                )

                // Top-left status, workflow file badge, type & clickable baseModel badges
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (collectedPromptId != null) {
                        CollectedStatusBadge()
                    }
                    if (importedRemoteWorkflow != null) {
                        ImportedComfyStatusBadge()
                    }
                    workflowFileInfo?.let { info ->
                        WorkflowFileTypeBadge(fileInfo = info)
                    }
                    val typeLabel = when {
                        model.type.equals("ComfyWorkflows", ignoreCase = true) -> "ComfyWorkflows"
                        isWorkflowTab -> "工作流"
                        else -> model.type.ifBlank { "Model" }
                    }
                    OverlayPill(
                        text = typeLabel,
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                    firstVersion?.baseModel?.takeIf { it.isNotBlank() }?.let { bm ->
                        Surface(
                            onClick = { onFilterByBaseModel(bm) },
                            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.82f),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = bm,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                if (effectiveNsfw) {
                    RatingPill(
                        level = model.nsfwLevel.ifBlank { "NSFW" },
                        isNsfw = true,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(7.dp),
                    )
                }

                // Bottom-end consistent content feature badges
                ContentFeatureBadgeStack(
                    hasWorkflow = coverHasWorkflow,
                    hasPrompt = coverHasPrompt,
                    loraCount = coverLoraCount,
                    isVideo = coverIsVideo,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = model.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                // Clickable @author + compact 示例图 button row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (model.creatorName.isNotBlank()) {
                        Surface(
                            onClick = { onFilterByAuthor(model.creatorName) },
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            Text(
                                text = "@${model.creatorName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Surface(
                        onClick = { onOpenModelExampleImages(model.id) },
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = "示例图",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Compact clickable #tag chips (up to 2 on card)
                val visibleCardTags = remember(model.tags) {
                    model.tags.map { it.trim() }.filter { it.isNotEmpty() }.take(2)
                }
                if (visibleCardTags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        visibleCardTags.forEach { tag ->
                            Surface(
                                onClick = { onFilterByTag(tag) },
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = RoundedCornerShape(5.dp),
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = formatCompactCount(model.downloadCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (model.rating > 0.0) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.StarOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f", model.rating),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (hasQuickMenuActions) {
                            Box {
                                IconButton(
                                    onClick = { quickMenuExpanded = true },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.MoreVert,
                                        contentDescription = "快捷管理操作",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                DropdownMenu(
                                    expanded = quickMenuExpanded,
                                    onDismissRequest = { quickMenuExpanded = false },
                                ) {
                                    if (directCollectFile != null && firstVersion != null) {
                                        DropdownMenuItem(
                                            text = { Text("收入提示词库（解析依赖）") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.BookmarkAdd,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                quickMenuExpanded = false
                                                onCollectWorkflowJson(model, firstVersion, directCollectFile)
                                            },
                                        )
                                    }
                                    if (collectedPromptId != null) {
                                        DropdownMenuItem(
                                            text = { Text("查看已收录条目") },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                quickMenuExpanded = false
                                                onOpenCollectedPrompt(collectedPromptId)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "删除已收录条目",
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.DeleteOutline,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                quickMenuExpanded = false
                                                onRequestDeleteCollectedPrompt(collectedPromptId)
                                            },
                                        )
                                    }
                                    if (importedFileName != null) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "删除 ComfyUI 云端工作流",
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.DeleteOutline,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            },
                                            onClick = {
                                                quickMenuExpanded = false
                                                onRequestDeleteRemoteWorkflow(importedFileName)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadMoreFooter(
    isFilterActive: Boolean,
    isLoadingMore: Boolean,
    onLoadMore: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoadingMore) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    text = if (isFilterActive) "正在向后扫描更多…" else "正在加载更多…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            FilledTonalButton(
                onClick = onLoadMore,
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(if (isFilterActive) "继续向后扫描更多" else "加载更多")
            }
        }
    }
}

@Composable
private fun SafeModeAllSitesHiddenState(
    hiddenCount: Int,
    onDisableHideNsfw: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.size(72.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            Text(
                text = "NSFW 隐藏开关已启用",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )

            Text(
                text = "当前已配置的 $hiddenCount 个发现榜站点均被标记为 NSFW 专属站点，已在安全模式下自动隐藏。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onDisableHideNsfw,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("关闭 NSFW 隐藏开关")
                }
                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("站点管理")
                }
            }
        }
    }
}

@Composable
private fun DiscoverFilteredEmptyState(
    totalScannedCount: Int,
    hasMore: Boolean,
    isLoadingMore: Boolean,
    onContinueScanning: () -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "本批暂无完全匹配项",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "当前筛选已扫描 $totalScannedCount 条，本批暂无完全匹配项",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasMore) {
                Button(
                    onClick = onContinueScanning,
                    enabled = !isLoadingMore,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    if (isLoadingMore) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在扫描…")
                    } else {
                        Text("继续向后扫描")
                    }
                }
            }
            OutlinedButton(
                onClick = onClearFilters,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("清除筛选")
            }
        }
    }
}

@Composable
private fun NoDiscoverySiteEmptyState(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.size(72.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Explore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            Text(
                text = "尚未配置发现榜站点源",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )

            Text(
                text = "AtelierP 不预置任何固定第三方域名。请前往「站点与服务器管理」添加兼容 API v1 协议的社区站点源，即可浏览图片榜、模型榜与工作流榜。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("前往站点与服务器管理")
            }
        }
    }
}

@Composable
private fun PickActiveSiteState(
    sites: List<DiscoverySiteConfig>,
    onSelectSite: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "请选择一个发现榜站点源",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            sites.forEach { site ->
                Surface(
                    onClick = { onSelectSite(site.id) },
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = site.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = site.baseUrl,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            TextButton(onClick = onOpenSettings) {
                Text("管理站点源")
            }
        }
    }
}

@Composable
private fun DiscoverErrorState(
    message: String,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.CloudOff,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(44.dp),
        )
        Text(
            text = "加载榜单失败",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onRetry, shape = RoundedCornerShape(10.dp)) {
                Text("重试")
            }
            OutlinedButton(onClick = onOpenSettings, shape = RoundedCornerShape(10.dp)) {
                Text("检查站点配置")
            }
        }
    }
}

@Composable
private fun DiscoverEmptyResultsState(
    hasActiveFilters: Boolean,
    onClearFilters: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "未找到匹配的内容",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = if (hasActiveFilters) {
                "尝试调整关键词、底模或类型筛选条件。"
            } else {
                "该榜单当前返回为空，可稍后重试或切换时间周期。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasActiveFilters) {
                FilledTonalButton(onClick = onClearFilters) {
                    Text("清除筛选")
                }
            }
            OutlinedButton(onClick = onRefresh) {
                Text("刷新")
            }
        }
    }
}
