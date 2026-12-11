package com.al.jmsearcher.tools.entertainment.casino

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonetizationOn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.al.jmsearcher.R

internal object CasinoColors {
    val Felt = Color(0xFF0E3B2E)
    val FeltDark = Color(0xFF08261D)
    val Gold = Color(0xFFE9C46A)
    val Win = Color(0xFF4ECB71)
    val Lose = Color(0xFFFF6B6B)
    val Push = Color(0xFF9AA5B1)
    /** 闲家/庄家的座位强调色，让两侧牌面一眼可分。 */
    val Player = Color(0xFF8AB6FF)
    val Dealer = Color(0xFFFF8A8A)
    val CardRed = Color(0xFFD64545)
    val CardBlack = Color(0xFF1F2933)
    val CardFace = Color(0xFFF7F3E8)
}

/** 娱乐场子页面统一布局：返回大厅、标题、金币余额与可滚动内容。 */
@Composable
internal fun CasinoGameLayout(
    title: String,
    subtitle: String,
    coins: Int,
    /** 固定在滚动区上方的内容，例如轮盘盘面；其余下注项仍然可滚动。 */
    pinnedContent: (@Composable ColumnScope.() -> Unit)? = null,
    /** 固定在滚动区下方的操作区，例如百家乐的开牌按钮。 */
    bottomContent: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // 标题栏固定在顶部：滚动下注区时仍能看到余额；返回大厅由系统标题栏的返回键完成。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            CoinPill(coins)
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        )
        if (pinnedContent != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = pinnedContent,
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
        if (bottomContent != null) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                content = bottomContent,
            )
        }
    }
}

@Composable
internal fun CoinPill(coins: Int) {
    Surface(
        shape = RoundedCornerShape(50),
        color = CasinoColors.Gold.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, CasinoColors.Gold.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.MonetizationOn,
                contentDescription = null,
                tint = CasinoColors.Gold,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "$coins",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = CasinoColors.Gold,
            )
        }
    }
}

/**
 * 按余额给出常见的下注额，5000 金币起步。
 *
 * 余额不足 5000 时只能全押；余额越高，单局上限越高，方便快速消耗农场金币。
 */
internal fun casinoStakePresets(coins: Int): List<Int> = when {
    coins >= 10_000_000 -> listOf(100_000, 500_000, 1_000_000, 5_000_000)
    coins >= 1_000_000 -> listOf(50_000, 100_000, 500_000, 1_000_000)
    coins >= 100_000 -> listOf(10_000, 50_000, 100_000)
    coins >= 20_000 -> listOf(5_000, 10_000, 20_000)
    else -> listOf(5_000, 10_000)
}

internal fun initialCasinoStake(coins: Int): Int =
    minOf(casinoStakePresets(coins).first(), coins).coerceAtLeast(1)

