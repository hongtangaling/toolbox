package com.al.jmsearcher.tools.entertainment.stock

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.TrendingDown
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.tools.entertainment.farm.FarmStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 红涨绿跌，和国内行情软件的习惯一致。 */
private val UP_COLOR = Color(0xFFFF6B6B)
private val DOWN_COLOR = Color(0xFF4ECB71)
private val GOLD_COLOR = Color(0xFFFFC94D)

/**
 * 模拟股市：用农场金币体验股票、基金、转债与期货。
 *
 * 价格完全由时间确定性生成，不联网也不接真实行情；持仓存在自己的
 * DataStore，现金则直接读写农场存档，所以两个工具共用同一笔金币。
 */
object StockTool : Tool {

    override val metadata = ToolMetadata(
        id = "stock",
        name = "模拟股市",
        description = "用农场金币模拟买卖股票、基金、转债与期货，价格随机生成，不涉及真实交易",
        category = ToolCategory.ENTERTAINMENT,
        icon = Icons.Outlined.ShowChart,
        keywords = listOf(
            "stock", "share", "trade", "invest", "fund", "etf", "bond", "futures",
            "股票", "股市", "炒股", "基金", "转债", "期货", "模拟", "投资", "理财",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val context = LocalContext.current
        val farmStore = remember(context) { FarmStore(context) }
        val stockStore = remember(context) { StockStore(context) }
        val scope = rememberCoroutineScope()
        val haptics = LocalHapticFeedback.current

        var stockState by remember { mutableStateOf<StockState?>(null) }
        var coins by remember { mutableStateOf<Int?>(null) }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var selectedId by remember { mutableStateOf(StockAsset.ETF_300.id) }
        var category by remember { mutableStateOf<AssetCategory?>(null) }
        var showInfo by remember { mutableStateOf(false) }
        var toastText by remember { mutableStateOf("") }
        var toastKind by remember { mutableStateOf(ToastKind.INFO) }
        var toastVisible by remember { mutableStateOf(false) }
        var toastId by remember { mutableIntStateOf(0) }

        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1_000L)
            }
        }

        LaunchedEffect(Unit) {
            stockState = stockStore.load()
            coins = farmStore.load().coins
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

        fun commitTrade(result: TradeResult, success: String, failure: String) {
            if (!result.executed) {
                showToast(failure, ToastKind.WARNING)
                return
            }
            stockState = result.state
            coins = ((coins ?: 0) + result.coinDelta).coerceAtLeast(0)
            scope.launch {
                stockStore.save(result.state)
                // 先读最新的农场存档再改金币，避免覆盖农场里的作物进度。
                val farm = farmStore.load()
                val nextCoins = (farm.coins + result.coinDelta).coerceAtLeast(0)
                farmStore.save(farm.copy(coins = nextCoins))
                coins = nextCoins
            }
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showToast(success, ToastKind.SUCCESS)
        }

        val currentState = stockState
        val currentCoins = coins
        Box(modifier = modifier.fillMaxSize()) {
            if (currentState == null || currentCoins == null) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                val selectedAsset = StockAsset.fromId(selectedId) ?: StockAsset.ETF_300
                StockContent(
                    state = currentState,
                    coins = currentCoins,
                    now = now,
                    selectedAsset = selectedAsset,
                    category = category,
                    onSelectAsset = { selectedId = it.id },
                    onSelectCategory = { category = it },
                    onToggleInfo = { showInfo = true },
                    onOpenFarm = { navigator.openTool("farm") },
                    onBuy = { quantity ->
                        val price = selectedAsset.priceAt(now)
                        val cost = selectedAsset.buyCost(quantity, price)
                        val result = currentState.buy(
                            asset = selectedAsset,
                            quantity = quantity,
                            price = price,
                            availableCoins = currentCoins,
                        )
                        commitTrade(
                            result = result,
                            success = "买入 ${result.quantity}${selectedAsset.unit}" +
                                "${selectedAsset.displayName}，花费 ${-result.coinDelta} 金币",
                            failure = "可用资金不足，需要 $cost 金币",
                        )
                    },
                    onSell = { quantity ->
                        val price = selectedAsset.priceAt(now)
                        val result = currentState.sell(
                            asset = selectedAsset,
                            quantity = quantity,
                            price = price,
                        )
                        commitTrade(
                            result = result,
                            success = "卖出 ${result.quantity}${selectedAsset.unit}" +
                                "${selectedAsset.displayName}，到账 ${result.coinDelta} 金币",
                            failure = "没有可卖出的持仓",
                        )
                    },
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

        if (showInfo) {
            AlertDialog(
                onDismissRequest = { showInfo = false },
                title = { Text("模拟盘说明") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "这是纯模拟盘：价格由确定性随机曲线生成，与真实行情无关，" +
                                "不构成任何投资建议。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "所有资金都是农场金币，不接入证券账户，不涉及真实资金或交易。" +
                                "可用资金就是农场里的金币，赚了能拿回去开垦，亏了要多种几轮。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "覆盖品种：A 股、科创板、港股、美股、ETF、QDII、可转债、" +
                                "商品期货（3× 杠杆）、黄金 ETF、公募 REITs。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "简化规则：1 股 / 1 份 / 1 张 / 1 手起买，手续费 0.1%；" +
                                "期货按保证金交易，最多亏光保证金，不追加资金。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "未开放：期权、外汇保证金、融资融券。国内没有面向散户的合规" +
                                "外汇保证金平台，境外平台多为不受监管的对赌盘，请勿参与。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "风险从低到高：货币基金 / 国债逆回购 < 债券基金 < " +
                                "A 股、ETF、可转债 < 港股 / QDII < 期货 < 期权 / 境外外汇保证金。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showInfo = false }) {
                        Text("知道了")
                    }
                },
            )
        }
    }
}

