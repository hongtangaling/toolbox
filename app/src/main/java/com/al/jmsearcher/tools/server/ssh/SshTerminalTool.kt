package com.al.jmsearcher.tools.server.ssh

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * SSH 远程终端：通过加密的 SSH 连接登录 Linux / Unix 服务器执行命令。
 *
 * 支持密码与 OpenSSH 私钥认证。首次连接会展示服务器 SHA-256 指纹，用户确认后
 * 保存在本机；以后指纹不一致会阻止连接，避免中间人攻击。登录凭据默认只保存在
 * 内存中，只有用户显式开启「记住」才会经 Keystore 加密后随连接历史保存。
 */
private enum class SshConnectedSection { Terminal, Status }

object SshTerminalTool : Tool {

    override val metadata = ToolMetadata(
        id = "ssh-terminal",
        name = "SSH 远程终端",
        description = "通过 SSH 登录 Linux / Unix 服务器执行命令，支持密码或私钥认证、主机指纹校验与服务器状态监控",
        category = ToolCategory.DEVELOPER,
        icon = Icons.Outlined.Terminal,
        keywords = listOf(
            "ssh", "shell", "terminal", "server", "remote", "linux", "unix", "openssh",
            "private key", "known hosts", "scp", "sftp", "monitor", "metrics",
            "cpu", "内存", "磁盘", "网络", "监控", "状态", "仪表盘", "性能",
            "远程", "服务器", "终端", "命令行",
            "登录", "运维", "私钥", "密码", "指纹", "主机",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val viewModel: SshTerminalViewModel = viewModel()
        var section by remember { mutableStateOf(SshConnectedSection.Terminal) }

        ToolBody(modifier) {
            IntroCard()
            if (viewModel.isConnected) {
                ConnectedCard(viewModel)
                SshSectionTabs(
                    selected = section,
                    onSelect = { section = it },
                )
                when (section) {
                    SshConnectedSection.Terminal -> SshTerminalConsole(viewModel)
                    SshConnectedSection.Status -> SshServerStatusDashboard(viewModel)
                }
            } else {
                if (viewModel.history.isNotEmpty()) {
                    HistoryCard(viewModel)
                }
                if (viewModel.knownHosts.isNotEmpty()) {
                    KnownHostsCard(viewModel)
                }
                ConnectionFormCard(viewModel)
            }
            SecurityNotesCard()
        }

        viewModel.pendingHostKey?.let { pending ->
            HostKeyConfirmDialog(
                pending = pending,
                onConfirm = viewModel::confirmPendingHostKey,
                onDismiss = viewModel::cancelPendingHostKey,
            )
        }
    }
}

@Composable
private fun IntroCard() {
    CardSurface {
        Text(
            text = "SSH 远程终端",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "通过加密的 SSH 协议登录 Linux / Unix 服务器执行命令，支持密码和 " +
                "OpenSSH 私钥。首次连接会显示服务器 SHA-256 指纹，确认后保存在本机；" +
                "之后指纹变化会直接阻止连接。连接后可在「服务器状态」中查看 CPU、内存、" +
                "网络与磁盘的实时图表。密码、私钥和口令默认只留在内存中；" +
                "只有显式开启「记住」才会用系统密钥库加密保存，便于日后一键登录。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HistoryCard(viewModel: SshTerminalViewModel) {
    var showClearConfirm by remember { mutableStateOf(false) }
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "历史连接",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${viewModel.history.size} 个",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { showClearConfirm = true }) {
                Text("清空")
            }
        }
        Text(
            text = "点击记录可一键登录；未保存凭据的记录会填入服务器信息，需要重新输入密码或选择私钥。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        viewModel.history.forEachIndexed { index, entry ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            HistoryRow(
                entry = entry,
                onOpen = { viewModel.openHistory(entry) },
                onDelete = { viewModel.removeHistory(entry) },
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空历史连接？") },
            text = { Text("会删除本机保存的连接信息与已记住的密码 / 私钥，不影响服务器本身。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearHistory()
                        showClearConfirm = false
                    },
                ) {
                    Text("清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun HistoryRow(
    entry: SshConnectionHistory,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Terminal,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${entry.user}@${entry.host}:${entry.port}",
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val time = remember(entry.lastConnectedAt) {
                formatSshHistoryTime(entry.lastConnectedAt)
            }
            val detail = buildString {
                append(if (entry.authMode == SshAuthMode.Password) "密码登录" else "私钥登录")
                append(
                    when {
                        entry.authMode == SshAuthMode.Password && entry.encryptedPassword != null ->
                            " · 已记住密码"
                        entry.authMode == SshAuthMode.PrivateKey && entry.encryptedPrivateKey != null ->
                            " · 已记住私钥"
                        else -> " · 未保存凭据"
                    },
                )
                entry.privateKeyName?.let {
                    if (entry.authMode == SshAuthMode.PrivateKey) append(" · $it")
                }
                if (time.isNotEmpty()) append(" · 上次 $time")
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "删除这条历史连接",
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun KnownHostsCard(viewModel: SshTerminalViewModel) {
    CardSurface {
        Text(
            text = "已保存的服务器指纹",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "连接只接受下面保存的主机公钥。删除记录后，下次连接会重新要求确认指纹。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        viewModel.knownHosts.forEachIndexed { index, entry ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${entry.host}:${entry.port}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${entry.algorithm} · ${sshKeyFingerprint(entry.keyBase64)}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { viewModel.forgetKnownHost(entry) }) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "删除 ${entry.host}:${entry.port} 的指纹",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionFormCard(viewModel: SshTerminalViewModel) {
    var showPassword by remember { mutableStateOf(false) }
    var showPassphrase by remember { mutableStateOf(false) }
    val passwordFocusRequester = remember { FocusRequester() }
    LaunchedEffect(viewModel.passwordFocusRequest) {
        if (viewModel.passwordFocusRequest > 0) passwordFocusRequester.requestFocus()
    }
    val keyPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importPrivateKey(uri)
    }

    CardSurface {
        Text(
            text = "连接到服务器",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = viewModel.host,
                onValueChange = viewModel::updateHost,
                modifier = Modifier.weight(1f),
                label = { Text("服务器地址") },
                placeholder = { Text("192.168.1.10 或 example.com") },
                singleLine = true,
            )
            OutlinedTextField(
                value = viewModel.port,
                onValueChange = viewModel::updatePort,
                modifier = Modifier.width(96.dp),
                label = { Text("端口") },
                singleLine = true,
            )
        }

        OutlinedTextField(
            value = viewModel.user,
            onValueChange = viewModel::updateUser,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("用户名") },
            placeholder = { Text("例如 root、ubuntu 或 deploy") },
            singleLine = true,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = viewModel.authMode == SshAuthMode.Password,
                onClick = { viewModel.updateAuthMode(SshAuthMode.Password) },
                label = { Text("密码") },
            )
            FilterChip(
                selected = viewModel.authMode == SshAuthMode.PrivateKey,
                onClick = { viewModel.updateAuthMode(SshAuthMode.PrivateKey) },
                label = { Text("私钥") },
            )
        }

        if (viewModel.authMode == SshAuthMode.Password) {
            OutlinedTextField(
                value = viewModel.password,
                onValueChange = viewModel::updatePassword,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(passwordFocusRequester),
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = if (showPassword) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { viewModel.connect() }),
            )
            RememberSecretRow(
                checked = viewModel.rememberSecret,
                label = "记住密码",
                hint = "使用 Android Keystore 加密后保存在本机，可在历史连接中随时删除。",
                onCheckedChange = viewModel::updateRememberSecret,
            )
        } else {
            OutlinedButton(
                onClick = { keyPicker.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Key,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = viewModel.privateKeyName ?: "选择私钥文件",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "支持 OpenSSH / PEM 私钥，不支持 PuTTY .ppk。私钥只读取到内存中。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = viewModel.privateKeyPassphrase,
                onValueChange = viewModel::updatePrivateKeyPassphrase,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("私钥口令（可选）") },
                singleLine = true,
                visualTransformation = if (showPassphrase) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showPassphrase = !showPassphrase }) {
                        Icon(
                            imageVector = if (showPassphrase) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = if (showPassphrase) "隐藏口令" else "显示口令",
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Password,
                ),
            )
            viewModel.importError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            RememberSecretRow(
                checked = viewModel.rememberSecret,
                label = "记住私钥与口令",
                hint = "私钥和口令会用 Android Keystore 加密后保存在本机，可在历史连接中随时删除。",
                onCheckedChange = viewModel::updateRememberSecret,
            )
        }

        viewModel.connectionError?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = viewModel::connect,
            modifier = Modifier.fillMaxWidth(),
            enabled = !viewModel.connecting,
        ) {
            if (viewModel.connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text("连接中…")
            } else {
                Text("连接")
            }
        }

        Text(
            text = "密码和私钥默认只保存在本次会话的内存中，断开连接后立即清除；" +
                "开启「记住」后才会用系统密钥库加密保存。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 「记住密码 / 私钥」开关：默认关闭，开启后才把凭据加密写入历史记录。 */
@Composable
private fun RememberSecretRow(
    checked: Boolean,
    label: String,
    hint: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ConnectedCard(viewModel: SshTerminalViewModel) {
    val serverInfo = viewModel.serverInfo ?: return
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TerminalWindowDot(Color(0xFF28C840))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "已连接",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF1B7F3A),
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = viewModel::disconnect) {
                Text("断开")
            }
        }
        Text(
            text = "${viewModel.user.trim()}@${serverInfo.hostKey.host}:${serverInfo.hostKey.port}",
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (serverInfo.serverVersion.isNotBlank()) {
            Text(
                text = "服务器：${serverInfo.serverVersion}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SelectionContainer {
            Text(
                text = "主机指纹 ${serverInfo.hostKey.fingerprint}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "工作目录：${viewModel.remoteCwd}",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SshSectionTabs(
    selected: SshConnectedSection,
    onSelect: (SshConnectedSection) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = selected == SshConnectedSection.Terminal,
            onClick = { onSelect(SshConnectedSection.Terminal) },
            label = { Text("终端") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Terminal,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
        )
        FilterChip(
            selected = selected == SshConnectedSection.Status,
            onClick = { onSelect(SshConnectedSection.Status) },
            label = { Text("服务器状态") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Speed,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
        )
    }
}

/**
 * 服务器状态仪表盘：CPU、内存、网络与磁盘都只读取 `/proc` 与 `df`，
 * 每 2 秒采样一次，图表展示最近约 2 分钟的变化。
 */
@Composable
private fun SshServerStatusDashboard(viewModel: SshTerminalViewModel) {
    val metrics = viewModel.metrics
    val history = viewModel.metricsHistory

    if (metrics == null) {
        CardSurface {
            Text(
                text = "服务器状态",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            val error = viewModel.metricsError
            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    text = "状态采集依赖 Linux 的 /proc；连接本身不受影响，仍可切换到「终端」执行命令。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "正在读取服务器状态…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "服务器状态",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = if (viewModel.metricsLoading) "刷新中…" else "每 2 秒自动刷新",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    viewModel.metricsError?.let { message ->
        CardSurface {
            Text(
                text = "状态更新失败",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CpuMetricCard(
            metrics = metrics,
            history = history,
            modifier = Modifier.weight(1f),
        )
        MemoryMetricCard(
            metrics = metrics,
            history = history,
            modifier = Modifier.weight(1f),
        )
    }

    NetworkMetricCard(metrics = metrics, history = history)
    DiskMetricCard(metrics = metrics)
    SystemInfoCard(metrics = metrics)
}

@Composable
private fun CpuMetricCard(
    metrics: SshMetricsSnapshot,
    history: List<SshMetricsSnapshot>,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.colorScheme.primary
    CardSurface(modifier = modifier) {
        Text(
            text = "CPU",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = formatSshPercent(metrics.cpuPercent),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = metrics.cpuCores?.let { "$it 个核心" } ?: "总使用率",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MetricChart(
            series = listOf(
                MetricSeries(
                    values = history.mapNotNull { it.cpuPercent },
                    color = color,
                ),
            ),
            fixedMax = 100f,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        )
    }
}

@Composable
private fun MemoryMetricCard(
    metrics: SshMetricsSnapshot,
    history: List<SshMetricsSnapshot>,
    modifier: Modifier = Modifier,
) {
    CardSurface(modifier = modifier) {
        Text(
            text = "内存",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = formatSshPercent(metrics.memPercent),
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "${formatSshBytes(metrics.memUsedBytes)} / ${formatSshBytes(metrics.memTotalBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
        MetricChart(
            series = listOf(
                MetricSeries(
                    values = history.mapNotNull { it.memPercent },
                    color = MaterialTheme.colorScheme.tertiary,
                ),
            ),
            fixedMax = 100f,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        )
    }
}

@Composable
private fun NetworkMetricCard(
    metrics: SshMetricsSnapshot,
    history: List<SshMetricsSnapshot>,
) {
    val rxColor = MaterialTheme.colorScheme.primary
    val txColor = MaterialTheme.colorScheme.tertiary
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "网络",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "接收 ${formatSshRate(metrics.netRxBytesPerSec)}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = rxColor,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "发送 ${formatSshRate(metrics.netTxBytesPerSec)}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = txColor,
            )
        }
        MetricChart(
            series = listOf(
                MetricSeries(
                    values = history.mapNotNull { it.netRxBytesPerSec },
                    color = rxColor,
                ),
                MetricSeries(
                    values = history.mapNotNull { it.netTxBytesPerSec },
                    color = txColor,
                ),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusLegend(color = rxColor, label = "接收")
            Spacer(Modifier.width(12.dp))
            StatusLegend(color = txColor, label = "发送")
            Spacer(Modifier.weight(1f))
            Text(
                text = "累计 ↓${formatSshBytes(metrics.netRxTotalBytes)} ↑${formatSshBytes(metrics.netTxTotalBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DiskMetricCard(metrics: SshMetricsSnapshot) {
    if (metrics.disks.isEmpty()) return
    CardSurface {
        Text(
            text = "磁盘",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        metrics.disks.take(6).forEachIndexed { index, disk ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            val usageColor = when {
                disk.usedPercent >= 90f -> MaterialTheme.colorScheme.error
                disk.usedPercent >= 75f -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = disk.mountPoint,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatSshPercent(disk.usedPercent),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = usageColor,
                    )
                }
                LinearProgressIndicator(
                    progress = { disk.usedPercent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = usageColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Text(
                    text = "${formatSshBytes(disk.usedBytes)} / ${formatSshBytes(disk.totalBytes)}" +
                        " · 可用 ${formatSshBytes(disk.availableBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SystemInfoCard(metrics: SshMetricsSnapshot) {
    CardSurface {
        Text(
            text = "系统信息",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        metrics.hostName?.let { StatusInfoLine("主机", it) }
        metrics.uname?.let { StatusInfoLine("内核", it) }
        metrics.cpuModel?.let { StatusInfoLine("CPU 型号", it) }
        StatusInfoLine(
            label = "负载",
            value = "${formatSshLoad(metrics.load1)} / " +
                "${formatSshLoad(metrics.load5)} / ${formatSshLoad(metrics.load15)}" +
                "（1 / 5 / 15 分钟）",
        )
        StatusInfoLine("运行时间", formatSshUptime(metrics.uptimeSeconds))
        val swapTotal = metrics.swapTotalBytes
        if (swapTotal != null && swapTotal > 0L) {
            StatusInfoLine(
                label = "交换分区",
                value = "${formatSshBytes(metrics.swapUsedBytes)} / ${formatSshBytes(swapTotal)}",
            )
        }
    }
}

@Composable
private fun StatusInfoLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatusLegend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(8.dp),
            shape = CircleShape,
            color = color,
        ) {}
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class MetricSeries(
    val values: List<Float>,
    val color: Color,
)

@Composable
private fun MetricChart(
    series: List<MetricSeries>,
    modifier: Modifier = Modifier,
    fixedMax: Float? = null,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            for (index in 1..3) {
                val y = size.height * index / 4f
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                )
            }
            val peak = series.flatMap { it.values }.maxOrNull()
            val maxValue = fixedMax
                ?: peak?.takeIf { it > 0f }?.times(1.15f)
                ?: 1f
            series.forEach { item ->
                drawMetricLine(values = item.values, color = item.color, maxValue = maxValue)
            }
        }
    }
}

private fun DrawScope.drawMetricLine(values: List<Float>, color: Color, maxValue: Float) {
    if (values.size < 2) return
    val stepX = size.width / (values.size - 1)
    fun yAt(value: Float): Float =
        size.height - (value / maxValue).coerceIn(0f, 1f) * size.height

    val line = Path()
    values.forEachIndexed { index, value ->
        val x = index * stepX
        val y = yAt(value)
        if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
    }

    val fill = Path()
    fill.addPath(line)
    fill.lineTo(size.width, size.height)
    fill.lineTo(0f, size.height)
    fill.close()
    drawPath(
        path = fill,
        brush = Brush.verticalGradient(
            colors = listOf(color.copy(alpha = 0.24f), color.copy(alpha = 0.02f)),
            startY = 0f,
            endY = size.height,
        ),
    )
    drawPath(
        path = line,
        color = color,
        style = Stroke(
            width = 1.8.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

@Composable
private fun SecurityNotesCard() {
    CardSurface {
        Text(
            text = "安全提示",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "只连接自有或已获授权的服务器。建议使用私钥认证、禁用 root 密码登录，" +
                "并遵循最小权限原则；不要把 SSH 端口直接暴露在公网。\n\n" +
                "终端是非交互式的：支持管道、重定向、&& 与单独 cd，但不支持 vim、top、htop " +
                "等需要完整 TTY 的程序。每条命令最长执行 5 分钟，可随时点「停止」。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HostKeyConfirmDialog(
    pending: SshPendingHostKey,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val changed = pending.isChanged
    var acknowledged by remember(pending.hostKey.identity, pending.hostKey.keyBase64) {
        mutableStateOf(!changed)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = if (changed) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
        },
        title = {
            Text(if (changed) "服务器指纹已变化" else "确认服务器指纹")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${pending.hostKey.host}:${pending.hostKey.port}",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "算法：${pending.hostKey.algorithm}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SelectionContainer {
                    Text(
                        text = pending.hostKey.fingerprint,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (changed) {
                        "已保存的指纹与本次连接不同。可能是服务器重装或更换了主机密钥，" +
                            "也可能是中间人攻击。请先通过其他可信渠道核对指纹。"
                    } else {
                        "请与服务器管理员提供的指纹核对。确认后会将该公钥保存在本机，" +
                            "以后指纹变化将阻止连接。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (changed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (changed) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { acknowledged = !acknowledged },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = acknowledged,
                            onCheckedChange = { acknowledged = it },
                        )
                        Text(
                            text = "我已确认这是自己的服务器，并接受新指纹",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = acknowledged,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (changed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                ),
            ) {
                Text(if (changed) "仍然信任并连接" else "信任并连接")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

// ---------------------------------------------------------------------------
// 终端窗口
// ---------------------------------------------------------------------------

@Composable
private fun SshTerminalConsole(viewModel: SshTerminalViewModel) {
    var expanded by remember { mutableStateOf(false) }

    TerminalTheme {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = TerminalBackground,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, TerminalBorder),
        ) {
            SshTerminalPane(
                viewModel = viewModel,
                expanded = false,
                onToggleExpanded = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (expanded) {
        SshTerminalFullscreenDialog(
            viewModel = viewModel,
            onDismiss = { expanded = false },
        )
    }
}

@Composable
private fun SshTerminalFullscreenDialog(
    viewModel: SshTerminalViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
            ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            if (activity != null) activity.requestedOrientation = previous
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        TerminalTheme {
            Surface(modifier = Modifier.fillMaxSize(), color = TerminalBackground) {
                SshTerminalPane(
                    viewModel = viewModel,
                    expanded = true,
                    onToggleExpanded = onDismiss,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun SshTerminalPane(
    viewModel: SshTerminalViewModel,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val serverInfo = viewModel.serverInfo
    val host = serverInfo?.hostKey?.host ?: viewModel.host.trim()
    val user = viewModel.user.trim().ifEmpty { "user" }
    val transcript = viewModel.transcript
    val transcriptScroll = rememberScrollState()
    val promptFontSize = if (expanded) 14.sp else 13.sp
    val promptLineHeight = if (expanded) 21.sp else 19.sp

    LaunchedEffect(transcript) {
        withFrameNanos { }
        transcriptScroll.animateScrollTo(transcriptScroll.maxValue)
    }

    Column(
        modifier = modifier.padding(
            horizontal = 12.dp,
            vertical = if (expanded) 8.dp else 10.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (expanded) 6.dp else 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TerminalWindowDot(Color(0xFFFF5F57))
            Spacer(Modifier.width(6.dp))
            TerminalWindowDot(Color(0xFFFEBC2E))
            Spacer(Modifier.width(6.dp))
            TerminalWindowDot(Color(0xFF28C840))
            Spacer(Modifier.weight(1f))
            Text(
                text = "$user@$host — SSH",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = TerminalDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (expanded) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "ENCRYPTED",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TerminalGreen,
                )
            }
            IconButton(
                onClick = onToggleExpanded,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = if (expanded) {
                        Icons.Outlined.FullscreenExit
                    } else {
                        Icons.Outlined.Fullscreen
                    },
                    contentDescription = if (expanded) "退出全屏" else "放大横屏显示",
                    modifier = Modifier.size(18.dp),
                    tint = TerminalDim,
                )
            }
        }

        HorizontalDivider(color = TerminalBorder)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (expanded) {
                        Modifier.weight(1f)
                    } else {
                        Modifier.heightIn(max = 360.dp)
                    },
                )
                .verticalScroll(transcriptScroll),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (transcript.isEmpty()) {
                TerminalLine("-- 已连接 $user@$host", TerminalDim)
                TerminalLine("-- 输入命令后按 Enter 执行，Shift+Enter 换行", TerminalDim)
                TerminalLine("-- 单独 cd 会改变下一条命令的工作目录", TerminalDim)
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    transcript.forEach { entry ->
                        SshTranscriptEntry(entry = entry, user = user, host = host)
                    }
                }
            }
        }

        HorizontalDivider(color = TerminalBorder)

        if (expanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "\$",
                    fontFamily = FontFamily.Monospace,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    color = TerminalGreen,
                )
                Spacer(Modifier.width(8.dp))
                SshCommandField(
                    viewModel = viewModel,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                    minHeight = 40.dp,
                    placeholder = "-- 输入命令 · Enter 执行 · Shift+Enter 换行",
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                if (viewModel.commandRunning) {
                    TerminalAction(
                        label = "■ 停止",
                        color = TerminalAmber,
                        enabled = true,
                        onClick = viewModel::stopCommand,
                    )
                } else {
                    TerminalAction(
                        label = "▶ 执行",
                        color = TerminalGreen,
                        enabled = viewModel.commandText.isNotBlank(),
                        onClick = viewModel::runCommand,
                    )
                    TerminalAction(
                        label = "清屏",
                        color = TerminalDim,
                        enabled = transcript.isNotEmpty(),
                        onClick = viewModel::clearTerminal,
                    )
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "\$",
                    fontFamily = FontFamily.Monospace,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    color = TerminalGreen,
                )
                Spacer(Modifier.width(8.dp))
                SshCommandField(
                    viewModel = viewModel,
                    fontSize = promptFontSize,
                    lineHeight = promptLineHeight,
                    minHeight = 64.dp,
                    placeholder = "-- Enter 执行 · Shift+Enter 换行\n" +
                        "-- 例：ls -al /var/log && df -h",
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (viewModel.commandRunning) {
                    TerminalAction(
                        label = "执行中…",
                        color = TerminalAmber,
                        enabled = false,
                        onClick = {},
                    )
                    TerminalAction(
                        label = "■ 停止",
                        color = TerminalAmber,
                        enabled = true,
                        onClick = viewModel::stopCommand,
                    )
                } else {
                    TerminalAction(
                        label = "▶ 执行",
                        color = TerminalGreen,
                        enabled = viewModel.commandText.isNotBlank(),
                        onClick = viewModel::runCommand,
                    )
                    TerminalAction(
                        label = "清屏",
                        color = TerminalDim,
                        enabled = transcript.isNotEmpty(),
                        onClick = viewModel::clearTerminal,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = abbreviateSshPath(viewModel.remoteCwd, 22),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = TerminalDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider(color = TerminalBorder)

            Text(
                text = "-- Enter 执行 · Shift+Enter 换行 · 右上角放大横屏\n" +
                    "-- 每条命令使用独立 shell，支持管道、重定向与 &&；单独 cd 会保留目录\n" +
                    "-- 不支持 vim / top 等 TTY 程序 · 最长 5 分钟 · 输出上限约 600 KB",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                lineHeight = 15.sp,
                color = TerminalDim.copy(alpha = 0.75f),
            )
        }
    }
}

@Composable
private fun SshTranscriptEntry(
    entry: SshCommandEntry,
    user: String,
    host: String,
) {
    val prompt = "$user@$host:${abbreviateSshPath(entry.cwd)}\$ "
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = TerminalGreen, fontWeight = FontWeight.SemiBold)) {
                    append(prompt)
                }
                withStyle(SpanStyle(color = TerminalText)) {
                    append(entry.command)
                }
            },
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )

        when (entry.state) {
            SshEntryState.Running -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.5.dp,
                        color = TerminalAmber,
                    )
                    Spacer(Modifier.width(8.dp))
                    TerminalLine("执行中…", TerminalAmber)
                }
            }

            SshEntryState.Success, SshEntryState.Error -> {
                if (entry.output.isNotBlank()) {
                    Text(
                        text = entry.output,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = TerminalText,
                    )
                } else if (entry.error == null && !entry.canceled) {
                    TerminalLine("（无输出）", TerminalDim.copy(alpha = 0.7f))
                }

                entry.error?.let { message ->
                    TerminalLine(
                        text = if (entry.canceled) message else "ERROR  $message",
                        color = if (entry.canceled) TerminalAmber else TerminalRed,
                    )
                }

                val status = when {
                    entry.canceled -> "已中断 · ${entry.elapsedMs} ms"
                    entry.exitCode != null -> "退出码 ${entry.exitCode} · ${entry.elapsedMs} ms"
                    else -> "${entry.elapsedMs} ms"
                }
                val statusColor = when {
                    entry.canceled -> TerminalAmber
                    entry.exitCode != null && entry.exitCode != 0 -> TerminalRed
                    entry.state == SshEntryState.Error -> TerminalRed
                    else -> TerminalDim
                }
                TerminalLine(status, statusColor)

                if (entry.truncated) {
                    TerminalLine("输出过长，已截断并停止读取", TerminalAmber)
                }
            }
        }
    }
}

/** 终端输入框：Enter 执行、Shift+Enter 换行，软键盘发送键同样可执行。 */
@Composable
private fun SshCommandField(
    viewModel: SshTerminalViewModel,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    minHeight: Dp,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = viewModel.commandText,
        // 执行期间保持输入框可用，避免禁用导致焦点丢失、Enter 落到导航按钮上；
        // 此时只忽略文本修改，命令结束后可以继续输入。
        onValueChange = { value ->
            if (!viewModel.commandRunning) viewModel.updateCommandText(value)
        },
        modifier = modifier
            .heightIn(min = minHeight)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (event.key != Key.Enter && event.key != Key.NumPadEnter) {
                    return@onPreviewKeyEvent false
                }
                if (event.isShiftPressed) {
                    false
                } else {
                    if (!viewModel.commandRunning && viewModel.commandText.isNotBlank()) {
                        viewModel.runCommand()
                    }
                    true
                }
            },
        textStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize,
            lineHeight = lineHeight,
            color = TerminalText,
        ),
        cursorBrush = SolidColor(TerminalGreen),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Send,
        ),
        keyboardActions = KeyboardActions(
            onSend = {
                if (!viewModel.commandRunning && viewModel.commandText.isNotBlank()) {
                    viewModel.runCommand()
                }
            },
        ),
        decorationBox = { innerTextField ->
            Box(modifier = Modifier.fillMaxWidth()) {
                if (viewModel.commandText.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        color = TerminalDim.copy(alpha = 0.6f),
                    )
                }
                innerTextField()
            }
        },
    )
}

private fun formatSshHistoryTime(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))
}

/** 从 Compose 的 Context 找到宿主 Activity，用于切换全屏方向。 */
private fun Context.findActivity(): Activity? {
    var context: Context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

@Composable
private fun CardSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun TerminalTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TerminalGreen,
            onPrimary = Color(0xFF04120A),
            secondary = TerminalAmber,
            onSecondary = Color(0xFF1A1206),
            background = TerminalBackground,
            onBackground = TerminalText,
            surface = TerminalBackground,
            onSurface = TerminalText,
            surfaceVariant = TerminalPanel,
            onSurfaceVariant = TerminalDim,
            error = TerminalRed,
            errorContainer = Color(0xFF3B1D1F),
            onErrorContainer = Color(0xFFFFD9DB),
            outline = TerminalBorder,
            outlineVariant = TerminalBorder,
        ),
        content = content,
    )
}

@Composable
private fun TerminalWindowDot(color: Color) {
    Surface(
        modifier = Modifier.size(9.dp),
        shape = RoundedCornerShape(50),
        color = color,
    ) {}
}

@Composable
private fun TerminalLine(text: String, color: Color) {
    Text(
        text = text,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = color,
    )
}

@Composable
private fun TerminalAction(
    label: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(
            contentColor = color,
            disabledContentColor = color.copy(alpha = 0.35f),
        ),
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private val TerminalBackground = Color(0xFF0B0F0D)
private val TerminalPanel = Color(0xFF121A16)
private val TerminalBorder = Color(0xFF2A3A32)
private val TerminalText = Color(0xFFD8E6DD)
private val TerminalDim = Color(0xFF8AA396)
private val TerminalGreen = Color(0xFF58E08A)
private val TerminalAmber = Color(0xFFF5C76A)
private val TerminalRed = Color(0xFFFF7A7A)