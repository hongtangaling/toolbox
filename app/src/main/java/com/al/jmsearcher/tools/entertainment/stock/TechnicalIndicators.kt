package com.al.jmsearcher.tools.entertainment.stock

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 布林带的一根取值：中轨是移动平均，上下轨由标准差外扩得到。 */
internal data class BollBand(
    val middle: Double,
    val upper: Double,
    val lower: Double,
)

/** MACD 的一根取值；柱状图按国内软件习惯取 DIF 与 DEA 差值的两倍。 */
internal data class MacdPoint(
    val dif: Double,
    val dea: Double,
    val histogram: Double,
)

/**
 * 一段 K 线的技术指标结果。
 *
 * 所有序列与 [DailyBar] 一一对应，前几根因为样本不足会是 null。
 */
internal data class TechnicalAnalysis(
    val closes: List<Double>,
    val ma5: List<Double?>,
    val ma10: List<Double?>,
    val boll: List<BollBand?>,
    val rsi: List<Double?>,
    val macd: List<MacdPoint?>,
    val score: Int,
    val verdict: String,
    val summary: String,
)

/** 简单移动平均；样本不足的位置返回 null。 */
internal fun simpleMovingAverage(values: List<Double>, period: Int): List<Double?> {
    if (values.isEmpty() || period <= 0) return List(values.size) { null }
    val result = MutableList<Double?>(values.size) { null }
    var sum = 0.0
    values.forEachIndexed { index, value ->
        sum += value
        if (index >= period) sum -= values[index - period]
        if (index >= period - 1) result[index] = sum / period
    }
    return result
}

/** RSI(period)，使用 Wilder 平滑；样本不足的位置返回 null。 */
internal fun rsiSeries(values: List<Double>, period: Int = 14): List<Double?> {
    if (period <= 0 || values.size <= period) return List(values.size) { null }
    val result = MutableList<Double?>(values.size) { null }
    var gain = 0.0
    var loss = 0.0
    for (index in 1..period) {
        val delta = values[index] - values[index - 1]
        if (delta > 0) gain += delta else loss -= delta
    }
    var averageGain = gain / period
    var averageLoss = loss / period
    result[period] = rsiValue(averageGain, averageLoss)
    for (index in period + 1 until values.size) {
        val delta = values[index] - values[index - 1]
        val up = if (delta > 0) delta else 0.0
        val down = if (delta < 0) -delta else 0.0
        averageGain = (averageGain * (period - 1) + up) / period
        averageLoss = (averageLoss * (period - 1) + down) / period
        result[index] = rsiValue(averageGain, averageLoss)
    }
    return result
}

private fun rsiValue(averageGain: Double, averageLoss: Double): Double =
    if (averageLoss <= 1e-12) 100.0 else 100.0 - 100.0 / (1.0 + averageGain / averageLoss)

/** BOLL(period, multiplier)，使用总体标准差。 */
internal fun bollSeries(
    values: List<Double>,
    period: Int = 20,
    multiplier: Double = 2.0,
): List<BollBand?> {
    if (period <= 0 || values.size < period) return List(values.size) { null }
    val result = MutableList<BollBand?>(values.size) { null }
    for (index in period - 1 until values.size) {
        val window = values.subList(index - period + 1, index + 1)
        val middle = window.average()
        val variance = window.sumOf { (it - middle) * (it - middle) } / period
        val deviation = sqrt(variance)
        result[index] = BollBand(
            middle = middle,
            upper = middle + multiplier * deviation,
            lower = middle - multiplier * deviation,
        )
    }
    return result
}

/** MACD(fast, slow, signal)，EMA 从第一根开始递推。 */
internal fun macdSeries(
    values: List<Double>,
    fastPeriod: Int = 12,
    slowPeriod: Int = 26,
    signalPeriod: Int = 9,
): List<MacdPoint?> {
    if (values.isEmpty()) return emptyList()
    val fast = exponentialMovingAverage(values, fastPeriod)
    val slow = exponentialMovingAverage(values, slowPeriod)
    val dif = values.indices.map { fast[it] - slow[it] }
    val dea = exponentialMovingAverage(dif, signalPeriod)
    return dif.indices.map { index ->
        val histogram = (dif[index] - dea[index]) * 2.0
        MacdPoint(dif = dif[index], dea = dea[index], histogram = histogram)
    }
}

private fun exponentialMovingAverage(values: List<Double>, period: Int): List<Double> {
    if (values.isEmpty()) return emptyList()
    val weight = 2.0 / (period + 1)
    var current = values.first()
    return values.mapIndexed { index, value ->
        if (index == 0) {
            current = value
        } else {
            current = value * weight + current * (1.0 - weight)
        }
        current
    }
}

