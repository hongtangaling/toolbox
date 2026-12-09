package com.al.jmsearcher.tools.entertainment.farm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Yard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 迷你农场：9 块地，播种、浇水、收获换金币。
 *
 * 进度按真实时间推算并存进本地 DataStore，退出应用再回来作物仍在生长；
 * 所有数据只保存在本机，不联网、不申请权限。
 */
object FarmTool : Tool {

    override val metadata = ToolMetadata(
        id = "farm",
        name = "迷你农场",
        description = "播种、浇水、收获换金币，作物按真实时间生长，进度本地保存",
        category = ToolCategory.ENTERTAINMENT,
        icon = Icons.Outlined.Yard,
        keywords = listOf(
            "farm", "farming", "garden", "crop", "plant", "harvest", "game",
            "种田", "农场", "种植", "作物", "收获", "浇水", "金币", "休闲", "游戏",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val store = remember(context) { FarmStore(context) }
        val scope = rememberCoroutineScope()
        val haptics = LocalHapticFeedback.current

        var state by remember { mutableStateOf<FarmState?>(null) }
        var selectedCrop by remember { mutableStateOf(CropType.TURNIP) }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var toastText by remember { mutableStateOf("") }
        var toastVisible by remember { mutableStateOf(false) }
        var toastId by remember { mutableIntStateOf(0) }
        var showResetDialog by remember { mutableStateOf(false) }

        LaunchedEffect(store) {
            state = store.load()
        }

        // 半秒刷新一次，让剩余时间和生长进度平滑变化。
        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis()
                delay(500L)
            }
        }

        LaunchedEffect(toastId) {
            if (toastId > 0) {
                toastVisible = true
                delay(1_600L)
                toastVisible = false
            }
        }

        fun showToast(text: String) {
            toastText = text
            toastId++
            toastVisible = true
        }

        fun commit(next: FarmState, toast: String? = null) {
            if (next == state) {
                if (toast != null) showToast(toast)
                return
            }
            state = next
            scope.launch { store.save(next) }
            if (toast != null) showToast(toast)
        }

        val handlePlotClick: (Int) -> Unit = { index ->
            val latest = state
            if (latest != null && index in latest.plots.indices) {
                val plot = latest.plot(index)
                when {
                    plot.isEmpty -> {
                        if (latest.coins < selectedCrop.seedCost) {
                            showToast("金币不足：${selectedCrop.displayName}种子需要 ${selectedCrop.seedCost} 金币")
                        } else {
                            commit(
                                latest.plant(index, selectedCrop, now),
                                "种下${selectedCrop.displayName}，${formatGrowthTime(selectedCrop.growMillis)}后成熟",
                            )
                        }
                    }

                    plot.isMature(now) -> {
                        val crop = plot.crop
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        commit(
                            latest.harvest(index, now),
                            "收获${crop?.displayName}，+${crop?.sellPrice} 金币",
                        )
                    }

                    !plot.watered -> {
                        commit(
                            latest.water(index, now),
                            "浇水成功，成熟时间缩短 20%",
                        )
                    }

                    else -> showToast("还要等 ${formatGrowthTime(plot.remainingMillis(now))}")
                }
            }
        }

        val current = state
        Box(modifier = modifier.fillMaxSize()) {
            if (current == null) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                FarmContent(
                    state = current,
                    now = now,
                    selectedCrop = selectedCrop,
                    onSelectCrop = { selectedCrop = it },
                    onPlotClick = handlePlotClick,
                    onWaterAll = {
                        val next = current.waterAll(now)
                        commit(
                            next,
                            if (next == current) "没有需要浇水的作物" else "已为全部作物浇水",
                        )
                    },
                    onHarvestAll = {
                        val next = current.harvestAll(now)
                        commit(
                            next,
                            if (next == current) "还没有成熟的作物" else "已收获全部成熟作物",
                        )
                    },
                    onReset = { showResetDialog = true },
                )
            }

            AnimatedVisibility(
                visible = toastVisible,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                ToastPill(toastText)
            }
        }

        if (showResetDialog) {
            AlertDialog(
                onDismissRequest = { showResetDialog = false },
                title = { Text("重新开垦？") },
                text = { Text("金币、作物和收获记录都会清空，且无法恢复。") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showResetDialog = false
                            commit(FarmState(), "农场已重新开垦")
                        },
                    ) {
                        Text("重新开垦")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showResetDialog = false }) {
                        Text("取消")
                    }
                },
            )
        }
    }
}

@Composable
private fun FarmContent(
    state: FarmState,
    now: Long,
    selectedCrop: CropType,
    onSelectCrop: (CropType) -> Unit,
    onPlotClick: (Int) -> Unit,
    onWaterAll: () -> Unit,
    onHarvestAll: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.07f),
                        MaterialTheme.colorScheme.background,
                    ),
                ),
            )
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        StatusCard(state = state, onReset = onReset)
        SeedPicker(
            coins = state.coins,
            selectedCrop = selectedCrop,
            onSelectCrop = onSelectCrop,
        )
        FarmGrid(state = state, now = now, onPlotClick = onPlotClick)
        ActionRow(
            state = state,
            now = now,
            onWaterAll = onWaterAll,
            onHarvestAll = onHarvestAll,
        )
        Text(
            text = "作物按真实时间生长，离开页面后仍在继续；点击空地播种，" +
                "点击生长中的作物浇水，成熟后点击收获。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusCard(state: FarmState, onReset: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatBlock(
                emoji = "🪙",
                value = state.coins.toString(),
                label = "金币",
                modifier = Modifier.weight(1f),
            )
            StatBlock(
                emoji = "🧺",
                value = state.harvests.toString(),
                label = "收获次数",
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onReset) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = "重新开垦",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatBlock(
    emoji: String,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(text = emoji, fontSize = 22.sp)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SeedPicker(
    coins: Int,
    selectedCrop: CropType,
    onSelectCrop: (CropType) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "种子",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "选中后点空地播种",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CropType.entries.forEach { crop ->
                SeedChip(
                    crop = crop,
                    selected = crop == selectedCrop,
                    affordable = coins >= crop.seedCost,
                    onClick = { onSelectCrop(crop) },
                )
            }
        }
    }
}

