package com.al.jmsearcher.tools.entertainment.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TechnicalIndicatorsTest {

    @Test
    fun `简单移动平均在样本足够前为 null`() {
        val ma = simpleMovingAverage(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 5)
        assertNull(ma[0])
        assertNull(ma[3])
        assertEquals(3.0, ma[4]!!, 1e-9)

        val rolling = simpleMovingAverage(listOf(1.0, 2.0, 3.0, 4.0), 2)
        assertNull(rolling[0])
        assertEquals(1.5, rolling[1]!!, 1e-9)
        assertEquals(2.5, rolling[2]!!, 1e-9)
        assertEquals(3.5, rolling[3]!!, 1e-9)
    }

    @Test
    fun `简单移动平均遇到非法参数时整列返回 null`() {
        assertEquals(listOf(null, null), simpleMovingAverage(listOf(1.0, 2.0), 0))
        assertTrue(simpleMovingAverage(emptyList(), 5).isEmpty())
    }

    @Test
    fun `RSI 在单边上涨时为 100 单边下跌时为 0`() {
        val rising = (1..30).map { it.toDouble() }
        val falling = (1..30).map { 30.0 - it }

        assertEquals(100.0, rsiSeries(rising).last()!!, 1e-9)
        assertEquals(0.0, rsiSeries(falling).last()!!, 1e-9)
    }

    @Test
    fun `RSI 样本不足的位置为 null`() {
        val rsi = rsiSeries(List(14) { it.toDouble() })
        assertTrue(rsi.all { it == null })
        assertEquals(14, rsi.size)
    }

    @Test
    fun `价格恒定时的布林带三轨重合且带宽为零`() {
        val boll = bollSeries(List(25) { 10.0 })
        assertNull(boll[18])
        val band = boll[24]!!
        assertEquals(10.0, band.middle, 1e-9)
        assertEquals(10.0, band.upper, 1e-9)
        assertEquals(10.0, band.lower, 1e-9)
    }

    @Test
    fun `布林带上下轨围绕中轨对称展开`() {
        val band = bollSeries((1..20).map { it.toDouble() })!!.last()!!
        assertEquals(10.5, band.middle, 1e-9)
        assertEquals(band.middle - band.lower, band.upper - band.middle, 1e-9)
        assertTrue(band.upper > band.middle && band.middle > band.lower)
    }

    @Test
    fun `价格恒定时 MACD 全部归零`() {
        val macd = macdSeries(List(40) { 8.0 })
        assertEquals(40, macd.size)
        macd.forEach { point ->
            assertNotNull(point)
            assertEquals(0.0, point!!.dif, 1e-9)
            assertEquals(0.0, point.dea, 1e-9)
            assertEquals(0.0, point.histogram, 1e-9)
        }
    }

    @Test
    fun `MACD 在持续上涨时 DIF 位于 DEA 上方`() {
        val macd = macdSeries((1..60).map { it.toDouble() }).last()!!
        assertTrue(macd.dif > macd.dea)
        assertTrue(macd.histogram > 0.0)
    }

    @Test
    fun `均线多头排列判为偏多`() {
        val bars = risingBars(40)
        val analysis = analyzeTechnicals(bars)
        assertEquals("偏多", analysis.verdict)
        assertTrue(analysis.score >= 2)
        assertTrue(analysis.summary.contains("综合偏多"))
        assertEquals(40, analysis.closes.size)
    }

    @Test
    fun `均线空头排列判为偏空`() {
        val bars = risingBars(40, start = 400.0, step = -4.0)
        val analysis = analyzeTechnicals(bars)
        assertEquals("偏空", analysis.verdict)
        assertTrue(analysis.score <= -2)
        assertTrue(analysis.summary.contains("综合偏空"))
    }

    @Test
    fun `没有交叉信号时摘要描述均线排列而不是均线纠缠`() {
        assertEquals(
            "均线多头排列",
            technicalSummaryHint(emptyList(), lastClose = 105.0, lastMa5 = 100.0, lastMa10 = 95.0),
        )
        assertEquals(
            "均线空头排列",
            technicalSummaryHint(emptyList(), lastClose = 95.0, lastMa5 = 100.0, lastMa10 = 105.0),
        )
        assertEquals(
            "均线粘合，等待方向选择",
            technicalSummaryHint(emptyList(), lastClose = 100.0, lastMa5 = 101.0, lastMa10 = 100.5),
        )
        assertEquals(
            "样本不足，暂无信号",
            technicalSummaryHint(emptyList(), lastClose = 100.0, lastMa5 = 100.0, lastMa10 = null),
        )
        assertEquals(
            "MACD 金叉 · RSI 超买",
            technicalSummaryHint(
                listOf("MACD 金叉", "RSI 超买"),
                lastClose = 105.0,
                lastMa5 = 100.0,
                lastMa10 = 95.0,
            ),
        )
    }

    @Test
    fun `K 线太少时摘要提示样本不足`() {
        val bars = risingBars(5)
        val analysis = analyzeTechnicals(bars)
        assertTrue(analysis.summary.startsWith("样本不足"))
        assertEquals("震荡", analysis.verdict)
    }

    @Test
    fun `市场情绪由模拟盘口推得且分数在有效区间`() {
        val sentiment = StockAsset.A_QINGSHAN.marketSentiment(TEST_NOW)
        assertNotNull(sentiment)
        sentiment!!
        assertTrue(sentiment.score in 0..100)
        assertTrue(sentiment.bidRatio in 0.0..1.0)
        assertTrue(sentiment.activeBuyRatio in 0.0..1.0)
        assertTrue(sentiment.label in listOf("偏多", "偏空", "中性"))
        assertTrue(sentiment.trendLabel in listOf("多头排列", "空头排列", "均线纠缠", "样本不足"))
    }

    @Test
    fun `逆回购没有多空情绪`() {
        assertNull(StockAsset.REPO_GC001.marketSentiment(TEST_NOW))
    }

    @Test
    fun `价格偏离百分比处理零基准`() {
        assertEquals(0.0, priceDeviationPercent(10.0, 0.0), 1e-9)
        assertEquals(10.0, priceDeviationPercent(110.0, 100.0), 1e-9)
        assertEquals(-10.0, priceDeviationPercent(90.0, 100.0), 1e-9)
    }

    /** 逐日按固定步长涨跌的确定性 K 线，[step] 为负数时是单边下跌。 */
    private fun risingBars(count: Int, start: Double = 100.0, step: Double = 2.0): List<DailyBar> =
        (0 until count).map { index ->
            val open = start + step * index
            val close = open + step
            DailyBar(
                dayIndex = 20_000L + index,
                open = open,
                high = maxOf(open, close) + 0.5,
                low = minOf(open, close) - 0.5,
                close = close,
            )
        }

    private companion object {
        /** 2024-01-15 周一 10:00（北京时间），A 股正在交易。 */
        const val TEST_NOW = 1_705_284_000_000L
    }
}