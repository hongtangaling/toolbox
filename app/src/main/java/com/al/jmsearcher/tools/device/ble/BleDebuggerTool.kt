package com.al.jmsearcher.tools.device.ble

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BluetoothDisabled
import androidx.compose.material.icons.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.ui.components.ToolBody

/**
 * BLE 蓝牙调试器：扫描周边低功耗蓝牙设备，连接后展开 GATT 服务树，
 * 支持读取、写入、订阅通知与 MTU 协商。
 *
 * 只支持 BLE（GATT）。经典蓝牙（SPP 串口）不在范围内；Android 12 起
 * 拿不到对端真实 MAC，设备只能按本次扫描到的地址连接。
 */
object BleDebuggerTool : Tool {

    override val metadata = ToolMetadata(
        id = "ble-debugger",
        name = "BLE 蓝牙调试器",
        description = "扫描低功耗蓝牙设备，展开 GATT 服务并读写特征值",
        category = ToolCategory.DEVICE,
        icon = Icons.Outlined.BluetoothSearching,
        keywords = listOf(
            "ble", "bluetooth", "bluetooth le", "gatt", "uuid", "rssi", "scan",
            "characteristic", "service", "notify", "mtu", "beacon",
            "蓝牙", "低功耗蓝牙", "扫描", "广播", "服务", "特征值", "订阅", "调试", "信号",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val application = context.applicationContext as Application
        val viewModel: BleDebuggerViewModel = viewModel { BleDebuggerViewModel(application) }

        val sdkInt = Build.VERSION.SDK_INT
        val permissions = remember(sdkInt) { BlePermissions.requiredPermissions(sdkInt) }
        var granted by remember { mutableStateOf(BlePermissions.granted(context)) }
        var denied by rememberSaveable { mutableStateOf(false) }

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) {
            granted = BlePermissions.granted(context)
            denied = !granted
            viewModel.refreshAdapter()
        }

        val bluetoothLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { viewModel.refreshAdapter() }

        fun requestPermissions() {
            permissionLauncher.launch(permissions.toTypedArray())
        }

        fun ensureBluetoothOn() {
            if (!granted) {
                requestPermissions()
                return
            }
            val opened = runCatching {
                bluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }.isSuccess
            if (!opened) openBluetoothSettings(context)
        }

        fun startScan() {
            when {
                !granted -> requestPermissions()
                !viewModel.bluetoothEnabled -> ensureBluetoothOn()
                else -> viewModel.startScan()
            }
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    granted = BlePermissions.granted(context)
                    viewModel.refreshAdapter()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                viewModel.stopScan()
            }
        }

        var writeTarget by remember { mutableStateOf<Pair<BleService, BleCharacteristic>?>(null) }
        var expandedServices by remember { mutableStateOf(setOf<String>()) }

        ToolBody(modifier) {
            IntroCard()

            viewModel.message?.let { text ->
                MessageCard(text = text, onDismiss = viewModel::dismissMessage)
            }

            when {
                !viewModel.bluetoothSupported -> NoticeCard(
                    title = "本机没有可用的蓝牙",
                    body = "系统未报告蓝牙适配器，扫描与连接都无法进行。部分机型需要先打开蓝牙开关才会注册适配器。",
                )

                !viewModel.bluetoothEnabled -> NoticeCard(
                    title = "蓝牙已关闭",
                    body = "扫描与连接都需要蓝牙处于打开状态。",
                    actionLabel = "打开蓝牙",
                    onAction = ::ensureBluetoothOn,
                )
            }

            if (!granted) {
                PermissionCard(
                    reason = BlePermissions.rationale(sdkInt),
                    denied = denied,
                    onRequest = ::requestPermissions,
                    onOpenSettings = { openAppSettings(context) },
                )
            }

            ScanCard(
                scanning = viewModel.scanning,
                devices = viewModel.devices,
                ready = granted && viewModel.bluetoothEnabled && viewModel.bluetoothSupported,
                onScan = ::startScan,
                onStop = viewModel::stopScan,
                onSelect = viewModel::connect,
            )

            viewModel.connectedDevice?.let { device ->
                ConnectionCard(
                    device = device,
                    state = viewModel.connectionState,
                    mtu = viewModel.mtu,
                    onDisconnect = viewModel::disconnect,
                    onRequestMtu = viewModel::requestMtu,
                )
            }

            if (viewModel.services.isNotEmpty()) {
                GattCard(
                    services = viewModel.services,
                    notified = viewModel.notified,
                    expanded = expandedServices,
                    onToggleExpand = { uuid ->
                        expandedServices = if (uuid in expandedServices) {
                            expandedServices - uuid
                        } else {
                            expandedServices + uuid
                        }
                    },
                    onRead = viewModel::read,
                    onWrite = { service, characteristic -> writeTarget = service to characteristic },
                    onToggleNotify = viewModel::toggleNotify,
                )
            }

            LogCard(logs = viewModel.logs, onClear = viewModel::clearLogs)

            NotesCard()
        }

