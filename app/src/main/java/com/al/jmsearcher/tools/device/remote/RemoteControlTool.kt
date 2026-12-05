package com.al.jmsearcher.tools.device.remote

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.provider.Settings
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
import androidx.compose.material.icons.automirrored.outlined.ScreenShare
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.core.util.copyToClipboard
import com.al.jmsearcher.ui.components.QrCode
import com.al.jmsearcher.ui.components.ToolBody

/**
 * 远程控屏：把手机屏幕通过局域网 HTTP(MJPEG) 提供给浏览器，并用无障碍服务注入手势。
 *
 * 与 scrcpy 的定位不同：控制端不需要安装软件、不需要数据线，也不使用 adb；
 * 代价是画质/帧率较低（约 8–12 fps）、没有声音，且必须由用户在手机上每次确认录屏、
 * 手动开启无障碍服务。适合查看/点按、简单回合制或放置类操作，不适合动作游戏。
 */
object RemoteControlTool : Tool {

    override val metadata = ToolMetadata(
        id = "remote-control",
        name = "远程控屏",
        description = "用电脑或另一台手机的浏览器查看并操作这台手机",
        category = ToolCategory.DEVICE,
        icon = Icons.AutoMirrored.Outlined.ScreenShare,
        keywords = listOf(
            "remote", "control", "screen", "vnc", "scrcpy", "mirror", "cast",
            "远程", "控屏", "控制", "屏幕", "投屏", "同屏", "手机控制", "手游",
            "无障碍", "点击", "滑动",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val state by RemoteControlRepository.state.collectAsStateWithLifecycle()
        val viewers by RemoteControlRepository.viewers.collectAsStateWithLifecycle()
        val inputReady by RemoteControlRepository.inputReady.collectAsStateWithLifecycle()
        var accessibilityEnabled by remember {
            mutableStateOf(RemoteControlAccessibilityService.isEnabled(context))
        }
        var quality by remember { mutableStateOf(RemoteControlQuality.SMOOTH) }
        var pendingQuality by remember { mutableStateOf(RemoteControlQuality.SMOOTH) }

        // 离开页面再回来时，本地档位会被重置；用运行中会话的档位覆盖，避免显示错档。
        LaunchedEffect(state) {
            (state as? RemoteControlState.Running)?.quality?.let { quality = it }
        }

        // 从系统无障碍设置返回时刷新状态。
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner, context) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    accessibilityEnabled = RemoteControlAccessibilityService.isEnabled(context)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        // 共享期间保持当前页面常亮，减少因为自动锁屏导致画面变黑。
        val view = LocalView.current
        val active = state is RemoteControlState.Starting || state is RemoteControlState.Running
        DisposableEffect(view, active) {
            view.keepScreenOn = active
            onDispose { view.keepScreenOn = false }
        }

        val projectionManager = remember(context) {
            context.getSystemService(MediaProjectionManager::class.java)
        }
        val consentLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                RemoteControlService.start(context, result.resultCode, data, pendingQuality)
            } else {
                Toast.makeText(context, "需要允许录屏才能开始远程控屏", Toast.LENGTH_SHORT).show()
            }
        }
        val launchConsent: () -> Unit = {
            val manager = projectionManager
            if (manager == null) {
                Toast.makeText(context, "当前系统不支持录屏投影", Toast.LENGTH_SHORT).show()
            } else {
                runCatching { consentLauncher.launch(manager.createScreenCaptureIntent()) }
                    .onFailure {
                        Toast.makeText(context, "无法打开录屏授权：${it.message}", Toast.LENGTH_SHORT).show()
                    }
            }
        }
        val notificationLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) {
            // 通知权限只影响通知栏是否可见；无论是否授权都继续录屏授权流程。
            launchConsent()
        }

        val requestStart: (RemoteControlQuality) -> Unit = { selectedQuality ->
            pendingQuality = selectedQuality
            if (!accessibilityEnabled) {
                Toast.makeText(
                    context,
                    "未开启无障碍服务：本次只能查看屏幕，不能点击或滑动",
                    Toast.LENGTH_LONG,
                ).show()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                launchConsent()
            }
        }

        ToolBody(modifier) {
            IntroCard()
            PermissionCard(
                accessibilityEnabled = accessibilityEnabled,
                inputReady = inputReady,
                running = active,
                onOpenSettings = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }.onFailure {
                        Toast.makeText(context, "无法打开无障碍设置", Toast.LENGTH_SHORT).show()
                    }
                },
            )
            ControlCard(
                state = state,
                viewers = viewers,
                accessibilityEnabled = accessibilityEnabled,
                quality = quality,
                onQualityChange = { quality = it },
                onStart = { requestStart(quality) },
                onStop = { RemoteControlService.stop(context) },
            )
            NotesCard()
        }
    }
}