@Composable
internal fun CasinoBetSelector(
    coins: Int,
    stake: Int,
    onStake: (Int) -> Unit,
    /** 结算动画期间锁定下注，避免中途改注。 */
    enabled: Boolean = true,
    /**
     * 可选的注额档位，默认按余额推导。
     *
     * 多注玩法（轮盘）要传只含「押得下」的档位：它按剩余可押金额给，
     * 否则押到剩 4900 时最小档 5000 押不进去，整张桌子全灰。
     */
    presets: List<Int> = casinoStakePresets(coins),
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "下注金额",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { option ->
                FilterChip(
                    selected = stake == option,
                    onClick = { onStake(option) },
                    enabled = enabled && option <= coins,
                    label = { Text("$option") },
                )
            }
            FilterChip(
                // 剩余金额本身就是一个档位时，别让「全押」和那个档位同时亮着。
                selected = coins > 0 && stake == coins && coins !in presets,
                onClick = { onStake(coins) },
                enabled = enabled && coins > 0,
                label = { Text("全押") },
            )
        }
        val entryStake = presets.firstOrNull() ?: 0
        if (entryStake > 0 && coins < entryStake) {
            Text(
                text = "余额不足 $entryStake，本局只能全押；输光就回农场种一轮。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun CasinoResultBanner(
    title: String,
    detail: String,
    tone: Color,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tone.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, tone.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = tone,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun PlayingCardView(
    card: PlayingCard,
    faceDown: Boolean = false,
    modifier: Modifier = Modifier,
    width: Dp = 58.dp,
    height: Dp = 85.dp,
) {
    Surface(
        modifier = modifier.size(width = width, height = height),
        shape = RoundedCornerShape(8.dp),
        color = Color.Transparent,
        shadowElevation = 3.dp,
    ) {
        Image(
            painter = painterResource(
                if (faceDown) R.drawable.card_back else cardDrawableRes(card),
            ),
            contentDescription = if (faceDown) "牌背" else "${card.label}${card.suit.symbol}",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 牌面按 rank 1..13（A、2..10、J、Q、K）索引到 drawable。 */
@DrawableRes
private fun cardDrawableRes(card: PlayingCard): Int = when (card.suit) {
    CardSuit.SPADE -> CARD_SPADES
    CardSuit.HEART -> CARD_HEARTS
    CardSuit.CLUB -> CARD_CLUBS
    CardSuit.DIAMOND -> CARD_DIAMONDS
}[card.rank - 1]

private val CARD_SPADES = intArrayOf(
    R.drawable.card_ace_of_spades,
    R.drawable.card_2_of_spades,
    R.drawable.card_3_of_spades,
    R.drawable.card_4_of_spades,
    R.drawable.card_5_of_spades,
    R.drawable.card_6_of_spades,
    R.drawable.card_7_of_spades,
    R.drawable.card_8_of_spades,
    R.drawable.card_9_of_spades,
    R.drawable.card_10_of_spades,
    R.drawable.card_jack_of_spades,
    R.drawable.card_queen_of_spades,
    R.drawable.card_king_of_spades,
)

private val CARD_HEARTS = intArrayOf(
    R.drawable.card_ace_of_hearts,
    R.drawable.card_2_of_hearts,
    R.drawable.card_3_of_hearts,
    R.drawable.card_4_of_hearts,
    R.drawable.card_5_of_hearts,
    R.drawable.card_6_of_hearts,
    R.drawable.card_7_of_hearts,
    R.drawable.card_8_of_hearts,
    R.drawable.card_9_of_hearts,
    R.drawable.card_10_of_hearts,
    R.drawable.card_jack_of_hearts,
    R.drawable.card_queen_of_hearts,
    R.drawable.card_king_of_hearts,
)

private val CARD_CLUBS = intArrayOf(
    R.drawable.card_ace_of_clubs,
    R.drawable.card_2_of_clubs,
    R.drawable.card_3_of_clubs,
    R.drawable.card_4_of_clubs,
    R.drawable.card_5_of_clubs,
    R.drawable.card_6_of_clubs,
    R.drawable.card_7_of_clubs,
    R.drawable.card_8_of_clubs,
    R.drawable.card_9_of_clubs,
    R.drawable.card_10_of_clubs,
    R.drawable.card_jack_of_clubs,
    R.drawable.card_queen_of_clubs,
    R.drawable.card_king_of_clubs,
)

private val CARD_DIAMONDS = intArrayOf(
    R.drawable.card_ace_of_diamonds,
    R.drawable.card_2_of_diamonds,
    R.drawable.card_3_of_diamonds,
    R.drawable.card_4_of_diamonds,
    R.drawable.card_5_of_diamonds,
    R.drawable.card_6_of_diamonds,
    R.drawable.card_7_of_diamonds,
    R.drawable.card_8_of_diamonds,
    R.drawable.card_9_of_diamonds,
    R.drawable.card_10_of_diamonds,
    R.drawable.card_jack_of_diamonds,
    R.drawable.card_queen_of_diamonds,
    R.drawable.card_king_of_diamonds,
)

@Composable
internal fun PlayingCardRow(
    cards: List<PlayingCard>,
    hideSecond: Boolean = false,
    faceDownAll: Boolean = false,
    /** 牌数固定且较少的玩法居中摆放；21 点等可能很长的手牌保持可横向滚动。 */
    center: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = if (center) {
            modifier.fillMaxWidth()
        } else {
            modifier.horizontalScroll(rememberScrollState())
        },
        horizontalArrangement = if (center) {
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        } else {
            Arrangement.spacedBy(8.dp)
        },
    ) {
        cards.forEachIndexed { index, card ->
            PlayingCardView(
                card = card,
                faceDown = faceDownAll || (hideSecond && index == 1),
            )
        }
    }
}

/** 从牌背翻到牌面的扑克牌；[faceUp] 变为 true 时播放翻牌动画。 */
@Composable
internal fun FlippingPlayingCard(
    card: PlayingCard,
    faceUp: Boolean,
    width: Dp = 58.dp,
    height: Dp = 85.dp,
) {
    val rotation = remember { Animatable(180f) }
    LaunchedEffect(faceUp) {
        rotation.animateTo(
            targetValue = if (faceUp) 0f else 180f,
            animationSpec = tween(340, easing = FastOutSlowInEasing),
        )
    }
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .graphicsLayer {
                rotationY = rotation.value
                cameraDistance = 14f * density
            },
        contentAlignment = Alignment.Center,
    ) {
        if (rotation.value <= 90f) {
            PlayingCardView(card = card, width = width, height = height)
        } else {
            // 牌背反向旋转 180°，翻到一半时不会出现镜像图案。
            PlayingCardView(
                card = card,
                faceDown = true,
                width = width,
                height = height,
                modifier = Modifier.graphicsLayer { rotationY = 180f },
            )
        }
    }
}

/** 发牌前占位的空牌框，保证牌桌不会因为发牌而左右跳动。 */
@Composable
internal fun TableCardPlaceholder(
    width: Dp = 44.dp,
    height: Dp = 66.dp,
) {
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .background(Color.White.copy(alpha = 0.03f), RoundedCornerShape(7.dp))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(7.dp)),
    )
}

/** 牌桌上的一手牌：牌面与是否翻开。 */
internal data class TableCard(val card: PlayingCard, val faceUp: Boolean)

/**
 * 牌桌座位：庄家或闲家的标签、点数/牌型徽标和一手牌。
 *
 * [minSlots] 保证发牌前就占好位置，牌桌不会左右跳动。
 */
@Composable
internal fun TableSeat(
    label: String,
    english: String,
    badge: String?,
    accent: Color,
    cards: List<TableCard>,
    highlighted: Boolean,
    minSlots: Int = 2,
    width: Dp = 44.dp,
    height: Dp = 66.dp,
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
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.28f),
                    ) {
                        Text(
                            text = badge,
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
                    .height(height),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                cards.forEach { shown ->
                    FlippingPlayingCard(
                        card = shown.card,
                        faceUp = shown.faceUp,
                        width = width,
                        height = height,
                    )
                }
                repeat((minSlots - cards.size).coerceAtLeast(0)) {
                    TableCardPlaceholder(width = width, height = height)
                }
            }
        }
    }
}

