package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * 生涯战绩页：把账本压成一眼看得懂的数字。
 *
 * 只读，不改动流水。想清空记录得去农场或重装，避免在这里一按就丢掉整晚的战绩。
 */
@Composable
internal fun CasinoStatsScreen(
    entries: List<LedgerEntry>,
    onBack: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val now = System.currentTimeMillis()
    val totals = remember(entries) { totalsOf(entries) }
    val board = remember(entries) { ranking(entries) }
    val streaks = remember(entries) { summarizeStreaks(entries) }
    val days = remember(entries) { dailyNets(entries, now, 7) }
    val best = remember(entries) { entries.maxByOrNull { it.net } }
    val worst = remember(entries) { entries.minByOrNull { it.net } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatsHeader(onBack)
        if (!totals.hasData) {
            EmptyStats()
        } else {
            OverviewCard(totals)
            RankingCard(board)
            DailyBarsCard(days, now)
            StreakCard(streaks)
            HighlightRow(best, worst, now)
            VerdictCard(verdict(entries))
            OutlinedButton(
                onClick = onOpenHistory,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("查看全部 ${entries.size} 条流水")
            }
            RuleNote(
                "说明：所有战绩都由本地随机模拟生成，只统计农场虚拟金币的进出，" +
                    "不含充值、提现或任何真实货币。",
            )
        }
    }
}

@Composable
private fun StatsHeader(onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "生涯战绩",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "LIFETIME RECORD",
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 1.4.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            )
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.06f))
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "返回大厅",
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
private fun EmptyStats() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 38.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Leaderboard,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.2f),
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = "还没有任何战绩",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "随便坐一桌，开几局之后这里会有账",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun OverviewCard(totals: LedgerTotals) {
    val tone = when {
        totals.net > 0 -> CasinoColors.Win
        totals.net < 0 -> CasinoColors.Lose
        else -> Color.White
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = CasinoColors.Felt,
        border = BorderStroke(1.dp, CasinoColors.Gold.copy(alpha = 0.28f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "生涯净额",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.6f),
            )
            Text(
                text = signedCoins(totals.net),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = tone,
            )
            Text(
                text = buildString {
                    append("${totals.rounds} 局")
                    append(" · 赢 ${totals.wins} 输 ${totals.rounds - totals.wins - totals.pushes}")
                    if (totals.pushes > 0) append(" · 退还 ${totals.pushes}")
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.55f),
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
            Row(modifier = Modifier.fillMaxWidth()) {
                StatTile("胜率", "${(totals.winRate * 100).toInt()}%", Color.White, Modifier.weight(1f))
                StatTile(
                    "最赚一局",
                    "+${shortChipAmount(totals.bestWin)}",
                    CasinoColors.Win,
                    Modifier.weight(1f),
                )
                StatTile(
                    "最惨一局",
                    "-${shortChipAmount(totals.worstLoss)}",
                    CasinoColors.Lose,
                    Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.5f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
        )
    }
}

@Composable
private fun RankingCard(ranking: List<Pair<LedgerSource, LedgerStats>>) {
    if (ranking.isEmpty()) return
    val maxAbs = ranking.maxOfOrNull { abs(it.second.net) }?.coerceAtLeast(1) ?: 1
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "玩法盈亏",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "按净额排序",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ranking.forEach { (source, stat) ->
                RankingRow(source, stat, maxAbs)
            }
        }
    }
}

