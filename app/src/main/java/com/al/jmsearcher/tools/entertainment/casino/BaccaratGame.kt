package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
 * 百家乐：押庄、闲或和，按标准补牌规则开牌。
 *
 * 庄赢抽 5% 佣金；和局时庄/闲注退回本金，和注按 8:1 赔付。
 */
@Composable
internal fun BaccaratScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var bet by remember { mutableStateOf(BaccaratBet.PLAYER) }
    var round by remember { mutableStateOf<BaccaratRound?>(null) }

    CasinoGameLayout(
        title = "百家乐",
        subtitle = "押庄、闲或和，两张牌比点数",
        coins = coins,
        onBack = onBack,
    ) {
        FeltPanel {
            val current = round
            if (current == null) {
                EmptyTableHint("选好投注方向和金额，开牌后在这里看庄闲牌面")
            } else {
                PlayerSeat(
                    label = "闲 · PLAYER",
                    total = "${current.playerTotal} 点",
                    accent = CasinoColors.Player,
                )
                PlayingCardRow(current.playerCards, center = true)
                CasinoVersusDivider()
                PlayerSeat(
                    label = "庄 · BANKER",
                    total = "${current.bankerTotal} 点",
                    accent = CasinoColors.Dealer,
                )
                PlayingCardRow(current.bankerCards, center = true)
            }
        }

        round?.let { result ->
            CasinoResultBanner(
                title = when {
                    result.net > 0 -> "本局 +${result.net} 金币"
                    result.net < 0 -> "本局 ${result.net} 金币"
                    else -> "本局退回本金"
                },
                detail = result.resultText,
                tone = when {
                    result.net > 0 -> CasinoColors.Win
                    result.net < 0 -> CasinoColors.Lose
                    else -> CasinoColors.Push
                },
            )
        }

        ColumnLabel("投注方向")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BaccaratBet.entries.forEach { option ->
                FilterChip(
                    selected = bet == option,
                    onClick = { bet = option },
                    label = { Text(option.label) },
                )
            }
        }

        CasinoBetSelector(coins = coins, stake = stake, onStake = { stake = it })

        Button(
            onClick = {
                if (stake in 1..coins) {
                    val result = playBaccarat(bet, stake, Random.Default)
                    onCashDelta(result.net)
                    round = result
                }
            },
            enabled = stake in 1..coins,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                if (stake !in 1..coins) {
                    "金币不足，回农场收一轮"
                } else {
                    "押 ${bet.label} $stake 金币并开牌"
                },
            )
        }

        RuleNote(
            "规则：A 算 1 点，10/J/Q/K 算 0 点，合计取个位。庄赢按 1:0.95 赔付；" +
                "和局时庄/闲注退回，和注按 8:1 赔付。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

@Composable
private fun ColumnLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}