package com.al.jmsearcher.tools.entertainment.casino

import kotlin.random.Random

/**
 * 视频扑克的结算牌型，按经典 9/6 Jacks or Better 的赔率表给倍数。
 *
 * [multiplier] 是「每一份押注」的赔付倍数：押 5000 押中两对，回收 10000。
 * J 以上对子是 1 倍，也就是只退回本钱——这是真实视频扑克的规矩，
 * 一对小牌根本不赔，两对才开始赚。
 */
internal enum class VideoPokerHand(val label: String, val multiplier: Int) {
    ROYAL_FLUSH("皇家同花顺", 250),
    STRAIGHT_FLUSH("同花顺", 50),
    FOUR_OF_A_KIND("四条", 25),
    FULL_HOUSE("葫芦", 9),
    FLUSH("同花", 6),
    STRAIGHT("顺子", 4),
    THREE_OF_A_KIND("三条", 3),
    TWO_PAIR("两对", 2),
    JACKS_OR_BETTER("J 以上对子", 1),
    NOTHING("没成牌", 0),
}

/** 赔率表按倍数从高到低排，界面直接照着遍历。 */
internal val VIDEO_POKER_PAYOUTS: List<VideoPokerHand> =
    VideoPokerHand.entries.filter { it.multiplier > 0 }

internal enum class VideoPokerStatus { HOLDING, SETTLED }

internal data class VideoPokerRound(
    /** 洗好的整副牌，前五张是发出去的手牌，换牌从第六张起取。 */
    val deck: List<PlayingCard>,
    /** 当前摊在桌上的五张牌；换牌后就是最终牌。 */
    val cards: List<PlayingCard>,
    /** 被玩家标记留下的位次，取值 0..4。 */
    val held: Set<Int>,
    val stake: Int,
    val status: VideoPokerStatus,
    /** 当前五张牌的牌型；换牌前是初盘牌型，换牌后是结算牌型。 */
    val hand: VideoPokerHand,
    /** 回收金额，含本钱。没成牌为 0。 */
    val payout: Int,
    val resultText: String,
) {
    /** 本局净额。J 以上对子只退本钱，净额正好是 0。 */
    val net: Int get() = payout - stake

    /** 还要换几张：没标记的位次都要换掉。 */
    val drawCount: Int get() = 5 - held.size
}

/**
 * 判定五张牌的牌型。
 *
 * A 在 [PlayingCard.rank] 里是 1，所以顺子要认两种特殊形态：
 * 10-J-Q-K-A（A 当最大）与 A-2-3-4-5（A 当最小，俗称轮子）。
 */
internal fun evaluateVideoPoker(cards: List<PlayingCard>): VideoPokerHand {
    require(cards.size == 5) { "视频扑克必须正好五张牌" }
    val ranks = cards.map { it.rank }.sorted()
    val distinct = ranks.distinct()
    val counts = ranks.groupingBy { it }.eachCount()
    val shape = counts.values.sorted()
    val flush = cards.all { it.suit == cards.first().suit }
    val wheel = distinct == listOf(1, 10, 11, 12, 13)
    val straight = distinct.size == 5 && (
        distinct.last() - distinct.first() == 4 || wheel
        )
    val pairRank = counts.entries.firstOrNull { it.value == 2 }?.key

    return when {
        flush && wheel -> VideoPokerHand.ROYAL_FLUSH
        flush && straight -> VideoPokerHand.STRAIGHT_FLUSH
        shape == listOf(1, 4) -> VideoPokerHand.FOUR_OF_A_KIND
        shape == listOf(2, 3) -> VideoPokerHand.FULL_HOUSE
        flush -> VideoPokerHand.FLUSH
        straight -> VideoPokerHand.STRAIGHT
        shape == listOf(1, 1, 3) -> VideoPokerHand.THREE_OF_A_KIND
        shape == listOf(1, 2, 2) -> VideoPokerHand.TWO_PAIR
        // 一对要 J（11）以上才赔，A 在 rank 里是 1，单独放行。
        pairRank != null && (pairRank == 1 || pairRank >= 11) ->
            VideoPokerHand.JACKS_OR_BETTER
        else -> VideoPokerHand.NOTHING
    }
}

/**
 * 发一局：五张牌摊开，等玩家标记要留的牌。
 *
 * 发牌不扣金币——换牌时按整局净额一次入账，一局正好一条流水。
 */
internal fun dealVideoPoker(
    stake: Int,
    random: Random = Random.Default,
    forcedDeck: List<PlayingCard>? = null,
): VideoPokerRound {
    require(stake > 0) { "押注必须大于 0" }
    val deck = forcedDeck ?: buildShoe(1, random)
    // 发五张、最坏还要换五张。
    require(deck.size >= 10) { "视频扑克至少需要十张牌" }
    val cards = deck.take(5)
    return VideoPokerRound(
        deck = deck,
        cards = cards,
        held = emptySet(),
        stake = stake,
        status = VideoPokerStatus.HOLDING,
        hand = evaluateVideoPoker(cards),
        payout = 0,
        resultText = "标记要留下的牌，换牌后按牌型结算",
    )
}

/** 点一下切换某张牌的保留状态。 */
internal fun toggleVideoPokerHold(round: VideoPokerRound, index: Int): VideoPokerRound {
    if (round.status != VideoPokerStatus.HOLDING || index !in 0..4) return round
    val held = if (index in round.held) round.held - index else round.held + index
    return round.copy(held = held)
}

/**
 * 换牌并结算：保留的位次不动，其余按牌堆顺序补新牌。
 *
 * 五张全留也可以直接摊牌——那是「已经成型，不再换」。
 */
internal fun drawVideoPoker(round: VideoPokerRound): VideoPokerRound {
    if (round.status != VideoPokerStatus.HOLDING) return round
    val pool = round.deck.drop(5).iterator()
    val cards = round.cards.mapIndexed { index, card ->
        if (index in round.held) card else pool.next()
    }
    val hand = evaluateVideoPoker(cards)
    val payout = round.stake * hand.multiplier
    return round.copy(
        cards = cards,
        status = VideoPokerStatus.SETTLED,
        hand = hand,
        payout = payout,
        resultText = videoPokerResultText(hand, payout, round.stake),
    )
}

/**
 * 结算说明只讲牌型，净额交给结果横幅和牌桌上的小字——同一句话写三遍就成了噪音。
 */
private fun videoPokerResultText(
    hand: VideoPokerHand,
    payout: Int,
    stake: Int,
): String = when {
    hand == VideoPokerHand.NOTHING -> "没成牌，五张都没凑上"
    payout == stake -> "${hand.label}只退回本钱"
    else -> "${hand.label} ${hand.multiplier} 倍"
}
