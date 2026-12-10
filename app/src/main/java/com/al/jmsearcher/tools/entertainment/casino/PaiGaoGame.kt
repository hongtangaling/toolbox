package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/**
 * 简化牌九：闲庄各两张牌，先比对子，再比个位点数，同点庄赢。
 *
 * 牌组使用 15 种成对牌加丁三、丁二共 32 张；丁三 + 丁二组成「至尊宝」。
 */
@Composable
internal fun PaiGaoScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var round by remember { mutableStateOf<PaiGaoRound?>(null) }

    CasinoGameLayout(
        title = "牌九",
        subtitle = "两张牌比牌型与点数，同点庄赢",
        coins = coins,
        onBack = onBack,
    ) {
        FeltPanel {
            val current = round
            if (current == null) {
                EmptyTableHint("下注后闲庄各发两张牌，在这里比牌型")
            } else {
                PlayerSeat(
                    label = "闲家",
                    total = current.playerHand.label,
                    accent = CasinoColors.Player,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                ) {
                    current.playerTiles.forEach { tile ->
                        PaiGaoTileView(tile)
                    }
                }
                CasinoVersusDivider()
                PlayerSeat(
                    label = "庄家",
                    total = current.bankerHand.label,
                    accent = CasinoColors.Dealer,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                ) {
                    current.bankerTiles.forEach { tile ->
                        PaiGaoTileView(tile)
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

        CasinoBetSelector(coins = coins, stake = stake, onStake = { stake = it })

        Button(
            onClick = {
                if (stake in 1..coins) {
                    val result = playPaiGao(stake, Random.Default)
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
                    "押闲 $stake 金币并发牌"
                },
            )
        }

        RuleNote(
            "规则：对子大于普通点数，点数按两张牌合计的个位比较（0 点最小），" +
                "同点庄赢；丁三 + 丁二为最大的至尊宝。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

@Composable
private fun PaiGaoTileView(tile: PaiGaoTile) {
    Surface(
        modifier = Modifier.size(width = 62.dp, height = 98.dp),
        shape = RoundedCornerShape(10.dp),
        color = CasinoColors.CardFace,
        shadowElevation = 3.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            DominoHalf(value = tile.top, modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .padding(horizontal = 4.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Black.copy(alpha = 0.18f),
                ) {}
            }
            DominoHalf(value = tile.bottom, modifier = Modifier.weight(1f))
            Text(
                text = tile.name,
                modifier = Modifier.align(Alignment.CenterHorizontally),
                style = MaterialTheme.typography.labelSmall,
                color = CasinoColors.CardBlack.copy(alpha = 0.75f),
            )
        }
    }
}

@Composable
private fun DominoHalf(value: Int, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxWidth()) {
        val radius = this.size.minDimension * 0.11f
        val color = if (value == 1 || value == 4) CasinoColors.CardRed else CasinoColors.CardBlack
        fun dot(x: Float, y: Float) {
            drawCircle(
                color = color,
                radius = radius,
                center = Offset(this.size.width * x, this.size.height * y),
            )
        }
        val left = 0.24f
        val center = 0.5f
        val right = 0.76f
        val top = 0.25f
        val middle = 0.5f
        val bottom = 0.75f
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