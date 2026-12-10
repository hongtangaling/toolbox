package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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

/**
 * 欧洲轮盘：0–36 单零，支持单个数字、红黑、单双、大小。
 *
 * 单个数字命中按 35:1 赔付，其余外围绕按 1:1 赔付，开出 0 时外围全输。
 * 下注后轮盘与小球按相反方向旋转并减速，最终停在开奖号码格上。
 */
@Composable
internal fun RouletteScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var bet by remember { mutableStateOf(RouletteBet.RED) }
    var straightNumber by remember { mutableIntStateOf(17) }
    var round by remember { mutableStateOf<RouletteRound?>(null) }
    var spinning by remember { mutableStateOf(false) }
    // 轮盘、小球世界角度与小球落袋进度；放在 Animatable 里由绘制阶段读取，避免每帧重组。
    val wheelAngle = remember { Animatable(0f) }
    val ballAngle = remember { Animatable(-90f) }
    val ballDrop = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    CasinoGameLayout(
        title = "轮盘",
        // 号码区较长，把最新结果放进固定标题栏，滚到下注按钮时也能立刻看到。
        subtitle = when {
            spinning -> "小球转动中…"
            round != null -> "上一球 ${round?.number} · ${round?.colorLabel}"
            else -> "0–36 单零轮盘，红黑、单双、大小或单号"
        },
        coins = coins,
        // 盘面固定在上方，滚动下注区时也能完整看到小球转动和落点。
        pinnedContent = {
            FeltPanel {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    RouletteWheel(
                        wheelAngle = wheelAngle,
                        ballAngle = ballAngle,
                        ballDrop = ballDrop,
                        resultNumber = if (spinning) null else round?.number,
                        modifier = Modifier.size(190.dp),
                    )
                }
                Row(
                    // 固定高度，避免「转动中」与开奖数字之间切换时盘面上下跳动。
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        spinning -> Text(
                            text = "小球转动中…",
                            style = MaterialTheme.typography.labelMedium,
                            color = CasinoColors.Gold.copy(alpha = 0.85f),
                        )
                        round == null -> Text(
                            text = "选好投注项和金额，转一次轮盘",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.6f),
                        )
                        else -> {
                            Text(
                                text = "${round?.number}",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    round?.number == 0 -> CasinoColors.Gold
                                    round?.number?.let(::isRouletteRed) == true -> CasinoColors.Lose
                                    else -> Color.White
                                },
                            )
                            Text(
                                text = round?.colorLabel.orEmpty(),
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White.copy(alpha = 0.8f),
                            )
                        }
                    }
                }
            }
        },
    ) {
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
            enabled = !spinning,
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
                    enabled = !spinning,
                    label = { Text(option.label) },
                )
            }
        }

        CasinoBetSelector(
            coins = coins,
            stake = stake,
            onStake = { stake = it },
            enabled = !spinning,
        )

        Button(
            onClick = {
                if (stake in 1..coins && !spinning) {
                    val random = Random.Default
                    val result = spinRoulette(bet, straightNumber, stake, random)
                    // 立即结算金币，动画只是展示；中途离开也不会少算。
                    onCashDelta(result.net)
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
            },
            enabled = stake in 1..coins && !spinning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when {
                    spinning -> "小球转动中…"
                    stake !in 1..coins -> "金币不足，回农场收一轮"
                    else -> "转轮盘 · $stake 金币"
                },
            )
        }

        RuleNote(
            "规则：单个数字 35:1；红/黑、单/双、小 1–18 / 大 19–36 均为 1:1；" +
                "开出 0 时所有外围投注输。纯本地随机娱乐，不涉及真实资金。",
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

@Composable
private fun RouletteNumberTable(
    selected: Int?,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column(
        modifier = Modifier.alpha(if (enabled) 1f else 0.55f),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RouletteNumberCell(
                number = 0,
                selected = selected == 0,
                enabled = enabled,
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
                        enabled = enabled,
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
    enabled: Boolean,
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
            .clickable(enabled = enabled) { onSelect(number) },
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