package com.al.jmsearcher.tools.network.capture

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.DataFormatException
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater

/**
 * 把可读协议的内容解码成文本。
 *
 * 免 Root 抓包无法解密 TLS/QUIC，但 DNS 与明文 HTTP 本身就是可读的，
 * 把十六进制转成问题/应答、请求/响应文本，能让用户真正看到"包里的内容"。
 */
internal object TrafficDecoder {

    // 与 FlowBuilder 的嗅探上限保持一致，请求头（尤其是 Cookie/UA 客户端提示）
    // 可能超过 2KB，太小会导致找不到头部结束位置而始终无法解码。
    private const val MAX_TEXT_BYTES = 64 * 1024
    private const val MAX_CHARS = 24_000
    private const val MAX_BODY_BYTES = 64 * 1024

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

    /**
     * 明文 HTTP 请求/响应文本，同一条连接上的多条报文逐条解码。
     *
     * 这里拿到的是线路上的原始字节，可能带 chunked 分块和 gzip/deflate 压缩。
     * 直接按 UTF-8 显示会变成乱码，所以先去掉分块、解压，再按 Content-Type
     * 判断是文本还是二进制；无法安全解析时只显示头部。
     */
    fun decodeHttp(data: ByteArray, offset: Int, length: Int): String? {
        val payloads = extractHttpMessages(data, offset, length)
        if (payloads.isEmpty()) return null
        val builder = StringBuilder()
        payloads.forEachIndexed { index, payload ->
            if (index > 0) builder.append("\n\n")
            appendPayload(builder, payload)
        }
        return builder.toString().take(MAX_CHARS)
    }

    private fun appendPayload(builder: StringBuilder, payload: HttpPayload) {
        builder.append(payload.headerText.trimEnd())
        val body = payload.body
        when {
            body == null ->
                builder.append("\n\n（正文使用 ${payload.contentEncoding} 压缩，暂不支持解压）")

            body.isEmpty() && !payload.bodyComplete -> builder.append("\n\n（正文未完整捕获）")
            body.isEmpty() -> Unit
            isBinaryContentType(payload.contentType) || !looksLikeText(body, payload.contentType) ->
                builder.append(
                    if (payload.bodyComplete) {
                        "\n\n（二进制正文 ${body.size} 字节，已省略）"
                    } else {
                        "\n\n（二进制正文较大，已捕获前 ${body.size} 字节，已省略）"
                    },
                )

            else -> {
                val text = String(body, charsetOf(payload.contentType) ?: Charsets.UTF_8).trimEnd()
                if (text.isNotEmpty()) {
                    builder.append("\n\n")
                    if (!payload.bodyComplete) {
                        builder.append("（正文较大，仅显示已捕获的前 ${body.size} 字节）\n")
                    }
                    builder.append(text)
                }
            }
        }
    }

    /** 解析后的 HTTP 报文：头部文本、去掉分块并解压后的正文、内容类型。 */
    internal class HttpPayload(
        val headerText: String,
        val contentType: String,
        val contentEncoding: String,
        val body: ByteArray?,
        val bodyComplete: Boolean,
    )

    /**
     * 把线路上的 HTTP 字节解析成每条报文的头部与正文。
     *
     * keep-alive 连接上会连续出现多条请求/响应，必须按 Content-Length 或
     * chunked 分块找到报文边界，否则只能看到第一条报文的正文。
     * 头部不完整或不是 HTTP 时返回空列表。
     */
    internal fun extractHttpMessages(
        data: ByteArray,
        offset: Int,
        length: Int,
    ): List<HttpPayload> {
        if (length <= 4) return emptyList()
        val limit = offset + minOf(length, MAX_TEXT_BYTES)
        val messages = ArrayList<HttpPayload>()
        var cursor = offset
        while (cursor < limit) {
            val parsed = parseHttpMessage(data, cursor, limit) ?: break
            messages += parsed.payload
            if (!parsed.hasNext || parsed.nextOffset <= cursor) break
            cursor = parsed.nextOffset
        }
        return messages
    }

    /** 兼容旧调用：只取第一条报文。 */
    internal fun extractHttp(data: ByteArray, offset: Int, length: Int): HttpPayload? =
        extractHttpMessages(data, offset, length).firstOrNull()

    private class ParsedHttpMessage(
        val payload: HttpPayload,
        val nextOffset: Int,
        val hasNext: Boolean,
    )

