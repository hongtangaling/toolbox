package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 五张牌一张一张亮出来，间隔短一点，不然发牌就等太久。 */
private const val VIDEO_POKER_DEAL_MS = 90L

/** 换牌要留一点悬念：钱当场结算，牌晚一点翻。 */
private const val VIDEO_POKER_DRAW_MS = 420L

private val SLOT_CARD_WIDTH = 56.dp
private val SLOT_CARD_HEIGHT = 82.dp

/**
 * 视频扑克：发五张牌，自己决定留哪几张，换牌后按牌型兑奖。
 *
 * 和桌上扑克不同，这里没有庄家，对手是赔率表。一局只结算一次，
 * 换牌时按净额入账——J 以上对子只退本钱，两对才开始赚。
 */
@Composable
internal fun VideoPokerScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var round by remember { mutableStateOf<VideoPokerRound?>(null) }
    var shownCount by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val current = round
    val holding = current != null && current.status == VideoPokerStatus.HOLDING && !busy
    val settled = current != null && current.status == VideoPokerStatus.SETTLED && !busy

    fun deal() {
        if (busy || stake !in 1..coins) return
        round = dealVideoPoker(stake)
        shownCount = 0
        busy = true
        scope.launch {
            repeat(5) {
                delay(VIDEO_POKER_DEAL_MS)
                shownCount += 1
            }
            delay(60)
            busy = false
        }
    }

    fun toggleHold(index: Int) {
        val snapshot = round ?: return
        // 判定必须在函数内部读状态：round / busy 是委托属性，取的是当前值；
        // 外面那个 val holding 只是组合时的快照，引用一旦被复用就会永远停在发牌前。
        if (snapshot.status != VideoPokerStatus.HOLDING || busy) return
        round = toggleVideoPokerHold(snapshot, index)
    }

    fun draw() {
        val snapshot = round ?: return
        // 同上：只认 round 与 busy 的当前值，不用组合期的快照。
        if (snapshot.status != VideoPokerStatus.HOLDING || busy) return
        val next = drawVideoPoker(snapshot)
        // 钱先算清，牌后亮：中途退出也不会少算。
        onCashDelta(next.net)
        busy = true
        scope.launch {
            delay(VIDEO_POKER_DRAW_MS)
            round = next
            busy = false
        }
    }

    fun resetTable() {
        if (busy) return
        round = null
        shownCount = 0
    }

    CasinoGameLayout(
        title = "视频扑克",
        subtitle = when {
            busy && current?.status == VideoPokerStatus.SETTLED -> "换牌中…"
            busy -> "发牌中…"
            current == null -> "发五张牌，自己决定留哪几张"
            settled -> current.resultText
            else -> "点牌标记保留，没标记的那几张会被换掉"
        },
        coins = coins,
        // 牌面固定在上方，换牌时不用滚回去看自己留了什么。
        pinnedContent = {
            VideoPokerTable(
                round = current,
                shownCount = shownCount,
                holding = holding,
                onToggle = ::toggleHold,
            )
        },
        bottomContent = {
            when {
                busy -> Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (current?.status == VideoPokerStatus.SETTLED) "换牌中…" else "发牌中…")
                }
                current == null -> Button(
                    onClick = ::deal,
                    enabled = stake in 1..coins,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (stake in 1..coins) {
                            "下注 $stake 金币 · 发牌"
                        } else {
                            "金币不足，回农场收一轮"
                        },
                    )
                }
                current.status == VideoPokerStatus.HOLDING -> Button(
                    onClick = ::draw,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when (current.drawCount) {
                            0 -> "保留全部 · 摊牌"
                            5 -> "换 5 张"
                            else -> "换 ${current.drawCount} 张"
                        },
                    )
                }
                else -> Button(onClick = ::resetTable, modifier = Modifier.fillMaxWidth()) {
                    Text("再来一局")
                }
            }
        },
    ) {
        if (settled) {
            CasinoResultBanner(
                title = when {
                    current.net > 0 -> "本局 +${current.net} 金币"
                    current.net < 0 -> "本局 ${current.net} 金币"
                    else -> "本局退回本金"
                },
                detail = current.resultText,
                tone = when {
                    current.net > 0 -> CasinoColors.Win
                    current.net < 0 -> CasinoColors.Lose
                    else -> CasinoColors.Push
                },
            )
        }

        // 没发牌先不摆赔率表：这一屏让给注额选择，玩家不用滚一下才能改注。
        if (current != null) {
            PayoutBoard(
                hand = if (settled) current.hand else null,
                stake = stake,
            )
        }

        if (current == null || settled) {
            CasinoBetSelector(
                coins = coins,
                stake = stake,
                onStake = { stake = it },
                enabled = !busy,
            )
        }

        if (holding) {
            RuleNote("点牌或它下面的按钮标记要留下的牌；没标记的会被换掉，换牌只有一次机会。")
        }

        RuleNote(
            "按 9/6 Jacks or Better 结算：J 以上对子只退回本钱，两对 2 倍、三条 3 倍、" +
                "顺子 4 倍、同花 6 倍、葫芦 9 倍、四条 25 倍、同花顺 50 倍、皇家同花顺 250 倍。" +
                "一对 10 以下不赔。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

/** 牌桌：五张牌、保留标记和底下的牌型提示。 */
@Composable
private fun VideoPokerTable(
    round: VideoPokerRound?,
    shownCount: Int,
    holding: Boolean,
    onToggle: (Int) -> Unit,
) {
    FeltPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "VIDEO POKER · 视频扑克",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = CasinoColors.Gold.copy(alpha = 0.72f),
                letterSpacing = 1.6.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (round == null) "未下注" else "押 ${round.stake}",
                style = MaterialTheme.typography.labelSmall,
                color = CasinoColors.Gold,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(5) { index ->
                val card = round?.cards?.getOrNull(index)
                val visible = round != null && index < shownCount && card != null
                val held = round != null && index in round.held
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (visible) {
                        PlayingCardView(
                            card = card,
                            modifier = Modifier.clickable(enabled = holding) { onToggle(index) },
                            width = SLOT_CARD_WIDTH,
                            height = SLOT_CARD_HEIGHT,
                        )
                    } else {
                        EmptyCardSlot()
                    }
                    Spacer(Modifier.height(5.dp))
                    HoldBadge(
                        held = held,
                        enabled = holding,
                        onClick = { onToggle(index) },
                    )
                }
            }
        }

        VideoPokerHandRow(round = round)
    }
}

