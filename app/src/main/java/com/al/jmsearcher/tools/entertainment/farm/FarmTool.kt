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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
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
                    onExpand = {
                        val next = current.expand()
                        commit(
                            next,
                            when {
                                next != current ->
                                    "开垦成功：农场扩大到 ${next.gridSize}×${next.gridSize}"
                                current.isFullyExpanded -> "所有土地都已开垦"
                                else -> "金币不足：开垦需要 ${current.expansionCost} 金币"
                            },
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
                text = { Text("金币、作物、已开垦的土地和收获记录都会清空，且无法恢复。") },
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
    onExpand: () -> Unit,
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
        IsometricFarm(state = state, now = now, onPlotClick = onPlotClick)
        FarmLegend()
        ActionRow(
            state = state,
            now = now,
            onWaterAll = onWaterAll,
            onHarvestAll = onHarvestAll,
        )
        ExpansionPanel(state = state, onExpand = onExpand)
        Text(
            text = "作物按真实时间生长，离开页面后仍在继续；双指缩放、拖动查看地块。" +
                "点击地块操作：空地播种，生长中浇水，成熟（金色边框）后收获。",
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
private fun IsometricFarm(
    state: FarmState,
    now: Long,
    onPlotClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 只加载当前帧，避免一次性把 48 张精灵图都放进内存。
    val cropImages = state.plots.map { plot ->
        plot.crop?.let { crop ->
            ImageBitmap.imageResource(crop.frames[plot.frameIndex(now)])
        }
    }
    val readyTransition = rememberInfiniteTransition(label = "farm-ready")
    val readyScale by readyTransition.animateFloat(
        initialValue = 0.98f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "farm-ready-scale",
    )
    val latestState by rememberUpdatedState(state)
    val latestOnPlotClick by rememberUpdatedState(onPlotClick)
    var viewScale by remember { mutableFloatStateOf(MIN_FARM_VIEW_SCALE) }
    var viewOffset by remember { mutableStateOf(Offset.Zero) }

    val boardTop = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    val boardBottom = MaterialTheme.colorScheme.surfaceContainerLow
    val boardBorder = MaterialTheme.colorScheme.outlineVariant
    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(FarmIsoLayout.ASPECT_RATIO)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(boardTop, boardBottom)))
            .border(BorderStroke(1.dp, boardBorder), shape),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = farmContentDescription(state, now)
                    customActions = state.plots.mapIndexed { index, plot ->
                        CustomAccessibilityAction(
                            label = "地块 ${index + 1}：${plotDescription(plot, now)}",
                        ) {
                            latestOnPlotClick(index)
                            true
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectFarmGestures(
                        getScale = { viewScale },
                        onZoomPan = { centroid, pan, zoom, viewSize ->
                            val oldScale = viewScale
                            val newScale = (oldScale * zoom)
                                .coerceIn(MIN_FARM_VIEW_SCALE, MAX_FARM_VIEW_SCALE)
                            val nextOffset = zoomViewOffset(
                                offset = viewOffset,
                                oldScale = oldScale,
                                newScale = newScale,
                                centroid = centroid,
                                pan = pan,
                            )
                            viewOffset = clampViewOffset(nextOffset, newScale, viewSize)
                            viewScale = newScale
                        },
                        onTap = { position, viewSize ->
                            // 把画布坐标反变换回农场坐标，缩放后点击依然精确。
                            val x = (position.x - viewOffset.x) / viewScale
                            val y = (position.y - viewOffset.y) / viewScale
                            val gridSize = latestState.gridSize
                            FarmIsoLayout(
                                width = viewSize.width,
                                height = viewSize.height,
                                columns = gridSize,
                                rows = gridSize,
                            ).tileAt(x, y) { index ->
                                latestState.plots.getOrNull(index)?.crop != null
                            }?.let { index -> latestOnPlotClick(index) }
                        },
                    )
                },
        ) {
            withTransform({
                translate(viewOffset.x, viewOffset.y)
                scale(viewScale, viewScale, pivot = Offset.Zero)
            }) {
                drawIsometricFarm(
                    layout = FarmIsoLayout(
                        width = size.width,
                        height = size.height,
                        columns = state.gridSize,
                        rows = state.gridSize,
                    ),
                    state = state,
                    now = now,
                    cropImages = cropImages,
                    readyScale = readyScale,
                )
            }
        }

        if (viewScale > MIN_FARM_VIEW_SCALE) {
            IconButton(
                onClick = {
                    viewScale = MIN_FARM_VIEW_SCALE
                    viewOffset = Offset.Zero
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ZoomOutMap,
                    contentDescription = "恢复原始视角",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                )
            }
        }
    }
}

