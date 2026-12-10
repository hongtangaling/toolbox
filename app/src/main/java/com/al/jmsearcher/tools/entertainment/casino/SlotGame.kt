package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val REEL_WIDTH = 78.dp
private val REEL_CELL_HEIGHT = 38.dp

/** 三个转轮依次停下：第一轮先停，第三轮最晚。 */
private const val REEL_STAGGER_MS = 160L
private const val SPIN_BASE_MS = 1500
private const val SPIN_STEP_MS = 180

/**
 * 转轮速度曲线的关键点（时间比例 → 相对速度）。
 *
 * 前四分之一满速飞转，随后依次降到中速、慢速，最后收尾停住；
 * 后半程速度低，能清楚看到图案一格一格转过去。
 */
private val slotSpeedStops = floatArrayOf(0f, 0.25f, 0.55f, 0.80f, 1f)
private val slotSpeedRates = floatArrayOf(1.8f, 1.8f, 0.5f, 0.1f, 0f)

/** 各速度关键点对应的累计行程。 */
private val slotSpeedDistances = FloatArray(slotSpeedStops.size).also { distances ->
    for (index in 1 until slotSpeedStops.size) {
        val span = slotSpeedStops[index] - slotSpeedStops[index - 1]
        distances[index] = distances[index - 1] +
            span * (slotSpeedRates[index - 1] + slotSpeedRates[index]) / 2f
    }
}

private val slotSpinDistance = slotSpeedDistances.last()

/**
 * 把分段线性的速度曲线积分成位移曲线。
 *
 * 速度在关键点连续，转轮先是满速，再明显减速、缓慢滚动，最后逐格爬行到位，
 * 不会在某一帧突然定住。
 */
private val slotReelEasing = Easing { fraction -> slotReelProgress(fraction) }

private fun slotReelProgress(fraction: Float): Float {
    val progress = fraction.coerceIn(0f, 1f)
    for (index in 1 until slotSpeedStops.size) {
        if (progress <= slotSpeedStops[index]) {
            val start = slotSpeedStops[index - 1]
            val span = slotSpeedStops[index] - start
            val section = if (span <= 0f) 0f else (progress - start) / span
            val rateFrom = slotSpeedRates[index - 1]
            val rateTo = slotSpeedRates[index]
            val area = section * (rateFrom + (rateTo - rateFrom) * section / 2f)
            return (slotSpeedDistances[index - 1] + span * area) / slotSpinDistance
        }
    }
    return 1f
}

private fun slotSymbolColor(symbol: SlotSymbol): Color = when (symbol) {
    SlotSymbol.SEVEN -> Color(0xFFFF5C5C)
    SlotSymbol.BAR -> Color(0xFF9FB4FF)
    SlotSymbol.BELL -> Color(0xFFFFC94D)
    SlotSymbol.CHERRY -> Color(0xFFF26B8A)
    SlotSymbol.LEMON -> Color(0xFF8BD450)
    SlotSymbol.STAR -> Color(0xFFE9C46A)
}

/** 上电时停在中奖线里的三个图案。 */
private fun initialStrips(): List<List<SlotSymbol>> {
    val faces = listOf(SlotSymbol.STAR, SlotSymbol.CHERRY, SlotSymbol.BELL)
    return faces.map { face ->
        List(6) { index -> if (index == 1) face else SlotSymbol.entries.random() }
    }
}

/** 中奖的一对或三个转轮下标，用来点亮对应转轮。 */
private fun winningIndices(result: SlotResult): Set<Int> = when {
    result.payout <= 0 -> emptySet()
    result.isTriple -> setOf(0, 1, 2)
    result.reels.count { it == SlotSymbol.SEVEN } == 2 ->
        result.reels.indices.filter { result.reels[it] == SlotSymbol.SEVEN }.toSet()
    else -> {
        val pairSymbol = result.reels.firstOrNull { symbol ->
            result.reels.count { it == symbol } >= 2
        }
        if (pairSymbol == null) {
            emptySet()
        } else {
            result.reels.indices.filter { result.reels[it] == pairSymbol }.toSet()
        }
    }
}

/**
 * 老虎机：三个转轮凑图案。
 *
 * 三个相同按图案倍数赔付；两个 7 为 5 倍，任意一对返还 2 倍。
 * 转轮按真实机器的节奏逐列停下，中奖的一列会高亮。
 */
