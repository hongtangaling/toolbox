package com.al.jmsearcher.tools.entertainment.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StockModelsTest {

    private val asset = StockAsset.A_QINGSHAN

    @Test
    fun `模拟价格由时间确定且始终为正`() {
        assertEquals(asset.priceAt(TEST_NOW), asset.priceAt(TEST_NOW), 0.0)

        val samples = (0 until 120).map { index ->
            asset.priceAt(TEST_NOW + index * MINUTE)
        }
        assertTrue(samples.all { it > 0.0 })
        assertTrue("价格需要随时间变化", samples.distinct().size > 1)
        assertTrue(samples.all { !it.isNaN() && !it.isInfinite() })
    }

    @Test
    fun `交易时段包含开市午休收盘与周末`() {
        val cn = StockMarket.CN
        assertEquals(MarketPhase.OPEN, cn.statusAt(TEST_NOW).phase)
        assertEquals(MarketPhase.LUNCH, cn.statusAt(TEST_NOW + 2 * HOUR).phase)
        assertEquals(
            "13:00 恢复交易",
            cn.statusAt(TEST_NOW + 2 * HOUR).detail,
        )
        assertEquals(MarketPhase.CLOSED, cn.statusAt(TEST_NOW + 5 * HOUR + 30 * MINUTE).phase)
        assertEquals(
            MarketPhase.WEEKEND,
            cn.statusAt(TEST_NOW + 5 * DAY_MILLIS).phase,
        )
    }

    @Test
    fun `港股午休与美股夜间开市`() {
        // 港股上午 12:00 收盘，下午 13:00 再开。
        assertEquals(
            MarketPhase.LUNCH,
            StockMarket.HK.statusAt(TEST_NOW + 2 * HOUR).phase,
        )
        // 北京时间 22:00 对应美股周一盘。
        assertEquals(
            MarketPhase.OPEN,
            StockMarket.US.statusAt(TEST_NOW + 12 * HOUR).phase,
        )
        assertEquals(
            MarketPhase.OPEN,
            StockMarket.US.statusAt(TEST_NOW + 13 * HOUR).phase,
        )
    }

    @Test
    fun `休市与午休时价格冻结在最近收盘价`() {
        // 15:30 收盘后与深夜 22:00 都停在 15:00 的收盘价。
        assertEquals(
            asset.priceAt(TEST_NOW + 5 * HOUR),
            asset.priceAt(TEST_NOW + 12 * HOUR),
            0.0,
        )
        // 周六与周五收盘价一致。
        assertEquals(
            asset.priceAt(TEST_NOW + 4 * DAY_MILLIS + 5 * HOUR),
            asset.priceAt(TEST_NOW + 5 * DAY_MILLIS),
            0.0,
        )
        // 午休 12:00 与 12:30 都停在 11:30 的上午收盘价。
        assertEquals(
            asset.priceAt(TEST_NOW + 2 * HOUR),
            asset.priceAt(TEST_NOW + 2 * HOUR + 30 * MINUTE),
            0.0,
        )
    }

    @Test
    fun `涨跌幅限制在昨收的涨跌停区间内`() {
        val limited = StockAsset.entries.filter { it.dailyLimit > 0.0 }
        assertTrue(limited.isNotEmpty())

        val times = buildList {
            for (day in 0L..4L) {
                add(dayAt(day, 10, 0))
                add(dayAt(day, 11, 0))
                add(dayAt(day, 14, 0))
            }
            add(dayAt(0L, 15, 0))
        }
        limited.forEach { item ->
            val epsilon = if (item.category == AssetCategory.BOND) 0.002 else 0.02
            times.forEach { time ->
                val previous = item.previousClosePrice(time)
                val price = item.priceAt(time)
                assertTrue(
                    "${item.id} 超过涨停",
                    price <= previous * (1.0 + item.dailyLimit) + epsilon,
                )
                assertTrue(
                    "${item.id} 跌破跌停",
                    price >= previous * (1.0 - item.dailyLimit) - epsilon,
                )
            }
        }

        assertEquals(0.10, StockAsset.A_QINGSHAN.dailyLimit, 0.0)
        assertEquals(0.20, StockAsset.STAR_CHIP.dailyLimit, 0.0)
        assertEquals(0.20, StockAsset.CB_SPRING.dailyLimit, 0.0)
        assertEquals(0.0, StockAsset.HK_HARBOR.dailyLimit, 0.0)
        assertEquals(0.0, StockAsset.US_LIGHTHOUSE.dailyLimit, 0.0)
        assertEquals(0.0, StockAsset.FU_OIL.dailyLimit, 0.0)
    }

    @Test
    fun `昨收与涨跌幅按上一交易日收盘计算`() {
        val previous = asset.previousClosePrice(TEST_NOW)
        assertTrue(previous > 0.0)
        val expected = (asset.priceAt(TEST_NOW) - previous) / previous * 100.0
        assertEquals(expected, asset.changePercent(TEST_NOW), 1e-9)
    }

    @Test
    fun `T加一品种当天买入不能卖出次日解锁`() {
        val bought = StockState()
            .buy(asset, quantity = 10, price = 20.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
        assertEquals(0, bought.holding(asset)?.sellable(asset, beijingDayIndex(TEST_NOW)))

        val sameDay = bought.sell(asset, quantity = 1, price = 21.0, timeMillis = TEST_NOW + HOUR)
        assertFalse(sameDay.executed)

        val nextDay = bought.sell(asset, quantity = 1, price = 21.0, timeMillis = NEXT_DAY)
        assertTrue(nextDay.executed)
        assertEquals(9, nextDay.state.quantity(asset))
    }

    @Test
    fun `T加零品种当天可以卖出`() {
        listOf(
            StockAsset.QDII_TECH,
            StockAsset.CB_SPRING,
            StockAsset.HK_HARBOR,
            StockAsset.AU_GOLD,
        ).forEach { item ->
            val bought = StockState()
                .buy(item, quantity = 5, price = 10.0, availableCoins = 1_000, timeMillis = TEST_NOW)
                .state
            val sold = bought.sell(item, quantity = 5, price = 10.0, timeMillis = TEST_NOW + HOUR)
            assertTrue("${item.id} 应该支持 T+0", sold.executed)
            assertNull(sold.state.holding(item))
        }
    }

    @Test
    fun `卖出A股收印花税而基金不收`() {
        val stockBought = StockState()
            .buy(
                asset,
                quantity = 100,
                price = 100.0,
                availableCoins = 20_000,
                timeMillis = TEST_NOW,
            )
            .state
        val stockSold = stockBought.sell(asset, quantity = 100, price = 100.0, timeMillis = NEXT_DAY)
        // 成交 10,000：佣金 10、印花税 5，实际到账 9,985。
        assertEquals(9_985, stockSold.coinDelta)
        val sellRecord = stockSold.state.history.first()
        assertEquals(10_000, sellRecord.amount)
        assertEquals(10, sellRecord.fee)
        assertEquals(5, sellRecord.tax)
        assertEquals(-15, stockSold.state.realizedCoins)

        val etf = StockAsset.ETF_300
        val etfBought = StockState()
            .buy(etf, quantity = 100, price = 40.0, availableCoins = 10_000, timeMillis = TEST_NOW)
            .state
        val etfSold = etfBought.sell(etf, quantity = 100, price = 40.0, timeMillis = NEXT_DAY)
        // 基金卖出不收印花税：4,000 - 4 = 3,996。
        assertEquals(3_996, etfSold.coinDelta)
        assertEquals(0, etfSold.state.history.first().tax)
    }

    @Test
    fun `买入佣金按千分之一四舍五入`() {
        assertEquals(0, tradeFee(100))
        assertEquals(0, tradeFee(499))
        assertEquals(1, tradeFee(1_000))
        assertEquals(10, tradeFee(10_000))
        assertEquals(0, tradeFee(-5))
        assertEquals(1, stampDuty(1_000))
        assertEquals(5, stampDuty(10_000))
    }

    @Test
    fun `买入扣款并记录持仓与平均成本`() {
        val result = StockState().buy(
            asset,
            quantity = 5,
            price = 20.0,
            availableCoins = 200,
            timeMillis = TEST_NOW,
        )
        assertTrue(result.executed)
        assertEquals(-100, result.coinDelta)
        assertEquals(5, result.quantity)

        val holding = result.state.holding(asset)
        assertEquals(5, holding?.quantity)
        assertEquals(20.0, holding?.avgPrice ?: 0.0, 0.0)
        assertEquals(1, result.state.trades)
        assertEquals(100, result.state.costBasis())
        assertEquals(1, result.state.history.size)
        assertTrue(result.state.history.first().isBuy)
        assertEquals(0, result.state.history.first().fee)
    }

    @Test
    fun `分批买入按数量加权平均成本`() {
        val first = StockState()
            .buy(asset, quantity = 2, price = 10.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
        val second = first
            .buy(asset, quantity = 2, price = 20.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
        assertEquals(4, second.quantity(asset))
        assertEquals(15.0, second.holding(asset)?.avgPrice ?: 0.0, 0.0)
        assertEquals(60, second.costBasis())
        assertEquals(4, second.holding(asset)?.todayBought ?: -1)
    }

    @Test
    fun `资金不足时买入不产生任何变化`() {
        val result = StockState().buy(
            asset,
            quantity = 5,
            price = 20.0,
            availableCoins = 99,
            timeMillis = TEST_NOW,
        )
        assertFalse(result.executed)
        assertEquals(StockState(), result.state)
        assertEquals(0, result.coinDelta)
        assertEquals(0, result.quantity)
    }

    @Test
    fun `买满不会超过可用资金`() {
        assertEquals(10, asset.maxBuyQuantity(200, 20.0))
        assertEquals(0, asset.maxBuyQuantity(19, 20.0))
        // 50 股需要 1000 金币，再加 1 金币手续费，所以只能买 49 股。
        assertEquals(49, asset.maxBuyQuantity(1_000, 20.0))
    }

    @Test
    fun `卖出部分持仓结算到账并累计已实现盈亏`() {
        val bought = StockState()
            .buy(asset, quantity = 5, price = 20.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
        val result = bought.sell(asset, quantity = 2, price = 24.0, timeMillis = NEXT_DAY)
        assertTrue(result.executed)
        // 成本 40，浮动盈利 8，合计 48。
        assertEquals(48, result.coinDelta)
        assertEquals(3, result.state.quantity(asset))
        assertEquals(8, result.state.realizedCoins)
        assertTrue(result.state.realizedCoins > 0)
    }

    @Test
    fun `全部卖出后清空持仓`() {
        val bought = StockState()
            .buy(asset, quantity = 5, price = 20.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
        val result = bought.sell(asset, quantity = 99, price = 24.0, timeMillis = NEXT_DAY)
        assertEquals(5, result.quantity)
        assertEquals(120, result.coinDelta)
        assertNull(result.state.holding(asset))
        assertTrue(result.state.holdings.isEmpty())
        assertEquals(20, result.state.realizedCoins)
    }

    @Test
    fun `没有持仓时不能卖出`() {
        val result = StockState().sell(asset, quantity = 1, price = 20.0, timeMillis = TEST_NOW)
        assertFalse(result.executed)
        assertEquals(0, result.coinDelta)
    }

    @Test
    fun `成交记录新的在前且最多保留五十笔`() {
        var state = StockState()
        repeat(55) { index ->
            state = state.buy(
                asset,
                quantity = 1,
                price = 1.0,
                availableCoins = 10_000,
                timeMillis = TEST_NOW + index * MINUTE,
            ).state
        }
        assertEquals(55, state.trades)
        assertEquals(MAX_TRADE_HISTORY, state.history.size)
        assertEquals(TEST_NOW + 54 * MINUTE, state.history.first().timeMillis)
        assertTrue(state.history.all { it.isBuy })
    }

    @Test
    fun `今日盈亏按持仓相对昨收的变化计算`() {
        val state = StockState()
            .buy(asset, quantity = 10, price = 20.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
        val holding = state.holding(asset)!!
        val expected = holding.marketValue(asset, asset.priceAt(TEST_NOW)) -
            holding.marketValue(asset, asset.previousClosePrice(TEST_NOW))
        assertEquals(expected, state.dayPnl(TEST_NOW))
    }

    @Test
    fun `当日行情统计包含今开最高最低`() {
        val stats = asset.dayStats(TEST_NOW + HOUR)
        assertTrue(stats.prevClose > 0.0)
        assertTrue(stats.high >= stats.low)
        assertTrue(stats.high >= stats.open)
        assertTrue(stats.low <= stats.open)
        val current = asset.priceAt(TEST_NOW + HOUR)
        assertTrue(current in stats.low..stats.high)
        assertTrue(stats.amplitudePercent >= 0.0)
    }

    @Test
    fun `最近交易日按北京时间跳过周末`() {
        val days = StockMarket.CN.recentTradingDays(TEST_NOW, 10)
        assertEquals(10, days.size)
        assertEquals(beijingDayIndex(TEST_NOW), days.last().dayIndex)
        days.forEach { day ->
            val weekday = Math.floorMod(day.dayIndex + 3L, 7L).toInt()
            assertTrue("交易日不能落在周末", weekday < 5)
            assertTrue(day.start <= day.end)
            assertTrue(day.previousClose < day.start)
        }
        assertTrue(days.zipWithNext().all { (a, b) -> a.dayIndex < b.dayIndex })
    }

    @Test
    fun `日K包含完整的高低开盘收盘且当前收盘等于现价`() {
        val bars = asset.dailyBars(TEST_NOW, 10)
        assertEquals(10, bars.size)
        bars.forEach { bar ->
            assertTrue(bar.high >= bar.open)
            assertTrue(bar.high >= bar.close)
            assertTrue(bar.low <= bar.open)
            assertTrue(bar.low <= bar.close)
            assertTrue(bar.low <= bar.high)
        }
        assertEquals(asset.priceAt(TEST_NOW), bars.last().close, 0.0)
        // 已经收盘的历史日 K 不随当前时间变化。
        val later = asset.dailyBars(TEST_NOW + HOUR, 10)
        assertEquals(bars.dropLast(1), later.dropLast(1))
    }

    @Test
    fun `周K由日K聚合且区间有效`() {
        val weeks = asset.weeklyBars(TEST_NOW, 4)
        assertEquals(4, weeks.size)
        weeks.forEach { bar ->
            assertTrue(bar.high >= bar.low)
            assertTrue(bar.high >= maxOf(bar.open, bar.close))
            assertTrue(bar.low <= minOf(bar.open, bar.close))
        }
        assertTrue(weeks.zipWithNext().all { (a, b) -> a.dayIndex < b.dayIndex })
        assertTrue(asset.weeklyBars(TEST_NOW, 0).isEmpty())
        assertTrue(asset.dailyBars(TEST_NOW, 0).isEmpty())
    }

    @Test
    fun `期货只占用三分之一保证金但盈亏按三倍计算`() {
        val oil = StockAsset.FU_OIL
        assertEquals(3, oil.leverage)
        assertEquals(20, oil.buyCost(1, 60.0))

        val state = StockState()
            .buy(oil, quantity = 1, price = 60.0, availableCoins = 100, timeMillis = TEST_NOW)
            .state
        val holding = state.holding(oil)!!
        assertEquals(20, holding.costBasis(oil))
        // 价格从 60 涨到 66：保证金 20 + 盈利 6 × 3 = 38。
        assertEquals(38, holding.marketValue(oil, 66.0))
        assertEquals(18, holding.unrealizedPnl(oil, 66.0))
    }

    @Test
    fun `期货亏损最多亏光保证金`() {
        val oil = StockAsset.FU_OIL
        val holding = StockState()
            .buy(oil, quantity = 1, price = 60.0, availableCoins = 100, timeMillis = TEST_NOW)
            .state
            .holding(oil)!!
        // 跌到 39：亏损 21 × 3 = 63，但最多只亏掉 20 保证金。
        assertEquals(-20, holding.unrealizedPnl(oil, 39.0))
        assertEquals(0, holding.marketValue(oil, 39.0))

        val liquidated = StockState().buy(
            oil,
            quantity = 1,
            price = 60.0,
            availableCoins = 100,
            timeMillis = TEST_NOW,
        ).state.sell(oil, quantity = 1, price = 39.0, timeMillis = TEST_NOW + HOUR)
        assertEquals(0, liquidated.coinDelta)
        assertEquals(-20, liquidated.state.realizedCoins)
        assertTrue(liquidated.state.holdings.isEmpty())
    }

    @Test
    fun `存档编码解码保持一致`() {
        val state = StockState()
            .buy(asset, quantity = 3, price = 20.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
            .sell(asset, quantity = 1, price = 22.0, timeMillis = NEXT_DAY)
            .state
        val restored = decodeStockState(encodeStockState(state))
        assertEquals(state, restored)
        assertEquals(2, restored.history.size)
        assertFalse(restored.history.first().isBuy)
        assertEquals(beijingDayIndex(NEXT_DAY), restored.holding(asset)?.boughtDay ?: 0L)
    }

    @Test
    fun `损坏的存档回退到空仓`() {
        assertEquals(StockState(), decodeStockState("not json"))
        assertEquals(StockState(), decodeStockState(null))
        assertEquals(StockState(), decodeStockState(""))

        val invalid = decodeStockState(
            """{"trades":-3,"realizedCoins":5,"holdings":[""" +
                """{"asset":"unknown","quantity":5,"avgPrice":1.0},""" +
                """{"asset":"a_qingshan","quantity":-1,"avgPrice":2.0}],""" +
                """"history":[{"asset":"unknown","quantity":1,"price":1.0}]}""",
        )
        assertEquals(0, invalid.trades)
        assertTrue(invalid.holdings.isEmpty())
        assertTrue(invalid.history.isEmpty())
    }

    @Test
    fun `品种覆盖各个类别且代码唯一`() {
        val ids = StockAsset.entries.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        AssetCategory.entries.forEach { category ->
            assertTrue(
                "缺少${category.label}类品种",
                StockAsset.entries.any { it.category == category },
            )
        }
        assertTrue(StockAsset.entries.any { it.leverage > 1 })
        assertNull(StockAsset.fromId("unknown"))
        assertEquals(StockAsset.ETF_300, StockAsset.fromId("etf300"))
    }

    @Test
    fun `价格与金额格式化`() {
        assertEquals("18.60", formatPrice(18.6))
        assertEquals("118.200", StockAsset.CB_SPRING.priceText(118.2))
        assertEquals("18.60", StockAsset.A_QINGSHAN.priceText(18.6))
        assertEquals("+1.23%", formatPercent(1.234))
        assertEquals("-0.80%", formatPercent(-0.8))
        assertEquals("2.50%", formatUnsignedPercent(2.5))
        assertEquals("+5", formatSignedCoins(5))
        assertEquals("-7", formatSignedCoins(-7))
        assertEquals("0", formatSignedCoins(0))
        assertEquals("12,345", formatCoins(12_345))
        assertEquals("10:00", formatClock(TEST_NOW))
        assertEquals("1 小时 30 分", formatCountdown(90 * MINUTE))
        assertEquals("0 分钟", formatCountdown(0))
        assertEquals("1 天 2 小时", formatCountdown((24 + 2) * 60 * MINUTE))
    }

    private companion object {
        /** 2024-01-15 周一 10:00（北京时间），A 股正在交易。 */
        val TEST_NOW = 1_705_284_000_000L
        val NEXT_DAY = TEST_NOW + DAY_MILLIS
        val MINUTE = 60_000L
        val HOUR = 3_600_000L

        /** 以周一 10:00 为基准取第 [day] 天的 [hour]:[minute]。 */
        fun dayAt(day: Long, hour: Int, minute: Int): Long =
            TEST_NOW + day * DAY_MILLIS +
                (hour - 10) * HOUR +
                minute * MINUTE
    }
}