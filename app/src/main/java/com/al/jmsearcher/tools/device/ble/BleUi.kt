package com.al.jmsearcher.tools.device.ble

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.ui.components.ToolFilterChip

/** 写入前预览的字节数，够看清开头几个字节即可。 */
private const val PREVIEW_BYTES = 8

/** 工具页统一的卡片容器。 */
@Composable
internal fun BleCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** 信号强度四格指示，格数按 RSSI 分档。 */
@Composable
internal fun SignalBars(rssi: Int, modifier: Modifier = Modifier) {
    val active = signalBars(rssi)
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.outlineVariant
    val heights = listOf(4, 7, 10, 13)
    Row(
        modifier = modifier.height(14.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        heights.forEachIndexed { index, height ->
            Box(
                Modifier
                    .width(3.dp)
                    .height(height.dp)
                    .background(
                        color = if (index < active) activeColor else inactiveColor,
                        shape = RoundedCornerShape(1.dp),
                    ),
            )
        }
    }
}

/** 小徽章，用于属性、状态这类短标签。 */
@Composable
internal fun BleBadge(
    text: String,
    color: Color? = null,
) {
    val resolved = color ?: MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(50),
        color = resolved.copy(alpha = 0.12f),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = resolved,
        )
    }
}

/** 一条收发记录：时间、类型、来源特征值与十六进制正文。 */
@Composable
internal fun BleLogRow(entry: BleLogEntry) {
    val color = when (entry.kind) {
        BleLogKind.READ -> MaterialTheme.colorScheme.primary
        BleLogKind.WRITE -> MaterialTheme.colorScheme.tertiary
        BleLogKind.NOTIFY -> MaterialTheme.colorScheme.secondary
        BleLogKind.ERROR -> MaterialTheme.colorScheme.error
        BleLogKind.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.clock,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.kind.label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (entry.byteCount > 0) {
                Text(
                    text = "${entry.byteCount} B",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = entry.payload,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
        if (entry.ascii.isNotEmpty()) {
            Text(
                text = entry.ascii,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 日志区顶部的清空按钮。 */
@Composable
internal fun ClearLogsButton(onClear: () -> Unit, enabled: Boolean) {
    IconButton(onClick = onClear, enabled = enabled, modifier = Modifier.size(32.dp)) {
        Icon(
            imageVector = Icons.Outlined.DeleteSweep,
            contentDescription = "清空记录",
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 写入面板。
 *
 * 十六进制模式严格校验：少写半位就整体拒绝，不做静默补零；
 * 文本模式按 UTF-8 编码，适合给透传通道发 ASCII 指令。
 */
@Composable
internal fun WriteValueDialog(
    characteristic: BleCharacteristic,
    onDismiss: () -> Unit,
    onConfirm: (ByteArray, Boolean) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var asHex by rememberSaveable { mutableStateOf(true) }
    var withResponse by rememberSaveable {
        mutableStateOf(GattProperty.writeType(characteristic.properties))
    }

    val bytes: ByteArray? = remember(text, asHex) {
        if (asHex) parseHex(text) else text.toByteArray(Charsets.UTF_8)
    }
    val invalid = asHex && text.isNotBlank() && bytes == null
    val preview = remember(bytes) {
        bytes?.let { it.copyOf(minOf(it.size, PREVIEW_BYTES)).toHex() }.orEmpty()
    }
    val previewSuffix = if ((bytes?.size ?: 0) > PREVIEW_BYTES) " …" else ""

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("写入「${characteristic.name}」") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolFilterChip(
                        selected = asHex,
                        onClick = { asHex = true },
                        label = "十六进制",
                    )
                    ToolFilterChip(
                        selected = !asHex,
                        onClick = { asHex = false },
                        label = "文本",
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (asHex) "例如 AA 01 FF 或 0xAA 0x01" else "按 UTF-8 编码") },
                    minLines = 3,
                    isError = invalid,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                )
                Text(
                    text = when {
                        text.isBlank() -> "输入要发送的内容"
                        invalid -> "十六进制需要偶数个字符，可保留空格分隔"
                        else -> "将发送 ${bytes?.size ?: 0} 字节：$preview$previewSuffix"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (invalid) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                ToolFilterChip(
                    selected = withResponse,
                    onClick = { withResponse = !withResponse },
                    label = if (withResponse) "等待设备响应" else "无响应写入（更快）",
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { bytes?.let { onConfirm(it, withResponse) } },
                enabled = bytes != null && bytes.isNotEmpty(),
            ) {
                Text("发送")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
