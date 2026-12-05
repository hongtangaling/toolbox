package com.al.jmsearcher.tools.network.fileshare

import com.al.jmsearcher.tools.network.globalIpv6Addresses
import com.al.jmsearcher.tools.network.isAllowedShareClient
import com.al.jmsearcher.tools.network.lanIpv4Addresses
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 局域网文件分享用的只读 HTTP 服务器。
 *
 * - 页面地址带随机令牌，不知道链接的设备无法列出文件；
 * - 只接受私有网段与回环客户端，避免手机变成对公网开放的文件服务器；
 * - 文件通过 [ShareFile.open] 流式读取，不复制、不缓存到应用目录；
 * - 已知大小时支持单段 Range，便于浏览器断点续传；未知大小时按连接关闭结束。
 *
 * 不是通用 Web 服务器：只提供文件列表和下载，不处理上传、目录遍历或 TLS。
 */
internal class LanFileShareServer(
    private val files: List<ShareFile>,
    val token: String = newShareToken(),
    bindAddress: String = DEFAULT_BIND_ADDRESS,
    port: Int = DEFAULT_PORT,
    private val allowGlobalIpv6: Boolean = false,
    private val log: (String) -> Unit = {},
    private val onDownload: () -> Unit = {},
) : Closeable {

    private val server = ServerSocket(port, 50, InetAddress.getByName(bindAddress))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sockets = ConcurrentHashMap.newKeySet<Closeable>()
    private val activeConnections = AtomicInteger()
    private var acceptJob: Job? = null

    val localPort: Int get() = server.localPort

    /** 分享页路径，例如 `/t/ab12cd34/`。 */
    val sharePath: String get() = "/t/$token/"

    fun start() {
        if (acceptJob != null) return
        acceptJob = scope.launch { acceptLoop() }
    }

    override fun close() {
        runCatching { server.close() }
        acceptJob?.cancel()
        acceptJob = null
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
        scope.cancel()
    }

    private suspend fun acceptLoop() {
        while (scope.isActive) {
            val client = try {
                server.accept()
            } catch (_: SocketException) {
                break
            } catch (error: IOException) {
                log("接受连接失败：${error.message}")
                continue
            }

            val remote = client.inetAddress
            if (!isAllowedShareClient(remote, allowGlobalIpv6)) {
                runCatching { client.close() }
                continue
            }
            if (activeConnections.incrementAndGet() > MAX_CONNECTIONS) {
                activeConnections.decrementAndGet()
                runCatching { writeText(client, 503, "Service Unavailable", "连接数过多，请稍后重试") }
                runCatching { client.close() }
                continue
            }

            sockets += client
            scope.launch {
                try {
                    handle(client)
                } finally {
                    sockets -= client
                    runCatching { client.close() }
                    activeConnections.decrementAndGet()
                }
            }
        }
    }

    private fun handle(client: Socket) {
        val remote = client.inetAddress.hostAddress ?: "unknown"
        try {
            client.soTimeout = HEADER_TIMEOUT_MS
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            val head = readHead(input) ?: return
            val request = parseRequest(head) ?: run {
                writeText(output, 400, "Bad Request", "请求格式不正确")
                return
            }
            if (request.method != "GET" && request.method != "HEAD") {
                writeText(
                    output,
                    405,
                    "Method Not Allowed",
                    "只支持 GET / HEAD",
                    listOf("Allow" to "GET, HEAD"),
                )
                return
            }
            route(request, output)
        } catch (error: IOException) {
            log("处理 $remote 的请求失败：${error.message}")
        }
    }

    private fun route(request: Request, output: OutputStream) {
        val headOnly = request.method == "HEAD"
        val target = request.target
        if (target == sharePath.dropLast(1) || target == sharePath) {
            serveListing(output, headOnly)
            return
        }
        if (!target.startsWith(sharePath)) {
            writeText(output, 404, "Not Found", "页面不存在，请确认链接是否完整")
            return
        }
        val rest = target.removePrefix(sharePath)
        if (!rest.startsWith("f/")) {
            writeText(output, 404, "Not Found", "页面不存在，请确认链接是否完整")
            return
        }
        val id = rest.removePrefix("f/").toIntOrNull()
        val file = id?.let { fileId -> files.firstOrNull { it.id == fileId } }
        if (file == null) {
            writeText(output, 404, "Not Found", "文件不存在或分享列表已更新")
            return
        }
        serveFile(file, request, output, headOnly)
    }

    private fun serveListing(output: OutputStream, headOnly: Boolean) {
        val body = buildListingPage().toByteArray(Charsets.UTF_8)
        writeHead(
            output,
            200,
            "OK",
            listOf(
                "Content-Type" to "text/html; charset=utf-8",
                "Content-Length" to body.size.toString(),
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
            ),
        )
        if (!headOnly) output.write(body)
        output.flush()
    }

    private fun serveFile(
        file: ShareFile,
        request: Request,
        output: OutputStream,
        headOnly: Boolean,
    ) {
        val size = file.size
        var start = 0L
        var end = if (size >= 0) size - 1 else -1L
        var partial = false

        if (size > 0 && request.rangeHeader != null) {
            val range = parseRange(request.rangeHeader, size)
            if (range == null) {
                writeHead(
                    output,
                    416,
                    "Range Not Satisfiable",
                    listOf(
                        "Content-Range" to "bytes */$size",
                        "Content-Length" to "0",
                        "X-Content-Type-Options" to "nosniff",
                    ),
                )
                output.flush()
                return
            }
            start = range.first
            end = range.last
            partial = true
        }

        val contentLength = if (size >= 0) end - start + 1 else -1L
        val stream = file.open()
        if (stream == null) {
            writeText(output, 404, "Not Found", "文件无法读取，请重新选择")
            return
        }

        stream.use { source ->
            val headers = mutableListOf(
                "Content-Type" to file.mimeType.ifBlank { "application/octet-stream" },
                "Content-Disposition" to contentDisposition(file.name),
                "Accept-Ranges" to "bytes",
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
            )
            if (contentLength >= 0) {
                headers += "Content-Length" to contentLength.toString()
            }
            if (partial) {
                headers += "Content-Range" to "bytes $start-$end/$size"
            }
            writeHead(
                output,
                if (partial) 206 else 200,
                if (partial) "Partial Content" else "OK",
                headers,
            )
            if (headOnly) {
                output.flush()
                return
            }

            if (size >= 0) {
                skipFully(source, start)
                val copied = copyLimited(source, output, contentLength)
                if (copied != contentLength) {
                    log("${file.name} 传输中断：$copied/$contentLength 字节")
                }
            } else {
                copyUntilEof(source, output)
            }
            output.flush()
            onDownload()
        }
    }

    private fun buildListingPage(): String {
        val knownTotal = files.sumOf { if (it.size > 0) it.size else 0L }
        val rows = files.joinToString("\n") { file ->
            "<li><a href=\"${sharePath}f/${file.id}\" download>${escapeHtml(file.name)}</a>" +
                "<span>${escapeHtml(formatSize(file.size))} · ${escapeHtml(file.mimeType)}</span></li>"
        }
        return """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>局域网文件分享</title>
<style>
:root{color-scheme:light dark}
body{margin:0;padding:24px;font-family:system-ui,-apple-system,"Segoe UI",sans-serif;background:#f6f7f9;color:#1b1f24}
h1{font-size:20px;margin:0 0 6px}
p{color:#5f6368;margin:0 0 20px;font-size:14px}
ul{list-style:none;padding:0;margin:0;display:grid;gap:10px}
li{background:#fff;border:1px solid #e1e4e8;border-radius:12px;padding:14px 16px}
a{display:block;color:#1a73e8;text-decoration:none;font-size:16px;font-weight:600;word-break:break-all}
span{display:block;margin-top:4px;color:#5f6368;font-size:12px}
.hint{margin-top:20px;font-size:12px;color:#5f6368;line-height:1.6}
@media (prefers-color-scheme:dark){
body{background:#121417;color:#e8eaed}
p,.hint,span{color:#9aa0a6}
li{background:#1c1f23;border-color:#2c3138}
a{color:#8ab4f8}
}
</style></head>
<body><h1>局域网文件分享</h1>
<p>共 ${files.size} 个文件 · ${escapeHtml(formatSize(knownTotal))} · 点击文件名下载</p>
<ul>
$rows
</ul>
<p class="hint">接收设备必须与手机处于同一局域网。链接包含随机路径，停止分享后立即失效；请勿在公共网络分享。</p>
</body></html>"""
    }

    private fun contentDisposition(name: String): String {
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        val ascii = name.map { ch ->
            if (ch.code in 32..126 && ch != '"' && ch != '\\') ch else '_'
        }.joinToString("").ifBlank { "file" }
        return "attachment; filename=\"$ascii\"; filename*=UTF-8''$encoded"
    }

    private fun parseRange(header: String, size: Long): LongRange? {
        if (size <= 0) return null
        val value = header.trim()
        if (!value.startsWith("bytes=", ignoreCase = true)) return null
        val spec = value.substring(6).trim()
        if (spec.isEmpty() || spec.contains(',')) return null
        val dash = spec.indexOf('-')
        if (dash < 0) return null
        val startText = spec.substring(0, dash).trim()
        val endText = spec.substring(dash + 1).trim()
        return if (startText.isEmpty()) {
            val suffix = endText.toLongOrNull() ?: return null
            if (suffix <= 0) return null
            val from = (size - suffix).coerceAtLeast(0)
            from..(size - 1)
        } else {
            val from = startText.toLongOrNull() ?: return null
            if (from < 0 || from >= size) return null
            val to = if (endText.isEmpty()) {
                size - 1
            } else {
                endText.toLongOrNull() ?: return null
            }
            if (to < from) return null
            from..to.coerceAtMost(size - 1)
        }
    }

    private fun parseRequest(head: ByteArray): Request? {
        val text = String(head, Charsets.ISO_8859_1)
        val lines = text.split("\r\n")
        val parts = lines.firstOrNull()?.split(' ')?.filter { it.isNotEmpty() } ?: return null
        if (parts.size != 3) return null
        val method = parts[0].uppercase(Locale.ROOT)
        val version = parts[2]
        if (version != "HTTP/1.1" && version != "HTTP/1.0") return null
        val target = parts[1].substringBefore('?')
        if (!target.startsWith("/")) return null
        var rangeHeader: String? = null
        for (line in lines.drop(1)) {
            val index = line.indexOf(':')
            if (index <= 0) continue
            val name = line.substring(0, index).trim().lowercase(Locale.ROOT)
            if (name == "range") {
                rangeHeader = line.substring(index + 1).trim()
            }
        }
        return Request(method = method, target = target, rangeHeader = rangeHeader)
    }

    private fun readHead(input: InputStream): ByteArray? {
        val output = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val value = input.read()
            if (value < 0) return null
            output.write(value)
            state = when {
                state == 0 && value == CR -> 1
                state == 1 && value == LF -> 2
                state == 2 && value == CR -> 3
                state == 3 && value == LF -> 4
                value == CR -> 1
                else -> 0
            }
            if (state == 4) return output.toByteArray()
            if (output.size() > MAX_HEAD_BYTES) return null
        }
    }

    private fun writeText(
        client: Socket,
        code: Int,
        phrase: String,
        message: String,
        extra: List<Pair<String, String>> = emptyList(),
    ) {
        runCatching {
            client.soTimeout = HEADER_TIMEOUT_MS
            writeText(
                BufferedOutputStream(client.getOutputStream()),
                code,
                phrase,
                message,
                extra,
            )
        }
    }

    private fun writeText(
        output: OutputStream,
        code: Int,
        phrase: String,
        message: String,
        extra: List<Pair<String, String>> = emptyList(),
    ) {
        val body = message.toByteArray(Charsets.UTF_8)
        val headers = mutableListOf(
            "Content-Type" to "text/plain; charset=utf-8",
            "Content-Length" to body.size.toString(),
            "X-Content-Type-Options" to "nosniff",
        )
        headers += extra
        writeHead(output, code, phrase, headers)
        output.write(body)
        output.flush()
    }

    private fun writeHead(
        output: OutputStream,
        code: Int,
        phrase: String,
        headers: List<Pair<String, String>>,
    ) {
        val text = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(phrase).append("\r\n")
            headers.forEach { (name, value) ->
                append(name).append(": ").append(value).append("\r\n")
            }
            append("Connection: close\r\n\r\n")
        }
        output.write(text.toByteArray(Charsets.ISO_8859_1))
    }

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val buffer = ByteArray(SKIP_BUFFER_SIZE)
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
                continue
            }
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) return
            remaining -= read
        }
    }

    private fun copyLimited(input: InputStream, output: OutputStream, length: Long): Long {
        var remaining = length
        val buffer = ByteArray(BUFFER_SIZE)
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) break
            output.write(buffer, 0, read)
            remaining -= read
        }
        return length - remaining
    }

    private fun copyUntilEof(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
        }
    }

    private fun escapeHtml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun formatSize(size: Long): String {
        if (size < 0) return "大小未知"
        if (size < 1024) return "$size B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = size.toDouble() / 1024
        var index = 0
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[index])
    }

    private data class Request(
        val method: String,
        val target: String,
        val rangeHeader: String?,
    )

    companion object {
        const val DEFAULT_PORT = 8088
        const val DEFAULT_BIND_ADDRESS = "0.0.0.0"
        const val DEFAULT_IPV6_BIND_ADDRESS = "::"

        private const val MAX_CONNECTIONS = 32
        private const val BUFFER_SIZE = 64 * 1024
        private const val SKIP_BUFFER_SIZE = 8 * 1024
        private const val MAX_HEAD_BYTES = 16 * 1024
        private const val HEADER_TIMEOUT_MS = 10_000
        private const val CR = 13
        private const val LF = 10

        /** 按分享模式生成访问链接；IPv6 地址需要用方括号包裹。 */
        fun urls(port: Int, token: String, mode: ShareMode): List<String> {
            val hosts = when (mode) {
                ShareMode.LAN -> lanIpv4Addresses()
                ShareMode.IPV6 -> globalIpv6Addresses()
            }
            return hosts.map { buildShareUrl(it, port, token) }
        }

        /** 公网 IPv6 模式监听所有 IPv6 地址，同时保留 IPv4 回环/局域网的兼容性。 */
        fun bindAddress(mode: ShareMode): String = when (mode) {
            ShareMode.LAN -> DEFAULT_BIND_ADDRESS
            ShareMode.IPV6 -> DEFAULT_IPV6_BIND_ADDRESS
        }
    }
}

/** 生成下载页链接，自动为 IPv6 地址补上方括号。 */
internal fun buildShareUrl(host: String, port: Int, token: String): String {
    val cleanHost = host.removePrefix("[").removeSuffix("]")
    return if (cleanHost.contains(':')) {
        "http://[$cleanHost]:$port/t/$token/"
    } else {
        "http://$cleanHost:$port/t/$token/"
    }
}

private const val TOKEN_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"
private const val TOKEN_LENGTH = 8

/** 生成分享链接中的随机路径令牌，避免同网段的设备随意遍历。 */
internal fun newShareToken(): String {
    val random = SecureRandom()
    return buildString(TOKEN_LENGTH) {
        repeat(TOKEN_LENGTH) {
            append(TOKEN_ALPHABET[random.nextInt(TOKEN_ALPHABET.length)])
        }
    }
}