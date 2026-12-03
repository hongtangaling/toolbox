package com.al.jmsearcher.tools.network.capture

import org.junit.Assert.assertTrue
import org.junit.Test

class FlowBuilderTest {

    @Test
    fun `正文在后续数据块到达后重新解码`() {
        val flow = FlowBuilder("tcp-1", CaptureTransport.TCP, "example.com", 443, "1.2.3.4")
        // 模拟中间人解密后的 HTTPS 流程。
        flow.markIntercepted("example.com")

        val headers = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/plain\r\n" +
                "Content-Length: 5\r\n" +
                "\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        flow.onServerData(headers, 0, headers.size)
        val first = flow.snapshot().receivedDecoded
        assertTrue(first != null)
        // 第一块只有头部，正文还没到，先提示未完整。
        assertTrue(first!!.contains("正文未完整捕获"))

        val body = "hello".toByteArray(Charsets.ISO_8859_1)
        flow.onServerData(body, 0, body.size)
        val second = flow.snapshot().receivedDecoded
        assertTrue(second != null)
        assertTrue(second!!.endsWith("hello"))
        assertTrue(!second.contains("正文未完整捕获"))
    }

    @Test
    fun `同一连接的多条响应都能解码`() {
        val flow = FlowBuilder("tcp-3", CaptureTransport.TCP, "example.com", 443, "1.2.3.4")
        flow.markIntercepted("example.com")
        val body1 = """{"code":0,"data":0}"""
        val body2 = """{"code":0,"data":{"id":605}}"""
        val stream = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${body1.length}\r\n" +
                "\r\n" + body1 +
                "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${body2.length}\r\n" +
                "\r\n" + body2
            ).toByteArray(Charsets.ISO_8859_1)

        flow.onServerData(stream, 0, stream.size)
        val decoded = flow.snapshot().receivedDecoded
        assertTrue(decoded != null)
        assertTrue(decoded!!.contains(body1))
        assertTrue(decoded.contains(body2))
    }

    @Test
    fun `完整图片响应保留预览字节`() {
        val flow = FlowBuilder("tcp-2", CaptureTransport.TCP, "example.com", 443, "1.2.3.4")
        flow.markIntercepted("example.com")
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val head = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: image/png\r\n" +
                "Content-Length: 4\r\n" +
                "\r\n"
            ).toByteArray(Charsets.ISO_8859_1)

        // 正文还没到时不生成预览。
        flow.onServerData(head, 0, head.size)
        assertTrue(flow.snapshot().receivedImage == null)

        flow.onServerData(png, 0, png.size)
        val image = flow.snapshot().receivedImage
        assertTrue(image != null)
        assertTrue(image!!.contentEquals(png))
    }
}