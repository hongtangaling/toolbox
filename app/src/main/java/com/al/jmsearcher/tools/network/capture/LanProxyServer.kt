package com.al.jmsearcher.tools.network.capture

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 内网设备 HTTP 代理。
 *
 * 只接受私有网段客户端，把浏览器/App 的显式代理请求转发到目标服务器，
 * 同时把连接信息写入 [CaptureRepository]，复用本机抓包的展示与解码逻辑。
 *
 * 支持：
 * - 普通 HTTP 请求（绝对 URI / origin-form），明文请求与响应会被解码；
 * - CONNECT 隧道（HTTPS），只记录 SNI、目标与流量大小，不解密正文。
 *
 * 不支持的：UDP/QUIC、SOCKS、透明代理、WebSocket Upgrade。
 * 这是一个调试工具，不用于代理整个网络的匿名出口。
 */
internal class LanProxyServer(
    bindAddress: String = DEFAULT_BIND_ADDRESS,
    port: Int = DEFAULT_PORT,
    private val connectTimeoutMillis: Int = 10_000,
    private val headerTimeoutMillis: Int = 15_000,
    private val responseIdleTimeoutMillis: Int = 60_000,
    private val log: (String) -> Unit = {},
) : Closeable {

    private val server = ServerSocket(port, 50, InetAddress.getByName(bindAddress))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sockets = ConcurrentHashMap.newKeySet<Closeable>()
    private val activeConnections = AtomicInteger()
    private var acceptJob: Job? = null

    val localPort: Int get() = server.localPort

    fun start() {
        if (acceptJob != null) return
        acceptJob = scope.launch { acceptLoop() }
    }

    override fun close() {
        runCatching { server.close() }
        acceptJob?.cancel()
        acceptJob = null
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
        scope.cancel()
    }

    private suspend fun acceptLoop() {
        while (scope.isActive) {
            val client = try {
                server.accept()
            } catch (_: SocketException) {
                break
            } catch (error: IOException) {
                log("接受连接失败：${error.message}")
                continue
            }

            val remote = client.inetAddress
            // 私网校验可以避免这台手机变成对整个局域网开放的公共代理。
            if (!remote.isSiteLocalAddress && !remote.isLoopbackAddress) {
                runCatching { client.close() }
                continue
            }
            if (activeConnections.incrementAndGet() > MAX_CONNECTIONS) {
                activeConnections.decrementAndGet()
                runCatching { writeSimple(client, 503, "连接数过多") }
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

    private suspend fun handle(client: Socket) {
        try {
            client.soTimeout = headerTimeoutMillis
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            val head = readHead(input) ?: return
            val clientAddress = client.inetAddress.hostAddress ?: "unknown"

            when (val parsed = LanProxyProtocol.parse(head)) {
                is ProxyParseResult.Rejected ->
                    writeSimple(output, parsed.status, parsed.reason)

                is ProxyParseResult.Parsed ->
                    if (parsed.request.connect) {
                        openTunnel(client, input, output, clientAddress, parsed.request)
                    } else {
                        forwardHttp(client, input, output, clientAddress, parsed.request)
                    }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            // 客户端提前断开、代理停止都会走到这里。
            log("连接中断：${error.javaClass.simpleName}: ${error.message}")
        } catch (error: Exception) {
            log("处理连接失败：${error.javaClass.simpleName}: ${error.message}")
        }
    }

    /** CONNECT：建立原始 TCP 隧道，HTTPS 只可见 SNI 与流量。 */
    private suspend fun openTunnel(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        clientAddress: String,
        request: ProxyRequest,
    ) {
        val upstream = Socket()
        sockets += upstream
        try {
            try {
                upstream.connect(
                    InetSocketAddress(request.host, request.port),
                    connectTimeoutMillis,
                )
            } catch (error: IOException) {
                writeSimple(clientOut, 502, "无法连接 ${request.host}:${request.port}")
                return
            }

            val flow = CaptureRepository.newProxyTcpFlow(
                clientAddress = clientAddress,
                host = request.host,
                port = request.port,
            )
            upstream.inetAddress?.hostAddress?.takeIf { it.isNotBlank() }?.let {
                flow.remoteAddress = it
            }

            writeAscii(clientOut, "HTTP/1.1 200 Connection Established\r\n\r\n")
            client.soTimeout = 0
            upstream.soTimeout = 0

            // CONNECT 请求头本身不喂给 flow，否则会被识别成 HTTP，
            // 掩盖隧道内的 TLS/SNI 识别。
            relayBoth(
                client = client,
                clientIn = clientIn,
                clientOut = clientOut,
                upstream = upstream,
                upstreamIn = BufferedInputStream(upstream.getInputStream()),
                flow = flow,
            )
        } finally {
            sockets -= upstream
            runCatching { upstream.close() }
        }
    }

    /** 普通 HTTP：改写为 origin-form 后转发，并把明文喂给抓包解码器。 */
    private suspend fun forwardHttp(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        clientAddress: String,
        request: ProxyRequest,
    ) {
        val upstream = Socket()
        sockets += upstream
        try {
            try {
                upstream.connect(
                    InetSocketAddress(request.host, request.port),
                    connectTimeoutMillis,
                )
            } catch (error: IOException) {
                writeSimple(clientOut, 502, "无法连接 ${request.host}:${request.port}")
                return
            }

            val flow = CaptureRepository.newProxyTcpFlow(
                clientAddress = clientAddress,
                host = request.host,
                port = request.port,
            )
            upstream.inetAddress?.hostAddress?.takeIf { it.isNotBlank() }?.let {
                flow.remoteAddress = it
            }

            val upstreamIn = BufferedInputStream(upstream.getInputStream())
            val upstreamOut = BufferedOutputStream(upstream.getOutputStream())

            client.soTimeout = responseIdleTimeoutMillis
            upstream.soTimeout = responseIdleTimeoutMillis

            flow.onClientData(request.clientHead, 0, request.clientHead.size)
            upstreamOut.write(request.upstreamHead)
            relayRequestBody(clientIn, upstreamOut, request, flow)
            upstreamOut.flush()

            client.soTimeout = 0
            relayResponse(client, clientIn, clientOut, upstream, upstreamIn, request, flow)
        } finally {
            sockets -= upstream
            runCatching { upstream.close() }
        }
    }

    private fun relayRequestBody(
        input: InputStream,
        output: OutputStream,
        request: ProxyRequest,
        flow: FlowBuilder,
    ) {
        when {
            request.chunked -> relayChunked(input, output) { data, offset, length ->
                flow.onClientData(data, offset, length)
            }

            request.contentLength > 0 -> copyExact(input, output, request.contentLength) {
                    data, offset, length -> flow.onClientData(data, offset, length)
            }
        }
    }

    private suspend fun relayResponse(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        upstream: Socket,
        upstreamIn: InputStream,
        request: ProxyRequest,
        flow: FlowBuilder,
    ) {
        val head = readHead(upstreamIn) ?: return
        flow.onServerData(head, 0, head.size)
        clientOut.write(head)
        clientOut.flush()

        val status = statusCode(head)
        if (status == 101) {
            // Upgrade 已被过滤，这里只做防御性处理：按隧道继续转发。
            client.soTimeout = 0
            upstream.soTimeout = 0
            relayBoth(client, clientIn, clientOut, upstream, upstreamIn, flow)
            return
        }

        val noBody = request.method.equals("HEAD", ignoreCase = true) ||
            (status != null && status in 100..199) ||
            status == 204 ||
            status == 304
        if (noBody) return

        val transferEncoding = headerValue(head, "Transfer-Encoding")
        val chunked = transferEncoding
            ?.split(',')
            ?.lastOrNull()
            ?.trim()
            ?.equals("chunked", ignoreCase = true) == true
        val contentLength = headerValue(head, "Content-Length")?.toLongOrNull()

        when {
            chunked -> relayChunked(upstreamIn, clientOut) { data, offset, length ->
                flow.onServerData(data, offset, length)
            }

            contentLength != null && contentLength >= 0 ->
                copyExact(upstreamIn, clientOut, contentLength) { data, offset, length ->
                    flow.onServerData(data, offset, length)
                }

            else -> copyUntilEof(upstreamIn, clientOut) { data, offset, length ->
                flow.onServerData(data, offset, length)
            }
        }
        clientOut.flush()
    }

    private suspend fun relayBoth(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        upstream: Socket,
        upstreamIn: InputStream,
        flow: FlowBuilder,
    ) {
        coroutineScope {
            val up = launch(Dispatchers.IO) {
                pump(clientIn, upstream.getOutputStream(), upstream) { data, offset, length ->
                    flow.onClientData(data, offset, length)
                }
            }
            val down = launch(Dispatchers.IO) {
                pump(upstreamIn, clientOut, client) { data, offset, length ->
                    flow.onServerData(data, offset, length)
                }
            }
            listOf(up, down).joinAll()
        }
    }

    private fun pump(
        input: InputStream,
        output: OutputStream,
        destination: Socket,
        onData: (ByteArray, Int, Int) -> Unit,
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        try {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                output.flush()
                onData(buffer, 0, read)
            }
        } catch (error: IOException) {
            log("隧道转发中断：${error.javaClass.simpleName}: ${error.message}")
        } finally {
            runCatching { destination.shutdownOutput() }
        }
    }

    private fun copyExact(
        input: InputStream,
        output: OutputStream,
        length: Long,
        onData: (ByteArray, Int, Int) -> Unit,
    ) {
        var remaining = length
        val buffer = ByteArray(BUFFER_SIZE)
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) return
            output.write(buffer, 0, read)
            onData(buffer, 0, read)
            remaining -= read
        }
    }

    private fun copyUntilEof(
        input: InputStream,
        output: OutputStream,
        onData: (ByteArray, Int, Int) -> Unit,
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return
            output.write(buffer, 0, read)
            onData(buffer, 0, read)
        }
    }

    /** 原样转发 chunked 分帧，保证目标/客户端拿到合法报文。 */
    private fun relayChunked(
        input: InputStream,
        output: OutputStream,
        onData: (ByteArray, Int, Int) -> Unit,
    ) {
        while (true) {
            val sizeLine = readLine(input) ?: return
            output.write(sizeLine)
            output.write(CRLF)
            onData(sizeLine, 0, sizeLine.size)
            onData(CRLF, 0, CRLF.size)

            val size = String(sizeLine, Charsets.ISO_8859_1)
                .substringBefore(';')
                .trim()
                .toLongOrNull(16)
                ?: throw IOException("chunk 长度格式不正确")
            if (size == 0L) {
                // trailer 段：逐行转发直到空行。
                while (true) {
                    val trailer = readLine(input) ?: return
                    output.write(trailer)
                    output.write(CRLF)
                    onData(trailer, 0, trailer.size)
                    onData(CRLF, 0, CRLF.size)
                    if (trailer.isEmpty()) return
                }
            }

            copyExact(input, output, size, onData)
            val ending = ByteArray(2)
            if (!readFully(input, ending)) return
            output.write(ending)
            onData(ending, 0, ending.size)
        }
    }

    private fun readHead(input: InputStream): ByteArray? {
        val buffer = ByteArrayOutputStream()
        var state = 0
        while (buffer.size() < LanProxyProtocol.MAX_HEAD_BYTES) {
            val value = input.read()
            if (value < 0) {
                return if (buffer.size() == 0) null else buffer.toByteArray()
            }
            buffer.write(value)
            state = when {
                state == 0 && value == CR -> 1
                state == 1 && value == LF -> 2
                state == 2 && value == CR -> 3
                state == 3 && value == LF -> 4
                value == CR -> 1
                else -> 0
            }
            if (state == 4) return buffer.toByteArray()
        }
        throw IOException("请求头超过 ${LanProxyProtocol.MAX_HEAD_BYTES} 字节")
    }

    /** 读取以 CRLF 结尾的一行，返回不含 CRLF 的内容。 */
    private fun readLine(input: InputStream): ByteArray? {
        val buffer = ByteArrayOutputStream()
        while (buffer.size() < MAX_LINE_BYTES) {
            val value = input.read()
            if (value < 0) {
                return if (buffer.size() == 0) null else buffer.toByteArray()
            }
            if (value == LF) {
                val bytes = buffer.toByteArray()
                return if (bytes.isNotEmpty() && bytes.last() == CR.toByte()) {
                    bytes.copyOf(bytes.size - 1)
                } else {
                    bytes
                }
            }
            buffer.write(value)
        }
        throw IOException("协议行过长")
    }

    private fun readFully(input: InputStream, target: ByteArray): Boolean {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun statusCode(head: ByteArray): Int? {
        val line = String(head, Charsets.ISO_8859_1).lineSequence().firstOrNull() ?: return null
        val parts = line.split(' ')
        return if (parts.size >= 2) parts[1].toIntOrNull() else null
    }

    private fun headerValue(head: ByteArray, name: String): String? {
        val text = String(head, Charsets.ISO_8859_1)
        return text.lineSequence()
            .drop(1)
            .firstOrNull { it.startsWith("$name:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
    }

    private fun writeSimple(socket: Socket, status: Int, message: String) {
        writeSimple(BufferedOutputStream(socket.getOutputStream()), status, message)
    }

    private fun writeSimple(output: OutputStream, status: Int, message: String) {
        val reason = LanProxyProtocol.reason(status)
        val body = message.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun writeAscii(output: OutputStream, text: String) {
        output.write(text.toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    companion object {
        const val DEFAULT_PORT = 8899
        const val DEFAULT_BIND_ADDRESS = "0.0.0.0"

        private const val MAX_CONNECTIONS = 128
        private const val BUFFER_SIZE = 8 * 1024
        private const val MAX_LINE_BYTES = 8 * 1024
        private const val CR = 13
        private const val LF = 10

        private val CRLF = byteArrayOf(CR.toByte(), LF.toByte())
    }
}

/**
 * 列出手机当前可用于局域网访问的 IPv4 地址。
 *
 * 排除 TUN / 蜂窝接口，避免把 VPN 地址或运营商内网地址当成代理入口。
 */
internal fun lanIpv4Addresses(): List<String> = runCatching {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .filterNot { network ->
            val name = network.name.orEmpty()
            name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet")
        }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .filter { it.isSiteLocalAddress }
        .mapNotNull { it.hostAddress }
        .filter { it.isNotBlank() }
        .distinct()
}.getOrDefault(emptyList())