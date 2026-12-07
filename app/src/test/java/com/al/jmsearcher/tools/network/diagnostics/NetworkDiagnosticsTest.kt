package com.al.jmsearcher.tools.network.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class NetworkDiagnosticsTest {

    @Test
    fun normalizeDomainStripsSchemePathAndPort() {
        assertEquals("example.com", normalizeDomain("https://example.com/path?q=1"))
        assertEquals("example.com", normalizeDomain("example.com:8080"))
        assertEquals("example.com", normalizeDomain("example.com."))
        assertEquals("example.com", normalizeDomain("  example.com  "))
    }

    @Test(expected = DiagnosticException::class)
    fun normalizeDomainRejectsBlank() {
        normalizeDomain("   ")
    }

    @Test(expected = DiagnosticException::class)
    fun normalizeDomainRejectsSpace() {
        normalizeDomain("exa mple.com")
    }

    @Test
    fun buildQueryEncodesHeaderQuestionAndEdns() {
        val query = buildDnsQuery(0x1234, "example.com", DnsRecordType.MX)

        assertEquals(0x12, query[0].toInt() and 0xFF)
        assertEquals(0x34, query[1].toInt() and 0xFF)
        assertEquals(0x01, query[2].toInt() and 0xFF) // RD
        assertEquals(0x00, query[3].toInt() and 0xFF)
        assertEquals(1, readU16(query, 4)) // QDCOUNT
        assertEquals(1, readU16(query, 10)) // ARCOUNT：EDNS0

        assertEquals(7, query[12].toInt() and 0xFF)
        assertEquals('e'.code, query[13].toInt() and 0xFF)
        // QNAME: 1+7 + 1+3 + 1 = 13 字节，QTYPE 从 25 开始
        assertEquals(DnsRecordType.MX.code, readU16(query, 25))
        assertEquals(1, readU16(query, 27)) // IN
    }

    @Test
    fun parseResponseReadsCompressedNamesAndCommonTypes() {
        val response = buildResponse()

        val parsed = parseDnsResponse(response)

        assertEquals(0x1234, parsed.id)
        assertEquals(0, parsed.rcode)
        assertEquals(4, parsed.answers.size)
        assertEquals("A", parsed.answers[0].typeLabel)
        assertEquals("93.184.216.34", parsed.answers[0].value)
        assertEquals(300, parsed.answers[0].ttl)
        assertEquals("example.com", parsed.answers[0].name)

        assertEquals("CNAME", parsed.answers[1].typeLabel)
        assertEquals("www.example.com", parsed.answers[1].value)

        assertEquals("MX", parsed.answers[2].typeLabel)
        assertEquals("10 mail.example.com", parsed.answers[2].value)

        assertEquals("TXT", parsed.answers[3].typeLabel)
        assertEquals("v=spf1 -allhello", parsed.answers[3].value)
    }

    @Test
    fun parseResponseReportsNxdomain() {
        val response = buildResponse(rcode = 3)

        val parsed = parseDnsResponse(response)

        assertEquals(3, parsed.rcode)
        assertEquals("NXDOMAIN（域名不存在）", rcodeLabel(parsed.rcode))
    }

    @Test
    fun parsePingOutputExtractsLossAndRtt() {
        val output = """
            PING example.com (93.184.216.34) 56(84) bytes of data.
            64 bytes from 93.184.216.34: icmp_seq=1 ttl=56 time=12.3 ms
            64 bytes from 93.184.216.34: icmp_seq=2 ttl=56 time=13.1 ms
            64 bytes from 93.184.216.34: icmp_seq=3 ttl=56 time=14.0 ms

            --- example.com ping statistics ---
            3 packets transmitted, 3 received, 0% packet loss, time 2003ms
            rtt min/avg/max/mdev = 12.300/13.133/14.000/0.700 ms
        """.trimIndent()

        val stats = parsePingOutput(output)

        assertEquals(3, stats.transmitted)
        assertEquals(3, stats.received)
        assertEquals(0.0, stats.lossPercent, 0.001)
        assertEquals(12.3, stats.minMillis ?: 0.0, 0.001)
        assertEquals(13.133, stats.avgMillis ?: 0.0, 0.001)
        assertEquals(14.0, stats.maxMillis ?: 0.0, 0.001)
    }

    @Test
    fun parsePingOutputHandlesPacketLoss() {
        val output = "2 packets transmitted, 1 received, 50% packet loss, time 1002ms"
        val stats = parsePingOutput(output)
        assertEquals(2, stats.transmitted)
        assertEquals(1, stats.received)
        assertEquals(50.0, stats.lossPercent, 0.001)
    }

    @Test
    fun validateHostAcceptsHostnameIpAndIpv6() {
        assertEquals("example.com", validateHost(" example.com "))
        assertEquals("192.168.1.1", validateHost("192.168.1.1"))
        assertEquals("::1", validateHost("::1"))
    }

    @Test(expected = DiagnosticException::class)
    fun validateHostRejectsOptionLikeInput() {
        validateHost("-c")
    }

    @Test(expected = DiagnosticException::class)
    fun validateHostRejectsWhitespace() {
        validateHost("exa mple.com")
    }

    @Test
    fun normalizeHttpUrlAddsScheme() {
        assertEquals("https://example.com/", normalizeHttpUrl("example.com").toString())
        assertEquals("http://example.com/a", normalizeHttpUrl("http://example.com/a").toString())
    }

    private fun buildResponse(rcode: Int = 0): ByteArray {
        val output = ByteArrayOutputStream()
        fun writeU16(value: Int) {
            output.write((value ushr 8) and 0xFF)
            output.write(value and 0xFF)
        }
        fun writeU32(value: Long) {
            output.write(((value ushr 24) and 0xFF).toInt())
            output.write(((value ushr 16) and 0xFF).toInt())
            output.write(((value ushr 8) and 0xFF).toInt())
            output.write((value and 0xFF).toInt())
        }
        fun writeName(name: String) {
            for (label in name.split('.')) {
                val bytes = label.toByteArray(Charsets.US_ASCII)
                output.write(bytes.size)
                output.write(bytes)
            }
            output.write(0)
        }
        fun writeAnswerHeader(type: Int, ttl: Long, dataLength: Int) {
            output.write(0xC0) // 指向问题里的 example.com
            output.write(0x0C)
            writeU16(type)
            writeU16(1)
            writeU32(ttl)
            writeU16(dataLength)
        }

        writeU16(0x1234)
        writeU16(0x8180 or (rcode and 0x0F))
        writeU16(1) // QDCOUNT
        writeU16(if (rcode == 3) 0 else 4) // ANCOUNT
        writeU16(0) // NSCOUNT
        writeU16(0) // ARCOUNT

        writeName("example.com")
        writeU16(1)
        writeU16(1)

        if (rcode == 3) return output.toByteArray()

        writeAnswerHeader(1, 300, 4)
        output.write(93)
        output.write(184)
        output.write(216)
        output.write(34)

        val cname = encodeName("www.example.com")
        writeAnswerHeader(5, 120, cname.size)
        output.write(cname)

        val exchange = encodeName("mail.example.com")
        writeAnswerHeader(15, 60, 2 + exchange.size)
        writeU16(10)
        output.write(exchange)

        val txt = byteArrayOf(11) +
            "v=spf1 -all".toByteArray(Charsets.UTF_8) +
            byteArrayOf(5) +
            "hello".toByteArray(Charsets.UTF_8)
        writeAnswerHeader(16, 60, txt.size)
        output.write(txt)

        return output.toByteArray()
    }

    private fun encodeName(name: String): ByteArray {
        val output = ByteArrayOutputStream()
        for (label in name.split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            output.write(bytes.size)
            output.write(bytes)
        }
        output.write(0)
        return output.toByteArray()
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
}