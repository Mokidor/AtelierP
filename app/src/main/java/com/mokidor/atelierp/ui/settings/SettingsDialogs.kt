package com.mokidor.atelierp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mokidor.atelierp.domain.model.AuthType
import com.mokidor.atelierp.domain.model.ComfyServerConfig
import com.mokidor.atelierp.domain.model.DiscoverySiteConfig
import com.mokidor.atelierp.domain.model.ServerSecret

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComfyServerEditorDialog(
    editingServer: ComfyServerConfig?,
    loadSecret: suspend (secretKeyId: String) -> ServerSecret,
    onDismiss: () -> Unit,
    onSave: (
        alias: String,
        baseUrl: String,
        authType: AuthType,
        customHeaderName: String,
        token: String,
        username: String,
        password: String,
        headerValue: String,
    ) -> Unit,
) {
    var alias by remember(editingServer?.id) { mutableStateOf(editingServer?.alias.orEmpty()) }
    var baseUrl by remember(editingServer?.id) { mutableStateOf(editingServer?.baseUrl.orEmpty()) }
    var authType by remember(editingServer?.id) {
        mutableStateOf(editingServer?.authType ?: AuthType.NONE)
    }
    var customHeaderName by remember(editingServer?.id) {
        mutableStateOf(editingServer?.customHeaderName.orEmpty())
    }
    var token by remember(editingServer?.id) { mutableStateOf("") }
    var username by remember(editingServer?.id) { mutableStateOf("") }
    var password by remember(editingServer?.id) { mutableStateOf("") }
    var headerValue by remember(editingServer?.id) { mutableStateOf("") }
    var isLoadingSecret by remember(editingServer?.id) { mutableStateOf(editingServer != null) }
    var showSecret by remember(editingServer?.id) { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(editingServer?.id) {
        if (editingServer != null) {
            isLoadingSecret = true
            val existing = loadSecret(editingServer.secretKeyId)
            token = existing.token
            username = existing.username
            password = existing.password
            if (customHeaderName.isBlank() && existing.headerName.isNotBlank()) {
                customHeaderName = existing.headerName
            }
            headerValue = existing.headerValue
            isLoadingSecret = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (editingServer == null) "添加 ComfyUI 服务器" else "编辑 ComfyUI 服务器",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            if (isLoadingSecret) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("正在从 Keystore 读取凭据…", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = alias,
                        onValueChange = {
                            alias = it
                            validationError = null
                        },
                        label = { Text("服务器别名") },
                        placeholder = { Text("例如 本地工作站 / 云端算力节点") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = {
                            baseUrl = it
                            validationError = null
                        },
                        label = { Text("服务器地址") },
                        placeholder = { Text("例如 https://your-comfyui.example.com") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "鉴权方式",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AuthType.entries.forEach { option ->
                                FilterChip(
                                    selected = authType == option,
                                    onClick = {
                                        authType = option
                                        validationError = null
                                    },
                                    label = { Text(authTypeLabel(option)) },
                                )
                            }
                        }
                    }

                    when (authType) {
                        AuthType.NONE -> Unit
                        AuthType.BEARER -> {
                            SecretOutlinedTextField(
                                value = token,
                                onValueChange = { token = it },
                                label = "Bearer Token",
                                placeholder = "输入访问令牌（不含 Bearer 前缀）",
                                showSecret = showSecret,
                                onToggleVisibility = { showSecret = !showSecret },
                            )
                        }
                        AuthType.X_API_KEY -> {
                            SecretOutlinedTextField(
                                value = token,
                                onValueChange = { token = it },
                                label = "X-API-Key",
                                placeholder = "输入服务端 API Key",
                                showSecret = showSecret,
                                onToggleVisibility = { showSecret = !showSecret },
                            )
                        }
                        AuthType.BASIC -> {
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it },
                                label = { Text("用户名") },
                                placeholder = { Text("输入 Basic 鉴权用户名") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SecretOutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = "密码",
                                placeholder = "输入 Basic 鉴权密码",
                                showSecret = showSecret,
                                onToggleVisibility = { showSecret = !showSecret },
                            )
                        }
                        AuthType.CUSTOM_HEADER -> {
                            OutlinedTextField(
                                value = customHeaderName,
                                onValueChange = {
                                    customHeaderName = it
                                    validationError = null
                                },
                                label = { Text("自定义请求头名称") },
                                placeholder = { Text("例如 X-Custom-Token") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SecretOutlinedTextField(
                                value = headerValue,
                                onValueChange = { headerValue = it },
                                label = "自定义请求头值",
                                placeholder = "输入对应请求头密钥值",
                                showSecret = showSecret,
                                onToggleVisibility = { showSecret = !showSecret },
                            )
                        }
                    }

                    if (authType != AuthType.NONE) {
                        KeystoreSecurityHint()
                    }

                    validationError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isLoadingSecret,
                onClick = {
                    val trimmedAlias = alias.trim()
                    val trimmedUrl = baseUrl.trim()
                    val lowerUrl = trimmedUrl.lowercase()
                    when {
                        trimmedAlias.isEmpty() -> {
                            validationError = "请输入服务器别名"
                        }
                        !(lowerUrl.startsWith("http://") || lowerUrl.startsWith("https://")) ||
                            trimmedUrl.substringAfter("://").isBlank() -> {
                            validationError = "地址必须以 http:// 或 https:// 开头"
                        }
                        authType == AuthType.CUSTOM_HEADER && customHeaderName.isBlank() -> {
                            validationError = "请填写自定义请求头名称"
                        }
                        else -> {
                            onSave(
                                trimmedAlias,
                                trimmedUrl,
                                authType,
                                customHeaderName.trim(),
                                token,
                                username,
                                password,
                                headerValue,
                            )
                        }
                    }
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiscoverySiteEditorDialog(
    editingSite: DiscoverySiteConfig?,
    loadApiKey: suspend (secretKeyId: String) -> String,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        baseUrl: String,
        nsfwEnabled: Boolean,
        blurNsfw: Boolean,
        apiKey: String,
        isNsfwSite: Boolean,
        adapterType: String,
    ) -> Unit,
) {
    var name by remember(editingSite?.id) { mutableStateOf(editingSite?.name.orEmpty()) }
    var baseUrl by remember(editingSite?.id) { mutableStateOf(editingSite?.baseUrl.orEmpty()) }
    var nsfwEnabled by remember(editingSite?.id) { mutableStateOf(editingSite?.nsfwEnabled ?: false) }
    var blurNsfw by remember(editingSite?.id) { mutableStateOf(editingSite?.blurNsfw ?: true) }
    var isNsfwSite by remember(editingSite?.id) { mutableStateOf(editingSite?.isNsfwSite ?: false) }
    var adapterType by remember(editingSite?.id) {
        mutableStateOf(
            editingSite?.adapterType?.takeIf { it.isNotBlank() }
                ?: DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE,
        )
    }
    var apiKey by remember(editingSite?.id) { mutableStateOf("") }
    var isLoadingSecret by remember(editingSite?.id) { mutableStateOf(editingSite != null) }
    var showApiKey by remember(editingSite?.id) { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(editingSite?.id) {
        if (editingSite != null) {
            isLoadingSecret = true
            apiKey = loadApiKey(editingSite.secretKeyId)
            isLoadingSecret = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (editingSite == null) "添加发现榜站点源" else "编辑发现榜站点源",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            if (isLoadingSecret) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("正在从 Keystore 读取密钥…", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            validationError = null
                        },
                        label = { Text("站点名称") },
                        placeholder = { Text("例如 自定义模型社区源") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = {
                            baseUrl = it
                            validationError = null
                        },
                        label = { Text("站点根地址（兼容 API v1）") },
                        placeholder = { Text("例如 https://your-site.example") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "协议适配器类型",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val adapters = listOf(
                                DiscoverySiteConfig.DEFAULT_ADAPTER_TYPE to "civitai-compatible",
                                "custom-json" to "custom-json",
                            )
                            adapters.forEach { (value, label) ->
                                FilterChip(
                                    selected = adapterType == value,
                                    onClick = { adapterType = value },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    SecretOutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = "API Key（可选）",
                        placeholder = "留空则匿名访问，填写后仅加密存储于本机",
                        showSecret = showApiKey,
                        onToggleVisibility = { showApiKey = !showApiKey },
                    )

                    SwitchSettingRow(
                        title = "标记为 NSFW 专属站点（开启 NSFW 隐藏开关时自动隐藏此站点）",
                        subtitle = "用于标注以成人或限制级内容为主的发现站点，方便在安全模式下一键隐藏",
                        checked = isNsfwSite,
                        onCheckedChange = { isNsfwSite = it },
                    )

                    SwitchSettingRow(
                        title = "允许加载 NSFW 内容",
                        subtitle = "请求接口时传递 nsfw=true；关闭则仅浏览安全分级内容",
                        checked = nsfwEnabled,
                        onCheckedChange = { nsfwEnabled = it },
                    )

                    SwitchSettingRow(
                        title = "默认模糊 NSFW 缩略图",
                        subtitle = "列表默认开启隐私模糊，可在发现榜顶栏随时切换",
                        checked = blurNsfw,
                        onCheckedChange = { blurNsfw = it },
                    )

                    KeystoreSecurityHint()

                    validationError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isLoadingSecret,
                onClick = {
                    val trimmedName = name.trim()
                    val trimmedUrl = baseUrl.trim()
                    val lowerUrl = trimmedUrl.lowercase()
                    when {
                        trimmedName.isEmpty() -> {
                            validationError = "请输入站点名称"
                        }
                        !(lowerUrl.startsWith("http://") || lowerUrl.startsWith("https://")) ||
                            trimmedUrl.substringAfter("://").isBlank() -> {
                            validationError = "地址必须以 http:// 或 https:// 开头"
                        }
                        else -> {
                            onSave(
                                trimmedName,
                                trimmedUrl,
                                nsfwEnabled,
                                blurNsfw,
                                apiKey,
                                isNsfwSite,
                                adapterType,
                            )
                        }
                    }
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun DeleteConfirmDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("确认删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun LicenseDetailDialog(
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("MITNC-1.0 开源协议摘要") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "MIT + NO CLAUDE License (MITNC-1.0)\nSPDX: LicenseRef-MITNC-1.0\nCopyright (c) 2026 Mokidor",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "1. 宽松授权（非排除主体）：允许除 Excluded Party 外的任何个人或组织免费使用、复制、修改、合并、发布、分发、再许可或出售本软件，需保留版权声明、许可声明与第 2 条排除条款。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "2. NO CLAUDE 排除与权利保留：不对 Excluded Party（Anthropic, PBC 及其关联方、代理及所属爬虫/训练/评测/模型系统）授予任何版权、专利或文本数据挖掘（TDM）许可；所有衍生作品与分发须向下传递本条款。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "3. 免责声明：本软件按「原样」提供，不附带任何明示或暗示的担保。完整英文条款请查阅项目根目录 LICENSE 文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("我知道了")
            }
        },
    )
}

@Composable
private fun SecretOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    showSecret: Boolean,
    onToggleVisibility: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (showSecret) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            IconButton(onClick = onToggleVisibility) {
                Icon(
                    imageVector = if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (showSecret) "隐藏密钥" else "显示密钥",
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun KeystoreSecurityHint() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "凭据仅通过 Android Keystore 加密保存在本机，绝不包含在导出备份中。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun authTypeLabel(authType: AuthType): String = when (authType) {
    AuthType.NONE -> "无鉴权"
    AuthType.BEARER -> "Bearer"
    AuthType.X_API_KEY -> "X-API-Key"
    AuthType.BASIC -> "Basic"
    AuthType.CUSTOM_HEADER -> "自定义 Header"
}
