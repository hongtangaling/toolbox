package com.al.jmsearcher.tools.simulate.probability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ProbabilitySimulatorTest {

    @Test
    fun zeroProbabilityNeverWins() {
        val round = simulateDraws(100, 0.0, Random(1))

        assertEquals(0, round.wins)
        assertEquals(100, round.outcomes.size)
        assertTrue(round.outcomes.none { it })
    }

    @Test
    fun fullProbabilityAlwaysWins() {
        val round = simulateDraws(50, 100.0, Random(2))

        assertEquals(50, round.wins)
        assertTrue(round.outcomes.all { it })
    }

    @Test
    fun probabilityOutsideRangeIsClamped() {
        val low = simulateDraws(10, -5.0, Random(3))
        val high = simulateDraws(10, 250.0, Random(4))

        assertEquals(0.0, low.probabilityPercent, 0.0)
        assertEquals(0, low.wins)
        assertEquals(100.0, high.probabilityPercent, 0.0)
        assertEquals(10, high.wins)
    }

    @Test
    fun sameSeedProducesSameOutcomes() {
        val first = simulateDraws(100, 35.0, Random(2024))
        val second = simulateDraws(100, 35.0, Random(2024))

        assertEquals(first.outcomes, second.outcomes)
        assertEquals(first.wins, second.wins)
        assertEquals(first.wins, first.outcomes.count { it })
    }

    @Test
    fun manyDrawsApproximateTheConfiguredRate() {
        // 固定种子，结果确定；10000 次、30% 的中奖率应落在合理区间内
        val round = simulateDraws(10_000, 30.0, Random(42))
        val observed = round.wins / 10000.0

        assertEquals(0.30, observed, 0.02)
    }

    @Test
    fun expectedWinsIsDrawsTimesProbability() {
        assertEquals(0.1, expectedWins(10, 1.0), 1e-9)
        assertEquals(2.5, expectedWins(100, 2.5), 1e-9)
        assertEquals(10.0, expectedWins(10, 100.0), 1e-9)
        assertEquals(0.0, expectedWins(10, -1.0), 1e-9)
    }

    @Test
    fun atLeastOneWinMatchesKnownValues() {
        // 1% 抽 100 次至少中一次约 63.40%，不是 100%
        assertEquals(0.6339676587, atLeastOneWinProbability(100, 1.0), 1e-9)
        assertEquals(0.6513215599, atLeastOneWinProbability(10, 10.0), 1e-9)
        assertEquals(0.6358303199, atLeastOneWinProbability(50, 2.0), 1e-9)
        assertEquals(0.0, atLeastOneWinProbability(100, 0.0), 0.0)
        assertEquals(1.0, atLeastOneWinProbability(100, 100.0), 0.0)
    }

    @Test
    fun sanitizerKeepsDigitsAndOneDecimalPoint() {
        assertEquals("12.5", sanitizeProbabilityInput("12.5"))
        assertEquals("1.5", sanitizeProbabilityInput("1,5"))
        assertEquals("1.5", sanitizeProbabilityInput("1，5"))
        assertEquals("12.56", sanitizeProbabilityInput("12.5.6"))
        assertEquals("", sanitizeProbabilityInput("abc"))
        assertEquals("1234567", sanitizeProbabilityInput("1234567890"))
    }

    @Test
    fun sanitizerAcceptsTypingTrailingDecimalPoint() {
        assertEquals("1.", sanitizeProbabilityInput("1."))
        assertEquals(".", sanitizeProbabilityInput("."))
    }

    @Test
    fun parserAcceptsValidProbabilities() {
        assertEquals(1.0, parseProbability("1")!!, 0.0)
        assertEquals(0.6, parseProbability("0.6")!!, 0.0)
        assertEquals(100.0, parseProbability("100")!!, 0.0)
        assertEquals(0.0, parseProbability("0.")!!, 0.0)
        assertEquals(50.0, parseProbability(" 50 ")!!, 0.0)
    }

    @Test
    fun parserRejectsInvalidInput() {
        assertNull(parseProbability(""))
        assertNull(parseProbability("."))
        assertNull(parseProbability("abc"))
        assertNull(parseProbability("100.1"))
        assertNull(parseProbability("-1"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun nonPositiveDrawCountIsRejected() {
        simulateDraws(0, 10.0)
    }
}