package com.al.jmsearcher.tools.entertainment.casino

import kotlin.random.Random

/**
 * 金币娱乐场的基础模型。
 *
 * 所有玩法都只使用农场金币做本地随机模拟：不联网、不涉及真实货币，
 * 也没有充值、提现或兑换入口。随机结果仅用于娱乐。
 */

/** 扑克牌花色。 */
internal enum class CardSuit(val symbol: String, val isRed: Boolean) {
    SPADE("♠", false),
    HEART("♥", true),
    CLUB("♣", false),
    DIAMOND("♦", true),
}

/** 一张扑克牌；[rank] 用 1 表示 A，11/12/13 表示 J/Q/K。 */
internal data class PlayingCard(val rank: Int, val suit: CardSuit) {
    val label: String
        get() = when (rank) {
            1 -> "A"
            11 -> "J"
            12 -> "Q"
            13 -> "K"
            else -> rank.toString()
        }
}

/** 生成一副洗好的牌；[decks] 副牌混在一起，够连续玩很多局。 */
internal fun buildShoe(decks: Int, random: Random = Random.Default): List<PlayingCard> {
    val cards = ArrayList<PlayingCard>(decks * 52)
    repeat(decks) {
        CardSuit.entries.forEach { suit ->
            for (rank in 1..13) cards += PlayingCard(rank, suit)
        }
    }
    cards.shuffle(random)
    return cards
}

/** 21 点的点数：A 先按 1 算，能补 10 而不爆时自动按 11 算。 */
internal fun blackjackValue(cards: List<PlayingCard>): Int {
    var total = cards.sumOf { if (it.rank == 1) 1 else minOf(it.rank, 10) }
    var aces = cards.count { it.rank == 1 }
    while (aces > 0 && total + 10 <= 21) {
        total += 10
        aces--
    }
    return total
}

internal fun isBlackjack(cards: List<PlayingCard>): Boolean =
    cards.size == 2 && blackjackValue(cards) == 21

/** 百家乐的牌面点数：10、J、Q、K 都算 0，A 算 1。 */
internal fun baccaratCardValue(card: PlayingCard): Int =
    if (card.rank >= 10) 0 else card.rank

internal fun baccaratTotal(cards: List<PlayingCard>): Int =
    cards.sumOf(::baccaratCardValue) % 10

/** 百家乐投注方向。 */
internal enum class BaccaratBet(val label: String) {
    PLAYER("闲"),
    BANKER("庄"),
    TIE("和"),
}

internal data class BaccaratRound(
    val playerCards: List<PlayingCard>,
    val bankerCards: List<PlayingCard>,
    val playerTotal: Int,
    val bankerTotal: Int,
    val winner: BaccaratBet,
    val bet: BaccaratBet,
    val stake: Int,
    /** 含本金的返还金额；输时为 0。 */
    val payout: Int,
) {
    val net: Int get() = payout - stake

    val resultText: String
        get() = when {
            winner == BaccaratBet.TIE && bet == BaccaratBet.TIE ->
                "开和，和局 8 倍命中"
            winner == BaccaratBet.TIE -> "开和，本金退回"
            winner == bet && bet == BaccaratBet.BANKER ->
                "庄赢，扣除 5% 佣金"
            winner == bet -> "${winner.label}赢，命中"
            else -> "${winner.label}赢，本局未中"
        }
}

/**
 * 发一局百家乐并按标准补牌规则结算。
 *
 * 庄赢按 1:0.95 赔付（5% 佣金，向下取整）；和局时庄/闲注退回本金，
 * 和注按 8:1 赔付。
 */
