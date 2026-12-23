package com.mokidor.atelierp.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mokidor.atelierp.BuildConfig
import com.mokidor.atelierp.data.local.CrashLogStore
import com.mokidor.atelierp.domain.comfyui.NsfwContentDetector
import com.mokidor.atelierp.domain.comfyui.OpenWeightsStandardCatalog
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DependencySyncSettings
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.UserErrorMapper
import com.mokidor.atelierp.ui.theme.AtelierPMonoTextStyle
import com.mokidor.atelierp.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    updateSectionSlot: (@Composable () -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val hideNsfw by viewModel.hideNsfw.collectAsStateWithLifecycle()
    val dependencySettings by viewModel.dependencySettings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    var showServerDialog by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<ComfyServerConfig?>(null) }
    var deletingServer by remember { mutableStateOf<ComfyServerConfig?>(null) }

    var showSiteDialog by remember { mutableStateOf(false) }
    var editingSite by remember { mutableStateOf<DiscoverySiteConfig?>(null) }
    var deletingSite by remember { mutableStateOf<DiscoverySiteConfig?>(null) }

    var showCatalogDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var lastCrashLog by remember { mutableStateOf<String?>(null) }
    var showCrashLogDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        lastCrashLog = withContext(Dispatchers.IO) {
            CrashLogStore.readLastCrashLog(context)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val exportResult = viewModel.exportBackupJson()
            exportResult.onSuccess { json ->
                val writeResult = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(StandardCharsets.UTF_8))
                            out.flush()
                        } ?: error("无法打开所选目标文件进行写入")
                    }
                }
                writeResult.onSuccess {
                    viewModel.postStatusMessage("JSON 备份导出成功（不含任何密钥）")
                }.onFailure { err ->
                    viewModel.postStatusMessage("写入备份文件失败：${UserErrorMapper.toUserMessage(err)}")
                }
            }.onFailure { err ->
                viewModel.postStatusMessage("生成备份数据失败：${UserErrorMapper.toUserMessage(err)}")
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val readResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).readText()
                    } ?: error("无法读取所选备份文件")
                }
            }
            readResult.onSuccess { json ->
                viewModel.importBackupJson(json)
                    .onSuccess { res ->
                        viewModel.postStatusMessage(
                            "导入完成：新增 ${res.totalImported} 项（提示词 ${res.promptsImported}、服务器 ${res.serversImported}、站点 ${res.discoverySitesImported}、模板 ${res.templatesImported}），跳过重复 ${res.totalSkipped} 项",
                        )
                    }
                    .onFailure { err ->
                        viewModel.postStatusMessage("导入备份失败：${UserErrorMapper.toUserMessage(err)}")
                    }
            }.onFailure { err ->
                viewModel.postStatusMessage("读取备份文件失败：${UserErrorMapper.toUserMessage(err)}")
            }
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = message,
            duration = SnackbarDuration.Short,
        )
        viewModel.consumeStatusMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "站点与设置",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // 1. ComfyUI Servers
            item(key = "section_comfy_servers") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Outlined.Dns,
                        title = "ComfyUI 服务器管理",
                        subtitle = "支持局域网、隧道反代及多鉴权方式，自动探测服务端扩展能力",
                        action = {
                            FilledTonalButton(
                                onClick = {
                                    editingServer = null
                                    showServerDialog = true
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("添加")
                            }
                        },
                    )

                    if (uiState.servers.isEmpty()) {
                        EmptySectionCard(
                            message = "尚未配置 ComfyUI 服务器。添加服务器地址与可选鉴权后，即可在生图工作台与发现榜中直连使用。",
                            actionLabel = "添加 ComfyUI 服务器",
                            onAction = {
                                editingServer = null
                                showServerDialog = true
                            },
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            uiState.servers.forEach { server ->
                                ComfyServerCard(
                                    server = server,
                                    isTesting = uiState.testingServerId == server.id,
                                    anyTesting = uiState.testingServerId != null,
                                    probeMessage = uiState.probeResults[server.id],
                                    probeSucceeded = uiState.probeSuccess[server.id],
                                    onSelectActive = { viewModel.setActiveServer(server.id) },
                                    onTestConnection = { viewModel.testServerConnection(server) },
                                    onEdit = {
                                        editingServer = server
                                        showServerDialog = true
                                    },
                                    onDelete = { deletingServer = server },
                                )
                            }
                        }
                    }
                }
            }

            // 2. Global NSFW Safe Mode & Discovery Sites
            item(key = "section_nsfw_safe_mode") {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (hideNsfw) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ),
                    border = BorderStroke(
                        width = if (hideNsfw) 1.5.dp else 1.dp,
                        color = if (hideNsfw) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = if (hideNsfw) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = if (hideNsfw) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "NSFW 隐藏开关",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "开启时自动隐藏 NSFW 专属发现站（如 Red 类站点）及已生成的 NSFW 图片；关闭时全部显示",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = hideNsfw,
                            onCheckedChange = viewModel::setHideNsfw,
                        )
                    }
                }
            }

            item(key = "section_discovery_sites") {
                val visibleSites = remember(uiState.discoverySites, hideNsfw) {
                    if (hideNsfw) {
                        uiState.discoverySites.filterNot {
                            NsfwContentDetector.isSiteHiddenBySafeMode(it, true)
                        }
                    } else {
                        uiState.discoverySites
                    }
                }
                val hiddenNsfwCount = (uiState.discoverySites.size - visibleSites.size).coerceAtLeast(0)

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Outlined.Explore,
                        title = "发现榜站点源管理",
                        subtitle = "自定义兼容 API v1 协议的社区站点源，不预置任何固定域名",
                        action = {
                            FilledTonalButton(
                                onClick = {
                                    editingSite = null
                                    showSiteDialog = true
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("添加")
                            }
                        },
                    )

                    if (hideNsfw && hiddenNsfwCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "已自动隐藏 $hiddenNsfwCount 个 NSFW 站点（关闭 NSFW 隐藏开关后全部显示）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                                TextButton(
                                    onClick = { viewModel.setHideNsfw(false) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                ) {
                                    Text("关闭开关", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    if (visibleSites.isEmpty() && hiddenNsfwCount == 0) {
                        EmptySectionCard(
                            message = "尚未添加发现榜站点源。添加自定义站点地址后，即可在「发现榜」浏览图片榜、模型榜与工作流榜。",
                            actionLabel = "添加发现榜站点源",
                            onAction = {
                                editingSite = null
                                showSiteDialog = true
                            },
                        )
                    } else if (visibleSites.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            visibleSites.forEach { site ->
                                DiscoverySiteCard(
                                    site = site,
                                    onSelectActive = { viewModel.setActiveDiscoverySite(site.id) },
                                    onEdit = {
                                        editingSite = site
                                        showSiteDialog = true
                                    },
                                    onDelete = { deletingSite = site },
                                )
                            }
                        }
                    }
                }
            }

            // 3. Workflow Dependency & Open Weights Sync
            item(key = "section_dependency_sync") {
                DependencySyncSection(
                    settings = dependencySettings,
                    onToggleAutoDownload = viewModel::setAutoDownloadOnCollect,
                    onSaveOpenWeightsHubUrl = viewModel::setOpenWeightsHubBaseUrl,
                    onSaveWeightsIndexHubUrl = viewModel::setWeightsIndexHubBaseUrl,
                    onOpenCatalogManager = { showCatalogDialog = true },
                )
            }

            // 4. Backup & Restore
            item(key = "section_backup") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Outlined.Security,
                        title = "数据备份与恢复",
                        subtitle = "使用系统文件选择器导出或迁移本地资产数据",
                    )

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Security,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "备份文件仅包含提示词、模板与站点基础配置，绝对不含任何 API Key 或密码（密钥均使用 Android Keystore 加密存储）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = {
                                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
                                            .format(Date())
                                        exportBackupLauncher.launch("atelierp-backup-$stamp.json")
                                    },
                                    enabled = !uiState.isBackupBusy,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Upload,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("导出 JSON 备份", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                OutlinedButton(
                                    onClick = {
                                        importBackupLauncher.launch(
                                            arrayOf("application/json", "text/plain", "*/*"),
                                        )
                                    },
                                    enabled = !uiState.isBackupBusy,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("导入 JSON 备份", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            Text(
                                text = "导入 JSON 备份时将自动按 ID 去重并跳过重复条目，不会覆盖现有本地资产。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (uiState.isBackupBusy) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Text(
                                        text = "正在处理备份数据…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Appearance & Privacy
            item(key = "section_appearance") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Outlined.Palette,
                        title = "外观与隐私",
                        subtitle = "自定义界面主题模式与 Material You 动态配色",
                    )

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "主题模式",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val modes = listOf(
                                    ThemeMode.SYSTEM to "跟随系统",
                                    ThemeMode.LIGHT to "浅色",
                                    ThemeMode.DARK to "深色",
                                )
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    modes.forEachIndexed { index, (mode, label) ->
                                        SegmentedButton(
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = modes.size,
                                            ),
                                            selected = themeMode == mode,
                                            onClick = { onThemeModeChange(mode) },
                                        ) {
                                            Text(label)
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            )

                            val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        text = "Material You 动态配色",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = if (supportsDynamicColor) {
                                            "自动提取系统壁纸色调生成界面配色（Android 12+）"
                                        } else {
                                            "需要 Android 12 及以上系统，当前使用 AtelierP 默认配色"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = dynamicColor && supportsDynamicColor,
                                    enabled = supportsDynamicColor,
                                    onCheckedChange = onDynamicColorChange,
                                )
                            }
                        }
                    }
                }
            }

            // Optional App Update section slot (plugged in by navigation/DI without cross-feature imports)
            if (updateSectionSlot != null) {
                item(key = "section_app_update") {
                    updateSectionSlot()
                }
            }

            // 6. About & Open Source License
            item(key = "section_about") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSectionHeader(
                        icon = Icons.Outlined.Info,
                        title = "关于与开源协议",
                    )

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(
                                        text = "AtelierP",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "本地优先的提示词资产库与 ComfyUI 移动工作台",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(999.dp),
                                ) {
                                    Text(
                                        text = "v${BuildConfig.VERSION_NAME}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Gavel,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column {
                                        Text(
                                            text = "MITNC-1.0 (LicenseRef-MITNC-1.0)",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "MIT + NO CLAUDE License · Copyright © 2026 Mokidor",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                TextButton(onClick = { showLicenseDialog = true }) {
                                    Text("协议摘要")
                                }
                            }

                            if (!lastCrashLog.isNullOrBlank()) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.BugReport,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Column {
                                            Text(
                                                text = "最近崩溃诊断日志",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = "仅记录设备与堆栈，不含任何密钥或提示词",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    TextButton(onClick = { showCrashLogDialog = true }) {
                                        Text("查看日志")
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    if (showServerDialog) {
        ComfyServerEditorDialog(
            editingServer = editingServer,
            loadSecret = viewModel::loadServerSecret,
            onDismiss = { showServerDialog = false },
            onSave = { alias, baseUrl, authType, customHeaderName, token, username, password, headerValue ->
                viewModel.saveServer(
                    editingServer = editingServer,
                    alias = alias,
                    baseUrl = baseUrl,
                    authType = authType,
                    customHeaderName = customHeaderName,
                    token = token,
                    username = username,
                    password = password,
                    headerValue = headerValue,
                    onSaved = { showServerDialog = false },
                )
            },
        )
    }

    deletingServer?.let { server ->
        DeleteConfirmDialog(
            title = "删除 ComfyUI 服务器",
            message = "确定删除「${server.alias}」及其存储在 Keystore 中的鉴权凭据吗？此操作无法撤销。",
            onDismiss = { deletingServer = null },
            onConfirm = {
                viewModel.deleteServer(server)
                deletingServer = null
            },
        )
    }

    if (showSiteDialog) {
        DiscoverySiteEditorDialog(
            editingSite = editingSite,
            loadApiKey = viewModel::loadSiteApiKey,
            onDismiss = { showSiteDialog = false },
            onSave = { name, baseUrl, nsfwEnabled, blurNsfw, apiKey, isNsfwSite, adapterType ->
                viewModel.saveDiscoverySite(
                    editingSite = editingSite,
                    name = name,
                    baseUrl = baseUrl,
                    nsfwEnabled = nsfwEnabled,
                    blurNsfw = blurNsfw,
                    apiKey = apiKey,
                    isNsfwSite = isNsfwSite,
                    adapterType = adapterType,
                    onSaved = { showSiteDialog = false },
                )
            },
        )
    }

    deletingSite?.let { site ->
        DeleteConfirmDialog(
            title = "删除发现榜站点源",
            message = "确定删除站点「${site.name}」及其关联的本地加密 API Key 吗？此操作无法撤销。",
            onDismiss = { deletingSite = null },
            onConfirm = {
                viewModel.deleteDiscoverySite(site)
                deletingSite = null
            },
        )
    }

    if (showCatalogDialog) {
        OpenWeightsCatalogDialog(
            customOverrides = dependencySettings.customCatalogOverrides,
            onDismiss = { showCatalogDialog = false },
            onUpsertOverride = viewModel::upsertCatalogOverride,
            onRemoveOverride = viewModel::removeCatalogOverride,
        )
    }

    if (showLicenseDialog) {
        LicenseDetailDialog(onDismiss = { showLicenseDialog = false })
    }

    val activeCrashLog = lastCrashLog
    if (showCrashLogDialog && !activeCrashLog.isNullOrBlank()) {
        CrashLogViewerDialog(
            crashLog = activeCrashLog,
            onCopy = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("AtelierP 崩溃诊断日志", activeCrashLog))
                viewModel.postStatusMessage("已复制崩溃诊断日志（不含任何密钥与提示词）")
            },
            onClear = {
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        CrashLogStore.clearLastCrashLog(context)
                    }
                    lastCrashLog = null
                    showCrashLogDialog = false
                    viewModel.postStatusMessage("已清除最近崩溃诊断日志")
                }
            },
            onDismiss = { showCrashLogDialog = false },
        )
    }
}

