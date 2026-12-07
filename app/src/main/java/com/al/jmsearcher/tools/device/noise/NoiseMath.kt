package com.al.jmsearcher.tools.device.noise

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 采样率：44.1 kHz 足够覆盖人耳范围，兼容性也最好。 */
internal const val NOISE_SAMPLE_RATE = 44_100

/** 每块 4096 个样本，约 93 ms 更新一次读数。 */
internal const val NOISE_FFT_SIZE = 4_096

/** 波形只保留 512 个点，足够画一条平滑的示波器曲线。 */
internal const val NOISE_WAVEFORM_POINTS = 512

internal const val CALIBRATION_MIN_DB = 70f
internal const val CALIBRATION_MAX_DB = 130f
internal const val CALIBRATION_DEFAULT_DB = 100f

/** 一块 PCM16 音频的分析结果，单位均为 dB。 */
internal data class BlockLevels(
    val rmsDb: Double,
    val aWeightedDb: Double,
    val peakDb: Double,
)

/**
 * 计算一块 PCM16 样本的 RMS 声级、A 加权声级与峰值声级。
 *
 * - RMS 用未加窗样本直接计算，代表这块音频的平均能量；
 * - A 加权先加 Hann 窗做 FFT，再按 IEC 61672 的 A 曲线逐频点加权，
 *   用 Parseval 定理还原成加权后的均方值；
 * - 峰值取块内最大瞬时幅度。
 *
 * 样本按 32768 归一化后叠加 [calibrationDb]，得到近似声压级。
 * 手机麦克风没有校准，绝对值只能作为相对参考。
 */
internal fun analyzeBlock(
    samples: ShortArray,
    sampleRate: Int = NOISE_SAMPLE_RATE,
    calibrationDb: Double = CALIBRATION_DEFAULT_DB.toDouble(),
): BlockLevels {
    require(samples.size > 1 && (samples.size and (samples.size - 1)) == 0) {
        "音频块长度必须是 2 的幂"
    }
    val size = samples.size
    val real = DoubleArray(size)
    val imaginary = DoubleArray(size)
    var sumSquares = 0.0
    var peak = 0.0
    var windowPower = 0.0

    for (index in 0 until size) {
        val value = samples[index] / 32768.0
        sumSquares += value * value
        peak = max(peak, abs(value))
        val window = hannWindow(index, size)
        windowPower += window * window
        real[index] = value * window
    }

    val rmsDb = levelFromMeanSquare(sumSquares / size, calibrationDb)
    val peakDb = levelFromPeak(peak, calibrationDb)

    fft(real, imaginary)

    val meanWindowPower = windowPower / size
    var weightedPower = 0.0
    for (bin in 1 until size / 2) {
        val frequency = bin.toDouble() * sampleRate / size
        val power = real[bin] * real[bin] + imaginary[bin] * imaginary[bin]
        weightedPower += power * aWeightingPowerGain(frequency)
    }
    val weightedMeanSquare = if (meanWindowPower > 0.0) {
        2.0 * weightedPower / (size.toDouble() * size * meanWindowPower)
    } else {
        0.0
    }

    return BlockLevels(
        rmsDb = rmsDb,
        aWeightedDb = levelFromMeanSquare(weightedMeanSquare, calibrationDb),
        peakDb = peakDb,
    )
}

/**
 * IEC 61672 A 加权曲线的增益，单位 dB。
 *
 * 1000 Hz 时为 0 dB；100 Hz 约 -19.1 dB；20 Hz 约 -50.4 dB。
 */
internal fun aWeightingDb(frequencyHz: Double): Double {
    val frequency = frequencyHz.coerceAtLeast(1.0)
    val square = frequency * frequency
    val numerator = A_F4_SQUARED * square * square
    val denominator = (square + A_F1_SQUARED) *
        sqrt((square + A_F2_SQUARED) * (square + A_F3_SQUARED)) *
        (square + A_F4_SQUARED)
    return 20.0 * log10(numerator / denominator) + 2.0
}

/**
 * 把一块样本降采样成固定点数的波形，取每个区间内绝对值最大的样本。
 *
 * 返回值在 -1..1 之间，保留正负号，界面可以直接画示波器曲线。
 */
