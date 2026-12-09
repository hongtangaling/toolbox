package com.al.jmsearcher.tools.entertainment.fireworks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolFilterChip
import kotlinx.coroutines.delay
import kotlin.math.pow
import kotlin.math.sin

/**
 * 烟花沙盒：点击夜空发射烟花，支持自动连放与一次齐放。
 *
 * 背景、星星、烟花全部由 Compose Canvas 实时绘制，没有图片或音频素材，
 * 粒子只存在于内存中，离开页面即释放。
 */
object FireworksTool : Tool {

    override val metadata = ToolMetadata(
        id = "fireworks",
        name = "烟花沙盒",
        description = "点击夜空发射烟花，支持自动连放与齐放，纯本地粒子动画",
        category = ToolCategory.ENTERTAINMENT,
        icon = Icons.Outlined.Celebration,
        keywords = listOf(
            "fireworks", "firework", "particle", "night", "sky", "animation",
            "烟花", "焰火", "礼花", "粒子", "夜空", "沙盒", "解压", "娱乐",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val density = LocalDensity.current.density
        val engine = remember { FireworksEngine() }
        var autoEnabled by remember { mutableStateOf(true) }
        var showHint by remember { mutableStateOf(true) }
        val tick = remember { mutableIntStateOf(0) }
        val autoState = rememberUpdatedState(autoEnabled)

        LaunchedEffect(engine) {
            var lastFrame = 0L
            while (true) {
                withFrameNanos { now ->
                    val dt = if (lastFrame == 0L) 0f else (now - lastFrame) / 1_000_000_000f
                    lastFrame = now
                    engine.autoEnabled = autoState.value
                    engine.update(dt)
                    tick.intValue++
                }
            }
        }

        LaunchedEffect(Unit) {
            delay(HINT_DURATION_MS)
            showHint = false
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0B1233), Color(0xFF070A18), Color(0xFF020308)),
                    ),
                ),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { size ->
                        engine.resize(size.width.toFloat(), size.height.toFloat(), density)
                    }
                    .pointerInput(engine) {
                        detectTapGestures { offset ->
                            engine.launchAt(offset.x, offset.y)
                            showHint = false
                        }
                    }
                    .semantics { contentDescription = "烟花画布，点击任意位置发射烟花" },
            ) {
                // 读取帧计数以驱动重绘；粒子状态本身保存在 engine 中。
                drawFireworks(engine, tick.intValue)
            }

            AnimatedVisibility(
                visible = showHint,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 18.dp),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                HintPill()
            }

            ControlsBar(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                autoEnabled = autoEnabled,
                onToggleAuto = {
                    autoEnabled = !autoEnabled
                    if (autoEnabled) engine.requestAutoLaunch()
                },
                onFinale = engine::launchFinale,
                onClear = {
                    engine.clear()
                    autoEnabled = false
                },
            )
        }
    }
}

@Composable
private fun HintPill() {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.32f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.TouchApp,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = Color.White.copy(alpha = 0.8f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "点击夜空，放一场烟花",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.9f),
            )
        }
    }
}

@Composable
private fun ControlsBar(
    modifier: Modifier = Modifier,
    autoEnabled: Boolean,
    onToggleAuto: () -> Unit,
    onFinale: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 12.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ToolFilterChip(
                selected = autoEnabled,
                onClick = onToggleAuto,
                label = "自动烟花",
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onFinale) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text("齐放")
            }
            TextButton(onClick = onClear) {
                Icon(
                    imageVector = Icons.Outlined.DeleteSweep,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text("清空")
            }
        }
    }
}

/** 绘制背景星、冲击波、火星与上升中的烟花弹。 */
private fun DrawScope.drawFireworks(engine: FireworksEngine, tick: Int) {
    val time = tick * 0.05f

    engine.stars.forEach { star ->
        val alpha = (star.alpha * (0.72f + 0.28f * sin(time + star.phase))).coerceIn(0f, 1f)
        drawCircle(
            color = Color.White.copy(alpha = alpha),
            radius = star.radiusPx,
            center = Offset(star.x, star.y),
        )
    }

    engine.rings.forEach { ring ->
        val progress = (ring.life / ring.maxLife).coerceIn(0f, 1f)
        drawCircle(
            color = ring.color.copy(alpha = progress * 0.30f),
            radius = ring.radius,
            center = Offset(ring.x, ring.y),
            style = Stroke(width = 2.dp.toPx()),
        )
    }

    engine.sparks.forEach { spark ->
        val remaining = (spark.life / spark.maxLife).coerceIn(0f, 1f)
        val flicker = 0.72f + 0.28f * sin(time * 12f + spark.phase)
        val alpha = (remaining.pow(1.25f) * flicker).coerceIn(0f, 1f)
        val color = spark.color.copy(alpha = alpha)
        drawLine(
            color = color,
            start = Offset(spark.previousX, spark.previousY),
            end = Offset(spark.x, spark.y),
            strokeWidth = spark.sizePx,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = color,
            radius = spark.sizePx * 0.55f,
            center = Offset(spark.x, spark.y),
        )
    }

    engine.rockets.forEach { rocket ->
        val center = Offset(rocket.x, rocket.y)
        drawCircle(
            color = rocket.color.copy(alpha = 0.16f),
            radius = 14.dp.toPx(),
            center = center,
        )
        drawCircle(
            color = rocket.trailColor,
            radius = 3.2.dp.toPx(),
            center = center,
        )
        drawCircle(
            color = Color.White,
            radius = 1.4.dp.toPx(),
            center = center,
        )
    }
}

private const val HINT_DURATION_MS = 6_000L