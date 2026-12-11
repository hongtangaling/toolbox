package com.al.jmsearcher.tools.entertainment.casino

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

/** 庄家翻牌比一张慢一点，让摊牌有停顿感。 */
private const val REVEAL_INTERVAL_MS = 420L

/**
 * 三张牌扑克：闲家三张牌对庄家，选择弃牌或跟注。
 *
 * 庄家需要 Q 高或更好的牌型才算达标；同花顺、三条、顺子会额外获得底注奖励。
 * 发牌与摊牌按真实牌桌逐张进行；弃牌时不翻开庄家的牌。
 */
@Composable
internal fun PokerScreen(
    coins: Int,
    onCashDelta: (Int) -> Unit,
) {
    var stake by remember { mutableIntStateOf(initialCasinoStake(coins)) }
    var round by remember { mutableStateOf<ThreeCardRound?>(null) }
    var shownPlayer by remember { mutableIntStateOf(0) }
    var shownDealer by remember { mutableIntStateOf(0) }
    var revealedCount by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val current = round
    val playerCards = current?.playerCards?.take(shownPlayer).orEmpty()
    val dealerCards = current?.dealerCards?.take(shownDealer).orEmpty()
    val decision = current != null && current.status == ThreeCardStatus.DECISION && !busy
    val settled = current?.status == ThreeCardStatus.SETTLED && !busy
    // 跟注后 playBet 等于底注；弃牌则保持 0。
    val folded = settled && current?.playBet == 0
    // 牌桌上的筹码：看牌时只有底注，跟注后变成底注加跟注。
    val tableStake = when {
        current == null -> stake
        current.status == ThreeCardStatus.DECISION -> current.ante
        else -> current.ante + current.playBet
    }

    fun deal() {
        if (stake !in 1..coins || busy) return
        val next = dealThreeCard(stake, Random.Default)
        // 金币在弃牌或跟注结算时一次入账，这样一局只产生一条流水。
        round = next
        shownPlayer = 0
        shownDealer = 0
        revealedCount = 0
        busy = true
        scope.launch {
            delay(240)
            // 闲、庄轮流各发三张；庄家三张始终是暗牌。
            shownPlayer = 1
            delay(DEAL_INTERVAL_MS)
            shownDealer = 1
            delay(DEAL_INTERVAL_MS)
            shownPlayer = 2
            delay(DEAL_INTERVAL_MS)
            shownDealer = 2
            delay(DEAL_INTERVAL_MS)
            shownPlayer = 3
            delay(DEAL_INTERVAL_MS)
            shownDealer = 3
            delay(DEAL_INTERVAL_MS)
            busy = false
        }
    }

    fun fold() {
        val snapshot = round ?: return
        if (busy || snapshot.status != ThreeCardStatus.DECISION) return
        // 弃牌不摊庄家的牌，只损失底注。
        onCashDelta(-snapshot.ante)
        round = foldThreeCard(snapshot)
    }

    fun follow() {
        val snapshot = round ?: return
        if (busy || snapshot.status != ThreeCardStatus.DECISION) return
        // 底注此时还没扣，跟注后要连同底注一起结算。
        if (coins < snapshot.ante * 2) return
        val next = playThreeCard(snapshot)
        onCashDelta(next.net)
        round = next
        busy = true
        scope.launch {
            delay(380)
            // 庄家逐张翻牌摊开。
            repeat(3) {
                revealedCount += 1
                delay(REVEAL_INTERVAL_MS)
            }
            delay(160)
            busy = false
        }
    }

    fun resetTable() {
        if (busy) return
        round = null
        shownPlayer = 0
        shownDealer = 0
        revealedCount = 0
    }

    CasinoGameLayout(
        title = "三张牌扑克",
        subtitle = when {
            busy -> if (current?.status == ThreeCardStatus.SETTLED) {
                "庄家正在翻牌…"
            } else {
                "庄家正在发牌…"
            }
            settled -> current.resultText
            decision -> "看完自己的三张牌，决定弃牌或跟注"
            else -> "三张牌比大小，庄家 Q 高才达标"
        },
        coins = coins,
        // 牌桌固定在顶部，发牌与摊牌始终可见。
        pinnedContent = {
            PokerTable(
                round = current,
                playerCards = playerCards,
                dealerCards = dealerCards,
                revealedCount = revealedCount,
                stake = tableStake,
                busy = busy,
                settled = settled,
                folded = folded,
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
                        if (current?.status == ThreeCardStatus.SETTLED) {
                            "庄家翻牌中…"
                        } else {
                            "发牌中…"
                        },
                    )
                }
                current == null -> Button(
                    onClick = ::deal,
                    enabled = stake in 1..coins,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (stake in 1..coins) {
                            "下底注 $stake 金币 · 发牌"
                        } else {
                            "金币不足，回农场收一轮"
                        },
                    )
                }
                current.status == ThreeCardStatus.DECISION -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = ::fold, modifier = Modifier.weight(1f)) {
                        Text("弃牌")
                    }
                    Button(
                        onClick = ::follow,
                        // 底注还没扣，跟注要连同底注一起结算。
                        enabled = coins >= current.ante * 2,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("跟注 ${current.ante}")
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

        if (decision) {
            RuleNote("跟注需要再放一份与底注相同的金币；弃牌只损失底注。")
        }

        RuleNote(
            "牌型从大到小：同花顺、三条、顺子、同花、对子、高牌。庄家 Q 高或更好才达标；" +
                "不达标时底注按 1:1 胜出、跟注退回；顺子及以上额外奖励底注。" +
                "纯本地随机娱乐，不涉及真实资金。",
        )
    }
}

