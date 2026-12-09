package com.al.jmsearcher.tools.entertainment.stock

import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 模拟股市里可以交易的品种类别。
 *
 * 只用于界面分组与筛选，不涉及任何真实交易所接口。
 */
internal enum class AssetCategory(val label: String) {
    STOCK("股票"),
    FUND("基金"),
    BOND("转债"),
    FUTURES("期货"),
    METAL("贵金属"),
    REIT("REITs"),
}

/**
 * 一个真实市场的交易时段定义。
 *
 * [startMinute] 是北京时间当天的第几分钟，[durationMinutes] 是持续分钟数；
 * 美股跨过午夜，所以两者相加可能超过 1440。
 */
internal data class MarketSession(
    val startMinute: Int,
    val durationMinutes: Int,
)

/** 交易时段状态；休市时价格停在最近一次收盘价。 */
internal enum class MarketPhase(val label: String) {
    OPEN("交易中"),
    LUNCH("午间休市"),
    CLOSED("已收盘"),
    WEEKEND("休市"),
}

/**
 * 模拟品种所属市场与作息。
 *
 * 时间统一按北京时间计算，美股用固定的 21:30–次日 04:00 近似，
 * 忽略夏令时的一小时差异，避免模拟盘为了时区引入额外依赖。
 */
internal enum class StockMarket(
    val label: String,
    val scheduleText: String,
    private val sessions: List<MarketSession>,
) {
    CN(
        label = "A股",
        scheduleText = "周一至周五 09:30–11:30、13:00–15:00",
        sessions = listOf(MarketSession(570, 120), MarketSession(780, 120)),
    ),
    HK(
        label = "港股",
        scheduleText = "周一至周五 09:30–12:00、13:00–16:00",
        sessions = listOf(MarketSession(570, 150), MarketSession(780, 180)),
    ),
    US(
        label = "美股",
        scheduleText = "北京时间 21:30–次日 04:00（夏令时约提前 1 小时）",
        sessions = listOf(MarketSession(1_290, 390)),
    ),
    ;

    /** 计算 [now] 时刻的市场状态、最近收盘时间与下一开盘时间。 */
    fun statusAt(now: Long): MarketState {
        val all = sessionsAround(now)
        val currentIndex = all.indexOfFirst { now >= it.start && now < it.end }
        val current = all.getOrNull(currentIndex)
        val latestIndex = if (current != null) currentIndex else all.indexOfLast { it.end <= now }
        val latest = all.getOrNull(latestIndex)
            ?: return MarketState(
                phase = MarketPhase.CLOSED,
                detail = "等待开盘",
                dayStart = now,
                dayEnd = now,
                effectiveTime = now,
                prevCloseTime = now - DAY_MILLIS,
                nextOpen = now,
            )

        val latestDay = beijingDayIndex(latest.start)
        val daySessions = all.filter { beijingDayIndex(it.start) == latestDay }
        val dayStart = daySessions.first().start
        val dayEnd = daySessions.last().end

        // 昨收是上一个交易日的最后一次收盘（A 股一天有两段交易）。
        val prev = all.subList(0, latestIndex)
            .lastOrNull { beijingDayIndex(it.start) < latestDay }
        val prevCloseTime = prev?.end ?: (latest.start - DAY_MILLIS)
        val nextOpen = all.firstOrNull { it.start > now }?.start
            ?: (dayEnd + DAY_MILLIS)

        val today = beijingDayIndex(now)
        val todaySessions = all.filter { beijingDayIndex(it.start) == today }
        val lunch = current == null &&
            todaySessions.size > 1 &&
            todaySessions.any { now >= it.end } &&
            todaySessions.any { it.start > now }

        val phase = when {
            current != null -> MarketPhase.OPEN
            lunch -> MarketPhase.LUNCH
            weekdayOf(today) >= 5 -> MarketPhase.WEEKEND
            else -> MarketPhase.CLOSED
        }
        val detail = when (phase) {
            MarketPhase.OPEN -> "距收盘 ${formatCountdown(dayEnd - now)}"
            MarketPhase.LUNCH -> "${formatClock(nextOpen)} 恢复交易"
            MarketPhase.CLOSED, MarketPhase.WEEKEND ->
                "距开盘 ${formatCountdown(nextOpen - now)}"
        }
        return MarketState(
            phase = phase,
            detail = detail,
            dayStart = dayStart,
            dayEnd = dayEnd,
            effectiveTime = if (current != null) now else latest.end,
            prevCloseTime = prevCloseTime,
            nextOpen = nextOpen,
        )
    }

    /** 往前/往后各取 10 天，覆盖节假日连休也不至于找不到上一场交易。 */
    private fun sessionsAround(
        now: Long,
        backDays: Int = 10,
        forwardDays: Int = 10,
    ): List<Session> {
        val today = beijingDayIndex(now)
        val list = ArrayList<Session>(sessions.size * (backDays + forwardDays + 1))
        for (day in today - backDays..today + forwardDays) {
            if (weekdayOf(day) >= 5) continue
            sessions.forEach { definition ->
                val start = day * DAY_MILLIS -
                    BEIJING_OFFSET_MILLIS +
                    definition.startMinute * MINUTE_MILLIS
                list += Session(
                    start = start,
                    end = start + definition.durationMinutes * MINUTE_MILLIS,
                )
            }
        }
        list.sortBy { it.start }
        return list
    }

    /**
     * 最近 [count] 个已经开始的交易日。
     *
     * 一个交易日按开盘当天的北京时间归组；美股跨午夜，仍在开盘那天算一天。
     * [TradingDay.previousClose] 是上一交易日的收盘时间，用于当天涨跌停基准。
     */
    fun recentTradingDays(now: Long, count: Int): List<TradingDay> {
        if (count <= 0) return emptyList()
        // 周 K 需要较长的回看窗口，多生成一些再截取。
        val all = sessionsAround(now, backDays = 320, forwardDays = 1)
        val grouped = LinkedHashMap<Long, MutableList<Session>>()
        all.forEach { session ->
            grouped.getOrPut(beijingDayIndex(session.start)) { mutableListOf() }
                .add(session)
        }
        val days = grouped.entries
            .map { (index, sessions) ->
                TradingDay(
                    dayIndex = index,
                    start = sessions.first().start,
                    end = sessions.last().end,
                    previousClose = 0L,
                )
            }
            .filter { it.start <= now }
            .sortedBy { it.start }
        return days.mapIndexed { index, day ->
            day.copy(
                previousClose = days.getOrNull(index - 1)?.end
                    ?: (day.start - DAY_MILLIS),
            )
        }.takeLast(count)
    }

    /**
     * 挂在 [time] 的限价委托最晚有效到什么时候。
     *
     * 开市期间挂单当日收盘失效；午休、盘后或周末挂单顺延到下一交易日的
     * 最后一段收盘，和券商「当日委托有效」的规则一致。
     */
    fun orderValidUntil(time: Long): Long {
        val all = sessionsAround(time, backDays = 10, forwardDays = 14)
        val current = all.firstOrNull { time >= it.start && time < it.end }
        val anchor = current ?: all.firstOrNull { it.start > time } ?: return time
        val day = beijingDayIndex(anchor.start)
        return all.last { beijingDayIndex(it.start) == day }.end
    }

    private data class Session(val start: Long, val end: Long)
}

