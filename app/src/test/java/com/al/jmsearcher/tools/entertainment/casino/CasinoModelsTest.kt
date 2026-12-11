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
        assertEquals(BlackjackOutcome.BLACKJACK, round.hands.single().outcome)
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
        assertEquals(BlackjackOutcome.WIN, doubled.hands.single().outcome)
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

    @Test
    fun `老虎机三个散牌触发免费旋转并返还两倍`() {
        val result = spinSlot(
            100,
            forcedReels = listOf(SlotSymbol.SCATTER, SlotSymbol.SCATTER, SlotSymbol.SCATTER),
        )
        assertEquals(SLOT_FREE_SPINS, result.freeSpins)
        assertEquals(3, result.scatterCount)
        assertEquals(200, result.payout)

        val two = spinSlot(
            100,
            forcedReels = listOf(SlotSymbol.SCATTER, SlotSymbol.SCATTER, SlotSymbol.BAR),
        )
        assertEquals(0, two.freeSpins)
        // 两个散牌只返还本金，不额外赔付。
        assertEquals(100, two.payout)
        assertEquals(0, two.net)
    }

    @Test
    fun `老虎机散牌不参与成对结算`() {
        assertEquals(
            0,
            spinSlot(100, forcedReels = listOf(SlotSymbol.SCATTER, SlotSymbol.STAR, SlotSymbol.BAR)).payout,
        )
        // 一个散牌剩下两个 7 仍然算命中 5 倍。
        assertEquals(
            500,
            spinSlot(100, forcedReels = listOf(SlotSymbol.SCATTER, SlotSymbol.SEVEN, SlotSymbol.SEVEN)).payout,
        )
    }

    @Test
    fun `免费旋转回合逐次递减并在再触发时追加`() {
        var bonus = SlotBonus(totalSpins = SLOT_FREE_SPINS, remainingSpins = SLOT_FREE_SPINS)
        bonus = bonus.advance(gain = 1_000, retriggered = false)
        assertEquals(SLOT_FREE_SPINS - 1, bonus.remainingSpins)
        assertEquals(SLOT_FREE_SPINS, bonus.totalSpins)
        assertEquals(1_000, bonus.earned)
        assertEquals(0, bonus.retriggers)

        bonus = bonus.advance(gain = 0, retriggered = true)
        // 用掉这一次再追加 5 次：8 - 2 + 5 = 11 次剩余。
        assertEquals(SLOT_FREE_SPINS - 2 + SLOT_RETRIGGER_SPINS, bonus.remainingSpins)
        assertEquals(SLOT_FREE_SPINS + SLOT_RETRIGGER_SPINS, bonus.totalSpins)
        assertEquals(1, bonus.retriggers)
        assertEquals(1_000, bonus.earned)
    }

    @Test
    fun `免费旋转用完后不再处于进行中`() {
        var bonus = SlotBonus(totalSpins = 2, remainingSpins = 2)
        assertTrue(bonus.active)
        bonus = bonus.advance(0, retriggered = false)
        assertTrue(bonus.active)
        bonus = bonus.advance(0, retriggered = false)
        assertFalse(bonus.active)
        assertEquals(0, bonus.remainingSpins)
    }

    @Test
    fun `轮盘多注按每一注分别结算`() {
        val round = spinRoulette(
            entries = listOf(
                RouletteEntry(RouletteBet.STRAIGHT, 17, 100),
                RouletteEntry(RouletteBet.COLUMN_MIDDLE, 0, 100),
                RouletteEntry(RouletteBet.RED, 0, 100),
            ),
            forcedNumber = 17,
        )
        assertEquals(300, round.totalStake)
        // 单号 36 倍 + 中列 3 倍；17 是黑色，押红的那注不中。
        assertEquals(3_600 + 300, round.payout)
        assertEquals(2, round.winningEntries.size)
        assertEquals(3_600, round.net)
    }

    @Test
    fun `轮盘列注与打注按三排十二列划分`() {
        fun payoutOf(bet: RouletteBet, number: Int): Int =
            spinRoulette(bet, 0, 100, forcedNumber = number).payout

        // 上排 3、6…36，中排 2、5…35，下排 1、4…34。
        assertTrue(payoutOf(RouletteBet.COLUMN_TOP, 36) > 0)
        assertTrue(payoutOf(RouletteBet.COLUMN_MIDDLE, 35) > 0)
        assertTrue(payoutOf(RouletteBet.COLUMN_BOTTOM, 34) > 0)
        assertEquals(0, payoutOf(RouletteBet.COLUMN_TOP, 35))
        assertEquals(0, payoutOf(RouletteBet.COLUMN_BOTTOM, 33))
        assertEquals(0, payoutOf(RouletteBet.COLUMN_TOP, 0))
        assertEquals(300, payoutOf(RouletteBet.COLUMN_TOP, 3))

        assertTrue(payoutOf(RouletteBet.DOZEN_1, 12) > 0)
        assertTrue(payoutOf(RouletteBet.DOZEN_2, 13) > 0)
        assertTrue(payoutOf(RouletteBet.DOZEN_3, 36) > 0)
        assertEquals(0, payoutOf(RouletteBet.DOZEN_1, 13))
        assertEquals(0, payoutOf(RouletteBet.DOZEN_3, 0))
    }

    @Test
    fun `同一位置的重复下注会合并金额`() {
        var entries = addRouletteEntry(emptyList(), RouletteBet.RED, 0, 100)
        entries = addRouletteEntry(entries, RouletteBet.RED, 0, 50)
        assertEquals(1, entries.size)
        assertEquals(150, entries.single().stake)

        entries = addRouletteEntry(entries, RouletteBet.STRAIGHT, 17, 200)
        assertEquals(2, entries.size)
        assertEquals(350, rouletteTotalStake(entries))
        // 金额为 0 的下注不入账。
        assertEquals(2, addRouletteEntry(entries, RouletteBet.BLACK, 0, 0).size)
    }

    @Test
    fun `庄家明牌 A 时先进入保险阶段`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(5), card(1), card(6), card(9), card(10), card(2)),
        )
        assertEquals(BlackjackStatus.INSURANCE, round.status)
        assertTrue(round.canInsure)
        assertEquals(11, round.hands.single().total)
        // 保险押底注的一半。
        assertEquals(100, round.baseStake)
    }

    @Test
    fun `买到保险且庄家是黑杰克时恰好保本`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(5), card(1), card(6), card(13), card(10), card(2)),
        )
        assertEquals(BlackjackStatus.INSURANCE, round.status)

        val insured = takeInsurance(round, accept = true)
        assertEquals(BlackjackStatus.SETTLED, insured.status)
        assertEquals(50, insured.insuranceStake)
        assertEquals(150, insured.insurancePayout)
        // 押 100 的手输掉，保险 50 赢 100，刚好相抵。
        assertEquals(0, insured.net)

        val notInsured = takeInsurance(round, accept = false)
        assertEquals(-100, notInsured.net)
    }

    @Test
    fun `买了保险但庄家不是黑杰克时保险输掉`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(5), card(1), card(6), card(9), card(10), card(2)),
        )
        val next = takeInsurance(round, accept = true)
        assertEquals(BlackjackStatus.PLAYER, next.status)
        assertEquals(50, next.insuranceStake)
        assertEquals(0, next.insurancePayout)
        // 保险先输掉，这一手还没有结算。
        assertEquals(-150, next.net)
    }

    @Test
    fun `庄家十点明牌配 A 暗牌时直接结算`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(5), card(10), card(6), card(1), card(10), card(2)),
        )
        assertEquals(BlackjackStatus.SETTLED, round.status)
        assertEquals(BlackjackOutcome.LOSE, round.hands.single().outcome)
        assertEquals(-100, round.net)
    }

    @Test
    fun `两张同点数才能分牌`() {
        val same = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(8), card(9), card(8), card(7), card(3), card(5)),
        )
        assertTrue(same.canSplit)

        val different = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(8), card(9), card(6), card(7), card(3), card(5)),
        )
        // 8 和 6 的总和是偶数，但点数不同，不能分牌。
        assertFalse(different.canSplit)

        // 10、J、Q、K 都按 10 点算，可以互分。
        val tens = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(10), card(9), card(12), card(7), card(3), card(5)),
        )
        assertTrue(tens.canSplit)
    }

    @Test
    fun `分牌后各补一张并逐手行动`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(8), card(9), card(8), card(7), card(3), card(5)),
        )
        val split = splitBlackjack(round)
        assertEquals(2, split.hands.size)
        assertEquals(200, split.stake)
        assertEquals(0, split.activeHand)
        assertEquals(listOf(11, 13), split.hands.map { it.total })
        assertTrue(split.hands.all { it.fromSplit })

        val afterStand = standBlackjack(split)
        assertEquals(BlackjackStatus.PLAYER, afterStand.status)
        assertEquals(1, afterStand.activeHand)
    }

    @Test
    fun `A 分牌只补一张且二十一点按一赔一`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(card(1), card(9), card(1), card(7), card(10), card(8), card(4)),
        )
        val split = splitBlackjack(round)
        assertEquals(2, split.hands.size)
        assertTrue(split.hands.all { it.splitAces })
        assertEquals(21, split.hands[0].total)
        assertEquals(19, split.hands[1].total)
        // 两手都直接停牌，庄家补到 17 点后结算。
        assertEquals(BlackjackStatus.SETTLED, split.status)
        assertEquals(BlackjackOutcome.WIN, split.hands[0].outcome)
        // 分牌得来的 21 点不是黑杰克：押 100 只赔 200，而不是 250。
        assertEquals(200, split.hands[0].payout)
        assertEquals(BlackjackOutcome.LOSE, split.hands[1].outcome)
        assertEquals(0, split.net)
    }

    @Test
    fun `最多只能拆成三手`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(
                card(8), card(9),
                card(8), card(7),
                card(8), card(8),
                card(5), card(6),
            ),
        )
        val two = splitBlackjack(round)
        assertEquals(2, two.hands.size)
        assertEquals(16, two.hands[0].total)
        assertTrue(two.canSplit)

        val three = splitBlackjack(two)
        assertEquals(3, three.hands.size)
        assertFalse(three.canSplit)
    }

    @Test
    fun `分牌后允许加倍并切到下一手`() {
        val round = dealBlackjack(
            stake = 100,
            forcedDeck = listOf(
                card(8), card(9),
                card(8), card(7),
                card(3), card(5),
                card(2), card(4),
            ),
        )
        val split = splitBlackjack(round)
        assertTrue(split.canDouble)

        val doubled = doubleBlackjack(split)
        // 左手加倍后押 200，右手仍是底注 100。
        assertEquals(300, doubled.stake)
        assertEquals(1, doubled.activeHand)
        assertTrue(doubled.hands[0].doubled)
    }

    @Test
    fun `轮盘档位只留剩余金额押得下的`() {
        // 余额 19900 的档位是 5000/10000/20000，20000 一注就押不下。
        assertEquals(listOf(5_000, 10_000), rouletteStakePresets(19_900, 19_900))
        // 押掉 15000 后剩 4900：档位降到 4900，还能继续下注。
        assertEquals(listOf(4_900), rouletteStakePresets(19_900, 4_900))
        // 押满了就没有档位可选。
        assertTrue(rouletteStakePresets(19_900, 0).isEmpty())
    }

    @Test
    fun `轮盘档位在低余额时用余额本身兜底`() {
        // 余额 3000 连最小档 5000 都不够，档位直接给 3000，而不是留一堆点不亮的。
        assertEquals(listOf(3_000), rouletteStakePresets(3_000, 3_000))
        assertEquals(listOf(800), rouletteStakePresets(3_000, 800))
    }

    @Test
    fun `轮盘档位随余额层级变化`() {
        // 余额 50 万时档位是 10000/50000/100000，只剩 80000 就压掉 100000。
        assertEquals(listOf(10_000, 50_000), rouletteStakePresets(500_000, 80_000))
    }

    @Test
    fun `轮盘当前注额不在档位里时补回去`() {
        // 赢了钱升到 10K/50K/100K 一档，但手上还押着 4900：得让它有个亮着的 chip。
        assertEquals(
            listOf(4_900, 10_000, 50_000, 100_000),
            rouletteStakePresets(549_800, 529_900, 4_900),
        )
        // 已经在档位里就不要重复插入。
        assertEquals(
            listOf(10_000, 50_000, 100_000),
            rouletteStakePresets(549_800, 529_900, 50_000),
        )
        // 押不下的当前注额不补——补了就是个点不亮的 chip。
        assertTrue(rouletteStakePresets(19_900, 4_900, 10_000) == listOf(4_900))
    }
}