internal fun playBaccarat(
    bet: BaccaratBet,
    stake: Int,
    random: Random = Random.Default,
    forcedShoe: List<PlayingCard>? = null,
): BaccaratRound {
    require(stake > 0) { "下注金额必须大于 0" }
    val shoe = forcedShoe?.toMutableList() ?: buildShoe(8, random).toMutableList()

    fun draw(): PlayingCard {
        if (shoe.isEmpty()) shoe += buildShoe(8, random)
        return shoe.removeAt(0)
    }

    val player = mutableListOf(draw(), draw())
    val banker = mutableListOf(draw(), draw())
    var playerTotal = baccaratTotal(player)
    var bankerTotal = baccaratTotal(banker)

    // 双方天然 8/9 点直接停牌。
    if (playerTotal < 8 && bankerTotal < 8) {
        var playerThird: Int? = null
        if (playerTotal <= 5) {
            val card = draw()
            player += card
            playerThird = baccaratCardValue(card)
            playerTotal = baccaratTotal(player)
        }

        val bankerDraws = if (playerThird == null) {
            bankerTotal <= 5
        } else {
            when {
                bankerTotal <= 2 -> true
                bankerTotal == 3 -> playerThird != 8
                bankerTotal == 4 -> playerThird in 2..7
                bankerTotal == 5 -> playerThird in 4..7
                bankerTotal == 6 -> playerThird in 6..7
                else -> false
            }
        }
        if (bankerDraws) {
            banker += draw()
            bankerTotal = baccaratTotal(banker)
        }
    }

    val winner = when {
        playerTotal > bankerTotal -> BaccaratBet.PLAYER
        bankerTotal > playerTotal -> BaccaratBet.BANKER
        else -> BaccaratBet.TIE
    }

    val payout = when {
        winner == BaccaratBet.TIE && bet == BaccaratBet.TIE -> stake * 9
        winner == BaccaratBet.TIE -> stake
        winner == bet && bet == BaccaratBet.BANKER -> stake + stake * 95 / 100
        winner == bet -> stake * 2
        else -> 0
    }

    return BaccaratRound(
        playerCards = player,
        bankerCards = banker,
        playerTotal = playerTotal,
        bankerTotal = bankerTotal,
        winner = winner,
        bet = bet,
        stake = stake,
        payout = payout,
    )
}

/** 轮盘投注类型。[STRAIGHT] 押单个号码，列注与打注按 2:1 赔付。 */
internal enum class RouletteBet(val label: String) {
    STRAIGHT("单个数字"),
    RED("红"),
    BLACK("黑"),
    ODD("单"),
    EVEN("双"),
    LOW("1–18"),
    HIGH("19–36"),
    COLUMN_TOP("上列"),
    COLUMN_MIDDLE("中列"),
    COLUMN_BOTTOM("下列"),
    DOZEN_1("1–12"),
    DOZEN_2("13–24"),
    DOZEN_3("25–36"),
}

/** 投注表上的一笔注；同一位置重复下注会合并金额。 */
internal data class RouletteEntry(
    val bet: RouletteBet,
    /** 仅 [RouletteBet.STRAIGHT] 使用。 */
    val straightNumber: Int = 0,
    val stake: Int,
)

internal fun rouletteTotalStake(entries: List<RouletteEntry>): Int =
    entries.sumOf { it.stake }

/** 在投注表上再加一笔；相同位置累加金额，其余情况追加到最后。 */
internal fun addRouletteEntry(
    entries: List<RouletteEntry>,
    bet: RouletteBet,
    straightNumber: Int,
    stake: Int,
): List<RouletteEntry> {
    if (stake <= 0) return entries
    val index = entries.indexOfFirst {
        it.bet == bet && it.straightNumber == straightNumber
    }
    if (index < 0) return entries + RouletteEntry(bet, straightNumber, stake)
    return entries.toMutableList().also { list ->
        list[index] = list[index].copy(stake = list[index].stake + stake)
    }
}

private fun rouletteEntryWins(entry: RouletteEntry, number: Int): Boolean =
    when (entry.bet) {
        RouletteBet.STRAIGHT -> number == entry.straightNumber
        RouletteBet.RED -> isRouletteRed(number)
        RouletteBet.BLACK -> number != 0 && !isRouletteRed(number)
        RouletteBet.ODD -> number != 0 && number % 2 == 1
        RouletteBet.EVEN -> number != 0 && number % 2 == 0
        RouletteBet.LOW -> number in 1..18
        RouletteBet.HIGH -> number in 19..36
        // 号码表按上、中、下三排排列：上排 3 的倍数，中排除以 3 余 2，下排余 1。
        RouletteBet.COLUMN_TOP -> number in 1..36 && number % 3 == 0
        RouletteBet.COLUMN_MIDDLE -> number in 1..36 && number % 3 == 2
        RouletteBet.COLUMN_BOTTOM -> number in 1..36 && number % 3 == 1
        RouletteBet.DOZEN_1 -> number in 1..12
        RouletteBet.DOZEN_2 -> number in 13..24
        RouletteBet.DOZEN_3 -> number in 25..36
    }

