package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
/** 分牌后牌变多，用小一号的牌面，三手也能塞进固定牌桌。 */
private val SPLIT_CARD_WIDTH = 34.dp
private val SPLIT_CARD_HEIGHT = 51.dp
private const val DEAL_INTERVAL_MS = 260L
private const val SETTLE_INTERVAL_MS = 420L

/** 最多拆成三手：手机屏幕上再多一手，牌桌就会挤掉下注区。 */
internal const val MAX_BLACKJACK_HANDS = 3

internal enum class BlackjackOutcome { WIN, LOSE, PUSH, BLACKJACK }

/** 一局内的阶段：庄家明牌 A 时先问保险，之后才是闲家行动，最后结算。 */
internal enum class BlackjackStatus { INSURANCE, PLAYER, SETTLED }

internal enum class BlackjackHandStatus { ACTIVE, STANDING, SETTLED }

/**
 * 一手牌。分牌后同时进行多手，每手各自押注、各自结算。
 *
 * [stake] 是该手真正押上的金额（加倍后为底注两倍）；
 * [payout] 是含本金的返还，输时为 0。
 */
internal data class BlackjackHand(
    val cards: List<PlayingCard>,
    val stake: Int,
    val doubled: Boolean = false,
    /** 由分牌产生；分牌得来的 21 点按普通 21 点算，不再享受 3:2。 */
    val fromSplit: Boolean = false,
    /** A 分牌后每手只补一张，不能再要牌。 */
    val splitAces: Boolean = false,
    val status: BlackjackHandStatus = BlackjackHandStatus.ACTIVE,
    val outcome: BlackjackOutcome? = null,
    val payout: Int = 0,
) {
    val total: Int get() = blackjackValue(cards)
    val busted: Boolean get() = total > 21
    /** 起手两张凑成 21 点；分牌得来的不算黑杰克。 */
    val natural: Boolean get() = !fromSplit && isBlackjack(cards)
    val net: Int get() = payout - stake
    val canHit: Boolean
        get() = status == BlackjackHandStatus.ACTIVE &&
            !splitAces &&
            !busted &&
            total < 21
    val canDouble: Boolean
        get() = status == BlackjackHandStatus.ACTIVE &&
            cards.size == 2 &&
            !splitAces &&
            !busted
}

internal data class BlackjackRound(
    val hands: List<BlackjackHand>,
    val activeHand: Int,
    val dealerCards: List<PlayingCard>,
    val deck: List<PlayingCard>,
    val baseStake: Int,
    val status: BlackjackStatus,
    /** 为保险押上的金额，没买时为 0。 */
    val insuranceStake: Int = 0,
    val insurancePayout: Int = 0,
    val resultText: String = "",
) {
    val dealerTotal: Int get() = blackjackValue(dealerCards)
    val dealerNatural: Boolean get() = isBlackjack(dealerCards)
    val active: BlackjackHand? get() = hands.getOrNull(activeHand)
    /** 本局全部押注，含保险与分牌多出的手。 */
    val stake: Int get() = hands.sumOf { it.stake } + insuranceStake
    val payout: Int get() = hands.sumOf { it.payout } + insurancePayout
    val net: Int get() = payout - stake
    val canSplit: Boolean
        get() {
            if (status != BlackjackStatus.PLAYER) return false
            if (hands.size >= MAX_BLACKJACK_HANDS) return false
            val hand = active ?: return false
            return hand.cards.size == 2 &&
                hand.status == BlackjackHandStatus.ACTIVE &&
                splitRank(hand.cards[0]) == splitRank(hand.cards[1])
        }
    val canDouble: Boolean
        get() = status == BlackjackStatus.PLAYER && active?.canDouble == true
    val canInsure: Boolean
        get() = status == BlackjackStatus.INSURANCE && baseStake >= 2
}

/** 分牌要按牌面点数比，而不是按总点数：8 与 6 的总和也是偶数，却分不了。 */
private fun splitRank(card: PlayingCard): Int = minOf(card.rank, 10)

/** 从牌靴取一张；牌不够就续一副。 */
private fun drawCard(
    deck: List<PlayingCard>,
    random: Random,
): Pair<PlayingCard, List<PlayingCard>> {
    val shoe = if (deck.isEmpty()) buildShoe(6, random) else deck
    return shoe.first() to shoe.drop(1)
}