/** 某一时刻的市场快照，价格计算与界面展示共用。 */
internal data class MarketState(
    val phase: MarketPhase,
    val detail: String,
    /** 当前（或最近）交易日的第一段开盘时间。 */
    val dayStart: Long,
    /** 当前（或最近）交易日的最后一段收盘时间。 */
    val dayEnd: Long,
    /** 行情实际停在的时刻：开市中就是当前时间，休市就是最近收盘。 */
    val effectiveTime: Long,
    /** 上一交易日收盘时间，用于昨收、涨跌幅与涨跌停基准。 */
    val prevCloseTime: Long,
    val nextOpen: Long,
) {
    val isOpen: Boolean get() = phase == MarketPhase.OPEN
}

/** 一个交易日的关键报价。 */
internal data class DayStats(
    val open: Double,
    val prevClose: Double,
    val high: Double,
    val low: Double,
) {
    val amplitudePercent: Double
        get() = if (prevClose > 0.0) (high - low) / prevClose * 100.0 else 0.0
}

/** 一个交易日的时间范围，以及上一交易日收盘时间。 */
internal data class TradingDay(
    val dayIndex: Long,
    val start: Long,
    val end: Long,
    val previousClose: Long,
)

/** 一根 K 线：开盘、最高、最低、收盘，日 K 与周 K 共用。 */
internal data class DailyBar(
    val dayIndex: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
) {
    val isUp: Boolean get() = close >= open
}

/**
 * 模拟盘品种。
 *
 * 名称、代码与价格全部是虚构的，价格由 [priceAt] 按时间确定性生成，
 * 不接入真实行情，也不会产生任何真实交易。
 *
 * [leverage] 为 1 时按全额买入；期货用保证金交易，例如 3 倍杠杆只占用
 * 三分之一资金，但盈亏按三倍计算，亏损可能亏光保证金。
 *
 * [dailyLimit] 为涨跌停幅度（0 表示不设限），[tPlusOne] 表示当日买入
 * 次日才能卖出，和 A 股、股票 ETF、REITs 的规则一致。
 */
