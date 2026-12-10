package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.al.jmsearcher.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/** 牌桌左右并排摆两家牌，牌面略小，保证三张牌都能完整放下。 */
private val TABLE_CARD_WIDTH = 44.dp
private val TABLE_CARD_HEIGHT = 66.dp
private const val DEAL_INTERVAL_MS = 260L
private const val CARD_FLIP_MS = 340

/** 珠盘路里庄/闲/和的实心颜色，比座位强调色更深，方便看清白字。 */
private val BeadPlayer = Color(0xFF3E6FC7)
private val BeadBanker = Color(0xFFC94B4B)
private val BeadTie = Color(0xFF2F8F5B)

/**
 * 百家乐：押庄、闲或和，按标准补牌规则开牌。
 *
 * 庄赢抽 5% 佣金；和局时庄/闲注退回本金，和注按 8:1 赔付。
 * 开牌时按真实发牌顺序逐张翻牌，并在牌桌上记录珠盘路。
 */
@Composable
internal fun BaccaratScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var bet by remember { mutableStateOf(BaccaratBet.PLAYER) }
    var round by remember { mutableStateOf<BaccaratRound?>(null) }
    var dealing by remember { mutableStateOf(false) }
    var dealtCount by remember { mutableIntStateOf(0) }
    var history by remember { mutableStateOf<List<BaccaratBet>>(emptyList()) }
    val scope = rememberCoroutineScope()

    val currentRound = round
    val dealSequence = remember(currentRound) {
        currentRound?.let(::baccaratDealSequence).orEmpty()
    }
    val revealed = dealSequence.take(dealtCount)
    val playerCards = currentRound
        ?.playerCards
        ?.take(revealed.count { it == BaccaratBet.PLAYER })
        .orEmpty()
    val bankerCards = currentRound
        ?.bankerCards
        ?.take(revealed.count { it == BaccaratBet.BANKER })
        .orEmpty()

    fun startRound() {
        if (stake !in 1..coins || dealing) return
        val result = playBaccarat(bet, stake, Random.Default)
        // 与其它玩法一致：点击瞬间结算，发牌动画只负责展示，中途退出也不会漏算。
        onCashDelta(result.net)
        round = result
        dealtCount = 0
        dealing = true
        scope.launch {
            delay(320)
            repeat(baccaratDealSequence(result).size) { index ->
                dealtCount = index + 1
                delay(DEAL_INTERVAL_MS)
            }
            delay(200)
            // 牌全部翻完后再公开结果，发牌过程中不会提前剧透。
            dealing = false
            history = (history + result.winner).takeLast(24)
        }
    }

    CasinoGameLayout(
        title = "百家乐",
        subtitle = when {
            dealing -> "庄家正在发牌…"
            currentRound != null ->
                "上一局：${currentRound.winner.label}赢 · " +
                    "${currentRound.playerTotal} : ${currentRound.bankerTotal}"
            else -> "押庄、闲或和，两张牌比点数"
        },
        coins = coins,
        // 牌桌固定在顶部，翻牌与开奖结果始终可见；下注区在下方滚动。
        pinnedContent = {
            BaccaratTable(
                result = currentRound,
                playerCards = playerCards,
                bankerCards = bankerCards,
                dealing = dealing,
            )
        },
        bottomContent = {
            Button(
                onClick = ::startRound,
                enabled = stake in 1..coins && !dealing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        dealing -> "庄家发牌中…"
                        stake !in 1..coins -> "金币不足，回农场收一轮"
                        else -> "押 ${bet.label} $stake 金币 · 开牌"
                    },
                )
            }
        },
    ) {
        ColumnLabel("下注区")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 按真实牌桌顺序摆放：闲、和、庄。
            listOf(BaccaratBet.PLAYER, BaccaratBet.TIE, BaccaratBet.BANKER).forEach { option ->
                BaccaratBetBox(
                    bet = option,
                    selected = bet == option,
                    stake = stake,
                    enabled = !dealing,
                    onSelect = { bet = option },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        CasinoBetSelector(
            coins = coins,
            stake = stake,
            onStake = { stake = it },
            enabled = !dealing,
        )

        if (history.isNotEmpty()) {
            BeadPlate(history)
        }

        RuleNote(
            "规则：A 算 1 点，10/J/Q/K 算 0 点，合计取个位。庄赢按 1:0.95 赔付（抽 5% 佣金）；" +
                "和局时庄/闲注退回，和注按 8:1 赔付。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

/** 牌桌：牌靴、闲庄两手牌和庄家的开牌口令。 */
@Composable
private fun BaccaratTable(
    result: BaccaratRound?,
    playerCards: List<PlayingCard>,
    bankerCards: List<PlayingCard>,
    dealing: Boolean,
) {
    val winner = if (!dealing) result?.winner else null
    FeltPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "BACCARAT · 百家乐",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = CasinoColors.Gold.copy(alpha = 0.72f),
                letterSpacing = 1.6.sp,
            )
            Spacer(Modifier.weight(1f))
            ShoeStack()
        }

        // 像真实牌桌一样，闲在左、庄在右，两家牌并排摆放。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BaccaratSeat(
                label = "闲",
                english = "PLAYER",
                total = if (playerCards.isEmpty()) null else baccaratTotal(playerCards),
                accent = CasinoColors.Player,
                cards = playerCards,
                highlighted = winner == BaccaratBet.PLAYER,
                modifier = Modifier.weight(1f),
            )
            BaccaratSeat(
                label = "庄",
                english = "BANKER",
                total = if (bankerCards.isEmpty()) null else baccaratTotal(bankerCards),
                accent = CasinoColors.Dealer,
                cards = bankerCards,
                highlighted = winner == BaccaratBet.BANKER,
                modifier = Modifier.weight(1f),
            )
        }

        BaccaratCallRow(result = result, dealing = dealing)
    }
}