/** 当前手定局后切到下一手；所有手都定局才让庄家补牌并逐手结算。 */
private fun advance(round: BlackjackRound, random: Random): BlackjackRound {
    if (round.hands[round.activeHand].status == BlackjackHandStatus.ACTIVE) return round
    val next = round.hands.indexOfFirst { it.status == BlackjackHandStatus.ACTIVE }
    if (next >= 0) return round.copy(activeHand = next)
    return settleRound(round, random)
}

private fun settleRound(round: BlackjackRound, random: Random): BlackjackRound {
    var dealer = round.dealerCards
    var deck = round.deck
    // 闲家全部爆牌时庄家不补牌，和真实牌桌一致。
    if (round.hands.any { !it.busted }) {
        while (blackjackValue(dealer) < 17) {
            val (card, rest) = drawCard(deck, random)
            dealer = dealer + card
            deck = rest
        }
    }
    val dealerTotal = blackjackValue(dealer)
    val hands = round.hands.map { settleHand(it, dealerTotal) }
    return round.copy(
        hands = hands,
        dealerCards = dealer,
        deck = deck,
        status = BlackjackStatus.SETTLED,
        resultText = settleText(hands, dealerTotal),
    )
}

private fun settleHand(hand: BlackjackHand, dealerTotal: Int): BlackjackHand {
    if (hand.busted) {
        return hand.copy(
            status = BlackjackHandStatus.SETTLED,
            outcome = BlackjackOutcome.LOSE,
            payout = 0,
        )
    }
    val outcome = when {
        dealerTotal > 21 -> BlackjackOutcome.WIN
        hand.total > dealerTotal -> BlackjackOutcome.WIN
        hand.total < dealerTotal -> BlackjackOutcome.LOSE
        else -> BlackjackOutcome.PUSH
    }
    val payout = when (outcome) {
        BlackjackOutcome.WIN -> hand.stake * 2
        BlackjackOutcome.PUSH -> hand.stake
        else -> 0
    }
    return hand.copy(
        status = BlackjackHandStatus.SETTLED,
        outcome = outcome,
        payout = payout,
    )
}

private fun settleText(hands: List<BlackjackHand>, dealerTotal: Int): String {
    val hand = hands.singleOrNull()
    if (hand != null) {
        return when (hand.outcome) {
            BlackjackOutcome.WIN -> "闲 ${hand.total} 点胜过庄家 $dealerTotal 点"
            BlackjackOutcome.LOSE ->
                if (hand.busted) "爆牌，闲 ${hand.total} 点" else "闲 ${hand.total} 点不敌庄家 $dealerTotal 点"
            BlackjackOutcome.PUSH -> "双方都是 ${hand.total} 点，退回本金"
            else -> "庄家 $dealerTotal 点"
        }
    }
    val wins = hands.count { it.outcome == BlackjackOutcome.WIN }
    val pushes = hands.count { it.outcome == BlackjackOutcome.PUSH }
    val losses = hands.count { it.outcome == BlackjackOutcome.LOSE }
    val parts = listOfNotNull(
        if (wins > 0) "$wins 手赢" else null,
        if (pushes > 0) "$pushes 手和" else null,
        if (losses > 0) "$losses 手输" else null,
    )
    val dealerPart = if (dealerTotal > 21) "庄家 $dealerTotal 点爆牌" else "庄家 $dealerTotal 点"
    return "$dealerPart，${parts.joinToString("、")}"
}

/**
 * 发一局 21 点。双方起手黑杰克会立即结算；
 * 庄家明牌 A 时先进入保险阶段，其余情况直接由闲家行动。
 */
