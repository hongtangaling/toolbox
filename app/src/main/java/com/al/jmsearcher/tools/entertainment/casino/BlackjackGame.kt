package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.random.Random

internal enum class BlackjackOutcome { WIN, LOSE, PUSH, BLACKJACK }

internal enum class BlackjackStatus { PLAYER, SETTLED }

internal data class BlackjackRound(
    val playerCards: List<PlayingCard>,
    val dealerCards: List<PlayingCard>,
    val deck: List<PlayingCard>,
    val baseStake: Int,
    /** 加倍后是底注的两倍，已经包含在玩家已扣的金币里。 */
    val stake: Int,
    val status: BlackjackStatus,
    val outcome: BlackjackOutcome? = null,
    /** 含本金的返还；输时为 0。 */
    val payout: Int = 0,
    val resultText: String = "",
) {
    val playerTotal: Int get() = blackjackValue(playerCards)
    val dealerTotal: Int get() = blackjackValue(dealerCards)
    val net: Int get() = payout - stake
    val canDouble: Boolean
        get() = status == BlackjackStatus.PLAYER && playerCards.size == 2
}

private fun finishBlackjack(
    playerCards: List<PlayingCard>,
    dealerCards: List<PlayingCard>,
    deck: List<PlayingCard>,
    baseStake: Int,
    stake: Int,
): BlackjackRound {
    var dealer = dealerCards
    var remaining = deck
    while (blackjackValue(dealer) < 17) {
        if (remaining.isEmpty()) remaining = buildShoe(6)
        dealer = dealer + remaining.first()
        remaining = remaining.drop(1)
    }

    val playerTotal = blackjackValue(playerCards)
    val dealerTotal = blackjackValue(dealer)
    val outcome = when {
        playerTotal > 21 -> BlackjackOutcome.LOSE
        dealerTotal > 21 -> BlackjackOutcome.WIN
        playerTotal > dealerTotal -> BlackjackOutcome.WIN
        playerTotal < dealerTotal -> BlackjackOutcome.LOSE
        else -> BlackjackOutcome.PUSH
    }
    val payout = when (outcome) {
        BlackjackOutcome.WIN -> stake * 2
        BlackjackOutcome.PUSH -> stake
        else -> 0
    }
    val text = when (outcome) {
        BlackjackOutcome.WIN -> "闲 $playerTotal 点胜过庄 $dealerTotal 点"
        BlackjackOutcome.LOSE ->
            if (playerTotal > 21) "爆牌，闲 $playerTotal 点"
            else "闲 $playerTotal 点不敌庄 $dealerTotal 点"
        BlackjackOutcome.PUSH -> "双方都是 $playerTotal 点，退回本金"
        BlackjackOutcome.BLACKJACK -> "黑杰克，按 3:2 赔付"
    }
    return BlackjackRound(
        playerCards = playerCards,
        dealerCards = dealer,
        deck = remaining,
        baseStake = baseStake,
        stake = stake,
        status = BlackjackStatus.SETTLED,
        outcome = outcome,
        payout = payout,
        resultText = text,
    )
}

/** 发一局 21 点；双方起手黑杰克会立即结算。 */
internal fun dealBlackjack(
    stake: Int,
    random: Random = Random.Default,
    forcedDeck: List<PlayingCard>? = null,
): BlackjackRound {
    require(stake > 0) { "下注金额必须大于 0" }
    val deck = forcedDeck ?: buildShoe(6, random)
    require(deck.size >= 4) { "21 点至少需要四张牌" }
    val player = listOf(deck[0], deck[2])
    val dealer = listOf(deck[1], deck[3])
    val remaining = deck.drop(4)
    val playerBlackjack = isBlackjack(player)
    val dealerBlackjack = isBlackjack(dealer)

    if (playerBlackjack || dealerBlackjack) {
        val outcome = when {
            playerBlackjack && dealerBlackjack -> BlackjackOutcome.PUSH
            playerBlackjack -> BlackjackOutcome.BLACKJACK
            else -> BlackjackOutcome.LOSE
        }
        val payout = when (outcome) {
            BlackjackOutcome.BLACKJACK -> stake + stake * 3 / 2
            BlackjackOutcome.PUSH -> stake
            else -> 0
        }
        val text = when (outcome) {
            BlackjackOutcome.BLACKJACK -> "起手黑杰克，按 3:2 赔付"
            BlackjackOutcome.PUSH -> "双方都是黑杰克，退回本金"
            else -> "庄家起手黑杰克，本局失利"
        }
        return BlackjackRound(
            playerCards = player,
            dealerCards = dealer,
            deck = remaining,
            baseStake = stake,
            stake = stake,
            status = BlackjackStatus.SETTLED,
            outcome = outcome,
            payout = payout,
            resultText = text,
        )
    }

    return BlackjackRound(
        playerCards = player,
        dealerCards = dealer,
        deck = remaining,
        baseStake = stake,
        stake = stake,
        status = BlackjackStatus.PLAYER,
        resultText = "选择要牌、停牌或加倍",
    )
}

