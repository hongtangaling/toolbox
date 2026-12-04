package com.al.jmsearcher.tools.network.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanProxyProtocolTest {

    @Test
    fun `绝对 URI 改写为 origin-form`() {
        val head = (
            "GET http://example.com:8080/a/b?x=1 HTTP/1.1\r\n" +
                "Host: example.com:8080\r\n" +
                "Proxy-Connection: keep-alive\r\n" +
                "User-Agent: test\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)

        val request = parseOk(head)
        assertEquals("GET", request.method)
        assertEquals("example.com", request.host)
        assertEquals(8080, request.port)
        assertTrue(!request.connect)

        val upstream = String(request.upstreamHead, Charsets.ISO_8859_1)
        assertTrue(upstream.startsWith("GET /a/b?x=1 HTTP/1.1\r\n"))
        assertTrue(upstream.contains("Host: example.com:8080\r\n"))
        assertTrue(upstream.contains("Connection: close\r\n"))
        assertTrue(!upstream.contains("Proxy-Connection", ignoreCase = true))
        assertEquals(0L, request.contentLength)
        assertTrue(!request.chunked)
    }

    @Test
    fun `origin-form 从 Host 读取目标`() {
        val head = (
            "POST /submit HTTP/1.1\r\n" +
                "Host: 192.168.1.10:8000\r\n" +
                "Content-Length: 5\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)

        val request = parseOk(head)
        assertEquals("192.168.1.10", request.host)
        assertEquals(8000, request.port)
        assertEquals(5L, request.contentLength)
    }

    @Test
    fun `CONNECT 解析主机与端口`() {
        val head = (
            "CONNECT example.com:443 HTTP/1.1\r\n" +
                "Host: example.com:443\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)

        val request = parseOk(head)
        assertTrue(request.connect)
        assertEquals("example.com", request.host)
        assertEquals(443, request.port)
        assertEquals(0, request.upstreamHead.size)
    }

    @Test
    fun `chunked 请求去掉 Content-Length`() {
        val head = (
            "POST http://example.com/upload HTTP/1.1\r\n" +
                "Host: example.com\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "Content-Length: 10\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)

        val request = parseOk(head)
        assertTrue(request.chunked)
        val upstream = String(request.upstreamHead, Charsets.ISO_8859_1)
        assertTrue(!upstream.contains("Content-Length", ignoreCase = true))
        assertTrue(upstream.contains("Transfer-Encoding: chunked", ignoreCase = true))
    }

    @Test
    fun `拒绝不支持的请求`() {
        assertRejected("GET https://example.com/ HTTP/1.1\r\nHost: example.com\r\n\r\n")
        assertRejected("GET /path HTTP/1.1\r\n\r\n")
        assertRejected("CONNECT example.com HTTP/1.1\r\nHost: example.com\r\n\r\n")
        assertRejected("GET http://example.com/ HTTP/1.1\r\nHost: example.com\r\nContent-Length: abc\r\n\r\n")
        assertRejected("GET http://example.com/ HTTP/1.1\r\nHost: example.com\r\nTransfer-Encoding: gzip\r\n\r\n")
    }

    private fun parseOk(head: ByteArray): ProxyRequest {
        val result = LanProxyProtocol.parse(head)
        assertTrue("解析失败：$result", result is ProxyParseResult.Parsed)
        return (result as ProxyParseResult.Parsed).request
    }

    private fun assertRejected(text: String) {
        val result = LanProxyProtocol.parse(text.toByteArray(Charsets.ISO_8859_1))
        assertTrue("应当拒绝：$text", result is ProxyParseResult.Rejected)
    }
}