package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** 欧洲单零轮盘的真实号码环顺序，0 位于正上方，其余按顺时针排列。 */
private val ROULETTE_WHEEL_ORDER = listOf(
    0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8,
    23, 10, 5, 24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26,
)

private const val ROULETTE_SECTOR = 360f / 37f
private const val ROULETTE_SPIN_MS = 3200

/** 先快后慢的转动曲线，模拟真实轮盘被拨动后的减速。 */
private val RouletteSpinEasing = CubicBezierEasing(0.16f, 0.68f, 0.12f, 1f)

/** 注单上的一行：单号只写号码，其余写投注位名称。 */
private fun RouletteEntry.betLabel(): String =
    if (bet == RouletteBet.STRAIGHT) "$straightNumber" else bet.label

/**
 * 轮盘的注额档位：只留剩余可押金额装得下的。
 *
 * 轮盘能连押多注，档位必须跟着「剩余可押」收窄。否则押到剩 4900 时，
 * 最小档 5000 押不进格子，整张桌子全灰，只剩清空重来一条路。
 * 一档都装不下时，把剩余金额本身当唯一档位，让这一注还能押出去。
 *
 * [current] 是当前注额：赢钱升档后它可能不在任何档位里，此时把它插回去，
 * 否则一排 chip 一个都不亮，看不出自己押的是多少。
 */
internal fun rouletteStakePresets(coins: Int, remaining: Int, current: Int = 0): List<Int> {
    val affordable = casinoStakePresets(coins).filter { it <= remaining }
    val base = if (affordable.isEmpty() && remaining > 0) listOf(remaining) else affordable
    return if (current in 1..remaining && current !in base) {
        (listOf(current) + base).sorted()
    } else {
        base
    }
}

/**
 * 欧洲轮盘：0–36 单零，按真实桌面布局下注，可以同时押多个位置。
 *
 * 单号 35:1，红黑/单双/大小 1:1，列注与打注 2:1，开出 0 时外围全输。
 * 每次点按在格子上压一枚当前注额的筹码，同一格连点叠加金额；
 * 下注后轮盘与小球按相反方向旋转并减速，最终停在开奖号码格上。
 */