@Composable
private fun IntroCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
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
                    imageVector = Icons.AutoMirrored.Outlined.ScreenShare,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "把手机画面交给浏览器",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = "开启后手机本地会运行一个带随机链接的 HTTP 服务，电脑或另一台手机用浏览器" +
                    "打开链接（或扫码）即可看到实时画面，并通过点击、滑动、长按和返回/主页/多任务" +
                    "按钮操作这台手机。控制端不需要安装任何客户端。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "仅用于你拥有或获授权的设备。共享期间通知栏会常驻显示，随时可以停止；" +
                    "请勿在公共网络或不可信设备上使用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun PermissionCard(
    accessibilityEnabled: Boolean,
    inputReady: Boolean,
    running: Boolean,
    onOpenSettings: () -> Unit,
) {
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccessibilityNew,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = if (accessibilityEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "无障碍手势注入",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = when {
                            !accessibilityEnabled -> "未开启：只能查看画面，不能远程操作"
                            !inputReady -> "已开启，服务连接中…"
                            else -> "已开启：可以点击、滑动和返回/主页"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (accessibilityEnabled) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
                if (accessibilityEnabled) {
                    OutlinedButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("设置")
                    }
                } else {
                    Button(onClick = onOpenSettings) {
                        Text("去开启")
                    }
                }
            }
            Text(
                text = "需要在本应用的无障碍设置里手动开启「ToolBox 远程控屏」。它只在共享会话期间" +
                    "执行手势，不读取屏幕文字。Android 13+ 从浏览器/聊天软件侧载安装的应用可能还需要" +
                    "在「应用信息」里允许受限设置。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (running && !accessibilityEnabled) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = "当前为仅查看模式；开启无障碍后无需重新开始共享即可操作。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlCard(
    state: RemoteControlState,
    viewers: Int,
    accessibilityEnabled: Boolean,
    quality: RemoteControlQuality,
    onQualityChange: (RemoteControlQuality) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    val running = state is RemoteControlState.Running || state is RemoteControlState.Starting
    val busy = state is RemoteControlState.Starting || state is RemoteControlState.Stopping
    var urlIndex by remember(state) { mutableIntStateOf(0) }
    val dotColor = when (state) {
        is RemoteControlState.Running -> MaterialTheme.colorScheme.primary
        is RemoteControlState.Starting, is RemoteControlState.Stopping -> MaterialTheme.colorScheme.tertiary
        is RemoteControlState.Error -> MaterialTheme.colorScheme.error
        RemoteControlState.Idle -> MaterialTheme.colorScheme.outline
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
                        text = stateTitle(state),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stateDetail(state, viewers),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state is RemoteControlState.Error) {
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

            if (state is RemoteControlState.Idle || state is RemoteControlState.Error) {
                Text(
                    text = "画面质量",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RemoteControlQuality.entries.forEach { option ->
                        FilterChip(
                            selected = option == quality,
                            onClick = { onQualityChange(option) },
                            label = { Text(option.label) },
                        )
                    }
                }
                Text(
                    text = qualityHint(quality),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state is RemoteControlState.Running) {
                Text(
                    text = "控制页地址",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.urls.isEmpty()) {
                    Text(
                        text = "没有检测到局域网 IPv4 或 Tailscale 地址。请先连接 Wi-Fi/热点，" +
                            "或开启 Tailscale 后停止并重新开始。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    if (state.urls.size > 1) {
                        Text(
                            text = "检测到多个地址，请选择控制端能访问的那个：",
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
                            text = "电脑/另一台手机用 Chrome 或 Edge 扫码打开；不需要安装客户端。",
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
                                onClick = { copyToClipboard(context, selectedUrl, "远程控屏") },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "复制控制页链接",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (accessibilityEnabled) {
                            Icons.Outlined.AccessibilityNew
                        } else {
                            Icons.Outlined.Visibility
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (accessibilityEnabled) {
                            "可远程操作；未开启无障碍的服务只能查看"
                        } else {
                            "仅查看模式：开启无障碍后即可远程操作"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (running) {
                    OutlinedButton(onClick = onStop, enabled = !busy) {
                        Icon(
                            imageVector = Icons.Outlined.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (busy) "正在停止…" else "停止共享")
                    }
                } else {
                    Button(onClick = onStart, enabled = !busy && state !is RemoteControlState.Running) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (state is RemoteControlState.Error) "重新开始" else "开始共享屏幕")
                    }
                }
            }

            if (state is RemoteControlState.Running) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    StatItem("控制端", if (viewers > 0) "$viewers 台" else "等待连接")
                    StatItem("端口", state.port.toString())
                    StatItem("画质", state.quality.label)
                }
                Text(
                    text = "停止共享会立即关闭控制页和画面流；从最近任务划掉本应用也会停止。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "点击开始后，系统会弹出录屏授权。授权只对本次会话有效，停止后需要重新确认。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
private fun NotesCard() {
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
                    text = "使用说明与限制",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            NoteLine("控制端与手机必须处于同一 Wi-Fi/热点，或都接入 Tailscale 等虚拟局域网；只接受 10/8、172.16/12、192.168/16、100.64/10 网段的客户端，公网 IPv4 会被拒绝。")
            NoteLine("需要保持手机解锁；锁屏、FLAG_SECURE 页面（部分银行/支付/版权应用）会显示黑屏。屏幕旋转后画面会自动调整尺寸，可能有短暂停顿。")
            NoteLine("画面是 JPEG/MJPEG，默认「流畅」档为 960 长边、约 10 fps；开始前可切换标准/清晰。没有声音，只支持单指点击/滑动/长按和系统返回/主页/多任务，不适合动作、射击、MOBA 或音游。")
            NoteLine("HTTP 明文传输，同网段设备可能看到画面内容；请只在可信网络使用，异地建议先装 Tailscale。控制链接含随机令牌，停止共享后立即失效。")
            NoteLine("无障碍服务只在本工具会话期间注入手势，不读取窗口内容、不记录文字；你可以随时在系统设置中关闭它。")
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
                    text = "只允许控制你拥有或明确获授权的设备；不要用它操作他人的手机或游戏账号。",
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

private fun stateTitle(state: RemoteControlState): String = when (state) {
    RemoteControlState.Idle -> "未开始共享"
    RemoteControlState.Starting -> "正在启动共享"
    is RemoteControlState.Running -> "正在共享屏幕"
    RemoteControlState.Stopping -> "正在停止共享"
    is RemoteControlState.Error -> "启动或运行失败"
}

private fun stateDetail(state: RemoteControlState, viewers: Int): String = when (state) {
    RemoteControlState.Idle -> "开启后生成二维码，用浏览器即可查看和操作"
    RemoteControlState.Starting -> "正在申请录屏权限并启动画面采集"
    is RemoteControlState.Running -> if (viewers > 0) {
        "已连接 $viewers 台控制端，保持手机解锁"
    } else {
        "等待控制端打开链接，保持手机解锁"
    }
    RemoteControlState.Stopping -> "正在关闭画面流与控制页"
    is RemoteControlState.Error -> "请查看下方错误信息后重试"
}

private fun qualityHint(quality: RemoteControlQuality): String = when (quality) {
    RemoteControlQuality.SMOOTH -> "960 长边 · 编码最轻、延迟最低，文字会略糊"
    RemoteControlQuality.BALANCED -> "1280 长边 · 清晰度与流畅度折中，适合稳定的 Wi-Fi"
    RemoteControlQuality.SHARP -> "1600 长边 · 文字最清晰，也最吃手机性能与带宽"
}

/** 多地址选择时只显示 host:port，避免标签过长。 */
private fun shortUrlLabel(url: String): String =
    url.substringAfter("://", url).substringBefore('/')