/** 还没发到的牌位，用浅色描边占住，免得五张牌的位置一局一跳。 */
@Composable
private fun EmptyCardSlot() {
    Surface(
        modifier = Modifier
            .width(SLOT_CARD_WIDTH)
            .height(SLOT_CARD_HEIGHT),
        shape = RoundedCornerShape(8.dp),
        color = Color.White.copy(alpha = 0.04f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
    ) {}
}

/** 保留标记：亮起来就是留下，暗着就是换掉。 */
@Composable
private fun HoldBadge(held: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        color = if (held) CasinoColors.Gold else Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (held) CasinoColors.Gold else Color.White.copy(alpha = if (enabled) 0.24f else 0.1f),
        ),
    ) {
        Text(
            text = if (held) "保留" else "换掉",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (held) FontWeight.SemiBold else FontWeight.Normal,
            color = if (held) {
                Color(0xFF1A1208)
            } else {
                Color.White.copy(alpha = if (enabled) 0.55f else 0.28f)
            },
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

/** 牌桌下方的一行：当前牌型、还要换几张、本局结果。 */
@Composable
private fun VideoPokerHandRow(round: VideoPokerRound?) {
    val settled = round?.status == VideoPokerStatus.SETTLED
    val tone = when {
        !settled -> CasinoColors.Gold
        round == null -> CasinoColors.Push
        round.net > 0 -> CasinoColors.Win
        round.net < 0 -> CasinoColors.Lose
        else -> CasinoColors.Push
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = when {
                round == null -> "等待下注"
                settled -> round.hand.label
                else -> "牌型：${round.hand.label}"
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = tone,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = when {
                round == null -> ""
                // 结算后这里只报净额，牌型说明在结果横幅里。
                settled -> when {
                    round.net > 0 -> "本局 +${round.net}"
                    round.net < 0 -> "本局 ${round.net}"
                    else -> "退回本金"
                }
                round.drawCount == 0 -> "五张全留，直接摊牌"
                else -> "还要换 ${round.drawCount} 张"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 赔率表：九行排成两列，一屏就能看全；结算后把命中的那一行点亮。 */
@Composable
private fun PayoutBoard(hand: VideoPokerHand?, stake: Int) {
    val rows = VIDEO_POKER_PAYOUTS
    val half = (rows.size + 1) / 2
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "赔率表",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "押 $stake",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    rows.take(half).forEach { PayoutRow(it, it == hand, stake) }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    rows.drop(half).forEach { PayoutRow(it, it == hand, stake) }
                }
            }
        }
    }
}

@Composable
private fun PayoutRow(entry: VideoPokerHand, hit: Boolean, stake: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = entry.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (hit) FontWeight.SemiBold else FontWeight.Normal,
            color = if (hit) {
                CasinoColors.Gold
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
            },
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${entry.multiplier}×",
            style = MaterialTheme.typography.labelSmall,
            color = if (hit) {
                CasinoColors.Gold
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = shortCoins(stake * entry.multiplier),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (hit) FontWeight.SemiBold else FontWeight.Normal,
            color = if (hit) {
                CasinoColors.Gold
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            },
            textAlign = TextAlign.End,
            modifier = Modifier.width(38.dp),
        )
    }
}

/** 赔率表里的金额：大数字缩写，行宽才稳。 */
internal fun shortCoins(amount: Int): String = when {
    amount >= 10_000_000 -> "${amount / 1_000_000}M"
    amount >= 1_000_000 -> {
        val million = amount / 1_000_000
        val rest = (amount % 1_000_000) / 100_000
        if (rest == 0) "${million}M" else "$million.${rest}M"
    }
    amount >= 10_000 -> {
        val thousand = amount / 1_000
        val rest = (amount % 1_000) / 100
        if (rest == 0) "${thousand}K" else "$thousand.${rest}K"
    }
    else -> amount.toString()
}
