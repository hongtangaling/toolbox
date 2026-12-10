package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

private val TABLE_CARD_WIDTH = 44.dp
private val TABLE_CARD_HEIGHT = 66.dp
private const val DEAL_INTERVAL_MS = 260L
private const val SETTLE_INTERVAL_MS = 420L

internal enum class BlackjackOutcome { WIN, LOSE, PUSH, BLACKJACK }

internal enum class BlackjackStatus { PLAYER, SETTLED }

internal data class BlackjackRound(
    val playerCards: List<PlayingCard>,
    val dealerCards: List<PlayingCard>,
    val deck: List<PlayingCard>,
    val baseStake: Int,
    /** 加倍后是底注的两倍，已经包含在玩家已扣的金币里。 */
    val stake: Int,
    val status: BlackjackStatus,
    val outcome: BlackjackOutcome? = null,
    /** 含本金的返还；输时为 0。 */
    val payout: Int = 0,
    val resultText: String = "",
) {
    val playerTotal: Int get() = blackjackValue(playerCards)
    val dealerTotal: Int get() = blackjackValue(dealerCards)
    val net: Int get() = payout - stake
    val canDouble: Boolean
        get() = status == BlackjackStatus.PLAYER && playerCards.size == 2
}

private fun finishBlackjack(
    playerCards: List<PlayingCard>,
    dealerCards: List<PlayingCard>,
    deck: List<PlayingCard>,
    baseStake: Int,
    stake: Int,
): BlackjackRound {
    var dealer = dealerCards
    var remaining = deck
    while (blackjackValue(dealer) < 17) {
        if (remaining.isEmpty()) remaining = buildShoe(6)
        dealer = dealer + remaining.first()
        remaining = remaining.drop(1)
    }

    val playerTotal = blackjackValue(playerCards)
    val dealerTotal = blackjackValue(dealer)
    val outcome = when {
        playerTotal > 21 -> BlackjackOutcome.LOSE
        dealerTotal > 21 -> BlackjackOutcome.WIN
        playerTotal > dealerTotal -> BlackjackOutcome.WIN
        playerTotal < dealerTotal -> BlackjackOutcome.LOSE
        else -> BlackjackOutcome.PUSH
    }
    val payout = when (outcome) {
        BlackjackOutcome.WIN -> stake * 2
        BlackjackOutcome.PUSH -> stake
        else -> 0
    }
    val text = when (outcome) {
        BlackjackOutcome.WIN -> "闲 $playerTotal 点胜过庄 $dealerTotal 点"
        BlackjackOutcome.LOSE ->
            if (playerTotal > 21) "爆牌，闲 $playerTotal 点"
            else "闲 $playerTotal 点不敌庄 $dealerTotal 点"
        BlackjackOutcome.PUSH -> "双方都是 $playerTotal 点，退回本金"
        BlackjackOutcome.BLACKJACK -> "黑杰克，按 3:2 赔付"
    }
    return BlackjackRound(
        playerCards = playerCards,
        dealerCards = dealer,
        deck = remaining,
        baseStake = baseStake,
        stake = stake,
        status = BlackjackStatus.SETTLED,
        outcome = outcome,
        payout = payout,
        resultText = text,
    )
}

/** 发一局 21 点；双方起手黑杰克会立即结算。 */
internal fun dealBlackjack(
    stake: Int,
    random: Random = Random.Default,
    forcedDeck: List<PlayingCard>? = null,
): BlackjackRound {
    require(stake > 0) { "下注金额必须大于 0" }
    val deck = forcedDeck ?: buildShoe(6, random)
    require(deck.size >= 4) { "21 点至少需要四张牌" }
    val player = listOf(deck[0], deck[2])
    val dealer = listOf(deck[1], deck[3])
    val remaining = deck.drop(4)
    val playerBlackjack = isBlackjack(player)
    val dealerBlackjack = isBlackjack(dealer)

    if (playerBlackjack || dealerBlackjack) {
        val outcome = when {
            playerBlackjack && dealerBlackjack -> BlackjackOutcome.PUSH
            playerBlackjack -> BlackjackOutcome.BLACKJACK
            else -> BlackjackOutcome.LOSE
        }
        val payout = when (outcome) {
            BlackjackOutcome.BLACKJACK -> stake + stake * 3 / 2
            BlackjackOutcome.PUSH -> stake
            else -> 0
        }
        val text = when (outcome) {
            BlackjackOutcome.BLACKJACK -> "起手黑杰克，按 3:2 赔付"
            BlackjackOutcome.PUSH -> "双方都是黑杰克，退回本金"
            else -> "庄家起手黑杰克，本局失利"
        }
        return BlackjackRound(
            playerCards = player,
            dealerCards = dealer,
            deck = remaining,
            baseStake = stake,
            stake = stake,
            status = BlackjackStatus.SETTLED,
            outcome = outcome,
            payout = payout,
            resultText = text,
        )
    }

    return BlackjackRound(
        playerCards = player,
        dealerCards = dealer,
        deck = remaining,
        baseStake = stake,
        stake = stake,
        status = BlackjackStatus.PLAYER,
        resultText = "选择要牌、停牌或加倍",
    )
}

