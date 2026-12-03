package com.al.jmsearcher.tools.network.capture

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLSocket

/**
 * 本地 SOCKS5 服务，tun2socks 把设备流量转进来。
 *
 * 支持 CONNECT 和 UDP ASSOCIATE，分别覆盖 TCP 与 UDP 流量。
 * 上行 socket 会通过 VpnService.protect 绕开本机 VPN，避免回环。
 *
 * 注意：这是一个用于本地调试的轻量实现，只支持无认证 SOCKS5。
 */
internal class Socks5Server(
    private val protectSocket: (Socket) -> Boolean,
    private val protectDatagram: (DatagramSocket) -> Boolean,
) : Closeable {

    private val tag = "Socks5Server"

    private val loopback = InetAddress.getByName("127.0.0.1")
    private val server = ServerSocket(0, 50, loopback)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sockets = ConcurrentHashMap.newKeySet<Closeable>()
    private var acceptJob: Job? = null

    val port: Int get() = server.localPort

    fun start() {
        acceptJob = scope.launch {
            while (isActive) {
                val client = try {
                    server.accept()
                } catch (error: SocketException) {
                    break
                } catch (error: IOException) {
                    continue
                }
                sockets += client
                scope.launch { handle(client) }
            }
        }
    }

    override fun close() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { server.close() }
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
        scope.cancel()
    }

    private suspend fun handle(client: Socket) {
        try {
            client.soTimeout = HANDSHAKE_TIMEOUT_MS
            val input = client.getInputStream()
            val output = client.getOutputStream()

            if (input.read() != SOCKS_VERSION) return
            val methodCount = input.read()
            if (methodCount <= 0) return
            val methods = ByteArray(methodCount)
            input.readExact(methods)
            if (!methods.contains(NO_AUTH.toByte())) {
                output.write(byteArrayOf(SOCKS_VERSION.toByte(), AUTH_UNSUPPORTED.toByte()))
                return
            }
            output.write(byteArrayOf(SOCKS_VERSION.toByte(), NO_AUTH.toByte()))
            output.flush()

            if (input.read() != SOCKS_VERSION) return
            val command = input.read()
            if (input.read() != 0) return // RSV
            val target = readTarget(input) ?: return

            when (command) {
                CMD_CONNECT -> connectTcp(client, output, target)
                CMD_UDP_ASSOCIATE -> associateUdp(client, input, output)
                else -> writeReply(output, REP_COMMAND_UNSUPPORTED, null, 0)
            }
        } catch (error: IOException) {
            // 客户端主动断开、VPN 停止等都会走到这里，不需要向界面报错。
        } catch (error: Exception) {
            // 单个连接的异常不应影响其他连接。
            Log.w(tag, "处理连接异常：${error.javaClass.name}: ${error.message}")
        } finally {
            sockets -= client
            runCatching { client.close() }
        }
    }

    private suspend fun connectTcp(
        client: Socket,
        output: OutputStream,
        target: Target,
    ) {
        if (target.port <= 0) {
            writeReply(output, REP_GENERAL_FAILURE, null, 0)
            return
        }
        if (HttpsMitm.enabled && target.port == 443) {
            interceptTls(client, output, target)
            return
        }
        val remote = Socket()
        sockets += remote
        // 本应用已在 VPN 的排除列表中，出站流量本就不会回环；
        // 此时 protect() 会返回 false，属于正常情况，不能当作失败，
        // 否则每个连接都会误报"general SOCKS server failure"。
        protectSocket(remote)

        try {
            remote.connect(InetSocketAddress(target.host, target.port), CONNECT_TIMEOUT_MS)
        } catch (error: Exception) {
            val code = replyCode(error)
            Log.w(
                tag,
                "连接 ${target.host}:${target.port} 失败（reply=$code）：" +
                    "${error.javaClass.name}: ${error.message}",
            )
            writeReply(output, code, null, 0)
            runCatching { remote.close() }
            return
        }

        writeReply(output, REP_SUCCESS, InetAddress.getByName("0.0.0.0"), 0)
        client.soTimeout = 0
        val flow = CaptureRepository.newTcpFlow(target.host, target.port)
        flow.remoteAddress = runCatching { remote.inetAddress.hostAddress ?: target.host }
            .getOrDefault(target.host)
        relayTcp(client, remote, flow)
    }

    /**
     * 尝试对 443 端口做 TLS 中间人解密。
     *
     * 先回复 SOCKS5 成功，再读取 ClientHello 解析 SNI；识别不到 SNI 时
     * 用已读到的字节继续做普通隧道，避免影响非 TLS 或使用了 ECH 的连接。
     */
    private suspend fun interceptTls(
        client: Socket,
        output: OutputStream,
        target: Target,
    ) {
        writeReply(output, REP_SUCCESS, InetAddress.getByName("0.0.0.0"), 0)
        client.soTimeout = 0
        val flow = CaptureRepository.newTcpFlow(target.host, target.port)
        flow.remoteAddress = target.host

        val initial = readInitialClientHello(client)
        val serverName = initial?.let { TrafficInspector.parseTlsSni(it, it.size) }
        if (initial == null || serverName.isNullOrBlank()) {
            tunnelWithInitial(client, initial, target, flow)
            return
        }

        val serverSocket = try {
            HttpsMitm.newServerSocket(HttpsMitm.ensureAuthority().leafFor(serverName))
        } catch (error: Exception) {
            Log.w(tag, "准备中间人证书失败：${error.javaClass.simpleName}: ${error.message}")
            tunnelWithInitial(client, initial, target, flow)
            return
        }
        sockets += serverSocket

        val localClient = Socket()
        sockets += localClient
        var tls: SSLSocket? = null
        var encryptedUp: Job? = null
        var encryptedDown: Job? = null
        try {
            localClient.connect(
                InetSocketAddress(loopback, serverSocket.localPort),
                CONNECT_TIMEOUT_MS,
            )
            localClient.soTimeout = 0
            val accepted = serverSocket.accept() as SSLSocket
            tls = accepted
            sockets += accepted

            // 把已经读出的 ClientHello 补回本地 TLS 服务，再持续转发客户端密文。
            encryptedUp = scope.launch {
                try {
                    localClient.getOutputStream().apply {
                        write(initial)
                        flush()
                    }
                    copyStream(client.getInputStream(), localClient.getOutputStream()) { _, _, _ -> }
                    runCatching { localClient.shutdownOutput() }
                } catch (error: IOException) {
                    // 客户端断开
                }
            }
            // 本地 TLS 服务端产生的握手/应用密文回写给客户端。
            encryptedDown = scope.launch {
                try {
                    copyStream(localClient.getInputStream(), client.getOutputStream()) { _, _, _ -> }
                    runCatching { client.shutdownOutput() }
                } catch (error: IOException) {
                    // 客户端断开
                }
            }

            accepted.soTimeout = TLS_HANDSHAKE_TIMEOUT_MS
            accepted.startHandshake()
            accepted.soTimeout = 0

            // tun2socks 给出的是客户端选中的地址，可能是不通的 IPv6；
            // 用 SNI 域名重新解析并逐个尝试，优先 IPv4，避免整条连接失败。
            val remote = connectUpstream(target.host, target.port, serverName)
            flow.remoteAddress = runCatching { remote.inetAddress.hostAddress ?: target.host }
                .getOrDefault(target.host)

            // 对真实服务器使用正常证书校验；SNI 用客户端请求的域名。
            val upstream = HttpsMitm.upstreamSocket(remote, serverName, target.port)
            sockets += upstream
            upstream.soTimeout = TLS_HANDSHAKE_TIMEOUT_MS
            upstream.startHandshake()
            upstream.soTimeout = 0

            flow.markIntercepted(serverName)
            Log.i(
                tag,
                "HTTPS 解密成功 $serverName -> ${remote.inetAddress.hostAddress}:${target.port}",
            )

            val upPlain = scope.launch {
                try {
                    copyStream(accepted.inputStream, upstream.outputStream) { buffer, offset, length ->
                        flow.onClientData(buffer, offset, length)
                    }
                    runCatching { upstream.shutdownOutput() }
                } catch (error: Exception) {
                    closeQuietly(accepted, upstream, client, localClient)
                }
            }
            val downPlain = scope.launch {
                try {
                    copyStream(upstream.inputStream, accepted.outputStream) { buffer, offset, length ->
                        flow.onServerData(buffer, offset, length)
                    }
                    runCatching { accepted.shutdownOutput() }
                } catch (error: Exception) {
                    closeQuietly(accepted, upstream, client, localClient)
                }
            }
            upPlain.join()
            downPlain.join()
        } catch (error: Exception) {
            // 客户端拒绝中间人证书（证书固定）、上游握手失败等都会走到这里。
            Log.w(
                tag,
                "HTTPS 解密失败 ${target.host}:${target.port}（$serverName）：" +
                    "${error.javaClass.simpleName}: ${error.message}",
            )
        } finally {
            encryptedUp?.cancel()
            encryptedDown?.cancel()
            runCatching { tls?.close() }
            runCatching { localClient.close() }
            runCatching { serverSocket.close() }
            sockets -= serverSocket
            sockets -= localClient
            tls?.let { sockets -= it }
        }
    }

    /**
     * 连接真实服务器。
     *
     * 客户端经 tun2socks 传入的通常是它自己解析好的 IP，可能是本机不可达的
     * IPv6 地址；此时按 SNI 域名重新解析，IPv4 优先逐个尝试。
     */
    private fun connectUpstream(host: String, port: Int, serverName: String): Socket {
        val candidates = upstreamCandidates(host, serverName)
        var lastError: Exception? = null
        for (address in candidates) {
            val socket = Socket()
            sockets += socket
            protectSocket(socket)
            try {
                socket.connect(InetSocketAddress(address, port), UPSTREAM_CONNECT_TIMEOUT_MS)
                return socket
            } catch (error: Exception) {
                lastError = error
                sockets -= socket
                runCatching { socket.close() }
            }
        }
        throw lastError ?: ConnectException("无法连接 $host:$port")
    }

    private fun upstreamCandidates(host: String, serverName: String): List<InetAddress> {
        val direct = runCatching { InetAddress.getByName(host) }.getOrNull()
        val resolved = if (serverName == host || isIpLiteral(serverName)) {
            emptyList()
        } else {
            runCatching { InetAddress.getAllByName(serverName).toList() }.getOrDefault(emptyList())
        }
        return (listOfNotNull(direct) + resolved)
            .distinct()
            .sortedBy { if (it is Inet4Address) 0 else 1 }
            .take(MAX_UPSTREAM_CANDIDATES)
    }

    private fun isIpLiteral(value: String): Boolean =
        value.contains(':') || IPV4_PATTERN.matches(value)

    private suspend fun tunnelWithInitial(
        client: Socket,
        initial: ByteArray?,
        target: Target,
        flow: FlowBuilder,
    ) {
        val remote = Socket()
        sockets += remote
        protectSocket(remote)
        try {
            remote.connect(InetSocketAddress(target.host, target.port), CONNECT_TIMEOUT_MS)
        } catch (error: Exception) {
            Log.w(
                tag,
                "连接 ${target.host}:${target.port} 失败：${error.javaClass.simpleName}: ${error.message}",
            )
            runCatching { remote.close() }
            return
        }
        flow.remoteAddress = runCatching { remote.inetAddress.hostAddress ?: target.host }
            .getOrDefault(target.host)
        if (initial != null && initial.isNotEmpty()) {
            runCatching {
                remote.getOutputStream().apply {
                    write(initial)
                    flush()
                }
                flow.onClientData(initial, 0, initial.size)
            }
        }
        relayTcp(client, remote, flow)
    }

    /** 读取首个 TLS record（ClientHello），最多等 1.5 秒。 */
    private fun readInitialClientHello(client: Socket): ByteArray? {
        val buffer = ByteArray(CLIENT_HELLO_LIMIT)
        var total = 0
        val input = client.getInputStream()
        client.soTimeout = CLIENT_HELLO_TIMEOUT_MS
        try {
            while (total < buffer.size) {
                val read = try {
                    input.read(buffer, total, buffer.size - total)
                } catch (error: SocketTimeoutException) {
                    break
                }
                if (read < 0) break
                total += read
                if (total >= 5) {
                    if ((buffer[0].toInt() and 0xFF) != 0x16) break
                    val recordLength = ((((buffer[3].toInt() and 0xFF) shl 8) or
                        (buffer[4].toInt() and 0xFF))) + 5
                    if (total >= recordLength) break
                }
            }
        } finally {
            client.soTimeout = 0
        }
        return if (total > 0) buffer.copyOf(total) else null
    }

    private fun closeQuietly(vararg targets: Closeable?) {
        targets.forEach { runCatching { it?.close() } }
    }

    private suspend fun relayTcp(client: Socket, remote: Socket, flow: FlowBuilder) {
        val clientIn = client.getInputStream()
        val clientOut = client.getOutputStream()
        val remoteIn = remote.getInputStream()
        val remoteOut = remote.getOutputStream()

        val up = scope.launch {
            try {
                copyStream(clientIn, remoteOut) { buffer, offset, length ->
                    flow.onClientData(buffer, offset, length)
                }
                runCatching { remote.shutdownOutput() }
            } catch (error: Exception) {
                runCatching { client.close() }
                runCatching { remote.close() }
            }
        }
        val down = scope.launch {
            try {
                copyStream(remoteIn, clientOut) { buffer, offset, length ->
                    flow.onServerData(buffer, offset, length)
                }
                runCatching { client.shutdownOutput() }
            } catch (error: Exception) {
                runCatching { client.close() }
                runCatching { remote.close() }
            }
        }
        up.join()
        down.join()
    }

    private fun associateUdp(
        client: Socket,
        input: InputStream,
        output: OutputStream,
    ) {
        // 控制连接在 UDP 关联期间保持空闲是正常的，不能套用握手超时，
        // 否则 15 秒没有数据就会读超时并被误判为断开。
        client.soTimeout = 0

        val relay = DatagramSocket(null)
        relay.reuseAddress = true
        // 同上：应用被排除在 VPN 外时 protect() 返回 false，仍然可以正常直连。
        protectDatagram(relay)
        relay.bind(InetSocketAddress(loopback, 0))
        sockets += relay

        writeReply(output, REP_SUCCESS, loopback, relay.localPort)

        val remote = DatagramSocket(null)
        remote.reuseAddress = true
        protectDatagram(remote)
        remote.bind(InetSocketAddress(0))
        sockets += remote

        val clientEndpoint = AtomicReference<SocketAddress?>(null)

        // TCP 控制连接关闭时，UDP 关联也要结束。
        val controlWatcher = scope.launch {
            try {
                while (input.read() >= 0) {
                    // UDP ASSOCIATE 的控制连接通常不发送数据，读到 EOF 即可。
                }
            } catch (error: IOException) {
                // ignore
            } finally {
                runCatching { relay.close() }
            }
        }

        val responses = scope.launch {
            val buffer = ByteArray(MAX_UDP_PACKET)
            while (isActive) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    remote.receive(packet)
                } catch (error: IOException) {
                    break
                }
                val endpoint = clientEndpoint.get() ?: continue
                val address = packet.address ?: continue
                val addressText = address.hostAddress ?: address.hostAddress.orEmpty()
                val flow = CaptureRepository.udpFlow(addressText, packet.port, addressText)
                flow.onUdpResponse(packet.data, packet.offset, packet.length)
                val header = encodeUdpHeader(address, packet.port)
                val payload = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                val response = ByteArray(header.size + payload.size)
                header.copyInto(response)
                payload.copyInto(response, header.size)
                runCatching {
                    relay.send(DatagramPacket(response, response.size, endpoint))
                }
            }
        }

        try {
            val buffer = ByteArray(MAX_UDP_PACKET)
            while (true) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    relay.receive(packet)
                } catch (error: IOException) {
                    break
                }
                clientEndpoint.set(packet.socketAddress)
                val request = parseUdpRequest(packet.data, packet.offset, packet.length) ?: continue
                if (HttpsMitm.enabled && request.port == 443) {
                    // 启用 HTTPS 解密时丢弃 QUIC，促使客户端回退到可解密的 TCP/TLS。
                    continue
                }
                val address = try {
                    InetAddress.getByName(request.host)
                } catch (error: UnknownHostException) {
                    continue
                }
                val flow = CaptureRepository.udpFlow(
                    request.host,
                    request.port,
                    address.hostAddress ?: request.host,
                )
                flow.onUdpDatagram(request.payload, 0, request.payload.size)
                runCatching {
                    remote.send(
                        DatagramPacket(
                            request.payload,
                            request.payload.size,
                            address,
                            request.port,
                        ),
                    )
                }
            }
        } finally {
            controlWatcher.cancel()
            responses.cancel()
            runCatching { remote.close() }
            runCatching { relay.close() }
            sockets -= remote
            sockets -= relay
        }
    }

    private suspend fun copyStream(
        input: InputStream,
        output: OutputStream,
        onData: (ByteArray, Int, Int) -> Unit,
    ) {
        val buffer = ByteArray(RELAY_BUFFER)
        while (true) {
            val length = input.read(buffer)
            if (length < 0) return
            if (length == 0) continue
            output.write(buffer, 0, length)
            output.flush()
            onData(buffer, 0, length)
        }
    }

    private fun readTarget(input: InputStream): Target? {
        val atyp = input.read()
        val host = when (atyp) {
            ATYP_IPV4 -> {
                val bytes = ByteArray(4)
                input.readExact(bytes)
                InetAddress.getByAddress(bytes).hostAddress
            }

            ATYP_IPV6 -> {
                val bytes = ByteArray(16)
                input.readExact(bytes)
                InetAddress.getByAddress(bytes).hostAddress
            }

            ATYP_DOMAIN -> {
                val size = input.read()
                if (size <= 0) return null
                val bytes = ByteArray(size)
                input.readExact(bytes)
                String(bytes, Charsets.ISO_8859_1)
            }

            else -> return null
        } ?: return null
        val portHigh = input.read()
        val portLow = input.read()
        if (portHigh < 0 || portLow < 0) return null
        val port = (portHigh shl 8) or portLow
        // UDP ASSOCIATE 的 DST.ADDR/DST.PORT 表示客户端将使用的源地址，
        // 未知时按 RFC 1928 填写 0.0.0.0:0，因此这里不能拒绝端口 0。
        return Target(host, port)
    }

    private fun parseUdpRequest(data: ByteArray, offset: Int, length: Int): UdpRequest? {
        if (length < 4 + 4 + 2) return null
        var cursor = offset
        if (data[cursor].toInt() != 0 || data[cursor + 1].toInt() != 0) return null
        cursor += 2
        if (data[cursor].toInt() != 0) return null // FRAG
        cursor++
        val atyp = data[cursor].toInt() and 0xFF
        cursor++
        val host = when (atyp) {
            ATYP_IPV4 -> {
                if (cursor + 4 > offset + length) return null
                val address = InetAddress.getByAddress(data.copyOfRange(cursor, cursor + 4))
                cursor += 4
                address.hostAddress ?: return null
            }

            ATYP_IPV6 -> {
                if (cursor + 16 > offset + length) return null
                val address = InetAddress.getByAddress(data.copyOfRange(cursor, cursor + 16))
                cursor += 16
                address.hostAddress ?: return null
            }

            ATYP_DOMAIN -> {
                if (cursor >= offset + length) return null
                val size = data[cursor].toInt() and 0xFF
                cursor++
                if (size <= 0 || cursor + size > offset + length) return null
                val domain = String(data, cursor, size, Charsets.ISO_8859_1)
                cursor += size
                domain
            }

            else -> return null
        }
        if (cursor + 2 > offset + length) return null
        val port = ((data[cursor].toInt() and 0xFF) shl 8) or (data[cursor + 1].toInt() and 0xFF)
        cursor += 2
        if (port <= 0 || cursor >= offset + length) return null
        return UdpRequest(host, port, data.copyOfRange(cursor, offset + length))
    }

    private fun encodeUdpHeader(address: InetAddress, port: Int): ByteArray {
        val raw = address.address
        return if (raw.size == 4) {
            byteArrayOf(0, 0, 0, ATYP_IPV4.toByte()) + raw + byteArrayOf(
                ((port ushr 8) and 0xFF).toByte(),
                (port and 0xFF).toByte(),
            )
        } else {
            byteArrayOf(0, 0, 0, ATYP_IPV6.toByte()) + raw + byteArrayOf(
                ((port ushr 8) and 0xFF).toByte(),
                (port and 0xFF).toByte(),
            )
        }
    }

    private fun writeReply(
        output: OutputStream,
        code: Int,
        address: InetAddress?,
        port: Int,
    ) {
        val raw = address?.address
            ?: byteArrayOf(0, 0, 0, 0)
        val atyp = if (raw.size == 16) ATYP_IPV6 else ATYP_IPV4
        val response = byteArrayOf(
            SOCKS_VERSION.toByte(),
            code.toByte(),
            0,
            atyp.toByte(),
        ) + raw + byteArrayOf(
            ((port ushr 8) and 0xFF).toByte(),
            (port and 0xFF).toByte(),
        )
        output.write(response)
        output.flush()
    }

    private fun replyCode(error: Exception): Int = when (error) {
        is ConnectException -> REP_CONNECTION_REFUSED
        is NoRouteToHostException -> REP_NETWORK_UNREACHABLE
        is UnknownHostException -> REP_HOST_UNREACHABLE
        is SocketException -> REP_NETWORK_UNREACHABLE
        else -> REP_GENERAL_FAILURE
    }

    private fun InputStream.readExact(target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val read = read(target, offset, target.size - offset)
            if (read < 0) throw EOFException()
            offset += read
        }
    }

    private data class Target(val host: String, val port: Int)

    private data class UdpRequest(val host: String, val port: Int, val payload: ByteArray)

    companion object {
        private const val SOCKS_VERSION = 5
        private const val NO_AUTH = 0
        private const val AUTH_UNSUPPORTED = 0xFF

        private const val CMD_CONNECT = 1
        private const val CMD_UDP_ASSOCIATE = 3

        private const val ATYP_IPV4 = 1
        private const val ATYP_DOMAIN = 3
        private const val ATYP_IPV6 = 4

        private const val REP_SUCCESS = 0
        private const val REP_GENERAL_FAILURE = 1
        private const val REP_NETWORK_UNREACHABLE = 3
        private const val REP_HOST_UNREACHABLE = 4
        private const val REP_CONNECTION_REFUSED = 5
        private const val REP_COMMAND_UNSUPPORTED = 7

        private val IPV4_PATTERN = Regex("""\d{1,3}(\.\d{1,3}){3}""")
        private const val HANDSHAKE_TIMEOUT_MS = 15_000
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val UPSTREAM_CONNECT_TIMEOUT_MS = 5_000
        private const val MAX_UPSTREAM_CANDIDATES = 4
        private const val RELAY_BUFFER = 8 * 1024
        private const val MAX_UDP_PACKET = 65_535
        private const val CLIENT_HELLO_LIMIT = 16 * 1024
        private const val CLIENT_HELLO_TIMEOUT_MS = 1_500
        private const val TLS_HANDSHAKE_TIMEOUT_MS = 12_000
    }
}