internal fun dealBlackjack(
    stake: Int,
    random: Random = Random.Default,
    forcedDeck: List<PlayingCard>? = null,
): BlackjackRound {
    require(stake > 0) { "下注金额必须大于 0" }
    val deck = forcedDeck ?: buildShoe(6, random)
    require(deck.size >= 4) { "21 点至少需要四张牌" }
    val hand = BlackjackHand(cards = listOf(deck[0], deck[2]), stake = stake)
    val dealer = listOf(deck[1], deck[3])
    val remaining = deck.drop(4)

    // 闲家起手黑杰克直接结算，庄家是不是黑杰克只决定和局还是 3:2。
    if (hand.natural) {
        val outcome = if (isBlackjack(dealer)) BlackjackOutcome.PUSH else BlackjackOutcome.BLACKJACK
        val payout = if (outcome == BlackjackOutcome.BLACKJACK) {
            stake + stake * 3 / 2
        } else {
            stake
        }
        val text = if (outcome == BlackjackOutcome.BLACKJACK) {
            "起手黑杰克，按 3:2 赔付"
        } else {
            "双方都是黑杰克，退回本金"
        }
        return BlackjackRound(
            hands = listOf(
                hand.copy(
                    status = BlackjackHandStatus.SETTLED,
                    outcome = outcome,
                    payout = payout,
                ),
            ),
            activeHand = 0,
            dealerCards = dealer,
            deck = remaining,
            baseStake = stake,
            status = BlackjackStatus.SETTLED,
            resultText = text,
        )
    }

    // 庄家明牌 A：先问保险，暗牌此时可能已经是黑杰克，等玩家决定后再翻。
    if (dealer.first().rank == 1) {
        return BlackjackRound(
            hands = listOf(hand),
            activeHand = 0,
            dealerCards = dealer,
            deck = remaining,
            baseStake = stake,
            status = BlackjackStatus.INSURANCE,
            resultText = "庄家明牌 A，可以先买保险",
        )
    }

    // 庄家 10 点明牌 + A 暗牌：玩家看不到 A，按真实牌桌直接结算。
    if (isBlackjack(dealer)) {
        return BlackjackRound(
            hands = listOf(
                hand.copy(
                    status = BlackjackHandStatus.SETTLED,
                    outcome = BlackjackOutcome.LOSE,
                    payout = 0,
                ),
            ),
            activeHand = 0,
            dealerCards = dealer,
            deck = remaining,
            baseStake = stake,
            status = BlackjackStatus.SETTLED,
            resultText = "庄家起手黑杰克，本局失利",
        )
    }

    return BlackjackRound(
        hands = listOf(hand),
        activeHand = 0,
        dealerCards = dealer,
        deck = remaining,
        baseStake = stake,
        status = BlackjackStatus.PLAYER,
        resultText = "选择要牌、停牌、加倍或分牌",
    )
}

/**
 * 保险：押上底注的一半，庄家真是黑杰克时按 2:1 赔付，否则保险输掉。
 * 买或不买都会离开保险阶段：庄家黑杰克就直接结算，否则由闲家行动。
 */
internal fun takeInsurance(round: BlackjackRound, accept: Boolean): BlackjackRound {
    if (round.status != BlackjackStatus.INSURANCE) return round
    val insurance = if (accept) round.baseStake / 2 else 0
    if (round.dealerNatural) {
        return round.copy(
            hands = round.hands.map {
                it.copy(
                    status = BlackjackHandStatus.SETTLED,
                    outcome = BlackjackOutcome.LOSE,
                    payout = 0,
                )
            },
            status = BlackjackStatus.SETTLED,
            insuranceStake = insurance,
            insurancePayout = insurance * 3,
            resultText = if (insurance > 0) {
                "庄家黑杰克，保险按 2:1 赔付"
            } else {
                "庄家黑杰克，本局失利"
            },
        )
    }
    return round.copy(
        status = BlackjackStatus.PLAYER,
        insuranceStake = insurance,
        insurancePayout = 0,
        resultText = if (insurance > 0) "庄家不是黑杰克，保险输掉" else "没买保险",
    )
}

internal fun hitBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (round.status != BlackjackStatus.PLAYER) return round
    val index = round.activeHand
    val hand = round.hands.getOrNull(index) ?: return round
    if (!hand.canHit) return round
    val (card, rest) = drawCard(round.deck, random)
    val next = hand.copy(cards = hand.cards + card)
    val updated = when {
        next.busted -> next.copy(
            status = BlackjackHandStatus.SETTLED,
            outcome = BlackjackOutcome.LOSE,
            payout = 0,
        )
        next.total == 21 -> next.copy(status = BlackjackHandStatus.STANDING)
        else -> next
    }
    val hands = round.hands.toMutableList().also { it[index] = updated }
    return advance(round.copy(hands = hands, deck = rest), random)
}

