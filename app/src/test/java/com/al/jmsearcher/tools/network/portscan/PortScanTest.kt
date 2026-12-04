package com.al.jmsearcher.tools.network.portscan

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class PortScanTest {

    @Test
    fun `解析自定义端口并去重排序`() {
        assertEquals(
            listOf(22, 80, 8000, 8001, 8002),
            parsePortList("22,80,8000-8002").getOrThrow(),
        )
        assertEquals(
            listOf(22, 80, 443),
            parsePortList("80，22 443\n80\t").getOrThrow(),
        )
        assertEquals(emptyList<Int>(), parsePortList("  ").getOrThrow())
    }

    @Test
    fun `限制自定义端口数量`() {
        assertEquals(100, parsePortList("1-100").getOrThrow().size)
        assertTrue(parsePortList("1-101").isFailure)
        assertTrue(parsePortList("1-1000").isFailure)
        assertTrue(
            parsePortList((1..101).joinToString(",")).isFailure,
        )
    }

    @Test
    fun `拒绝非法端口`() {
        listOf("abc", "0", "65536", "80-", "-90", "9000-8000", "22,,abc").forEach { raw ->
            assertTrue("应拒绝 $raw", parsePortList(raw).isFailure)
        }
    }

    @Test
    fun `端口服务名`() {
        assertEquals("SSH", serviceName(22))
        assertEquals("HTTPS", serviceName(443))
        assertEquals("RDP", serviceName(3389))
        assertEquals("PostgreSQL", serviceName(5432))
        assertEquals("ADB", serviceName(5037))
        assertEquals("未知服务", serviceName(54321))
    }

    @Test
    fun `TCP 开放与关闭端口`() = runBlocking {
        val scanner = PortScanner(tcpTimeoutMillis = 1000, udpTimeoutMillis = 1000)

        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val openPort = server.localPort
        val closedSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val closedPort = closedSocket.localPort
        closedSocket.close()

        try {
            val results = scanner.scan("127.0.0.1", listOf(openPort, closedPort))
            val open = results.single { it.port == openPort }
            val closed = results.single { it.port == closedPort }

            assertEquals(ScanProtocol.TCP, open.protocol)
            assertEquals(PortState.OPEN, open.state)
            assertEquals("未知服务", open.service)
            assertEquals(PortState.CLOSED, closed.state)
        } finally {
            server.close()
        }
    }

    @Test
    fun `UDP 收到响应判定开放`() = runBlocking {
        val socket = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val port = socket.localPort
        val responder = thread(isDaemon = true) {
            runCatching {
                val buffer = ByteArray(64)
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                socket.send(
                    DatagramPacket(
                        "pong".toByteArray(),
                        4,
                        packet.address,
                        packet.port,
                    ),
                )
            }
        }

        try {
            val scanner = PortScanner(tcpTimeoutMillis = 1000, udpTimeoutMillis = 2000)
            val result = scanner.scan("127.0.0.1", emptyList(), listOf(port)).single()

            assertEquals(ScanProtocol.UDP, result.protocol)
            assertEquals(PortState.OPEN, result.state)
            assertTrue(result.detail.contains("4 字节"))
        } finally {
            socket.close()
            responder.join(1000)
        }
    }

    @Test
    fun `扫描进度回调覆盖每个端口`() = runBlocking {
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val reported = mutableListOf<PortResult>()
        try {
            val scanner = PortScanner(tcpTimeoutMillis = 1000)
            val results = scanner.scan("127.0.0.1", listOf(server.localPort)) { result ->
                reported += result
            }
            assertEquals(results.size, reported.size)
            assertEquals(results[0], reported[0])
        } finally {
            server.close()
        }
    }
}