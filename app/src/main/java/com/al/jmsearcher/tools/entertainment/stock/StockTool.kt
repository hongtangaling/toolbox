package com.al.jmsearcher.tools.entertainment.stock

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TrendingDown
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.tools.entertainment.farm.FarmStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.roundToInt
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** 红涨绿跌，和国内行情软件的习惯一致。 */
private val UP_COLOR = Color(0xFFFF6B6B)
private val DOWN_COLOR = Color(0xFF4ECB71)
private val GOLD_COLOR = Color(0xFFFFC94D)

/**
 * 涨跌竞猜的快捷下注金额：金额随可用金币自动升档。
 *
 * 初始档位是 10 / 50 / 100，金币到 1000 后升到 100 / 500 / 1000，
 * 之后每多一位数再升一档；最高固定为 100 万 / 500 万 / 1000 万，
 * 更大的金额可以用「自定义」输入或「全押」。这样前期能下得起，
 * 后期也不会只剩几个零头可押。
 */
private fun betStakePresets(coins: Int): List<Int> {
    var unit = 10
    var threshold = 1_000
    while (coins >= threshold && unit < 1_000_000) {
        unit *= 10
        threshold *= 10
    }
    return listOf(unit, unit * 5, unit * 10)
}
private val MA10_COLOR = Color(0xFF9FB4FF)
private val BOLL_UPPER_COLOR = Color(0xFFFFA94D)
private val BOLL_LOWER_COLOR = Color(0xFF64B5F6)
private val RSI_COLOR = Color(0xFFB39DDB)
private val MACD_DIF_COLOR = Color(0xFFFFC94D)
private val MACD_DEA_COLOR = Color(0xFF9FB4FF)

