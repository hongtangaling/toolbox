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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** 红涨绿跌，和国内行情软件的习惯一致。 */
private val UP_COLOR = Color(0xFFFF6B6B)
private val DOWN_COLOR = Color(0xFF4ECB71)
private val GOLD_COLOR = Color(0xFFFFC94D)
private val MA10_COLOR = Color(0xFF9FB4FF)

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
        var pendingOrder by remember { mutableStateOf<PendingOrder?>(null) }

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
                    onRequestBuy = { quantity ->
                        val price = selectedAsset.priceAt(now)
                        val cost = selectedAsset.buyCost(quantity, price)
                        when {
                            quantity <= 0 ->
                                showToast("没有可买入的数量", ToastKind.WARNING)
                            cost > currentCoins ->
                                showToast("可用资金不足，需要 $cost 金币", ToastKind.WARNING)
                            else -> pendingOrder = PendingOrder.buy(
                                asset = selectedAsset,
                                quantity = quantity,
                                price = price,
                                coins = currentCoins,
                                now = now,
                            )
                        }
                    },
                    onRequestSell = { quantity ->
                        val holding = currentState.holding(selectedAsset)
                        val day = beijingDayIndex(now)
                        val sellable = holding?.sellable(selectedAsset, day) ?: 0
                        when {
                            holding == null || sellable <= 0 -> showToast(
                                if (holding != null && selectedAsset.tPlusOne) {
                                    "今日买入的持仓明天才能卖出（T+1）"
                                } else {
                                    "没有可卖出的持仓"
                                },
                                ToastKind.WARNING,
                            )
                            quantity <= 0 ->
                                showToast("没有可卖出的数量", ToastKind.WARNING)
                            else -> pendingOrder = PendingOrder.sell(
                                asset = selectedAsset,
                                holding = holding,
                                quantity = quantity.coerceAtMost(sellable),
                                price = selectedAsset.priceAt(now),
                                coins = currentCoins,
                                now = now,
                            )
                        }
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
                            "交易时段：A 股和港股为周一至周五的日盘，美股按北京时间" +
                                " 21:30–次日 04:00 模拟。休市时价格停在最近收盘价，" +
                                "下单按最近收盘价模拟成交（盘后）。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "规则：1 股 / 1 份 / 1 张 / 1 手起买，佣金 0.1%；A 股卖出另收" +
                                " 0.05% 印花税。A 股、股票 ETF、REITs 为 T+1，当天买入次日" +
                                "才能卖出；跨境 ETF、转债、黄金 ETF、港股、美股与期货为 T+0。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "涨跌停：A 股、股票 ETF、黄金 ETF、REITs 为 ±10%，科创板与转债" +
                                " 为 ±20%，港股、美股与期货不设限。期货按保证金交易，" +
                                "最多亏光保证金，不追加资金。",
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

        pendingOrder?.let { order ->
            OrderConfirmDialog(
                order = order,
                onDismiss = { pendingOrder = null },
                onConfirm = {
                    pendingOrder = null
                    val state = stockState
                    val available = coins
                    if (state == null || available == null) {
                        showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                    } else {
                        val time = System.currentTimeMillis()
                        val result = if (order.isBuy) {
                            state.buy(
                                asset = order.asset,
                                quantity = order.quantity,
                                price = order.price,
                                availableCoins = available,
                                timeMillis = time,
                            )
                        } else {
                            state.sell(
                                asset = order.asset,
                                quantity = order.quantity,
                                price = order.price,
                                timeMillis = time,
                            )
                        }
                        commitTrade(
                            result = result,
                            success = if (order.isBuy) {
                                "买入 ${result.quantity}${order.asset.unit}" +
                                    "${order.asset.displayName}，花费 " +
                                    "${-result.coinDelta} 金币"
                            } else {
                                "卖出 ${result.quantity}${order.asset.unit}" +
                                    "${order.asset.displayName}，到账 " +
                                    "${result.coinDelta} 金币"
                            },
                            failure = if (order.isBuy) "可用资金不足" else "没有可卖出的持仓",
                        )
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
    onRequestBuy: (Int) -> Unit,
    onRequestSell: (Int) -> Unit,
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
            dayPnl = state.dayPnl(now),
            costBasis = state.costBasis(),
            onInfo = onToggleInfo,
            onOpenFarm = onOpenFarm,
        )
        MarketOverview(now = now)
        AssetDetailCard(
            asset = selectedAsset,
            now = now,
            holding = state.holding(selectedAsset),
            coins = coins,
            onRequestBuy = onRequestBuy,
            onRequestSell = onRequestSell,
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
        TradeHistorySection(history = state.history, now = now)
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
    dayPnl: Int,
    costBasis: Int,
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "今日盈亏 ${formatSignedCoins(dayPnl)} 金币",
                        style = MaterialTheme.typography.labelMedium,
                        color = pnlColor(dayPnl),
                        fontWeight = FontWeight.SemiBold,
                    )
                    val returnPercent = if (costBasis > 0) {
                        unrealized.toDouble() / costBasis * 100.0
                    } else {
                        0.0
                    }
                    Text(
                        text = "持仓盈亏 ${formatSignedCoins(unrealized)} 金币 · " +
                            formatPercent(returnPercent),
                        style = MaterialTheme.typography.labelSmall,
                        color = pnlColor(unrealized),
                    )
                }
                TextButton(onClick = onOpenFarm) {
                    Text("去农场赚金币")
                }
            }
        }
    }
}