internal enum class StockAsset(
    val id: String,
    val displayName: String,
    val ticker: String,
    val market: String,
    val exchange: StockMarket,
    val category: AssetCategory,
    val basePrice: Double,
    val volatility: Double,
    val riskLabel: String,
    val unit: String,
    val note: String,
    val dailyLimit: Double,
    val tPlusOne: Boolean,
    val leverage: Int = 1,
) {
    ETF_300(
        id = "etf300",
        displayName = "沪深300ETF",
        ticker = "SIM300",
        market = "场内ETF",
        exchange = StockMarket.CN,
        category = AssetCategory.FUND,
        basePrice = 4.12,
        volatility = 0.012,
        riskLabel = "中低",
        unit = "份",
        note = "一篮子大盘蓝筹，波动相对平稳；T+1",
        dailyLimit = 0.10,
        tPlusOne = true,
    ),
    QDII_TECH(
        id = "qdii_tech",
        displayName = "全球科技QDII",
        ticker = "SIMQD1",
        market = "跨境ETF",
        exchange = StockMarket.CN,
        category = AssetCategory.FUND,
        basePrice = 1.86,
        volatility = 0.028,
        riskLabel = "中高",
        unit = "份",
        note = "场内配置海外科技股，支持 T+0",
        dailyLimit = 0.10,
        tPlusOne = false,
    ),
    A_QINGSHAN(
        id = "a_qingshan",
        displayName = "青山科技",
        ticker = "SIM001",
        market = "A股·深市",
        exchange = StockMarket.CN,
        category = AssetCategory.STOCK,
        basePrice = 18.60,
        volatility = 0.030,
        riskLabel = "中",
        unit = "股",
        note = "虚构的消费电子公司，1 股起买；T+1",
        dailyLimit = 0.10,
        tPlusOne = true,
    ),
    A_CHANGFENG(
        id = "a_changfeng",
        displayName = "长风制造",
        ticker = "SIM002",
        market = "A股·沪市",
        exchange = StockMarket.CN,
        category = AssetCategory.STOCK,
        basePrice = 9.30,
        volatility = 0.034,
        riskLabel = "中",
        unit = "股",
        note = "虚构的高端制造企业，周期波动明显；T+1",
        dailyLimit = 0.10,
        tPlusOne = true,
    ),
    STAR_CHIP(
        id = "star_chip",
        displayName = "星海芯片",
        ticker = "SIM688",
        market = "科创板",
        exchange = StockMarket.CN,
        category = AssetCategory.STOCK,
        basePrice = 42.10,
        volatility = 0.055,
        riskLabel = "高",
        unit = "股",
        note = "虚构的半导体题材，涨跌幅上限 20%；T+1",
        dailyLimit = 0.20,
        tPlusOne = true,
    ),
    HK_HARBOR(
        id = "hk_harbor",
        displayName = "维港控股",
        ticker = "SIMHK1",
        market = "港股",
        exchange = StockMarket.HK,
        category = AssetCategory.STOCK,
        basePrice = 26.80,
        volatility = 0.040,
        riskLabel = "中高",
        unit = "股",
        note = "虚构的港股公司，不设涨跌停，支持 T+0",
        dailyLimit = 0.0,
        tPlusOne = false,
    ),
    US_LIGHTHOUSE(
        id = "us_lighthouse",
        displayName = "灯塔软件",
        ticker = "SIMUS1",
        market = "美股",
        exchange = StockMarket.US,
        category = AssetCategory.STOCK,
        basePrice = 58.50,
        volatility = 0.045,
        riskLabel = "中高",
        unit = "股",
        note = "虚构的美股公司，按北京时间夜间交易；T+0",
        dailyLimit = 0.0,
        tPlusOne = false,
    ),
    CB_SPRING(
        id = "cb_spring",
        displayName = "春风转债",
        ticker = "SIMCB1",
        market = "可转债",
        exchange = StockMarket.CN,
        category = AssetCategory.BOND,
        basePrice = 118.20,
        volatility = 0.035,
        riskLabel = "高",
        unit = "张",
        note = "兼具债性与股性，涨跌幅上限 20%，支持 T+0",
        dailyLimit = 0.20,
        tPlusOne = false,
    ),
    FU_OIL(
        id = "fu_oil",
        displayName = "原油期货",
        ticker = "SIMFU1",
        market = "商品期货",
        exchange = StockMarket.CN,
        category = AssetCategory.FUTURES,
        basePrice = 68.90,
        volatility = 0.070,
        riskLabel = "极高",
        unit = "手",
        note = "3 倍杠杆，模拟按日盘时段报价，亏损可能亏光保证金",
        dailyLimit = 0.0,
        tPlusOne = false,
        leverage = 3,
    ),
    AU_GOLD(
        id = "au_gold",
        displayName = "黄金ETF",
        ticker = "SIMAU1",
        market = "场内ETF",
        exchange = StockMarket.CN,
        category = AssetCategory.METAL,
        basePrice = 5.45,
        volatility = 0.015,
        riskLabel = "中低",
        unit = "份",
        note = "跟踪金价，通常作为避险配置；T+0",
        dailyLimit = 0.10,
        tPlusOne = false,
    ),
    REIT_PARK(
        id = "reit_park",
        displayName = "产业园REIT",
        ticker = "SIMRE1",
        market = "公募REITs",
        exchange = StockMarket.CN,
        category = AssetCategory.REIT,
        basePrice = 3.20,
        volatility = 0.018,
        riskLabel = "中低",
        unit = "份",
        note = "偏收租型资产，价格相对平稳；T+1",
        dailyLimit = 0.10,
        tPlusOne = true,
    ),
    ;

    /** 保证金比例：1 倍杠杆是全额，3 倍杠杆只占用三分之一的资金。 */
    val marginRatio: Double get() = 1.0 / leverage

    /** 转债报价保留三位小数，其余保留两位。 */
    val priceDecimals: Int
        get() = if (category == AssetCategory.BOND) 3 else 2

    /** A 股股票卖出才收印花税，基金、转债、REITs 和境外股票都不收。 */
    val stampDutyApplicable: Boolean
        get() = exchange == StockMarket.CN && category == AssetCategory.STOCK

    fun priceText(price: Double): String =
        String.format(Locale.US, "%.${priceDecimals}f", price)

    /** 当前市场状态（开市 / 午休 / 收盘 / 周末）。 */
    fun marketState(now: Long): MarketState = exchange.statusAt(now)

    /**
     * 按时间计算模拟价格。
     *
     * 用三层不同周期的平滑噪声叠加成一条缓慢的随机曲线：
     * 同一个时间戳永远得到同一个价格，因此退出应用再回来行情是连续的，
     * 也不需要任何后台服务或网络请求。
     *
     * 休市时行情停在最近一次收盘价；A 股、ETF 等品种还会被限制在昨收的
     * 涨跌停区间内，触板后价格保持不变。
     */
    fun priceAt(now: Long): Double {
        val state = exchange.statusAt(now)
        val base = rawPriceAt(state.prevCloseTime)
        return clampedPrice(state.effectiveTime, base)
    }

    /** 上一交易日收盘价（已按最小报价单位取整）。 */
    fun previousClosePrice(now: Long): Double =
        roundToTick(rawPriceAt(exchange.statusAt(now).prevCloseTime))

    /** 当前价相对上一交易日收盘价的涨跌幅（百分比）。 */
    fun changePercent(now: Long): Double {
        val previous = previousClosePrice(now)
        if (previous <= 0.0) return 0.0
        return (priceAt(now) - previous) / previous * 100.0
    }

    /** 当前（或最近）交易日的今开、昨收、最高、最低。 */
    fun dayStats(now: Long): DayStats {
        val state = exchange.statusAt(now)
        val base = rawPriceAt(state.prevCloseTime)
        val end = maxOf(state.dayStart, minOf(now, state.dayEnd))
        val samples = ArrayList<Double>(26)
        val steps = 24
        for (index in 0..steps) {
            val time = state.dayStart + (end - state.dayStart) * index / steps
            samples += clampedPrice(time, base)
        }
        samples += clampedPrice(state.effectiveTime, base)
        return DayStats(
            open = clampedPrice(state.dayStart, base),
            prevClose = roundToTick(base),
            high = samples.max(),
            low = samples.min(),
        )
    }

    /** 最近 [count] 个交易日的日 K；当前交易日按现价收盘。 */
    fun dailyBars(now: Long, count: Int): List<DailyBar> {
        if (count <= 0) return emptyList()
        return exchange.recentTradingDays(now, count).map { day ->
            // 每一天的涨跌停都以它自己的上一交易日收盘价为基准。
            val base = rawPriceAt(day.previousClose)
            val sampleEnd = if (now < day.end) maxOf(day.start, now) else day.end
            val open = clampedPrice(day.start, base)
            var high = open
            var low = open
            val steps = 48
            for (index in 1..steps) {
                val time = day.start + (sampleEnd - day.start) * index / steps
                val price = clampedPrice(time, base)
                if (price > high) high = price
                if (price < low) low = price
            }
            DailyBar(
                dayIndex = day.dayIndex,
                open = open,
                high = high,
                low = low,
                close = clampedPrice(sampleEnd, base),
            )
        }
    }

    /** 最近 [count] 周的周 K，由日 K 聚合而来。 */
    fun weeklyBars(now: Long, count: Int): List<DailyBar> {
        if (count <= 0) return emptyList()
        val days = dailyBars(now, count * 5 + 10)
        if (days.isEmpty()) return emptyList()
        val weeks = LinkedHashMap<Long, MutableList<DailyBar>>()
        days.forEach { bar ->
            weeks.getOrPut(weekIndexOf(bar.dayIndex)) { mutableListOf() }.add(bar)
        }
        return weeks.values.map { group ->
            DailyBar(
                dayIndex = group.first().dayIndex,
                open = group.first().open,
                high = group.maxOf { it.high },
                low = group.minOf { it.low },
                close = group.last().close,
            )
        }.takeLast(count)
    }

    /** 买入 [quantity] 个单位的成交金额（期货为保证金），不含费用。 */
    fun buyAmount(quantity: Int, price: Double): Int {
        if (quantity <= 0 || price <= 0.0) return 0
        return (price * marginRatio * quantity).roundToInt()
    }

    /** 买入佣金。 */
    fun buyCommission(quantity: Int, price: Double): Int =
        tradeFee(buyAmount(quantity, price))

    /** 买入需要的金币，含佣金。 */
    fun buyCost(quantity: Int, price: Double): Int {
        if (quantity <= 0 || price <= 0.0) return 0
        return buyAmount(quantity, price) + buyCommission(quantity, price)
    }

    /** 卖出 [quantity] 个单位的成交金额（期货为保证金加盈亏），不含费用。 */
    fun sellAmount(holding: StockHolding, quantity: Int, price: Double): Int {
        val count = quantity.coerceIn(0, holding.quantity)
        if (count == 0) return 0
        val margin = holding.avgPrice * marginRatio * count
        val pnl = (price - holding.avgPrice) * count * leverage
        return (margin + pnl).roundToInt().coerceAtLeast(0)
    }

    /** 卖出佣金。 */
    fun sellCommission(amount: Int): Int = tradeFee(amount)

    /** 卖出印花税，仅 A 股股票收取。 */
    fun sellTax(amount: Int): Int =
        if (stampDutyApplicable) stampDuty(amount) else 0

    /** 卖出 [holding] 中 [quantity] 个单位能拿到的金币，已扣佣金与印花税。 */
    fun sellProceeds(holding: StockHolding, quantity: Int, price: Double): Int {
        val amount = sellAmount(holding, quantity, price)
        if (amount <= 0) return 0
        return (amount - sellCommission(amount) - sellTax(amount)).coerceAtLeast(0)
    }

    /** 用 [coins] 最多能买多少个单位。 */
    fun maxBuyQuantity(coins: Int, price: Double): Int {
        if (coins <= 0 || price <= 0.0) return 0
        var quantity = floor(coins / (price * marginRatio)).toInt().coerceAtLeast(0)
        while (quantity > 0 && buyCost(quantity, price) > coins) quantity--
        return quantity
    }

    /** 原始价格曲线，不含休市冻结与涨跌停限制。 */
    private fun rawPriceAt(time: Long): Double {
        val minutes = time.coerceAtLeast(0L) / 60_000.0
        val seed = id.hashCode()
        val fast = smoothNoise(seed, minutes / 5.0)
        val mid = smoothNoise(seed + 977, minutes / 45.0)
        val slow = smoothNoise(seed + 1_933, minutes / 420.0)
        val drift = sin(minutes / 2_880.0 + (seed % 17)) * 0.12
        val wave = fast * 0.35 + mid * 0.5 + slow * 0.9 + drift
        return (basePrice * (1.0 + wave * volatility))
            .coerceAtLeast(basePrice * 0.15)
    }

    private fun clampedPrice(time: Long, base: Double): Double {
        val raw = rawPriceAt(time)
        val bounded = if (dailyLimit > 0.0) {
            raw.coerceIn(
                base * (1.0 - dailyLimit),
                base * (1.0 + dailyLimit),
            )
        } else {
            raw
        }
        return roundToTick(bounded)
    }

    private fun roundToTick(value: Double): Double {
        val tick = if (category == AssetCategory.BOND) 0.001 else 0.01
        return (value / tick).roundToInt() * tick
    }

    companion object {
        fun fromId(id: String?): StockAsset? = entries.firstOrNull { it.id == id }
    }
}

