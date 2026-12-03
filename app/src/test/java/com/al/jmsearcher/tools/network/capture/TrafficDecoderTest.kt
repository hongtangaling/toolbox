package com.al.jmsearcher.tools.network.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class TrafficDecoderTest {

    @Test
    fun `解码 DNS 查询`() {
        val query = dnsQuery("www.example.com")
        val text = TrafficDecoder.decodeDns(query, 0, query.size, tcpFramed = false)

        assertTrue(text != null)
        assertTrue(text!!.startsWith("查询"))
        assertTrue(text.contains("？ www.example.com A IN"))
    }

    @Test
    fun `解码 DNS 响应与 A 记录`() {
        val response = dnsResponse()
        val text = TrafficDecoder.decodeDns(response, 0, response.size, tcpFramed = false)

        assertTrue(text != null)
        assertTrue(text!!.startsWith("响应 NOERROR"))
        assertTrue(text.contains("？ example.com A IN"))
        assertTrue(text.contains("→ example.com A IN TTL=60 93.184.216.34"))
    }

    @Test
    fun `解码 TCP 封装的 DNS`() {
        val query = dnsQuery("tcp.example.com")
        val frame = ByteArray(query.size + 2)
        frame[0] = ((query.size shr 8) and 0xFF).toByte()
        frame[1] = (query.size and 0xFF).toByte()
        query.copyInto(frame, 2)

        val text = TrafficDecoder.decodeDns(frame, 0, frame.size, tcpFramed = true)
        assertTrue(text != null)
        assertTrue(text!!.contains("？ tcp.example.com A IN"))
    }

    @Test
    fun `缺少完整头部时不解码 DNS`() {
        val query = dnsQuery("example.com")
        assertNull(TrafficDecoder.decodeDns(query, 0, 6, tcpFramed = false))
    }

    @Test
    fun `解码明文 HTTP 请求`() {
        val request = (
            "GET /api/items?page=1 HTTP/1.1\r\n" +
                "Host: api.example.com\r\n" +
                "User-Agent: test\r\n" +
                "\r\n"
            ).toByteArray(Charsets.ISO_8859_1)

        val text = TrafficDecoder.decodeHttp(request, 0, request.size)
        assertTrue(text != null)
        assertTrue(text!!.startsWith("GET /api/items?page=1 HTTP/1.1"))
        assertTrue(text.contains("Host: api.example.com"))
    }

    @Test
    fun `解码明文 HTTP 响应`() {
        val response = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Length: 5\r\n" +
                "\r\n" +
                "hello"
            ).toByteArray(Charsets.ISO_8859_1)

        val text = TrafficDecoder.decodeHttp(response, 0, response.size)
        assertTrue(text != null)
        assertTrue(text!!.startsWith("HTTP/1.1 200 OK"))
        assertTrue(text.endsWith("hello"))
    }

    @Test
    fun `头部不完整时等待下一块数据`() {
        val partial = "GET / HTTP/1.1\r\nHost: example.com\r\n"
            .toByteArray(Charsets.ISO_8859_1)
        assertNull(TrafficDecoder.decodeHttp(partial, 0, partial.size))
    }

    @Test
    fun `二进制内容不作为 HTTP 文本`() {
        val binary = ByteArray(64) { (0x80 + it).toByte() }
        assertNull(TrafficDecoder.decodeHttp(binary, 0, binary.size))
    }

    @Test
    fun `解压 chunked gzip 响应`() {
        val json = """{"code":401,"message":"访问此资源需要完整的身份验证"}"""
            .toByteArray(Charsets.UTF_8)
        val gzipped = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(json) }
        }.toByteArray()
        val chunked = ByteArrayOutputStream().also { out ->
            out.write("${gzipped.size.toString(16)}\r\n".toByteArray(Charsets.ISO_8859_1))
            out.write(gzipped)
            out.write("\r\n0\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()
        val head = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json; charset=UTF-8\r\n" +
                "Transfer-Encoding: chunked\r\n" +
                "Content-Encoding: gzip\r\n" +
                "\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        val response = head + chunked

        val text = TrafficDecoder.decodeHttp(response, 0, response.size)
        assertTrue(text != null)
        assertTrue(text!!.contains("Content-Encoding: gzip"))
        assertTrue(text.contains("\"code\":401"))
        // 正文应只剩解压后的 JSON，不含分块长度行或 gzip 字节
        assertEquals(String(json, Charsets.UTF_8), text.substringAfter("\n\n"))
    }

    @Test
    fun `keep-alive 连接上的多条响应逐条解码`() {
        val body1 = """{"code":0,"message":"success","data":0}"""
        val body2 = """{"code":0,"data":{"shopId":1785756701,"name":"demo"}}"""
        val first = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${body1.toByteArray(Charsets.UTF_8).size}\r\n" +
            "\r\n" + body1
        val second = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${body2.toByteArray(Charsets.UTF_8).size}\r\n" +
            "\r\n" + body2
        val stream = (first + second).toByteArray(Charsets.ISO_8859_1)

        val messages = TrafficDecoder.extractHttpMessages(stream, 0, stream.size)
        assertEquals(2, messages.size)
        val text = TrafficDecoder.decodeHttp(stream, 0, stream.size)
        assertTrue(text != null)
        assertTrue(text!!.contains(body1))
        assertTrue(text.contains(body2))
    }

    @Test
    fun `chunked 响应结束后继续解析下一条响应`() {
        val body1 = """{"code":0,"data":0}"""
        val gzipped = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(body1.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        val chunked = ByteArrayOutputStream().also { out ->
            out.write("${gzipped.size.toString(16)}\r\n".toByteArray(Charsets.ISO_8859_1))
            out.write(gzipped)
            out.write("\r\n0\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        }
        val body2 = """{"code":0,"data":{"id":605}}"""
        val stream = ByteArrayOutputStream().also { out ->
            out.write(
                ("HTTP/1.1 200 \r\n" +
                    "Content-Type: application/json\r\n" +
                    "Transfer-Encoding: chunked\r\n" +
                    "Content-Encoding: gzip\r\n" +
                    "\r\n").toByteArray(Charsets.ISO_8859_1),
            )
            out.write(chunked.toByteArray())
            out.write(
                ("HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/json\r\n" +
                    "Content-Length: ${body2.toByteArray(Charsets.UTF_8).size}\r\n" +
                    "\r\n" + body2).toByteArray(Charsets.ISO_8859_1),
            )
        }.toByteArray()

        val messages = TrafficDecoder.extractHttpMessages(stream, 0, stream.size)
        assertEquals(2, messages.size)
        assertEquals(body1, String(messages[0].body!!, Charsets.UTF_8))
        val text = TrafficDecoder.decodeHttp(stream, 0, stream.size)
        assertTrue(text != null)
        assertTrue(text!!.contains(body1))
        assertTrue(text.contains(body2))
    }

    @Test
    fun `多条请求不会被当成上一条的正文`() {
        val stream = (
            "GET /api/a HTTP/1.1\r\nHost: example.com\r\n\r\n" +
                "GET /api/b HTTP/1.1\r\nHost: example.com\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)

        val messages = TrafficDecoder.extractHttpMessages(stream, 0, stream.size)
        assertEquals(2, messages.size)
        val text = TrafficDecoder.decodeHttp(stream, 0, stream.size)
        assertTrue(text != null)
        assertTrue(text!!.contains("GET /api/a"))
        assertTrue(text.contains("GET /api/b"))
    }

    @Test
    fun `提取完整图片正文供预览`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val head = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: image/png\r\n" +
                "Content-Length: 4\r\n" +
                "\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        val response = head + png

        val payload = TrafficDecoder.extractHttp(response, 0, response.size)
        assertTrue(payload != null)
        assertTrue(payload!!.bodyComplete)
        assertTrue(payload.body!!.contentEquals(png))
        assertTrue(TrafficDecoder.isImageType(payload.contentType))
    }

    @Test
    fun `二进制正文只显示说明`() {
        val head = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: image/webp\r\n" +
                "Content-Length: 4\r\n" +
                "\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        val response = head + byteArrayOf(0x52, 0x49, 0x46, 0x46)

        val text = TrafficDecoder.decodeHttp(response, 0, response.size)
        assertTrue(text != null)
        assertTrue(text!!.contains("二进制正文 4 字节，已省略"))
        assertFalse(text.contains("RIFF"))
    }

    private fun dnsQuery(host: String): ByteArray {
        val header = ByteArray(12)
        header[0] = 0x12
        header[1] = 0x34
        header[2] = 0x01
        header[5] = 0x01

        val labels = java.io.ByteArrayOutputStream()
        host.split('.').forEach { label ->
            labels.write(label.length)
            labels.write(label.toByteArray(Charsets.US_ASCII))
        }
        labels.write(0)
        labels.write(byteArrayOf(0x00, 0x01, 0x00, 0x01))
        return header + labels.toByteArray()
    }

    /** example.com A -> 93.184.216.34，answer 名字使用压缩指针。 */
    private fun dnsResponse(): ByteArray {
        val question = dnsQuery("example.com").copyOfRange(12, dnsQuery("example.com").size)
        val header = ByteArray(12)
        header[0] = 0x12
        header[1] = 0x34
        header[2] = 0x81.toByte()
        header[3] = 0x80.toByte()
        header[5] = 0x01
        header[7] = 0x01

        val answer = byteArrayOf(
            0xC0.toByte(), 0x0C, // 指向问题中的 example.com
            0x00, 0x01, // A
            0x00, 0x01, // IN
            0x00, 0x00, 0x00, 0x3C, // TTL 60
            0x00, 0x04, // RDLENGTH
            93.toByte(), 184.toByte(), 216.toByte(), 34.toByte(),
        )
        return header + question + answer
    }
}