    private fun parseHttpMessage(data: ByteArray, start: Int, limit: Int): ParsedHttpMessage? {
        if (limit - start <= 4) return null
        // 请求行里的 URL 可能很长（带大量查询参数），不能只看前 200 字节。
        val firstLineEnd = (start until limit).firstOrNull {
            data[it].toInt() == '\n'.code
        } ?: return null
        val firstLine = String(data, start, firstLineEnd - start, Charsets.ISO_8859_1)
            .trimEnd('\r')
        val response = firstLine.startsWith("HTTP/")
        val request = !response && firstLine.substringBefore(' ').uppercase() in HTTP_METHODS
        if (!response && !request) return null

        // 头部还没接收完整时先不生成文本，后续数据块到达后重新解码。
        val headerLength = headerEnd(data, start, limit - start)
        if (headerLength < 0) return null
        val headerEndOffset = start + headerLength
        val headerText = String(data, start, headerLength, Charsets.ISO_8859_1)

        val contentType = headerValue(headerText, "content-type")
        val contentEncoding = headerValue(headerText, "content-encoding").lowercase()
        val transferEncoding = headerValue(headerText, "transfer-encoding").lowercase()
        val expectedLength = headerValue(headerText, "content-length").toLongOrNull()
        val chunked = transferEncoding.contains("chunked")

        // 1xx/204/304 响应没有正文；无状态码的响应也按无正文处理。
        val status = if (response) firstLine.split(' ').getOrNull(1)?.toIntOrNull() else null
        val noBody = response &&
            (status == null || status in 100..199 || status == 204 || status == 304)

        var rawBody = ByteArray(0)
        var bodyComplete = true
        var nextOffset = headerEndOffset
        var hasNext = true
        when {
            noBody -> Unit

            chunked -> {
                val result = dechunk(data, headerEndOffset, limit)
                rawBody = result.data
                bodyComplete = result.complete &&
                    (expectedLength == null || expectedLength <= result.data.size)
                nextOffset = result.end
            }

            expectedLength != null -> {
                val available = limit - headerEndOffset
                val bodySize = minOf(expectedLength, available.toLong()).toInt()
                rawBody = data.copyOfRange(headerEndOffset, headerEndOffset + bodySize)
                bodyComplete = available.toLong() >= expectedLength
                nextOffset = headerEndOffset + bodySize
            }

            response -> {
                // 没有 Content-Length 也没有 chunked，正文以连接关闭为界，
                // 无法确定下一条报文的起点，只能按已捕获内容解码这一条。
                rawBody = data.copyOfRange(headerEndOffset, limit)
                bodyComplete = false
                nextOffset = limit
                hasNext = false
            }

            // 请求既无 Content-Length 也无 chunked：没有正文，后续字节是下一条请求。
        }

        val body = when {
            rawBody.isEmpty() -> ByteArray(0)
            contentEncoding.isEmpty() || contentEncoding == "identity" -> rawBody
            contentEncoding.contains("gzip") -> gunzip(rawBody)
            contentEncoding.contains("deflate") -> inflate(rawBody)
            else -> null
        }
        return ParsedHttpMessage(
            payload = HttpPayload(headerText, contentType, contentEncoding, body, bodyComplete),
            nextOffset = nextOffset,
            hasNext = hasNext,
        )
    }

    /** 响应正文是否为图片（详情页据此渲染预览）。 */
    internal fun isImageType(contentType: String): Boolean =
        contentType.substringBefore(';').trim().lowercase().startsWith("image/")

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

    /** 取出请求行里的目标路径，例如 `GET /a/b.js?x=1 HTTP/1.1` 返回 `/a/b.js?x=1`。 */
internal fun requestTarget(headerText: String): String? {
    val line = headerText.lineSequence().firstOrNull()?.trimEnd('\r') ?: return null
    val parts = line.split(' ').filter { it.isNotEmpty() }
    if (parts.size < 3) return null
    if (parts[0].uppercase() !in HTTP_METHODS) return null
    return parts[1]
}

internal fun headerValue(headers: String, name: String): String {
        for (line in headers.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            if (line.substring(0, colon).trim().equals(name, ignoreCase = true)) {
                return line.substring(colon + 1).trim()
            }
        }
        return ""
    }

    private data class ChunkedBody(val data: ByteArray, val complete: Boolean, val end: Int)