internal fun waveformOf(samples: ShortArray, points: Int = NOISE_WAVEFORM_POINTS): FloatArray {
    if (points <= 0 || samples.isEmpty()) return FloatArray(0)
    val result = FloatArray(points)
    val step = samples.size.toDouble() / points
    for (index in 0 until points) {
        val start = (index * step).toInt()
        val end = minOf(samples.size, maxOf(start + 1, ((index + 1) * step).toInt()))
        var value = 0
        var cursor = start
        while (cursor < end) {
            if (abs(samples[cursor].toInt()) > abs(value)) value = samples[cursor].toInt()
            cursor += 1
        }
        result[index] = (value / 32768f).coerceIn(-1f, 1f)
    }
    return result
}

private fun aWeightingPowerGain(frequencyHz: Double): Double {
    if (frequencyHz < 1.0) return 0.0
    return 10.0.pow(aWeightingDb(frequencyHz) / 10.0)
}

/** 与 [aWeightingDb] 共用的极点频率（Hz）。 */
private const val A_F1 = 20.598997
private const val A_F2 = 107.65265
private const val A_F3 = 737.86223
private const val A_F4 = 12194.217
private val A_F1_SQUARED = A_F1 * A_F1
private val A_F2_SQUARED = A_F2 * A_F2
private val A_F3_SQUARED = A_F3 * A_F3
private val A_F4_SQUARED = A_F4 * A_F4

/** 低于这个均方值时视为静音，避免 log10(0) 得到 -Infinity。 */
private const val MIN_MEAN_SQUARE = 1e-12
private const val MIN_PEAK = 1e-6

private fun levelFromMeanSquare(meanSquare: Double, calibrationDb: Double): Double =
    10.0 * log10(max(meanSquare, MIN_MEAN_SQUARE)) + calibrationDb

private fun levelFromPeak(peak: Double, calibrationDb: Double): Double =
    20.0 * log10(max(peak, MIN_PEAK)) + calibrationDb

private fun hannWindow(index: Int, size: Int): Double =
    0.5 * (1.0 - cos(2.0 * PI * index / (size - 1)))

/** 原地基 2 快速傅里叶变换（Cooley-Tukey），长度必须是 2 的幂。 */
private fun fft(real: DoubleArray, imaginary: DoubleArray) {
    val size = real.size
    require(size == imaginary.size && size and (size - 1) == 0) { "FFT 长度必须是 2 的幂" }

    var reversed = 0
    for (index in 1 until size) {
        var bit = size shr 1
        while (reversed and bit != 0) {
            reversed = reversed xor bit
            bit = bit shr 1
        }
        reversed = reversed xor bit
        if (index < reversed) {
            val realTemp = real[index]
            real[index] = real[reversed]
            real[reversed] = realTemp
            val imaginaryTemp = imaginary[index]
            imaginary[index] = imaginary[reversed]
            imaginary[reversed] = imaginaryTemp
        }
    }

    var length = 2
    while (length <= size) {
        val angle = -2.0 * PI / length
        val stepReal = cos(angle)
        val stepImaginary = sin(angle)
        var start = 0
        while (start < size) {
            var currentReal = 1.0
            var currentImaginary = 0.0
            val half = length / 2
            for (offset in 0 until half) {
                val evenIndex = start + offset
                val oddIndex = evenIndex + half
                val oddReal = real[oddIndex] * currentReal - imaginary[oddIndex] * currentImaginary
                val oddImaginary = real[oddIndex] * currentImaginary + imaginary[oddIndex] * currentReal
                val evenReal = real[evenIndex]
                val evenImaginary = imaginary[evenIndex]

                real[evenIndex] = evenReal + oddReal
                imaginary[evenIndex] = evenImaginary + oddImaginary
                real[oddIndex] = evenReal - oddReal
                imaginary[oddIndex] = evenImaginary - oddImaginary

                val nextReal = currentReal * stepReal - currentImaginary * stepImaginary
                currentImaginary = currentReal * stepImaginary + currentImaginary * stepReal
                currentReal = nextReal
            }
            start += length
        }
        length = length shl 1
    }
}