/** 牌靴：几张叠在一起的牌背，增加牌桌氛围。 */
@Composable
internal fun CardShoe() {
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

/** 叠放的金色筹码，最上面一枚写着当前下注额。 */
@Composable
internal fun CasinoChipStack(amount: Int) {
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

internal fun shortChipAmount(amount: Int): String = when {
    amount >= 1_000_000 -> "${amount / 1_000_000}M"
    amount >= 10_000 -> "${amount / 1_000}K"
    else -> "$amount"
}

/** 牌桌中缝，用来分隔庄闲两侧。 */
@Composable
internal fun CasinoVersusDivider(label: String = "VS") {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = Color.White.copy(alpha = 0.12f),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = CasinoColors.Gold.copy(alpha = 0.72f),
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = Color.White.copy(alpha = 0.12f),
        )
    }
}

@Composable
internal fun RuleNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Start,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 绿色毡面风格的容器，用来承载牌桌区域。 */
@Composable
internal fun FeltPanel(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = CasinoColors.Felt,
        border = BorderStroke(1.dp, CasinoColors.Gold.copy(alpha = 0.22f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
internal fun PlayerSeat(
    label: String,
    total: String? = null,
    accent: Color = Color.White.copy(alpha = 0.86f),
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            fontWeight = FontWeight.SemiBold,
        )
        if (total != null) {
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.25f),
            ) {
                Text(
                    text = total,
                    style = MaterialTheme.typography.labelSmall,
                    color = CasinoColors.Gold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
internal fun EmptyTableHint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .background(Color.Black.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .border(
                width = 1.dp,
                color = CasinoColors.Gold.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f),
        )
    }
}