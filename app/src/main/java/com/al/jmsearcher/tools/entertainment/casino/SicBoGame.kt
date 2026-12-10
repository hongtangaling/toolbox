package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/**
 * 骰宝：三颗骰子，押大、小、豹子或单点。
 *
 * 大/小遇豹子通吃；任意豹子 30:1，指定豹子 150:1，单点按出现次数赔付。
 */
@Composable
internal fun SicBoScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var bet by remember { mutableStateOf(SicBoBet.BIG) }
    var number by remember { mutableIntStateOf(1) }
    var round by remember { mutableStateOf<SicBoRound?>(null) }

    CasinoGameLayout(
        title = "骰宝",
        subtitle = "三颗骰子猜大小、豹子或单点",
        coins = coins,
        onBack = onBack,
    ) {
        FeltPanel {
            PlayerSeat(
                label = "骰子",
                total = round?.let { "合计 ${it.total} 点" },
            )
            if (round == null) {
                EmptyTableHint("下注后掷三颗骰子")
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                ) {
                    round?.dice.orEmpty().forEach { value ->
                        DiceFace(value = value)
                    }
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
            text = "投注项目",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SicBoBet.entries.forEach { option ->
                FilterChip(
                    selected = bet == option,
                    onClick = { bet = option },
                    label = { Text(option.label) },
                )
            }
        }

        if (bet == SicBoBet.SPECIFIC_TRIPLE || bet == SicBoBet.SINGLE) {
            Text(
                text = if (bet == SicBoBet.SPECIFIC_TRIPLE) "选择豹子点数" else "选择单点数字",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (value in 1..6) {
                    FilterChip(
                        selected = number == value,
                        onClick = { number = value },
                        label = { Text("$value") },
                    )
                }
            }
        }

        CasinoBetSelector(coins = coins, stake = stake, onStake = { stake = it })

        Button(
            onClick = {
                if (stake in 1..coins) {
                    val result = rollSicBo(bet, number, stake, Random.Default)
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
                    "掷骰子 · $stake 金币"
                },
            )
        }

        RuleNote(
            "规则：大 11–17、小 4–10，开出豹子时大小通吃；任意豹子 30:1，" +
                "指定豹子 150:1；单点按出现 1/2/3 次分别赔 1:1、2:1、3:1。" +
                "纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

/** 用圆点绘制一颗骰子，避免依赖字体里的骰子字符。 */
@Composable
internal fun DiceFace(
    value: Int,
    size: Dp = 58.dp,
) {
    Surface(
        modifier = Modifier.size(size),
        shape = RoundedCornerShape(12.dp),
        color = CasinoColors.CardFace,
        shadowElevation = 3.dp,
    ) {
        Box(modifier = Modifier.padding(7.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = this.size.minDimension * 0.075f
                fun dot(x: Float, y: Float) {
                    drawCircle(
                        color = CasinoColors.CardBlack,
                        radius = radius,
                        center = Offset(this.size.width * x, this.size.height * y),
                    )
                }
                val left = 0.22f
                val center = 0.5f
                val right = 0.78f
                val top = 0.22f
                val middle = 0.5f
                val bottom = 0.78f
                when (value) {
                    1 -> dot(center, middle)
                    2 -> {
                        dot(left, top)
                        dot(right, bottom)
                    }
                    3 -> {
                        dot(left, top)
                        dot(center, middle)
                        dot(right, bottom)
                    }
                    4 -> {
                        dot(left, top)
                        dot(right, top)
                        dot(left, bottom)
                        dot(right, bottom)
                    }
                    5 -> {
                        dot(left, top)
                        dot(right, top)
                        dot(center, middle)
                        dot(left, bottom)
                        dot(right, bottom)
                    }
                    6 -> {
                        dot(left, top)
                        dot(right, top)
                        dot(left, middle)
                        dot(right, middle)
                        dot(left, bottom)
                        dot(right, bottom)
                    }
                    else -> Unit
                }
            }
        }
    }
}