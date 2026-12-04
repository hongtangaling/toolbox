package com.al.jmsearcher.tools.network.capture

import java.net.URI
import java.net.URISyntaxException

/**
 * 内网 HTTP 代理的请求解析。
 *
 * 只实现显式代理需要的部分：绝对 URI 的普通请求，以及 CONNECT 隧道。
 * 解析结果会生成两段请求头：
 * - [ProxyRequest.clientHead] 保留客户端原文，用于抓包界面展示与解码；
 * - [ProxyRequest.upstreamHead] 是改写后的 origin-form 请求头，发给目标服务器。
 */
internal data class ProxyRequest(
    val method: String,
    val host: String,
    val port: Int,
    val connect: Boolean,
    val clientHead: ByteArray,
    val upstreamHead: ByteArray,
    val contentLength: Long,
    val chunked: Boolean,
)

internal sealed interface ProxyParseResult {
    data class Parsed(val request: ProxyRequest) : ProxyParseResult
    data class Rejected(val status: Int, val reason: String) : ProxyParseResult
}

internal object LanProxyProtocol {

    const val MAX_HEAD_BYTES = 64 * 1024

    private val METHOD_PATTERN = Regex("[A-Za-z]+")
    private val HEADER_NAME_PATTERN = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")

    // 逐跳头不能转发给目标服务器，否则会破坏这一跳的连接语义。
    private val HOP_BY_HOP = setOf(
        "connection",
        "proxy-connection",
        "proxy-authorization",
        "keep-alive",
        "expect",
        "te",
        "trailer",
        "upgrade",
    )

