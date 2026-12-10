package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/**
 * 欧洲轮盘：0–36 单零，支持单个数字、红黑、单双、大小。
 *
 * 单个数字命中按 35:1 赔付，其余外围绕按 1:1 赔付，开出 0 时外围全输。
 */
@Composable
internal fun RouletteScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var bet by remember { mutableStateOf(RouletteBet.RED) }
    var straightNumber by remember { mutableIntStateOf(17) }
    var round by remember { mutableStateOf<RouletteRound?>(null) }

    CasinoGameLayout(
        title = "轮盘",
        // 号码区较长，把最新结果放进固定标题栏，滚到下注按钮时也能立刻看到。
        subtitle = round?.let { "上一球 ${it.number} · ${it.colorLabel}" }
            ?: "0–36 单零轮盘，红黑、单双、大小或单号",
        coins = coins,
        onBack = onBack,
    ) {
        FeltPanel {
            PlayerSeat(
                label = "上一球",
                total = round?.let { "${it.number} · ${it.colorLabel}" },
            )
            if (round == null) {
                EmptyTableHint("选好投注项和金额，转一次轮盘")
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "${round?.number}",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            round?.number == 0 -> CasinoColors.Gold
                            round?.number?.let(::isRouletteRed) == true -> CasinoColors.Lose
                            else -> Color.White
                        },
                    )
                    Text(
                        text = round?.colorLabel.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                }
            }
        }

        round?.let { result ->
            CasinoResultBanner(
                title = when {
                    result.net > 0 -> "本局 +${result.net} 金币"
                    result.net < 0 -> "本局 ${result.net} 金币"
                    else -> "本局未中"
                },
                detail = result.resultText,
                tone = when {
                    result.net > 0 -> CasinoColors.Win
                    result.net < 0 -> CasinoColors.Lose
                    else -> CasinoColors.Push
                },
            )
        }

        Text(
            text = "单个数字（点选号码）",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        RouletteNumberTable(
            selected = if (bet == RouletteBet.STRAIGHT) straightNumber else null,
            onSelect = { number ->
                bet = RouletteBet.STRAIGHT
                straightNumber = number
            },
        )

        Text(
            text = "外围投注",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                RouletteBet.RED,
                RouletteBet.BLACK,
                RouletteBet.ODD,
                RouletteBet.EVEN,
                RouletteBet.LOW,
                RouletteBet.HIGH,
            ).forEach { option ->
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
                    val result = spinRoulette(bet, straightNumber, stake, Random.Default)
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
                    "转轮盘 · $stake 金币"
                },
            )
        }

        RuleNote(
            "规则：单个数字 35:1；红/黑、单/双、小 1–18 / 大 19–36 均为 1:1；" +
                "开出 0 时所有外围投注输。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

@Composable
private fun RouletteNumberTable(
    selected: Int?,
    onSelect: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RouletteNumberCell(
                number = 0,
                selected = selected == 0,
                onSelect = onSelect,
                modifier = Modifier.width(48.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "0 · 绿色，开出后外围投注全输",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        (1..36).chunked(6).forEach { numbers ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                numbers.forEach { number ->
                    RouletteNumberCell(
                        number = number,
                        selected = selected == number,
                        onSelect = onSelect,
                        modifier = Modifier.width(48.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RouletteNumberCell(
    number: Int,
    selected: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val background = when {
        number == 0 -> CasinoColors.Gold.copy(alpha = 0.18f)
        isRouletteRed(number) -> Color(0xFF8E2C36)
        else -> Color(0xFF1D2026)
    }
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(background)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) CasinoColors.Gold else Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(7.dp),
            )
            .clickable { onSelect(number) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$number",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = when {
                selected || number == 0 -> CasinoColors.Gold
                else -> Color.White
            },
        )
    }
}