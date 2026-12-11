package com.al.jmsearcher.tools.entertainment.casino

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** 流水条数上限。够画曲线、够看战绩，又不会让存档无限膨胀。 */
internal const val LEDGER_CAPACITY = 500

/** 一笔金币流水的来源。目前只覆盖娱乐场的七个玩法。 */
internal enum class LedgerSource(val label: String) {
    BACCARAT("百家乐"),
    BLACKJACK("21 点"),
    ROULETTE("轮盘"),
    SICBO("骰宝"),
    PAI_GAO("牌九"),
    POKER("三张牌扑克"),
    SLOT("老虎机"),
    VIDEO_POKER("视频扑克"),
}

/**
 * 一局结算的水单。
 *
 * 各玩法的金币变动全部走 `CasinoTool.applyCashDelta` 这一个入口，而它们都是一局
 * 只调用一次（净额），所以「一条流水 = 一局」。三张牌扑克原本分扣注、派彩两次
 * 调用，已改成结算时一次性按 [ThreeCardRound.net] 入账，维持这个前提。
 */
internal data class LedgerEntry(
    val timeMillis: Long,
    val source: LedgerSource,
    /** 本局净额，正为赢、负为输、0 为和局。 */
    val net: Int,
    /** 结算后的金币余额，用来画余额曲线。 */
    val balanceAfter: Int,
    /** 开奖细节，例如轮盘的开奖号码。没有可记的细节时为空。 */
    val detail: String? = null,
)

/** 单个玩法的累计战绩。 */
internal data class LedgerStats(
    val rounds: Int = 0,
    val wins: Int = 0,
    val net: Int = 0,
    val best: Int = 0,
) {
    /** 赢的局数占总局数的比例；一局没打过时返回 0。 */
    val winRate: Float get() = if (rounds <= 0) 0f else wins.toFloat() / rounds
}

internal fun summarizeLedger(entries: List<LedgerEntry>): Map<LedgerSource, LedgerStats> =
    entries.groupBy { it.source }.mapValues { (_, rows) ->
        LedgerStats(
            rounds = rows.size,
            wins = rows.count { it.net > 0 },
            net = rows.sumOf { it.net },
            best = rows.maxOfOrNull { it.net } ?: 0,
        )
    }

/** 某个玩法在某段流水里的战绩；没有记录时返回全零。 */
internal fun statsOf(entries: List<LedgerEntry>, source: LedgerSource): LedgerStats =
    summarizeLedger(entries)[source] ?: LedgerStats()

/** 整份流水加起来的生涯总览。和局（净额 0）也算一局，但不计入胜率分子。 */
internal data class LedgerTotals(
    val rounds: Int = 0,
    val wins: Int = 0,
    val pushes: Int = 0,
    val net: Int = 0,
    /** 单局最高进账；没有赢过时为 0。 */
    val bestWin: Int = 0,
    /** 单局最大亏损，用正数表示亏了多少；没有输过时为 0。 */
    val worstLoss: Int = 0,
) {
    /** 赢的局数占总局数的比例；一局没打过时返回 0。 */
    val winRate: Float get() = if (rounds <= 0) 0f else wins.toFloat() / rounds
    val hasData: Boolean get() = rounds > 0
}

internal fun totalsOf(entries: List<LedgerEntry>): LedgerTotals {
    if (entries.isEmpty()) return LedgerTotals()
    return LedgerTotals(
        rounds = entries.size,
        wins = entries.count { it.net > 0 },
        pushes = entries.count { it.net == 0 },
        net = entries.sumOf { it.net },
        bestWin = entries.maxOfOrNull { it.net }?.coerceAtLeast(0) ?: 0,
        worstLoss = -(entries.minOfOrNull { it.net }?.coerceAtMost(0) ?: 0),
    )
}

/** 连续同向的一段，[win] 表示这段是连胜还是连败。 */
internal data class StreakRecord(val length: Int = 0, val win: Boolean = false)