    fun parse(head: ByteArray): ProxyParseResult {
        if (head.isEmpty()) return ProxyParseResult.Rejected(400, "空请求")

        val text = String(head, Charsets.ISO_8859_1)
        val headerEnd = text.indexOf("\r\n\r\n")
        val headText = if (headerEnd >= 0) text.substring(0, headerEnd) else text
        val lines = headText.split("\r\n")
        val requestLine = lines.firstOrNull().orEmpty()
        val parts = requestLine.split(' ')
        if (parts.size < 3) {
            return ProxyParseResult.Rejected(400, "请求行格式不正确")
        }

        val method = parts[0]
        val target = parts[1]
        val version = parts[2]
        if (!METHOD_PATTERN.matches(method)) {
            return ProxyParseResult.Rejected(400, "不支持的请求方法")
        }
        if (version != "HTTP/1.1" && version != "HTTP/1.0") {
            return ProxyParseResult.Rejected(505, "不支持的 HTTP 版本")
        }

        val headers = ArrayList<Pair<String, String>>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) {
                return ProxyParseResult.Rejected(400, "请求头格式不正确")
            }
            val name = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim()
            if (!HEADER_NAME_PATTERN.matches(name) || value.any { it == '\r' || it == '\n' || it == '\u0000' }) {
                return ProxyParseResult.Rejected(400, "请求头包含非法字符")
            }
            headers += name to value
        }

        if (method.equals("CONNECT", ignoreCase = true)) {
            val authority = parseAuthority(target)
                ?: return ProxyParseResult.Rejected(400, "CONNECT 目标格式不正确")
            val port = authority.port
                ?: return ProxyParseResult.Rejected(400, "CONNECT 目标缺少端口")
            if (port !in 1..65535) {
                return ProxyParseResult.Rejected(400, "目标端口超出范围")
            }
            return ProxyParseResult.Parsed(
                ProxyRequest(
                    method = method.uppercase(),
                    host = authority.host,
                    port = port,
                    connect = true,
                    clientHead = head,
                    upstreamHead = ByteArray(0),
                    contentLength = 0,
                    chunked = false,
                ),
            )
        }

        val (host, port, path) = when {
            target.startsWith("/") || target == "*" -> {
                val hostValue = headers.lastOrNull { it.first.equals("Host", ignoreCase = true) }
                    ?.second
                    ?: return ProxyParseResult.Rejected(400, "缺少 Host 请求头")
                val authority = parseAuthority(hostValue)
                    ?: return ProxyParseResult.Rejected(400, "Host 请求头格式不正确")
                Triple(authority.host, authority.port ?: 80, target)
            }

            else -> {
                val uri = try {
                    URI(target)
                } catch (_: URISyntaxException) {
                    return ProxyParseResult.Rejected(400, "请求目标格式不正确")
                }
                when {
                    uri.scheme.equals("http", ignoreCase = true) -> {
                        val value = uri.host
                            ?: return ProxyParseResult.Rejected(400, "请求目标缺少主机名")
                        if (uri.rawUserInfo != null) {
                            return ProxyParseResult.Rejected(400, "不支持带用户信息的代理请求")
                        }
                        val host = stripBrackets(value)
                        val port = if (uri.port > 0) uri.port else 80
                        val path = buildString {
                            append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
                            uri.rawQuery?.let { append('?').append(it) }
                        }
                        Triple(host, port, path)
                    }

                    uri.scheme.equals("https", ignoreCase = true) ->
                        return ProxyParseResult.Rejected(400, "HTTPS 请求需要通过 CONNECT 建立隧道")

                    else -> return ProxyParseResult.Rejected(400, "不支持的请求目标")
                }
            }
        }

        if (host.isBlank() || host.any { it == '\r' || it == '\n' || it == ' ' }) {
            return ProxyParseResult.Rejected(400, "目标主机名不合法")
        }
        if (port !in 1..65535) {
            return ProxyParseResult.Rejected(400, "目标端口超出范围")
        }

        val contentLength = readContentLength(headers)
            ?: return ProxyParseResult.Rejected(400, "Content-Length 不合法")
        val transferEncoding = headers.lastOrNull {
            it.first.equals("Transfer-Encoding", ignoreCase = true)
        }?.second
        val chunked = transferEncoding
            ?.split(',')
            ?.lastOrNull()
            ?.trim()
            ?.equals("chunked", ignoreCase = true) == true
        if (transferEncoding != null && !chunked) {
            return ProxyParseResult.Rejected(501, "不支持的 Transfer-Encoding")
        }

        val upstreamHead = buildUpstreamHead(
            method = method,
            version = version,
            headings = headers,
            host = host,
            port = port,
            path = path,
            chunked = chunked,
        ).toByteArray(Charsets.ISO_8859_1)

        return ProxyParseResult.Parsed(
            ProxyRequest(
                method = method,
                host = host,
                port = port,
                connect = false,
                clientHead = head,
                upstreamHead = upstreamHead,
                contentLength = contentLength,
                chunked = chunked,
            ),
        )
    }

    fun reason(status: Int): String = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        431 -> "Request Header Fields Too Large"
        500 -> "Internal Server Error"
        501 -> "Not Implemented"
        502 -> "Bad Gateway"
        503 -> "Service Unavailable"
        505 -> "HTTP Version Not Supported"
        else -> "Error"
    }

    private fun buildUpstreamHead(
        method: String,
        version: String,
        headings: List<Pair<String, String>>,
        host: String,
        port: Int,
        path: String,
        chunked: Boolean,
    ): String {
        // Connection 头里点名的字段同样属于逐跳字段，需要一起剔除。
        val connectionTokens = headings
            .filter { it.first.equals("Connection", ignoreCase = true) }
            .flatMap { it.second.split(',') }
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        val output = StringBuilder()
        output.append(method).append(' ').append(path).append(' ').append(version).append("\r\n")
        var hasHost = false
        for ((name, value) in headings) {
            val lower = name.lowercase()
            if (lower in HOP_BY_HOP || lower in connectionTokens) continue
            // chunked 与 Content-Length 同时存在时以前者为准，避免目标服务器误判。
            if (chunked && lower == "content-length") continue
            if (lower == "host") hasHost = true
            output.append(name).append(": ").append(value).append("\r\n")
        }
        if (!hasHost) {
            output.append("Host: ").append(formatAuthority(host, port)).append("\r\n")
        }
        output.append("Connection: close\r\n\r\n")
        return output.toString()
    }

    private fun readContentLength(headers: List<Pair<String, String>>): Long? {
        val values = headers
            .filter { it.first.equals("Content-Length", ignoreCase = true) }
            .map { it.second }
            .distinct()
        if (values.isEmpty()) return 0
        if (values.size > 1) return null
        val value = values[0].toLongOrNull() ?: return null
        return value.takeIf { it >= 0 }
    }

    private fun formatAuthority(host: String, port: Int): String {
        val formattedHost = if (host.contains(':')) "[$host]" else host
        return if (port == 80) formattedHost else "$formattedHost:$port"
    }

    private fun stripBrackets(host: String): String =
        if (host.startsWith("[") && host.endsWith("]")) host.substring(1, host.length - 1) else host

    private fun parseAuthority(raw: String): Authority? {
        val value = raw.trim()
        if (value.isEmpty() || value.any { it == ' ' || it == '\r' || it == '\n' || it == '/' }) {
            return null
        }
        if (value.startsWith("[")) {
            val end = value.indexOf(']')
            if (end <= 1) return null
            val host = value.substring(1, end)
            val rest = value.substring(end + 1)
            val port = when {
                rest.isEmpty() -> null
                rest.startsWith(":") -> rest.substring(1).toIntOrNull() ?: return null
                else -> return null
            }
            return Authority(host, port)
        }
        val colon = value.lastIndexOf(':')
        if (colon < 0) return Authority(value, null)
        val host = value.substring(0, colon)
        if (host.isEmpty() || host.contains(':')) return null
        val port = value.substring(colon + 1).toIntOrNull() ?: return null
        return Authority(host, port)
    }

    private data class Authority(val host: String, val port: Int?)
}