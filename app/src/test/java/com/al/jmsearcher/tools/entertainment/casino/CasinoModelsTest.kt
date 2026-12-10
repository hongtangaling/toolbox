package com.al.jmsearcher.tools.entertainment.casino

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CasinoModelsTest {

    private fun card(rank: Int, suit: CardSuit = CardSuit.SPADE) =
        PlayingCard(rank, suit)

    @Test
    fun `21 点里 A 可以按 1 或 11 计算`() {
        assertEquals(17, blackjackValue(listOf(card(1), card(6))))
        assertEquals(12, blackjackValue(listOf(card(1), card(1))))
        assertEquals(21, blackjackValue(listOf(card(1), card(1), card(9))))
        assertEquals(12, blackjackValue(listOf(card(1), card(1), card(10))))
        assertEquals(20, blackjackValue(listOf(card(11), card(12))))
        assertEquals(30, blackjackValue(listOf(card(11), card(12), card(13))))
    }

    @Test
    fun `起手黑杰克按三赔二结算`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(
                card(1), card(9),
                card(10), card(7),
                card(2), card(3),
            ),
        )
        assertEquals(BlackjackStatus.SETTLED, round.status)
        assertEquals(BlackjackOutcome.BLACKJACK, round.outcome)
        assertEquals(250, round.payout)
        assertEquals(150, round.net)
    }

    @Test
    fun `21 点加倍后只补一张牌并正常结算`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(
                card(5), card(9),
                card(6), card(7),
                card(10), card(2), card(3),
            ),
        )
        assertEquals(BlackjackStatus.PLAYER, round.status)
        val doubled = doubleBlackjack(round)
        assertEquals(200, doubled.stake)
        assertEquals(BlackjackStatus.SETTLED, doubled.status)
        assertEquals(BlackjackOutcome.WIN, doubled.outcome)
        assertEquals(400, doubled.payout)
    }

    @Test
    fun `三张牌扑克能识别同花顺三条顺子同花对子和高牌`() {
        assertEquals(
            PokerCategory.STRAIGHT_FLUSH,
            evaluateThreeCard(
                listOf(card(12, CardSuit.SPADE), card(11, CardSuit.SPADE), card(10, CardSuit.SPADE)),
            ).category,
        )
        assertEquals(
            PokerCategory.THREE_OF_A_KIND,
            evaluateThreeCard(listOf(card(9), card(9, CardSuit.HEART), card(9, CardSuit.CLUB))).category,
        )
        assertEquals(
            PokerCategory.STRAIGHT,
            evaluateThreeCard(listOf(card(1), card(2, CardSuit.HEART), card(3, CardSuit.CLUB))).category,
        )
        assertEquals(
            PokerCategory.FLUSH,
            evaluateThreeCard(listOf(card(1), card(4), card(9),)).category,
        )
    }

    @Test
    fun `三张牌扑克跟注按庄家是否达标结算`() {
        // 闲家同花顺，庄家只是高牌，不达标。
        val round = dealThreeCard(
            ante = 100,
            forcedDeck = listOf(
                card(12, CardSuit.SPADE), card(2, CardSuit.CLUB),
                card(11, CardSuit.SPADE), card(3, CardSuit.DIAMOND),
                card(10, CardSuit.SPADE), card(5, CardSuit.HEART),
            ),
        )
        assertFalse(round.dealerQualified)
        val settled = playThreeCard(round)
        assertEquals(300, settled.payout)
        assertEquals(100, settled.net)
    }

    @Test
    fun `轮盘单号与红黑赔付正确`() {
        val red = spinRoulette(RouletteBet.RED, 17, 100, forcedNumber = 18)
        assertEquals(200, red.payout)
        val black = spinRoulette(RouletteBet.BLACK, 17, 100, forcedNumber = 0)
        assertEquals(0, black.payout)
        val straight = spinRoulette(RouletteBet.STRAIGHT, 17, 100, forcedNumber = 17)
        assertEquals(3_600, straight.payout)
    }

    @Test
    fun `骰宝大小豹子和单点赔付正确`() {
        val big = rollSicBo(SicBoBet.BIG, 1, 100, forcedDice = listOf(4, 5, 6))
        assertEquals(200, big.payout)
        val tripleBig = rollSicBo(SicBoBet.BIG, 1, 100, forcedDice = listOf(1, 1, 1))
        assertEquals(0, tripleBig.payout)
        val anyTriple = rollSicBo(SicBoBet.ANY_TRIPLE, 1, 100, forcedDice = listOf(1, 1, 1))
        assertEquals(3_100, anyTriple.payout)
        val specific = rollSicBo(SicBoBet.SPECIFIC_TRIPLE, 1, 100, forcedDice = listOf(1, 1, 1))
        assertEquals(15_100, specific.payout)
        val single = rollSicBo(SicBoBet.SINGLE, 1, 100, forcedDice = listOf(1, 1, 2))
        assertEquals(300, single.payout)
    }

    @Test
    fun `牌九对子大于点数且同点庄赢`() {
        val pair = evaluatePaiGao(listOf(PAI_GAO_PAIRS[0], PAI_GAO_PAIRS[0]))
        assertEquals(115, pair.score)
        val special = evaluatePaiGao(PAI_GAO_SPECIALS)
        assertEquals(1_000, special.score)

        val round = playPaiGao(
            stake = 100,
            forcedDeck = listOf(
                PAI_GAO_PAIRS[0], PAI_GAO_PAIRS[0],
                PAI_GAO_PAIRS[1], PAI_GAO_PAIRS[1],
            ),
        )
        assertTrue(round.playerHand.score > round.bankerHand.score)
        assertEquals(200, round.payout)
    }

    @Test
    fun `老虎机三个相同两个七和对子赔付正确`() {
        assertEquals(
            5_000,
            spinSlot(100, forcedReels = listOf(SlotSymbol.SEVEN, SlotSymbol.SEVEN, SlotSymbol.SEVEN)).payout,
        )
        assertEquals(
            500,
            spinSlot(100, forcedReels = listOf(SlotSymbol.SEVEN, SlotSymbol.SEVEN, SlotSymbol.BAR)).payout,
        )
        assertEquals(
            200,
            spinSlot(100, forcedReels = listOf(SlotSymbol.STAR, SlotSymbol.STAR, SlotSymbol.BAR)).payout,
        )
        assertEquals(
            0,
            spinSlot(100, forcedReels = listOf(SlotSymbol.STAR, SlotSymbol.BAR, SlotSymbol.BELL)).payout,
        )
    }

    @Test
    fun `百家乐庄家抽佣和和局退款正确`() {
        val banker = playBaccarat(
            bet = BaccaratBet.BANKER,
            stake = 100,
            forcedShoe = listOf(card(3), card(4), card(4), card(4)),
        )
        assertEquals(BaccaratBet.BANKER, banker.winner)
        assertEquals(195, banker.payout)

        val tie = playBaccarat(
            bet = BaccaratBet.PLAYER,
            stake = 100,
            forcedShoe = listOf(card(2), card(6), card(3), card(5)),
        )
        assertEquals(BaccaratBet.TIE, tie.winner)
        assertEquals(100, tie.payout)

        val tieBet = playBaccarat(
            bet = BaccaratBet.TIE,
            stake = 100,
            forcedShoe = listOf(card(2), card(6), card(3), card(5)),
        )
        assertEquals(900, tieBet.payout)
    }

    @Test
    fun `百家乐闲家五点补牌后庄家按第三张牌补牌`() {
        val round = playBaccarat(
            bet = BaccaratBet.PLAYER,
            stake = 100,
            forcedShoe = listOf(card(2), card(3), card(3), card(1), card(4), card(5)),
        )
        assertEquals(9, round.playerTotal)
        assertEquals(9, round.bankerTotal)
        assertEquals(BaccaratBet.TIE, round.winner)
    }
}