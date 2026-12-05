package com.al.jmsearcher.tools.device.remote

import com.al.jmsearcher.tools.network.lanIpv4Addresses
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.SecureRandom

/** 网页控制端发来的一条输入事件。坐标统一使用 0..1 的归一化值。 */
internal sealed interface RemoteInputCommand {

    data class Tap(val x: Float, val y: Float) : RemoteInputCommand

    data class LongPress(val x: Float, val y: Float) : RemoteInputCommand

    data class Swipe(
        val points: List<RemotePoint>,
        val durationMs: Long,
    ) : RemoteInputCommand

    data class Key(val action: RemoteKeyAction) : RemoteInputCommand
}

internal data class RemotePoint(val x: Float, val y: Float)

internal enum class RemoteKeyAction {
    BACK,
    HOME,
    RECENTS,
}

/** 远程控屏的运行状态，前台服务与 Compose 界面共用。 */
internal sealed interface RemoteControlState {

    data object Idle : RemoteControlState

    data object Starting : RemoteControlState

    data class Running(
        val urls: List<String>,
        val token: String,
        val port: Int,
        val quality: RemoteControlQuality,
    ) : RemoteControlState

    data object Stopping : RemoteControlState

    data class Error(val message: String) : RemoteControlState
}

/**
 * 远程控屏的进程内状态。
 *
 * [sessionActive] 由前台服务维护，无障碍服务只在会话期间注入手势，避免它成为
 * 常驻的通用点击器；[inputReady] 表示无障碍服务当前是否已连接。
 */
internal object RemoteControlRepository {

    private val _state = MutableStateFlow<RemoteControlState>(RemoteControlState.Idle)
    val state: StateFlow<RemoteControlState> = _state.asStateFlow()

    private val _viewers = MutableStateFlow(0)
    val viewers: StateFlow<Int> = _viewers.asStateFlow()

    private val _inputReady = MutableStateFlow(false)
    val inputReady: StateFlow<Boolean> = _inputReady.asStateFlow()

    @Volatile
    private var sessionActive = false

    fun beginStarting() {
        _viewers.value = 0
        _state.value = RemoteControlState.Starting
    }

    fun markRunning(
        urls: List<String>,
        token: String,
        port: Int,
        quality: RemoteControlQuality,
    ) {
        _state.value = RemoteControlState.Running(
            urls = urls,
            token = token,
            port = port,
            quality = quality,
        )
    }

    fun markStopping() {
        _state.value = RemoteControlState.Stopping
    }

    fun markIdle() {
        sessionActive = false
        _viewers.value = 0
        _state.value = RemoteControlState.Idle
    }

    fun fail(message: String) {
        sessionActive = false
        _viewers.value = 0
        _state.value = RemoteControlState.Error(message)
    }

    fun setSessionActive(active: Boolean) {
        sessionActive = active
    }

    fun isSessionActive(): Boolean = sessionActive

    fun setViewers(count: Int) {
        _viewers.value = count.coerceAtLeast(0)
    }

    fun setInputReady(ready: Boolean) {
        _inputReady.value = ready
    }
}

/**
 * 画面质量档位。
 *
 * MJPEG 每一帧都是完整 JPEG，分辨率越高，手机编码与浏览器解码的 CPU 开销、
 * 带宽和触控延迟都会明显增加。默认用「流畅」优先保证可操作性。
 */
internal enum class RemoteControlQuality(
    val label: String,
    val longSide: Int,
    val jpegQuality: Int,
    val targetFps: Int,
) {
    SMOOTH("流畅", 960, 45, 10),
    BALANCED("标准", 1280, 55, 10),
    SHARP("清晰", 1600, 65, 8),
}

/** 远程控屏 HTTP 服务的默认端口。 */
internal const val REMOTE_CONTROL_DEFAULT_PORT = 8090

internal fun buildRemoteControlUrl(host: String, port: Int, token: String): String =
    "http://$host:$port/t/$token/"

/** 当前网络下可供控制端访问的链接；没有局域网/Tailscale 地址时返回空列表。 */
internal fun remoteControlUrls(port: Int, token: String): List<String> =
    lanIpv4Addresses().map { buildRemoteControlUrl(it, port, token) }

private const val REMOTE_TOKEN_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"
private const val REMOTE_TOKEN_LENGTH = 10

/** 生成控制页路径中的随机令牌；不知道链接的设备无法打开页面或发送输入。 */
internal fun newRemoteControlToken(): String {
    val random = SecureRandom()
    return buildString(REMOTE_TOKEN_LENGTH) {
        repeat(REMOTE_TOKEN_LENGTH) {
            append(REMOTE_TOKEN_ALPHABET[random.nextInt(REMOTE_TOKEN_ALPHABET.length)])
        }
    }
}

/**
 * 解析网页控制端 POST 的 JSON。
 *
 * 只接受 MVP 支持的四种事件；坐标缺失、非数字、点数过多或时长类型错误时返回 null，
 * 服务端会回复 400，而不是把可疑数据交给无障碍服务。坐标会钳制到 0..1，
 * 时长会钳制到 80..2000ms。
 */
internal fun parseRemoteInput(json: String): RemoteInputCommand? = runCatching {
    val objectValue = JSONObject(json)
    when (objectValue.optString("type")) {
        "tap" -> {
            val x = normalized(objectValue, "x") ?: return null
            val y = normalized(objectValue, "y") ?: return null
            RemoteInputCommand.Tap(x, y)
        }
        "longPress" -> {
            val x = normalized(objectValue, "x") ?: return null
            val y = normalized(objectValue, "y") ?: return null
            RemoteInputCommand.LongPress(x, y)
        }
        "swipe" -> {
            val array = objectValue.optJSONArray("points") ?: return null
            if (array.length() < 2 || array.length() > MAX_SWIPE_POINTS) return null
            val points = ArrayList<RemotePoint>(array.length())
            for (index in 0 until array.length()) {
                val point = array.optJSONObject(index) ?: return null
                val x = normalized(point, "x") ?: return null
                val y = normalized(point, "y") ?: return null
                points += RemotePoint(x, y)
            }
            val rawDuration = objectValue.opt("durationMs")
            val duration = when {
                rawDuration == null || rawDuration === JSONObject.NULL -> 300.0
                rawDuration is Number -> rawDuration.toDouble()
                else -> return null
            }
            if (duration.isNaN() || duration.isInfinite()) return null
            RemoteInputCommand.Swipe(
                points = points,
                durationMs = duration.toLong().coerceIn(MIN_SWIPE_MS, MAX_SWIPE_MS),
            )
        }
        "key" -> {
            val action = when (objectValue.optString("action").lowercase()) {
                "back" -> RemoteKeyAction.BACK
                "home" -> RemoteKeyAction.HOME
                "recents" -> RemoteKeyAction.RECENTS
                else -> return null
            }
            RemoteInputCommand.Key(action)
        }
        else -> null
    }
}.getOrNull()

private fun normalized(value: JSONObject, name: String): Float? {
    // 只接受 JSON 数字：org.json 的 optDouble 会把 "0.5" 这样的字符串也转成数字，
    // 这里显式拒绝，避免把非预期类型当成坐标。
    val raw = value.opt(name) as? Number ?: return null
    val number = raw.toDouble()
    if (number.isNaN() || number.isInfinite()) return null
    return number.toFloat().coerceIn(0f, 1f)
}

private const val MAX_SWIPE_POINTS = 12
private const val MIN_SWIPE_MS = 80L
private const val MAX_SWIPE_MS = 2_000L