/** 模拟股市的四个页面；行情与持仓分开，详情单独成页，避免全部堆在一屏。 */
private enum class StockTab(val label: String, val icon: ImageVector) {
    MARKET("行情", Icons.Outlined.TableChart),
    DETAIL("详情", Icons.Outlined.ShowChart),
    POSITIONS("持仓", Icons.Outlined.AccountBalance),
    NEWS("资讯", Icons.Outlined.Newspaper),
}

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
        description = "用农场金币模拟买卖股票、基金、外汇、期权与逆回购，价格随机生成，不涉及真实交易",
        category = ToolCategory.ENTERTAINMENT,
        icon = Icons.Outlined.ShowChart,
        keywords = listOf(
            "stock", "share", "trade", "invest", "fund", "etf", "bond", "futures",
            "forex", "option", "margin", "repo",
            "股票", "股市", "炒股", "基金", "转债", "期货", "外汇", "期权",
            "融资融券", "B股", "逆回购", "模拟", "投资", "理财",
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
        var showGuide by remember { mutableStateOf(false) }
        var toastText by remember { mutableStateOf("") }
        var toastKind by remember { mutableStateOf(ToastKind.INFO) }
        var toastVisible by remember { mutableStateOf(false) }
        var toastId by remember { mutableIntStateOf(0) }
        var pendingOrder by remember { mutableStateOf<PendingOrder?>(null) }
        var limitTarget by remember { mutableStateOf<LimitOrderTarget?>(null) }
        var conditionTarget by remember { mutableStateOf<ConditionOrderTarget?>(null) }
        var marginTarget by remember { mutableStateOf<MarginTarget?>(null) }
        var showRepay by remember { mutableStateOf(false) }
        var showWatchOnly by remember { mutableStateOf(false) }
        var marketSort by remember { mutableStateOf(MarketSort.DEFAULT) }
        var marketFilter by remember { mutableStateOf(MarketFilter.ALL) }
        var marketQuery by rememberSaveable { mutableStateOf("") }
        var showReport by remember { mutableStateOf(false) }
        var showReset by remember { mutableStateOf(false) }
        var showTradeHistory by remember { mutableStateOf(false) }
        var showAchievements by remember { mutableStateOf(false) }
        var showBetHistory by remember { mutableStateOf(false) }
        var showIpoHistory by remember { mutableStateOf(false) }
        var modifyingOrder by remember { mutableStateOf<StockOrder?>(null) }
        var alertTarget by remember { mutableStateOf<StockAsset?>(null) }
        var trailingTarget by remember { mutableStateOf<StockAsset?>(null) }
        var convertTarget by remember { mutableStateOf<StockAsset?>(null) }
        var putTarget by remember { mutableStateOf<StockAsset?>(null) }
        var stockTabName by rememberSaveable { mutableStateOf(StockTab.MARKET.name) }
        val stockTab = StockTab.entries.firstOrNull { it.name == stockTabName }
            ?: StockTab.MARKET
        var lastEquityMinute by remember { mutableLongStateOf(0L) }
        // 存档写入串行化：撮合、撤单和手动交易可能在同一秒内先后发生。
        val stockMutex = remember { Mutex() }
        val cashMutex = remember { Mutex() }

        fun showToast(text: String, kind: ToastKind = ToastKind.INFO) {
            toastText = text
            toastKind = kind
            toastId++
            toastVisible = true
        }

        fun persistStock() {
            scope.launch {
                stockMutex.withLock {
                    val state = stockState ?: return@withLock
                    stockStore.save(state)
                }
            }
        }

        fun applyCashDelta(delta: Int) {
            if (delta == 0) return
            coins = ((coins ?: 0) + delta).coerceAtLeast(0)
            scope.launch {
                cashMutex.withLock {
                    // 先读最新的农场存档再改金币，避免覆盖农场里的作物进度。
                    val farm = farmStore.load()
                    val nextCoins = (farm.coins + delta).coerceAtLeast(0)
                    farmStore.save(farm.copy(coins = nextCoins))
                    coins = nextCoins
                }
            }
        }

        fun commitTrade(result: TradeResult, success: String, failure: String) {
            if (!result.executed) {
                showToast(failure, ToastKind.WARNING)
                return
            }
            stockState = result.state
            persistStock()
            applyCashDelta(result.coinDelta)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showToast(success, ToastKind.SUCCESS)
        }

        fun applySettlement(settlement: OrderSettlement) {
            if (!settlement.changed) return
            stockState = settlement.state
            persistStock()
            applyCashDelta(settlement.cashDelta)
            if (settlement.fills.isNotEmpty() || settlement.triggers.isNotEmpty()) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            val fillParts = ArrayList<String>()
            settlement.fills.forEach { fill ->
                val asset = StockAsset.fromId(fill.assetId) ?: return@forEach
                fillParts += "${if (fill.isBuy) "买入" else "卖出"} ${asset.displayName} " +
                    "${fill.quantity}${asset.unit}@${asset.priceText(fill.price)}" +
                    if (fill.remaining > 0) {
                        "（盘口深度不足，剩 ${fill.remaining}${asset.unit}继续排队）"
                    } else {
                        ""
                    }
            }
            val triggerParts = ArrayList<String>()
            val trailingParts = ArrayList<String>()
            settlement.triggers.forEach { trigger ->
                val asset = StockAsset.fromId(trigger.assetId) ?: return@forEach
                val arrow = if (trigger.triggerAbove) "涨到" else "跌到"
                val summary = "${asset.displayName} $arrow " +
                    "${asset.priceText(trigger.triggerPrice)}，市价" +
                    (if (trigger.isBuy) "买入" else "卖出") +
                    " ${trigger.quantity}${asset.unit}@" +
                    asset.priceText(trigger.fillPrice)
                if (trigger.isTrailing) trailingParts += summary else triggerParts += summary
            }
            val text = buildString {
                if (trailingParts.isNotEmpty()) {
                    append("追踪止损触发：")
                    append(trailingParts.joinToString("；"))
                }
                if (triggerParts.isNotEmpty()) {
                    if (isNotEmpty()) append("；")
                    append("条件单触发：")
                    append(triggerParts.joinToString("；"))
                }
                if (fillParts.isNotEmpty()) {
                    if (isNotEmpty()) append("；")
                    append("限价委托成交：")
                    append(fillParts.joinToString("；"))
                }
                if (settlement.expired.isNotEmpty()) {
                    if (isNotEmpty()) append("；")
                    val refund = settlement.expired.sumOf { it.frozenCoins }
                    append("${settlement.expired.size} 笔委托未成交已撤单")
                    if (refund > 0) append("，退回 $refund 金币")
                }
            }
            showToast(
                text,
                if (settlement.fills.isEmpty() && settlement.triggers.isEmpty()) {
                    ToastKind.WARNING
                } else {
                    ToastKind.SUCCESS
                },
            )
        }

        /** 按 [quantity] 张把转债转成正股；零股零头折成现金退到可用资金。 */
        fun convertBond(asset: StockAsset, quantity: Int) {
            val state = stockState
            if (state == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return
            }
            val result = state.convertBond(asset, quantity, System.currentTimeMillis())
            val next = result.state
            if (!result.executed || next == null) {
                showToast("转股失败：没有可转股的数量，或不足 1 股", ToastKind.WARNING)
                return
            }
            stockState = next
            persistStock()
            applyCashDelta(result.cash)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val stock = asset.conversionUnderlying
            val unit = stock?.unit ?: "股"
            showToast(
                "转股成功：${result.bonds} 张${asset.displayName} → " +
                    "${result.shares}$unit${stock?.displayName ?: ""}" +
                    if (result.cash > 0) "，零股现金 ${result.cash} 金币" else "",
                ToastKind.SUCCESS,
            )
        }

        /** 在回售窗口内把全部持仓按公告价回售。 */
        fun putBackBond(asset: StockAsset) {
            val state = stockState
            if (state == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return
            }
            val result = state.putBackBond(asset, System.currentTimeMillis())
            val next = result.state
            if (!result.executed || next == null) {
                showToast("回售失败：公告已过期或没有可回售的持仓", ToastKind.WARNING)
                return
            }
            stockState = next
            persistStock()
            applyCashDelta(result.proceeds)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showToast(
                "${asset.displayName} ${result.quantity} 张已回售，" +
                    "到账 ${result.proceeds} 金币",
                ToastKind.SUCCESS,
            )
        }

        /**
         * 押今天（或下一个交易日）模拟综合指数的涨跌。
         *
         * 下注时立即扣除本金，收盘后由 [settleUpkeep] 统一结算；同一时间
         * 只允许一笔等待结算的竞猜。
         */
        fun placeIndexBet(directionUp: Boolean, stake: Int) {
            val state = stockState
            val available = coins
            if (state == null || available == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return
            }
            if (state.activeBet != null) {
                showToast("已有一笔竞猜等待收盘结算", ToastKind.WARNING)
                return
            }
            if (stake <= 0 || stake > available) {
                showToast("金币不足，去农场收一轮再来", ToastKind.WARNING)
                return
            }
            val time = System.currentTimeMillis()
            val day = StockMarket.CN.currentOrNextTradingDay(time)
            if (day == null) {
                showToast("暂时没有可竞猜的交易日", ToastKind.WARNING)
                return
            }
            val next = state.placeIndexBet(
                IndexBet(
                    dayIndex = day.dayIndex,
                    closeTime = day.end,
                    directionUp = directionUp,
                    stake = stake,
                ),
                available,
            )
            if (next === state) {
                showToast("这笔竞猜没能提交，请稍后再试", ToastKind.WARNING)
                return
            }
            stockState = next
            persistStock()
            applyCashDelta(-stake)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showToast(
                "已押 ${if (directionUp) "看涨" else "看跌"} $stake 金币，" +
                    "${formatClock(day.end)} 收盘后按综合指数结算",
                ToastKind.SUCCESS,
            )
        }

        /**
         * 账户日常结算：逆回购计息、融资利息补算、到期期权结算。
         *
         * 每秒都会调用，但只有跨天或真的有持仓到期时才写存档，避免
         * DataStore 被每秒重写。
         */
        fun settleUpkeep(source: StockState, time: Long): StockState {
            var state = source
            var cashDelta = 0
            var risky = false
            val messages = ArrayList<String>()

            val repo = state.settleRepoInterest(time)
            if (repo.changed) {
                state = repo.state
                cashDelta += repo.cashDelta
                if (repo.redemptions.isNotEmpty()) {
                    val parts = repo.redemptions.map { item ->
                        val asset = StockAsset.fromId(item.assetId)
                        val name = asset?.displayName ?: item.assetId
                        "$name ${item.quantity}份 到期，本金 ${item.principal} 金币"
                    }
                    messages += "国债逆回购到期：" + parts.joinToString("；") +
                        if (repo.interest > 0) "；本期利息 +${repo.interest} 金币" else ""
                } else if (repo.interest > 0) {
                    messages += "国债逆回购利息 +${repo.interest} 金币"
                }
            }
            val margin = state.accrueMarginInterest(time)
            if (margin.changed) {
                state = margin.state
                if (margin.interest > 0) {
                    messages += "融资利息 ${margin.interest} 金币已计入负债"
                }
            }
            val shortFee = state.accrueShortInterest(time)
            if (shortFee.changed) {
                state = shortFee.state
                if (shortFee.interest > 0) {
                    messages += "融券费用 ${shortFee.interest} 金币已计入负债"
                }
            }
            val futures = state.settleFutures((coins ?: 0) + cashDelta, time)
            if (futures.changed) {
                state = futures.state
                cashDelta += futures.cashDelta
                val parts = futures.lines.map { line ->
                    val asset = StockAsset.fromId(line.assetId)
                    val name = asset?.displayName ?: line.assetId
                    buildString {
                        if (line.isShort) append("空单 ")
                        append("$name 结算价 ")
                        append(asset?.priceText(line.settlementPrice) ?: line.settlementPrice)
                        append("，盈亏 ${formatSignedCoins(line.pnl)}")
                        if (line.days > 1) append("（补算 ${line.days} 天）")
                        if (line.expired) {
                            append("，合约到期已现金交割")
                        } else if (line.closed) {
                            append("，保证金不足已按结算价强平")
                        }
                    }
                }
                messages += "期货每日结算：" + parts.joinToString("；")
            }
            val options = state.settleExpiredOptions(time)
            if (options.changed) {
                state = options.state
                cashDelta += options.cashDelta
                val parts = options.expired.map { item ->
                    val asset = StockAsset.fromId(item.assetId)
                    val name = asset?.displayName ?: item.assetId
                    val unit = asset?.unit ?: "张"
                    val result = if (item.proceeds > 0) "行权" else "作废"
                    "$name ${item.quantity}$unit $result，到账 ${item.proceeds} 金币"
                }
                messages += "期权到期：" + parts.joinToString("；")
            }
            val dividends = state.settleDividends(time)
            if (dividends.changed) {
                state = dividends.state
                cashDelta += dividends.cashDelta
                if (dividends.payments.isNotEmpty()) {
                    val parts = dividends.payments.map { item ->
                        val asset = StockAsset.fromId(item.assetId)
                        val name = asset?.displayName ?: item.assetId
                        val unit = asset?.unit ?: "份"
                        buildString {
                            append("$name ${item.quantity}$unit 分红 ${item.coins} 金币")
                            if (item.tax > 0) append("（已扣红利税 ${item.tax}）")
                            if (item.bonusShares > 0) append("，送转 ${item.bonusShares}$unit")
                        }
                    }
                    messages += "分红送转：" + parts.joinToString("；")
                }
                if (dividends.shortAdjustments.isNotEmpty()) {
                    val parts = dividends.shortAdjustments.map { item ->
                        val asset = StockAsset.fromId(item.assetId)
                        val name = asset?.displayName ?: item.assetId
                        val unit = asset?.unit ?: "份"
                        buildString {
                            append("$name 应付分红 ${item.owedCoins} 金币")
                            if (item.bonusShares > 0) {
                                append("，负债券数增加 ${item.bonusShares}$unit")
                            }
                        }
                    }
                    messages += "融券除权：" + parts.joinToString("；")
                }
            }
            val cb = state.settleCbEvents(time)
            if (cb.changed) {
                state = cb.state
                cashDelta += cb.cashDelta
                cb.notices.forEach { item ->
                    val asset = StockAsset.fromId(item.assetId)
                    val name = asset?.displayName ?: item.assetId
                    val deadline = formatBeijingDate(item.deadlineDay)
                    messages += if (item.kind == CbEventKind.REDEEM) {
                        "$name 触发强赎：$deadline 收盘按 ${asset?.priceText(item.price) ?: item.price}" +
                            " 元/张赎回，请在此之前卖出或转股"
                    } else {
                        "$name 触发回售：$deadline 收盘前可按 " +
                            "${asset?.priceText(item.price) ?: item.price} 元/张回售"
                    }
                }
                cb.redemptions.forEach { item ->
                    val asset = StockAsset.fromId(item.assetId)
                    val name = asset?.displayName ?: item.assetId
                    messages += "$name ${item.quantity}张 已按 " +
                        "${asset?.priceText(item.price) ?: item.price} 元/张强赎，" +
                        "到账 ${item.proceeds} 金币"
                }
            }
            val bet = state.settleIndexBet(time)
            bet.result?.let { result ->
                state = bet.state
                cashDelta += bet.cashDelta
                val change = formatPercent(result.changePercent)
                messages += when {
                    result.flat -> "指数竞猜平局（$change），退还本金 ${result.payout} 金币"
                    result.won -> "指数竞猜命中！综合指数 $change，" +
                        "返还 ${result.payout} 金币（净赚 ${result.stake}）"
                    else -> "指数竞猜未中：综合指数 $change，${result.stake} 金币本金已扣除"
                }
            }
            val available = (coins ?: 0) + cashDelta
            val forced = state.forceLiquidate(available, time)
            if (forced.happened) {
                state = forced.state
                cashDelta += forced.cashDelta
                risky = true
                val parts = ArrayList<String>()
                if (forced.sold.isNotEmpty()) {
                    parts += "卖出 " + forced.sold.joinToString("、")
                }
                if (forced.covered.isNotEmpty()) {
                    parts += "买券还券 " + forced.covered.joinToString("、")
                }
                messages += "维持担保比例 " +
                    String.format(Locale.US, "%.1f%%", forced.ratio * 100) +
                    "，低于 130% 已强制平仓：" + parts.joinToString("；")
            }
            val ratio = state.maintenanceRatio(available + forced.cashDelta, time)
            if (ratio != null && ratio < MARGIN_WARNING_RATIO) {
                val today = beijingDayIndex(time)
                if (state.riskWarnDay != today) {
                    state = state.copy(riskWarnDay = today)
                    risky = true
                    messages += "维持担保比例 " +
                        String.format(Locale.US, "%.1f%%", ratio * 100) +
                        "，低于追保线 150%，请先还款或去农场赚金币"
                }
            } else if (state.riskWarnDay != 0L) {
                state = state.copy(riskWarnDay = 0L)
            }
            if (state !== source) {
                stockState = state
                persistStock()
                applyCashDelta(cashDelta)
                if (messages.isNotEmpty()) {
                    showToast(
                        messages.joinToString("；"),
                        when {
                            risky -> ToastKind.WARNING
                            cashDelta > 0 -> ToastKind.SUCCESS
                            else -> ToastKind.INFO
                        },
                    )
                }
            }
            return state
        }

        /** 挂限价单；返回 true 表示已成功写入委托列表。 */
        fun placeLimitOrder(
            asset: StockAsset,
            isBuy: Boolean,
            quantity: Int,
            limitPrice: Double,
        ): Boolean {
            val state = stockState
            val available = coins
            if (state == null || available == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return false
            }
            if (asset.isOption || asset.isRepo) {
                showToast("该品种暂不支持限价委托，请直接买卖", ToastKind.WARNING)
                return false
            }
            if (state.orders.size >= MAX_PENDING_ORDERS) {
                showToast("最多同时挂 $MAX_PENDING_ORDERS 笔委托，请先撤单", ToastKind.WARNING)
                return false
            }
            if (quantity <= 0) {
                showToast("委托数量必须大于 0", ToastKind.WARNING)
                return false
            }
            val time = System.currentTimeMillis()
            val prevClose = asset.previousClosePrice(time)
            val lower = if (asset.dailyLimit > 0.0) {
                prevClose * (1.0 - asset.dailyLimit)
            } else {
                0.0
            }
            val upper = if (asset.dailyLimit > 0.0) {
                prevClose * (1.0 + asset.dailyLimit)
            } else {
                Double.MAX_VALUE
            }
            if (limitPrice <= 0.0 || limitPrice < lower - 1e-9 || limitPrice > upper + 1e-9) {
                showToast(
                    if (asset.dailyLimit > 0.0) {
                        "委托价需在涨跌停区间 " +
                            "${asset.priceText(lower)}–${asset.priceText(upper)} 内"
                    } else {
                        "委托价必须大于 0"
                    },
                    ToastKind.WARNING,
                )
                return false
            }
            var frozen = 0
            if (isBuy) {
                frozen = asset.buyCost(quantity, limitPrice)
                if (frozen <= 0) {
                    showToast("委托数量太小", ToastKind.WARNING)
                    return false
                }
                if (frozen > available) {
                    showToast(
                        "可用资金不足，按委托价需冻结 $frozen 金币",
                        ToastKind.WARNING,
                    )
                    return false
                }
            } else {
                val holding = state.holding(asset)
                val day = beijingDayIndex(time)
                val sellable = (holding?.sellable(asset, day) ?: 0) -
                    state.frozenSellQuantity(asset.id)
                if (sellable <= 0) {
                    showToast("没有可委托卖出的持仓", ToastKind.WARNING)
                    return false
                }
                if (quantity > sellable) {
                    showToast("最多可委托卖出 $sellable${asset.unit}", ToastKind.WARNING)
                    return false
                }
            }
            var orderId = time
            while (state.orders.any { it.id == orderId }) orderId++
            val order = StockOrder(
                id = orderId,
                assetId = asset.id,
                isBuy = isBuy,
                quantity = quantity,
                limitPrice = limitPrice,
                placedAt = time,
                validUntil = asset.exchange.orderValidUntil(time),
                frozenCoins = frozen,
            )
            stockState = state.copy(orders = state.orders + order)
            persistStock()
            if (frozen > 0) applyCashDelta(-frozen)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showToast(
                "已挂${if (isBuy) "买入" else "卖出"}限价单，收盘未成交自动撤单",
                ToastKind.SUCCESS,
            )
            return true
        }

        /**
         * 挂条件单（止损 / 止盈 / 触价委托）。
         *
         * 触发前按保护价冻结买入资金；行情触及触发价后按对手价市价成交，
         * 多冻结的差额随成交退回。卖出委托只占用可卖数量，不冻结金币。
         */
        fun placeConditionOrder(
            asset: StockAsset,
            isBuy: Boolean,
            quantity: Int,
            triggerPrice: Double,
            triggerAbove: Boolean,
        ): Boolean {
            val state = stockState
            val available = coins
            if (state == null || available == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return false
            }
            if (asset.isOption || asset.isRepo) {
                showToast("该品种暂不支持条件委托，请直接买卖", ToastKind.WARNING)
                return false
            }
            if (state.orders.size >= MAX_PENDING_ORDERS) {
                showToast("最多同时挂 $MAX_PENDING_ORDERS 笔委托，请先撤单", ToastKind.WARNING)
                return false
            }
            if (quantity <= 0) {
                showToast("委托数量必须大于 0", ToastKind.WARNING)
                return false
            }
            val time = System.currentTimeMillis()
            val current = asset.priceAt(time)
            val prevClose = asset.previousClosePrice(time)
            val lower = if (asset.dailyLimit > 0.0) {
                prevClose * (1.0 - asset.dailyLimit)
            } else {
                0.0
            }
            val upper = if (asset.dailyLimit > 0.0) {
                prevClose * (1.0 + asset.dailyLimit)
            } else {
                Double.MAX_VALUE
            }
            if (triggerPrice <= 0.0 ||
                triggerPrice < lower - 1e-9 ||
                triggerPrice > upper + 1e-9
            ) {
                showToast(
                    if (asset.dailyLimit > 0.0) {
                        "触发价需在涨跌停区间 " +
                            "${asset.priceText(lower)}–${asset.priceText(upper)} 内"
                    } else {
                        "触发价必须大于 0"
                    },
                    ToastKind.WARNING,
                )
                return false
            }
            // 市价买入按保护价冻结：有涨跌停用涨停价，否则在现价上加 10% 缓冲。
            val freezePrice = if (asset.dailyLimit > 0.0) {
                upper
            } else {
                current * 1.1
            }
            var frozen = 0
            if (isBuy) {
                if (!asset.isValidBuyQuantity(quantity)) {
                    showToast(
                        "买入需为 ${asset.lotSize}${asset.unit}的整数倍，" +
                            "至少 ${asset.minBuyQuantity}${asset.unit}",
                        ToastKind.WARNING,
                    )
                    return false
                }
                val maxQuantity = asset.maxBuyQuantity(available, freezePrice)
                if (quantity > maxQuantity) {
                    showToast(
                        "按保护价 ${asset.priceText(freezePrice)} 最多可买 " +
                            "$maxQuantity${asset.unit}",
                        ToastKind.WARNING,
                    )
                    return false
                }
                frozen = asset.buyCost(quantity, freezePrice)
                if (frozen <= 0) {
                    showToast("委托数量太小", ToastKind.WARNING)
                    return false
                }
                if (frozen > available) {
                    showToast(
                        "可用资金不足，按保护价需冻结 $frozen 金币",
                        ToastKind.WARNING,
                    )
                    return false
                }
            } else {
                val holding = state.holding(asset)
                val day = beijingDayIndex(time)
                val sellable = (holding?.sellable(asset, day) ?: 0) -
                    state.frozenSellQuantity(asset.id)
                if (sellable <= 0) {
                    showToast("没有可委托卖出的持仓", ToastKind.WARNING)
                    return false
                }
                if (quantity > sellable) {
                    showToast("最多可委托卖出 $sellable${asset.unit}", ToastKind.WARNING)
                    return false
                }
            }
            var orderId = time
            while (state.orders.any { it.id == orderId }) orderId++
            val order = StockOrder(
                id = orderId,
                assetId = asset.id,
                isBuy = isBuy,
                quantity = quantity,
                limitPrice = triggerPrice,
                placedAt = time,
                validUntil = asset.exchange.orderValidUntil(time),
                frozenCoins = frozen,
                triggerPrice = triggerPrice,
                triggerAbove = triggerAbove,
            )
            stockState = state.copy(orders = state.orders + order)
            persistStock()
            if (frozen > 0) applyCashDelta(-frozen)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val arrow = if (triggerAbove) "涨到" else "跌到"
            showToast(
                "已挂条件单：价格$arrow ${asset.priceText(triggerPrice)} 时市价" +
                    (if (isBuy) "买入" else "卖出") + "，收盘未触发自动撤单",
                ToastKind.SUCCESS,
            )
            return true
        }

        fun cancelOrder(order: StockOrder) {
            val state = stockState ?: return
            if (state.orders.none { it.id == order.id }) return
            stockState = state.copy(orders = state.orders.filterNot { it.id == order.id })
            persistStock()
            applyCashDelta(order.frozenCoins)
            showToast(
                if (order.frozenCoins > 0) {
                    "已撤单，退回 ${order.frozenCoins} 金币"
                } else {
                    "已撤单"
                },
                ToastKind.SUCCESS,
            )
        }

        /** 一次性撤销全部委托，把买入冻结的资金汇总退回。 */
        fun cancelAllOrders() {
            val state = stockState ?: return
            if (state.orders.isEmpty()) return
            val count = state.orders.size
            val refund = state.orders.sumOf { it.frozenCoins }
            stockState = state.copy(orders = emptyList())
            persistStock()
            applyCashDelta(refund)
            showToast(
                if (refund > 0) {
                    "已撤销 $count 笔委托，退回 $refund 金币"
                } else {
                    "已撤销 $count 笔委托"
                },
                ToastKind.SUCCESS,
            )
        }

        /**
         * 挂一笔追踪止损：记录从挂单起的最高价，回落到设定比例时市价卖出。
         *
         * 只支持卖出已有持仓；卖出委托不冻结金币，只占用可卖数量。
         */
        fun placeTrailingStop(asset: StockAsset, percent: Double, quantity: Int): Boolean {
            val state = stockState
            if (state == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return false
            }
            if (asset.isOption || asset.isRepo) {
                showToast("该品种暂不支持追踪止损", ToastKind.WARNING)
                return false
            }
            if (percent <= 0.0 || percent > 30.0) {
                showToast("回撤比例需在 0–30% 之间", ToastKind.WARNING)
                return false
            }
            if (state.orders.size >= MAX_PENDING_ORDERS) {
                showToast("最多同时挂 $MAX_PENDING_ORDERS 笔委托，请先撤单", ToastKind.WARNING)
                return false
            }
            val time = System.currentTimeMillis()
            val holding = state.holding(asset)
            val day = beijingDayIndex(time)
            val sellable = ((holding?.sellable(asset, day) ?: 0) -
                state.frozenSellQuantity(asset.id)).coerceAtLeast(0)
            if (quantity <= 0 || sellable <= 0) {
                showToast("没有可委托卖出的持仓", ToastKind.WARNING)
                return false
            }
            if (quantity > sellable) {
                showToast("最多可委托卖出 $sellable${asset.unit}", ToastKind.WARNING)
                return false
            }
            var orderId = time
            while (state.orders.any { it.id == orderId }) orderId++
            val order = StockOrder(
                id = orderId,
                assetId = asset.id,
                isBuy = false,
                quantity = quantity,
                limitPrice = asset.priceAt(time),
                placedAt = time,
                validUntil = asset.exchange.orderValidUntil(time),
                trailingPercent = percent,
                extremePrice = asset.priceAt(time),
            )
            stockState = state.copy(orders = state.orders + order)
            persistStock()
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showToast(
                "已挂追踪止损：从最高价回落 ${formatPercent(percent)} 时市价卖出，" +
                    "收盘未触发自动撤单",
                ToastKind.SUCCESS,
            )
            return true
        }

        /** 修改限价委托的价格，并按新价格重新冻结或退回差额。 */
        fun modifyOrderPrice(order: StockOrder, newPrice: Double): Boolean {
            val state = stockState
            val available = coins
            if (state == null || available == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return false
            }
            val asset = StockAsset.fromId(order.assetId) ?: return false
            val current = state.orders.firstOrNull { it.id == order.id } ?: return false
            if (current.isConditional || current.isTrailing) {
                showToast("条件单与追踪止损不支持改价，请撤单重挂", ToastKind.WARNING)
                return false
            }
            val time = System.currentTimeMillis()
            val prevClose = asset.previousClosePrice(time)
            val lower = if (asset.dailyLimit > 0.0) {
                prevClose * (1.0 - asset.dailyLimit)
            } else {
                0.0
            }
            val upper = if (asset.dailyLimit > 0.0) {
                prevClose * (1.0 + asset.dailyLimit)
            } else {
                Double.MAX_VALUE
            }
            if (newPrice <= 0.0 || newPrice < lower - 1e-9 || newPrice > upper + 1e-9) {
                showToast(
                    if (asset.dailyLimit > 0.0) {
                        "委托价需在涨跌停区间 " +
                            "${asset.priceText(lower)}–${asset.priceText(upper)} 内"
                    } else {
                        "委托价必须大于 0"
                    },
                    ToastKind.WARNING,
                )
                return false
            }
            val newFrozen = if (current.isBuy) {
                asset.buyCost(current.quantity, newPrice)
            } else {
                0
            }
            val delta = newFrozen - current.frozenCoins
            if (delta > available) {
                showToast("改价需要补冻结 $delta 金币，可用资金不足", ToastKind.WARNING)
                return false
            }
            stockState = state.copy(
                orders = state.orders.map { item ->
                    if (item.id == current.id) {
                        item.copy(limitPrice = newPrice, frozenCoins = newFrozen)
                    } else {
                        item
                    }
                },
            )
            persistStock()
            if (delta != 0) applyCashDelta(-delta)
            showToast(
                when {
                    delta > 0 -> "已改价，补冻结 $delta 金币"
                    delta < 0 -> "已改价，退回 ${-delta} 金币"
                    else -> "已改价"
                },
                ToastKind.SUCCESS,
            )
            return true
        }

        /** 添加一笔到价提醒；同一品种同方向的目标价已存在时直接复用。 */
        fun placeAlert(asset: StockAsset, target: Double, above: Boolean): Boolean {
            val state = stockState
            if (state == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return false
            }
            if (state.alerts.size >= MAX_PRICE_ALERTS) {
                showToast("最多同时设置 $MAX_PRICE_ALERTS 条提醒，请先删除不用的", ToastKind.WARNING)
                return false
            }
            val time = System.currentTimeMillis()
            val current = asset.priceAt(time)
            if (target <= 0.0) {
                showToast("提醒价必须大于 0", ToastKind.WARNING)
                return false
            }
            if (above && target <= current) {
                showToast("现价 ${asset.priceText(current)} 已经在目标价上方", ToastKind.WARNING)
                return false
            }
            if (!above && target >= current) {
                showToast("现价 ${asset.priceText(current)} 已经在目标价下方", ToastKind.WARNING)
                return false
            }
            var alertId = time
            while (state.alerts.any { it.id == alertId }) alertId++
            val next = state.addAlert(
                PriceAlert(
                    id = alertId,
                    assetId = asset.id,
                    targetPrice = target,
                    above = above,
                    placedAt = time,
                ),
            )
            if (next === state) {
                showToast("这条提醒已经存在", ToastKind.WARNING)
                return false
            }
            stockState = next
            persistStock()
            showToast(
                "已设置提醒：${asset.displayName} " +
                    (if (above) "涨到" else "跌到") +
                    " ${asset.priceText(target)}",
                ToastKind.SUCCESS,
            )
            return true
        }

        fun removeAlert(alert: PriceAlert) {
            val state = stockState ?: return
            stockState = state.removeAlert(alert.id)
            persistStock()
            showToast("已删除这条到价提醒", ToastKind.SUCCESS)
        }

        /** 申购当天的新股，按手数冻结金币。 */
        fun subscribeIpo(offer: IpoOffer, lots: Int) {
            val state = stockState
            val available = coins
            if (state == null || available == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return
            }
            if (state.ipo != null) {
                showToast("已有一笔新股申购等待上市", ToastKind.WARNING)
                return
            }
            val cost = offer.lotCost * lots
            if (lots <= 0 || cost <= 0 || cost > available) {
                showToast("可用资金不足，申购 $lots 手需要 $cost 金币", ToastKind.WARNING)
                return
            }
            val next = state.subscribeIpo(offer, lots, available)
            if (next === state) {
                showToast("这笔申购没能提交，请稍后再试", ToastKind.WARNING)
                return
            }
            stockState = next
            persistStock()
            applyCashDelta(-cost)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showToast(
                "已申购 ${offer.name} $lots 手，冻结 $cost 金币，" +
                    "${formatBeijingDate(offer.listingDay)} 上市开盘自动结算",
                ToastKind.SUCCESS,
            )
        }

/** 每秒检查到价提醒与新股上市，命中时写存档并提示。 */
        fun checkAlertsAndIpo(time: Long) {
            val state = stockState ?: return
            val alertCheck = state.checkAlerts(time)
            if (alertCheck.triggered.isNotEmpty()) {
                stockState = alertCheck.state
                persistStock()
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                val parts = alertCheck.triggered.mapNotNull { alert ->
                    val asset = StockAsset.fromId(alert.assetId) ?: return@mapNotNull null
                    "${asset.displayName} ${if (alert.above) "涨到" else "跌到"} " +
                        "${asset.priceText(alert.targetPrice)}，现价 " +
                        asset.priceText(asset.priceAt(time))
                }
                showToast("到价提醒：" + parts.joinToString("；"), ToastKind.SUCCESS)
            }
            val latest = stockState ?: return
            val ipoSettle = latest.settleIpo(time)
            ipoSettle.result?.let { result ->
                stockState = ipoSettle.state
                persistStock()
                applyCashDelta(ipoSettle.cashDelta)
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                val tone = when {
                    result.allocated <= 0 -> ToastKind.WARNING
                    result.netPnl >= 0 -> ToastKind.SUCCESS
                    else -> ToastKind.WARNING
                }
                showToast(
                    if (result.allocated <= 0) {
                        "${result.name} 未中签，申购冻结的 ${result.cost} 金币已全部退回"
                    } else {
                        "${result.name} 中签 ${result.allocated} 手，上市首日按 " +
                            "${formatPrice(result.salePrice)} 自动卖出，到账 " +
                            "${result.proceeds} 金币，净赚 ${formatSignedCoins(result.netPnl)}"
                    },
                    tone,
                )
            }
        }

/** 自选股只改展示，不占用资金，因此直接写存档即可。 */
        fun toggleWatch(asset: StockAsset) {
            val state = stockState ?: return
            val watched = state.isWatched(asset)
            stockState = state.toggleWatch(asset.id)
            persistStock()
            showToast(
                if (watched) {
                    "已从自选移除 ${asset.displayName}"
                } else {
                    "已加入自选 ${asset.displayName}"
                },
                ToastKind.SUCCESS,
            )
        }

        /** 清空重开：按现价了结全部仓位与委托，把剩余资金留在农场。 */
        fun resetAccount() {
            val state = stockState
            val available = coins
            if (state == null || available == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return
            }
            val result = state.resetAccount(available, System.currentTimeMillis())
            stockState = result.state
            persistStock()
            applyCashDelta(result.cashDelta)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val pieces = ArrayList<String>()
            if (result.holdingsClosed > 0) pieces += "平仓 ${result.holdingsClosed} 个品种"
            if (result.shortsClosed > 0) pieces += "了结 ${result.shortsClosed} 个空单"
            if (result.ordersCancelled > 0) {
                pieces += "撤销 ${result.ordersCancelled} 笔委托"
            }
            if (result.debtCleared > 0) pieces += "偿还负债 ${result.debtCleared} 金币"
            if (result.debtWrittenOff > 0) {
                pieces += "清零负债 ${result.debtWrittenOff} 金币"
            }
            val prefix = if (pieces.isEmpty()) "" else pieces.joinToString("，") + "；"
            showToast(
                "${prefix}账户已重置，可用资金 ${result.state.equity.lastOrNull()?.total ?: 0} 金币",
                ToastKind.SUCCESS,
            )
        }

        LaunchedEffect(Unit) {
            while (true) {
                val time = System.currentTimeMillis()
                now = time
                val state = stockState
                if (state != null) {
                    val settled = settleUpkeep(state, time)
                    val settlement = settled.matchOrders(time)
                    if (settlement.changed) applySettlement(settlement)
                    checkAlertsAndIpo(time)
                    // 每分钟刷新一次当日权益快照，用于绩效曲线与最大回撤。
                    if (time / MINUTE_MILLIS != lastEquityMinute) {
                        lastEquityMinute = time / MINUTE_MILLIS
                        val latest = stockState
                        if (latest != null) {
                            val day = beijingDayIndex(time)
                            val total = latest.totalAssets(coins ?: 0, time)
                            val last = latest.equity.lastOrNull()
                            if (last?.day != day || last.total != total) {
                                stockState = latest.recordEquity(day, total)
                                persistStock()
                            }
                        }
                    }
                }
                delay(1_000L)
            }
        }

        LaunchedEffect(Unit) {
            val time = System.currentTimeMillis()
            val loaded = stockStore.load()
            val farm = farmStore.load()
            stockState = loaded
            coins = farm.coins
            // 先补算利息与到期期权，再回放离开期间可能成交的限价委托。
            val settled = settleUpkeep(loaded, time)
            val settlement = settled.matchOrders(time, backfill = true)
            if (settlement.changed) applySettlement(settlement)
            // 回放离开期间触发的止损/委托后，再结算可能已经上市的新股。
            checkAlertsAndIpo(time)
        }

        LaunchedEffect(toastId) {
            if (toastId > 0) {
                toastVisible = true
                delay(1_600L)
                toastVisible = false
            }
        }

        /**
         * 市价买入：从卖一开始逐档吃单，按加权均价成交。
         *
         * 详情页与持仓页共用，持仓页的「加仓」按钮直接按一手/十手调用。
         */
        fun requestMarketBuy(asset: StockAsset, quantity: Int) {
            val state = stockState
            val available = coins
            if (state == null || available == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return
            }
            val quote = asset.marketQuote(quantity, isBuy = true, now = now)
            val cost = if (quote.quantity > 0) {
                asset.buyCost(quote.quantity, quote.price)
            } else {
                0
            }
            when {
                asset.marketState(now).isAuction -> showToast(
                    "集合竞价中，开盘后才能市价成交，可先挂限价单",
                    ToastKind.WARNING,
                )
                asset.marketState(now).isClosingAuction -> showToast(
                    "收盘集合竞价中，${formatClock(asset.marketState(now).dayEnd)} " +
                        "才能成交，可先挂限价单",
                    ToastKind.WARNING,
                )
                asset.marketState(now).isHalted -> showToast(
                    "临时停牌中，${asset.marketState(now).detail}后才能成交，" +
                        "可先挂限价单",
                    ToastKind.WARNING,
                )
                asset.optionExpired(now) -> showToast(
                    "本月期权已到期，下个月 1 日起可交易新合约",
                    ToastKind.WARNING,
                )
                quantity <= 0 ->
                    showToast("没有可买入的数量", ToastKind.WARNING)
                quote.quantity <= 0 -> showToast(
                    "卖盘暂时没有可成交的挂单，稍后再试",
                    ToastKind.WARNING,
                )
                cost > available -> showToast(
                    "可用资金不足，按盘口预计需要 $cost 金币",
                    ToastKind.WARNING,
                )
                else -> pendingOrder = PendingOrder.buy(
                    asset = asset,
                    requestedQuantity = quantity,
                    quote = quote,
                    coins = available,
                    now = now,
                )
            }
        }

        /** 市价卖出：数量按可卖上限截断，再按买一逐档吃单。 */
        fun requestMarketSell(asset: StockAsset, quantity: Int) {
            val state = stockState
            val available = coins
            if (state == null || available == null) {
                showToast("账户还没加载好，请稍后再试", ToastKind.WARNING)
                return
            }
            val holding = state.holding(asset)
            val day = beijingDayIndex(now)
            val sellable = ((holding?.sellable(asset, day) ?: 0) -
                state.frozenSellQuantity(asset.id)).coerceAtLeast(0)
            val requested = quantity.coerceAtMost(sellable)
            val quote = asset.marketQuote(
                quantity = requested,
                isBuy = false,
                now = now,
            )
            when {
                asset.marketState(now).isAuction -> showToast(
                    "集合竞价中，开盘后才能市价卖出，可先挂限价单",
                    ToastKind.WARNING,
                )
                asset.marketState(now).isClosingAuction -> showToast(
                    "收盘集合竞价中，${formatClock(asset.marketState(now).dayEnd)} " +
                        "才能成交，可先挂限价单",
                    ToastKind.WARNING,
                )
                asset.marketState(now).isHalted -> showToast(
                    "临时停牌中，${asset.marketState(now).detail}后才能成交，" +
                        "可先挂限价单",
                    ToastKind.WARNING,
                )
                asset.optionExpired(now) -> showToast(
                    "本月期权已到期，持仓会按内在价值自动结算",
                    ToastKind.WARNING,
                )
                holding == null || sellable <= 0 -> showToast(
                    if (holding != null && asset.tPlusOne) {
                        "今日买入的持仓明天才能卖出（T+1）"
                    } else if (holding != null) {
                        "可卖数量都已被卖单冻结，请先撤单"
                    } else {
                        "没有可卖出的持仓"
                    },
                    ToastKind.WARNING,
                )
                quantity <= 0 ->
                    showToast("没有可卖出的数量", ToastKind.WARNING)
                quote.quantity <= 0 -> showToast(
                    "买盘暂时没有可成交的挂单，稍后再试",
                    ToastKind.WARNING,
                )
                else -> pendingOrder = PendingOrder.sell(
                    asset = asset,
                    holding = holding,
                    requestedQuantity = requested,
                    quote = quote,
                    coins = available,
                    now = now,
                )
            }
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
                    tab = stockTab,
                    onSelectTab = { stockTabName = it.name },
                    // 点行情或持仓里的品种，直接切到详情页查看与交易。
                    onSelectAsset = {
                        selectedId = it.id
                        stockTabName = StockTab.DETAIL.name
                    },
                    onSelectCategory = {
                        category = it
                        showWatchOnly = false
                    },
                    onToggleInfo = { showInfo = true },
                    onShowGuide = { showGuide = true },
                    onOpenFarm = { navigator.openTool("farm") },
                    watchOnly = showWatchOnly,
                    sort = marketSort,
                    filter = marketFilter,
                    onSelectFilter = { marketFilter = it },
                    query = marketQuery,
                    onQueryChange = { marketQuery = it },
                    onToggleWatchOnly = { showWatchOnly = !showWatchOnly },
                    onSelectSort = { marketSort = it },
                    onToggleWatch = { toggleWatch(it) },
                    onShowReport = { showReport = true },
                    onRequestReset = { showReset = true },
                    onPlaceBet = { up, stake -> placeIndexBet(up, stake) },
                    onRequestBuy = { quantity -> requestMarketBuy(selectedAsset, quantity) },
                    onRequestSell = { quantity -> requestMarketSell(selectedAsset, quantity) },
                    onQuickBuy = { asset, quantity -> requestMarketBuy(asset, quantity) },
                    onQuickSell = { asset, quantity -> requestMarketSell(asset, quantity) },
                    onRequestLimitBuy = { price ->
                        limitTarget = LimitOrderTarget(
                            selectedAsset,
                            isBuy = true,
                            presetPrice = price,
                        )
                    },
                    onRequestLimitSell = { price ->
                        limitTarget = LimitOrderTarget(
                            selectedAsset,
                            isBuy = false,
                            presetPrice = price,
                        )
                    },
                    onRequestConditionBuy = {
                        conditionTarget = ConditionOrderTarget(
                            selectedAsset,
                            isBuy = true,
                        )
                    },
                    onRequestConditionSell = {
                        conditionTarget = ConditionOrderTarget(
                            selectedAsset,
                            isBuy = false,
                        )
                    },
                    onCancelOrder = { cancelOrder(it) },
                    onCancelAllOrders = { cancelAllOrders() },
                    onShowTradeHistory = { showTradeHistory = true },
                    onShowAchievements = { showAchievements = true },
                    onShowBetHistory = { showBetHistory = true },
                    onShowIpoHistory = { showIpoHistory = true },
                    onRequestAlert = { alertTarget = it },
                    onRequestTrailingStop = { trailingTarget = it },
                    onModifyOrder = { modifyingOrder = it },
                    onRemoveAlert = { removeAlert(it) },
                    onSubscribeIpo = { offer, lots -> subscribeIpo(offer, lots) },
                    onRequestMarginBuy = {
                        val price = selectedAsset.orderBook(now)?.bestAsk
                            ?.takeIf { it > 0.0 } ?: selectedAsset.priceAt(now)
                        if (selectedAsset.marketState(now).isAuction) {
                            showToast("集合竞价中，开盘后才能融资买入", ToastKind.WARNING)
                        } else if (selectedAsset.marketState(now).isClosingAuction) {
                            showToast("收盘集合竞价中，收盘后才能融资买入", ToastKind.WARNING)
                        } else if (selectedAsset.marketState(now).isHalted) {
                            showToast(
                                "临时停牌中，${selectedAsset.marketState(now).detail}后才能融资买入",
                                ToastKind.WARNING,
                            )
                        } else if (currentState.maintenanceRatio(currentCoins, now)
                                ?.let { it < MARGIN_WARNING_RATIO } == true
                        ) {
                            showToast(
                                "维持担保比例低于 150%，请先还款或去农场赚金币",
                                ToastKind.WARNING,
                            )
                        } else if (!selectedAsset.marginEligible) {
                            showToast("该品种不是融资融券标的", ToastKind.WARNING)
                        } else if (selectedAsset.maxBuyQuantity(currentCoins * 2, price) <= 0) {
                            showToast("可用资金不足以融资买入", ToastKind.WARNING)
                        } else {
                            marginTarget = MarginTarget(selectedAsset, MarginAction.BUY)
                        }
                    },
                    onRequestShortSell = {
                        val price = selectedAsset.orderBook(now)?.bestBid
                            ?.takeIf { it > 0.0 } ?: selectedAsset.priceAt(now)
                        val action = if (selectedAsset.isFutures) "开空" else "融券卖出"
                        if (selectedAsset.marketState(now).isAuction) {
                            showToast("集合竞价中，开盘后才能$action", ToastKind.WARNING)
                        } else if (selectedAsset.marketState(now).isClosingAuction) {
                            showToast("收盘集合竞价中，收盘后才能$action", ToastKind.WARNING)
                        } else if (selectedAsset.marketState(now).isHalted) {
                            showToast(
                                "临时停牌中，${selectedAsset.marketState(now).detail}后才能$action",
                                ToastKind.WARNING,
                            )
                        } else if (currentState.maintenanceRatio(currentCoins, now)
                                ?.let { it < MARGIN_WARNING_RATIO } == true
                        ) {
                            showToast(
                                "维持担保比例低于 150%，请先还款或去农场赚金币",
                                ToastKind.WARNING,
                            )
                        } else if (!selectedAsset.shortEligible) {
                            showToast("该品种暂不支持$action", ToastKind.WARNING)
                        } else if (selectedAsset.maxShortQuantity(currentCoins, price) <= 0) {
                            showToast(
                                if (selectedAsset.isFutures) {
                                    "可用资金不足以冻结期货保证金"
                                } else {
                                    "可用资金不足以冻结融券保证金"
                                },
                                ToastKind.WARNING,
                            )
                        } else {
                            marginTarget = MarginTarget(selectedAsset, MarginAction.SHORT_SELL)
                        }
                    },
                    onRequestCoverShort = { asset ->
                        val action = if (asset.isFutures) "平空" else "买券还券"
                        if (asset.marketState(now).isAuction) {
                            showToast("集合竞价中，开盘后才能$action", ToastKind.WARNING)
                        } else if (asset.marketState(now).isClosingAuction) {
                            showToast("收盘集合竞价中，收盘后才能$action", ToastKind.WARNING)
                        } else if (asset.marketState(now).isHalted) {
                            showToast(
                                "临时停牌中，${asset.marketState(now).detail}后才能$action",
                                ToastKind.WARNING,
                            )
                        } else if (currentState.shortQuantity(asset) <= 0) {
                            showToast(
                                if (asset.isFutures) {
                                    "当前没有该品种的空单"
                                } else {
                                    "当前没有该品种的融券负债"
                                },
                                ToastKind.WARNING,
                            )
                        } else {
                            marginTarget = MarginTarget(asset, MarginAction.COVER)
                        }
                    },
                    onRequestRepayMargin = {
                        if (currentState.marginDebt <= 0) {
                            showToast("当前没有融资负债", ToastKind.WARNING)
                        } else {
                            showRepay = true
                        }
                    },
                    onRequestConvertBond = { asset -> convertTarget = asset },
                    onRequestPutBond = { asset -> putTarget = asset },
                )
            }

            AnimatedVisibility(
                visible = toastVisible,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    // 给底部导航留出空间，避免提示条盖住标签。
                    .padding(bottom = 92.dp),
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
                            "覆盖品种：A 股、科创板、B 股、港股、美股、ETF、QDII、可转债、" +
                                "商品期货（3× 杠杆、可开空、按月换月）、黄金 ETF、公募 REITs、外汇（10× 杠杆）、" +
                                "股票期权、融资融券与国债逆回购。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "交易时段：A 股、B 股、期权、逆回购与港股为周一至周五的日盘，" +
                                "美股按北京时间 21:30–次日 04:00 模拟；外汇为周一 06:00 至" +
                                "周六 06:00 连续交易。周末与 2025–2027 年主要节假日休市，" +
                                "休市时价格停在最近收盘价，下单按收盘盘口快照模拟成交。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "集合竞价：A 股开盘前 09:15–09:30、港股 09:00–09:30 " +
                                "进入集合竞价，价格冻结在昨收，只接受挂单、不撮合；" +
                                "开盘后限价单按盘口撮合，市价单要等开盘后才能成交。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "临时停牌：A 股、B 股与沪深场内基金每个交易日有小概率因" +
                                "重大事项、业绩说明或异常波动核查临时停牌 30 分钟。停牌" +
                                "期间价格冻结、盘口不动，市价买卖与融资融券暂停；限价单" +
                                "仍可继续挂，复牌后再按盘口撮合。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "盘口与成交：每个品种都有五档买卖盘，卖一/买一之间有一个" +
                                "最小价差。市价单从对手盘第一档开始逐档吃单，按成交量加权" +
                                "均价成交，买多了会有滑点；盘口深度不足时只能部分成交。" +
                                "点击盘口价格可以直接带着该价格去挂限价单；「成交明细」" +
                                "按分钟列出逐笔成交，自己的成交会标上「我」。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "规则：A 股、B 股、场内基金与 REITs 每手 100 股/份，可转债每手 10 张，" +
                                "科创板 200 股起买、之后 1 股递增；美股 1 股、期权 1 张、" +
                                "期货与外汇 1 手起买。买入需按整手，卖出可以零股。佣金 0.1%、" +
                                "单笔最低 1 金币；A 股、B 股卖出另收 0.05% 印花税。A 股、B 股、" +
                                "股票 ETF、REITs 为 T+1，当天买入次日才能卖出；跨境 ETF、" +
                                "转债、黄金 ETF、港股、美股、外汇、期权与逆回购为 T+0。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "限价委托：股票、基金、转债、期货等品种可挂限价买入 / 卖出，" +
                                "买入数量同样要满足整手规则，委托价需在涨跌停区间内。" +
                                "买入按委托价冻结资金，卖出冻结" +
                                "可卖数量；开市后对手盘价格触及委托价才成交，并按盘口" +
                                "更优价格成交（价格改善），当日收盘仍未成交会自动撤单" +
                                "并退回冻结资金。「当前委托」里可以随时撤单。期权与逆" +
                                "回购暂不支持限价委托。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "条件单：可设置「跌到触发价及以下」或「涨到触发价及以上」" +
                                "自动委托，常用于止损、止盈与突破买入。触发后按对手价" +
                                "市价一次性成交，跳空时成交价可能与触发价不同；买入按" +
                                "保护价（涨停价，无涨跌停品种加 10% 缓冲）冻结资金，成交" +
                                "后退回差额。条件单同样当日有效，收盘未触发自动撤单；" +
                                "离开应用期间的行情会补算。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "可转债：转债可按面值 100 元/张除以转股价换成正股，" +
                                "不足 1 股的部分按正股现价折现；转股免费，正股 T+1。" +
                                "转股价值 = 100 / 转股价 × 正股价。最近 30 个交易日中" +
                                "有 15 日转股价值达到 130 元以上时，公司会发布强赎公告，" +
                                "10 个交易日后按 100.8 元/张强制赎回；有 15 日低于 70 元" +
                                "时发布回售公告，可在截止前按 100.8 元/张回售。公告只针对" +
                                "持仓中的转债，新闻卡片会同步提示。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "市场快讯：根据模拟行情与账户状态确定性生成，包含今日事件、" +
                                "转债公告、持仓异动、转股价值跟踪、市场概览与到期提醒。" +
                                "「今日事件」描述的是行情本身，会实际影响对应品种当天的" +
                                "价格；其余条目只作信息展示。快讯不接入真实资讯，" +
                                "不构成投资建议。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "事件驱动行情：每个市场日（北京时间 6:00 切日）约有 45% 的" +
                                "品种会抽到一条消息，力度相当于该品种自身波动率的 0.35–0.9 " +
                                "倍。市场日推进时影响先增强、接近次日 6:00 再回落，因此价格" +
                                "连续，不开盘跳空。期权与逆回购不参与事件；事件由品种与日期" +
                                "确定性生成，重进应用不会变，也不接入真实新闻。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "技术指标与市场情绪：日 K / 周 K 可切换 MA5/MA10、BOLL(20,2)、" +
                                "RSI(14) 与 MACD(12,26,9)，底部用偏多 / 偏空 / 震荡概括当前" +
                                "结构；市场情绪按盘口买盘 40%、逐笔主动买入 35%、均线结构" +
                                "25% 加权成 0–100 分。它们只换算已有的模拟行情与盘口，" +
                                "不参与撮合、不改变价格，也不构成投资建议。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "每日涨跌竞猜：行情页可押当前交易日（收盘后顺延到下一交易日）" +
                                "15:00 的模拟综合指数收盘涨跌，指数为全部品种当日涨跌幅的" +
                                "等权平均。下注立即扣除本金，猜中双倍返还、猜错本金不退、" +
                                "涨跌幅四舍五入为 0.00% 时退还本金；同一时间只能有一笔" +
                                "等待结算。竞猜是纯娱乐玩法，不接入真实指数或资金。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "涨跌停：A 股、B 股、股票 ETF、黄金 ETF、REITs 为 ±10%，" +
                                "科创板与转债为 ±20%，港股、美股、期货、外汇、期权与" +
                                "逆回购不设限。期货与外汇按保证金交易，最多亏光保证金，" +
                                "不追加资金。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "期货双向交易：原油期货可开多或开空，空单同样按 3× 杠杆冻结保证金、" +
                                "不计借券费用。每个交易日 15:00 收盘后按结算价盯市，当日盈亏" +
                                "直接计入或扣减可用资金，持仓成本同步调整为结算价，保证金" +
                                "多退少补。当日亏损亏光保证金或可用资金不足以补足亏损时，按结算价" +
                                "强制平仓并退回剩余权益；离开应用错过的交易日会逐日补算。" +
                                "合约按月换月，最后交易日收盘按结算价现金交割。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "分红送转与红利税：股票、股票 ETF 与 REITs 每年 5–7 月除权一次，" +
                                "按品种年化股息率派发现金；部分股票同日每 10 股送转 1–2 股，" +
                                "持仓数量增加、成本价与股价同比摊薄。除权日前已经持有的份额" +
                                "才能参与，除权日当天或之后买入不参与。现金分红按持股时间" +
                                "扣红利税：1 个月内 20%、1 年内 10%、超过 1 年免征，净额才" +
                                "计入可用资金。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "外汇：EUR/USD、USD/JPY、GBP/USD 三个货币对，10× 杠杆、" +
                                "1 手 = 10 单位，可做多也可融券做空；行情按 24×5 连续生成。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "期权：以沪深300ETF 为标的的认购 / 认沽合约，1 张 = 100 份，" +
                                "权利金 = 内在价值 + 时间价值。每月第四个周三 15:00 到期，" +
                                "到期按内在价值自动行权或作废，不涉及真实交割。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "融资融券：融资最多借到与自有资金等额，日息 0.05%，卖出款" +
                                "优先还债；融券卖出冻结 50% 保证金（杠杆品种按保证金比例），" +
                                "价格下跌盈利、上涨亏损，最多亏掉保证金；借券期间按年化 8% " +
                                "每日计提借券费用，还券时连同盈亏一起结算。维持担保比例按（可用资金 + " +
                                "持仓市值 + 融券保证金与浮盈）/（融资负债 + 融券市值 + 借券费用）计算：" +
                                "低于 150% 不能再新增融资融券并提示追保，低于 130% 会自动" +
                                "卖出可卖持仓还债、买券还券，成交记录标注「强制平仓」。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "国债逆回购：GC001 为 1 天期、GC007 为 7 天期，10 金币/份，按年化" +
                                "利率每日计息；到期日按交易日顺延，利息按实际占用天数（含周末）" +
                                "计算，到期后本金与利息自动回到可用资金。未到期不能提前赎回，" +
                                "同一期限到期前不能重复买入。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "自选与排序：点击行情行右侧的星标加入自选，再点「自选」筛选只看" +
                                "收藏品种；行情可以按当日涨幅或跌幅排序。绩效报告会按每日收盘" +
                                "记录的总资产绘制权益曲线，并统计平仓胜率与最大回撤。" +
                                "「清空重开」会按现价了结全部持仓与空单、撤销委托并清偿" +
                                "融资负债，然后清空成交与统计，剩余资金留在农场金币里。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "风险从低到高：货币基金 / 国债逆回购 < 债券基金 < " +
                                "A 股、ETF、可转债 < 港股 / QDII < 期货 < 期权 / 境外外汇保证金。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showInfo = false
                            showGuide = true
                        },
                    ) {
                        Text("看新手说明书")
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showInfo = false }) {
                        Text("知道了")
                    }
                },
            )
        }

        if (showGuide) {
            StockGuideDialog(onDismiss = { showGuide = false })
        }

        if (showReport) {
            val state = stockState
            val available = coins
            if (state != null && available != null) {
                PerformanceReportDialog(
                    state = state,
                    coins = available,
                    now = now,
                    onDismiss = { showReport = false },
                )
            }
        }

        if (showTradeHistory) {
            val state = stockState
            if (state != null) {
                TradeHistoryDialog(
                    history = state.history,
                    now = now,
                    onDismiss = { showTradeHistory = false },
                )
            }
        }

        if (showAchievements) {
            val state = stockState
            val available = coins
            if (state != null && available != null) {
                AchievementsDialog(
                    state = state,
                    coins = available,
                    now = now,
                    onDismiss = { showAchievements = false },
                )
            }
        }

        if (showBetHistory) {
            stockState?.let { state ->
                BetHistoryDialog(
                    history = state.betHistory,
                    now = now,
                    onDismiss = { showBetHistory = false },
                )
            }
        }

        if (showIpoHistory) {
            stockState?.let { state ->
                IpoHistoryDialog(
                    history = state.ipoHistory,
                    onDismiss = { showIpoHistory = false },
                )
            }
        }

        alertTarget?.let { asset ->
            PriceAlertDialog(
                asset = asset,
                now = now,
                onDismiss = { alertTarget = null },
                onConfirm = { target, above ->
                    if (placeAlert(asset, target, above)) alertTarget = null
                },
            )
        }

        trailingTarget?.let { asset ->
            val state = stockState
            if (state != null) {
                val day = beijingDayIndex(now)
                val sellable = ((state.holding(asset)?.sellable(asset, day) ?: 0) -
                    state.frozenSellQuantity(asset.id)).coerceAtLeast(0)
                TrailingStopDialog(
                    asset = asset,
                    now = now,
                    sellable = sellable,
                    onDismiss = { trailingTarget = null },
                    onConfirm = { percent, quantity ->
                        if (placeTrailingStop(asset, percent, quantity)) {
                            trailingTarget = null
                        }
                    },
                )
            }
        }

        modifyingOrder?.let { order ->
            val asset = StockAsset.fromId(order.assetId)
            val state = stockState
            val available = coins
            if (asset != null && state != null && available != null) {
                ModifyOrderDialog(
                    order = order,
                    asset = asset,
                    now = now,
                    coins = available,
                    onDismiss = { modifyingOrder = null },
                    onConfirm = { price ->
                        if (modifyOrderPrice(order, price)) modifyingOrder = null
                    },
                )
            }
        }

        if (showReset) {
            val state = stockState
            val available = coins
            if (state != null && available != null) {
                ResetAccountDialog(
                    state = state,
                    coins = available,
                    now = now,
                    onDismiss = { showReset = false },
                    onConfirm = {
                        showReset = false
                        resetAccount()
                    },
                )
            }
        }

        convertTarget?.let { asset ->
            val state = stockState
            val holding = state?.holding(asset)
            if (state != null && holding != null && holding.quantity > 0) {
                BondConvertDialog(
                    asset = asset,
                    holding = holding,
                    now = now,
                    onDismiss = { convertTarget = null },
                    onConfirm = { quantity ->
                        convertTarget = null
                        convertBond(asset, quantity)
                    },
                )
            }
        }

        putTarget?.let { asset ->
            val state = stockState
            val event = state?.cbEvents?.get(asset.id)
            val holding = state?.holding(asset)
            if (state != null && event != null && event.kind == CbEventKind.PUT &&
                holding != null && holding.quantity > 0
            ) {
                val proceeds = (event.price * holding.quantity).roundToInt()
                AlertDialog(
                    onDismissRequest = { putTarget = null },
                    title = { Text("确认回售") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "${asset.displayName} ${holding.quantity} 张将按 " +
                                    "${asset.priceText(event.price)} 元/张回售给发行方，" +
                                    "预计到账 $proceeds 金币。",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = "回售申报截止 ${formatBeijingDate(event.deadlineDay)} " +
                                    "收盘，提交后无法撤销。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "此为纯模拟操作，不涉及真实证券账户或真实资金。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                putTarget = null
                                putBackBond(asset)
                            },
                        ) {
                            Text("确认回售")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { putTarget = null }) { Text("取消") }
                    },
                )
            }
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
                                    "${order.asset.displayName} @ " +
                                    "${order.asset.priceText(order.price)}，花费 " +
                                    "${-result.coinDelta} 金币"
                            } else {
                                "卖出 ${result.quantity}${order.asset.unit}" +
                                    "${order.asset.displayName} @ " +
                                    "${order.asset.priceText(order.price)}，到账 " +
                                    "${result.coinDelta} 金币"
                            },
                            failure = if (order.isBuy) "可用资金不足" else "没有可卖出的持仓",
                        )
                    }
                },
            )
        }

        limitTarget?.let { target ->
            val state = stockState
            val available = coins
            if (state != null && available != null) {
                val holding = state.holding(target.asset)
                val day = beijingDayIndex(now)
                val sellable = ((holding?.sellable(target.asset, day) ?: 0) -
                    state.frozenSellQuantity(target.asset.id)).coerceAtLeast(0)
                LimitOrderDialog(
                    asset = target.asset,
                    isBuy = target.isBuy,
                    presetPrice = target.presetPrice,
                    now = now,
                    coins = available,
                    holding = holding,
                    sellable = sellable,
                    pendingCount = state.orders.size,
                    onDismiss = { limitTarget = null },
                    onConfirm = { price, quantity ->
                        if (placeLimitOrder(target.asset, target.isBuy, quantity, price)) {
                            limitTarget = null
                        }
                    },
                )
            }
        }

        conditionTarget?.let { target ->
            val state = stockState
            val available = coins
            if (state != null && available != null) {
                val holding = state.holding(target.asset)
                val day = beijingDayIndex(now)
                val sellable = ((holding?.sellable(target.asset, day) ?: 0) -
                    state.frozenSellQuantity(target.asset.id)).coerceAtLeast(0)
                ConditionOrderDialog(
                    asset = target.asset,
                    isBuy = target.isBuy,
                    now = now,
                    coins = available,
                    holding = holding,
                    sellable = sellable,
                    pendingCount = state.orders.size,
                    onDismiss = { conditionTarget = null },
                    onConfirm = { triggerPrice, triggerAbove, quantity ->
                        if (placeConditionOrder(
                                asset = target.asset,
                                isBuy = target.isBuy,
                                quantity = quantity,
                                triggerPrice = triggerPrice,
                                triggerAbove = triggerAbove,
                            )
                        ) {
                            conditionTarget = null
                        }
                    },
                )
            }
        }

        marginTarget?.let { target ->
            val state = stockState
            val available = coins
            if (state != null && available != null) {
                MarginTradeDialog(
                    target = target,
                    state = state,
                    coins = available,
                    now = now,
                    onDismiss = { marginTarget = null },
                    onConfirm = { quantity ->
                        marginTarget = null
                        val time = System.currentTimeMillis()
                        // 融资买入与买券还券吃卖盘，融券卖出吃买盘。
                        val isBuySide = target.action != MarginAction.SHORT_SELL
                        val quote = target.asset.marketQuote(quantity, isBuySide, time)
                        val price = quote.price
                        val execQuantity = quote.quantity
                        val result = when (target.action) {
                            MarginAction.BUY -> state.buyOnMargin(
                                asset = target.asset,
                                quantity = execQuantity,
                                price = price,
                                coins = available,
                                timeMillis = time,
                            )

                            MarginAction.SHORT_SELL -> state.shortSell(
                                asset = target.asset,
                                quantity = execQuantity,
                                price = price,
                                coins = available,
                                timeMillis = time,
                            )

                            MarginAction.COVER -> state.coverShort(
                                asset = target.asset,
                                quantity = execQuantity,
                                price = price,
                                timeMillis = time,
                            )
                        }
                        val unit = target.asset.unit
                        val name = target.asset.displayName
                        val priceLabel = target.asset.priceText(price)
                        commitTrade(
                            result = result,
                            success = when (target.action) {
                                MarginAction.BUY ->
                                    "融资买入 ${result.quantity}$unit$name @ $priceLabel，" +
                                        "负债 ${result.state.marginDebt} 金币"

                                MarginAction.SHORT_SELL ->
                                    (if (target.asset.isFutures) "开空" else "融券卖出") +
                                        " ${result.quantity}$unit$name @ $priceLabel，" +
                                        "冻结保证金 ${-result.coinDelta} 金币"

                                MarginAction.COVER ->
                                    (if (target.asset.isFutures) "平空" else "买券还券") +
                                        " ${result.quantity}$unit$name @ $priceLabel，" +
                                        "退回 ${result.coinDelta} 金币"
                            },
                            failure = when (target.action) {
                                MarginAction.BUY -> "自有资金或可借额度不足"
                                MarginAction.SHORT_SELL -> "可用资金不足以冻结保证金"
                                MarginAction.COVER -> "没有可归还的融券数量"
                            },
                        )
                    },
                )
            }
        }

        if (showRepay) {
            val state = stockState
            val available = coins
            if (state != null && available != null) {
                RepayMarginDialog(
                    debt = state.marginDebt,
                    coins = available,
                    onDismiss = { showRepay = false },
                    onConfirm = { amount ->
                        showRepay = false
                        val result = state.repayMargin(amount, available)
                        commitTrade(
                            result = result,
                            success = "已还款 ${result.quantity} 金币，剩余负债 " +
                                "${result.state.marginDebt} 金币",
                            failure = "可用资金不足",
                        )
                    },
                )
            }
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
    tab: StockTab,
    onSelectTab: (StockTab) -> Unit,
    watchOnly: Boolean,
    sort: MarketSort,
    filter: MarketFilter,
    onSelectFilter: (MarketFilter) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelectAsset: (StockAsset) -> Unit,
    onSelectCategory: (AssetCategory?) -> Unit,
    onToggleWatchOnly: () -> Unit,
    onSelectSort: (MarketSort) -> Unit,
    onToggleWatch: (StockAsset) -> Unit,
    onToggleInfo: () -> Unit,
    onShowGuide: () -> Unit,
    onOpenFarm: () -> Unit,
    onShowReport: () -> Unit,
    onRequestReset: () -> Unit,
    onPlaceBet: (Boolean, Int) -> Unit,
    onRequestBuy: (Int) -> Unit,
    onRequestSell: (Int) -> Unit,
    onQuickBuy: (StockAsset, Int) -> Unit,
    onQuickSell: (StockAsset, Int) -> Unit,
    onRequestLimitBuy: (Double?) -> Unit,
    onRequestLimitSell: (Double?) -> Unit,
    onRequestConditionBuy: () -> Unit,
    onRequestConditionSell: () -> Unit,
    onCancelOrder: (StockOrder) -> Unit,
    onCancelAllOrders: () -> Unit,
    onShowTradeHistory: () -> Unit,
    onShowAchievements: () -> Unit,
    onShowBetHistory: () -> Unit,
    onShowIpoHistory: () -> Unit,
    onRequestAlert: (StockAsset) -> Unit,
    onRequestTrailingStop: (StockAsset) -> Unit,
    onModifyOrder: (StockOrder) -> Unit,
    onRemoveAlert: (PriceAlert) -> Unit,
    onSubscribeIpo: (IpoOffer, Int) -> Unit,
    onRequestMarginBuy: () -> Unit,
    onRequestShortSell: () -> Unit,
    onRequestCoverShort: (StockAsset) -> Unit,
    onRequestRepayMargin: () -> Unit,
    onRequestConvertBond: (StockAsset) -> Unit,
    onRequestPutBond: (StockAsset) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 系统返回键先回到行情页，再按一次才退出工具。
    BackHandler(enabled = tab != StockTab.MARKET) {
        onSelectTab(StockTab.MARKET)
    }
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
            ),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (tab) {
                StockTab.MARKET -> MarketPage(
                    state = state,
                    coins = coins,
                    now = now,
                    selectedAsset = selectedAsset,
                    category = category,
                    watchOnly = watchOnly,
                    sort = sort,
                    filter = filter,
                    onSelectFilter = onSelectFilter,
                    query = query,
                    onQueryChange = onQueryChange,
                    onSelectAsset = onSelectAsset,
                    onSelectCategory = onSelectCategory,
                    onToggleWatchOnly = onToggleWatchOnly,
                    onSelectSort = onSelectSort,
                    onToggleWatch = onToggleWatch,
                    onOpenPositions = { onSelectTab(StockTab.POSITIONS) },
                    onPlaceBet = onPlaceBet,
                    onShowBetHistory = onShowBetHistory,
                    onSubscribeIpo = onSubscribeIpo,
                    onShowIpoHistory = onShowIpoHistory,
                )

                StockTab.DETAIL -> DetailPage(
                    state = state,
                    coins = coins,
                    now = now,
                    selectedAsset = selectedAsset,
                    onRequestBuy = onRequestBuy,
                    onRequestSell = onRequestSell,
                    onRequestLimitBuy = onRequestLimitBuy,
                    onRequestLimitSell = onRequestLimitSell,
                    onRequestConditionBuy = onRequestConditionBuy,
                    onRequestConditionSell = onRequestConditionSell,
                    onRequestAlert = onRequestAlert,
                    onRequestTrailingStop = onRequestTrailingStop,
                    onRequestMarginBuy = onRequestMarginBuy,
                    onRequestShortSell = onRequestShortSell,
                    onRequestCoverShort = onRequestCoverShort,
                    onRequestConvertBond = onRequestConvertBond,
                    onRequestPutBond = onRequestPutBond,
                )

                StockTab.POSITIONS -> PositionsPage(
                    state = state,
                    coins = coins,
                    now = now,
                    onSelectAsset = onSelectAsset,
                    onToggleInfo = onToggleInfo,
                    onOpenFarm = onOpenFarm,
                    onShowReport = onShowReport,
                    onRequestReset = onRequestReset,
                    onCancelOrder = onCancelOrder,
                    onCancelAllOrders = onCancelAllOrders,
                    onShowTradeHistory = onShowTradeHistory,
                    onQuickBuy = onQuickBuy,
                    onQuickSell = onQuickSell,
                    onModifyOrder = onModifyOrder,
                    onRemoveAlert = onRemoveAlert,
                    onShowAchievements = onShowAchievements,
                    onRequestRepayMargin = onRequestRepayMargin,
                    onRequestCoverShort = onRequestCoverShort,
                )

                StockTab.NEWS -> NewsPage(
                    state = state,
                    now = now,
                    onToggleInfo = onToggleInfo,
                    onShowGuide = onShowGuide,
                )
            }
        }
        StockTabBar(selected = tab, onSelect = onSelectTab)
    }
}

