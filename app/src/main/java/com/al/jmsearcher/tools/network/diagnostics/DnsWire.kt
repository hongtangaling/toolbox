package com.al.jmsearcher.tools.network.diagnostics

import java.io.ByteArrayOutputStream
import java.net.IDN
import java.net.InetAddress

/** 解析后的 DNS 报文。 */
internal data class ParsedDnsResponse(
    val id: Int,
    val rcode: Int,
    val truncated: Boolean,
    val answers: List<DnsAnswer>,
)

/**
 * 把用户输入整理成可查询的域名。
 *
 * 允许直接粘贴网址：会去掉协议、路径、查询串和 `:端口`；中文域名转成 punycode。
 */
internal fun normalizeDomain(raw: String): String {
    var value = raw.trim()
    if (value.isEmpty()) throw DiagnosticException("请输入域名")
    if (value.startsWith("http://", ignoreCase = true)) {
        value = value.substring(7)
    } else if (value.startsWith("https://", ignoreCase = true)) {
        value = value.substring(8)
    }
    value = value.substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    if (value.count { it == ':' } == 1) {
        val hostPart = value.substringBefore(':')
        val portPart = value.substringAfter(':')
        if (portPart.isNotEmpty() && portPart.all { it.isDigit() }) {
            value = hostPart
        }
    }
    if (value.contains(':')) {
        throw DiagnosticException("请输入域名，不要直接填 IP 地址")
    }
    value = value.trimEnd('.')
    if (value.isEmpty()) throw DiagnosticException("请输入域名")
    if (value.length > 253) throw DiagnosticException("域名太长")

    val ascii = try {
        IDN.toASCII(value)
    } catch (error: IllegalArgumentException) {
        throw DiagnosticException("域名格式不正确")
    }
    val labels = ascii.split('.')
    if (labels.any { it.isEmpty() }) throw DiagnosticException("域名格式不正确")
    for (label in labels) {
        if (label.length > 63) throw DiagnosticException("域名标签超过 63 个字符")
        if (!label.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            throw DiagnosticException("域名包含不支持的字符")
        }
    }
    return ascii
}

/** 构造一个带 EDNS0（4096 字节 UDP 载荷）的 DNS 查询报文。 */
internal fun buildDnsQuery(id: Int, domain: String, type: DnsRecordType): ByteArray {
    val output = ByteArrayOutputStream()
    fun writeU16(value: Int) {
        output.write((value ushr 8) and 0xFF)
        output.write(value and 0xFF)
    }

    writeU16(id and 0xFFFF)
    writeU16(0x0100) // RD=1
    writeU16(1) // QDCOUNT
    writeU16(0) // ANCOUNT
    writeU16(0) // NSCOUNT
    writeU16(1) // ARCOUNT：一条 EDNS0 OPT

    for (label in domain.split('.')) {
        val bytes = label.toByteArray(Charsets.US_ASCII)
        if (bytes.size !in 1..63) throw DiagnosticException("域名标签格式不正确")
        output.write(bytes.size)
        output.write(bytes)
    }
    output.write(0)
    writeU16(type.code)
    writeU16(1) // IN

    // OPT：NAME=root, TYPE=41, CLASS=4096（UDP 载荷）, TTL=0, RDLEN=0
    output.write(0)
    writeU16(41)
    writeU16(4096)
    writeU16(0)
    writeU16(0)
    writeU16(0)
    return output.toByteArray()
}

/** 解析 DNS 应答，只读取 answer 段；未知类型显示为十六进制预览。 */
internal fun parseDnsResponse(bytes: ByteArray): ParsedDnsResponse {
    if (bytes.size < 12) throw DiagnosticException("DNS 响应过短")
    val id = readU16(bytes, 0)
    val flags = readU16(bytes, 2)
    val questionCount = readU16(bytes, 4)
    val answerCount = readU16(bytes, 6)
    val rcode = flags and 0x000F
    val truncated = (flags and 0x0200) != 0

    val reader = DnsNameReader(bytes)
    var offset = 12
    repeat(questionCount) {
        val (_, nextOffset) = reader.read(offset)
        offset = nextOffset + 4
        if (offset > bytes.size) throw DiagnosticException("DNS 问题段格式错误")
    }

    val answers = ArrayList<DnsAnswer>(minOf(answerCount, 64))
    repeat(answerCount) {
        val (name, afterName) = reader.read(offset)
        if (afterName + 10 > bytes.size) throw DiagnosticException("DNS 应答段格式错误")
        val typeCode = readU16(bytes, afterName)
        val ttl = readU32(bytes, afterName + 4)
        val dataLength = readU16(bytes, afterName + 8)
        val dataOffset = afterName + 10
        if (dataOffset + dataLength > bytes.size) {
            throw DiagnosticException("DNS 应答记录长度异常")
        }
        answers += DnsAnswer(
            name = name,
            typeLabel = typeLabel(typeCode),
            ttl = ttl,
            value = decodeRData(bytes, reader, typeCode, dataOffset, dataLength),
        )
        offset = dataOffset + dataLength
    }

    return ParsedDnsResponse(id, rcode, truncated, answers)
}

