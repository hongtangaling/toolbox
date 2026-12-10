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

/**
 * 三张牌扑克：闲家三张牌对庄家，选择弃牌或跟注。
 *
 * 庄家需要 Q 高或更好的牌型才算达标；同花顺、三条、顺子会额外获得底注奖励。
 */
@Composable
internal fun PokerScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var round by remember { mutableStateOf<ThreeCardRound?>(null) }

    CasinoGameLayout(
        title = "三张牌扑克",
        subtitle = "三张牌比大小，庄家 Q 高才达标",
        coins = coins,
        onBack = onBack,
    ) {
        val current = round
        FeltPanel {
            PlayerSeat(
                label = "庄家",
                total = current?.let {
                    if (it.status == ThreeCardStatus.SETTLED) it.dealerHand.label else "暗牌"
                },
            )
            if (current == null) {
                EmptyTableHint("先下底注，再决定弃牌或跟注")
            } else {
                PlayingCardRow(
                    cards = current.dealerCards,
                    faceDownAll = current.status == ThreeCardStatus.DECISION,
                )
            }
            PlayerSeat(
                label = "闲家",
                total = current?.playerHand?.label,
            )
            if (current == null) {
                EmptyTableHint("发牌后在这里看自己的三张牌")
            } else {
                PlayingCardRow(current.playerCards)
            }
        }

        when {
            current == null -> {
                CasinoBetSelector(coins = coins, stake = stake, onStake = { stake = it })
                Button(
                    onClick = {
                        if (stake in 1..coins) {
                            onCashDelta(-stake)
                            round = dealThreeCard(stake, Random.Default)
                        }
                    },
                    enabled = stake in 1..coins,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (stake in 1..coins) "下底注 $stake 金币并发牌" else "金币不足",
                    )
                }
            }
            current.status == ThreeCardStatus.DECISION -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { round = foldThreeCard(current) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("弃牌")
                    }
                    Button(
                        onClick = {
                            if (coins >= current.ante) {
                                onCashDelta(-current.ante)
                                val settled = playThreeCard(current)
                                onCashDelta(settled.payout)
                                round = settled
                            }
                        },
                        enabled = coins >= current.ante,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("跟注 ${current.ante}")
                    }
                }
                RuleNote("跟注需要再放一份与底注相同的金币；弃牌只损失底注。")
            }
            else -> {
                CasinoResultBanner(
                    title = when {
                        current.net > 0 -> "本局 +${current.net} 金币"
                        current.net < 0 -> "本局 ${current.net} 金币"
                        else -> "本局退回本金"
                    },
                    detail = current.resultText,
                    tone = when {
                        current.net > 0 -> CasinoColors.Win
                        current.net < 0 -> CasinoColors.Lose
                        else -> CasinoColors.Push
                    },
                )
                Button(
                    onClick = { round = null },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("再来一局")
                }
            }
        }

        RuleNote(
            "牌型从大到小：同花顺、三条、顺子、同花、对子、高牌。庄家 Q 高或更好才达标；" +
                "不达标时底注按 1:1 胜出、跟注退回；顺子及以上额外奖励底注。" +
                "纯本地随机娱乐，不涉及真实资金。",
        )
    }
}