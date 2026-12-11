package com.al.jmsearcher.tools.entertainment.casino

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CasinoLedgerTest {

    private fun entry(
        source: LedgerSource = LedgerSource.BACCARAT,
        net: Int = 100,
        balance: Int = 1000,
        time: Long = 1_000L,
        detail: String? = null,
    ) = LedgerEntry(
        timeMillis = time,
        source = source,
        net = net,
        balanceAfter = balance,
        detail = detail,
    )

    @Test
    fun `流水编解码往返一致`() {
        val rows = listOf(
            entry(source = LedgerSource.SLOT, net = -300, balance = 700),
            entry(source = LedgerSource.ROULETTE, net = 500, balance = 1200, detail = "17"),
        )
        assertEquals(rows, decodeLedger(encodeLedger(rows)))
    }

    @Test
    fun `没有细节的流水不会被塞进空串`() {
        val decoded = decodeLedger(encodeLedger(listOf(entry(detail = null))))
        assertEquals(1, decoded.size)
        assertEquals(null, decoded.first().detail)
    }

    @Test
    fun `空存档与坏数据都返回空表`() {
        assertEquals(emptyList<LedgerEntry>(), decodeLedger(null))
        assertEquals(emptyList<LedgerEntry>(), decodeLedger(""))
        assertEquals(emptyList<LedgerEntry>(), decodeLedger("{"))
        // 认不出的玩法被跳过，而不是整份存档丢掉。
        assertEquals(
            emptyList<LedgerEntry>(),
            decodeLedger("""[{"t":1,"s":"NOT_A_GAME","n":5,"b":100}]"""),
        )
    }

    @Test
    fun `战绩统计局数胜场与净额`() {
        val rows = listOf(
            entry(net = 200),
            entry(net = -100),
            entry(net = 50),
        )
        val stats = statsOf(rows, LedgerSource.BACCARAT)
        assertEquals(3, stats.rounds)
        assertEquals(2, stats.wins)
        assertEquals(150, stats.net)
        assertEquals(200, stats.best)
        assertEquals(2f / 3f, stats.winRate, 0.0001f)
    }

    @Test
    fun `和局计入局数但不计胜场`() {
        val stats = statsOf(
            listOf(
                entry(source = LedgerSource.ROULETTE, net = 0),
                entry(source = LedgerSource.ROULETTE, net = 0),
            ),
            LedgerSource.ROULETTE,
        )
        assertEquals(2, stats.rounds)
        assertEquals(0, stats.wins)
        assertEquals(0f, stats.winRate, 0.0001f)
    }

    @Test
    fun `没打过的玩法战绩全为零`() {
        val stats = statsOf(listOf(entry(source = LedgerSource.SLOT)), LedgerSource.POKER)
        assertEquals(0, stats.rounds)
        assertEquals(0, stats.wins)
        assertEquals(0f, stats.winRate, 0.0001f)
    }

    @Test
    fun `不同玩法分开统计`() {
        val rows = listOf(
            entry(source = LedgerSource.SLOT, net = 100),
            entry(source = LedgerSource.SLOT, net = -400),
            entry(source = LedgerSource.BACCARAT, net = 900),
        )
        val summary = summarizeLedger(rows)
        assertEquals(2, summary[LedgerSource.SLOT]?.rounds)
        assertEquals(-300, summary[LedgerSource.SLOT]?.net)
        assertEquals(1, summary[LedgerSource.BACCARAT]?.rounds)
        assertEquals(900, summary[LedgerSource.BACCARAT]?.net)
    }

    @Test
    fun `今日净额只统计当天`() {
        val now = System.currentTimeMillis()
        val today = startOfDay(now)
        val rows = listOf(
            entry(net = 300, time = today + 60_000),
            entry(net = -100, time = now),
            entry(net = 5_000, time = today - 1),
        )
        assertEquals(200, todayNet(rows, now))
        assertEquals(2, todayRounds(rows, now))
    }

    @Test
    fun `余额曲线取最近若干条`() {
        val rows = (1..10).map { entry(balance = it * 100) }
        assertEquals(listOf(600, 700, 800, 900, 1000), balanceSeries(rows, count = 5))
        assertEquals(10, balanceSeries(rows, count = 24).size)
        assertTrue(balanceSeries(emptyList(), count = 24).isEmpty())
    }

    @Test
    fun `珠盘路只收轮盘且有号码的记录`() {
        val rows = listOf(
            entry(source = LedgerSource.ROULETTE, detail = "3"),
            entry(source = LedgerSource.SLOT, detail = "7"),
            entry(source = LedgerSource.ROULETTE, detail = null),
            entry(source = LedgerSource.ROULETTE, detail = "0"),
        )
        assertEquals(listOf(3, 0), rouletteHistory(rows))
    }

    @Test
    fun `珠盘路截取最近的开奖`() {
        val rows = (1..30).map { entry(source = LedgerSource.ROULETTE, detail = "$it") }
        val history = rouletteHistory(rows, count = 24)
        assertEquals(24, history.size)
        assertEquals(7, history.first())
        assertEquals(30, history.last())
    }

    @Test
    fun `金额简写带正负号`() {
        assertEquals("+10K", signedCoins(10_000))
        assertEquals("-10K", signedCoins(-10_000))
        assertEquals("+2M", signedCoins(2_000_000))
        assertEquals("+820", signedCoins(820))
        assertEquals("0", signedCoins(0))
    }

    @Test
    fun `生涯总览汇总胜场和局与单局极值`() {
        val totals = totalsOf(
            listOf(
                entry(net = 300),
                entry(net = -500),
                entry(net = 0),
                entry(net = 200),
            ),
        )
        assertEquals(4, totals.rounds)
        assertEquals(2, totals.wins)
        assertEquals(1, totals.pushes)
        assertEquals(0, totals.net)
        assertEquals(300, totals.bestWin)
        assertEquals(500, totals.worstLoss)
        assertEquals(0.5f, totals.winRate, 0.0001f)
        assertTrue(totals.hasData)
    }

    @Test
    fun `没有流水时总览为空`() {
        val totals = totalsOf(emptyList())
        assertFalse(totals.hasData)
        assertEquals(0, totals.bestWin)
        assertEquals(0, totals.worstLoss)
        assertEquals(0f, totals.winRate, 0.0001f)
    }

    @Test
    fun `最长连胜取同向连续段`() {
        val rows = listOf(100, 100, -50, 100, 100, 100, -50).map { entry(net = it) }
        val streaks = summarizeStreaks(rows)
        assertEquals(3, streaks.longestWin)
        // 最长连胜与最长连败各自记录，谁也不挤掉谁。
        assertEquals(1, streaks.longestLoss)
    }

    @Test
    fun `最长连败单独记录`() {
        val rows = listOf(-10, 20, -30, -30, -30, -30).map { entry(net = it) }
        val streaks = summarizeStreaks(rows)
        assertEquals(4, streaks.longestLoss)
        assertEquals(1, streaks.longestWin)
    }

    @Test
    fun `和局既不续也不算断连击`() {
        val rows = listOf(10, 0, 10, 0, 10).map { entry(net = it) }
        assertEquals(3, summarizeStreaks(rows).longestWin)
        assertEquals(3, currentStreak(rows).length)
    }

    @Test
    fun `当前连击只算末尾那段`() {
        val rows = listOf(10, 10, -5, -5).map { entry(net = it) }
        val current = currentStreak(rows)
        assertEquals(2, current.length)
        assertFalse(current.win)
        assertEquals(summarizeStreaks(rows).current, current)
    }

    @Test
    fun `全是和局时既没有连胜也没有连败`() {
        val rows = listOf(0, 0, 0).map { entry(net = it) }
        val streaks = summarizeStreaks(rows)
        assertEquals(0, streaks.longestWin)
        assertEquals(0, streaks.longestLoss)
        assertEquals(0, streaks.current.length)
    }

    @Test
    fun `近七天每日净额补零且按时间升序`() {
        val now = System.currentTimeMillis()
        val today = startOfDay(now)
        val day = 24L * 60 * 60 * 1000
        val rows = listOf(
            entry(net = 100, time = today + 60_000),
            entry(net = -40, time = today + 120_000),
            entry(net = 300, time = today - day + 60_000),
            // 三十天前的记录不该混进七天的窗口。
            entry(net = 9_000, time = today - 30 * day),
        )
        val days = dailyNets(rows, now, 7)
        assertEquals(7, days.size)
        assertEquals(today, days.last().dayStart)
        assertEquals(60, days.last().net)
        assertEquals(2, days.last().rounds)
        assertEquals(300, days[5].net)
        assertEquals(0, days[0].net)
        assertEquals(0, days[0].rounds)
        assertEquals(360, days.sumOf { it.net })
    }

    @Test
    fun `日柱标签用今天昨天和月日`() {
        val now = System.currentTimeMillis()
        val today = startOfDay(now)
        val day = 24L * 60 * 60 * 1000
        assertEquals("今天", dayLabel(today, now))
        assertEquals("昨天", dayLabel(startOfDay(today - day), now))
        assertTrue(dayLabel(startOfDay(today - 5 * day), now).contains("/"))
    }

    @Test
    fun `玩法排行按净额从高到低`() {
        val rows = listOf(
            entry(source = LedgerSource.SLOT, net = -800),
            entry(source = LedgerSource.BACCARAT, net = 500),
            entry(source = LedgerSource.ROULETTE, net = 0),
        )
        assertEquals(
            listOf(LedgerSource.BACCARAT, LedgerSource.ROULETTE, LedgerSource.SLOT),
            ranking(rows).map { it.first },
        )
    }

    @Test
    fun `流水按日期分组且日期从新到旧`() {
        val now = System.currentTimeMillis()
        val today = startOfDay(now)
        val day = 24L * 60 * 60 * 1000
        val rows = listOf(
            entry(net = 100, time = today + 60_000),
            entry(net = -50, time = today + 3_600_000),
            entry(net = 300, time = today - day + 60_000),
        )
        val days = ledgerDays(rows)
        assertEquals(2, days.size)
        assertEquals(today, days[0].dayStart)
        assertEquals(50, days[0].net)
        assertEquals(2, days[0].rounds)
        // 同一天里从晚到早，最新的一局排在最上面。
        assertEquals(today + 3_600_000, days[0].entries[0].timeMillis)
        assertEquals(today, days[1].dayStart + day)
        assertEquals(300, days[1].net)
        assertTrue(ledgerDays(emptyList()).isEmpty())
    }

    @Test
    fun `评语按净额给出不同说法`() {
        assertTrue(verdict(emptyList()).contains("还没开过局"))
        assertTrue(verdict(listOf(entry(net = 100))).contains("净赢"))
        assertTrue(verdict(listOf(entry(net = -100))).contains("净输"))
        val flat = verdict(listOf(entry(net = 100), entry(net = -100)))
        assertFalse(flat.contains("净赢"))
        assertFalse(flat.contains("净输"))
    }
}
