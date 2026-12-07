package com.al.jmsearcher.tools.simulate.probability

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.al.jmsearcher.core.tool.Tool
import com.al.jmsearcher.core.tool.ToolCategory
import com.al.jmsearcher.core.tool.ToolMetadata
import com.al.jmsearcher.core.tool.ToolNavigator
import com.al.jmsearcher.ui.components.ToolBody
import com.al.jmsearcher.ui.components.ToolFilterChip
import java.util.Locale

/**
 * 概率模拟器：按用户填写的单次中奖概率，模拟 1 / 10 / 50 / 100 次独立抽奖。
 *
 * 展示本次中奖次数、每次抽奖的明细、理论期望与至少中一次的概率，
 * 并累计当前概率下的抽奖次数与实测中奖率。纯本地随机模拟，不涉及真实抽奖。
 */
object ProbabilitySimulatorTool : Tool {

    override val metadata = ToolMetadata(
        id = "probability-simulator",
        name = "概率模拟器",
        description = "按自定义中奖概率模拟 1/10/50/100 次抽奖，对比理论与实测",
        category = ToolCategory.OTHER,
        icon = Icons.Outlined.Casino,
        keywords = listOf(
            "probability", "random", "lottery", "gacha", "draw", "chance", "simulate",
            "概率", "抽奖", "抽卡", "随机", "模拟", "中奖", "中奖率", "运气", "十连",
        ),
    )

    @Composable
    override fun Content(modifier: Modifier, navigator: ToolNavigator) {
        val viewModel: ProbabilitySimulatorViewModel = viewModel()

        ToolBody(modifier) {
            IntroCard()

            SetupCard(
                probabilityText = viewModel.probabilityText,
                drawCount = viewModel.drawCount,
                errorMessage = viewModel.errorMessage,
                hasResult = viewModel.lastRound != null,
                onProbabilityChange = viewModel::onProbabilityChange,
                onSelectCount = viewModel::selectDrawCount,
                onRun = viewModel::runSimulation,
            )

            viewModel.lastRound?.let { round ->
                ResultCard(round)
            }

            if (viewModel.totalDraws > 0) {
                CumulativeCard(
                    totalDraws = viewModel.totalDraws,
                    totalWins = viewModel.totalWins,
                    probabilityPercent = parseProbability(viewModel.probabilityText),
                    onReset = viewModel::resetTotals,
                )
            }

            NotesCard()
        }
    }
}

@Composable
private fun IntroCard() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "按你设定的概率模拟抽奖",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "每次抽奖相互独立，单次中奖概率由你填写。模拟结果会随机波动，" +
                    "多模拟几轮可以观察实测值怎样接近理论值。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SetupCard(
    probabilityText: String,
    drawCount: Int,
    errorMessage: String?,
    hasResult: Boolean,
    onProbabilityChange: (String) -> Unit,
    onSelectCount: (Int) -> Unit,
    onRun: () -> Unit,
) {
    CardSurface {
        OutlinedTextField(
            value = probabilityText,
            onValueChange = onProbabilityChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text("单次中奖概率") },
            suffix = { Text("%") },
            supportingText = { Text("0–100，可填小数，例如 0.6") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onRun() }),
        )

        Text(
            text = "抽奖次数",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DRAW_COUNTS.forEach { count ->
                ToolFilterChip(
                    selected = drawCount == count,
                    onClick = { onSelectCount(count) },
                    label = "$count 次",
                )
            }
        }

        if (errorMessage != null) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = onRun,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Outlined.Casino,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(if (hasResult) "再模拟一次" else "开始模拟")
        }
    }
}

@Composable
private fun ResultCard(round: SimulationRound) {
    val hit = round.wins > 0
    val primary = MaterialTheme.colorScheme.primary
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val badgeColor = if (hit) primary else onSurfaceVariant
    val expected = expectedWins(round.draws, round.probabilityPercent)
    val atLeastOnce = atLeastOneWinProbability(round.draws, round.probabilityPercent) * 100.0

    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Casino,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "模拟结果",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(50),
                color = badgeColor.copy(alpha = 0.12f),
            ) {
                Text(
                    text = if (hit) "本次中奖" else "本次未中",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                )
            }
        }

        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = round.wins.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "次中奖",
                style = MaterialTheme.typography.titleMedium,
                color = onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        Text(
            text = "共抽 ${round.draws} 次 · 单次概率 ${formatNumber(round.probabilityPercent, 2)}%",
            style = MaterialTheme.typography.bodySmall,
            color = onSurfaceVariant,
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Text(
            text = "理论期望 ${formatNumber(expected, 2)} 次 · " +
                "至少中一次 ${formatNumber(atLeastOnce, 2)}%",
            style = MaterialTheme.typography.bodySmall,
            color = onSurfaceVariant,
        )

        OutcomeGrid(outcomes = round.outcomes)

        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendDot(
                color = primary,
                label = "中奖 ${round.wins}",
            )
            LegendDot(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                label = "未中 ${round.draws - round.wins}",
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "每次抽奖相互独立",
                style = MaterialTheme.typography.labelSmall,
                color = onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OutcomeGrid(outcomes: List<Boolean>) {
    val primary = MaterialTheme.colorScheme.primary
    val miss = MaterialTheme.colorScheme.surfaceContainerHighest
    // 固定每行 10 个，按行切块排布，保证 1/10/50/100 次时圆点都能上下对齐。
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        outcomes.chunked(OUTCOME_COLUMNS).forEach { rowOutcomes ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                rowOutcomes.forEach { win ->
                    Box(
                        modifier = Modifier
                            .size(OUTCOME_DOT_SIZE)
                            .background(color = if (win) primary else miss, shape = CircleShape),
                    )
                }
                // 末行不足 10 个时补占位，保证所有列始终对齐
                repeat(OUTCOME_COLUMNS - rowOutcomes.size) {
                    Spacer(Modifier.size(OUTCOME_DOT_SIZE))
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CumulativeCard(
    totalDraws: Int,
    totalWins: Int,
    probabilityPercent: Double?,
    onReset: () -> Unit,
) {
    val observed = if (totalDraws > 0) totalWins * 100.0 / totalDraws else 0.0
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "累计统计",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onReset) {
                Text("清零")
            }
        }
        Text(
            text = "共模拟 $totalDraws 次，中奖 $totalWins 次",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = buildString {
                append("实测中奖率 ${formatNumber(observed, 2)}%")
                if (probabilityPercent != null) {
                    append("，理论 ${formatNumber(probabilityPercent, 2)}%")
                }
                append("；次数越多，实测值通常越接近理论值。")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NotesCard() {
    CardSurface {
        Text(
            text = "说明",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "• 模拟假设每次抽奖独立同分布：概率始终不变，前一次结果不影响后一次。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 理论期望 = 次数 × 单次概率；至少中一次 = 1 − (1 − 单次概率)^次数。" +
                "例如 1% 概率抽 100 次，至少中一次约为 63.4%，而不是 100%。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 真实活动常带保底、概率递增、奖品库存或伪随机机制，结果可能和这里不同。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "• 仅供概率演示，不涉及真实抽奖、充值或金钱交易；请理性看待随机结果，不要用于赌博。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CardSurface(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

private val DRAW_COUNTS = listOf(1, 10, 50, 100)

private const val OUTCOME_COLUMNS = 10
private val OUTCOME_DOT_SIZE = 18.dp

private fun formatNumber(value: Double, decimals: Int): String =
    String.format(Locale.ROOT, "%.${decimals}f", value).trimEnd('0').trimEnd('.')