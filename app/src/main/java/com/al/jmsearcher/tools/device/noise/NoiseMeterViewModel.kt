package com.al.jmsearcher.tools.device.noise

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 噪音分贝计的状态。
 *
 * 读数由采集线程通过 [StateFlow] 推送；加权方式、校准偏移和运行状态
 * 只在主线程修改。切换加权方式或校准偏移时会重置「最大值」，
 * 避免把两种量纲的读数混在一起。
 */
internal class NoiseMeterViewModel : ViewModel() {

    private val _reading = MutableStateFlow<NoiseReading?>(null)
    val reading: StateFlow<NoiseReading?> = _reading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val engine = NoiseMeterEngine(
        onReading = { _reading.value = it },
        onError = { _error.value = it },
        onStopped = { running = false },
    )

    var running by mutableStateOf(false)
        private set

    var aWeighted by mutableStateOf(false)
        private set

    var calibrationDb by mutableFloatStateOf(CALIBRATION_DEFAULT_DB)
        private set

    fun start() {
        _error.value = null
        engine.aWeighted = aWeighted
        engine.calibrationDb = calibrationDb.toDouble()
        running = engine.start()
    }

    fun stop() {
        engine.stop()
        running = false
    }

    fun selectAWeighted(value: Boolean) {
        if (value == aWeighted) return
        aWeighted = value
        engine.aWeighted = value
        resetMaxInternal()
    }

    fun setCalibration(value: Float) {
        val clamped = value.coerceIn(CALIBRATION_MIN_DB, CALIBRATION_MAX_DB)
        if (clamped == calibrationDb) return
        calibrationDb = clamped
        engine.calibrationDb = clamped.toDouble()
        resetMaxInternal()
    }

    fun resetMax() {
        resetMaxInternal()
    }

    private fun resetMaxInternal() {
        engine.resetMax()
        _reading.value = _reading.value?.let { it.copy(maxDb = it.levelDb) }
    }

    override fun onCleared() {
        engine.stop()
    }
}