internal fun standBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (round.status != BlackjackStatus.PLAYER) return round
    val index = round.activeHand
    val hand = round.hands.getOrNull(index) ?: return round
    if (hand.status != BlackjackHandStatus.ACTIVE) return round
    val hands = round.hands.toMutableList().also {
        it[index] = hand.copy(status = BlackjackHandStatus.STANDING)
    }
    return advance(round.copy(hands = hands), random)
}

/** 加倍：只在前两张牌时可用，加一份底注后只补一张，随后该手停牌。 */
internal fun doubleBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (!round.canDouble) return round
    val index = round.activeHand
    val hand = round.hands[index]
    val (card, rest) = drawCard(round.deck, random)
    val next = hand.copy(
        cards = hand.cards + card,
        stake = round.baseStake * 2,
        doubled = true,
    )
    val updated = when {
        next.busted -> next.copy(
            status = BlackjackHandStatus.SETTLED,
            outcome = BlackjackOutcome.LOSE,
            payout = 0,
        )
        else -> next.copy(status = BlackjackHandStatus.STANDING)
    }
    val hands = round.hands.toMutableList().also { it[index] = updated }
    return advance(round.copy(hands = hands, deck = rest), random)
}

/**
 * 分牌：两张同点数拆成两手，另押一份底注，各补一张。
 * A 分牌只补一张就停；分牌得来的 21 点按普通 21 点结算，不算黑杰克。
 */
internal fun splitBlackjack(
    round: BlackjackRound,
    random: Random = Random.Default,
): BlackjackRound {
    if (!round.canSplit) return round
    val index = round.activeHand
    val hand = round.hands[index]
    val aces = hand.cards[0].rank == 1

    val (leftCard, afterLeft) = drawCard(round.deck, random)
    val (rightCard, afterRight) = drawCard(afterLeft, random)
    val left = BlackjackHand(
        cards = listOf(hand.cards[0], leftCard),
        stake = round.baseStake,
        fromSplit = true,
        splitAces = aces,
    )
    val right = BlackjackHand(
        cards = listOf(hand.cards[1], rightCard),
        stake = round.baseStake,
        fromSplit = true,
        splitAces = aces,
    )
    val hands = round.hands.toMutableList().also {
        it[index] = left
        it.add(index + 1, right)
    }
    // A 分牌只补一张；补到 21 点的普通手也自动停牌。
    val prepared = hands.map { item ->
        when {
            item.splitAces -> item.copy(status = BlackjackHandStatus.STANDING)
            item.total == 21 -> item.copy(status = BlackjackHandStatus.STANDING)
            else -> item
        }
    }
    val nextIndex = prepared.indexOfFirst { it.status == BlackjackHandStatus.ACTIVE }
    val result = round.copy(hands = prepared, deck = afterRight)
    return if (nextIndex >= 0) {
        result.copy(activeHand = nextIndex, resultText = "分牌后每手单独行动")
    } else {
        settleRound(result, random)
    }
}

/**
 * 21 点：庄家在上、闲家在下，按真实牌桌顺序逐张发牌。
 *
 * 金币在点击的瞬间结算，发牌与庄家翻牌的动画只负责展示，
 * 中途退出也不会漏算或重复计算。分牌后多手同时进行，逐手结算。
 */
