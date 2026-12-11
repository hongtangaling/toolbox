package com.al.jmsearcher.tools.entertainment.casino

import org.junit.Assert.assertEquals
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
}