@Composable
private fun StockContent(
    state: StockState,
    coins: Int,
    now: Long,
    selectedAsset: StockAsset,
    category: AssetCategory?,
    onSelectAsset: (StockAsset) -> Unit,
    onSelectCategory: (AssetCategory?) -> Unit,
    onToggleInfo: () -> Unit,
    onOpenFarm: () -> Unit,
    onBuy: (Int) -> Unit,
    onSell: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val marketValue = state.marketValue(now)
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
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
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AccountCard(
            coins = coins,
            marketValue = marketValue,
            unrealized = state.unrealizedPnl(now),
            onInfo = onToggleInfo,
            onOpenFarm = onOpenFarm,
        )
        AssetDetailCard(
            asset = selectedAsset,
            now = now,
            holding = state.holding(selectedAsset),
            coins = coins,
            onBuy = onBuy,
            onSell = onSell,
        )
        CategoryFilter(selected = category, onSelect = onSelectCategory)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val assets = StockAsset.entries.filter {
                category == null || it.category == category
            }
            assets.forEach { asset ->
                MarketRow(
                    asset = asset,
                    now = now,
                    quantity = state.quantity(asset),
                    selected = asset == selectedAsset,
                    onClick = { onSelectAsset(asset) },
                )
            }
        }
        HoldingsSection(
            state = state,
            now = now,
            onSelect = { asset ->
                onSelectAsset(asset)
                // 持仓在列表最底部，选中后回到顶部，直接看到该品种详情。
                scope.launch { scrollState.animateScrollTo(0) }
            },
        )
        Text(
            "价格由随机曲线实时生成，仅用于模拟练习，不接入真实行情。" +
                "可用资金与农场金币是同一笔钱，交易结果会同步写回农场存档。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AccountCard(
    coins: Int,
    marketValue: Int,
    unrealized: Int,
    onInfo: () -> Unit,
    onOpenFarm: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AccountBalance,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "模拟账户",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "金币计价 · 不接真实行情",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onInfo, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "模拟盘说明",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                MoneyStat(
                    label = "可用资金",
                    value = coins.toString(),
                    tint = GOLD_COLOR,
                    modifier = Modifier.weight(1f),
                )
                MoneyStat(
                    label = "持仓市值",
                    value = marketValue.toString(),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                MoneyStat(
                    label = "总资产",
                    value = (coins + marketValue).toString(),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "持仓盈亏 ${formatSignedCoins(unrealized)} 金币",
                    style = MaterialTheme.typography.labelMedium,
                    color = pnlColor(unrealized),
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpenFarm) {
                    Text("去农场赚金币")
                }
            }
        }
    }
}