@Composable
internal fun BlackjackScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var round by remember { mutableStateOf<BlackjackRound?>(null) }
    var shownHands by remember { mutableStateOf(listOf(0)) }
    var shownDealer by remember { mutableIntStateOf(0) }
    var holeRevealed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val current = round
    val settled = current?.status == BlackjackStatus.SETTLED && !busy
    val playerTurn = current?.status == BlackjackStatus.PLAYER && !busy
    val insuranceTurn = current?.status == BlackjackStatus.INSURANCE && !busy
    // 牌桌上的筹码始终是本局真正押上的金额（含加倍、分牌与保险），
    // 结算后也保持这一局的总额，和结果横幅对得上。
    val tableStake = current?.stake ?: stake

    /** 用盈亏差额结算：加倍、分牌、保险与赔付都只补差额，不会重复扣款。 */
    fun commit(next: BlackjackRound) {
        val delta = next.net - (round?.net ?: 0)
        if (delta != 0) onCashDelta(delta)
        round = next
    }

    fun revealDealer(next: BlackjackRound) {
        holeRevealed = true
        shownHands = next.hands.map { it.cards.size }
    }

    fun startRound() {
        if (stake !in 1..coins || busy) return
        val next = dealBlackjack(stake, Random.Default)
        commit(next)
        shownHands = listOf(0)
        shownDealer = 0
        holeRevealed = false
        busy = true
        scope.launch {
            delay(240)
            // 真实顺序：闲、庄、闲、庄，各发一张。
            shownHands = listOf(1)
            delay(DEAL_INTERVAL_MS)
            shownDealer = 1
            delay(DEAL_INTERVAL_MS)
            shownHands = listOf(2)
            delay(DEAL_INTERVAL_MS)
            shownDealer = 2
            delay(DEAL_INTERVAL_MS)
            if (next.status == BlackjackStatus.SETTLED) {
                holeRevealed = true
                delay(460)
            }
            busy = false
        }
    }

    fun hit() {
        val snapshot = round ?: return
        if (busy || snapshot.status != BlackjackStatus.PLAYER) return
        val index = snapshot.activeHand
        val next = hitBlackjack(snapshot, Random.Default)
        commit(next)
        // 只让被要牌的那一手多亮一张，其余手在停顿后补齐。
        shownHands = shownHands.mapIndexed { i, count -> if (i == index) count + 1 else count }
        busy = true
        scope.launch {
            delay(460)
            shownHands = next.hands.map { it.cards.size }
            if (next.status == BlackjackStatus.SETTLED) {
                revealDealer(next)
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
        commit(next)
        busy = true
        scope.launch {
            delay(320)
            shownHands = next.hands.map { it.cards.size }
            if (next.status == BlackjackStatus.SETTLED) {
                revealDealer(next)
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

    fun double() {
        val snapshot = round ?: return
        if (busy || !snapshot.canDouble || coins < snapshot.baseStake) return
        val index = snapshot.activeHand
        val next = doubleBlackjack(snapshot, Random.Default)
        commit(next)
        shownHands = shownHands.mapIndexed { i, count -> if (i == index) count + 1 else count }
        busy = true
        scope.launch {
            delay(460)
            shownHands = next.hands.map { it.cards.size }
            if (next.status == BlackjackStatus.SETTLED) {
                revealDealer(next)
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

    fun split() {
        val snapshot = round ?: return
        if (busy || !snapshot.canSplit || coins < snapshot.baseStake) return
        val next = splitBlackjack(snapshot, Random.Default)
        commit(next)
        shownHands = next.hands.map { it.cards.size }
        busy = true
        scope.launch {
            delay(520)
            if (next.status == BlackjackStatus.SETTLED) {
                revealDealer(next)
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

    fun insure(accept: Boolean) {
        val snapshot = round ?: return
        if (busy || snapshot.status != BlackjackStatus.INSURANCE) return
        val next = takeInsurance(snapshot, accept)
        commit(next)
        busy = true
        scope.launch {
            delay(320)
            if (next.status == BlackjackStatus.SETTLED) {
                revealDealer(next)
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

    fun resetTable() {
        if (busy) return
        round = null
        shownHands = listOf(0)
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
            insuranceTurn -> "庄家明牌 A，可以买保险"
            settled -> "上一局 · ${current.resultText}"
            playerTurn -> if (current.hands.size > 1) {
                "第 ${current.activeHand + 1} 手行动，共 ${current.hands.size} 手"
            } else {
                "要牌、停牌、加倍或分牌"
            }
            else -> "牌面尽量接近 21 点，但不能爆牌"
        },
        coins = coins,
        // 牌桌固定在顶部，逐张发牌和庄家翻牌始终可见。
        pinnedContent = {
            BlackjackTable(
                round = current,
                hands = visibleHands(current, shownHands),
                dealerCards = current?.dealerCards
                    ?.take(shownDealer)
                    ?.map { TableCard(it, faceUp = true) }
                    .orEmpty(),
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
                insuranceTurn -> {
                    val insurance = current.baseStake / 2
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { insure(true) },
                            enabled = insurance > 0 && coins >= insurance,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (insurance > 0) "买保险 $insurance" else "金币不足")
                        }
                        OutlinedButton(
                            onClick = { insure(false) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("不买")
                        }
                    }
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val padding = PaddingValues(horizontal = 4.dp, vertical = 10.dp)
                    Button(
                        onClick = ::hit,
                        contentPadding = padding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("要牌")
                    }
                    OutlinedButton(
                        onClick = ::stand,
                        contentPadding = padding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("停牌")
                    }
                    OutlinedButton(
                        onClick = ::double,
                        enabled = current.canDouble && coins >= current.baseStake,
                        contentPadding = padding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("加倍")
                    }
                    OutlinedButton(
                        onClick = ::split,
                        enabled = current.canSplit && coins >= current.baseStake,
                        contentPadding = padding,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("分牌")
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
            RuleNote(
                if (current.hands.size > 1) {
                    "分牌后每手单独要牌或停牌，全部打完庄家才补牌；" +
                        "加倍会再扣一份底注，A 分牌后每手只补一张。"
                } else {
                    "分牌需要两张同点数，会再押一份底注；A 分牌后每手只补一张。"
                },
            )
        }

        RuleNote(
            "规则：A 可算 1 或 11，J/Q/K 算 10 点；闲家爆牌立即输，庄家 17 点停牌；" +
                "起手黑杰克按 3:2 赔付，庄家明牌 A 时可买保险（赔 2:1）。" +
                "纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

/** 把每手牌按已翻开的张数裁好，避免动画过程中提前泄露点数。 */
private fun visibleHands(
    round: BlackjackRound?,
    shownHands: List<Int>,
): List<BlackjackHandView> {
    if (round == null) return emptyList()
    return round.hands.mapIndexed { index, hand ->
        val cards = hand.cards
            .take(shownHands.getOrElse(index) { hand.cards.size })
            .map { TableCard(it, faceUp = true) }
        val settledHand = hand.status == BlackjackHandStatus.SETTLED && hand.outcome != null
        BlackjackHandView(
            cards = cards,
            stake = hand.stake,
            badge = when {
                cards.isEmpty() -> null
                settledHand && hand.busted -> "爆牌"
                settledHand && hand.outcome == BlackjackOutcome.PUSH -> "${blackjackValue(hand.cards)} 点和"
                else -> "${blackjackValue(cards.map { it.card })} 点"
            },
            active = hand.status == BlackjackHandStatus.ACTIVE,
            outcome = if (settledHand) hand.outcome else null,
            doubled = hand.doubled,
        )
    }
}

private data class BlackjackHandView(
    val cards: List<TableCard>,
    val stake: Int,
    val badge: String?,
    val active: Boolean,
    val outcome: BlackjackOutcome?,
    val doubled: Boolean,
)

private fun blackjackOutcomeLabel(outcome: BlackjackOutcome?): String = when (outcome) {
    BlackjackOutcome.BLACKJACK -> "黑杰克"
    BlackjackOutcome.WIN -> "闲赢"
    BlackjackOutcome.LOSE -> "庄赢"
    BlackjackOutcome.PUSH -> "和局"
    null -> ""
}

private fun BlackjackHandView.tone(): Color = when (outcome) {
    BlackjackOutcome.WIN, BlackjackOutcome.BLACKJACK -> CasinoColors.Win
    BlackjackOutcome.LOSE -> CasinoColors.Lose
    BlackjackOutcome.PUSH -> CasinoColors.Push
    null -> Color.White.copy(alpha = 0.72f)
}

/** 牌桌：牌靴、庄家一手、闲家一手或多手。 */
@Composable
private fun BlackjackTable(
    round: BlackjackRound?,
    hands: List<BlackjackHandView>,
    dealerCards: List<TableCard>,
    holeRevealed: Boolean,
    stake: Int,
    busy: Boolean,
    settled: Boolean,
) {
    val split = hands.size > 1
    // 暗牌没翻开前只公开明牌点数，和真实牌桌一致。
    val dealerTotal = when {
        dealerCards.isEmpty() -> null
        !holeRevealed -> "明牌 ${cardValueLabel(dealerCards.first().card)}"
        else -> blackjackTotalLabel(dealerCards.map { it.card })
    }
    val dealerHighlighted = settled && hands.isNotEmpty() &&
        hands.all { it.outcome == BlackjackOutcome.LOSE }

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
        TableSeat(
            label = "庄家",
            english = "DEALER",
            badge = dealerTotal,
            accent = CasinoColors.Dealer,
            cards = dealerCards.mapIndexed { index, card ->
                TableCard(card.card, faceUp = index != 1 || holeRevealed)
            },
            highlighted = dealerHighlighted,
            width = if (split) SPLIT_CARD_WIDTH else TABLE_CARD_WIDTH,
            height = if (split) SPLIT_CARD_HEIGHT else TABLE_CARD_HEIGHT,
        )

        BlackjackCallRow(
            round = round,
            stake = stake,
            busy = busy,
            settled = settled,
        )

        if (split) {
            hands.forEachIndexed { index, hand ->
                BlackjackHandRow(
                    index = index,
                    hand = hand,
                    active = !settled && round?.activeHand == index,
                )
            }
        } else {
            val hand = hands.firstOrNull()
            TableSeat(
                label = "闲家",
                english = "PLAYER",
                badge = hand?.badge,
                accent = CasinoColors.Player,
                cards = hand?.cards.orEmpty(),
                highlighted = hand?.outcome == BlackjackOutcome.WIN ||
                    hand?.outcome == BlackjackOutcome.BLACKJACK,
            )
        }
    }
}

/** 分牌后的一手：左侧序号与押注、中间牌面、右侧点数与结果。 */
@Composable
private fun BlackjackHandRow(
    index: Int,
    hand: BlackjackHandView,
    active: Boolean,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = if (active) {
            CasinoColors.Gold.copy(alpha = 0.10f)
        } else {
            Color.Transparent
        },
        border = if (active) {
            BorderStroke(1.dp, CasinoColors.Gold.copy(alpha = 0.55f))
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.width(44.dp)) {
                Text(
                    text = "手 ${index + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) CasinoColors.Gold else Color.White.copy(alpha = 0.55f),
                )
                Text(
                    text = "押 ${shortChipAmount(hand.stake)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.4f),
                )
            }
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                hand.cards.forEach { shown ->
                    FlippingPlayingCard(
                        card = shown.card,
                        faceUp = shown.faceUp,
                        width = SPLIT_CARD_WIDTH,
                        height = SPLIT_CARD_HEIGHT,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = hand.badge.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = hand.tone(),
                )
                when {
                    hand.outcome != null -> Text(
                        text = blackjackOutcomeLabel(hand.outcome),
                        style = MaterialTheme.typography.labelSmall,
                        color = hand.tone(),
                    )
                    hand.doubled -> Text(
                        text = "已加倍",
                        style = MaterialTheme.typography.labelSmall,
                        color = CasinoColors.Gold,
                    )
                }
            }
        }
    }
}

/** 庄家口令：下注、买保险、发牌中、闲家行动或开奖结果。 */
@Composable
private fun BlackjackCallRow(
    round: BlackjackRound?,
    stake: Int,
    busy: Boolean,
    settled: Boolean,
) {
    val title: String
    val english: String
    val tone: Color
    when {
        busy -> {
            title = "发牌中"
            english = "DEALING"
            tone = CasinoColors.Gold
        }
        round?.status == BlackjackStatus.INSURANCE -> {
            title = "买保险？"
            english = "INSURANCE?"
            tone = CasinoColors.Gold
        }
        settled && round != null -> {
            title = if (round.hands.size > 1) {
                "${round.hands.size} 手结算"
            } else {
                blackjackOutcomeLabel(round.hands.firstOrNull()?.outcome)
            }
            english = when {
                round.hands.size > 1 -> "SETTLED"
                round.hands.firstOrNull()?.outcome == BlackjackOutcome.BLACKJACK -> "BLACKJACK!"
                round.hands.firstOrNull()?.outcome == BlackjackOutcome.WIN -> "YOU WIN"
                round.hands.firstOrNull()?.outcome == BlackjackOutcome.LOSE -> "DEALER WINS"
                else -> "PUSH"
            }
            tone = when {
                round.hands.size > 1 -> if (round.net > 0) CasinoColors.Win else if (round.net < 0) CasinoColors.Lose else CasinoColors.Push
                round.hands.firstOrNull()?.outcome == BlackjackOutcome.BLACKJACK -> CasinoColors.Gold
                round.hands.firstOrNull()?.outcome == BlackjackOutcome.WIN -> CasinoColors.Win
                round.hands.firstOrNull()?.outcome == BlackjackOutcome.LOSE -> CasinoColors.Lose
                else -> CasinoColors.Push
            }
        }
        round?.status == BlackjackStatus.PLAYER -> {
            title = if (round.hands.size > 1) "第 ${round.activeHand + 1} 手" else "闲家行动"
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
