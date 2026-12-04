package com.al.jmsearcher.tools.network.capture

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class LanProxyServerTest {

    private var proxy: LanProxyServer? = null

    @Before
    fun setUp() {
        CaptureRepository.clear()
    }

    @After
    fun tearDown() {
        proxy?.close()
        proxy = null
        CaptureRepository.markIdle()
        CaptureRepository.clear()
    }

    @Test
    fun `HTTP 代理转发并记录明文请求`() = runBlocking {
        val origin = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val originPort = origin.localPort
        val originError = AtomicReference<Throwable?>(null)
        val originThread = thread(isDaemon = true) {
            runCatching {
                origin.accept().use { socket ->
                    val head = readHead(socket.getInputStream())
                    val requestText = String(head, Charsets.ISO_8859_1)
                    assertTrue(requestText.startsWith("GET /hello?x=1 HTTP/1.1"))
                    assertFalse(requestText.contains("Proxy-Connection", ignoreCase = true))

                    val body = "hello".toByteArray()
                    val response = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: text/plain; charset=utf-8\r\n" +
                        "Content-Length: ${body.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    socket.getOutputStream().apply {
                        write(response.toByteArray(Charsets.ISO_8859_1))
                        write(body)
                        flush()
                    }
                }
            }.onFailure { originError.set(it) }
        }

        val server = startProxy()
        val client = Socket("127.0.0.1", server.localPort)
        client.soTimeout = 5_000
        try {
            val request = "GET http://127.0.0.1:$originPort/hello?x=1 HTTP/1.1\r\n" +
                "Host: 127.0.0.1:$originPort\r\n" +
                "Proxy-Connection: keep-alive\r\n\r\n"
            client.getOutputStream().apply {
                write(request.toByteArray(Charsets.ISO_8859_1))
                flush()
            }

            val response = String(client.getInputStream().readBytes(), Charsets.ISO_8859_1)
            assertTrue(response.startsWith("HTTP/1.1 200"))
            assertTrue(response.endsWith("hello"))

            originThread.join(3_000)
            originError.get()?.let { throw AssertionError(it) }

            CaptureRepository.publishNow()
            val flow = CaptureRepository.flows.value
                .firstOrNull { it.host == "127.0.0.1" && it.port == originPort }
            assertNotNull("应记录代理连接", flow)
            flow!!
            assertEquals("HTTP", flow.protocol)
            assertEquals("127.0.0.1", flow.clientAddress)
            assertTrue(
                flow.sentDecoded.orEmpty()
                    .contains("GET http://127.0.0.1:$originPort/hello?x=1"),
            )
            assertTrue(flow.receivedDecoded.orEmpty().contains("hello"))
        } finally {
            client.close()
            origin.close()
        }
    }

    @Test
    fun `CONNECT 隧道双向转发`() = runBlocking {
        val origin = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val originPort = origin.localPort
        val originError = AtomicReference<Throwable?>(null)
        val originThread = thread(isDaemon = true) {
            runCatching {
                origin.accept().use { socket ->
                    val buffer = ByteArray(4)
                    val input = socket.getInputStream()
                    var offset = 0
                    while (offset < buffer.size) {
                        val read = input.read(buffer, offset, buffer.size - offset)
                        if (read < 0) break
                        offset += read
                    }
                    socket.getOutputStream().apply {
                        write(buffer, 0, offset)
                        flush()
                    }
                }
            }.onFailure { originError.set(it) }
        }

        val server = startProxy()
        val client = Socket("127.0.0.1", server.localPort)
        client.soTimeout = 5_000
        try {
            client.getOutputStream().apply {
                write(
                    (
                        "CONNECT 127.0.0.1:$originPort HTTP/1.1\r\n" +
                            "Host: 127.0.0.1:$originPort\r\n\r\n"
                        ).toByteArray(Charsets.ISO_8859_1),
                )
                flush()
            }
            val head = String(readHead(client.getInputStream()), Charsets.ISO_8859_1)
            assertTrue(head.startsWith("HTTP/1.1 200 Connection Established"))

            client.getOutputStream().apply {
                write("ping".toByteArray())
                flush()
            }
            val echoed = ByteArray(4)
            val input = client.getInputStream()
            var offset = 0
            while (offset < echoed.size) {
                val read = input.read(echoed, offset, echoed.size - offset)
                if (read < 0) break
                offset += read
            }
            assertEquals("ping", String(echoed, 0, offset))

            originThread.join(3_000)
            originError.get()?.let { throw AssertionError(it) }

            CaptureRepository.publishNow()
            val flow = CaptureRepository.flows.value
                .firstOrNull { it.host == "127.0.0.1" && it.port == originPort }
            assertNotNull("应记录 CONNECT 连接", flow)
            flow!!
            assertEquals("127.0.0.1", flow.clientAddress)
            assertTrue(flow.bytesSent >= 4)
        } finally {
            client.close()
            origin.close()
        }
    }

    @Test
    fun `目标不可达时返回 502`() = runBlocking {
        val server = startProxy()
        val client = Socket("127.0.0.1", server.localPort)
        client.soTimeout = 10_000
        try {
            client.getOutputStream().apply {
                write(
                    "GET http://127.0.0.1:1/ HTTP/1.1\r\nHost: 127.0.0.1:1\r\n\r\n"
                        .toByteArray(Charsets.ISO_8859_1),
                )
                flush()
            }
            val response = String(client.getInputStream().readBytes(), Charsets.ISO_8859_1)
            assertTrue(response.startsWith("HTTP/1.1 502"))
        } finally {
            client.close()
        }
    }

    private fun startProxy(): LanProxyServer {
        val server = LanProxyServer(bindAddress = "127.0.0.1", port = 0)
        server.start()
        proxy = server
        return server
    }

    private fun readHead(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val value = input.read()
            if (value < 0) break
            output.write(value)
            state = when {
                state == 0 && value == 13 -> 1
                state == 1 && value == 10 -> 2
                state == 2 && value == 13 -> 3
                state == 3 && value == 10 -> 4
                value == 13 -> 1
                else -> 0
            }
            if (state == 4) break
        }
        return output.toByteArray()
    }
}