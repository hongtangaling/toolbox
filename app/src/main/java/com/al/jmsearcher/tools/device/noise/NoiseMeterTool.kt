package com.al.jmsearcher.tools.device.noise

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 噪音分贝计：麦克风实时采样，显示当前、峰值、最大值与简易波形，可切换 A 加权近似。
 *
 * 音频只在本机内存里计算，不录音、不保存、不联网；离开页面或退到后台会自动停止。
 */
object NoiseMeterTool : Tool {

    override val metadata = ToolMetadata(
        id = "noise-meter",
        name = "噪音分贝计",
        description = "麦克风实时采样，显示当前/峰值/最大值 dB、波形与 A 加权",
        category = ToolCategory.DEVICE,
        icon = Icons.Outlined.GraphicEq,
        keywords = listOf(
            "noise", "decibel", "db", "spl", "sound", "microphone", "audio",
            "volume", "a-weighting", "waveform",
            "噪音", "噪声", "分贝", "声压", "麦克风", "录音", "音量", "波形", "A加权",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val viewModel: NoiseMeterViewModel = viewModel()
        val reading by viewModel.reading.collectAsStateWithLifecycle()
        val error by viewModel.error.collectAsStateWithLifecycle()
        val running = viewModel.running

        var pendingStart by remember { mutableStateOf(false) }
        var permissionDenied by rememberSaveable { mutableStateOf(false) }

        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            permissionDenied = !granted
            if (granted && pendingStart) viewModel.start()
            pendingStart = false
        }

        fun hasMicrophonePermission(): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        fun onStartClicked() {
            if (hasMicrophonePermission()) {
                viewModel.start()
            } else {
                pendingStart = true
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> viewModel.stop()
                    Lifecycle.Event.ON_RESUME -> {
                        if (hasMicrophonePermission()) permissionDenied = false
                    }

                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                viewModel.stop()
            }
        }

        // 测量时保持屏幕常亮，方便边看边测。
        DisposableEffect(running) {
            val activity = context.findActivity()
            if (running) {
                activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onDispose {
                if (running) {
                    activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }

        ToolBody(modifier) {
            IntroCard()

            MeterCard(
                running = running,
                reading = reading,
                aWeighted = viewModel.aWeighted,
                calibrationDb = viewModel.calibrationDb,
                onToggleWeighting = viewModel::selectAWeighted,
                onCalibrationChange = viewModel::setCalibration,
                onResetMax = viewModel::resetMax,
                onStart = ::onStartClicked,
                onStop = viewModel::stop,
            )

            if (permissionDenied) {
                PermissionCard(onOpenSettings = { openAppSettings(context) })
            }

            error?.let { message ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = message,
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            NotesCard()
        }
    }
}

@Composable
private fun IntroCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "用麦克风实时估算环境噪音",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "测量时让麦克风朝向声源，避免用手或保护壳遮挡。手机麦克风未经校准，" +
                    "读数适合比较噪音大小和变化趋势，不能替代专业声级计。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MeterCard(
    running: Boolean,
    reading: NoiseReading?,
    aWeighted: Boolean,
    calibrationDb: Float,
    onToggleWeighting: (Boolean) -> Unit,
    onCalibrationChange: (Float) -> Unit,
    onResetMax: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.GraphicEq,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "实时声级",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            StatusBadge(running = running, hasReading = reading != null)
        }

        Text(
            text = "当前",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = reading?.let { formatDb(it.levelDb) } ?: "--",
                style = MaterialTheme.typography.displaySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (aWeighted) "dB(A)" else "dB",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        LevelBar(reading?.levelDb)

        Waveform(waveform = reading?.waveform)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatColumn(
                label = "峰值",
                valueDb = reading?.peakDb,
                modifier = Modifier.weight(1f),
            )
            StatColumn(
                label = "最大值",
                valueDb = reading?.maxDb,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onResetMax,
                enabled = reading != null,
                modifier = Modifier.align(Alignment.CenterVertically),
            ) {
                Text("重置")
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(verticalAlignment = Alignment.CenterVertically) {
            ToolFilterChip(
                selected = aWeighted,
                onClick = { onToggleWeighting(!aWeighted) },
                label = "A 加权近似",
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "校准 ${calibrationDb.roundToInt()} dB",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = calibrationDb,
            onValueChange = onCalibrationChange,
            valueRange = CALIBRATION_MIN_DB..CALIBRATION_MAX_DB,
            steps = (CALIBRATION_MAX_DB - CALIBRATION_MIN_DB).toInt() - 1,
        )
        Text(
            text = "校准偏移把 dBFS 换算成近似声压级；不同手机麦克风灵敏度差异很大，" +
                "未校准前绝对值只能作相对参考。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Button(
            onClick = if (running) onStop else onStart,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = if (running) Icons.Outlined.StopCircle else Icons.Outlined.Mic,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(if (running) "停止测量" else "开始测量")
        }
    }
}

@Composable
private fun StatusBadge(running: Boolean, hasReading: Boolean) {
    val color = when {
        running -> MaterialTheme.colorScheme.primary
        hasReading -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.12f),
    ) {
        Text(
            text = when {
                running -> "采样中"
                hasReading -> "已停止"
                else -> "未开始"
            },
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}

@Composable
private fun LevelBar(levelDb: Double?) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val barColor = when {
        levelDb == null -> MaterialTheme.colorScheme.outline
        levelDb >= 85.0 -> MaterialTheme.colorScheme.error
        levelDb >= 70.0 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(12.dp),
    ) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(color = trackColor, cornerRadius = radius)
        val fraction = levelDb
            ?.let { ((it - LEVEL_MIN_DB) / (LEVEL_MAX_DB - LEVEL_MIN_DB)).toFloat() }
            ?.coerceIn(0f, 1f)
            ?: 0f
        if (fraction > 0f) {
            drawRoundRect(
                color = barColor,
                size = Size(size.width * fraction, size.height),
                cornerRadius = radius,
            )
        }
    }
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "${LEVEL_MIN_DB.toInt()} dB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "${LEVEL_MAX_DB.toInt()} dB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Waveform(waveform: FloatArray?) {
    val lineColor = MaterialTheme.colorScheme.primary
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "波形",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "自动缩放",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp),
            ) {
                val middle = size.height / 2f
                drawLine(
                    color = axisColor,
                    start = Offset(0f, middle),
                    end = Offset(size.width, middle),
                    strokeWidth = 1.dp.toPx(),
                )
                if (waveform == null || waveform.size < 2) return@Canvas

                var peak = 0.001f
                for (value in waveform) peak = max(peak, abs(value))
                val amplitude = size.height * 0.44f
                val stepX = size.width / (waveform.size - 1)
                val path = Path()
                waveform.forEachIndexed { index, value ->
                    val x = index * stepX
                    val y = middle - (value / peak).coerceIn(-1f, 1f) * amplitude
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
        }
    }
}

@Composable
private fun StatColumn(label: String, valueDb: Double?, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = valueDb?.let { "${formatDb(it)} dB" } ?: "--",
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun PermissionCard(onOpenSettings: () -> Unit) {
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
                text = "需要麦克风权限",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "分贝计需要读取麦克风音频才能计算声级。音频只在本机内存中处理，" +
                    "不会保存或上传。若之前拒绝过权限，请在系统设置里手动开启。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onOpenSettings) {
                Text("打开系统设置")
            }
        }
    }
}

@Composable
private fun NotesCard() {
    CardSurface {
        Text(
            text = "说明",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "• 当前值是一块音频（约 93 ms）的 RMS 声级；峰值是块内最大瞬时幅度；" +
                "最大值是本次测量开始或重置以来的最高 RMS 声级。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• A 加权近似按 IEC 61672 的 A 曲线在频域降低低频、略微抬高 2–4 kHz，" +
                "更接近人耳对响度的感受；切换时会重置最大值。峰值不受 A 加权影响。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 手机麦克风的频响和自动增益都未校准，绝对读数误差可能很大；" +
                "专业测量请使用经过校准的声级计。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 音频仅在内存中处理，不录音、不保存、不上传；停止测量或离开页面即释放麦克风。" +
                "请勿在他人不知情的情况下录音。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CardSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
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

private const val LEVEL_MIN_DB = 20.0
private const val LEVEL_MAX_DB = 120.0

private fun formatDb(value: Double): String =
    String.format(Locale.ROOT, "%.1f", value)

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}