package com.al.jmsearcher.tools.entertainment.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StockModelsTest {

    private val asset = StockAsset.A_QINGSHAN
    private val now = 1_700_000_000_000L

    @Test
    fun `模拟价格由时间确定且始终为正`() {
        assertEquals(asset.priceAt(now), asset.priceAt(now), 0.0)

        val samples = (0 until 120).map { index ->
            asset.priceAt(now + index * 60_000L)
        }
        assertTrue(samples.all { it > 0.0 })
        assertTrue("价格需要随时间变化", samples.distinct().size > 1)
        assertTrue(samples.max() - samples.min() > 0.01)
        assertTrue(samples.all { !it.isNaN() && !it.isInfinite() })
    }

    @Test
    fun `二十四小时涨跌幅按前后价格计算`() {
        val past = asset.priceAt(now - DAY_MILLIS)
        val current = asset.priceAt(now)
        val expected = (current - past) / past * 100.0
        assertEquals(expected, asset.changePercent(now), 1e-9)
    }

    @Test
    fun `手续费按千分之一四舍五入`() {
        assertEquals(0, tradeFee(100))
        assertEquals(0, tradeFee(499))
        assertEquals(1, tradeFee(1_000))
        assertEquals(10, tradeFee(10_000))
        assertEquals(0, tradeFee(-5))
    }

    @Test
    fun `买入扣款并记录持仓与平均成本`() {
        val result = StockState().buy(asset, quantity = 5, price = 20.0, availableCoins = 200)
        assertTrue(result.executed)
        assertEquals(-100, result.coinDelta)
        assertEquals(5, result.quantity)

        val holding = result.state.holding(asset)
        assertEquals(5, holding?.quantity)
        assertEquals(20.0, holding?.avgPrice ?: 0.0, 0.0)
        assertEquals(1, result.state.trades)
        assertEquals(100, result.state.costBasis())
    }

    @Test
    fun `分批买入按数量加权平均成本`() {
        val first = StockState()
            .buy(asset, quantity = 2, price = 10.0, availableCoins = 1_000)
            .state
        val second = first
            .buy(asset, quantity = 2, price = 20.0, availableCoins = 1_000)
            .state
        assertEquals(4, second.quantity(asset))
        assertEquals(15.0, second.holding(asset)?.avgPrice ?: 0.0, 0.0)
        assertEquals(60, second.costBasis())
    }

    @Test
    fun `资金不足时买入不产生任何变化`() {
        val result = StockState().buy(asset, quantity = 5, price = 20.0, availableCoins = 99)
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
            .buy(asset, quantity = 5, price = 20.0, availableCoins = 1_000)
            .state
        val result = bought.sell(asset, quantity = 2, price = 24.0)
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
            .buy(asset, quantity = 5, price = 20.0, availableCoins = 1_000)
            .state
        val result = bought.sell(asset, quantity = 99, price = 24.0)
        assertEquals(5, result.quantity)
        assertEquals(120, result.coinDelta)
        assertNull(result.state.holding(asset))
        assertTrue(result.state.holdings.isEmpty())
        assertEquals(20, result.state.realizedCoins)
    }

    @Test
    fun `没有持仓时不能卖出`() {
        val result = StockState().sell(asset, quantity = 1, price = 20.0)
        assertFalse(result.executed)
        assertEquals(0, result.coinDelta)
    }

    @Test
    fun `期货只占用三分之一保证金但盈亏按三倍计算`() {
        val oil = StockAsset.FU_OIL
        assertEquals(3, oil.leverage)
        assertEquals(20, oil.buyCost(1, 60.0))

        val state = StockState()
            .buy(oil, quantity = 1, price = 60.0, availableCoins = 100)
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
            .buy(oil, quantity = 1, price = 60.0, availableCoins = 100)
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
        ).state.sell(oil, quantity = 1, price = 39.0)
        assertEquals(0, liquidated.coinDelta)
        assertEquals(-20, liquidated.state.realizedCoins)
        assertTrue(liquidated.state.holdings.isEmpty())
    }

    @Test
    fun `存档编码解码保持一致`() {
        val state = StockState()
            .buy(asset, quantity = 3, price = 20.0, availableCoins = 1_000)
            .state
            .sell(asset, quantity = 1, price = 22.0)
            .state
        assertEquals(state, decodeStockState(encodeStockState(state)))
    }

    @Test
    fun `损坏的存档回退到空仓`() {
        assertEquals(StockState(), decodeStockState("not json"))
        assertEquals(StockState(), decodeStockState(null))
        assertEquals(StockState(), decodeStockState(""))

        val invalid = decodeStockState(
            """{"trades":-3,"realizedCoins":5,"holdings":[""" +
                """{"asset":"unknown","quantity":5,"avgPrice":1.0},""" +
                """{"asset":"a_qingshan","quantity":-1,"avgPrice":2.0}]}""",
        )
        assertEquals(0, invalid.trades)
        assertTrue(invalid.holdings.isEmpty())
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
        assertEquals("+1.23%", formatPercent(1.234))
        assertEquals("-0.80%", formatPercent(-0.8))
        assertEquals("+5", formatSignedCoins(5))
        assertEquals("-7", formatSignedCoins(-7))
        assertEquals("0", formatSignedCoins(0))
    }
}