@Composable
private fun BaccaratSeat(
    label: String,
    english: String,
    total: Int?,
    accent: Color,
    cards: List<PlayingCard>,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) {
            CasinoColors.Gold.copy(alpha = 0.10f)
        } else {
            Color.Transparent
        },
        border = if (highlighted) {
            BorderStroke(1.dp, CasinoColors.Gold.copy(alpha = 0.65f))
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = english,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.45f),
                    letterSpacing = 1.2.sp,
                )
                if (total != null) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.28f),
                    ) {
                        Text(
                            text = "$total 点",
                            style = MaterialTheme.typography.labelSmall,
                            color = CasinoColors.Gold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(TABLE_CARD_HEIGHT),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                cards.forEach { card -> DealtCard(card) }
                // 前两张牌始终预留位置，发牌时牌桌不会左右跳动。
                repeat((2 - cards.size).coerceAtLeast(0)) { TableCardPlaceholder() }
            }
        }
    }
}

/** 一张从牌背翻到牌面的牌。 */
@Composable
private fun DealtCard(card: PlayingCard) {
    val rotation = remember { Animatable(180f) }
    LaunchedEffect(card) {
        rotation.animateTo(
            targetValue = 0f,
            animationSpec = tween(CARD_FLIP_MS, easing = FastOutSlowInEasing),
        )
    }
    Box(
        modifier = Modifier
            .size(width = TABLE_CARD_WIDTH, height = TABLE_CARD_HEIGHT)
            .graphicsLayer {
                rotationY = rotation.value
                cameraDistance = 14f * density
            },
        contentAlignment = Alignment.Center,
    ) {
        if (rotation.value <= 90f) {
            PlayingCardView(
                card = card,
                width = TABLE_CARD_WIDTH,
                height = TABLE_CARD_HEIGHT,
            )
        } else {
            // 牌背反向旋转 180°，翻到一半时不会出现镜像图案。
            PlayingCardView(
                card = card,
                faceDown = true,
                width = TABLE_CARD_WIDTH,
                height = TABLE_CARD_HEIGHT,
                modifier = Modifier.graphicsLayer { rotationY = 180f },
            )
        }
    }
}

@Composable
private fun TableCardPlaceholder() {
    Box(
        modifier = Modifier
            .size(width = TABLE_CARD_WIDTH, height = TABLE_CARD_HEIGHT)
            .background(Color.White.copy(alpha = 0.03f), RoundedCornerShape(7.dp))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(7.dp)),
    )
}

/** 牌靴：几张叠在一起的牌背，增加牌桌氛围。 */
@Composable
private fun ShoeStack() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "牌靴",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.42f),
        )
        Spacer(Modifier.width(6.dp))
        Box(modifier = Modifier.size(width = 42.dp, height = 30.dp)) {
            repeat(3) { index ->
                Image(
                    painter = painterResource(R.drawable.card_back),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .offset(x = (index * 7).dp, y = (index * 2).dp)
                        .size(width = 20.dp, height = 28.dp),
                )
            }
        }
    }
}

/** 庄家口令：下注、发牌中或开奖结果。 */
@Composable
private fun BaccaratCallRow(
    result: BaccaratRound?,
    dealing: Boolean,
) {
    val winner = if (!dealing) result?.winner else null
    val title: String
    val english: String
    val tone: Color
    when {
        dealing -> {
            title = "发牌中"
            english = "DEALING"
            tone = CasinoColors.Gold
        }
        winner != null -> {
            title = "${winner.label}赢"
            english = when (winner) {
                BaccaratBet.PLAYER -> "PLAYER WINS"
                BaccaratBet.BANKER -> "BANKER WINS"
                BaccaratBet.TIE -> "TIE"
            }
            tone = when (winner) {
                BaccaratBet.PLAYER -> CasinoColors.Player
                BaccaratBet.BANKER -> CasinoColors.Dealer
                BaccaratBet.TIE -> CasinoColors.Win
            }
        }
        else -> {
            title = "请下注"
            english = "PLACE YOUR BETS"
            tone = Color.White.copy(alpha = 0.5f)
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = CasinoColors.Gold.copy(alpha = 0.16f),
        )
        Column(
            modifier = Modifier.padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = tone,
            )
            Text(
                text = english,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.4f),
                letterSpacing = 1.2.sp,
            )
            if (!dealing && result != null) {
                Text(
                    text = when {
                        result.net > 0 -> "本局 +${result.net} 金币"
                        result.net < 0 -> "本局 ${result.net} 金币"
                        else -> "本局退回本金"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        result.net > 0 -> CasinoColors.Win
                        result.net < 0 -> CasinoColors.Lose
                        else -> CasinoColors.Push
                    },
                )
            }
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = CasinoColors.Gold.copy(alpha = 0.16f),
        )
    }
}

