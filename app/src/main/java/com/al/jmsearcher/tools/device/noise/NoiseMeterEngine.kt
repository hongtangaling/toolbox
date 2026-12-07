package com.al.jmsearcher.tools.device.noise

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.max

/** 一次读数：当前声级、当前块峰值与本次测量最大值，附带用于绘图的波形。 */
internal data class NoiseReading(
    val levelDb: Double,
    val peakDb: Double,
    val maxDb: Double,
    val waveform: FloatArray,
)

/**
 * 麦克风采集与声级计算。
 *
 * 在独立线程里循环读取 4096 个 PCM16 样本（约 93 ms），
 * 每满一块就计算一次 RMS / A 加权 / 峰值并回调。
 * 只在前台使用，不写文件、不联网。
 */
internal class NoiseMeterEngine(
    private val onReading: (NoiseReading) -> Unit,
    private val onError: (String) -> Unit,
    private val onStopped: () -> Unit = {},
    private val sampleRate: Int = NOISE_SAMPLE_RATE,
    private val blockSize: Int = NOISE_FFT_SIZE,
) {

    @Volatile
    var aWeighted: Boolean = false

    @Volatile
    var calibrationDb: Double = CALIBRATION_DEFAULT_DB.toDouble()

    @Volatile
    private var running = false

    @Volatile
    private var sessionMaxDb = Double.NEGATIVE_INFINITY

    private var record: AudioRecord? = null
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    fun resetMax() {
        sessionMaxDb = Double.NEGATIVE_INFINITY
    }

    /** 启动采集；返回 false 表示初始化失败，具体原因通过 [onError] 回调。 */
    fun start(): Boolean {
        if (running) return true
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) {
            onError("当前设备不支持麦克风采集。")
            return false
        }
        val bufferSize = max(minBuffer, blockSize * 2 * 4)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (error: Exception) {
            onError(error.message ?: "麦克风初始化失败")
            return false
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("麦克风初始化失败，可能被其他应用占用。")
            return false
        }

        sessionMaxDb = Double.NEGATIVE_INFINITY
        record = recorder
        running = true
        val worker = Thread({ captureLoop(recorder) }, "noise-meter")
        worker.isDaemon = true
        thread = worker
        worker.start()
        return true
    }

    /** 停止采集并等待采集线程退出（最多 800 ms）。 */
    fun stop() {
        running = false
        runCatching { record?.stop() }
        thread?.join(800)
        thread = null
    }

    private fun captureLoop(recorder: AudioRecord) {
        val block = ShortArray(blockSize)
        var filled = 0
        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                onError("无法开始录音，请检查麦克风是否被占用。")
                return
            }
            while (running) {
                val read = recorder.read(block, filled, block.size - filled, AudioRecord.READ_BLOCKING)
                if (read > 0) {
                    filled += read
                    if (filled == block.size) {
                        publish(block)
                        filled = 0
                    }
                } else if (read < 0) {
                    if (running) onError("读取麦克风失败（错误码 $read）。")
                    return
                }
            }
        } catch (error: Throwable) {
            if (running) onError(error.message ?: "录音线程异常")
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            if (record === recorder) record = null
            running = false
            onStopped()
        }
    }

    private fun publish(samples: ShortArray) {
        val levels = analyzeBlock(samples, sampleRate, calibrationDb)
        val level = if (aWeighted) levels.aWeightedDb else levels.rmsDb
        val maxDb = max(sessionMaxDb, level)
        sessionMaxDb = maxDb
        onReading(
            NoiseReading(
                levelDb = level,
                peakDb = levels.peakDb,
                maxDb = maxDb,
                waveform = waveformOf(samples, NOISE_WAVEFORM_POINTS),
            ),
        )
    }
}