internal fun hitBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (round.status != BlackjackStatus.PLAYER) return round
    val deck = if (round.deck.isEmpty()) buildShoe(6, random) else round.deck
    val player = round.playerCards + deck.first()
    val remaining = deck.drop(1)
    val total = blackjackValue(player)
    return when {
        total > 21 -> round.copy(
            playerCards = player,
            deck = remaining,
            status = BlackjackStatus.SETTLED,
            outcome = BlackjackOutcome.LOSE,
            payout = 0,
            resultText = "爆牌，闲 $total 点",
        )
        total == 21 -> finishBlackjack(
            player,
            round.dealerCards,
            remaining,
            round.baseStake,
            round.stake,
        )
        else -> round.copy(playerCards = player, deck = remaining)
    }
}

internal fun standBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (round.status != BlackjackStatus.PLAYER) return round
    val deck = if (round.deck.isEmpty()) buildShoe(6, random) else round.deck
    return finishBlackjack(
        round.playerCards,
        round.dealerCards,
        deck,
        round.baseStake,
        round.stake,
    )
}

/** 加倍：只能在前两张牌时使用，额外扣一份底注后只补一张牌。 */
internal fun doubleBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (!round.canDouble) return round
    val deck = if (round.deck.isEmpty()) buildShoe(6, random) else round.deck
    val player = round.playerCards + deck.first()
    val remaining = deck.drop(1)
    val total = blackjackValue(player)
    return if (total > 21) {
        round.copy(
            playerCards = player,
            deck = remaining,
            stake = round.baseStake * 2,
            status = BlackjackStatus.SETTLED,
            outcome = BlackjackOutcome.LOSE,
            payout = 0,
            resultText = "加倍后爆牌，闲 $total 点",
        )
    } else {
        finishBlackjack(
            player,
            round.dealerCards,
            remaining,
            round.baseStake,
            round.baseStake * 2,
        )
    }
}

/**
 * 21 点：庄家在上、闲家在下，按真实牌桌顺序逐张发牌。
 *
 * 金币在点击的瞬间结算，发牌与庄家翻牌的动画只负责展示，
 * 中途退出也不会漏算或重复计算。
 */
