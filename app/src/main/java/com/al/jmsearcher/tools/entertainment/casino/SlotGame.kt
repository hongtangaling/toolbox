package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

private fun slotSymbolColor(symbol: SlotSymbol): Color = when (symbol) {
    SlotSymbol.SEVEN -> Color(0xFFFF5C5C)
    SlotSymbol.BAR -> Color(0xFF9FB4FF)
    SlotSymbol.BELL -> Color(0xFFFFC94D)
    SlotSymbol.CHERRY -> Color(0xFFF26B8A)
    SlotSymbol.LEMON -> Color(0xFF8BD450)
    SlotSymbol.STAR -> Color(0xFFE9C46A)
}

/**
 * 老虎机：三个转轮凑图案。
 *
 * 三个相同按图案倍数赔付；两个 7 为 5 倍，任意一对返还 2 倍。
 */
@Composable
internal fun SlotScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var reels by remember {
        mutableStateOf(listOf(SlotSymbol.STAR, SlotSymbol.CHERRY, SlotSymbol.BELL))
    }
    var spinning by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<SlotResult?>(null) }
    val scope = rememberCoroutineScope()

    CasinoGameLayout(
        title = "老虎机",
        subtitle = "三个转轮，凑齐相同图案中奖",
        coins = coins,
        onBack = onBack,
    ) {
        FeltPanel {
            Text(
                text = "LUCKY REELS",
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = CasinoColors.Gold.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                letterSpacing = 2.sp,
            )
            val tripleHit = !spinning && reels.distinct().size == 1
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                reels.forEach { symbol ->
                    SlotReel(symbol = symbol, spinning = spinning, highlighted = tripleHit)
                }
            }
        }

        if (!spinning) {
            lastResult?.let { result ->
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
        }

        CasinoBetSelector(coins = coins, stake = stake, onStake = { stake = it })

        Button(
            onClick = {
                if (stake in 1..coins && !spinning) {
                    val outcome = spinSlot(stake, Random.Default)
                    onCashDelta(outcome.net)
                    lastResult = null
                    spinning = true
                    scope.launch {
                        repeat(10) { step ->
                            reels = List(3) { SlotSymbol.entries.random() }
                            delay(70L + step * 12L)
                        }
                        reels = outcome.reels
                        lastResult = outcome
                        spinning = false
                    }
                }
            },
            enabled = stake in 1..coins && !spinning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when {
                    spinning -> "转轮转动中…"
                    stake !in 1..coins -> "金币不足，回农场收一轮"
                    else -> "拉杆 · $stake 金币"
                },
            )
        }

        RuleNote(
            "赔付：三个 7 50 倍、BAR 25 倍、铃 15 倍、樱 10 倍、柠 8 倍、★ 6 倍；" +
                "两个 7 为 5 倍，任意一对返还 2 倍。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

@Composable
private fun SlotReel(
    symbol: SlotSymbol,
    spinning: Boolean,
    highlighted: Boolean = false,
) {
    Surface(
        modifier = Modifier.size(width = 92.dp, height = 116.dp),
        shape = RoundedCornerShape(16.dp),
        color = CasinoColors.CardFace,
        border = BorderStroke(
            width = if (highlighted) 3.dp else 1.dp,
            color = if (highlighted) {
                CasinoColors.Gold
            } else {
                CasinoColors.Gold.copy(alpha = 0.22f)
            },
        ),
        shadowElevation = if (highlighted) 10.dp else 4.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol.label,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = if (spinning) {
                    slotSymbolColor(symbol).copy(alpha = 0.55f)
                } else {
                    slotSymbolColor(symbol)
                },
            )
        }
    }
}