/** 一笔持仓：数量与平均成交价（按标的价格计算，与杠杆无关）。 */
internal data class StockHolding(
    val assetId: String,
    val quantity: Int,
    val avgPrice: Double,
    /** 当天买入的数量，用于 T+1 判断。 */
    val todayBought: Int = 0,
    /** [todayBought] 对应的北京时间交易日。 */
    val boughtDay: Long = Long.MIN_VALUE,
) {
    /** 当前可卖数量；T+1 品种当天买入的部分不能卖。 */
    fun sellable(asset: StockAsset, dayIndex: Long): Int =
        if (!asset.tPlusOne) {
            quantity
        } else if (boughtDay == dayIndex) {
            (quantity - todayBought).coerceAtLeast(0)
        } else {
            quantity
        }

    /** 按当前价计算的持仓市值；期货亏损超过保证金时归零。 */
    fun marketValue(asset: StockAsset, price: Double): Int {
        val margin = avgPrice * quantity / asset.leverage
        val pnl = (price - avgPrice) * quantity * asset.leverage
        return (margin + pnl).roundToInt().coerceAtLeast(0)
    }

    /** 浮动盈亏，最多亏掉投入的保证金。 */
    fun unrealizedPnl(asset: StockAsset, price: Double): Int {
        val pnl = ((price - avgPrice) * quantity * asset.leverage).roundToInt()
        val margin = (avgPrice * quantity / asset.leverage).roundToInt()
        return pnl.coerceAtLeast(-margin)
    }

    /** 占用过的本金（期货为保证金）。 */
    fun costBasis(asset: StockAsset): Int =
        (avgPrice * quantity / asset.leverage).roundToInt()
}

