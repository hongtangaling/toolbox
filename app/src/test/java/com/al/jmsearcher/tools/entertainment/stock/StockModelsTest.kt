package com.al.jmsearcher.tools.entertainment.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToInt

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
    fun `买入佣金按千分之一四舍五入且最低一金币`() {
        assertEquals(1, tradeFee(100))
        assertEquals(1, tradeFee(499))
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
        assertEquals(-101, result.coinDelta)
        assertEquals(5, result.quantity)

        val holding = result.state.holding(asset)
        assertEquals(5, holding?.quantity)
        assertEquals(20.0, holding?.avgPrice ?: 0.0, 0.0)
        assertEquals(1, result.state.trades)
        assertEquals(100, result.state.costBasis())
        assertEquals(1, result.state.history.size)
        assertTrue(result.state.history.first().isBuy)
        assertEquals(1, result.state.history.first().fee)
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
    fun `买满不会超过可用资金并按整手取整`() {
        // A 股一手 100 股：200 金币连一手都不够。
        assertEquals(0, asset.maxBuyQuantity(200, 20.0))
        assertEquals(0, asset.maxBuyQuantity(19, 20.0))
        // 2500 金币够买 1 手（2000 + 2 佣金），但不够 2 手。
        assertEquals(100, asset.maxBuyQuantity(2_500, 20.0))
        // 20000 金币最多 9 手（18000 + 18 佣金），第 10 手超出可用资金。
        assertEquals(900, asset.maxBuyQuantity(20_000, 20.0))
    }

    @Test
    fun `不同品种按各自的整手规则买入`() {
        // A 股、B 股、场内基金与 REITs 每手 100，可转债每手 10。
        assertEquals(100, asset.lotSize)
        assertEquals(100, StockAsset.B_SH_CLOUD.lotSize)
        assertEquals(100, StockAsset.ETF_300.lotSize)
        assertEquals(100, StockAsset.AU_GOLD.lotSize)
        assertEquals(100, StockAsset.REIT_PARK.lotSize)
        assertEquals(10, StockAsset.CB_SPRING.lotSize)
        assertEquals(1, StockAsset.US_LIGHTHOUSE.lotSize)

        assertEquals(100, asset.normalizeBuyQuantity(199))
        assertFalse(asset.isValidBuyQuantity(199))
        assertTrue(asset.isValidBuyQuantity(200))
        assertEquals(0, asset.normalizeBuyQuantity(99))

        // 科创板 200 股起买，之后 1 股递增。
        assertEquals(200, StockAsset.STAR_CHIP.minBuyQuantity)
        assertTrue(StockAsset.STAR_CHIP.isValidBuyQuantity(250))
        assertFalse(StockAsset.STAR_CHIP.isValidBuyQuantity(150))
        assertFalse(StockAsset.STAR_CHIP.isValidBuyQuantity(0))

        // 融券卖出的「最多」同样按整手取整。
        assertEquals(1_000, asset.maxShortQuantity(10_000, 20.0))
    }

    @Test
    fun `卖出部分持仓结算到账并累计已实现盈亏`() {
        val bought = StockState()
            .buy(asset, quantity = 5, price = 20.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
        val result = bought.sell(asset, quantity = 2, price = 24.0, timeMillis = NEXT_DAY)
        assertTrue(result.executed)
        // 成本 40，浮动盈利 8，扣 1 金币佣金后到账 47。
        assertEquals(47, result.coinDelta)
        assertEquals(3, result.state.quantity(asset))
        assertEquals(7, result.state.realizedCoins)
        assertTrue(result.state.realizedCoins > 0)
    }

    @Test
    fun `全部卖出后清空持仓`() {
        val bought = StockState()
            .buy(asset, quantity = 5, price = 20.0, availableCoins = 1_000, timeMillis = TEST_NOW)
            .state
        val result = bought.sell(asset, quantity = 99, price = 24.0, timeMillis = NEXT_DAY)
        assertEquals(5, result.quantity)
        assertEquals(119, result.coinDelta)
        assertNull(result.state.holding(asset))
        assertTrue(result.state.holdings.isEmpty())
        assertEquals(19, result.state.realizedCoins)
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
        assertEquals(21, oil.buyCost(1, 60.0))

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
    fun `限价买入触及卖一后按盘口价成交并退回差额`() {
        val current = asset.priceAt(TEST_NOW)
        val ask = asset.orderBook(TEST_NOW)!!.bestAsk
        val limitPrice = current + 5.0
        val frozen = asset.buyCost(10, limitPrice)
        val settlement = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = 10,
                    limitPrice = limitPrice,
                    frozenCoins = frozen,
                ),
            ),
        ).matchOrders(TEST_NOW)

        assertTrue(settlement.changed)
        assertTrue(settlement.state.orders.isEmpty())
        assertEquals(10, settlement.state.quantity(asset))
        val fill = settlement.fills.single()
        assertEquals(ask, fill.price, 0.0)
        assertTrue("限价单应按盘口价成交，不高于委托价", fill.price <= limitPrice)
        assertEquals(frozen - asset.buyCost(10, fill.price), settlement.cashDelta)
        assertTrue(settlement.cashDelta > 0)
    }

    @Test
    fun `限价卖出触及委托价后成交并到账`() {
        val bought = StockState()
            .buy(asset, quantity = 10, price = 20.0, availableCoins = 10_000, timeMillis = TEST_NOW - DAY_MILLIS)
            .state
        val current = asset.priceAt(TEST_NOW)
        val settlement = bought.copy(
            orders = listOf(
                order(
                    isBuy = false,
                    quantity = 10,
                    limitPrice = (current - 1.0).coerceAtLeast(0.01),
                ),
            ),
        ).matchOrders(TEST_NOW)

        assertTrue(settlement.changed)
        assertTrue(settlement.state.holdings.isEmpty())
        val fill = settlement.fills.single()
        assertEquals(10, fill.quantity)
        assertEquals(current, fill.price, 0.0)
        assertTrue(settlement.cashDelta > 0)
    }

    @Test
    fun `限价买入未触价在收盘后自动撤单并退回冻结金币`() {
        val frozen = asset.buyCost(5, 1.0)
        val settlement = StockState(
            orders = listOf(
                order(isBuy = true, quantity = 5, limitPrice = 1.0, frozenCoins = frozen),
            ),
        ).matchOrders(dayAt(0, 15, 30))

        assertTrue(settlement.fills.isEmpty())
        assertEquals(1, settlement.expired.size)
        assertTrue(settlement.state.orders.isEmpty())
        assertEquals(frozen, settlement.cashDelta)
    }

    @Test
    fun `限价卖出数量超过可卖时只成交可卖部分`() {
        val bought = StockState()
            .buy(asset, quantity = 3, price = 20.0, availableCoins = 10_000, timeMillis = TEST_NOW - DAY_MILLIS)
            .state
        val settlement = bought.copy(
            orders = listOf(order(isBuy = false, quantity = 10, limitPrice = 0.01)),
        ).matchOrders(TEST_NOW)

        assertEquals(3, settlement.fills.single().quantity)
        assertTrue(settlement.state.holdings.isEmpty())
    }

    @Test
    fun `补算离开期间的行情可以成交限价单`() {
        val limitPrice = asset.previousClosePrice(TEST_NOW) * (1.0 + asset.dailyLimit)
        val frozen = asset.buyCost(10, limitPrice)
        val settlement = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = 10,
                    limitPrice = limitPrice,
                    frozenCoins = frozen,
                ),
            ),
        ).matchOrders(TEST_NOW + 5 * MINUTE, backfill = true)

        assertEquals(10, settlement.state.quantity(asset))
        assertTrue(settlement.fills.single().timeMillis <= TEST_NOW + 5 * MINUTE)
    }

    @Test
    fun `大额限价买入按盘口深度分批成交并保留剩余委托`() {
        val book = asset.orderBook(TEST_NOW)!!
        val depth = book.asks.sumOf { it.quantity }
        val quantity = depth + 50
        val limitPrice = asset.priceAt(TEST_NOW) + 5.0
        val frozen = asset.buyCost(quantity, limitPrice)
        val settlement = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = quantity,
                    limitPrice = limitPrice,
                    frozenCoins = frozen,
                ),
            ),
        ).matchOrders(TEST_NOW)

        val fill = settlement.fills.single()
        assertEquals("只能吃下当前五档的挂单量", depth, fill.quantity)
        assertEquals(50, fill.remaining)
        assertEquals(depth, settlement.state.quantity(asset))
        assertTrue("成交价不应高于委托价", fill.price <= limitPrice + 1e-9)

        val rest = settlement.state.orders.single()
        assertEquals(50, rest.quantity)
        assertEquals(TEST_NOW, rest.lastFillAt)
        val frozenUsed = (frozen.toDouble() * depth / quantity).roundToInt()
        assertEquals(frozen - frozenUsed, rest.frozenCoins)
    }

    @Test
    fun `同一份盘口快照不会重复吃单等到下一份快照再成交`() {
        val book = asset.orderBook(TEST_NOW)!!
        val depth = book.asks.sumOf { it.quantity }
        val quantity = depth + 50
        val limitPrice = maxOf(
            asset.priceAt(TEST_NOW),
            asset.priceAt(TEST_NOW + 5 * MINUTE),
        ) + 5.0
        val frozen = asset.buyCost(quantity, limitPrice)
        val first = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = quantity,
                    limitPrice = limitPrice,
                    frozenCoins = frozen,
                ),
            ),
        ).matchOrders(TEST_NOW)
        assertEquals(50, first.state.orders.single().quantity)

        // 同一份 5 分钟快照里的挂单已经被吃过，不能重复成交。
        val sameSlot = first.state.matchOrders(TEST_NOW + MINUTE)
        assertTrue(sameSlot.fills.isEmpty())
        assertEquals(50, sameSlot.state.orders.single().quantity)

        // 进入下一份快照后，剩余委托继续吃新挂出来的单。
        val nextSlot = first.state.matchOrders(TEST_NOW + 5 * MINUTE)
        assertFalse(nextSlot.fills.isEmpty())
        assertTrue(nextSlot.state.orders.isEmpty())
        assertEquals(quantity, nextSlot.state.quantity(asset))
    }

    @Test
    fun `部分成交后到期只退回剩余冻结资金`() {
        val book = asset.orderBook(TEST_NOW)!!
        val depth = book.asks.sumOf { it.quantity }
        val quantity = depth + 50
        val limitPrice = asset.priceAt(TEST_NOW) + 5.0
        val frozen = asset.buyCost(quantity, limitPrice)
        val first = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = quantity,
                    limitPrice = limitPrice,
                    frozenCoins = frozen,
                ),
            ),
        ).matchOrders(TEST_NOW)
        val rest = first.state.orders.single()

        val expired = first.state.matchOrders(dayAt(0, 15, 30))
        assertTrue(expired.fills.isEmpty())
        assertEquals(1, expired.expired.size)
        assertTrue(expired.state.orders.isEmpty())
        assertEquals(rest.frozenCoins, expired.cashDelta)
    }

    @Test
    fun `大额限价卖出按买盘深度分批成交`() {
        val book = asset.orderBook(TEST_NOW)!!
        val depth = book.bids.sumOf { it.quantity }
        val held = depth + 1_000
        val settlement = StockState(
            holdings = mapOf(
                asset.id to StockHolding(
                    assetId = asset.id,
                    quantity = held,
                    avgPrice = 18.0,
                    boughtDay = TEST_NOW - DAY_MILLIS,
                    openedDay = TEST_NOW - DAY_MILLIS,
                ),
            ),
            orders = listOf(
                order(isBuy = false, quantity = depth + 100, limitPrice = 0.01),
            ),
        ).matchOrders(TEST_NOW)

        val fill = settlement.fills.single()
        assertEquals(depth, fill.quantity)
        assertEquals(100, fill.remaining)
        assertEquals(held - depth, settlement.state.quantity(asset))
        assertEquals(100, settlement.state.orders.single().quantity)
    }

    @Test
    fun `限价委托有效期按交易日收盘计算`() {
        assertEquals(dayAt(0, 15, 0), StockMarket.CN.orderValidUntil(TEST_NOW))
        assertEquals(dayAt(1, 15, 0), StockMarket.CN.orderValidUntil(dayAt(0, 16, 0)))
        assertEquals(dayAt(7, 15, 0), StockMarket.CN.orderValidUntil(dayAt(5, 10, 0)))
        assertEquals(dayAt(1, 4, 0), StockMarket.US.orderValidUntil(TEST_NOW))
    }

    @Test
    fun `限价委托随存档一起保存`() {
        val order = order(
            isBuy = true,
            quantity = 4,
            limitPrice = 19.0,
            frozenCoins = asset.buyCost(4, 19.0),
        )
        val state = StockState(orders = listOf(order))
        val restored = decodeStockState(encodeStockState(state))
        assertEquals(state, restored)
        assertEquals(order, restored.orders.single())
    }

    @Test
    fun `条件委托随存档一起保存`() {
        val trigger = asset.priceAt(TEST_NOW) * 0.95
        val conditional = order(
            isBuy = false,
            quantity = 10,
            limitPrice = trigger,
            triggerPrice = trigger,
            triggerAbove = false,
            triggeredAt = TEST_NOW,
        )
        val restored = decodeStockState(
            encodeStockState(StockState(orders = listOf(conditional))),
        )
        assertEquals(conditional, restored.orders.single())
        assertTrue(restored.orders.single().isConditional)
    }

    @Test
    fun `条件单跌到触发价后按买一市价卖出`() {
        val bought = StockState()
            .buy(asset, quantity = 10, price = 20.0, availableCoins = 10_000,
                timeMillis = TEST_NOW - DAY_MILLIS)
            .state
        val current = asset.priceAt(TEST_NOW)
        val bid = asset.orderBook(TEST_NOW)!!.bids.first { it.quantity > 0 }.price
        val trigger = current + 0.01
        val settlement = bought.copy(
            orders = listOf(
                order(
                    isBuy = false,
                    quantity = 10,
                    limitPrice = trigger,
                    triggerPrice = trigger,
                    triggerAbove = false,
                ),
            ),
        ).matchOrders(TEST_NOW)

        assertTrue(settlement.changed)
        assertTrue(settlement.state.orders.isEmpty())
        assertEquals(0, settlement.state.quantity(asset))
        val triggered = settlement.triggers.single()
        assertFalse(triggered.isBuy)
        assertEquals(10, triggered.quantity)
        assertEquals(trigger, triggered.triggerPrice, 1e-9)
        assertEquals(bid, triggered.fillPrice, 1e-9)
    }

    @Test
    fun `条件单涨到触发价后按卖一市价买入并退回多冻结资金`() {
        val current = asset.priceAt(TEST_NOW)
        val ask = asset.orderBook(TEST_NOW)!!.asks.first { it.quantity > 0 }.price
        val trigger = (current - 0.01).coerceAtLeast(asset.tickSize)
        val upper = asset.previousClosePrice(TEST_NOW) * (1.0 + asset.dailyLimit)
        val frozen = asset.buyCost(10, upper)
        val settlement = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = 10,
                    limitPrice = trigger,
                    frozenCoins = frozen,
                    triggerPrice = trigger,
                    triggerAbove = true,
                ),
            ),
        ).matchOrders(TEST_NOW)

        assertTrue(settlement.changed)
        assertEquals(10, settlement.state.quantity(asset))
        assertTrue(settlement.state.orders.isEmpty())
        val triggered = settlement.triggers.single()
        assertTrue(triggered.isBuy)
        assertEquals(ask, triggered.fillPrice, 1e-9)
        assertEquals(frozen - asset.buyCost(10, ask), settlement.cashDelta)
        assertTrue(settlement.cashDelta > 0)
    }

    @Test
    fun `条件单收盘仍未触发自动撤单并退回冻结资金`() {
        val current = asset.priceAt(TEST_NOW)
        val trigger = (current * 0.5).coerceAtLeast(asset.tickSize)
        val frozen = asset.buyCost(10, current * 1.1)
        val settlement = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = 10,
                    limitPrice = trigger,
                    frozenCoins = frozen,
                    triggerPrice = trigger,
                    triggerAbove = false,
                ),
            ),
        ).matchOrders(dayAt(0, 15, 30))

        assertTrue(settlement.changed)
        assertTrue(settlement.triggers.isEmpty())
        assertEquals(1, settlement.expired.size)
        assertEquals(frozen, settlement.cashDelta)
        assertTrue(settlement.state.orders.isEmpty())
    }

    @Test
    fun `条件单触发后因 T+1 无法成交会在收盘时撤单`() {
        // 今日买入的持仓当天不能卖，条件单即使触发也无法成交。
        val bought = StockState()
            .buy(asset, quantity = 10, price = 20.0, availableCoins = 10_000,
                timeMillis = TEST_NOW)
            .state
        // 用涨停价作为「跌到」触发价，当日行情必然满足。
        val trigger = asset.previousClosePrice(TEST_NOW) * (1.0 + asset.dailyLimit)
        val conditional = order(
            isBuy = false,
            quantity = 10,
            limitPrice = trigger,
            triggerPrice = trigger,
            triggerAbove = false,
        )
        val triggered = bought.copy(orders = listOf(conditional))
            .matchOrders(TEST_NOW + 5 * MINUTE, backfill = true)
        assertTrue(triggered.triggers.isEmpty())
        assertEquals(1, triggered.state.orders.size)
        assertTrue(triggered.state.orders.single().triggeredAt > 0L)

        val closed = triggered.state.matchOrders(dayAt(0, 15, 30))
        assertTrue(closed.state.orders.isEmpty())
        assertEquals(1, closed.expired.size)
    }

    @Test
    fun `离开应用期间条件单触及触发价也会补算成交`() {
        val bought = StockState()
            .buy(asset, quantity = 10, price = 20.0, availableCoins = 10_000,
                timeMillis = TEST_NOW - DAY_MILLIS)
            .state
        val later = TEST_NOW + 30 * MINUTE
        // 以半小时后的价格作为「跌到」触发价，回放到该时刻必然满足。
        val trigger = asset.priceAt(later)
        val settlement = bought.copy(
            orders = listOf(
                order(
                    isBuy = false,
                    quantity = 10,
                    limitPrice = trigger,
                    triggerPrice = trigger,
                    triggerAbove = false,
                ),
            ),
        ).matchOrders(later, backfill = true)

        assertTrue(settlement.changed)
        assertEquals(0, settlement.state.quantity(asset))
        val triggered = settlement.triggers.single()
        assertTrue(triggered.timeMillis in (TEST_NOW + MINUTE)..later)
        assertTrue(triggered.fillPrice > 0.0)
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

    @Test
    fun `外汇交易时段覆盖周一早晨到周六早晨`() {
        val fx = StockMarket.FX
        assertEquals(MarketPhase.OPEN, fx.statusAt(TEST_NOW).phase)
        // 周六凌晨仍在周五开始的连续交易时段里。
        assertEquals(
            MarketPhase.OPEN,
            fx.statusAt(TEST_NOW + 4 * DAY_MILLIS + 16 * HOUR).phase,
        )
        assertEquals(
            MarketPhase.WEEKEND,
            fx.statusAt(TEST_NOW + 5 * DAY_MILLIS).phase,
        )
        // 下周一开盘前处于已收盘状态。
        assertEquals(
            MarketPhase.CLOSED,
            fx.statusAt(TEST_NOW + 7 * DAY_MILLIS - 6 * HOUR).phase,
        )
    }

    @Test
    fun `外汇按合约乘数与杠杆计算保证金和盈亏`() {
        val fx = StockAsset.FX_EURUSD
        val price = fx.priceAt(TEST_NOW)
        assertEquals(10, fx.contractSize)
        assertEquals(10, fx.leverage)
        assertEquals((price * 10 * 0.1 * 2).roundToInt(), fx.buyAmount(2, price))

        val bought = StockState().buy(fx, 2, price, 10_000, TEST_NOW)
        assertTrue(bought.executed)
        val holding = bought.state.holding(fx)!!
        assertEquals((price * 2).roundToInt(), holding.costBasis(fx))
        assertEquals(20, holding.unrealizedPnl(fx, price + 0.1))
        assertFalse(fx.tPlusOne)
        assertEquals(0.0, fx.dailyLimit, 0.0)
    }

    @Test
    fun `B股沿用A股交易规则并按金币折算`() {
        val b = StockAsset.B_SH_CLOUD
        assertEquals(StockMarket.CN, b.exchange)
        assertTrue(b.tPlusOne)
        assertEquals(0.10, b.dailyLimit, 0.0)
        assertTrue(b.stampDutyApplicable)
        assertTrue(b.priceAt(TEST_NOW) > 0.0)
    }

    @Test
    fun `期权按内在价值加时间价值定价且到期只剩内在价值`() {
        val call = StockAsset.OPT_CALL_410
        val expiry = call.optionExpiryAt(TEST_NOW)
        assertEquals(dayAt(9, 15, 0), expiry)

        val intrinsicNow = call.optionIntrinsicAt(TEST_NOW)
        assertTrue(call.priceAt(TEST_NOW) >= intrinsicNow)
        assertEquals(intrinsicNow, call.priceAt(expiry), 0.001)

        // 到期后不再接受新开仓。
        assertFalse(StockState().buy(call, 1, 0.1, 10_000, expiry).executed)
    }

    @Test
    fun `期权到期按内在价值自动结算`() {
        val call = StockAsset.OPT_CALL_410
        val expiry = call.optionExpiryAt(TEST_NOW)
        val bought = StockState()
            .buy(call, 2, call.priceAt(TEST_NOW), 10_000, TEST_NOW)
            .state
        assertFalse(bought.settleExpiredOptions(expiry - MINUTE).changed)

        val settlement = bought.settleExpiredOptions(expiry)
        assertTrue(settlement.changed)
        assertTrue(settlement.state.holdings.isEmpty())
        val expected = (call.optionIntrinsicAt(expiry) * 100 * 2).roundToInt()
        assertEquals(expected, settlement.cashDelta)
        assertEquals(2, settlement.expired.single().quantity)
        assertEquals(
            if (expected > 0) "到期行权" else "到期作废",
            settlement.state.history.first().note,
        )
    }

    @Test
    fun `融资买入借款计入负债且卖出优先还款`() {
        val bought = StockState().buyOnMargin(
            asset = asset,
            quantity = 10,
            price = 19.9,
            coins = 100,
            timeMillis = TEST_NOW,
        )
        assertTrue(bought.executed)
        assertEquals(-100, bought.coinDelta)
        assertEquals(100, bought.state.marginDebt)
        assertEquals(10, bought.state.quantity(asset))

        val sold = bought.state.sell(asset, 10, 20.0, NEXT_DAY)
        assertTrue(sold.executed)
        // 卖出 200 金币，扣 1 金币佣金后先还 100 负债，剩 99 到账。
        assertEquals(99, sold.coinDelta)
        assertEquals(0, sold.state.marginDebt)
    }

    @Test
    fun `融资利息按天计入负债`() {
        val state = StockState(
            marginDebt = 1_000,
            marginDay = beijingDayIndex(TEST_NOW),
        )
        assertEquals(0, state.accrueMarginInterest(TEST_NOW + HOUR).interest)

        val settled = state.accrueMarginInterest(TEST_NOW + 3 * DAY_MILLIS)
        assertEquals(2, settled.interest)
        assertEquals(1_002, settled.state.marginDebt)
        assertEquals(beijingDayIndex(TEST_NOW + 3 * DAY_MILLIS), settled.state.marginDay)
    }

    @Test
    fun `融券卖出冻结保证金并随价格下跌盈利`() {
        val sold = StockState().shortSell(asset, 10, 20.0, coins = 1_000, TEST_NOW)
        assertTrue(sold.executed)
        assertEquals(-100, sold.coinDelta)
        val position = sold.state.shortPosition(asset)!!
        assertEquals(10, position.quantity)
        assertEquals(100, position.marginCoins)
        assertEquals(20, position.pnl(asset, 18.0))

        val covered = sold.state.coverShort(asset, 10, 18.0, NEXT_DAY)
        assertEquals(120, covered.coinDelta)
        assertTrue(covered.state.shorts.isEmpty())
        assertEquals(20, covered.state.realizedCoins)
    }

    @Test
    fun `融券上涨最多亏掉保证金`() {
        val sold = StockState().shortSell(asset, 10, 20.0, coins = 1_000, TEST_NOW).state
        val position = sold.shortPosition(asset)!!
        assertEquals(-100, position.pnl(asset, 100.0))

        val covered = sold.coverShort(asset, 10, 100.0, NEXT_DAY)
        assertEquals(0, covered.coinDelta)
        assertEquals(-100, covered.state.realizedCoins)
        assertTrue(covered.state.shorts.isEmpty())
    }

    @Test
    fun `维持担保比例按担保资产除以融资融券负债`() {
        val price = asset.priceAt(TEST_NOW)
        val holding = StockHolding(assetId = asset.id, quantity = 100, avgPrice = 20.0)
        val state = StockState(
            holdings = mapOf(asset.id to holding),
            marginDebt = 1_000,
        )
        val expected = holding.marketValue(asset, price) / 1_000.0
        assertEquals(expected, state.maintenanceRatio(0, TEST_NOW)!!, 1e-9)

        // 融券负债按现价计，保证金与浮盈计入担保资产。
        val sold = StockState()
            .shortSell(asset, 10, 20.0, coins = 1_000, TEST_NOW)
            .state
        assertEquals(
            (price * 10).roundToInt(),
            sold.shortLiability(TEST_NOW),
        )
        val assets = 900 + sold.shortValue(TEST_NOW)
        assertEquals(
            assets / (price * 10).roundToInt().toDouble(),
            sold.maintenanceRatio(900, TEST_NOW)!!,
            1e-9,
        )
    }

    @Test
    fun `担保比例低于强平线会自动卖券还款并记录强制平仓`() {
        val price = asset.priceAt(TEST_NOW)
        val state = StockState(
            holdings = mapOf(
                asset.id to StockHolding(
                    assetId = asset.id,
                    quantity = 100,
                    avgPrice = 20.0,
                ),
            ),
            marginDebt = (price * 100 * 2).roundToInt(),
            marginDay = beijingDayIndex(TEST_NOW),
        )
        assertTrue(
            state.maintenanceRatio(0, TEST_NOW)!! < MARGIN_LIQUIDATION_RATIO,
        )

        val forced = state.forceLiquidate(0, TEST_NOW)
        assertTrue(forced.happened)
        assertEquals(1, forced.sold.size)
        assertEquals(0, forced.state.quantity(asset))
        assertTrue("强平后负债应减少", forced.state.marginDebt < state.marginDebt)
        assertEquals("强制平仓", forced.state.history.first().note)
        assertTrue(forced.ratio < MARGIN_LIQUIDATION_RATIO)
    }

    @Test
    fun `追保线与强平线之间只提示不强平`() {
        val price = asset.priceAt(TEST_NOW)
        val holding = StockHolding(assetId = asset.id, quantity = 100, avgPrice = 20.0)
        val value = holding.marketValue(asset, price).toDouble()
        val state = StockState(
            holdings = mapOf(asset.id to holding),
            // 担保比例落在 130%–150% 之间。
            marginDebt = (value / 1.4).roundToInt(),
        )
        val ratio = state.maintenanceRatio(0, TEST_NOW)!!
        assertTrue(ratio < MARGIN_WARNING_RATIO)
        assertTrue(ratio >= MARGIN_LIQUIDATION_RATIO)

        val forced = state.forceLiquidate(0, TEST_NOW)
        assertFalse(forced.happened)
        assertEquals(state, forced.state)
    }

    @Test
    fun `当天买入的 T加1 持仓不会被强平`() {
        val today = beijingDayIndex(TEST_NOW)
        val state = StockState(
            holdings = mapOf(
                asset.id to StockHolding(
                    assetId = asset.id,
                    quantity = 100,
                    avgPrice = 20.0,
                    todayBought = 100,
                    boughtDay = today,
                ),
            ),
            marginDebt = 100_000,
            marginDay = today,
        )
        assertTrue(state.maintenanceRatio(0, TEST_NOW)!! < MARGIN_LIQUIDATION_RATIO)
        val forced = state.forceLiquidate(0, TEST_NOW)
        assertFalse(forced.happened)
        assertEquals(100, forced.state.quantity(asset))
    }

    @Test
    fun `担保比例低于追保线时不能新增融资融券`() {
        val price = asset.priceAt(TEST_NOW)
        val state = StockState(
            holdings = mapOf(
                asset.id to StockHolding(
                    assetId = asset.id,
                    quantity = 100,
                    avgPrice = 20.0,
                ),
            ),
            marginDebt = (price * 100 * 2.5).roundToInt(),
            marginDay = beijingDayIndex(TEST_NOW),
        )
        assertTrue(state.maintenanceRatio(1_000, TEST_NOW)!! < MARGIN_WARNING_RATIO)

        assertFalse(
            state.buyOnMargin(asset, 10, price, coins = 1_000, TEST_NOW).executed,
        )
        assertFalse(
            state.shortSell(asset, 10, price, coins = 1_000, TEST_NOW).executed,
        )
    }

    @Test
    fun `国债逆回购到期自动返还本金与利息`() {
        val repo = StockAsset.REPO_GC001
        assertEquals(10.0, repo.priceAt(TEST_NOW + 5 * HOUR), 0.0)
        val opened = beijingDayIndex(TEST_NOW)
        // 1 天期：周一买入，下一交易日（周二）到期。
        assertEquals(opened + 1, repo.repoMaturityDay(opened))
        val bought = StockState()
            .buy(repo, 10_000, repo.priceAt(TEST_NOW), 200_000, TEST_NOW)
            .state
        assertEquals(opened, bought.repoAccruedDay)

        val oneDay = bought.settleRepoInterest(NEXT_DAY)
        // 100,000 × 1.8% ÷ 365 = 4.93，向下取整 4 金币。
        assertEquals(4, oneDay.interest)
        assertEquals(100_000, oneDay.principal)
        assertEquals(100_004, oneDay.cashDelta)
        assertEquals(1, oneDay.days)
        assertTrue(oneDay.state.holdings.isEmpty())
        assertEquals(0.0, oneDay.state.repoCarry, 1e-9)
        assertEquals("逆回购到期", oneDay.state.history.first().note)
        assertEquals(repo.id, oneDay.redemptions.single().assetId)
        assertEquals(10_000, oneDay.redemptions.single().quantity)
    }

    @Test
    fun `逆回购未到期不能赎回且到期日按交易日顺延`() {
        val repo = StockAsset.REPO_GC007
        val opened = beijingDayIndex(TEST_NOW)
        // 7 天期跨过一个周末，第 9 个自然日到期。
        assertEquals(opened + 9, repo.repoMaturityDay(opened))
        val bought = StockState()
            .buy(repo, 10_000, repo.priceAt(TEST_NOW), 200_000, TEST_NOW)
            .state

        val mid = bought.settleRepoInterest(TEST_NOW + 5 * DAY_MILLIS)
        // 100,000 × 2.4% × 5 ÷ 365 = 32.88，取整 32 金币。
        assertEquals(32, mid.interest)
        assertTrue(mid.redemptions.isEmpty())
        assertTrue(mid.state.holdings.containsKey(repo.id))
        assertEquals(0.88, mid.state.repoCarry, 0.01)

        val redeemed = mid.state.settleRepoInterest(TEST_NOW + 9 * DAY_MILLIS)
        // 剩余 4 天利息 26.30，加上零头共 27.18，取整 27 金币。
        assertEquals(27, redeemed.interest)
        assertEquals(100_000, redeemed.principal)
        assertTrue(redeemed.state.holdings.isEmpty())
        assertEquals(0.0, redeemed.state.repoCarry, 1e-9)
    }

    @Test
    fun `逆回购未到期不能提前赎回也不能重复买入`() {
        val repo = StockAsset.REPO_GC001
        val bought = StockState().buy(repo, 10, 10.0, 1_000, TEST_NOW)
        assertTrue(bought.executed)

        assertFalse(bought.state.buy(repo, 10, 10.0, 1_000, TEST_NOW).executed)
        assertFalse(bought.state.sell(repo, 10, 10.0, NEXT_DAY).executed)
        assertEquals(10, bought.state.holding(repo)?.quantity)
    }

    @Test
    fun `融券借券费用按年化8%逐日计提并在还券时扣除`() {
        val sold = StockState().shortSell(asset, 10, 20.0, coins = 1_000, TEST_NOW)
        assertTrue(sold.executed)

        // 首次调用只记录起息日，当天不计费。
        val first = sold.state.accrueShortInterest(TEST_NOW)
        assertEquals(0, first.interest)
        assertEquals(
            beijingDayIndex(TEST_NOW),
            first.state.shortPosition(asset)!!.feeDay,
        )

        // 200 × 8% × 30 ÷ 365 = 1.32，取整 1 金币。
        val month = first.state.accrueShortInterest(TEST_NOW + 30 * DAY_MILLIS)
        assertEquals(1, month.interest)
        assertEquals(1, month.state.shortPosition(asset)!!.feeCoins)

        val covered = month.state.coverShort(asset, 10, 18.0, NEXT_DAY + 30 * DAY_MILLIS)
        // 保证金 100 + 盈利 20 - 费用 1 = 119。
        assertEquals(119, covered.coinDelta)
        assertEquals(20 - 1, covered.state.realizedCoins)
        assertEquals(1, covered.state.history.first().fee)
        assertEquals("买券还券", covered.state.history.first().note)
        assertTrue(covered.state.shorts.isEmpty())
    }

    @Test
    fun `维持担保比例把未结借券费用计入负债`() {
        val now = TEST_NOW + 30 * DAY_MILLIS
        val state = StockState()
            .shortSell(asset, 10, 20.0, coins = 1_000, TEST_NOW)
            .state
            .accrueShortInterest(TEST_NOW)
            .state
            .accrueShortInterest(now)
            .state
        assertEquals(1, state.shortFeeTotal())
        val liability = state.shortLiability(now) + state.shortFeeTotal()
        val assets = 900 + state.shortValue(now)
        assertEquals(
            assets / liability.toDouble(),
            state.maintenanceRatio(900, now)!!,
            1e-9,
        )
    }

    @Test
    fun `期权融资融券与逆回购状态随存档保存`() {
        val call = StockAsset.OPT_CALL_410
        val state = StockState(
            holdings = mapOf(
                call.id to StockHolding(
                    assetId = call.id,
                    quantity = 2,
                    avgPrice = 0.12,
                    expiry = call.optionExpiryAt(TEST_NOW),
                    openedDay = 19_700L,
                    dividendDay = 19_710L,
                ),
            ),
            history = listOf(
                StockTrade(
                    timeMillis = TEST_NOW,
                    assetId = call.id,
                    isBuy = true,
                    quantity = 2,
                    price = 0.12,
                    amount = 24,
                    fee = 0,
                    tax = 0,
                    note = "融资买入",
                ),
            ),
            marginDebt = 120,
            marginDay = beijingDayIndex(TEST_NOW),
            shorts = mapOf(
                asset.id to ShortPosition(
                    assetId = asset.id,
                    quantity = 5,
                    avgPrice = 20.0,
                    marginCoins = 50,
                    openedAt = TEST_NOW,
                    feeCoins = 1,
                    feeDay = beijingDayIndex(TEST_NOW),
                    settleDay = beijingDayIndex(TEST_NOW),
                    settlePrice = 19.5,
                    contractExpiry = TEST_NOW / DAY_MILLIS,
                ),
            ),
            repoAccruedDay = beijingDayIndex(TEST_NOW),
            repoCarry = 0.4,
            riskWarnDay = beijingDayIndex(TEST_NOW),
        )
        val restored = decodeStockState(encodeStockState(state))
        assertEquals(state, restored)
    }

    @Test
    fun `五档盘口价格有序且买卖价差最小`() {
        val book = asset.orderBook(TEST_NOW)!!
        assertEquals(5, book.bids.size)
        assertEquals(5, book.asks.size)
        assertTrue(book.bestBid > 0.0)
        assertEquals(asset.tickSize, book.bestAsk - book.bestBid, 1e-9)
        assertTrue(book.bids.all { it.quantity > 0 })
        assertTrue(book.asks.all { it.quantity > 0 })
        assertTrue(book.bids.zipWithNext().all { (a, b) -> a.price > b.price })
        assertTrue(book.asks.zipWithNext().all { (a, b) -> a.price < b.price })
        assertTrue(book.bidDepth > 0)
        assertTrue(book.askDepth > 0)
    }

    @Test
    fun `盘口在休市时停留在最近收盘`() {
        // 收盘后的两个时刻都停在 15:00 的盘口快照。
        val first = asset.orderBook(TEST_NOW + 6 * HOUR)
        val later = asset.orderBook(TEST_NOW + 12 * HOUR)
        assertEquals(first, later)
    }

    @Test
    fun `市价买入按深度加权成交并产生滑点`() {
        val book = asset.orderBook(TEST_NOW)!!
        // 吃穿卖一至卖三，成交均价会高于卖一，也高于最新价。
        val quantity = book.asks.take(3).sumOf { it.quantity } + 20
        val quote = asset.marketQuote(quantity, isBuy = true, now = TEST_NOW)
        assertEquals(quantity, quote.quantity)
        assertTrue(quote.price > book.bestAsk)
        assertTrue(quote.price > quote.referencePrice)
        assertTrue(quote.slippagePercent > 0.0)

        // 卖出吃买一至买三，成交均价低于买一。
        val sellQuantity = book.bids.take(3).sumOf { it.quantity } + 20
        val sellQuote = asset.marketQuote(sellQuantity, isBuy = false, now = TEST_NOW)
        assertEquals(sellQuantity, sellQuote.quantity)
        assertTrue(sellQuote.price < book.bestBid)
        assertTrue(sellQuote.slippagePercent < 0.0)
    }

    @Test
    fun `市价单数量受盘口深度限制`() {
        val book = asset.orderBook(TEST_NOW)!!
        val quote = asset.marketQuote(book.askDepth + 1_000, isBuy = true, now = TEST_NOW)
        assertEquals(book.askDepth, quote.quantity)

        val sellQuote = asset.marketQuote(
            book.bidDepth + 1_000,
            isBuy = false,
            now = TEST_NOW,
        )
        assertEquals(book.bidDepth, sellQuote.quantity)
    }

    @Test
    fun `逆回购没有盘口并按固定价成交`() {
        val repo = StockAsset.REPO_GC001
        assertNull(repo.orderBook(TEST_NOW))
        val quote = repo.marketQuote(10, isBuy = true, now = TEST_NOW)
        assertEquals(10.0, quote.price, 0.0)
        assertEquals(10, quote.quantity)
        assertEquals(0.0, quote.slippagePercent, 0.0)
    }

    @Test
    fun `限价买入低于卖一时不成交`() {
        val current = asset.priceAt(TEST_NOW)
        val limitPrice = current - 1.0
        val settlement = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = 1,
                    limitPrice = limitPrice,
                    frozenCoins = asset.buyCost(1, limitPrice),
                ),
            ),
        ).matchOrders(TEST_NOW)

        assertFalse(settlement.changed)
        assertTrue(settlement.fills.isEmpty())
        assertEquals(1, settlement.state.orders.size)
    }

    @Test
    fun `节假日休市且不生成交易时段`() {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        calendar.clear()
        // 2025-10-01 周三，国庆节。
        calendar.set(2025, Calendar.OCTOBER, 1, 10, 0, 0)
        val holiday = calendar.timeInMillis
        assertEquals(MarketPhase.HOLIDAY, StockMarket.CN.statusAt(holiday).phase)
        assertNotEquals(MarketPhase.HOLIDAY, StockMarket.FX.statusAt(holiday).phase)
        assertTrue(
            StockMarket.CN.recentTradingDays(holiday, 5)
                .all { it.dayIndex < beijingDayIndex(holiday) },
        )
    }

    @Test
    fun `集合竞价在开盘前冻结价格并等待开盘`() {
        val cn = StockMarket.CN
        val auction = cn.statusAt(TEST_NOW - 40 * MINUTE) // 09:20
        assertEquals(MarketPhase.AUCTION, auction.phase)
        assertEquals("09:30 开盘", auction.detail)
        assertEquals(TEST_NOW - 30 * MINUTE, auction.dayStart)

        // 09:10 还没进入竞价窗口，行情同样停在昨收。
        val beforeAuction = cn.statusAt(TEST_NOW - 50 * MINUTE)
        assertEquals(MarketPhase.CLOSED, beforeAuction.phase)
        assertEquals(beforeAuction.effectiveTime, auction.effectiveTime)
        assertEquals(
            asset.priceAt(beforeAuction.effectiveTime),
            asset.priceAt(TEST_NOW - 40 * MINUTE),
            0.0,
        )

        // 港股开盘更早，09:20 已在集合竞价；美股这个时点没有竞价。
        assertEquals(
            MarketPhase.AUCTION,
            StockMarket.HK.statusAt(TEST_NOW - 40 * MINUTE).phase,
        )
        assertNotEquals(
            MarketPhase.AUCTION,
            StockMarket.US.statusAt(TEST_NOW - 40 * MINUTE).phase,
        )

        assertEquals(MarketPhase.OPEN, cn.statusAt(TEST_NOW).phase)
    }

    @Test
    fun `集合竞价期间限价委托等到开盘才成交`() {
        val auctionTime = TEST_NOW - 40 * MINUTE
        val pending = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = 1,
                    limitPrice = asset.priceAt(TEST_NOW) * 1.05,
                    placedAt = auctionTime,
                    validUntil = StockMarket.CN.orderValidUntil(auctionTime),
                ),
            ),
        )
        val duringAuction = pending.matchOrders(auctionTime)
        assertTrue(duringAuction.fills.isEmpty())
        assertEquals(1, duringAuction.state.orders.size)

        val afterOpen = pending.matchOrders(TEST_NOW + MINUTE)
        assertEquals(1, afterOpen.fills.size)
        assertTrue(afterOpen.state.orders.isEmpty())
    }

    @Test
    fun `收盘集合竞价期间不连续撮合且收盘统一成交`() {
        val cn = StockMarket.CN
        val close = dayAt(0, 15, 0)
        val auctionStart = dayAt(0, 14, 57)

        assertEquals(MarketPhase.OPEN, cn.statusAt(auctionStart - MINUTE).phase)
        val auction = cn.statusAt(auctionStart)
        assertEquals(MarketPhase.CLOSING_AUCTION, auction.phase)
        assertFalse(auction.isOpen)
        assertTrue(auction.isClosingAuction)
        assertEquals("15:00 收盘撮合", auction.detail)
        assertEquals(MarketPhase.CLOSED, cn.statusAt(close).phase)
        assertTrue(cn.hasClosingAuction)
        assertFalse(StockMarket.HK.hasClosingAuction)
        assertFalse(StockMarket.US.hasClosingAuction)

        val limitPrice = asset.priceAt(close) + 5.0
        val pending = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = 1,
                    limitPrice = limitPrice,
                    placedAt = dayAt(0, 14, 0),
                ),
            ),
        )
        val settled = pending.matchOrders(auctionStart + MINUTE)
        val fill = settled.fills.single()
        assertEquals("收盘竞价统一按 15:00 收盘价撮合", close, fill.timeMillis)
        assertEquals(asset.orderBook(close)!!.bestAsk, fill.price, 0.0)
        assertTrue(settled.state.orders.isEmpty())
        assertEquals(1, settled.state.quantity(asset))
    }

    @Test
    fun `补算离开期间在收盘竞价挂的单按收盘价成交`() {
        val close = dayAt(0, 15, 0)
        val pending = StockState(
            orders = listOf(
                order(
                    isBuy = true,
                    quantity = 1,
                    limitPrice = asset.priceAt(close) + 5.0,
                    placedAt = dayAt(0, 14, 58),
                    validUntil = close,
                ),
            ),
        )
        val settled = pending.matchOrders(dayAt(0, 16, 0), backfill = true)
        val fill = settled.fills.single()
        assertEquals(close, fill.timeMillis)
        assertEquals(asset.orderBook(close)!!.bestAsk, fill.price, 0.0)
        assertTrue(settled.state.orders.isEmpty())
    }

    @Test
    fun `逐笔成交按时间倒序且方向跟随价格`() {
        val ticks = asset.recentTicks(TEST_NOW, count = 10)
        assertEquals(10, ticks.size)
        assertTrue(ticks.all { it.quantity > 0 && it.price > 0.0 })
        assertEquals(ticks.sortedByDescending { it.timeMillis }, ticks)
        ticks.zipWithNext { newer, older ->
            assertEquals(MINUTE, newer.timeMillis - older.timeMillis)
        }
        // 最新一笔出现在最前，之后每分钟一笔。
        assertEquals(asset.priceAt(TEST_NOW), ticks.first().price, 0.0)
        ticks.forEach { tick ->
            val previous = asset.priceAt(tick.timeMillis - MINUTE)
            when {
                tick.price > previous -> assertTrue(tick.isBuy)
                tick.price < previous -> assertFalse(tick.isBuy)
            }
        }
        // 逆回购按固定价成交，没有逐笔明细。
        assertTrue(StockAsset.REPO_GC001.recentTicks(TEST_NOW).isEmpty())
    }

    @Test
    fun `休市后逐笔成交停在收盘前`() {
        val closed = TEST_NOW + 5 * HOUR
        val ticks = asset.recentTicks(closed, count = 5)
        assertEquals(5, ticks.size)
        val close = StockMarket.CN.statusAt(closed).effectiveTime
        assertEquals(close, ticks.first().timeMillis)
        assertEquals(asset.priceAt(closed), ticks.first().price, 0.0)
    }

    @Test
    fun `除权日价格向下跳空且累计分红只增一次`() {
        val exDay = asset.exDividendDay(2026)
        val perShare = asset.dividendPerShare
        assertTrue(perShare > 0.0)

        val before = beijingNoon(exDay - 1)
        val after = beijingNoon(exDay)
        assertEquals(
            perShare,
            asset.cumulativeDividend(after) - asset.cumulativeDividend(before),
            1e-9,
        )
        // 除权日当天按昨收计算会出现向下的分红缺口。
        val open = asset.priceAt(beijingMorning(exDay))
        val prevClose = asset.previousClosePrice(beijingMorning(exDay))
        assertTrue("除权日开盘价应低于昨收", open < prevClose)
    }

    @Test
    fun `除权日按持仓派发现金且只派一次`() {
        val exDay = asset.exDividendDay(2026)
        val time = beijingNoon(exDay)
        val holding = StockHolding(
            assetId = asset.id,
            quantity = 100,
            avgPrice = 18.0,
            openedDay = exDay - 30,
        )
        val first = StockState(holdings = mapOf(asset.id to holding)).settleDividends(time)
        assertTrue(first.changed)
        val gross = (asset.dividendPerShare * 100).roundToInt()
        // 持股 30 天按 20% 扣红利税，到账为税后净额。
        val tax = (gross * 0.20).roundToInt()
        assertEquals(gross - tax, first.cashDelta)
        assertEquals(1, first.payments.size)
        assertEquals(tax, first.payments.single().tax)
        assertEquals(gross - tax, first.state.history.first().amount)
        assertEquals(tax, first.state.history.first().tax)
        assertEquals("现金分红", first.state.history.first().note)
        assertEquals(exDay, first.state.holdings.getValue(asset.id).dividendDay)

        val second = first.state.settleDividends(time)
        assertFalse(second.changed)
        assertEquals(0, second.cashDelta)
    }

    @Test
    fun `加仓不会重复派发已经除权的分红`() {
        val exDay = asset.exDividendDay(2026)
        val time = beijingNoon(exDay)
        val holding = StockHolding(
            assetId = asset.id,
            quantity = 100,
            avgPrice = 18.0,
            openedDay = exDay - 30,
        )
        val settled = StockState(holdings = mapOf(asset.id to holding)).settleDividends(time)
        assertTrue(settled.changed)

        val bought = settled.state.buy(
            asset = asset,
            quantity = 10,
            price = asset.priceAt(time),
            availableCoins = Int.MAX_VALUE,
            timeMillis = time,
        )
        assertTrue(bought.executed)
        assertEquals(exDay, bought.state.holdings.getValue(asset.id).dividendDay)

        val again = bought.state.settleDividends(time)
        assertFalse("加仓后不应重复派发历史分红", again.changed)
        assertEquals(0, again.cashDelta)
    }

    @Test
    fun `错过多年的除权日会一并补发`() {
        val last = asset.exDividendDay(2026)
        val time = beijingNoon(last)
        val holding = StockHolding(
            assetId = asset.id,
            quantity = 100,
            avgPrice = 18.0,
            openedDay = 0L,
        )
        val settle = StockState(holdings = mapOf(asset.id to holding)).settleDividends(time)
        assertTrue(settle.changed)
        // 2025 与 2026 两次除权日都应补发，但合计成一笔提示。
        assertEquals(1, settle.payments.size)
        assertEquals(last, settle.payments.first().exDay)
        assertEquals(
            2 * (asset.dividendPerShare * 100).roundToInt(),
            settle.cashDelta,
        )
        assertEquals(
            2,
            settle.state.history.count { it.note == "现金分红" },
        )
        assertEquals(last, settle.state.holdings.getValue(asset.id).dividendDay)
    }

    @Test
    fun `除权日当天买入不参与分红`() {
        val exDay = asset.exDividendDay(2026)
        val time = beijingNoon(exDay)
        val bought = StockState().buy(
            asset = asset,
            quantity = 10,
            price = asset.priceAt(time),
            availableCoins = Int.MAX_VALUE,
            timeMillis = time,
        )
        assertTrue(bought.executed)
        assertEquals(exDay, bought.state.holdings.getValue(asset.id).openedDay)

        val settle = bought.state.settleDividends(time)
        assertFalse(settle.changed)
        assertEquals(0, settle.cashDelta)
    }

    @Test
    fun `红利税按持股时间分档征收`() {
        val exDay = asset.exDividendDay(2026)
        val time = beijingNoon(exDay)
        val gross = (asset.dividendPerShare * 100).roundToInt()
        // 2025 年的除权日已经处理过，只考察 2026 年这一笔。
        val processed = asset.exDividendDay(2025)

        val cases = listOf(
            exDay - 10 to (gross * 0.20).roundToInt(),
            exDay - 200 to (gross * 0.10).roundToInt(),
            exDay - 400 to 0,
        )
        cases.forEach { (openedDay, expectedTax) ->
            val holding = StockHolding(
                assetId = asset.id,
                quantity = 100,
                avgPrice = 18.0,
                openedDay = openedDay,
                dividendDay = processed,
            )
            val settled = StockState(holdings = mapOf(asset.id to holding))
                .settleDividends(time)
            assertTrue(settled.changed)
            assertEquals("持股 ${exDay - openedDay} 天的税率不符", expectedTax, settled.payments.single().tax)
            assertEquals(gross - expectedTax, settled.cashDelta)
        }
    }

    @Test
    fun `送转股按比例增加持仓并摊薄成本`() {
        val split = StockAsset.STAR_CHIP
        assertTrue("需要一个有送转的股票品种", split.bonusRatioPerYear > 0.0)
        val exDay = split.exDividendDay(2026)
        val time = beijingNoon(exDay)
        val holding = StockHolding(
            assetId = split.id,
            quantity = 1_000,
            avgPrice = 10.0,
            openedDay = exDay - 200,
            dividendDay = split.exDividendDay(2025),
        )
        val settled = StockState(holdings = mapOf(split.id to holding)).settleDividends(time)
        assertTrue(settled.changed)
        val restored = settled.state.holdings.getValue(split.id)
        val expectedQuantity = (1_000 * (1.0 + split.bonusRatioPerYear)).roundToInt()
        assertEquals(expectedQuantity, restored.quantity)
        assertEquals(10.0 * 1_000 / expectedQuantity, restored.avgPrice, 1e-9)
        assertEquals(expectedQuantity - 1_000, settled.payments.single().bonusShares)

        // 价格曲线同步按送转因子折算；2025、2026 两年各送转一次。
        val perYear = 1.0 + split.bonusRatioPerYear
        assertEquals(1.0, split.splitFactorAt(split.exDividendDay(2025) - 1), 1e-9)
        assertEquals(perYear, split.splitFactorAt(split.exDividendDay(2025)), 1e-9)
        assertEquals(perYear * perYear, split.splitFactorAt(exDay), 1e-9)

        // 除权日昨收与涨跌停区间都按送转因子折算。
        val lastClose = split.priceAt(beijingClose(exDay - 1))
        val adjusted = split.previousClosePrice(beijingMorning(exDay))
        assertEquals(lastClose / (1.0 + split.bonusRatioPerYear), adjusted, split.tickSize * 2)
        val open = split.priceAt(beijingMorning(exDay))
        assertTrue(open <= adjusted * (1.0 + split.dailyLimit) + 0.01)
        assertTrue(open >= adjusted * (1.0 - split.dailyLimit) - 0.01)
    }

    @Test
    fun `融券负债在除权日同步送转并补付分红`() {
        val split = StockAsset.STAR_CHIP
        val exDay = split.exDividendDay(2026)
        val time = beijingNoon(exDay)
        val position = ShortPosition(
            assetId = split.id,
            quantity = 1_000,
            avgPrice = 10.0,
            marginCoins = 3_000,
            openedAt = beijingNoon(exDay - 200),
            dividendDay = split.exDividendDay(2025),
        )
        val settled = StockState(shorts = mapOf(split.id to position)).settleDividends(time)
        assertTrue(settled.changed)

        val expectedQuantity = (1_000 * (1.0 + split.bonusRatioPerYear)).roundToInt()
        val restored = settled.state.shorts.getValue(split.id)
        assertEquals(expectedQuantity, restored.quantity)
        assertEquals(10.0 * 1_000 / expectedQuantity, restored.avgPrice, 1e-9)
        assertEquals(exDay, restored.dividendDay)

        val owed = (split.dividendPerShareFor(2026) * 1_000).roundToInt()
        val adjustment = settled.shortAdjustments.single()
        assertEquals(owed, adjustment.owedCoins)
        assertEquals(expectedQuantity - 1_000, adjustment.bonusShares)
        assertEquals(-owed, settled.cashDelta)

        // 同一除权日不会重复扣款。
        val again = settled.state.settleDividends(time)
        assertFalse(again.changed)
        assertEquals(0, again.cashDelta)
    }

    @Test
    fun `临时停牌冻结价格并停止撮合`() {
        val halt = findHalt(asset)
        val start = asset.haltStartMillis(halt)
        val resume = asset.haltResumeMillis(halt)
        val during = start + 5 * MINUTE

        assertEquals(halt, asset.tradingHalt(halt.dayIndex))
        assertTrue("停牌窗口应落在交易时段内", StockMarket.CN.statusAt(start).isOpen)
        val state = asset.marketState(during)
        assertEquals(MarketPhase.HALTED, state.phase)
        assertTrue(state.isHalted)
        assertFalse(state.isOpen)
        assertEquals(start, state.effectiveTime)
        assertEquals("停牌 30 分钟后复牌", resume, start + 30 * MINUTE)

        // 停牌期间价格与盘口都冻结在停牌前一刻。
        assertEquals(asset.priceAt(start), asset.priceAt(during), 0.0)
        assertEquals(asset.priceAt(start), asset.priceAt(resume - MINUTE), 0.0)
        assertEquals(asset.orderBook(start), asset.orderBook(during))
        // 复牌后价格继续按曲线变化。
        assertNotEquals(asset.priceAt(start), asset.priceAt(resume + 30 * MINUTE))
    }

    @Test
    fun `限价委托在停牌期间等待复牌`() {
        val halt = findHalt(asset)
        val start = asset.haltStartMillis(halt)
        val resume = asset.haltResumeMillis(halt)
        val placedAt = start - 10 * MINUTE
        val order = StockOrder(
            id = placedAt,
            assetId = asset.id,
            isBuy = true,
            quantity = 1,
            // 足够高的限价，复牌后一定能吃到卖一。
            limitPrice = asset.priceAt(resume) + 2.0,
            placedAt = placedAt,
            validUntil = beijingClose(halt.dayIndex),
        )
        val state = StockState(orders = listOf(order))

        val during = state.matchOrders(start + 5 * MINUTE)
        assertTrue("停牌期间不应成交", during.fills.isEmpty())
        assertEquals(1, during.state.orders.size)

        val after = state.matchOrders(resume + MINUTE)
        assertEquals(1, after.fills.size)
        assertTrue(after.state.orders.isEmpty())
        assertTrue(after.state.holdings.containsKey(asset.id))
    }

    @Test
    fun `只有A股与场内基金会临时停牌`() {
        assertTrue(asset.haltsTrading)
        assertTrue(StockAsset.B_SH_CLOUD.haltsTrading)
        assertTrue(StockAsset.ETF_300.haltsTrading)
        assertFalse(StockAsset.CB_SPRING.haltsTrading)
        assertFalse(StockAsset.HK_HARBOR.haltsTrading)
        assertFalse(StockAsset.OPT_CALL_410.haltsTrading)
        assertNull(StockAsset.CB_SPRING.tradingHalt(beijingDayIndex(TEST_NOW)))
        assertNull(StockAsset.OPT_CALL_410.activeHalt(TEST_NOW))
    }

    @Test
    fun `可转债与期权没有现金分红`() {
        val bond = StockAsset.CB_SPRING
        val call = StockAsset.OPT_CALL_410
        assertFalse(bond.paysDividend)
        assertFalse(call.paysDividend)
        assertNull(bond.latestExDividendDay(beijingDayIndex(TEST_NOW) + 10_000))
        assertEquals(0.0, bond.cumulativeDividend(TEST_NOW + 400 * DAY_MILLIS), 0.0)

        val state = StockState(
            holdings = mapOf(
                bond.id to StockHolding(
                    assetId = bond.id,
                    quantity = 10,
                    avgPrice = 118.0,
                    openedDay = 0L,
                ),
            ),
        )
        val settle = state.settleDividends(TEST_NOW + 400 * DAY_MILLIS)
        assertFalse(settle.changed)
        assertEquals(0, settle.cashDelta)
    }

    @Test
    fun `期货按收盘价每日结算并调整保证金占用`() {
        val oil = StockAsset.FU_OIL
        val price = oil.priceAt(TEST_NOW)
        val bought = StockState().buy(
            oil,
            quantity = 10,
            price = price,
            availableCoins = 100_000,
            timeMillis = TEST_NOW,
        )
        assertTrue(bought.executed)
        val day = beijingDayIndex(TEST_NOW)
        val close = beijingClose(day)
        val settlement = oil.priceAt(close)
        val marginBefore = (price * oil.contractSize * 10 / oil.leverage).roundToInt()
        val pnl = ((settlement - price) * oil.contractSize * 10 * oil.leverage)
            .roundToInt()
            .coerceAtLeast(-marginBefore)
        val marginAfter = (settlement * oil.contractSize * 10 / oil.leverage)
            .roundToInt()

        val settled = bought.state.settleFutures(100_000, close + MINUTE)
        assertTrue(settled.changed)
        val line = settled.lines.single()
        assertEquals(1, line.days)
        assertFalse(line.closed)
        assertEquals(settlement, line.settlementPrice, 0.0)
        assertEquals(pnl, line.pnl)
        assertEquals(pnl + marginBefore - marginAfter, settled.cashDelta)

        val holding = settled.state.holding(oil) ?: error("期货持仓不应消失")
        assertEquals(day, holding.settleDay)
        assertEquals(settlement, holding.settlePrice, 0.0)
        assertEquals(settlement, holding.avgPrice, 0.0)
        assertEquals(pnl, settled.state.realizedCoins)
        assertEquals(settled.state, decodeStockState(encodeStockState(settled.state)))

        // 同一交易日只结算一次，重复调用不会重复划转盈亏。
        val again = settled.state.settleFutures(100_000, close + HOUR)
        assertFalse(again.changed)
        assertEquals(0, again.cashDelta)
        assertEquals(settled.state, again.state)
    }

    @Test
    fun `期货离开期间的结算日会逐日补算`() {
        val oil = StockAsset.FU_OIL
        val price = oil.priceAt(TEST_NOW)
        val bought = StockState()
            .buy(oil, quantity = 10, price = price, availableCoins = 100_000, timeMillis = TEST_NOW)
            .state
        val lastDay = beijingDayIndex(TEST_NOW) + 7
        val lastClose = beijingClose(lastDay)
        val settled = bought.settleFutures(100_000, lastClose + MINUTE)
        assertTrue(settled.changed)
        val line = settled.lines.single()
        // 跨过一个周末，一周里只有 6 个交易日参与结算。
        assertEquals(6, line.days)
        val holding = settled.state.holding(oil) ?: error("期货持仓不应消失")
        assertEquals(lastDay, holding.settleDay)
        assertEquals(oil.priceAt(lastClose), holding.settlePrice, 0.0)
        assertEquals(oil.priceAt(lastClose), holding.avgPrice, 0.0)

        val marginBefore = (price * oil.contractSize * 10 / oil.leverage).roundToInt()
        val marginAfter = (oil.priceAt(lastClose) * oil.contractSize * 10 / oil.leverage)
            .roundToInt()
        assertEquals(line.pnl + marginBefore - marginAfter, settled.cashDelta)
        assertEquals(line.pnl, settled.state.realizedCoins)
    }

    @Test
    fun `可用资金不足时期货按结算价强平`() {
        val oil = StockAsset.FU_OIL
        val startDay = beijingDayIndex(TEST_NOW)
        var buyTime = 0L
        var close = 0L
        for (offset in 0..20) {
            val day = startDay + offset
            val candidateBuy = beijingMorning(day)
            val candidateClose = beijingClose(day)
            if (!StockMarket.CN.closedOn(day) &&
                oil.priceAt(candidateClose) < oil.priceAt(candidateBuy)
            ) {
                buyTime = candidateBuy
                close = candidateClose
                break
            }
        }
        assertTrue("应找到收盘价低于买入价的交易日", buyTime > 0L)

        val price = oil.priceAt(buyTime)
        val bought = StockState().buy(
            oil,
            quantity = 10,
            price = price,
            availableCoins = oil.buyCost(10, price),
            timeMillis = buyTime,
        )
        assertTrue(bought.executed)
        val marginBefore = (price * oil.contractSize * 10 / oil.leverage).roundToInt()
        val settlement = oil.priceAt(close)
        val pnl = ((settlement - price) * oil.contractSize * 10 * oil.leverage)
            .roundToInt()
            .coerceAtLeast(-marginBefore)
        val proceeds = (marginBefore + pnl).coerceAtLeast(0)

        val settled = bought.state.settleFutures(0, close + MINUTE)
        assertTrue(settled.changed)
        val line = settled.lines.single()
        assertEquals(1, line.days)
        assertTrue(line.closed)
        assertEquals(proceeds, settled.cashDelta)
        assertNull(settled.state.holding(oil))
        assertEquals("每日结算强平", settled.state.history.first().note)
        assertEquals(proceeds, settled.state.history.first().amount)
    }

    @Test
    fun `期货每日结算不影响外汇与股票`() {
        val fx = StockAsset.FX_EURUSD
        val state = StockState()
            .buy(
                fx,
                quantity = 1,
                price = fx.priceAt(TEST_NOW),
                availableCoins = 10_000,
                timeMillis = TEST_NOW,
            )
            .state
            .buy(asset, quantity = 1, price = 18.0, availableCoins = 10_000, timeMillis = TEST_NOW)
            .state
        val settled = state.settleFutures(
            10_000,
            beijingClose(beijingDayIndex(TEST_NOW)) + MINUTE,
        )
        assertFalse(settled.changed)
        assertEquals(0, settled.cashDelta)
        assertEquals(state, settled.state)
    }

    @Test
    fun `期货开空冻结保证金并记录空单`() {
        val oil = StockAsset.FU_OIL
        val price = oil.priceAt(TEST_NOW)
        val margin = (price * oil.contractSize * 10 * oil.shortMarginRatio).roundToInt()
        val opened = StockState().shortSell(
            asset = oil,
            quantity = 10,
            price = price,
            coins = 100_000,
            timeMillis = TEST_NOW,
        )
        assertTrue(opened.executed)
        val position = opened.state.shortPosition(oil) ?: error("开空后应有空单")
        assertEquals(10, position.quantity)
        assertEquals(price, position.avgPrice, 0.0)
        assertEquals(margin, position.marginCoins)
        assertEquals(-margin, opened.coinDelta)
        assertEquals("开空", opened.state.history.first().note)
        // 上午开仓，当天收盘开始第一次每日结算。
        assertEquals(beijingDayIndex(TEST_NOW) - 1, position.settleDay)
        assertEquals(oil.futuresContractAt(TEST_NOW).expiryDay, position.contractExpiry)
        // 期货空单按 3 倍杠杆收取三分之一保证金，与做多一致。
        assertEquals(oil.marginRatio, oil.shortMarginRatio, 0.0)
    }

    @Test
    fun `期货空单按收盘价每日结算`() {
        val oil = StockAsset.FU_OIL
        val price = oil.priceAt(TEST_NOW)
        val opened = StockState().shortSell(
            asset = oil,
            quantity = 10,
            price = price,
            coins = 100_000,
            timeMillis = TEST_NOW,
        )
        assertTrue(opened.executed)
        val day = beijingDayIndex(TEST_NOW)
        val close = beijingClose(day)
        val settlement = oil.priceAt(close)
        val marginBefore = (price * oil.contractSize * 10 / oil.leverage).roundToInt()
        val rawPnl = ((price - settlement) * oil.contractSize * 10 * oil.leverage)
            .roundToInt()
        val pnl = rawPnl.coerceAtLeast(-marginBefore)
        val marginAfter = (settlement * oil.contractSize * 10 / oil.leverage).roundToInt()

        val settled = opened.state.settleFutures(100_000, close + MINUTE)
        assertTrue(settled.changed)
        val line = settled.lines.single()
        assertTrue(line.isShort)
        assertFalse(line.closed)
        assertFalse(line.expired)
        assertEquals(1, line.days)
        assertEquals(settlement, line.settlementPrice, 0.0)
        assertEquals(pnl, line.pnl)
        assertEquals(pnl + marginBefore - marginAfter, settled.cashDelta)

        val position = settled.state.shortPosition(oil) ?: error("期货空单不应消失")
        assertEquals(settlement, position.avgPrice, 0.0)
        assertEquals(marginAfter, position.marginCoins)
        assertEquals(day, position.settleDay)
        assertEquals(settlement, position.settlePrice, 0.0)
        assertEquals(pnl, settled.state.realizedCoins)
        assertEquals(settled.state, decodeStockState(encodeStockState(settled.state)))

        // 同一交易日只结算一次。
        val again = settled.state.settleFutures(100_000, close + HOUR)
        assertFalse(again.changed)
        assertEquals(settled.state, again.state)
    }

    @Test
    fun `期货空单亏损吃光保证金时强平`() {
        val oil = StockAsset.FU_OIL
        val day = beijingDayIndex(TEST_NOW)
        val price = oil.priceAt(TEST_NOW)
        // 开空价只有现价的一半，收盘价上涨后亏损远超保证金。
        val basis = price * 0.5
        val margin = (basis * oil.contractSize * 10 / oil.leverage).roundToInt()
        val state = StockState(
            shorts = mapOf(
                oil.id to ShortPosition(
                    assetId = oil.id,
                    quantity = 10,
                    avgPrice = basis,
                    marginCoins = margin,
                    openedAt = TEST_NOW,
                    settleDay = day - 1,
                    contractExpiry = oil.futuresContractAt(TEST_NOW).expiryDay,
                ),
            ),
        )
        val close = beijingClose(day)
        val settlement = oil.priceAt(close)
        val rawPnl = ((basis - settlement) * oil.contractSize * 10 * oil.leverage)
            .roundToInt()
        assertTrue("构造的行情应亏光保证金", rawPnl <= -margin)

        val settled = state.settleFutures(0, close + MINUTE)
        assertTrue(settled.changed)
        val line = settled.lines.single()
        assertTrue(line.isShort)
        assertTrue(line.closed)
        assertFalse(line.expired)
        assertEquals(-margin, line.pnl)
        assertEquals(0, settled.cashDelta)
        assertNull(settled.state.shortPosition(oil))
        val record = settled.state.history.first()
        assertEquals("每日结算强平", record.note)
        assertTrue(record.isBuy)
        assertEquals(0, record.amount)
    }

    @Test
    fun `期货合约到期按结算价现金交割并换月`() {
        val oil = StockAsset.FU_OIL
        val contract = oil.futuresContractAt(TEST_NOW)
        assertEquals("2401", contract.month)
        var openDay = contract.expiryDay - 1
        while (StockMarket.CN.closedOn(openDay)) openDay -= 1
        val openTime = beijingMorning(openDay)
        val price = oil.priceAt(openTime)
        val bought = StockState().buy(
            oil,
            quantity = 10,
            price = price,
            availableCoins = 100_000,
            timeMillis = openTime,
        )
        assertTrue(bought.executed)
        val marginBefore = (price * oil.contractSize * 10 / oil.leverage).roundToInt()

        val settled = bought.state.settleFutures(100_000, contract.expiryAt + MINUTE)
        assertTrue(settled.changed)
        val line = settled.lines.single()
        assertTrue(line.closed)
        assertTrue(line.expired)
        assertFalse(line.isShort)
        assertEquals(2, line.days)
        assertEquals(line.pnl + marginBefore, line.cashDelta)
        assertEquals(line.pnl, settled.state.realizedCoins)
        assertNull(settled.state.holding(oil))
        val record = settled.state.history.first()
        assertEquals("合约到期交割", record.note)
        assertFalse(record.isBuy)

        // 到期后自动切到下一月合约，价格曲线保持连续。
        val next = oil.futuresContractAt(contract.expiryAt + MINUTE)
        assertEquals("2402", next.month)
        assertTrue(next.expiryAt > contract.expiryAt)
        assertEquals(price, oil.priceAt(openTime), 0.0)
    }

    @Test
    fun `期货空单到期按结算价现金交割`() {
        val oil = StockAsset.FU_OIL
        val contract = oil.futuresContractAt(TEST_NOW)
        var openDay = contract.expiryDay - 1
        while (StockMarket.CN.closedOn(openDay)) openDay -= 1
        val openTime = beijingMorning(openDay)
        val price = oil.priceAt(openTime)
        val opened = StockState().shortSell(
            asset = oil,
            quantity = 10,
            price = price,
            coins = 100_000,
            timeMillis = openTime,
        )
        assertTrue(opened.executed)
        val marginBefore = (price * oil.contractSize * 10 / oil.leverage).roundToInt()

        val settled = opened.state.settleFutures(100_000, contract.expiryAt + MINUTE)
        assertTrue(settled.changed)
        val line = settled.lines.single()
        assertTrue(line.isShort)
        assertTrue(line.closed)
        assertTrue(line.expired)
        assertEquals(line.pnl + marginBefore, line.cashDelta)
        assertNull(settled.state.shortPosition(oil))
        val record = settled.state.history.first()
        assertEquals("合约到期交割", record.note)
        assertTrue(record.isBuy)
    }

    @Test
    fun `期货空单不计借券费用也不计入融券负债`() {
        val oil = StockAsset.FU_OIL
        val oilPrice = oil.priceAt(TEST_NOW)
        val base = StockState()
            .shortSell(asset, 10, 20.0, 100_000, TEST_NOW)
            .state
            .shortSell(oil, 10, oilPrice, 100_000, TEST_NOW)
            .state
        assertEquals(0, base.shortFeeTotal())

        // 首次调用只记录起息日，30 天后才真正计提费用。
        val start = base.accrueShortInterest(TEST_NOW).state
        val later = start.accrueShortInterest(TEST_NOW + 30 * DAY_MILLIS).state
        val oilPosition = later.shortPosition(oil) ?: error("期货空单不应消失")
        assertEquals(0, oilPosition.feeCoins)
        assertEquals(0L, oilPosition.feeDay)
        assertTrue((later.shortPosition(asset)?.feeCoins ?: 0) > 0)

        // 空单保证金与浮盈属于担保资产，但合约市值不是借券负债。
        val stockLiability = (asset.priceAt(TEST_NOW) * asset.contractSize * 10 *
            asset.leverage).roundToInt()
        assertEquals(stockLiability, later.shortLiability(TEST_NOW))
        assertTrue(later.shortValue(TEST_NOW) > stockLiability - 1)
    }

    @Test
    fun `自选绩效与胜率统计可存档往返`() {
        val state = StockState(
            watchlist = listOf(asset.id, StockAsset.CB_SPRING.id),
            equity = listOf(EquityPoint(100L, 1_234), EquityPoint(101L, 1_200)),
            winTrades = 3,
            lossTrades = 2,
        )
        val decoded = decodeStockState(encodeStockState(state))

        assertEquals(state.watchlist, decoded.watchlist)
        assertEquals(state.equity, decoded.equity)
        assertEquals(3, decoded.winTrades)
        assertEquals(2, decoded.lossTrades)
        assertEquals(0.6, decoded.winRate() ?: 0.0, 0.0)
        assertTrue(decoded.isWatched(asset))
        assertFalse(decoded.isWatched(StockAsset.FU_OIL))
    }

    @Test
    fun `自选可以加入移除且不重复`() {
        val state = StockState()
            .toggleWatch(asset.id)
            .toggleWatch(StockAsset.CB_SPRING.id)
        assertEquals(listOf(asset.id, StockAsset.CB_SPRING.id), state.watchlist)

        val removed = state.toggleWatch(asset.id)
        assertEquals(listOf(StockAsset.CB_SPRING.id), removed.watchlist)

        val readded = removed.toggleWatch(StockAsset.CB_SPRING.id)
        assertTrue(readded.watchlist.isEmpty())
    }

    @Test
    fun `权益曲线同日覆盖并计算最大回撤`() {
        val state = StockState()
            .recordEquity(1L, 1_000)
            .recordEquity(2L, 1_200)
            .recordEquity(3L, 900)
            .recordEquity(3L, 950)

        assertEquals(3, state.equity.size)
        assertEquals(950, state.equity.last().total)
        // 同日快照被 950 覆盖，回撤按 1200 → 950 计算。
        assertEquals(250.0 / 1_200.0, state.maxDrawdown(), 1e-9)
        assertNull(StockState().winRate())
        assertEquals(0.0, StockState().maxDrawdown(), 0.0)
    }

    @Test
    fun `卖出盈利与亏损分别计入胜率`() {
        val cb = StockAsset.CB_SPRING
        val bought = StockState()
            .buy(cb, quantity = 10, price = 100.0, availableCoins = 100_000, timeMillis = TEST_NOW)
            .state
        assertEquals(10, bought.quantity(cb))

        val won = bought.sell(cb, quantity = 10, price = 105.0, timeMillis = TEST_NOW).state
        assertEquals(1, won.winTrades)
        assertEquals(0, won.lossTrades)
        assertEquals(1.0, won.winRate() ?: 0.0, 0.0)

        val lost = bought.sell(cb, quantity = 10, price = 95.0, timeMillis = TEST_NOW).state
        assertEquals(0, lost.winTrades)
        assertEquals(1, lost.lossTrades)
        assertEquals(0.0, lost.winRate() ?: -1.0, 0.0)
    }

    @Test
    fun `清空重开按现价了结持仓与委托并保留自选`() {
        val coins = 50_000
        val price = asset.priceAt(TEST_NOW)
        val base = StockState()
            .buy(asset, quantity = 100, price = price, availableCoins = coins, timeMillis = TEST_NOW)
            .state
            .toggleWatch(asset.id)
        val frozen = 1_000
        val state = base.copy(
            orders = listOf(
                order(isBuy = true, quantity = 100, limitPrice = price, frozenCoins = frozen),
            ),
        )
        val holdingValue = state.marketValue(TEST_NOW)
        val result = state.resetAccount(coins, TEST_NOW)

        assertTrue(result.state.holdings.isEmpty())
        assertTrue(result.state.orders.isEmpty())
        assertEquals(0, result.state.marginDebt)
        assertEquals(0, result.state.trades)
        assertEquals(listOf(asset.id), result.state.watchlist)
        assertEquals(1, result.state.equity.size)
        assertEquals(coins + frozen + holdingValue, result.state.equity.single().total)
        assertEquals(frozen + holdingValue, result.cashDelta)
        assertEquals(1, result.holdingsClosed)
        assertEquals(1, result.ordersCancelled)
    }

    @Test
    fun `清空重开会用剩余资产偿还负债并清零差额`() {
        val coins = 1_000
        val state = StockState(marginDebt = 2_000)
        val result = state.resetAccount(coins, TEST_NOW)

        assertEquals(0, result.state.marginDebt)
        assertEquals(0, result.state.equity.single().total)
        assertEquals(-coins, result.cashDelta)
        assertEquals(coins, result.debtCleared)
        assertEquals(1_000, result.debtWrittenOff)
    }

    @Test
    fun `转债转股按面值换股并返还零股现金`() {
        val bond = StockAsset.CB_SPRING
        val stock = bond.conversionUnderlying!!
        val price = bond.priceAt(TEST_NOW)
        val bought = StockState()
            .buy(bond, quantity = 10, price = price, availableCoins = 100_000, timeMillis = TEST_NOW)
            .state
        val result = bought.convertBond(bond, quantity = 10, timeMillis = TEST_NOW)

        assertTrue(result.executed)
        assertEquals(10, result.bonds)
        assertEquals(69, result.shares)
        assertEquals(
            bond.conversionRemainderCash(10, stock.priceAt(TEST_NOW)),
            result.cash,
        )
        val next = result.state!!
        assertNull(next.holding(bond))
        val converted = next.holding(stock)!!
        assertEquals(69, converted.quantity)
        // 转出的正股按 T+1 处理，当天不能卖出。
        assertEquals(0, converted.sellable(stock, beijingDayIndex(TEST_NOW)))
        assertTrue(next.history.first().note.contains("转股"))
    }

    @Test
    fun `转债整数倍换股不受浮点误差影响`() {
        // 1800 / 14.4 与 3300 / 13.2 都应是整数股，不能因浮点误差少算 1 股。
        assertEquals(125, StockAsset.CB_SPRING.conversionShares(18))
        assertEquals(250, StockAsset.CB_SEA.conversionShares(33))
        assertEquals(0, StockAsset.CB_SPRING.conversionRemainderCash(18, 18.6))
        assertEquals(0, StockAsset.CB_SEA.conversionRemainderCash(33, 9.3))
    }

    @Test
    fun `转债转股数量超过持仓时按持仓上限处理`() {
        val bond = StockAsset.CB_SPRING
        val state = StockState()
            .buy(
                bond,
                quantity = 10,
                price = bond.priceAt(TEST_NOW),
                availableCoins = 100_000,
                timeMillis = TEST_NOW,
            )
            .state
        val result = state.convertBond(bond, quantity = 999, timeMillis = TEST_NOW)

        assertTrue(result.executed)
        assertEquals(10, result.bonds)
        assertNull(result.state!!.holding(bond))
    }

    @Test
    fun `转债触发强赎后按公告价自动兑付`() {
        val bond = StockAsset.CB_SPRING
        val day = findCbDay(bond, redeem = true)
        val now = beijingClose(day)
        val bought = StockState()
            .buy(
                bond,
                quantity = 10,
                price = bond.priceAt(now),
                availableCoins = 100_000,
                timeMillis = now,
            )
            .state
        val announced = bought.settleCbEvents(now)

        assertTrue(announced.changed)
        val event = announced.state.cbEvents[bond.id]!!
        assertEquals(CbEventKind.REDEEM, event.kind)
        assertEquals(day, event.announcedDay)
        assertEquals(1, announced.notices.size)

        val redeemed = announced.state.settleCbEvents(bond.cbDeadlineClose(event.deadlineDay))

        assertTrue(redeemed.changed)
        assertEquals(1_008, redeemed.cashDelta)
        assertNull(redeemed.state.holding(bond))
        assertTrue(redeemed.state.cbEvents.isEmpty())
        assertEquals("强赎自动赎回", redeemed.state.history.first().note)
    }

    @Test
    fun `回售窗口内可手动回售且过期作废`() {
        val bond = StockAsset.CB_SEA
        val day = findCbDay(bond, redeem = false)
        val now = beijingClose(day)
        val bought = StockState()
            .buy(
                bond,
                quantity = 10,
                price = bond.priceAt(now),
                availableCoins = 100_000,
                timeMillis = now,
            )
            .state
        val announced = bought.settleCbEvents(now)
        val event = announced.state.cbEvents[bond.id]!!

        assertEquals(CbEventKind.PUT, event.kind)
        val put = announced.state.putBackBond(bond, now + MINUTE)
        assertTrue(put.executed)
        assertEquals(1_008, put.proceeds)
        assertNull(put.state!!.holding(bond))
        assertTrue(put.state!!.cbEvents.isEmpty())

        // 回售窗口结束仍未申报：公告失效、持仓保留，冷却期内不重复公告。
        val expired = announced.state.settleCbEvents(bond.cbDeadlineClose(event.deadlineDay))
        assertTrue(expired.changed)
        assertNotNull(expired.state.holding(bond))
        assertTrue(expired.state.cbEvents.isEmpty())
        assertTrue(expired.notices.isEmpty())
    }

    @Test
    fun `转债公告与冷却日可存档往返`() {
        val state = StockState(
            cbEvents = mapOf(
                "cb_spring" to CbEvent(
                    assetId = "cb_spring",
                    kind = CbEventKind.REDEEM,
                    announcedDay = 100L,
                    deadlineDay = 114L,
                    price = CB_REDEEM_PRICE,
                ),
            ),
            cbCheckDay = 100L,
            cbCooldown = mapOf("cb_sea" to 90L),
        )
        val decoded = decodeStockState(encodeStockState(state))

        assertEquals(state.cbEvents, decoded.cbEvents)
        assertEquals(100L, decoded.cbCheckDay)
        assertEquals(state.cbCooldown, decoded.cbCooldown)
    }

    @Test
    fun `市场快讯包含转债公告与市场概览且不改变状态`() {
        val bond = StockAsset.CB_SEA
        val day = findCbDay(bond, redeem = false)
        val now = beijingClose(day)
        val state = StockState()
            .buy(
                bond,
                quantity = 10,
                price = bond.priceAt(now),
                availableCoins = 100_000,
                timeMillis = now,
            )
            .state
        val announced = state.settleCbEvents(now).state
        val news = announced.marketNews(now)

        assertTrue(news.any { it.title.contains("回售公告") })
        assertTrue(news.any { it.id == "market" })
        assertFalse(news.any { it.title.contains("转股价值跟踪") })
        // 同一时间与账户状态下生成的内容完全一致。
        assertEquals(news, announced.marketNews(now))
    }

    @Test
    fun `卖出记录写入持有天数与已实现盈亏`() {
        val bought = StockState()
            .buy(asset, 10, 20.0, 10_000, TEST_NOW - DAY_MILLIS)
            .state
        val sold = bought.sell(asset, 10, 25.0, TEST_NOW)

        assertTrue(sold.executed)
        val trade = sold.state.history.first()
        assertEquals(1, trade.holdingDays)
        val expected = ((25.0 - 20.0) * 10).roundToInt() - trade.fee - trade.tax
        assertEquals(expected, trade.realizedPnl ?: Int.MIN_VALUE)
    }

    @Test
    fun `追踪止损从最高价回落触发并标记为追踪单`() {
        val bought = StockState()
            .buy(asset, 10, 20.0, 10_000, TEST_NOW - DAY_MILLIS)
            .state
        val current = asset.priceAt(TEST_NOW)
        val trailing = StockOrder(
            id = TEST_NOW + 1,
            assetId = asset.id,
            isBuy = false,
            quantity = 10,
            limitPrice = current,
            placedAt = TEST_NOW,
            validUntil = TEST_NOW + HOUR,
            trailingPercent = 5.0,
            extremePrice = current * 1.2,
        )
        val settlement = bought.copy(orders = listOf(trailing)).matchOrders(TEST_NOW)

        assertTrue(settlement.changed)
        assertTrue(settlement.state.holdings.isEmpty())
        assertTrue(settlement.state.orders.isEmpty())
        assertTrue(settlement.fills.isEmpty())
        val trigger = settlement.triggers.single()
        assertTrue(trigger.isTrailing)
        assertFalse(trigger.isBuy)
    }

    @Test
    fun `到价提醒只在触及时移除`() {
        val current = asset.priceAt(TEST_NOW)
        val state = StockState()
            .addAlert(
                PriceAlert(
                    id = 1L,
                    assetId = asset.id,
                    targetPrice = current * 0.99,
                    above = true,
                    placedAt = TEST_NOW,
                ),
            )
            .addAlert(
                PriceAlert(
                    id = 2L,
                    assetId = asset.id,
                    targetPrice = current * 1.5,
                    above = true,
                    placedAt = TEST_NOW,
                ),
            )

        val check = state.checkAlerts(TEST_NOW)
        assertEquals(1, check.triggered.size)
        assertEquals(1L, check.triggered.single().id)
        assertEquals(1, check.state.alerts.size)
        assertEquals(2L, check.state.alerts.single().id)
        // 已经触发的提醒不会重复提示。
        assertTrue(check.state.checkAlerts(TEST_NOW).triggered.isEmpty())
    }

    @Test
    fun `模拟新股按交易日确定性生成`() {
        val day = beijingDayIndex(TEST_NOW)
        val offer = ipoOfferForDay(day)

        assertEquals(offer, ipoOfferForDay(day))
        assertTrue(offer.code.startsWith("688") || offer.code.startsWith("78"))
        assertTrue(offer.issuePrice >= 5.0 && offer.issuePrice < 50.0)
        assertTrue(offer.listingDay > day)
        assertEquals(offer.lotCost, (offer.issuePrice * offer.lotSize).roundToInt())

        val listingPrice = ipoListingPrice(offer.code, offer.listingDay, offer.issuePrice)
        assertTrue(listingPrice >= offer.issuePrice * 0.85 - 0.01)
        assertTrue(listingPrice <= offer.issuePrice * 1.84 + 0.01)

        val subscription = IpoSubscription(
            code = offer.code,
            name = offer.name,
            issuePrice = offer.issuePrice,
            lotSize = offer.lotSize,
            lots = MAX_IPO_LOTS,
            cost = offer.lotCost * MAX_IPO_LOTS,
            dayIndex = day,
            listingDay = offer.listingDay,
            listingTime = offer.listingTime,
        )
        val allocated = ipoAllocation(subscription)
        assertTrue(allocated in 0..MAX_IPO_LOTS)
    }

    @Test
    fun `新股上市开盘结算中签并退回未中签资金`() {
        val day = beijingDayIndex(TEST_NOW)
        val offer = ipoOfferForDay(day)
        val subscribed = StockState().subscribeIpo(offer, 3, 100_000)
        val subscription = subscribed.ipo
        assertNotNull(subscription)
        assertEquals(offer.lotCost * 3, subscription!!.cost)

        assertNull(subscribed.settleIpo(offer.listingTime - 1).result)
        val settlement = subscribed.settleIpo(offer.listingTime)
        val result = settlement.result
        assertNotNull(result)
        assertNull(settlement.state.ipo)
        assertEquals(result, settlement.state.ipoHistory.first())

        val expectedRefund = offer.lotCost * (3 - result!!.allocated)
        assertEquals(expectedRefund + result.proceeds, settlement.cashDelta)
        assertEquals(
            result.proceeds - (result.allocated * offer.lotSize * offer.issuePrice).roundToInt(),
            result.netPnl,
        )
    }

    @Test
    fun `打新冻结的申购款算在总资产里`() {
        val offer = ipoOfferForDay(beijingDayIndex(TEST_NOW))
        val subscribed = StockState().subscribeIpo(offer, 2, 100_000)
        val cost = subscribed.ipo!!.cost

        assertEquals(
            StockState().totalAssets(100, TEST_NOW) + cost,
            subscribed.totalAssets(100, TEST_NOW),
        )
    }

    @Test
    fun `清空重开会把打新冻结款退回`() {
        val offer = ipoOfferForDay(beijingDayIndex(TEST_NOW))
        val subscribed = StockState().subscribeIpo(offer, 2, 100_000)
        val cost = subscribed.ipo!!.cost

        val reset = subscribed.resetAccount(100, TEST_NOW)

        assertNull(reset.state.ipo)
        assertEquals(cost, reset.cashDelta)
        assertEquals(100 + cost, reset.state.totalAssets(100 + cost, TEST_NOW))
    }

    @Test
    fun `新增存档字段可以往返且旧存档仍可读取`() {
        val day = beijingDayIndex(TEST_NOW)
        val offer = ipoOfferForDay(day)
        val trade = StockTrade(
            timeMillis = TEST_NOW,
            assetId = asset.id,
            isBuy = false,
            quantity = 10,
            price = 25.0,
            amount = 250,
            fee = 1,
            tax = 1,
            realizedPnl = -12,
            holdingDays = 3,
        )
        val trailing = StockOrder(
            id = TEST_NOW + 1,
            assetId = asset.id,
            isBuy = false,
            quantity = 10,
            limitPrice = 30.0,
            placedAt = TEST_NOW,
            validUntil = TEST_NOW + HOUR,
            trailingPercent = 6.5,
            extremePrice = 33.0,
            lastTrailAt = TEST_NOW,
        )
        val bet = IndexBetResult(
            dayIndex = day - 1,
            directionUp = true,
            stake = 50,
            changePercent = 1.25,
            won = true,
            flat = false,
            payout = 100,
        )
        val alert = PriceAlert(
            id = 9L,
            assetId = asset.id,
            targetPrice = 33.33,
            above = false,
            placedAt = TEST_NOW,
        )
        val subscription = IpoSubscription(
            code = offer.code,
            name = offer.name,
            issuePrice = offer.issuePrice,
            lotSize = offer.lotSize,
            lots = 2,
            cost = offer.lotCost * 2,
            dayIndex = day,
            listingDay = offer.listingDay,
            listingTime = offer.listingTime,
        )
        val ipoResult = IpoResult(
            code = offer.code,
            name = offer.name,
            issuePrice = offer.issuePrice,
            lotSize = offer.lotSize,
            lots = 2,
            allocated = 1,
            cost = offer.lotCost * 2,
            salePrice = offer.issuePrice * 1.1,
            proceeds = 1234,
            dayIndex = day,
            listingDay = offer.listingDay,
            listingTime = offer.listingTime,
        )
        val state = StockState(
            history = listOf(trade),
            orders = listOf(trailing),
            betHistory = listOf(bet),
            alerts = listOf(alert),
            ipo = subscription,
            ipoHistory = listOf(ipoResult),
        )

        val decoded = decodeStockState(encodeStockState(state))
        assertEquals(-12, decoded.history.single().realizedPnl)
        assertEquals(3, decoded.history.single().holdingDays)
        assertEquals(6.5, decoded.orders.single().trailingPercent, 0.0)
        assertEquals(33.0, decoded.orders.single().extremePrice, 0.0)
        assertEquals(bet, decoded.betHistory.single())
        assertEquals(alert, decoded.alerts.single())
        assertEquals(subscription, decoded.ipo)
        assertEquals(ipoResult.code, decoded.ipoHistory.single().code)
        assertEquals(ipoResult.allocated, decoded.ipoHistory.single().allocated)

        // 旧存档没有新字段时按默认值读取。
        val legacy = decodeStockState("{\"trades\":2}")
        assertEquals(2, legacy.trades)
        assertTrue(legacy.history.isEmpty())
        assertTrue(legacy.betHistory.isEmpty())
        assertTrue(legacy.alerts.isEmpty())
        assertTrue(legacy.ipoHistory.isEmpty())
        assertNull(legacy.ipo)
    }

    private fun order(
        isBuy: Boolean,
        quantity: Int,
        limitPrice: Double,
        placedAt: Long = TEST_NOW,
        validUntil: Long = dayAt(0, 15, 0),
        frozenCoins: Int = 0,
        triggerPrice: Double = 0.0,
        triggerAbove: Boolean = false,
        triggeredAt: Long = 0L,
    ): StockOrder = StockOrder(
        id = placedAt,
        assetId = asset.id,
        isBuy = isBuy,
        quantity = quantity,
        limitPrice = limitPrice,
        placedAt = placedAt,
        validUntil = validUntil,
        frozenCoins = frozenCoins,
        triggerPrice = triggerPrice,
        triggerAbove = triggerAbove,
        triggeredAt = triggeredAt,
    )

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

        /** 北京时间第 [day] 天中午 12:00。 */
        fun beijingNoon(day: Long): Long = day * DAY_MILLIS - 8 * HOUR + 12 * HOUR

        /** 北京时间第 [day] 天 09:31，A 股开盘后一分钟。 */
        fun beijingMorning(day: Long): Long = day * DAY_MILLIS - 8 * HOUR + 9 * HOUR + 31 * MINUTE

        /** 北京时间第 [day] 天 15:00 收盘。 */
        fun beijingClose(day: Long): Long = day * DAY_MILLIS - 8 * HOUR + 15 * HOUR

        /** 从 [TEST_NOW] 起找一个收盘后满足强赎或回售条件的交易日。 */
        fun findCbDay(target: StockAsset, redeem: Boolean): Long {
            val base = beijingDayIndex(TEST_NOW)
            for (offset in 0..3_000) {
                val day = base + offset
                if (target.exchange.closedOn(day)) continue
                val status = target.cbStatus(beijingClose(day)) ?: continue
                if (if (redeem) status.redeemMet else status.putMet) return day
            }
            throw AssertionError("3000 天内没有找到 ${target.id} 的转债触发日")
        }

        /** 从 [TEST_NOW] 起往后找一个确定会发生临时停牌的交易日。 */
        fun findHalt(target: StockAsset): TradingHalt {
            val base = beijingDayIndex(TEST_NOW)
            for (offset in 0..800) {
                target.tradingHalt(base + offset)?.let { return it }
            }
            throw AssertionError("800 天内没有找到 ${target.id} 的停牌日")
        }
    }
}