    /**
     * 去掉 `Transfer-Encoding: chunked` 的分块长度行与结尾 0 块，
     * 同时返回报文结束位置，用于继续解析下一条响应。
     */
    private fun dechunk(data: ByteArray, start: Int, limit: Int): ChunkedBody {
        val out = ByteArrayOutputStream()
        var cursor = start
        var complete = false
        while (cursor < limit) {
            val lineEnd = findCrLf(data, cursor, limit)
                ?: return ChunkedBody(out.toByteArray(), false, limit)
            val line = String(data, cursor, lineEnd - cursor, Charsets.ISO_8859_1)
            val size = line.substringBefore(';').trim().toIntOrNull(16)
                ?: return ChunkedBody(out.toByteArray(), false, limit)
            cursor = lineEnd + 2
            if (size == 0) {
                // 跳过可选的 trailer，直到空行；报文在此结束。
                var trailerEnd = cursor
                var terminated = false
                while (trailerEnd < limit) {
                    val eol = findCrLf(data, trailerEnd, limit) ?: break
                    val empty = eol == trailerEnd
                    trailerEnd = eol + 2
                    if (empty) {
                        terminated = true
                        break
                    }
                }
                complete = terminated
                cursor = if (terminated) trailerEnd else limit
                break
            }
            if (cursor + size > limit) {
                out.write(data, cursor, limit - cursor)
                return ChunkedBody(out.toByteArray(), false, limit)
            }
            out.write(data, cursor, size)
            cursor += size
            if (cursor + 1 < limit &&
                data[cursor].toInt() == '\r'.code &&
                data[cursor + 1].toInt() == '\n'.code
            ) {
                cursor += 2
            } else if (cursor < limit) {
                return ChunkedBody(out.toByteArray(), false, limit)
            }
        }
        return ChunkedBody(out.toByteArray(), complete, cursor)
    }

    private fun findCrLf(data: ByteArray, start: Int, limit: Int): Int? {
        for (index in start until limit - 1) {
            if (data[index].toInt() == '\r'.code && data[index + 1].toInt() == '\n'.code) {
                return index
            }
        }
        return null
    }

    /** 数据块可能被快照截断，解压失败时保留已经得到的部分。 */
    private fun gunzip(bytes: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream()
        try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                val buffer = ByteArray(4096)
                while (out.size() < MAX_BODY_BYTES) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, minOf(read, MAX_BODY_BYTES - out.size()))
                }
            }
        } catch (_: Exception) {
            // 截断的 gzip 流会在结尾抛异常，仍返回已解压的内容。
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /** deflate 可能是 zlib 包装或裸流，两种都尝试。 */
    private fun inflate(bytes: ByteArray): ByteArray? {
        for (nowrap in listOf(false, true)) {
            val inflater = Inflater(nowrap)
            val out = ByteArrayOutputStream()
            try {
                inflater.setInput(bytes)
                val buffer = ByteArray(4096)
                while (!inflater.finished() && out.size() < MAX_BODY_BYTES) {
                    val read = inflater.inflate(buffer)
                    if (read == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) break
                    } else {
                        out.write(buffer, 0, minOf(read, MAX_BODY_BYTES - out.size()))
                    }
                }
                if (out.size() > 0 || inflater.finished()) return out.toByteArray()
            } catch (_: DataFormatException) {
                if (out.size() > 0) return out.toByteArray()
            } finally {
                inflater.end()
            }
        }
        return null
    }

    private fun isBinaryContentType(contentType: String): Boolean {
        val value = contentType.substringBefore(';').trim().lowercase()
        if (value.isEmpty()) return false
        if (value.startsWith("text/")) return false
        return value.startsWith("image/") ||
            value.startsWith("audio/") ||
            value.startsWith("video/") ||
            value.startsWith("font/") ||
            value in BINARY_TYPES ||
            value.endsWith("+protobuf")
    }

    /**
     * 没有 Content-Type 时，用 UTF-8 严格解码 + 控制字符比例判断是否文本；
     * 这样图片、压缩包等二进制不会显示成乱码。
     */
    private fun looksLikeText(body: ByteArray, contentType: String): Boolean {
        val charset = charsetOf(contentType)
        if (charset != null) return true
        val utf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(body))
            true
        }.getOrDefault(false)
        if (!utf8) return false
        var control = 0
        for (value in body) {
            val byte = value.toInt() and 0xFF
            if (byte < 0x20 && byte != 0x09 && byte != 0x0A && byte != 0x0D) control++
        }
        return body.isEmpty() || control * 100 / body.size <= 5
    }

    private fun charsetOf(contentType: String): Charset? {
        val marker = "charset="
        val index = contentType.lowercase().indexOf(marker)
        if (index < 0) return null
        val name = contentType.substring(index + marker.length)
            .substringBefore(';')
            .trim()
            .trim('"', '\'')
        return runCatching { Charset.forName(name) }.getOrNull()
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

    /** 这些 Content-Type 即使没有 charset 也按二进制处理。 */
    private val BINARY_TYPES = setOf(
        "application/octet-stream",
        "application/zip",
        "application/gzip",
        "application/x-gzip",
        "application/pdf",
        "application/wasm",
        "application/protobuf",
        "application/x-protobuf",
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