/** 一笔成交记录，保留最近 [MAX_TRADE_HISTORY] 笔。 */
internal data class StockTrade(
    val timeMillis: Long,
    val assetId: String,
    val isBuy: Boolean,
    val quantity: Int,
    val price: Double,
    /** 成交金额：买入为保证金，卖出为保证金加盈亏。 */
    val amount: Int,
    val fee: Int,
    val tax: Int,
)

/**
 * 一笔限价委托。
 *
 * 挂单时按 [limitPrice] 冻结买入资金（[frozenCoins]）或占用可卖数量；
 * 开市后行情触及委托价即成交，[validUntil] 收盘前未成交则自动撤单。
 */
internal data class StockOrder(
    val id: Long,
    val assetId: String,
    val isBuy: Boolean,
    val quantity: Int,
    val limitPrice: Double,
    val placedAt: Long,
    val validUntil: Long,
    /** 买入委托已经冻结的金币；卖出委托为 0。 */
    val frozenCoins: Int = 0,
)

/** 一笔挂单成交的摘要，用于界面提示。 */
internal data class OrderFill(
    val assetId: String,
    val isBuy: Boolean,
    val quantity: Int,
    val price: Double,
    val timeMillis: Long,
)

/** 撮合结果：[state] 已移除成交/过期委托，[cashDelta] 是应退回或到账的金币。 */
internal data class OrderSettlement(
    val state: StockState,
    val cashDelta: Int,
    val fills: List<OrderFill>,
    val expired: List<StockOrder>,
) {
    val changed: Boolean
        get() = fills.isNotEmpty() || expired.isNotEmpty()
}

