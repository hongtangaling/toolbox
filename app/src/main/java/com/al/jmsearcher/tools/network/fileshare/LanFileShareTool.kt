package com.al.jmsearcher.tools.network.fileshare

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.tools.network.fileshare.p2p.P2pState
import com.al.jmsearcher.tools.network.fileshare.p2p.P2pTransferRepository
import com.al.jmsearcher.tools.network.fileshare.p2p.P2pTransferTab
import com.al.jmsearcher.tools.network.fileshare.p2p.busy
import com.al.jmsearcher.ui.components.QrCode
import com.al.jmsearcher.ui.components.ToolBody
import java.util.Locale

/**
 * 文件分享：把手机上的文件提供给多台设备下载。
 *
 * 支持两种模式：
 * - 局域网传输：监听私有 IPv4，同一 Wi-Fi/热点下的设备直接访问；
 * - 非局域网传输：监听公网 IPv6，双方都有全局 IPv6 时可跨网络直连。
 *
 * 接收方只需要浏览器，不安装本应用；手机侧用前台服务维持一个只读 HTTP 服务。
 */
object LanFileShareTool : Tool {

    override val metadata = ToolMetadata(
        id = "lan-file-share",
        name = "文件分享",
        description = "通过局域网、公网 IPv6 或 P2P 直连把手机文件发送给其他设备",
        category = ToolCategory.NETWORK,
        icon = Icons.Outlined.Share,
        keywords = listOf(
            "share", "file", "lan", "ipv6", "http", "download", "wifi", "p2p", "webrtc",
            "文件", "分享", "传输", "发送", "下载", "内网", "局域网", "非局域网",
            "公网", "跨网络", "多设备", "点对点", "打洞", "直连",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val state by LanFileShareRepository.state.collectAsStateWithLifecycle()
        val files by LanFileShareRepository.files.collectAsStateWithLifecycle()
        val downloads by LanFileShareRepository.downloadCount.collectAsStateWithLifecycle()
        val p2pState by P2pTransferRepository.state.collectAsStateWithLifecycle()
        val running = state is ShareState.Running || state is ShareState.Starting
        val busy = state is ShareState.Starting || state is ShareState.Stopping
        var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
        val runningMode = (state as? ShareState.Running)?.mode
        val displayTabIndex = runningMode?.ordinal ?: selectedTabIndex
        val shareMode = if (displayTabIndex == 1) ShareMode.IPV6 else ShareMode.LAN
        val tabsEnabled = !running && !busy && !p2pState.busy

        val notificationLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) {
            // 通知权限只影响通知栏可见性，是否授权都继续启动分享。
        }
        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris ->
            addPickedFiles(context, uris)
        }

        ToolBody(modifier) {
            ShareModeTabs(
                selectedIndex = displayTabIndex,
                enabled = tabsEnabled,
                onSelect = { index ->
                    if (index != 2 && p2pState !is P2pState.Idle && !p2pState.busy) {
                        P2pTransferRepository.stop()
                    }
                    selectedTabIndex = index
                },
            )

            if (displayTabIndex == 2) {
                P2pTransferTab()
            } else {
                IntroCard(shareMode)

                FileSelectionCard(
                    files = files,
                    enabled = !running && !busy,
                    onAdd = { picker.launch(arrayOf("*/*")) },
                    onRemove = LanFileShareRepository::removeFile,
                    onClear = LanFileShareRepository::clearFiles,
                )

                ShareCard(
                    state = state,
                    mode = shareMode,
                    fileCount = files.size,
                    downloadCount = downloads,
                    onStart = {
                        if (files.isEmpty()) {
                            Toast.makeText(context, "请先添加要分享的文件", Toast.LENGTH_SHORT).show()
                        } else {
                            requestNotificationPermission(context, notificationLauncher)
                            LanFileShareService.start(context, shareMode)
                        }
                    },
                    onStop = { LanFileShareService.stop(context) },
                )

                NotesCard(shareMode)
            }
        }
    }
}

internal fun addPickedFiles(context: Context, uris: List<Uri>) {
    if (uris.isEmpty()) return
    val resolver = context.contentResolver
    val candidates = uris.map { uri ->
        runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val (name, size) = queryFileInfo(resolver, uri)
        ShareFileCandidate(
            uri = uri.toString(),
            name = name,
            size = size,
            mimeType = resolver.getType(uri) ?: "application/octet-stream",
            open = { runCatching { resolver.openInputStream(uri) }.getOrNull() },
        )
    }
    val added = LanFileShareRepository.addCandidates(candidates)
    if (added == 0) {
        Toast.makeText(context, "没有添加新文件：可能已存在或已达 $MAX_SHARE_FILES 个上限", Toast.LENGTH_SHORT)
            .show()
    }
}