        writeTarget?.let { (service, characteristic) ->
            WriteValueDialog(
                characteristic = characteristic,
                onDismiss = { writeTarget = null },
                onConfirm = { value, withResponse ->
                    viewModel.write(service.uuid, characteristic.uuid, value, withResponse)
                    writeTarget = null
                },
            )
        }
    }
}

@Composable
private fun IntroCard() {
    BleCard {
        Text(
            text = "扫描周边 BLE 设备并查看 GATT 结构",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "连上设备后可以读取特征值、发送十六进制指令、订阅持续推送。" +
                "只支持低功耗蓝牙（GATT），经典蓝牙串口不在范围内。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MessageCard(text: String, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "关闭提示",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun NoticeCard(
    title: String,
    body: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.BluetoothDisabled,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (actionLabel != null && onAction != null) {
                OutlinedButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@Composable
private fun PermissionCard(
    reason: String,
    denied: Boolean,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "需要蓝牙权限",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (denied) {
                Text(
                    text = "权限已被拒绝，再次申请可能不再弹窗，请到系统设置里手动开启。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRequest) { Text("申请权限") }
                OutlinedButton(onClick = onOpenSettings) { Text("系统设置") }
            }
        }
    }
}

@Composable
private fun ScanCard(
    scanning: Boolean,
    devices: List<BleDevice>,
    ready: Boolean,
    onScan: () -> Unit,
    onStop: () -> Unit,
    onSelect: (BleDevice) -> Unit,
) {
    BleCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Bluetooth,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "周边设备",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            if (scanning) BleBadge("扫描中", MaterialTheme.colorScheme.primary)
            else if (devices.isNotEmpty()) BleBadge("${devices.size} 台")
        }

        Button(
            onClick = if (scanning) onStop else onScan,
            modifier = Modifier.fillMaxWidth(),
            enabled = scanning || ready,
        ) {
            Icon(
                imageVector = if (scanning) Icons.Outlined.StopCircle else Icons.Outlined.BluetoothSearching,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(if (scanning) "停止扫描" else "开始扫描")
        }

        if (scanning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = "持续扫描中，信号格数会随距离刷新。点设备名即可连接。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        when {
            devices.isEmpty() && !scanning -> Text(
                text = "还没有发现设备。点「开始扫描」，让目标设备进入广播状态。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            devices.isNotEmpty() -> {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                devices.forEach { device ->
                    DeviceRow(device = device, onClick = { onSelect(device) })
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(device: BleDevice, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SignalBars(rssi = device.rssi)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = device.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!device.connectable) {
                    Spacer(Modifier.width(6.dp))
                    BleBadge("不可连接", MaterialTheme.colorScheme.error)
                }
            }
            Text(
                text = "${device.shortAddress} · ${device.rssi} dBm · ${signalLabel(device.rssi)}" +
                    if (device.serviceUuids.isEmpty()) "" else " · ${device.serviceUuids.size} 个服务",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Outlined.Link,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ConnectionCard(
    device: BleDevice,
    state: BleConnectionState,
    mtu: Int,
    onDisconnect: () -> Unit,
    onRequestMtu: (Int) -> Unit,
) {
    BleCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = device.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            BleBadge(
                text = state.label,
                color = when (state) {
                    BleConnectionState.READY -> MaterialTheme.colorScheme.primary
                    BleConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        Text(
            text = device.shortAddress,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "MTU $mtu 字节",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { onRequestMtu(247) },
                enabled = state == BleConnectionState.READY,
            ) { Text("协商 247") }
            TextButton(
                onClick = { onRequestMtu(517) },
                enabled = state == BleConnectionState.READY,
            ) { Text("517") }
        }
        Text(
            text = "MTU 决定单次写入的上限；协商失败属于正常情况，很多设备只接受默认的 23 字节。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) {
            Icon(
                imageVector = Icons.Outlined.LinkOff,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("断开连接")
        }
    }
}

@Composable
private fun GattCard(
    services: List<BleService>,
    notified: Set<String>,
    expanded: Set<String>,
    onToggleExpand: (String) -> Unit,
    onRead: (String, String) -> Unit,
    onWrite: (BleService, BleCharacteristic) -> Unit,
    onToggleNotify: (String, String, Boolean) -> Unit,
) {
    BleCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "GATT 结构",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${services.size} 个服务",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        services.forEach { service ->
            val isExpanded = service.uuid in expanded
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleExpand(service.uuid) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = service.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = service.shortCode?.let { "0x${it.uppercase()}" } ?: service.uuid,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${service.characteristics.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (isExpanded) "收起" else "展开",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (isExpanded) {
                        service.characteristics.forEach { characteristic ->
                            CharacteristicRow(
                                characteristic = characteristic,
                                notified = characteristicKey(service.uuid, characteristic.uuid) in notified,
                                onRead = { onRead(service.uuid, characteristic.uuid) },
                                onWrite = { onWrite(service, characteristic) },
                                onToggleNotify = { enable ->
                                    onToggleNotify(service.uuid, characteristic.uuid, enable)
                                },
                            )
                        }
                        if (service.characteristics.isEmpty()) {
                            Text(
                                text = "该服务下没有特征值",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = "点服务标题展开特征值；「读」只对支持读取的特征值可用，写入前请确认设备协议。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CharacteristicRow(
    characteristic: BleCharacteristic,
    notified: Boolean,
    onRead: () -> Unit,
    onWrite: () -> Unit,
    onToggleNotify: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = characteristic.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = characteristic.shortCode?.let { "0x${it.uppercase()}" }
                        ?: characteristic.uuid,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onRead,
                enabled = GattProperty.canRead(characteristic.properties),
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = "读取",
                    modifier = Modifier.size(17.dp),
                )
            }
            IconButton(
                onClick = onWrite,
                enabled = GattProperty.canWrite(characteristic.properties),
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Upload,
                    contentDescription = "写入",
                    modifier = Modifier.size(17.dp),
                )
            }
            IconButton(
                onClick = { onToggleNotify(!notified) },
                enabled = GattProperty.canNotify(characteristic.properties),
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = if (notified) {
                        Icons.Outlined.NotificationsOff
                    } else {
                        Icons.Outlined.NotificationsActive
                    },
                    contentDescription = if (notified) "取消订阅" else "订阅通知",
                    modifier = Modifier.size(17.dp),
                    tint = if (notified) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            characteristic.propertyLabels.forEach { label ->
                BleBadge(text = label)
            }
            if (notified) BleBadge("已订阅", MaterialTheme.colorScheme.primary)
        }

        characteristic.descriptors.forEach { descriptor ->
            Text(
                text = "${descriptor.name} · ${
                    if (descriptor.uuid.equals(GattUuids.CCCD, ignoreCase = true)) {
                        "0x2902"
                    } else {
                        GattUuids.shortCode(descriptor.uuid)?.let { "0x${it.uppercase()}" }
                            ?: descriptor.uuid
                    }
                }",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun LogCard(logs: List<BleLogEntry>, onClear: () -> Unit) {
    val context = LocalContext.current
    BleCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "收发记录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    val text = logs.joinToString("\n") {
                        "${it.clock} ${it.kind.label} ${it.label} ${it.payload}"
                    }
                    copyToClipboard(context, text)
                },
                enabled = logs.isNotEmpty(),
            ) { Text("复制全部") }
            ClearLogsButton(onClear = onClear, enabled = logs.isNotEmpty())
        }

        if (logs.isEmpty()) {
            Text(
                text = "连接设备后，读取、写入与收到的通知都会记录在这里。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            logs.reversed().take(LOG_PREVIEW_LIMIT).forEachIndexed { index, entry ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                BleLogRow(entry)
            }
            if (logs.size > LOG_PREVIEW_LIMIT) {
                Text(
                    text = "仅显示最近 $LOG_PREVIEW_LIMIT 条，共 ${logs.size} 条；「复制全部」包含所有记录。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NotesCard() {
    BleCard {
        Text(
            text = "说明与限制",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "• Android 12 起系统不再暴露对端真实 MAC，列表里是随机地址，同一设备下次扫描可能变化，因此这里不提供收藏。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 只覆盖低功耗蓝牙（GATT）。经典蓝牙串口、音频传输、配对与绑定管理都不在此列。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 需要配对加密的特征值无法读写，密钥由系统掌管；这类特征值通常留给厂商 App 使用。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 连接期间蓝牙被占用。锁屏或长时间切到后台可能被系统断开，回到页面重新连接即可。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 请只连接你自己拥有或获授权的设备。随意向未知特征值写入可能导致设备异常，恢复通常需要重新上电。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val LOG_PREVIEW_LIMIT = 60

private fun openBluetoothSettings(context: Context) {
    val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
