package com.al.jmsearcher.tools.entertainment.casino

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPokerModelsTest {

    private fun card(rank: Int, suit: CardSuit = CardSuit.SPADE) = PlayingCard(rank, suit)

    @Test
    fun `皇家同花顺是 A 到 10 同花`() {
        val cards = listOf(
            card(1, CardSuit.HEART),
            card(13, CardSuit.HEART),
            card(12, CardSuit.HEART),
            card(11, CardSuit.HEART),
            card(10, CardSuit.HEART),
        )
        assertEquals(VideoPokerHand.ROYAL_FLUSH, evaluateVideoPoker(cards))
        // 250 倍：押 4000 回收一百万。
        val round = dealVideoPoker(4_000, forcedDeck = cards + filler())
        val drawn = drawVideoPoker(round.copy(held = setOf(0, 1, 2, 3, 4)))
        assertEquals(1_000_000, drawn.payout)
    }

    @Test
    fun `同花顺与普通顺子分开算`() {
        assertEquals(
            VideoPokerHand.STRAIGHT_FLUSH,
            evaluateVideoPoker(
                listOf(
                    card(9, CardSuit.CLUB),
                    card(8, CardSuit.CLUB),
                    card(7, CardSuit.CLUB),
                    card(6, CardSuit.CLUB),
                    card(5, CardSuit.CLUB),
                ),
            ),
        )
        assertEquals(
            VideoPokerHand.STRAIGHT,
            evaluateVideoPoker(
                listOf(
                    card(9, CardSuit.CLUB),
                    card(8, CardSuit.HEART),
                    card(7, CardSuit.SPADE),
                    card(6, CardSuit.DIAMOND),
                    card(5, CardSuit.CLUB),
                ),
            ),
        )
    }

    @Test
    fun `A 可以当最小牌组成轮子顺`() {
        val wheel = listOf(
            card(1),
            card(2, CardSuit.HEART),
            card(3, CardSuit.CLUB),
            card(4, CardSuit.DIAMOND),
            card(5, CardSuit.SPADE),
        )
        assertEquals(VideoPokerHand.STRAIGHT, evaluateVideoPoker(wheel))
        // 同花的轮子顺才是同花顺。
        assertEquals(
            VideoPokerHand.STRAIGHT_FLUSH,
            evaluateVideoPoker(wheel.map { it.copy(suit = CardSuit.HEART) }),
        )
    }

    @Test
    fun `四条葫芦三条各自独立`() {
        assertEquals(
            VideoPokerHand.FOUR_OF_A_KIND,
            evaluateVideoPoker(
                listOf(card(7), card(7, CardSuit.HEART), card(7, CardSuit.CLUB), card(7, CardSuit.DIAMOND), card(2)),
            ),
        )
        assertEquals(
            VideoPokerHand.FULL_HOUSE,
            evaluateVideoPoker(
                listOf(card(5), card(5, CardSuit.HEART), card(5, CardSuit.CLUB), card(9), card(9, CardSuit.HEART)),
            ),
        )
        assertEquals(
            VideoPokerHand.THREE_OF_A_KIND,
            evaluateVideoPoker(
                listOf(card(5), card(5, CardSuit.HEART), card(5, CardSuit.CLUB), card(9), card(2, CardSuit.HEART)),
            ),
        )
    }

    @Test
    fun `对子要 J 以上才赔`() {
        assertEquals(
            VideoPokerHand.JACKS_OR_BETTER,
            evaluateVideoPoker(
                listOf(card(11), card(11, CardSuit.HEART), card(2), card(5), card(9, CardSuit.HEART)),
            ),
        )
        assertEquals(
            VideoPokerHand.JACKS_OR_BETTER,
            evaluateVideoPoker(
                listOf(card(1), card(1, CardSuit.HEART), card(2), card(5), card(9, CardSuit.HEART)),
            ),
        )
        // 一对 10 不算，视频扑克里白拿。
        assertEquals(
            VideoPokerHand.NOTHING,
            evaluateVideoPoker(
                listOf(card(10), card(10, CardSuit.HEART), card(2), card(5), card(9, CardSuit.HEART)),
            ),
        )
    }

    @Test
    fun `两对与同花按赔率表结算`() {
        val twoPair = listOf(card(5), card(5, CardSuit.HEART), card(9), card(9, CardSuit.HEART), card(2))
        assertEquals(VideoPokerHand.TWO_PAIR, evaluateVideoPoker(twoPair))

        val round = dealVideoPoker(1_000, forcedDeck = twoPair + filler())
        val drawn = drawVideoPoker(round.copy(held = setOf(0, 1, 2, 3, 4)))
        assertEquals(2_000, drawn.payout)
        assertEquals(1_000, drawn.net)
    }

    @Test
    fun `J 以上对子只退回本钱`() {
        val jacks = listOf(card(11), card(11, CardSuit.HEART), card(3), card(7), card(9))
        val drawn = drawVideoPoker(
            dealVideoPoker(800, forcedDeck = jacks + filler()).copy(held = setOf(0, 1, 2, 3, 4)),
        )
        assertEquals(VideoPokerHand.JACKS_OR_BETTER, drawn.hand)
        assertEquals(800, drawn.payout)
        assertEquals(0, drawn.net)
    }

    @Test
    fun `没成牌时输掉本钱`() {
        val junk = listOf(card(2), card(5, CardSuit.HEART), card(8, CardSuit.CLUB), card(9), card(13, CardSuit.HEART))
        val drawn = drawVideoPoker(
            dealVideoPoker(600, forcedDeck = junk + filler()).copy(held = setOf(0, 1, 2, 3, 4)),
        )
        assertEquals(VideoPokerHand.NOTHING, drawn.hand)
        assertEquals(0, drawn.payout)
        assertEquals(-600, drawn.net)
    }

    @Test
    fun `换牌只动没标记的位次`() {
        val first = listOf(
            card(1, CardSuit.HEART),
            card(13, CardSuit.HEART),
            card(12, CardSuit.HEART),
            card(11, CardSuit.HEART),
            card(3, CardSuit.CLUB),
        )
        // 后五张里先给一张 10 号，正好补成皇家同花顺。
        val replacements = listOf(
            card(10, CardSuit.HEART),
            card(2, CardSuit.SPADE),
            card(4, CardSuit.SPADE),
            card(6, CardSuit.SPADE),
            card(8, CardSuit.SPADE),
        )
        val round = dealVideoPoker(500, forcedDeck = first + replacements)
        // 只留前四张，第五张换掉。
        val drawn = drawVideoPoker(round.copy(held = setOf(0, 1, 2, 3)))

        assertEquals(VideoPokerHand.ROYAL_FLUSH, drawn.hand)
        assertEquals(card(10, CardSuit.HEART), drawn.cards[4])
        assertEquals(first.take(4), drawn.cards.take(4))
        assertEquals(125_000, drawn.payout)
    }

    @Test
    fun `保留切换会把标记翻来翻去`() {
        val round = dealVideoPoker(100, forcedDeck = filler())
        assertEquals(emptySet<Int>(), round.held)
        val once = toggleVideoPokerHold(round, 2)
        assertEquals(setOf(2), once.held)
        assertEquals(4, once.drawCount)
        val twice = toggleVideoPokerHold(once, 2)
        assertEquals(emptySet<Int>(), twice.held)
        // 结算后再点没反应。
        assertEquals(drawnLocked().held, toggleVideoPokerHold(drawnLocked(), 0).held)
    }

    @Test
    fun `赔率表从高到低且不含没成牌`() {
        assertEquals(9, VIDEO_POKER_PAYOUTS.size)
        assertEquals(VideoPokerHand.ROYAL_FLUSH, VIDEO_POKER_PAYOUTS.first())
        assertEquals(VideoPokerHand.JACKS_OR_BETTER, VIDEO_POKER_PAYOUTS.last())
        assertTrue(VIDEO_POKER_PAYOUTS.none { it == VideoPokerHand.NOTHING })
        // 倍数必须严格递减，界面上才不用再排一次。
        VIDEO_POKER_PAYOUTS.zipWithNext { high, low ->
            assertTrue("${high.label} 的倍数应大于 ${low.label}", high.multiplier > low.multiplier)
        }
    }

    @Test
    fun `结算之后手牌不再变化`() {
        val round = dealVideoPoker(100, forcedDeck = filler())
        val settled = drawVideoPoker(round.copy(held = setOf(0, 1, 2, 3, 4)))
        val again = drawVideoPoker(settled)
        assertEquals(settled, again)
        assertNotEquals(VideoPokerStatus.HOLDING, again.status)
    }

    private fun drawnLocked(): VideoPokerRound {
        val round = dealVideoPoker(100, forcedDeck = filler())
        return drawVideoPoker(round.copy(held = setOf(0, 1, 2, 3, 4)))
    }

    /** 备用牌：花色错开、点数不连，换牌时不会意外凑出牌型。 */
    private fun filler(): List<PlayingCard> = listOf(
        card(2, CardSuit.SPADE),
        card(4, CardSuit.HEART),
        card(6, CardSuit.CLUB),
        card(8, CardSuit.DIAMOND),
        card(9, CardSuit.SPADE),
        card(2, CardSuit.HEART),
        card(4, CardSuit.CLUB),
        card(6, CardSuit.DIAMOND),
        card(8, CardSuit.SPADE),
        card(9, CardSuit.HEART),
    )
}