@Composable
private fun MoneyStat(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun AssetDetailCard(
    asset: StockAsset,
    now: Long,
    holding: StockHolding?,
    coins: Int,
    onBuy: (Int) -> Unit,
    onSell: (Int) -> Unit,
) {
    val price = asset.priceAt(now)
    val change = asset.changePercent(now)
    val quantity = holding?.quantity ?: 0
    val maxBuy = asset.maxBuyQuantity(coins, price)
    val canBuyOne = coins >= asset.buyCost(1, price)
    val canBuyTen = coins >= asset.buyCost(10, price)
    val pnl = holding?.unrealizedPnl(asset, price) ?: 0
    val compactPadding = PaddingValues(horizontal = 4.dp)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = asset.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${asset.ticker} · ${asset.market}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${formatPrice(price)} 金币",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (change >= 0) {
                                Icons.Outlined.TrendingUp
                            } else {
                                Icons.Outlined.TrendingDown
                            },
                            contentDescription = null,
                            tint = changeColor(change),
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = "${formatPercent(change)} · 24h",
                            style = MaterialTheme.typography.labelSmall,
                            color = changeColor(change),
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(text = asset.category.label)
                Tag(
                    text = "风险 ${asset.riskLabel}",
                    color = if (asset.riskLabel == "高" || asset.riskLabel == "极高") {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (asset.leverage > 1) {
                    Tag(
                        text = "${asset.leverage}× 杠杆",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            PriceChart(
                asset = asset,
                now = now,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp),
            )

            if (holding != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "持有 ${quantity}${asset.unit} · 成本 " +
                            formatPrice(holding.avgPrice),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "浮动 ${formatSignedCoins(pnl)} 金币",
                        style = MaterialTheme.typography.labelSmall,
                        color = pnlColor(pnl),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Text(
                    text = "暂无持仓，买入后在这里看浮动盈亏",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = "1 ${asset.unit}约 ${formatPrice(price * asset.marginRatio)} 金币" +
                    " · 手续费 0.1%" +
                    if (asset.leverage > 1) " · 杠杆放大盈亏，可能亏光保证金" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onBuy(1) },
                    enabled = canBuyOne,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("买 1", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onBuy(10) },
                    enabled = canBuyTen,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("买 10", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { onBuy(maxBuy) },
                    enabled = maxBuy > 0,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("买满", style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onSell(1) },
                    enabled = quantity >= 1,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("卖 1", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onSell(10) },
                    enabled = quantity >= 10,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("卖 10", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { onSell(quantity) },
                    enabled = quantity > 0,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("全卖", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.12f),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
private fun PriceChart(asset: StockAsset, now: Long, modifier: Modifier = Modifier) {
    // 每分钟重新采样一次即可；价格曲线本身是连续的。
    val points = remember(asset, now / 60_000L) {
        val end = now
        val start = end - 4 * 60 * 60_000L
        List(49) { index ->
            asset.priceAt(start + index * 5 * 60_000L)
        }
    }
    val lineColor = if ((points.lastOrNull() ?: 0.0) >= (points.firstOrNull() ?: 0.0)) {
        UP_COLOR
    } else {
        DOWN_COLOR
    }
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val minValue = points.minOrNull() ?: return@Canvas
        val maxValue = points.maxOrNull() ?: return@Canvas
        val span = (maxValue - minValue).coerceAtLeast(0.000001)
        val stepX = width / (points.size - 1).coerceAtLeast(1)

        fun yOf(value: Double): Float =
            (height * 0.1 + (1.0 - (value - minValue) / span) * height * 0.8).toFloat()

        drawLine(
            color = gridColor,
            start = Offset(0f, height / 2f),
            end = Offset(width, height / 2f),
            strokeWidth = 1f,
        )

        val line = Path()
        points.forEachIndexed { index, value ->
            val x = stepX * index
            val y = yOf(value)
            if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(width, height)
            lineTo(0f, height)
            close()
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(
                listOf(lineColor.copy(alpha = 0.25f), Color.Transparent),
            ),
        )
        drawPath(
            path = line,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )
        val lastY = yOf(points.last())
        drawCircle(
            color = lineColor,
            radius = 3.dp.toPx(),
            center = Offset(width - 2.dp.toPx(), lastY),
        )
    }
}

@Composable
private fun CategoryFilter(
    selected: AssetCategory?,
    onSelect: (AssetCategory?) -> Unit,
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text("全部") },
        )
        AssetCategory.entries.forEach { category ->
            FilterChip(
                selected = selected == category,
                onClick = { onSelect(category) },
                label = { Text(category.label) },
            )
        }
    }
}

@Composable
private fun MarketRow(
    asset: StockAsset,
    now: Long,
    quantity: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val price = asset.priceAt(now)
    val change = asset.changePercent(now)
    val shape = RoundedCornerShape(14.dp)
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            if (selected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = asset.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = asset.market,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "${asset.ticker} · ${asset.category.label}" +
                        if (quantity > 0) " · 持有 $quantity" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatPrice(price),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = formatPercent(change),
                    style = MaterialTheme.typography.labelSmall,
                    color = changeColor(change),
                )
            }
        }
    }
}

