package com.al.jmsearcher.tools.device.sensors

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 传感器仪表盘：读取加速度计、陀螺仪、磁力计、光线、距离、气压、湿度、温度与旋转矢量。
 *
 * 水平仪用加速度计并在用户校准后显示相对倾斜；指南针用旋转矢量计算磁北方向。
 * 全部数据来自系统传感器，不需要任何权限，也不联网。
 */
object SensorDashboardTool : Tool {

    override val metadata = ToolMetadata(
        id = "sensor-dashboard",
        name = "传感器仪表盘",
        description = "水平仪、指南针，以及光线、气压、温度等传感器实时读数",
        category = ToolCategory.DEVICE,
        icon = Icons.Outlined.Sensors,
        keywords = listOf(
            "sensor", "accelerometer", "gyroscope", "compass", "level",
            "light", "pressure", "barometer", "humidity", "temperature",
            "传感器", "加速度", "陀螺仪", "指南针", "水平仪", "罗盘",
            "光线", "气压", "湿度", "温度", "距离",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val sensorManager = remember(context) {
            context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }

        var accel by remember { mutableStateOf<VectorValue?>(null) }
        var gyro by remember { mutableStateOf<VectorValue?>(null) }
        var magnetic by remember { mutableStateOf<VectorValue?>(null) }
        var lightLux by remember { mutableStateOf<Float?>(null) }
        var proximityCm by remember { mutableStateOf<Float?>(null) }
        var pressureHpa by remember { mutableStateOf<Float?>(null) }
        var humidityPercent by remember { mutableStateOf<Float?>(null) }
        var temperatureC by remember { mutableStateOf<Float?>(null) }
        var azimuthDegrees by remember { mutableStateOf<Float?>(null) }

        var calibrationX by rememberSaveable { mutableFloatStateOf(0f) }
        var calibrationY by rememberSaveable { mutableFloatStateOf(0f) }
        var calibrated by rememberSaveable { mutableStateOf(false) }

        fun hasSensor(type: Int): Boolean = sensorManager?.getDefaultSensor(type) != null

        val hasAccelerometer = hasSensor(Sensor.TYPE_ACCELEROMETER)
        val hasGyroscope = hasSensor(Sensor.TYPE_GYROSCOPE)
        val hasMagnetometer = hasSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val hasLight = hasSensor(Sensor.TYPE_LIGHT)
        val hasProximity = hasSensor(Sensor.TYPE_PROXIMITY)
        val hasPressure = hasSensor(Sensor.TYPE_PRESSURE)
        val hasHumidity = hasSensor(Sensor.TYPE_RELATIVE_HUMIDITY)
        val hasTemperature = hasSensor(Sensor.TYPE_AMBIENT_TEMPERATURE)
        val hasRotationVector = hasSensor(Sensor.TYPE_ROTATION_VECTOR)

        DisposableEffect(sensorManager) {
            if (sensorManager == null) {
                onDispose { }
            } else {
                val rotationMatrix = FloatArray(9)
                val orientation = FloatArray(3)
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        val values = event.values
                        when (event.sensor.type) {
                            Sensor.TYPE_ACCELEROMETER -> accel =
                                VectorValue(values[0], values[1], values[2])

                            Sensor.TYPE_GYROSCOPE -> gyro = VectorValue(
                                Math.toDegrees(values[0].toDouble()).toFloat(),
                                Math.toDegrees(values[1].toDouble()).toFloat(),
                                Math.toDegrees(values[2].toDouble()).toFloat(),
                            )

                            Sensor.TYPE_MAGNETIC_FIELD -> magnetic =
                                VectorValue(values[0], values[1], values[2])

                            Sensor.TYPE_LIGHT -> lightLux = values[0]
                            Sensor.TYPE_PROXIMITY -> proximityCm = values[0]
                            Sensor.TYPE_PRESSURE -> pressureHpa = values[0]
                            Sensor.TYPE_RELATIVE_HUMIDITY -> humidityPercent = values[0]
                            Sensor.TYPE_AMBIENT_TEMPERATURE -> temperatureC = values[0]

                            Sensor.TYPE_ROTATION_VECTOR -> {
                                SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
                                SensorManager.getOrientation(rotationMatrix, orientation)
                                val degrees = Math.toDegrees(orientation[0].toDouble()).toFloat()
                                azimuthDegrees = (degrees % 360f + 360f) % 360f
                            }
                        }
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }

                val registrations = listOf(
                    Sensor.TYPE_ACCELEROMETER to SensorManager.SENSOR_DELAY_UI,
                    Sensor.TYPE_GYROSCOPE to SensorManager.SENSOR_DELAY_UI,
                    Sensor.TYPE_MAGNETIC_FIELD to SensorManager.SENSOR_DELAY_UI,
                    Sensor.TYPE_ROTATION_VECTOR to SensorManager.SENSOR_DELAY_UI,
                    Sensor.TYPE_LIGHT to SensorManager.SENSOR_DELAY_NORMAL,
                    Sensor.TYPE_PROXIMITY to SensorManager.SENSOR_DELAY_NORMAL,
                    Sensor.TYPE_PRESSURE to SensorManager.SENSOR_DELAY_NORMAL,
                    Sensor.TYPE_RELATIVE_HUMIDITY to SensorManager.SENSOR_DELAY_NORMAL,
                    Sensor.TYPE_AMBIENT_TEMPERATURE to SensorManager.SENSOR_DELAY_NORMAL,
                )
                registrations.forEach { (type, delay) ->
                    sensorManager.getDefaultSensor(type)?.let {
                        sensorManager.registerListener(listener, it, delay)
                    }
                }
                onDispose { sensorManager.unregisterListener(listener) }
            }
        }

        // 水平仪通常要边看边调，本页保持屏幕常亮。
        DisposableEffect(context) {
            val activity = context.findActivity()
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose {
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        val hasAnySensor = hasAccelerometer || hasGyroscope || hasMagnetometer || hasLight ||
            hasProximity || hasPressure || hasHumidity || hasTemperature || hasRotationVector

        ToolBody(modifier) {
            Text(
                text = "实时读取本机传感器，全部数据只在本机显示，不需要权限。只列出设备实际提供的传感器。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!hasAnySensor) {
                Text(
                    text = "没有检测到可用的传感器。模拟器通常不提供传感器数据，请在真机上使用。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                if (hasAccelerometer) {
                    LevelCard(
                        accel = accel,
                        calibrated = calibrated,
                        calibrationX = calibrationX,
                        calibrationY = calibrationY,
                        onCalibrate = {
                            accel?.let {
                                calibrationX = it.x
                                calibrationY = it.y
                                calibrated = true
                            }
                        },
                        onReset = {
                            calibrationX = 0f
                            calibrationY = 0f
                            calibrated = false
                        },
                    )
                }

                if (hasRotationVector) {
                    CompassCard(azimuthDegrees)
                }

                if (hasGyroscope) {
                    VectorSensorCard(
                        icon = Icons.Outlined.Speed,
                        title = "陀螺仪",
                        unit = "°/s",
                        value = gyro,
                        decimals = 1,
                    )
                }
                if (hasMagnetometer) {
                    VectorSensorCard(
                        icon = Icons.Outlined.Explore,
                        title = "磁力计",
                        unit = "µT",
                        value = magnetic,
                        decimals = 1,
                    )
                }
                if (hasLight) {
                    ScalarSensorCard(
                        icon = Icons.Outlined.LightMode,
                        title = "光线",
                        unit = "lx",
                        value = lightLux,
                        decimals = 0,
                    )
                }
                if (hasProximity) {
                    ScalarSensorCard(
                        icon = Icons.Outlined.Straighten,
                        title = "距离",
                        unit = "cm",
                        value = proximityCm,
                        decimals = 0,
                        hint = "多数手机的接近传感器只报告「贴近/远离」两个值。",
                    )
                }
                if (hasPressure) {
                    ScalarSensorCard(
                        icon = Icons.Outlined.Compress,
                        title = "气压",
                        unit = "hPa",
                        value = pressureHpa,
                        decimals = 1,
                    )
                }
                if (hasHumidity) {
                    ScalarSensorCard(
                        icon = Icons.Outlined.WaterDrop,
                        title = "湿度",
                        unit = "%",
                        value = humidityPercent,
                        decimals = 1,
                    )
                }
                if (hasTemperature) {
                    ScalarSensorCard(
                        icon = Icons.Outlined.Thermostat,
                        title = "环境温度",
                        unit = "°C",
                        value = temperatureC,
                        decimals = 1,
                        hint = "部分机型没有独立的环境温度传感器，或数值来自电池温度。",
                    )
                }
            }

            NotesCard()
        }
    }
}

@Composable
private fun LevelCard(
    accel: VectorValue?,
    calibrated: Boolean,
    calibrationX: Float,
    calibrationY: Float,
    onCalibrate: () -> Unit,
    onReset: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outlineVariant
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    CardSurface {
        SensorHeader(
            icon = Icons.Outlined.Sensors,
            title = "水平仪",
            trailing = {
                Text(
                    text = if (calibrated) "已校准" else "未校准",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (calibrated) primary else onSurfaceVariant,
                )
            },
        )

        if (accel == null) {
            Text(
                text = "等待加速度计数据…",
                style = MaterialTheme.typography.bodySmall,
                color = onSurfaceVariant,
            )
            return@CardSurface
        }

        val ax = accel.x - calibrationX
        val ay = accel.y - calibrationY
        val leftRightTilt = tiltDegrees(ax, accel.z)
        val frontBackTilt = tiltDegrees(ay, accel.z)
        val level = sqrt(leftRightTilt * leftRightTilt + frontBackTilt * frontBackTilt)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(220.dp)) {
                val radius = min(size.width, size.height) / 2f - 12.dp.toPx()
                val canvasCenter = center
                drawCircle(
                    color = outline,
                    radius = radius,
                    center = canvasCenter,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = outline.copy(alpha = 0.55f),
                    radius = radius * 0.5f,
                    center = canvasCenter,
                    style = Stroke(width = 1.dp.toPx()),
                )
                drawLine(
                    color = outline.copy(alpha = 0.55f),
                    start = Offset(canvasCenter.x - radius, canvasCenter.y),
                    end = Offset(canvasCenter.x + radius, canvasCenter.y),
                    strokeWidth = 1.dp.toPx(),
                )
                drawLine(
                    color = outline.copy(alpha = 0.55f),
                    start = Offset(canvasCenter.x, canvasCenter.y - radius),
                    end = Offset(canvasCenter.x, canvasCenter.y + radius),
                    strokeWidth = 1.dp.toPx(),
                )

                val (dx, dy) = levelBubbleOffset(
                    accelX = ax,
                    accelY = ay,
                    maxRadius = (radius - 20.dp.toPx()).coerceAtLeast(1f),
                )
                val bubble = Offset(canvasCenter.x + dx, canvasCenter.y + dy)
                drawCircle(
                    color = primary.copy(alpha = 0.22f),
                    radius = 20.dp.toPx(),
                    center = bubble,
                )
                drawCircle(
                    color = primary,
                    radius = 9.dp.toPx(),
                    center = bubble,
                )
                if (level < 0.8f) {
                    drawCircle(
                        color = primary,
                        radius = 18.dp.toPx(),
                        center = canvasCenter,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            TiltReadout("左右倾斜", leftRightTilt, Modifier.weight(1f))
            TiltReadout("前后倾斜", frontBackTilt, Modifier.weight(1f))
        }

        Text(
            text = if (level < 0.8f) {
                "当前已水平"
            } else {
                "把手机平放在你认为是水平的面上，点「校准」；之后气泡居中即表示与校准面平行。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (level < 0.8f) primary else onSurfaceVariant,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCalibrate) {
                Text(if (calibrated) "重新校准" else "校准")
            }
            TextButton(onClick = onReset, enabled = calibrated) {
                Text("重置")
            }
        }
    }
}

@Composable
private fun CompassCard(azimuth: Float?) {
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outlineVariant
    val northColor = MaterialTheme.colorScheme.error
    val southColor = MaterialTheme.colorScheme.onSurfaceVariant

    CardSurface {
        SensorHeader(icon = Icons.Outlined.Explore, title = "指南针")

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(200.dp)) {
                val radius = min(size.width, size.height) / 2f - 10.dp.toPx()
                val canvasCenter = center
                drawCircle(
                    color = outline,
                    radius = radius,
                    center = canvasCenter,
                    style = Stroke(width = 1.5.dp.toPx()),
                )

                repeat(12) { index ->
                    val angle = Math.toRadians(index * 30.0 - 90.0)
                    val outer = Offset(
                        canvasCenter.x + cos(angle).toFloat() * radius,
                        canvasCenter.y + sin(angle).toFloat() * radius,
                    )
                    val length = if (index % 3 == 0) 12.dp.toPx() else 6.dp.toPx()
                    val inner = Offset(
                        canvasCenter.x + cos(angle).toFloat() * (radius - length),
                        canvasCenter.y + sin(angle).toFloat() * (radius - length),
                    )
                    drawLine(
                        color = outline,
                        start = inner,
                        end = outer,
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                val degrees = azimuth ?: 0f
                val needle = Math.toRadians(degrees - 90.0)
                val north = Offset(
                    canvasCenter.x + cos(needle).toFloat() * radius * 0.68f,
                    canvasCenter.y + sin(needle).toFloat() * radius * 0.68f,
                )
                val south = Offset(
                    canvasCenter.x - cos(needle).toFloat() * radius * 0.55f,
                    canvasCenter.y - sin(needle).toFloat() * radius * 0.55f,
                )
                drawLine(
                    color = southColor,
                    start = canvasCenter,
                    end = south,
                    strokeWidth = 5.dp.toPx(),
                )
                drawLine(
                    color = northColor,
                    start = canvasCenter,
                    end = north,
                    strokeWidth = 5.dp.toPx(),
                )
                drawCircle(color = primary, radius = 6.dp.toPx(), center = canvasCenter)
            }
        }

        Text(
            text = azimuth?.let { "${it.roundToInt() % 360}° ${cardinalDirection(it)}" }
                ?: "等待方向数据…",
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "方向为磁北；靠近磁铁、音箱或大电流设备时读数会偏移。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TiltReadout(label: String, degrees: Float, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "${formatValue(degrees, 1)}°",
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun VectorSensorCard(
    icon: ImageVector,
    title: String,
    unit: String,
    value: VectorValue?,
    decimals: Int,
) {
    CardSurface {
        SensorHeader(icon = icon, title = title)
        if (value == null) {
            Text(
                text = "等待数据…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@CardSurface
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        AxisRow("X", value.x, unit, decimals)
        AxisRow("Y", value.y, unit, decimals)
        AxisRow("Z", value.z, unit, decimals)
        val magnitude = sqrt(value.x * value.x + value.y * value.y + value.z * value.z)
        Text(
            text = "合量 ${formatValue(magnitude, decimals)} $unit",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScalarSensorCard(
    icon: ImageVector,
    title: String,
    unit: String,
    value: Float?,
    decimals: Int,
    hint: String? = null,
) {
    CardSurface {
        SensorHeader(icon = icon, title = title)
        if (value == null) {
            Text(
                text = "等待数据…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = formatValue(value, decimals),
                    style = MaterialTheme.typography.headlineSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
        hint?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AxisRow(label: String, value: Float, unit: String, decimals: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(24.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "${formatValue(value, decimals)} $unit",
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun SensorHeader(
    icon: ImageVector,
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            trailing()
        }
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

@Composable
private fun NotesCard() {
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
                text = "说明",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "所有数据来自系统传感器，精度因机型和环境影响而不同，仅供日常参考，不能用于专业测量。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "水平仪必须先校准；校准后再把手机放回同一平面，气泡才会回到中心。指南针指向磁北，不是地理北极。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "本页会保持屏幕常亮，离开后自动恢复。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal data class VectorValue(
    val x: Float,
    val y: Float,
    val z: Float,
)

/** 由水平方向和垂直方向的重力分量计算倾角，单位度。 */
internal fun tiltDegrees(horizontal: Float, vertical: Float): Float =
    Math.toDegrees(atan2(horizontal.toDouble(), vertical.toDouble())).toFloat()

private const val LEVEL_FULL_SCALE = 2.0f

/**
 * 把加速度计 X/Y 映射成气泡偏移；超过半径时沿原方向卡在边缘。
 *
 * 2 m/s² 约等于 11.5° 倾斜，对应气泡刚好到边缘。
 */
internal fun levelBubbleOffset(
    accelX: Float,
    accelY: Float,
    maxRadius: Float,
): Pair<Float, Float> {
    if (maxRadius <= 0f) return 0f to 0f
    val scale = maxRadius / LEVEL_FULL_SCALE
    var dx = accelX * scale
    var dy = accelY * scale
    val length = sqrt(dx * dx + dy * dy)
    if (length > maxRadius) {
        val factor = maxRadius / length
        dx *= factor
        dy *= factor
    }
    return dx to dy
}

private val CARDINAL_DIRECTIONS = arrayOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")

/** 方位角转八方位名称，输入可以是任意角度。 */
internal fun cardinalDirection(azimuth: Float): String {
    val normalized = ((azimuth % 360f) + 360f) % 360f
    val index = ((normalized + 22.5f) / 45f).toInt() % 8
    return CARDINAL_DIRECTIONS[index]
}

private fun formatValue(value: Float, decimals: Int): String =
    String.format(Locale.ROOT, "%.${decimals}f", value)

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}