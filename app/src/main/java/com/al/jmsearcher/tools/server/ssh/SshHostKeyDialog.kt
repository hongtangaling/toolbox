package com.al.jmsearcher.tools.server.ssh

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 首次连接或主机指纹变化时的确认对话框，供 SSH 终端与 SFTP 文件管理共用。
 *
 * 指纹变化时必须勾选确认才能继续，避免用户习惯性点「确定」绕过中间人告警。
 */
@Composable
internal fun SshHostKeyConfirmDialog(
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