/**
 * 连胜与连败的记录。
 *
 * 两个方向分开记：只留一个「最长的那段」会让最长连败被一串好运挤掉，
 * 而输的时候人恰恰最想知道自己最多连着输过几局。
 */
internal data class StreakSummary(
    val longestWin: Int = 0,
    val longestLoss: Int = 0,
    /** 当前还挂着的连击。 */
    val current: StreakRecord = StreakRecord(),
)

/**
 * 一次遍历算出双方最长连段与当前连击。
 *
 * 和局既不续也不算断，直接跳过——押了注却退回本钱，不该把一晚上的手气切成两截。
 */
internal fun summarizeStreaks(entries: List<LedgerEntry>): StreakSummary {
    var longestWin = 0
    var longestLoss = 0
    var runLength = 0
    var runWin = false
    entries.forEach { entry ->
        val net = entry.net
        if (net == 0) return@forEach
        val win = net > 0
        if (runLength > 0 && win == runWin) {
            runLength++
        } else {
            runLength = 1
            runWin = win
        }
        if (win) {
            if (runLength > longestWin) longestWin = runLength
        } else if (runLength > longestLoss) {
            longestLoss = runLength
        }
    }
    return StreakSummary(longestWin, longestLoss, currentStreak(entries))
}

/** 当前还挂着的连击，只看末尾那段；和局同样跳过，与 [summarizeStreaks] 的口径保持一致。 */
internal fun currentStreak(entries: List<LedgerEntry>): StreakRecord {
    var length = 0
    var win = false
    for (index in entries.indices.reversed()) {
        val net = entries[index].net
        if (net == 0) continue
        val current = net > 0
        if (length == 0) {
            win = current
            length = 1
        } else if (current == win) {
            length++
        } else {
            break
        }
    }
    return StreakRecord(length, win)
}

/** 玩法盈亏排行，赚得最多的排前面；没打过的玩法不占位。 */
internal fun ranking(entries: List<LedgerEntry>): List<Pair<LedgerSource, LedgerStats>> =
    summarizeLedger(entries)
        .toList()
        .sortedWith(compareByDescending<Pair<LedgerSource, LedgerStats>> { it.second.net }
            .thenByDescending { it.second.rounds })

/** 当天的零点（本地时区）。 */
internal fun startOfDay(millis: Long): Long =
    Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

/** 今日净输赢。 */
internal fun todayNet(entries: List<LedgerEntry>, nowMillis: Long): Int {
    val start = startOfDay(nowMillis)
    return entries.filter { it.timeMillis >= start }.sumOf { it.net }
}

/** 今日局数。 */
internal fun todayRounds(entries: List<LedgerEntry>, nowMillis: Long): Int {
    val start = startOfDay(nowMillis)
    return entries.count { it.timeMillis >= start }
}

/** 一天里的全部流水，用来画对账单。 */
internal data class LedgerDay(
    val dayStart: Long,
    /** 当天流水，按时间从晚到早。 */
    val entries: List<LedgerEntry>,
    val net: Int,
    val rounds: Int,
)

/** 把流水按本地日期分组，日期从新到旧，同一天里从晚到早。 */
internal fun ledgerDays(entries: List<LedgerEntry>): List<LedgerDay> =
    entries.groupBy { startOfDay(it.timeMillis) }
        .map { (dayStart, rows) ->
            LedgerDay(
                dayStart = dayStart,
                entries = rows.sortedByDescending { it.timeMillis },
                net = rows.sumOf { it.net },
                rounds = rows.size,
            )
        }
        .sortedByDescending { it.dayStart }

/** 某一天的战绩，用来画最近的日柱。 */
internal data class DailyNet(val dayStart: Long, val net: Int, val rounds: Int)

/**
 * 最近 [days] 天的每日净额，从旧到新，没打牌的那天补 0。
 *
 * 补 0 是为了让柱状图的横轴等距，缺的日期不至于挤在一起看不出趋势。
 */
