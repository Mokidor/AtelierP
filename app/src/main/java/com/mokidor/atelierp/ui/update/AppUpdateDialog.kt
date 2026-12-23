package com.mokidor.atelierp.ui.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.VerifiedUser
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mokidor.atelierp.data.update.AppUpdateRepositoryImpl
import com.mokidor.atelierp.domain.model.AppUpdateDownloadState
import com.mokidor.atelierp.domain.model.UpdateNetworkMode
import com.mokidor.atelierp.domain.update.AppUpdateVersionComparator
import com.mokidor.atelierp.domain.update.UpdateUrlRouter
import com.mokidor.atelierp.ui.theme.AtelierPMonoTextStyle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Global Material 3 dialog host for AtelierP in-app updates.
 * Displays release metadata, active proxy/CDN route chip, streaming download progress,
 * SHA-256 verification status, and native Android APK installation with Android 8+ unknown-sources guidance.
 */
@Composable
fun AppUpdateDialogHost(
    viewModel: AppUpdateViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val checkResult = uiState.checkResult
    val release = checkResult?.latestRelease

    if (!uiState.showUpdateDialog || release == null) return

    val context = LocalContext.current
    var pendingInstallPath by rememberSaveable { mutableStateOf<String?>(null) }
    var showUnknownSourcesHint by rememberSaveable { mutableStateOf(false) }
    var installErrorMessage by rememberSaveable { mutableStateOf<String?>(null) }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val targetPath = pendingInstallPath
        if (targetPath != null && canInstallUnknownApps(context)) {
            showUnknownSourcesHint = false
            installErrorMessage = null
            pendingInstallPath = null
            launchApkInstaller(context, File(targetPath)) { msg ->
                installErrorMessage = msg
                viewModel.postStatusMessage(msg)
            }
        } else if (targetPath != null) {
            showUnknownSourcesHint = true
        }
    }

    val downloadState = uiState.downloadState
    val matchedAsset = checkResult.matchedAsset
    val isDownloadingOrVerifying = downloadState is AppUpdateDownloadState.Downloading ||
        downloadState is AppUpdateDownloadState.Verifying

    val triggerInstall: (String) -> Unit = { apkPath ->
        val apkFile = File(apkPath)
        installErrorMessage = null
        if (!apkFile.isFile) {
            val msg = "安装包文件不存在或已被清理，请重新下载。"
            installErrorMessage = msg
            viewModel.postStatusMessage(msg)
        } else if (canInstallUnknownApps(context)) {
            showUnknownSourcesHint = false
            pendingInstallPath = null
            launchApkInstaller(context, apkFile) { msg ->
                installErrorMessage = msg
                viewModel.postStatusMessage(msg)
            }
        } else {
            pendingInstallPath = apkPath
            showUnknownSourcesHint = true
            runCatching {
                unknownSourcesLauncher.launch(
                    AppUpdateRepositoryImpl.createUnknownSourcesSettingsIntent(context),
                )
            }.onFailure {
                val msg = "无法打开系统安装权限设置，请在系统设置中允许 AtelierP 安装未知应用。"
                installErrorMessage = msg
                viewModel.postStatusMessage(msg)
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isDownloadingOrVerifying) {
                viewModel.dismissDialog()
            }
        },
        icon = {
            Icon(
                imageVector = Icons.Outlined.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "发现新版本",
                    style = MaterialTheme.typography.titleLarge,
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = "v${AppUpdateVersionComparator.normalizeVersion(checkResult.currentVersion)} → v${AppUpdateVersionComparator.normalizeVersion(release.versionName)}",
                        style = AtelierPMonoTextStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                // Active route chip
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Route,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                        val routeCaption = buildString {
                            append(checkResult.routeUsed.displayLabelZh)
                            val host = extractHostLabel(checkResult.activeCdnPrefix)
                            if (host.isNotEmpty()) {
                                append(" ($host)")
                            }
                        }
                        Text(
                            text = routeCaption,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Matched ABI APK metadata
                if (matchedAsset != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = matchedAsset.name,
                            style = AtelierPMonoTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        if (matchedAsset.sizeBytes > 0L) {
                            Text(
                                text = formatBytes(matchedAsset.sizeBytes),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                // Release notes (scrollable)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp, max = 180.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        Text(
                            text = release.releaseNotes.trim()
                                .ifBlank { "本次更新包含功能体验升级与稳定性优化。" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                // Download / Verification / Ready / Error state
                when (downloadState) {
                    is AppUpdateDownloadState.Idle -> Unit

                    is AppUpdateDownloadState.Downloading -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = downloadState.routeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                val progressText = if (downloadState.totalBytes > 0L) {
                                    val pct = ((downloadState.progress ?: 0f) * 100f).toInt()
                                    "${formatBytes(downloadState.downloadedBytes)} / ${formatBytes(downloadState.totalBytes)} · $pct%"
                                } else {
                                    formatBytes(downloadState.downloadedBytes)
                                }
                                Text(
                                    text = progressText,
                                    style = AtelierPMonoTextStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            val progress = downloadState.progress
                            if (progress != null) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }

                    is AppUpdateDownloadState.Verifying -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Security,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "正在校验安装包 SHA-256 完整性…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }

                    is AppUpdateDownloadState.ReadyToInstall -> {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (downloadState.sha256Verified) {
                                        Icons.Outlined.VerifiedUser
                                    } else {
                                        Icons.Outlined.CheckCircle
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (downloadState.sha256Verified) {
                                        "安装包已就绪 · SHA-256 校验通过"
                                    } else {
                                        "安装包下载完成，点击下方按钮立即安装"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }

                    is AppUpdateDownloadState.Error -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = downloadState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                }

                // Android 8+ unknown-sources permission guidance
                if (showUnknownSourcesHint) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "需要授予「允许安装未知应用」权限",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                text = "Android 8+ 要求在系统设置中开启 AtelierP 的应用内安装权限，授权后返回即可直接启动安装。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }

                val installErr = installErrorMessage
                if (!installErr.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = installErr,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (downloadState) {
                is AppUpdateDownloadState.ReadyToInstall -> {
                    Button(
                        onClick = { triggerInstall(downloadState.apkLocalPath) },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.InstallMobile,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("安装新版本")
                    }
                }

                is AppUpdateDownloadState.Downloading,
                is AppUpdateDownloadState.Verifying,
                -> {
                    OutlinedButton(
                        onClick = viewModel::cancelDownload,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("取消下载")
                    }
                }

                is AppUpdateDownloadState.Idle,
                is AppUpdateDownloadState.Error,
                -> {
                    if (matchedAsset != null) {
                        Button(
                            onClick = viewModel::startDownload,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (downloadState is AppUpdateDownloadState.Error) {
                                    "重试下载"
                                } else {
                                    "立即下载更新"
                                },
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                val targetUrl = release.htmlUrl.ifBlank {
                                    UpdateUrlRouter.GITHUB_RELEASES_PAGE_URL
                                }
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                    )
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("前往发布页")
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (!isDownloadingOrVerifying) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { viewModel.ignoreRelease(release.tagName) }) {
                        Text("跳过此版本")
                    }
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text("稍后再说")
                    }
                }
            }
        },
    )
}

/**
 * Drop-in Material 3 settings section card for `SettingsScreen`, exposing current version,
 * live proxy/VPN & CDN route detection badge, manual update check, startup auto-check toggle,
 * routing mode switcher, and custom domestic CDN prefix configuration.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUpdateSettingsSection(
    viewModel: AppUpdateViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var customPrefixDraft by rememberSaveable(uiState.settings.customCdnPrefix) {
        mutableStateOf(uiState.settings.customCdnPrefix)
    }

    LaunchedEffect(Unit) {
        viewModel.refreshProxyStatus()
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Section header aligned with SettingsScreen
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(7.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "应用更新与下载加速",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "自动识别代理/VPN 直连 GitHub，无代理时切换国内 CDN 镜像加速",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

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
                // Version & Update Available pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "当前版本 v${uiState.currentVersion.ifBlank { "1.1.0" }}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val lastCheckedText = if (uiState.settings.lastCheckedAtMs > 0L) {
                            val formatted = remember(uiState.settings.lastCheckedAtMs) {
                                SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                                    .format(Date(uiState.settings.lastCheckedAtMs))
                            }
                            "上次检查：$formatted"
                        } else {
                            "尚未检查更新"
                        }
                        Text(
                            text = lastCheckedText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val checkResult = uiState.checkResult
                    if (checkResult?.hasUpdate == true && checkResult.latestRelease != null) {
                        FilledTonalButton(
                            onClick = viewModel::reopenUpdateDialog,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("新版本 ${checkResult.latestRelease.tagName}")
                        }
                    }
                }

                // Live Proxy/VPN & CDN route badge
                Surface(
                    color = if (uiState.proxyDetected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Route,
                            contentDescription = null,
                            tint = if (uiState.proxyDetected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.size(18.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            val routeSummary = when (uiState.settings.networkMode) {
                                UpdateNetworkMode.DIRECT -> "当前策略：强制直连 GitHub"
                                UpdateNetworkMode.CDN_ACCELERATE -> "当前策略：强制国内 CDN 加速（失败回退直连）"
                                UpdateNetworkMode.AUTO -> if (uiState.proxyDetected) {
                                    "智能路由：检测到代理/VPN · 优先直连 GitHub"
                                } else {
                                    "智能路由：未检测到代理 · 优先国内 CDN 加速"
                                }
                            }
                            Text(
                                text = routeSummary,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (uiState.proxyDetected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                            )
                            Text(
                                text = uiState.proxyStatusDetail.ifBlank { "网络状态检测就绪" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = viewModel::refreshProxyStatus,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "重新检测代理状态",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // Check now button
                Button(
                    onClick = viewModel::checkManually,
                    enabled = !uiState.isChecking,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (uiState.isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在检查新版本…")
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("立即检查更新")
                    }
                }

                // Inline status message (e.g., "当前已是最新版本 v1.1.0" or error)
                val statusMessage = uiState.statusMessage
                if (!statusMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = viewModel::consumeStatusMessage,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "关闭提示",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                // Auto check on launch toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "启动时自动检查更新",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "每 6 小时静默检查一次新版本，已跳过的版本不会重复打扰",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.settings.autoCheckOnLaunch,
                        onCheckedChange = viewModel::setAutoCheck,
                    )
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )

                // Network route selector
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "更新下载通道",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val modes = listOf(
                        UpdateNetworkMode.AUTO to "自动",
                        UpdateNetworkMode.DIRECT to "直连",
                        UpdateNetworkMode.CDN_ACCELERATE to "国内 CDN",
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        modes.forEachIndexed { index, (mode, label) ->
                            SegmentedButton(
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = modes.size,
                                ),
                                selected = uiState.settings.networkMode == mode,
                                onClick = { viewModel.setNetworkMode(mode) },
                            ) {
                                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    val modeHint = when (uiState.settings.networkMode) {
                        UpdateNetworkMode.AUTO ->
                            "自动检测代理/VPN：有代理优先直连，无代理优先国内 CDN，双向自动故障切换。"
                        UpdateNetworkMode.DIRECT ->
                            "仅直连 GitHub 官方源，不经过任何第三方 CDN 镜像。"
                        UpdateNetworkMode.CDN_ACCELERATE ->
                            "始终优先通过国内 CDN 加速拉取清单与安装包，CDN 全部不可达时回退直连。"
                    }
                    Text(
                        text = modeHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Custom CDN prefix override input
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customPrefixDraft,
                        onValueChange = { customPrefixDraft = it },
                        label = { Text("自定义国内 CDN 前缀（可选）") },
                        placeholder = { Text("https://gh-proxy.com/") },
                        supportingText = {
                            Text("留空将自动轮询内置公共 GitHub 镜像；填写后将作为第一优先级镜像。")
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = { viewModel.setCustomCdnPrefix(customPrefixDraft) },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (uiState.settings.customCdnPrefix.isNotBlank() || customPrefixDraft.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    customPrefixDraft = ""
                                    viewModel.setCustomCdnPrefix("")
                                },
                            ) {
                                Text("恢复默认")
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        FilledTonalButton(
                            onClick = { viewModel.setCustomCdnPrefix(customPrefixDraft) },
                            enabled = customPrefixDraft.trim() != uiState.settings.customCdnPrefix.trim(),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("保存前缀")
                        }
                    }
                }
            }
        }
    }
}

private fun canInstallUnknownApps(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)
    } else {
        true
    }

private fun launchApkInstaller(
    context: Context,
    apkFile: File,
    onError: (String) -> Unit,
) {
    runCatching {
        val intent = AppUpdateRepositoryImpl.createInstallIntent(context, apkFile)
        context.startActivity(intent)
    }.onFailure { err ->
        onError("启动系统安装程序失败：${err.message.orEmpty().ifBlank { "未知错误" }}")
    }
}

private fun extractHostLabel(prefix: String?): String {
    if (prefix.isNullOrBlank()) return ""
    return runCatching { Uri.parse(prefix).host.orEmpty() }
        .getOrDefault("")
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}
