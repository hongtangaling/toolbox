package com.al.jmsearcher.tools.simulate.probability

import kotlin.math.pow
import kotlin.random.Random

/** 一次模拟的结果：抽了多少次、中了几次，以及每次的明细。 */
internal data class SimulationRound(
    val probabilityPercent: Double,
    val draws: Int,
    val wins: Int,
    val outcomes: List<Boolean>,
)

/**
 * 按独立同分布假设模拟 [draws] 次抽奖。
 *
 * 每次用 [0, 100) 的随机数和中奖概率比较；概率会被限制在 0–100 之间。
 * 现实抽奖可能带保底、概率递增或库存限制，这里不考虑这些机制。
 */
internal fun simulateDraws(
    draws: Int,
    probabilityPercent: Double,
    random: Random = Random.Default,
): SimulationRound {
    require(draws > 0) { "抽奖次数必须大于 0" }
    val probability = probabilityPercent.coerceIn(0.0, 100.0)
    val outcomes = List(draws) { random.nextDouble(100.0) < probability }
    return SimulationRound(
        probabilityPercent = probability,
        draws = draws,
        wins = outcomes.count { it },
        outcomes = outcomes,
    )
}

/** 理论期望中奖次数：次数 × 单次概率。 */
internal fun expectedWins(draws: Int, probabilityPercent: Double): Double =
    draws * probabilityPercent.coerceIn(0.0, 100.0) / 100.0

/** 至少中一次的理论概率：1 − (1 − p)^次数，返回 0–1。 */
internal fun atLeastOneWinProbability(draws: Int, probabilityPercent: Double): Double {
    val probability = probabilityPercent.coerceIn(0.0, 100.0) / 100.0
    return when {
        probability <= 0.0 -> 0.0
        probability >= 1.0 -> 1.0
        else -> 1.0 - (1.0 - probability).pow(draws)
    }
}

/**
 * 过滤概率输入：只保留数字和一个小数点，逗号当作小数点。
 *
 * 最多 7 个字符，足够输入 `100.000`，也避免误粘贴一长串内容。
 */
internal fun sanitizeProbabilityInput(raw: String): String {
    val builder = StringBuilder()
    var dotSeen = false
    for (character in raw) {
        when {
            character.isDigit() -> builder.append(character)
            (character == '.' || character == ',' || character == '，') && !dotSeen -> {
                builder.append('.')
                dotSeen = true
            }
        }
        if (builder.length >= 7) break
    }
    return builder.toString()
}

/** 解析用户输入的概率；空值、非法数字或超出 0–100 时返回 null。 */
internal fun parseProbability(text: String): Double? {
    val trimmed = text.trim().trimEnd('.')
    if (trimmed.isEmpty()) return null
    val value = trimmed.toDoubleOrNull() ?: return null
    return value.takeIf { it in 0.0..100.0 }
}