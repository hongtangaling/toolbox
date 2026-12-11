package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 号码格：一列宽 44dp，正好能容下数字和一枚筹码。 */
private val CELL_WIDTH = 44.dp
/** 格高 48dp：一行数字加一枚筹码还不至于贴到边框上被裁。 */
private val CELL_HEIGHT = 48.dp
private val CELL_GAP = 3.dp
private val ZERO_WIDTH = 32.dp
private val COLUMN_BET_WIDTH = 44.dp
private val CHIP_SIZE = 24.dp

/** 12 列号码的宽度；打注跨 4 列、外围注跨 2 列都按它换算。 */
private val NUMBERS_WIDTH = CELL_WIDTH * 12 + CELL_GAP * 11
/** 整张桌子：单零 + 号码区 + 右侧列注。 */
private val TABLE_WIDTH = ZERO_WIDTH + CELL_GAP + NUMBERS_WIDTH + CELL_GAP + COLUMN_BET_WIDTH
/** 打注与外围注从号码区左边缘起算，所以每行前面要留出单零那一格。 */
private val DOZEN_WIDTH = CELL_WIDTH * 4 + CELL_GAP * 3
private val EVEN_MONEY_WIDTH = CELL_WIDTH * 2 + CELL_GAP

private val RedCell = Color(0xFF8E2C36)
private val BlackCell = Color(0xFF1D2026)
private val GreenCell = Color(0xFF0E6B3A)
private val OutsideCell = Color(0xFF102B22)

/**
 * 真实轮盘投注区。
 *
 * 号码按欧洲轮盘的桌面顺序排成 12 列 3 排：上排 3、6…36，中排 2、5…35，
 * 下排 1、4…34；左侧单零横跨三排，右侧是三个列注，下方是打注与外围注。
 *
 * 整张桌子放在同一个横向滚动区里：打注每格跨 4 列、外围注每格跨 2 列，
 * 与上面的号码列严格对齐。之前只有号码区会滚、外围注固定铺满屏宽，
 * 滑到 19–36 时下方的「1–12」还停在原地，看着像是押在那几个号码上。
 *
 * 点一下就在该格压上一枚当前注额的筹码；同一格连续点按会叠加金额。
 */