/** 大号下注格，选中时在上面压一枚筹码。 */
@Composable
private fun BaccaratBetBox(
    bet: BaccaratBet,
    selected: Boolean,
    stake: Int,
    enabled: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = when (bet) {
        BaccaratBet.PLAYER -> CasinoColors.Player
        BaccaratBet.BANKER -> CasinoColors.Dealer
        BaccaratBet.TIE -> CasinoColors.Win
    }
    Surface(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.14f),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) CasinoColors.Gold else Color.White.copy(alpha = 0.16f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = bet.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) CasinoColors.Gold else accent,
            )
            Text(
                text = when (bet) {
                    BaccaratBet.PLAYER -> "PLAYER"
                    BaccaratBet.BANKER -> "BANKER"
                    BaccaratBet.TIE -> "TIE"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.55f),
                letterSpacing = 1.sp,
            )
            Text(
                text = when (bet) {
                    BaccaratBet.PLAYER -> "1 : 1"
                    BaccaratBet.BANKER -> "0.95 : 1"
                    BaccaratBet.TIE -> "8 : 1"
                },
                style = MaterialTheme.typography.labelSmall,
                color = CasinoColors.Gold.copy(alpha = 0.72f),
            )
            Spacer(Modifier.height(3.dp))
            if (selected) {
                BetChipStack(stake)
            } else {
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

/** 叠放的金色筹码，最上面一枚写着当前下注额。 */
@Composable
private fun BetChipStack(amount: Int) {
    Box(
        modifier = Modifier.size(width = 44.dp, height = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2 - 4.dp.toPx()
            val cx = size.width / 2
            val cy = size.height / 2
            // 底部两枚露出弧边，形成筹码叠放的效果。
            drawCircle(
                color = Color(0xFF7E5F16),
                radius = radius,
                center = Offset(cx, cy + 4.dp.toPx()),
            )
            drawCircle(
                color = Color(0xFFA98426),
                radius = radius,
                center = Offset(cx, cy + 2.dp.toPx()),
            )
            drawCircle(
                color = CasinoColors.Gold,
                radius = radius,
                center = Offset(cx, cy),
            )
            // 筹码边缘的虚线刻度圈。
            drawCircle(
                color = Color(0xFF3A2B00).copy(alpha = 0.45f),
                radius = radius * 0.72f,
                center = Offset(cx, cy),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(3.dp.toPx(), 3.dp.toPx()),
                    ),
                ),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
        Text(
            text = shortChipAmount(amount),
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF3A2B00),
            maxLines = 1,
        )
    }
}

private fun shortChipAmount(amount: Int): String = when {
    amount >= 1_000_000 -> "${amount / 1_000_000}M"
    amount >= 10_000 -> "${amount / 1_000}K"
    else -> "$amount"
}

/** 珠盘路：按时间顺序记录最近 24 局的开牌结果。 */
@Composable
private fun BeadPlate(history: List<BaccaratBet>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "珠盘路",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "BEAD PLATE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "近 ${history.size} 局",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            history.forEach { outcome -> ResultBead(outcome) }
        }
    }
}

@Composable
private fun ResultBead(outcome: BaccaratBet) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .background(
                when (outcome) {
                    BaccaratBet.PLAYER -> BeadPlayer
                    BaccaratBet.BANKER -> BeadBanker
                    BaccaratBet.TIE -> BeadTie
                },
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = outcome.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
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

/**
 * 真实发牌顺序：闲、庄各一张，再各一张；需要补牌时闲先补，庄后补。
 *
 * 返回的序列只记录牌属于哪一方，第 n 次出现即该方第 n 张牌。
 */
private fun baccaratDealSequence(round: BaccaratRound): List<BaccaratBet> = buildList {
    add(BaccaratBet.PLAYER)
    add(BaccaratBet.BANKER)
    add(BaccaratBet.PLAYER)
    add(BaccaratBet.BANKER)
    repeat((round.playerCards.size - 2).coerceAtLeast(0)) {
        add(BaccaratBet.PLAYER)
    }
    repeat((round.bankerCards.size - 2).coerceAtLeast(0)) {
        add(BaccaratBet.BANKER)
    }
}