private fun queryFileInfo(resolver: ContentResolver, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "未命名文件"
    var size = -1L
    runCatching {
        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    name = cursor.getString(nameIndex)
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
    }
    if (name.isBlank()) name = "未命名文件"
    return name to size
}

internal fun requestNotificationPermission(
    context: Context,
    launcher: androidx.activity.result.ActivityResultLauncher<String>,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
}

@Composable
private fun ShareModeTabs(
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    TabRow(selectedTabIndex = selectedIndex) {
        Tab(
            selected = selectedIndex == 0,
            onClick = { onSelect(0) },
            enabled = enabled,
            text = { Text("局域网传输") },
        )
        Tab(
            selected = selectedIndex == 1,
            onClick = { onSelect(1) },
            enabled = enabled,
            text = { Text("公网 IPv6") },
        )
        Tab(
            selected = selectedIndex == 2,
            onClick = { onSelect(2) },
            enabled = enabled,
            text = { Text("P2P 直连") },
        )
    }
}

@Composable
private fun IntroCard(mode: ShareMode) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "仅分享你拥有或获授权的文件",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = when (mode) {
                    ShareMode.LAN ->
                        "选择一个或多个文件后开启分享，手机在局域网内提供一个只读下载页。" +
                            "接收方无需安装本应用，用浏览器打开链接即可下载，可同时有多台设备访问。"
                    ShareMode.IPV6 ->
                        "手机直接监听公网 IPv6，另一台设备扫码或打开链接下载，数据不经过中转服务器。" +
                            "双方都需要可用的全局 IPv6，且运营商或路由器必须允许入站连接。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = when (mode) {
                    ShareMode.LAN ->
                        "服务只监听私有网段，停止分享后链接立即失效；请勿在公共 Wi-Fi 上使用。"
                    ShareMode.IPV6 ->
                        "公网可达期间，任何拿到链接的人都能下载；HTTP 明文传输。" +
                            "请只分享非敏感文件，并确保接收设备可信，用完立即停止。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun FileSelectionCard(
    files: List<ShareFile>,
    enabled: Boolean,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
    footnote: String = "文件只在本机读取，不会上传到外部服务器。",
) {
    val knownTotal = files.sumOf { if (it.size > 0) it.size else 0L }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "已选文件",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${files.size} 个 · ${formatFileSize(knownTotal)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (files.isNotEmpty()) {
                    TextButton(onClick = onClear, enabled = enabled) { Text("清空") }
                }
                Button(onClick = onAdd, enabled = enabled) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加文件")
                }
            }

            if (files.isEmpty()) {
                Text(
                    text = "还没有选择文件。点击「添加文件」可以一次选择多个文件。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                files.forEach { file ->
                    ShareFileRow(
                        file = file,
                        enabled = enabled,
                        onRemove = { onRemove(file.id) },
                    )
                }
            }

            Text(
                text = footnote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ShareFileRow(file: ShareFile, enabled: Boolean, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Description,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${formatFileSize(file.size)} · ${file.mimeType}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRemove, enabled = enabled) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "移除文件",
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ShareCard(
    state: ShareState,
    mode: ShareMode,
    fileCount: Int,
    downloadCount: Int,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val running = state is ShareState.Running || state is ShareState.Starting
    val busy = state is ShareState.Starting || state is ShareState.Stopping
    val context = LocalContext.current
    val effectiveMode = (state as? ShareState.Running)?.mode ?: mode
    var urlIndex by remember(state) { mutableIntStateOf(0) }
    val dotColor = when (state) {
        is ShareState.Running -> MaterialTheme.colorScheme.primary
        is ShareState.Starting, is ShareState.Stopping -> MaterialTheme.colorScheme.tertiary
        is ShareState.Error -> MaterialTheme.colorScheme.error
        ShareState.Idle -> MaterialTheme.colorScheme.outline
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(dotColor, RoundedCornerShape(50)),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = shareStateTitle(state),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = shareStateDetail(state, effectiveMode),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state is ShareState.Error) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(text = state.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (state is ShareState.Running) {
                Text(
                    text = if (effectiveMode == ShareMode.IPV6) "公网 IPv6 地址" else "访问地址",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.urls.isEmpty()) {
                    Text(
                        text = if (effectiveMode == ShareMode.IPV6) {
                            "未检测到公网 IPv6 地址：请确认设备已获取全局 IPv6（不是 fe80:: 或 fd00::），然后重新开始分享。"
                        } else {
                            "未检测到局域网 IPv4 地址：请先连接 Wi-Fi 或开启热点，然后重新开始分享。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    if (state.urls.size > 1) {
                        Text(
                            text = if (effectiveMode == ShareMode.IPV6) {
                                "检测到多个 IPv6 地址，请选择接收设备能访问的那个"
                            } else {
                                "检测到多个地址，请选择接收设备能访问的那个"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.urls.forEachIndexed { index, url ->
                                FilterChip(
                                    selected = index == urlIndex,
                                    onClick = { urlIndex = index },
                                    label = { Text(shortUrlLabel(url)) },
                                )
                            }
                        }
                    }

                    val selectedUrl = state.urls.getOrNull(urlIndex)
                    if (selectedUrl != null) {
                        QrCode(
                            content = selectedUrl,
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        )
                        Text(
                            text = if (effectiveMode == ShareMode.IPV6) {
                                "用另一台设备扫码打开下载页；接收设备也必须支持 IPv6，扫码不方便时也可以复制链接。"
                            } else {
                                "用另一台设备扫码打开下载页；扫码不方便时也可以复制链接。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SelectionContainer(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            IconButton(
                                onClick = {
                                    copyToClipboard(context, selectedUrl, "文件分享")
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "复制链接",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (running) {
                    OutlinedButton(onClick = onStop) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (busy) "正在停止…" else "停止分享")
                    }
                } else {
                    Button(onClick = onStart, enabled = !busy && fileCount > 0) {
                        Icon(
                            imageVector = if (effectiveMode == ShareMode.IPV6) {
                                Icons.Outlined.Public
                            } else {
                                Icons.Outlined.Wifi
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (state is ShareState.Error) "重新开始" else "开始分享")
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                StatItem("文件", "$fileCount 个")
                StatItem("下载", "$downloadCount 次")
            }

            Text(
                text = "链接包含随机路径，停止分享后立即失效；分享期间请保持通知栏服务运行。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatItem(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun NotesCard(mode: ShareMode) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Info,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (mode == ShareMode.IPV6) "公网 IPv6 说明与限制" else "使用说明与限制",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            when (mode) {
                ShareMode.LAN -> {
                    NoteLine("接收设备与手机必须处于同一局域网或虚拟局域网（如 Tailscale）；热点、路由器 AP 隔离会阻止访问。")
                    NoteLine("只接受 10/8、172.16/12、192.168/16、100.64/10（Tailscale 等）网段的客户端，公网地址会被直接断开。")
                    NoteLine("大文件按 HTTP Range 流式传输，支持浏览器断点/分段下载；未知大小的文件下载到连接结束为止。")
                    NoteLine("只提供下载，不提供上传；HTTP 明文传输，同网段设备可能看到内容。")
                }
                ShareMode.IPV6 -> {
                    NoteLine("手机与接收设备都需要全局 IPv6 地址（通常以 2 或 3 开头）；fe80:: 与 fd00:: 地址不能跨网络访问。")
                    NoteLine("部分移动网络、公司/校园网和路由器防火墙会阻断入站连接；扫码打不开时说明当前网络不支持直连。")
                    NoteLine("IPv6 地址会随网络切换而变化，链接只在本次分享期间有效；停止分享后立即失效。")
                    NoteLine("公网可达期间任何拿到链接的人都能下载；HTTP 明文传输，请勿分享敏感文件，用完立即停止。")
                    NoteLine("只接受公网 IPv6、私有网段和本机客户端，全局 IPv4 会被拒绝。")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "分享期间由前台服务维持，锁屏或切到后台仍可下载；通知栏可随时停止。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NoteLine(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun shareStateTitle(state: ShareState): String = when (state) {
    ShareState.Idle -> "未开始分享"
    ShareState.Starting -> "正在启动分享"
    is ShareState.Running -> "正在分享"
    ShareState.Stopping -> "正在停止分享"
    is ShareState.Error -> "分享失败"
}

private fun shareStateDetail(state: ShareState, mode: ShareMode): String = when (state) {
    ShareState.Idle -> if (mode == ShareMode.IPV6) {
        "开启后生成公网 IPv6 二维码，接收设备需支持 IPv6"
    } else {
        "添加文件后开启分享，接收方无需安装本应用"
    }
    ShareState.Starting -> if (mode == ShareMode.IPV6) {
        "正在检测公网 IPv6 并启动服务"
    } else {
        "正在开启局域网 HTTP 服务"
    }
    is ShareState.Running -> if (mode == ShareMode.IPV6) {
        "已监听公网 IPv6，等待设备下载"
    } else {
        "已监听局域网，等待设备下载"
    }
    ShareState.Stopping -> "正在关闭连接并停止服务"
    is ShareState.Error -> "请查看下方错误信息并重试"
}

/** 多地址选择时只显示 host:port，避免标签过长。 */
private fun shortUrlLabel(url: String): String =
    url.substringAfter("://", url).substringBefore('/')

internal fun formatFileSize(size: Long): String {
    if (size < 0) return "大小未知"
    if (size < 1024) return "$size B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = size.toDouble() / 1024
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(Locale.ROOT, "%.1f %s", value, units[index])
}