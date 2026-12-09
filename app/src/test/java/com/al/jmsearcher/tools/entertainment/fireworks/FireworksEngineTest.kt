package com.al.jmsearcher.tools.entertainment.fireworks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FireworksEngineTest {

    private fun engine(autoEnabled: Boolean = false): FireworksEngine =
        FireworksEngine(Random(7)).apply {
            resize(width = 1080f, height = 1800f, density = 2.75f)
            this.autoEnabled = autoEnabled
        }

    @Test
    fun `布局后生成星空并记录画布尺寸`() {
        val engine = engine()
        assertEquals(1080f, engine.width, 0.01f)
        assertEquals(1800f, engine.height, 0.01f)
        assertEquals(88, engine.stars.size)
        assertTrue(engine.stars.all { it.x in 0f..1080f && it.y in 0f..1800f })
    }

    @Test
    fun `点击发射的烟花上升后炸开成火星与冲击波`() {
        val engine = engine()
        engine.launchAt(targetX = 540f, targetY = 420f)
        assertEquals(1, engine.rockets.size)
        assertTrue("烟花应从屏幕底部向上飞", engine.rockets.first().vy < 0f)

        var steps = 0
        while (engine.rockets.isNotEmpty() && steps < 600) {
            engine.update(0.016f)
            steps++
        }

        assertTrue("烟花应在 10 秒内炸开", steps < 600)
        assertTrue("炸开后应产生火星", engine.sparks.isNotEmpty())
        assertTrue("炸开后应产生冲击波", engine.rings.isNotEmpty())
    }

    @Test
    fun `自动模式会自行发射烟花`() {
        val engine = engine(autoEnabled = true)
        var sawFirework = false
        repeat(400) {
            engine.update(0.016f)
            if (engine.rockets.isNotEmpty() || engine.sparks.isNotEmpty()) sawFirework = true
        }
        assertTrue("自动模式应在一段时间内发射烟花", sawFirework)
    }

    @Test
    fun `关闭自动模式后保持安静`() {
        val engine = engine(autoEnabled = false)
        repeat(400) { engine.update(0.016f) }
        assertTrue(engine.rockets.isEmpty())
        assertTrue(engine.sparks.isEmpty())
        assertTrue(engine.rings.isEmpty())
    }

    @Test
    fun `清空会移除全部粒子`() {
        val engine = engine()
        engine.launchFinale()
        repeat(40) { engine.update(0.016f) }
        assertTrue(engine.rockets.isNotEmpty() || engine.sparks.isNotEmpty())

        engine.clear()
        assertTrue(engine.rockets.isEmpty())
        assertTrue(engine.sparks.isEmpty())
        assertTrue(engine.rings.isEmpty())
    }

    @Test
    fun `火星数量始终不超过上限`() {
        val engine = engine()
        repeat(24) {
            engine.launchFinale()
            repeat(10) {
                engine.update(0.05f)
                assertTrue(
                    "火星数量应被裁剪到上限",
                    engine.sparks.size <= FireworksEngine.MAX_FIREWORK_SPARKS,
                )
            }
        }
    }

    @Test
    fun `发射目标会被限制在夜空范围内`() {
        val engine = engine()
        engine.launchAt(targetX = -200f, targetY = -400f)
        assertTrue(engine.rockets.last().explodeY >= engine.height * 0.08f)

        engine.launchAt(targetX = 2000f, targetY = 3000f)
        assertTrue(engine.rockets.last().explodeY <= engine.height * 0.78f)
    }

    @Test
    fun `更新时长为零不会改变粒子状态`() {
        val engine = engine()
        engine.launchAt(540f, 500f)
        val before = engine.rockets.first().y
        engine.update(0f)
        assertEquals(before, engine.rockets.first().y, 0.001f)
    }
}