private fun rouletteEntryPayout(entry: RouletteEntry, number: Int): Int = when {
    !rouletteEntryWins(entry, number) -> 0
    entry.bet == RouletteBet.STRAIGHT -> entry.stake * 36
    entry.bet.isEvenMoney() -> entry.stake * 2
    else -> entry.stake * 3
}

private fun RouletteBet.isEvenMoney(): Boolean = when (this) {
    RouletteBet.RED, RouletteBet.BLACK, RouletteBet.ODD,
    RouletteBet.EVEN, RouletteBet.LOW, RouletteBet.HIGH,
    -> true
    else -> false
}

internal data class RouletteRound(
    val number: Int,
    val entries: List<RouletteEntry>,
    val payout: Int,
) {
    val totalStake: Int get() = rouletteTotalStake(entries)
    val net: Int get() = payout - totalStake
    val colorLabel: String
        get() = when {
            number == 0 -> "绿"
            number in ROULETTE_RED_NUMBERS -> "红"
            else -> "黑"
        }
    val winningEntries: List<RouletteEntry> get() = entries.filter {
        rouletteEntryWins(it, number)
    }
    val resultText: String
        get() = when {
            payout <= 0 -> "开出 $number $colorLabel，${entries.size} 注全未中"
            winningEntries.size == entries.size -> "开出 $number $colorLabel，全部命中"
            else -> "开出 $number $colorLabel，${winningEntries.size}/${entries.size} 注命中"
        }
}

private val ROULETTE_RED_NUMBERS = setOf(
    1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36,
)

internal fun isRouletteRed(number: Int): Boolean = number in ROULETTE_RED_NUMBERS

/**
 * 转一次欧洲轮盘（0–36 单零），按投注表逐注结算。
 *
 * 单号 35:1，红黑/单双/大小 1:1，列注与打注 2:1；开出 0 时外围投注全输。
 */
internal fun spinRoulette(
    entries: List<RouletteEntry>,
    random: Random = Random.Default,
    forcedNumber: Int? = null,
): RouletteRound {
    require(entries.isNotEmpty()) { "至少需要一笔下注" }
    require(entries.all { it.stake > 0 }) { "下注金额必须大于 0" }
    val number = forcedNumber?.also { require(it in 0..36) } ?: random.nextInt(37)
    val payout = entries.sumOf { rouletteEntryPayout(it, number) }
    return RouletteRound(number = number, entries = entries, payout = payout)
}

/** 单注下注的便捷入口，等价于往投注表放一笔。 */
internal fun spinRoulette(
    bet: RouletteBet,
    straightNumber: Int,
    stake: Int,
    random: Random = Random.Default,
    forcedNumber: Int? = null,
): RouletteRound = spinRoulette(
    entries = listOf(RouletteEntry(bet, straightNumber, stake)),
    random = random,
    forcedNumber = forcedNumber,
)

/** 骰宝投注类型。 */
internal enum class SicBoBet(val label: String) {
    BIG("大 11–17"),
    SMALL("小 4–10"),
    ANY_TRIPLE("任意豹子"),
    SPECIFIC_TRIPLE("指定豹子"),
    SINGLE("单点"),
}

internal data class SicBoRound(
    val dice: List<Int>,
    val bet: SicBoBet,
    /** 指定豹子或单点使用的点数。 */
    val number: Int,
    val stake: Int,
    val payout: Int,
) {
    val total: Int get() = dice.sum()
    val isTriple: Boolean get() = dice[0] == dice[1] && dice[1] == dice[2]
    val net: Int get() = payout - stake
    val resultText: String
        get() = when {
            payout <= 0 -> "开出 ${dice.joinToString("、")}，本局未中"
            bet == SicBoBet.ANY_TRIPLE -> "开出豹子 ${dice[0]}，命中 30 倍"
            bet == SicBoBet.SPECIFIC_TRIPLE -> "开出豹子 ${dice[0]}，命中 150 倍"
            bet == SicBoBet.SINGLE ->
                "开出 ${dice.joinToString("、")}，单点 ${dice.count { it == number }} 个"
            else -> "开出 ${dice.joinToString("、")}，${bet.label}命中"
        }
}

/**
 * 掷三颗骰子并按骰宝规则结算。
 *
 * 大/小遇豹子通吃；任意豹子 30:1，指定豹子 150:1，
 * 单点按出现次数赔付 1:1 / 2:1 / 3:1。
 */
