package com.al.jmsearcher.tools.device.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class RemoteControlServerTest {

    @Test
    fun `控制页需要正确令牌`() {
        RemoteControlServer(
            pageHtml = "<html><body>remote-control</body></html>".toByteArray(),
            token = TOKEN,
            port = 0,
        ).use { server ->
            server.start()

            val ok = request(server.localPort, "/t/$TOKEN/")
            assertEquals(200, ok.status)
            assertTrue(ok.body.contains("remote-control"))

            val missing = request(server.localPort, "/t/wrongtoken/")
            assertEquals(404, missing.status)

            val root = request(server.localPort, "/t/$TOKEN")
            assertEquals(301, root.status)
            assertEquals("/t/$TOKEN/", root.header("Location"))
        }
    }

    @Test
    fun `输入接口把 JSON 解析成手势命令`() {
        val received = AtomicReference<RemoteInputCommand?>(null)
        val latch = CountDownLatch(1)
        RemoteControlServer(
            pageHtml = "page".toByteArray(),
            token = TOKEN,
            port = 0,
            onInput = { command ->
                received.set(command)
                latch.countDown()
                true
            },
        ).use { server ->
            server.start()

            val body = """{"type":"tap","x":0.25,"y":0.75}"""
            val response = request(
                port = server.localPort,
                path = "/t/$TOKEN/input",
                method = "POST",
                contentType = "application/json",
                body = body,
            )

            assertEquals(200, response.status)
            assertEquals("""{"ok":true}""", response.body.trim())
            assertTrue(latch.await(2, TimeUnit.SECONDS))
            assertEquals(RemoteInputCommand.Tap(0.25f, 0.75f), received.get())
        }
    }

    @Test
    fun `未开启无障碍时输入返回冲突`() {
        RemoteControlServer(
            pageHtml = "page".toByteArray(),
            token = TOKEN,
            port = 0,
            onInput = { false },
        ).use { server ->
            server.start()
            val response = request(
                port = server.localPort,
                path = "/t/$TOKEN/input",
                method = "POST",
                contentType = "application/json",
                body = """{"type":"key","action":"back"}""",
            )
            assertEquals(409, response.status)
            assertTrue(response.body.contains("无障碍"))
        }
    }

    @Test
    fun `输入接口拒绝错误格式和错误类型`() {
        RemoteControlServer(
            pageHtml = "page".toByteArray(),
            token = TOKEN,
            port = 0,
            onInput = { true },
        ).use { server ->
            server.start()

            val badJson = request(
                port = server.localPort,
                path = "/t/$TOKEN/input",
                method = "POST",
                contentType = "application/json",
                body = """{"type":"tap"}""",
            )
            assertEquals(400, badJson.status)

            val wrongType = request(
                port = server.localPort,
                path = "/t/$TOKEN/input",
                method = "POST",
                contentType = "text/plain",
                body = """{"type":"tap","x":0.5,"y":0.5}""",
            )
            assertEquals(415, wrongType.status)

            val wrongMethod = request(server.localPort, "/t/$TOKEN/input")
            assertEquals(405, wrongMethod.status)
        }
    }

    @Test
    fun `视频流发送 multipart JPEG 帧`() {
        val viewerReady = CountDownLatch(1)
        val frame = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0x03, 0xFF.toByte(), 0xD9.toByte())
        RemoteControlServer(
            pageHtml = "page".toByteArray(),
            token = TOKEN,
            port = 0,
            onViewersChanged = { count ->
                if (count == 1) viewerReady.countDown()
            },
        ).use { server ->
            server.start()
            Socket("127.0.0.1", server.localPort).use { socket ->
                socket.soTimeout = 5_000
                socket.getOutputStream().apply {
                    write("GET /t/$TOKEN/stream HTTP/1.1\r\nHost: test\r\n\r\n".toByteArray())
                    flush()
                }
                val input = socket.getInputStream()
                val head = readHead(input)
                assertTrue(head.startsWith("HTTP/1.1 200"))
                assertTrue(head.contains("multipart/x-mixed-replace"))

                assertTrue(viewerReady.await(3, TimeUnit.SECONDS))
                server.publishFrame(frame)

                assertEquals("--frame", readLine(input))
                var length = -1
                while (true) {
                    val line = readLine(input)
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        length = line.substringAfter(':').trim().toInt()
                    }
                }
                assertEquals(frame.size, length)
                val body = readExactly(input, length)
                assertTrue(body.contentEquals(frame))
            }
        }
    }

    private fun request(
        port: Int,
        path: String,
        method: String = "GET",
        contentType: String? = null,
        body: String? = null,
    ): Response {
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 5_000
            val bodyBytes = body?.toByteArray() ?: ByteArray(0)
            val head = buildString {
                append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                append("Host: test\r\n")
                if (contentType != null) append("Content-Type: ").append(contentType).append("\r\n")
                if (body != null) append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            socket.getOutputStream().apply {
                write(head.toByteArray())
                if (bodyBytes.isNotEmpty()) write(bodyBytes)
                flush()
            }
            val input = socket.getInputStream()
            val responseHead = readHead(input)
            val status = responseHead.lineSequence().first()
                .split(' ')
                .getOrNull(1)
                ?.toIntOrNull()
                ?: -1
            val length = responseHead.lineSequence()
                .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                ?.substringAfter(':')
                ?.trim()
                ?.toIntOrNull()
            val responseBody = if (length != null && length > 0) {
                String(readExactly(input, length))
            } else {
                ""
            }
            return Response(status, responseHead, responseBody)
        }
    }

    private fun readHead(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        var matched = 0
        val marker = byteArrayOf(13, 10, 13, 10)
        while (true) {
            val value = input.read()
            if (value < 0) break
            bytes.write(value)
            if (value.toByte() == marker[matched]) {
                matched++
                if (matched == marker.size) break
            } else {
                matched = if (value.toByte() == marker[0]) 1 else 0
            }
        }
        return bytes.toString("ISO-8859-1")
    }

    private fun readLine(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val value = input.read()
            if (value < 0) break
            if (value == 13) {
                val next = input.read()
                if (next == 10) break
                if (next >= 0) bytes.write(next)
            } else {
                bytes.write(value)
            }
        }
        return bytes.toString("UTF-8")
    }

    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(bytes, offset, length - offset)
            if (read < 0) break
            offset += read
        }
        return if (offset == length) bytes else bytes.copyOf(offset)
    }

    private data class Response(
        val status: Int,
        val head: String,
        val body: String,
    ) {
        fun header(name: String): String? = head.lineSequence()
            .firstOrNull { it.startsWith("$name:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
    }

    private companion object {
        const val TOKEN = "abcd234567"
    }
}