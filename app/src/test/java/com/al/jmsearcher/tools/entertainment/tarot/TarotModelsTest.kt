package com.al.jmsearcher.tools.entertainment.tarot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TarotModelsTest {

    @Test
    fun `大阿卡纳包含 22 张编号连续的牌`() {
        assertEquals(22, TAROT_MAJOR_ARCANA.size)
        assertEquals((0..21).toList(), TAROT_MAJOR_ARCANA.map { it.number })
        assertEquals("0", TAROT_MAJOR_ARCANA.first().roman)
        assertEquals("XXI", TAROT_MAJOR_ARCANA.last().roman)
    }

    @Test
    fun `每张牌的名称与英文名唯一`() {
        val names = TAROT_MAJOR_ARCANA.map { it.name }
        val englishNames = TAROT_MAJOR_ARCANA.map { it.englishName }
        assertEquals(names.size, names.toSet().size)
        assertEquals(englishNames.size, englishNames.toSet().size)
        assertTrue(names.all { it.isNotBlank() })
        assertTrue(englishNames.all { it.isNotBlank() })
    }

    @Test
    fun `每张牌都有牌面关键词与两面解读`() {
        TAROT_MAJOR_ARCANA.forEach { card ->
            assertTrue("${card.name} 缺少牌面", card.imageRes != 0)
            assertTrue("${card.name} 缺少关键词", card.keywords.isNotEmpty())
            assertTrue("${card.name} 关键词为空", card.keywords.all { it.isNotBlank() })
            assertTrue("${card.name} 正位解读过短", card.upright.length >= 15)
            assertTrue("${card.name} 逆位解读过短", card.reversed.length >= 15)
            assertFalse("${card.name} 正逆位解读相同", card.upright == card.reversed)
        }
        assertEquals(
            "每张牌应使用不同的牌面",
            TAROT_MAJOR_ARCANA.size,
            TAROT_MAJOR_ARCANA.map { it.imageRes }.toSet().size,
        )
    }

    @Test
    fun `编号与牌面顺序一致`() {
        val expectedRomans = listOf(
            "0", "I", "II", "III", "IV", "V", "VI", "VII",
            "VIII", "IX", "X", "XI", "XII", "XIII", "XIV", "XV",
            "XVI", "XVII", "XVIII", "XIX", "XX", "XXI",
        )
        assertEquals(expectedRomans, TAROT_MAJOR_ARCANA.map { it.roman })
        assertEquals("正义", TAROT_MAJOR_ARCANA[8].name)
        assertEquals("力量", TAROT_MAJOR_ARCANA[11].name)
        assertEquals("高塔", TAROT_MAJOR_ARCANA[16].name)
        assertEquals("星星", TAROT_MAJOR_ARCANA[17].name)
    }

    @Test
    fun `相同随机种子得到相同结果`() {
        val first = drawTarot(Random(7))
        val second = drawTarot(Random(7))
        assertEquals(first.card, second.card)
        assertEquals(first.orientation, second.orientation)
    }

    @Test
    fun `关闭逆位时只抽正位`() {
        val random = Random(42)
        repeat(200) {
            val draw = drawTarot(random, allowReversed = false)
            assertEquals(TarotOrientation.Upright, draw.orientation)
            assertEquals(draw.card.upright, draw.meaning)
            assertEquals(draw.card.reversed, draw.alternativeMeaning)
        }
    }

    @Test
    fun `随机抽牌能覆盖全部牌面与两种方向`() {
        val random = Random(2024)
        val drawnCards = mutableSetOf<Int>()
        val orientations = mutableSetOf<TarotOrientation>()
        repeat(2000) {
            val draw = drawTarot(random)
            drawnCards += draw.card.number
            orientations += draw.orientation
            val expected = if (draw.orientation == TarotOrientation.Upright) {
                draw.card.upright
            } else {
                draw.card.reversed
            }
            assertEquals(expected, draw.meaning)
        }
        assertEquals((0..21).toSet(), drawnCards)
        assertEquals(TarotOrientation.entries.toSet(), orientations)
    }
}