internal fun rollSicBo(
    bet: SicBoBet,
    number: Int,
    stake: Int,
    random: Random = Random.Default,
    forcedDice: List<Int>? = null,
): SicBoRound {
    require(stake > 0) { "下注金额必须大于 0" }
    val dice = forcedDice?.also {
        require(it.size == 3 && it.all { value -> value in 1..6 })
    } ?: List(3) { random.nextInt(1, 7) }
    val total = dice.sum()
    val triple = dice[0] == dice[1] && dice[1] == dice[2]

    val payout = when (bet) {
        SicBoBet.BIG -> if (!triple && total in 11..17) stake * 2 else 0
        SicBoBet.SMALL -> if (!triple && total in 4..10) stake * 2 else 0
        SicBoBet.ANY_TRIPLE -> if (triple) stake * 31 else 0
        SicBoBet.SPECIFIC_TRIPLE ->
            if (triple && dice.all { it == number }) stake * 151 else 0
        SicBoBet.SINGLE -> {
            val hits = dice.count { it == number }
            if (hits == 0) 0 else stake * (hits + 1)
        }
    }

    return SicBoRound(
        dice = dice,
        bet = bet,
        number = number,
        stake = stake,
        payout = payout,
    )
}

/** 牌九牌型。 */
internal data class PaiGaoTile(
    val id: String,
    val name: String,
    val top: Int,
    val bottom: Int,
    /** 相同牌组成的对子按这个等级比较；丁三、丁二为 0。 */
    val pairRank: Int,
)

/** 15 种成对的文子/武子，外加丁三、丁二各一张，共 32 张。 */
internal val PAI_GAO_PAIRS: List<PaiGaoTile> = listOf(
    PaiGaoTile("teen", "天", 6, 6, 15),
    PaiGaoTile("day", "地", 1, 1, 14),
    PaiGaoTile("yun", "人", 4, 4, 13),
    PaiGaoTile("gor", "和", 1, 3, 12),
    PaiGaoTile("mooy", "梅", 5, 5, 11),
    PaiGaoTile("chong", "长三", 3, 3, 10),
    PaiGaoTile("bon", "板凳", 2, 2, 9),
    PaiGaoTile("foo", "虎头", 5, 6, 8),
    PaiGaoTile("ping", "红头", 4, 6, 7),
    PaiGaoTile("tit", "高脚", 1, 6, 6),
    PaiGaoTile("look", "零林", 1, 5, 5),
    PaiGaoTile("mixed9", "杂九", 3, 6, 4),
    PaiGaoTile("mixed8", "杂八", 2, 6, 3),
    PaiGaoTile("mixed7", "杂七", 2, 5, 2),
    PaiGaoTile("mixed5", "杂五", 1, 4, 1),
)

internal val PAI_GAO_SPECIALS: List<PaiGaoTile> = listOf(
    PaiGaoTile("ding3", "丁三", 1, 2, 0),
    PaiGaoTile("ding2", "丁二", 2, 4, 0),
)

internal fun buildPaiGaoDeck(): List<PaiGaoTile> =
    PAI_GAO_PAIRS.flatMap { listOf(it, it) } + PAI_GAO_SPECIALS

internal data class PaiGaoHand(
    val tiles: List<PaiGaoTile>,
    val label: String,
    val score: Int,
)

internal fun evaluatePaiGao(tiles: List<PaiGaoTile>): PaiGaoHand {
    require(tiles.size == 2) { "牌九每手需要两张牌" }
    val ids = tiles.map { it.id }.toSet()
    if (ids == setOf("ding3", "ding2")) {
        return PaiGaoHand(tiles, "至尊宝", 1_000)
    }
    if (tiles[0].id == tiles[1].id && tiles[0].pairRank > 0) {
        return PaiGaoHand(tiles, "对子·${tiles[0].name}", 100 + tiles[0].pairRank)
    }
    val points = tiles.sumOf { it.top + it.bottom } % 10
    return PaiGaoHand(
        tiles = tiles,
        label = if (points == 0) "憋十" else "$points 点",
        score = points,
    )
}