@Composable
internal fun BlackjackScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var round by remember { mutableStateOf<BlackjackRound?>(null) }
    var shownPlayer by remember { mutableIntStateOf(0) }
    var shownDealer by remember { mutableIntStateOf(0) }
    var holeRevealed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val current = round
    val playerVisible = current?.playerCards?.take(shownPlayer).orEmpty()
    val dealerVisible = current?.dealerCards?.take(shownDealer).orEmpty()
    val settled = current?.status == BlackjackStatus.SETTLED && !busy
    val playerTurn = current != null && current.status == BlackjackStatus.PLAYER && !busy
    // 下注后到本局结束前，牌桌上的筹码始终是本局真正押上的金额（加倍后为两倍）。
    val tableStake =
        if (current != null && (current.status == BlackjackStatus.PLAYER || busy)) {
            current.stake
        } else {
            stake
        }

    fun startRound() {
        if (stake !in 1..coins || busy) return
        val next = dealBlackjack(stake, Random.Default)
        onCashDelta(-stake)
        if (next.status == BlackjackStatus.SETTLED) onCashDelta(next.payout)
        round = next
        shownPlayer = 0
        shownDealer = 0
        holeRevealed = false
        busy = true
        scope.launch {
            delay(240)
            // 真实顺序：闲、庄、闲、庄，各发一张。
            shownPlayer = 1
            delay(DEAL_INTERVAL_MS)
            shownDealer = 1
            delay(DEAL_INTERVAL_MS)
            shownPlayer = 2
            delay(DEAL_INTERVAL_MS)
            shownDealer = 2
            delay(DEAL_INTERVAL_MS)
            if (next.status == BlackjackStatus.SETTLED) {
                // 起手黑杰克，直接翻开暗牌展示结果。
                holeRevealed = true
                delay(460)
            }
            busy = false
        }
    }

    fun hit() {
        val snapshot = round ?: return
        if (busy || snapshot.status != BlackjackStatus.PLAYER) return
        val next = hitBlackjack(snapshot, Random.Default)
        round = next
        shownPlayer = next.playerCards.size
        busy = true
        scope.launch {
            delay(460)
            if (next.status == BlackjackStatus.SETTLED) {
                // 爆牌或补到 21 点：翻开暗牌，再逐张补庄家。
                holeRevealed = true
                delay(460)
                while (shownDealer < next.dealerCards.size) {
                    shownDealer += 1
                    delay(SETTLE_INTERVAL_MS)
                }
                delay(120)
            }
            busy = false
        }
    }

    fun stand() {
        val snapshot = round ?: return
        if (busy || snapshot.status != BlackjackStatus.PLAYER) return
        val next = standBlackjack(snapshot, Random.Default)
        onCashDelta(next.payout)
        round = next
        holeRevealed = true
        busy = true
        scope.launch {
            delay(460)
            while (shownDealer < next.dealerCards.size) {
                shownDealer += 1
                delay(SETTLE_INTERVAL_MS)
            }
            delay(120)
            busy = false
        }
    }

    fun double() {
        val snapshot = round ?: return
        if (busy || !snapshot.canDouble || coins < snapshot.baseStake) return
        onCashDelta(-snapshot.baseStake)
        val next = doubleBlackjack(snapshot, Random.Default)
        onCashDelta(next.payout)
        round = next
        shownPlayer = next.playerCards.size
        holeRevealed = true
        busy = true
        scope.launch {
            delay(460)
            while (shownDealer < next.dealerCards.size) {
                shownDealer += 1
                delay(SETTLE_INTERVAL_MS)
            }
            delay(120)
            busy = false
        }
    }

    fun resetTable() {
        if (busy) return
        round = null
        shownPlayer = 0
        shownDealer = 0
        holeRevealed = false
    }

    CasinoGameLayout(
        title = "21 点",
        subtitle = when {
            busy -> if (current?.status == BlackjackStatus.SETTLED) {
                "庄家正在翻牌…"
            } else {
                "庄家正在发牌…"
            }
            settled ->
                "上一局：${blackjackOutcomeLabel(current.outcome)} · " +
                    "闲 ${current.playerTotal} : 庄 ${current.dealerTotal}"
            playerTurn -> "要牌、停牌或加倍"
            else -> "牌面尽量接近 21 点，但不能爆牌"
        },
        coins = coins,
        // 牌桌固定在顶部，逐张发牌和庄家翻牌始终可见。
        pinnedContent = {
            BlackjackTable(
                round = current,
                playerCards = playerVisible,
                dealerCards = dealerVisible,
                holeRevealed = holeRevealed,
                stake = tableStake,
                busy = busy,
                settled = settled,
            )
        },
        bottomContent = {
            when {
                busy -> Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (current?.status == BlackjackStatus.SETTLED) {
                            "庄家翻牌中…"
                        } else {
                            "发牌中…"
                        },
                    )
                }
                current == null -> Button(
                    onClick = ::startRound,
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
                current.status == BlackjackStatus.PLAYER -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = ::hit, modifier = Modifier.weight(1f)) {
                        Text("要牌")
                    }
                    OutlinedButton(onClick = ::stand, modifier = Modifier.weight(1f)) {
                        Text("停牌")
                    }
                    OutlinedButton(
                        onClick = ::double,
                        enabled = current.canDouble && coins >= current.baseStake,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("加倍")
                    }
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

        if (current == null || settled) {
            CasinoBetSelector(
                coins = coins,
                stake = stake,
                onStake = { stake = it },
                enabled = !busy,
            )
        }

        if (playerTurn) {
            RuleNote("加倍会再扣一份底注，之后只补一张牌。")
        }

        RuleNote(
            "规则：A 可算 1 或 11，J/Q/K 算 10 点；闲家爆牌立即输，庄家 17 点停牌；" +
                "起手黑杰克按 3:2 赔付。纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

private data class ShownCard(val card: PlayingCard, val faceUp: Boolean)

private fun blackjackOutcomeLabel(outcome: BlackjackOutcome?): String = when (outcome) {
    BlackjackOutcome.BLACKJACK -> "黑杰克"
    BlackjackOutcome.WIN -> "闲赢"
    BlackjackOutcome.LOSE -> "庄赢"
    BlackjackOutcome.PUSH -> "和局"
    null -> ""
}

/** 牌桌：牌靴、庄家/闲家两手牌和庄家的口令。 */
@Composable
private fun BlackjackTable(
    round: BlackjackRound?,
    playerCards: List<PlayingCard>,
    dealerCards: List<PlayingCard>,
    holeRevealed: Boolean,
    stake: Int,
    busy: Boolean,
    settled: Boolean,
) {
    val outcome = if (settled) round?.outcome else null
    val playerHighlighted =
        outcome == BlackjackOutcome.WIN || outcome == BlackjackOutcome.BLACKJACK
    val dealerHighlighted = outcome == BlackjackOutcome.LOSE
    // 暗牌没翻开前只公开明牌点数，和真实牌桌一致。
    val dealerTotal = when {
        dealerCards.isEmpty() -> null
        !holeRevealed -> "明牌 ${cardValueLabel(dealerCards.first())}"
        else -> blackjackTotalLabel(dealerCards)
    }
    val playerTotal = if (playerCards.isEmpty()) null else blackjackTotalLabel(playerCards)

    FeltPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "BLACKJACK · 21 点",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = CasinoColors.Gold.copy(alpha = 0.72f),
                letterSpacing = 1.6.sp,
            )
            Spacer(Modifier.weight(1f))
            CardShoe()
        }

        // 庄家在上、闲家在下，和赌场牌桌的视角一致。
        BlackjackSeat(
            label = "庄家",
            english = "DEALER",
            total = dealerTotal,
            accent = CasinoColors.Dealer,
            cards = dealerCards.mapIndexed { index, card ->
                ShownCard(card, faceUp = index != 1 || holeRevealed)
            },
            highlighted = dealerHighlighted,
        )

        BlackjackCallRow(
            round = round,
            stake = stake,
            busy = busy,
            settled = settled,
        )

        BlackjackSeat(
            label = "闲家",
            english = "PLAYER",
            total = playerTotal,
            accent = CasinoColors.Player,
            cards = playerCards.map { ShownCard(it, faceUp = true) },
            highlighted = playerHighlighted,
        )
    }
}

