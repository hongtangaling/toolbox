package com.al.jmsearcher.tools.network.diagnostics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.IDN
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Ping 输出的解析结果。 */
internal data class PingStats(
    val transmitted: Int,
    val received: Int,
    val lossPercent: Double,
    val minMillis: Double?,
    val avgMillis: Double?,
    val maxMillis: Double?,
)

/** 校验主机名或 IP，顺带把中文域名转成 punycode。 */
internal fun validateHost(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) throw DiagnosticException("请输入主机名或 IP")
    if (trimmed.length > 253) throw DiagnosticException("主机名太长")
    if (trimmed.startsWith("-")) throw DiagnosticException("主机名不能以 - 开头")
    val ascii = if (trimmed.any { it.code > 127 }) {
        try {
            IDN.toASCII(trimmed)
        } catch (error: IllegalArgumentException) {
            throw DiagnosticException("主机名格式不正确")
        }
    } else {
        trimmed
    }
    if (!ascii.all { it.isLetterOrDigit() || it in ".-:_%" }) {
        throw DiagnosticException("主机名包含不支持的字符")
    }
    return ascii
}

/** 从 ping 输出里提取丢包率和 RTT；兼容 toybox 与 iputils 的常见格式。 */
internal fun parsePingOutput(output: String): PingStats {
    val transmitted = Regex("(\\d+) packets transmitted")
        .find(output)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    val received = Regex("(\\d+) (?:packets )?received")
        .find(output)?.groupValues?.get(1)?.toIntOrNull()
        ?: Regex("(\\d+) received")
            .find(output)?.groupValues?.get(1)?.toIntOrNull()
        ?: 0

    val loss = Regex("([\\d.]+)% packet loss")
        .find(output)?.groupValues?.get(1)?.toDoubleOrNull()
        ?: if (transmitted > 0) {
            (transmitted - received).coerceAtLeast(0) * 100.0 / transmitted
        } else {
            0.0
        }

    val times = Regex("time[=<]\\s*([\\d.]+)\\s*ms")
        .findAll(output)
        .mapNotNull { it.groupValues[1].toDoubleOrNull() }
        .toList()
    val summary = Regex("=\\s*([\\d.]+)/([\\d.]+)/([\\d.]+)/").find(output)

    val min = summary?.groupValues?.get(1)?.toDoubleOrNull() ?: times.minOrNull()
    val avg = summary?.groupValues?.get(2)?.toDoubleOrNull()
        ?: times.takeIf { it.isNotEmpty() }?.average()
    val max = summary?.groupValues?.get(3)?.toDoubleOrNull() ?: times.maxOrNull()

    return PingStats(transmitted, received, loss, min, avg, max)
}

/** 把用户输入的网址补全成 http/https 地址。 */
internal fun normalizeHttpUrl(raw: String): HttpUrl {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) throw DiagnosticException("请输入网址")
    val withScheme = if (
        trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true)
    ) {
        trimmed
    } else {
        "https://$trimmed"
    }
    return withScheme.toHttpUrlOrNull() ?: throw DiagnosticException("网址格式不正确")
}

/**
 * Ping、TCP 端口与 HTTP 响应头探测。
 *
 * 只做用户主动发起的单目标检查，不做批量扫描；HTTP 只读取响应头，不保存正文。
 */
internal class ConnectivityProbes(
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {

    suspend fun ping(host: String, count: Int): PingResult = withContext(Dispatchers.IO) {
        val target = validateHost(host)
        val safeCount = count.coerceIn(1, 16)
        val executable = if (File(PING_PATH).canExecute()) PING_PATH else "ping"
        val process = try {
            ProcessBuilder(executable, "-c", safeCount.toString(), "-W", "1", target)
                .redirectErrorStream(true)
                .start()
        } catch (error: IOException) {
            throw DiagnosticException("无法启动系统 ping 命令")
        }

        val output = try {
            process.inputStream.bufferedReader().readText()
        } catch (error: IOException) {
            process.destroy()
            throw DiagnosticException("读取 ping 输出失败")
        }
        val finished = process.waitFor(30, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            throw DiagnosticException("Ping 超时，目标可能不可达")
        }

        val stats = parsePingOutput(output)
        PingResult(
            host = target,
            transmitted = stats.transmitted,
            received = stats.received,
            lossPercent = stats.lossPercent,
            minMillis = stats.minMillis,
            avgMillis = stats.avgMillis,
            maxMillis = stats.maxMillis,
            output = output.trim(),
        )
    }

    suspend fun checkTcpPort(
        host: String,
        port: Int,
        timeoutMillis: Int = DEFAULT_PORT_TIMEOUT_MILLIS,
    ): PortCheckResult = withContext(Dispatchers.IO) {
        val target = validateHost(host)
        if (port !in 1..65535) throw DiagnosticException("端口必须在 1–65535 之间")
        val start = System.nanoTime()
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(target, port), timeoutMillis)
            }
            PortCheckResult(
                host = target,
                port = port,
                status = PortStatus.OPEN,
                latencyMillis = (System.nanoTime() - start) / 1_000_000,
                detail = "TCP 连接建立成功",
            )
        } catch (error: SocketTimeoutException) {
            PortCheckResult(
                host = target,
                port = port,
                status = PortStatus.TIMEOUT,
                latencyMillis = null,
                detail = "连接超时（${timeoutMillis} ms）",
            )
        } catch (error: ConnectException) {
            PortCheckResult(
                host = target,
                port = port,
                status = PortStatus.CLOSED,
                latencyMillis = null,
                detail = error.message ?: "连接被拒绝",
            )
        } catch (error: UnknownHostException) {
            PortCheckResult(
                host = target,
                port = port,
                status = PortStatus.ERROR,
                latencyMillis = null,
                detail = "域名解析失败",
            )
        } catch (error: IOException) {
            PortCheckResult(
                host = target,
                port = port,
                status = PortStatus.ERROR,
                latencyMillis = null,
                detail = error.message ?: error.javaClass.simpleName,
            )
        }
    }

    suspend fun fetchHttpHeaders(rawUrl: String): HttpHeaderResult = withContext(Dispatchers.IO) {
        val url = normalizeHttpUrl(rawUrl)
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
            .build()
        val start = System.nanoTime()
        httpClient.newCall(request).execute().use { response ->
            val elapsed = (System.nanoTime() - start) / 1_000_000
            val headers = ArrayList<HeaderLine>(response.headers.size)
            for (index in 0 until response.headers.size) {
                headers += HeaderLine(
                    name = response.headers.name(index),
                    value = response.headers.value(index),
                )
            }
            HttpHeaderResult(
                requestedUrl = url.toString(),
                finalUrl = response.request.url.toString(),
                code = response.code,
                message = response.message,
                protocol = response.protocol.toString(),
                elapsedMillis = elapsed,
                headers = headers,
            )
        }
    }

    private companion object {
        const val PING_PATH = "/system/bin/ping"
        const val DEFAULT_PORT_TIMEOUT_MILLIS = 3_000
        const val USER_AGENT = "ToolBox/1.0 (Android; network diagnostics)"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}