internal data class PaiGaoRound(
    val playerTiles: List<PaiGaoTile>,
    val bankerTiles: List<PaiGaoTile>,
    val playerHand: PaiGaoHand,
    val bankerHand: PaiGaoHand,
    val stake: Int,
    val payout: Int,
) {
    val net: Int get() = payout - stake
    val playerWins: Boolean get() = playerHand.score > bankerHand.score
    val resultText: String
        get() = when {
            playerWins -> "闲 ${playerHand.label} 胜过庄 ${bankerHand.label}"
            playerHand.score == bankerHand.score ->
                "闲 ${playerHand.label} 与庄同点，庄家胜"
            else -> "闲 ${playerHand.label} 不敌庄 ${bankerHand.label}"
        }
}

/** 发一局简化牌九：闲庄各两张，比牌型与点数，同点庄赢。 */
internal fun playPaiGao(
    stake: Int,
    random: Random = Random.Default,
    forcedDeck: List<PaiGaoTile>? = null,
): PaiGaoRound {
    require(stake > 0) { "下注金额必须大于 0" }
    val deck = forcedDeck ?: buildPaiGaoDeck().shuffled(random)
    require(deck.size >= 4) { "牌九牌堆至少需要四张牌" }
    val player = deck.take(2)
    val banker = deck.drop(2).take(2)
    val playerHand = evaluatePaiGao(player)
    val bankerHand = evaluatePaiGao(banker)
    val payout = if (playerHand.score > bankerHand.score) stake * 2 else 0
    return PaiGaoRound(
        playerTiles = player,
        bankerTiles = banker,
        playerHand = playerHand,
        bankerHand = bankerHand,
        stake = stake,
        payout = payout,
    )
}

/** 三张牌扑克牌型，按 3 张牌的大小排序。 */
internal enum class PokerCategory(val label: String) {
    HIGH_CARD("高牌"),
    PAIR("对子"),
    FLUSH("同花"),
    STRAIGHT("顺子"),
    THREE_OF_A_KIND("三条"),
    STRAIGHT_FLUSH("同花顺"),
}

internal data class PokerHand(
    val category: PokerCategory,
    val tiebreak: List<Int>,
    val label: String,
) : Comparable<PokerHand> {
    override fun compareTo(other: PokerHand): Int {
        val categoryCompare = category.ordinal.compareTo(other.category.ordinal)
        if (categoryCompare != 0) return categoryCompare
        for (index in 0 until minOf(tiebreak.size, other.tiebreak.size)) {
            val compare = tiebreak[index].compareTo(other.tiebreak[index])
            if (compare != 0) return compare
        }
        return tiebreak.size.compareTo(other.tiebreak.size)
    }
}

private fun pokerRank(rank: Int): Int = if (rank == 1) 14 else rank

private fun straightHigh(ranks: List<Int>): Int? {
    val distinct = ranks.distinct().sortedDescending()
    if (distinct.size != 3) return null
    if (distinct[0] - distinct[2] == 2) return distinct[0]
    if (distinct == listOf(14, 3, 2)) return 3
    return null
}

internal fun evaluateThreeCard(cards: List<PlayingCard>): PokerHand {
    require(cards.size == 3) { "三张牌扑克需要三张牌" }
    val ranks = cards.map { pokerRank(it.rank) }.sortedDescending()
    val flush = cards.map { it.suit }.distinct().size == 1
    val high = straightHigh(ranks)
    val groups = ranks.groupingBy { it }.eachCount()
    val trips = groups.any { it.value == 3 }
    val pairRank = groups.entries.firstOrNull { it.value == 2 }?.key
    val highLabel = when (ranks[0]) {
        14 -> "A"
        13 -> "K"
        12 -> "Q"
        11 -> "J"
        else -> ranks[0].toString()
    }

    return when {
        flush && high != null -> PokerHand(
            PokerCategory.STRAIGHT_FLUSH,
            listOf(high),
            "同花顺·$highLabel 高",
        )
        trips -> PokerHand(
            PokerCategory.THREE_OF_A_KIND,
            listOf(ranks[0]),
            "三条·${rankLabel(ranks[0])}",
        )
        high != null -> PokerHand(
            PokerCategory.STRAIGHT,
            listOf(high),
            "顺子·$highLabel 高",
        )
        flush -> PokerHand(
            PokerCategory.FLUSH,
            ranks,
            "同花·$highLabel 高",
        )
        pairRank != null -> {
            val kicker = ranks.first { it != pairRank }
            PokerHand(
                PokerCategory.PAIR,
                listOf(pairRank, kicker),
                "对子·${rankLabel(pairRank)}",
            )
        }
        else -> PokerHand(
            PokerCategory.HIGH_CARD,
            ranks,
            "高牌·$highLabel",
        )
    }
}

