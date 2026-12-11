package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 余额曲线：把最近几十局的结算后余额连成一条线。 */
@Composable
internal fun CoinSparkline(
    values: List<Int>,
    modifier: Modifier = Modifier,
    height: Dp = 46.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f)),
        contentAlignment = Alignment.Center,
    ) {
        if (values.size < 2) {
            Text(
                text = "打两局以后，这里会画出一条余额曲线",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.32f),
            )
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                val lowest = values.minOrNull() ?: 0
                val highest = values.maxOrNull() ?: 0
                // 一条完全水平的余额也要画得出来，所以跨度至少给 1。
                val span = (highest - lowest).coerceAtLeast(1).toFloat()
                val stepX = size.width / (values.size - 1)

                fun pointAt(index: Int): Offset = Offset(
                    x = stepX * index,
                    y = size.height - (values[index] - lowest) / span * size.height,
                )

                val line = Path().apply {
                    val first = pointAt(0)
                    moveTo(first.x, first.y)
                    for (index in 1 until values.size) {
                        val point = pointAt(index)
                        lineTo(point.x, point.y)
                    }
                }
                val area = Path().apply {
                    addPath(line)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(
                    path = area,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            CasinoColors.Gold.copy(alpha = 0.24f),
                            Color.Transparent,
                        ),
                        startY = 0f,
                        endY = size.height,
                    ),
                )
                drawPath(
                    path = line,
                    color = CasinoColors.Gold.copy(alpha = 0.9f),
                    style = Stroke(
                        width = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                drawCircle(
                    color = CasinoColors.Gold,
                    radius = 2.4.dp.toPx(),
                    center = pointAt(values.lastIndex),
                )
            }
        }
    }
}

/**
 * 轮盘珠盘路：真实赌场桌面上的历史开奖格。
 *
 * 每列三个结果，按时间从上往下填，填满一列就换下一列；颜色同号盘（红/黑/绿）。
 */
@Composable
internal fun BeadRoad(
    numbers: List<Int>,
    modifier: Modifier = Modifier,
    columns: Int = 9,
    /** 窄位置（例如盘面右侧）只保留标题，不写英文副题和空态提示。 */
    compact: Boolean = false,
) {
    val recent = numbers.takeLast(columns * 3)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "珠盘路",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.75f),
            )
            if (!compact) {
                Text(
                    text = "  BEAD ROAD",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.35f),
                    letterSpacing = 1.sp,
                )
            }
            if (!compact && recent.isEmpty()) {
                Text(
                    text = "  ·  开奖后会在这里留下记录",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.4f),
                )
            }
        }
        // 没有历史时不铺空网格，否则一大片空格会把投注表挤出屏幕。
        if (recent.isEmpty()) return@Column
        // 只画用得到的行列：一条记录就只占一个小圆点，不留三行空白。
        val rows = minOf(3, recent.size)
        val usedColumns = (recent.size - 1) / 3 + 1
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(usedColumns) { column ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(rows) { row ->
                        val index = column * 3 + row
                        val number = recent.getOrNull(index)
                        if (number == null) {
                            Box(Modifier.size(BEAD_DOT_SIZE))
                        } else {
                            BeadDot(number)
                        }
                    }
                }
            }
        }
    }
}

private val BEAD_DOT_SIZE = 26.dp

@Composable
private fun BeadDot(number: Int) {
    val background = when {
        number == 0 -> CasinoColors.Win
        isRouletteRed(number) -> CasinoColors.Lose
        else -> Color(0xFF2C2F33)
    }
    Box(
        modifier = Modifier
            .size(BEAD_DOT_SIZE)
            .background(background, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$number",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (number >= 10) 9.sp else 10.sp,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}