private const val MIN_FARM_VIEW_SCALE = 1f
private const val MAX_FARM_VIEW_SCALE = 3f

/** 用户指定的深色泥土基色。 */
private val SOIL_COLOR = Color(0xFF260808)

/**
 * 农场画布手势：双指缩放、放大后单指拖动查看。
 *
 * 只有真正开始缩放或平移时才消费事件；未放大时单指上下滑动会交给页面滚动，
 * 轻点仍然按地块坐标命中。这样缩放、平移和原有的点击操作可以共存。
 */
private suspend fun PointerInputScope.detectFarmGestures(
    getScale: () -> Float,
    onZoomPan: (centroid: Offset, pan: Offset, zoom: Float, viewSize: Size) -> Unit,
    onTap: (position: Offset, viewSize: Size) -> Unit,
) {
    awaitEachGesture {
        val viewSize = Size(size.width.toFloat(), size.height.toFloat())
        val down = awaitFirstDown(requireUnconsumed = false)
        var pastSlop = false
        var consuming = false
        var canceled = false
        var multiTouch = false
        var traveled = 0f
        var totalZoom = 1f

        while (true) {
            val event = awaitPointerEvent()
            if (!consuming && event.changes.any { it.isConsumed }) {
                // 页面滚动等父级手势已经接管，本次操作不再处理。
                canceled = true
                break
            }
            val pressedCount = event.changes.count { it.pressed }
            if (pressedCount > 1) multiTouch = true

            val zoomChange = event.calculateZoom()
            val panChange = event.calculatePan()
            traveled += panChange.getDistance()
            totalZoom *= zoomChange
            if (!pastSlop) {
                pastSlop = traveled > viewConfiguration.touchSlop || totalZoom != 1f
            }

            // 双指一定用于缩放；单指只有放大后才拦截拖动，否则让页面滚动。
            val wantsTransform = pressedCount > 1 || getScale() > MIN_FARM_VIEW_SCALE
            if (pastSlop && wantsTransform &&
                (panChange != Offset.Zero || zoomChange != 1f)
            ) {
                consuming = true
                event.changes.forEach { change ->
                    if (change.positionChanged()) change.consume()
                }
                val centroid = event.calculateCentroid(useCurrent = true)
                if (centroid.isSpecified) {
                    onZoomPan(centroid, panChange, zoomChange, viewSize)
                }
            }

            if (event.changes.none { it.pressed }) break
        }

        if (!canceled && !pastSlop && !multiTouch) {
            onTap(down.position, viewSize)
        }
    }
}

/**
 * 以 [centroid] 为焦点缩放：让焦点下的内容保持不动，再叠加平移量。
 */
internal fun zoomViewOffset(
    offset: Offset,
    oldScale: Float,
    newScale: Float,
    centroid: Offset,
    pan: Offset,
): Offset {
    if (oldScale <= 0f) return offset
    val ratio = newScale / oldScale
    return centroid - (centroid - offset) * ratio + pan
}

/**
 * 限制平移范围：缩小到 1 倍时不能平移，放大后也不能把农场拖出可视区域。
 */
