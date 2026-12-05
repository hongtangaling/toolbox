package com.al.jmsearcher.tools.network.capture

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.VpnService
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.tools.network.lanIpv4Addresses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 免 Root 网络抓包工具。
 *
 * 通过 VpnService + tun2socks 接管设备 TCP/UDP 流量，在本地 SOCKS5 转发层
 * 记录连接目标、协议提示、流量大小和少量载荷预览。
 */
object PacketCaptureTool : Tool {

    override val metadata = ToolMetadata(
        id = "packet-capture",
        name = "网络抓包",
        description = "免 Root 捕获本机或内网设备的网络连接",
        category = ToolCategory.NETWORK,
        icon = Icons.Outlined.Radar,
        keywords = listOf(
            "capture", "packet", "tcp", "udp", "vpn", "sni", "dns", "quic",
            "proxy", "lan", "抓包", "网络", "连接", "协议", "流量", "免root", "免 Root",
            "内网", "局域网", "代理",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        HttpsMitm.init(context)
        val state by CaptureRepository.state.collectAsStateWithLifecycle()
        val flows by CaptureRepository.flows.collectAsStateWithLifecycle()
        var filter by remember { mutableStateOf(CaptureFilter.ALL) }
        var resourceFilter by remember { mutableStateOf(CaptureResource.ALL) }
        var selected by remember { mutableStateOf<CaptureFlow?>(null) }
        var rootStatus by remember { mutableStateOf<RootAccess.Status>(RootAccess.Status.NotChecked) }
        var mitmEnabled by remember { mutableStateOf(HttpsMitm.enabled) }
        var caInstalled by remember { mutableStateOf(false) }
        var mitmBusy by remember { mutableStateOf(false) }
        var mitmMessage by remember { mutableStateOf<String?>(null) }
        var showMitmConfirm by remember { mutableStateOf(false) }
        var mode by rememberSaveable { mutableStateOf(CaptureMode.LOCAL) }
        val scope = rememberCoroutineScope()
        val busy = state is CaptureState.Starting || state is CaptureState.Stopping
        val active = state is CaptureState.Running || state is CaptureState.Starting

        fun switchMode(next: CaptureMode) {
            if (mode == next || busy || state is CaptureState.Running) return
            mode = next
            if (state !is CaptureState.Idle) CaptureRepository.markIdle()
        }

        LaunchedEffect(rootStatus) {
            if (rootStatus is RootAccess.Status.Granted) {
                caInstalled = withContext(Dispatchers.IO) { HttpsMitm.isCaInstalled() }
                mitmEnabled = HttpsMitm.enabled
            }
        }

        fun enableMitm() {
            if (mitmBusy) return
            mitmBusy = true
            mitmMessage = null
            scope.launch {
                val result = HttpsMitm.enable()
                mitmBusy = false
                mitmEnabled = HttpsMitm.enabled
                caInstalled = withContext(Dispatchers.IO) { HttpsMitm.isCaInstalled() }
                mitmMessage = result.message
            }
        }

        fun disableMitm() {
            if (mitmBusy) return
            mitmBusy = true
            mitmMessage = null
            scope.launch {
                val result = HttpsMitm.disable()
                mitmBusy = false
                mitmEnabled = HttpsMitm.enabled
                caInstalled = withContext(Dispatchers.IO) { HttpsMitm.isCaInstalled() }
                mitmMessage = result.message
            }
        }

        val notificationLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) {
            // 通知权限只影响通知栏可见性，是否授权都继续启动抓包。
        }
        val vpnLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                requestNotificationPermission(context, notificationLauncher)
                PacketCaptureService.start(context)
            } else {
                Toast.makeText(context, "未授予 VPN 权限，无法抓包", Toast.LENGTH_SHORT).show()
            }
        }

        fun requestStart() {
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                vpnLauncher.launch(prepareIntent)
            } else {
                requestNotificationPermission(context, notificationLauncher)
                PacketCaptureService.start(context)
            }
        }

        fun requestStartProxy() {
            requestNotificationPermission(context, notificationLauncher)
            LanProxyService.start(context)
        }

        val filtered = remember(flows, filter, resourceFilter) {
            flows.filter { filter.matches(it) && resourceFilter.matches(it) }
        }
        val totalSent = remember(flows) { flows.sumOf { it.bytesSent } }
        val totalReceived = remember(flows) { flows.sumOf { it.bytesReceived } }

        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ModeSelector(
                    mode = mode,
                    enabled = !active && !busy,
                    onSelect = ::switchMode,
                )
            }

            if (mode == CaptureMode.LOCAL) {
                item {
                    ControlCard(
                        state = state,
                        flowCount = flows.size,
                        totalSent = totalSent,
                        totalReceived = totalReceived,
                        onStart = ::requestStart,
                        onStop = { PacketCaptureService.stop(context) },
                        onClear = CaptureRepository::clear,
                    )
                }

                item {
                    RootCard(
                        status = rootStatus,
                        mitmEnabled = mitmEnabled,
                        caInstalled = caInstalled,
                        mitmBusy = mitmBusy,
                        mitmMessage = mitmMessage,
                        onCheck = {
                            if (rootStatus !is RootAccess.Status.Checking) {
                                rootStatus = RootAccess.Status.Checking
                                scope.launch { rootStatus = RootAccess.check() }
                            }
                        },
                        onEnableMitm = { showMitmConfirm = true },
                        onDisableMitm = ::disableMitm,
                    )
                }
            } else {
                item {
                    LanProxyCard(
                        state = state,
                        flowCount = flows.size,
                        totalSent = totalSent,
                        totalReceived = totalReceived,
                        onStart = ::requestStartProxy,
                        onStop = { LanProxyService.stop(context) },
                        onClear = CaptureRepository::clear,
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 资源类型与协议是两个维度，同时生效。
                    FilterRow(
                        entries = CaptureResource.entries,
                        selected = resourceFilter,
                        label = { it.label },
                        onSelect = { resourceFilter = it },
                    )
                    FilterRow(
                        entries = CaptureFilter.entries,
                        selected = filter,
                        label = { it.label },
                        onSelect = { filter = it },
                    )
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyHint(
                        state = state,
                        hasFlows = flows.isNotEmpty(),
                        lanMode = mode == CaptureMode.LAN_PROXY,
                    )
                }
            } else {
                items(filtered, key = { it.id }) { flow ->
                    FlowRow(flow = flow, onClick = { selected = flow })
                }
            }

            item {
                LimitationCard(mode)
            }
        }

        selected?.let { flow ->
            FlowDetailDialog(
                flow = flow,
                onDismiss = { selected = null },
                onCopy = {
                    copyToClipboard(context, flow.toClipboardText(), "抓包连接")
                },
            )
        }

        if (showMitmConfirm) {
            AlertDialog(
                onDismissRequest = { showMitmConfirm = false },
                title = { Text("启用 HTTPS 解密？") },
                text = {
                    Text(
                        "将把本应用生成的自签 CA 通过 Root 挂载到系统证书库，" +
                            "并在抓包时尝试解密 443 端口的 TLS 连接。\n\n" +
                            "风险：卸载前该 CA 会被系统信任，请只在自有设备上使用，" +
                            "用完点击“停止并卸载证书”。\n\n" +
                            "证书固定、QUIC、HTTP/2 以及微信等私有协议仍可能无法解密。",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showMitmConfirm = false
                            enableMitm()
                        },
                    ) { Text("启用") }
                },
                dismissButton = {
                    TextButton(onClick = { showMitmConfirm = false }) { Text("取消") }
                },
            )
        }
    }
}