/** 牌桌：牌靴、庄家暗牌、闲家明牌和庄家口令。 */
@Composable
private fun PokerTable(
    round: ThreeCardRound?,
    playerCards: List<PlayingCard>,
    dealerCards: List<PlayingCard>,
    revealedCount: Int,
    stake: Int,
    busy: Boolean,
    settled: Boolean,
    folded: Boolean,
) {
    val dealerRevealed = round != null && revealedCount >= round.dealerCards.size
    val playerWon = settled && !folded && round != null && round.net > 0
    val dealerWon = settled && !folded && round != null && round.net <= 0
    val dealerBadge = when {
        dealerCards.isEmpty() -> null
        dealerRevealed -> round?.dealerHand?.label
        else -> "暗牌"
    }
    val playerBadge =
        if (round != null && playerCards.size == round.playerCards.size) {
            round.playerHand.label
        } else {
            null
        }

    FeltPanel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "THREE CARD POKER · 三张牌扑克",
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
            badge = dealerBadge,
            accent = CasinoColors.Dealer,
            cards = dealerCards.mapIndexed { index, card ->
                TableCard(card, faceUp = index < revealedCount)
            },
            highlighted = dealerWon,
            minSlots = 3,
            width = TABLE_CARD_WIDTH,
            height = TABLE_CARD_HEIGHT,
        )

        PokerCallRow(
            round = round,
            stake = stake,
            busy = busy,
            settled = settled,
            folded = folded,
        )

        TableSeat(
            label = "闲家",
            english = "PLAYER",
            badge = playerBadge,
            accent = CasinoColors.Player,
            cards = playerCards.map { TableCard(it, faceUp = true) },
            highlighted = playerWon,
            minSlots = 3,
            width = TABLE_CARD_WIDTH,
            height = TABLE_CARD_HEIGHT,
        )
    }
}

/** 庄家口令：下注、发牌中、等待跟注或摊牌结果。 */
@Composable
private fun PokerCallRow(
    round: ThreeCardRound?,
    stake: Int,
    busy: Boolean,
    settled: Boolean,
    folded: Boolean,
) {
    val title: String
    val english: String
    val tone: Color
    when {
        busy -> {
            title = if (round?.status == ThreeCardStatus.SETTLED) "摊牌中" else "发牌中"
            english = if (round?.status == ThreeCardStatus.SETTLED) "SHOWDOWN" else "DEALING"
            tone = CasinoColors.Gold
        }
        settled && folded -> {
            title = "弃牌"
            english = "FOLD"
            tone = CasinoColors.Lose
        }
        settled && round != null -> {
            title = when {
                !round.dealerQualified -> "庄家不达标"
                round.playerHand > round.dealerHand -> "闲赢"
                else -> "庄赢"
            }
            english = when {
                !round.dealerQualified -> "DEALER NO QUALIFY"
                round.playerHand > round.dealerHand -> "YOU WIN"
                else -> "DEALER WINS"
            }
            tone = when {
                !round.dealerQualified -> CasinoColors.Win
                round.playerHand > round.dealerHand -> CasinoColors.Win
                else -> CasinoColors.Lose
            }
        }
        round?.status == ThreeCardStatus.DECISION -> {
            title = "决定跟注或弃牌"
            english = "YOUR DECISION"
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