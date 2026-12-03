package com.al.jmsearcher.tools.network.capture

import java.net.InetAddress

/**
 * 把可读协议的内容解码成文本。
 *
 * 免 Root 抓包无法解密 TLS/QUIC，但 DNS 与明文 HTTP 本身就是可读的，
 * 把十六进制转成问题/应答、请求/响应文本，能让用户真正看到"包里的内容"。
 */
internal object TrafficDecoder {

    // 与 FlowBuilder 的嗅探上限保持一致，请求头（尤其是 Cookie/UA 客户端提示）
    // 可能超过 2KB，太小会导致找不到头部结束位置而始终无法解码。
    private const val MAX_TEXT_BYTES = 8192
    private const val MAX_CHARS = 2400

    /** DNS（UDP 单包，或 TCP 带 2 字节长度前缀）。 */
    fun decodeDns(data: ByteArray, offset: Int, length: Int, tcpFramed: Boolean): String? {
        if (tcpFramed) {
            if (length < 2) return null
            val size = ((data[offset].toInt() and 0xFF) shl 8) or
                (data[offset + 1].toInt() and 0xFF)
            if (size <= 0 || size + 2 > length) return null
            return decodeDnsMessage(data, offset + 2, size)
        }
        return decodeDnsMessage(data, offset, length)
    }

    /** 明文 HTTP 请求/响应文本，二进制内容返回 null。 */
    fun decodeHttp(data: ByteArray, offset: Int, length: Int): String? {
        if (length <= 4) return null
        val size = minOf(length, MAX_TEXT_BYTES)
        // 请求行里的 URL 可能很长（带大量查询参数），不能只看前 200 字节。
        val firstLineEnd = (0 until size).firstOrNull {
            data[offset + it].toInt() == '\n'.code
        } ?: return null
        val firstLine = String(data, offset, firstLineEnd, Charsets.ISO_8859_1)
        val looksLikeHttp = firstLine.startsWith("HTTP/") ||
            firstLine.substringBefore(' ').uppercase() in HTTP_METHODS
        if (!looksLikeHttp) return null

        // 头部还没接收完整时先不生成文本，后续数据块到达后重新解码。
        val headerEnd = headerEnd(data, offset, size)
        if (headerEnd < 0) return null
        var control = 0
        for (index in 0 until size) {
            val value = data[offset + index].toInt() and 0xFF
            if (value < 0x20 && value != 0x09 && value != 0x0A && value != 0x0D) control++
        }
        // 正文可能是压缩/二进制，控制字符太多就只保留头部。
        val end = if (control * 100 / size > 10) headerEnd else size
        if (end <= 0) return null
        return String(data, offset, end, Charsets.UTF_8)
            .trimEnd()
            .take(MAX_CHARS)
    }

    /** 返回头部结束位置；头部尚未完整时返回 -1。 */
    private fun headerEnd(data: ByteArray, offset: Int, size: Int): Int {
        for (index in 0 until size - 3) {
            if (data[offset + index].toInt() == '\r'.code &&
                data[offset + index + 1].toInt() == '\n'.code &&
                data[offset + index + 2].toInt() == '\r'.code &&
                data[offset + index + 3].toInt() == '\n'.code
            ) {
                return index + 4
            }
        }
        return -1
    }

    private fun decodeDnsMessage(data: ByteArray, start: Int, size: Int): String? {
        if (size < 12 || start + size > data.size) return null
        val end = start + size
        val flags = u16(data, start + 2)
        val questionCount = u16(data, start + 4)
        val answerCount = u16(data, start + 6)
        val isResponse = (flags and 0x8000) != 0
        val rcode = flags and 0x000F
        if (questionCount > 32 || answerCount > 128) return null

        val text = StringBuilder()
        if (isResponse) {
            text.append("响应 ").append(rcodeName(rcode))
        } else {
            text.append("查询")
        }
        text.append("（问题 ").append(questionCount)
            .append("，应答 ").append(answerCount).append("）\n")

        var cursor = start + 12
        repeat(questionCount) {
            val name = readName(data, cursor, end, start) ?: return null
            cursor = name.next
            if (cursor + 4 > end) return null
            val type = u16(data, cursor)
            val klass = u16(data, cursor + 2)
            cursor += 4
            text.append("？ ").append(name.value)
                .append(' ').append(typeName(type))
                .append(' ').append(classLabel(klass)).append('\n')
        }

        repeat(answerCount) {
            val name = readName(data, cursor, end, start) ?: return null
            cursor = name.next
            if (cursor + 10 > end) return null
            val type = u16(data, cursor)
            val klass = u16(data, cursor + 2)
            val ttl = u32(data, cursor + 4)
            val length = u16(data, cursor + 8)
            cursor += 10
            if (cursor + length > end) return null

            text.append("→ ").append(name.value)
                .append(' ').append(typeName(type))
                .append(' ').append(classLabel(klass))
                .append(" TTL=").append(ttl).append(' ')
            when (type) {
                TYPE_A -> text.append(
                    ip(data, cursor, 4) ?: "无效地址",
                )

                TYPE_AAAA -> text.append(
                    ip(data, cursor, 16) ?: "无效地址",
                )

                TYPE_CNAME, TYPE_NS, TYPE_PTR -> text.append(
                    readName(data, cursor, cursor + length, start)?.value ?: "无效域名",
                )

                TYPE_MX -> {
                    val preference = u16(data, cursor)
                    val exchange = readName(data, cursor + 2, cursor + length, start)?.value
                    text.append(preference).append(' ').append(exchange ?: "无效域名")
                }

                TYPE_TXT -> text.append(txt(data, cursor, length))

                TYPE_OPT -> text.append("EDNS0")

                else -> text.append(length).append(" 字节")
            }
            text.append('\n')
            cursor += length
        }

        return text.toString().trimEnd().take(MAX_CHARS)
    }