internal fun clampViewOffset(offset: Offset, scale: Float, viewSize: Size): Offset {
    val safeScale = scale.coerceAtLeast(1f)
    val minX = viewSize.width * (1f - safeScale)
    val minY = viewSize.height * (1f - safeScale)
    return Offset(
        x = offset.x.coerceIn(minX, 0f),
        y = offset.y.coerceIn(minY, 0f),
    )
}

/**
 * 画出整片立体农场：按由远到近的顺序逐块绘制土块、作物和状态标记，
 * 近处的土块会自然遮住远处作物的下半部分，形成正确的层次。
 */
private fun DrawScope.drawIsometricFarm(
    layout: FarmIsoLayout,
    state: FarmState,
    now: Long,
    cropImages: List<ImageBitmap?>,
    readyScale: Float,
) {
    val halfWidth = layout.halfTileWidth * (1f - layout.tileGapRatio)
    val halfHeight = layout.halfTileHeight * (1f - layout.tileGapRatio)
    val depth = layout.blockDepth

    layout.drawOrder().forEach { index ->
        val column = index % layout.columns
        val row = index / layout.columns
        val centerX = layout.centerX(column, row)
        val centerY = layout.centerY(column, row)
        val plot = state.plots[index]
        val mature = plot.isMature(now)

        val topColor = when {
            mature -> lerp(SOIL_COLOR, Color(0xFF7A4A1E), 0.15f)
            plot.watered -> lerp(SOIL_COLOR, Color.Black, 0.28f)
            plot.crop != null -> lerp(SOIL_COLOR, Color(0xFF4E2416), 0.12f)
            else -> SOIL_COLOR
        }
        val leftColor = lerp(SOIL_COLOR, Color.Black, 0.40f)
        val rightColor = if (plot.watered) {
            lerp(SOIL_COLOR, Color.Black, 0.50f)
        } else {
            lerp(SOIL_COLOR, Color.Black, 0.20f)
        }

        // 斜向的接触阴影，让土块看起来立在板子上。
        drawPath(
            topDiamond(centerX, centerY + depth * 0.8f, halfWidth * 1.03f, halfHeight * 1.03f),
            color = Color.Black.copy(alpha = 0.26f),
        )
        drawPath(leftFace(centerX, centerY, halfWidth, halfHeight, depth), leftColor)
        drawPath(rightFace(centerX, centerY, halfWidth, halfHeight, depth), rightColor)

        val face = topDiamond(centerX, centerY, halfWidth, halfHeight)
        drawPath(
            face,
            brush = Brush.linearGradient(
                colors = listOf(topColor, lerp(topColor, Color.Black, 0.30f)),
                start = Offset(centerX, centerY - halfHeight),
                end = Offset(centerX, centerY + halfHeight),
            ),
        )
        // 顶面靠左上的两条棱轻微提亮，强调光照方向。
        drawLine(
            color = Color.White.copy(alpha = 0.16f),
            start = Offset(centerX, centerY - halfHeight),
            end = Offset(centerX - halfWidth, centerY),
            strokeWidth = 1.dp.toPx(),
        )
        drawLine(
            color = Color.White.copy(alpha = 0.09f),
            start = Offset(centerX, centerY - halfHeight),
            end = Offset(centerX + halfWidth, centerY),
            strokeWidth = 1.dp.toPx(),
        )

        when {
            mature -> {
                drawPath(
                    topDiamond(centerX, centerY, halfWidth + 2f, halfHeight + 1f),
                    color = Color(0xFFFFC94D).copy(alpha = 0.35f),
                    style = Stroke(width = 3.dp.toPx()),
                )
                drawPath(
                    face,
                    color = Color(0xFFFFC94D),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
            }

            plot.watered -> drawPath(
                face,
                color = Color(0xFF6EC6FF).copy(alpha = 0.55f),
                style = Stroke(width = 1.2.dp.toPx()),
            )
        }

        if (plot.isEmpty) {
            val arm = layout.tileWidth * 0.09f
            val plusColor = Color.White.copy(alpha = 0.34f)
            drawLine(
                color = plusColor,
                start = Offset(centerX - arm, centerY),
                end = Offset(centerX + arm, centerY),
                strokeWidth = 1.5.dp.toPx(),
            )
            drawLine(
                color = plusColor,
                start = Offset(centerX, centerY - arm * 0.62f),
                end = Offset(centerX, centerY + arm * 0.62f),
                strokeWidth = 1.5.dp.toPx(),
            )
        }

        cropImages.getOrNull(index)?.let { bitmap ->
            val frameIndex = plot.frameIndex(now)
            val isSeed = frameIndex == 0
            val scale = if (mature) readyScale else 1f
            // 种子帧是一小片散落的种子，压扁并贴近土面，避免看起来浮在空中。
            val cropWidth = layout.cropSize * scale * if (isSeed) 0.92f else 1f
            val cropHeight = layout.cropSize * scale * if (isSeed) 0.45f else 1f
            // 作物底部靠前落在顶面上，抵消精灵图底部的透明留白，看起来像从土里长出来。
            val cropBottom = centerY + halfHeight * 0.78f

            drawOval(
                color = Color.Black.copy(alpha = 0.12f),
                topLeft = Offset(
                    x = centerX - cropWidth * 0.25f,
                    y = cropBottom - cropHeight * 0.09f,
                ),
                size = Size(cropWidth * 0.50f, cropHeight * 0.16f),
            )
            drawImage(
                image = bitmap,
                dstOffset = IntOffset(
                    x = (centerX - cropWidth / 2f).roundToInt(),
                    y = (cropBottom - cropHeight).roundToInt(),
                ),
                dstSize = IntSize(
                    width = cropWidth.roundToInt().coerceAtLeast(1),
                    height = cropHeight.roundToInt().coerceAtLeast(1),
                ),
                filterQuality = FilterQuality.None,
            )
        }

        // 沿地块内缘画一圈进度灯带，画在作物之上，不会被贴图挡住。
        if (plot.crop != null && !mature) {
            drawProgressRing(
                centerX = centerX,
                centerY = centerY,
                halfWidth = halfWidth,
                halfHeight = halfHeight,
                progress = plot.progress(now),
                color = if (plot.watered) Color(0xFF7EDCFF) else Color(0xFF7EDC7A),
            )
        }
    }
}

/** 从后顶点开始顺时针画一段菱形边框，长度对应生长进度。 */
private fun DrawScope.drawProgressRing(
    centerX: Float,
    centerY: Float,
    halfWidth: Float,
    halfHeight: Float,
    progress: Float,
    color: Color,
) {
    val inset = 0.92f
    val vertices = listOf(
        Offset(centerX, centerY - halfHeight * inset),
        Offset(centerX + halfWidth * inset, centerY),
        Offset(centerX, centerY + halfHeight * inset),
        Offset(centerX - halfWidth * inset, centerY),
    )
    val lengths = vertices.indices.map { index ->
        (vertices[(index + 1) % vertices.size] - vertices[index]).getDistance()
    }
    val fractions = progressEdgeFractions(lengths, progress)
    for (index in vertices.indices) {
        val fraction = fractions[index]
        if (fraction <= 0f) continue
        val start = vertices[index]
        val end = vertices[(index + 1) % vertices.size]
        val segmentEnd = Offset(
            x = start.x + (end.x - start.x) * fraction,
            y = start.y + (end.y - start.y) * fraction,
        )
        // 先铺一层半透明深色描边，绿色灯带压在土色上也能看清。
        drawLine(
            color = Color.Black.copy(alpha = 0.22f),
            start = start,
            end = segmentEnd,
            strokeWidth = 4.5.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = start,
            end = segmentEnd,
            strokeWidth = 2.5.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

/**
 * 把 0~1 的进度按边长比例分配到菱形四条边上，返回每条边要画的比例。
 *
 * 四条边等长时，50% 进度会画满两条边，37.5% 进度会画满一条边并画到第二条边的一半。
 */
internal fun progressEdgeFractions(lengths: List<Float>, progress: Float): List<Float> {
    val total = lengths.sum()
    if (total <= 0f) return lengths.map { 0f }
    var remaining = progress.coerceIn(0f, 1f) * total
    return lengths.map { length ->
        if (length <= 0f) {
            0f
        } else {
            val fraction = (remaining / length).coerceIn(0f, 1f)
            remaining -= length * fraction
            fraction
        }
    }
}

private fun topDiamond(
    centerX: Float,
    centerY: Float,
    halfWidth: Float,
    halfHeight: Float,
): Path = Path().apply {
    moveTo(centerX, centerY - halfHeight)
    lineTo(centerX + halfWidth, centerY)
    lineTo(centerX, centerY + halfHeight)
    lineTo(centerX - halfWidth, centerY)
    close()
}

private fun leftFace(
    centerX: Float,
    centerY: Float,
    halfWidth: Float,
    halfHeight: Float,
    depth: Float,
): Path = Path().apply {
    moveTo(centerX - halfWidth, centerY)
    lineTo(centerX, centerY + halfHeight)
    lineTo(centerX, centerY + halfHeight + depth)
    lineTo(centerX - halfWidth, centerY + depth)
    close()
}

private fun rightFace(
    centerX: Float,
    centerY: Float,
    halfWidth: Float,
    halfHeight: Float,
    depth: Float,
): Path = Path().apply {
    moveTo(centerX + halfWidth, centerY)
    lineTo(centerX, centerY + halfHeight)
    lineTo(centerX, centerY + halfHeight + depth)
    lineTo(centerX + halfWidth, centerY + depth)
    close()
}

private fun farmContentDescription(state: FarmState, now: Long): String {
    val empty = state.plots.count { it.isEmpty }
    val growing = state.plots.count { it.crop != null && !it.isMature(now) }
    val mature = state.plots.count { it.isMature(now) }
    return "立体农场 ${state.gridSize}×${state.gridSize}：" +
        "空地 $empty 块，生长中 $growing 块，可收获 $mature 块"
}

private fun plotDescription(plot: FarmPlot, now: Long): String = when {
    plot.isEmpty -> "空地，点击播种"
    plot.isMature(now) -> "${plot.crop?.displayName}已成熟，点击收获"
    plot.watered -> "${plot.crop?.displayName}生长中，已浇水，剩余 " +
        formatGrowthTime(plot.remainingMillis(now))
    else -> "${plot.crop?.displayName}生长中，剩余 " +
        "${formatGrowthTime(plot.remainingMillis(now))}，点击浇水"
}

@Composable
private fun FarmLegend() {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LegendItem(color = Color(0xFF7EDC7A), label = "生长进度")
        LegendItem(color = Color(0xFF7EDCFF), label = "已浇水")
        LegendItem(color = Color(0xFFFFC94D), label = "可收获")
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(50))
                .background(color),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
private fun ExpansionPanel(
    state: FarmState,
    onExpand: () -> Unit,
) {
    val canExpand = !state.isFullyExpanded
    val nextSize = state.gridSize + 1
    val newPlotCount = nextSize * nextSize - state.gridSize * state.gridSize
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (canExpand) {
                        "农场 ${state.gridSize}×${state.gridSize}"
                    } else {
                        "农场 ${state.gridSize}×${state.gridSize}（已全部开垦）"
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = if (canExpand) {
                        "花 ${state.expansionCost} 金币开垦 $newPlotCount 块新地"
                    } else {
                        "所有土地都已开垦"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            Button(onClick = onExpand, enabled = canExpand) {
                Text(if (canExpand) "开垦 · 🪙 ${state.expansionCost}" else "已满级")
            }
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