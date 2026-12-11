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