private fun StockOrder.matchesPrice(price: Double): Boolean =
    if (isBuy) price <= limitPrice else price >= limitPrice

private fun StockOrder.findFill(
    asset: StockAsset,
    now: Long,
    backfill: Boolean,
): OrderFill? {
    if (!backfill) {
        val market = asset.marketState(now)
        if (!market.isOpen) return null
        val price = asset.priceAt(now)
        return if (matchesPrice(price)) {
            OrderFill(assetId, isBuy, quantity, price, now)
        } else {
            null
        }
    }
    val end = minOf(now, validUntil)
    var time = placedAt + MINUTE_MILLIS
    while (time <= end) {
        val market = asset.marketState(time)
        if (market.isOpen) {
            val price = asset.priceAt(time)
            if (matchesPrice(price)) {
                return OrderFill(assetId, isBuy, quantity, price, time)
            }
            time += MINUTE_MILLIS
        } else {
            // 跳过午休、收盘和周末，避免逐分钟空转。
            time = maxOf(market.nextOpen, time + MINUTE_MILLIS)
        }
    }
    return null
}

/** 一次买卖的结果；[executed] 为 false 时 [state] 与 [coinDelta] 都不变。 */
internal data class TradeResult(
    val state: StockState,
    val coinDelta: Int = 0,
    val quantity: Int = 0,
) {
    val executed: Boolean get() = quantity > 0
}

/**
 * 模拟账户的全部持久化状态。
 *
 * 现金不在这里：可用资金直接就是农场金币，买卖时由界面同步修改农场存档，
 * 这样“钱来自农场”是字面意义上的同一笔钱。
 */