@Composable
private fun DependencySyncSection(
    settings: DependencySyncSettings,
    onToggleAutoDownload: (Boolean) -> Unit,
    onSaveOpenWeightsHubUrl: (String) -> Unit,
    onSaveWeightsIndexHubUrl: (String) -> Unit,
    onOpenCatalogManager: () -> Unit,
) {
    var openWeightsUrlInput by remember(settings.openWeightsHubBaseUrl) {
        mutableStateOf(settings.openWeightsHubBaseUrl)
    }
    var weightsIndexUrlInput by remember(settings.weightsIndexHubBaseUrl) {
        mutableStateOf(settings.weightsIndexHubBaseUrl)
    }

    val openWeightsDirty = openWeightsUrlInput.trim().trimEnd('/') !=
        settings.openWeightsHubBaseUrl.trim().trimEnd('/')
    val weightsIndexDirty = weightsIndexUrlInput.trim().trimEnd('/') !=
        settings.weightsIndexHubBaseUrl.trim().trimEnd('/')
    val isDefaultOpenWeightsHub = settings.openWeightsHubBaseUrl.trim().trimEnd('/') ==
        DependencySyncSettings.DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsSectionHeader(
            icon = Icons.Outlined.CloudDownload,
            title = "工作流依赖与开放权重同步",
            subtitle = "自动检测并同步 ComfyUI 缺失底模、文本编码器、VAE 与扩展权重",
        )

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Default-ON auto-download switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "收录带工作流作品时自动下载缺失模型与文本编码器",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "收录后自动对比当前 ComfyUI 模型目录，后台推送缺失的底模、扩散模型、文本编码器、VAE、ControlNet、放大模型与 CLIP Vision",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.autoDownloadOnCollect,
                        onCheckedChange = onToggleAutoDownload,
                    )
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                // Tier 2 Open Weights Hub Base URL
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "开放权重 Hub 地址（Tier 2 标准开源权重）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "用于拼接内置标准文本编码器、VAE 与放大模型等相对仓库路径，可按需切换为镜像站地址。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = openWeightsUrlInput,
                        onValueChange = { openWeightsUrlInput = it },
                        singleLine = true,
                        placeholder = { Text("例如镜像或 Hub Base URL") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        textStyle = AtelierPMonoTextStyle,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!isDefaultOpenWeightsHub || openWeightsUrlInput.trim().trimEnd('/') != DependencySyncSettings.DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL) {
                            TextButton(
                                onClick = {
                                    openWeightsUrlInput = DependencySyncSettings.DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL
                                    onSaveOpenWeightsHubUrl(DependencySyncSettings.DEFAULT_OPEN_WEIGHTS_HUB_BASE_URL)
                                },
                            ) {
                                Text("恢复默认")
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        FilledTonalButton(
                            onClick = { onSaveOpenWeightsHubUrl(openWeightsUrlInput) },
                            enabled = openWeightsDirty,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text("保存地址")
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                // Tier 4 Public Weights Index Hub Base URL
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "公开权重索引源地址（Tier 4 文件名检索）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "当内置目录与发现站均未命中时，按精确文件名检索公开权重仓库（expand[]=siblings）；留空即关闭。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = weightsIndexUrlInput,
                        onValueChange = { weightsIndexUrlInput = it },
                        singleLine = true,
                        placeholder = { Text("例如镜像或 Hub Base URL（留空则关闭）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        textStyle = AtelierPMonoTextStyle,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (weightsIndexUrlInput.isNotBlank() || settings.weightsIndexHubBaseUrl.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    weightsIndexUrlInput = ""
                                    onSaveWeightsIndexHubUrl("")
                                },
                            ) {
                                Text("留空关闭")
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        FilledTonalButton(
                            onClick = { onSaveWeightsIndexHubUrl(weightsIndexUrlInput) },
                            enabled = weightsIndexDirty,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text("保存地址")
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                // Built-in & Custom Open Weights Catalog Manager
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "标准与自定义权重目录",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "内置 ${OpenWeightsStandardCatalog.builtInEntries.size} 项 · 自定义 ${settings.customCatalogOverrides.size} 项",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenCatalogManager,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("管理内置/自定义权重目录")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (action != null) {
            Spacer(Modifier.width(8.dp))
            action()
        }
    }
}

@Composable
private fun EmptySectionCard(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onAction,
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(actionLabel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComfyServerCard(
    server: ComfyServerConfig,
    isTesting: Boolean,
    anyTesting: Boolean,
    probeMessage: String?,
    probeSucceeded: Boolean?,
    onSelectActive: () -> Unit,
    onTestConnection: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val borderColor = if (server.isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(if (server.isActive) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Top row: active radio + alias + edit/delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = server.isActive,
                    onClick = onSelectActive,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = server.alias,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (server.isActive) {
                            StatusBadge(
                                text = "当前激活",
                                highlighted = true,
                            )
                        }
                    }
                    Text(
                        text = server.baseUrl,
                        style = AtelierPMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "编辑服务器",
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "删除服务器",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            // Auth & capability badges
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val authText = if (server.authType == AuthType.CUSTOM_HEADER && server.customHeaderName.isNotBlank()) {
                    "Header: ${server.customHeaderName}"
                } else {
                    authTypeLabel(server.authType)
                }
                StatusBadge(text = authText, highlighted = false)

                val caps = server.capabilities
                if (caps.supportsModelsEndpoint) {
                    CapabilityBadge(label = "Models")
                }
                if (caps.supportsObjectInfo) {
                    CapabilityBadge(label = "ObjectInfo")
                }
                if (caps.supportsUserdata) {
                    CapabilityBadge(label = "Userdata")
                }
                if (caps.supportsColabDownloader) {
                    val suffix = if (caps.colabDownloadDirs.isNotEmpty()) {
                        " (${caps.colabDownloadDirs.size})"
                    } else {
                        ""
                    }
                    CapabilityBadge(label = "远程下载$suffix")
                }
                if (server.lastCheckedAt == null) {
                    StatusBadge(text = "未探测能力", highlighted = false)
                }
            }

            // Probe feedback banner
            if (!probeMessage.isNullOrBlank()) {
                val isOk = probeSucceeded != false
                Surface(
                    color = if (isOk) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = if (isOk) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = if (isOk) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = probeMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOk) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                        )
                    }
                }
            }

            // Test connection action
            OutlinedButton(
                onClick = onTestConnection,
                enabled = !anyTesting,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("正在测试连通性与探测能力…")
                } else {
                    Icon(
                        imageVector = Icons.Outlined.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("测试连接 & 探测能力")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoverySiteCard(
    site: DiscoverySiteConfig,
    onSelectActive: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val borderColor = if (site.isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(if (site.isActive) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = site.isActive,
                    onClick = onSelectActive,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = site.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (site.isActive) {
                            StatusBadge(text = "当前站点", highlighted = true)
                        }
                    }
                    Text(
                        text = site.baseUrl,
                        style = AtelierPMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "编辑站点",
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "删除站点",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (site.isNsfwSite) {
                    CapabilityBadge(label = "NSFW 专属站")
                }
                StatusBadge(
                    text = if (site.nsfwEnabled) "NSFW：允许" else "NSFW：安全分级",
                    highlighted = site.nsfwEnabled,
                )
                StatusBadge(
                    text = if (site.blurNsfw) "隐私模糊：开启" else "隐私模糊：关闭",
                    highlighted = site.blurNsfw,
                )
                if (site.adapterType.isNotBlank()) {
                    StatusBadge(
                        text = site.adapterType,
                        highlighted = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(
    text: String,
    highlighted: Boolean,
) {
    Surface(
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (highlighted) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun CapabilityBadge(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun CrashLogViewerDialog(
    crashLog: String,
    onCopy: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var copied by remember(crashLog) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "最近崩溃诊断日志",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "仅记录崩溃时间、应用版本、设备系统与异常堆栈（上限 16 KB），严格不含任何密钥、Token 或提示词。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = crashLog,
                                style = AtelierPMonoTextStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                softWrap = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                if (copied) {
                    Text(
                        text = "已复制到剪贴板",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCopy()
                    copied = true
                },
            ) {
                Text("复制日志")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onClear) {
                    Text(
                        text = "清除",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        },
    )
}