private fun decodeRData(
    bytes: ByteArray,
    reader: DnsNameReader,
    typeCode: Int,
    offset: Int,
    length: Int,
): String {
    return when (typeCode) {
        1 -> {
            if (length != 4) return "A 记录长度异常"
            runCatching {
                InetAddress.getByAddress(bytes.copyOfRange(offset, offset + 4)).hostAddress.orEmpty()
            }.getOrDefault("无效地址")
        }

        28 -> {
            if (length != 16) return "AAAA 记录长度异常"
            runCatching {
                InetAddress.getByAddress(bytes.copyOfRange(offset, offset + 16))
                    .hostAddress
                    ?.substringBefore('%')
                    .orEmpty()
            }.getOrDefault("无效地址")
        }

        2, 5, 12 -> reader.read(offset).first

        6 -> decodeSoa(bytes, reader, offset, length)

        15 -> {
            if (length < 3) {
                "MX 记录长度异常"
            } else {
                val preference = readU16(bytes, offset)
                val exchange = reader.read(offset + 2).first
                "$preference $exchange"
            }
        }

        16 -> decodeTxt(bytes, offset, length)

        33 -> {
            if (length < 7) {
                "SRV 记录长度异常"
            } else {
                val priority = readU16(bytes, offset)
                val weight = readU16(bytes, offset + 2)
                val port = readU16(bytes, offset + 4)
                val target = reader.read(offset + 6).first
                "priority=$priority weight=$weight port=$port $target"
            }
        }

        257 -> {
            if (length < 2) {
                "CAA 记录长度异常"
            } else {
                val flags = bytes[offset].toInt() and 0xFF
                val tagLength = bytes[offset + 1].toInt() and 0xFF
                if (offset + 2 + tagLength > offset + length) {
                    "CAA 记录长度异常"
                } else {
                    val tag = String(bytes, offset + 2, tagLength, Charsets.US_ASCII)
                    val value = String(
                        bytes,
                        offset + 2 + tagLength,
                        length - 2 - tagLength,
                        Charsets.UTF_8,
                    )
                    "flags=$flags $tag \"$value\""
                }
            }
        }

        else -> {
            val preview = bytes.copyOfRange(offset, offset + minOf(length, 32))
                .joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
            "TYPE$typeCode（${length} 字节）：$preview"
        }
    }
}

private fun decodeSoa(
    bytes: ByteArray,
    reader: DnsNameReader,
    offset: Int,
    length: Int,
): String {
    val end = offset + length
    val (mname, afterMname) = reader.read(offset)
    if (afterMname > end) return "SOA 记录长度异常"
    val (rname, afterRname) = reader.read(afterMname)
    if (afterRname + 20 > end) return "SOA 记录长度异常"
    val serial = readU32(bytes, afterRname)
    val refresh = readU32(bytes, afterRname + 4)
    val retry = readU32(bytes, afterRname + 8)
    val expire = readU32(bytes, afterRname + 12)
    val minimum = readU32(bytes, afterRname + 16)
    return "mname=$mname rname=$rname serial=$serial refresh=$refresh " +
        "retry=$retry expire=$expire minimum=$minimum"
}

private fun decodeTxt(bytes: ByteArray, offset: Int, length: Int): String {
    val end = offset + length
    var position = offset
    val parts = ArrayList<String>()
    while (position < end) {
        val chunkLength = bytes[position].toInt() and 0xFF
        position += 1
        if (position + chunkLength > end) {
            parts += "（TXT 长度异常）"
            break
        }
        parts += String(bytes, position, chunkLength, Charsets.UTF_8)
        position += chunkLength
    }
    return parts.joinToString("")
}

private fun typeLabel(code: Int): String = when (code) {
    1 -> "A"
    2 -> "NS"
    5 -> "CNAME"
    6 -> "SOA"
    12 -> "PTR"
    15 -> "MX"
    16 -> "TXT"
    28 -> "AAAA"
    33 -> "SRV"
    257 -> "CAA"
    else -> "TYPE$code"
}

private fun readU16(bytes: ByteArray, offset: Int): Int {
    if (offset + 2 > bytes.size) throw DiagnosticException("DNS 响应格式错误")
    return ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
}

private fun readU32(bytes: ByteArray, offset: Int): Long {
    if (offset + 4 > bytes.size) throw DiagnosticException("DNS 响应格式错误")
    return ((bytes[offset].toLong() and 0xFF) shl 24) or
        ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
        ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
        (bytes[offset + 3].toLong() and 0xFF)
}

/** 支持压缩指针的 DNS 名称读取器。 */
private class DnsNameReader(private val bytes: ByteArray) {

    fun read(start: Int): Pair<String, Int> {
        val labels = ArrayList<String>()
        var position = start
        var nextOffset = -1
        var jumps = 0

        while (true) {
            if (position !in bytes.indices) throw DiagnosticException("DNS 名称越界")
            val length = bytes[position].toInt() and 0xFF
            when {
                length == 0 -> {
                    position += 1
                    break
                }

                (length and 0xC0) == 0xC0 -> {
                    if (position + 1 >= bytes.size) {
                        throw DiagnosticException("DNS 名称指针越界")
                    }
                    if (nextOffset < 0) nextOffset = position + 2
                    jumps += 1
                    if (jumps > 16) throw DiagnosticException("DNS 名称指针循环")
                    position = ((length and 0x3F) shl 8) or
                        (bytes[position + 1].toInt() and 0xFF)
                }

                (length and 0xC0) != 0 -> throw DiagnosticException("DNS 名称标签格式错误")

                else -> {
                    if (position + 1 + length > bytes.size) {
                        throw DiagnosticException("DNS 名称越界")
                    }
                    labels += String(bytes, position + 1, length, Charsets.UTF_8)
                    position += 1 + length
                }
            }
        }

        val name = if (labels.isEmpty()) "." else labels.joinToString(".")
        return name to (if (nextOffset >= 0) nextOffset else position)
    }
}