private fun rankLabel(rank: Int): String = when (rank) {
    14 -> "A"
    13 -> "K"
    12 -> "Q"
    11 -> "J"
    else -> rank.toString()
}

internal enum class ThreeCardStatus { DECISION, SETTLED }

internal data class ThreeCardRound(
    val playerCards: List<PlayingCard>,
    val dealerCards: List<PlayingCard>,
    val playerHand: PokerHand,
    val dealerHand: PokerHand,
    val ante: Int,
    val playBet: Int,
    val status: ThreeCardStatus,
    val dealerQualified: Boolean,
    val payout: Int,
    val resultText: String,
) {
    val net: Int get() = payout - ante - playBet
}

private fun dealerQualifies(hand: PokerHand): Boolean =
    hand.category != PokerCategory.HIGH_CARD || hand.tiebreak.first() >= 12

internal fun dealThreeCard(
    ante: Int,
    random: Random = Random.Default,
    forcedDeck: List<PlayingCard>? = null,
): ThreeCardRound {
    require(ante > 0) { "底注必须大于 0" }
    val deck = forcedDeck ?: buildShoe(1, random)
    require(deck.size >= 6) { "三张牌扑克至少需要六张牌" }
    val player = deck.take(3)
    val dealer = deck.drop(3).take(3)
    return ThreeCardRound(
        playerCards = player,
        dealerCards = dealer,
        playerHand = evaluateThreeCard(player),
        dealerHand = evaluateThreeCard(dealer),
        ante = ante,
        playBet = 0,
        status = ThreeCardStatus.DECISION,
        dealerQualified = dealerQualifies(evaluateThreeCard(dealer)),
        payout = 0,
        resultText = "看完自己的三张牌，选择弃牌或跟注",
    )
}

/** 跟注并摊牌；跟注额与底注相同。 */
internal fun playThreeCard(round: ThreeCardRound): ThreeCardRound {
    if (round.status != ThreeCardStatus.DECISION) return round
    val playBet = round.ante
    val qualified = round.dealerQualified
    val playerWins = round.playerHand > round.dealerHand

    val payout = when {
        !qualified -> round.ante * 2 + playBet
        playerWins -> {
            val bonus = when (round.playerHand.category) {
                PokerCategory.STRAIGHT_FLUSH -> round.ante * 5
                PokerCategory.THREE_OF_A_KIND -> round.ante * 4
                PokerCategory.STRAIGHT -> round.ante
                else -> 0
            }
            round.ante * 2 + playBet * 2 + bonus
        }
        else -> 0
    }

    val text = when {
        !qualified -> "庄家 ${round.dealerHand.label} 不达标，底注胜出、跟注退回"
        playerWins -> "闲 ${round.playerHand.label} 胜过庄 ${round.dealerHand.label}"
        round.playerHand == round.dealerHand -> "牌型相同，庄家胜"
        else -> "闲 ${round.playerHand.label} 不敌庄 ${round.dealerHand.label}"
    }
    return round.copy(
        playBet = playBet,
        status = ThreeCardStatus.SETTLED,
        payout = payout,
        resultText = text,
    )
}

internal fun foldThreeCard(round: ThreeCardRound): ThreeCardRound =
    if (round.status != ThreeCardStatus.DECISION) {
        round
    } else {
        round.copy(
            status = ThreeCardStatus.SETTLED,
            payout = 0,
            resultText = "弃牌，损失底注 ${round.ante} 金币",
        )
    }

/** 老虎机图案。 */
internal enum class SlotSymbol(
    val label: String,
    val weight: Int,
    val tripleMultiplier: Int,
) {
    SEVEN("7", 2, 50),
    BAR("BAR", 3, 25),
    BELL("🔔", 4, 15),
    CHERRY("🍒", 5, 10),
    LEMON("柠", 6, 8),
    STAR("★", 8, 6),

    /** 触发免费旋转的散牌，不参与成对与三条。 */
    SCATTER("💎", 2, 0),
}

/** 三个散牌触发的免费旋转次数。 */
internal const val SLOT_FREE_SPINS = 8