@Composable
internal fun RouletteBettingTable(
    bets: List<RouletteEntry>,
    enabled: Boolean,
    winning: List<RouletteEntry>,
    onPlace: (RouletteBet, Int) -> Unit,
    /** 押不下这一注时整桌轻微压暗，比「点了没反应」更容易看懂；压得太狠会像桌子坏了。 */
    dimmed: Boolean = false,
) {
    fun stakeOf(bet: RouletteBet, number: Int = 0): Int =
        bets.firstOrNull { it.bet == bet && it.straightNumber == number }?.stake ?: 0

    fun won(bet: RouletteBet, number: Int = 0): Boolean =
        winning.any { it.bet == bet && it.straightNumber == number }

    val scroll = rememberScrollState()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = CasinoColors.Felt,
        border = BorderStroke(1.dp, CasinoColors.Gold.copy(alpha = 0.24f)),
    ) {
        Box(
            modifier = Modifier
                .padding(8.dp)
                .alpha(if (dimmed) 0.72f else 1f)
                // 桌子比屏幕宽，左右边缘淡出一点，让人知道号码还没到头。
                .drawWithContent {
                    drawContent()
                    if (scroll.maxValue > 0) {
                        val edge = 14.dp.toPx()
                        val ratio = scroll.value.toFloat() / scroll.maxValue
                        if (ratio > 0.001f) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(CasinoColors.Felt, Color.Transparent),
                                    startX = 0f,
                                    endX = edge,
                                ),
                                size = Size(edge, size.height),
                            )
                        }
                        if (ratio < 0.999f) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color.Transparent, CasinoColors.Felt),
                                    startX = size.width - edge,
                                    endX = size.width,
                                ),
                                topLeft = Offset(size.width - edge, 0f),
                                size = Size(edge, size.height),
                            )
                        }
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scroll),
            ) {
                Column(
                    modifier = Modifier.width(TABLE_WIDTH),
                    verticalArrangement = Arrangement.spacedBy(CELL_GAP),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                        RouletteCell(
                            label = "0",
                            amount = stakeOf(RouletteBet.STRAIGHT, 0),
                            won = won(RouletteBet.STRAIGHT, 0),
                            cellColor = GreenCell,
                            enabled = enabled,
                            onClick = { onPlace(RouletteBet.STRAIGHT, 0) },
                            modifier = Modifier
                                .width(ZERO_WIDTH)
                                .height(CELL_HEIGHT * 3 + CELL_GAP * 2),
                        )
                        for (column in 0 until 12) {
                            Column(verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                                for (row in 0..2) {
                                    val number = column * 3 + (3 - row)
                                    RouletteCell(
                                        label = "$number",
                                        amount = stakeOf(RouletteBet.STRAIGHT, number),
                                        won = won(RouletteBet.STRAIGHT, number),
                                        cellColor = if (isRouletteRed(number)) RedCell else BlackCell,
                                        enabled = enabled,
                                        onClick = { onPlace(RouletteBet.STRAIGHT, number) },
                                        modifier = Modifier.size(CELL_WIDTH, CELL_HEIGHT),
                                    )
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                            listOf(
                                RouletteBet.COLUMN_TOP,
                                RouletteBet.COLUMN_MIDDLE,
                                RouletteBet.COLUMN_BOTTOM,
                            ).forEach { bet ->
                                RouletteCell(
                                    label = bet.label,
                                    subLabel = "2:1",
                                    amount = stakeOf(bet),
                                    won = won(bet),
                                    cellColor = OutsideCell,
                                    enabled = enabled,
                                    onClick = { onPlace(bet, 0) },
                                    modifier = Modifier.size(COLUMN_BET_WIDTH, CELL_HEIGHT),
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                        // 空出单零那一格，打注正好从 1 号列开始。
                        Spacer(Modifier.width(ZERO_WIDTH))
                        listOf(
                            RouletteBet.DOZEN_1,
                            RouletteBet.DOZEN_2,
                            RouletteBet.DOZEN_3,
                        ).forEach { bet ->
                            RouletteCell(
                                label = bet.label,
                                subLabel = "2:1",
                                amount = stakeOf(bet),
                                won = won(bet),
                                cellColor = OutsideCell,
                                enabled = enabled,
                                onClick = { onPlace(bet, 0) },
                                modifier = Modifier.size(DOZEN_WIDTH, CELL_HEIGHT),
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                        Spacer(Modifier.width(ZERO_WIDTH))
                        listOf(
                            RouletteBet.LOW,
                            RouletteBet.EVEN,
                            RouletteBet.RED,
                            RouletteBet.BLACK,
                            RouletteBet.ODD,
                            RouletteBet.HIGH,
                        ).forEach { bet ->
                            RouletteCell(
                                label = bet.label,
                                amount = stakeOf(bet),
                                won = won(bet),
                                cellColor = OutsideCell,
                                enabled = enabled,
                                onClick = { onPlace(bet, 0) },
                                modifier = Modifier.size(EVEN_MONEY_WIDTH, CELL_HEIGHT),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RouletteCell(
    label: String,
    amount: Int,
    won: Boolean,
    cellColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(cellColor)
            .border(
                width = if (won) 2.dp else 1.dp,
                color = when {
                    won -> CasinoColors.Gold
                    amount > 0 -> CasinoColors.Gold.copy(alpha = 0.5f)
                    else -> Color.White.copy(alpha = 0.14f)
                },
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // 中奖格整格点亮，和「只是压了注」的格子区分开。
        if (won) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(CasinoColors.Gold.copy(alpha = 0.22f)),
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (won || amount > 0) FontWeight.Bold else FontWeight.Medium,
                color = if (won || amount > 0) CasinoColors.Gold else Color.White,
                maxLines = 1,
            )
            when {
                amount > 0 -> RouletteChip(amount)
                subLabel != null -> Text(
                    text = subLabel,
                    fontSize = 8.sp,
                    color = CasinoColors.Gold.copy(alpha = 0.6f),
                )
            }
        }
        if (won) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(0.55f)
                    .height(2.dp)
                    .background(CasinoColors.Gold),
            )
        }
    }
}

/** 压在格子上的小筹码，金额按 K/M 缩写。 */
@Composable
private fun RouletteChip(amount: Int) {
    Box(
        modifier = Modifier.size(CHIP_SIZE),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f - 1.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = Color.Black.copy(alpha = 0.35f),
                radius = radius,
                center = center + Offset(0f, 1.5.dp.toPx()),
            )
            drawCircle(color = CasinoColors.Gold, radius = radius, center = center)
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = radius,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        Text(
            text = shortChipAmount(amount),
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF2C1F00),
            maxLines = 1,
        )
    }
}