internal data class StockState(
    val holdings: Map<String, StockHolding> = emptyMap(),
    val trades: Int = 0,
    /** 已卖出部分的累计盈亏（已扣手续费与印花税）。 */
    val realizedCoins: Int = 0,
    /** 最近的成交记录，新的在前。 */
    val history: List<StockTrade> = emptyList(),
    /** 尚未成交的限价委托，按挂出时间排序。 */
    val orders: List<StockOrder> = emptyList(),
) {
    fun holding(asset: StockAsset): StockHolding? = holdings[asset.id]

    fun quantity(asset: StockAsset): Int = holding(asset)?.quantity ?: 0

    /** 已被卖单占用、暂时不能再次卖出的数量。 */
    fun frozenSellQuantity(assetId: String): Int =
        orders.filter { !it.isBuy && it.assetId == assetId }.sumOf { it.quantity }

    /**
     * 撮合未成交的限价委托。
     *
     * [backfill] 为 true 时从每笔委托挂出后按分钟回放，模拟离开应用期间
     * 行情触及委托价也能成交；为 false 时只检查当前这一刻。已过
     * [StockOrder.validUntil] 的委托会被撤销，买入冻结资金通过
     * [OrderSettlement.cashDelta] 退回。
     */
    fun matchOrders(now: Long, backfill: Boolean = false): OrderSettlement {
        if (orders.isEmpty()) {
            return OrderSettlement(this, 0, emptyList(), emptyList())
        }
        var state = this
        var cashDelta = 0
        val remaining = ArrayList<StockOrder>(orders.size)
        val fills = ArrayList<OrderFill>()
        val expired = ArrayList<StockOrder>()
        orders.sortedBy { it.placedAt }.forEach { order ->
            val asset = StockAsset.fromId(order.assetId) ?: return@forEach
            val fill = order.findFill(asset, now, backfill)
            if (fill == null) {
                if (now >= order.validUntil) {
                    expired += order
                    if (order.isBuy) cashDelta += order.frozenCoins
                } else {
                    remaining += order
                }
                return@forEach
            }
            val result = if (order.isBuy) {
                state.buy(asset, order.quantity, fill.price, Int.MAX_VALUE, fill.timeMillis)
            } else {
                state.sell(asset, order.quantity, fill.price, fill.timeMillis)
            }
            if (!result.executed) {
                remaining += order
                return@forEach
            }
            cashDelta += if (order.isBuy) {
                // 冻结金额按委托价计算，实际成交更便宜时把差额退回。
                (order.frozenCoins + result.coinDelta).coerceAtLeast(0)
            } else {
                result.coinDelta
            }
            state = result.state
            fills += fill
        }
        return OrderSettlement(
            state = state.copy(orders = remaining),
            cashDelta = cashDelta,
            fills = fills,
            expired = expired,
        )
    }

    fun marketValue(now: Long): Int =
        holdings.values.sumOf { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@sumOf 0
            holding.marketValue(asset, asset.priceAt(now))
        }

    fun costBasis(): Int =
        holdings.values.sumOf { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@sumOf 0
            holding.costBasis(asset)
        }

    fun unrealizedPnl(now: Long): Int = marketValue(now) - costBasis()

    /** 持仓相对上一交易日收盘的盈亏，接近券商 App 的「今日盈亏」。 */
    fun dayPnl(now: Long): Int =
        holdings.values.sumOf { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@sumOf 0
            holding.marketValue(asset, asset.priceAt(now)) -
                holding.marketValue(asset, asset.previousClosePrice(now))
        }

    /**
     * 买入 [quantity] 个单位。
     *
     * 买卖只修改持仓，不碰农场金币；调用方根据 [TradeResult.coinDelta]
     * 扣减或增加农场存档里的金币。[timeMillis] 用于 T+1 的交易日判断。
     */
    fun buy(
        asset: StockAsset,
        quantity: Int,
        price: Double,
        availableCoins: Int,
        timeMillis: Long,
    ): TradeResult {
        val count = quantity.coerceAtLeast(0)
        if (count == 0) return TradeResult(this)
        val amount = asset.buyAmount(count, price)
        val fee = asset.buyCommission(count, price)
        val cost = amount + fee
        if (amount <= 0 || availableCoins < cost) return TradeResult(this)

        val day = beijingDayIndex(timeMillis)
        val old = holdings[asset.id]
        val oldQuantity = old?.quantity ?: 0
        val newQuantity = oldQuantity + count
        val avgPrice = if (old == null) {
            price
        } else {
            (old.avgPrice * oldQuantity + price * count) / newQuantity
        }
        val todayBought = if (old != null && old.boughtDay == day) {
            old.todayBought + count
        } else {
            count
        }
        val updated = holdings + (
            asset.id to StockHolding(
                assetId = asset.id,
                quantity = newQuantity,
                avgPrice = avgPrice,
                todayBought = todayBought,
                boughtDay = day,
            )
            )
        val record = StockTrade(
            timeMillis = timeMillis,
            assetId = asset.id,
            isBuy = true,
            quantity = count,
            price = price,
            amount = amount,
            fee = fee,
            tax = 0,
        )
        return TradeResult(
            state = copy(
                holdings = updated,
                trades = trades + 1,
                history = (listOf(record) + history).take(MAX_TRADE_HISTORY),
            ),
            coinDelta = -cost,
            quantity = count,
        )
    }

    /**
     * 卖出 [quantity] 个单位；数量超过可卖数量时按可卖数量处理。
     *
     * T+1 品种当天买入的部分不能卖出，次日自动解锁。
     */
    fun sell(
        asset: StockAsset,
        quantity: Int,
        price: Double,
        timeMillis: Long,
    ): TradeResult {
        val holding = holdings[asset.id] ?: return TradeResult(this)
        val day = beijingDayIndex(timeMillis)
        val count = quantity.coerceIn(0, holding.sellable(asset, day))
        if (count == 0) return TradeResult(this)

        val amount = asset.sellAmount(holding, count, price)
        val commission = asset.sellCommission(amount)
        val tax = asset.sellTax(amount)
        val proceeds = (amount - commission - tax).coerceAtLeast(0)
        val remaining = holding.quantity - count
        val updatedHoldings = if (remaining == 0) {
            holdings - asset.id
        } else {
            holdings + (
                asset.id to holding.copy(
                    quantity = remaining,
                    todayBought = if (holding.boughtDay == day) holding.todayBought else 0,
                    boughtDay = if (holding.boughtDay == day) holding.boughtDay else day,
                )
                )
        }
        val marginReleased = (holding.avgPrice * asset.marginRatio * count).roundToInt()
        val record = StockTrade(
            timeMillis = timeMillis,
            assetId = asset.id,
            isBuy = false,
            quantity = count,
            price = price,
            amount = amount,
            fee = commission,
            tax = tax,
        )
        return TradeResult(
            state = copy(
                holdings = updatedHoldings,
                trades = trades + 1,
                realizedCoins = realizedCoins + proceeds - marginReleased,
                history = (listOf(record) + history).take(MAX_TRADE_HISTORY),
            ),
            coinDelta = proceeds,
            quantity = count,
        )
    }
}