/** 把 K 线转换成指标序列，并给出一句人话总结。 */
internal fun analyzeTechnicals(bars: List<DailyBar>): TechnicalAnalysis {
    val closes = bars.map { it.close }
    val ma5 = simpleMovingAverage(closes, 5)
    val ma10 = simpleMovingAverage(closes, 10)
    val boll = bollSeries(closes)
    val rsi = rsiSeries(closes)
    val macd = macdSeries(closes)
    val signals = ArrayList<String>()
    var score = 0

    val lastClose = closes.lastOrNull()
    val lastMa5 = ma5.lastOrNull()
    val lastMa10 = ma10.lastOrNull()
    if (lastClose != null && lastMa5 != null) {
        if (lastClose >= lastMa5) score++ else score--
    }
    if (lastMa5 != null && lastMa10 != null) {
        if (lastMa5 >= lastMa10) score++ else score--
        val previousMa5 = ma5.getOrNull(ma5.lastIndex - 1)
        val previousMa10 = ma10.getOrNull(ma10.lastIndex - 1)
        if (previousMa5 != null && previousMa10 != null) {
            if (previousMa5 <= previousMa10 && lastMa5 > lastMa10) {
                signals += "MA5 上穿 MA10（金叉）"
            } else if (previousMa5 >= previousMa10 && lastMa5 < lastMa10) {
                signals += "MA5 下穿 MA10（死叉）"
            }
        }
    }

    val lastMacd = macd.lastOrNull()
    if (lastMacd != null && bars.size >= 26) {
        if (lastMacd.histogram >= 0) score++ else score--
        val previousMacd = macd.getOrNull(macd.lastIndex - 1)
        if (previousMacd != null) {
            if (previousMacd.histogram <= 0 && lastMacd.histogram > 0) {
                signals += "MACD 金叉"
            } else if (previousMacd.histogram >= 0 && lastMacd.histogram < 0) {
                signals += "MACD 死叉"
            }
        }
    }

    val lastRsi = rsi.lastOrNull()
    if (lastRsi != null) {
        if (lastRsi >= 55) score++
        if (lastRsi <= 45) score--
        if (lastRsi >= 70) signals += "RSI 超买"
        if (lastRsi <= 30) signals += "RSI 超卖"
    }

    val verdict = when {
        score >= 2 -> "偏多"
        score <= -2 -> "偏空"
        else -> "震荡"
    }
    val summary = buildString {
        append(technicalSummaryHint(signals, lastClose, lastMa5, lastMa10))
        if (lastRsi != null) {
            append(" · RSI ")
            append(String.format(Locale.US, "%.0f", lastRsi))
        }
        append(" · 综合")
        append(verdict)
    }
    return TechnicalAnalysis(
        closes = closes,
        ma5 = ma5,
        ma10 = ma10,
        boll = boll,
        rsi = rsi,
        macd = macd,
        score = score,
        verdict = verdict,
        summary = summary,
    )
}

/**
 * 研判摘要的第一段：有交叉信号时列出信号，没有信号时用均线排列描述当前结构。
 *
 * 只按「均线纠缠」一句话概括会和后面的「综合偏空 / 偏多」打架，
 * 所以无信号时也要说清楚是多头、空头还是粘合。
 */
internal fun technicalSummaryHint(
    signals: List<String>,
    lastClose: Double?,
    lastMa5: Double?,
    lastMa10: Double?,
): String = when {
    signals.isNotEmpty() -> signals.joinToString(" · ")
    lastClose == null || lastMa5 == null || lastMa10 == null -> "样本不足，暂无信号"
    lastClose >= lastMa5 && lastMa5 >= lastMa10 -> "均线多头排列"
    lastClose <= lastMa5 && lastMa5 <= lastMa10 -> "均线空头排列"
    else -> "均线粘合，等待方向选择"
}

/** 由盘口、逐笔成交与均线推导出的多空情绪，0 偏空、100 偏多。 */
internal data class MarketSentiment(
    val score: Int,
    val label: String,
    val bidRatio: Double,
    val activeBuyRatio: Double,
    val trendLabel: String,
    val trendScore: Double,
)

/**
 * 汇总当前模拟盘面的多空情绪。
 *
 * 三个分量都只读取本地确定性行情：五档买卖挂单量、最近逐笔成交的
 * 主动买入占比、现价与 MA5/MA10 的相对位置。它只用于展示，不参与
 * 撮合，也不改变价格。
 */
internal fun StockAsset.marketSentiment(now: Long): MarketSentiment? {
    if (isRepo) return null
    val book = orderBook(now) ?: return null
    val bidQuantity = book.bids.sumOf { it.quantity }.toDouble()
    val askQuantity = book.asks.sumOf { it.quantity }.toDouble()
    val bidRatio = if (bidQuantity + askQuantity > 0.0) {
        bidQuantity / (bidQuantity + askQuantity)
    } else {
        0.5
    }

    val ticks = recentTicks(now, count = 40)
    val buyQuantity = ticks.filter { it.isBuy }.sumOf { it.quantity }.toDouble()
    val totalQuantity = ticks.sumOf { it.quantity }.toDouble()
    val activeBuyRatio = if (totalQuantity > 0.0) {
        buyQuantity / totalQuantity
    } else {
        0.5
    }

    val closes = dailyBars(now, 30).map { it.close }
    val ma5 = simpleMovingAverage(closes, 5).lastOrNull()
    val ma10 = simpleMovingAverage(closes, 10).lastOrNull()
    val last = closes.lastOrNull()
    val (trendLabel, trendScore) = when {
        last == null || ma5 == null || ma10 == null -> "样本不足" to 0.5
        last >= ma5 && ma5 >= ma10 -> "多头排列" to 1.0
        last <= ma5 && ma5 <= ma10 -> "空头排列" to 0.0
        else -> "均线纠缠" to 0.5
    }

    val score = ((bidRatio * 0.40 + activeBuyRatio * 0.35 + trendScore * 0.25) * 100)
        .roundToInt()
        .coerceIn(0, 100)
    val label = when {
        score >= 60 -> "偏多"
        score <= 40 -> "偏空"
        else -> "中性"
    }
    return MarketSentiment(
        score = score,
        label = label,
        bidRatio = bidRatio,
        activeBuyRatio = activeBuyRatio,
        trendLabel = trendLabel,
        trendScore = trendScore,
    )
}

/** 两个价格之间的相对偏离，用于界面上展示力度。 */
internal fun priceDeviationPercent(value: Double, reference: Double): Double =
    if (abs(reference) < 1e-12) 0.0 else (value - reference) / reference * 100.0