@Composable
internal fun SlotScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var strips by remember { mutableStateOf(initialStrips()) }
    val positions = remember { List(3) { Animatable(1f) } }
    var spinning by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<SlotResult?>(null) }
    var winIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val lever = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    fun spin() {
        if (spinning || stake !in 1..coins) return
        val outcome = spinSlot(stake, Random.Default)
        // 与其它玩法一致：点击瞬间结算，转轮动画只负责展示。
        onCashDelta(outcome.net)

        val nextStrips = List(3) { index ->
            val current = strips[index]
            val currentIndex = positions[index].value.toInt().coerceIn(0, current.lastIndex)
            val startSymbol = current[currentIndex]
            val length = 64 + index * 8
            val target = length - 4
            MutableList(length) { SlotSymbol.entries.random() }.apply {
                // 起手图案和中奖图案固定，转动看起来是连续接上的。
                this[0] = startSymbol
                this[target] = outcome.reels[index]
            }
        }
        strips = nextStrips
        lastResult = null
        winIndices = emptySet()
        spinning = true
        scope.launch {
            positions.forEach { it.snapTo(0f) }
            launch { lever.animateTo(42f, tween(150)) }
            launch {
                delay(180)
                lever.animateTo(0f, tween(340, easing = FastOutSlowInEasing))
            }
            val spins = positions.mapIndexed { index, position ->
                launch {
                    delay(index * REEL_STAGGER_MS)
                    position.animateTo(
                        targetValue = (nextStrips[index].lastIndex - 3).toFloat(),
                        animationSpec = tween(
                            durationMillis = SPIN_BASE_MS + index * SPIN_STEP_MS,
                            easing = slotReelEasing,
                        ),
                    )
                }
            }
            spins.forEach { it.join() }
            delay(180)
            winIndices = winningIndices(outcome)
            lastResult = outcome
            spinning = false
        }
    }

    val last = lastResult
    CasinoGameLayout(
        title = "老虎机",
        subtitle = when {
            spinning -> "转轮转动中，请稍候…"
            last != null -> "上一局：${last.resultText}"
            else -> "三个转轮，凑齐相同图案中奖"
        },
        coins = coins,
        // 机器固定在顶部，转轮滚动和停下的过程始终可见。
        pinnedContent = {
            SlotMachine(
                strips = strips,
                positions = positions.map { it.value },
                spinning = spinning,
                winIndices = winIndices,
                leverAngle = lever.value,
            )
        },
        bottomContent = {
            Button(
                onClick = ::spin,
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
        },
    ) {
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

        CasinoBetSelector(
            coins = coins,
            stake = stake,
            onStake = { stake = it },
            enabled = !spinning,
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "赔付表",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "PAYTABLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    letterSpacing = 1.sp,
                )
            }
            Text(
                text = SlotSymbol.entries.joinToString(" · ") {
                    "${it.label} ×${it.tripleMultiplier}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "两个 7 ×5 · 任意一对 ×2；三个相同按图案倍数赔付。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        RuleNote("纯本地随机娱乐，不涉及真实资金。概率游戏请量力而行，别把种地的本钱也押上。")
    }
}

/** 老虎机机身：跑马灯、三个转轮和右侧拉杆。 */
@Composable
private fun SlotMachine(
    strips: List<List<SlotSymbol>>,
    positions: List<Float>,
    spinning: Boolean,
    winIndices: Set<Int>,
    leverAngle: Float,
) {
    FeltPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "LUCKY REELS · 老虎机",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = CasinoColors.Gold.copy(alpha = 0.72f),
                letterSpacing = 1.6.sp,
            )
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(5) { index ->
                    // 转动时灯光交错闪烁，停下后保持常亮。
                    val lit = if (spinning) {
                        if (index % 2 == 0) 0.95f else 0.3f
                    } else {
                        0.5f
                    }
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(CasinoColors.Gold.copy(alpha = lit), CircleShape),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                strips.forEachIndexed { index, strip ->
                    SlotReel(
                        strip = strip,
                        position = positions[index],
                        win = index in winIndices,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            SlotLever(angle = leverAngle)
        }

        Text(
            text = "◀ PAYLINE ▶",
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.labelSmall,
            color = CasinoColors.Gold.copy(alpha = 0.45f),
            letterSpacing = 1.4.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** 单个转轮：窗口里露出三个图案，中间一排是赔付线。 */
@Composable
private fun SlotReel(
    strip: List<SlotSymbol>,
    position: Float,
    win: Boolean,
) {
    val base = floor(position).toInt()
    Box(
        modifier = Modifier
            .size(width = REEL_WIDTH, height = REEL_CELL_HEIGHT * 3)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .border(
                width = if (win) 2.dp else 1.dp,
                color = if (win) {
                    CasinoColors.Gold
                } else {
                    CasinoColors.Gold.copy(alpha = 0.22f)
                },
                shape = RoundedCornerShape(10.dp),
            ),
    ) {
        // 多画一格，转动时窗口上下不会露出空白。
        for (cell in base - 1..base + 3) {
            if (cell !in strip.indices) continue
            val y = (cell - position + 1) * REEL_CELL_HEIGHT.value
            Box(
                modifier = Modifier
                    .offset(y = y.dp)
                    .fillMaxWidth()
                    .height(REEL_CELL_HEIGHT)
                    .background(
                        if (cell % 2 == 0) {
                            Color.White.copy(alpha = 0.025f)
                        } else {
                            Color.Transparent
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = strip[cell].label,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = slotSymbolColor(strip[cell]),
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(1.dp)
                .background(
                    CasinoColors.Gold.copy(alpha = if (win) 0.8f else 0.25f),
                ),
        )
    }
}

/** 右侧拉杆：按下时向右拉，随后回弹。 */
@Composable
private fun SlotLever(angle: Float) {
    Canvas(
        modifier = Modifier
            .width(30.dp)
            .height(REEL_CELL_HEIGHT * 3),
    ) {
        val pivot = Offset(size.width * 0.5f, size.height - 4.dp.toPx())
        drawRoundRect(
            color = Color(0xFF20201F),
            topLeft = Offset(0f, size.height - 14.dp.toPx()),
            size = Size(size.width, 14.dp.toPx()),
            cornerRadius = CornerRadius(6.dp.toPx()),
        )
        rotate(degrees = angle, pivot = pivot) {
            drawLine(
                color = Color(0xFF9A7A2A),
                start = pivot,
                end = Offset(pivot.x, 16.dp.toPx()),
                strokeWidth = 5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = Color(0xFFD9B24A),
                radius = 9.dp.toPx(),
                center = Offset(pivot.x, 16.dp.toPx()),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.4f),
                radius = 3.5.dp.toPx(),
                center = Offset(pivot.x - 2.dp.toPx(), 13.dp.toPx()),
            )
        }
    }
}