package com.al.jmsearcher.tools.entertainment.stock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class MarketEventTest {

    @Test
    fun `事件按品种与市场日确定性生成`() {
        val asset = StockAsset.entries.first { !it.isOption && !it.isRepo }
        val day = marketDayIndexOf(TEST_NOW)
        assertEquals(asset.eventForDay(day), asset.eventForDay(day))
        val event = findEvent(asset)
        assertNotNull("200 个市场日内应当至少出现一次事件", event)
        assertEquals(asset.eventForDay(event!!.marketDay), event)
    }

    @Test
    fun `市场日按北京时间六点切日`() {
        val day = beijingDayIndex(TEST_NOW)
        val base = day * DAY_MILLIS - BEIJING_OFFSET
        assertEquals(day - 1, marketDayIndexOf(base + 5 * HOUR + 59 * MINUTE))
        assertEquals(day - 1, marketDayIndexOf(base + 6 * HOUR - 1))
        assertEquals(day, marketDayIndexOf(base + 6 * HOUR))
        assertEquals(day, marketDayIndexOf(base + 6 * HOUR + 1))
        assertEquals(day, marketDayIndexOf(base + 23 * HOUR + 59 * MINUTE))
    }

    @Test
    fun `约四成半的市场日会出现事件`() {
        val assets = StockAsset.entries.filter { !it.isOption && !it.isRepo }
        val baseDay = marketDayIndexOf(TEST_NOW)
        var hits = 0
        var total = 0
        for (asset in assets) {
            for (offset in 0 until 200L) {
                total++
                if (asset.eventForDay(baseDay + offset) != null) hits++
            }
        }
        val ratio = hits.toDouble() / total
        assertTrue("事件比例 $ratio 应接近 45%", ratio in 0.35..0.55)
    }

    @Test
    fun `期权与逆回购不参与事件`() {
        val baseDay = marketDayIndexOf(TEST_NOW)
        StockAsset.entries.filter { it.isOption || it.isRepo }.forEach { asset ->
            for (offset in 0 until 60L) {
                assertNull("${asset.displayName} 不应有事件", asset.eventForDay(baseDay + offset))
            }
        }
    }

    @Test
    fun `事件方向只有正负一且强度落在区间内`() {
        val baseDay = marketDayIndexOf(TEST_NOW)
        var checked = 0
        StockAsset.entries.forEach { asset ->
            for (offset in 0 until 100L) {
                val event = asset.eventForDay(baseDay + offset) ?: continue
                checked++
                assertTrue(event.direction == 1 || event.direction == -1)
                assertTrue("强度 ${event.strength}", event.strength in 0.35..0.9)
                assertTrue(event.title.isNotBlank())
                assertTrue(event.body.isNotBlank())
                assertEquals(asset.id, event.assetId)
                assertEquals(baseDay + offset, event.marketDay)
            }
        }
        assertTrue("样本中应当有事件", checked > 0)
    }

    @Test
    fun `六点切日处价格影响归零且中午方向与事件一致`() {
        val asset = StockAsset.entries.first { !it.isOption && !it.isRepo }
        val event = findEvent(asset)!!
        val dayStart = event.marketDay * DAY_MILLIS - BEIJING_OFFSET + 6 * HOUR
        assertEquals(0.0, asset.eventPriceImpact(dayStart), 1e-12)
        assertEquals(0.0, asset.eventPriceImpact(dayStart + DAY_MILLIS - 1), 1e-6)

        val noon = dayStart + 12 * HOUR
        val expected = event.direction * event.strength * asset.volatility *
            sin(PI * 0.5)
        assertEquals(expected, asset.eventPriceImpact(noon), 1e-12)
        assertEquals(
            if (event.direction > 0) 1 else -1,
            if (asset.eventPriceImpact(noon) > 0) 1 else -1,
        )
        assertTrue(abs(asset.eventPriceImpact(noon)) <= event.strength * asset.volatility)
    }

    @Test
    fun `当前事件与当日事件查询一致`() {
        val asset = StockAsset.entries.first { !it.isOption && !it.isRepo }
        assertEquals(
            asset.eventForDay(marketDayIndexOf(TEST_NOW)),
            asset.currentEvent(TEST_NOW),
        )
    }

    @Test
    fun `快讯会列出今日事件并标明影响价格`() {
        val baseDay = marketDayIndexOf(TEST_NOW)
        val now = baseDay * DAY_MILLIS - BEIJING_OFFSET + 10 * HOUR
        val news = StockState().marketNews(now)
        val eventNews = news.filter { it.id.startsWith("event_") }
        val expected = StockAsset.entries.count { it.currentEvent(now) != null }
        assertEquals(minOf(expected, 3), eventNews.size)
        eventNews.forEach { item ->
            assertTrue(item.body.contains("会实际影响今日价格"))
            assertTrue(item.title.contains("·"))
            assertTrue(item.tone != NewsTone.NEUTRAL)
        }
    }

    private fun findEvent(asset: StockAsset): MarketEvent? {
        val baseDay = marketDayIndexOf(TEST_NOW)
        for (offset in 0 until 200L) {
            asset.eventForDay(baseDay + offset)?.let { return it }
        }
        return null
    }

    private companion object {
        /** 2024-01-15 周一 10:00（北京时间）。 */
        const val TEST_NOW = 1_705_284_000_000L
        const val MINUTE = 60_000L
        const val HOUR = 3_600_000L
        const val BEIJING_OFFSET = 8 * HOUR
    }
}