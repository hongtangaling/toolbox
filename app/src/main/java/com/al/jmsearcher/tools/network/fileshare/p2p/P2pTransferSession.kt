package com.al.jmsearcher.tools.network.fileshare.p2p

import android.os.SystemClock
import com.al.jmsearcher.tools.network.fileshare.ShareFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/**
 * 在已建立的 DataChannel 上跑一套很小的文件传输协议。
 *
 * 发送端先发 manifest，再逐个文件发送 `file` 头、二进制分块和带 SHA-256 的
 * `file_end`；接收端每保存完一个文件回一条 ack，发送端收到 ack 才继续下一个。
 * DataChannel 本身可靠有序，分块主要用于背压和进度展示。
 */
internal class P2pTransferSession(
    private val role: P2pRole,
    private val files: List<ShareFile>,
    private val connection: P2pConnection,
    private val fileStore: P2pFileStore,
    private val scope: CoroutineScope,
    private val callbacks: Callbacks,
) {

    internal interface Callbacks {
        fun onState(state: P2pState)
        fun onError(message: String)
        fun onCompleted(sentCount: Int, receivedFiles: List<String>)
    }

    private sealed interface Incoming {
        data class Text(val value: String) : Incoming
        data class Binary(val bytes: ByteArray) : Incoming
    }

    private data class Ack(val index: Int, val ok: Boolean, val error: String)

    private data class FileMeta(
        val index: Int,
        val name: String,
        val size: Long,
        val mime: String,
    )

    private val incoming = Channel<Incoming>(capacity = 128)
    private val acks = Channel<Ack>(capacity = Channel.UNLIMITED)
    private val receivedLabels = mutableListOf<String>()

    private var started = false
    private var finished = false
    private var lastProgressAt = 0L

    private var sink: P2pFileStore.Sink? = null
    private var currentMeta: FileMeta? = null
    private var digest: MessageDigest? = null
    private var currentBytes = 0L
    private var totalFiles = 0

    init {
        scope.launch {
            for (frame in incoming) {
                when (frame) {
                    is Incoming.Text -> handleText(frame.value)
                    is Incoming.Binary -> handleBinary(frame.bytes)
                }
                if (finished) break
            }
        }
    }

    /** 连接建立后调用；发送端从第一个文件开始推，接收端等待 manifest。 */
    fun start() {
        if (started || finished) return
        started = true
        if (role == P2pRole.SENDER) {
            callbacks.onState(P2pState.Connected)
            scope.launch { sendAll() }
        } else {
            callbacks.onState(P2pState.Connected)
        }
    }

    fun onText(text: String) {
        if (finished) return
        runBlocking { incoming.send(Incoming.Text(text)) }
    }

    fun onBinary(bytes: ByteArray) {
        if (finished) return
        runBlocking { incoming.send(Incoming.Binary(bytes)) }
    }

    fun onClosed(reason: String) {
        if (finished) return
        fail("连接已断开：$reason")
    }

    private suspend fun sendAll() {
        if (files.isEmpty()) {
            fail("没有可发送的文件")
            return
        }
        val manifest = JSONObject().apply {
            put("type", P2pProtocol.TYPE_MANIFEST)
            put(
                "files",
                JSONArray().apply {
                    files.forEach { file ->
                        put(
                            JSONObject().apply {
                                put("name", file.name)
                                put("size", file.size)
                                put("mime", file.mimeType)
                            },
                        )
                    }
                },
            )
        }
        if (!sendText(manifest.toString())) {
            fail("无法发送文件清单，数据通道可能已关闭")
            return
        }

        files.forEachIndexed { index, file ->
            if (finished) return
            val header = JSONObject().apply {
                put("type", P2pProtocol.TYPE_FILE)
                put("index", index)
                put("name", file.name)
                put("size", file.size)
                put("mime", file.mimeType)
            }
            if (!sendText(header.toString())) {
                fail("发送文件信息失败")
                return
            }

            val input = runCatching { file.open() }.getOrNull()
            if (input == null) {
                fail("无法读取文件：${file.name}")
                return
            }
            val fileDigest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            input.use { stream ->
                val buffer = ByteArray(P2pProtocol.CHUNK_SIZE)
                while (true) {
                    if (finished) return
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    fileDigest.update(buffer, 0, count)
                    val chunk = if (count == buffer.size) buffer.copyOf() else buffer.copyOf(count)
                    if (!sendBinary(chunk)) {
                        fail("发送文件分块超时：${file.name}")
                        return
                    }
                    done += count
                    reportProgress(index, files.size, file.name, done, file.size)
                }
            }

            val fileEnd = JSONObject().apply {
                put("type", P2pProtocol.TYPE_FILE_END)
                put("index", index)
                put("sha256", fileDigest.hex())
            }
            if (!sendText(fileEnd.toString())) {
                fail("发送文件校验信息失败")
                return
            }

            val ack = withTimeoutOrNull(P2pProtocol.ACK_TIMEOUT_MS) {
                var received: Ack
                do {
                    received = acks.receive()
                } while (received.index != index)
                received
            }
            if (ack == null) {
                fail("等待对方确认超时，传输可能已中断")
                return
            }
            if (!ack.ok) {
                fail("对方保存文件失败：${ack.error.ifBlank { "未知原因" }}")
                return
            }
            reportProgress(index + 1, files.size, file.name, file.size.coerceAtLeast(0), file.size)
        }

        if (!sendText(JSONObject().put("type", P2pProtocol.TYPE_DONE).toString())) {
            fail("发送完成标记失败")
            return
        }
        finished = true
        callbacks.onCompleted(files.size, emptyList())
    }

    private suspend fun handleText(text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (json == null) {
            fail("收到无法解析的控制消息")
            return
        }
        when (json.optString("type")) {
            P2pProtocol.TYPE_MANIFEST -> handleManifest(json)
            P2pProtocol.TYPE_FILE -> handleFileHeader(json)
            P2pProtocol.TYPE_FILE_END -> handleFileEnd(json)
            P2pProtocol.TYPE_DONE -> handleDone()
            P2pProtocol.TYPE_ACK -> {
                acks.trySend(
                    Ack(
                        index = json.optInt("index", -1),
                        ok = json.optBoolean("ok", false),
                        error = json.optString("error"),
                    ),
                )
            }
            else -> fail("收到未知的控制消息")
        }
    }

    private fun handleManifest(json: JSONObject) {
        if (role != P2pRole.RECEIVER) return
        val array = json.optJSONArray("files") ?: run {
            fail("文件清单无效")
            return
        }
        if (array.length() == 0 || array.length() > P2pProtocol.MAX_FILES) {
            fail("文件数量超出限制")
            return
        }
        totalFiles = array.length()
    }

    private fun handleFileHeader(json: JSONObject) {
        if (role != P2pRole.RECEIVER) return
        if (sink != null) {
            fail("文件传输顺序异常")
            return
        }
        val meta = FileMeta(
            index = json.optInt("index", -1),
            name = json.optString("name").ifBlank { "received.bin" },
            size = json.optLong("size", -1L),
            mime = json.optString("mime").ifBlank { "application/octet-stream" },
        )
        if (meta.index < 0) {
            fail("文件序号无效")
            return
        }
        val opened = runCatching { fileStore.open(meta.name, meta.mime) }
            .getOrElse {
                fail("无法创建接收文件：${it.message ?: "未知错误"}")
                return
            }
        sink = opened
        currentMeta = meta
        digest = MessageDigest.getInstance("SHA-256")
        currentBytes = 0L
        reportProgress(meta.index, totalFiles.coerceAtLeast(meta.index + 1), meta.name, 0, meta.size)
    }

    private fun handleBinary(bytes: ByteArray) {
        if (role != P2pRole.RECEIVER) return
        val activeSink = sink ?: run {
            fail("收到没有文件头的分块")
            return
        }
        val meta = currentMeta ?: return
        runCatching {
            activeSink.stream.write(bytes)
            digest?.update(bytes)
        }.onFailure {
            fileStore.abort(activeSink)
            sink = null
            fail("写入文件失败：${it.message ?: "存储空间不足"}")
            return
        }
        currentBytes += bytes.size
        reportProgress(
            meta.index,
            totalFiles.coerceAtLeast(meta.index + 1),
            meta.name,
            currentBytes,
            meta.size,
        )
    }

    private fun handleFileEnd(json: JSONObject) {
        if (role != P2pRole.RECEIVER) return
        val activeSink = sink ?: run {
            fail("没有正在接收的文件")
            return
        }
        val meta = currentMeta ?: return
        val expected = json.optString("sha256")
        val actual = digest?.hex().orEmpty()

        runCatching { activeSink.stream.close() }
            .onFailure {
                fileStore.abort(activeSink)
                sink = null
                fail("关闭文件失败：${it.message ?: "未知错误"}")
                return
            }

        if (expected.isNotBlank() && !expected.equals(actual, ignoreCase = true)) {
            fileStore.abort(activeSink)
            sink = null
            sendAck(meta.index, ok = false, error = "SHA-256 校验失败")
            fail("文件校验失败：${meta.name}。文件可能损坏，已删除。")
            return
        }

        fileStore.finish(activeSink)
        receivedLabels += activeSink.label
        sink = null
        currentMeta = null
        digest = null
        sendAck(meta.index, ok = true, error = "")
        callbacks.onState(P2pState.Connected)
    }

    private fun handleDone() {
        if (role != P2pRole.RECEIVER) return
        if (sink != null) {
            val activeSink = sink
            sink = null
            activeSink?.let { fileStore.abort(it) }
            fail("传输结束但最后一个文件不完整")
            return
        }
        finished = true
        callbacks.onCompleted(0, receivedLabels.toList())
    }

    private fun sendAck(index: Int, ok: Boolean, error: String) {
        val json = JSONObject().apply {
            put("type", P2pProtocol.TYPE_ACK)
            put("index", index)
            put("ok", ok)
            if (!ok) put("error", error)
        }
        connection.sendText(json.toString())
    }

    private suspend fun sendText(text: String): Boolean {
        val deadline = SystemClock.elapsedRealtime() + SEND_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            if (connection.bufferedAmount() <= P2pProtocol.MAX_BUFFERED_BYTES &&
                connection.sendText(text)
            ) {
                return true
            }
            delay(10)
        }
        return false
    }

    private suspend fun sendBinary(bytes: ByteArray): Boolean {
        val deadline = SystemClock.elapsedRealtime() + SEND_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            if (connection.bufferedAmount() <= P2pProtocol.MAX_BUFFERED_BYTES &&
                connection.sendBinary(bytes)
            ) {
                return true
            }
            delay(10)
        }
        return false
    }

    private fun reportProgress(
        index: Int,
        count: Int,
        name: String,
        done: Long,
        total: Long,
    ) {
        val now = SystemClock.elapsedRealtime()
        if (done != total && now - lastProgressAt < PROGRESS_INTERVAL_MS) return
        lastProgressAt = now
        callbacks.onState(
            P2pState.Transferring(
                sending = role == P2pRole.SENDER,
                fileIndex = index,
                fileCount = count,
                fileName = name,
                doneBytes = done,
                totalBytes = total,
            ),
        )
    }

    private fun fail(message: String) {
        if (finished) return
        finished = true
        sink?.let { fileStore.abort(it) }
        sink = null
        callbacks.onError(message)
    }

    private fun MessageDigest.hex(): String =
        digest().joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xFF) }

    private companion object {
        const val SEND_TIMEOUT_MS = 30_000L
        const val PROGRESS_INTERVAL_MS = 150L
    }
}