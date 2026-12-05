package com.al.jmsearcher.tools.network.fileshare.p2p

import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/** 二维码里携带的信令类型。 */
internal enum class P2pSignalKind {
    OFFER,
    ANSWER,
}

internal data class P2pSignal(
    val kind: P2pSignalKind,
    val sdp: String,
)

/**
 * 把 SDP 压缩后编码进二维码。
 *
 * WebRTC 的 SDP 包含大量重复字段和 ICE 候选，直接放进二维码会超过容量；
 * 先做 raw deflate 再走 URL 安全的 Base64，通常能压到 1KB 左右。
 */
internal object P2pSignaling {

    private const val PREFIX = "JMP2P1:"
    private const val VERSION = 1

    /** 二维码 L 级纠错、版本 40 的字节容量约为 2953，留一点余量。 */
    internal const val MAX_PAYLOAD_LENGTH = 2900

    private const val MAX_INFLATED_BYTES = 256 * 1024

    /** 允许配对码夹在聊天说明文字里，复制整条消息也能正确解析。 */
    private val TOKEN_PATTERN = Regex("JMP2P1:[A-Za-z0-9_-]+=*")

    fun encode(kind: P2pSignalKind, sdp: String): String {
        val json = JSONObject()
            .put("v", VERSION)
            .put("k", kind.name.lowercase())
            .put("sdp", sdp)
            .toString()
        val compressed = deflate(json.toByteArray(Charsets.UTF_8))
        val payload = PREFIX + compressed.toByteString().base64Url()
        require(payload.length <= MAX_PAYLOAD_LENGTH) {
            "信令数据过长（${payload.length} 字符），无法放入二维码"
        }
        return payload
    }

    fun decode(payload: String): P2pSignal {
        val token = TOKEN_PATTERN.find(payload)?.value
            ?: error("不是本应用的 P2P 配对码")
        val encoded = token.removePrefix(PREFIX)
        val compressed = encoded.decodeBase64()?.toByteArray() ?: error("二维码内容已损坏")
        val json = JSONObject(inflate(compressed).toString(Charsets.UTF_8))
        require(json.optInt("v") == VERSION) { "二维码版本不受支持，请升级应用" }
        val kind = when (json.optString("k")) {
            "offer" -> P2pSignalKind.OFFER
            "answer" -> P2pSignalKind.ANSWER
            else -> error("二维码类型无法识别")
        }
        val sdp = json.optString("sdp")
        require(sdp.isNotBlank()) { "二维码里没有有效的连接信息" }
        return P2pSignal(kind, sdp)
    }

    fun decodeOrNull(payload: String): P2pSignal? =
        runCatching { decode(payload) }.getOrNull()

    private fun deflate(bytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(bytes)
            deflater.finish()
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                if (count <= 0) break
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflate(bytes: ByteArray): ByteArray {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(bytes)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count == 0) break
                output.write(buffer, 0, count)
                require(output.size() <= MAX_INFLATED_BYTES) { "二维码数据异常" }
            }
            output.toByteArray()
        } finally {
            inflater.end()
        }
    }
}