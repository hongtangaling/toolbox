package com.al.jmsearcher.tools.entertainment.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class IndexBetTest {

    @Test
    fun `开市期间竞猜结算在今天收盘`() {
        val day = StockMarket.CN.currentOrNextTradingDay(TEST_NOW)
        assertNotNull(day)
        day!!
        assertEquals(beijingDayIndex(TEST_NOW), day.dayIndex)
        assertEquals(beijingClose(day.dayIndex), day.end)
    }

    @Test
    fun `收盘后竞猜顺延到下一交易日`() {
        val afterClose = TEST_NOW + 5 * HOUR + MINUTE
        val day = StockMarket.CN.currentOrNextTradingDay(afterClose)
        assertNotNull(day)
        assertEquals(beijingDayIndex(TEST_NOW) + 1, day!!.dayIndex)
    }

    @Test
    fun `周末竞猜顺延到周一`() {
        val saturday = TEST_NOW + 5 * DAY_MILLIS
        val day = StockMarket.CN.currentOrNextTradingDay(saturday)
        assertNotNull(day)
        assertEquals(beijingDayIndex(TEST_NOW) + 7, day!!.dayIndex)
    }

    @Test
    fun `综合指数是全部品种的等权平均涨跌幅`() {
        val expected = StockAsset.entries.map { it.changePercent(TEST_NOW) }.average()
        assertEquals(expected, simulatedIndexChangePercent(TEST_NOW), 1e-9)
    }

    @Test
    fun `下注校验金币与重复竞猜`() {
        val close = StockMarket.CN.currentOrNextTradingDay(TEST_NOW)!!.end
        val bet = IndexBet(
            dayIndex = beijingDayIndex(TEST_NOW),
            closeTime = close,
            directionUp = true,
            stake = 50,
        )
        val empty = StockState()
        assertTrue("金币不足时不应下注", empty.placeIndexBet(bet, coins = 49) === empty)

        val placed = empty.placeIndexBet(bet, coins = 50)
        assertEquals(bet, placed.activeBet)
        assertTrue(
            "已有等待结算的竞猜时不能再下注",
            placed.placeIndexBet(bet.copy(stake = 10), coins = 100) === placed,
        )
        assertTrue("金额非法时原样返回", empty.placeIndexBet(bet.copy(stake = 0), 100) === empty)
    }

    @Test
    fun `未到收盘时间不结算`() {
        val close = StockMarket.CN.currentOrNextTradingDay(TEST_NOW)!!.end
        val state = StockState(
            activeBet = IndexBet(beijingDayIndex(TEST_NOW), close, true, 50),
        )
        val settlement = state.settleIndexBet(close - 1)
        assertNull(settlement.result)
        assertEquals(0, settlement.cashDelta)
        assertEquals(state, settlement.state)
    }

    @Test
    fun `到收盘时间按综合指数结算`() {
        val close = StockMarket.CN.currentOrNextTradingDay(TEST_NOW)!!.end
        val change = simulatedIndexChangePercent(close)
        val flat = abs(change) < BET_FLAT_THRESHOLD_PERCENT
        val upBet = StockState(
            activeBet = IndexBet(beijingDayIndex(TEST_NOW), close, true, 50),
        )
        val settlement = upBet.settleIndexBet(close)
        val result = settlement.result
        assertNotNull(result)
        result!!
        assertNull("结算后不应再有等待中的竞猜", settlement.state.activeBet)
        assertEquals(change, result.changePercent, 1e-9)
        assertEquals(result.payout, settlement.cashDelta)

        when {
            flat -> {
                assertTrue(result.flat)
                assertEquals(50, result.payout)
                assertEquals(0, settlement.state.betWins)
                assertEquals(0, settlement.state.betLosses)
            }
            change > 0 -> {
                assertTrue("押涨且指数上涨应当命中", result.won)
                assertEquals(100, result.payout)
                assertEquals(1, settlement.state.betWins)
                assertEquals(0, settlement.state.betLosses)
            }
            else -> {
                assertTrue(!result.won)
                assertEquals(0, result.payout)
                assertEquals(0, settlement.state.betWins)
                assertEquals(1, settlement.state.betLosses)
            }
        }
        assertEquals(result, settlement.state.lastBetResult)
    }

    @Test
    fun `押错方向判负且本金不退`() {
        val close = StockMarket.CN.currentOrNextTradingDay(TEST_NOW)!!.end
        val change = simulatedIndexChangePercent(close)
        if (abs(change) < BET_FLAT_THRESHOLD_PERCENT) return
        val state = StockState(
            activeBet = IndexBet(beijingDayIndex(TEST_NOW), close, change < 0, 30),
        )
        val result = state.settleIndexBet(close).result!!
        assertTrue(!result.won && !result.flat)
        assertEquals(0, result.payout)
        assertEquals(1, state.settleIndexBet(close).state.betLosses)
    }

    @Test
    fun `竞猜胜率忽略平局且未结算时为 null`() {
        assertNull(StockState().betWinRate())
        assertEquals(0.75, StockState(betWins = 3, betLosses = 1).betWinRate()!!, 1e-9)
    }

    @Test
    fun `总资产包含等待结算的竞猜本金`() {
        val close = StockMarket.CN.currentOrNextTradingDay(TEST_NOW)!!.end
        val withBet = StockState(
            activeBet = IndexBet(beijingDayIndex(TEST_NOW), close, true, 40),
        )
        assertEquals(
            StockState().totalAssets(100, TEST_NOW) + 40,
            withBet.totalAssets(100, TEST_NOW),
        )
    }

    @Test
    fun `竞猜存档可以往返且兼容旧存档`() {
        val close = StockMarket.CN.currentOrNextTradingDay(TEST_NOW)!!.end
        val state = StockState(
            trades = 2,
            activeBet = IndexBet(beijingDayIndex(TEST_NOW), close, true, 50),
            lastBetResult = IndexBetResult(
                dayIndex = beijingDayIndex(TEST_NOW) - 1,
                directionUp = false,
                stake = 20,
                changePercent = -0.42,
                won = true,
                flat = false,
                payout = 40,
            ),
            betWins = 3,
            betLosses = 1,
        )
        val decoded = decodeStockState(encodeStockState(state))
        assertEquals(state.activeBet, decoded.activeBet)
        assertEquals(state.lastBetResult, decoded.lastBetResult)
        assertEquals(3, decoded.betWins)
        assertEquals(1, decoded.betLosses)

        val legacy = decodeStockState("""{"trades":3}""")
        assertNull(legacy.activeBet)
        assertNull(legacy.lastBetResult)
        assertEquals(0, legacy.betWins)
        assertEquals(0, legacy.betLosses)
    }

    private fun beijingClose(day: Long): Long =
        day * DAY_MILLIS - BEIJING_OFFSET_FOR_TEST + 15 * HOUR

    private companion object {
        /** 2024-01-15 周一 10:00（北京时间），A 股正在交易。 */
        const val TEST_NOW = 1_705_284_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 3_600_000L

        /** 北京时间 = UTC+8。 */
        const val BEIJING_OFFSET_FOR_TEST = 8 * HOUR
    }
}