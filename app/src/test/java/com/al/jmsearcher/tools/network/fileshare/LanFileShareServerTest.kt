package com.al.jmsearcher.tools.network.fileshare

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

class LanFileShareServerTest {

    private lateinit var tempFile: File
    private var server: LanFileShareServer? = null
    private val downloads = AtomicInteger()

    @Before
    fun setUp() {
        tempFile = File.createTempFile("lan-file-share-test", ".txt").apply {
            writeText("0123456789abcdef")
            deleteOnExit()
        }
        downloads.set(0)
        server = createServer().also { it.start() }
    }

    @After
    fun tearDown() {
        server?.close()
        server = null
    }

    @Test
    fun `列表页包含文件名和下载链接`() {
        val response = request("GET /t/token123/ HTTP/1.1\r\nHost: localhost\r\n\r\n")

        assertTrue(response.head.startsWith("HTTP/1.1 200"))
        val body = String(response.body, Charsets.UTF_8)
        assertTrue(body.contains("测试 文件.txt"))
        assertTrue(body.contains("/t/token123/f/1"))
    }

    @Test
    fun `下载返回文件内容与附件头`() {
        val response = request("GET /t/token123/f/1 HTTP/1.1\r\nHost: localhost\r\n\r\n")

        assertTrue(response.head.startsWith("HTTP/1.1 200"))
        assertTrue(response.head.contains("Content-Length: 16"))
        assertTrue(response.head.contains("Content-Disposition: attachment"))
        assertTrue(response.head.contains("filename*=UTF-8''"))
        assertEquals("0123456789abcdef", String(response.body, Charsets.UTF_8))
        assertEquals(1, downloads.get())
    }

    @Test
    fun `Range 请求返回 206 片段`() {
        val response = request(
            "GET /t/token123/f/1 HTTP/1.1\r\nHost: localhost\r\nRange: bytes=2-5\r\n\r\n",
        )

        assertTrue(response.head.startsWith("HTTP/1.1 206"))
        assertTrue(response.head.contains("Content-Range: bytes 2-5/16"))
        assertTrue(response.head.contains("Content-Length: 4"))
        assertEquals("2345", String(response.body, Charsets.UTF_8))
        assertEquals(1, downloads.get())
    }

    @Test
    fun `HEAD 请求只返回响应头`() {
        val response = request("HEAD /t/token123/f/1 HTTP/1.1\r\nHost: localhost\r\n\r\n")

        assertTrue(response.head.startsWith("HTTP/1.1 200"))
        assertTrue(response.head.contains("Content-Length: 16"))
        assertEquals(0, response.body.size)
        assertEquals(0, downloads.get())
    }

    @Test
    fun `错误令牌返回 404`() {
        val response = request("GET /t/wrong-token/ HTTP/1.1\r\nHost: localhost\r\n\r\n")

        assertTrue(response.head.startsWith("HTTP/1.1 404"))
    }

    @Test
    fun `非 GET HEAD 请求返回 405`() {
        val response = request("POST /t/token123/f/1 HTTP/1.1\r\nHost: localhost\r\n\r\n")

        assertTrue(response.head.startsWith("HTTP/1.1 405"))
        assertTrue(response.head.contains("Allow: GET, HEAD"))
    }

    @Test
    fun `分享令牌长度与字符集`() {
        repeat(20) {
            val token = newShareToken()
            assertEquals(8, token.length)
            assertTrue(token.all { it in "abcdefghijkmnpqrstuvwxyz23456789" })
        }
    }

    @Test
    fun `IPv6 地址生成带方括号的链接`() {
        assertEquals(
            "http://[2408:8207:1234:5678::1]:8088/t/ab12cd34/",
            buildShareUrl("2408:8207:1234:5678::1", 8088, "ab12cd34"),
        )
    }

    @Test
    fun `IPv4 地址链接格式保持不变`() {
        assertEquals(
            "http://192.168.1.10:8088/t/ab12cd34/",
            buildShareUrl("192.168.1.10", 8088, "ab12cd34"),
        )
    }

    @Test
    fun `IPv6 回环客户端可以访问`() {
        server?.close()
        server = null
        val loopback = runCatching { InetAddress.getByName("::1") }.getOrNull()
        assumeTrue("当前环境不支持 IPv6", loopback != null)
        val ipv6Server = runCatching {
            createServer(bindAddress = "::1", allowGlobalIpv6 = true)
        }.getOrNull()
        assumeTrue("IPv6 回环绑定失败", ipv6Server != null)
        server = ipv6Server!!.also { it.start() }

        val response = request(
            "GET /t/token123/ HTTP/1.1\r\nHost: localhost\r\n\r\n",
            loopback!!,
        )
        assertTrue(response.head.startsWith("HTTP/1.1 200"))
        assertTrue(String(response.body, Charsets.UTF_8).contains("测试 文件.txt"))
    }

    private fun createServer(
        bindAddress: String = "127.0.0.1",
        allowGlobalIpv6: Boolean = false,
    ): LanFileShareServer {
        val shareFile = ShareFile(
            id = 1,
            uri = "test://file",
            name = "测试 文件.txt",
            size = tempFile.length(),
            mimeType = "text/plain",
            open = { FileInputStream(tempFile) },
        )
        return LanFileShareServer(
            files = listOf(shareFile),
            token = "token123",
            bindAddress = bindAddress,
            port = 0,
            allowGlobalIpv6 = allowGlobalIpv6,
            onDownload = { downloads.incrementAndGet() },
        )
    }

    private fun request(
        raw: String,
        address: InetAddress = InetAddress.getByName("127.0.0.1"),
    ): Response {
        val active = server ?: error("服务器未启动")
        Socket(address, active.localPort).use { socket ->
            socket.soTimeout = 5_000
            socket.getOutputStream().apply {
                write(raw.toByteArray(Charsets.ISO_8859_1))
                flush()
            }
            val bytes = socket.getInputStream().readBytes()
            val end = headerEnd(bytes)
            return Response(
                head = String(bytes, 0, end, Charsets.ISO_8859_1),
                body = bytes.copyOfRange(end + 4, bytes.size),
            )
        }
    }

    private fun headerEnd(bytes: ByteArray): Int {
        for (index in 0..bytes.size - 4) {
            if (bytes[index] == 13.toByte() &&
                bytes[index + 1] == 10.toByte() &&
                bytes[index + 2] == 13.toByte() &&
                bytes[index + 3] == 10.toByte()
            ) {
                return index
            }
        }
        error("响应头不完整")
    }

    private data class Response(val head: String, val body: ByteArray)
}