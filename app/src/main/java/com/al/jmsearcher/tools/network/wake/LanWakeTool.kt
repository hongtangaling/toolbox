package com.al.jmsearcher.tools.network.wake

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody

/**
 * 局域网设备发现 + Wake-on-LAN。
 *
 * Android 应用无法直接读取其他设备的 MAC，因此发现结果只提供名称/IP/服务，
 * 保存为唤醒目标时需要用户补一次 MAC；之后即可在列表里一键唤醒。
 */
object LanWakeTool : Tool {

    override val metadata = ToolMetadata(
        id = "lan-wake",
        name = "局域网唤醒",
        description = "发现局域网设备，一键发送 Wake-on-LAN 魔术包",
        category = ToolCategory.NETWORK,
        icon = Icons.Outlined.PowerSettingsNew,
        keywords = listOf(
            "wol", "wake on lan", "magic packet", "mac", "ssdp", "mdns",
            "魔术包", "唤醒", "局域网", "设备发现", "开机", "网络唤醒",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val application = context.applicationContext as Application
        val viewModel: WakeOnLanViewModel = viewModel { WakeOnLanViewModel(application) }

        var addDevice by remember { mutableStateOf<LanDevice?>(null) }
        var showAddDialog by remember { mutableStateOf(false) }
        var pendingDelete by remember { mutableStateOf<WakeTarget?>(null) }

        ToolBody(modifier) {
            IntroCard()

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = viewModel::scan, enabled = !viewModel.scanning) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (viewModel.scanning) "扫描中…" else "扫描局域网")
                }
                OutlinedButton(
                    onClick = {
                        addDevice = null
                        showAddDialog = true
                    },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("手动添加")
                }
            }

            if (viewModel.scanning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = "正在通过 SSDP / mDNS 查找设备，约需 4 秒…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            viewModel.status?.let { StatusText(it) }

            SectionTitle("唤醒列表")
            if (viewModel.targets.isEmpty()) {
                HintText("还没有保存的设备。扫描到设备后点「加入」，或手动输入 MAC。")
            } else {
                viewModel.targets.forEach { target ->
                    WakeTargetCard(
                        target = target,
                        onWake = { viewModel.wake(target) },
                        onDelete = { pendingDelete = target },
                    )
                }
            }

            SectionTitle("发现设备")
            if (viewModel.devices.isEmpty()) {
                HintText("点击「扫描局域网」查看当前在线的设备。")
            } else {
                viewModel.devices.forEach { device ->
                    val savedTarget = viewModel.targets.firstOrNull { target ->
                        target.mac == device.mac ||
                            (target.address.isNotBlank() && target.address == device.address)
                    }
                    DiscoveredDeviceCard(
                        device = device,
                        savedTarget = savedTarget,
                        onAdd = {
                            addDevice = device
                            showAddDialog = true
                        },
                        onWake = { savedTarget?.let(viewModel::wake) },
                    )
                }
            }
        }

        if (showAddDialog) {
            key(addDevice?.address) {
                AddTargetDialog(
                    device = addDevice,
                    onDismiss = { showAddDialog = false },
                    onConfirm = viewModel::saveTarget,
                )
            }
        }

        pendingDelete?.let { target ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("删除唤醒设备") },
                text = { Text("确定删除「${target.name}」吗？") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.deleteTarget(target)
                            pendingDelete = null
                        },
                    ) {
                        Text("删除")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) {
                        Text("取消")
                    }
                },
            )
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
                text = "发现与一键唤醒",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "通过 SSDP / mDNS 扫描同一局域网的电视、电脑、NAS、打印机等设备；保存 MAC 后即可一键发送 Wake-on-LAN 魔术包。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Android 无法读取其他设备的 MAC，需要从设备标签或路由器后台填写；扫描时会尽力从 ARP 表自动匹配。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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

@Composable
private fun WakeTargetCard(
    target: WakeTarget,
    onWake: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, end = 12.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = target.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = target.mac,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = if (target.address.isBlank()) {
                            "未绑定 IP，将使用广播地址"
                        } else {
                            "最近地址：${target.address} · 端口 ${target.port}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onWake) {
                    Icon(
                        imageVector = Icons.Outlined.PowerSettingsNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("唤醒")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDelete) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun DiscoveredDeviceCard(
    device: LanDevice,
    savedTarget: WakeTarget?,
    onAdd: () -> Unit,
    onWake: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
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
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                device.mac?.let { mac ->
                    Text(
                        text = "MAC：$mac",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (savedTarget != null) {
                OutlinedButton(onClick = onWake) {
                    Text("唤醒")
                }
            } else {
                OutlinedButton(onClick = onAdd) {
                    Text("加入")
                }
            }
        }
    }
}

@Composable
private fun AddTargetDialog(
    device: LanDevice?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, mac: String, address: String, port: String) -> String?,
) {
    var name by rememberSaveable { mutableStateOf(device?.name.orEmpty()) }
    var mac by rememberSaveable { mutableStateOf(device?.mac.orEmpty()) }
    var address by rememberSaveable { mutableStateOf(device?.address.orEmpty()) }
    var port by rememberSaveable { mutableStateOf(WakeTarget.DEFAULT_WOL_PORT.toString()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (device == null) "添加唤醒设备" else "保存发现的设备") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("名称") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = mac,
                    onValueChange = { mac = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("MAC 地址") },
                    placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                    singleLine = true,
                    isError = error != null && normalizeMac(mac) == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("IP 地址（可选）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { value ->
                        port = value.filter { it.isDigit() }.take(5)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("端口") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "MAC 可从设备标签、系统网络设置或路由器后台查看。留空 IP 时只向广播地址发送。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val message = onConfirm(name, mac, address, port)
                    if (message == null) onDismiss() else error = message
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