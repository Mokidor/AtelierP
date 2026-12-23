package com.mokidor.atelierp.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mokidor.atelierp.domain.model.ComfyRemoteWorkflowInfo
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.GpuDeviceInfo
import com.mokidor.atelierp.domain.model.RemoteDownloadTask
import com.mokidor.atelierp.domain.model.WorkflowTemplate
import com.mokidor.atelierp.ui.theme.AtelierPMonoTextStyle
import com.mokidor.atelierp.ui.theme.StudioSuccessDark
import com.mokidor.atelierp.ui.theme.StudioSuccessLight
import com.mokidor.atelierp.ui.theme.StudioWarningDark
import com.mokidor.atelierp.ui.theme.StudioWarningLight
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private enum class ServerConsoleTab(val label: String) {
    STATUS("状态与显存"),
    WORKFLOWS("工作流管理"),
    DOWNLOADER("远程下载"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ServerConsoleSheet(
    server: ComfyServerConfig,
    consoleState: ServerConsoleState,
    localTemplates: List<WorkflowTemplate> = emptyList(),
    onDismiss: () -> Unit,
    onRefreshConsole: () -> Unit,
    onFreeVram: () -> Unit,
    onInterruptServer: () -> Unit,
    onRefreshRemoteWorkflows: () -> Unit = {},
    onUpdateWorkflowSearchQuery: (String) -> Unit = {},
    onDeleteRemoteWorkflow: (fileName: String) -> Unit = {},
    onDeleteLocalTemplate: (templateId: String) -> Unit = {},
    onRefreshRemoteDownloads: () -> Unit,
    onSubmitRemoteDownload: (url: String, targetDir: String, filename: String?) -> Unit,
    onDismissFeedback: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val successColor = if (isDarkTheme) StudioSuccessDark else StudioSuccessLight
    val warningColor = if (isDarkTheme) StudioWarningDark else StudioWarningLight

    val tabs = remember(server.capabilities.supportsColabDownloader) {
        buildList {
            add(ServerConsoleTab.STATUS)
            add(ServerConsoleTab.WORKFLOWS)
            if (server.capabilities.supportsColabDownloader) {
                add(ServerConsoleTab.DOWNLOADER)
            }
        }
    }
    var selectedTabIndex by rememberSaveable(server.id) { mutableIntStateOf(0) }
    val safeTabIndex = selectedTabIndex.coerceIn(0, tabs.lastIndex)
    val currentTab = tabs[safeTabIndex]

    val isHeaderRefreshing = when (currentTab) {
        ServerConsoleTab.STATUS -> consoleState.isLoadingConsole
        ServerConsoleTab.WORKFLOWS -> consoleState.isLoadingWorkflows
        ServerConsoleTab.DOWNLOADER -> consoleState.isLoadingRemoteDownloads
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "服务器控制台",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${server.alias} · ${server.baseUrl}",
                        style = AtelierPMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        when (currentTab) {
                            ServerConsoleTab.STATUS -> onRefreshConsole()
                            ServerConsoleTab.WORKFLOWS -> onRefreshRemoteWorkflows()
                            ServerConsoleTab.DOWNLOADER -> onRefreshRemoteDownloads()
                        }
                    },
                    enabled = !isHeaderRefreshing,
                ) {
                    if (isHeaderRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新当前页",
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            PrimaryTabRow(
                selectedTabIndex = safeTabIndex,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                tabs.forEachIndexed { index, tab ->
                    Tab(
                        selected = safeTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = {
                            Text(
                                text = tab.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Feedback banners shared across tabs
                consoleState.consoleMessage?.let { message ->
                    ConsoleStatusBanner(
                        text = message,
                        isError = false,
                        accentColor = successColor,
                        onDismiss = onDismissFeedback,
                    )
                }
                consoleState.consoleError?.let { error ->
                    ConsoleStatusBanner(
                        text = error,
                        isError = true,
                        accentColor = MaterialTheme.colorScheme.error,
                        onDismiss = onDismissFeedback,
                    )
                }

                when (currentTab) {
                    ServerConsoleTab.STATUS -> {
                        ServerStatusAndVramTab(
                            consoleState = consoleState,
                            warningColor = warningColor,
                            onRefreshConsole = onRefreshConsole,
                            onFreeVram = onFreeVram,
                            onInterruptServer = onInterruptServer,
                        )
                    }
                    ServerConsoleTab.WORKFLOWS -> {
                        WorkflowManagementTab(
                            serverAlias = server.alias,
                            consoleState = consoleState,
                            localTemplates = localTemplates,
                            onRefreshRemoteWorkflows = onRefreshRemoteWorkflows,
                            onUpdateSearchQuery = onUpdateWorkflowSearchQuery,
                            onDeleteRemoteWorkflow = onDeleteRemoteWorkflow,
                            onDeleteLocalTemplate = onDeleteLocalTemplate,
                        )
                    }
                    ServerConsoleTab.DOWNLOADER -> {
                        if (server.capabilities.supportsColabDownloader) {
                            RemoteDownloaderPanel(
                                availableDirs = consoleState.remoteDownloadDirs.ifEmpty {
                                    server.capabilities.colabDownloadDirs
                                },
                                consoleState = consoleState,
                                successColor = successColor,
                                onRefreshTasks = onRefreshRemoteDownloads,
                                onSubmitDownload = onSubmitRemoteDownload,
                                onDismissFeedback = onDismissFeedback,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServerStatusAndVramTab(
    consoleState: ServerConsoleState,
    warningColor: androidx.compose.ui.graphics.Color,
    onRefreshConsole: () -> Unit,
    onFreeVram: () -> Unit,
    onInterruptServer: () -> Unit,
) {
    // System version badges
    consoleState.systemStats?.let { stats ->
        val badges = buildList {
            if (stats.comfyuiVersion.isNotBlank()) add("ComfyUI ${stats.comfyuiVersion}")
            if (stats.os.isNotBlank()) add("OS ${stats.os}")
            if (stats.pythonVersion.isNotBlank()) {
                add("Python ${stats.pythonVersion.substringBefore(" ").take(24)}")
            }
        }
        if (badges.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                badges.forEach { badge ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }

    // GPU Devices section
    Text(
        text = "GPU 与显存监控",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )

    val devices = consoleState.systemStats?.devices.orEmpty()
    when {
        consoleState.isLoadingConsole && devices.isEmpty() -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "正在获取服务器系统与显存信息…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        devices.isEmpty() -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            ) {
                Text(
                    text = "暂未获取到 GPU 设备数据，请点击「刷新状态」重试。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        else -> {
            devices.forEach { device ->
                GpuDeviceCard(
                    device = device,
                    warningColor = warningColor,
                )
            }
        }
    }

    // Queue & Server Actions card
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "队列与控制操作",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            val running = consoleState.queueStatus?.runningCount ?: 0
            val pending = consoleState.queueStatus?.pendingCount ?: 0

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                QueueMetricTile(
                    label = "运行中",
                    value = running.toString(),
                    highlighted = running > 0,
                    modifier = Modifier.weight(1f),
                )
                QueueMetricTile(
                    label = "排队中",
                    value = pending.toString(),
                    highlighted = pending > 0,
                    modifier = Modifier.weight(1f),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onRefreshConsole,
                    enabled = !consoleState.isLoadingConsole && !consoleState.isRunningAction,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("刷新状态")
                }

                FilledTonalButton(
                    onClick = onFreeVram,
                    enabled = !consoleState.isRunningAction,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("释放显存 (Free VRAM)")
                }

                OutlinedButton(
                    onClick = onInterruptServer,
                    enabled = !consoleState.isRunningAction,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.StopCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("中断当前任务 (Interrupt)")
                }
            }
        }
    }
}

@Composable
private fun GpuDeviceCard(
    device: GpuDeviceInfo,
    warningColor: androidx.compose.ui.graphics.Color,
) {
    val totalBytes = device.vramTotal.coerceAtLeast(0L)
    val usedBytes = (totalBytes - device.vramFree).coerceAtLeast(0L)
    val usageRatio = if (totalBytes > 0L) {
        (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        0f
    }
    val usagePercent = (usageRatio * 100f).roundToInt()

    val barColor = when {
        usageRatio >= 0.85f -> MaterialTheme.colorScheme.error
        usageRatio >= 0.65f -> warningColor
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = device.name.ifBlank { "未知 GPU 设备" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (device.type.isNotBlank()) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = device.type.uppercase(Locale.US),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "显存占用：${formatGiB(usedBytes)} / ${formatGiB(totalBytes)} GB",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "$usagePercent%",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = barColor,
                )
            }

            LinearProgressIndicator(
                progress = { usageRatio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
            )

            if (device.torchVramTotal > 0L) {
                val torchUsed = (device.torchVramTotal - device.torchVramFree).coerceAtLeast(0L)
                Text(
                    text = "Torch 显存池：${formatGiB(torchUsed)} / ${formatGiB(device.torchVramTotal)} GB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun QueueMetricTile(
    label: String,
    value: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = "$label: $value",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteDownloaderPanel(
    availableDirs: List<String>,
    consoleState: ServerConsoleState,
    successColor: androidx.compose.ui.graphics.Color,
    onRefreshTasks: () -> Unit,
    onSubmitDownload: (url: String, targetDir: String, filename: String?) -> Unit,
    onDismissFeedback: () -> Unit,
) {
    var selectedDir by rememberSaveable { mutableStateOf("") }
    var dirMenuExpanded by remember { mutableStateOf(false) }
    var downloadUrl by rememberSaveable { mutableStateOf("") }
    var customFilename by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(availableDirs) {
        if (selectedDir.isBlank() && availableDirs.isNotEmpty()) {
            selectedDir = availableDirs.first()
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "远程模型下载面板",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                IconButton(
                    onClick = onRefreshTasks,
                    enabled = !consoleState.isLoadingRemoteDownloads,
                ) {
                    if (consoleState.isLoadingRemoteDownloads) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新下载任务",
                        )
                    }
                }
            }

            // Directory selector
            ExposedDropdownMenuBox(
                expanded = dirMenuExpanded,
                onExpandedChange = { dirMenuExpanded = !dirMenuExpanded },
            ) {
                OutlinedTextField(
                    value = selectedDir,
                    onValueChange = { selectedDir = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryEditable),
                    label = { Text("目标模型目录") },
                    placeholder = { Text("选择或输入目录名（例如 checkpoints / loras）") },
                    singleLine = true,
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = dirMenuExpanded)
                    },
                )
                if (availableDirs.isNotEmpty()) {
                    ExposedDropdownMenu(
                        expanded = dirMenuExpanded,
                        onDismissRequest = { dirMenuExpanded = false },
                    ) {
                        availableDirs.forEach { dir ->
                            DropdownMenuItem(
                                text = { Text(dir, style = AtelierPMonoTextStyle) },
                                onClick = {
                                    selectedDir = dir
                                    dirMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = downloadUrl,
                onValueChange = { downloadUrl = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("模型下载 URL") },
                placeholder = { Text("输入模型直链 URL（无内置地址）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )

            OutlinedTextField(
                value = customFilename,
                onValueChange = { customFilename = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("保存文件名（可选）") },
                placeholder = { Text("留空则由服务端自动解析文件名") },
                singleLine = true,
            )

            Button(
                onClick = {
                    onSubmitDownload(downloadUrl, selectedDir, customFilename.ifBlank { null })
                    downloadUrl = ""
                    customFilename = ""
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = downloadUrl.isNotBlank() &&
                    selectedDir.isNotBlank() &&
                    !consoleState.isSubmittingRemoteDownload,
            ) {
                if (consoleState.isSubmittingRemoteDownload) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("正在提交下载…")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("提交到服务器后台下载")
                }
            }

            consoleState.remoteDownloadMessage?.let { msg ->
                ConsoleStatusBanner(
                    text = msg,
                    isError = false,
                    accentColor = successColor,
                    onDismiss = onDismissFeedback,
                )
            }
            consoleState.remoteDownloadError?.let { err ->
                ConsoleStatusBanner(
                    text = err,
                    isError = true,
                    accentColor = MaterialTheme.colorScheme.error,
                    onDismiss = onDismissFeedback,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "下载任务列表（每 4 秒自动刷新）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${consoleState.remoteDownloadTasks.size} 项",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (consoleState.remoteDownloadTasks.isEmpty()) {
                Text(
                    text = "当前没有进行中或历史远程下载任务。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    consoleState.remoteDownloadTasks.forEach { task ->
                        RemoteDownloadTaskItem(task = task)
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteDownloadTaskItem(task: RemoteDownloadTask) {
    val normalizedProgress = if (task.progress > 1f) {
        (task.progress / 100f).coerceIn(0f, 1f)
    } else {
        task.progress.coerceIn(0f, 1f)
    }
    val percent = (normalizedProgress * 100f).roundToInt()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = task.filename.ifBlank { task.url.ifBlank { task.id } },
                    style = AtelierPMonoTextStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = task.status.ifBlank { "running" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "目录：${task.targetDir.ifBlank { "-" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "$percent%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            LinearProgressIndicator(
                progress = { normalizedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                strokeCap = StrokeCap.Round,
            )

            if (task.message.isNotBlank()) {
                Text(
                    text = task.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ConsoleStatusBanner(
    text: String,
    isError: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircleOutline,
                contentDescription = null,
                tint = if (isError) MaterialTheme.colorScheme.onErrorContainer else accentColor,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭提示",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun WorkflowManagementTab(
    serverAlias: String,
    consoleState: ServerConsoleState,
    localTemplates: List<WorkflowTemplate>,
    onRefreshRemoteWorkflows: () -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onDeleteRemoteWorkflow: (fileName: String) -> Unit,
    onDeleteLocalTemplate: (templateId: String) -> Unit,
) {
    var pendingDeleteRemote by remember { mutableStateOf<ComfyRemoteWorkflowInfo?>(null) }
    var pendingDeleteLocal by remember { mutableStateOf<WorkflowTemplate?>(null) }

    val query = consoleState.workflowSearchQuery.trim()
    val filteredRemote = remember(consoleState.remoteWorkflows, query) {
        if (query.isEmpty()) {
            consoleState.remoteWorkflows
        } else {
            consoleState.remoteWorkflows.filter { info ->
                info.name.contains(query, ignoreCase = true) ||
                    info.path.contains(query, ignoreCase = true)
            }
        }
    }
    val filteredLocal = remember(localTemplates, query) {
        if (query.isEmpty()) {
            localTemplates
        } else {
            localTemplates.filter { tpl ->
                tpl.name.contains(query, ignoreCase = true) ||
                    tpl.description.contains(query, ignoreCase = true)
            }
        }
    }

    // Search bar + Refresh button
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = consoleState.workflowSearchQuery,
            onValueChange = onUpdateSearchQuery,
            modifier = Modifier.weight(1f),
            placeholder = { Text("搜索远端工作流或本地模板…") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = {
                if (consoleState.workflowSearchQuery.isNotEmpty()) {
                    IconButton(onClick = { onUpdateSearchQuery("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清除搜索",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            singleLine = true,
        )

        FilledTonalIconButton(
            onClick = onRefreshRemoteWorkflows,
            enabled = !consoleState.isLoadingWorkflows,
        ) {
            if (consoleState.isLoadingWorkflows) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "刷新远端工作流列表",
                )
            }
        }
    }

    // Section 1: Remote ComfyUI Workflows (workflows/*.json)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudQueue,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "远端 ComfyUI 工作流 (workflows/*.json)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (query.isEmpty()) {
                        "${consoleState.remoteWorkflows.size} 项"
                    } else {
                        "${filteredRemote.size}/${consoleState.remoteWorkflows.size}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when {
                consoleState.isLoadingWorkflows && consoleState.remoteWorkflows.isEmpty() -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = "正在读取 ComfyUI workflows 目录…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                consoleState.remoteWorkflows.isEmpty() -> {
                    Text(
                        text = "服务端 workflows 目录暂无 .json 工作流文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                filteredRemote.isEmpty() -> {
                    Text(
                        text = "未找到匹配「$query」的远端工作流。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        filteredRemote.forEach { info ->
                            val deleteTarget = remoteDeleteTarget(info)
                            val isDeleting = consoleState.deletingWorkflowName == deleteTarget
                            RemoteWorkflowRowCard(
                                info = info,
                                deleteTarget = deleteTarget,
                                isDeleting = isDeleting,
                                onRequestDelete = { pendingDeleteRemote = info },
                            )
                        }
                    }
                }
            }
        }
    }

    // Section 2: Local Custom Templates
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "本地自定义模板",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = if (query.isEmpty()) {
                        "${localTemplates.size} 项"
                    } else {
                        "${filteredLocal.size}/${localTemplates.size}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when {
                localTemplates.isEmpty() -> {
                    Text(
                        text = "暂无已保存的本地自定义工作流模板。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                filteredLocal.isEmpty() -> {
                    Text(
                        text = "未找到匹配「$query」的本地模板。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        filteredLocal.forEach { template ->
                            LocalTemplateRowCard(
                                template = template,
                                onRequestDelete = { pendingDeleteLocal = template },
                            )
                        }
                    }
                }
            }
        }
    }

    // Confirm delete remote ComfyUI workflow AlertDialog
    pendingDeleteRemote?.let { targetInfo ->
        val deleteTarget = remoteDeleteTarget(targetInfo)
        val displayName = targetInfo.name.ifBlank { deleteTarget.substringAfterLast('/') }
        AlertDialog(
            onDismissRequest = { pendingDeleteRemote = null },
            title = { Text("删除远端 ComfyUI 工作流") },
            text = {
                Text(
                    text = "确定要从服务器「$serverAlias」的 workflows 目录删除「$displayName」吗？此操作不可撤销。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteRemote = null
                        onDeleteRemoteWorkflow(deleteTarget)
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
                TextButton(onClick = { pendingDeleteRemote = null }) {
                    Text("取消")
                }
            },
        )
    }

    // Confirm delete local custom template AlertDialog
    pendingDeleteLocal?.let { targetTemplate ->
        AlertDialog(
            onDismissRequest = { pendingDeleteLocal = null },
            title = { Text("删除本地自定义模板") },
            text = {
                Text(
                    text = "确定要删除本地模板「${targetTemplate.name}」吗？此操作仅删除本地保存的模板，不影响提示词图库条目。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteLocal = null
                        onDeleteLocalTemplate(targetTemplate.id)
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
                TextButton(onClick = { pendingDeleteLocal = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun RemoteWorkflowRowCard(
    info: ComfyRemoteWorkflowInfo,
    deleteTarget: String,
    isDeleting: Boolean,
    onRequestDelete: () -> Unit,
) {
    val displayName = info.name.ifBlank { deleteTarget.substringAfterLast('/') }
    val sizeText = formatFileSize(info.sizeBytes)
    val modifiedText = remember(info.modifiedAtEpochSec) {
        formatEpochSeconds(info.modifiedAtEpochSec)
    }
    val metaLine = buildList {
        if (deleteTarget != displayName && deleteTarget.isNotBlank()) {
            add(deleteTarget)
        }
        add("大小：$sizeText")
        if (modifiedText != null) {
            add("修改：$modifiedText")
        }
    }.joinToString(" · ")

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = displayName,
                    style = AtelierPMonoTextStyle.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = metaLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            TextButton(
                onClick = onRequestDelete,
                enabled = !isDeleting,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("删除", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun LocalTemplateRowCard(
    template: WorkflowTemplate,
    onRequestDelete: () -> Unit,
) {
    val updatedText = remember(template.updatedAt) { formatEpochMillis(template.updatedAt) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = template.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (template.description.isNotBlank()) {
                    Text(
                        text = template.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (updatedText != null) {
                    Text(
                        text = "更新：$updatedText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            TextButton(
                onClick = onRequestDelete,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("删除", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private fun remoteDeleteTarget(info: ComfyRemoteWorkflowInfo): String {
    val cleanPath = info.path
        .trim()
        .replace('\\', '/')
        .trimStart('/')
        .removePrefix("workflows/")
        .trimStart('/')
    return cleanPath.ifBlank { info.name.trim() }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "-"
    val kib = 1024.0
    val mib = kib * 1024.0
    return when {
        bytes >= mib -> String.format(Locale.US, "%.2f MB", bytes / mib)
        bytes >= kib -> String.format(Locale.US, "%.1f KB", bytes / kib)
        else -> "$bytes B"
    }
}

private fun formatEpochSeconds(epochSec: Double?): String? {
    if (epochSec == null || !epochSec.isFinite() || epochSec <= 0.0) return null
    val epochMillis = if (epochSec > 100_000_000_000.0) {
        epochSec.toLong()
    } else {
        (epochSec * 1000.0).toLong()
    }
    return formatEpochMillis(epochMillis)
}

private fun formatEpochMillis(epochMs: Long): String? {
    if (epochMs <= 0L) return null
    return runCatching {
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
        formatter.format(Instant.ofEpochMilli(epochMs))
    }.getOrNull()
}

private fun formatGiB(bytes: Long): String {
    val gib = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    return String.format(Locale.US, "%.2f", gib)
}
