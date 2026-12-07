package com.al.jmsearcher.tools.device.noise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class NoiseMeterTest {

    @Test
    fun aWeightingMatchesReferenceCurve() {
        // IEC 61672 A 加权曲线在几个常用频点的参考值
        assertEquals(0.0, aWeightingDb(1_000.0), 0.1)
        assertEquals(-19.1, aWeightingDb(100.0), 0.2)
        assertEquals(-50.4, aWeightingDb(20.0), 0.5)
        assertEquals(-2.5, aWeightingDb(10_000.0), 0.3)
        assertTrue(aWeightingDb(2_000.0) > 0.0)
    }

    @Test
    fun rmsAndPeakFollowAmplitude() {
        val samples = sine(amplitude = 16_000.0, frequency = 1_000.0)

        val levels = analyzeBlock(samples, NOISE_SAMPLE_RATE, calibrationDb = 100.0)

        // 16000/32768 约为半满量程：RMS -9.2 dBFS，峰值 -6.2 dBFS
        assertEquals(90.8, levels.rmsDb, 0.2)
        assertEquals(93.8, levels.peakDb, 0.2)
    }

    @Test
    fun aWeightingLeavesOneKilohertzAlmostUnchanged() {
        val samples = sine(amplitude = 8_000.0, frequency = 1_000.0)

        val levels = analyzeBlock(samples, NOISE_SAMPLE_RATE, calibrationDb = 100.0)

        assertEquals(levels.rmsDb, levels.aWeightedDb, 0.3)
    }

    @Test
    fun aWeightingAttenuatesLowFrequency() {
        val samples = sine(amplitude = 8_000.0, frequency = 100.0)

        val levels = analyzeBlock(samples, NOISE_SAMPLE_RATE, calibrationDb = 100.0)

        assertEquals(19.1, levels.rmsDb - levels.aWeightedDb, 0.8)
    }

    @Test
    fun silenceProducesFiniteFloorLevel() {
        val levels = analyzeBlock(ShortArray(NOISE_FFT_SIZE), NOISE_SAMPLE_RATE, 100.0)

        assertTrue(levels.rmsDb.isFinite())
        assertTrue(levels.aWeightedDb.isFinite())
        assertTrue(levels.peakDb.isFinite())
        assertEquals(-20.0, levels.rmsDb, 0.001)
        assertEquals(-20.0, levels.aWeightedDb, 0.001)
    }

    @Test
    fun waveformDownsamplesToRequestedPoints() {
        val samples = sine(amplitude = 12_000.0, frequency = 500.0)

        val waveform = waveformOf(samples, 256)

        assertEquals(256, waveform.size)
        assertTrue(waveform.all { it in -1f..1f })
        assertTrue(waveform.max() > 0.2f)
        assertTrue(waveform.min() < -0.2f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun analyzeBlockRejectsNonPowerOfTwo() {
        analyzeBlock(ShortArray(1_000), NOISE_SAMPLE_RATE, 100.0)
    }

    private fun sine(
        amplitude: Double,
        frequency: Double,
        size: Int = NOISE_FFT_SIZE,
    ): ShortArray = ShortArray(size) { index ->
        (amplitude * sin(2.0 * PI * frequency * index / NOISE_SAMPLE_RATE)).toInt().toShort()
    }
}