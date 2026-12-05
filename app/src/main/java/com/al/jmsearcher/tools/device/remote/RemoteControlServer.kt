package com.al.jmsearcher.tools.device.remote

import com.al.jmsearcher.tools.network.isAllowedShareClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 远程控屏用的轻量 HTTP 服务器。
 *
 * 提供三个接口，全部位于随机令牌路径 `/t/<token>/` 下：
 * - `GET /`：浏览器控制页；
 * - `GET /stream`：MJPEG 实时画面；
 * - `POST /input`：点击、滑动、长按与返回/主页/多任务。
 *
 * 安全边界：
 * - 只接受私有网段、100.64/10（Tailscale）与回环客户端，公网地址直接断开；
 * - 页面和输入接口都必须带正确令牌；
 * - 输入接口只接受 `application/json`，请求体上限 8KB；
 * - 不提供 TLS，只应在可信局域网或 Tailscale 等加密虚拟局域网中使用。
 */
internal class RemoteControlServer(
    private val pageHtml: ByteArray,
    val token: String = newRemoteControlToken(),
    bindAddress: String = DEFAULT_BIND_ADDRESS,
    port: Int = REMOTE_CONTROL_DEFAULT_PORT,
    private val log: (String) -> Unit = {},
    private val onInput: (RemoteInputCommand) -> Boolean = { false },
    private val onViewersChanged: (Int) -> Unit = {},
) : Closeable {

    private val server = ServerSocket(port, 50, InetAddress.getByName(bindAddress))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sockets = ConcurrentHashMap.newKeySet<Closeable>()
    private val viewers = ConcurrentHashMap.newKeySet<MjpegClient>()
    private val activeConnections = AtomicInteger()
    private var acceptJob: Job? = null

    @Volatile
    private var latestFrame: ByteArray? = null

    @Volatile
    private var closed = false

    val localPort: Int get() = server.localPort

    /** 当前正在接收 MJPEG 画面的观看端数量。 */
    val viewerCount: Int get() = viewers.size

    /** 控制页路径，例如 `/t/ab12cd34ef/`。 */
    val controlPath: String get() = "/t/$token/"

    fun start() {
        if (acceptJob != null || closed) return
        acceptJob = scope.launch { acceptLoop() }
    }

    /** 由录屏管线调用；线程安全，多个观看端共享同一份 JPEG 字节。 */
    fun publishFrame(jpeg: ByteArray) {
        if (closed || jpeg.isEmpty()) return
        latestFrame = jpeg
        viewers.forEach { it.offer(jpeg) }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { server.close() }
        acceptJob?.cancel()
        acceptJob = null
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
        viewers.forEach { it.stop() }
        viewers.clear()
        onViewersChanged(0)
        scope.cancel()
    }

    private suspend fun acceptLoop() {
        while (scope.isActive) {
            val client = try {
                server.accept()
            } catch (_: SocketException) {
                break
            } catch (error: IOException) {
                if (!closed) log("接受连接失败：${error.message}")
                continue
            }

            val remote = client.inetAddress
            if (!isAllowedShareClient(remote, allowGlobalIpv6 = false)) {
                log("拒绝非私有网段客户端：${remote.hostAddress}")
                runCatching { client.close() }
                continue
            }
            if (activeConnections.incrementAndGet() > MAX_CONNECTIONS) {
                activeConnections.decrementAndGet()
                runCatching { writeText(client, 503, "Service Unavailable", "连接数过多，请稍后重试") }
                runCatching { client.close() }
                continue
            }

            sockets += client
            scope.launch {
                try {
                    handle(client)
                } finally {
                    sockets -= client
                    runCatching { client.close() }
                    activeConnections.decrementAndGet()
                }
            }
        }
    }

    private fun handle(client: Socket) {
        val remote = client.inetAddress.hostAddress ?: "unknown"
        try {
            client.soTimeout = HEADER_TIMEOUT_MS
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            val head = readHead(input) ?: return
            val request = parseRequest(head) ?: run {
                writeText(output, 400, "Bad Request", "请求格式不正确")
                return
            }
            route(request, input, output)
        } catch (error: IOException) {
            if (!closed) log("处理 $remote 的请求失败：${error.message}")
        }
    }

    private fun route(
        request: Request,
        input: InputStream,
        output: OutputStream,
    ) {
        val target = request.target
        val basePath = controlPath
        if (target == basePath.dropLast(1)) {
            writeHead(
                output,
                301,
                "Moved Permanently",
                listOf(
                    "Location" to basePath,
                    "Content-Length" to "0",
                    "Cache-Control" to "no-store",
                ),
            )
            output.flush()
            return
        }
        if (!target.startsWith(basePath)) {
            writeText(output, 404, "Not Found", "页面不存在，请确认链接是否完整")
            return
        }

        when (target.removePrefix(basePath)) {
            "", "index.html" -> servePage(request.method, output)
            "stream" -> {
                if (request.method != "GET") {
                    writeText(
                        output,
                        405,
                        "Method Not Allowed",
                        "视频流只支持 GET",
                        listOf("Allow" to "GET"),
                    )
                } else {
                    serveStream(output)
                }
            }
            "input" -> handleInput(request, input, output)
            else -> writeText(output, 404, "Not Found", "页面不存在，请确认链接是否完整")
        }
    }

    private fun servePage(method: String, output: OutputStream) {
        if (method != "GET" && method != "HEAD") {
            writeText(
                output,
                405,
                "Method Not Allowed",
                "控制页只支持 GET / HEAD",
                listOf("Allow" to "GET, HEAD"),
            )
            return
        }
        val headOnly = method == "HEAD"
        writeHead(
            output,
            200,
            "OK",
            listOf(
                "Content-Type" to "text/html; charset=utf-8",
                "Content-Length" to pageHtml.size.toString(),
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
                "X-Frame-Options" to "DENY",
                "Referrer-Policy" to "no-referrer",
                "Content-Security-Policy" to
                    "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; " +
                    "script-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'",
            ),
        )
        if (!headOnly) output.write(pageHtml)
        output.flush()
    }

    private fun serveStream(output: OutputStream) {
        writeHeadRaw(
            output,
            200,
            "OK",
            listOf(
                "Content-Type" to "multipart/x-mixed-replace; boundary=frame",
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
                "Connection" to "close",
            ),
        )
        output.flush()

        val client = MjpegClient()
        viewers += client
        onViewersChanged(viewers.size)
        latestFrame?.let { client.offer(it) }
        try {
            while (!closed && !client.closed) {
                val frame = client.take() ?: break
                if (frame.isEmpty()) break
                output.write("--frame\r\n".toByteArray(Charsets.ISO_8859_1))
                output.write("Content-Type: image/jpeg\r\n".toByteArray(Charsets.ISO_8859_1))
                output.write("Content-Length: ${frame.size}\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                output.write(frame)
                output.write("\r\n".toByteArray(Charsets.ISO_8859_1))
                output.flush()
            }
        } catch (_: IOException) {
            // 观看端关闭浏览器或网络中断，正常结束。
        } finally {
            client.stop()
            viewers -= client
            onViewersChanged(viewers.size)
        }
    }

    private fun handleInput(
        request: Request,
        input: InputStream,
        output: OutputStream,
    ) {
        if (request.method != "POST") {
            writeText(
                output,
                405,
                "Method Not Allowed",
                "输入接口只支持 POST",
                listOf("Allow" to "POST"),
            )
            return
        }
        if (request.contentType?.startsWith("application/json", ignoreCase = true) != true) {
            writeText(output, 415, "Unsupported Media Type", "请求体必须是 application/json")
            return
        }
        if (request.contentLength < 0) {
            writeText(output, 411, "Length Required", "缺少 Content-Length")
            return
        }
        if (request.contentLength > MAX_INPUT_BYTES) {
            writeText(output, 413, "Payload Too Large", "输入事件过大")
            return
        }

        val body = ByteArray(request.contentLength)
        var offset = 0
        while (offset < body.size) {
            val read = input.read(body, offset, body.size - offset)
            if (read < 0) break
            offset += read
        }
        if (offset != body.size) {
            writeText(output, 400, "Bad Request", "请求体不完整")
            return
        }

        val command = parseRemoteInput(String(body, Charsets.UTF_8))
        if (command == null) {
            writeText(output, 400, "Bad Request", "输入事件格式不正确")
            return
        }
        if (onInput(command)) {
            writeJson(output, 200, "OK", """{"ok":true}""")
        } else {
            writeJson(
                output,
                409,
                "Conflict",
                """{"ok":false,"error":"未开启无障碍服务或会话已停止"}""",
            )
        }
    }

    private fun parseRequest(head: ByteArray): Request? {
        val text = String(head, Charsets.ISO_8859_1)
        val lines = text.split("\r\n")
        val parts = lines.firstOrNull()?.split(' ')?.filter { it.isNotEmpty() } ?: return null
        if (parts.size != 3) return null
        val method = parts[0].uppercase(Locale.ROOT)
        val version = parts[2]
        if (version != "HTTP/1.1" && version != "HTTP/1.0") return null
        if (method !in ALLOWED_METHODS) return null
        val target = parts[1].substringBefore('?')
        if (!target.startsWith("/")) return null

        var contentLength = -1
        var contentType: String? = null
        for (line in lines.drop(1)) {
            val index = line.indexOf(':')
            if (index <= 0) continue
            val name = line.substring(0, index).trim().lowercase(Locale.ROOT)
            val value = line.substring(index + 1).trim()
            when (name) {
                "content-length" -> contentLength = value.toIntOrNull() ?: return null
                "content-type" -> contentType = value
            }
        }
        // 超长请求体仍交给路由回 413 并关闭连接，不在这里丢弃请求行。
        return Request(method, target, contentLength, contentType)
    }

    private fun readHead(input: InputStream): ByteArray? {
        val output = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val value = input.read()
            if (value < 0) return null
            output.write(value)
            state = when {
                state == 0 && value == CR -> 1
                state == 1 && value == LF -> 2
                state == 2 && value == CR -> 3
                state == 3 && value == LF -> 4
                value == CR -> 1
                else -> 0
            }
            if (state == 4) return output.toByteArray()
            if (output.size() > MAX_HEAD_BYTES) return null
        }
    }

    private fun writeJson(
        output: OutputStream,
        code: Int,
        phrase: String,
        json: String,
    ) {
        val body = json.toByteArray(Charsets.UTF_8)
        writeHead(
            output,
            code,
            phrase,
            listOf(
                "Content-Type" to "application/json; charset=utf-8",
                "Content-Length" to body.size.toString(),
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
            ),
        )
        output.write(body)
        output.flush()
    }

    private fun writeText(
        client: Socket,
        code: Int,
        phrase: String,
        message: String,
    ) {
        runCatching {
            client.soTimeout = HEADER_TIMEOUT_MS
            writeText(
                BufferedOutputStream(client.getOutputStream()),
                code,
                phrase,
                message,
            )
        }
    }

    private fun writeText(
        output: OutputStream,
        code: Int,
        phrase: String,
        message: String,
        extra: List<Pair<String, String>> = emptyList(),
    ) {
        val body = message.toByteArray(Charsets.UTF_8)
        val headers = mutableListOf(
            "Content-Type" to "text/plain; charset=utf-8",
            "Content-Length" to body.size.toString(),
            "X-Content-Type-Options" to "nosniff",
        )
        headers += extra
        writeHead(output, code, phrase, headers)
        output.write(body)
        output.flush()
    }

    private fun writeHead(
        output: OutputStream,
        code: Int,
        phrase: String,
        headers: List<Pair<String, String>>,
    ) {
        writeHeadRaw(
            output,
            code,
            phrase,
            headers + ("Connection" to "close"),
        )
    }

    private fun writeHeadRaw(
        output: OutputStream,
        code: Int,
        phrase: String,
        headers: List<Pair<String, String>>,
    ) {
        val text = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(phrase).append("\r\n")
            headers.forEach { (name, value) ->
                append(name).append(": ").append(value).append("\r\n")
            }
            append("\r\n")
        }
        output.write(text.toByteArray(Charsets.ISO_8859_1))
    }

    private data class Request(
        val method: String,
        val target: String,
        val contentLength: Int,
        val contentType: String?,
    )

    private class MjpegClient {

        private val queue = ArrayBlockingQueue<ByteArray>(2)

        @Volatile
        var closed = false
            private set

        fun offer(frame: ByteArray) {
            if (closed) return
            if (!queue.offer(frame)) {
                queue.poll()
                queue.offer(frame)
            }
        }

        fun take(): ByteArray? = queue.take()

        fun stop() {
            if (closed) return
            closed = true
            queue.clear()
            queue.offer(CLOSE_FRAME)
        }

        companion object {
            private val CLOSE_FRAME = ByteArray(0)
        }
    }

    companion object {
        const val DEFAULT_BIND_ADDRESS = "0.0.0.0"

        private const val MAX_CONNECTIONS = 24
        private const val MAX_HEAD_BYTES = 16 * 1024
        private const val MAX_INPUT_BYTES = 8 * 1024
        private const val HEADER_TIMEOUT_MS = 10_000
        private const val CR = 13
        private const val LF = 10

        private val ALLOWED_METHODS = setOf("GET", "HEAD", "POST")
    }
}