internal fun dailyNets(
    entries: List<LedgerEntry>,
    nowMillis: Long,
    days: Int = 7,
): List<DailyNet> {
    if (days <= 0) return emptyList()
    val buckets = entries.groupBy { startOfDay(it.timeMillis) }
    val today = startOfDay(nowMillis)
    val calendar = Calendar.getInstance()
    return (days - 1 downTo 0).map { offset ->
        calendar.timeInMillis = today
        calendar.add(Calendar.DAY_OF_YEAR, -offset)
        val dayStart = startOfDay(calendar.timeInMillis)
        val rows = buckets[dayStart].orEmpty()
        DailyNet(
            dayStart = dayStart,
            net = rows.sumOf { it.net },
            rounds = rows.size,
        )
    }
}

/** 日柱的横轴标签：今天、昨天，再往前用「月/日」。 */
internal fun dayLabel(dayStart: Long, nowMillis: Long): String {
    val today = startOfDay(nowMillis)
    val yesterday = startOfDay(today - MILLIS_PER_DAY)
    return when (dayStart) {
        today -> "今天"
        yesterday -> "昨天"
        else -> {
            val calendar = Calendar.getInstance().apply { timeInMillis = dayStart }
            "${calendar.get(Calendar.MONTH) + 1}/${calendar.get(Calendar.DAY_OF_MONTH)}"
        }
    }
}

private const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000

/**
 * 给战绩页收尾的一句话。
 *
 * 只在有数据之后才评价，读起来像荷官随口一句，而不是系统的统计报告。
 */
internal fun verdict(entries: List<LedgerEntry>): String {
    val totals = totalsOf(entries)
    if (!totals.hasData) return "还没开过局，桌面上只剩整齐的牌背。"
    if (totals.net > 0) {
        return "打了 ${totals.rounds} 局净赢 ${shortChipAmount(totals.net)}，见好就收这四个字最难做到。"
    }
    if (totals.net < 0) {
        val drained = ranking(entries).firstOrNull()?.takeIf { it.second.net < 0 }
        val worst = drained?.let { " 拖得最狠的是${it.first.label}（${signedCoins(it.second.net)}）。" } ?: ""
        return "打了 ${totals.rounds} 局净输 ${shortChipAmount(-totals.net)}，$worst"
    }
    return "打了 ${totals.rounds} 局不输不赢，等于陪着荷官坐了一整晚。"
}

/** 余额曲线的取点：最近 [count] 条的余额，不足时有多少返回多少。 */
internal fun balanceSeries(entries: List<LedgerEntry>, count: Int = 24): List<Int> =
    entries.takeLast(count).map { it.balanceAfter }

/** 轮盘珠盘路的历史开奖号码，按时间从旧到新。 */
internal fun rouletteHistory(entries: List<LedgerEntry>, count: Int = 24): List<Int> =
    entries.filter { it.source == LedgerSource.ROULETTE }
        .mapNotNull { it.detail?.toIntOrNull() }
        .takeLast(count)

/** 带正负号的金额简写，例如 +10K / -820。 */
internal fun signedCoins(amount: Int): String = when {
    amount > 0 -> "+${shortChipAmount(amount)}"
    amount < 0 -> "-${shortChipAmount(-amount)}"
    else -> "0"
}

internal fun encodeLedger(entries: List<LedgerEntry>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        array.put(
            JSONObject().apply {
                put("t", entry.timeMillis)
                put("s", entry.source.name)
                put("n", entry.net)
                put("b", entry.balanceAfter)
                entry.detail?.let { put("d", it) }
            },
        )
    }
    return array.toString()
}

internal fun decodeLedger(raw: String?): List<LedgerEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val row = array.optJSONObject(index) ?: continue
                // 认不出的玩法直接跳过，单条坏数据不会拖垮整份存档。
                val source = LedgerSource.entries.firstOrNull { it.name == row.optString("s") }
                    ?: continue
                add(
                    LedgerEntry(
                        timeMillis = row.optLong("t"),
                        source = source,
                        net = row.optInt("n"),
                        balanceAfter = row.optInt("b"),
                        detail = row.optString("d").takeIf { it.isNotEmpty() },
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())
}