/** 一天的毫秒数，用于交易时段计算。 */
internal const val DAY_MILLIS = 86_400_000L

private const val MINUTE_MILLIS = 60_000L
private const val BEIJING_OFFSET_MILLIS = 8 * 3_600_000L

/** 佣金比例：0.1%，按金币四舍五入，金额太小时可以为零。 */
internal const val TRADE_FEE_RATE = 0.001

/** A 股卖出印花税：0.05%。 */
internal const val STAMP_DUTY_RATE = 0.0005

/** 最多保留的成交记录数量。 */
internal const val MAX_TRADE_HISTORY = 50

/** 同时存在的限价委托上限。 */
internal const val MAX_PENDING_ORDERS = 20

/** 佣金；金额越大越接近千分之一。 */
internal fun tradeFee(amount: Int): Int {
    if (amount <= 0) return 0
    return (amount * TRADE_FEE_RATE).roundToInt()
}

/** 印花税；仅在卖出 A 股股票时调用。 */
internal fun stampDuty(amount: Int): Int {
    if (amount <= 0) return 0
    return (amount * STAMP_DUTY_RATE).roundToInt()
}

/** 北京时间的天数序号（1970-01-01 为第 0 天）。 */
internal fun beijingDayIndex(timeMillis: Long): Long =
    Math.floorDiv(timeMillis + BEIJING_OFFSET_MILLIS, DAY_MILLIS)

/** 北京时间当天的分钟数。 */
private fun beijingMinuteOfDay(timeMillis: Long): Int =
    (Math.floorMod(timeMillis + BEIJING_OFFSET_MILLIS, DAY_MILLIS) /
        MINUTE_MILLIS).toInt()

/** 0 = 周一 … 6 = 周日。 */
private fun weekdayOf(dayIndex: Long): Int =
    Math.floorMod(dayIndex + 3L, 7L).toInt()

/** 周序号，周一为一周的开始，用于周 K 聚合。 */
private fun weekIndexOf(dayIndex: Long): Long =
    Math.floorDiv(dayIndex + 3L, 7L)

/** 北京时间 HH:mm。 */
internal fun formatClock(timeMillis: Long): String {
    val minutes = beijingMinuteOfDay(timeMillis)
    return String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60)
}

/** 把毫秒差格式化成「1 小时 30 分」这样的倒计时文本。 */
internal fun formatCountdown(millis: Long): String {
    val totalMinutes = ((millis.coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()
    val days = totalMinutes / 1_440
    val hours = totalMinutes / 60 % 24
    val minutes = totalMinutes % 60
    return when {
        days > 0 -> if (hours > 0) "$days 天 $hours 小时" else "$days 天"
        hours > 0 -> if (minutes > 0) "$hours 小时 $minutes 分" else "$hours 小时"
        else -> "$minutes 分钟"
    }
}

/** 两位小数，统一用点号，避免不同地区格式把逗号当小数点。 */
internal fun formatPrice(price: Double): String =
    String.format(Locale.US, "%.2f", price)

/** 带千分位的金币数，例如 12,345。 */
internal fun formatCoins(coins: Int): String =
    String.format(Locale.US, "%,d", coins)

/** 带正负号的百分比，例如 +1.23% / -0.80%。 */
internal fun formatPercent(percent: Double): String =
    String.format(Locale.US, "%+.2f%%", percent)

/** 不带符号的百分比，用于振幅等只有大小的指标。 */
internal fun formatUnsignedPercent(percent: Double): String =
    String.format(Locale.US, "%.2f%%", percent)

/** 带正负号的金币数，例如 +18 / -7。 */
internal fun formatSignedCoins(coins: Int): String =
    if (coins > 0) "+$coins" else coins.toString()

/** 0..1 的伪随机噪声，输入相同则输出相同。 */
private fun noise(seed: Int, slot: Long): Double {
    val value = sin(seed * 12.9898 + slot * 78.233) * 43_758.5453
    return (value - floor(value)) * 2.0 - 1.0
}

/** 在相邻两个噪声点之间做平滑插值，得到连续变化的曲线。 */
private fun smoothNoise(seed: Int, position: Double): Double {
    val slot = floor(position).toLong()
    val fraction = position - slot
    val smooth = fraction * fraction * (3.0 - 2.0 * fraction)
    val start = noise(seed, slot)
    val end = noise(seed, slot + 1)
    return start + (end - start) * smooth
}