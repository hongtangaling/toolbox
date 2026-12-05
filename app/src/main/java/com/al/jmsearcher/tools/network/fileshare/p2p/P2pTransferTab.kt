package com.al.jmsearcher.tools.network.fileshare.p2p

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.core.util.readClipboardText
import com.al.jmsearcher.tools.network.fileshare.FileSelectionCard
import com.al.jmsearcher.tools.network.fileshare.LanFileShareRepository
import com.al.jmsearcher.tools.network.fileshare.addPickedFiles
import com.al.jmsearcher.tools.network.fileshare.formatFileSize
import com.al.jmsearcher.tools.network.fileshare.requestNotificationPermission
import com.al.jmsearcher.ui.components.QrCode
import com.al.jmsearcher.ui.components.QrScannerDialog
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

private enum class ScanTarget {
    OFFER,
    ANSWER,
}

/**
 * 文件分享工具的第三个标签页：基于 WebRTC DataChannel 的点对点跨网传输。
 *
 * 发送方生成邀请码，接收方粘贴后生成应答码，发送方再粘贴回来完成配对；
 * 面对面时也可以直接扫码。双方各持有本应用，文件不经过任何中转服务器。
 */
@Composable
internal fun P2pTransferTab() {
    val context = LocalContext.current
    val state by P2pTransferRepository.state.collectAsStateWithLifecycle()
    val activeRole by P2pTransferRepository.role.collectAsStateWithLifecycle()
    val files by LanFileShareRepository.files.collectAsStateWithLifecycle()

    val preferences = remember(context) {
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }
    var selectedRole by rememberSaveable {
        mutableStateOf(
            preferences.getString(KEY_LAST_ROLE, null)
                ?.let { name -> runCatching { P2pRole.valueOf(name) }.getOrNull() },
        )
    }
    var activeScan by remember { mutableStateOf<ScanTarget?>(null) }
    var pendingScan by remember { mutableStateOf<ScanTarget?>(null) }

    fun selectRole(role: P2pRole?) {
        selectedRole = role
        preferences.edit().apply {
            if (role == null) {
                remove(KEY_LAST_ROLE)
            } else {
                putString(KEY_LAST_ROLE, role.name)
            }
        }.apply()
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // 通知权限只影响通知栏可见性，是否授权都继续连接。
    }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> addPickedFiles(context, uris) }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val target = pendingScan
        pendingScan = null
        if (granted && target != null) {
            activeScan = target
        } else if (!granted) {
            Toast.makeText(context, "需要相机权限才能扫码；也可以从剪贴板粘贴配对码", Toast.LENGTH_SHORT)
                .show()
        }
    }

    fun handleSignal(target: ScanTarget, raw: String) {
        val text = raw.trim()
        val signal = P2pSignaling.decodeOrNull(text)
        val expected = if (target == ScanTarget.OFFER) {
            P2pSignalKind.OFFER
        } else {
            P2pSignalKind.ANSWER
        }
        if (signal == null) {
            Toast.makeText(context, "不是有效的 P2P 配对码", Toast.LENGTH_SHORT).show()
            return
        }
        if (signal.kind != expected) {
            val message = if (expected == P2pSignalKind.OFFER) {
                "这是应答码，请粘贴对方的邀请码"
            } else {
                "这是邀请码，请粘贴对方的应答码"
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            return
        }
        requestNotificationPermission(context, notificationLauncher)
        if (expected == P2pSignalKind.OFFER) {
            P2pTransferRepository.acceptOffer(context, text)
        } else {
            P2pTransferRepository.acceptAnswer(text)
        }
    }

    fun startScan(target: ScanTarget) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            activeScan = target
        } else {
            pendingScan = target
            cameraLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun pasteSignal(target: ScanTarget) {
        val text = readClipboardText(context)
        if (text.isNullOrBlank()) {
            Toast.makeText(context, "剪贴板里没有配对码", Toast.LENGTH_SHORT).show()
            return
        }
        handleSignal(target, text)
    }

    val displayRole = activeRole ?: selectedRole

    P2pIntroCard()

    if (displayRole == null) {
        RoleChooserCard(
            onSender = { selectRole(P2pRole.SENDER) },
            onReceiver = { selectRole(P2pRole.RECEIVER) },
        )
    } else {
        when (displayRole) {
            P2pRole.SENDER -> {
                FileSelectionCard(
                    files = files,
                    enabled = !state.busy,
                    onAdd = { picker.launch(arrayOf("*/*")) },
                    onRemove = LanFileShareRepository::removeFile,
                    onClear = LanFileShareRepository::clearFiles,
                    footnote = "文件只会通过加密的点对点通道发给你配对的设备。",
                )
                P2pActionCard(
                    role = P2pRole.SENDER,
                    state = state,
                    fileCount = files.size,
                    onStart = {
                        if (files.isEmpty()) {
                            Toast.makeText(context, "请先添加要发送的文件", Toast.LENGTH_SHORT).show()
                        } else {
                            P2pTransferRepository.createOffer(context, files)
                        }
                    },
                    onScan = { startScan(it) },
                    onPaste = { pasteSignal(it) },
                    onStop = { P2pTransferRepository.stop() },
                )
            }
            P2pRole.RECEIVER -> {
                P2pActionCard(
                    role = P2pRole.RECEIVER,
                    state = state,
                    fileCount = 0,
                    onStart = { startScan(ScanTarget.OFFER) },
                    onScan = { startScan(it) },
                    onPaste = { pasteSignal(it) },
                    onStop = { P2pTransferRepository.stop() },
                )
            }
        }

        if (!state.busy) {
            TextButton(onClick = {
                P2pTransferRepository.stop()
                selectRole(null)
            }) {
                Icon(
                    imageVector = Icons.Outlined.SwapHoriz,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("切换发送/接收角色")
            }
        }
    }

    P2pNotesCard()

    activeScan?.let { target ->
        QrScannerDialog(
            title = if (target == ScanTarget.OFFER) "扫描发送方邀请码" else "扫描接收方应答码",
            onDismiss = { activeScan = null },
            onScanned = { raw ->
                activeScan = null
                handleSignal(target, raw)
            },
        )
    }
}

@Composable
private fun P2pIntroCard() {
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
                text = "点对点跨网传输",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "不依赖公网 IP 或端口映射：双方通过微信/QQ 互发配对码（面对面也可扫码），" +
                    "文件通过 WebRTC 加密通道直传，不经过中转服务器。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "公共 STUN 只用于发现 NAT 后的地址，不传输文件；" +
                    "对称 NAT 或严格防火墙可能让打洞失败。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RoleChooserCard(onSender: () -> Unit, onReceiver: () -> Unit) {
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
            Text(
                text = "选择本次传输的角色",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onSender,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("发送文件")
                }
                OutlinedButton(
                    onClick = onReceiver,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("接收文件")
                }
            }
            Text(
                text = "异地：通过微信/QQ 互发配对码，粘贴即可连接，不用扫码。" +
                    "面对面：也可以直接扫码。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun P2pActionCard(
    role: P2pRole,
    state: P2pState,
    fileCount: Int,
    onStart: () -> Unit,
    onScan: (ScanTarget) -> Unit,
    onPaste: (ScanTarget) -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    val dotColor = when (state) {
        is P2pState.Completed -> MaterialTheme.colorScheme.primary
        P2pState.CreatingOffer,
        P2pState.AcceptingOffer,
        P2pState.Connecting,
        P2pState.Connected,
        is P2pState.Transferring,
        -> MaterialTheme.colorScheme.tertiary
        is P2pState.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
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
                        text = p2pStateTitle(state, role),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = p2pStateDetail(state, role),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when (state) {
                P2pState.Idle -> {
                    if (role == P2pRole.SENDER) {
                        Button(onClick = onStart, enabled = fileCount > 0) {
                            Icon(
                                Icons.Outlined.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("生成邀请码")
                        }
                        Text(
                            text = if (fileCount > 0) {
                                "异地：把邀请码发到微信/QQ 给对方；对方粘贴后会发回应答码。" +
                                    "面对面：也可以直接让对方扫码。"
                            } else {
                                "请先在上方添加要发送的文件。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Button(onClick = { onPaste(ScanTarget.OFFER) }) {
                            Icon(
                                Icons.Outlined.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("粘贴邀请码")
                        }
                        OutlinedButton(onClick = onStart) {
                            Icon(
                                Icons.Outlined.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("面对面扫码")
                        }
                        Text(
                            text = "异地时让对方把邀请码发到聊天工具，复制整条消息后点「粘贴邀请码」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                P2pState.CreatingOffer -> LoadingLine("正在通过 STUN 收集网络候选地址…")

                P2pState.AcceptingOffer -> LoadingLine("正在解析邀请码并生成应答…")

                is P2pState.OfferReady -> {
                    SignalBlock(
                        title = "邀请二维码",
                        payload = state.payload,
                        hint = "把邀请码发到微信/QQ 给对方；对方生成应答码后发回给你。面对面时也可以让对方直接扫描上方二维码。",
                        copyLabel = "复制邀请码",
                        onCopy = { copyToClipboard(context, state.payload, "P2P 邀请码") },
                    )
                    Button(
                        onClick = {
                            shareMessage(
                                context = context,
                                text = inviteMessage(state.payload),
                                title = "发送邀请码",
                            )
                        },
                    ) {
                        Icon(
                            Icons.Outlined.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("分享邀请码到聊天工具")
                    }
                    Text(
                        text = "异地步骤：1. 分享邀请码  2. 对方粘贴并生成应答码发回  " +
                            "3. 点下方「粘贴应答码」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = { onPaste(ScanTarget.ANSWER) }) {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("粘贴对方发回的应答码")
                    }
                    TextButton(onClick = { onScan(ScanTarget.ANSWER) }) {
                        Icon(
                            Icons.Outlined.QrCodeScanner,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("面对面扫码")
                    }
                    StopButton(text = "取消本次配对", onStop = onStop)
                }

                is P2pState.AnswerReady -> {
                    SignalBlock(
                        title = "应答二维码",
                        payload = state.payload,
                        hint = "把应答码发回给发送方，对方粘贴后就会建立连接；面对面时也可以让对方直接扫码。",
                        copyLabel = "复制应答码",
                        onCopy = { copyToClipboard(context, state.payload, "P2P 应答码") },
                    )
                    Button(
                        onClick = {
                            shareMessage(
                                context = context,
                                text = answerMessage(state.payload),
                                title = "发送应答码",
                            )
                        },
                    ) {
                        Icon(
                            Icons.Outlined.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("分享应答码到聊天工具")
                    }
                    StopButton(text = "取消本次配对", onStop = onStop)
                }

                P2pState.Connecting -> LoadingLine("正在打洞并建立加密通道…")

                P2pState.Connected -> LoadingLine("连接已建立，正在准备传输…")

                is P2pState.Transferring -> {
                    TransferProgress(state)
                    TextButton(onClick = onStop) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("取消传输")
                    }
                }

                is P2pState.Completed -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (role == P2pRole.SENDER) {
                                "已发送 ${state.sentCount} 个文件"
                            } else {
                                "已接收 ${state.receivedFiles.size} 个文件"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (role == P2pRole.RECEIVER && state.receivedFiles.isNotEmpty()) {
                        Text(
                            text = "保存位置：",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        state.receivedFiles.take(8).forEach { path ->
                            Text(
                                text = "• $path",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (state.receivedFiles.size > 8) {
                            Text(
                                text = "…以及另外 ${state.receivedFiles.size - 8} 个文件",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Button(onClick = onStop) { Text("完成") }
                }

                is P2pState.Error -> {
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
                                Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(text = state.message, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Button(onClick = onStop) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (role == P2pRole.SENDER) "重新生成邀请码" else "重新扫码")
                    }
                }
            }

            if (state !is P2pState.Idle && state !is P2pState.Completed && state !is P2pState.Error) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "连接使用公共 STUN 发现地址，文件通过 DTLS 加密的 DataChannel 直传；" +
                        "本工具不提供 TURN 中转，打洞失败时只能换网络重试。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SignalBlock(
    title: String,
    payload: String,
    hint: String,
    copyLabel: String,
    onCopy: () -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
    ) {
        QrCode(
            content = payload,
            dimension = 240.dp,
            errorCorrection = ErrorCorrectionLevel.L,
            errorText = "配对码过长，无法生成二维码；请复制配对码发给对方",
        )
    }
    Text(
        text = hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "二维码内容 ${payload.length} 字符",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onCopy) {
            Icon(
                Icons.Outlined.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(copyLabel)
        }
    }
}

@Composable
private fun TransferProgress(state: P2pState.Transferring) {
    val fraction = if (state.totalBytes > 0) {
        (state.doneBytes.toFloat() / state.totalBytes).coerceIn(0f, 1f)
    } else {
        null
    }
    if (fraction != null) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    Text(
        text = "${state.fileName}（${state.fileIndex + 1}/${state.fileCount}）",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        text = if (state.totalBytes > 0) {
            "${formatFileSize(state.doneBytes)} / ${formatFileSize(state.totalBytes)}"
        } else {
            "已传输 ${formatFileSize(state.doneBytes)}"
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LoadingLine(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(text = text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StopButton(text: String, onStop: () -> Unit) {
    TextButton(onClick = onStop) {
        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text)
    }
}

@Composable
private fun P2pNotesCard() {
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
                    Icons.Outlined.Info,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "P2P 说明与限制",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            NoteLine("异地：发送方分享邀请码 → 接收方粘贴并生成应答码 → 发回给发送方粘贴即可；面对面也可以直接扫码。")
            NoteLine("文件通过 WebRTC DataChannel 直传并加密，不经过中转服务器；手机端安装本应用，电脑端可用 Chrome/Edge 打开配套的 ToolBoxP2P.html，无需安装。")
            NoteLine("公共 STUN 只帮助发现 NAT 后的地址。对称 NAT、UDP 被封或严格防火墙可能导致打洞失败，此时本工具没有 TURN 兜底。")
            NoteLine("模拟器、虚拟机（10.0.2.x 等 NAT）以及部分 5G 移动网络通常是对称 NAT，无法打洞；建议先用两台真机在同一个 Wi-Fi 下验证。")
            NoteLine("接收文件保存在「下载/ToolBox P2P」；Android 9 及以下未授权存储时会退回应用私有目录。")
            NoteLine("配对码等同于本次连接凭证，请只发给可信设备；完成后及时关闭会话。")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Outlined.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "传输期间由前台服务维持；从通知栏或界面都可以立即停止。",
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

private fun p2pStateTitle(state: P2pState, role: P2pRole): String = when (state) {
    P2pState.Idle -> if (role == P2pRole.SENDER) "等待生成邀请码" else "等待接收邀请码"
    P2pState.CreatingOffer -> "正在生成邀请码"
    is P2pState.OfferReady -> "邀请码已生成"
    P2pState.AcceptingOffer -> "正在生成应答码"
    is P2pState.AnswerReady -> "应答码已生成"
    P2pState.Connecting -> "正在建立连接"
    P2pState.Connected -> "已连接"
    is P2pState.Transferring -> if (state.sending) "正在发送文件" else "正在接收文件"
    is P2pState.Completed -> "传输完成"
    is P2pState.Error -> "传输失败"
}

private fun p2pStateDetail(state: P2pState, role: P2pRole): String = when (state) {
    P2pState.Idle -> if (role == P2pRole.SENDER) {
        "添加文件后生成邀请码，发给对方"
    } else {
        "粘贴对方发来的邀请码，或当面扫码"
    }
    P2pState.CreatingOffer -> "正在收集本机的网络候选地址"
    is P2pState.OfferReady -> "把邀请码发给对方，收到应答码后粘贴回来"
    P2pState.AcceptingOffer -> "正在解析对方的邀请信息"
    is P2pState.AnswerReady -> "把应答码发回给发送方"
    P2pState.Connecting -> "正在尝试 NAT 打洞，建立端到端加密通道"
    P2pState.Connected -> "数据通道已建立，准备传输"
    is P2pState.Transferring -> "文件分块传输中，请保持应用在前台或通知栏服务运行"
    is P2pState.Completed -> "会话可以关闭了"
    is P2pState.Error -> "请查看错误信息，必要时切换网络后重试"
}

private fun shareMessage(context: Context, text: String, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, title))
    }.onFailure {
        Toast.makeText(context, "没有可用的分享应用，请手动复制配对码", Toast.LENGTH_SHORT).show()
    }
}

private fun inviteMessage(payload: String): String =
    "【ToolBox 文件传输】请复制整条消息，打开 ToolBox → 文件分享 → P2P 直连，" +
        "选择「接收文件」后点「粘贴邀请码」；然后把生成的应答码发回给我。\n\n$payload"

private fun answerMessage(payload: String): String =
    "【ToolBox 文件传输】请复制整条消息，回到 P2P 直连的发送方页面，点「粘贴对方发回的应答码」。\n\n$payload"

private const val PREFERENCES_NAME = "p2p_transfer"
private const val KEY_LAST_ROLE = "last_role"