@Composable
private fun SeedChip(
    crop: CropType,
    selected: Boolean,
    affordable: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val container = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    Column(
        modifier = Modifier
            .width(96.dp)
            .alpha(if (affordable || selected) 1f else 0.55f)
            .clip(shape)
            .background(container)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, borderColor), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                bitmap = ImageBitmap.imageResource(crop.matureFrame),
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                filterQuality = FilterQuality.None,
            )
            Spacer(Modifier.width(6.dp))
            Text(text = crop.displayName, style = MaterialTheme.typography.titleSmall)
        }
        Text(
            text = "🪙 ${crop.seedCost}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "${crop.growMillis / 60_000L} 分钟成熟",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FarmGrid(state: FarmState, now: Long, onPlotClick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var index = 0
        while (index < FarmState.PLOT_COUNT) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(FarmState.COLUMNS) { column ->
                    val plotIndex = index + column
                    if (plotIndex < FarmState.PLOT_COUNT) {
                        PlotTile(
                            plot = state.plot(plotIndex),
                            now = now,
                            onClick = { onPlotClick(plotIndex) },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            index += FarmState.COLUMNS
        }
    }
}

@Composable
private fun PlotTile(
    plot: FarmPlot,
    now: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mature = plot.isMature(now)
    val shape = RoundedCornerShape(18.dp)
    val description = when {
        plot.isEmpty -> "空地，点击播种"
        mature -> "${plot.crop?.displayName}已成熟，点击收获"
        plot.watered -> "${plot.crop?.displayName}生长中，已浇水，剩余 ${formatGrowthTime(plot.remainingMillis(now))}"
        else -> "${plot.crop?.displayName}生长中，剩余 ${formatGrowthTime(plot.remainingMillis(now))}，点击浇水"
    }
    val descriptionModifier = Modifier.semantics { contentDescription = description }
    val soilTop = if (mature) Color(0xFF8A6134) else Color(0xFF744C2C)
    val soilBottom = if (mature) Color(0xFF664322) else Color(0xFF57391F)
    val borderColor = when {
        mature -> Color(0xFFFFC94D)
        plot.watered -> Color(0xFF6EC6FF).copy(alpha = 0.6f)
        else -> Color.White.copy(alpha = 0.12f)
    }

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .then(descriptionModifier)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(soilTop, soilBottom)))
            .border(BorderStroke(if (mature) 2.dp else 1.dp, borderColor), shape)
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        if (plot.isEmpty) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "＋",
                    fontSize = 26.sp,
                    color = Color.White.copy(alpha = 0.45f),
                )
                Text(
                    text = "空地",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.5f),
                )
            }
        } else {
            if (plot.watered) {
                Text(
                    text = "💧",
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }

            val crop = plot.crop
            val frame = crop?.frames?.getOrNull(plot.frameIndex(now))
            val readyScale = if (mature) {
                val transition = rememberInfiniteTransition(label = "ready")
                val scale by transition.animateFloat(
                    initialValue = 1f,
                    targetValue = 1.1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(650),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "readyScale",
                )
                scale
            } else {
                1f
            }

            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (frame != null) {
                    Image(
                        bitmap = ImageBitmap.imageResource(frame),
                        contentDescription = null,
                        modifier = Modifier
                            .size(if (mature) 58.dp else 46.dp)
                            .graphicsLayer {
                                scaleX = readyScale
                                scaleY = readyScale
                            },
                        filterQuality = FilterQuality.None,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (mature) {
                        "可收获"
                    } else {
                        formatGrowthTime(plot.remainingMillis(now))
                    },
                    fontSize = 9.sp,
                    color = if (mature) Color(0xFFFFE29A) else Color.White.copy(alpha = 0.75f),
                )
            }

            if (!mature) {
                LinearProgressIndicator(
                    progress = { plot.progress(now) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50)),
                    color = Color(0xFF7EDC7A),
                    trackColor = Color.Black.copy(alpha = 0.25f),
                )
            }
        }
    }
}

@Composable
private fun ActionRow(
    state: FarmState,
    now: Long,
    onWaterAll: () -> Unit,
    onHarvestAll: () -> Unit,
) {
    val anyToWater = state.plots.any { it.crop != null && !it.watered && !it.isMature(now) }
    val anyMature = state.plots.any { it.isMature(now) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = onWaterAll,
            enabled = anyToWater,
            modifier = Modifier.weight(1f),
        ) {
            Text("全部浇水")
        }
        Button(
            onClick = onHarvestAll,
            enabled = anyMature,
            modifier = Modifier.weight(1f),
        ) {
            Text("全部收获")
        }
    }
}

@Composable
private fun ToastPill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.8f),
        contentColor = Color.White,
        shadowElevation = 8.dp,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}