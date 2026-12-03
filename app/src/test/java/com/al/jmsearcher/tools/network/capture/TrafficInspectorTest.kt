package com.al.jmsearcher.tools.network.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrafficInspectorTest {

    @Test
    fun `从 TLS ClientHello 中解析 SNI`() {
        val hello = tlsClientHello("api.example.com")
        val inspection = TrafficInspector.inspectTcp(
            host = "93.184.216.34",
            port = 443,
            data = hello,
            length = hello.size,
        )

        assertEquals("TLS", inspection.protocol)
        assertEquals("api.example.com", inspection.serverName)
    }

    @Test
    fun `TLS 数据不完整时不误判`() {
        val hello = tlsClientHello("api.example.com")
        // 只保留记录头与部分握手数据
        val partial = hello.copyOfRange(0, 20)
        val inspection = TrafficInspector.inspectTcp(
            host = "93.184.216.34",
            port = 443,
            data = partial,
            length = partial.size,
        )

        assertEquals("TLS", inspection.protocol)
        assertNull(inspection.serverName)
    }

    @Test
    fun `从 HTTP Host 头解析域名`() {
        val request = "GET /index.html HTTP/1.1\r\nHost: example.com:8080\r\n\r\n"
            .toByteArray(Charsets.ISO_8859_1)
        val inspection = TrafficInspector.inspectTcp("10.0.0.1", 80, request, request.size)

        assertEquals("HTTP", inspection.protocol)
        assertEquals("example.com", inspection.serverName)
    }

    @Test
    fun `从绝对 URI 解析域名`() {
        val request = "POST http://api.example.org/v1/items HTTP/1.1\r\n\r\n"
            .toByteArray(Charsets.ISO_8859_1)
        val inspection = TrafficInspector.inspectTcp("10.0.0.1", 80, request, request.size)

        assertEquals("HTTP", inspection.protocol)
        assertEquals("api.example.org", inspection.serverName)
    }

    @Test
    fun `识别 HTTP2 连接前言`() {
        val preface = "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".toByteArray(Charsets.ISO_8859_1)
        val inspection = TrafficInspector.inspectTcp("10.0.0.1", 443, preface, preface.size)

        assertEquals("HTTP/2", inspection.protocol)
    }

    @Test
    fun `解析 UDP DNS 查询域名`() {
        val query = dnsQuery("www.example.com")
        val inspection = TrafficInspector.inspectUdp("223.5.5.5", 53, query, query.size)

        assertEquals("DNS", inspection.protocol)
        assertEquals("www.example.com", inspection.serverName)
    }

    @Test
    fun `解析 TCP DNS 查询域名`() {
        val query = dnsQuery("tcp.example.com")
        val frame = ByteArray(query.size + 2)
        frame[0] = ((query.size shr 8) and 0xFF).toByte()
        frame[1] = (query.size and 0xFF).toByte()
        query.copyInto(frame, 2)

        val inspection = TrafficInspector.inspectTcp("223.5.5.5", 53, frame, frame.size)

        assertEquals("DNS", inspection.protocol)
        assertEquals("tcp.example.com", inspection.serverName)
    }

    @Test
    fun `识别 mDNS 与 QUIC`() {
        val mdns = dnsQuery("_services._dns-sd._udp.local")
        assertEquals("mDNS", TrafficInspector.inspectUdp("224.0.0.251", 5353, mdns, mdns.size).protocol)

        val quic = byteArrayOf(0xC3.toByte(), 0x00, 0x00, 0x00, 0x01)
        assertEquals("QUIC", TrafficInspector.inspectUdp("1.1.1.1", 443, quic, quic.size).protocol)
    }

    @Test
    fun `无特征流量按端口推断协议`() {
        val payload = "SSH-2.0-OpenSSH_9.6\r\n".toByteArray(Charsets.ISO_8859_1)
        assertEquals("SSH", TrafficInspector.inspectTcp("10.0.0.1", 22, payload, payload.size).protocol)

        val unknown = "hello".toByteArray(Charsets.ISO_8859_1)
        assertEquals("TCP", TrafficInspector.inspectTcp("10.0.0.1", 12345, unknown, unknown.size).protocol)
        assertEquals("UDP", TrafficInspector.inspectUdp("10.0.0.1", 12345, unknown, unknown.size).protocol)
    }

    /** 构造最小可解析的 TLS ClientHello，带 server_name 扩展。 */
    private fun tlsClientHello(host: String): ByteArray {
        val name = host.toByteArray(Charsets.US_ASCII)
        val serverName = byteArrayOf(
            0x00, (3 + name.size).toByte(), // server_name_list 长度
            0x00, // name_type = host_name
            0x00, name.size.toByte(),
        ) + name
        val extension = byteArrayOf(
            0x00, 0x00, // type = server_name
            ((serverName.size shr 8) and 0xFF).toByte(),
            (serverName.size and 0xFF).toByte(),
        ) + serverName

        val body = ByteArray(2 + 32 + 1) + // version + random + session_id_length(0)
            byteArrayOf(0x00, 0x02) + // cipher_suites_length
            byteArrayOf(0x13, 0x01) + // TLS_AES_128_GCM_SHA256
            byteArrayOf(0x01) + // compression_methods_length
            byteArrayOf(0x00) + // null compression
            byteArrayOf(
                ((extension.size shr 8) and 0xFF).toByte(),
                (extension.size and 0xFF).toByte(),
            ) + extension

        val handshake = byteArrayOf(
            0x01, // ClientHello
            ((body.size shr 16) and 0xFF).toByte(),
            ((body.size shr 8) and 0xFF).toByte(),
            (body.size and 0xFF).toByte(),
        ) + body

        return byteArrayOf(0x16, 0x03, 0x01, 0x00, handshake.size.toByte()) + handshake
    }

    /** 构造一个只有问题段的 DNS 查询报文。 */
    private fun dnsQuery(host: String): ByteArray {
        val header = ByteArray(12)
        header[0] = 0x12
        header[1] = 0x34
        header[2] = 0x01 // recursion desired
        header[5] = 0x01 // qdcount = 1

        val labels = java.io.ByteArrayOutputStream()
        host.split('.').forEach { label ->
            labels.write(label.length)
            labels.write(label.toByteArray(Charsets.US_ASCII))
        }
        labels.write(0)
        labels.write(byteArrayOf(0x00, 0x01, 0x00, 0x01)) // QTYPE A + QCLASS IN
        return header + labels.toByteArray()
    }
}