@Composable
private fun HoldingsSection(
    state: StockState,
    now: Long,
    onSelect: (StockAsset) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "我的持仓",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "已实现 ${formatSignedCoins(state.realizedCoins)} 金币",
                style = MaterialTheme.typography.labelSmall,
                color = pnlColor(state.realizedCoins),
            )
        }
        if (state.holdings.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = "还没有持仓，从上面的行情里挑一个品种试试",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            state.holdings.values
                .sortedBy { it.assetId }
                .forEach { holding ->
                    val asset = StockAsset.fromId(holding.assetId) ?: return@forEach
                    val price = asset.priceAt(now)
                    val pnl = holding.unrealizedPnl(asset, price)
                    Surface(
                        onClick = { onSelect(asset) },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = asset.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${holding.quantity}${asset.unit} · 成本 " +
                                        formatPrice(holding.avgPrice) +
                                        " · 市值 ${holding.marketValue(asset, price)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = formatSignedCoins(pnl),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = pnlColor(pnl),
                                )
                                Text(
                                    text = "浮动盈亏",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
        }
    }
}

private fun pnlColor(value: Int): Color =
    when {
        value > 0 -> UP_COLOR
        value < 0 -> DOWN_COLOR
        else -> Color.Unspecified
    }

private fun changeColor(change: Double): Color =
    when {
        change > 0.0 -> UP_COLOR
        change < 0.0 -> DOWN_COLOR
        else -> Color.Unspecified
    }

private enum class ToastKind { SUCCESS, INFO, WARNING }

@Composable
private fun ToastPill(text: String, kind: ToastKind) {
    val (icon, tint) = when (kind) {
        ToastKind.SUCCESS -> Icons.Outlined.CheckCircle to Color(0xFF6FE38C)
        ToastKind.INFO -> Icons.Outlined.Info to Color(0xFF7EDCFF)
        ToastKind.WARNING -> Icons.Outlined.ErrorOutline to Color(0xFFFFC94D)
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
            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}