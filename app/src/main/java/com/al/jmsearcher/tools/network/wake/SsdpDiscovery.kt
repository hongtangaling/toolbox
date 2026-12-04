package com.al.jmsearcher.tools.network.wake

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * SSDP 发现：向 239.255.255.250:1900 发 M-SEARCH，
 * 再并发拉取各设备 LOCATION 指向的描述文件，取出 friendlyName / modelName。
 *
 * 描述文件只允许访问私有网段，避免被局域网设备引导去请求公网地址。
 */
internal class SsdpDiscovery {

    private val client = OkHttpClient.Builder()
        .connectTimeout(1000, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .callTimeout(2000, TimeUnit.MILLISECONDS)
        .build()

    suspend fun discover(timeoutMillis: Long = 2500L): List<LanDevice> = withContext(Dispatchers.IO) {
        val responses = collect(timeoutMillis)
        val unique = dedupe(responses)
        coroutineScope {
            unique.map { response -> async { toDevice(response) } }
                .awaitAll()
                .filterNotNull()
        }
    }

    private fun collect(timeoutMillis: Long): List<SsdpResponse> {
        val responses = ArrayList<SsdpResponse>()
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 250
                val group = InetAddress.getByName(SSDP_GROUP)
                val query = M_SEARCH.toByteArray(Charsets.ISO_8859_1)
                repeat(2) { index ->
                    socket.send(DatagramPacket(query, query.size, group, SSDP_PORT))
                    if (index == 0) Thread.sleep(400)
                }

                val deadline = System.currentTimeMillis() + timeoutMillis
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    } catch (_: Exception) {
                        break
                    }
                    val text = String(
                        packet.data,
                        packet.offset,
                        packet.length,
                        Charsets.ISO_8859_1,
                    )
                    parseSsdpResponse(text, packet.address?.hostAddress)
                        ?.let(responses::add)
                }
            }
        }
        return responses
    }

    private fun dedupe(responses: List<SsdpResponse>): List<SsdpResponse> {
        val unique = LinkedHashMap<String, SsdpResponse>()
        responses.forEach { response ->
            val key = response.usn?.substringBefore("::")?.takeIf { it.isNotBlank() }
                ?: response.location
                ?: response.address
            val existing = unique[key]
            // 同一设备可能先用没有 LOCATION 的响应占位，后续响应更完整时替换。
            if (existing == null || (existing.location == null && response.location != null)) {
                unique[key] = response
            }
        }
        return unique.values.toList()
    }

    private fun toDevice(response: SsdpResponse): LanDevice? {
        val location = response.location
        val locationHost = location?.let(::locationHost)
        val address = locationHost ?: response.address
        if (address.isBlank()) return null

        val description = if (location != null && locationHost != null && isPrivateIpv4(locationHost)) {
            fetchDescription(location)
        } else {
            null
        }
        val friendly = description?.friendlyName
        val model = description?.modelName
        val fallback = response.server?.substringBefore('/')
            ?: response.st
            ?: address
        val name = friendly ?: model ?: fallback

        val detail = buildList {
            if (!model.isNullOrBlank() && model != friendly) add(model)
            response.server?.takeIf { it.isNotBlank() }?.let { add(it.substringBefore('/').take(40)) }
        }.distinct().joinToString(" · ")

        return LanDevice(
            address = address,
            name = name.trim().ifBlank { address },
            source = "SSDP",
            detail = detail,
        )
    }

    private fun fetchDescription(location: String): Description? = runCatching {
        val request = Request.Builder()
            .url(location)
            .header("User-Agent", "jmsearcher-lan-wake")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val xml = response.peekBody(MAX_DESCRIPTION_BYTES).string()
            Description(
                friendlyName = xmlTag(xml, "friendlyName")?.let(::decodeXmlEntities),
                modelName = xmlTag(xml, "modelName")?.let(::decodeXmlEntities),
            )
        }
    }.getOrNull()

    private data class Description(val friendlyName: String?, val modelName: String?)

    private companion object {
        const val SSDP_GROUP = "239.255.255.250"
        const val SSDP_PORT = 1900
        const val MAX_DESCRIPTION_BYTES = 64L * 1024

        val M_SEARCH = "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: 239.255.255.250:1900\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\n" +
            "ST: ssdp:all\r\n" +
            "\r\n"
    }
}

internal data class SsdpResponse(
    val address: String,
    val location: String?,
    val usn: String?,
    val st: String?,
    val server: String?,
)

/** 解析 SSDP 应答；首行不是 200 或没有可识别头部时返回 null。 */
internal fun parseSsdpResponse(text: String, address: String?): SsdpResponse? {
    val lines = text.replace("\r\n", "\n").split('\n')
    val status = lines.firstOrNull()?.trim().orEmpty()
    if (!status.startsWith("HTTP/1.1 200") && !status.startsWith("HTTP/1.0 200")) return null

    val headers = LinkedHashMap<String, String>()
    lines.drop(1).forEach { line ->
        val separator = line.indexOf(':')
        if (separator > 0) {
            headers[line.substring(0, separator).trim().lowercase()] =
                line.substring(separator + 1).trim()
        }
    }
    return SsdpResponse(
        address = address.orEmpty(),
        location = headers["location"]?.takeIf { it.isNotBlank() },
        usn = headers["usn"],
        st = headers["st"],
        server = headers["server"],
    )
}

internal fun locationHost(location: String): String? = runCatching {
    val uri = java.net.URI(location)
    if (!uri.scheme.equals("http", ignoreCase = true)) return@runCatching null
    uri.host
}.getOrNull()

internal fun xmlTag(xml: String, tag: String): String? =
    Regex(
        "<$tag[^>]*>(.*?)</$tag>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    ).find(xml)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

internal fun decodeXmlEntities(raw: String): String {
    var text = Regex("&#x([0-9a-fA-F]+);").replace(raw) { match ->
        match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
    }
    text = Regex("&#(\\d+);").replace(text) { match ->
        match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
    }
    return text
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}