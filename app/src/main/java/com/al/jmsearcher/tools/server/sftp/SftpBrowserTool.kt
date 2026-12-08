package com.al.jmsearcher.tools.server.sftp

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.tools.server.ssh.SshAuthMode
import com.al.jmsearcher.tools.server.ssh.SshConnectionHistory
import com.al.jmsearcher.tools.server.ssh.SshHostKeyConfirmDialog
import com.al.jmsearcher.tools.server.ssh.SshKnownHost
import com.al.jmsearcher.tools.server.ssh.sshKeyFingerprint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * SFTP 文件管理。
 *
 * 复用 SSH 工具已经验证过的连接、主机指纹与凭据存储；登录后通过 SFTP 子系统
 * 浏览远程目录，支持上传、下载、重命名、新建文件夹、删除文件或空目录。
 * 只连接自有或已获授权的服务器，所有操作都受服务器账户权限约束。
 */
object SftpBrowserTool : Tool {

    override val metadata = ToolMetadata(
        id = "sftp-browser",
        name = "SFTP 文件管理",
        description = "通过 SFTP 浏览远程服务器文件，支持上传、下载、重命名、新建文件夹与删除",
        category = ToolCategory.DEVELOPER,
        icon = Icons.Outlined.FolderOpen,
        keywords = listOf(
            "sftp", "ssh", "file", "files", "upload", "download", "server", "remote",
            "folder", "directory", "rename", "delete", "scp",
            "文件", "文件夹", "目录", "上传", "下载", "重命名", "删除", "新建",
            "远程", "服务器", "传输", "运维",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val viewModel: SftpBrowserViewModel = viewModel()

        BackHandler(
            enabled = viewModel.isConnected && viewModel.currentPath != "/",
            onBack = viewModel::navigateUp,
        )

        if (viewModel.isConnected) {
            SftpBrowserScreen(viewModel, modifier)
        } else {
            SftpLoginScreen(viewModel, modifier)
        }

        viewModel.pendingHostKey?.let { pending ->
            SshHostKeyConfirmDialog(
                pending = pending,
                onConfirm = viewModel::confirmPendingHostKey,
                onDismiss = viewModel::cancelPendingHostKey,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 登录
// ---------------------------------------------------------------------------

@Composable
private fun SftpLoginScreen(
    viewModel: SftpBrowserViewModel,
    modifier: Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IntroCard()

        if (viewModel.history.isNotEmpty()) {
            HistoryCard(viewModel)
        }

        ConnectionFormCard(viewModel)
        SecurityNotesCard()
    }
}

@Composable
private fun IntroCard() {
    SftpCard {
        Text(
            text = "连接到服务器",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "通过 SFTP 子系统浏览和传输远程文件。首次连接会显示服务器 SHA-256 指纹，" +
                "确认后保存在本机；之后指纹变化会阻止连接。密码、私钥与口令默认只留在内存中，" +
                "只有显式开启「记住」才会用系统密钥库加密保存。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HistoryCard(viewModel: SftpBrowserViewModel) {
    var showClearConfirm by remember { mutableStateOf(false) }
    SftpCard {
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
            TextButton(onClick = { showClearConfirm = true }) {
                Text("清空")
            }
        }
        Text(
            text = "点击记录可一键登录；未保存凭据的记录只填入服务器信息，仍需重新输入密码或选择私钥。",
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
            imageVector = Icons.Outlined.FolderOpen,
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
            val detail = buildString {
                append(if (entry.authMode == SshAuthMode.Password) "密码登录" else "私钥登录")
                append(if (entry.hasSavedSecret) " · 已记住凭据" else " · 未保存凭据")
                entry.privateKeyName?.let {
                    if (entry.authMode == SshAuthMode.PrivateKey) append(" · $it")
                }
                append(" · 上次 ${formatHistoryTime(entry.lastConnectedAt)}")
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
private fun ConnectionFormCard(viewModel: SftpBrowserViewModel) {
    var showPassword by remember { mutableStateOf(false) }
    var showPassphrase by remember { mutableStateOf(false) }
    val keyPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importPrivateKey(uri)
    }

    SftpCard {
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
                modifier = Modifier.fillMaxWidth(),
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
            text = "密码和私钥默认只保存在本次会话的内存中，断开连接后立即清除。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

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
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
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
private fun SecurityNotesCard() {
    SftpCard {
        Text(
            text = "安全提示",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "只连接自有或已获授权的服务器。建议使用私钥认证并遵循最小权限原则，" +
                "不要把 SFTP / SSH 端口直接暴露在公网。\n\n" +
                "删除操作不可恢复：本工具只删除单个文件或空文件夹，不会递归删除目录内容。" +
                "下载的文件保存到本机「下载/ToolBox SFTP」，请勿运行来源不明的可执行文件。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------
// 文件浏览
// ---------------------------------------------------------------------------

@Composable
private fun SftpBrowserScreen(
    viewModel: SftpBrowserViewModel,
    modifier: Modifier,
) {
    var detailEntry by remember { mutableStateOf<SftpEntry?>(null) }
    var renameEntry by remember { mutableStateOf<SftpEntry?>(null) }
    var deleteEntry by remember { mutableStateOf<SftpEntry?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<SftpEntry?>(null) }
    // 顶部操作区可折叠：折叠后只保留紧凑的连接栏与路径栏，把高度让给文件列表。
    var topCollapsed by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    val uploadPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.upload(uris)
    }
    val storagePermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        pendingDownload?.let(viewModel::download)
        pendingDownload = null
    }

    val requestDownload: (SftpEntry) -> Unit = { entry ->
        val needsPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingDownload = entry
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.download(entry)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (topCollapsed) {
                CollapsedHeader(viewModel, onExpand = { topCollapsed = false })
            } else {
                ConnectedHeader(viewModel, onCollapse = { topCollapsed = true })
            }
            PathBar(
                path = viewModel.currentPath,
                canGoUp = viewModel.currentPath != "/",
                loading = viewModel.loading,
                bookmarks = viewModel.bookmarks,
                bookmarked = viewModel.isCurrentBookmarked,
                onUp = viewModel::navigateUp,
                onRefresh = viewModel::refresh,
                onNavigatePath = viewModel::navigateToPath,
                onToggleBookmark = viewModel::toggleCurrentBookmark,
                onOpenBookmark = { bookmark -> viewModel.navigateToPath(bookmark.path) },
                onRemoveBookmark = viewModel::removeBookmark,
            )
            if (!topCollapsed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { uploadPicker.launch(arrayOf("*/*")) },
                        enabled = !viewModel.transferring && !viewModel.operationRunning,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("上传")
                    }
                    OutlinedButton(
                        onClick = { showNewFolder = true },
                        enabled = !viewModel.transferring && !viewModel.operationRunning,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("新建文件夹")
                    }
                }
                SortRow(viewModel)
            }
        }

        if (viewModel.transferring) {
            TransferCard(viewModel)
        }

        viewModel.feedback?.let { feedback ->
            FeedbackBanner(feedback)
        }

        ClipboardBar(viewModel)

        viewModel.listingError?.let { message ->
            Text(
                text = message,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (viewModel.loading && viewModel.entries.isEmpty()) {
            BoxWithProgress()
        } else if (viewModel.entries.isEmpty()) {
            Text(
                text = if (viewModel.loading) "正在读取目录…" else "这个目录是空的",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            ) {
                items(viewModel.entries, key = { it.path }) { entry ->
                    EntryRow(
                        entry = entry,
                        enabled = !viewModel.transferring && !viewModel.operationRunning,
                        onOpen = {
                            if (entry.isDirectory) {
                                viewModel.openDirectory(entry.path)
                            } else {
                                detailEntry = entry
                            }
                        },
                        onMore = { detailEntry = entry },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                if (viewModel.listingTruncated) {
                    item {
                        Text(
                            text = "目录共有 ${viewModel.visibleTotal} 项，只显示前 " +
                                "${viewModel.entries.size} 项。请用子目录缩小范围。",
                            modifier = Modifier.padding(vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    detailEntry?.let { entry ->
        EntryDetailDialog(
            entry = entry,
            onDownload = {
                detailEntry = null
                requestDownload(entry)
            },
            onPreview = {
                detailEntry = null
                viewModel.openPreview(entry)
            },
            onCopy = {
                detailEntry = null
                viewModel.copyEntry(entry)
            },
            onCut = {
                detailEntry = null
                viewModel.cutEntry(entry)
            },
            onRename = {
                detailEntry = null
                renameEntry = entry
            },
            onDelete = {
                detailEntry = null
                deleteEntry = entry
            },
            onDismiss = { detailEntry = null },
        )
    }

    renameEntry?.let { entry ->
        RenameDialog(
            entry = entry,
            onConfirm = { newName ->
                renameEntry = null
                viewModel.rename(entry, newName)
            },
            onDismiss = { renameEntry = null },
        )
    }

    deleteEntry?.let { entry ->
        DeleteDialog(
            entry = entry,
            onConfirm = {
                deleteEntry = null
                viewModel.delete(entry)
            },
            onDismiss = { deleteEntry = null },
        )
    }

    if (showNewFolder) {
        NewFolderDialog(
            directory = viewModel.currentPath,
            onConfirm = { name ->
                showNewFolder = false
                viewModel.createDirectory(name)
            },
            onDismiss = { showNewFolder = false },
        )
    }

    viewModel.previewEntry?.let { entry ->
        PreviewDialog(
            entry = entry,
            loading = viewModel.previewLoading,
            error = viewModel.previewError,
            text = viewModel.previewText,
            image = viewModel.previewImage,
            onDismiss = viewModel::closePreview,
        )
    }
}

@Composable
private fun ConnectedHeader(
    viewModel: SftpBrowserViewModel,
    onCollapse: () -> Unit,
) {
    val serverInfo = viewModel.serverInfo ?: return
    SftpCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${viewModel.user.trim()}@${serverInfo.hostKey.host}:" +
                        "${serverInfo.hostKey.port}",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (serverInfo.serverVersion.isNotBlank()) {
                    Text(
                        text = serverInfo.serverVersion,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TextButton(
                onClick = viewModel::disconnect,
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text("断开")
            }
            IconButton(onClick = onCollapse) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowUp,
                    contentDescription = "收起顶部操作区",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 折叠后的紧凑连接栏：只显示服务器地址与断开、展开按钮，节省文件列表空间。
 */
@Composable
private fun CollapsedHeader(
    viewModel: SftpBrowserViewModel,
    onExpand: () -> Unit,
) {
    val serverInfo = viewModel.serverInfo ?: return
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.FolderOpen,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "${viewModel.user.trim()}@${serverInfo.hostKey.host}:" +
                "${serverInfo.hostKey.port}",
            modifier = Modifier.weight(1f),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(
            onClick = viewModel::disconnect,
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            Text("断开")
        }
        IconButton(onClick = onExpand) {
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = "展开顶部操作区",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun PathBar(
    path: String,
    canGoUp: Boolean,
    loading: Boolean,
    bookmarks: List<SftpBookmark>,
    bookmarked: Boolean,
    onUp: () -> Unit,
    onRefresh: () -> Unit,
    onNavigatePath: (String) -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenBookmark: (SftpBookmark) -> Unit,
    onRemoveBookmark: (SftpBookmark) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var pathInput by rememberSaveable { mutableStateOf("") }
    var showBookmarks by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    val submitPath: () -> Unit = {
        editing = false
        keyboard?.hide()
        onNavigatePath(pathInput)
    }

    LaunchedEffect(editing) {
        if (editing) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onUp, enabled = canGoUp && !loading) {
            Icon(
                imageVector = Icons.Outlined.ArrowUpward,
                contentDescription = "返回上级目录",
                tint = if (canGoUp) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                },
            )
        }
        if (editing) {
            OutlinedTextField(
                value = pathInput,
                onValueChange = { pathInput = it },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submitPath() }),
            )
            IconButton(onClick = submitPath) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "跳转到此路径",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(
                onClick = {
                    editing = false
                    keyboard?.hide()
                },
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "取消编辑路径",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        pathInput = path
                        editing = true
                    },
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = path,
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "编辑路径",
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(13.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onRefresh, enabled = !loading) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "刷新目录",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    imageVector = if (bookmarked) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (bookmarked) "取消收藏当前目录" else "收藏当前目录",
                    tint = if (bookmarked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Box {
                IconButton(onClick = { showBookmarks = true }) {
                    Icon(
                        imageVector = Icons.Outlined.Bookmarks,
                        contentDescription = "常用目录书签",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                DropdownMenu(
                    expanded = showBookmarks,
                    onDismissRequest = { showBookmarks = false },
                ) {
                    if (bookmarks.isEmpty()) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "暂无收藏目录，点击 ☆ 收藏当前目录",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                            enabled = false,
                            onClick = {},
                        )
                    } else {
                        bookmarks.forEach { bookmark ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = bookmark.path,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = {
                                    showBookmarks = false
                                    onOpenBookmark(bookmark)
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { onRemoveBookmark(bookmark) },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "删除书签 ${bookmark.path}",
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortRow(viewModel: SftpBrowserViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SftpSort.entries.forEach { sort ->
            FilterChip(
                selected = viewModel.sort == sort,
                onClick = { viewModel.changeSort(sort) },
                label = { Text(sort.label, fontSize = 12.sp) },
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = "隐藏文件",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Switch(
            checked = viewModel.showHidden,
            onCheckedChange = viewModel::changeShowHidden,
            modifier = Modifier.size(width = 44.dp, height = 28.dp),
        )
    }
}

@Composable
private fun TransferCard(viewModel: SftpBrowserViewModel) {
    val progress = if (viewModel.transferTotal > 0) {
        (viewModel.transferBytes.toFloat() / viewModel.transferTotal.toFloat())
            .coerceIn(0f, 1f)
    } else {
        null
    }
    SftpCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (viewModel.transferLabel?.contains("复制") == true) {
                    Icons.Outlined.ContentCopy
                } else {
                    Icons.Outlined.Download
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = viewModel.transferLabel ?: "正在传输…",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = viewModel::cancelTransfer) {
                Text("取消")
            }
        }
        if (progress == null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (viewModel.transferTotal > 0) {
            Text(
                text = "${formatFileSize(viewModel.transferBytes)} / " +
                    formatFileSize(viewModel.transferTotal),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FeedbackBanner(feedback: SftpFeedback) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(10.dp),
        color = if (feedback.isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Text(
            text = feedback.text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (feedback.isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
        )
    }
}

@Composable
private fun ClipboardBar(viewModel: SftpBrowserViewModel) {
    val clip = viewModel.clipboard ?: return
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (clip.mode == SftpClipboardMode.Cut) {
                    Icons.Outlined.ContentCut
                } else {
                    Icons.Outlined.ContentCopy
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${clip.mode.label}：${clip.name}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "粘贴到 ${viewModel.currentPath}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = viewModel::paste,
                enabled = !viewModel.transferring && !viewModel.operationRunning,
            ) {
                Text("粘贴")
            }
            TextButton(onClick = viewModel::clearClipboard) {
                Text("取消")
            }
        }
    }
}

@Composable
private fun BoxWithProgress() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
        Spacer(Modifier.height(10.dp))
        Text(
            text = "正在读取目录…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EntryRow(
    entry: SftpEntry,
    enabled: Boolean,
    onOpen: () -> Unit,
    onMore: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onOpen)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = when {
                entry.isDirectory -> Icons.Outlined.Folder
                entry.isLink -> Icons.Outlined.Link
                else -> Icons.AutoMirrored.Outlined.InsertDriveFile
            },
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = when {
                entry.isDirectory -> MaterialTheme.colorScheme.primary
                entry.isLink -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entrySubtitle(entry),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onMore, enabled = enabled) {
            Icon(
                imageVector = Icons.Outlined.MoreVert,
                contentDescription = "更多操作",
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun entrySubtitle(entry: SftpEntry): String = buildString {
    if (entry.isDirectory) {
        append("文件夹")
    } else {
        append(formatFileSize(entry.size))
    }
    val time = formatRemoteTime(entry.modifiedSeconds)
    if (time.isNotEmpty()) append(" · $time")
    if (entry.permissions.isNotBlank()) append(" · ${entry.permissions}")
}

// ---------------------------------------------------------------------------
// 对话框
// ---------------------------------------------------------------------------

@Composable
private fun EntryDetailDialog(
    entry: SftpEntry,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = entry.name,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DetailLine("类型", sftpEntryTypeLabel(entry))
                if (entry.isLink) {
                    val target = entry.linkTarget
                    if (!target.isNullOrBlank()) {
                        DetailLine("链接目标", target)
                    }
                }
                if (!entry.isDirectory) {
                    DetailLine("大小", "${formatFileSize(entry.size)}（${entry.size} 字节）")
                }
                val modified = formatRemoteTimeFull(entry.modifiedSeconds)
                if (modified.isNotEmpty()) DetailLine("修改时间", modified)
                val accessed = formatRemoteTimeFull(entry.accessedSeconds)
                if (accessed.isNotEmpty()) DetailLine("访问时间", accessed)
                if (entry.permissions.isNotBlank()) {
                    DetailLine("权限", entry.permissions)
                }
                if (entry.uid >= 0 || entry.gid >= 0) {
                    DetailLine("UID / GID", "${formatOwnerId(entry.uid)} / ${formatOwnerId(entry.gid)}")
                }
                Text(
                    text = "完整路径",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SelectionContainer {
                    Text(
                        text = entry.path,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                if (!entry.isDirectory) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onPreview,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("预览")
                        }
                        OutlinedButton(
                            onClick = onDownload,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("下载")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onCopy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("复制")
                    }
                    OutlinedButton(
                        onClick = onCut,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCut,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("剪切")
                    }
                }
                OutlinedButton(
                    onClick = onRename,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("重命名")
                }
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("删除")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

/**
 * 全屏在线预览：文本直接显示（可选中复制），图片按屏幕等比缩放。
 *
 * 文件内容来自 SFTP 连接，只保存在内存中，关闭对话框后即释放。
 */
@Composable
private fun PreviewDialog(
    entry: SftpEntry,
    loading: Boolean,
    error: String?,
    text: SftpPreviewText?,
    image: android.graphics.Bitmap?,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "关闭预览",
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = entry.path,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        loading -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "正在读取文件…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        error != null -> Text(
                            text = error,
                            modifier = Modifier.padding(24.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )

                        image != null -> Image(
                            bitmap = image.asImageBitmap(),
                            contentDescription = entry.name,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                            contentScale = ContentScale.Fit,
                        )

                        text != null -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            SelectionContainer {
                                Text(
                                    text = text.text.ifEmpty { "（空文件）" },
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            if (text.truncated) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "文件较大，仅显示前 $MAX_PREVIEW_TEXT_CHARS 个字符，完整内容请下载后查看。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        else -> Text(
                            text = "无法预览该文件",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = label,
            modifier = Modifier.width(72.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun RenameDialog(
    entry: SftpEntry,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(entry.path) { mutableStateOf(entry.name) }
    val error = sftpNameError(name.trim())
    val canSubmit = error == null && name.trim() != entry.name

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("新名称") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                )
                Text(
                    text = "只在当前目录内改名，不会移动文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = canSubmit,
            ) {
                Text("重命名")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun DeleteDialog(
    entry: SftpEntry,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除 ${entry.name}？") },
        text = {
            Text(
                text = if (entry.isDirectory) {
                    "删除后不可恢复。本工具不会递归删除，只能删除空文件夹；" +
                        "如果目录中还有内容，服务器会拒绝该操作。"
                } else {
                    "删除后不可恢复，请确认这是你要删除的文件。"
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text("删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun NewFolderDialog(
    directory: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val error = if (name.isEmpty()) null else sftpNameError(name.trim())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建文件夹") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("文件夹名称") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (sftpNameError(name.trim()) == null && name.isNotBlank()) {
                                onConfirm(name.trim())
                            }
                        },
                    ),
                )
                Text(
                    text = "在 $directory 下创建。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank() && sftpNameError(name.trim()) == null,
            ) {
                Text("创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

// ---------------------------------------------------------------------------
// 小工具
// ---------------------------------------------------------------------------

@Composable
private fun SftpCard(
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

private fun formatFileSize(bytes: Long): String {
    if (bytes < 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return if (value >= 100.0) {
        String.format(Locale.CHINA, "%.0f %s", value, units[index])
    } else {
        String.format(Locale.CHINA, "%.1f %s", value, units[index])
    }
}

private fun formatRemoteTime(seconds: Long): String {
    if (seconds <= 0L) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
        .format(Date(seconds * 1000L))
}

private fun formatRemoteTimeFull(seconds: Long): String {
    if (seconds <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
        .format(Date(seconds * 1000L))
}

private fun formatOwnerId(id: Long): String = if (id >= 0) id.toString() else "—"

private fun formatHistoryTime(millis: Long): String {
    if (millis <= 0L) return "未知"
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))
}