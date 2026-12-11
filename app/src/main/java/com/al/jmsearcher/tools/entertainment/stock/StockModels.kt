package com.al.jmsearcher.tools.entertainment.stock

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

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
    FOREX("外汇"),
    OPTION("期权"),
    REPO("逆回购"),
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
    AUCTION("集合竞价"),
    CLOSING_AUCTION("收盘集合竞价"),
    OPEN("交易中"),
    HALTED("临时停牌"),
    LUNCH("午间休市"),
    CLOSED("已收盘"),
    WEEKEND("周末休市"),
    HOLIDAY("节假日休市"),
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
    /** 开盘前集合竞价的分钟数；美股与外汇没有集合竞价。 */
    private val auctionMinutes: Int = 0,
    /** 收盘集合竞价的分钟数；期间只接受限价单，收盘时一次性撮合。 */
    private val closingAuctionMinutes: Int = 0,
) {
    CN(
        label = "A股",
        scheduleText = "周一至周五 09:30–11:30、13:00–15:00",
        sessions = listOf(MarketSession(570, 120), MarketSession(780, 120)),
        auctionMinutes = 15,
        closingAuctionMinutes = 3,
    ),
    HK(
        label = "港股",
        scheduleText = "周一至周五 09:30–12:00、13:00–16:00",
        sessions = listOf(MarketSession(570, 150), MarketSession(780, 180)),
        auctionMinutes = 30,
    ),
    US(
        label = "美股",
        scheduleText = "北京时间 21:30–次日 04:00（夏令时约提前 1 小时）",
        sessions = listOf(MarketSession(1_290, 390)),
    ),
    FX(
        label = "外汇",
        scheduleText = "周一 06:00 – 周六 06:00 连续交易（北京时间）",
        sessions = listOf(MarketSession(360, 1_440)),
    ),
    ;

    /** 该市场是否有收盘集合竞价。 */
    val hasClosingAuction: Boolean get() = closingAuctionMinutes > 0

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

        val today = beijingDayIndex(now)
        val todaySessions = all.filter { beijingDayIndex(it.start) == today }
        // 集合竞价：开盘前的一小段窗口只接受挂单、不撮合，价格停在昨收。
        val todayOpen = todaySessions.firstOrNull()?.start
        val auctionStart = todayOpen?.minus(auctionMinutes * MINUTE_MILLIS)
        val auction = current == null && todayOpen != null && auctionStart != null &&
            now >= auctionStart && now < todayOpen
        // 收盘集合竞价：最后一段交易时段的末尾几分钟只挂单、不连续撮合。
        val todayLastEnd = todaySessions.lastOrNull()?.end
        val closingStart = todayLastEnd?.minus(closingAuctionMinutes * MINUTE_MILLIS)
        val closingAuction = closingAuctionMinutes > 0 && current != null &&
            closingStart != null && now >= closingStart && now < todayLastEnd

        val latestDay = beijingDayIndex(latest.start)
        val daySessions = all.filter { beijingDayIndex(it.start) == latestDay }
        val dayStart = if (auction && todayOpen != null) {
            todayOpen
        } else {
            daySessions.first().start
        }
        val dayEnd = if (auction) todaySessions.last().end else daySessions.last().end

        // 昨收是上一个交易日的最后一次收盘（A 股一天有两段交易）。
        // 集合竞价还没产生今天的行情，昨收就是最近一个交易日的收盘。
        val prev = all.subList(0, latestIndex)
            .lastOrNull { beijingDayIndex(it.start) < latestDay }
        val prevCloseTime = if (auction) {
            latest.end
        } else {
            prev?.end ?: (latest.start - DAY_MILLIS)
        }
        val nextOpen = all.firstOrNull { it.start > now }?.start
            ?: (dayEnd + DAY_MILLIS)

        val lunch = current == null &&
            todaySessions.size > 1 &&
            todaySessions.any { now >= it.end } &&
            todaySessions.any { it.start > now }

        val phase = when {
            closingAuction -> MarketPhase.CLOSING_AUCTION
            current != null -> MarketPhase.OPEN
            auction -> MarketPhase.AUCTION
            lunch -> MarketPhase.LUNCH
            weekdayOf(today) >= 5 -> MarketPhase.WEEKEND
            isHoliday(today) -> MarketPhase.HOLIDAY
            else -> MarketPhase.CLOSED
        }
        val detail = when (phase) {
            MarketPhase.AUCTION -> "${formatClock(nextOpen)} 开盘"
            MarketPhase.CLOSING_AUCTION -> "${formatClock(dayEnd)} 收盘撮合"
            MarketPhase.OPEN -> "距收盘 ${formatCountdown(dayEnd - now)}"
            MarketPhase.HALTED -> "临时停牌"
            MarketPhase.LUNCH -> "${formatClock(nextOpen)} 恢复交易"
            MarketPhase.CLOSED, MarketPhase.WEEKEND, MarketPhase.HOLIDAY ->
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
            if (isHoliday(day)) continue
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
     * 当前或下一个交易日。
     *
     * 今天还有交易时段没结束（含午休）时返回今天，已收盘、周末或节假日
     * 则返回下一交易日。每日涨跌竞猜用它确定结算时间。
     */
    fun currentOrNextTradingDay(now: Long): TradingDay? {
        val all = sessionsAround(now, backDays = 2, forwardDays = 14)
        val grouped = all.groupBy { beijingDayIndex(it.start) }.toSortedMap()
        val today = beijingDayIndex(now)
        val todaySessions = grouped[today]
        val target = if (todaySessions != null && todaySessions.last().end > now) {
            today
        } else {
            grouped.keys.firstOrNull { it > today } ?: return null
        }
        val sessions = grouped[target].orEmpty()
        if (sessions.isEmpty()) return null
        val previousClose = grouped.keys.lastOrNull { it < target }
            ?.let { day -> grouped[day]?.last()?.end }
            ?: (sessions.first().start - DAY_MILLIS)
        return TradingDay(
            dayIndex = target,
            start = sessions.first().start,
            end = sessions.last().end,
            previousClose = previousClose,
        )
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

    /** 是否是该市场的休市节假日；外汇市场只在周末休市，不设节假日。 */
    private fun isHoliday(dayIndex: Long): Boolean = when (this) {
        CN -> dayIndex in CN_HOLIDAYS
        HK -> dayIndex in HK_HOLIDAYS
        US -> dayIndex in US_HOLIDAYS
        FX -> false
    }

    /** 该市场在 [dayIndex] 是否整天休市（周末或节假日）。 */
    fun closedOn(dayIndex: Long): Boolean =
        weekdayOf(dayIndex) >= 5 || isHoliday(dayIndex)

    private data class Session(val start: Long, val end: Long)
}

/**
 * 模拟盘使用的节假日表（2025–2027）。
 *
 * 只影响开闭市与限价委托的回放，不涉及真实交易所公告；跨年后可以按
 * 新的放假安排继续补充。日期按北京时间的自然日计算。
 */
private val CN_HOLIDAYS = holidayDays(
    // 2025
    "2025-01-01",
    "2025-01-28", "2025-01-29", "2025-01-30", "2025-01-31", "2025-02-03", "2025-02-04",
    "2025-04-04",
    "2025-05-01", "2025-05-02", "2025-05-05",
    "2025-06-02",
    "2025-10-01", "2025-10-02", "2025-10-03", "2025-10-06", "2025-10-07", "2025-10-08",
    // 2026
    "2026-01-01", "2026-01-02",
    "2026-02-16", "2026-02-17", "2026-02-18", "2026-02-19", "2026-02-20",
    "2026-04-06",
    "2026-05-01", "2026-05-04", "2026-05-05",
    "2026-06-19",
    "2026-09-25",
    "2026-10-01", "2026-10-02", "2026-10-05", "2026-10-06", "2026-10-07",
    // 2027
    "2027-01-01",
    "2027-02-05", "2027-02-08", "2027-02-09", "2027-02-10", "2027-02-11",
    "2027-04-05",
    "2027-05-03", "2027-05-04",
    "2027-06-09",
    "2027-09-15",
    "2027-10-01", "2027-10-04", "2027-10-05", "2027-10-06", "2027-10-07",
)

private val HK_HOLIDAYS = holidayDays(
    // 2025
    "2025-01-01",
    "2025-01-29", "2025-01-30", "2025-01-31",
    "2025-04-04", "2025-04-18", "2025-04-21",
    "2025-05-01", "2025-05-05",
    "2025-07-01",
    "2025-10-01", "2025-10-07", "2025-10-29",
    "2025-12-25", "2025-12-26",
    // 2026
    "2026-01-01",
    "2026-02-17", "2026-02-18", "2026-02-19",
    "2026-04-03", "2026-04-06", "2026-04-07",
    "2026-05-01", "2026-05-25",
    "2026-06-19",
    "2026-07-01",
    "2026-10-01", "2026-10-19", "2026-10-26",
    "2026-12-25",
    // 2027
    "2027-01-01",
    "2027-02-06", "2027-02-08",
    "2027-03-26", "2027-03-29",
    "2027-04-05",
    "2027-05-03", "2027-05-13",
    "2027-06-09",
    "2027-07-01",
    "2027-10-01", "2027-10-08", "2027-10-15",
    "2027-12-27",
)

private val US_HOLIDAYS = holidayDays(
    // 2025
    "2025-01-01", "2025-01-20", "2025-02-17", "2025-04-18",
    "2025-05-26", "2025-06-19", "2025-07-04", "2025-09-01",
    "2025-11-27", "2025-12-25",
    // 2026
    "2026-01-01", "2026-01-19", "2026-02-16", "2026-04-03",
    "2026-05-25", "2026-06-19", "2026-07-03", "2026-09-07",
    "2026-11-26", "2026-12-25",
    // 2027
    "2027-01-01", "2027-01-18", "2027-02-15", "2027-03-26",
    "2027-05-31", "2027-06-18", "2027-07-05", "2027-09-06",
    "2027-11-25", "2027-12-24",
)

/** 把 "yyyy-MM-dd" 日期换算成北京时间的天数序号集合。 */
private fun holidayDays(vararg dates: String): Set<Long> {
    val zone = TimeZone.getTimeZone("Asia/Shanghai")
    return dates.map { date ->
        val parts = date.split("-")
        val calendar = Calendar.getInstance(zone)
        calendar.clear()
        calendar.set(
            parts[0].toInt(),
            parts[1].toInt() - 1,
            parts[2].toInt(),
            0,
            0,
            0,
        )
        beijingDayIndex(calendar.timeInMillis)
    }.toSet()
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

    val isAuction: Boolean get() = phase == MarketPhase.AUCTION

    val isClosingAuction: Boolean get() = phase == MarketPhase.CLOSING_AUCTION

    val isHalted: Boolean get() = phase == MarketPhase.HALTED
}

/**
 * 一次盘中临时停牌。
 *
 * [startMinute] 是北京时间当天的分钟数，[durationMinutes] 是停牌时长；
 * 停牌期间不撮合、价格冻结在停牌前一刻，复牌后继续按原曲线走。
 */
internal data class TradingHalt(
    val dayIndex: Long,
    val startMinute: Int,
    val durationMinutes: Int,
    val reason: String,
)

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

/** 五档盘口中的一档：价格与可成交数量。 */
internal data class OrderBookLevel(
    val price: Double,
    val quantity: Int,
)

/** 某一时刻的五档买卖盘；买一 / 卖一在列表最前。 */
internal data class OrderBook(
    val bids: List<OrderBookLevel>,
    val asks: List<OrderBookLevel>,
) {
    val bestBid: Double get() = bids.firstOrNull()?.price ?: 0.0

    val bestAsk: Double get() = asks.firstOrNull()?.price ?: 0.0

    val mid: Double
        get() = if (bestBid > 0.0 && bestAsk > 0.0) {
            (bestBid + bestAsk) / 2.0
        } else {
            bestBid
        }

    val bidDepth: Int get() = bids.sumOf { it.quantity }

    val askDepth: Int get() = asks.sumOf { it.quantity }
}

/**
 * 市价单的盘口报价。
 *
 * [price] 是吃掉对手盘多档之后的成交量加权均价，[quantity] 是盘口
 * 实际能成交的数量；[referencePrice] 是下单时的最新价，用于展示滑点。
 */
internal data class MarketQuote(
    val price: Double,
    val quantity: Int,
    val referencePrice: Double,
) {
    val slippagePercent: Double
        get() = if (referencePrice > 0.0 && price > 0.0) {
            (price - referencePrice) / referencePrice * 100.0
        } else {
            0.0
        }
}

/**
 * 一笔逐笔成交。
 *
 * [isBuy] 为 true 表示主动买（外盘），false 表示主动卖（内盘）；
 * [mine] 用于在成交明细里标出用户自己的成交。
 */
internal data class TradeTick(
    val timeMillis: Long,
    val price: Double,
    val quantity: Int,
    val isBuy: Boolean,
    val mine: Boolean = false,
)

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
 *
 * [contractSize] 是每 1 个交易单位包含的标的数量：期权 1 张对应 100 份
 * 标的，外汇 1 手对应 10 单位货币；股票、基金等品种为 1。
 * [lotSize] 是买入的最小交易单位：A 股、B 股、场内基金与 REITs 为 100，
 * 可转债为 10；[minBuyQuantity] 是最低买入数量，科创板单独按 200 股起、
 * 之后 1 股递增。卖出不受整手限制，方便处理送转产生的零股。
 * [marginEligible] / [shortEligible] 表示能否融资买入、融券卖出。
 * 期权用 [optionStrike] / [optionIsCall] 描述行权价与方向，当月到期后
 * 自动结算；逆回购用 [annualRate] 表示模拟年化利率。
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
    val contractSize: Int = 1,
    /** 买入的最小交易单位（一手）。 */
    val lotSize: Int = when {
        category == AssetCategory.STOCK -> when (market) {
            "美股", "科创板" -> 1
            else -> 100
        }
        category == AssetCategory.FUND ||
            category == AssetCategory.METAL ||
            category == AssetCategory.REIT -> 100
        category == AssetCategory.BOND -> 10
        else -> 1
    },
    /** 最低买入数量；科创板 200 股起、之后 1 股递增。 */
    val minBuyQuantity: Int = if (market == "科创板") 200 else lotSize,
    val marginEligible: Boolean = false,
    val shortEligible: Boolean = false,
    val optionStrike: Double? = null,
    val optionIsCall: Boolean = true,
    val optionUnderlyingId: String? = null,
    /** 可转债的转股价格（每 100 元面值可转成的正股价格）；0 表示不可转股。 */
    val conversionPrice: Double = 0.0,
    /** 可转债对应的正股 id；null 表示没有转股条款。 */
    val underlyingId: String? = null,
    val annualRate: Double = 0.0,
    /** 逆回购期限（交易日数）；0 表示不是期限型品种。 */
    val repoTermDays: Int = 0,
    /** 是否派发现金分红；股票、基金与 REITs 默认有。 */
    val paysDividend: Boolean =
        category == AssetCategory.STOCK ||
            category == AssetCategory.FUND ||
            category == AssetCategory.REIT,
    /** 模拟年化股息率，用于推算每股分红。 */
    val dividendYield: Double = when (category) {
        AssetCategory.STOCK -> 0.022
        AssetCategory.FUND -> 0.018
        AssetCategory.REIT -> 0.045
        else -> 0.0
    },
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
        note = "一篮子大盘蓝筹，每手 100 份；T+1，可融资融券",
        dailyLimit = 0.10,
        tPlusOne = true,
        marginEligible = true,
        shortEligible = true,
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
        note = "场内配置海外科技股，每手 100 份；支持 T+0",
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
        note = "虚构的消费电子公司，每手 100 股；T+1，可融资融券",
        dailyLimit = 0.10,
        tPlusOne = true,
        marginEligible = true,
        shortEligible = true,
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
        note = "虚构的高端制造企业，每手 100 股；T+1，可融资融券",
        dailyLimit = 0.10,
        tPlusOne = true,
        marginEligible = true,
        shortEligible = true,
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
        note = "虚构的半导体题材，200 股起买、1 股递增，涨跌幅上限 20%；T+1，可融资融券",
        dailyLimit = 0.20,
        tPlusOne = true,
        marginEligible = true,
        shortEligible = true,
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
        note = "虚构的港股公司，每手 100 股，不设涨跌停，支持 T+0",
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
        note = "青山科技发行的可转债，10 张一手，可按 14.40 元/股转股；T+0",
        dailyLimit = 0.20,
        tPlusOne = false,
        conversionPrice = 14.40,
        underlyingId = "a_qingshan",
    ),
    CB_SEA(
        id = "cb_sea",
        displayName = "海风转债",
        ticker = "SIMCB2",
        market = "可转债",
        exchange = StockMarket.CN,
        category = AssetCategory.BOND,
        basePrice = 97.50,
        volatility = 0.045,
        riskLabel = "高",
        unit = "张",
        note = "长风制造发行的可转债，可按 13.20 元/股转股；含回售条款",
        dailyLimit = 0.20,
        tPlusOne = false,
        conversionPrice = 13.20,
        underlyingId = "a_changfeng",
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
        note = "3 倍杠杆，可做多或开空，每日无负债结算，合约到期按结算价现金交割",
        dailyLimit = 0.0,
        tPlusOne = false,
        leverage = 3,
        shortEligible = true,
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
        note = "跟踪金价，每手 100 份，通常作为避险配置；T+0",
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
        note = "偏收租型资产，每手 100 份，价格相对平稳；T+1",
        dailyLimit = 0.10,
        tPlusOne = true,
    ),
    B_SH_CLOUD(
        id = "b_sh_cloud",
        displayName = "云帆航运B",
        ticker = "SIMB01",
        market = "B股·沪市",
        exchange = StockMarket.CN,
        category = AssetCategory.STOCK,
        basePrice = 6.30,
        volatility = 0.028,
        riskLabel = "中",
        unit = "股",
        note = "美元计价的沪市 B 股，每手 100 股，按 1:7 折算成金币；T+1",
        dailyLimit = 0.10,
        tPlusOne = true,
    ),
    B_SZ_FOOD(
        id = "b_sz_food",
        displayName = "南岭食品B",
        ticker = "SIMB02",
        market = "B股·深市",
        exchange = StockMarket.CN,
        category = AssetCategory.STOCK,
        basePrice = 5.60,
        volatility = 0.026,
        riskLabel = "中",
        unit = "股",
        note = "港币计价的深市 B 股，每手 100 股，按 1:0.9 折算成金币；T+1",
        dailyLimit = 0.10,
        tPlusOne = true,
    ),
    FX_EURUSD(
        id = "fx_eurusd",
        displayName = "欧元/美元",
        ticker = "EURUSD",
        market = "外汇·即期",
        exchange = StockMarket.FX,
        category = AssetCategory.FOREX,
        basePrice = 7.60,
        volatility = 0.018,
        riskLabel = "极高",
        unit = "手",
        note = "10× 杠杆，1 手 = 10 单位；周一 06:00 至周六 06:00 连续交易，支持做空",
        dailyLimit = 0.0,
        tPlusOne = false,
        leverage = 10,
        contractSize = 10,
        shortEligible = true,
    ),
    FX_USDJPY(
        id = "fx_usdjpy",
        displayName = "美元/日元",
        ticker = "USDJPY",
        market = "外汇·即期",
        exchange = StockMarket.FX,
        category = AssetCategory.FOREX,
        basePrice = 4.90,
        volatility = 0.015,
        riskLabel = "极高",
        unit = "手",
        note = "10× 杠杆，1 手 = 10 单位；连续交易，支持做空",
        dailyLimit = 0.0,
        tPlusOne = false,
        leverage = 10,
        contractSize = 10,
        shortEligible = true,
    ),
    FX_GBPUSD(
        id = "fx_gbpusd",
        displayName = "英镑/美元",
        ticker = "GBPUSD",
        market = "外汇·即期",
        exchange = StockMarket.FX,
        category = AssetCategory.FOREX,
        basePrice = 9.10,
        volatility = 0.022,
        riskLabel = "极高",
        unit = "手",
        note = "10× 杠杆，1 手 = 10 单位；波动较大，支持做空",
        dailyLimit = 0.0,
        tPlusOne = false,
        leverage = 10,
        contractSize = 10,
        shortEligible = true,
    ),
    OPT_CALL_410(
        id = "opt_call_410",
        displayName = "300ETF购4.10",
        ticker = "SIMC410",
        market = "股票期权·认购",
        exchange = StockMarket.CN,
        category = AssetCategory.OPTION,
        basePrice = 0.10,
        volatility = 0.0,
        riskLabel = "极高",
        unit = "张",
        note = "以沪深300ETF 为标的的认购期权，1 张 = 100 份；当月第四个周三 15:00 到期",
        dailyLimit = 0.0,
        tPlusOne = false,
        contractSize = 100,
        optionStrike = 4.10,
        optionIsCall = true,
        optionUnderlyingId = "etf300",
    ),
    OPT_PUT_410(
        id = "opt_put_410",
        displayName = "300ETF沽4.10",
        ticker = "SIMP410",
        market = "股票期权·认沽",
        exchange = StockMarket.CN,
        category = AssetCategory.OPTION,
        basePrice = 0.10,
        volatility = 0.0,
        riskLabel = "极高",
        unit = "张",
        note = "以沪深300ETF 为标的的认沽期权，1 张 = 100 份；当月到期结算",
        dailyLimit = 0.0,
        tPlusOne = false,
        contractSize = 100,
        optionStrike = 4.10,
        optionIsCall = false,
        optionUnderlyingId = "etf300",
    ),
    OPT_CALL_430(
        id = "opt_call_430",
        displayName = "300ETF购4.30",
        ticker = "SIMC430",
        market = "股票期权·认购",
        exchange = StockMarket.CN,
        category = AssetCategory.OPTION,
        basePrice = 0.05,
        volatility = 0.0,
        riskLabel = "极高",
        unit = "张",
        note = "虚值认购期权，权利金低但到期归零概率高；1 张 = 100 份",
        dailyLimit = 0.0,
        tPlusOne = false,
        contractSize = 100,
        optionStrike = 4.30,
        optionIsCall = true,
        optionUnderlyingId = "etf300",
    ),
    OPT_PUT_390(
        id = "opt_put_390",
        displayName = "300ETF沽3.90",
        ticker = "SIMP390",
        market = "股票期权·认沽",
        exchange = StockMarket.CN,
        category = AssetCategory.OPTION,
        basePrice = 0.05,
        volatility = 0.0,
        riskLabel = "极高",
        unit = "张",
        note = "虚值认沽期权，用于对冲下跌；1 张 = 100 份",
        dailyLimit = 0.0,
        tPlusOne = false,
        contractSize = 100,
        optionStrike = 3.90,
        optionIsCall = false,
        optionUnderlyingId = "etf300",
    ),
    REPO_GC001(
        id = "repo_gc001",
        displayName = "国债逆回购 GC001",
        ticker = "SIMGC1",
        market = "国债逆回购",
        exchange = StockMarket.CN,
        category = AssetCategory.REPO,
        basePrice = 10.0,
        volatility = 0.0,
        riskLabel = "极低",
        unit = "份",
        note = "10 金币/份，1 天期，年化 1.8%，到期本金与利息自动到账（模拟）",
        dailyLimit = 0.0,
        tPlusOne = false,
        annualRate = 0.018,
        repoTermDays = 1,
    ),
    REPO_GC007(
        id = "repo_gc007",
        displayName = "国债逆回购 GC007",
        ticker = "SIMGC7",
        market = "国债逆回购",
        exchange = StockMarket.CN,
        category = AssetCategory.REPO,
        basePrice = 10.0,
        volatility = 0.0,
        riskLabel = "极低",
        unit = "份",
        note = "10 金币/份，7 天期，年化 2.4%，到期本金与利息自动到账（模拟）",
        dailyLimit = 0.0,
        tPlusOne = false,
        annualRate = 0.024,
        repoTermDays = 7,
    ),
    ;

    /** 保证金比例：1 倍杠杆是全额，10 倍杠杆只占用十分之一的资金。 */
    val marginRatio: Double get() = 1.0 / leverage

    /** 转债、期权保留三位小数，外汇保留四位，其余保留两位。 */
    val priceDecimals: Int
        get() = when (category) {
            AssetCategory.BOND, AssetCategory.OPTION -> 3
            AssetCategory.FOREX -> 4
            else -> 2
        }

    /** A 股股票卖出才收印花税，基金、转债、REITs 和境外股票都不收。 */
    val stampDutyApplicable: Boolean
        get() = exchange == StockMarket.CN && category == AssetCategory.STOCK

    /** 最小报价单位：转债、期权 0.001，外汇 0.0001，其余 0.01。 */
    val tickSize: Double
        get() = when (category) {
            AssetCategory.BOND, AssetCategory.OPTION -> 0.001
            AssetCategory.FOREX -> 0.0001
            else -> 0.01
        }

    /** 买卖价差包含几个最小报价单位；逆回购按固定价成交。 */
    val spreadTicks: Int
        get() = when (category) {
            AssetCategory.REPO -> 0
            AssetCategory.FOREX, AssetCategory.OPTION -> 2
            else -> 1
        }

    val isOption: Boolean get() = category == AssetCategory.OPTION

    val isRepo: Boolean get() = category == AssetCategory.REPO

    /** 期货每天收盘后按结算价进行无负债结算。 */
    val isFutures: Boolean get() = category == AssetCategory.FUTURES

    /** 是否为带转股条款的可转债。 */
    val isConvertible: Boolean
        get() = category == AssetCategory.BOND && conversionPrice > 0.0 &&
            underlyingId?.let(StockAsset::fromId) != null

    /** 可转债对应的正股。 */
    val conversionUnderlying: StockAsset?
        get() = if (isConvertible) underlyingId?.let(StockAsset::fromId) else null

    /** [bonds] 张转债按面值能转成的整数股数。 */
    fun conversionShares(bonds: Int): Int =
        if (!isConvertible || bonds <= 0) {
            0
        } else {
            // 加一点容差，避免 1800 / 14.4 这类整数倍被浮点误差算成 124.999…
            Math.floor(bonds * 100.0 / conversionPrice + 1e-9).toInt()
        }

    /** 转股时不足 1 股的零头，按 [stockPrice] 折成的现金（四舍五入到金币）。 */
    fun conversionRemainderCash(bonds: Int, stockPrice: Double): Int {
        if (!isConvertible || bonds <= 0) return 0
        val shares = conversionShares(bonds)
        val fraction = (bonds * 100.0 / conversionPrice - shares).coerceIn(0.0, 1.0)
        return (fraction * stockPrice).roundToInt().coerceAtLeast(0)
    }

    /** 转股价值：每张转债按正股现价换算的价值（元）。 */
    fun conversionValue(now: Long): Double? {
        val stock = conversionUnderlying ?: return null
        return 100.0 / conversionPrice * stock.priceAt(now)
    }

    /** 每张转债的转股溢价率；正值表示转债比转股价值贵。 */
    fun conversionPremium(now: Long): Double? {
        val value = conversionValue(now) ?: return null
        if (value <= 0.0) return null
        return (priceAt(now) / value - 1.0) * 100.0
    }

    /** 公告截止日收盘时点（北京时间 15:00）。 */
    fun cbDeadlineClose(dayIndex: Long): Long =
        dayIndex * DAY_MILLIS - BEIJING_OFFSET_MILLIS + 15 * 3_600_000L

    /** 从 [fromDay] 起第 [count] 个交易日（不含当天）。 */
    fun tradingDayAfter(fromDay: Long, count: Int): Long {
        var day = fromDay
        var remaining = count
        while (remaining > 0) {
            day += 1
            if (!exchange.closedOn(day)) remaining -= 1
        }
        return day
    }

    /**
     * 统计最近 [CB_WINDOW_TRADING_DAYS] 个已收盘交易日中，转股价值满足
     * [test] 的天数；不含今天，避免盘中价格反复触发公告。
     */
    fun cbWindowHits(today: Long, test: (Double) -> Boolean): Int {
        val stock = conversionUnderlying ?: return 0
        var day = today - 1
        var examined = 0
        var guard = 0
        var hits = 0
        while (examined < CB_WINDOW_TRADING_DAYS && guard < 120) {
            guard += 1
            if (!exchange.closedOn(day)) {
                examined += 1
                val value = 100.0 / conversionPrice * stock.priceAt(cbDeadlineClose(day))
                if (test(value)) hits += 1
            }
            day -= 1
        }
        return hits
    }

    /** 当前转债条款状态，用于详情页与新闻卡片。 */
    fun cbStatus(now: Long): CbStatus? {
        if (!isConvertible) return null
        val value = conversionValue(now) ?: return null
        val today = beijingDayIndex(now)
        val redeemHits = cbWindowHits(today) { it >= CB_REDEEM_LEVEL }
        val putHits = cbWindowHits(today) { it <= CB_PUT_LEVEL }
        return CbStatus(
            bondPrice = priceAt(now),
            conversionValue = value,
            premiumPercent = conversionPremium(now) ?: 0.0,
            redeemHits = redeemHits,
            putHits = putHits,
            redeemMet = redeemHits >= CB_TRIGGER_TRADING_DAYS,
            putMet = putHits >= CB_TRIGGER_TRADING_DAYS,
        )
    }

    /**
     * 逆回购的到期日：从 [openedDay] 起数 [repoTermDays] 个交易日。
     *
     * 周末与节假日不算交易日，例如周五买入 GC001 会在下周一到期。
     */
    fun repoMaturityDay(openedDay: Long): Long {
        if (!isRepo || repoTermDays <= 0) return openedDay
        // 旧存档没有建仓日；调用方会用计息日兜底，这里不推进日期。
        if (openedDay <= 0L) return 0L
        var day = openedDay
        var remaining = repoTermDays
        while (remaining > 0) {
            day += 1
            if (!exchange.closedOn(day)) remaining -= 1
        }
        return day
    }

    /** 期权是否已过当月到期时点。 */
    fun optionExpired(now: Long): Boolean =
        isOption && now >= optionExpiryAt(now)

    /**
     * 期货在 [dayIndex] 所属合约月份的最后交易日。
     *
     * 取当月最后一个交易日，周末与节假日按交易所休市表回退。
     */
    fun futuresExpiryDay(dayIndex: Long): Long {
        if (!isFutures) return dayIndex
        val year = beijingYearOf(dayIndex)
        val month = beijingMonthOf(dayIndex)
        val nextMonthFirst = if (month == 11) {
            beijingDayIndexAt(year + 1, 0, 1)
        } else {
            beijingDayIndexAt(year, month + 1, 1)
        }
        var day = nextMonthFirst - 1
        while (exchange.closedOn(day)) day -= 1
        return day
    }

    /** 期货在 [dayIndex] 所属合约的最后交易时点（最后交易日收盘）。 */
    fun futuresExpiryTime(dayIndex: Long): Long {
        if (!isFutures) return 0L
        return futuresSettlementTime(this, futuresExpiryDay(dayIndex))
    }

    /**
     * [now] 时正在交易的期货合约；到期后自动切到下一月合约。
     *
     * 价格曲线保持连续，换月只是更换合约代码与最后交易日，不重新定价。
     */
    fun futuresContractAt(now: Long): FuturesContract {
        var anchor = beijingDayIndex(now)
        var expiryDay = futuresExpiryDay(anchor)
        if (now >= futuresSettlementTime(this, expiryDay)) {
            anchor = if (beijingMonthOf(expiryDay) == 11) {
                beijingDayIndexAt(beijingYearOf(expiryDay) + 1, 0, 1)
            } else {
                beijingDayIndexAt(
                    beijingYearOf(expiryDay),
                    beijingMonthOf(expiryDay) + 1,
                    1,
                )
            }
            expiryDay = futuresExpiryDay(anchor)
        }
        val label = String.format(
            Locale.US,
            "%02d%02d",
            beijingYearOf(expiryDay) % 100,
            beijingMonthOf(expiryDay) + 1,
        )
        return FuturesContract(
            month = label,
            expiryDay = expiryDay,
            expiryAt = futuresSettlementTime(this, expiryDay),
        )
    }

    /** 融券保证金比例：无杠杆品种收 50%，杠杆品种沿用杠杆保证金比例。 */
    val shortMarginRatio: Double
        get() = if (leverage > 1) marginRatio else 0.5

    /** 融券 [quantity] 个单位需要冻结的保证金。 */
    fun shortMarginRequired(quantity: Int, price: Double): Int {
        if (quantity <= 0 || price <= 0.0) return 0
        return (price * contractSize * quantity * shortMarginRatio)
            .roundToInt()
            .coerceAtLeast(1)
    }

    /** 用 [coins] 最多能做空多少个单位，结果按整手取整。 */
    fun maxShortQuantity(coins: Int, price: Double): Int {
        if (coins <= 0 || price <= 0.0) return 0
        val unitMargin = (price * contractSize * shortMarginRatio).coerceAtLeast(0.0001)
        var quantity = normalizeBuyQuantity(
            floor(coins / unitMargin).toInt().coerceAtLeast(0),
        )
        val step = maxOf(lotSize, 1)
        while (quantity > 0 && shortMarginRequired(quantity, price) > coins) {
            quantity -= step
            if (quantity < minBuyQuantity) return 0
        }
        return quantity
    }

    fun priceText(price: Double): String =
        String.format(Locale.US, "%.${priceDecimals}f", price)

    /** 是否可能盘中临时停牌：A 股、B 股与沪深场内基金。 */
    val haltsTrading: Boolean
        get() = exchange == StockMarket.CN &&
            (category == AssetCategory.STOCK || category == AssetCategory.FUND)

    /**
     * 第 [dayIndex] 天的临时停牌安排；没有停牌时返回 null。
     *
     * 每个交易日按品种 id 的哈希确定性抽取：股票约 6%、基金约 2% 的概率
     * 在上午或下午停牌 30 分钟，理由从固定文案中按哈希挑选。停牌日期与
     * 时长对同一品种同一天恒定，重启应用也不会变化。
     */
    fun tradingHalt(dayIndex: Long): TradingHalt? {
        if (!haltsTrading || exchange.closedOn(dayIndex)) return null
        val seed = id.hashCode()
        val chance = if (category == AssetCategory.STOCK) 0.06 else 0.02
        val roll = (noise(seed + 5_711, dayIndex) + 1.0) / 2.0
        if (roll >= chance) return null
        val afternoon = (noise(seed + 6_113, dayIndex) + 1.0) / 2.0 >= 0.55
        val slot = (noise(seed + 7_007, dayIndex) + 1.0) / 2.0
        // 上午 10:00–11:00、下午 13:30–14:30 之间开始，停牌 30 分钟。
        val startMinute = if (afternoon) {
            810 + (slot * 60).toInt().coerceIn(0, 59)
        } else {
            600 + (slot * 60).toInt().coerceIn(0, 59)
        }
        val reasons = listOf(
            "筹划重大事项",
            "召开业绩说明会",
            "股价异常波动核查",
            "重要公告待披露",
            "媒体报道澄清",
        )
        val reason = reasons[Math.floorMod(seed + dayIndex.toInt(), reasons.size)]
        return TradingHalt(
            dayIndex = dayIndex,
            startMinute = startMinute,
            durationMinutes = 30,
            reason = reason,
        )
    }

    /** 停牌开始的北京时间毫秒时间戳。 */
    fun haltStartMillis(halt: TradingHalt): Long =
        halt.dayIndex * DAY_MILLIS - BEIJING_OFFSET_MILLIS +
            halt.startMinute * MINUTE_MILLIS

    /** 停牌结束（复牌）的北京时间毫秒时间戳。 */
    fun haltResumeMillis(halt: TradingHalt): Long =
        haltStartMillis(halt) + halt.durationMinutes * MINUTE_MILLIS

    /** [now] 是否正处在当天的停牌窗口内。 */
    fun activeHalt(now: Long): TradingHalt? {
        if (!haltsTrading) return null
        val halt = tradingHalt(beijingDayIndex(now)) ?: return null
        val start = haltStartMillis(halt)
        return halt.takeIf { now >= start && now < haltResumeMillis(halt) }
    }

    /** 当前市场状态；停牌期间阶段为 [MarketPhase.HALTED]。 */
    fun marketState(now: Long): MarketState {
        val state = exchange.statusAt(now)
        val halt = activeHalt(now) ?: return state
        return state.copy(
            phase = MarketPhase.HALTED,
            detail = "${formatClock(haltResumeMillis(halt))} 复牌",
            effectiveTime = haltStartMillis(halt),
        )
    }

    /**
     * 按时间计算模拟价格。
     *
     * 用三层不同周期的平滑噪声叠加成一条缓慢的随机曲线：
     * 同一个时间戳永远得到同一个价格，因此退出应用再回来行情是连续的，
     * 也不需要任何后台服务或网络请求。
     *
     * 休市时行情停在最近一次收盘价；临时停牌时冻结在停牌前一刻；
     * A 股、ETF 等品种还会被限制在昨收的涨跌停区间内，触板后价格保持不变。
     */
    fun priceAt(now: Long): Double = when (category) {
        AssetCategory.OPTION -> optionPriceAt(now)
        AssetCategory.REPO -> roundToTick(basePrice)
        else -> {
            val state = marketState(now)
            val base = rawPriceAt(state.prevCloseTime)
            clampedPrice(state.effectiveTime, base, state.prevCloseTime)
        }
    }

    /**
     * 生成当前时刻的五档买卖盘。
     *
     * 卖一从最新价上方开始、买一从下方开始，价差由 [spreadTicks] 决定；
     * 每档数量用固定种子的噪声生成，同一分钟内保持不变，越深的档位
     * 挂单越多。涨跌停之外的档位数量为 0，代表已经没有对手盘。
     *
     * 逆回购按固定价格成交，没有盘口，返回 null。
     */
    fun orderBook(now: Long): OrderBook? {
        if (isRepo) return null
        val state = marketState(now)
        val bookTime = state.effectiveTime
        val mid = priceAt(now)
        val tick = tickSize
        val half = spreadTicks / 2
        val bestBid = roundToTick(mid - half * tick)
        val bestAsk = roundToTick(bestBid + spreadTicks * tick)
        val prevClose = previousClosePrice(now)
        val lower = if (dailyLimit > 0.0) prevClose * (1.0 - dailyLimit) else 0.0
        val upper = if (dailyLimit > 0.0) prevClose * (1.0 + dailyLimit) else Double.MAX_VALUE
        val slot = bookTime / ORDER_BOOK_REFRESH_MILLIS
        val seed = id.hashCode()
        // 每档的基准挂单量；价格越低、杠杆越高，盘口单位数量越少。
        val baseLot = when {
            contractSize >= 100 -> 24
            contractSize > 1 -> 12
            leverage > 1 -> 36
            category == AssetCategory.BOND -> 160
            basePrice < 2.0 -> 3_600
            basePrice < 8.0 -> 1_800
            basePrice < 30.0 -> 800
            else -> 420
        }

        fun quantityAt(side: Int, level: Int, price: Double): Int {
            if (price < lower - tick / 2 || price > upper + tick / 2) return 0
            val random = (
                noise(seed + side * 31 + level * 17, slot + level * 11L) + 1.0
                ) / 2.0
            val depth = 1.0 + level * 0.45
            return (baseLot * depth * (0.55 + random * 0.9))
                .roundToInt()
                .coerceAtLeast(1)
        }

        val bids = List(5) { index ->
            val price = roundToTick(bestBid - index * tick)
            OrderBookLevel(price, quantityAt(side = 1, level = index, price = price))
        }
        val asks = List(5) { index ->
            val price = roundToTick(bestAsk + index * tick)
            OrderBookLevel(price, quantityAt(side = 2, level = index, price = price))
        }
        return OrderBook(bids = bids, asks = asks)
    }

    /**
     * 市价单报价：从买一 / 卖一开始逐档吃单，返回加权均价与可成交数量。
     *
     * 成交量受盘口深度限制；盘口某一侧被涨跌停清空时 [MarketQuote.quantity]
     * 为 0，界面会提示暂时没有对手盘。
     */
    fun marketQuote(quantity: Int, isBuy: Boolean, now: Long): MarketQuote {
        val reference = priceAt(now)
        if (quantity <= 0) return MarketQuote(reference, 0, reference)
        val book = orderBook(now) ?: return MarketQuote(reference, quantity, reference)
        val levels = if (isBuy) book.asks else book.bids
        var remaining = quantity
        var notional = 0.0
        var filled = 0
        levels.forEach { level ->
            if (remaining <= 0 || level.quantity <= 0) return@forEach
            val take = minOf(remaining, level.quantity)
            notional += level.price * take
            filled += take
            remaining -= take
        }
        if (filled <= 0) return MarketQuote(reference, 0, reference)
        return MarketQuote(
            price = roundToTick(notional / filled),
            quantity = filled,
            referencePrice = reference,
        )
    }

    /**
     * 最近 [count] 笔逐笔成交，按时间从新到旧排列。
     *
     * 每分钟生成一笔：价格取该分钟的现价，数量随品种与噪声变化，
     * 方向按相邻两分钟的价格比较（上涨算主动买），同一时刻结果恒定。
     * 休市时停在最近收盘前的最后几分钟；逆回购没有逐笔成交。
     */
    fun recentTicks(now: Long, count: Int = 12): List<TradeTick> {
        if (isRepo || count <= 0) return emptyList()
        val state = marketState(now)
        val end = state.effectiveTime
        val windowStart = end - (count - 1) * MINUTE_MILLIS
        // 集合竞价时 dayStart 指向还没开盘的今天，此时回看上一交易日的收盘前。
        val start = if (state.dayStart > 0L && state.dayStart <= end) {
            maxOf(state.dayStart, windowStart)
        } else {
            windowStart
        }
        if (end < start) return emptyList()
        val seed = id.hashCode()
        val baseLot = when {
            contractSize >= 100 -> 6
            contractSize > 1 -> 3
            leverage > 1 -> 9
            category == AssetCategory.BOND -> 40
            basePrice < 2.0 -> 900
            basePrice < 8.0 -> 450
            basePrice < 30.0 -> 200
            else -> 105
        }
        val ticks = ArrayList<TradeTick>(count)
        var time = end
        while (time >= start) {
            val price = priceAt(time)
            val previous = priceAt(time - MINUTE_MILLIS)
            val slot = time / MINUTE_MILLIS
            val random = (noise(seed + 401, slot) + 1.0) / 2.0
            val quantity = (baseLot * (0.4 + random * 1.2))
                .roundToInt()
                .coerceAtLeast(1)
            val isBuy = when {
                price > previous -> true
                price < previous -> false
                else -> noise(seed + 733, slot) >= 0.0
            }
            ticks += TradeTick(time, price, quantity, isBuy)
            time -= MINUTE_MILLIS
        }
        return ticks
    }

    /** 上一交易日收盘价（已按最小报价单位取整）。 */
    fun previousClosePrice(now: Long): Double = when (category) {
        AssetCategory.OPTION -> {
            val state = exchange.statusAt(now)
            optionPriceAtTime(state.prevCloseTime)
        }

        AssetCategory.REPO -> roundToTick(basePrice)
        else -> {
            // 除权日按送转因子折算昨收，涨跌幅与涨跌停基准才不会失真。
            val state = exchange.statusAt(now)
            val factor = splitFactorAt(beijingDayIndex(now)) /
                splitFactorAt(beijingDayIndex(state.prevCloseTime))
            roundToTick(rawPriceAt(state.prevCloseTime) / factor)
        }
    }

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
        val sample: (Long) -> Double = when (category) {
            AssetCategory.OPTION -> { time -> optionPriceAtTime(time) }
            AssetCategory.REPO -> { _ -> roundToTick(basePrice) }
            else -> { time -> clampedPrice(time, base, state.prevCloseTime) }
        }
        val end = maxOf(state.dayStart, minOf(now, state.dayEnd))
        val samples = ArrayList<Double>(26)
        val steps = 24
        for (index in 0..steps) {
            val time = state.dayStart + (end - state.dayStart) * index / steps
            samples += sample(time)
        }
        samples += sample(state.effectiveTime)
        return DayStats(
            open = sample(state.dayStart),
            prevClose = previousClosePrice(now),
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
            val sample: (Long) -> Double = when (category) {
                AssetCategory.OPTION -> { time -> optionPriceAtTime(time) }
                AssetCategory.REPO -> { _ -> roundToTick(basePrice) }
                else -> { time -> clampedPrice(time, base, day.previousClose) }
            }
            val sampleEnd = if (now < day.end) maxOf(day.start, now) else day.end
            val open = sample(day.start)
            var high = open
            var low = open
            val steps = 48
            for (index in 1..steps) {
                val time = day.start + (sampleEnd - day.start) * index / steps
                val price = sample(time)
                if (price > high) high = price
                if (price < low) low = price
            }
            DailyBar(
                dayIndex = day.dayIndex,
                open = open,
                high = high,
                low = low,
                close = sample(sampleEnd),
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
        return (price * contractSize * marginRatio * quantity).roundToInt()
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
        val margin = holding.avgPrice * contractSize * marginRatio * count
        val pnl = (price - holding.avgPrice) * contractSize * count * leverage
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

    /** 一手对应的买入数量；科创板最低 200 股。 */
    val oneLotQuantity: Int get() = maxOf(lotSize, minBuyQuantity)

    /**
     * 把数量向下取整到合法的买入数量；不足最低买入量时返回 0。
     *
     * 卖出可以零股，所以只有买入路径需要使用这个规则。
     */
    fun normalizeBuyQuantity(quantity: Int): Int {
        if (quantity <= 0 || quantity < minBuyQuantity) return 0
        return if (lotSize <= 1) quantity else quantity / lotSize * lotSize
    }

    /** 是否为合法的买入数量（整手或科创板 200 股以上）。 */
    fun isValidBuyQuantity(quantity: Int): Boolean =
        quantity > 0 && quantity == normalizeBuyQuantity(quantity)

    /** 用 [coins] 最多能买多少个单位，结果按整手取整。 */
    fun maxBuyQuantity(coins: Int, price: Double): Int {
        if (coins <= 0 || price <= 0.0) return 0
        var quantity = normalizeBuyQuantity(
            floor(coins / (price * contractSize * marginRatio)).toInt().coerceAtLeast(0),
        )
        val step = maxOf(lotSize, 1)
        while (quantity > 0 && buyCost(quantity, price) > coins) {
            quantity -= step
            if (quantity < minBuyQuantity) return 0
        }
        return quantity
    }

    /**
     * 当月期权的到期时点：当月第四个周三 15:00（北京时间）。
     *
     * 到期后到月底前，本模拟盘不再生成新合约；下个月 1 日自动切换到
     * 新一个月的第四个周三，持仓会在到期时按内在价值自动结算。
     */
    fun optionExpiryAt(time: Long): Long {
        val zone = TimeZone.getTimeZone("Asia/Shanghai")
        val calendar = Calendar.getInstance(zone)
        calendar.timeInMillis = time
        return fourthWednesday(
            year = calendar.get(Calendar.YEAR),
            month = calendar.get(Calendar.MONTH),
            zone = zone,
        )
    }

    /**
     * 每年的除权除息日（北京时间天数序号）。
     *
     * 模拟盘把除权日放在 5–7 月，由品种 id 的哈希决定具体日期：同一品种
     * 每年同一天除权，不同品种之间也会错开；落在周末则顺延到下周一。
     */
    fun exDividendDay(year: Int): Long {
        val seed = id.hashCode()
        val month = 4 + Math.floorMod(seed, 3)
        val day = 8 + Math.floorMod(seed / 31, 14)
        var index = beijingDayIndexAt(year, month, day)
        while (weekdayOf(index) >= 5) index++
        return index
    }

    /** 截至 [dayIndex] 最近一个已经到来的除权日；从未除权时返回 null。 */
    fun latestExDividendDay(dayIndex: Long): Long? {
        if (!paysDividend) return null
        val start = beijingDayIndexAt(DIVIDEND_START_YEAR, 0, 1)
        if (dayIndex < start) return null
        val thisYear = exDividendDay(beijingYearOf(dayIndex))
        if (thisYear <= dayIndex) return thisYear
        val lastYear = exDividendDay(beijingYearOf(dayIndex) - 1)
        return lastYear.takeIf { it in start..dayIndex }
    }

    /** 每个交易单位每年派发的现金分红，已按最小报价单位取整。 */
    val dividendPerShare: Double
        get() = if (!paysDividend || dividendYield <= 0.0) {
            0.0
        } else {
            roundToTick(basePrice * dividendYield)
        }

    /**
     * 每年随除权日进行的送转比例，例如 0.2 表示每 10 股送转 2 股。
     *
     * 只有股票会送转，由品种 id 稳定决定：约三分之一不送转、三分之一每 10
     * 股送 1 股、三分之一每 10 股送 2 股。送转会同时折算价格曲线与持仓成本。
     */
    val bonusRatioPerYear: Double
        get() = if (category != AssetCategory.STOCK || !paysDividend) {
            0.0
        } else {
            when (Math.floorMod(id.hashCode(), 3)) {
                0 -> 0.0
                1 -> 0.1
                else -> 0.2
            }
        }

    /** 截至 [dayIndex] 的累计送转因子；没有送转时恒为 1。 */
    fun splitFactorAt(dayIndex: Long): Double {
        if (bonusRatioPerYear <= 0.0) return 1.0
        val start = beijingDayIndexAt(DIVIDEND_START_YEAR, 0, 1)
        if (dayIndex < start) return 1.0
        var factor = 1.0
        for (year in DIVIDEND_START_YEAR..beijingYearOf(dayIndex)) {
            if (exDividendDay(year) <= dayIndex) factor *= 1.0 + bonusRatioPerYear
        }
        return factor
    }

    /** 第 [year] 年除权日之前已经完成的累计送转因子。 */
    fun splitFactorBeforeExDay(year: Int): Double {
        if (bonusRatioPerYear <= 0.0) return 1.0
        var factor = 1.0
        for (past in DIVIDEND_START_YEAR until year) {
            factor *= 1.0 + bonusRatioPerYear
        }
        return factor
    }

    /**
     * 第 [year] 年除权日每 1 个当前交易单位派发的现金。
     *
     * 送转会让单位数变多、单价变低，因此历年分红需要按除权前的累计送转
     * 因子折算成当前口径；没有送转时与原 [dividendPerShare] 相同。
     */
    fun dividendPerShareFor(year: Int): Double =
        dividendPerShare / splitFactorBeforeExDay(year)

    /**
     * 从 [DIVIDEND_START_YEAR] 起累计每单位分红。
     *
     * 价格曲线会直接扣掉这部分，除权日当天出现和真实市场一样的向下缺口；
     * 派现则通过 [StockState.settleDividends] 补回现金。
     */
    fun cumulativeDividend(time: Long): Double {
        if (!paysDividend) return 0.0
        val perShare = dividendPerShare
        if (perShare <= 0.0) return 0.0
        val today = beijingDayIndex(time)
        if (today < beijingDayIndexAt(DIVIDEND_START_YEAR, 0, 1)) return 0.0
        var count = 0
        for (year in DIVIDEND_START_YEAR..beijingYearOf(today)) {
            if (exDividendDay(year) <= today) count++
        }
        return perShare * count
    }

    /** 期权在 [time] 时刻的内在价值。 */
    fun optionIntrinsicAt(time: Long): Double {
        if (!isOption) return 0.0
        val underlying = optionUnderlyingId
            ?.let { StockAsset.fromId(it)?.priceAt(time) }
            ?: return 0.0
        val strike = optionStrike ?: return 0.0
        return if (optionIsCall) {
            (underlying - strike).coerceAtLeast(0.0)
        } else {
            (strike - underlying).coerceAtLeast(0.0)
        }
    }

    /** 期权现价：休市时停在最近收盘时计算出的权利金。 */
    private fun optionPriceAt(now: Long): Double {
        val effective = exchange.statusAt(now).effectiveTime
        return optionPriceAtTime(effective)
    }

    /**
     * 按 [time] 计算期权权利金：内在价值 + 时间价值。
     *
     * 时间价值随距到期日缩短而衰减，越虚值衰减越快；到期后只剩内在价值。
     * 全部由时间与标的价格确定性推导，不依赖波动率曲面等外部数据。
     */
    private fun optionPriceAtTime(time: Long): Double {
        val underlying = optionUnderlyingId
            ?.let { StockAsset.fromId(it)?.priceAt(time) }
            ?: basePrice
        val strike = optionStrike ?: basePrice
        val intrinsic = if (optionIsCall) {
            (underlying - strike).coerceAtLeast(0.0)
        } else {
            (strike - underlying).coerceAtLeast(0.0)
        }
        val expiry = optionExpiryAt(time)
        if (time >= expiry) return roundToTick(intrinsic)
        val days = (expiry - time).toDouble() / DAY_MILLIS
        val otm = if (optionIsCall) {
            (strike - underlying).coerceAtLeast(0.0)
        } else {
            (underlying - strike).coerceAtLeast(0.0)
        }
        val scale = (underlying * 0.06).coerceAtLeast(0.01)
        val moneyness = exp(-(otm / scale) * (otm / scale))
        val iv = 0.16 + abs(noise(id.hashCode() + 71, beijingDayIndex(time))) * 0.08
        val timeValue = underlying * iv *
            sqrt((days / 365.0).coerceAtLeast(0.0)) * 0.5 * moneyness
        return roundToTick((intrinsic + timeValue).coerceAtLeast(0.001))
    }

    private fun fourthWednesday(year: Int, month: Int, zone: TimeZone): Long {
        val calendar = Calendar.getInstance(zone)
        calendar.clear()
        calendar.set(year, month, 1, 15, 0, 0)
        val firstWeekday = calendar.get(Calendar.DAY_OF_WEEK)
        val offset = Math.floorMod(Calendar.WEDNESDAY - firstWeekday, 7)
        calendar.set(Calendar.DAY_OF_MONTH, 1 + offset + 21)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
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
        // 当日事件：在品种自身的波动率上叠加一段方向性偏移。
        val event = eventPriceImpact(time)
        // 除权除息：先扣掉历年累计分红，再按累计送转因子折算单价，
        // 除权日因此同时出现分红与送转造成的向下缺口。
        val beforeSplit = (basePrice * (1.0 + wave * volatility + event) -
            cumulativeDividend(time))
            .coerceAtLeast(basePrice * 0.15)
        return (beforeSplit / splitFactorAt(beijingDayIndex(time)))
            .coerceAtLeast(tickSize)
    }

    private fun clampedPrice(time: Long, base: Double, prevCloseTime: Long): Double {
        val raw = rawPriceAt(time)
        // 除权日把昨收按送转因子折算成除权参考价，再套涨跌停区间。
        val factor = splitFactorAt(beijingDayIndex(time)) /
            splitFactorAt(beijingDayIndex(prevCloseTime))
        val reference = base / factor
        val bounded = if (dailyLimit > 0.0) {
            raw.coerceIn(
                reference * (1.0 - dailyLimit),
                reference * (1.0 + dailyLimit),
            )
        } else {
            raw
        }
        return roundToTick(bounded)
    }

    private fun roundToTick(value: Double): Double =
        (value / tickSize).roundToInt() * tickSize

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
    /** 期权的到期时点；其他品种为 0。 */
    val expiry: Long = 0L,
    /** 首次建仓的北京时间交易日，用于判断除权日前是否已经持有。 */
    val openedDay: Long = Long.MIN_VALUE,
    /** 已经处理过的最近除权日；0 表示还没处理过。 */
    val dividendDay: Long = 0L,
    /** 期货最近一次每日结算的北京时间交易日；0 表示还没结算过。 */
    val settleDay: Long = 0L,
    /** 期货最近一次每日结算价；0 表示还没结算过。 */
    val settlePrice: Double = 0.0,
    /** 当前期货合约的最后交易日；0 表示非期货或旧存档。 */
    val contractExpiry: Long = 0L,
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
        val margin = avgPrice * asset.contractSize * quantity / asset.leverage
        val pnl = (price - avgPrice) * asset.contractSize * quantity * asset.leverage
        return (margin + pnl).roundToInt().coerceAtLeast(0)
    }

    /** 浮动盈亏，最多亏掉投入的保证金。 */
    fun unrealizedPnl(asset: StockAsset, price: Double): Int {
        val pnl = ((price - avgPrice) * asset.contractSize * quantity * asset.leverage)
            .roundToInt()
        val margin = (avgPrice * asset.contractSize * quantity / asset.leverage)
            .roundToInt()
        return pnl.coerceAtLeast(-margin)
    }

    /** 占用过的本金（期货、外汇为保证金）。 */
    fun costBasis(asset: StockAsset): Int =
        (avgPrice * asset.contractSize * quantity / asset.leverage).roundToInt()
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
    /** 非普通买卖的补充说明，例如「融资买入」「期权到期」。 */
    val note: String = "",
    /** 卖出时相对持仓均价的已实现盈亏；公司行为与旧存档为 null。 */
    val realizedPnl: Int? = null,
    /** 卖出时已经持有的自然日数；公司行为与旧存档为 null。 */
    val holdingDays: Int? = null,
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
    /** 上一次部分成交的时点；用于避免同一份盘口快照被重复吃单。 */
    val lastFillAt: Long = 0L,
    /** 条件单的触发价；0 表示普通限价委托。 */
    val triggerPrice: Double = 0.0,
    /** 触发方向：true 表示涨到触发价及以上，false 表示跌到及以下。 */
    val triggerAbove: Boolean = false,
    /** 条件单触发的时间；0 表示尚未触发。 */
    val triggeredAt: Long = 0L,
    /** 追踪止损的回撤比例（百分数，例如 5.0 表示从最高价回落 5%）；0 表示未启用。 */
    val trailingPercent: Double = 0.0,
    /** 追踪止损记录的最高价。 */
    val extremePrice: Double = 0.0,
    /** 上一次更新最高价的时间，用于限频写存档。 */
    val lastTrailAt: Long = 0L,
) {
    /** 是否为止损 / 止盈一类的条件单。 */
    val isConditional: Boolean get() = triggerPrice > 0.0

    /** 是否为移动止损委托。 */
    val isTrailing: Boolean get() = trailingPercent > 0.0
}

/** 一笔到价提醒；触发后自动从列表移除。 */
internal data class PriceAlert(
    val id: Long,
    val assetId: String,
    val targetPrice: Double,
    /** true 表示涨到目标价提醒，false 表示跌到目标价提醒。 */
    val above: Boolean,
    val placedAt: Long,
)

/** 到价提醒的检查结果：[triggered] 为本轮命中的提醒。 */
internal data class AlertCheck(
    val state: StockState,
    val triggered: List<PriceAlert> = emptyList(),
)

/** 一笔挂单成交的摘要，用于界面提示。 */
internal data class OrderFill(
    val assetId: String,
    val isBuy: Boolean,
    val quantity: Int,
    val price: Double,
    val timeMillis: Long,
    /** 成交后仍未成交的数量；0 表示整笔成交。 */
    val remaining: Int = 0,
)

/** 一笔条件单触发后按市价成交的摘要。 */
internal data class OrderTrigger(
    val assetId: String,
    val isBuy: Boolean,
    val quantity: Int,
    val triggerPrice: Double,
    /** 触发后实际成交的盘口价；跳空时可能与触发价不同。 */
    val fillPrice: Double,
    val triggerAbove: Boolean,
    val timeMillis: Long,
    /** 由追踪止损触发，而不是普通条件单。 */
    val isTrailing: Boolean = false,
)

/** 撮合结果：[state] 已移除成交/过期委托，[cashDelta] 是应退回或到账的金币。 */
internal data class OrderSettlement(
    val state: StockState,
    val cashDelta: Int,
    val fills: List<OrderFill>,
    val expired: List<StockOrder>,
    val triggers: List<OrderTrigger> = emptyList(),
) {
    val changed: Boolean
        get() = fills.isNotEmpty() || expired.isNotEmpty() || triggers.isNotEmpty()
}

/** 强制卖出取买一；没有盘口时退回现价。 */
private fun StockAsset.forceSellPrice(now: Long): Double =
    orderBook(now)?.bids?.firstOrNull { it.quantity > 0 }?.price ?: priceAt(now)

/** 强制买券取卖一；没有盘口时退回现价。 */
private fun StockAsset.forceCoverPrice(now: Long): Double =
    orderBook(now)?.asks?.firstOrNull { it.quantity > 0 }?.price ?: priceAt(now)

/** 盘口快照的时间槽；同一槽内各档挂单量不变。 */
private fun StockAsset.bookSlot(time: Long): Long =
    marketState(time).effectiveTime / ORDER_BOOK_REFRESH_MILLIS

/**
 * 限价单在当前盘口能成交的数量与加权均价。
 *
 * 买入只看价格不高于委托价的卖盘档位，卖出对称地看买盘；能成交多少
 * 取决于这些档位的挂单量，因此大单会分批成交，剩下的继续排队。没有
 * 盘口的品种按现价判断是否达到委托价，一次成交全部数量。
 */
private fun StockAsset.limitQuote(
    isBuy: Boolean,
    limitPrice: Double,
    quantity: Int,
    time: Long,
): MarketQuote? {
    if (quantity <= 0) return null
    val reference = priceAt(time)
    val book = orderBook(time)
    if (book == null) {
        val reachable = if (isBuy) {
            reference <= limitPrice + 1e-9
        } else {
            reference >= limitPrice - 1e-9
        }
        return if (reachable) MarketQuote(reference, quantity, reference) else null
    }
    val levels = (if (isBuy) book.asks else book.bids).filter { level ->
        level.quantity > 0 && if (isBuy) {
            level.price <= limitPrice + 1e-9
        } else {
            level.price >= limitPrice - 1e-9
        }
    }
    var remaining = quantity
    var notional = 0.0
    var filled = 0
    levels.forEach { level ->
        if (remaining <= 0) return@forEach
        val take = minOf(remaining, level.quantity)
        notional += level.price * take
        filled += take
        remaining -= take
    }
    if (filled <= 0) return null
    val average = (notional / filled / tickSize).roundToInt() * tickSize
    return MarketQuote(average, filled, reference)
}

/**
 * 条件单从挂出到 [now] 之间第一次满足触发条件的时点。
 *
 * 已触发过的委托直接返回原触发时间；未触发时按分钟回放（与限价单的
 * 补算一致），集合竞价阶段不触发，停牌期间跳过。
 */
private fun StockOrder.conditionTriggerTime(
    asset: StockAsset,
    now: Long,
    backfill: Boolean,
): Long? {
    if (triggeredAt > 0L) return triggeredAt
    if (!isConditional) return null
    val end = minOf(now, validUntil)
    if (end < placedAt) return null
    if (!backfill) {
        // 条件单触发后是市价委托，集合竞价与收盘集合竞价都不接受。
        if (!asset.marketState(now).isOpen) return null
        return now.takeIf { asset.conditionHit(it, triggerPrice, triggerAbove) }
    }
    var time = placedAt + MINUTE_MILLIS
    while (time <= end) {
        val market = asset.marketState(time)
        if (market.isOpen) {
            if (asset.conditionHit(time, triggerPrice, triggerAbove)) return time
            time += MINUTE_MILLIS
        } else if (market.isHalted) {
            // 停牌期间不触发，复牌后按当时的行情重新判断。
            time += MINUTE_MILLIS
        } else {
            // 跳过集合竞价、午休、收盘和节假日，避免逐分钟空转。
            time = maxOf(market.nextOpen, time + MINUTE_MILLIS)
        }
    }
    return null
}

/** 追踪止损的检查结果：[triggerTime] 为 null 表示还没触发，[extreme] 为止损跟踪的最高价。 */
private data class TrailCheck(
    val triggerTime: Long?,
    val extreme: Double,
)

/**
 * 从挂出到 [now] 之间追踪最高价，判断是否从高点回落超过设定比例。
 *
 * 与条件单一样，实时检查只看开市状态；补算时按分钟回放，跳过午休、
 * 停牌与集合竞价，避免离开应用期间错过止损。
 */
private fun StockOrder.trailingCheck(
    asset: StockAsset,
    now: Long,
    backfill: Boolean,
): TrailCheck {
    if (triggeredAt > 0L) return TrailCheck(triggeredAt, extremePrice)
    if (!isTrailing) return TrailCheck(null, extremePrice)
    val keep = 1.0 - trailingPercent / 100.0
    var extreme = maxOf(extremePrice, asset.priceAt(placedAt))
    val end = minOf(now, validUntil)
    if (end < placedAt) return TrailCheck(null, extreme)
    if (!backfill) {
        if (!asset.marketState(now).isOpen) return TrailCheck(null, extreme)
        val price = asset.priceAt(now)
        extreme = maxOf(extreme, price)
        val hit = extreme > 0.0 && price <= extreme * keep + 1e-9
        return TrailCheck(if (hit) now else null, extreme)
    }
    var time = placedAt + MINUTE_MILLIS
    while (time <= end) {
        val market = asset.marketState(time)
        if (market.isOpen) {
            val price = asset.priceAt(time)
            extreme = maxOf(extreme, price)
            if (price <= extreme * keep + 1e-9) return TrailCheck(time, extreme)
            time += MINUTE_MILLIS
        } else if (market.isHalted) {
            time += MINUTE_MILLIS
        } else {
            time = maxOf(market.nextOpen, time + MINUTE_MILLIS)
        }
    }
    return TrailCheck(null, extreme)
}

/** 触发时刻的最后一笔价格是否满足条件。 */
private fun StockAsset.conditionHit(
    time: Long,
    triggerPrice: Double,
    triggerAbove: Boolean,
): Boolean {
    val price = priceAt(time)
    return if (triggerAbove) {
        price >= triggerPrice - 1e-9
    } else {
        price <= triggerPrice + 1e-9
    }
}

/** 条件单触发后按对手价一次性成交（市价）。 */
private fun StockOrder.conditionFill(
    asset: StockAsset,
    matchTime: Long,
): MarketQuote? {
    if (asset.marketState(matchTime).isHalted) return null
    val price = if (isBuy) {
        asset.forceCoverPrice(matchTime)
    } else {
        asset.forceSellPrice(matchTime)
    }
    if (price <= 0.0) return null
    return MarketQuote(price, quantity, price)
}

private fun StockOrder.findFill(
    asset: StockAsset,
    now: Long,
    backfill: Boolean,
): OrderFill? {
    val lastSlot = if (lastFillAt > 0L) asset.bookSlot(lastFillAt) else Long.MIN_VALUE
    if (!backfill) {
        val market = asset.marketState(now)
        // 连续竞价按当前时刻撮合；收盘集合竞价统一按收盘价撮合。
        val matchTime = when {
            market.isOpen -> now
            market.isClosingAuction -> market.dayEnd
            else -> return null
        }
        // 同一份盘口快照已经成交过，等下一份快照再继续吃单。
        if (lastFillAt > 0L && asset.bookSlot(matchTime) <= lastSlot) return null
        val quote = asset.limitQuote(isBuy, limitPrice, quantity, matchTime) ?: return null
        return OrderFill(assetId, isBuy, quote.quantity, quote.price, matchTime)
    }
    val end = minOf(now, validUntil)
    var time = maxOf(placedAt, lastFillAt) + MINUTE_MILLIS
    while (time <= end) {
        val market = asset.marketState(time)
        val matchTime = when {
            market.isOpen -> time
            // 收盘集合竞价期间每分钟都映射到收盘价，同一份快照只撮合一次。
            market.isClosingAuction -> market.dayEnd
            time == market.dayEnd && asset.exchange.hasClosingAuction &&
                !market.isHalted -> time
            else -> null
        }
        if (matchTime != null) {
            if (lastFillAt > 0L && asset.bookSlot(matchTime) <= lastSlot) {
                time += MINUTE_MILLIS
                continue
            }
            val quote = asset.limitQuote(isBuy, limitPrice, quantity, matchTime)
            if (quote != null) {
                return OrderFill(assetId, isBuy, quote.quantity, quote.price, matchTime)
            }
            time += MINUTE_MILLIS
        } else if (market.isHalted) {
            // 停牌期间不撮合，但当天复牌后仍可能成交，只按分钟往后挪。
            time += MINUTE_MILLIS
        } else {
            // 跳过午休、收盘和节假日，避免逐分钟空转。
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

/** 可转债公告类型：达到强赎线后的提前赎回，或达到回售线后的持有人回售。 */
internal enum class CbEventKind(val label: String) {
    REDEEM("提前赎回"),
    PUT("回售"),
}

/**
 * 一条待处理的可转债公告。
 *
 * [announcedDay] 是公告的北京时间交易日，[deadlineDay] 是最后可操作/兑付的
 * 交易日；强赎到期后按 [price] 自动赎回，回售则需要持有人在 [deadlineDay]
 * 收盘前手动申报。
 */
internal data class CbEvent(
    val assetId: String,
    val kind: CbEventKind,
    val announcedDay: Long,
    val deadlineDay: Long,
    /** 每张转债的兑付价（元）。 */
    val price: Double,
)

/** 转债条款的实时状态，用于详情页展示。 */
internal data class CbStatus(
    val bondPrice: Double,
    val conversionValue: Double,
    val premiumPercent: Double,
    val redeemHits: Int,
    val putHits: Int,
    val redeemMet: Boolean,
    val putMet: Boolean,
)

/** 新发布的转债公告摘要，用于提示与新闻卡片。 */
internal data class CbNotice(
    val assetId: String,
    val kind: CbEventKind,
    val deadlineDay: Long,
    val price: Double,
)

/** 一笔到期自动强赎的记录。 */
internal data class CbRedemption(
    val assetId: String,
    val quantity: Int,
    val price: Double,
    val proceeds: Int,
    val day: Long,
)

/** 转债公告结算结果；[changed] 为 true 时需要写回存档。 */
internal data class CbSettlement(
    val state: StockState,
    val cashDelta: Int = 0,
    val notices: List<CbNotice> = emptyList(),
    val redemptions: List<CbRedemption> = emptyList(),
    val changed: Boolean = false,
)

/** 一次转股的结果：[bonds] 张转债换得 [shares] 股正股，[cash] 为零股折现。 */
internal data class BondConversion(
    val state: StockState? = null,
    val bonds: Int = 0,
    val shares: Int = 0,
    val cash: Int = 0,
) {
    val executed: Boolean get() = state != null && bonds > 0 && shares > 0
}

/** 一次回售申报的结果。 */
internal data class CbPutResult(
    val state: StockState? = null,
    val quantity: Int = 0,
    val price: Double = 0.0,
    val proceeds: Int = 0,
) {
    val executed: Boolean get() = state != null && quantity > 0
}

/** 市场快讯的情绪色彩，只影响显示颜色，不改变行情。 */
internal enum class NewsTone { POSITIVE, NEGATIVE, NEUTRAL }

/**
 * 一条市场快讯；由当前时间与账户状态确定性生成。
 *
 * 「今日事件」条目描述的是行情本身，会实际影响对应品种的价格；
 * 其余条目只作说明，不改变价格。
 */
internal data class MarketNews(
    val id: String,
    val title: String,
    val body: String,
    val tone: NewsTone = NewsTone.NEUTRAL,
)

/** 融资利息的结算结果；[days] 为本次补算的天数。 */
internal data class MarginInterestSettlement(
    val state: StockState,
    val interest: Int,
    val days: Int,
) {
    val changed: Boolean get() = days > 0
}

/** 一笔到期自动赎回的国债逆回购。 */
internal data class RepoRedemption(
    val assetId: String,
    val quantity: Int,
    /** 回到可用资金的本金。 */
    val principal: Int,
)

/** 国债逆回购的计息结果；[interest] 为本次结入金币的整数部分。 */
internal data class RepoSettlement(
    val state: StockState,
    val interest: Int,
    val days: Int,
    /** 到期赎回返还的本金合计。 */
    val principal: Int = 0,
    val redemptions: List<RepoRedemption> = emptyList(),
    /** 无持仓时重置计息基准，也需要写回存档。 */
    val reset: Boolean = false,
) {
    val changed: Boolean get() = days > 0 || interest > 0 ||
        redemptions.isNotEmpty() || reset

    val cashDelta: Int get() = interest + principal
}

/** 融券借券费用的计息结果。 */
internal data class ShortInterestSettlement(
    val state: StockState,
    val interest: Int,
    val days: Int,
) {
    val changed: Boolean get() = days > 0 || interest > 0
}

/** 一次强制平仓的结果；[sold] 与 [covered] 是给界面的成交摘要。 */
internal data class ForceLiquidation(
    val state: StockState,
    val cashDelta: Int = 0,
    val sold: List<String> = emptyList(),
    val covered: List<String> = emptyList(),
    val ratio: Double = 0.0,
) {
    val happened: Boolean get() = sold.isNotEmpty() || covered.isNotEmpty()
}

/** 一笔融券负债：卖出价、数量与冻结的保证金。 */
internal data class ShortPosition(
    val assetId: String,
    val quantity: Int,
    val avgPrice: Double,
    val marginCoins: Int,
    val openedAt: Long,
    /** 已经处理过的最近除权日；0 表示还没处理过。 */
    val dividendDay: Long = 0L,
    /** 累计未结的融券借券费用。 */
    val feeCoins: Int = 0,
    /** 上一次计提融券费用的北京时间交易日；0 表示尚未开始计息。 */
    val feeDay: Long = 0L,
    /** 期货空单上一次每日结算的交易日；0 表示尚未结算。 */
    val settleDay: Long = 0L,
    /** 期货空单上一次每日结算的结算价。 */
    val settlePrice: Double = 0.0,
    /** 当前期货空单合约的最后交易日；0 表示非期货或旧存档。 */
    val contractExpiry: Long = 0L,
) {
    /** 按现价计算的浮动盈亏，最多亏掉已冻结的保证金。 */
    fun pnl(asset: StockAsset, price: Double): Int {
        val raw = ((avgPrice - price) * asset.contractSize * quantity * asset.leverage)
            .roundToInt()
        return raw.coerceAtLeast(-marginCoins)
    }

    /** 按比例分摊后的融券费用。 */
    fun feeFor(quantity: Int): Int {
        if (quantity <= 0) return 0
        if (quantity >= this.quantity) return feeCoins
        return (feeCoins.toLong() * quantity / this.quantity)
            .toInt()
            .coerceIn(0, feeCoins)
    }

    /** 按比例分摊后的保证金。 */
    fun marginFor(quantity: Int): Int {
        if (quantity >= this.quantity) return marginCoins
        return (marginCoins.toDouble() * quantity / this.quantity).roundToInt()
    }
}

/** 一张到期期权按内在价值结算的摘要。 */
internal data class OptionExpiry(
    val assetId: String,
    val quantity: Int,
    val intrinsic: Double,
    val proceeds: Int,
)

/**
 * 一笔分红送转：每单位派息、送转股数与到账金币。
 *
 * [coins] 是扣除红利税后的净到账，[tax] 是被代扣的红利税，
 * [bonusShares] 是送转增加的交易单位数（没有送转时为 0）。
 */
internal data class DividendPayment(
    val assetId: String,
    val quantity: Int,
    val perShare: Double,
    val coins: Int,
    val exDay: Long,
    val tax: Int = 0,
    val bonusShares: Int = 0,
)

/**
 * 一笔融券在除权日的调整：应付现金分红与送转后的券数变化。
 *
 * 融券卖出后，标的送转会让负债券数同步增加、成本价摊薄；现金分红则由
 * 融券方补偿给券方，从可用资金中扣除。
 */
internal data class ShortDividendAdjustment(
    val assetId: String,
    val quantity: Int,
    val owedCoins: Int,
    val bonusShares: Int,
    val exDay: Long,
)

/** 分红结算结果；[cashDelta] 为本次到账金币（融券应付分红为负）。 */
internal data class DividendSettlement(
    val state: StockState,
    val cashDelta: Int,
    val payments: List<DividendPayment>,
    val shortAdjustments: List<ShortDividendAdjustment> = emptyList(),
) {
    val changed: Boolean
        get() = payments.isNotEmpty() || shortAdjustments.isNotEmpty()
}

/** 期权到期结算结果。 */
internal data class OptionSettlement(
    val state: StockState,
    val cashDelta: Int,
    val expired: List<OptionExpiry>,
) {
    val changed: Boolean get() = expired.isNotEmpty()
}

/** 当前挂着的期货合约：月份代码、最后交易日与交割时点。 */
internal data class FuturesContract(
    /** 合约月份代码，例如 2401 表示 2024 年 1 月。 */
    val month: String,
    val expiryDay: Long,
    val expiryAt: Long,
)

/** 一笔期货持仓的每日无负债结算摘要。 */
internal data class FuturesSettlementLine(
    val assetId: String,
    val quantity: Int,
    /** 最近一个结算日的结算价。 */
    val settlementPrice: Double,
    /** 补算区间内的累计盯市盈亏，不含保证金占用变化。 */
    val pnl: Int,
    /** 累计结算现金变动，含盈亏与保证金占用增减。 */
    val cashDelta: Int,
    /** 本次补算覆盖的结算日数量。 */
    val days: Int,
    /** 可用资金不足以补足亏损，已按结算价强平或到期交割。 */
    val closed: Boolean,
    /** 这是期货空单的结算。 */
    val isShort: Boolean = false,
    /** 因合约到期而按结算价现金交割。 */
    val expired: Boolean = false,
)

/** 期货每日无负债结算结果。 */
internal data class FuturesSettlement(
    val state: StockState,
    val cashDelta: Int,
    val lines: List<FuturesSettlementLine> = emptyList(),
) {
    val changed: Boolean get() = lines.isNotEmpty()
}

/** 收盘后记录的一条每日权益快照，用于绩效报告与回撤计算。 */
internal data class EquityPoint(
    /** 北京时间交易日序号。 */
    val day: Long,
    /** 当日总资产（可用资金 + 冻结 + 持仓市值 + 融券权益 - 融资负债）。 */
    val total: Int,
)

/** 清空重开的结果：了结仓位与负债后的现金变化与摘要。 */
internal data class AccountReset(
    val state: StockState,
    /** 重开后可用资金的变化量；正数表示有资金退回农场。 */
    val cashDelta: Int,
    val holdingsClosed: Int = 0,
    val shortsClosed: Int = 0,
    val ordersCancelled: Int = 0,
    val frozenReturned: Int = 0,
    val debtCleared: Int = 0,
    /** 资产不足以偿还、随重开一并清零的融资负债。 */
    val debtWrittenOff: Int = 0,
    /** 按现价了结持仓与融券所得的合计金额。 */
    val proceeds: Int = 0,
)

/**
 * 模拟账户的全部持久化状态。
 *
 * 现金不在这里：可用资金直接就是农场金币，买卖时由界面同步修改农场存档，
 * 这样“钱来自农场”是字面意义上的同一笔钱。
 */
/**
 * 一笔「模拟综合指数涨跌」竞猜。
 *
 * [closeTime] 是结算交易日的收盘时刻，下注时立即扣除 [stake]，结算时
 * 猜中返还两倍、平局退还本金、猜错本金不退。
 */
internal data class IndexBet(
    val dayIndex: Long,
    val closeTime: Long,
    val directionUp: Boolean,
    val stake: Int,
)

/** 一笔已经结算的竞猜，界面用来展示最近一次结果。 */
internal data class IndexBetResult(
    val dayIndex: Long,
    val directionUp: Boolean,
    val stake: Int,
    val changePercent: Double,
    val won: Boolean,
    val flat: Boolean,
    val payout: Int,
)

/** 竞猜结算结果：[result] 为 null 表示还没有到结算时间。 */
internal data class BetSettlement(
    val state: StockState,
    val result: IndexBetResult?,
    val cashDelta: Int,
)

/**
 * 一只模拟新股。
 *
 * 新股按北京时间交易日确定性地生成，不联网、不对应任何真实公司；申购
 * 需要冻结金币，上市首日按模拟开盘价自动卖出，因此不需要新增可交易品种。
 */
internal data class IpoOffer(
    val code: String,
    val name: String,
    val dayIndex: Long,
    val issuePrice: Double,
    val lotSize: Int = 100,
) {
    /** 下一个 A 股交易日。 */
    val listingDay: Long
        get() {
            var day = dayIndex
            do {
                day += 1
            } while (StockMarket.CN.closedOn(day))
            return day
        }

    /** 上市日 09:30 的开盘时刻。 */
    val listingTime: Long
        get() = listingDay * DAY_MILLIS - BEIJING_OFFSET_MILLIS + 9 * 3_600_000L +
            30 * MINUTE_MILLIS

    /** 每手申购金额。 */
    val lotCost: Int
        get() = (issuePrice * lotSize).roundToInt()
}

/** 一笔已提交的新股申购。 */
internal data class IpoSubscription(
    val code: String,
    val name: String,
    val issuePrice: Double,
    val lotSize: Int,
    val lots: Int,
    val cost: Int,
    val dayIndex: Long,
    val listingDay: Long,
    val listingTime: Long,
)

/** 新股上市后的申购结果。 */
internal data class IpoResult(
    val code: String,
    val name: String,
    val issuePrice: Double,
    val lotSize: Int,
    val lots: Int,
    /** 实际中签的手数。 */
    val allocated: Int,
    /** 申购冻结的总金额。 */
    val cost: Int,
    val salePrice: Double,
    val proceeds: Int,
    val dayIndex: Long,
    val listingDay: Long,
    val listingTime: Long,
) {
    /** 中签部分的净盈亏（含未中签部分的退款）。 */
    val netPnl: Int
        get() = proceeds - (allocated * lotSize * issuePrice).roundToInt()
}

/** 新股上市结算结果：[result] 为 null 表示还没到上市开盘时间。 */
internal data class IpoSettlement(
    val state: StockState,
    val result: IpoResult? = null,
    val cashDelta: Int = 0,
)

/** 按北京时间交易日生成当天的模拟新股。 */
internal fun ipoOfferForDay(dayIndex: Long): IpoOffer {
    val names = listOf(
        "星辰智造", "云帆生物", "极光能源", "辰光材料",
        "远海数据", "青禾智农", "安澜医疗", "启明半导体",
    )
    val seed = dayIndex * 1_103_515_245L + 12_345L
    val name = names[((seed ushr 8) % names.size).toInt()]
    val home = listOf("沪市主板", "深市主板", "科创板", "创业板")
    val board = home[((seed ushr 16) % home.size).toInt()]
    val priceCents = 500 + ((seed ushr 4) % 4_500L)
    val code = String.format(
        Locale.US,
        "%s%04d",
        if (board == "科创板") "688" else "78",
        ((seed ushr 24) % 10_000L).toInt(),
    )
    return IpoOffer(
        code = code,
        name = "$name·$board",
        dayIndex = dayIndex,
        issuePrice = priceCents / 100.0,
    )
}

/** 上市首日的模拟开盘价：在发行价上下 0.85–1.84 倍之间确定性生成。 */
internal fun ipoListingPrice(code: String, listingDay: Long, issuePrice: Double): Double {
    var seed = listingDay * 31L + code.hashCode().toLong()
    seed = seed xor (seed ushr 33)
    val percent = 0.85 + ((seed and 0x7FFFFFFF) % 100L) / 100.0
    val raw = issuePrice * percent
    return (raw * 100.0).roundToInt() / 100.0
}

/** 申购中签结果：每 5 手约中 1 手，另有 30% 机会多中 1 手。 */
internal fun ipoAllocation(subscription: IpoSubscription): Int {
    if (subscription.lots <= 0) return 0
    var seed = subscription.code.hashCode().toLong() * 17L +
        subscription.listingDay * 7919L
    seed = seed xor (seed ushr 31)
    val base = subscription.lots * 20 / 100
    val bonus = if ((seed and 0x7FFFFFFF) % 100L < 30L) 1 else 0
    return (base + bonus).coerceIn(0, subscription.lots)
}

internal data class StockState(
    val holdings: Map<String, StockHolding> = emptyMap(),
    val trades: Int = 0,
    /** 已卖出部分的累计盈亏（已扣手续费与印花税）。 */
    val realizedCoins: Int = 0,
    /** 最近的成交记录，新的在前。 */
    val history: List<StockTrade> = emptyList(),
    /** 尚未成交的限价委托，按挂出时间排序。 */
    val orders: List<StockOrder> = emptyList(),
    /** 融资负债（含已计利息）。 */
    val marginDebt: Int = 0,
    /** 上一次计融资利息的北京时间天数序号；0 表示尚未开始计息。 */
    val marginDay: Long = 0L,
    /** 融券负债，按品种保存。 */
    val shorts: Map<String, ShortPosition> = emptyMap(),
    /** 上一次结算逆回购利息的北京时间天数序号。 */
    val repoAccruedDay: Long = 0L,
    /** 不足 1 金币的逆回购利息，留到下次累计。 */
    val repoCarry: Double = 0.0,
    /** 上一次发出追保提示的北京时间交易日；0 表示没有待提示的风险。 */
    val riskWarnDay: Long = 0L,
    /** 自选股 id，按加入顺序保存；清空重开时保留。 */
    val watchlist: List<String> = emptyList(),
    /** 每日权益快照，从旧到新，最多保留 [MAX_EQUITY_POINTS] 条。 */
    val equity: List<EquityPoint> = emptyList(),
    /** 平仓盈利的次数，用于计算胜率。 */
    val winTrades: Int = 0,
    /** 平仓亏损的次数，用于计算胜率。 */
    val lossTrades: Int = 0,
    /** 可转债的强赎 / 回售公告，按转债 id 保存。 */
    val cbEvents: Map<String, CbEvent> = emptyMap(),
    /** 上一次检查转债条款的北京时间交易日；0 表示尚未检查。 */
    val cbCheckDay: Long = 0L,
    /** 每种转债最近一次发公告的交易日，用于避免回售窗口刚结束就重复公告。 */
    val cbCooldown: Map<String, Long> = emptyMap(),
    /** 尚未结算的指数涨跌竞猜；同一时间只有一笔。 */
    val activeBet: IndexBet? = null,
    /** 最近一次竞猜的结算结果。 */
    val lastBetResult: IndexBetResult? = null,
    /** 猜中的次数。 */
    val betWins: Int = 0,
    /** 猜错的次数；平局不计入胜负。 */
    val betLosses: Int = 0,
    /** 最近的竞猜记录，新的在前。 */
    val betHistory: List<IndexBetResult> = emptyList(),
    /** 到价提醒，触发后自动移除。 */
    val alerts: List<PriceAlert> = emptyList(),
    /** 尚未上市的新股申购；同一时间只有一笔。 */
    val ipo: IpoSubscription? = null,
    /** 最近的新股申购结果，新的在前。 */
    val ipoHistory: List<IpoResult> = emptyList(),
) {
    fun holding(asset: StockAsset): StockHolding? = holdings[asset.id]

    fun quantity(asset: StockAsset): Int = holding(asset)?.quantity ?: 0

    fun shortPosition(asset: StockAsset): ShortPosition? = shorts[asset.id]

    fun shortQuantity(asset: StockAsset): Int = shortPosition(asset)?.quantity ?: 0

    /** 所有融券负债冻结的保证金合计。 */
    fun shortMarginTotal(): Int = shorts.values.sumOf { it.marginCoins }

    /** 所有融券负债累计未结的借券费用。 */
    fun shortFeeTotal(): Int = shorts.values.sumOf { it.feeCoins }

    /** 融券浮动盈亏合计，按保证金封顶。 */
    fun shortPnl(now: Long): Int =
        shorts.values.sumOf { position ->
            val asset = StockAsset.fromId(position.assetId) ?: return@sumOf 0
            position.pnl(asset, asset.priceAt(now))
        }

    /** 融券仓位当前占用的保证金加浮动盈亏。 */
    fun shortValue(now: Long): Int = shortMarginTotal() + shortPnl(now)

    /**
     * 按现价买回全部融券负债所需的市值。
     *
     * 期货空单不是借券负债，保证金与浮动盈亏已经计入担保资产，不能再把
     * 合约市值算作负债，否则会重复扣减并误触发追保。
     */
    fun shortLiability(now: Long): Int =
        shorts.values.sumOf { position ->
            val asset = StockAsset.fromId(position.assetId) ?: return@sumOf 0
            if (asset.isFutures) return@sumOf 0
            (asset.priceAt(now) * asset.contractSize * position.quantity * asset.leverage)
                .roundToInt()
                .coerceAtLeast(0)
        }

    /**
     * 维持担保比例 = 担保资产 / 负债。
     *
     * 担保资产包括可用资金、持仓市值，以及融券冻结的保证金和浮盈；负债包括
     * 融资欠款与按现价计算的融券市值。没有负债时返回 null。
     */
    fun maintenanceRatio(coins: Int, now: Long): Double? {
        val liability = marginDebt.toDouble() + shortLiability(now) + shortFeeTotal()
        if (liability <= 0.0) return null
        val assets = coins.coerceAtLeast(0) + marketValue(now) + shortValue(now)
        return assets / liability
    }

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
        val triggers = ArrayList<OrderTrigger>()
        orders.sortedBy { it.placedAt }.forEach { order ->
            val asset = StockAsset.fromId(order.assetId) ?: return@forEach
            if (order.isTrailing) {
                val check = order.trailingCheck(asset, now, backfill)
                val peak = maxOf(order.extremePrice, check.extreme)
                val stopPrice = peak * (1.0 - order.trailingPercent / 100.0)
                val triggerTime = check.triggerTime
                if (triggerTime == null) {
                    // 最高价每分钟最多写一次存档，避免每秒重写 DataStore。
                    val shouldRecord = peak > order.extremePrice + 1e-9 &&
                        (backfill || now - order.lastTrailAt >= MINUTE_MILLIS)
                    val stamped = if (shouldRecord) {
                        order.copy(extremePrice = peak, lastTrailAt = now)
                    } else {
                        order
                    }
                    if (now >= order.validUntil) {
                        expired += stamped
                    } else {
                        remaining += stamped
                    }
                    return@forEach
                }
                val quote = order.conditionFill(asset, triggerTime)
                if (quote == null) {
                    val tagged = order.copy(
                        triggeredAt = triggerTime,
                        extremePrice = peak,
                    )
                    if (now >= order.validUntil) expired += tagged else remaining += tagged
                    return@forEach
                }
                val result = state.sell(
                    asset = asset,
                    quantity = order.quantity,
                    price = quote.price,
                    timeMillis = triggerTime,
                )
                if (!result.executed) {
                    val tagged = order.copy(
                        triggeredAt = triggerTime,
                        extremePrice = peak,
                    )
                    if (now >= order.validUntil) expired += tagged else remaining += tagged
                    return@forEach
                }
                state = result.state
                cashDelta += result.coinDelta
                triggers += OrderTrigger(
                    assetId = order.assetId,
                    isBuy = false,
                    quantity = result.quantity,
                    triggerPrice = stopPrice,
                    fillPrice = quote.price,
                    triggerAbove = false,
                    timeMillis = triggerTime,
                    isTrailing = true,
                )
                return@forEach
            }
            if (order.isConditional) {
                val triggerTime = order.conditionTriggerTime(asset, now, backfill)
                if (triggerTime == null) {
                    if (now >= order.validUntil) {
                        expired += order
                        if (order.isBuy) cashDelta += order.frozenCoins
                    } else {
                        remaining += order
                    }
                    return@forEach
                }
                val quote = order.conditionFill(asset, triggerTime)
                if (quote == null) {
                    // 触发时暂时没有对手价（例如停牌边界），保留触发状态等下一轮。
                    if (now >= order.validUntil) {
                        expired += order.copy(triggeredAt = triggerTime)
                        if (order.isBuy) cashDelta += order.frozenCoins
                    } else {
                        remaining += order.copy(triggeredAt = triggerTime)
                    }
                    return@forEach
                }
                val result = if (order.isBuy) {
                    state.buy(asset, order.quantity, quote.price, Int.MAX_VALUE, triggerTime)
                } else {
                    state.sell(asset, order.quantity, quote.price, triggerTime)
                }
                if (!result.executed) {
                    // T+1 或持仓已被其他委托占用时先保留，下一次轮询再试；
                    // 已过有效期的直接撤销，避免永远卡在列表里。
                    if (now >= order.validUntil) {
                        expired += order.copy(triggeredAt = triggerTime)
                        if (order.isBuy) cashDelta += order.frozenCoins
                    } else {
                        remaining += order.copy(triggeredAt = triggerTime)
                    }
                    return@forEach
                }
                state = result.state
                cashDelta += order.frozenCoins + result.coinDelta
                triggers += OrderTrigger(
                    assetId = order.assetId,
                    isBuy = order.isBuy,
                    quantity = result.quantity,
                    triggerPrice = order.triggerPrice,
                    fillPrice = quote.price,
                    triggerAbove = order.triggerAbove,
                    timeMillis = triggerTime,
                )
                return@forEach
            }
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
            // 只按当前盘口实际能吃下的数量成交，剩余部分留在委托里继续排队。
            val result = if (order.isBuy) {
                state.buy(asset, fill.quantity, fill.price, Int.MAX_VALUE, fill.timeMillis)
            } else {
                state.sell(asset, fill.quantity, fill.price, fill.timeMillis)
            }
            if (!result.executed) {
                remaining += order
                return@forEach
            }
            // 盘口深度不足或 T+1 限制时只成交一部分，剩下的继续排队。
            val unfilled = order.quantity - result.quantity
            val frozenUsed = if (unfilled > 0) {
                (order.frozenCoins.toDouble() * result.quantity / order.quantity)
                    .roundToInt()
                    .coerceIn(0, order.frozenCoins)
            } else {
                order.frozenCoins
            }
            cashDelta += frozenUsed + result.coinDelta
            if (unfilled > 0) {
                remaining += order.copy(
                    quantity = unfilled,
                    frozenCoins = order.frozenCoins - frozenUsed,
                    lastFillAt = fill.timeMillis,
                )
            }
            state = result.state
            fills += fill.copy(quantity = result.quantity, remaining = unfilled)
        }
        return OrderSettlement(
            state = state.copy(orders = remaining),
            cashDelta = cashDelta,
            fills = fills,
            expired = expired,
            triggers = triggers,
        )
    }

    /**
     * 按天补算融资利息，利息直接计入负债。
     *
     * 首次借款当天只记录起息日；之后每跨一个北京时间自然日，按
     * [MARGIN_DAILY_RATE] 计提。离开应用较久时最多补算 90 天。
     */
    fun accrueMarginInterest(now: Long): MarginInterestSettlement {
        if (marginDebt <= 0) return MarginInterestSettlement(this, 0, 0)
        val day = beijingDayIndex(now)
        if (marginDay <= 0L) return MarginInterestSettlement(copy(marginDay = day), 0, 0)
        val days = (day - marginDay).coerceIn(0L, 90L).toInt()
        if (days <= 0) return MarginInterestSettlement(this, 0, 0)
        val interest = (marginDebt.toDouble() * MARGIN_DAILY_RATE * days).roundToInt()
        return MarginInterestSettlement(
            state = copy(marginDebt = marginDebt + interest, marginDay = day),
            interest = interest,
            days = days,
        )
    }

    /**
     * 按天补算融券借券费用，费用累计在 [ShortPosition.feeCoins] 上。
     *
     * 以融券卖出金额为基数、按年化 [SHORT_BORROW_RATE] 计提，首次调用只记录
     * 起息日；还券时一次性从退回的保证金与盈亏中扣除。离开应用较久时最多
     * 补算 90 天。
     */
    fun accrueShortInterest(now: Long): ShortInterestSettlement {
        if (shorts.isEmpty()) return ShortInterestSettlement(this, 0, 0)
        val today = beijingDayIndex(now)
        var total = 0
        var maxDays = 0
        val updated = LinkedHashMap<String, ShortPosition>(shorts.size)
        shorts.forEach { (assetId, position) ->
            val asset = StockAsset.fromId(assetId)
            // 期货空单不借券，没有借券费用。
            if (asset == null || asset.isFutures) {
                updated[assetId] = position
                return@forEach
            }
            if (position.feeDay <= 0L) {
                updated[assetId] = position.copy(feeDay = today)
                return@forEach
            }
            val days = (today - position.feeDay).coerceIn(0L, 90L).toInt()
            if (days <= 0) {
                updated[assetId] = position
                return@forEach
            }
            val base = position.avgPrice * asset.contractSize * position.quantity
            val fee = (base * SHORT_BORROW_RATE * days / 365.0)
                .roundToInt()
                .coerceAtLeast(0)
            updated[assetId] = position.copy(
                feeCoins = position.feeCoins + fee,
                feeDay = today,
            )
            total += fee
            maxDays = maxOf(maxDays, days)
        }
        return ShortInterestSettlement(copy(shorts = updated), total, maxDays)
    }

    /**
     * 国债逆回购按日计息。
     *
     * 利息先累积在 [repoCarry] 中，满 1 金币才结入可用资金，避免每天
     * 四舍五入把收益抹平。全部赎回后清零零头。
     */
    fun settleRepoInterest(now: Long): RepoSettlement {
        val today = beijingDayIndex(now)
        val repos = holdings.values.filter { holding ->
            StockAsset.fromId(holding.assetId)?.isRepo == true
        }
        if (repos.isEmpty()) {
            return if (repoAccruedDay == today && repoCarry == 0.0) {
                RepoSettlement(this, 0, 0)
            } else {
                RepoSettlement(
                    state = copy(repoAccruedDay = today, repoCarry = 0.0),
                    interest = 0,
                    days = 0,
                    reset = true,
                )
            }
        }
        if (repoAccruedDay <= 0L) {
            return RepoSettlement(copy(repoAccruedDay = today), 0, 0, reset = true)
        }
        var carry = repoCarry
        var principal = 0
        var maxDays = 0
        var state = this
        val redemptions = ArrayList<RepoRedemption>(repos.size)
        repos.forEach { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@forEach
            // 到期日按交易日推算；到期后不再计息，本金与利息一起到账。
            val opened = holding.openedDay.takeIf { it > Long.MIN_VALUE && it > 0L }
                ?: repoAccruedDay
            val maturity = asset.repoMaturityDay(opened)
            val start = maxOf(repoAccruedDay, opened)
            val end = minOf(today, maturity)
            val days = (end - start).coerceAtLeast(0L).toInt()
            if (days > 0) {
                carry += holding.costBasis(asset) * asset.annualRate * days / 365.0
                maxDays = maxOf(maxDays, days)
            }
            if (today >= maturity) {
                val returned = holding.costBasis(asset)
                principal += returned
                redemptions += RepoRedemption(asset.id, holding.quantity, returned)
                val record = StockTrade(
                    timeMillis = maturity * DAY_MILLIS - BEIJING_OFFSET_MILLIS +
                        9 * 3_600_000L,
                    assetId = asset.id,
                    isBuy = false,
                    quantity = holding.quantity,
                    price = holding.avgPrice,
                    amount = returned,
                    fee = 0,
                    tax = 0,
                    note = "逆回购到期",
                )
                state = state.copy(
                    holdings = state.holdings - asset.id,
                    history = (listOf(record) + state.history).take(MAX_TRADE_HISTORY),
                )
            }
        }
        val interest = floor(carry + 1e-9).toInt().coerceAtLeast(0)
        val stillHolding = repos.any { state.holdings.containsKey(it.assetId) }
        return RepoSettlement(
            state = state.copy(
                repoAccruedDay = today,
                repoCarry = if (stillHolding) carry - interest else 0.0,
            ),
            interest = interest,
            days = maxDays,
            principal = principal,
            redemptions = redemptions,
        )
    }

    /**
     * 期货每日无负债结算。
     *
     * 每个交易日收盘后按当日结算价（模拟盘取收盘价）对持仓盯市：当日盈亏
     * 直接计入可用资金，持仓成本（结算基价）同步挪到结算价，保证金占用
     * 按新价格重新计算、多退少补。离开应用错过的结算日会按天补算，最多
     * 补 90 天。某天亏损超过可用资金时按结算价强平并退回剩余权益，模拟
     * 保证金不足被期货公司强平。
     */
    fun settleFutures(coins: Int, now: Long): FuturesSettlement {
        val positions = holdings.values.filter { holding ->
            StockAsset.fromId(holding.assetId)?.isFutures == true
        }
        val shortPositions = shorts.values.filter { position ->
            StockAsset.fromId(position.assetId)?.isFutures == true
        }
        if (positions.isEmpty() && shortPositions.isEmpty()) {
            return FuturesSettlement(this, 0)
        }
        val today = beijingDayIndex(now)
        var state = this
        var available = coins.coerceAtLeast(0)
        var cashDelta = 0
        val lines = ArrayList<FuturesSettlementLine>(positions.size + shortPositions.size)
        positions.forEach { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@forEach
            val opened = holding.openedDay.takeIf { it > Long.MIN_VALUE } ?: today
            val firstDay = if (holding.settleDay > 0L) holding.settleDay + 1 else opened
            // 旧存档没有记录合约，按最后结算日或开仓日所在的月份推算。
            val contractExpiry = holding.contractExpiry.takeIf { it > 0L }
                ?: asset.futuresExpiryDay(
                    if (holding.settleDay > 0L) holding.settleDay else opened,
                )
            var startDay = maxOf(firstDay, today - FUTURES_SETTLE_MAX_DAYS)
            // 离开太久跳过了到期日时，从到期日开始补一笔结算并交割。
            if (contractExpiry < startDay) startDay = contractExpiry
            if (startDay > today) return@forEach

            var basis = holding.avgPrice
            var settleDay = holding.settleDay
            var lastPrice = holding.settlePrice
            var pnlTotal = 0
            var positionCash = 0
            var days = 0
            var closed = false
            var expired = false
            var day = startDay
            while (day <= today) {
                if (!asset.exchange.closedOn(day)) {
                    val settleTime = futuresSettlementTime(asset, day)
                    if (settleTime <= now) {
                        val price = asset.priceAt(settleTime)
                        val contract = asset.contractSize
                        val marginBefore = (basis * contract * holding.quantity / asset.leverage)
                            .roundToInt()
                        val rawPnl = ((price - basis) * contract * holding.quantity *
                            asset.leverage).roundToInt()
                        // 亏损吃光保证金时直接强平，避免用其他可用资金无限补保证金。
                        val wipedOut = rawPnl <= -marginBefore
                        val pnl = rawPnl.coerceAtLeast(-marginBefore)
                        val marginAfter = (price * contract * holding.quantity / asset.leverage)
                            .roundToInt()
                            .coerceAtLeast(0)
                        val delta = pnl + marginBefore - marginAfter
                        days += 1
                        pnlTotal += pnl
                        lastPrice = price
                        settleDay = day
                        if (wipedOut || (delta < 0 && available + delta < 0)) {
                            // 保证金亏尽或可用资金不够补足亏损：按结算价强平，退回剩余权益。
                            val proceeds = (marginBefore + pnl).coerceAtLeast(0)
                            positionCash += proceeds
                            available += proceeds
                            closed = true
                            val record = StockTrade(
                                timeMillis = settleTime,
                                assetId = asset.id,
                                isBuy = false,
                                quantity = holding.quantity,
                                price = price,
                                amount = proceeds,
                                fee = 0,
                                tax = 0,
                                note = "每日结算强平",
                            )
                            state = state.copy(
                                history = (listOf(record) + state.history)
                                    .take(MAX_TRADE_HISTORY),
                            )
                            break
                        }
                        positionCash += delta
                        available += delta
                        basis = price
                        // 最后交易日收盘按结算价现金交割，退回保证金与全部盈亏。
                        if (settleTime >= asset.futuresExpiryTime(day)) {
                            val proceeds = marginAfter
                            positionCash += proceeds
                            available += proceeds
                            closed = true
                            expired = true
                            val record = StockTrade(
                                timeMillis = settleTime,
                                assetId = asset.id,
                                isBuy = false,
                                quantity = holding.quantity,
                                price = price,
                                amount = proceeds,
                                fee = 0,
                                tax = 0,
                                note = "合约到期交割",
                            )
                            state = state.copy(
                                history = (listOf(record) + state.history)
                                    .take(MAX_TRADE_HISTORY),
                            )
                            break
                        }
                    }
                }
                day += 1
            }
            if (days == 0) return@forEach
            cashDelta += positionCash
            val updated = if (closed) {
                state.holdings - asset.id
            } else {
                state.holdings + (
                    asset.id to holding.copy(
                        avgPrice = basis,
                        settleDay = settleDay,
                        settlePrice = lastPrice,
                    )
                    )
            }
            state = state.copy(
                holdings = updated,
                realizedCoins = state.realizedCoins + pnlTotal,
            )
            lines += FuturesSettlementLine(
                assetId = asset.id,
                quantity = holding.quantity,
                settlementPrice = lastPrice,
                pnl = pnlTotal,
                cashDelta = positionCash,
                days = days,
                closed = closed,
                expired = expired,
            )
        }

        shortPositions.forEach { position ->
            val asset = StockAsset.fromId(position.assetId) ?: return@forEach
            val openDay = if (position.openedAt > 0L) {
                beijingDayIndex(position.openedAt)
            } else {
                today
            }
            val opened = if (position.settleDay > 0L) position.settleDay else openDay
            val firstDay = if (position.settleDay > 0L) position.settleDay + 1 else opened
            val contractExpiry = position.contractExpiry.takeIf { it > 0L }
                ?: asset.futuresExpiryDay(opened)
            var startDay = maxOf(firstDay, today - FUTURES_SETTLE_MAX_DAYS)
            if (contractExpiry < startDay) startDay = contractExpiry
            if (startDay > today) return@forEach

            var basis = position.avgPrice
            var marginCoins = position.marginCoins
            var settleDay = position.settleDay
            var lastPrice = position.settlePrice
            var pnlTotal = 0
            var positionCash = 0
            var days = 0
            var closed = false
            var expired = false
            var day = startDay
            while (day <= today) {
                if (!asset.exchange.closedOn(day)) {
                    val settleTime = futuresSettlementTime(asset, day)
                    if (settleTime <= now) {
                        val price = asset.priceAt(settleTime)
                        val contract = asset.contractSize
                        val marginBefore = (basis * contract * position.quantity /
                            asset.leverage).roundToInt().coerceAtLeast(0)
                        // 空单价格下跌才盈利；基差从上次结算价逐日重算。
                        val rawPnl = ((basis - price) * contract * position.quantity *
                            asset.leverage).roundToInt()
                        // 亏损吃光保证金时同样直接强平。
                        val wipedOut = rawPnl <= -marginBefore
                        val pnl = rawPnl.coerceAtLeast(-marginBefore)
                        val marginAfter = (price * contract * position.quantity /
                            asset.leverage).roundToInt().coerceAtLeast(0)
                        val delta = pnl + marginBefore - marginAfter
                        days += 1
                        pnlTotal += pnl
                        lastPrice = price
                        settleDay = day
                        if (wipedOut || (delta < 0 && available + delta < 0)) {
                            val proceeds = (marginBefore + pnl).coerceAtLeast(0)
                            positionCash += proceeds
                            available += proceeds
                            closed = true
                            val record = StockTrade(
                                timeMillis = settleTime,
                                assetId = asset.id,
                                isBuy = true,
                                quantity = position.quantity,
                                price = price,
                                amount = proceeds,
                                fee = 0,
                                tax = 0,
                                note = "每日结算强平",
                            )
                            state = state.copy(
                                shorts = state.shorts - asset.id,
                                history = (listOf(record) + state.history)
                                    .take(MAX_TRADE_HISTORY),
                            )
                            break
                        }
                        positionCash += delta
                        available += delta
                        basis = price
                        marginCoins = marginAfter
                        // 到期按结算价买入平空，退回保证金与全部盈亏。
                        if (settleTime >= asset.futuresExpiryTime(day)) {
                            val proceeds = marginAfter
                            positionCash += proceeds
                            available += proceeds
                            closed = true
                            expired = true
                            val record = StockTrade(
                                timeMillis = settleTime,
                                assetId = asset.id,
                                isBuy = true,
                                quantity = position.quantity,
                                price = price,
                                amount = proceeds,
                                fee = 0,
                                tax = 0,
                                note = "合约到期交割",
                            )
                            state = state.copy(
                                shorts = state.shorts - asset.id,
                                history = (listOf(record) + state.history)
                                    .take(MAX_TRADE_HISTORY),
                            )
                            break
                        }
                    }
                }
                day += 1
            }
            if (days == 0) return@forEach
            cashDelta += positionCash
            if (!closed) {
                state = state.copy(
                    shorts = state.shorts + (
                        asset.id to position.copy(
                            avgPrice = basis,
                            marginCoins = marginCoins,
                            settleDay = settleDay,
                            settlePrice = lastPrice,
                        )
                        ),
                )
            }
            state = state.copy(
                realizedCoins = state.realizedCoins + pnlTotal,
            )
            lines += FuturesSettlementLine(
                assetId = asset.id,
                quantity = position.quantity,
                settlementPrice = lastPrice,
                pnl = pnlTotal,
                cashDelta = positionCash,
                days = days,
                closed = closed,
                isShort = true,
                expired = expired,
            )
        }
        return FuturesSettlement(state, cashDelta, lines)
    }

    /** 到期期权按内在价值自动结算，权利金转入可用资金。 */
    fun settleExpiredOptions(now: Long): OptionSettlement {
        val due = holdings.values.filter { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@filter false
            asset.isOption && holding.expiry > 0L && now >= holding.expiry
        }
        if (due.isEmpty()) return OptionSettlement(this, 0, emptyList())
        var state = this
        var cash = 0
        val expired = ArrayList<OptionExpiry>(due.size)
        due.forEach { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@forEach
            val intrinsic = asset.optionIntrinsicAt(holding.expiry)
            val proceeds = (intrinsic * asset.contractSize * holding.quantity)
                .roundToInt()
                .coerceAtLeast(0)
            val cost = (holding.avgPrice * asset.contractSize * holding.quantity)
                .roundToInt()
            val record = StockTrade(
                timeMillis = holding.expiry,
                assetId = asset.id,
                isBuy = false,
                quantity = holding.quantity,
                price = intrinsic.coerceAtLeast(0.001),
                amount = proceeds,
                fee = 0,
                tax = 0,
                note = if (proceeds > 0) "到期行权" else "到期作废",
            )
            state = state.copy(
                holdings = state.holdings - asset.id,
                realizedCoins = state.realizedCoins + proceeds - cost,
                history = (listOf(record) + state.history).take(MAX_TRADE_HISTORY),
            )
            cash += proceeds
            expired += OptionExpiry(asset.id, holding.quantity, intrinsic, proceeds)
        }
        return OptionSettlement(state, cash, expired)
    }

    /**
     * 结算已经到来的现金分红。
     *
     * 只有在除权日之前建仓的持仓才有资格拿到分红，除权日当天及之后买入
     * 不参与；每笔持仓每个除权日只结算一次，记在
     * [StockHolding.dividendDay] 上。离开应用较久时会补发错过的分红。
     * 分红不改动 [realizedCoins]，它属于持仓收益之外的现金流入。
     */
    fun settleDividends(now: Long): DividendSettlement {
        if (holdings.isEmpty() && shorts.isEmpty()) {
            return DividendSettlement(this, 0, emptyList())
        }
        val today = beijingDayIndex(now)
        var state = this
        var cash = 0
        val payments = ArrayList<DividendPayment>()
        var holdingsChanged = false
        val updated = LinkedHashMap<String, StockHolding>(holdings.size)
        holdings.forEach { (assetId, holding) ->
            val asset = StockAsset.fromId(assetId)
            if (asset == null || !asset.paysDividend) {
                updated[assetId] = holding
                return@forEach
            }
            // 补算所有尚未处理的除权日，离开应用很久也不会漏掉分红送转。
            val due = ArrayList<Long>(1)
            for (year in DIVIDEND_START_YEAR..beijingYearOf(today)) {
                val day = asset.exDividendDay(year)
                if (day > holding.dividendDay && day <= today) due += day
            }
            if (due.isEmpty()) {
                updated[assetId] = holding
                return@forEach
            }
            var quantity = holding.quantity
            var avgPrice = holding.avgPrice
            var coins = 0
            var taxTotal = 0
            var bonusTotal = 0
            due.forEach { exDay ->
                // 除权日前建仓才有资格；除权日当天及之后买入不参与这次分红送转。
                if (holding.openedDay >= exDay) return@forEach
                val year = beijingYearOf(exDay)
                val perShare = asset.dividendPerShareFor(year)
                if (perShare > 0.0) {
                    val gross = (perShare * asset.contractSize * quantity)
                        .roundToInt()
                        .coerceAtLeast(1)
                    // 红利税按持股时间差别化征收：1 个月内 20%、1 年内 10%、超过 1 年免征。
                    val tax = dividendTax(gross, exDay - holding.openedDay)
                    val net = gross - tax
                    coins += net
                    taxTotal += tax
                    val record = StockTrade(
                        timeMillis = exDay * DAY_MILLIS - BEIJING_OFFSET_MILLIS +
                            12 * 3_600_000L,
                        assetId = asset.id,
                        isBuy = false,
                        quantity = quantity,
                        price = perShare.coerceAtLeast(asset.tickSize),
                        amount = net,
                        fee = 0,
                        tax = tax,
                        note = "现金分红",
                    )
                    state = state.copy(
                        history = (listOf(record) + state.history).take(MAX_TRADE_HISTORY),
                    )
                }
                // 送转股：数量按比例增加，成本价同比例摊薄。
                val ratio = asset.bonusRatioPerYear
                if (ratio > 0.0) {
                    val next = (quantity * (1.0 + ratio))
                        .roundToInt()
                        .coerceAtLeast(quantity)
                    bonusTotal += next - quantity
                    avgPrice = avgPrice * quantity / next
                    quantity = next
                }
            }
            updated[assetId] = holding.copy(
                quantity = quantity,
                avgPrice = avgPrice,
                dividendDay = due.last(),
            )
            holdingsChanged = true
            if (coins <= 0 && bonusTotal <= 0) return@forEach
            cash += coins
            payments += DividendPayment(
                assetId = asset.id,
                quantity = holding.quantity,
                perShare = asset.dividendPerShareFor(beijingYearOf(due.last())),
                coins = coins,
                exDay = due.last(),
                tax = taxTotal,
                bonusShares = bonusTotal,
            )
        }
        // 融券负债同样要承受除权：券数按送转比例增加，现金分红由融券方补付。
        var changed = holdingsChanged
        var shortOwed = 0
        val shortAdjustments = ArrayList<ShortDividendAdjustment>()
        val updatedShorts = LinkedHashMap<String, ShortPosition>(shorts.size)
        shorts.forEach { (assetId, position) ->
            val asset = StockAsset.fromId(assetId)
            if (asset == null || !asset.paysDividend) {
                updatedShorts[assetId] = position
                return@forEach
            }
            val openedDay = beijingDayIndex(position.openedAt)
            val due = ArrayList<Long>(1)
            for (year in DIVIDEND_START_YEAR..beijingYearOf(today)) {
                val day = asset.exDividendDay(year)
                if (day > position.dividendDay && day <= today) due += day
            }
            if (due.isEmpty()) {
                updatedShorts[assetId] = position
                return@forEach
            }
            var quantity = position.quantity
            var avgPrice = position.avgPrice
            var owed = 0
            var bonusTotal = 0
            due.forEach { exDay ->
                if (openedDay >= exDay) return@forEach
                val perShare = asset.dividendPerShareFor(beijingYearOf(exDay))
                if (perShare > 0.0) {
                    owed += (perShare * asset.contractSize * quantity)
                        .roundToInt()
                        .coerceAtLeast(1)
                }
                val ratio = asset.bonusRatioPerYear
                if (ratio > 0.0) {
                    val next = (quantity * (1.0 + ratio))
                        .roundToInt()
                        .coerceAtLeast(quantity)
                    bonusTotal += next - quantity
                    avgPrice = avgPrice * quantity / next
                    quantity = next
                }
            }
            updatedShorts[assetId] = position.copy(
                quantity = quantity,
                avgPrice = avgPrice,
                dividendDay = due.last(),
            )
            changed = true
            if (owed <= 0 && bonusTotal <= 0) return@forEach
            shortOwed += owed
            shortAdjustments += ShortDividendAdjustment(
                assetId = asset.id,
                quantity = position.quantity,
                owedCoins = owed,
                bonusShares = bonusTotal,
                exDay = due.last(),
            )
        }
        if (!changed) return DividendSettlement(this, 0, emptyList())
        return DividendSettlement(
            state = state.copy(holdings = updated, shorts = updatedShorts),
            cashDelta = cash - shortOwed,
            payments = payments,
            shortAdjustments = shortAdjustments,
        )
    }

    /**
     * 融资买入：自有资金不足时向模拟券商借入差额，最多借到与自有
     * 资金等额（即总仓位不超过 2 倍自有资金）。借款计入 [marginDebt]。
     */
    fun buyOnMargin(
        asset: StockAsset,
        quantity: Int,
        price: Double,
        coins: Int,
        timeMillis: Long,
    ): TradeResult {
        if (!asset.marginEligible || quantity <= 0) return TradeResult(this)
        // 担保比例低于追保线时，券商不再接受新的融资仓位。
        if (maintenanceRatio(coins, timeMillis)?.let { it < MARGIN_WARNING_RATIO } == true) {
            return TradeResult(this)
        }
        val cost = asset.buyCost(quantity, price)
        if (cost <= 0) return TradeResult(this)
        if (cost <= coins) return buy(asset, quantity, price, coins, timeMillis)
        val loan = cost - coins
        if (loan <= 0 || loan > coins) return TradeResult(this)
        val base = accrueMarginInterest(timeMillis).state
        val result = base.buy(asset, quantity, price, Int.MAX_VALUE, timeMillis)
        if (!result.executed) return TradeResult(this)
        val day = beijingDayIndex(timeMillis)
        return TradeResult(
            state = result.state.copy(
                marginDebt = base.marginDebt + loan,
                marginDay = if (base.marginDay <= 0L) day else base.marginDay,
            ),
            // 自有资金全部付出去，差额由融资负债覆盖。
            coinDelta = -coins,
            quantity = result.quantity,
        )
    }

    /** 用可用资金归还融资负债。 */
    fun repayMargin(amount: Int, coins: Int): TradeResult {
        if (marginDebt <= 0 || coins <= 0 || amount <= 0) return TradeResult(this)
        val pay = minOf(amount, coins, marginDebt)
        if (pay <= 0) return TradeResult(this)
        val nextDebt = marginDebt - pay
        return TradeResult(
            state = copy(
                marginDebt = nextDebt,
                marginDay = if (nextDebt <= 0) 0L else marginDay,
            ),
            coinDelta = -pay,
            quantity = pay,
        )
    }

    /** 融券卖出：冻结 [StockAsset.shortMarginRatio] 比例的保证金。 */
    fun shortSell(
        asset: StockAsset,
        quantity: Int,
        price: Double,
        coins: Int,
        timeMillis: Long,
    ): TradeResult {
        if (!asset.shortEligible || quantity <= 0) return TradeResult(this)
        // 担保比例低于追保线时，不再新增融券负债。
        if (maintenanceRatio(coins, timeMillis)?.let { it < MARGIN_WARNING_RATIO } == true) {
            return TradeResult(this)
        }
        val margin = asset.shortMarginRequired(quantity, price)
        if (margin <= 0 || margin > coins) return TradeResult(this)
        val old = shorts[asset.id]
        val oldQuantity = old?.quantity ?: 0
        val newQuantity = oldQuantity + quantity
        val avgPrice = if (old == null) {
            price
        } else {
            (old.avgPrice * oldQuantity + price * quantity) / newQuantity
        }
        val day = beijingDayIndex(timeMillis)
        val position = ShortPosition(
            assetId = asset.id,
            quantity = newQuantity,
            avgPrice = avgPrice,
            marginCoins = (old?.marginCoins ?: 0) + margin,
            openedAt = old?.openedAt ?: timeMillis,
            // 加空同样不能清零已处理的除权日，否则会重复扣应付分红。
            dividendDay = old?.dividendDay ?: 0L,
            // 已累计的借券费用不能因加空而清零。
            feeCoins = old?.feeCoins ?: 0,
            feeDay = old?.feeDay ?: 0L,
            // 期货空单从开仓当天收盘开始结算；收盘后开仓则从下一个交易日算起。
            settleDay = when {
                !asset.isFutures -> 0L
                old != null && old.settleDay > 0L -> old.settleDay
                timeMillis >= futuresSettlementTime(asset, day) -> day
                else -> day - 1
            },
            settlePrice = if (asset.isFutures) old?.settlePrice ?: 0.0 else 0.0,
            contractExpiry = when {
                !asset.isFutures -> 0L
                old != null && old.contractExpiry >= day -> old.contractExpiry
                else -> asset.futuresContractAt(timeMillis).expiryDay
            },
        )
        val record = StockTrade(
            timeMillis = timeMillis,
            assetId = asset.id,
            isBuy = false,
            quantity = quantity,
            price = price,
            amount = (price * asset.contractSize * quantity).roundToInt(),
            fee = 0,
            tax = 0,
            note = if (asset.isFutures) "开空" else "融券卖出",
        )
        return TradeResult(
            state = copy(
                shorts = shorts + (asset.id to position),
                trades = trades + 1,
                history = (listOf(record) + history).take(MAX_TRADE_HISTORY),
            ),
            coinDelta = -margin,
            quantity = quantity,
        )
    }

    /** 买券还券：退回保证金并结算融券盈亏。 */
    fun coverShort(
        asset: StockAsset,
        quantity: Int,
        price: Double,
        timeMillis: Long,
        note: String = "买券还券",
    ): TradeResult {
        val position = shorts[asset.id] ?: return TradeResult(this)
        val count = quantity.coerceIn(0, position.quantity)
        if (count == 0) return TradeResult(this)
        val margin = position.marginFor(count)
        val fee = position.feeFor(count)
        // 亏损最多亏掉这部分保证金，不会倒欠模拟券商。
        val pnl = ((position.avgPrice - price) *
            asset.contractSize * count * asset.leverage)
            .roundToInt()
            .coerceAtLeast(-margin)
        val refund = (margin + pnl - fee).coerceAtLeast(0)
        val remaining = position.quantity - count
        val updated = if (remaining <= 0) {
            shorts - asset.id
        } else {
            shorts + (
                asset.id to position.copy(
                    quantity = remaining,
                    marginCoins = position.marginCoins - margin,
                    feeCoins = position.feeCoins - fee,
                )
                )
        }
        val record = StockTrade(
            timeMillis = timeMillis,
            assetId = asset.id,
            isBuy = true,
            quantity = count,
            price = price,
            amount = (price * asset.contractSize * count).roundToInt(),
            fee = fee,
            tax = 0,
            note = if (asset.isFutures && note == "买券还券") "平空" else note,
        )
        return TradeResult(
            state = copy(
                shorts = updated,
                trades = trades + 1,
                realizedCoins = realizedCoins + pnl - fee,
                history = (listOf(record) + history).take(MAX_TRADE_HISTORY),
                winTrades = winTrades + if (pnl - fee > 0) 1 else 0,
                lossTrades = lossTrades + if (pnl - fee < 0) 1 else 0,
            ),
            coinDelta = refund,
            quantity = count,
        )
    }

    /**
     * 可转债转股：按面值 100 元/张除以转股价换成整数股正股。
     *
     * 不足 1 股的零头按正股现价折成现金，与新股份一起计入本次结果；新股的
     * 成本基础是「债券成本 − 零股现金」，A 股正股按 T+1 计算可卖数量。
     */
    fun convertBond(asset: StockAsset, quantity: Int, timeMillis: Long): BondConversion {
        if (!asset.isConvertible) return BondConversion()
        val stock = asset.conversionUnderlying ?: return BondConversion()
        val holding = holdings[asset.id] ?: return BondConversion()
        val count = quantity.coerceIn(0, holding.quantity)
        if (count <= 0) return BondConversion()
        val shares = asset.conversionShares(count)
        if (shares <= 0) return BondConversion()
        val stockPrice = stock.priceAt(timeMillis)
        val cash = asset.conversionRemainderCash(count, stockPrice)
        val bondCost = holding.avgPrice * count
        val shareBasis = ((bondCost - cash).coerceAtLeast(0.0)) / shares
        val day = beijingDayIndex(timeMillis)
        val updated = holdings.toMutableMap()
        val remaining = holding.quantity - count
        if (remaining > 0) {
            updated[asset.id] = holding.copy(quantity = remaining)
        } else {
            updated.remove(asset.id)
        }
        val old = updated[stock.id]
        val oldQuantity = old?.quantity ?: 0
        val newQuantity = oldQuantity + shares
        val avgPrice = if (old == null) {
            shareBasis
        } else {
            (old.avgPrice * oldQuantity + shareBasis * shares) / newQuantity
        }
        val sameDay = old != null && old.boughtDay == day
        updated[stock.id] = if (old == null) {
            StockHolding(
                assetId = stock.id,
                quantity = shares,
                avgPrice = avgPrice,
                todayBought = shares,
                boughtDay = day,
                openedDay = day,
            )
        } else {
            old.copy(
                quantity = newQuantity,
                avgPrice = avgPrice,
                todayBought = (if (sameDay) old.todayBought else 0) + shares,
                boughtDay = day,
            )
        }
        val record = StockTrade(
            timeMillis = timeMillis,
            assetId = stock.id,
            isBuy = true,
            quantity = shares,
            price = shareBasis,
            amount = (bondCost - cash).roundToInt().coerceAtLeast(0),
            fee = 0,
            tax = 0,
            note = "${asset.displayName}转股",
        )
        return BondConversion(
            state = copy(
                holdings = updated,
                trades = trades + 1,
                history = (listOf(record) + history).take(MAX_TRADE_HISTORY),
            ),
            bonds = count,
            shares = shares,
            cash = cash,
        )
    }

    /** 在回售窗口内把全部持仓按公告价回售给发行方。 */
    fun putBackBond(asset: StockAsset, now: Long): CbPutResult {
        val event = cbEvents[asset.id] ?: return CbPutResult()
        if (event.kind != CbEventKind.PUT) return CbPutResult()
        if (now >= asset.cbDeadlineClose(event.deadlineDay)) return CbPutResult()
        val holding = holdings[asset.id] ?: return CbPutResult()
        if (holding.quantity <= 0) return CbPutResult()
        val proceeds = (event.price * holding.quantity).roundToInt().coerceAtLeast(0)
        val record = StockTrade(
            timeMillis = now,
            assetId = asset.id,
            isBuy = false,
            quantity = holding.quantity,
            price = event.price,
            amount = proceeds,
            fee = 0,
            tax = 0,
            note = "回售",
        )
        return CbPutResult(
            state = copy(
                holdings = holdings - asset.id,
                trades = trades + 1,
                history = (listOf(record) + history).take(MAX_TRADE_HISTORY),
                cbEvents = cbEvents - asset.id,
            ),
            quantity = holding.quantity,
            price = event.price,
            proceeds = proceeds,
        )
    }

    /**
     * 每日检查可转债条款并处理到期公告。
     *
     * 强赎 / 回售条件按最近 [CB_WINDOW_TRADING_DAYS] 个已收盘交易日统计，
     * 达到 [CB_TRIGGER_TRADING_DAYS] 天后发布公告；强赎公告到期按
     * [CB_REDEEM_PRICE] 自动赎回，回售公告到期作废。公告只针对持仓中的转债，
     * 同一只转债两次公告之间至少间隔 [CB_EVENT_COOLDOWN_DAYS] 天。
     */
    fun settleCbEvents(now: Long): CbSettlement {
        val hasBond = holdings.keys.any { id ->
            StockAsset.fromId(id)?.isConvertible == true
        }
        if (cbEvents.isEmpty() && !hasBond) return CbSettlement(this)
        val today = beijingDayIndex(now)
        var state = this
        var cashDelta = 0
        var dirty = false
        val notices = ArrayList<CbNotice>()
        val redemptions = ArrayList<CbRedemption>()
        val events = LinkedHashMap(cbEvents)
        var cooldown = cbCooldown

        events.values.toList().forEach { event ->
            val asset = StockAsset.fromId(event.assetId)
            if (asset == null) {
                events.remove(event.assetId)
                dirty = true
                return@forEach
            }
            val deadlineClose = asset.cbDeadlineClose(event.deadlineDay)
            if (now < deadlineClose) return@forEach
            if (event.kind == CbEventKind.REDEEM) {
                val holding = state.holdings[asset.id]
                val count = holding?.quantity ?: 0
                if (holding != null && count > 0) {
                    val proceeds = (event.price * count).roundToInt().coerceAtLeast(0)
                    val record = StockTrade(
                        timeMillis = deadlineClose,
                        assetId = asset.id,
                        isBuy = false,
                        quantity = count,
                        price = event.price,
                        amount = proceeds,
                        fee = 0,
                        tax = 0,
                        note = "强赎自动赎回",
                    )
                    state = state.copy(
                        holdings = state.holdings - asset.id,
                        trades = state.trades + 1,
                        history = (listOf(record) + state.history).take(MAX_TRADE_HISTORY),
                    )
                    cashDelta += proceeds
                    redemptions += CbRedemption(
                        assetId = asset.id,
                        quantity = count,
                        price = event.price,
                        proceeds = proceeds,
                        day = event.deadlineDay,
                    )
                }
            }
            // 回售公告到期未申报就自动失效，持仓保留。
            events.remove(event.assetId)
            dirty = true
        }

        if (cbCheckDay != today) {
            StockAsset.entries.forEach { asset ->
                if (!asset.isConvertible) return@forEach
                val holding = state.holdings[asset.id]
                if (holding == null || holding.quantity <= 0) return@forEach
                if (events.containsKey(asset.id)) return@forEach
                val last = cooldown[asset.id]
                if (last != null && today - last < CB_EVENT_COOLDOWN_DAYS) return@forEach
                val status = asset.cbStatus(now) ?: return@forEach
                val kind = when {
                    status.redeemMet -> CbEventKind.REDEEM
                    status.putMet -> CbEventKind.PUT
                    else -> return@forEach
                }
                val price = if (kind == CbEventKind.REDEEM) {
                    CB_REDEEM_PRICE
                } else {
                    CB_PUT_PRICE
                }
                val deadline = asset.tradingDayAfter(today, CB_NOTICE_TRADING_DAYS)
                events[asset.id] = CbEvent(
                    assetId = asset.id,
                    kind = kind,
                    announcedDay = today,
                    deadlineDay = deadline,
                    price = price,
                )
                cooldown = cooldown + (asset.id to today)
                notices += CbNotice(asset.id, kind, deadline, price)
            }
            state = state.copy(cbCheckDay = today)
            dirty = true
        }

        if (!dirty) return CbSettlement(this)
        return CbSettlement(
            state = state.copy(cbEvents = events, cbCooldown = cooldown),
            cashDelta = cashDelta,
            notices = notices,
            redemptions = redemptions,
            changed = true,
        )
    }

    /**
     * 生成市场快讯：今日事件、转债公告、持仓异动、转债估值、市场概览与持仓提醒。
     *
     * 今日事件快讯来自行情本身，会实际影响对应品种的价格；其余条目只读取
     * 当前确定性行情与账户状态生成说明，不接入真实资讯。相同时间与账户状态
     * 下生成的内容完全一致。
     */
    fun marketNews(now: Long): List<MarketNews> {
        val items = ArrayList<MarketNews>()
        cbEvents.values.sortedBy { it.deadlineDay }.forEach { event ->
            val asset = StockAsset.fromId(event.assetId) ?: return@forEach
            val held = quantity(asset)
            val deadline = formatBeijingDate(event.deadlineDay)
            val body = buildString {
                when (event.kind) {
                    CbEventKind.REDEEM -> {
                        append("转股价值近 30 个交易日中已有 15 日达到 130 元以上，")
                        append("公司宣布按 ${asset.priceText(event.price)} 元/张提前赎回。")
                        append("最后交易日 $deadline 收盘，未卖出或转股的持仓将被强制赎回。")
                    }
                    CbEventKind.PUT -> {
                        append("转股价值持续低于 70 元，持有人可在 $deadline 收盘前")
                        append("按 ${asset.priceText(event.price)} 元/张申报回售。")
                    }
                }
                if (held > 0) {
                    append("你持有 $held 张。")
                    asset.conversionValue(now)?.let { value ->
                        append("当前转股价值约 ${asset.priceText(value)} 元/张。")
                    }
                }
            }
            items += MarketNews(
                id = "cb_${event.assetId}_${event.kind.name}",
                title = "${asset.displayName}${event.kind.label}公告",
                body = body,
                tone = if (event.kind == CbEventKind.REDEEM) {
                    NewsTone.NEGATIVE
                } else {
                    NewsTone.POSITIVE
                },
            )
        }
        holdings.values
            .mapNotNull { holding ->
                val asset = StockAsset.fromId(holding.assetId) ?: return@mapNotNull null
                val change = asset.changePercent(now)
                if (Math.abs(change) < 0.03) return@mapNotNull null
                // 事件方向与当日涨跌相反时不再单列「盘中走强 / 走弱」，避免与
                // 事件快讯互相矛盾；事件本身已经解释了当天的消息面。
                val event = asset.currentEvent(now)
                if (event != null && (event.direction > 0) != (change > 0)) {
                    return@mapNotNull null
                }
                Triple(asset, change, holding)
            }
            .sortedByDescending { Math.abs(it.second) }
            .take(2)
            .forEach { (asset, change, holding) ->
                val price = asset.priceAt(now)
                items += MarketNews(
                    id = "move_${asset.id}",
                    title = "${asset.displayName}${if (change > 0) "盘中走强" else "盘中走弱"}",
                    body = "现价 ${asset.priceText(price)} 金币，较昨收 ${formatPercent(change)}。" +
                        "持仓 ${holding.quantity}${asset.unit}，浮动 " +
                        "${formatSignedCoins(holding.unrealizedPnl(asset, price))} 金币。",
                    tone = if (change > 0) NewsTone.POSITIVE else NewsTone.NEGATIVE,
                )
            }
        holdings.values.forEach { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@forEach
            if (!asset.isConvertible || cbEvents.containsKey(asset.id)) return@forEach
            val status = asset.cbStatus(now) ?: return@forEach
            items += MarketNews(
                id = "cb_value_${asset.id}",
                title = "${asset.displayName}转股价值跟踪",
                body = "转股价值 ${asset.priceText(status.conversionValue)} 元/张，" +
                    "转债现价 ${asset.priceText(status.bondPrice)} 元，溢价率 " +
                    formatPercent(status.premiumPercent) + "；最近 30 个交易日中 " +
                    "${status.redeemHits} 日达到强赎线、${status.putHits} 日低于回售线。",
                tone = when {
                    status.premiumPercent <= -1.0 -> NewsTone.POSITIVE
                    status.premiumPercent >= 20.0 -> NewsTone.NEGATIVE
                    else -> NewsTone.NEUTRAL
                },
            )
        }
        StockAsset.entries
            .mapNotNull { asset -> asset.currentEvent(now)?.let { asset to it } }
            .sortedByDescending { (asset, event) -> event.strength * asset.volatility }
            .take(3)
            .forEach { (asset, event) ->
                val impact = asset.eventPriceImpact(now)
                items += MarketNews(
                    id = "event_${asset.id}_${event.marketDay}",
                    title = "${asset.displayName} · ${event.title}",
                    body = "${event.body}该事件会实际影响今日价格，" +
                        "当前约 ${formatPercent(impact * 100)}。",
                    tone = if (event.isPositive) NewsTone.POSITIVE else NewsTone.NEGATIVE,
                )
            }
        val changes = StockAsset.entries.map { it to it.changePercent(now) }
        if (changes.isNotEmpty()) {
            val average = changes.sumOf { it.second } / changes.size
            val leader = changes.maxByOrNull { it.second }
            val lagger = changes.minByOrNull { it.second }
            items += MarketNews(
                id = "market",
                title = "模拟市场概况",
                body = buildString {
                    append("覆盖 ${changes.size} 个品种，平均 ${formatPercent(average)}")
                    leader?.let { append("；${it.first.displayName} 领涨 ${formatPercent(it.second)}") }
                    lagger?.let { append("；${it.first.displayName} 领跌 ${formatPercent(it.second)}") }
                    append("。快讯由模拟行情生成，不接入真实资讯。")
                },
                tone = if (average > 0) {
                    NewsTone.POSITIVE
                } else if (average < 0) {
                    NewsTone.NEGATIVE
                } else {
                    NewsTone.NEUTRAL
                },
            )
        }
        val reminders = ArrayList<String>()
        holdings.values.forEach { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@forEach
            when {
                asset.isOption && !asset.optionExpired(now) ->
                    reminders += "${asset.displayName} 合约将在 " +
                        "${formatBeijingDate(beijingDayIndex(asset.optionExpiryAt(now)))} 到期"
                asset.isFutures ->
                    reminders += "${asset.displayName} 当前 " +
                        "${asset.futuresContractAt(now).month} 合约将在 " +
                        "${formatBeijingDate(asset.futuresContractAt(now).expiryDay)} 交割"
                asset.isRepo && holding.openedDay > 0L ->
                    reminders += "${asset.displayName} ${holding.quantity} 份将在 " +
                        "${formatBeijingDate(asset.repoMaturityDay(holding.openedDay))} 到期"
            }
        }
        if (reminders.isNotEmpty()) {
            items += MarketNews(
                id = "reminders",
                title = "持仓到期提醒",
                body = reminders.joinToString("；") + "，请留意自动结算结果。",
            )
        }
        return items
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

    fun isWatched(asset: StockAsset): Boolean = asset.id in watchlist

    /** 加入或移出自选；自选只影响行情列表展示，不占用资金。 */
    fun toggleWatch(assetId: String): StockState {
        val next = if (assetId in watchlist) {
            watchlist - assetId
        } else {
            watchlist + assetId
        }
        return copy(watchlist = next.takeLast(MAX_WATCHLIST))
    }

    /**
     * 账户总资产，与账户卡片的口径一致。
     *
     * 可用资金在外面（农场金币），所以需要由调用方传进来。
     */
    fun totalAssets(coins: Int, now: Long): Int =
        (coins.coerceAtLeast(0) + orders.sumOf { it.frozenCoins } +
            (activeBet?.stake ?: 0) +
            // 打新冻结的申购款还没上市，未中签会全额退回，所以仍算资产。
            (ipo?.cost ?: 0) +
            marketValue(now) + shortValue(now) - marginDebt).coerceAtLeast(0)

    /** 记录（或刷新）某个交易日的权益快照，同日只保留一条。 */
    fun recordEquity(day: Long, total: Int): StockState {
        val kept = equity.filter { it.day != day } + EquityPoint(day, total.coerceAtLeast(0))
        return copy(equity = kept.sortedBy { it.day }.takeLast(MAX_EQUITY_POINTS))
    }

    /** 平仓胜率；还没有平仓过时返回 null。 */
    fun winRate(): Double? {
        val closed = winTrades + lossTrades
        if (closed <= 0) return null
        return winTrades.toDouble() / closed
    }

    /**
     * 下注一笔指数涨跌竞猜。
     *
     * 由调用方先校验金币并扣除 [stake]；同一时间只允许一笔等待结算的竞猜。
     * 金币不足、重复下注或金额非法时原样返回。
     */
    fun placeIndexBet(bet: IndexBet, coins: Int): StockState {
        if (activeBet != null) return this
        if (bet.stake <= 0 || bet.stake > coins) return this
        if (bet.closeTime <= 0L) return this
        return copy(activeBet = bet)
    }

    /**
     * 到点后结算当前的指数涨跌竞猜。
     *
     * 涨跌幅取结算时刻「模拟综合指数」的等权平均涨跌幅；涨跌绝对值小于
     * [BET_FLAT_THRESHOLD_PERCENT] 视为平局并退还本金。猜中返还两倍本金，
     * 猜错本金不退。
     */
    fun settleIndexBet(now: Long): BetSettlement {
        val bet = activeBet ?: return BetSettlement(this, null, 0)
        if (now < bet.closeTime) return BetSettlement(this, null, 0)
        val change = simulatedIndexChangePercent(bet.closeTime)
        val flat = abs(change) < BET_FLAT_THRESHOLD_PERCENT
        val won = !flat && (if (bet.directionUp) change > 0.0 else change < 0.0)
        val payout = when {
            flat -> bet.stake
            won -> bet.stake * 2
            else -> 0
        }
        val result = IndexBetResult(
            dayIndex = bet.dayIndex,
            directionUp = bet.directionUp,
            stake = bet.stake,
            changePercent = change,
            won = won,
            flat = flat,
            payout = payout,
        )
        return BetSettlement(
            state = copy(
                activeBet = null,
                lastBetResult = result,
                betHistory = (listOf(result) + betHistory).take(MAX_BET_HISTORY),
                betWins = betWins + if (won) 1 else 0,
                betLosses = betLosses + if (!won && !flat) 1 else 0,
            ),
            result = result,
            cashDelta = payout,
        )
    }

    /** 竞猜胜率；还没有结算过时返回 null。 */
    fun betWinRate(): Double? {
        val settled = betWins + betLosses
        if (settled <= 0) return null
        return betWins.toDouble() / settled
    }

    /** 添加一笔到价提醒；达到上限或重复 id 时原样返回。 */
    fun addAlert(alert: PriceAlert): StockState {
        if (alerts.size >= MAX_PRICE_ALERTS) return this
        if (alert.targetPrice <= 0.0) return this
        if (alerts.any { it.id == alert.id }) return this
        return copy(alerts = alerts + alert)
    }

    /** 主动删除一笔到价提醒。 */
    fun removeAlert(id: Long): StockState = copy(alerts = alerts.filterNot { it.id == id })

    /**
     * 检查到价提醒；已经触发的提醒会从列表移除。
     *
     * 只判断当前时刻的价格，不做历史补算：提醒的意义是「现在到了」，
     * 离开应用期间错过的提醒不应在回来时突然全部弹出。
     */
    fun checkAlerts(now: Long): AlertCheck {
        if (alerts.isEmpty()) return AlertCheck(this)
        val hit = ArrayList<PriceAlert>()
        val keep = ArrayList<PriceAlert>(alerts.size)
        alerts.forEach { alert ->
            val asset = StockAsset.fromId(alert.assetId) ?: return@forEach
            val price = asset.priceAt(now)
            val reached = if (alert.above) {
                price >= alert.targetPrice - 1e-9
            } else {
                price <= alert.targetPrice + 1e-9
            }
            if (reached) hit += alert else keep += alert
        }
        return if (hit.isEmpty()) AlertCheck(this) else AlertCheck(copy(alerts = keep), hit)
    }

    /**
     * 申购当天的新股；金币由调用方按 [IpoSubscription.cost] 扣除。
     *
     * 同一时间只允许一笔申购，手数限定在 1–[MAX_IPO_LOTS] 手；金币不足或
     * 已有待上市申购时原样返回。
     */
    fun subscribeIpo(offer: IpoOffer, lots: Int, coins: Int): StockState {
        if (ipo != null) return this
        if (offer.issuePrice <= 0.0) return this
        val count = lots.coerceIn(0, MAX_IPO_LOTS)
        if (count <= 0) return this
        val cost = offer.lotCost * count
        if (cost <= 0 || cost > coins) return this
        return copy(
            ipo = IpoSubscription(
                code = offer.code,
                name = offer.name,
                issuePrice = offer.issuePrice,
                lotSize = offer.lotSize,
                lots = count,
                cost = cost,
                dayIndex = offer.dayIndex,
                listingDay = offer.listingDay,
                listingTime = offer.listingTime,
            ),
        )
    }

    /**
     * 上市开盘后结算新股申购。
     *
     * 中签部分按首日模拟开盘价自动卖出（扣佣金与印花税），未中签部分
     * 原路退回冻结金币；结果写入 [ipoHistory] 供界面展示。
     */
    fun settleIpo(now: Long): IpoSettlement {
        val subscription = ipo ?: return IpoSettlement(this)
        if (now < subscription.listingTime) return IpoSettlement(this)
        val allocated = ipoAllocation(subscription)
        val price = ipoListingPrice(
            subscription.code,
            subscription.listingDay,
            subscription.issuePrice,
        )
        val gross = (price * subscription.lotSize * allocated).roundToInt().coerceAtLeast(0)
        val fee = if (gross > 0) {
            maxOf(MIN_TRADE_FEE, (gross * TRADE_FEE_RATE).roundToInt())
        } else {
            0
        }
        val tax = if (gross > 0) (gross * STAMP_DUTY_RATE).roundToInt() else 0
        val proceeds = (gross - fee - tax).coerceAtLeast(0)
        val lotCost = (subscription.issuePrice * subscription.lotSize).roundToInt()
        val refund = lotCost * (subscription.lots - allocated)
        val result = IpoResult(
            code = subscription.code,
            name = subscription.name,
            issuePrice = subscription.issuePrice,
            lotSize = subscription.lotSize,
            lots = subscription.lots,
            allocated = allocated,
            cost = subscription.cost,
            salePrice = price,
            proceeds = proceeds,
            dayIndex = subscription.dayIndex,
            listingDay = subscription.listingDay,
            listingTime = subscription.listingTime,
        )
        return IpoSettlement(
            state = copy(
                ipo = null,
                ipoHistory = (listOf(result) + ipoHistory).take(MAX_IPO_HISTORY),
            ),
            result = result,
            cashDelta = refund + proceeds,
        )
    }

    /** 权益曲线的最大回撤（0.0–1.0）。 */
    fun maxDrawdown(): Double {
        if (equity.size < 2) return 0.0
        var peak = equity.first().total
        var worst = 0.0
        equity.forEach { point ->
            if (point.total > peak) peak = point.total
            if (peak > 0) {
                val drawdown = (peak - point.total).toDouble() / peak
                if (drawdown > worst) worst = drawdown
            }
        }
        return worst
    }

    /**
     * 清空重开：按现价了结全部仓位与委托，清偿融资负债后重置账户。
     *
     * 持仓按现价折成现金（期货、期权按保证金与内在价值结算），融券买回
     * 后退回保证金与盈亏；挂单冻结资金全部退回。所得资金先偿还融资负债，
     * 不足部分在重开时一并清零。自选股保留，其余持仓、成交、统计与权益
     * 曲线全部清空。
     */
    fun resetAccount(coins: Int, now: Long): AccountReset {
        val available = coins.coerceAtLeast(0)
        val frozen = orders.sumOf { it.frozenCoins }
        val holdingsValue = holdings.values.sumOf { holding ->
            val asset = StockAsset.fromId(holding.assetId) ?: return@sumOf 0
            holding.marketValue(asset, asset.priceAt(now))
        }
        val shortsValue = shorts.values.sumOf { position ->
            val asset = StockAsset.fromId(position.assetId) ?: return@sumOf 0
            (position.marginCoins + position.pnl(asset, asset.priceAt(now)) -
                position.feeCoins).coerceAtLeast(0)
        }
        // 等待结算的竞猜本金与打新冻结款尚未回到金币，重开时按退款处理。
        val pool = available + frozen + holdingsValue + shortsValue +
            (activeBet?.stake ?: 0) + (ipo?.cost ?: 0)
        val repaid = minOf(pool, marginDebt)
        val finalCoins = pool - repaid
        val day = beijingDayIndex(now)
        val fresh = StockState(
            watchlist = watchlist,
            equity = listOf(EquityPoint(day, finalCoins)),
        )
        return AccountReset(
            state = fresh,
            cashDelta = finalCoins - available,
            holdingsClosed = holdings.size,
            shortsClosed = shorts.size,
            ordersCancelled = orders.size,
            frozenReturned = frozen,
            debtCleared = repaid,
            debtWrittenOff = marginDebt - repaid,
            proceeds = holdingsValue + shortsValue,
        )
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
        // 同一期限的逆回购一次只持有一笔，到期自动到账后再买。
        val existingRepo = holdings[asset.id]?.quantity ?: 0
        if (asset.isRepo && existingRepo > 0) return TradeResult(this)
        // 当月期权到期后不再接受新开仓，等下一个月的合约。
        if (asset.isOption && asset.optionExpired(timeMillis)) return TradeResult(this)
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
        val expiry = if (asset.isOption) {
            old?.expiry?.takeIf { it > 0L } ?: asset.optionExpiryAt(timeMillis)
        } else {
            0L
        }
        val updated = holdings + (
            asset.id to StockHolding(
                assetId = asset.id,
                quantity = newQuantity,
                avgPrice = avgPrice,
                todayBought = todayBought,
                boughtDay = day,
                expiry = expiry,
                openedDay = old?.openedDay ?: day,
                // 加仓不能把已处理的除权日清零，否则会重复派发历史分红。
                dividendDay = old?.dividendDay ?: 0L,
                // 期货从买入当天收盘开始结算；已有持仓保留上次结算日。
                settleDay = when {
                    !asset.isFutures -> 0L
                    old != null && old.settleDay > 0L -> old.settleDay
                    // 收盘后成交的仓位从下一个交易日开始盯市，避免反向补算当天盈亏。
                    timeMillis >= futuresSettlementTime(asset, day) -> day
                    else -> day - 1
                },
                settlePrice = if (asset.isFutures) old?.settlePrice ?: 0.0 else 0.0,
                // 加仓沿用未到期的合约；已换月则挂到下一月合约。
                contractExpiry = when {
                    !asset.isFutures -> 0L
                    old != null && old.contractExpiry >= day -> old.contractExpiry
                    else -> asset.futuresContractAt(timeMillis).expiryDay
                },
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
                // 首次买入逆回购时从当天开始计息，次日才产生收益。
                repoAccruedDay = if (asset.isRepo && repoAccruedDay <= 0L) {
                    day
                } else {
                    repoAccruedDay
                },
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
        note: String = "",
    ): TradeResult {
        val holding = holdings[asset.id] ?: return TradeResult(this)
        // 逆回购不能提前赎回，到期后由 settleRepoInterest 自动返还本金与利息。
        if (asset.isRepo) return TradeResult(this)
        if (asset.isOption && asset.optionExpired(timeMillis)) return TradeResult(this)
        val day = beijingDayIndex(timeMillis)
        val count = quantity.coerceIn(0, holding.sellable(asset, day))
        if (count == 0) return TradeResult(this)

        val amount = asset.sellAmount(holding, count, price)
        val commission = asset.sellCommission(amount)
        val tax = asset.sellTax(amount)
        val proceeds = (amount - commission - tax).coerceAtLeast(0)
        // 这笔平仓相对持仓均价的盈亏，用于胜率统计（期货按杠杆放大）。
        val tradePnl = ((price - holding.avgPrice) * asset.contractSize * count *
            asset.leverage).roundToInt() - commission - tax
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
        val marginReleased = (holding.avgPrice * asset.contractSize * asset.marginRatio * count)
            .roundToInt()
        val openedDay = holding.openedDay.takeIf { it > Long.MIN_VALUE } ?: day
        val record = StockTrade(
            timeMillis = timeMillis,
            assetId = asset.id,
            isBuy = false,
            quantity = count,
            price = price,
            amount = amount,
            fee = commission,
            tax = tax,
            note = note,
            realizedPnl = tradePnl,
            holdingDays = (day - openedDay).coerceAtLeast(0L).toInt(),
        )
        // 卖出款优先归还融资负债，剩余部分才回到可用资金。
        val repay = minOf(proceeds, marginDebt)
        val nextDebt = marginDebt - repay
        return TradeResult(
            state = copy(
                holdings = updatedHoldings,
                trades = trades + 1,
                realizedCoins = realizedCoins + proceeds - marginReleased,
                history = (listOf(record) + history).take(MAX_TRADE_HISTORY),
                marginDebt = nextDebt,
                marginDay = if (nextDebt <= 0) 0L else marginDay,
                winTrades = winTrades + if (tradePnl > 0) 1 else 0,
                lossTrades = lossTrades + if (tradePnl < 0) 1 else 0,
            ),
            coinDelta = proceeds - repay,
            quantity = count,
        )
    }

    /**
     * 维持担保比例跌破 130% 时强制平仓。
     *
     * 先按市值从大到小卖出当天可卖的担保品归还融资，再买券还券了结融券
     * 负债；停牌或 T+1 锁定中的持仓无法卖出，只能等下一个交易时段。
     * 卖出价取买一，买券价取卖一，尽量贴近真实强平的成交滑点。
     */
    fun forceLiquidate(coins: Int, now: Long): ForceLiquidation {
        val startRatio = maintenanceRatio(coins, now) ?: return ForceLiquidation(this)
        if (startRatio >= MARGIN_LIQUIDATION_RATIO) {
            return ForceLiquidation(this, ratio = startRatio)
        }
        var state = this
        var available = coins.coerceAtLeast(0)
        var cashDelta = 0
        val sold = ArrayList<String>()
        val covered = ArrayList<String>()
        val day = beijingDayIndex(now)

        if (marginDebt > 0) {
            val candidates = state.holdings.values.sortedByDescending { holding ->
                val asset = StockAsset.fromId(holding.assetId)
                    ?: return@sortedByDescending 0
                holding.marketValue(asset, asset.priceAt(now))
            }
            for (holding in candidates) {
                if (state.marginDebt <= 0) break
                val asset = StockAsset.fromId(holding.assetId) ?: continue
                // 停牌或当天买入被 T+1 锁定的持仓无法强平。
                if (!asset.marketState(now).isOpen) continue
                val sellable = state.holding(asset)?.sellable(asset, day) ?: 0
                if (sellable <= 0) continue
                val price = asset.forceSellPrice(now)
                val gap = (state.marginDebt - available).coerceAtLeast(0)
                if (gap <= 0) break
                val unit = (price * asset.contractSize).coerceAtLeast(asset.tickSize)
                val count = ((gap / unit).toInt() + 1).coerceIn(1, sellable)
                val result = state.sell(asset, count, price, now, note = "强制平仓")
                if (!result.executed) continue
                state = result.state
                available += result.coinDelta
                cashDelta += result.coinDelta
                sold += "${asset.displayName} ${result.quantity}${asset.unit} " +
                    "@ ${asset.priceText(price)}"
            }
        }

        // 融资处理完仍有融券敞口且比例未恢复时，强制买券还券。
        val afterMargin = state.maintenanceRatio(available, now)
        if (afterMargin != null && afterMargin < MARGIN_LIQUIDATION_RATIO) {
            state.shorts.keys.toList().forEach { assetId ->
                val position = state.shorts[assetId] ?: return@forEach
                val asset = StockAsset.fromId(assetId) ?: return@forEach
                // 期货空单由每日无负债结算处理，不走融券强制平仓。
                if (asset.isFutures) return@forEach
                if (!asset.marketState(now).isOpen) return@forEach
                val price = asset.forceCoverPrice(now)
                val result = state.coverShort(
                    asset = asset,
                    quantity = position.quantity,
                    price = price,
                    timeMillis = now,
                    note = "强制平仓",
                )
                if (!result.executed) return@forEach
                state = result.state
                available += result.coinDelta
                cashDelta += result.coinDelta
                covered += "${asset.displayName} ${result.quantity}${asset.unit} " +
                    "@ ${asset.priceText(price)}"
            }
        }
        return ForceLiquidation(state, cashDelta, sold, covered, startRatio)
    }
}

/** 一天的毫秒数，用于交易时段计算。 */
internal const val DAY_MILLIS = 86_400_000L

/** 综合指数涨跌幅绝对值小于 0.005% 时按平局处理，与界面两位小数保持一致。 */
internal const val BET_FLAT_THRESHOLD_PERCENT = 0.005

/** 市场事件按北京时间早上 6 点切日，避开 A 股与美股各自收盘的时段。 */
private const val EVENT_DAY_CUT_MILLIS = 6 * 3_600_000L

/** 单个品种在某个市场日出现事件的概率。 */
private const val EVENT_CHANCE = 0.45

/** 事件力度范围：相对品种自身波动率的倍数。 */
private const val EVENT_MIN_STRENGTH = 0.35
private const val EVENT_MAX_STRENGTH = 0.9

internal const val MINUTE_MILLIS = 60_000L

/** 五档盘口快照的刷新周期；同一份快照只能被同一笔委托吃一次。 */
private const val ORDER_BOOK_REFRESH_MILLIS = 5 * MINUTE_MILLIS
private const val BEIJING_OFFSET_MILLIS = 8 * 3_600_000L

/** 佣金比例：0.1%，最低 1 金币，和券商的最低佣金一致。 */
internal const val TRADE_FEE_RATE = 0.001

/** 每笔交易的最低佣金。 */
internal const val MIN_TRADE_FEE = 1

/** A 股卖出印花税：0.05%。 */
internal const val STAMP_DUTY_RATE = 0.0005

/** 期货每日结算最多补算的自然日数，避免离开过久时逐日回放太慢。 */
private const val FUTURES_SETTLE_MAX_DAYS = 90L

/** 期货在 [dayIndex] 的结算时点：该交易日最后一段收盘。 */
private fun futuresSettlementTime(asset: StockAsset, dayIndex: Long): Long {
    val noon = dayIndex * DAY_MILLIS - BEIJING_OFFSET_MILLIS + 12 * 3_600_000L
    return asset.exchange.statusAt(noon).dayEnd
}

/** 持股不足 1 个月的红利税率。 */
private const val DIVIDEND_TAX_SHORT = 0.20

/** 持股 1 个月至 1 年的红利税率。 */
private const val DIVIDEND_TAX_MID = 0.10

/** 按持股天数计算红利税：1 个月内 20%、1 年内 10%、超过 1 年免征。 */
private fun dividendTax(gross: Int, holdingDays: Long): Int = when {
    gross <= 0 -> 0
    holdingDays <= 30 -> (gross * DIVIDEND_TAX_SHORT).roundToInt()
    holdingDays <= 365 -> (gross * DIVIDEND_TAX_MID).roundToInt()
    else -> 0
}.coerceIn(0, gross)

/** 融资年化利息约 18.25%，折算成每日 0.05%。 */
internal const val MARGIN_DAILY_RATE = 0.0005

/** 融券借券费用年化 8%，按融券卖出金额逐日计提。 */
private const val SHORT_BORROW_RATE = 0.08

/** 维持担保比例的追保警戒线：低于 150% 不再新增融资融券。 */
internal const val MARGIN_WARNING_RATIO = 1.5

/** 维持担保比例的强制平仓线：低于 130% 由模拟券商卖出担保品。 */
internal const val MARGIN_LIQUIDATION_RATIO = 1.3

/** 最多保留的成交记录数量。 */
internal const val MAX_TRADE_HISTORY = 50

/** 同时存在的限价委托上限。 */
internal const val MAX_PENDING_ORDERS = 20

/** 最多保留的每日权益快照数量（约 4 个月）。 */
internal const val MAX_EQUITY_POINTS = 120

/** 自选股数量上限。 */
internal const val MAX_WATCHLIST = 50

/** 同时存在的到价提醒上限。 */
internal const val MAX_PRICE_ALERTS = 20

/** 最多保留的竞猜历史条数。 */
internal const val MAX_BET_HISTORY = 20

/** 最多保留的新股申购结果条数。 */
internal const val MAX_IPO_HISTORY = 10

/** 单笔新股申购最多可申购的手数。 */
internal const val MAX_IPO_LOTS = 5

/** 可转债强赎线：转股价值不低于该水平。 */
internal const val CB_REDEEM_LEVEL = 130.0

/** 可转债回售线：转股价值不高于该水平。 */
internal const val CB_PUT_LEVEL = 70.0

/** 条款观察窗口：最近 30 个交易日。 */
internal const val CB_WINDOW_TRADING_DAYS = 30

/** 触发公告所需的满足天数：30 个交易日中至少 15 日。 */
internal const val CB_TRIGGER_TRADING_DAYS = 15

/** 公告期：自公告日起 10 个交易日。 */
internal const val CB_NOTICE_TRADING_DAYS = 10

/** 强赎兑付价（元/张）。 */
internal const val CB_REDEEM_PRICE = 100.8

/** 回售兑付价（元/张）。 */
internal const val CB_PUT_PRICE = 100.8

/** 同一只转债两次公告之间的最短间隔（自然日），避免回售窗口连续刷屏。 */
internal const val CB_EVENT_COOLDOWN_DAYS = 30L

/** 佣金；金额越大越接近千分之一，单笔最低 [MIN_TRADE_FEE] 金币。 */
internal fun tradeFee(amount: Int): Int {
    if (amount <= 0) return 0
    return (amount * TRADE_FEE_RATE).roundToInt().coerceAtLeast(MIN_TRADE_FEE)
}

/** 印花税；仅在卖出 A 股股票时调用。 */
internal fun stampDuty(amount: Int): Int {
    if (amount <= 0) return 0
    return (amount * STAMP_DUTY_RATE).roundToInt()
}

/** 北京时间的天数序号（1970-01-01 为第 0 天）。 */
internal fun beijingDayIndex(timeMillis: Long): Long =
    Math.floorDiv(timeMillis + BEIJING_OFFSET_MILLIS, DAY_MILLIS)

/** 模拟盘第一年分红；更早的时间不扣减分红，保持历史价格曲线不变。 */
internal const val DIVIDEND_START_YEAR = 2025

/**
 * 北京时间 [year] 年 [month] 月（从 0 开始）[dayOfMonth] 日的天数序号。
 *
 * 用纯日期算术换算，避免价格曲线每分钟都创建 Calendar 对象。
 */
private fun beijingDayIndexAt(year: Int, month: Int, dayOfMonth: Int): Long {
    val civilMonth = month + 1
    val y = (if (civilMonth <= 2) year - 1 else year).toLong()
    val era = Math.floorDiv(y, 400L)
    val yoe = y - era * 400
    val mp = if (civilMonth > 2) civilMonth - 3 else civilMonth + 9
    val doy = (153L * mp + 2) / 5 + dayOfMonth - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097L + doe - 719_468L
}

/** 北京时间第 [dayIndex] 天所属的月份（0 表示 1 月）。 */
private fun beijingMonthOf(dayIndex: Long): Int {
    val z = dayIndex + 719_468L
    val era = Math.floorDiv(z, 146_097L)
    val doe = z - era * 146_097L
    val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
    val doy = doe - (365L * yoe + yoe / 4 - yoe / 100)
    val mp = (5L * doy + 2) / 153
    val month = if (mp < 10) mp + 3 else mp - 9
    return month.toInt() - 1
}

/** 北京时间第 [dayIndex] 天所属的年份。 */
private fun beijingYearOf(dayIndex: Long): Int {
    val z = dayIndex + 719_468L
    val era = Math.floorDiv(z, 146_097L)
    val doe = z - era * 146_097L
    val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
    val doy = doe - (365L * yoe + yoe / 4 - yoe / 100)
    val mp = (5L * doy + 2) / 153
    val month = if (mp < 10) mp + 3 else mp - 9
    val year = yoe + era * 400
    return (if (month <= 2) year + 1 else year).toInt()
}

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

/** 北京时间日期，格式为 yyyy-MM-dd。 */
internal fun formatBeijingDate(dayIndex: Long): String {
    val year = beijingYearOf(dayIndex)
    val month = beijingMonthOf(dayIndex)
    val dayOfMonth = (dayIndex - beijingDayIndexAt(year, month, 1)).toInt() + 1
    return String.format(Locale.US, "%d-%02d-%02d", year, month + 1, dayOfMonth)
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

/**
 * 全部模拟品种的等权平均涨跌幅，也就是行情页「模拟综合指数」的口径。
 *
 * 涨跌竞猜用同一组数字判定胜负，避免界面显示的指数和结算口径不一致。
 */
internal fun simulatedIndexChangePercent(now: Long): Double =
    StockAsset.entries.map { it.changePercent(now) }.average()

/**
 * 一条只影响单个品种、持续一个市场日的模拟事件。
 *
 * 事件由「品种 id + 市场日」确定性生成：同一天永远得到同一条事件，
 * 离线重开也不会变。[direction] 为 +1 / -1，[strength] 是相对品种波动率
 * 的力度，实际价格偏移约为 strength × volatility。
 */
internal data class MarketEvent(
    val assetId: String,
    val marketDay: Long,
    val direction: Int,
    val strength: Double,
    val title: String,
    val body: String,
) {
    val isPositive: Boolean get() = direction > 0
}

/** 事件按北京时间早上 6 点切日，美股跨午夜仍归同一个市场日。 */
internal fun marketDayIndexOf(timeMillis: Long): Long =
    beijingDayIndex(timeMillis - EVENT_DAY_CUT_MILLIS)

/** 当前市场日的事件；当天没有事件时返回 null。 */
internal fun StockAsset.currentEvent(now: Long): MarketEvent? =
    eventForDay(marketDayIndexOf(now))

/** 指定市场日的确定性事件，约 45% 的日子有事件；期权与逆回购不参与。 */
internal fun StockAsset.eventForDay(marketDay: Long): MarketEvent? {
    if (isRepo || isOption) return null
    val seed = id.hashCode()
    val roll = (noise(seed + 52_001, marketDay) + 1.0) / 2.0
    if (roll >= EVENT_CHANCE) return null
    val direction = if (noise(seed + 52_009, marketDay) >= 0.0) 1 else -1
    val strength = EVENT_MIN_STRENGTH +
        (noise(seed + 52_013, marketDay) + 1.0) / 2.0 *
        (EVENT_MAX_STRENGTH - EVENT_MIN_STRENGTH)
    val copy = eventCopy(direction)
    return MarketEvent(
        assetId = id,
        marketDay = marketDay,
        direction = direction,
        strength = strength,
        title = copy.first,
        body = copy.second,
    )
}

/**
 * 事件对价格的相对偏移（已乘上品种波动率）。
 *
 * 权重用 sin(π × 市场日进度)：早上 6 点两端都归零，因此跨市场日连续；
 * 白天逐步加强，接近收盘时仍有九成左右的力度，看起来像一条持续发酵的
 * 消息，而不是开盘一次性跳空。
 */
internal fun StockAsset.eventPriceImpact(timeMillis: Long): Double {
    val event = currentEvent(timeMillis) ?: return 0.0
    val day = marketDayIndexOf(timeMillis)
    val start = day * DAY_MILLIS - BEIJING_OFFSET_MILLIS + EVENT_DAY_CUT_MILLIS
    val progress = ((timeMillis - start).toDouble() / DAY_MILLIS).coerceIn(0.0, 1.0)
    val weight = sin(PI * progress)
    return event.direction * event.strength * volatility * weight
}

/** 按品种类别和方向给出事件标题与一句说明。 */
private fun StockAsset.eventCopy(direction: Int): Pair<String, String> =
    if (direction > 0) {
        when (category) {
            AssetCategory.STOCK -> "业绩超预期" to
                "公司发布业绩预告，订单与毛利率均好于市场预期，资金关注度上升。"
            AssetCategory.FUND -> "资金净流入" to
                "跟踪标的获得增量资金申购，成分股盘面同步走强。"
            AssetCategory.BOND -> "转股价下修" to
                "公司公告拟下修转股价，转股价值与转债价格同步抬升。"
            AssetCategory.FUTURES -> "库存意外下降" to
                "最新库存数据低于预期，供应偏紧推动近月合约走强。"
            AssetCategory.METAL -> "避险需求升温" to
                "避险资金流入贵金属，金价获得支撑。"
            AssetCategory.REIT -> "出租率回升" to
                "底层资产出租率与租金收缴率环比改善，分红预期上修。"
            AssetCategory.FOREX -> "美元指数走弱" to
                "美元指数回落，非美货币获得被动升值动力。"
            else -> "利好消息" to "模拟市场出现利好消息，买盘明显增加。"
        }
    } else {
        when (category) {
            AssetCategory.STOCK -> "大股东减持" to
                "重要股东公告减持计划，短期抛压增加，盘面承压。"
            AssetCategory.FUND -> "资金净流出" to
                "跟踪标的遭遇净赎回，成分股盘面同步走弱。"
            AssetCategory.BOND -> "信用评级下调" to
                "评级机构下调主体评级展望，转债估值承压。"
            AssetCategory.FUTURES -> "库存超预期累积" to
                "最新库存数据高于预期，供应宽松压制近月合约。"
            AssetCategory.METAL -> "美元走强压制" to
                "美元与实际利率上行，贵金属价格承压回落。"
            AssetCategory.REIT -> "租金收缴承压" to
                "底层资产出租率下滑，市场下调分红预期。"
            AssetCategory.FOREX -> "央行鹰派表态" to
                "央行释放鹰派信号，本币短线承压。"
            else -> "利空消息" to "模拟市场出现利空消息，卖盘明显增加。"
        }
    }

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