/** 免费旋转期间再中三个散牌追加的次数。 */
internal const val SLOT_RETRIGGER_SPINS = 5

/** 免费旋转期间所有赔付的倍数。 */
internal const val SLOT_BONUS_MULTIPLIER = 2

internal data class SlotResult(
    val reels: List<SlotSymbol>,
    val stake: Int,
    val payout: Int,
    /** 三个散牌触发的免费旋转次数，其余情况为 0。 */
    val freeSpins: Int = 0,
) {
    val net: Int get() = payout - stake
    val isTriple: Boolean get() = reels[0] == reels[1] && reels[1] == reels[2]
    val scatterCount: Int get() = reels.count { it == SlotSymbol.SCATTER }
    val resultText: String
        get() = when {
            freeSpins > 0 -> "三个 ${SlotSymbol.SCATTER.label}，触发 $freeSpins 次免费旋转"
            scatterCount == 2 -> "两个 ${SlotSymbol.SCATTER.label}，返还本金"
            payout <= 0 -> "三个图案没有凑成组合"
            isTriple -> "三个 ${reels[0].label}，命中 ${reels[0].tripleMultiplier} 倍"
            reels.count { it == SlotSymbol.SEVEN } == 2 -> "两个 7，命中 5 倍"
            else -> "凑成一对，返还 2 倍"
        }
}

/**
 * 免费旋转回合。
 *
 * 回合内不扣下注，每局按 [SLOT_BONUS_MULTIPLIER] 倍赔付并当场计入金币，
 * 因此中途退出也不会漏掉已赢的奖励。再中三个散牌会追加旋转次数。
 */
internal data class SlotBonus(
    val totalSpins: Int = 0,
    val remainingSpins: Int = 0,
    val earned: Int = 0,
    val retriggers: Int = 0,
) {
    val active: Boolean get() = remainingSpins > 0

    /** 用掉一次免费旋转，并按是否再次触发散牌追加次数。 */
    fun advance(gain: Int, retriggered: Boolean): SlotBonus {
        val extra = if (retriggered) SLOT_RETRIGGER_SPINS else 0
        return copy(
            totalSpins = totalSpins + extra,
            remainingSpins = (remainingSpins - 1 + extra).coerceAtLeast(0),
            earned = earned + gain,
            retriggers = retriggers + if (retriggered) 1 else 0,
        )
    }
}

private fun pickSlotSymbol(random: Random): SlotSymbol {
    val total = SlotSymbol.entries.sumOf { it.weight }
    var roll = random.nextInt(total)
    SlotSymbol.entries.forEach { symbol ->
        roll -= symbol.weight
        if (roll < 0) return symbol
    }
    return SlotSymbol.STAR
}

/**
 * 转一次老虎机。
 *
 * 散牌单独按数量结算：三个触发免费旋转并返还两倍，两个返还本金。
 * 其余三个相同按图案倍数赔付；两个 7 为 5 倍，任意一对返还 2 倍。
 */
internal fun spinSlot(
    stake: Int,
    random: Random = Random.Default,
    forcedReels: List<SlotSymbol>? = null,
): SlotResult {
    require(stake > 0) { "下注金额必须大于 0" }
    val reels = forcedReels?.also { require(it.size == 3) }
        ?: List(3) { pickSlotSymbol(random) }
    val scatters = reels.count { it == SlotSymbol.SCATTER }
    // 散牌不占赔付线，剩下一两个图案才可能成对。
    val paid = reels.filter { it != SlotSymbol.SCATTER }
    val payout = when {
        scatters == 3 -> stake * 2
        scatters == 2 -> stake
        scatters == 1 -> when {
            paid[0] == paid[1] && paid[0] == SlotSymbol.SEVEN -> stake * 5
            paid[0] == paid[1] -> stake * 2
            else -> 0
        }
        reels[0] == reels[1] && reels[1] == reels[2] ->
            stake * reels[0].tripleMultiplier
        reels.count { it == SlotSymbol.SEVEN } == 2 -> stake * 5
        reels[0] == reels[1] || reels[1] == reels[2] || reels[0] == reels[2] ->
            stake * 2
        else -> 0
    }
    return SlotResult(
        reels = reels,
        stake = stake,
        payout = payout,
        freeSpins = if (scatters == 3) SLOT_FREE_SPINS else 0,
    )
}