/** 行情搜索：名称、代码、品种 id、市场、分类与规则说明都参与匹配。 */
private fun StockAsset.matchesSearch(query: String): Boolean {
    val keyword = query.trim()
    if (keyword.isEmpty()) return true
    return displayName.contains(keyword, ignoreCase = true) ||
        ticker.contains(keyword, ignoreCase = true) ||
        id.contains(keyword, ignoreCase = true) ||
        market.contains(keyword, ignoreCase = true) ||
        category.label.contains(keyword, ignoreCase = true) ||
        note.contains(keyword, ignoreCase = true)
}

/** 行情页：顶部账户概览 + 指数 + 筛选与行情列表。 */
@Composable
private fun MarketPage(
    state: StockState,
    coins: Int,
    now: Long,
    selectedAsset: StockAsset,
    category: AssetCategory?,
    watchOnly: Boolean,
    sort: MarketSort,
    filter: MarketFilter,
    onSelectFilter: (MarketFilter) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelectAsset: (StockAsset) -> Unit,
    onSelectCategory: (AssetCategory?) -> Unit,
    onToggleWatchOnly: () -> Unit,
    onSelectSort: (MarketSort) -> Unit,
    onToggleWatch: (StockAsset) -> Unit,
    onOpenPositions: () -> Unit,
    onPlaceBet: (Boolean, Int) -> Unit,
    onShowBetHistory: () -> Unit,
    onSubscribeIpo: (IpoOffer, Int) -> Unit,
    onShowIpoHistory: () -> Unit,
) {
    val keyword = query.trim()
    // 有关键词时搜索全部品种，避免被当前分类或自选过滤掉；规则筛选始终生效。
    val pooled = StockAsset.entries.filter { it.matchesFilter(filter) }
    val assets = if (keyword.isNotEmpty()) {
        pooled.filter { it.matchesSearch(keyword) }
    } else {
        pooled
            .filter { category == null || it.category == category }
            .filter { !watchOnly || state.isWatched(it) }
    }
    val sorted = when (sort) {
        MarketSort.DEFAULT -> assets
        MarketSort.GAIN -> assets.sortedByDescending { it.changePercent(now) }
        MarketSort.LOSS -> assets.sortedBy { it.changePercent(now) }
    }
    val listTitle = when {
        keyword.isNotEmpty() -> "搜索结果"
        watchOnly -> "我的自选"
        category != null -> category.label
        else -> "全部品种"
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 14.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AccountSummaryBar(
            coins = coins,
            totalAssets = state.totalAssets(coins, now),
            dayPnl = state.dayPnl(now),
            onClick = onOpenPositions,
        )
        MarketOverview(now = now, onSelectAsset = onSelectAsset)
        IndexBetCard(
            state = state,
            coins = coins,
            now = now,
            onPlaceBet = onPlaceBet,
            onShowHistory = onShowBetHistory,
        )
        IpoCard(
            state = state,
            coins = coins,
            now = now,
            onSubscribe = onSubscribeIpo,
            onShowHistory = onShowIpoHistory,
        )
        CategoryFilter(
            selected = category,
            watchOnly = watchOnly,
            onSelect = onSelectCategory,
            onToggleWatchOnly = onToggleWatchOnly,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MarketFilter.entries.forEach { item ->
                FilterChip(
                    selected = filter == item,
                    onClick = { onSelectFilter(item) },
                    label = {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    text = "搜索全部品种：名称 / 代码 / 关键词",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "清空搜索",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            textStyle = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = listTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = buildString {
                        if (keyword.isNotEmpty()) {
                            append("${sorted.size} 个结果 · 搜索“$keyword”")
                        } else {
                            append("${sorted.size} 个品种 · 点按查看详情与下单")
                        }
                        if (filter != MarketFilter.ALL) {
                            append(" · ${filter.label}")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MarketSortMenu(selected = sort, onSelect = onSelectSort)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sorted.isEmpty()) {
                Text(
                    text = if (keyword.isNotEmpty()) {
                        "没有找到与“$keyword”匹配的品种，换个名称或代码试试。"
                    } else {
                        "自选列表还是空的，点击行情右侧的星标即可添加。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            sorted.forEach { asset ->
                MarketRow(
                    asset = asset,
                    now = now,
                    quantity = state.quantity(asset),
                    selected = asset == selectedAsset,
                    watched = state.isWatched(asset),
                    onToggleWatch = { onToggleWatch(asset) },
                    onClick = { onSelectAsset(asset) },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 详情页只放当前选中的品种，图表、盘口与交易按钮不再和行情列表混在一起。 */
@Composable
private fun DetailPage(
    state: StockState,
    coins: Int,
    now: Long,
    selectedAsset: StockAsset,
    onRequestBuy: (Int) -> Unit,
    onRequestSell: (Int) -> Unit,
    onRequestLimitBuy: (Double?) -> Unit,
    onRequestLimitSell: (Double?) -> Unit,
    onRequestConditionBuy: () -> Unit,
    onRequestConditionSell: () -> Unit,
    onRequestAlert: (StockAsset) -> Unit,
    onRequestTrailingStop: (StockAsset) -> Unit,
    onRequestMarginBuy: () -> Unit,
    onRequestShortSell: () -> Unit,
    onRequestCoverShort: (StockAsset) -> Unit,
    onRequestConvertBond: (StockAsset) -> Unit,
    onRequestPutBond: (StockAsset) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AssetDetailCard(
            asset = selectedAsset,
            now = now,
            holding = state.holding(selectedAsset),
            short = state.shortPosition(selectedAsset),
            history = state.history,
            coins = coins,
            frozenSell = state.frozenSellQuantity(selectedAsset.id),
            cbEvent = state.cbEvents[selectedAsset.id],
            onRequestBuy = onRequestBuy,
            onRequestSell = onRequestSell,
            onRequestLimitBuy = onRequestLimitBuy,
            onRequestLimitSell = onRequestLimitSell,
            onRequestConditionBuy = onRequestConditionBuy,
            onRequestConditionSell = onRequestConditionSell,
            onRequestAlert = { onRequestAlert(selectedAsset) },
            onRequestTrailingStop = { onRequestTrailingStop(selectedAsset) },
            onRequestMarginBuy = onRequestMarginBuy,
            onRequestShortSell = onRequestShortSell,
            onRequestCoverShort = { onRequestCoverShort(selectedAsset) },
            onRequestConvertBond = { onRequestConvertBond(selectedAsset) },
            onRequestPutBond = { onRequestPutBond(selectedAsset) },
        )
    }
}

/** 持仓页：账户、当前委托、持仓、融券与成交记录。 */
@Composable
private fun PositionsPage(
    state: StockState,
    coins: Int,
    now: Long,
    onSelectAsset: (StockAsset) -> Unit,
    onToggleInfo: () -> Unit,
    onOpenFarm: () -> Unit,
    onShowReport: () -> Unit,
    onRequestReset: () -> Unit,
    onCancelOrder: (StockOrder) -> Unit,
    onCancelAllOrders: () -> Unit,
    onShowTradeHistory: () -> Unit,
    onQuickBuy: (StockAsset, Int) -> Unit,
    onQuickSell: (StockAsset, Int) -> Unit,
    onModifyOrder: (StockOrder) -> Unit,
    onRemoveAlert: (PriceAlert) -> Unit,
    onShowAchievements: () -> Unit,
    onRequestRepayMargin: () -> Unit,
    onRequestCoverShort: (StockAsset) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AccountCard(
            coins = coins,
            marketValue = state.marketValue(now),
            frozenCoins = state.orders.sumOf { it.frozenCoins },
            betStake = state.activeBet?.stake ?: 0,
            ipoFrozen = state.ipo?.cost ?: 0,
            marginDebt = state.marginDebt,
            shortMargin = state.shortMarginTotal(),
            shortPnl = state.shortPnl(now),
            maintenanceRatio = state.maintenanceRatio(coins, now),
            unrealized = state.unrealizedPnl(now),
            dayPnl = state.dayPnl(now),
            costBasis = state.costBasis(),
            onInfo = onToggleInfo,
            onOpenFarm = onOpenFarm,
            onRepayMargin = onRequestRepayMargin,
            onShowReport = onShowReport,
            onRequestReset = onRequestReset,
            onShowAchievements = onShowAchievements,
        )
        AlertsSection(alerts = state.alerts, now = now, onRemove = onRemoveAlert)
        if (state.orders.isNotEmpty()) {
            OrdersSection(
                state = state,
                now = now,
                onCancel = onCancelOrder,
                onCancelAll = onCancelAllOrders,
                onModify = onModifyOrder,
            )
        }
        HoldingsSection(
            state = state,
            now = now,
            onSelect = onSelectAsset,
            onQuickBuy = onQuickBuy,
            onQuickSell = onQuickSell,
        )
        HoldingAllocationCard(state = state, now = now)
        if (state.shorts.isNotEmpty()) {
            ShortPositionsSection(
                state = state,
                now = now,
                onCover = { asset ->
                    onSelectAsset(asset)
                    onRequestCoverShort(asset)
                },
            )
        }
        TradeHistorySection(
            history = state.history,
            now = now,
            onShowAll = onShowTradeHistory,
        )
    }
}

/** 资讯页：市场快讯、模拟盘说明与免责声明。 */
@Composable
private fun NewsPage(
    state: StockState,
    now: Long,
    onToggleInfo: () -> Unit,
    onShowGuide: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MarketNewsCard(news = state.marketNews(now), showAll = true)
        val primary = MaterialTheme.colorScheme.primary
        val guideShape = RoundedCornerShape(18.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(guideShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            primary.copy(alpha = 0.22f),
                            MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ),
                )
                .border(1.dp, primary.copy(alpha = 0.30f), guideShape)
                .clickable(onClick = onShowGuide)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(primary.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "新手说明书",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "没炒过股？从第一笔交易到名词解释，五分钟入门",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Surface(
            onClick = onToggleInfo,
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(11.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "模拟盘说明与交易规则",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "品种、交易时段、费用、存档与免责声明",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(
            "价格由随机曲线实时生成，仅用于模拟练习，不接入真实行情。" +
                "可用资金与农场金币是同一笔钱，交易结果会同步写回农场存档。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 全屏新手说明书：从第一笔交易讲到名词与风险。 */
@Composable
private fun StockGuideDialog(onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "新手说明书",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "没炒过股也能看懂 · 纯模拟练习",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭说明书")
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    GuideNotice()

                    GuideSection("① 五分钟完成第一笔交易") {
                        GuideStep(1, "金币不够一手就先回「迷你农场」种几轮；然后在「行情」页点一个熟悉的品种，比如「沪深300ETF」。")
                        GuideStep(2, "详情页先看现价和分时图，再点「买 1 手」；ETF 一手是 100 份。")
                        GuideStep(3, "确认框会算出成交金额和佣金，核对后点确认即可成交。")
                        GuideStep(4, "切到「持仓」页，能看到数量、成本价和浮动盈亏。")
                        GuideStep(5, "想卖出点「全卖」或输入数量；A 股和股票 ETF 当天买的要等下一个交易日才能卖，这就是 T+1。")
                        GuideStep(6, "赚亏都是农场金币，亏完也不会欠钱，回农场种菜就能再来。")
                    }

                    GuideSection("② 四个页面分别看什么") {
                        GuideTerm("行情", "账户概览、模拟指数、每日涨跌竞猜、分类筛选和全部品种。点品种进详情，点右侧星标加自选。")
                        GuideTerm("详情", "当前品种的现价、今日事件、分时/K 线（可切换均线、BOLL、RSI、MACD）、市场情绪、五档盘口、持仓，以及买入、卖出、限价、条件单等全部按钮。")
                        GuideTerm("持仓", "账户卡、当前委托、我的持仓、融券空单、成交记录；绩效报告和清空重开也在这里。")
                        GuideTerm("资讯", "全部市场快讯、这份新手说明书、模拟盘规则与免责声明。")
                    }

                    GuideSection("③ 六条必须知道的规则") {
                        GuideBullet("整手：A 股、ETF、REITs 100 份起，科创板 200 股起，可转债 10 张起，美股 1 股，期货与外汇 1 手起；卖出可以零股。")
                        GuideBullet("T+1：A 股、B 股、股票 ETF、REITs 当天买、下一个交易日才能卖；跨境 ETF、可转债、黄金 ETF、港美股、期货、外汇、期权当天可以买卖。")
                        GuideBullet("涨跌停：A 股、ETF、黄金 ETF、REITs 为 ±10%，科创板与可转债为 ±20%；涨停时买不到，跌停时卖不掉。")
                        GuideBullet("交易时段：A 股 9:30–11:30、13:00–15:00；港股 9:30–12:00、13:00–16:00；美股按北京时间 21:30–次日 4:00；休市时价格停在最近收盘价。")
                        GuideBullet("费用：佣金 0.1%、每笔最低 1 金币；卖出 A 股/B 股再收 0.05% 印花税；现金分红按持股时间扣 20% / 10% / 0% 红利税。")
                        GuideBullet("委托：限价单与条件单当日有效，收盘仍未成交会自动撤销，冻结的资金或持仓随之退回。")
                    }

                    GuideSection("④ 名词小词典") {
                        GuideSubheading("看行情")
                        GuideTerm("现价", "最近一笔成交价，行情列表里的主要价格。")
                        GuideTerm("昨收", "上一个交易日的收盘价，涨跌幅以它为基准。")
                        GuideTerm("今开 / 最高 / 最低", "今天第一笔成交价 / 今日最高成交价 / 今日最低成交价。")
                        GuideTerm("涨跌幅", "（现价 − 昨收）÷ 昨收，红色为涨、绿色为跌。")
                        GuideTerm("分时图", "当天价格随时间变化的折线，虚线是昨收。")
                        GuideTerm("日K / 周K", "一根柱子代表一天或一周的开盘、最高、最低、收盘价。")
                        GuideTerm("MA5 / MA10", "最近 5 根或 10 根 K 线收盘价的平均线，用来看趋势。")
                        GuideTerm("五档盘口", "买一到买五、卖一到卖五的报价和挂单数量。")
                        GuideTerm("买一 / 卖一", "当前最高的买价和最低的卖价，两者之差叫价差。")
                        GuideTerm("成交量", "一段时间内成交的份数或手数。")
                        GuideTerm("BOLL", "布林带：20 日均线加减 2 倍标准差，看价格相对高低与波动收窄。")
                        GuideTerm("RSI", "相对强弱指标，70 以上常叫超买、30 以下叫超卖，强趋势里会长时间停在极值。")
                        GuideTerm("MACD", "快慢均线差值与信号线；DIF 在 DEA 上方、柱状图翻红偏多，反之为偏空。")
                        GuideTerm("市场情绪", "把盘口买盘、逐笔主动买入和均线结构加权成 0–100 分，只描述当前模拟盘面。")
                        GuideTerm("涨跌竞猜", "押模拟综合指数收盘涨跌，猜中双倍返还、猜错不退、平局退款，纯娱乐玩法。")
                        GuideTerm("今日事件", "每个市场日约四成半品种会抽到一条利好或利空消息，会实际影响当天价格；按北京时间 6:00 切日，期权与逆回购不参与。")

                        GuideSubheading("下委托")
                        GuideTerm("市价单", "不指定价格，按当前盘口立刻成交，买多了会有滑点。")
                        GuideTerm("限价单", "指定最高买价或最低卖价，行情触及委托价才成交。")
                        GuideTerm("条件单", "先设触发价，行情到了才自动变成市价单，常用于止损、止盈。")
                        GuideTerm("冻结", "挂单时先扣住的资金或持仓，成交或撤单后结算、退回。")
                        GuideTerm("撤单", "取消尚未成交的委托。")
                        GuideTerm("部分成交", "挂单数量大于盘口能吃的量，只成交了一部分。")
                        GuideTerm("滑点", "预期成交价与实际成交价之间的差。")

                        GuideSubheading("看账户")
                        GuideTerm("可用资金", "现在能拿来买入的金币，不含已冻结部分。")
                        GuideTerm("持仓市值", "全部持仓按现价折算的总价值。")
                        GuideTerm("总资产", "可用资金 + 冻结资金 + 等待结算的竞猜本金 + 持仓市值 + 融券保证金与浮盈 − 融资负债。")
                        GuideTerm("成本价", "买入的加权平均价，含佣金；加仓、分红送转后会变化。")
                        GuideTerm("浮动盈亏", "持仓还没卖出时的账面盈亏。")
                        GuideTerm("已实现盈亏", "卖出后真正落袋的盈亏。")
                        GuideTerm("今日盈亏", "今天总资产相对昨天收盘的变化。")

                        GuideSubheading("杠杆与衍生品")
                        GuideTerm("融资", "向模拟券商借钱买股票，放大盈亏，并按日付利息。")
                        GuideTerm("融券", "借股票先卖出，等价格跌了再买回来还券，赚下跌的钱。")
                        GuideTerm("保证金", "开杠杆仓位先押上的钱，亏损最多亏掉这部分。")
                        GuideTerm("维持担保比例", "担保物 ÷ 负债；低于 150% 会被提示追保，低于 130% 会被强制平仓。")
                        GuideTerm("做多 / 做空", "赌价格上涨 / 赌价格下跌。")
                        GuideTerm("杠杆", "用较少的保证金控制更大的仓位，盈亏同倍放大。")
                        GuideTerm("每日无负债结算", "期货每天收盘按结算价结一次盈亏，保证金多退少补。")
                        GuideTerm("换月", "本月合约到期前平仓，把仓位换到下个月合约。")
                        GuideTerm("期权", "花权利金买入「到期按约定价格买卖」的权利，可能归零。")
                        GuideTerm("认购 / 认沽", "看涨期权 / 看跌期权。")
                        GuideTerm("行权价 / 到期日", "约定的买卖价格 / 权利失效的日期。")
                        GuideTerm("逆回购", "把钱按约定利率借出去几天，到期收回本金和利息，风险极低。")

                        GuideSubheading("基金与可转债")
                        GuideTerm("ETF", "像股票一样在交易所买卖的一篮子资产。")
                        GuideTerm("QDII", "投资境外市场的基金，本模拟器里为 T+0。")
                        GuideTerm("REITs", "收租型不动产基金，通常分红较高。")
                        GuideTerm("可转债", "既是债券，又能按转股价换成对应股票。")
                        GuideTerm("转股价", "一张 100 元面值的转债能换成股票的价格。")
                        GuideTerm("转股价值", "100 ÷ 转股价 × 正股现价，衡量转股划不划算。")
                        GuideTerm("溢价率", "转债现价比转股价值贵多少。")
                        GuideTerm("强赎 / 回售", "涨得太多公司可强制赎回；跌得太多持有人可卖回公司。")

                        GuideSubheading("公司行为")
                        GuideTerm("分红", "公司把利润按持仓发现金，除息日股价会相应下调。")
                        GuideTerm("送转", "每 10 股送若干股，持仓变多，股价和成本同比摊薄。")
                        GuideTerm("除权除息", "分红送转后，把股价中对应的价值扣除。")
                        GuideTerm("红利税", "持股 1 个月内 20%、1 年内 10%、超过 1 年免征。")
                    }

                    GuideSection("⑤ 看懂指标、情绪、竞猜与事件") {
                        GuideSubheading("技术指标")
                        GuideBullet("MA5 / MA10：最近 5 / 10 根 K 线的平均收盘价。MA5 上穿 MA10 叫金叉，下穿叫死叉。")
                        GuideBullet("BOLL(20,2)：20 日均线加减 2 倍标准差。价格贴近上轨偏热、贴近下轨偏冷，带宽收窄常意味着要选方向。")
                        GuideBullet("RSI(14)：70 以上常叫超买、30 以下叫超卖；强趋势里会长时间停在极值，别单独拿来抄底。")
                        GuideBullet("MACD(12,26,9)：DIF 在 DEA 上方、柱状图翻红偏多，反之为偏空；零轴附近的金叉死叉更值得留意。")
                        GuideBullet("这些都是把已发生的价格换一种画法，不是预测按钮；震荡行情里信号会反复。")

                        GuideSubheading("综合研判与市场情绪")
                        GuideBullet("综合研判把现价与 MA5/MA10、MACD 柱、RSI 打分，用「偏多 / 偏空 / 震荡」概括当前结构。")
                        GuideBullet("市场情绪按盘口买盘 40%、逐笔主动买入 35%、均线结构 25% 加权成 0–100 分，只描述当前模拟盘口的冷热。")

                        GuideSubheading("每日涨跌竞猜")
                        GuideBullet("押「模拟综合指数」今天 15:00 收盘是涨还是跌；收盘后押注顺延到下一交易日。")
                        GuideBullet("指数是全部品种当日涨跌幅的等权平均。下注立即扣本金，猜中双倍返还、猜错不退、涨跌幅四舍五入为 0.00% 时平局退款。")
                        GuideBullet("同一时间只能有一笔等待结算；战绩会保存在本地。竞猜是纯娱乐，不接真实指数。")

                        GuideSubheading("今日事件")
                        GuideBullet("每个市场日（北京时间 6:00 切日）约四成半的品种会抽到一条利好或利空消息，期权与逆回购不参与。")
                        GuideBullet("事件会实际影响当天价格，力度约为该品种自身波动率的 0.35–0.9 倍；影响在 6:00 两端归零，所以价格连续、不跳空。")
                        GuideBullet("事件按「品种 + 日期」确定性生成，同一天重开应用不会变。详情页横幅与资讯页「市场快讯」都能看到。")
                    }

                    GuideSection("⑥ 为什么下单会失败") {
                        GuideBullet("资金不足：可用资金不够「成交金额 + 佣金」。")
                        GuideBullet("数量不对：买入必须满足整手规则，卖出不能超过可卖数量。")
                        GuideBullet("涨停 / 跌停：涨停时没人卖，跌停时没人买。")
                        GuideBullet("集合竞价 / 临时停牌：只接受挂单，不会立即成交。")
                        GuideBullet("T+1：当天买的 A 股和股票 ETF，当天不能卖。")
                        GuideBullet("期权到期：到期后自动行权或作废，不能再交易。")
                        GuideBullet("融资融券：维持担保比例低于 150% 时不能新增仓位。")
                    }

                    GuideSection("⑦ 风险从低到高") {
                        GuideBullet("国债逆回购：几乎无风险，适合先熟悉操作。")
                        GuideBullet("黄金 ETF、宽基 ETF、REITs：波动相对小，适合入门。")
                        GuideBullet("A 股、B 股、可转债：中等风险，个股波动可能很大。")
                        GuideBullet("港股、QDII：中高风险，还受汇率与境外市场影响。")
                        GuideBullet("期货：3× 杠杆，可能亏光保证金。")
                        GuideBullet("期权、外汇：风险最高；期权可能直接归零，外汇为 10× 杠杆。")
                        GuideBullet("融资融券：放大盈亏，维持担保比例低于 130% 会被强制平仓。")
                    }

                    GuideSection("⑧ 建议的学习顺序") {
                        GuideStep(1, "国债逆回购：先熟悉「下单、到期、回款」的完整流程。")
                        GuideStep(2, "黄金 ETF 或宽基 ETF：练习看分时、K 线和费用。")
                        GuideStep(3, "A 股：理解整手、T+1、涨跌停和分红。")
                        GuideStep(4, "可转债：理解转股价、转股价值和强赎回售。")
                        GuideStep(5, "融资融券：用少量仓位感受杠杆与维持担保比例。")
                        GuideStep(6, "期货、期权、外汇：最后再碰，重点是先学会控制仓位。")
                    }

                    GuideSection("⑨ 下单前看三件事") {
                        GuideBullet("价格：市价单先看卖一，限价单确认委托价没填错。")
                        GuideBullet("数量：先算一手要多少钱，别一次把金币全押上。")
                        GuideBullet("费用：佣金、印花税、融资利息都会吃掉收益。")
                        Text(
                            "模拟盘里犯错最便宜。先用小仓位把规则跑通，再谈赚钱。",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Text(
                        "本说明书仅用于解释本模拟器的玩法与常见名词，不构成投资建议；" +
                            "真实证券交易请以交易所规则和持牌机构的信息为准。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideNotice() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "先记住三件事",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "1. 这是游戏：价格由确定性随机曲线与每日事件共同生成，不接真实行情，不涉及真实资金或证券交易。",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "2. 钱是农场金币：和迷你农场共用一笔钱，赚了能拿回去开垦，亏了要多种几轮。",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "3. 不构成投资建议：模拟盘用来熟悉规则，真实市场风险更高。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun GuideSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        content()
    }
}

@Composable
private fun GuideStep(number: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = "$number.",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(18.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GuideBullet(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(14.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GuideSubheading(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun GuideTerm(term: String, description: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = term,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(88.dp),
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 行情页顶部的紧凑账户条，点一下可直达持仓页。 */
@Composable
private fun AccountSummaryBar(
    coins: Int,
    totalAssets: Int,
    dayPnl: Int,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        primary.copy(alpha = 0.30f),
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ),
            )
            .border(1.dp, primary.copy(alpha = 0.28f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "总资产",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = primary.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = "模拟账户",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = primary,
                    )
                }
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = formatCoins(totalAssets),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "金币",
                    modifier = Modifier.padding(bottom = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "可用资金",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatCoins(coins),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = GOLD_COLOR,
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp),
                ) {
                    Text(
                        text = "今日盈亏",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${formatSignedCoins(dayPnl)} 金币",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = pnlColor(dayPnl),
                    )
                }
            }
        }
    }
}

/** 底部四个页面标签。 */
@Composable
private fun StockTabBar(selected: StockTab, onSelect: (StockTab) -> Unit) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        StockTab.entries.forEach { item ->
            NavigationBarItem(
                selected = item == selected,
                onClick = { onSelect(item) },
                icon = {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                label = { Text(item.label) },
            )
        }
    }
}

@Composable
private fun AccountCard(
    coins: Int,
    marketValue: Int,
    frozenCoins: Int,
    betStake: Int,
    ipoFrozen: Int,
    marginDebt: Int,
    shortMargin: Int,
    shortPnl: Int,
    maintenanceRatio: Double?,
    unrealized: Int,
    dayPnl: Int,
    costBasis: Int,
    onInfo: () -> Unit,
    onOpenFarm: () -> Unit,
    onRepayMargin: () -> Unit,
    onShowReport: () -> Unit,
    onRequestReset: () -> Unit,
    onShowAchievements: () -> Unit,
) {
    // 与 StockState.totalAssets 保持同一口径：冻结资金和竞猜在押都算资产。
    val totalAssets =
        (coins + frozenCoins + betStake + ipoFrozen + marketValue + shortMargin + shortPnl -
            marginDebt).coerceAtLeast(0)
    val returnPercent = if (costBasis > 0) {
        unrealized.toDouble() / costBasis * 100.0
    } else {
        0.0
    }
    val shape = RoundedCornerShape(22.dp)
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        primary.copy(alpha = 0.24f),
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ),
            )
            .border(1.dp, primary.copy(alpha = 0.22f), shape)
            .padding(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(primary.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AccountBalance,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(9.dp))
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

            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "总资产",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = formatCoins(totalAssets),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "金币",
                            modifier = Modifier.padding(bottom = 5.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = pnlColor(dayPnl).copy(alpha = 0.13f),
                ) {
                    Text(
                        text = "今日 ${formatSignedCoins(dayPnl)}",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = pnlColor(dayPnl),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                MoneyStat(
                    label = "可用资金",
                    value = formatCoins(coins),
                    tint = GOLD_COLOR,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                )
                MoneyStat(
                    label = "持仓市值",
                    value = formatCoins(marketValue),
                    tint = primary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                )
                MoneyStat(
                    label = "持仓盈亏",
                    value = formatSignedCoins(unrealized),
                    tint = pnlColor(unrealized),
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                )
            }

            Text(
                text = buildString {
                    append("持仓收益率 ${formatPercent(returnPercent)}")
                    if (frozenCoins > 0) append(" · 挂单冻结 $frozenCoins 金币")
                    if (betStake > 0) append(" · 竞猜在押 $betStake 金币")
                    if (ipoFrozen > 0) append(" · 打新冻结 $ipoFrozen 金币")
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (frozenCoins > 0 || betStake > 0 || ipoFrozen > 0) {
                    GOLD_COLOR
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            if (marginDebt > 0 || shortMargin > 0) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (marginDebt > 0) {
                                Text(
                                    text = "融资负债 $marginDebt 金币 · 日息 0.05%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GOLD_COLOR,
                                )
                            }
                            if (shortMargin > 0) {
                                Text(
                                    text = "融券保证金 $shortMargin 金币 · 浮动 " +
                                        "${formatSignedCoins(shortPnl)} 金币",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pnlColor(shortPnl),
                                )
                            }
                            if (maintenanceRatio != null) {
                                val low = maintenanceRatio < MARGIN_LIQUIDATION_RATIO
                                val warn = maintenanceRatio < MARGIN_WARNING_RATIO
                                Text(
                                    text = "维持担保比例 " +
                                        String.format(
                                            Locale.US,
                                            "%.1f%%",
                                            maintenanceRatio * 100,
                                        ) + " · 追保 150% / 强平 130%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        low -> MaterialTheme.colorScheme.error
                                        warn -> GOLD_COLOR
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = if (warn) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    },
                                )
                            }
                        }
                        if (marginDebt > 0) {
                            TextButton(
                                onClick = onRepayMargin,
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text("还款", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = onShowReport,
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    Text("绩效报告", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onShowAchievements,
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    Text("投资成就", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onOpenFarm,
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    Text(
                        text = "去农场赚金币",
                        style = MaterialTheme.typography.labelMedium,
                        color = primary,
                    )
                }
                TextButton(
                    onClick = onRequestReset,
                    contentPadding = PaddingValues(horizontal = 2.dp),
                ) {
                    Text(
                        text = "清空重开",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketOverview(now: Long, onSelectAsset: (StockAsset) -> Unit) {
    val changes = StockAsset.entries.map { it.changePercent(now) }
    val average = simulatedIndexChangePercent(now)
    val up = changes.count { it > 0.005 }
    val down = changes.count { it < -0.005 }
    val flat = changes.size - up - down
    val ranked = StockAsset.entries.sortedByDescending { it.changePercent(now) }
    val gainers = ranked.take(3)
    val losers = ranked.takeLast(3).reversed()
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ShowChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "模拟综合指数",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "覆盖 ${changes.size} 个品种",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatPercent(average),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = changeColor(average),
                    )
                    Text(
                        text = "较昨收",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
            ) {
                if (up > 0) {
                    Box(
                        modifier = Modifier
                            .weight(up.toFloat())
                            .fillMaxHeight()
                            .background(UP_COLOR.copy(alpha = 0.85f)),
                    )
                }
                if (flat > 0) {
                    Box(
                        modifier = Modifier
                            .weight(flat.toFloat())
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                }
                if (down > 0) {
                    Box(
                        modifier = Modifier
                            .weight(down.toFloat())
                            .fillMaxHeight()
                            .background(DOWN_COLOR.copy(alpha = 0.85f)),
                    )
                }
            }
            Row {
                Text(
                    text = "$up 涨",
                    style = MaterialTheme.typography.labelSmall,
                    color = UP_COLOR,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "$down 跌",
                    style = MaterialTheme.typography.labelSmall,
                    color = DOWN_COLOR,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "$flat 平",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MarketLeaderColumn(
                    title = "领涨",
                    assets = gainers,
                    tint = UP_COLOR,
                    now = now,
                    onSelectAsset = onSelectAsset,
                    modifier = Modifier.weight(1f),
                )
                MarketLeaderColumn(
                    title = "领跌",
                    assets = losers,
                    tint = DOWN_COLOR,
                    now = now,
                    onSelectAsset = onSelectAsset,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 概览里的领涨/领跌快捷入口，点品种直接进详情页。 */
@Composable
private fun MarketLeaderColumn(
    title: String,
    assets: List<StockAsset>,
    tint: Color,
    now: Long,
    onSelectAsset: (StockAsset) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = FontWeight.SemiBold,
        )
        assets.forEach { asset ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSelectAsset(asset) }
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = asset.displayName,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = formatPercent(asset.changePercent(now)),
                    style = MaterialTheme.typography.labelSmall,
                    color = tint,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/**
 * 每日涨跌竞猜：押今天（或下一交易日）模拟综合指数收盘涨跌。
 *
 * 下注即扣本金，猜中双倍返还、猜错本金不退、平局退款。纯娱乐玩法，
 * 不涉及真实资金或证券交易。
 */
@Composable
private fun IndexBetCard(
    state: StockState,
    coins: Int,
    now: Long,
    onPlaceBet: (Boolean, Int) -> Unit,
    onShowHistory: () -> Unit,
) {
    val active = state.activeBet
    val stakes = remember(coins) { betStakePresets(coins) }
    var directionUp by remember { mutableStateOf(true) }
    var stake by remember(coins) { mutableIntStateOf(stakes.first()) }
    var customSelected by remember(coins) { mutableStateOf(false) }
    var customAmount by rememberSaveable { mutableStateOf("") }
    val customValue = customAmount.toIntOrNull()
    val settled = state.betWins + state.betLosses
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(GOLD_COLOR.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (directionUp) {
                            Icons.Outlined.TrendingUp
                        } else {
                            Icons.Outlined.TrendingDown
                        },
                        contentDescription = null,
                        tint = if (directionUp) UP_COLOR else DOWN_COLOR,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "每日涨跌竞猜",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "押指数收盘涨跌",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (settled > 0) {
                    Text(
                        text = "${state.betWins}胜${state.betLosses}负",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (state.betHistory.isNotEmpty()) {
                    TextButton(
                        onClick = onShowHistory,
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) {
                        Text("历史", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (active != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (active.directionUp) "看涨" else "看跌",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active.directionUp) UP_COLOR else DOWN_COLOR,
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "已押 ${active.stake} 金币",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (now < active.closeTime) {
                                    // 收盘后才下注会顺延到下一个交易日，带上日期才不会误读成今天。
                                    val closeDay = beijingDayIndex(active.closeTime)
                                    val whenText = if (closeDay == beijingDayIndex(now)) {
                                        formatClock(active.closeTime)
                                    } else {
                                        // 只留「月-日」，跨年也不会有歧义。
                                        formatBeijingDate(closeDay).substringAfter('-') +
                                            " " + formatClock(active.closeTime)
                                    }
                                    "等待 $whenText 收盘结算"
                                } else {
                                    "已收盘，等待结算"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "猜中 ×2",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = directionUp,
                        onClick = { directionUp = true },
                        label = {
                            Text(
                                text = "看涨",
                                color = if (directionUp) UP_COLOR else Color.Unspecified,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.TrendingUp,
                                contentDescription = null,
                                tint = UP_COLOR,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                    FilterChip(
                        selected = !directionUp,
                        onClick = { directionUp = false },
                        label = {
                            Text(
                                text = "看跌",
                                color = if (!directionUp) DOWN_COLOR else Color.Unspecified,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.TrendingDown,
                                contentDescription = null,
                                tint = DOWN_COLOR,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    stakes.forEach { option ->
                        FilterChip(
                            selected = !customSelected && stake == option,
                            onClick = {
                                customSelected = false
                                stake = option
                            },
                            enabled = option <= coins,
                            label = { Text("$option") },
                        )
                    }
                    FilterChip(
                        selected = customSelected,
                        onClick = {
                            customSelected = true
                            stake = customValue?.takeIf { it in 1..coins } ?: 0
                        },
                        enabled = coins > 0,
                        label = { Text("自定义") },
                    )
                    FilterChip(
                        selected = !customSelected && coins > 0 && stake == coins,
                        onClick = {
                            customSelected = false
                            stake = coins
                        },
                        enabled = coins > 0,
                        label = { Text("全押") },
                    )
                }
                if (customSelected) {
                    val invalid = customAmount.isNotBlank() &&
                        (customValue == null || customValue <= 0 || customValue > coins)
                    OutlinedTextField(
                        value = customAmount,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(9)
                            customAmount = digits
                            stake = digits.toIntOrNull()?.takeIf { it > 0 } ?: 0
                        },
                        label = { Text("自定义金额") },
                        supportingText = {
                            Text(
                                if (invalid) {
                                    "请输入 1–$coins 之间的金币数"
                                } else {
                                    "可下注 1–$coins 金币，也可以用「全押」"
                                },
                            )
                        },
                        isError = invalid,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(
                    onClick = { onPlaceBet(directionUp, stake) },
                    enabled = coins >= stake && stake > 0,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            stake <= 0 ->
                                if (customSelected) "请输入有效的下注金额" else "金币不足，去农场收一轮"
                            coins < stake -> "金币不足，去农场收一轮"
                            else -> "下注 $stake 金币 · ${if (directionUp) "看涨" else "看跌"}"
                        },
                    )
                }
            }

            state.lastBetResult?.let { result ->
                val tone = when {
                    result.flat -> MaterialTheme.colorScheme.onSurfaceVariant
                    result.won -> UP_COLOR
                    else -> DOWN_COLOR
                }
                Text(
                    text = buildString {
                        append("上次：押")
                        append(if (result.directionUp) "看涨" else "看跌")
                        append(" · 指数 ")
                        append(formatPercent(result.changePercent))
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = when {
                        result.flat -> "平局，本金已退回"
                        result.won -> "命中 +${formatCoins(result.payout - result.stake)} 金币"
                        else -> "未中 -${formatCoins(result.stake)} 金币"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tone,
                )
            }

            Text(
                text = "猜中双倍返还，猜错本金不退，平局退款；仅娱乐模拟，" +
                    "不涉及真实资金或证券交易。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            )
        }
    }
}

/**
 * 模拟打新：按交易日生成一只虚构新股，冻结金币申购，上市首日按模拟
 * 开盘价自动卖出。中签率与首日价格都是本地确定性生成，不联网。
 */
@Composable
private fun IpoCard(
    state: StockState,
    coins: Int,
    now: Long,
    onSubscribe: (IpoOffer, Int) -> Unit,
    onShowHistory: () -> Unit,
) {
    val day = StockMarket.CN.currentOrNextTradingDay(now)?.dayIndex ?: return
    val offer = remember(day) { ipoOfferForDay(day) }
    var lots by remember(day) { mutableIntStateOf(1) }
    val pending = state.ipo
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(BOLL_UPPER_COLOR.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Newspaper,
                        contentDescription = null,
                        tint = BOLL_UPPER_COLOR,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "新股申购",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "模拟打新 · 上市首日自动卖出",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.ipoHistory.isNotEmpty()) {
                    TextButton(
                        onClick = onShowHistory,
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) {
                        Text("记录", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (pending != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "${pending.name} ${pending.code}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "已申购 ${pending.lots} 手 · 冻结 ${pending.cost} 金币 · " +
                                "发行价 ${formatPrice(pending.issuePrice)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${formatBeijingDate(pending.listingDay)} 09:30 上市，" +
                                "开盘后自动结算中签与卖出",
                            style = MaterialTheme.typography.labelSmall,
                            color = GOLD_COLOR,
                        )
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${offer.name} ${offer.code}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "发行价 ${formatPrice(offer.issuePrice)} · " +
                                "一手 ${offer.lotSize} 股需 ${offer.lotCost} 金币 · " +
                                "${formatBeijingDate(offer.listingDay)} 上市",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..MAX_IPO_LOTS).forEach { option ->
                        FilterChip(
                            selected = lots == option,
                            onClick = { lots = option },
                            label = { Text("$option 手") },
                        )
                    }
                }
                val cost = offer.lotCost * lots
                Button(
                    onClick = { onSubscribe(offer, lots) },
                    enabled = cost <= coins && cost > 0,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (cost <= coins) {
                            "申购 $lots 手 · 冻结 $cost 金币"
                        } else {
                            "可用资金不足，需要 $cost 金币"
                        },
                    )
                }
                Text(
                    text = "每 5 手约中 1 手，另有 30% 机会多中 1 手；未中签全额退款。" +
                        "纯模拟玩法，不对应任何真实公司或证券。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.ipoHistory.firstOrNull()?.let { result ->
                Text(
                    text = buildString {
                        append("上次：${result.name} ")
                        if (result.allocated <= 0) {
                            append("未中签，已全额退款")
                        } else {
                            append("中签 ${result.allocated} 手，首日 ")
                            append(formatPrice(result.salePrice))
                            append(" 卖出，净赚 ")
                            append(formatSignedCoins(result.netPnl))
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (result.allocated > 0 && result.netPnl > 0) {
                        UP_COLOR
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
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
    short: ShortPosition?,
    history: List<StockTrade>,
    coins: Int,
    frozenSell: Int,
    cbEvent: CbEvent?,
    onRequestBuy: (Int) -> Unit,
    onRequestSell: (Int) -> Unit,
    onRequestLimitBuy: (Double?) -> Unit,
    onRequestLimitSell: (Double?) -> Unit,
    onRequestConditionBuy: () -> Unit,
    onRequestConditionSell: () -> Unit,
    onRequestAlert: () -> Unit,
    onRequestTrailingStop: () -> Unit,
    onRequestMarginBuy: () -> Unit,
    onRequestShortSell: () -> Unit,
    onRequestCoverShort: () -> Unit,
    onRequestConvertBond: () -> Unit,
    onRequestPutBond: () -> Unit,
) {
    val price = asset.priceAt(now)
    val change = asset.changePercent(now)
    val stats = asset.dayStats(now)
    val marketState = asset.marketState(now)
    val halt = asset.activeHalt(now)
    val dayIndex = beijingDayIndex(now)
    val quantity = holding?.quantity ?: 0
    val sellable = ((holding?.sellable(asset, dayIndex) ?: 0) - frozenSell)
        .coerceAtLeast(0)
    val maxBuy = asset.maxBuyQuantity(coins, price)
    val oneLot = asset.oneLotQuantity
    val canBuyOne = coins >= asset.buyCost(oneLot, price)
    val canBuyTen = coins >= asset.buyCost(oneLot * 10, price)
    // A 股、基金、转债按「手」显示，美股、期权等按原始单位显示。
    val oneLotLabel = if (asset.lotSize > 1) "1 手" else "$oneLot ${asset.unit}"
    // 同一期逆回购到期前不能加仓，到期自动到账后再买。
    val repoLocked = asset.isRepo && holding != null
    val pnl = holding?.unrealizedPnl(asset, price) ?: 0
    val optionExpired = asset.optionExpired(now)
    val canOpen = !optionExpired
    val maxMarginBuy = if (asset.marginEligible) {
        asset.maxBuyQuantity(coins * 2, price)
    } else {
        0
    }
    val maxShort = if (asset.shortEligible) {
        asset.maxShortQuantity(coins, price)
    } else {
        0
    }
    val shortPnl = short?.pnl(asset, price) ?: 0
    val compactPadding = PaddingValues(horizontal = 4.dp)
    val phaseColor = when (marketState.phase) {
        MarketPhase.OPEN -> DOWN_COLOR
        MarketPhase.AUCTION, MarketPhase.CLOSING_AUCTION, MarketPhase.HALTED,
        MarketPhase.LUNCH -> GOLD_COLOR
        MarketPhase.CLOSED, MarketPhase.WEEKEND, MarketPhase.HOLIDAY ->
            MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val heroShape = RoundedCornerShape(20.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(heroShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.20f),
                            MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ),
                )
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.20f), heroShape)
                .padding(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        text = asset.priceText(price),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = changeColor(change),
                    )
                    Text(
                        text = "金币",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(3.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = changeColor(change).copy(alpha = 0.14f),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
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
                                text = formatPercent(change),
                                style = MaterialTheme.typography.labelSmall,
                                color = changeColor(change),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Text(
                        text = "较昨收",
                        modifier = Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                if (asset.isFutures) {
                    val contract = asset.futuresContractAt(now)
                    Tag(
                        text = "合约 ${contract.month}",
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    Tag(
                        text = "到期 ${formatOrderDeadline(contract.expiryAt)}",
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    Tag(text = "每日结算", color = MaterialTheme.colorScheme.tertiary)
                }
                if (asset.tPlusOne) {
                    Tag(text = "T+1", color = GOLD_COLOR)
                }
                if (asset.paysDividend && asset.dividendPerShare > 0.0) {
                    Tag(
                        text = "年分红 ~" + String.format(
                            Locale.US,
                            "%.1f%%",
                            asset.dividendYield * 100,
                        ),
                        color = GOLD_COLOR,
                    )
                }
                if (asset.bonusRatioPerYear > 0.0) {
                    Tag(
                        text = "10送${(asset.bonusRatioPerYear * 10).toInt()}",
                        color = GOLD_COLOR,
                    )
                }
                if (asset.dailyLimit > 0) {
                    Tag(
                        text = "涨跌停 ±${(asset.dailyLimit * 100).toInt()}%",
                    )
                }
                if (asset.isOption) {
                    Tag(
                        text = if (asset.optionIsCall) "认购" else "认沽",
                        color = if (asset.optionIsCall) UP_COLOR else DOWN_COLOR,
                    )
                    Tag("行权价 ${asset.priceText(asset.optionStrike ?: 0.0)}")
                    Tag(
                        text = if (optionExpired) {
                            "本月已到期"
                        } else {
                            "到期 ${formatOrderDeadline(asset.optionExpiryAt(now))}"
                        },
                        color = if (optionExpired) {
                            MaterialTheme.colorScheme.error
                        } else {
                            GOLD_COLOR
                        },
                    )
                }
                if (asset.isRepo) {
                    Tag(
                        text = "年化 ${String.format(Locale.US, "%.1f%%", asset.annualRate * 100)}",
                        color = GOLD_COLOR,
                    )
                    Tag("每日计息")
                }
                if (asset.marginEligible) {
                    Tag(
                        text = "融资融券标的",
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Text(
                text = asset.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            asset.currentEvent(now)?.let { event ->
                val impact = asset.eventPriceImpact(now)
                val tint = if (event.isPositive) UP_COLOR else DOWN_COLOR
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tint.copy(alpha = 0.10f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Newspaper,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "今日事件 · ${if (event.isPositive) "偏多" else "偏空"} " +
                                    formatPercent(impact * 100),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = tint,
                            )
                            Text(
                                text = event.title,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = event.body,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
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
                when {
                    marketState.isAuction -> Text(
                        text = "集合竞价中，${formatClock(marketState.dayStart)} 开盘后按盘口撮合，" +
                            "期间可以先挂限价单",
                        style = MaterialTheme.typography.labelSmall,
                        color = GOLD_COLOR.copy(alpha = 0.9f),
                    )
                    marketState.isClosingAuction -> Text(
                        text = "收盘集合竞价中，${formatClock(marketState.dayEnd)} 按盘口一次性撮合，" +
                            "期间可继续挂限价单",
                        style = MaterialTheme.typography.labelSmall,
                        color = GOLD_COLOR.copy(alpha = 0.9f),
                    )
                    marketState.isHalted -> Text(
                        text = "因「${halt?.reason ?: "重大事项"}」临时停牌，价格冻结，" +
                            "${marketState.detail}；期间只能挂单、不撮合",
                        style = MaterialTheme.typography.labelSmall,
                        color = GOLD_COLOR.copy(alpha = 0.9f),
                    )
                    !marketState.isOpen -> Text(
                        text = "休市期间按最近收盘价模拟成交（盘后）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
            }
            }
        }

        // 走势图单独成卡，避免详情页变成一整块没有层次的长卡片。
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            ),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                PriceChart(
                    asset = asset,
                    now = now,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        val sentimentMinute = now / 60_000L
        val sentiment = remember(asset, sentimentMinute) { asset.marketSentiment(now) }
        sentiment?.let { SentimentCard(it) }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            ),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                OrderBookPanel(
                    asset = asset,
                    now = now,
                    history = history,
                    onPickAsk = { onRequestLimitBuy(it) },
                    onPickBid = { onRequestLimitSell(it) },
                )
            }
        }

        // 持仓、条款与下单按钮收进同一张「交易操作」卡。
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "交易操作",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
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
                        if (sellable + frozenSell < quantity) {
                            Text(
                                text = "今日买入的 ${quantity - sellable - frozenSell}" +
                                    "${asset.unit} T+1，明天可卖",
                                style = MaterialTheme.typography.labelSmall,
                                color = GOLD_COLOR,
                            )
                        }
                        if (frozenSell > 0) {
                            Text(
                                text = "卖单已冻结 $frozenSell${asset.unit}，撤单后恢复",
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

            if (asset.isConvertible) {
                val status = asset.cbStatus(now)
                val stock = asset.conversionUnderlying
                val convertible = holding != null && holding.quantity > 0
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "可转债条款",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = GOLD_COLOR,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "转股价 ${String.format(Locale.US, "%.2f", asset.conversionPrice)} 元/股",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (status != null) {
                            Text(
                                text = "正股 ${stock?.displayName ?: "-"} " +
                                    "${stock?.priceText(stock.priceAt(now)) ?: "-"} 金币 · " +
                                    "转股价值 ${String.format(Locale.US, "%.2f", status.conversionValue)} 元/张 · " +
                                    "溢价率 ${formatPercent(status.premiumPercent)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "近 30 个交易日：${status.redeemHits} 日达到强赎线（130%），" +
                                    "${status.putHits} 日低于回售线（70%）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (cbEvent != null) {
                            val deadline = formatBeijingDate(cbEvent.deadlineDay)
                            Text(
                                text = if (cbEvent.kind == CbEventKind.REDEEM) {
                                    "强赎公告：$deadline 收盘按 " +
                                        "${asset.priceText(cbEvent.price)} 元/张赎回；" +
                                        "未卖出或转股的持仓将被自动赎回。"
                                } else {
                                    "回售公告：$deadline 收盘前可按 " +
                                        "${asset.priceText(cbEvent.price)} 元/张回售，过期作废。"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (cbEvent.kind == CbEventKind.REDEEM) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    GOLD_COLOR
                                },
                            )
                        }
                        if (convertible) {
                            val shares = asset.conversionShares(quantity)
                            val cash = asset.conversionRemainderCash(
                                quantity,
                                stock?.priceAt(now) ?: 0.0,
                            )
                            Text(
                                text = "持有 $quantity 张，全部转股可得 $shares" +
                                    "${stock?.unit ?: "股"}" +
                                    if (cash > 0) "，零股现金 $cash 金币" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onRequestConvertBond,
                                    enabled = shares > 0,
                                    contentPadding = compactPadding,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("转股", style = MaterialTheme.typography.labelMedium)
                                }
                                if (cbEvent?.kind == CbEventKind.PUT) {
                                    Button(
                                        onClick = onRequestPutBond,
                                        contentPadding = compactPadding,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text("全部回售", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "买入后可在公告期内把转债按面值换成" +
                                    "${stock?.displayName ?: "正股"}；不足 1 股的部分按正股价折现。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (asset.isOption && holding != null && holding.expiry > 0L) {
                Text(
                    text = "本张合约到期 ${formatOrderDeadline(holding.expiry)}，" +
                        "到期按内在价值自动行权或作废",
                    style = MaterialTheme.typography.labelSmall,
                    color = GOLD_COLOR,
                )
            }

            if (short != null) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = if (asset.isFutures) {
                            "空单 ${short.quantity}${asset.unit} · 开空均价 " +
                                "${asset.priceText(short.avgPrice)} · 保证金 " +
                                "${formatCoins(short.marginCoins)} 金币"
                        } else {
                            "融券 ${short.quantity}${asset.unit} · 卖出均价 " +
                                "${asset.priceText(short.avgPrice)} · 保证金 " +
                                "${formatCoins(short.marginCoins)} 金币 · 费用 " +
                                "${formatCoins(short.feeCoins)} 金币"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = GOLD_COLOR,
                    )
                    Text(
                        text = if (asset.isFutures) {
                            "空单浮动 ${formatSignedCoins(shortPnl)} 金币 · " +
                                "平空后释放保证金"
                        } else {
                            "融券浮动 ${formatSignedCoins(shortPnl)} 金币 · " +
                                "买券还券后释放保证金"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = pnlColor(shortPnl),
                    )
                }
            }

            Text(
                text = buildString {
                    append("1 ${asset.unit}约 ")
                    append(asset.priceText(price * asset.marginRatio * asset.contractSize))
                    append(" 金币 · 佣金 0.1%（最低 1）")
                    if (asset.stampDutyApplicable) append(" · 卖出印花税 0.05%")
                    if (asset.dailyLimit > 0.0) {
                        append(" · 涨跌停 ±${(asset.dailyLimit * 100).toInt()}%")
                    }
                    if (asset.leverage > 1) {
                        append(" · 杠杆放大盈亏，可能亏光保证金")
                    }
                    if (asset.isFutures) {
                        append(" · 最后交易日收盘按结算价现金交割")
                    }
                    if (asset.contractSize > 1) {
                        append(" · 1${asset.unit}=${asset.contractSize}份")
                    }
                    if (asset.isOption) {
                        append(" · 到期按内在价值自动结算")
                    }
                    if (asset.isRepo) {
                        append(" · 到期自动返还本金与利息")
                        holding?.let {
                            if (it.openedDay > 0L) {
                                append("（${formatDayLabel(asset.repoMaturityDay(it.openedDay))}）")
                            }
                        }
                    }
                    append(" · 振幅 ")
                    append(formatUnsignedPercent(stats.amplitudePercent))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onRequestBuy(oneLot) },
                    enabled = canOpen && !repoLocked && canBuyOne,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (asset.isFutures) "开多 $oneLotLabel" else "买 $oneLotLabel",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                OutlinedButton(
                    onClick = { onRequestBuy(oneLot * 10) },
                    enabled = canOpen && !repoLocked && canBuyTen,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = when {
                            asset.isFutures -> "开多 10 手"
                            asset.lotSize > 1 -> "买 10 手"
                            else -> "买 ${oneLot * 10} ${asset.unit}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Button(
                    onClick = { onRequestBuy(maxBuy) },
                    enabled = canOpen && !repoLocked && maxBuy > 0,
                    contentPadding = compactPadding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        if (asset.isFutures) "开多满仓" else "买满",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (!asset.isRepo) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onRequestSell(oneLot) },
                        enabled = canOpen && sellable >= oneLot,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (asset.isFutures) "平多 $oneLotLabel" else "卖 $oneLotLabel",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    OutlinedButton(
                        onClick = { onRequestSell(oneLot * 10) },
                        enabled = canOpen && sellable >= oneLot * 10,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = when {
                                asset.isFutures -> "平多 10 手"
                                asset.lotSize > 1 -> "卖 10 手"
                                else -> "卖 ${oneLot * 10} ${asset.unit}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Button(
                        onClick = { onRequestSell(sellable) },
                        enabled = canOpen && sellable > 0,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (asset.isFutures) "全平" else "全卖",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            if (!asset.isOption && !asset.isRepo) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onRequestLimitBuy(null) },
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (asset.isFutures) "限价开多" else "限价买入",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    OutlinedButton(
                        onClick = { onRequestLimitSell(null) },
                        enabled = sellable > 0,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (asset.isFutures) "限价平多" else "限价卖出",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            if (!asset.isOption && !asset.isRepo) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onRequestConditionBuy,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (asset.isFutures) "条件开多" else "条件买入",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    OutlinedButton(
                        onClick = onRequestConditionSell,
                        enabled = sellable > 0,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (asset.isFutures) "条件平多" else "条件卖出",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            if (!asset.isOption && !asset.isRepo) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onRequestAlert,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("到价提醒", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onRequestTrailingStop,
                        enabled = sellable > 0,
                        contentPadding = compactPadding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("追踪止损", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (asset.marginEligible || asset.shortEligible || short != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (asset.marginEligible) {
                        OutlinedButton(
                            onClick = onRequestMarginBuy,
                            enabled = canOpen && maxMarginBuy > 0,
                            contentPadding = compactPadding,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                "融资买入",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    if (asset.shortEligible) {
                        OutlinedButton(
                            onClick = onRequestShortSell,
                            enabled = canOpen && maxShort > 0,
                            contentPadding = compactPadding,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                if (asset.isFutures) "开空" else "融券卖出",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    if (short != null) {
                        OutlinedButton(
                            onClick = onRequestCoverShort,
                            contentPadding = compactPadding,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                if (asset.isFutures) "平空" else "买券还券",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * 市场快讯卡片：今日事件、转债公告、持仓异动、估值跟踪与到期提醒。
 *
 * 快讯由当前模拟行情与账户状态确定性生成，不接入真实资讯。「今日事件」
 * 描述的是行情本身，会实际影响对应品种的价格；其余条目只作信息展示。
 */
@Composable
private fun MarketNewsCard(news: List<MarketNews>, showAll: Boolean = false) {
    if (news.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val shown = if (showAll || expanded) news else news.take(3)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Newspaper,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "市场快讯",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = "模拟资讯",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            shown.forEach { item ->
                val tint = when (item.tone) {
                    NewsTone.POSITIVE -> UP_COLOR
                    NewsTone.NEGATIVE -> DOWN_COLOR
                    NewsTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tint,
                    )
                    Text(
                        text = item.body,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!showAll && news.size > 3) {
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(
                        text = if (expanded) "收起" else "展开全部 ${news.size} 条",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

/**
 * 五档买卖盘与成交明细，两者用顶部标签切换。
 *
 * 卖盘从上到下由远及近，买盘由近及远；点击盘口任意价位会打开
 * 限价委托对话框并预填该价格。成交明细按时间从新到旧，用户自己的
 * 成交会高亮并标上「我」。
 */
@Composable
private fun OrderBookPanel(
    asset: StockAsset,
    now: Long,
    history: List<StockTrade>,
    onPickAsk: (Double) -> Unit,
    onPickBid: (Double) -> Unit,
) {
    var showTicks by remember(asset.id) { mutableStateOf(false) }
    val book = asset.orderBook(now)
    val price = asset.priceAt(now)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DepthTab(
                text = "五档盘口",
                selected = !showTicks,
                onClick = { showTicks = false },
            )
            Spacer(Modifier.width(14.dp))
            DepthTab(
                text = "成交明细",
                selected = showTicks,
                onClick = { showTicks = true },
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    showTicks -> "最新在上"
                    book == null -> "固定价成交"
                    else -> "点击价格挂限价单"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (book == null) {
            Text(
                text = "逆回购按 ${asset.priceText(price)} 金币/份固定价成交，没有买卖盘口。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        if (showTicks) {
            TickTape(asset = asset, now = now, history = history)
        } else {
            book.asks.asReversed().forEach { level ->
                OrderBookRow(
                    asset = asset,
                    level = level,
                    isAsk = true,
                    onClick = { onPickAsk(level.price) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = asset.priceText(price),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = changeColor(asset.changePercent(now)),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "现价 · 价差 ${asset.priceText(book.bestAsk - book.bestBid)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "买盘 ${formatCoins(book.bidDepth)} · 卖盘 ${formatCoins(book.askDepth)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            book.bids.forEach { level ->
                OrderBookRow(
                    asset = asset,
                    level = level,
                    isAsk = false,
                    onClick = { onPickBid(level.price) },
                )
            }
        }
    }
}

@Composable
private fun DepthTab(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 2.dp),
    )
}

/** 逐笔成交明细：模拟的每分钟成交，加上用户自己的成交记录。 */
@Composable
private fun TickTape(asset: StockAsset, now: Long, history: List<StockTrade>) {
    val market = asset.recentTicks(now, count = 12)
    val cutoff = (market.firstOrNull()?.timeMillis ?: now) - 30 * 60_000L
    val mine = history
        .filter { it.assetId == asset.id && it.timeMillis >= cutoff }
        .map { trade ->
            TradeTick(
                timeMillis = trade.timeMillis,
                price = trade.price,
                quantity = trade.quantity,
                isBuy = trade.isBuy,
                mine = true,
            )
        }
    val ticks = (market + mine)
        .sortedByDescending { it.timeMillis }
        .take(12)
    if (ticks.isEmpty()) {
        Text(
            text = "暂时没有成交，等待开盘后的第一笔。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    ticks.forEach { tick -> TickRow(asset, tick) }
}

@Composable
private fun TickRow(asset: StockAsset, tick: TradeTick) {
    val color = if (tick.isBuy) UP_COLOR else DOWN_COLOR
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = if (tick.mine) 0.12f else 0.04f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatClock(tick.timeMillis),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(52.dp),
        )
        Text(
            text = asset.priceText(tick.price),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        if (tick.mine) {
            Tag(text = "我", color = color)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = "${if (tick.isBuy) "买" else "卖"} " +
                "${formatCoins(tick.quantity)} ${asset.unit}",
            style = MaterialTheme.typography.labelSmall,
            color = color,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.2f),
        )
    }
}

@Composable
private fun OrderBookRow(
    asset: StockAsset,
    level: OrderBookLevel,
    isAsk: Boolean,
    onClick: () -> Unit,
) {
    val color = if (isAsk) DOWN_COLOR else UP_COLOR
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (isAsk) "卖" else "买",
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.width(22.dp),
        )
        Text(
            text = asset.priceText(level.price),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = if (level.quantity > 0) {
                "${formatCoins(level.quantity)} ${asset.unit}"
            } else {
                "—"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.2f),
        )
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
    if (marketState.isAuction) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "集合竞价中",
                    style = MaterialTheme.typography.labelMedium,
                    color = GOLD_COLOR,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${formatClock(marketState.dayStart)} 开盘后生成分时",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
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
    val crossColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    var cursor by remember(asset) { mutableStateOf<Int?>(null) }

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(points.size) {
                    detectTapGestures { offset ->
                        val index = (offset.x / size.width * (points.size - 1))
                            .roundToInt()
                            .coerceIn(0, points.lastIndex)
                        cursor = if (cursor == index) null else index
                    }
                }
                .pointerInput(points.size) {
                    // 只认横向拖动：竖向滑动要留给页面滚动，否则图表会吃掉手势。
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            cursor = (offset.x / size.width * (points.size - 1))
                                .roundToInt()
                                .coerceIn(0, points.lastIndex)
                        },
                        onHorizontalDrag = { change, _ ->
                            cursor = (change.position.x / size.width * (points.size - 1))
                                .roundToInt()
                                .coerceIn(0, points.lastIndex)
                        },
                    )
                },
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
            cursor?.let { raw ->
                val index = raw.coerceIn(0, points.lastIndex)
                val x = stepX * index
                val y = yOf(points[index])
                drawLine(
                    color = crossColor,
                    start = Offset(x, 0f),
                    end = Offset(x, height),
                    strokeWidth = 1f,
                )
                drawLine(
                    color = crossColor,
                    start = Offset(0f, y),
                    end = Offset(width, y),
                    strokeWidth = 1f,
                )
                drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = Offset(x, y))
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "分时",
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
            Spacer(Modifier.weight(1f))
            val index = cursor?.coerceIn(0, points.lastIndex)
            if (index != null) {
                val spanMillis = marketState.dayStart.let {
                    maxOf(it, if (now < marketState.dayEnd) now else marketState.dayEnd)
                } - marketState.dayStart
                val time = marketState.dayStart + spanMillis * index / 120
                val value = points[index]
                Text(
                    text = "${formatClock(time)} · ${asset.priceText(value)} · " +
                        formatPercent((value / prevClose - 1.0) * 100.0),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (value >= prevClose) UP_COLOR else DOWN_COLOR,
                )
            } else {
                Text(
                    text = "${formatClock(marketState.dayStart)} - " +
                        formatClock(if (now < marketState.dayEnd) now else marketState.dayEnd) +
                        " · 点按查看",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
            }
        }
    }
}

/** 详情卡里的图表模式。 */
private enum class ChartMode(val label: String) {
    TIME("分时"),
    DAY("日K"),
    WEEK("周K"),
}

/** K 线下方可切换的技术指标。 */
private enum class ChartIndicator(val label: String) {
    MA("均线"),
    BOLL("BOLL"),
    RSI("RSI"),
    MACD("MACD"),
}

@Composable
private fun PriceChart(asset: StockAsset, now: Long, modifier: Modifier = Modifier) {
    var mode by remember(asset.id) { mutableStateOf(ChartMode.TIME) }
    var indicator by remember(asset.id) { mutableStateOf(ChartIndicator.MA) }
    val minuteKey = now / 60_000L
    val bars = remember(asset, mode, minuteKey) {
        when (mode) {
            ChartMode.DAY -> asset.dailyBars(now, 40)
            ChartMode.WEEK -> asset.weeklyBars(now, 24)
            ChartMode.TIME -> emptyList()
        }
    }
    val analysis = remember(bars) { analyzeTechnicals(bars) }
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
                    text = if (bars.isEmpty()) "暂无数据" else "共 ${bars.size} 根",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (mode != ChartMode.TIME) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "指标",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(4.dp))
                ChartIndicator.entries.forEach { item ->
                    val selected = item == indicator
                    TextButton(
                        onClick = { indicator = item },
                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
                        modifier = Modifier.height(26.dp),
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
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

            ChartMode.DAY, ChartMode.WEEK -> {
                val hasSubPanel = indicator == ChartIndicator.RSI || indicator == ChartIndicator.MACD
                CandleChart(
                    bars = bars,
                    analysis = analysis,
                    indicator = indicator,
                    label = if (mode == ChartMode.DAY) "日K · 40 个交易日" else "周K · 24 周",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (hasSubPanel) 132.dp else 150.dp),
                )
                if (hasSubPanel) {
                    IndicatorPanel(
                        analysis = analysis,
                        indicator = indicator,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .height(58.dp),
                    )
                }
                if (analysis.closes.isNotEmpty()) {
                    Row(
                        modifier = Modifier.padding(top = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .background(technicalVerdictColor(analysis.verdict), CircleShape),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = analysis.summary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun technicalVerdictColor(verdict: String): Color = when (verdict) {
    "偏多" -> UP_COLOR
    "偏空" -> DOWN_COLOR
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun CandleChart(
    bars: List<DailyBar>,
    analysis: TechnicalAnalysis,
    indicator: ChartIndicator,
    label: String,
    modifier: Modifier = Modifier,
) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val crossColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    var cursor by remember(bars) { mutableStateOf<Int?>(null) }
    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(bars.size) {
                    if (bars.isEmpty()) return@pointerInput
                    detectTapGestures { offset ->
                        val index = (offset.x / size.width * bars.size)
                            .toInt()
                            .coerceIn(0, bars.lastIndex)
                        cursor = if (cursor == index) null else index
                    }
                }
                .pointerInput(bars.size) {
                    if (bars.isEmpty()) return@pointerInput
                    // 只认横向拖动，竖向留给页面滚动。
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            cursor = (offset.x / size.width * bars.size)
                                .toInt()
                                .coerceIn(0, bars.lastIndex)
                        },
                        onHorizontalDrag = { change, _ ->
                            cursor = (change.position.x / size.width * bars.size)
                                .toInt()
                                .coerceIn(0, bars.lastIndex)
                        },
                    )
                },
        ) {
            if (bars.isEmpty()) return@Canvas
            val bands = if (indicator == ChartIndicator.BOLL) {
                analysis.boll.filterNotNull()
            } else {
                emptyList()
            }
            val minValue = minOf(
                bars.minOf { it.low },
                bands.minOfOrNull { it.lower } ?: Double.MAX_VALUE,
            )
            val maxValue = maxOf(
                bars.maxOf { it.high },
                bands.maxOfOrNull { it.upper } ?: -Double.MAX_VALUE,
            )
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
            when (indicator) {
                ChartIndicator.MA -> {
                    drawMovingAverage(bars, period = 5, color = GOLD_COLOR, slot = slot) {
                        yOf(it)
                    }
                    drawMovingAverage(bars, period = 10, color = MA10_COLOR, slot = slot) {
                        yOf(it)
                    }
                }
                ChartIndicator.BOLL -> drawBollBands(analysis, slot) { yOf(it) }
                ChartIndicator.RSI, ChartIndicator.MACD -> Unit
            }
            cursor?.let { raw ->
                val index = raw.coerceIn(0, bars.lastIndex)
                val bar = bars[index]
                val x = slot * index + slot / 2
                val y = yOf(bar.close)
                drawLine(
                    color = crossColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 1f,
                )
                drawLine(
                    color = crossColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                )
                drawCircle(
                    color = if (bar.isUp) UP_COLOR else DOWN_COLOR,
                    radius = 3.5.dp.toPx(),
                    center = Offset(x, y),
                )
            }
        }
        val picked = cursor?.let { bars.getOrNull(it) }
        if (picked != null) {
            val index = bars.indexOf(picked)
            val prev = bars.getOrNull(index - 1)?.close ?: picked.open
            val changePercent = (picked.close / prev - 1.0) * 100.0
            Text(
                text = "${formatDayLabel(picked.dayIndex)} · 开 " +
                    "${formatPrice(picked.open)} 高 ${formatPrice(picked.high)} " +
                    "低 ${formatPrice(picked.low)} 收 ${formatPrice(picked.close)} · " +
                    formatPercent(changePercent),
                style = MaterialTheme.typography.labelSmall,
                color = if (changePercent >= 0) UP_COLOR else DOWN_COLOR,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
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

private fun DrawScope.drawBollBands(
    analysis: TechnicalAnalysis,
    slot: Float,
    yOf: (Double) -> Float,
) {
    fun drawLineAt(selector: (BollBand) -> Double, color: Color, width: Float) {
        val path = Path()
        var started = false
        analysis.boll.forEachIndexed { index, band ->
            if (band == null) return@forEachIndexed
            val x = slot * index + slot / 2
            val y = yOf(selector(band))
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }
        if (started) {
            drawPath(path = path, color = color, style = Stroke(width = width))
        }
    }
    drawLineAt({ it.upper }, BOLL_UPPER_COLOR, 1.1.dp.toPx())
    drawLineAt({ it.middle }, MA10_COLOR.copy(alpha = 0.75f), 1.dp.toPx())
    drawLineAt({ it.lower }, BOLL_LOWER_COLOR, 1.1.dp.toPx())
}

@Composable
private fun IndicatorPanel(
    analysis: TechnicalAnalysis,
    indicator: ChartIndicator,
    modifier: Modifier = Modifier,
) {
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (indicator) {
                ChartIndicator.RSI -> {
                    Text(
                        text = "RSI(14)",
                        style = MaterialTheme.typography.labelSmall,
                        color = RSI_COLOR,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    val last = analysis.rsi.lastOrNull()
                    Text(
                        text = if (last == null) {
                            "样本不足"
                        } else {
                            String.format(Locale.US, "%.1f", last)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                    )
                }
                ChartIndicator.MACD -> {
                    Text(
                        text = "MACD(12,26,9)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MACD_DIF_COLOR,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    val last = analysis.macd.lastOrNull()
                    Text(
                        text = if (last == null) {
                            "样本不足"
                        } else {
                            "DIF ${formatMacdValue(last.dif)} · " +
                                "DEA ${formatMacdValue(last.dea)}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                    )
                }
                else -> Unit
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 3.dp),
        ) {
            if (indicator == ChartIndicator.RSI) {
                val values = analysis.rsi
                val firstIndex = values.indexOfFirst { it != null }
                if (firstIndex < 0) return@Canvas
                val slot = size.width / values.size
                fun yOf(value: Double): Float =
                    ((1.0 - value.coerceIn(0.0, 100.0) / 100.0) * size.height).toFloat()
                listOf(30.0, 70.0).forEach { level ->
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, yOf(level)),
                        end = Offset(size.width, yOf(level)),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
                    )
                }
                val path = Path()
                var started = false
                values.forEachIndexed { index, value ->
                    if (value == null) return@forEachIndexed
                    val x = slot * index + slot / 2
                    val y = yOf(value)
                    if (!started) {
                        path.moveTo(x, y)
                        started = true
                    } else {
                        path.lineTo(x, y)
                    }
                }
                if (started) {
                    drawPath(
                        path = path,
                        color = RSI_COLOR,
                        style = Stroke(width = 1.3.dp.toPx()),
                    )
                }
            } else if (indicator == ChartIndicator.MACD) {
                val points = analysis.macd.mapNotNull { it }
                if (points.isEmpty()) return@Canvas
                val allValues = points.flatMap { listOf(it.dif, it.dea, it.histogram) } + 0.0
                val minValue = allValues.min()
                val maxValue = allValues.max()
                val span = (maxValue - minValue).coerceAtLeast(0.000001)
                val slot = size.width / points.size
                fun yOf(value: Double): Float =
                    ((maxValue - value) / span * size.height).toFloat()
                drawLine(
                    color = gridColor,
                    start = Offset(0f, yOf(0.0)),
                    end = Offset(size.width, yOf(0.0)),
                    strokeWidth = 1f,
                )
                val barWidth = (slot * 0.5f).coerceAtLeast(1f)
                points.forEachIndexed { index, point ->
                    val x = slot * index + slot / 2
                    val zeroY = yOf(0.0)
                    val valueY = yOf(point.histogram)
                    drawRect(
                        color = if (point.histogram >= 0) {
                            UP_COLOR.copy(alpha = 0.65f)
                        } else {
                            DOWN_COLOR.copy(alpha = 0.65f)
                        },
                        topLeft = Offset(x - barWidth / 2, minOf(zeroY, valueY)),
                        size = Size(barWidth, abs(valueY - zeroY).coerceAtLeast(0.8f)),
                    )
                }
                listOf(
                    MACD_DIF_COLOR to { point: MacdPoint -> point.dif },
                    MACD_DEA_COLOR to { point: MacdPoint -> point.dea },
                ).forEach { (color, selector) ->
                    val path = Path()
                    points.forEachIndexed { index, point ->
                        val x = slot * index + slot / 2
                        val y = yOf(selector(point))
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(width = 1.1.dp.toPx()),
                    )
                }
            }
        }
    }
}

/** 详情页的多空情绪卡：盘口、逐笔与均线三个维度的加权结果。 */
@Composable
private fun SentimentCard(sentiment: MarketSentiment) {
    val toneColor = when (sentiment.label) {
        "偏多" -> UP_COLOR
        "偏空" -> DOWN_COLOR
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .background(toneColor.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = when (sentiment.label) {
                            "偏多" -> Icons.Outlined.TrendingUp
                            "偏空" -> Icons.Outlined.TrendingDown
                            else -> Icons.Outlined.ShowChart
                        },
                        contentDescription = null,
                        tint = toneColor,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Spacer(Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "市场情绪",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "盘口 · 逐笔 · 均线加权",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = sentiment.score.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = toneColor,
                        )
                        Text(
                            text = "/100",
                            modifier = Modifier.padding(bottom = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = sentiment.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = toneColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(50))
                    .background(trackColor),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((sentiment.score / 100f).coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(toneColor.copy(alpha = 0.78f)),
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                SentimentStat(
                    label = "盘口买盘",
                    value = String.format(Locale.US, "%.0f%%", sentiment.bidRatio * 100),
                    modifier = Modifier.weight(1f),
                )
                SentimentStat(
                    label = "主动买入",
                    value = String.format(Locale.US, "%.0f%%", sentiment.activeBuyRatio * 100),
                    modifier = Modifier.weight(1f),
                )
                SentimentStat(
                    label = "均线结构",
                    value = sentiment.trendLabel,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "仅根据当前模拟盘口与成交推算，不构成投资建议。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun SentimentStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * MACD 的 DIF / DEA 数值：低价品种（如 4 元的 ETF）指标常在 ±0.01 内，
 * 固定两位小数会全部显示成 0.00，因此小值多保留一位。
 */
private fun formatMacdValue(value: Double): String =
    if (abs(value) < 0.1) {
        String.format(Locale.US, "%.3f", value)
    } else {
        String.format(Locale.US, "%.2f", value)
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
    watchOnly: Boolean,
    onSelect: (AssetCategory?) -> Unit,
    onToggleWatchOnly: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StockChip(
            label = "自选",
            selected = watchOnly,
            onClick = onToggleWatchOnly,
            icon = if (watchOnly) Icons.Filled.Star else Icons.Outlined.Star,
        )
        StockChip(
            label = "全部",
            selected = !watchOnly && selected == null,
            onClick = { onSelect(null) },
        )
        AssetCategory.entries.forEach { category ->
            StockChip(
                label = category.label,
                selected = !watchOnly && selected == category,
                onClick = { onSelect(category) },
            )
        }
        // 右侧留一点空白，滚到末尾时最后一个标签不会被屏幕边缘切住。
        Spacer(Modifier.width(4.dp))
    }
}

/** 紧凑的圆形筛选标签，比默认 FilterChip 更矮、更轻。 */
@Composable
private fun StockChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = if (selected) {
            null
        } else {
            BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

/** 行情筛选：按交易规则挑选品种，可叠加在分类与搜索之上。 */
private enum class MarketFilter(val label: String) {
    ALL("全部"),
    T_PLUS_ZERO("T+0"),
    MARGIN("融资融券"),
    SHORT("可做空"),
    LEVERAGE("带杠杆"),
    NO_LIMIT("无涨跌停"),
    LOW_RISK("低风险"),
}

private fun StockAsset.matchesFilter(filter: MarketFilter): Boolean = when (filter) {
    MarketFilter.ALL -> true
    MarketFilter.T_PLUS_ZERO -> !tPlusOne
    MarketFilter.MARGIN -> marginEligible
    MarketFilter.SHORT -> shortEligible
    MarketFilter.LEVERAGE -> leverage > 1
    MarketFilter.NO_LIMIT -> dailyLimit <= 0.0
    MarketFilter.LOW_RISK -> riskLabel == "极低" || riskLabel == "低" || riskLabel == "中低"
}

/** 行情列表排序：默认按品种顺序，或按当日涨跌幅从高到低 / 从低到高。 */
private enum class MarketSort(val label: String) {
    DEFAULT("默认"),
    GAIN("涨幅"),
    LOSS("跌幅"),
}

@Composable
private fun MarketSortMenu(selected: MarketSort, onSelect: (MarketSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            ),
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "排序 · ${selected.label}",
                    style = MaterialTheme.typography.labelMedium,
                )
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            MarketSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                    leadingIcon = {
                        if (option == selected) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Spacer(Modifier.width(18.dp))
                        }
                    },
                )
            }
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
    watched: Boolean,
    onToggleWatch: () -> Unit,
    onClick: () -> Unit,
) {
    val price = asset.priceAt(now)
    val change = asset.changePercent(now)
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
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
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = asset.market,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(2.dp))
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
                    .width(54.dp)
                    .height(28.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = asset.priceText(price),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = changeColor(change).copy(alpha = 0.12f),
                ) {
                    Text(
                        text = formatPercent(change),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = changeColor(change),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            IconButton(onClick = onToggleWatch, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (watched) Icons.Filled.Star else Icons.Outlined.Star,
                    contentDescription = if (watched) "取消自选" else "加入自选",
                    tint = if (watched) {
                        GOLD_COLOR
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    },
                    modifier = Modifier.size(18.dp),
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
    onQuickBuy: (StockAsset, Int) -> Unit,
    onQuickSell: (StockAsset, Int) -> Unit,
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
                    val sellable = (holding.sellable(asset, beijingDayIndex(now)) -
                        state.frozenSellQuantity(asset.id)).coerceAtLeast(0)
                    Surface(
                        onClick = { onSelect(asset) },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = asset.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${holding.quantity}${asset.unit} · " +
                                        (if (asset.isFutures && holding.settlePrice > 0.0) {
                                            "结算 ${asset.priceText(holding.settlePrice)}"
                                        } else {
                                            "成本 ${asset.priceText(holding.avgPrice)}"
                                        }) +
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(
                                    onClick = { onQuickBuy(asset, asset.oneLotQuantity) },
                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                ) {
                                    Text(
                                        text = "加仓 ${asset.oneLotQuantity}${asset.unit}",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                if (sellable > 0) {
                                    TextButton(
                                        onClick = {
                                            onQuickSell(
                                                asset,
                                                (sellable / 2).coerceAtLeast(1),
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                    ) {
                                        Text(
                                            text = "减半",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    TextButton(
                                        onClick = { onQuickSell(asset, sellable) },
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                    ) {
                                        Text(
                                            text = "清仓",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DOWN_COLOR,
                                        )
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "点卡片看详情",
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

/** 持仓分布：按市值画环形图，并列出各品种的浮动盈亏贡献。 */
@Composable
private fun HoldingAllocationCard(state: StockState, now: Long) {
    if (state.holdings.isEmpty()) return
    val rows = state.holdings.values.mapNotNull { holding ->
        val asset = StockAsset.fromId(holding.assetId) ?: return@mapNotNull null
        val price = asset.priceAt(now)
        val value = holding.marketValue(asset, price)
        if (value <= 0) return@mapNotNull null
        AllocationRow(
            asset = asset,
            value = value,
            pnl = holding.unrealizedPnl(asset, price),
        )
    }.sortedByDescending { it.value }
    if (rows.isEmpty()) return
    val total = rows.sumOf { it.value }.coerceAtLeast(1)
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        GOLD_COLOR,
        DOWN_COLOR,
        UP_COLOR,
        BOLL_LOWER_COLOR,
        RSI_COLOR,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "持仓分布",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "按市值 ${formatCoins(total)} 金币",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(modifier = Modifier.size(104.dp)) {
                    val stroke = 15.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    var start = -90f
                    rows.forEachIndexed { index, row ->
                        val sweep = row.value.toFloat() / total * 360f
                        drawArc(
                            color = palette[index % palette.size],
                            startAngle = start,
                            sweepAngle = (sweep - 0.6f).coerceAtLeast(0.6f),
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke),
                        )
                        start += sweep
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    rows.take(4).forEachIndexed { index, row ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        palette[index % palette.size],
                                        CircleShape,
                                    ),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = row.asset.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.0f%%",
                                    row.value.toDouble() / total * 100,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (rows.size > 4) {
                        Text(
                            text = "另有 ${rows.size - 4} 个品种",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        val best = rows.maxByOrNull { it.pnl }
        val worst = rows.minByOrNull { it.pnl }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "贡献最大：${best?.asset?.displayName ?: "-"} " +
                    "${formatSignedCoins(best?.pnl ?: 0)}",
                style = MaterialTheme.typography.labelSmall,
                color = pnlColor(best?.pnl ?: 0),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "拖累最多：${worst?.asset?.displayName ?: "-"} " +
                    "${formatSignedCoins(worst?.pnl ?: 0)}",
                style = MaterialTheme.typography.labelSmall,
                color = pnlColor(worst?.pnl ?: 0),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private data class AllocationRow(
    val asset: StockAsset,
    val value: Int,
    val pnl: Int,
)

@Composable
private fun ShortPositionsSection(
    state: StockState,
    now: Long,
    onCover: (StockAsset) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val hasFuturesShort = state.shorts.keys.any {
            StockAsset.fromId(it)?.isFutures == true
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (hasFuturesShort) "融券与空单" else "融券负债",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "保证金 ${formatCoins(state.shortMarginTotal())} 金币 · " +
                    "费用 ${formatCoins(state.shortFeeTotal())} 金币",
                style = MaterialTheme.typography.labelSmall,
                color = GOLD_COLOR,
            )
        }
        state.shorts.values.sortedBy { it.assetId }.forEach { position ->
            val asset = StockAsset.fromId(position.assetId) ?: return@forEach
            val price = asset.priceAt(now)
            val pnl = position.pnl(asset, price)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                            text = if (asset.isFutures) {
                                "空单 ${position.quantity}${asset.unit} · 开空均价 " +
                                    "${asset.priceText(position.avgPrice)} · 现价 " +
                                    asset.priceText(price)
                            } else {
                                "融券 ${position.quantity}${asset.unit} · 卖出均价 " +
                                    "${asset.priceText(position.avgPrice)} · 现价 " +
                                    asset.priceText(price)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (asset.isFutures) {
                                "保证金 ${position.marginCoins} 金币 · 浮动 " +
                                    "${formatSignedCoins(pnl)} 金币"
                            } else {
                                "保证金 ${position.marginCoins} 金币 · 费用 " +
                                    "${position.feeCoins} 金币 · 浮动 " +
                                    "${formatSignedCoins(pnl)} 金币"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = pnlColor(pnl),
                        )
                    }
                    TextButton(onClick = { onCover(asset) }) {
                        Text(if (asset.isFutures) "平空" else "还券")
                    }
                }
            }
        }
    }
}

/** 到价提醒列表：只在本机提示，不占用资金。 */
@Composable
private fun AlertsSection(
    alerts: List<PriceAlert>,
    now: Long,
    onRemove: (PriceAlert) -> Unit,
) {
    if (alerts.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "到价提醒",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${alerts.size} 条 · 触发后自动移除",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        alerts.sortedByDescending { it.placedAt }.forEach { alert ->
            val asset = StockAsset.fromId(alert.assetId) ?: return@forEach
            val price = asset.priceAt(now)
            val distance = (alert.targetPrice / price - 1.0) * 100.0
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${asset.displayName} " +
                                (if (alert.above) "涨到" else "跌到") +
                                " ${asset.priceText(alert.targetPrice)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "现价 ${asset.priceText(price)} · 距离 " +
                                formatPercent(distance),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = { onRemove(alert) },
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) {
                        Text("删除", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrdersSection(
    state: StockState,
    now: Long,
    onCancel: (StockOrder) -> Unit,
    onCancelAll: () -> Unit,
    onModify: (StockOrder) -> Unit,
) {
    var confirmCancelAll by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "当前委托",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${state.orders.size} 笔 · 当日有效",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.orders.size > 1) {
                TextButton(
                    onClick = { confirmCancelAll = true },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) {
                    Text(
                        text = "全部撤单",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        state.orders.sortedByDescending { it.placedAt }.forEach { order ->
            val asset = StockAsset.fromId(order.assetId) ?: return@forEach
            val currentPrice = asset.priceAt(now)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Tag(
                                text = when {
                                    order.isTrailing -> "追踪"
                                    order.isConditional -> "条件"
                                    order.isBuy -> "买入"
                                    else -> "卖出"
                                },
                                color = when {
                                    order.isTrailing -> GOLD_COLOR
                                    order.isConditional -> GOLD_COLOR
                                    order.isBuy -> UP_COLOR
                                    else -> DOWN_COLOR
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = asset.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = if (order.isTrailing) {
                                "最高 ${asset.priceText(order.extremePrice)} · " +
                                    "回落 ${formatPercent(order.trailingPercent)} 卖出 · " +
                                    "${order.quantity}${asset.unit} · 现价 " +
                                    asset.priceText(currentPrice)
                            } else if (order.isConditional) {
                                val arrow = if (order.triggerAbove) "≥" else "≤"
                                "触发价 $arrow ${asset.priceText(order.triggerPrice)} · " +
                                    "${order.quantity}${asset.unit} · 现价 " +
                                    asset.priceText(currentPrice)
                            } else {
                                "${order.quantity}${asset.unit} @ " +
                                    "${asset.priceText(order.limitPrice)} · 现价 " +
                                    asset.priceText(currentPrice)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = buildString {
                                if (order.isTrailing) {
                                    append(
                                        if (order.triggeredAt > 0L) {
                                            "已触发，等待成交"
                                        } else {
                                            "触发后按市价卖出"
                                        },
                                    )
                                    append(" · 占用 ${order.quantity}${asset.unit} 可卖数量")
                                } else if (order.isConditional) {
                                    append(
                                        if (order.triggeredAt > 0L) {
                                            "已触发，等待成交"
                                        } else {
                                            "触发后按市价" +
                                                (if (order.isBuy) "买入" else "卖出")
                                        },
                                    )
                                    if (order.isBuy) {
                                        append(" · 冻结 ${formatCoins(order.frozenCoins)} 金币")
                                    } else {
                                        append(" · 占用 ${order.quantity}${asset.unit} 可卖数量")
                                    }
                                } else if (order.isBuy) {
                                    append("冻结 ${formatCoins(order.frozenCoins)} 金币")
                                } else {
                                    append("占用 ${order.quantity}${asset.unit} 可卖数量")
                                }
                                append(" · 有效至 ${formatOrderDeadline(order.validUntil)}")
                                if (order.lastFillAt > 0L) {
                                    append(" · 已部分成交，剩余继续排队")
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!order.isConditional && !order.isTrailing) {
                        TextButton(
                            onClick = { onModify(order) },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Text("改价", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    TextButton(onClick = { onCancel(order) }) {
                        Text("撤单")
                    }
                }
            }
        }
    }
    if (confirmCancelAll) {
        AlertDialog(
            onDismissRequest = { confirmCancelAll = false },
            title = { Text("撤销全部委托") },
            text = {
                Text(
                    text = "将撤销当前 ${state.orders.size} 笔委托，买入冻结的 " +
                        "${state.orders.sumOf { it.frozenCoins }} 金币会全部退回可用资金。",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmCancelAll = false
                        onCancelAll()
                    },
                ) {
                    Text("全部撤销")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelAll = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun TradeHistorySection(
    history: List<StockTrade>,
    now: Long,
    onShowAll: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "成交记录",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "共 ${history.size} 笔",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (history.isNotEmpty()) {
                TextButton(
                    onClick = onShowAll,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) {
                    Text("查看全部", style = MaterialTheme.typography.labelSmall)
                }
            }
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
                TradeHistoryRow(trade = trade, now = now)
            }
        }
    }
}

@Composable
private fun TradeHistoryRow(trade: StockTrade, now: Long) {
    val asset = StockAsset.fromId(trade.assetId) ?: return
    val isExpiry = trade.note.startsWith("到期") || trade.note == "合约到期交割"
    val isDividend = trade.note == "现金分红"
    val isForced = trade.note == "强制平仓"
    val sideColor = when {
        isExpiry || isDividend -> GOLD_COLOR
        isForced -> MaterialTheme.colorScheme.error
        trade.isBuy -> UP_COLOR
        else -> DOWN_COLOR
    }
    val sideText = when {
        isExpiry -> "到期"
        isDividend -> "分红"
        isForced -> "强平"
        trade.note == "融券卖出" -> "融券"
        trade.note == "买券还券" -> "还券"
        trade.note == "开空" -> "开空"
        trade.note == "平空" -> "平空"
        else -> if (trade.isBuy) "买" else "卖"
    }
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
                    text = sideText,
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
                        formatHistoryTime(trade.timeMillis, now) +
                        if (trade.note.isNotBlank()) " · ${trade.note}" else "" +
                        if (trade.holdingDays != null) {
                            " · 持有 ${trade.holdingDays} 天"
                        } else {
                            ""
                        },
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
                val pnl = trade.realizedPnl
                Text(
                    text = when {
                        pnl != null && !isDividend -> "盈亏 ${formatSignedCoins(pnl)}"
                        isDividend -> if (trade.tax > 0) "红利税 ${trade.tax}" else "免税到账"
                        trade.isBuy -> "佣金 ${trade.fee}"
                        else -> "费用 $totalFee"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        pnl != null && !isDividend ->
                            if (pnl >= 0) UP_COLOR else DOWN_COLOR
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/** 成交记录筛选：公司行为包含分红、送转、到期、强平与转股等非主动买卖记录。 */
private enum class TradeHistoryFilter(val label: String) {
    ALL("全部"),
    BUY("买入"),
    SELL("卖出"),
    CORPORATE("公司行为"),
}

private fun StockTrade.isCorporateTrade(): Boolean = when {
    note == "现金分红" ||
        note == "合约到期交割" ||
        note == "逆回购到期" ||
        note == "每日结算强平" ||
        note == "强制平仓" ||
        note == "强赎自动赎回" ||
        note == "回售" -> true

    else -> note.endsWith("转股")
}

private fun StockTrade.matchesHistoryFilter(filter: TradeHistoryFilter): Boolean = when (filter) {
    TradeHistoryFilter.ALL -> true
    TradeHistoryFilter.BUY -> isBuy && !isCorporateTrade()
    TradeHistoryFilter.SELL -> !isBuy && !isCorporateTrade()
    TradeHistoryFilter.CORPORATE -> isCorporateTrade()
}

@Composable
private fun TradeHistoryDialog(
    history: List<StockTrade>,
    now: Long,
    onDismiss: () -> Unit,
) {
    var filter by remember { mutableStateOf(TradeHistoryFilter.ALL) }
    val filtered = history.filter { it.matchesHistoryFilter(filter) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("成交记录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TradeHistoryFilter.entries.forEach { option ->
                        FilterChip(
                            selected = filter == option,
                            onClick = { filter = option },
                            label = {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
                if (filtered.isEmpty()) {
                    Text(
                        text = "这个筛选下还没有记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 400.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        filtered.forEach { trade ->
                            TradeHistoryRow(trade = trade, now = now)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

/**
 * 到价提醒：价格触及时只在应用内弹提示，不会自动下单，也不联网。
 */
@Composable
private fun PriceAlertDialog(
    asset: StockAsset,
    now: Long,
    onDismiss: () -> Unit,
    onConfirm: (Double, Boolean) -> Unit,
) {
    val current = asset.priceAt(now)
    var above by remember(asset.id) { mutableStateOf(true) }
    var priceInput by remember(asset.id) {
        mutableStateOf(
            String.format(Locale.US, "%.${asset.priceDecimals}f", current * 1.03),
        )
    }
    val target = priceInput.toDoubleOrNull() ?: 0.0
    fun suggestion(up: Boolean): String = String.format(
        Locale.US,
        "%.${asset.priceDecimals}f",
        current * if (up) 1.03 else 0.97,
    )
    val valid = target > 0.0 && if (above) target > current else target < current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("到价提醒") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${asset.displayName} 现价 ${asset.priceText(current)} 金币",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = above,
                        onClick = {
                            above = true
                            priceInput = suggestion(true)
                        },
                        label = { Text("涨到") },
                    )
                    FilterChip(
                        selected = !above,
                        onClick = {
                            above = false
                            priceInput = suggestion(false)
                        },
                        label = { Text("跌到") },
                    )
                }
                OutlinedTextField(
                    value = priceInput,
                    onValueChange = { input ->
                        priceInput = input.filter { it.isDigit() || it == '.' }.take(10)
                    },
                    label = { Text("目标价（金币）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = if (valid) {
                        "现价${if (above) "涨到" else "跌到"} ${asset.priceText(target)} 时提醒"
                    } else {
                        "目标价需${if (above) "高于" else "低于"}现价"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (valid) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
                Text(
                    text = "只在应用内提示，不会自动下单；触发后自动删除这条提醒。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(target, above) }, enabled = valid) {
                Text("设置提醒")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 追踪止损：按当前价预览触发价，实际触发价以挂单后记录的最高价计算。
 */
@Composable
private fun TrailingStopDialog(
    asset: StockAsset,
    now: Long,
    sellable: Int,
    onDismiss: () -> Unit,
    onConfirm: (Double, Int) -> Unit,
) {
    val current = asset.priceAt(now)
    val options = listOf(3.0, 5.0, 8.0, 10.0)
    var percent by remember(asset.id) { mutableStateOf(5.0) }
    var quantityInput by remember(asset.id, sellable) {
        mutableStateOf(sellable.toString())
    }
    val quantity = quantityInput.toIntOrNull()?.coerceIn(0, sellable) ?: 0
    val stopPrice = current * (1.0 - percent / 100.0)
    val valid = sellable > 0 && quantity > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("追踪止损") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${asset.displayName} 现价 ${asset.priceText(current)} 金币 · " +
                        "可委托卖出 $sellable${asset.unit}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    options.forEach { option ->
                        FilterChip(
                            selected = percent == option,
                            onClick = { percent = option },
                            label = {
                                Text(
                                    text = "${option.toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = quantityInput,
                    onValueChange = { input ->
                        quantityInput = input.filter(Char::isDigit).take(7)
                    },
                    label = { Text("委托数量（${asset.unit}）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (sellable > 0) {
                    TextButton(
                        onClick = { quantityInput = sellable.toString() },
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text(
                            text = "全部 $sellable${asset.unit}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                OrderRow("回落比例", formatUnsignedPercent(percent))
                OrderRow("按现价触发价", asset.priceText(stopPrice), strong = true)
                Text(
                    text = "挂单后记录最高价，从最高价回落设定比例时按市价卖出。" +
                        "卖出委托不冻结金币；收盘仍未触发会自动撤单。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (sellable <= 0) {
                    Text(
                        text = "当前没有可委托卖出的持仓。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(percent, quantity) },
                enabled = valid,
            ) {
                Text("挂追踪止损")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 限价委托改价：只改价格，数量与有效期不变；买入按新价补冻或退回差额。
 */
@Composable
private fun ModifyOrderDialog(
    order: StockOrder,
    asset: StockAsset,
    now: Long,
    coins: Int,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    var priceInput by remember(order.id) {
        mutableStateOf(
            String.format(Locale.US, "%.${asset.priceDecimals}f", order.limitPrice),
        )
    }
    val price = priceInput.toDoubleOrNull() ?: 0.0
    val prevClose = asset.previousClosePrice(now)
    val lower = if (asset.dailyLimit > 0.0) prevClose * (1.0 - asset.dailyLimit) else 0.0
    val upper = if (asset.dailyLimit > 0.0) {
        prevClose * (1.0 + asset.dailyLimit)
    } else {
        Double.MAX_VALUE
    }
    val inRange = price > 0.0 && price >= lower - 1e-9 && price <= upper + 1e-9
    val newFrozen = if (order.isBuy) asset.buyCost(order.quantity, price) else 0
    val delta = newFrozen - order.frozenCoins
    val affordable = delta <= coins
    val valid = inRange && affordable
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改委托价") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${asset.displayName} · ${order.quantity}${asset.unit} · " +
                        "原委托价 ${asset.priceText(order.limitPrice)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = priceInput,
                    onValueChange = { input ->
                        priceInput = input.filter { it.isDigit() || it == '.' }.take(10)
                    },
                    label = { Text("新委托价（金币）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (asset.dailyLimit > 0.0) {
                    Text(
                        text = "今日涨跌停区间 ${asset.priceText(lower)}–" +
                            "${asset.priceText(upper)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (order.isBuy) {
                    OrderRow("当前冻结", "${formatCoins(order.frozenCoins)} 金币")
                    OrderRow("改价后冻结", "${formatCoins(newFrozen)} 金币")
                    OrderRow(
                        label = "冻结变化",
                        value = when {
                            delta > 0 -> "补冻结 ${formatCoins(delta)}"
                            delta < 0 -> "退回 ${formatCoins(-delta)}"
                            else -> "不变"
                        },
                        strong = true,
                    )
                    if (!affordable) {
                        Text(
                            text = "可用资金不足，改价还需补冻结 ${formatCoins(delta)} 金币。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    Text(
                        text = "卖出委托不冻结资金，成交时按新委托价结算。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!inRange) {
                    Text(
                        text = "委托价需大于 0 且在涨跌停区间内。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "只修改价格，委托数量与当日有效期保持不变。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(price) }, enabled = valid) {
                Text("确认改价")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 单条投资成就的展示数据。 */
private data class Achievement(
    val title: String,
    val description: String,
    val progress: String,
    val fraction: Float,
    val unlocked: Boolean,
)

/**
 * 投资成就：全部由本地存档中的成交、持仓、竞猜与打新记录派生，
 * 不额外写入存档，也不会因为重装或换机丢失。
 */
@Composable
private fun AchievementsDialog(
    state: StockState,
    coins: Int,
    now: Long,
    onDismiss: () -> Unit,
) {
    val closed = state.winTrades + state.lossTrades
    val rate = state.winRate()
    val totalAssets = state.totalAssets(coins, now)
    fun ratio(value: Int, target: Int): Float =
        (value.toFloat() / target).coerceIn(0f, 1f)
    val items = listOf(
        Achievement(
            title = "初入市场",
            description = "完成第一笔买入或卖出",
            progress = "已成交 ${state.trades} 笔",
            fraction = ratio(state.trades, 1),
            unlocked = state.trades >= 1,
        ),
        Achievement(
            title = "交易常客",
            description = "累计成交 20 笔",
            progress = "${state.trades.coerceAtMost(20)}/20 笔",
            fraction = ratio(state.trades, 20),
            unlocked = state.trades >= 20,
        ),
        Achievement(
            title = "百笔老手",
            description = "累计成交 100 笔",
            progress = "${state.trades.coerceAtMost(100)}/100 笔",
            fraction = ratio(state.trades, 100),
            unlocked = state.trades >= 100,
        ),
        Achievement(
            title = "首战告捷",
            description = "第一次平仓盈利",
            progress = "盈利平仓 ${state.winTrades} 次",
            fraction = ratio(state.winTrades, 1),
            unlocked = state.winTrades >= 1,
        ),
        Achievement(
            title = "稳定胜率",
            description = "平仓满 5 次且胜率达到 60%",
            progress = if (rate != null) {
                "胜率 ${String.format(Locale.US, "%.0f%%", rate * 100)} · 已平仓 $closed 次"
            } else {
                "还没有平仓记录"
            },
            fraction = if (closed >= 5) {
                ((rate ?: 0.0) / 0.6).toFloat().coerceIn(0f, 1f)
            } else {
                ratio(closed, 5)
            },
            unlocked = closed >= 5 && (rate ?: 0.0) >= 0.6,
        ),
        Achievement(
            title = "千币盈利",
            description = "累计已实现盈亏达到 1,000 金币",
            progress = "已实现 ${formatSignedCoins(state.realizedCoins)}",
            fraction = ratio(state.realizedCoins.coerceAtLeast(0), 1_000),
            unlocked = state.realizedCoins >= 1_000,
        ),
        Achievement(
            title = "万币盈利",
            description = "累计已实现盈亏达到 10,000 金币",
            progress = "已实现 ${formatSignedCoins(state.realizedCoins)}",
            fraction = ratio(state.realizedCoins.coerceAtLeast(0), 10_000),
            unlocked = state.realizedCoins >= 10_000,
        ),
        Achievement(
            title = "组合分散",
            description = "同时持有 5 个不同品种",
            progress = "当前持有 ${state.holdings.size} 个品种",
            fraction = ratio(state.holdings.size, 5),
            unlocked = state.holdings.size >= 5,
        ),
        Achievement(
            title = "空头玩家",
            description = "持有融券或期货空单",
            progress = "当前 ${state.shorts.size} 个空头品种",
            fraction = ratio(state.shorts.size, 1),
            unlocked = state.shorts.isNotEmpty(),
        ),
        Achievement(
            title = "融资体验",
            description = "使用融资买入并产生负债",
            progress = "当前负债 ${formatCoins(state.marginDebt)} 金币",
            fraction = ratio(state.marginDebt, 1),
            unlocked = state.marginDebt > 0,
        ),
        Achievement(
            title = "竞猜开门红",
            description = "第一次猜中综合指数涨跌",
            progress = "猜中 ${state.betWins} 次",
            fraction = ratio(state.betWins, 1),
            unlocked = state.betWins >= 1,
        ),
        Achievement(
            title = "竞猜十局",
            description = "累计参与 10 次指数涨跌竞猜",
            progress = "${(state.betWins + state.betLosses).coerceAtMost(10)}/10 次",
            fraction = ratio(state.betWins + state.betLosses, 10),
            unlocked = state.betWins + state.betLosses >= 10,
        ),
        Achievement(
            title = "打新首秀",
            description = "完成一次模拟新股申购并等待上市",
            progress = "已完成 ${state.ipoHistory.size} 次",
            fraction = ratio(state.ipoHistory.size, 1),
            unlocked = state.ipoHistory.isNotEmpty(),
        ),
        Achievement(
            title = "中签好运",
            description = "模拟打新成功中签",
            progress = "中签 ${state.ipoHistory.count { it.allocated > 0 }} 次",
            fraction = ratio(state.ipoHistory.count { it.allocated > 0 }, 1),
            unlocked = state.ipoHistory.any { it.allocated > 0 },
        ),
        Achievement(
            title = "自选观察",
            description = "自选股加入 5 个品种",
            progress = "${state.watchlist.size.coerceAtMost(5)}/5 个",
            fraction = ratio(state.watchlist.size, 5),
            unlocked = state.watchlist.size >= 5,
        ),
        Achievement(
            title = "小有资产",
            description = "账户总资产达到 50,000 金币",
            progress = "当前 ${formatCoins(totalAssets)} 金币",
            fraction = ratio(totalAssets.coerceAtLeast(0), 50_000),
            unlocked = totalAssets >= 50_000,
        ),
        Achievement(
            title = "资产进阶",
            description = "账户总资产达到 100,000 金币",
            progress = "当前 ${formatCoins(totalAssets)} 金币",
            fraction = ratio(totalAssets.coerceAtLeast(0), 100_000),
            unlocked = totalAssets >= 100_000,
        ),
    )
    val unlockedCount = items.count { it.unlocked }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("投资成就") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "已达成 $unlockedCount / ${items.size} 项",
                    style = MaterialTheme.typography.labelMedium,
                    color = GOLD_COLOR,
                    fontWeight = FontWeight.SemiBold,
                )
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    items.forEach { item -> AchievementRow(item) }
                }
                Text(
                    text = "成就由本地模拟记录自动计算，不涉及真实证券账户或真实资金。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun AchievementRow(item: Achievement) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (item.unlocked) {
            GOLD_COLOR.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            if (item.unlocked) {
                GOLD_COLOR.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (item.unlocked) "已达成" else item.progress,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.unlocked) {
                        GOLD_COLOR
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Text(
                text = item.description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(item.fraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(if (item.unlocked) GOLD_COLOR else MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

/** 指数竞猜历史：逐笔展示方向、指数涨跌与返还，并统计连续猜中。 */
@Composable
private fun BetHistoryDialog(
    history: List<IndexBetResult>,
    now: Long,
    onDismiss: () -> Unit,
) {
    val wins = history.count { it.won }
    val losses = history.count { !it.won && !it.flat }
    val settled = wins + losses
    val rate = if (settled > 0) wins.toDouble() / settled * 100.0 else null
    var currentStreak = 0
    for (item in history) {
        if (item.won) currentStreak++ else break
    }
    var longestStreak = 0
    var running = 0
    history.asReversed().forEach { item ->
        if (item.won) {
            running++
            if (running > longestStreak) longestStreak = running
        } else {
            running = 0
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("竞猜记录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReportStat(
                        label = "参与",
                        value = "${history.size} 次",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "胜率",
                        value = rate?.let { String.format(Locale.US, "%.0f%%", it) } ?: "-",
                        tint = if ((rate ?: 0.0) >= 50.0) UP_COLOR else DOWN_COLOR,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "当前连胜",
                        value = "${currentStreak} 场",
                        tint = if (currentStreak > 0) GOLD_COLOR else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReportStat(
                        label = "最长连胜",
                        value = "${longestStreak} 场",
                        tint = GOLD_COLOR,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "猜中",
                        value = "${wins} 次",
                        tint = UP_COLOR,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "猜错",
                        value = "${losses} 次",
                        tint = DOWN_COLOR,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (history.isEmpty()) {
                    Text(
                        text = "还没有竞猜记录。猜中返还两倍本金，平局退还本金。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        history.forEach { item -> BetHistoryRow(item) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun BetHistoryRow(item: IndexBetResult) {
    val tint = when {
        item.flat -> GOLD_COLOR
        item.won -> UP_COLOR
        else -> DOWN_COLOR
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${formatBeijingDate(item.dayIndex)} · " +
                        if (item.directionUp) "看涨" else "看跌",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "指数 ${formatPercent(item.changePercent)} · " +
                        "下注 ${item.stake} 金币",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = when {
                        item.flat -> "平局"
                        item.won -> "猜中"
                        else -> "猜错"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tint,
                )
                Text(
                    text = when {
                        item.flat -> "退还 ${item.payout}"
                        item.won -> "返还 ${item.payout}"
                        else -> "损失 ${item.stake}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 模拟打新历史：中签手数、上市首日卖出价与净盈亏。 */
@Composable
private fun IpoHistoryDialog(
    history: List<IpoResult>,
    onDismiss: () -> Unit,
) {
    val allocated = history.count { it.allocated > 0 }
    val net = history.sumOf { it.netPnl }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("打新记录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReportStat(
                        label = "申购次数",
                        value = "${history.size} 次",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "中签次数",
                        value = "${allocated} 次",
                        tint = GOLD_COLOR,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "累计净盈亏",
                        value = formatSignedCoins(net),
                        tint = pnlColor(net),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (history.isEmpty()) {
                    Text(
                        text = "还没有打新记录。新股在上市日 09:30 按模拟开盘价自动卖出。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 380.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        history.forEach { item -> IpoHistoryRow(item) }
                    }
                }
                Text(
                    text = "模拟新股由本地时间确定性生成，不对应任何真实公司，也不涉及真实资金。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun IpoHistoryRow(item: IpoResult) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${item.name} ${item.code}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${formatBeijingDate(item.listingDay)} 上市 · " +
                        "申购 ${item.lots} 手 · 发行价 ${formatPrice(item.issuePrice)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (item.allocated > 0) "中签 ${item.allocated} 手" else "未中签",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (item.allocated > 0) GOLD_COLOR else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (item.allocated > 0) {
                        "首日 ${formatPrice(item.salePrice)} · ${formatSignedCoins(item.netPnl)}"
                    } else {
                        "申购款已退回"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 绩效报告：账户盈亏、平仓胜率、最大回撤与每日权益曲线。
 *
 * 数据全部来自本地模拟存档，只是帮助复盘，不构成投资建议。
 */
@Composable
private fun PerformanceReportDialog(
    state: StockState,
    coins: Int,
    now: Long,
    onDismiss: () -> Unit,
) {
    val totalAssets = state.totalAssets(coins, now)
    val marketValue = state.marketValue(now)
    val unsettled = state.orders.sumOf { it.frozenCoins } +
        (state.activeBet?.stake ?: 0) + (state.ipo?.cost ?: 0)
    val unrealized = state.unrealizedPnl(now)
    val dayPnl = state.dayPnl(now)
    val winRate = state.winRate()
    val drawdown = state.maxDrawdown()
    val equity = state.equity
    val firstTotal = equity.firstOrNull()?.total
    val lastTotal = equity.lastOrNull()?.total
    val positions = state.holdings.values.mapNotNull { holding ->
        val asset = StockAsset.fromId(holding.assetId) ?: return@mapNotNull null
        asset to holding.marketValue(asset, asset.priceAt(now))
    }.sortedByDescending { it.second }
    val positionTotal = positions.sumOf { it.second }.coerceAtLeast(1)
    val positionRatio = if (totalAssets > 0) marketValue.toDouble() / totalAssets * 100.0 else 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("绩效报告") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ReportStat(
                        label = "总资产",
                        value = totalAssets.toString(),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "可用资金",
                        value = coins.toString(),
                        tint = GOLD_COLOR,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "持仓市值",
                        value = marketValue.toString(),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (unsettled > 0) {
                    Text(
                        text = "另有 $unsettled 金币处于委托冻结或竞猜在押，未计入可用资金但已算进总资产。",
                        style = MaterialTheme.typography.labelSmall,
                        color = GOLD_COLOR,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ReportStat(
                        label = "今日盈亏",
                        value = formatSignedCoins(dayPnl),
                        tint = pnlColor(dayPnl),
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "持仓盈亏",
                        value = formatSignedCoins(unrealized),
                        tint = pnlColor(unrealized),
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "累计已实现",
                        value = formatSignedCoins(state.realizedCoins),
                        tint = pnlColor(state.realizedCoins),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ReportStat(
                        label = "成交次数",
                        value = state.trades.toString(),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "平仓胜率",
                        value = winRate?.let { String.format(Locale.US, "%.0f%%", it * 100) }
                            ?: "—",
                        tint = winRate?.let {
                            if (it >= 0.5) UP_COLOR else MaterialTheme.colorScheme.onSurface
                        } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ReportStat(
                        label = "最大回撤",
                        value = if (equity.size < 2) {
                            "—"
                        } else {
                            String.format(Locale.US, "%.1f%%", drawdown * 100)
                        },
                        tint = if (drawdown > 0.15) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = when {
                        winRate == null -> "平仓胜率按每次卖出 / 还券的盈亏统计，暂无平仓记录。"
                        else -> "平仓 ${state.winTrades + state.lossTrades} 次，" +
                            "其中盈利 ${state.winTrades} 次、亏损 ${state.lossTrades} 次。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    // 农场随时能往账户里转金币，百分比会把「转入」算成收益，所以只报金额。
                    text = "权益曲线 · 每日快照 ${equity.size} 天" +
                        if (firstTotal != null && lastTotal != null) {
                            " · 区间 ${formatSignedCoins(lastTotal - firstTotal)} 金币"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (equity.size >= 2) {
                    EquityChart(
                        points = equity,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                    )
                    val high = equity.maxOf { it.total }
                    val low = equity.minOf { it.total }
                    Text(
                        text = "最高 $high · 最低 $low · 当前 $totalAssets 金币",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = "今天开始记录每日权益，明天起就能看到曲线和回撤。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "持仓分布 · 仓位 " + formatPercent(positionRatio),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (positions.isEmpty()) {
                    Text(
                        text = "当前没有持仓。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    positions.take(6).forEach { (asset, value) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = asset.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            Text(
                                text = "$value 金币",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatPercent(value.toDouble() / positionTotal * 100.0),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width(52.dp),
                                textAlign = TextAlign.End,
                            )
                        }
                    }
                    if (positions.size > 6) {
                        Text(
                            text = "另有 ${positions.size - 6} 个持仓品种未显示",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = "以上数据来自纯模拟交易，不接入真实行情，也不涉及真实资金。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun ReportStat(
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
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
        )
    }
}

/** 每日权益折线；只按快照顺序连点，不画坐标轴，保持对话框紧凑。 */
@Composable
private fun EquityChart(points: List<EquityPoint>, modifier: Modifier = Modifier) {
    val minValue = points.minOf { it.total }
    val maxValue = points.maxOf { it.total }
    val span = (maxValue - minValue).coerceAtLeast(1)
    val rising = points.last().total >= points.first().total
    val tint = if (rising) UP_COLOR else DOWN_COLOR
    Canvas(modifier = modifier) {
        val stepX = size.width / (points.size - 1).coerceAtLeast(1)
        val coordinates = points.mapIndexed { index, point ->
            Offset(
                x = stepX * index,
                y = size.height * 0.08f +
                    (1f - (point.total - minValue) / span.toFloat()) *
                    size.height * 0.84f,
            )
        }
        val fill = Path().apply {
            moveTo(coordinates.first().x, size.height)
            coordinates.forEach { lineTo(it.x, it.y) }
            lineTo(coordinates.last().x, size.height)
            close()
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(
                listOf(tint.copy(alpha = 0.28f), tint.copy(alpha = 0.02f)),
            ),
        )
        val line = Path().apply {
            coordinates.forEachIndexed { index, offset ->
                if (index == 0) moveTo(offset.x, offset.y) else lineTo(offset.x, offset.y)
            }
        }
        drawPath(
            path = line,
            color = tint,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

/** 清空重开的二次确认，先把即将发生的操作说清楚。 */
@Composable
private fun ResetAccountDialog(
    state: StockState,
    coins: Int,
    now: Long,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val finalCoins = state.totalAssets(coins, now)
    val pool = coins.coerceAtLeast(0) + state.orders.sumOf { it.frozenCoins } +
        state.marketValue(now) + state.shortValue(now) - state.shortFeeTotal()
    val shortfall = (state.marginDebt - pool).coerceAtLeast(0)
    val parts = ArrayList<String>()
    if (state.holdings.isNotEmpty()) parts += "卖出 ${state.holdings.size} 个持仓品种"
    if (state.shorts.isNotEmpty()) parts += "买回了结 ${state.shorts.size} 个空单"
    if (state.orders.isNotEmpty()) parts += "撤销 ${state.orders.size} 笔委托"
    if (state.marginDebt > 0) parts += "偿还融资负债 ${state.marginDebt} 金币"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("清空重开") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (parts.isEmpty()) {
                        "账户目前是空仓，重开会清空成交记录、盈亏统计和绩效曲线。"
                    } else {
                        "将按现价" + parts.joinToString("、") + "。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "重开后可用资金约 $finalCoins 金币，会保留在农场金币里；" +
                        "自选股也会保留。持仓、委托、成交记录、盈亏统计与权益曲线全部清零。",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (shortfall > 0) {
                    // 资产不足以偿还全部负债时，差额会在重开时一并清零。
                    Text(
                        text = "当前资产不足以偿还全部融资负债，" +
                            "约 $shortfall 金币的差额会随重开一并清零。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "此为纯模拟操作，不涉及真实证券账户或真实资金。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("确认清空", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/**
 * 转债转股对话框：按张数申报，实时展示可换股数与零股现金。
 *
 * 转股不经过盘口撮合，也不收佣金；转出的正股按现有交易规则计算成本与
 * T+1 可卖数量。
 */
@Composable
private fun BondConvertDialog(
    asset: StockAsset,
    holding: StockHolding,
    now: Long,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val stock = asset.conversionUnderlying
    val maxBonds = holding.quantity
    var quantityText by remember(asset.id, holding.quantity) {
        mutableStateOf(maxBonds.toString())
    }
    val quantity = quantityText.toIntOrNull()?.coerceIn(0, maxBonds) ?: 0
    val shares = asset.conversionShares(quantity)
    val cash = asset.conversionRemainderCash(quantity, stock?.priceAt(now) ?: 0.0)
    val valid = quantity > 0 && shares > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${asset.displayName}转股") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "转股价 " +
                        String.format(Locale.US, "%.2f", asset.conversionPrice) +
                        " 元/股 · 正股 ${stock?.displayName ?: "-"} 现价 " +
                        (stock?.priceText(stock.priceAt(now)) ?: "-") + " 金币",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = quantityText,
                    onValueChange = { input ->
                        quantityText = input.filter(Char::isDigit).take(6)
                    },
                    label = { Text("转股数量（张）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    onClick = { quantityText = maxBonds.toString() },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(
                        text = "全部 $maxBonds 张（可转 ${asset.conversionShares(maxBonds)}" +
                            "${stock?.unit ?: "股"}）",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                if (valid) {
                    OrderRow("预计换股", "$shares${stock?.unit ?: "股"}")
                    if (cash > 0) OrderRow("零股现金", "$cash 金币")
                    OrderRow(
                        label = "转股价值",
                        value = "约 " + String.format(
                            Locale.US,
                            "%.2f",
                            (100.0 / asset.conversionPrice) * (stock?.priceAt(now) ?: 0.0),
                        ) + " 元/张",
                        strong = true,
                    )
                } else if (quantity > 0) {
                    Text(
                        text = "当前数量不足 1 股，请增加转股张数。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "转股免费、不收佣金；转出的正股按 T+1 规则，下一交易日才能卖出。" +
                        "不足 1 股的部分按正股现价折成现金。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(quantity) }, enabled = valid) {
                Text("确认转股")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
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
                OrderRow(
                    label = if (order.asset.isRepo) "成交价" else "盘口均价",
                    value = "${order.asset.priceText(order.price)} 金币",
                )
                OrderRow("相对现价", formatPercent(order.slippagePercent))
                OrderRow("成交数量", "${order.quantity}${order.asset.unit}")
                if (order.partial) {
                    Text(
                        text = "盘口深度不足，想成交 ${order.requestedQuantity}" +
                            "${order.asset.unit}，实际最多 ${order.quantity}" +
                            "${order.asset.unit}。",
                        style = MaterialTheme.typography.labelSmall,
                        color = GOLD_COLOR,
                    )
                }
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
                Text(
                    text = when {
                        order.asset.isRepo ->
                            "逆回购按固定价成交，${order.asset.repoTermDays} 个交易日后到期" +
                                "（遇周末顺延），本金与利息自动回到可用资金。"
                        order.isBuy ->
                            "市价买入从卖一逐档吃单，成交价可能略高于现价；" +
                                "盘口挂单不足时只能部分成交。"
                        else ->
                            "市价卖出从买一逐档吃单，成交价可能略低于现价；" +
                                "盘口挂单不足时只能部分成交。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (order.isAfterHours) {
                    Text(
                        text = "当前为休市时段，按最近收盘的盘口快照模拟成交。",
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
private fun LimitOrderDialog(
    asset: StockAsset,
    isBuy: Boolean,
    presetPrice: Double?,
    now: Long,
    coins: Int,
    holding: StockHolding?,
    sellable: Int,
    pendingCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (price: Double, quantity: Int) -> Unit,
) {
    val currentPrice = asset.priceAt(now)
    val book = asset.orderBook(now)
    val bestAsk = book?.bestAsk?.takeIf { it > 0.0 }
    val bestBid = book?.bestBid?.takeIf { it > 0.0 }
    val prevClose = asset.previousClosePrice(now)
    val lower = if (asset.dailyLimit > 0.0) prevClose * (1.0 - asset.dailyLimit) else 0.0
    val upper = if (asset.dailyLimit > 0.0) {
        prevClose * (1.0 + asset.dailyLimit)
    } else {
        null
    }
    val decimals = asset.priceDecimals
    fun priceInput(value: Double): String =
        String.format(Locale.US, "%.${decimals}f", value)

    var priceText by remember(asset.id, isBuy, presetPrice) {
        mutableStateOf(priceInput(presetPrice ?: currentPrice))
    }
    var quantityText by remember(asset.id, isBuy) {
        mutableStateOf(
            when {
                isBuy -> asset.oneLotQuantity.toString()
                sellable >= asset.oneLotQuantity -> asset.oneLotQuantity.toString()
                sellable > 0 -> sellable.toString()
                else -> "1"
            },
        )
    }
    val limitPrice = priceText.toDoubleOrNull()
    val quantity = quantityText.toIntOrNull()
    val priceValid = limitPrice != null && limitPrice > 0.0 &&
        limitPrice >= lower - 1e-9 &&
        (upper == null || limitPrice <= upper + 1e-9)
    val maxQuantity = if (isBuy) {
        asset.maxBuyQuantity(coins, limitPrice ?: currentPrice)
    } else {
        sellable
    }
    val quantityValid = quantity != null && quantity > 0 && quantity <= maxQuantity &&
        (!isBuy || asset.isValidBuyQuantity(quantity))
    val frozen = if (isBuy && limitPrice != null && quantity != null && quantity > 0) {
        asset.buyCost(quantity, limitPrice)
    } else {
        0
    }
    val proceeds = if (!isBuy && holding != null && limitPrice != null &&
        quantity != null && quantity > 0
    ) {
        asset.sellProceeds(holding, quantity, limitPrice)
    } else {
        0
    }
    val canSubmit = priceValid && quantityValid && pendingCount < MAX_PENDING_ORDERS
    val hint = when {
        pendingCount >= MAX_PENDING_ORDERS ->
            "当前委托已达上限 $MAX_PENDING_ORDERS 笔，请先撤单。"
        !priceValid && upper != null ->
            "委托价需在 ${asset.priceText(lower)}–${asset.priceText(upper)} 之间。"
        !priceValid -> "请填写有效的委托价。"
        !quantityValid && quantity != null && quantity > maxQuantity ->
            if (isBuy) {
                "最多可买 $maxQuantity${asset.unit}。"
            } else {
                "最多可卖 $sellable${asset.unit}。"
            }
        !quantityValid && isBuy && quantity != null && quantity > 0 && maxQuantity > 0 ->
            if (asset.lotSize > 1) {
                "买入需为 ${asset.lotSize}${asset.unit}的整数倍，" +
                    "至少 ${asset.minBuyQuantity}${asset.unit}。"
            } else {
                "买入至少 ${asset.minBuyQuantity}${asset.unit}。"
            }
        !quantityValid -> "请填写有效的委托数量。"
        isBuy && frozen > coins -> "按委托价需冻结 $frozen 金币，可用资金不足。"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isBuy) "限价买入" else "限价卖出") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = asset.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = buildString {
                                append("${asset.ticker} · 现价 ")
                                append(asset.priceText(currentPrice))
                                if (bestBid != null && bestAsk != null) {
                                    append(" · 买一 ")
                                    append(asset.priceText(bestBid))
                                    append(" / 卖一 ")
                                    append(asset.priceText(bestAsk))
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = {
                            priceText = priceInput(
                                (if (isBuy) bestAsk else bestBid) ?: currentPrice,
                            )
                        },
                    ) {
                        Text("用盘口价")
                    }
                }

                OutlinedTextField(
                    value = priceText,
                    onValueChange = { value ->
                        if (value.length <= 12 &&
                            value.count { it == '.' } <= 1 &&
                            value.all { it.isDigit() || it == '.' }
                        ) {
                            priceText = value
                        }
                    },
                    label = { Text("委托价（金币）") },
                    supportingText = {
                        Text(
                            text = if (upper != null) {
                                "涨跌停区间 ${asset.priceText(lower)}–" +
                                    asset.priceText(upper)
                            } else {
                                "该品种不设涨跌停"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = quantityText,
                    onValueChange = { value ->
                        if (value.length <= 7 && value.all { it.isDigit() }) {
                            quantityText = value
                        }
                    },
                    label = { Text("数量（${asset.unit}）") },
                    supportingText = {
                        Text(
                            text = if (isBuy) {
                                "按此价格最多可买 $maxQuantity${asset.unit}（" +
                                    "${asset.minBuyQuantity}${asset.unit}起，" +
                                    "按 ${asset.lotSize}${asset.unit}递增）"
                            } else {
                                "可卖 $sellable${asset.unit}，零股也可卖出"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 10, 100).forEach { lots ->
                        val preset = asset.oneLotQuantity * lots
                        TextButton(
                            onClick = { quantityText = preset.toString() },
                            enabled = preset <= maxQuantity,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = if (asset.lotSize > 1) "$lots 手" else "$preset",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    TextButton(
                        onClick = { quantityText = maxQuantity.toString() },
                        enabled = maxQuantity > 0,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("最多", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (isBuy) {
                    OrderRow("冻结金额", "${formatCoins(frozen)} 金币")
                    OrderRow(
                        label = "成交后可用",
                        value = "${formatCoins((coins - frozen).coerceAtLeast(0))} 金币",
                        strong = true,
                    )
                    Text(
                        text = "成交价低于委托价时，多冻结的差额会退回；" +
                            "成交价不会高于委托价。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    OrderRow("委托数量", "${quantity ?: 0}${asset.unit}")
                    OrderRow("预计到账", "${formatCoins(proceeds)} 金币", strong = true)
                    Text(
                        text = buildString {
                            append("已扣佣金")
                            if (asset.stampDutyApplicable) append("与印花税")
                            append("；实际以上方委托价成交为准。")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                hint?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "当日委托有效：收盘仍未成交会自动撤单；" +
                        "休市时挂单顺延到下一交易日的收盘。",
                    style = MaterialTheme.typography.labelSmall,
                    color = GOLD_COLOR,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val price = limitPrice
                    val count = quantity
                    if (price != null && count != null) onConfirm(price, count)
                },
                enabled = canSubmit,
            ) {
                Text(if (isBuy) "挂买入单" else "挂卖出单")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

/**
 * 条件委托对话框：选定触发方向与触发价，触达后按市价成交。
 *
 * 买入按保护价冻结资金（涨跌停品种用涨停价，其余加 10% 缓冲），
 * 卖出只占用可卖数量；跳空导致的成交价偏差会在摘要里说明。
 */
@Composable
private fun ConditionOrderDialog(
    asset: StockAsset,
    isBuy: Boolean,
    now: Long,
    coins: Int,
    holding: StockHolding?,
    sellable: Int,
    pendingCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (triggerPrice: Double, triggerAbove: Boolean, quantity: Int) -> Unit,
) {
    val currentPrice = asset.priceAt(now)
    val prevClose = asset.previousClosePrice(now)
    val lower = if (asset.dailyLimit > 0.0) prevClose * (1.0 - asset.dailyLimit) else 0.0
    val upper = if (asset.dailyLimit > 0.0) {
        prevClose * (1.0 + asset.dailyLimit)
    } else {
        null
    }
    val decimals = asset.priceDecimals
    fun priceInput(value: Double): String =
        String.format(Locale.US, "%.${decimals}f", value)
    fun defaultTrigger(above: Boolean): Double {
        val raw = if (above) currentPrice * 1.02 else currentPrice * 0.98
        return ((raw / asset.tickSize).roundToInt() * asset.tickSize)
            .coerceAtLeast(asset.tickSize)
    }

    var triggerAbove by remember(asset.id, isBuy) { mutableStateOf(false) }
    var triggerText by remember(asset.id, isBuy) {
        mutableStateOf(priceInput(defaultTrigger(false)))
    }
    var quantityText by remember(asset.id, isBuy) {
        mutableStateOf(
            when {
                isBuy -> asset.oneLotQuantity.toString()
                sellable >= asset.oneLotQuantity -> asset.oneLotQuantity.toString()
                sellable > 0 -> sellable.toString()
                else -> "1"
            },
        )
    }
    val triggerPrice = triggerText.toDoubleOrNull()
    val quantity = quantityText.toIntOrNull()
    val triggerValid = triggerPrice != null && triggerPrice > 0.0 &&
        triggerPrice >= lower - 1e-9 &&
        (upper == null || triggerPrice <= upper + 1e-9)
    // 市价买入按保护价冻结：有涨跌停用涨停价，否则在现价上加 10% 缓冲。
    val freezePrice = upper ?: (currentPrice * 1.1)
    val maxQuantity = if (isBuy) {
        asset.maxBuyQuantity(coins, freezePrice)
    } else {
        sellable
    }
    val quantityValid = quantity != null && quantity > 0 && quantity <= maxQuantity &&
        (!isBuy || asset.isValidBuyQuantity(quantity))
    val frozen = if (isBuy && quantity != null && quantity > 0) {
        asset.buyCost(quantity, freezePrice)
    } else {
        0
    }
    val proceeds = if (!isBuy && holding != null && triggerPrice != null &&
        quantity != null && quantity > 0
    ) {
        asset.sellProceeds(holding, quantity, triggerPrice)
    } else {
        0
    }
    val immediate = triggerPrice != null &&
        if (triggerAbove) {
            currentPrice >= triggerPrice - 1e-9
        } else {
            currentPrice <= triggerPrice + 1e-9
        }
    val canSubmit = triggerValid && quantityValid && pendingCount < MAX_PENDING_ORDERS
    val hint = when {
        pendingCount >= MAX_PENDING_ORDERS ->
            "当前委托已达上限 $MAX_PENDING_ORDERS 笔，请先撤单。"
        !triggerValid && upper != null ->
            "触发价需在 ${asset.priceText(lower)}–${asset.priceText(upper)} 之间。"
        !triggerValid -> "请填写有效的触发价。"
        !quantityValid && quantity != null && quantity > maxQuantity ->
            if (isBuy) {
                "按保护价最多可买 $maxQuantity${asset.unit}。"
            } else {
                "最多可卖 $sellable${asset.unit}。"
            }
        !quantityValid && isBuy && quantity != null && quantity > 0 && maxQuantity > 0 ->
            if (asset.lotSize > 1) {
                "买入需为 ${asset.lotSize}${asset.unit}的整数倍，" +
                    "至少 ${asset.minBuyQuantity}${asset.unit}。"
            } else {
                "买入至少 ${asset.minBuyQuantity}${asset.unit}。"
            }
        !quantityValid -> "请填写有效的委托数量。"
        isBuy && frozen > coins ->
            "按保护价需冻结 $frozen 金币，可用资金不足。"
        else -> null
    }
    val conditionText = when {
        isBuy && triggerAbove -> "突破买入：涨到触发价及以上，按卖一市价买入"
        isBuy -> "回落买入：跌到触发价及以下，按卖一市价买入"
        triggerAbove -> "止盈卖出：涨到触发价及以上，按买一市价卖出"
        else -> "止损卖出：跌到触发价及以下，按买一市价卖出"
    }
    val actionText = when {
        asset.isFutures && isBuy -> "开多"
        asset.isFutures -> "平多"
        isBuy -> "买入"
        else -> "卖出"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (asset.isFutures) "条件$actionText" else "条件${if (isBuy) "买入" else "卖出"}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = asset.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${asset.ticker} · 现价 ${asset.priceText(currentPrice)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Tag(
                        text = if (asset.isFutures) actionText else if (isBuy) "买入" else "卖出",
                        color = if (isBuy) UP_COLOR else DOWN_COLOR,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !triggerAbove,
                        onClick = {
                            if (triggerAbove) {
                                triggerAbove = false
                                triggerText = priceInput(defaultTrigger(false))
                            }
                        },
                        label = { Text("跌到 ≤") },
                    )
                    FilterChip(
                        selected = triggerAbove,
                        onClick = {
                            if (!triggerAbove) {
                                triggerAbove = true
                                triggerText = priceInput(defaultTrigger(true))
                            }
                        },
                        label = { Text("涨到 ≥") },
                    )
                }

                OutlinedTextField(
                    value = triggerText,
                    onValueChange = { value ->
                        if (value.length <= 12 &&
                            value.count { it == '.' } <= 1 &&
                            value.all { it.isDigit() || it == '.' }
                        ) {
                            triggerText = value
                        }
                    },
                    label = { Text("触发价（金币）") },
                    supportingText = {
                        Text(
                            text = if (upper != null) {
                                "涨跌停区间 ${asset.priceText(lower)}–" +
                                    asset.priceText(upper)
                            } else {
                                "该品种不设涨跌停"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = conditionText,
                    style = MaterialTheme.typography.labelSmall,
                    color = GOLD_COLOR,
                )

                OutlinedTextField(
                    value = quantityText,
                    onValueChange = { value ->
                        if (value.length <= 7 && value.all { it.isDigit() }) {
                            quantityText = value
                        }
                    },
                    label = { Text("数量（${asset.unit}）") },
                    supportingText = {
                        Text(
                            text = if (isBuy) {
                                "按保护价最多可买 $maxQuantity${asset.unit}（" +
                                    "${asset.minBuyQuantity}${asset.unit}起，" +
                                    "按 ${asset.lotSize}${asset.unit}递增）"
                            } else {
                                "可卖 $sellable${asset.unit}，零股也可卖出"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 10, 100).forEach { lots ->
                        val preset = asset.oneLotQuantity * lots
                        TextButton(
                            onClick = { quantityText = preset.toString() },
                            enabled = preset <= maxQuantity,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = if (asset.lotSize > 1) "$lots 手" else "$preset",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    TextButton(
                        onClick = { quantityText = maxQuantity.toString() },
                        enabled = maxQuantity > 0,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("最多", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (isBuy) {
                    OrderRow(
                        "冻结金额（保护价 ${asset.priceText(freezePrice)}）",
                        "${formatCoins(frozen)} 金币",
                    )
                    OrderRow(
                        label = "成交后可用",
                        value = "${formatCoins((coins - frozen).coerceAtLeast(0))} 金币",
                        strong = true,
                    )
                    Text(
                        text = "触发后按卖一市价成交；多冻结的差额会退回，" +
                            "跳空时成交价可能高于触发价。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    OrderRow("委托数量", "${quantity ?: 0}${asset.unit}")
                    OrderRow("预计到账", "${formatCoins(proceeds)} 金币", strong = true)
                    Text(
                        text = "触发后按买一市价卖出；跳空时成交价可能低于触发价，" +
                            "实际以成交为准。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (immediate && triggerValid) {
                    Text(
                        text = "当前价已满足触发条件，挂单后会立即按市价成交。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                hint?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "条件单当日有效：收盘仍未触发会自动撤单；" +
                        "离开应用期间的行情会补算，触及触发价同样成交。",
                    style = MaterialTheme.typography.labelSmall,
                    color = GOLD_COLOR,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val price = triggerPrice
                    val count = quantity
                    if (price != null && count != null) {
                        onConfirm(price, triggerAbove, count)
                    }
                },
                enabled = canSubmit,
            ) {
                Text("挂条件单")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

/** 融资融券对话框的三种动作。 */
private enum class MarginAction { BUY, SHORT_SELL, COVER }

/** 打开融资融券对话框时记录的目标。 */
private data class MarginTarget(
    val asset: StockAsset,
    val action: MarginAction,
)

@Composable
private fun MarginTradeDialog(
    target: MarginTarget,
    state: StockState,
    coins: Int,
    now: Long,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val asset = target.asset
    val isFutures = asset.isFutures
    val price = asset.priceAt(now)
    // 融资买入、买券还券吃卖盘，融券卖出吃买盘；最多按卖一 / 买一估算。
    val bookPrice = when (target.action) {
        MarginAction.BUY, MarginAction.COVER -> asset.orderBook(now)?.bestAsk
        MarginAction.SHORT_SELL -> asset.orderBook(now)?.bestBid
    }?.takeIf { it > 0.0 } ?: price
    val short = state.shortPosition(asset)
    val maxQuantity = when (target.action) {
        MarginAction.BUY -> asset.maxBuyQuantity(coins * 2, bookPrice)
        MarginAction.SHORT_SELL -> asset.maxShortQuantity(coins, bookPrice)
        MarginAction.COVER -> short?.quantity ?: 0
    }
    var quantityText by remember(asset.id, target.action) {
        mutableStateOf(
            if (maxQuantity > 0) {
                minOf(asset.oneLotQuantity, maxQuantity).toString()
            } else {
                "0"
            },
        )
    }
    val quantity = quantityText.toIntOrNull()
    val quantityValid = quantity != null && quantity > 0 && quantity <= maxQuantity &&
        (target.action == MarginAction.COVER || asset.isValidBuyQuantity(quantity))
    val count = if (quantityValid) quantity ?: 0 else 0

    // 按盘口估算滑点后的成交均价与可成交数量。
    val isBuySide = target.action != MarginAction.SHORT_SELL
    val quote = if (count > 0) asset.marketQuote(count, isBuySide, now) else null
    val execCount = quote?.quantity ?: 0
    val execPrice = quote?.price?.takeIf { it > 0.0 } ?: bookPrice
    val partial = execCount in 1 until count

    val cost = if (target.action == MarginAction.BUY && execCount > 0) {
        asset.buyCost(execCount, execPrice)
    } else {
        0
    }
    val ownCoins = minOf(coins, cost)
    val loan = (cost - ownCoins).coerceAtLeast(0)
    val margin = if (target.action == MarginAction.SHORT_SELL && execCount > 0) {
        asset.shortMarginRequired(execCount, execPrice)
    } else {
        0
    }
    val coverMargin = short?.marginFor(execCount) ?: 0
    val coverPnl = if (short != null && execCount > 0) {
        ((short.avgPrice - execPrice) * asset.contractSize * execCount * asset.leverage)
            .toInt()
            .coerceAtLeast(-coverMargin)
    } else {
        0
    }
    val coverFee = short?.feeFor(execCount) ?: 0
    val coverRefund = (coverMargin + coverPnl - coverFee).coerceAtLeast(0)
    val onePercentPnl = if (execCount > 0) {
        (execPrice * 0.01 * asset.contractSize * execCount * asset.leverage).toInt()
    } else {
        0
    }
    val hint = when {
        maxQuantity <= 0 && target.action == MarginAction.BUY ->
            "自有资金不足，且最多只能借到与自有资金等额的融资。"
        maxQuantity <= 0 && target.action == MarginAction.SHORT_SELL ->
            if (isFutures) "可用资金不足以冻结期货保证金。" else "可用资金不足以冻结融券保证金。"
        maxQuantity <= 0 -> if (isFutures) "当前没有可平的空单。" else "当前没有可归还的融券数量。"
        !quantityValid && target.action != MarginAction.COVER &&
            quantity != null && quantity > 0 && maxQuantity > 0 ->
            if (asset.lotSize > 1) {
                "数量需为 ${asset.lotSize}${asset.unit}的整数倍，" +
                    "至少 ${asset.minBuyQuantity}${asset.unit}。"
            } else {
                "数量至少 ${asset.minBuyQuantity}${asset.unit}。"
            }
        !quantityValid -> "请输入 1–$maxQuantity 之间的数量。"
        execCount <= 0 -> "盘口暂时没有可成交的对手盘。"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (target.action) {
                    MarginAction.BUY -> "融资买入"
                    MarginAction.SHORT_SELL -> if (isFutures) "开空" else "融券卖出"
                    MarginAction.COVER -> if (isFutures) "平空" else "买券还券"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = asset.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${asset.ticker} · 现价 ${asset.priceText(price)} 金币",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Tag(
                        text = when (target.action) {
                            MarginAction.BUY -> "融资"
                            MarginAction.SHORT_SELL -> if (isFutures) "空单" else "融券"
                            MarginAction.COVER -> if (isFutures) "平空" else "还券"
                        },
                        color = when (target.action) {
                            MarginAction.BUY -> UP_COLOR
                            MarginAction.SHORT_SELL -> DOWN_COLOR
                            MarginAction.COVER -> GOLD_COLOR
                        },
                    )
                }

                OutlinedTextField(
                    value = quantityText,
                    onValueChange = { value ->
                        if (value.length <= 7 && value.all { it.isDigit() }) {
                            quantityText = value
                        }
                    },
                    label = { Text("数量（${asset.unit}）") },
                    supportingText = {
                        Text(
                            text = if (target.action == MarginAction.COVER) {
                                if (isFutures) {
                                    "最多 $maxQuantity${asset.unit}，可部分平空"
                                } else {
                                    "最多 $maxQuantity${asset.unit}，可归还零股"
                                }
                            } else {
                                "最多 $maxQuantity${asset.unit}（" +
                                    "${asset.minBuyQuantity}${asset.unit}起，" +
                                    "按 ${asset.lotSize}${asset.unit}递增）"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 10, 100).forEach { lots ->
                        val preset = asset.oneLotQuantity * lots
                        TextButton(
                            onClick = { quantityText = preset.toString() },
                            enabled = preset <= maxQuantity,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = if (asset.lotSize > 1) "$lots 手" else "$preset",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    TextButton(
                        onClick = { quantityText = maxQuantity.toString() },
                        enabled = maxQuantity > 0,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text("最多", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (partial) {
                    Text(
                        text = "盘口深度不足，预计只成交 $execCount${asset.unit}，" +
                            "按均价 ${asset.priceText(execPrice)} 估算。",
                        style = MaterialTheme.typography.labelSmall,
                        color = GOLD_COLOR,
                    )
                }

                when (target.action) {
                    MarginAction.BUY -> {
                        OrderRow("成交金额", "${formatCoins(cost)} 金币")
                        OrderRow("自有资金", "${formatCoins(ownCoins)} 金币")
                        OrderRow(
                            label = "融资借入",
                            value = "${formatCoins(loan)} 金币",
                            strong = true,
                        )
                        OrderRow(
                            label = "融资后负债",
                            value = "${formatCoins(state.marginDebt + loan)} 金币",
                        )
                        Text(
                            text = "融资日息约 0.05%（年化约 18.25%），利息计入负债；" +
                                "卖出款会优先归还负债，也可在账户卡片里手动还款。",
                            style = MaterialTheme.typography.labelSmall,
                            color = GOLD_COLOR,
                        )
                    }

                    MarginAction.SHORT_SELL -> {
                        OrderRow("冻结保证金", "${formatCoins(margin)} 金币", strong = true)
                        OrderRow(
                            "剩余可用",
                            "${formatCoins((coins - margin).coerceAtLeast(0))} 金币",
                        )
                        OrderRow("成交价下跌 1% 约赚", "${formatCoins(onePercentPnl)} 金币")
                        Text(
                            text = if (isFutures) {
                                "开空是先卖后买：价格下跌才盈利，上涨会亏损，最多亏掉这笔保证金。" +
                                    "持仓按收盘价每日无负债结算，合约到期按结算价现金交割。"
                            } else {
                                "融券是先卖后买：价格下跌才盈利，上涨会亏损，最多亏掉这笔保证金。" +
                                    "持有期间按年化 8% 计提借券费用，还券时连同盈亏一起结算。"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = GOLD_COLOR,
                        )
                    }

                    MarginAction.COVER -> {
                        OrderRow(
                            if (isFutures) "开空均价" else "卖出均价",
                            "${asset.priceText(short?.avgPrice ?: 0.0)} 金币",
                        )
                        OrderRow("释放保证金", "${formatCoins(coverMargin)} 金币")
                        OrderRow(
                            label = if (isFutures) "空单盈亏" else "融券盈亏",
                            value = "${formatSignedCoins(coverPnl)} 金币",
                            strong = true,
                        )
                        if (coverFee > 0) {
                            OrderRow("融券费用", "${formatCoins(coverFee)} 金币")
                        }
                        OrderRow(
                            label = "预计退回",
                            value = "${formatCoins(coverRefund)} 金币",
                            strong = true,
                        )
                        if (coverPnl > 0) {
                            Text(
                                text = if (isFutures) {
                                    "价格已低于开空均价，这笔空单锁定盈利。"
                                } else {
                                    "价格已低于卖出均价，这笔还券锁定盈利。"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = UP_COLOR,
                            )
                        }
                    }
                }

                hint?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = if (isFutures) {
                        "纯模拟期货交易，不涉及真实期货账户或真实资金。"
                    } else {
                        "纯模拟融资融券，不涉及真实券商账户或真实资金。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (quantityValid) onConfirm(quantity ?: 0) },
                enabled = quantityValid,
            ) {
                Text(
                    when (target.action) {
                        MarginAction.BUY -> "确认融资买入"
                        MarginAction.SHORT_SELL -> if (isFutures) "确认开空" else "确认融券卖出"
                        MarginAction.COVER -> if (isFutures) "确认平空" else "确认还券"
                    },
                )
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
private fun RepayMarginDialog(
    debt: Int,
    coins: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val maxAmount = minOf(debt, coins).coerceAtLeast(0)
    var amountText by remember(debt, coins) { mutableStateOf(maxAmount.toString()) }
    val amount = amountText.toIntOrNull()
    val valid = amount != null && amount in 1..maxAmount
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("归还融资负债") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OrderRow("当前负债", "${formatCoins(debt)} 金币")
                OrderRow("可用资金", "${formatCoins(coins)} 金币")
                if (maxAmount > 0) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { value ->
                            if (value.length <= 8 && value.all { it.isDigit() }) {
                                amountText = value
                            }
                        },
                        label = { Text("还款金额（金币）") },
                        supportingText = {
                            Text(
                                text = "最多 ${formatCoins(maxAmount)} 金币",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = { amountText = maxAmount.toString() },
                            enabled = maxAmount > 0,
                        ) {
                            Text("全部", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(
                            onClick = { amountText = (maxAmount / 2).coerceAtLeast(1).toString() },
                            enabled = maxAmount > 0,
                        ) {
                            Text("一半", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (!valid) {
                        Text(
                            text = "请输入 1–${formatCoins(maxAmount)} 之间的金额。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    Text(
                        text = "可用资金为 0，先卖出持仓回笼金币再还款。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "还款只减少负债，不改变持仓；卖出时也会自动优先还款。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (valid) onConfirm(amount ?: 0) },
                enabled = valid,
            ) {
                Text("确认还款")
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

/** 下单确认框里展示的市价委托快照（按盘口报价预先算好）。 */
private data class PendingOrder(
    val asset: StockAsset,
    val isBuy: Boolean,
    /** 用户想成交的数量。 */
    val requestedQuantity: Int,
    /** 盘口深度允许成交的数量。 */
    val quantity: Int,
    /** 吃单后的加权成交均价。 */
    val price: Double,
    /** 下单时最新价，用于展示滑点。 */
    val referencePrice: Double,
    val amount: Int,
    val commission: Int,
    val tax: Int,
    /** 买入为支出合计，卖出为预计到账。 */
    val total: Int,
    val afterCoins: Int,
    val isAfterHours: Boolean,
) {
    val slippagePercent: Double
        get() = if (referencePrice > 0.0 && price > 0.0) {
            (price - referencePrice) / referencePrice * 100.0
        } else {
            0.0
        }

    /** 盘口深度不足，只能部分成交。 */
    val partial: Boolean get() = quantity < requestedQuantity

    companion object {
        fun buy(
            asset: StockAsset,
            requestedQuantity: Int,
            quote: MarketQuote,
            coins: Int,
            now: Long,
        ): PendingOrder {
            val quantity = quote.quantity
            val amount = asset.buyAmount(quantity, quote.price)
            val commission = asset.buyCommission(quantity, quote.price)
            val total = amount + commission
            return PendingOrder(
                asset = asset,
                isBuy = true,
                requestedQuantity = requestedQuantity,
                quantity = quantity,
                price = quote.price,
                referencePrice = quote.referencePrice,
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
            requestedQuantity: Int,
            quote: MarketQuote,
            coins: Int,
            now: Long,
        ): PendingOrder {
            val quantity = quote.quantity
            val amount = asset.sellAmount(holding, quantity, quote.price)
            val commission = asset.sellCommission(amount)
            val tax = asset.sellTax(amount)
            val total = (amount - commission - tax).coerceAtLeast(0)
            return PendingOrder(
                asset = asset,
                isBuy = false,
                requestedQuantity = requestedQuantity,
                quantity = quantity,
                price = quote.price,
                referencePrice = quote.referencePrice,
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

/** 打开限价委托对话框时记录的目标品种、方向与可选的盘口预填价。 */
private data class LimitOrderTarget(
    val asset: StockAsset,
    val isBuy: Boolean,
    val presetPrice: Double? = null,
)

/** 打开条件委托对话框时记录的目标品种与方向。 */
private data class ConditionOrderTarget(
    val asset: StockAsset,
    val isBuy: Boolean,
)

/** 委托失效时间：MM-dd HH:mm（北京时间）。 */
private fun formatOrderDeadline(timeMillis: Long): String {
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
    calendar.timeInMillis = timeMillis
    return String.format(
        Locale.US,
        "%02d-%02d %02d:%02d",
        calendar.get(Calendar.MONTH) + 1,
        calendar.get(Calendar.DAY_OF_MONTH),
        calendar.get(Calendar.HOUR_OF_DAY),
        calendar.get(Calendar.MINUTE),
    )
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