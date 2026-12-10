package com.al.jmsearcher.tools.entertainment.farm

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Grass
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MonetizationOn
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.ShoppingBasket
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Yard
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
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
 * 迷你农场：从 9 块地起步，播种、浇水、收获换金币，并可持续开垦。
 *
 * 进度按真实时间推算并存进本地 DataStore，退出应用再回来作物仍在生长；
 * 所有数据只保存在本机，不联网、不申请权限。
 */
object FarmTool : Tool {

    override val metadata = ToolMetadata(
        id = "farm",
        name = "迷你农场",
        description = "播种、浇水、收获换金币，作物按真实时间生长，每两小时一次随机事件",
        category = ToolCategory.ENTERTAINMENT,
        icon = Icons.Outlined.Yard,
        keywords = listOf(
            "farm", "farming", "garden", "crop", "plant", "harvest", "event", "game",
            "种田", "农场", "种植", "作物", "收获", "浇水", "金币", "事件", "休闲", "游戏",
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
        var toastKind by remember { mutableStateOf(ToastKind.INFO) }
        var toastVisible by remember { mutableStateOf(false) }
        var toastId by remember { mutableIntStateOf(0) }
        var showResetDialog by remember { mutableStateOf(false) }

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

        fun showToast(text: String, kind: ToastKind = ToastKind.INFO) {
            toastText = text
            toastKind = kind
            toastId++
            toastVisible = true
        }

        fun commit(
            next: FarmState,
            toast: String? = null,
            kind: ToastKind = ToastKind.SUCCESS,
        ) {
            // 任何操作都不会把玩家留在「没钱买种子且农场全空」的死局里。
            val playable = next.starterGrantIfNeeded()
            if (playable == state) {
                if (toast != null) showToast(toast, kind)
                return
            }
            state = playable
            scope.launch { store.save(playable) }
            if (toast != null) showToast(toast, kind)
        }

        LaunchedEffect(store) {
            val loaded = store.load()
            val granted = loaded.starterGrantIfNeeded()
            state = granted
            if (granted != loaded) {
                scope.launch { store.save(granted) }
                showToast(
                    "农场空空的，先送你 ${FarmState.MIN_SEED_COST} 金币买种子",
                    ToastKind.INFO,
                )
            } else {
                // 挂机回来时先提醒有哪些作物已经成熟，不用逐块找。
                val matureCount = granted.plots.count {
                    it.isMature(System.currentTimeMillis())
                }
                if (matureCount > 0) {
                    showToast("欢迎回来，$matureCount 块作物已经成熟", ToastKind.SUCCESS)
                }
            }
        }

        val handlePlotClick: (Int) -> Unit = { index ->
            val latest = state
            if (latest != null && index in latest.plots.indices) {
                val plot = latest.plot(index)
                when {
                    plot.isEmpty -> {
                        if (latest.coins < selectedCrop.seedCost) {
                            showToast(
                                "金币不足：${selectedCrop.displayName}种子需要 ${selectedCrop.seedCost} 金币",
                                ToastKind.WARNING,
                            )
                        } else {
                            val next = latest.plant(index, selectedCrop, now)
                            if (next != latest) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            commit(
                                next,
                                "种下${selectedCrop.displayName}，${formatGrowthTime(selectedCrop.growMillis)}后成熟",
                            )
                        }
                    }

                    plot.isMature(now) -> {
                        val crop = plot.crop
                        val gained = crop?.let { latest.harvestPrice(it, now) } ?: 0
                        val bonus = if (latest.harvestBonusActive(now)) "，丰收祭加成" else ""
                        val next = latest.harvest(index, now)
                        val net = next.coins - latest.coins
                        val replanted = next.plot(index).crop != null
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        commit(
                            next,
                            if (replanted) {
                                "收获${crop?.displayName} +$gained$bonus，补种后净 +$net"
                            } else {
                                "收获${crop?.displayName}，+$gained 金币$bonus"
                            },
                        )
                    }

                    !plot.watered -> {
                        val next = latest.water(index, now)
                        if (next != latest) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        commit(next, "浇水成功，成熟时间缩短 20%")
                    }

                    else -> showToast(
                        "还要等 ${formatGrowthTime(plot.remainingMillis(now))}",
                        ToastKind.INFO,
                    )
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
                    onPlantAll = {
                        val next = current.plantAll(selectedCrop, now)
                        val planted = current.plots.count { it.isEmpty } -
                            next.plots.count { it.isEmpty }
                        when {
                            planted > 0 -> {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                commit(next, "一键播种 $planted 块${selectedCrop.displayName}")
                            }

                            current.plots.none { it.isEmpty } ->
                                showToast("没有可播种的空地", ToastKind.INFO)

                            else -> showToast(
                                "金币不足：${selectedCrop.displayName}种子需要 " +
                                    "${selectedCrop.seedCost} 金币",
                                ToastKind.WARNING,
                            )
                        }
                    },
                    onWaterAll = {
                        val next = current.waterAll(now)
                        if (next != current) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        commit(
                            next,
                            if (next == current) "没有需要浇水的作物" else "已为全部作物浇水",
                            if (next == current) ToastKind.INFO else ToastKind.SUCCESS,
                        )
                    },
                    onHarvestAll = {
                        val next = current.harvestAll(now)
                        if (next != current) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        val gained = next.coins - current.coins
                        val matureCount = current.plots.count { it.isMature(now) }
                        val replanted = current.plots.indices.count { index ->
                            current.plot(index).isMature(now) && next.plot(index).crop != null
                        }
                        commit(
                            next,
                            when {
                                next == current -> "还没有成熟的作物"
                                replanted > 0 ->
                                    "收获 $matureCount 块并补种，净 +$gained 金币"
                                else -> "已收获全部成熟作物，+$gained 金币"
                            },
                            if (next == current) ToastKind.INFO else ToastKind.SUCCESS,
                        )
                    },
                    onToggleReplant = { enabled ->
                        commit(
                            current.copy(autoReplant = enabled),
                            if (enabled) {
                                "已开启自动补种：收获后直接种回同种作物"
                            } else {
                                "已关闭自动补种"
                            },
                            ToastKind.INFO,
                        )
                    },
                    onExpand = {
                        val expanded = current.expand()
                        val next = expanded.starterGrantIfNeeded()
                        val rescued = next != expanded
                        val kind = when {
                            expanded != current -> ToastKind.SUCCESS
                            current.isFullyExpanded -> ToastKind.INFO
                            else -> ToastKind.WARNING
                        }
                        if (expanded != current) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        commit(
                            next,
                            when {
                                expanded != current ->
                                    "开垦成功：农场扩大到 ${next.gridSize}×${next.gridSize}" +
                                        if (rescued) {
                                            "，并送你 ${FarmState.MIN_SEED_COST} 金币买种子"
                                        } else {
                                            ""
                                        }
                                current.isFullyExpanded -> "所有土地都已开垦"
                                else -> "金币不足：开垦需要 ${current.expansionCost} 金币"
                            },
                            kind,
                        )
                    },
                    onTriggerEvent = {
                        // 读最新的 state，避免极快的连点重复结算同一次事件。
                        val latest = state
                        val result = latest?.rollEvent(now)
                        if (latest == null || result == null) {
                            showToast("下一次事件还没到", ToastKind.INFO)
                        } else {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            val detail = when (result.type) {
                                FarmEventType.RAIN -> {
                                    val count = latest.plots.count {
                                        it.crop != null && !it.isMature(now)
                                    }
                                    "及时雨降临，$count 块作物的等待时间缩短 25%"
                                }
                                FarmEventType.HARVEST_BOON ->
                                    "丰收祭开始，2 小时内收获金币 +50%"
                                FarmEventType.MERCHANT ->
                                    "旅行商人路过，留下 ${latest.merchantBonus} 金币"
                            }
                            commit(result.state, detail, ToastKind.SUCCESS)
                        }
                    },
                    onReset = { showResetDialog = true },
                    onOpenStock = { navigator.openTool("stock") },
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
                ToastPill(text = toastText, kind = toastKind)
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
    onPlantAll: () -> Unit,
    onWaterAll: () -> Unit,
    onHarvestAll: () -> Unit,
    onToggleReplant: (Boolean) -> Unit,
    onExpand: () -> Unit,
    onTriggerEvent: () -> Unit,
    onReset: () -> Unit,
    onOpenStock: () -> Unit,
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
        EventBanner(state = state, now = now, onTrigger = onTriggerEvent)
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
            selectedCrop = selectedCrop,
            onPlantAll = onPlantAll,
            onWaterAll = onWaterAll,
            onHarvestAll = onHarvestAll,
        )
        ReplantToggle(
            enabled = state.autoReplant,
            onToggle = onToggleReplant,
        )
        ExpansionPanel(state = state, onExpand = onExpand)
        AchievementCard(state = state)
        OutlinedButton(
            onClick = onOpenStock,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ShowChart,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "去模拟股市，用农场金币练手",
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Text(
            text = "作物按真实时间生长，离开页面后仍在继续。" +
                "点击地块操作：空地播种，生长中浇水，成熟（金色边框）后收获。" +
                "开启「收获后自动补种」可以收完立刻种回同种作物；" +
                "每两小时可以抽一次农场事件，及时雨、丰收祭和旅行商人轮番出现；" +
                "农场开得越大，旅行商人留下的金币越多。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusCard(state: FarmState, onReset: () -> Unit) {
    // 数字变化时滚动到新值，收获和大额播种更有反馈感。
    val coins by animateIntAsState(targetValue = state.coins, label = "farm-coins")
    val harvests by animateIntAsState(targetValue = state.harvests, label = "farm-harvests")
    val outline = MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatBlock(
                icon = Icons.Outlined.MonetizationOn,
                iconTint = GOLD_COLOR,
                value = coins.toString(),
                label = "金币",
                modifier = Modifier.weight(1f),
            )
            VerticalDivider(modifier = Modifier.height(32.dp), color = outline)
            StatBlock(
                icon = Icons.Outlined.ShoppingBasket,
                iconTint = MaterialTheme.colorScheme.primary,
                value = harvests.toString(),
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
    icon: ImageVector,
    iconTint: Color,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(iconTint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/**
 * 事件栏：冷却结束时邀请玩家抽一次随机事件，丰收祭生效时显示剩余时间。
 *
 * 这里只负责展示和触发，事件抽取与结算都在 [FarmState.rollEvent] 里完成。
 */
@Composable
private fun EventBanner(state: FarmState, now: Long, onTrigger: () -> Unit) {
    val bonusActive = state.harvestBonusActive(now)
    val ready = state.canTriggerEvent(now)

    val icon: ImageVector
    val tint: Color
    val title: String
    val subtitle: String
    when {
        bonusActive -> {
            icon = Icons.Outlined.EmojiEvents
            tint = GOLD_COLOR
            title = "丰收祭进行中"
            subtitle = "收获金币 +50% · 还剩 " +
                formatGrowthTime(state.harvestBonusExpiresAt - now)
        }

        ready -> {
            icon = Icons.Outlined.CardGiftcard
            tint = MaterialTheme.colorScheme.primary
            title = "农场事件"
            subtitle = "有一件新鲜事，点开看看"
        }

        else -> {
            icon = Icons.Outlined.Schedule
            tint = MaterialTheme.colorScheme.onSurfaceVariant
            title = "下一次事件"
            subtitle = "约 ${formatGrowthTime(state.nextEventAt - now)}后"
        }
    }

    val shape = RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = if (ready) {
            tint.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            if (ready) tint.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (ready) {
                    Modifier.clickable(
                        onClickLabel = "查看农场事件",
                        role = Role.Button,
                        onClick = onTrigger,
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (ready) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "查看",
                    style = MaterialTheme.typography.labelMedium,
                    color = tint,
                    fontWeight = FontWeight.SemiBold,
                )
            }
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
        val canAffordSelected = coins >= selectedCrop.seedCost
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
                text = if (canAffordSelected) {
                    "选中后点空地播种"
                } else {
                    "金币不足，先收获或换种子"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (canAffordSelected) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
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
    val shape = RoundedCornerShape(18.dp)
    val container by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        label = "seed-container",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        label = "seed-border",
    )
    Column(
        modifier = Modifier
            .width(124.dp)
            .alpha(if (affordable || selected) 1f else 0.6f)
            .clip(shape)
            .background(container)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, borderColor), shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                bitmap = ImageBitmap.imageResource(crop.matureFrame),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                filterQuality = FilterQuality.None,
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = crop.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "🪙", fontSize = 11.sp)
            Spacer(Modifier.width(3.dp))
            Text(
                text = crop.seedCost.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (affordable) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.ShowChart,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = "净赚 ${crop.netProfit}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = "${formatGrowthTime(crop.growMillis)}·" +
                    "${formatHourlyProfit(crop.profitPerHour)}/时",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp,
                maxLines = 1,
            )
        }
    }
}

/** 每小时净收益保留一位小数，例如 21.7。 */
private fun formatHourlyProfit(value: Float): String {
    val tenths = (value * 10f).roundToInt()
    return "${tenths / 10}.${tenths % 10}"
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
    // 大农场默认按 5×5 的格子大小放大显示；玩家仍可双指缩到 1× 看全图。
    val baseScale = baseFarmViewScale(state.gridSize)
    val maxScale = baseScale * MAX_FARM_VIEW_SCALE
    var viewScale by remember(state.gridSize) { mutableFloatStateOf(baseScale) }
    var viewOffset by remember(state.gridSize) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(Size.Zero) }

    // 开垦或首次进入时把默认视角对准农场中心；大农场放大后不会只看到左上角。
    LaunchedEffect(state.gridSize, viewportSize) {
        if (viewportSize.width > 0f && viewportSize.height > 0f) {
            viewOffset = centeredViewOffset(viewScale, viewportSize)
        }
    }

    val boardTop = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
    val boardMid = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.05f)
    val boardBottom = MaterialTheme.colorScheme.surfaceContainerLow
    val boardBorder = MaterialTheme.colorScheme.outlineVariant
    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(FarmIsoLayout.ASPECT_RATIO)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(boardTop, boardMid, boardBottom)))
            .border(BorderStroke(1.dp, boardBorder), shape),
    ) {
        // 中央柔和的光晕，让立体地块像是被顶光打亮。
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    viewportSize = Size(size.width.toFloat(), size.height.toFloat())
                }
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
                .pointerInput(state.gridSize) {
                    detectFarmGestures(
                        getScale = { viewScale },
                        onZoomPan = { centroid, pan, zoom, viewSize ->
                            val oldScale = viewScale
                            val newScale = (oldScale * zoom)
                                .coerceIn(MIN_FARM_VIEW_SCALE, maxScale)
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
            // 放大查看时只画视口内的地块，几十×几十的大农场也不会逐帧
            // 遍历全部地块；1× 看全图时视口就是整块画布，行为与原来一致。
            val visible = Rect(
                left = -viewOffset.x / viewScale,
                top = -viewOffset.y / viewScale,
                right = (size.width - viewOffset.x) / viewScale,
                bottom = (size.height - viewOffset.y) / viewScale,
            )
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
                    visible = visible,
                )
            }
        }

        // 手势提示常驻在空出来的左下角，新用户也能发现缩放和拖动。
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.TouchApp,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "双指缩放 · 拖动查看",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }

        if (viewScale > MIN_FARM_VIEW_SCALE + 0.01f) {
            val zoomLabel = "${(viewScale * 10).roundToInt() / 10f}×"
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable {
                        viewScale = MIN_FARM_VIEW_SCALE
                        viewOffset = Offset.Zero
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ZoomOutMap,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "$zoomLabel 复原",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

private const val MIN_FARM_VIEW_SCALE = 1f

/** 相对默认视角的最大放大倍率。 */
private const val MAX_FARM_VIEW_SCALE = 3f

/**
 * 大农场的默认视角：保持与 5×5 时相近的格子大小。
 *
 * 3×3 到 5×5 仍按 1× 显示；6×6 起按 `边长 / 5` 放大，玩家一进来就能
 * 看清作物，想纵览全图仍可缩回 1×。
 */
private fun baseFarmViewScale(gridSize: Int): Float =
    maxOf(MIN_FARM_VIEW_SCALE, gridSize / 5f)

/** 用户指定的深色泥土基色。 */
private val SOIL_COLOR = Color(0xFF260808)

/** 金币、「可收获」和警告提示共用的暖金色。 */
private val GOLD_COLOR = Color(0xFFFFC94D)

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
 * 放大查看时的居中偏移：让缩放后的画布中心与视口中心重合。
 *
 * 1× 时返回 [Offset.Zero]；开垦导致默认缩放变化时，玩家会直接看到农场中央，
 * 而不是只看到左上角。新土地分布在整圈外沿，缩回 1× 即可纵览全图。
 */
internal fun centeredViewOffset(scale: Float, viewSize: Size): Offset {
    val safeScale = scale.coerceAtLeast(1f)
    return Offset(
        x = viewSize.width * (1f - safeScale) / 2f,
        y = viewSize.height * (1f - safeScale) / 2f,
    )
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
    visible: Rect? = null,
) {
    val halfWidth = layout.halfTileWidth * (1f - layout.tileGapRatio)
    val halfHeight = layout.halfTileHeight * (1f - layout.tileGapRatio)
    val depth = layout.blockDepth
    // 作物向上伸出、土层向下延伸，裁剪时要留出这部分余量。
    val cullMargin = layout.cropSize + depth

    layout.drawOrder().forEach { index ->
        val column = index % layout.columns
        val row = index / layout.columns
        val centerX = layout.centerX(column, row)
        val centerY = layout.centerY(column, row)
        if (visible != null &&
            (centerX + cullMargin < visible.left ||
                centerX - cullMargin > visible.right ||
                centerY + cullMargin < visible.top ||
                centerY - cullMargin > visible.bottom)
        ) {
            return@forEach
        }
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
                    color = GOLD_COLOR.copy(alpha = 0.35f),
                    style = Stroke(width = 3.dp.toPx()),
                )
                drawPath(
                    face,
                    color = GOLD_COLOR,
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
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LegendItem(color = Color(0xFF7EDC7A), label = "生长进度")
        LegendItem(color = Color(0xFF7EDCFF), label = "已浇水")
        LegendItem(color = GOLD_COLOR, label = "可收获")
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActionRow(
    state: FarmState,
    now: Long,
    selectedCrop: CropType,
    onPlantAll: () -> Unit,
    onWaterAll: () -> Unit,
    onHarvestAll: () -> Unit,
) {
    val emptyCount = state.plots.count { it.isEmpty }
    val plantable = minOf(emptyCount, state.coins / selectedCrop.seedCost)
    val toWater = state.plots.count { it.crop != null && !it.watered && !it.isMature(now) }
    val mature = state.plots.count { it.isMature(now) }
    val compactPadding = PaddingValues(horizontal = 8.dp)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = onPlantAll,
            enabled = emptyCount > 0,
            modifier = Modifier.weight(1f),
            contentPadding = compactPadding,
        ) {
            Icon(
                imageVector = Icons.Outlined.Grass,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (plantable > 0) "播种 · $plantable" else "播种",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
        OutlinedButton(
            onClick = onWaterAll,
            enabled = toWater > 0,
            modifier = Modifier.weight(1f),
            contentPadding = compactPadding,
        ) {
            Icon(
                imageVector = Icons.Outlined.WaterDrop,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (toWater > 0) "浇水 · $toWater" else "浇水",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
        Button(
            onClick = onHarvestAll,
            enabled = mature > 0,
            modifier = Modifier.weight(1f),
            contentPadding = compactPadding,
        ) {
            Icon(
                imageVector = Icons.Outlined.ShoppingBasket,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (mature > 0) "收获 · $mature" else "收获",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ReplantToggle(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(
                            alpha = if (enabled) 0.16f else 0.08f,
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Grass,
                    contentDescription = null,
                    tint = if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "收获后自动补种",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = if (enabled) {
                        "收获收入先扣种子钱，原地重新生长"
                    } else {
                        "收完立刻种回同种作物，适合挂机"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
            )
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
    val missing = (state.expansionCost - state.coins).coerceAtLeast(0)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Grass,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (canExpand) {
                            "开垦土地 ${state.gridSize}×${state.gridSize} → $nextSize×$nextSize"
                        } else {
                            "农场 ${state.gridSize}×${state.gridSize} · 已全部开垦"
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = if (canExpand) {
                            "花 ${state.expansionCost} 金币，新增 $newPlotCount 块地"
                        } else {
                            "全部 ${state.plots.size} 块土地都能种作物了"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (canExpand) {
                    Button(onClick = onExpand) {
                        Text("开垦")
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "已完成",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (canExpand) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = {
                            (state.coins.toFloat() / state.expansionCost).coerceIn(0f, 1f)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.tertiary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (missing > 0) "还差 $missing" else "金币已够",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (missing > 0) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                    )
                }
            }
        }
    }
}

/** 一项农场成就：只由存档里已有的收获次数和农场尺寸推导，不额外写存档。 */
private data class FarmMilestone(
    val title: String,
    val description: String,
    val current: Int,
    val target: Int,
    val progressLabel: String,
) {
    val progress: Float
        get() = if (target <= 0) {
            1f
        } else {
            (current.toFloat() / target).coerceIn(0f, 1f)
        }

    val done: Boolean get() = current >= target
}

private fun farmMilestones(state: FarmState): List<FarmMilestone> {
    fun harvestMilestone(title: String, target: Int): FarmMilestone {
        val shown = state.harvests.coerceAtMost(target)
        return FarmMilestone(
            title = title,
            description = "累计收获 $target 次",
            current = state.harvests,
            target = target,
            progressLabel = "$shown/$target 次",
        )
    }

    fun landMilestone(title: String, targetSize: Int): FarmMilestone {
        val start = FarmState.MIN_GRID_SIZE
        return FarmMilestone(
            title = title,
            description = "农场扩到 $targetSize×$targetSize",
            current = state.gridSize - start,
            target = targetSize - start,
            progressLabel = "当前 ${state.gridSize}×${state.gridSize}",
        )
    }

    return listOf(
        harvestMilestone("第一桶金", 1),
        harvestMilestone("熟练农夫", 50),
        harvestMilestone("丰收达人", 200),
        harvestMilestone("四季守望", 1000),
        landMilestone("小有田地", 4),
        landMilestone("十亩良田", 10),
        landMilestone("庄园主", 20),
        landMilestone("全图开垦", FarmState.MAX_GRID_SIZE),
    )
}

@Composable
private fun AchievementCard(state: FarmState) {
    val milestones = farmMilestones(state)
    val doneCount = milestones.count { it.done }
    val next = milestones.firstOrNull { !it.done }
    var expanded by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(GOLD_COLOR.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EmojiEvents,
                        contentDescription = null,
                        tint = GOLD_COLOR,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "农场成就 $doneCount/${milestones.size}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = next?.let { "下一个：${it.title} · ${it.progressLabel}" }
                            ?: "全部成就已达成",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (expanded) "收起" else "查看",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            LinearProgressIndicator(
                progress = { next?.progress ?: 1f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
                color = GOLD_COLOR,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    milestones.forEach { milestone ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (milestone.done) {
                                            GOLD_COLOR.copy(alpha = 0.20f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (milestone.done) "✓" else "·",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (milestone.done) {
                                        GOLD_COLOR
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.width(9.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = milestone.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (milestone.done) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    },
                                )
                                Text(
                                    text = milestone.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (milestone.done) "已达成" else milestone.progressLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (milestone.done) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 提示类型，决定图标和强调色。 */
private enum class ToastKind { SUCCESS, INFO, WARNING }

@Composable
private fun ToastPill(text: String, kind: ToastKind) {
    val (icon, tint) = when (kind) {
        ToastKind.SUCCESS -> Icons.Outlined.CheckCircle to Color(0xFF6FE38C)
        ToastKind.INFO -> Icons.Outlined.Info to Color(0xFF7EDCFF)
        ToastKind.WARNING -> Icons.Outlined.ErrorOutline to GOLD_COLOR
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.Black.copy(alpha = 0.92f),
        contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        shadowElevation = 8.dp,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(text = text, style = MaterialTheme.typography.labelMedium)
        }
    }
}