@Composable
private fun BlackjackSeat(
    label: String,
    english: String,
    total: String?,
    accent: Color,
    cards: List<ShownCard>,
    highlighted: Boolean,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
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
                            text = total,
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
                cards.forEach { shown ->
                    FlippingPlayingCard(
                        card = shown.card,
                        faceUp = shown.faceUp,
                        width = TABLE_CARD_WIDTH,
                        height = TABLE_CARD_HEIGHT,
                    )
                }
                // 至少两张牌的位置，发牌时牌桌不会左右跳动。
                repeat((2 - cards.size).coerceAtLeast(0)) {
                    TableCardPlaceholder(
                        width = TABLE_CARD_WIDTH,
                        height = TABLE_CARD_HEIGHT,
                    )
                }
            }
        }
    }
}

/** 庄家口令：下注、发牌中、闲家行动或开奖结果。 */
@Composable
private fun BlackjackCallRow(
    round: BlackjackRound?,
    stake: Int,
    busy: Boolean,
    settled: Boolean,
) {
    val outcome = round?.outcome
    val title: String
    val english: String
    val tone: Color
    when {
        busy -> {
            title = "发牌中"
            english = "DEALING"
            tone = CasinoColors.Gold
        }
        settled && outcome != null -> {
            title = blackjackOutcomeLabel(outcome)
            english = when (outcome) {
                BlackjackOutcome.BLACKJACK -> "BLACKJACK!"
                BlackjackOutcome.WIN -> "YOU WIN"
                BlackjackOutcome.LOSE -> "DEALER WINS"
                BlackjackOutcome.PUSH -> "PUSH"
            }
            tone = when (outcome) {
                BlackjackOutcome.BLACKJACK -> CasinoColors.Gold
                BlackjackOutcome.WIN -> CasinoColors.Win
                BlackjackOutcome.LOSE -> CasinoColors.Lose
                BlackjackOutcome.PUSH -> CasinoColors.Push
            }
        }
        round?.status == BlackjackStatus.PLAYER -> {
            title = "闲家行动"
            english = "YOUR MOVE"
            tone = CasinoColors.Gold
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
        Spacer(Modifier.width(10.dp))
        CasinoChipStack(stake)
        Spacer(Modifier.width(10.dp))
        Column(
            modifier = Modifier.padding(horizontal = 4.dp),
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
            if (settled && round != null) {
                Text(
                    text = when {
                        round.net > 0 -> "本局 +${round.net} 金币"
                        round.net < 0 -> "本局 ${round.net} 金币"
                        else -> "本局退回本金"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        round.net > 0 -> CasinoColors.Win
                        round.net < 0 -> CasinoColors.Lose
                        else -> CasinoColors.Push
                    },
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = CasinoColors.Gold.copy(alpha = 0.16f),
        )
    }
}

private fun cardValueLabel(card: PlayingCard): String =
    if (card.rank == 1) "11/1" else minOf(card.rank, 10).toString()

private fun blackjackTotalLabel(cards: List<PlayingCard>): String {
    val total = blackjackValue(cards)
    return if (total > 21) "$total 点 · 爆" else "$total 点"
}