internal fun hitBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (round.status != BlackjackStatus.PLAYER) return round
    val deck = if (round.deck.isEmpty()) buildShoe(6, random) else round.deck
    val player = round.playerCards + deck.first()
    val remaining = deck.drop(1)
    val total = blackjackValue(player)
    return when {
        total > 21 -> round.copy(
            playerCards = player,
            deck = remaining,
            status = BlackjackStatus.SETTLED,
            outcome = BlackjackOutcome.LOSE,
            payout = 0,
            resultText = "爆牌，闲 $total 点",
        )
        total == 21 -> finishBlackjack(
            player,
            round.dealerCards,
            remaining,
            round.baseStake,
            round.stake,
        )
        else -> round.copy(playerCards = player, deck = remaining)
    }
}

internal fun standBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (round.status != BlackjackStatus.PLAYER) return round
    val deck = if (round.deck.isEmpty()) buildShoe(6, random) else round.deck
    return finishBlackjack(
        round.playerCards,
        round.dealerCards,
        deck,
        round.baseStake,
        round.stake,
    )
}

/** 加倍：只能在前两张牌时使用，额外扣一份底注后只补一张牌。 */
internal fun doubleBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (!round.canDouble) return round
    val deck = if (round.deck.isEmpty()) buildShoe(6, random) else round.deck
    val player = round.playerCards + deck.first()
    val remaining = deck.drop(1)
    val total = blackjackValue(player)
    return if (total > 21) {
        round.copy(
            playerCards = player,
            deck = remaining,
            stake = round.baseStake * 2,
            status = BlackjackStatus.SETTLED,
            outcome = BlackjackOutcome.LOSE,
            payout = 0,
            resultText = "加倍后爆牌，闲 $total 点",
        )
    } else {
        finishBlackjack(
            player,
            round.dealerCards,
            remaining,
            round.baseStake,
            round.baseStake * 2,
        )
    }
}

@Composable
internal fun BlackjackScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var round by remember { mutableStateOf<BlackjackRound?>(null) }

    CasinoGameLayout(
        title = "21 点",
        subtitle = "牌面尽量接近 21 点，但不能爆牌",
        coins = coins,
        onBack = onBack,
    ) {
        val current = round
        FeltPanel {
            if (current == null) {
                EmptyTableHint("下注后发两张牌，A 可以算 1 或 11")
            } else {
                PlayerSeat(
                    label = "庄家",
                    total = if (current.status == BlackjackStatus.PLAYER) {
                        "明牌 ${cardValueLabel(current.dealerCards.first())}"
                    } else {
                        "${current.dealerTotal} 点"
                    },
                    accent = CasinoColors.Dealer,
                )
                PlayingCardRow(
                    cards = current.dealerCards,
                    hideSecond = current.status == BlackjackStatus.PLAYER,
                )
                CasinoVersusDivider()
                PlayerSeat(
                    label = "闲家",
                    total = "${current.playerTotal} 点",
                    accent = CasinoColors.Player,
                )
                PlayingCardRow(current.playerCards)
            }
        }

        current?.takeIf { it.status == BlackjackStatus.SETTLED }?.let { settled ->
            CasinoResultBanner(
                title = when {
                    settled.net > 0 -> "本局 +${settled.net} 金币"
                    settled.net < 0 -> "本局 ${settled.net} 金币"
                    else -> "本局退回本金"
                },
                detail = settled.resultText,
                tone = when {
                    settled.net > 0 -> CasinoColors.Win
                    settled.net < 0 -> CasinoColors.Lose
                    else -> CasinoColors.Push
                },
            )
        }

        if (current == null) {
            CasinoBetSelector(coins = coins, stake = stake, onStake = { stake = it })
            Button(
                onClick = {
                    if (stake in 1..coins) {
                        val next = dealBlackjack(stake, Random.Default)
                        onCashDelta(-stake)
                        if (next.status == BlackjackStatus.SETTLED) {
                            onCashDelta(next.payout)
                        }
                        round = next
                    }
                },
                enabled = stake in 1..coins,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (stake in 1..coins) "下注 $stake 金币并发牌" else "金币不足")
            }
        } else if (current.status == BlackjackStatus.PLAYER) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val next = hitBlackjack(current, Random.Default)
                        if (next.status == BlackjackStatus.SETTLED) {
                            onCashDelta(next.payout)
                        }
                        round = next
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("要牌")
                }
                OutlinedButton(
                    onClick = {
                        val next = standBlackjack(current, Random.Default)
                        onCashDelta(next.payout)
                        round = next
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("停牌")
                }
                OutlinedButton(
                    onClick = {
                        if (coins >= current.baseStake) {
                            onCashDelta(-current.baseStake)
                            val next = doubleBlackjack(current, Random.Default)
                            onCashDelta(next.payout)
                            round = next
                        }
                    },
                    enabled = current.canDouble && coins >= current.baseStake,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("加倍")
                }
            }
            RuleNote("加倍会再扣一份底注，之后只补一张牌。")
        }

        if (current?.status == BlackjackStatus.SETTLED) {
            Button(
                onClick = { round = null },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("再来一局")
            }
        }

        RuleNote(
            "规则：A 可算 1 或 11，J/Q/K 算 10 点；闲家爆牌立即输，庄家 17 点停牌；" +
                "起手黑杰克按 3:2 赔付。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

private fun cardValueLabel(card: PlayingCard): String =
    if (card.rank == 1) "11/1" else minOf(card.rank, 10).toString()