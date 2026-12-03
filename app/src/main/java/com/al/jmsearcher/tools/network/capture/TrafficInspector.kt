package com.al.jmsearcher.tools.network.capture

/**
 * 应用层协议识别。
 *
 * 免 Root 抓包拿不到 TLS 明文，但可以从 ClientHello 中读出 SNI，
 * 从 HTTP 请求头中读出 Host，让连接列表至少能看到域名。
 */
internal object TrafficInspector {

    private val HTTP_METHODS = listOf(
        "GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS", "PATCH", "CONNECT", "TRACE",
    )

    fun inspectTcp(host: String, port: Int, data: ByteArray, length: Int): TrafficInspection {
        if (length <= 0) return TrafficInspection(portProtocol(port))

        if (looksLikeTls(data, length)) {
            return TrafficInspection("TLS", parseTlsSni(data, length))
        }
        if (looksLikeHttp2Preface(data, length)) {
            return TrafficInspection("HTTP/2", httpHost(data, length))
        }
        if (looksLikeHttpRequest(data, length)) {
            return TrafficInspection("HTTP", httpHost(data, length))
        }
        if (port == 53) {
            return TrafficInspection("DNS", parseDnsTcpName(data, length))
        }
        if (port == 22) return TrafficInspection("SSH")
        if (port == 21) return TrafficInspection("FTP")
        if (port == 25 || port == 587) return TrafficInspection("SMTP")
        if (port == 110) return TrafficInspection("POP3")
        if (port == 143 || port == 993) return TrafficInspection("IMAP")
        return TrafficInspection(portProtocol(port))
    }

    fun inspectUdp(host: String, port: Int, data: ByteArray, length: Int): TrafficInspection {
        if (length <= 0) return TrafficInspection("UDP")
        if (port == 53 || port == 5353) {
            val label = if (port == 5353) "mDNS" else "DNS"
            return TrafficInspection(label, parseDnsUdpName(data, length))
        }
        if (port == 1900) return TrafficInspection("SSDP")
        if (port == 123) return TrafficInspection("NTP")
        if (port == 67 || port == 68) return TrafficInspection("DHCP")
        if (port == 443 && (data[0].toInt() and 0x80) != 0) return TrafficInspection("QUIC")
        return TrafficInspection("UDP")
    }

    private fun looksLikeTls(data: ByteArray, length: Int): Boolean =
        length >= 5 &&
            (data[0].toInt() and 0xFF) == 0x16 &&
            (data[1].toInt() and 0xFF) == 0x03

    private fun looksLikeHttp2Preface(data: ByteArray, length: Int): Boolean {
        val preface = "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n"
        if (length < preface.length) return false
        return preface.indices.all { data[it].toInt() == preface[it].code }
    }

    private fun looksLikeHttpRequest(data: ByteArray, length: Int): Boolean {
        if (length < 4) return false
        val firstLineEnd = (0 until length).firstOrNull { data[it].toInt() == '\n'.code } ?: length
        val head = String(data, 0, minOf(firstLineEnd, 160), Charsets.ISO_8859_1)
        val method = head.substringBefore(' ')
        return method.uppercase() in HTTP_METHODS && head.contains(' ')
    }

    private fun httpHost(data: ByteArray, length: Int): String? {
        val text = String(data, 0, minOf(length, 4096), Charsets.ISO_8859_1)
        val lines = text.split("\r\n", "\n")
        val requestLine = lines.firstOrNull().orEmpty()
        // 绝对 URI：GET http://example.com/path HTTP/1.1
        val absolute = Regex("""^[A-Z]+ https?://([^/:\s]+)""", RegexOption.IGNORE_CASE)
            .find(requestLine)?.groupValues?.getOrNull(1)
        if (!absolute.isNullOrBlank()) return absolute
        lines.drop(1).firstOrNull { it.startsWith("Host:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.substringBefore(':')
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
        return null
    }

    /** 解析 TLS ClientHello 的 server_name 扩展。 */
    fun parseTlsSni(data: ByteArray, length: Int): String? {
        if (length < 9) return null
        var offset = 5 // TLS record header
        if ((data[offset].toInt() and 0xFF) != 0x01) return null // ClientHello
        offset += 4 // handshake type + 3-byte length

        // ClientHello: version(2) + random(32)
        offset += 2 + 32
        if (offset >= length) return null

        val sessionIdLength = data[offset].toInt() and 0xFF
        offset += 1 + sessionIdLength
        if (offset + 2 > length) return null

        val cipherLength = readU16(data, offset)
        offset += 2 + cipherLength
        if (offset >= length) return null

        val compressionLength = data[offset].toInt() and 0xFF
        offset += 1 + compressionLength
        if (offset + 2 > length) return null

        val extensionsLength = readU16(data, offset)
        offset += 2
        val extensionsEnd = minOf(offset + extensionsLength, length)

        while (offset + 4 <= extensionsEnd) {
            val type = readU16(data, offset)
            val size = readU16(data, offset + 2)
            offset += 4
            if (offset + size > extensionsEnd) return null
            if (type == 0x0000) return parseServerNameExtension(data, offset, size)
            offset += size
        }
        return null
    }

    private fun parseServerNameExtension(data: ByteArray, start: Int, size: Int): String? {
        if (size < 5) return null
        var offset = start + 2 // server_name_list length
        val end = start + size
        while (offset + 3 <= end) {
            val nameType = data[offset].toInt() and 0xFF
            val nameLength = readU16(data, offset + 1)
            offset += 3
            if (offset + nameLength > end) return null
            if (nameType == 0) {
                return String(data, offset, nameLength, Charsets.US_ASCII)
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
            offset += nameLength
        }
        return null
    }

    private fun parseDnsUdpName(data: ByteArray, length: Int): String? =
        parseDnsName(data, 12, length)

    private fun parseDnsTcpName(data: ByteArray, length: Int): String? {
        if (length < 14) return null
        return parseDnsName(data, 14, length)
    }

    private fun parseDnsName(data: ByteArray, start: Int, length: Int): String? {
        var offset = start
        val labels = mutableListOf<String>()
        var guard = 0
        while (offset < length && guard < 64) {
            val size = data[offset].toInt() and 0xFF
            offset++
            if (size == 0) return labels.joinToString(".").takeIf { it.isNotEmpty() }
            if ((size and 0xC0) != 0 || offset + size > length) return null
            labels += String(data, offset, size, Charsets.ISO_8859_1)
            offset += size
            guard++
        }
        return null
    }

    private fun portProtocol(port: Int): String = when (port) {
        21 -> "FTP"
        22 -> "SSH"
        23 -> "Telnet"
        25, 587 -> "SMTP"
        53 -> "DNS"
        80, 8080, 8000 -> "HTTP"
        110 -> "POP3"
        123 -> "NTP"
        143, 993 -> "IMAP"
        443, 8443 -> "TLS"
        else -> "TCP"
    }

    private fun readU16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
}