    private fun txt(data: ByteArray, start: Int, length: Int): String {
        val builder = StringBuilder()
        var cursor = start
        val end = start + length
        while (cursor < end) {
            val size = data[cursor].toInt() and 0xFF
            cursor++
            if (cursor + size > end) break
            if (builder.isNotEmpty()) builder.append(' ')
            builder.append(String(data, cursor, size, Charsets.UTF_8))
            cursor += size
        }
        return builder.toString()
    }

    private fun ip(data: ByteArray, start: Int, size: Int): String? =
        runCatching {
            InetAddress.getByAddress(data.copyOfRange(start, start + size)).hostAddress
        }.getOrNull()

    private data class NameResult(val value: String, val next: Int)

    /** 解析域名，支持 DNS 压缩指针；指针相对消息起点。 */
    private fun readName(data: ByteArray, start: Int, end: Int, messageStart: Int): NameResult? {
        val labels = mutableListOf<String>()
        var cursor = start
        var next = start
        var jumped = false
        var guard = 0
        while (guard++ < 128) {
            if (cursor < messageStart || cursor >= end) return null
            val size = data[cursor].toInt() and 0xFF
            if (size == 0) {
                if (!jumped) next = cursor + 1
                return NameResult(labels.joinToString(".").ifEmpty { "." }, next)
            }
            if ((size and 0xC0) == 0xC0) {
                if (cursor + 1 >= end) return null
                val pointer = ((size and 0x3F) shl 8) or (data[cursor + 1].toInt() and 0xFF)
                if (!jumped) next = cursor + 2
                jumped = true
                cursor = messageStart + pointer
                continue
            }
            if (size > 63 || cursor + 1 + size > end) return null
            labels += String(data, cursor + 1, size, Charsets.ISO_8859_1)
            cursor += 1 + size
        }
        return null
    }

    private fun u16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun u32(data: ByteArray, offset: Int): Long =
        ((data[offset].toLong() and 0xFF) shl 24) or
            ((data[offset + 1].toLong() and 0xFF) shl 16) or
            ((data[offset + 2].toLong() and 0xFF) shl 8) or
            (data[offset + 3].toLong() and 0xFF)

    private fun typeName(type: Int): String = when (type) {
        TYPE_A -> "A"
        TYPE_NS -> "NS"
        TYPE_CNAME -> "CNAME"
        TYPE_SOA -> "SOA"
        TYPE_PTR -> "PTR"
        TYPE_MX -> "MX"
        TYPE_TXT -> "TXT"
        TYPE_AAAA -> "AAAA"
        33 -> "SRV"
        TYPE_OPT -> "OPT"
        64 -> "SVCB"
        65 -> "HTTPS"
        else -> "TYPE$type"
    }

    private fun classLabel(klass: Int): String = when (klass) {
        1 -> "IN"
        3 -> "CH"
        4 -> "HS"
        255 -> "ANY"
        else -> "CLASS$klass"
    }

    private fun rcodeName(code: Int): String = when (code) {
        0 -> "NOERROR"
        1 -> "FORMERR"
        2 -> "SERVFAIL"
        3 -> "NXDOMAIN"
        4 -> "NOTIMP"
        5 -> "REFUSED"
        else -> "RCODE$code"
    }

    private val HTTP_METHODS = setOf(
        "GET", "POST", "PUT", "DELETE", "HEAD", "OPTIONS", "PATCH", "CONNECT", "TRACE",
    )

    private const val TYPE_A = 1
    private const val TYPE_NS = 2
    private const val TYPE_CNAME = 5
    private const val TYPE_SOA = 6
    private const val TYPE_PTR = 12
    private const val TYPE_MX = 15
    private const val TYPE_TXT = 16
    private const val TYPE_AAAA = 28
    private const val TYPE_OPT = 41
}