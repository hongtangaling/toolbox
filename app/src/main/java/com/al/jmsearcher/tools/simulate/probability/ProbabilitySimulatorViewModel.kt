package com.al.jmsearcher.tools.simulate.probability

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/**
 * 概率模拟器状态。
 *
 * 概率变化时清空上一次结果和累计统计，避免把不同概率的模拟混在一起；
 * 只切换抽奖次数时保留累计数据。
 */
internal class ProbabilitySimulatorViewModel : ViewModel() {

    var probabilityText by mutableStateOf("1")
        private set

    var drawCount by mutableIntStateOf(10)
        private set

    var lastRound by mutableStateOf<SimulationRound?>(null)
        private set

    var totalDraws by mutableIntStateOf(0)
        private set

    var totalWins by mutableIntStateOf(0)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    fun onProbabilityChange(value: String) {
        val sanitized = sanitizeProbabilityInput(value)
        if (sanitized == probabilityText) return
        probabilityText = sanitized
        lastRound = null
        totalDraws = 0
        totalWins = 0
        errorMessage = null
    }

    fun selectDrawCount(value: Int) {
        if (value == drawCount) return
        drawCount = value
        lastRound = null
        errorMessage = null
    }

    fun runSimulation() {
        val probability = parseProbability(probabilityText)
        if (probability == null) {
            errorMessage = "请输入 0–100 之间的中奖概率"
            return
        }
        val round = simulateDraws(drawCount, probability)
        lastRound = round
        totalDraws += round.draws
        totalWins += round.wins
        errorMessage = null
    }

    fun resetTotals() {
        totalDraws = 0
        totalWins = 0
    }
}