@Composable
private fun RankingRow(source: LedgerSource, stat: LedgerStats, maxAbs: Int) {
    val tone = when {
        stat.net > 0 -> CasinoColors.Win
        stat.net < 0 -> CasinoColors.Lose
        else -> CasinoColors.Push
    }
    // 输到 0 也要留一线可见的条，否则整行看起来像没数据。
    val fraction = (abs(stat.net).toFloat() / maxAbs).coerceIn(0.02f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = source.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${stat.rounds} 局 · ${(stat.winRate * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = signedCoins(stat.net),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = tone,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.06f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(5.dp)
                    .align(if (stat.net >= 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .background(tone.copy(alpha = 0.85f), RoundedCornerShape(3.dp)),
            )
        }
    }
}

@Composable
private fun DailyBarsCard(days: List<DailyNet>, nowMillis: Long) {
    if (days.isEmpty()) return
    val maxAbs = days.maxOfOrNull { abs(it.net) }?.coerceAtLeast(1) ?: 1
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "近 7 天",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "左起 7 天前",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                days.forEach { day ->
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // 零线固定在中缝：赢的往上长，输的往下坠，长短一眼可比。
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            if (day.net > 0) {
                                BarChunk(day.net, maxAbs, CasinoColors.Win)
                            }
                        }
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = Color.White.copy(alpha = 0.14f),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            if (day.net < 0) {
                                BarChunk(day.net, maxAbs, CasinoColors.Lose)
                            }
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                days.forEach { day ->
                    Text(
                        text = if (day.rounds == 0) "·" else signedCoins(day.net),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 8.sp,
                        color = if (day.net < 0) CasinoColors.Lose else if (day.net > 0) {
                            CasinoColors.Win
                        } else {
                            Color.White.copy(alpha = 0.3f)
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                days.forEachIndexed { index, day ->
                    Text(
                        text = when {
                            day.rounds == 0 -> ""
                            index == days.lastIndex -> "今天"
                            index == 0 -> "7 天前"
                            else -> dayLabel(day.dayStart, nowMillis)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        color = Color.White.copy(alpha = 0.34f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun BarChunk(net: Int, maxAbs: Int, color: Color) {
    val ratio = (abs(net).toFloat() / maxAbs).coerceIn(0.06f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth(0.5f)
            .height((40f * ratio).dp)
            .background(color.copy(alpha = 0.8f), RoundedCornerShape(2.dp)),
    )
}

@Composable
private fun StreakCard(streaks: StreakSummary) {
    val current = streaks.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Text(
                text = "手气",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "最长连胜",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (streaks.longestWin == 0) "—" else "${streaks.longestWin} 局",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = CasinoColors.Win,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "最长连败",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (streaks.longestLoss == 0) "—" else "${streaks.longestLoss} 局",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = CasinoColors.Lose,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "当前",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = when {
                            current.length == 0 -> "—"
                            current.win -> "${current.length} 连胜"
                            else -> "${current.length} 连败"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            current.length == 0 -> Color.White.copy(alpha = 0.45f)
                            current.win -> CasinoColors.Win
                            else -> CasinoColors.Lose
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HighlightRow(best: LedgerEntry?, worst: LedgerEntry?, nowMillis: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HighlightCard(
            title = "最赚的一局",
            entry = best?.takeIf { it.net > 0 },
            tint = CasinoColors.Win,
            nowMillis = nowMillis,
            modifier = Modifier.weight(1f),
        )
        HighlightCard(
            title = "最惨的一局",
            entry = worst?.takeIf { it.net < 0 },
            tint = CasinoColors.Lose,
            nowMillis = nowMillis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun HighlightCard(
    title: String,
    entry: LedgerEntry?,
    tint: Color,
    nowMillis: Long,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = entry?.let { signedCoins(it.net) } ?: "—",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (entry == null) Color.White.copy(alpha = 0.35f) else tint,
            )
            Text(
                text = entry?.let { "${it.source.label} · ${roundTime(it.timeMillis, nowMillis)}" }
                    ?: "还没有记录",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VerdictCard(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CasinoColors.Gold.copy(alpha = 0.07f))
            .padding(horizontal = 13.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(34.dp)
                .background(CasinoColors.Gold.copy(alpha = 0.7f), RoundedCornerShape(1.dp)),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.78f),
        )
    }
}

/** 一局的记录时间；当天的只写时分，更早的补上日期。 */
private fun roundTime(millis: Long, nowMillis: Long): String {
    val calendar = Calendar.getInstance().apply { timeInMillis = millis }
    val clock = String.format(
        Locale.US,
        "%02d:%02d",
        calendar.get(Calendar.HOUR_OF_DAY),
        calendar.get(Calendar.MINUTE),
    )
    return if (startOfDay(millis) == startOfDay(nowMillis)) {
        clock
    } else {
        "${calendar.get(Calendar.MONTH) + 1}/${calendar.get(Calendar.DAY_OF_MONTH)} $clock"
    }
}