private fun requestNotificationPermission(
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
private fun ModeSelector(
    mode: CaptureMode,
    enabled: Boolean,
    onSelect: (CaptureMode) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = mode == CaptureMode.LOCAL,
            onClick = { onSelect(CaptureMode.LOCAL) },
            enabled = enabled,
            label = { Text("本机设备（VPN）") },
        )
        FilterChip(
            selected = mode == CaptureMode.LAN_PROXY,
            onClick = { onSelect(CaptureMode.LAN_PROXY) },
            enabled = enabled,
            label = { Text("内网设备（代理）") },
        )
    }
}

@Composable
private fun LanProxyCard(
    state: CaptureState,
    flowCount: Int,
    totalSent: Long,
    totalReceived: Long,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit,
) {
    val running = state is CaptureState.Running || state is CaptureState.Starting
    val busy = state is CaptureState.Starting || state is CaptureState.Stopping
    val addresses = remember { lanIpv4Addresses() }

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
                        .background(stateDotColor(state), RoundedCornerShape(50)),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = lanStateTitle(state),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = lanStateDetail(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (busy) {
                    Spacer(Modifier.weight(1f))
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }

            if (state is CaptureState.Error) {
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

            Text(
                text = "代理地址",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (addresses.isEmpty()) {
                Text(
                    text = "未检测到局域网 IPv4 地址：请先连接 Wi-Fi 或开启热点。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        addresses.forEach { address ->
                            Text(
                                text = "$address:${LanProxyServer.DEFAULT_PORT}",
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
            Text(
                text = "在被抓设备的 Wi-Fi 设置中添加“手动代理”：主机填上面的 IP，" +
                    "端口填 ${LanProxyServer.DEFAULT_PORT}；保存后打开网页或 App 即可看到请求。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "HTTPS 限制：只能看到目标域名（SNI）、端口和流量大小，" +
                            "看不到请求/响应正文。解密需要目标设备信任代理的 CA 并由代理端做中间人，" +
                            "本模式未实现，手机已 Root 也不会改变这一点。",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (running) {
                    OutlinedButton(onClick = onStop) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("关闭代理")
                    }
                } else {
                    Button(onClick = onStart, enabled = state !is CaptureState.Stopping) {
                        Icon(Icons.Outlined.Router, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state is CaptureState.Error) "重新开启" else "开启代理")
                    }
                }
                OutlinedButton(onClick = onClear, enabled = flowCount > 0) {
                    Icon(Icons.Outlined.ClearAll, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("清空")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                StatItem("连接", "$flowCount 条")
                StatItem("发送", formatBytes(totalSent))
                StatItem("接收", formatBytes(totalReceived))
            }

            Text(
                text = "只接受 10/8、172.16/12、192.168/16 网段的客户端，避免成为公共代理。" +
                    "请只在自有或获授权的设备上使用。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ControlCard(
    state: CaptureState,
    flowCount: Int,
    totalSent: Long,
    totalReceived: Long,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onClear: () -> Unit,
) {
    val running = state is CaptureState.Running || state is CaptureState.Starting
    val busy = state is CaptureState.Starting || state is CaptureState.Stopping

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
                        .background(stateDotColor(state), RoundedCornerShape(50)),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stateTitle(state),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stateDetail(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (busy) {
                    Spacer(Modifier.weight(1f))
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }

            if (state is CaptureState.Error) {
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

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (running) {
                    OutlinedButton(onClick = onStop) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("停止抓包")
                    }
                } else {
                    Button(onClick = onStart, enabled = state !is CaptureState.Stopping) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state is CaptureState.Error) "重新开始" else "开始抓包")
                    }
                }
                OutlinedButton(onClick = onClear, enabled = flowCount > 0) {
                    Icon(Icons.Outlined.ClearAll, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("清空")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                StatItem("连接", "$flowCount 条")
                StatItem("发送", formatBytes(totalSent))
                StatItem("接收", formatBytes(totalReceived))
            }
        }
    }
}

@Composable
private fun RootCard(
    status: RootAccess.Status,
    mitmEnabled: Boolean,
    caInstalled: Boolean,
    mitmBusy: Boolean,
    mitmMessage: String?,
    onCheck: () -> Unit,
    onEnableMitm: () -> Unit,
    onDisableMitm: () -> Unit,
) {
    val checking = status is RootAccess.Status.Checking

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
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Root 检测",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (checking) {
                    Spacer(Modifier.weight(1f))
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }

            Text(
                text = when (status) {
                    RootAccess.Status.NotChecked ->
                        "只检测设备是否已经拥有 Root 权限，不会尝试提权；未 Root 时保持现有免 Root 抓包。"
                    RootAccess.Status.Checking -> "正在执行 su -c id…"
                    is RootAccess.Status.Granted -> "已检测到 Root 权限（uid=0）。"
                    is RootAccess.Status.Denied -> "未检测到 Root 权限，继续使用免 Root 模式。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (status) {
                is RootAccess.Status.Granted -> {
                    DetailText(status.detail)
                    Text(
                        text = if (mitmEnabled) {
                            "HTTPS 解密已启用：抓包时 443 端口的 TCP/TLS 连接会尝试解密。"
                        } else {
                            "已具备安装系统证书的条件。启用后可尝试解密 HTTPS 请求/响应正文。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "系统证书：${if (caInstalled) "已安装" else "未安装"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (mitmBusy) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = "正在安装或卸载系统证书…",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    } else if (mitmEnabled) {
                        OutlinedButton(onClick = onDisableMitm) {
                            Text("停止并卸载证书")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onEnableMitm) {
                                Text("启用 HTTPS 解密")
                            }
                            // 进程重启后解密开关会复位，但证书可能还挂在系统里，
                            // 必须保留一个卸载入口。
                            if (caInstalled) {
                                OutlinedButton(onClick = onDisableMitm) {
                                    Text("卸载系统证书")
                                }
                            }
                        }
                    }
                    mitmMessage?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "启用时会通过 Root 把自签 CA 挂进系统证书库；只对信任系统证书、" +
                            "未做证书固定且走 TCP 的 App 有效。停止抓包不会自动卸载证书，" +
                            "用完请及时卸载证书。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is RootAccess.Status.Denied -> {
                    DetailText(status.detail)
                    Text(
                        text = "未找到可用的 su（或授权被拒绝）。抓包会保持现有免 Root 模式，功能不受影响。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> Unit
            }

            OutlinedButton(
                onClick = onCheck,
                enabled = !checking,
            ) {
                Text(if (status is RootAccess.Status.NotChecked) "检测 Root" else "重新检测")
            }
        }
    }
}

@Composable
private fun DetailText(text: String) {
    if (text.isBlank()) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(10.dp),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun StatItem(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

private enum class CaptureMode {
    LOCAL,
    LAN_PROXY,
}

private enum class CaptureFilter(val label: String) {
    ALL("全部"),
    TLS("TLS"),
    HTTP("HTTP"),
    DNS("DNS"),
    QUIC("QUIC"),
    OTHER("其他"),
    ;

    fun matches(flow: CaptureFlow): Boolean = when (this) {
        ALL -> true
        TLS -> flow.protocol == "TLS"
        HTTP -> flow.protocol.startsWith("HTTP")
        DNS -> flow.protocol == "DNS" || flow.protocol == "mDNS"
        QUIC -> flow.protocol == "QUIC"
        OTHER -> flow.protocol !in setOf("TLS", "DNS", "mDNS", "QUIC") &&
            !flow.protocol.startsWith("HTTP")
    }
}

@Composable
private fun <T> FilterRow(
    entries: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        entries.forEach { entry ->
            FilterChip(
                selected = entry == selected,
                onClick = { onSelect(entry) },
                label = { Text(label(entry)) },
            )
        }
    }
}

@Composable
private fun FlowRow(flow: CaptureFlow, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProtocolBadge(flow.protocol)
                Text(
                    text = "${flow.transport.label}  ${flow.host}:${flow.port}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatRelativeTime(flow.lastSeenAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (flow.serverName.isNotEmpty() && flow.serverName != flow.host) {
                Text(
                    text = "SNI / Host：${flow.serverName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (flow.protocol == "TLS" && flow.sentDecoded == null && flow.receivedDecoded == null) {
                Text(
                    text = "HTTPS 已加密：仅记录目标、SNI 与流量大小，无正文",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "↑ ${formatBytes(flow.bytesSent)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "↓ ${formatBytes(flow.bytesReceived)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (flow.remoteAddress.isNotEmpty() && flow.remoteAddress != flow.host) {
                    Text(
                        text = "IP ${flow.remoteAddress}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (flow.clientAddress.isNotEmpty()) {
                    Text(
                        text = "来自 ${flow.clientAddress}",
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

@Composable
private fun ProtocolBadge(protocol: String) {
    val color = when {
        protocol == "TLS" -> MaterialTheme.colorScheme.primaryContainer
        protocol.startsWith("HTTP") -> MaterialTheme.colorScheme.secondaryContainer
        protocol == "DNS" || protocol == "mDNS" -> MaterialTheme.colorScheme.tertiaryContainer
        protocol == "QUIC" -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color,
    ) {
        Text(
            text = protocol,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun EmptyHint(state: CaptureState, hasFlows: Boolean, lanMode: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = when {
                    hasFlows -> "当前筛选条件下没有连接"
                    state is CaptureState.Running && lanMode -> "正在等待代理请求…"
                    state is CaptureState.Running -> "正在等待网络请求…"
                    lanMode -> "还没有代理请求"
                    else -> "还没有捕获到连接"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = when {
                    state is CaptureState.Running && lanMode ->
                        "在被授权设备的 Wi-Fi 设置里把代理指向手机，然后打开网页或刷新内容。"
                    state is CaptureState.Running ->
                        "可以在其他应用里打开网页或刷新内容，连接会实时出现。"
                    lanMode ->
                        "点击“开启代理”，再在被授权设备的 Wi-Fi 设置中配置 HTTP 代理。"
                    else ->
                        "点击“开始抓包”并授权 VPN 后，设备上的 TCP/UDP 连接会显示在这里。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LimitationCard(mode: CaptureMode) {
    val lanMode = mode == CaptureMode.LAN_PROXY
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
                    text = "原理与限制",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = if (lanMode) {
                    "手机在局域网监听 HTTP 代理（端口 ${LanProxyServer.DEFAULT_PORT}），" +
                        "只有主动把 Wi-Fi 代理指向手机的设备才会出现；不会被动嗅探或劫持其他设备流量。"
                } else {
                    "基于系统 VpnService 接管本机 TCP/UDP 流量，无需 Root；" +
                        "流量经本地 tun2socks 与 SOCKS5 转发，因此抓包期间所有应用都可能略有延迟。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (lanMode) {
                    "可以查看：来源设备 IP、明文 HTTP 的请求/响应、CONNECT 隧道的目标与 SNI、" +
                        "流量大小及原始字节预览。"
                } else {
                    "可以查看：目标地址、SNI / HTTP Host、DNS 查询与应答（含解析结果）、" +
                        "明文 HTTP 的请求/响应文本、流量大小，以及原始字节的十六进制预览。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (lanMode) {
                    "无法查看：HTTPS 正文（只记录 CONNECT 目标、SNI 与流量大小，" +
                        "手机已 Root 也不解密）、不遵守系统代理的应用、QUIC/UDP 以及局域网内的被动流量；" +
                        "手机与目标设备必须处于同一网段。"
                } else {
                    "无法查看：未启用 Root 解密时的 TLS / QUIC 明文正文、ICMP 等非 TCP/UDP 协议；" +
                        "启用后 443/TCP 可解密，但证书固定、QUIC、HTTP/2 及私有协议仍可能失败，" +
                        "也无法可靠地把连接归属到具体应用。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "本工具只在内存中保留最近的 300 条连接，停止后不会落盘。请只在自有或已获授权的设备上使用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FlowDetailDialog(
    flow: CaptureFlow,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
) {
    val tlsMetadataOnly = flow.protocol == "TLS" &&
        flow.sentDecoded == null &&
        flow.receivedDecoded == null
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProtocolBadge(flow.protocol)
                    Text(
                        text = "${flow.transport.label} 连接",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "${flow.host}:${flow.port}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontFamily = FontFamily.Monospace,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (flow.clientAddress.isNotEmpty()) {
                    DetailLine("来源设备", flow.clientAddress)
                }
                DetailLine("解析地址", flow.remoteAddress.ifEmpty { "—" })
                DetailLine("SNI / 域名", flow.serverName.ifEmpty { "—" })
                DetailLine("开始时间", formatDateTime(flow.startedAt))
                DetailLine("最后活动", formatDateTime(flow.lastSeenAt))
                DetailLine(
                    "持续时间",
                    formatDuration(flow.lastSeenAt - flow.startedAt),
                )
                DetailLine("发送", formatBytes(flow.bytesSent))
                DetailLine("接收", formatBytes(flow.bytesReceived))
                if (tlsMetadataOnly) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (flow.clientAddress.isNotEmpty()) {
                                    "HTTPS 正文未解密：内网代理只转发 CONNECT 隧道，" +
                                        "仅记录目标、SNI、流量大小和密文字节，不会为其他设备安装证书。"
                                } else {
                                    "HTTPS 正文未解密：仅记录目标、SNI、流量大小和密文字节；" +
                                        "未启用 Root HTTPS 解密，或应用使用了证书固定。"
                                },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                flow.sentDecoded?.let { TextBlock("客户端 → 服务端（已解码）", it) }
                flow.receivedImage?.let { ImageBlock("服务端 → 客户端（图片预览）", it) }
                flow.receivedDecoded?.let { TextBlock("服务端 → 客户端（已解码）", it) }
                HexBlock("客户端 → 服务端（原始字节，前 256 字节）", flow.sentPreview)
                HexBlock("服务端 → 客户端（原始字节，前 256 字节）", flow.receivedPreview)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onCopy) { Text("复制详情") }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = label,
            modifier = Modifier.width(82.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun TextBlock(title: String, content: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            SelectionContainer {
                Text(
                    text = content.ifEmpty { "（无数据）" },
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

/**
 * 服务端返回完整图片时直接渲染预览。
 *
 * 图片解码只在正文完整时进行；截断的数据交给 BitmapFactory 通常会失败，
 * 此时保留标题说明，文本块里仍有“已捕获前 N 字节”的提示。
 */
@Composable
private fun ImageBlock(title: String, bytes: ByteArray) {
    val bitmap = remember(bytes) {
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = if (bitmap == null) "$title（无法解码）" else "$title（${bytes.size} 字节）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (bitmap != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "响应图片预览",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .padding(8.dp),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}

@Composable
private fun HexBlock(title: String, hex: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Text(
                text = hex.ifEmpty { "（无数据）" },
                modifier = Modifier.padding(10.dp),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = if (hex.isEmpty()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

private fun lanStateTitle(state: CaptureState): String = when (state) {
    CaptureState.Idle -> "代理未开启"
    CaptureState.Starting -> "正在开启代理"
    CaptureState.Running -> "代理运行中"
    CaptureState.Stopping -> "正在关闭代理"
    is CaptureState.Error -> "代理启动失败"
}

private fun lanStateDetail(state: CaptureState): String = when (state) {
    CaptureState.Idle ->
        "开启后，把其他设备的 Wi-Fi 代理指向本机即可抓取请求"
    CaptureState.Starting ->
        "正在绑定 0.0.0.0:${LanProxyServer.DEFAULT_PORT}…"
    CaptureState.Running ->
        "已监听局域网，等待被授权设备连接"
    CaptureState.Stopping ->
        "正在关闭代理并断开连接…"
    is CaptureState.Error ->
        "请检查 ${LanProxyServer.DEFAULT_PORT} 端口是否被占用，或换一个网络重试"
}

private fun stateTitle(state: CaptureState): String = when (state) {
    CaptureState.Idle -> "未开始"
    CaptureState.Starting -> "正在启动"
    CaptureState.Running -> "抓包中"
    CaptureState.Stopping -> "正在停止"
    is CaptureState.Error -> "启动失败"
}

private fun stateDetail(state: CaptureState): String = when (state) {
    CaptureState.Idle -> "授权 VPN 后即可捕获其他应用的网络连接"
    CaptureState.Starting -> "正在建立本地 VPN 与转发服务…"
    CaptureState.Running -> "已接管设备流量，连接列表实时刷新"
    CaptureState.Stopping -> "正在关闭转发引擎并恢复网络…"
    is CaptureState.Error -> "请检查系统 VPN 设置后重试"
}

@Composable
private fun stateDotColor(state: CaptureState): Color = when (state) {
    CaptureState.Idle -> MaterialTheme.colorScheme.outline
    CaptureState.Starting, CaptureState.Stopping -> MaterialTheme.colorScheme.tertiary
    CaptureState.Running -> MaterialTheme.colorScheme.primary
    is CaptureState.Error -> MaterialTheme.colorScheme.error
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}

private fun formatRelativeTime(timestamp: Long): String {
    val delta = System.currentTimeMillis() - timestamp
    return when {
        delta < 1_000 -> "刚刚"
        delta < 60_000 -> "${delta / 1_000} 秒前"
        delta < 3_600_000 -> "${delta / 60_000} 分钟前"
        else -> "${delta / 3_600_000} 小时前"
    }
}

private fun formatDateTime(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(timestamp))

private fun formatDuration(millis: Long): String {
    if (millis < 1_000) return "$millis 毫秒"
    val seconds = millis / 1_000
    if (seconds < 60) return "$seconds 秒"
    val minutes = seconds / 60
    if (minutes < 60) return "$minutes 分 ${seconds % 60} 秒"
    return "${minutes / 60} 时 ${minutes % 60} 分"
}

private fun CaptureFlow.toClipboardText(): String = buildString {
    appendLine("协议: $protocol (${transport.label})")
    if (clientAddress.isNotEmpty()) appendLine("来源设备: $clientAddress")
    appendLine("目标: $host:$port")
    appendLine("解析地址: $remoteAddress")
    appendLine("SNI / Host: $serverName")
    appendLine("开始: ${formatDateTime(startedAt)}")
    appendLine("最后活动: ${formatDateTime(lastSeenAt)}")
    appendLine("发送: ${formatBytes(bytesSent)}")
    appendLine("接收: ${formatBytes(bytesReceived)}")
    appendLine()
    sentDecoded?.let {
        appendLine("客户端 → 服务端（已解码）:")
        appendLine(it)
        appendLine()
    }
    receivedDecoded?.let {
        appendLine("服务端 → 客户端（已解码）:")
        appendLine(it)
        appendLine()
    }
    appendLine("客户端 → 服务端（hex）:")
    appendLine(sentPreview.ifEmpty { "（无数据）" })
    appendLine()
    appendLine("服务端 → 客户端（hex）:")
    appendLine(receivedPreview.ifEmpty { "（无数据）" })
}