@Composable
internal fun RouletteScreen(
    coins: Int,
    /** 历史开奖号码，按时间从旧到新，用来画珠盘路。 */
    history: List<Int>,
    /** 传入本局净额与开奖号码，号码用来记进珠盘路。 */
    onCashDelta: (Int, Int) -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var bets by remember { mutableStateOf<List<RouletteEntry>>(emptyList()) }
    var round by remember { mutableStateOf<RouletteRound?>(null) }
    var spinning by remember { mutableStateOf(false) }
    // 轮盘、小球世界角度与小球落袋进度；放在 Animatable 里由绘制阶段读取，避免每帧重组。
    val wheelAngle = remember { Animatable(0f) }
    val ballAngle = remember { Animatable(-90f) }
    val ballDrop = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val totalStake = rouletteTotalStake(bets)
    // 还能押多少：多注玩法里注额档位要按「剩余可押」算，不然押到剩下 4900 时
    // 最小档 5000 押不进去，整张桌子全灰，只能清空重来。
    val remaining = (coins - totalStake).coerceAtLeast(0)
    val canAddBet = !spinning && stake in 1..remaining

    // 档位只留押得下的；一档都留不下时，用剩余金额当唯一的档。
    // 当前注额也必须出现在档位里，否则赢了钱升档后四个 chip 一个都不亮，
    // 看不出自己现在押的是多少。
    val presets = remember(coins, remaining, stake) {
        rouletteStakePresets(coins, remaining, stake)
    }

    fun place(bet: RouletteBet, number: Int) {
        if (!canAddBet) return
        // 一碰桌面就是新一局：上一球的高亮和横幅留在桌上会让人以为新注也押中了。
        round = null
        bets = addRouletteEntry(bets, bet, number, stake)
    }

    fun spin() {
        if (spinning || bets.isEmpty() || totalStake > coins) return
        val random = Random.Default
        val result = spinRoulette(bets, random)
        // 立即结算金币，动画只是展示；中途离开也不会少算。
        onCashDelta(result.net, result.number)
        round = null
        spinning = true

        // 先决定轮盘的最终角度，再让小球反向追上开奖格。
        val targetWheel = wheelAngle.value + 1080f + random.nextFloat() * 300f
        val pocketAngle = -90f +
            ROULETTE_WHEEL_ORDER.indexOf(result.number) * ROULETTE_SECTOR +
            targetWheel
        var ballTravel = ballAngle.value - pocketAngle
        ballTravel = ((ballTravel % 360f) + 360f) % 360f + 1080f
        val targetBall = ballAngle.value - ballTravel

        scope.launch {
            try {
                coroutineScope {
                    launch {
                        wheelAngle.animateTo(
                            targetValue = targetWheel,
                            animationSpec = tween(ROULETTE_SPIN_MS, easing = RouletteSpinEasing),
                        )
                    }
                    launch {
                        ballAngle.animateTo(
                            targetValue = targetBall,
                            animationSpec = tween(ROULETTE_SPIN_MS, easing = RouletteSpinEasing),
                        )
                    }
                    launch {
                        // 小球先回到外圈轨道，最后 640ms 再落进号码格。
                        ballDrop.animateTo(0f, tween(220))
                        delay(ROULETTE_SPIN_MS - 220L - 640L)
                        ballDrop.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(640, easing = FastOutSlowInEasing),
                        )
                    }
                }
            } finally {
                // 无论动画是否被打断都不能把页面锁死在「转动中」。
                round = result
                spinning = false
            }
        }
    }

    CasinoGameLayout(
        title = "轮盘",
        // 号码区较长，把最新结果放进固定标题栏，滚到下注按钮时也能立刻看到。
        subtitle = when {
            spinning -> "小球转动中…"
            round != null -> "上一球 ${round?.number} · ${round?.colorLabel}"
            else -> "0–36 单零轮盘，可同时押多个位置"
        },
        coins = coins,
        // 盘面固定在上方，滚动下注区时也能完整看到小球转动和落点。
        // 只保留盘面本身，把纵向空间尽量留给下面的投注表。
        pinnedContent = {
            FeltPanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        RouletteWheel(
                            wheelAngle = wheelAngle,
                            ballAngle = ballAngle,
                            ballDrop = ballDrop,
                            resultNumber = if (spinning) null else round?.number,
                            modifier = Modifier.size(136.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    // 珠盘路摆在盘面右侧：它有高度但没有额外占位，投注表才不用每局滚一遍。
                    BeadRoad(
                        numbers = history,
                        columns = 4,
                        compact = true,
                        modifier = Modifier.width(116.dp),
                    )
                }
            }
        },
        bottomContent = {
            // 押不进这一注的原因放在按钮上方：它只影响底部，不会把投注表顶得上下跳。
            if (!spinning && bets.isNotEmpty() && stake > remaining) {
                Text(
                    text = if (remaining <= 0) {
                        "本局已押满 $totalStake，点「清空」重来"
                    } else {
                        "只剩 $remaining，押不下 $stake 的注：下面选小一点，或点「清空」"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = CasinoColors.Lose,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // 总注额放进按钮，省下一行高度留给投注表。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { if (!spinning) bets = emptyList() },
                    enabled = bets.isNotEmpty() && !spinning,
                ) {
                    Text("清空")
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = ::spin,
                    enabled = !spinning && bets.isNotEmpty() && totalStake <= coins,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when {
                            spinning -> "小球转动中…"
                            bets.isEmpty() -> "先在投注区下注"
                            totalStake > coins -> "余额不足，清掉几注"
                            else -> "转轮盘 · 共 $totalStake 金币"
                        },
                    )
                }
            }
        },
    ) {
        if (!spinning) {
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
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "投注区",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "BETTING LAYOUT",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (bets.isEmpty()) {
                    "点格子下注"
                } else {
                    "$totalStake 金币 · ${bets.size} 注"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (bets.isEmpty()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    CasinoColors.Gold
                },
            )
        }

        // 桌子能横向滑动，押在视野外的注只看得到总数，看不出押的是什么。
        // 这一行常驻占位（没注时留空），押第一注时表格才不会往下跳。
        Text(
            text = bets.joinToString("  ·  ") {
                "${it.betLabel()}×${shortChipAmount(it.stake)}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            minLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )

        RouletteBettingTable(
            bets = bets,
            enabled = canAddBet,
            winning = if (spinning) emptyList() else round?.winningEntries.orEmpty(),
            onPlace = ::place,
            dimmed = !spinning && !canAddBet,
        )

        CasinoBetSelector(
            // 多注玩法按「剩余可押」给档位：押进一注后档位立刻跟着收窄，
            // 不会出现「档位都点得亮、格子却押不进去」。
            coins = remaining,
            stake = stake,
            onStake = { stake = it },
            enabled = !spinning,
            presets = presets,
        )

        RuleNote(
            "规则：单号 35:1；红/黑、单/双、小 1–18 / 大 19–36 为 1:1；" +
                "列注与打注 2:1；开出 0 时所有外围投注输。同一格可以反复追加，" +
                "总注额不能超过余额。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

/**
 * 绘制欧洲轮盘与小球。
 *
 * 角度值从 [Animatable] 在绘制阶段读取，动画期间只触发重绘而不重组整个页面。
 */
@Composable
private fun RouletteWheel(
    wheelAngle: Animatable<Float, AnimationVector1D>,
    ballAngle: Animatable<Float, AnimationVector1D>,
    ballDrop: Animatable<Float, AnimationVector1D>,
    resultNumber: Int?,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val numberLayouts = remember(textMeasurer) {
        ROULETTE_WHEEL_ORDER.map { number ->
            textMeasurer.measure(
                text = number.toString(),
                style = TextStyle(
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.92f),
                ),
            )
        }
    }

    Canvas(modifier = modifier) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val wheelDeg = wheelAngle.value
        val rimWidth = radius * 0.075f
        val discRadius = radius - rimWidth

        // 木质外圈 + 金属包边。
        drawCircle(color = Color(0xFF2C1810), radius = radius, center = center)
        drawCircle(
            brush = Brush.sweepGradient(
                colors = listOf(
                    Color(0xFF8D6A2F),
                    Color(0xFFE9C46A),
                    Color(0xFF8D6A2F),
                    Color(0xFFF3D98A),
                    Color(0xFF8D6A2F),
                    Color(0xFFE9C46A),
                    Color(0xFF8D6A2F),
                ),
                center = center,
            ),
            radius = radius - rimWidth / 2f,
            center = center,
            style = Stroke(width = rimWidth),
        )

        val pocketOuter = discRadius * 0.985f
        val pocketInner = discRadius * 0.64f

        fun sectorPath(index: Int, inner: Float, outer: Float): Path {
            val start = wheelDeg - 90f - ROULETTE_SECTOR / 2f + index * ROULETTE_SECTOR
            return Path().apply {
                arcTo(Rect(center = center, radius = outer), start, ROULETTE_SECTOR, true)
                arcTo(Rect(center = center, radius = inner), start + ROULETTE_SECTOR, -ROULETTE_SECTOR, false)
                close()
            }
        }

        // 37 个号码格。
        ROULETTE_WHEEL_ORDER.forEachIndexed { index, number ->
            val pocketColor = when {
                number == 0 -> Color(0xFF0E6B3A)
                isRouletteRed(number) -> Color(0xFFA3283A)
                else -> Color(0xFF15181E)
            }
            val path = sectorPath(index, pocketInner, pocketOuter)
            drawPath(path, pocketColor)
            drawPath(
                path = path,
                color = Color(0xFFE9C46A).copy(alpha = 0.18f),
                style = Stroke(width = 1f),
            )
        }

        // 开奖后高亮中奖号码格。
        resultNumber?.let { number ->
            val index = ROULETTE_WHEEL_ORDER.indexOf(number)
            if (index >= 0) {
                val path = sectorPath(index, pocketInner, pocketOuter)
                drawPath(path, Color(0xFFE9C46A).copy(alpha = 0.32f))
                drawPath(
                    path = path,
                    color = CasinoColors.Gold,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // 号码沿半径方向排布，数字顶部朝向盘心。
        val numberRadius = pocketInner + (pocketOuter - pocketInner) * 0.42f
        ROULETTE_WHEEL_ORDER.forEachIndexed { index, _ ->
            val angleDeg = wheelDeg - 90f + index * ROULETTE_SECTOR
            val angleRad = angleDeg * PI / 180.0
            val textCenter = Offset(
                x = center.x + cos(angleRad).toFloat() * numberRadius,
                y = center.y + sin(angleRad).toFloat() * numberRadius,
            )
            val layout = numberLayouts[index]
            rotate(degrees = angleDeg + 270f, pivot = textCenter) {
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        x = textCenter.x - layout.size.width / 2f,
                        y = textCenter.y - layout.size.height / 2f,
                    ),
                )
            }
        }

        // 中心轮毂与随盘面转动的辐条。
        drawCircle(color = Color(0xFF0D241C), radius = pocketInner, center = center)
        drawCircle(
            color = Color(0xFFE9C46A).copy(alpha = 0.35f),
            radius = pocketInner,
            center = center,
            style = Stroke(width = 1.5.dp.toPx()),
        )
        repeat(8) { spoke ->
            val spokeRad = (wheelDeg + spoke * 45f) * PI / 180.0
            drawLine(
                color = Color(0xFFE9C46A).copy(alpha = 0.16f),
                start = center,
                end = Offset(
                    x = center.x + cos(spokeRad).toFloat() * pocketInner,
                    y = center.y + sin(spokeRad).toFloat() * pocketInner,
                ),
                strokeWidth = 1.2.dp.toPx(),
            )
        }
        drawCircle(
            color = Color(0xFFE9C46A).copy(alpha = 0.10f),
            radius = pocketInner * 0.55f,
            center = center,
        )
        drawCircle(
            color = Color(0xFFE9C46A).copy(alpha = 0.5f),
            radius = pocketInner * 0.55f,
            center = center,
            style = Stroke(width = 1.dp.toPx()),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFFF1C2), Color(0xFFC89B3C)),
                center = center,
                radius = pocketInner * 0.22f,
            ),
            radius = pocketInner * 0.22f,
            center = center,
        )

        // 小球：外圈轨道随动画逐渐落进号码格。
        val outerTrack = pocketOuter - radius * 0.018f
        val restingTrack = pocketInner + (pocketOuter - pocketInner) * 0.72f
        val ballDistance = lerp(outerTrack, restingTrack, ballDrop.value)
        val ballRad = ballAngle.value * PI / 180.0
        val ballCenter = Offset(
            x = center.x + cos(ballRad).toFloat() * ballDistance,
            y = center.y + sin(ballRad).toFloat() * ballDistance,
        )
        val ballSize = radius * 0.038f
        drawCircle(
            color = Color.Black.copy(alpha = 0.4f),
            radius = ballSize,
            center = ballCenter + Offset(ballSize * 0.35f, ballSize * 0.45f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White, Color(0xFFE5E9EC), Color(0xFFB9C0C7)),
                center = Offset(
                    x = ballCenter.x - ballSize * 0.35f,
                    y = ballCenter.y - ballSize * 0.4f,
                ),
                radius = ballSize * 1.8f,
            ),
            radius = ballSize,
            center = ballCenter,
        )
    }
}
