package com.al.jmsearcher.tools.network.portscan

import android.app.Application
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.tools.network.wake.LanDevice
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip

/**
 * 内网端口扫描：复用局域网发现结果，选择设备后扫描常见 TCP/UDP 端口。
 *
 * 只允许私有 IPv4 目标，并在界面上明确提示仅限自有或获授权设备。
 */
object PortScanTool : Tool {

    override val metadata = ToolMetadata(
        id = "lan-port-scan",
        name = "内网端口扫描",
        description = "扫描局域网设备开放的 TCP/UDP 端口并标注服务",
        category = ToolCategory.NETWORK,
        icon = Icons.Outlined.Devices,
        keywords = listOf(
            "port", "scan", "nmap", "tcp", "udp", "22", "80", "443", "3389", "5432",
            "端口", "扫描", "内网", "局域网", "开放端口", "服务识别",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val application = LocalContext.current.applicationContext as Application
        val viewModel: PortScanViewModel = viewModel { PortScanViewModel(application) }
        var customExpanded by remember { mutableStateOf(false) }

        ToolBody(modifier) {
            IntroCard()

            OutlinedTextField(
                value = viewModel.targetIp,
                onValueChange = viewModel::onTargetChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("目标 IP") },
                placeholder = { Text("192.168.1.10") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            if (viewModel.targetName.isNotBlank()) {
                Text(
                    text = "已选择：${viewModel.targetName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::discover, enabled = !viewModel.discovering) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (viewModel.discovering) "发现中…" else "发现局域网设备")
                }
            }

            if (viewModel.devices.isNotEmpty()) {
                SectionTitle("局域网设备")
                viewModel.devices.forEach { device ->
                    DeviceCard(
                        device = device,
                        selected = device.address == viewModel.targetIp,
                        onSelect = { viewModel.selectDevice(device) },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolFilterChip(
                    selected = viewModel.scanUdp,
                    onClick = { viewModel.setUdpEnabled(!viewModel.scanUdp) },
                    label = "同时扫描 UDP 常用端口",
                )
            }

            OutlinedTextField(
                value = viewModel.customPorts,
                onValueChange = viewModel::onCustomPortsChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("自定义 TCP 端口（可选）") },
                placeholder = { Text("8000-8100,9000") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = viewModel::startScan,
                    enabled = !viewModel.scanning && viewModel.targetIp.isNotBlank(),
                ) {
                    Text(if (viewModel.scanning) "扫描中…" else "开始扫描")
                }
                OutlinedButton(
                    onClick = viewModel::stop,
                    enabled = viewModel.scanning,
                ) {
                    Text("停止")
                }
                TextButton(
                    onClick = { customExpanded = !customExpanded },
                ) {
                    Text(if (customExpanded) "收起说明" else "扫描说明")
                }
            }

            if (customExpanded) {
                Text(
                    text = "TCP 使用连接探测：能建立连接即开放，连接被拒绝即关闭，超时算被过滤。" +
                        "UDP 只有收到响应才标记开放，超时只能提示“无响应”，不能据此判断关闭。" +
                        "自定义端口按 TCP 扫描，UDP 仅覆盖内置常用端口。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (viewModel.scanning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = "已完成 ${viewModel.completed}/${viewModel.total}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            viewModel.status?.let { StatusText(it) }

            val open = viewModel.results.filter { it.state == PortState.OPEN }
            if (open.isNotEmpty()) {
                SectionTitle("开放 / 有响应")
                open.forEach { PortResultCard(it) }
            } else if (viewModel.results.isNotEmpty() && !viewModel.scanning) {
                HintText("没有发现开放的端口。")
            }

            val udpSilent = viewModel.results.filter {
                it.protocol == ScanProtocol.UDP && it.state == PortState.NO_RESPONSE
            }
            if (udpSilent.isNotEmpty()) {
                SectionTitle("UDP 无响应（可能开放或被过滤）")
                HintText(udpSilent.joinToString("、") { "${it.port} ${it.service}" })
            }

            val inactive = viewModel.results
                .filter { it.state == PortState.CLOSED || it.state == PortState.FILTERED }
            if (inactive.isNotEmpty()) {
                SectionTitle("未开放 / 被过滤")
                HintText(
                    inactive.map { it.port }.distinct().joinToString("、"),
                )
            }
        }
    }
}

@Composable
private fun IntroCard() {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "仅扫描你拥有或获授权的设备",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "选择扫描到的局域网设备，或手动输入私有网段 IP，检查常见 TCP/UDP 端口是否开放并标注服务。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "公网地址会被拒绝；扫描会对目标产生额外连接，请在实验网或自己的设备上使用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DeviceCard(
    device: LanDevice,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${device.address} · ${device.source}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (device.detail.isNotBlank()) {
                    Text(
                        text = device.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TextButton(onClick = onSelect, enabled = !selected) {
                Text(if (selected) "已选择" else "选择")
            }
        }
    }
}

@Composable
private fun PortResultCard(result: PortResult) {
    val badgeColor = when (result.state) {
        PortState.OPEN -> MaterialTheme.colorScheme.primaryContainer
        PortState.CLOSED -> MaterialTheme.colorScheme.surfaceContainerHighest
        PortState.FILTERED, PortState.NO_RESPONSE ->
            MaterialTheme.colorScheme.tertiaryContainer
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = badgeColor,
            ) {
                Text(
                    text = result.port.toString(),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = result.service,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = buildString {
                        append(result.protocol.label)
                        append(" · ")
                        append(result.state.label)
                        if (result.detail.isNotBlank()) {
                            append(" · ")
                            append(result.detail)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusText(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}