@Composable
private fun MarketOverview(now: Long) {
    val changes = StockAsset.entries.map { it.changePercent(now) }
    val average = changes.average()
    val up = changes.count { it > 0.005 }
    val down = changes.count { it < -0.005 }
    val flat = changes.size - up - down
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.ShowChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "模拟综合指数",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "覆盖 ${changes.size} 个品种 · 较昨收",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatPercent(average),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = changeColor(average),
                )
                Text(
                    text = "$up 涨 · $down 跌 · $flat 平",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
    onRequestBuy: (Int) -> Unit,
    onRequestSell: (Int) -> Unit,
) {
    val price = asset.priceAt(now)
    val change = asset.changePercent(now)
    val stats = asset.dayStats(now)
    val marketState = asset.marketState(now)
    val dayIndex = beijingDayIndex(now)
    val quantity = holding?.quantity ?: 0
    val sellable = holding?.sellable(asset, dayIndex) ?: 0
    val maxBuy = asset.maxBuyQuantity(coins, price)
    val canBuyOne = coins >= asset.buyCost(1, price)
    val canBuyTen = coins >= asset.buyCost(10, price)
    val pnl = holding?.unrealizedPnl(asset, price) ?: 0
    val compactPadding = PaddingValues(horizontal = 4.dp)
    val phaseColor = when (marketState.phase) {
        MarketPhase.OPEN -> DOWN_COLOR
        MarketPhase.LUNCH -> GOLD_COLOR
        MarketPhase.CLOSED, MarketPhase.WEEKEND ->
            MaterialTheme.colorScheme.onSurfaceVariant
    }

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
                        text = "${asset.priceText(price)} 金币",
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
                            text = "${formatPercent(change)} · 较昨收",
                            style = MaterialTheme.typography.labelSmall,
                            color = changeColor(change),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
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
                if (asset.tPlusOne) {
                    Tag(text = "T+1", color = GOLD_COLOR)
                }
                if (asset.dailyLimit > 0) {
                    Tag(
                        text = "涨跌停 ±${(asset.dailyLimit * 100).toInt()}%",
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(phaseColor, CircleShape),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${asset.exchange.label} · ${marketState.phase.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = phaseColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = marketState.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!marketState.isOpen) {
                    Text(
                        text = "休市期间按最近收盘价模拟成交（盘后）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuoteStat(
                    label = "今开",
                    value = asset.priceText(stats.open),
                    modifier = Modifier.weight(1f),
                )
                QuoteStat(
                    label = "昨收",
                    value = asset.priceText(stats.prevClose),
                    modifier = Modifier.weight(1f),
                )
                QuoteStat(
                    label = "最高",
                    value = asset.priceText(stats.high),
                    modifier = Modifier.weight(1f),
                )
                QuoteStat(
                    label = "最低",
                    value = asset.priceText(stats.low),
                    modifier = Modifier.weight(1f),
                )
            }

            PriceChart(
                asset = asset,
                now = now,
                modifier = Modifier.fillMaxWidth(),
            )

            if (holding != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "持有 ${quantity}${asset.unit} · 成本 " +
                                asset.priceText(holding.avgPrice) +
                                if (sellable < quantity) " · 可卖 $sellable" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (sellable < quantity) {
                            Text(
                                text = "今日买入的 ${quantity - sellable}${asset.unit} " +
                                    "T+1，明天可卖",
                                style = MaterialTheme.typography.labelSmall,
                                color = GOLD_COLOR,
                            )
                        }
                    }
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
                text = buildString {
                    append("1 ${asset.unit}约 ")
                    append(asset.priceText(price * asset.marginRatio))
                    append(" 金币 · 佣金 0.1%")
                    if (asset.stampDutyApplicable) append(" · 卖出印花税 0.05%")
                    if (asset.dailyLimit > 0.0) {
                        append(" · 涨跌停 ±${(asset.dailyLimit * 100).toInt()}%")
                    }
                    if (asset.leverage > 1) {
                        append(" · 杠杆放大盈亏，可能亏光保证金")
                    }
                    append(" · 振幅 ")
                    append(formatUnsignedPercent(stats.amplitudePercent))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onRequestBuy(1) },
                    enabled = canBuyOne,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("买 1", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onRequestBuy(10) },
                    enabled = canBuyTen,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("买 10", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { onRequestBuy(maxBuy) },
                    enabled = maxBuy > 0,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("买满", style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onRequestSell(1) },
                    enabled = sellable >= 1,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("卖 1", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onRequestSell(10) },
                    enabled = sellable >= 10,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("卖 10", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { onRequestSell(sellable) },
                    enabled = sellable > 0,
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
private fun SessionChart(asset: StockAsset, now: Long, modifier: Modifier = Modifier) {
    // 每分钟重新采样一次即可；价格曲线本身是连续的。
    val minuteKey = now / 60_000L
    val marketState = remember(asset, minuteKey) { asset.marketState(now) }
    val prevClose = remember(asset, minuteKey) { asset.previousClosePrice(now) }
    val points = remember(asset, minuteKey) {
        val start = marketState.dayStart
        val end = maxOf(start, if (now < marketState.dayEnd) now else marketState.dayEnd)
        List(121) { index ->
            asset.priceAt(start + (end - start) * index / 120)
        }
    }
    val lineColor = if ((points.lastOrNull() ?: prevClose) >= prevClose) {
        UP_COLOR
    } else {
        DOWN_COLOR
    }
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val width = size.width
            val height = size.height
            val minValue = minOf(points.minOrNull() ?: return@Canvas, prevClose)
            val maxValue = maxOf(points.maxOrNull() ?: return@Canvas, prevClose)
            val span = (maxValue - minValue).coerceAtLeast(0.000001)
            val stepX = width / (points.size - 1).coerceAtLeast(1)

            fun yOf(value: Double): Float =
                (height * 0.1 + (1.0 - (value - minValue) / span) * height * 0.8).toFloat()

            // 昨收虚线，方便一眼看出今天在昨收上方还是下方。
            val prevY = yOf(prevClose)
            drawLine(
                color = gridColor,
                start = Offset(0f, prevY),
                end = Offset(width, prevY),
                strokeWidth = 1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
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
        Spacer(Modifier.height(3.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "分时",
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${formatClock(marketState.dayStart)} - " +
                    formatClock(if (now < marketState.dayEnd) now else marketState.dayEnd),
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
        }
    }
}

/** 详情卡里的图表模式。 */
private enum class ChartMode(val label: String) {
    TIME("分时"),
    DAY("日K"),
    WEEK("周K"),
}

@Composable
private fun PriceChart(asset: StockAsset, now: Long, modifier: Modifier = Modifier) {
    var mode by remember(asset.id) { mutableStateOf(ChartMode.TIME) }
    val minuteKey = now / 60_000L
    val bars = remember(asset, mode, minuteKey) {
        when (mode) {
            ChartMode.DAY -> asset.dailyBars(now, 40)
            ChartMode.WEEK -> asset.weeklyBars(now, 24)
            ChartMode.TIME -> emptyList()
        }
    }
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChartMode.entries.forEach { item ->
                val selected = item == mode
                TextButton(
                    onClick = { mode = item },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp),
                ) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (mode != ChartMode.TIME) {
                Text(
                    text = "MA5",
                    style = MaterialTheme.typography.labelSmall,
                    color = GOLD_COLOR,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "MA10",
                    style = MaterialTheme.typography.labelSmall,
                    color = MA10_COLOR,
                )
            }
        }
        when (mode) {
            ChartMode.TIME -> SessionChart(
                asset = asset,
                now = now,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
            )

            ChartMode.DAY, ChartMode.WEEK -> CandleChart(
                bars = bars,
                label = if (mode == ChartMode.DAY) "日K · 40 个交易日" else "周K · 24 周",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
            )
        }
    }
}

@Composable
private fun CandleChart(
    bars: List<DailyBar>,
    label: String,
    modifier: Modifier = Modifier,
) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            if (bars.isEmpty()) return@Canvas
            val minValue = bars.minOf { it.low }
            val maxValue = bars.maxOf { it.high }
            val span = (maxValue - minValue).coerceAtLeast(0.000001)
            val padding = size.height * 0.08f
            val usable = (size.height - padding * 2).coerceAtLeast(1f)
            fun yOf(value: Double): Float =
                (padding + (maxValue - value) / span * usable).toFloat()

            val slot = size.width / bars.size
            val bodyWidth = (slot * 0.58f).coerceAtLeast(1.5f)
            bars.forEachIndexed { index, bar ->
                val centerX = slot * index + slot / 2
                val color = if (bar.isUp) UP_COLOR else DOWN_COLOR
                drawLine(
                    color = color,
                    start = Offset(centerX, yOf(bar.high)),
                    end = Offset(centerX, yOf(bar.low)),
                    strokeWidth = 1f,
                )
                val top = minOf(yOf(bar.open), yOf(bar.close))
                val bottom = maxOf(yOf(bar.open), yOf(bar.close))
                drawRect(
                    color = color,
                    topLeft = Offset(centerX - bodyWidth / 2, top),
                    size = Size(bodyWidth, (bottom - top).coerceAtLeast(1f)),
                )
            }
            drawMovingAverage(bars, period = 5, color = GOLD_COLOR, slot = slot) { yOf(it) }
            drawMovingAverage(bars, period = 10, color = MA10_COLOR, slot = slot) { yOf(it) }
        }
        Spacer(Modifier.height(3.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (bars.isEmpty()) {
                    "暂无数据"
                } else {
                    "${formatDayLabel(bars.first().dayIndex)} - " +
                        formatDayLabel(bars.last().dayIndex)
                },
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
        }
    }
}

private fun DrawScope.drawMovingAverage(
    bars: List<DailyBar>,
    period: Int,
    color: Color,
    slot: Float,
    yOf: (Double) -> Float,
) {
    if (bars.size < period) return
    val path = Path()
    for (index in period - 1 until bars.size) {
        val average = (index - period + 1..index)
            .sumOf { bars[it].close } / period
        val x = slot * index + slot / 2
        val y = yOf(average)
        if (index == period - 1) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path = path, color = color, style = Stroke(width = 1.2.dp.toPx()))
}

/** 把北京时间天数序号格式化成 MM-dd，用于 K 线的起止日期。 */
private fun formatDayLabel(dayIndex: Long): String {
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
    calendar.timeInMillis = dayIndex * DAY_MILLIS - 8 * 3_600_000L
    return String.format(
        Locale.US,
        "%02d-%02d",
        calendar.get(Calendar.MONTH) + 1,
        calendar.get(Calendar.DAY_OF_MONTH),
    )
}

@Composable
private fun QuoteStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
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
private fun MiniChart(asset: StockAsset, now: Long, modifier: Modifier = Modifier) {
    // 迷你走势跟随当前（或最近）交易日，休市时显示当天完整的分时形态，
    // 而不是把 24 小时里大段冻结的价格画成一条直线。
    val minuteKey = now / 60_000L
    val points = remember(asset, minuteKey) {
        val state = asset.marketState(now)
        val start = state.dayStart
        val end = maxOf(start, if (now < state.dayEnd) now else state.dayEnd)
        List(24) { index ->
            asset.priceAt(start + (end - start) * index / 23)
        }
    }
    val change = asset.changePercent(now)
    val tint = when {
        change > 0.0 -> UP_COLOR
        change < 0.0 -> DOWN_COLOR
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Canvas(modifier = modifier) {
        val minValue = points.minOrNull() ?: return@Canvas
        val maxValue = points.maxOrNull() ?: return@Canvas
        val span = (maxValue - minValue).coerceAtLeast(0.000001)
        val stepX = size.width / (points.size - 1).coerceAtLeast(1)
        val path = Path()
        points.forEachIndexed { index, value ->
            val x = stepX * index
            val y = (size.height * 0.08 +
                (1.0 - (value - minValue) / span) * size.height * 0.84).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
        )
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
            MiniChart(
                asset = asset,
                now = now,
                modifier = Modifier
                    .width(52.dp)
                    .height(26.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = asset.priceText(price),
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
                    val costBasis = holding.costBasis(asset)
                    val returnPercent = if (costBasis > 0) {
                        pnl.toDouble() / costBasis * 100.0
                    } else {
                        0.0
                    }
                    val sellable = holding.sellable(asset, beijingDayIndex(now))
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
                                        asset.priceText(holding.avgPrice) +
                                        " · 市值 ${formatCoins(holding.marketValue(asset, price))}" +
                                        if (sellable < holding.quantity) {
                                            " · 可卖 $sellable"
                                        } else {
                                            ""
                                        },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${formatSignedCoins(pnl)} 金币",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = pnlColor(pnl),
                                )
                                Text(
                                    text = "浮动 · ${formatPercent(returnPercent)}",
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

@Composable
private fun TradeHistorySection(history: List<StockTrade>, now: Long) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "成交记录",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "最近 ${history.size} 笔",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (history.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Text(
                    text = "还没有成交，确认买卖后会记录在这里",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            history.take(10).forEach { trade ->
                val asset = StockAsset.fromId(trade.assetId) ?: return@forEach
                val sideColor = if (trade.isBuy) UP_COLOR else DOWN_COLOR
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = sideColor.copy(alpha = 0.15f),
                        ) {
                            Text(
                                text = if (trade.isBuy) "买" else "卖",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = sideColor,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = asset.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Text(
                                text = "${trade.quantity}${asset.unit} @ " +
                                    "${asset.priceText(trade.price)} · " +
                                    formatHistoryTime(trade.timeMillis, now),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "${formatCoins(trade.amount)} 金币",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val totalFee = trade.fee + trade.tax
                            Text(
                                text = if (trade.isBuy) {
                                    "佣金 ${trade.fee}"
                                } else {
                                    "费用 $totalFee"
                                },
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

@Composable
private fun OrderConfirmDialog(
    order: PendingOrder,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (order.isBuy) "确认买入" else "确认卖出") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "${order.asset.displayName} · ${order.asset.ticker}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                OrderRow("委托价格", "${order.asset.priceText(order.price)} 金币")
                OrderRow("成交数量", "${order.quantity}${order.asset.unit}")
                OrderRow("成交金额", "${formatCoins(order.amount)} 金币")
                OrderRow("佣金", "${formatCoins(order.commission)} 金币")
                if (!order.isBuy && order.asset.stampDutyApplicable) {
                    OrderRow("印花税", "${formatCoins(order.tax)} 金币")
                }
                OrderRow(
                    label = if (order.isBuy) "合计支出" else "预计到账",
                    value = "${formatCoins(order.total)} 金币",
                    strong = true,
                )
                OrderRow("成交后可用资金", "${formatCoins(order.afterCoins)} 金币")
                if (order.isAfterHours) {
                    Text(
                        text = "当前为休市时段，将按最近收盘价模拟成交。",
                        style = MaterialTheme.typography.labelSmall,
                        color = GOLD_COLOR,
                    )
                }
                if (order.isBuy && order.asset.tPlusOne) {
                    Text(
                        text = "T+1：今天买入的这部分，明天才能卖出。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(if (order.isBuy) "确认买入" else "确认卖出")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun OrderRow(
    label: String,
    value: String,
    strong: Boolean = false,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/** 下单确认框里展示的委托快照。 */
private data class PendingOrder(
    val asset: StockAsset,
    val isBuy: Boolean,
    val quantity: Int,
    val price: Double,
    val amount: Int,
    val commission: Int,
    val tax: Int,
    /** 买入为支出合计，卖出为预计到账。 */
    val total: Int,
    val afterCoins: Int,
    val isAfterHours: Boolean,
) {
    companion object {
        fun buy(
            asset: StockAsset,
            quantity: Int,
            price: Double,
            coins: Int,
            now: Long,
        ): PendingOrder {
            val amount = asset.buyAmount(quantity, price)
            val commission = asset.buyCommission(quantity, price)
            val total = amount + commission
            return PendingOrder(
                asset = asset,
                isBuy = true,
                quantity = quantity,
                price = price,
                amount = amount,
                commission = commission,
                tax = 0,
                total = total,
                afterCoins = coins - total,
                isAfterHours = !asset.marketState(now).isOpen,
            )
        }

        fun sell(
            asset: StockAsset,
            holding: StockHolding,
            quantity: Int,
            price: Double,
            coins: Int,
            now: Long,
        ): PendingOrder {
            val amount = asset.sellAmount(holding, quantity, price)
            val commission = asset.sellCommission(amount)
            val tax = asset.sellTax(amount)
            val total = (amount - commission - tax).coerceAtLeast(0)
            return PendingOrder(
                asset = asset,
                isBuy = false,
                quantity = quantity,
                price = price,
                amount = amount,
                commission = commission,
                tax = tax,
                total = total,
                afterCoins = coins + total,
                isAfterHours = !asset.marketState(now).isOpen,
            )
        }
    }
}

/** 成交记录的时间：今天只显示时分，更早显示月日与时分。 */
private fun formatHistoryTime(timeMillis: Long, now: Long): String {
    if (beijingDayIndex(timeMillis) == beijingDayIndex(now)) {
        return formatClock(timeMillis)
    }
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
        this.timeInMillis = timeMillis
    }
    val month = calendar.get(Calendar.MONTH) + 1
    val day = calendar.get(Calendar.DAY_OF_MONTH)
    return String.format(Locale.US, "%02d-%02d %s", month, day, formatClock(timeMillis))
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