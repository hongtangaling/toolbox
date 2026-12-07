package com.al.jmsearcher.tools.network.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * DNS 查询客户端：优先使用系统 DNS 服务器走 UDP，也可以显式选用 DoH。
 *
 * 两者都只发送标准 DNS 报文，不修改域名、不缓存结果。
 */
internal class DnsClient(
    private val dohClient: OkHttpClient = defaultDohClient(),
) {

    suspend fun queryUdp(
        server: InetAddress,
        domain: String,
        type: DnsRecordType,
    ): ParsedDnsResponse = withContext(Dispatchers.IO) {
        val id = Random.nextInt(0, 0x10000)
        val query = buildDnsQuery(id, domain, type)
        val socket = DatagramSocket()
        try {
            socket.soTimeout = UDP_TIMEOUT_MILLIS
            socket.connect(server, 53)
            socket.send(DatagramPacket(query, query.size))
            val buffer = ByteArray(4096)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            val response = parseDnsResponse(buffer.copyOf(packet.length))
            if (response.id != id) throw DiagnosticException("DNS 响应 ID 不匹配")
            if (response.truncated) {
                throw DiagnosticException("DNS 响应被截断，请改用 DoH 查询")
            }
            response
        } catch (error: SocketTimeoutException) {
            throw DiagnosticException("DNS 查询超时（${server.hostAddress}）")
        } finally {
            socket.close()
        }
    }

    suspend fun queryDoh(
        provider: DohProvider,
        domain: String,
        type: DnsRecordType,
    ): ParsedDnsResponse = withContext(Dispatchers.IO) {
        val id = Random.nextInt(0, 0x10000)
        val query = buildDnsQuery(id, domain, type)
        val request = Request.Builder()
            .url(provider.endpoint)
            .post(query.toRequestBody(DNS_MEDIA_TYPE))
            .header("Accept", DNS_MEDIA_TYPE.toString())
            .header("User-Agent", USER_AGENT)
            .build()
        dohClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw DiagnosticException("DoH 返回 HTTP ${response.code}")
            }
            val body = response.body ?: throw DiagnosticException("DoH 响应为空")
            val parsed = parseDnsResponse(body.readLimited(MAX_DOH_BYTES))
            if (parsed.id != id) throw DiagnosticException("DNS 响应 ID 不匹配")
            parsed
        }
    }

    private fun ResponseBody.readLimited(maxBytes: Long): ByteArray {
        val declared = contentLength()
        if (declared > maxBytes) throw DiagnosticException("DoH 响应过大")
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) throw DiagnosticException("DoH 响应过大")
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    private companion object {
        const val UDP_TIMEOUT_MILLIS = 5_000
        const val MAX_DOH_BYTES = 64L * 1024
        const val USER_AGENT = "ToolBox/1.0 (Android; network diagnostics)"
        val DNS_MEDIA_TYPE = "application/dns-message".toMediaType()

        fun defaultDohClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

/** 读取当前网络配置里的 DNS 服务器；拿不到时返回空列表。 */
internal fun systemDnsServers(context: Context): List<InetAddress> {
    return runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java)
            ?: return emptyList()
        val network = manager.activeNetwork ?: return emptyList()
        manager.getLinkProperties(network)
            ?.dnsServers
            .orEmpty()
            .filter { it.hostAddress != null }
    }.getOrDefault(emptyList())
}