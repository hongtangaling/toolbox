package com.al.jmsearcher.tools.network.capture

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * 抓包服务与界面之间的内存数据仓库。
 *
 * 抓包线程只更新 [FlowBuilder]，每 300ms 统一发布一次快照，
 * 避免每个数据块都触发 Compose 重组。
 */
object CaptureRepository {

    private const val MAX_FLOWS = 300

    private val _state = MutableStateFlow<CaptureState>(CaptureState.Idle)
    val state: StateFlow<CaptureState> = _state.asStateFlow()

    private val _flows = MutableStateFlow<List<CaptureFlow>>(emptyList())
    val flows: StateFlow<List<CaptureFlow>> = _flows.asStateFlow()

    private val builders = LinkedHashMap<String, FlowBuilder>()
    private val counter = AtomicLong()
    private var publisherJob: Job? = null
    private val lock = Any()

    fun beginStarting() {
        _state.value = CaptureState.Starting
    }

    fun markRunning(scope: CoroutineScope) {
        _state.value = CaptureState.Running
        publisherJob?.cancel()
        publisherJob = scope.launch {
            while (isActive) {
                publishNow()
                delay(300)
            }
        }
    }

    fun markStopping() {
        _state.value = CaptureState.Stopping
    }

    fun markIdle() {
        publisherJob?.cancel()
        publisherJob = null
        _state.value = CaptureState.Idle
        publishNow()
    }

    fun fail(message: String) {
        publisherJob?.cancel()
        publisherJob = null
        _state.value = CaptureState.Error(message)
        publishNow()
    }

    fun clear() {
        synchronized(lock) {
            builders.clear()
        }
        _flows.value = emptyList()
    }

    internal fun newTcpFlow(host: String, port: Int): FlowBuilder = synchronized(lock) {
        val id = "tcp-${counter.incrementAndGet()}"
        val flow = FlowBuilder(
            id = id,
            transport = CaptureTransport.TCP,
            host = host,
            port = port,
            remoteAddress = host,
        )
        builders[id] = flow
        evictIfNeeded()
        flow
    }

    internal fun udpFlow(host: String, port: Int, remoteAddress: String): FlowBuilder = synchronized(lock) {
        val key = "udp-${remoteAddress.lowercase()}:$port"
        builders[key]?.let { return@synchronized it }
        val flow = FlowBuilder(
            id = key,
            transport = CaptureTransport.UDP,
            host = host,
            port = port,
            remoteAddress = remoteAddress,
        )
        builders[key] = flow
        evictIfNeeded()
        flow
    }

    fun publishNow() {
        val snapshot = synchronized(lock) {
            builders.values
                .map { it.snapshot() }
                .sortedByDescending { it.lastSeenAt }
        }
        _flows.value = snapshot
    }

    private fun evictIfNeeded() {
        while (builders.size > MAX_FLOWS) {
            val oldest = builders.values.minByOrNull { it.lastSeenTime() } ?: break
            builders.remove(oldest.id)
        }
    }
}

/** 可变的连接统计，抓包线程读写，界面只读快照。 */
internal class FlowBuilder(
    val id: String,
    val transport: CaptureTransport,
    val host: String,
    val port: Int,
    @Volatile var remoteAddress: String,
) {
    private val sentSniff = ByteArrayOutputStream()
    private val receivedSniff = ByteArrayOutputStream()
    private var protocol = transport.label
    private var serverName: String = ""
    private var startedAt = System.currentTimeMillis()
    private var lastSeenAt = startedAt
    private var bytesSent = 0L
    private var bytesReceived = 0L
    private var sentPreview = ""
    private var receivedPreview = ""
    private var sentDecoded: String? = null
    private var receivedDecoded: String? = null
    private var inspectAttempts = 0
    private var intercepted = false

    // UDP DNS 会聚合同一服务器的多次查询，用事务 ID 配对，
    // 保证详情里的查询与响应属于同一次请求。
    private var pendingDnsQueryId = -1
    private var pendingDnsQueryText: String? = null

    fun onClientData(data: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        synchronized(this) {
            val now = System.currentTimeMillis()
            if (bytesSent == 0L) startedAt = now
            lastSeenAt = now
            bytesSent += length
            appendSniff(sentSniff, data, offset, length)
            if (sentPreview.isEmpty()) sentPreview = preview(data, offset, length)
            inspectTcpIfNeeded()
            decodeSentIfNeeded()
        }
    }

    fun onServerData(data: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        synchronized(this) {
            lastSeenAt = System.currentTimeMillis()
            bytesReceived += length
            if (receivedSniff.size() < SNIFF_LIMIT) {
                appendSniff(receivedSniff, data, offset, length)
            }
            if (receivedPreview.isEmpty()) receivedPreview = preview(data, offset, length)
            decodeReceivedIfNeeded()
        }
    }

    fun onUdpDatagram(data: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        synchronized(this) {
            val now = System.currentTimeMillis()
            if (bytesSent == 0L) startedAt = now
            lastSeenAt = now
            bytesSent += length
            if (sentPreview.isEmpty()) sentPreview = preview(data, offset, length)
            val payload = data.copyOfRange(offset, offset + length)
            val inspection = TrafficInspector.inspectUdp(host, port, payload, length)
            if (inspection.protocol != "UDP" || protocol == "UDP") protocol = inspection.protocol
            // DNS 会聚合同一服务器的多次查询，解码内容跟随最新报文；
            // 只有在成功解码时才同步更新域名，避免列表名称与详情对不上。
            val decoded = if (protocol in UDP_DECODABLE) {
                TrafficDecoder.decodeDns(payload, 0, payload.size, tcpFramed = false)
            } else {
                null
            }
            if (decoded != null) {
                pendingDnsQueryId = dnsId(payload, 0, payload.size)
                pendingDnsQueryText = decoded
                // 等待配对的响应；在此之前至少让详情里能看到一次查询。
                if (sentDecoded == null) sentDecoded = decoded
                inspection.serverName?.let { serverName = it }
            }
        }
    }

    fun onUdpResponse(data: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        synchronized(this) {
            lastSeenAt = System.currentTimeMillis()
            bytesReceived += length
            if (receivedPreview.isEmpty()) receivedPreview = preview(data, offset, length)
            if (protocol in UDP_DECODABLE) {
                val decoded = TrafficDecoder.decodeDns(data, offset, length, tcpFramed = false)
                val id = dnsId(data, offset, length)
                val pending = pendingDnsQueryText
                if (decoded != null && pending != null && id == pendingDnsQueryId) {
                    // 查询与响应配对成功，一起更新，避免显示成 A 查询 + AAAA 响应。
                    sentDecoded = pending
                    receivedDecoded = decoded
                    pendingDnsQueryText = null
                    pendingDnsQueryId = -1
                } else if (decoded != null && receivedDecoded == null) {
                    receivedDecoded = decoded
                }
            }
        }
    }

    fun lastSeenTime(): Long = synchronized(this) { lastSeenAt }

    /** 标记该连接已通过 Root 中间人解密，后续数据按 HTTPS 文本处理。 */
    fun markIntercepted(serverName: String) {
        synchronized(this) {
            intercepted = true
            protocol = "HTTPS"
            if (this.serverName.isEmpty() || this.serverName == host) {
                this.serverName = serverName
            }
        }
    }

    fun snapshot(): CaptureFlow = synchronized(this) {
        CaptureFlow(
            id = id,
            transport = transport,
            host = host,
            port = port,
            remoteAddress = remoteAddress,
            protocol = protocol,
            serverName = serverName,
            startedAt = startedAt,
            lastSeenAt = lastSeenAt,
            bytesSent = bytesSent,
            bytesReceived = bytesReceived,
            sentPreview = sentPreview,
            receivedPreview = receivedPreview,
            sentDecoded = sentDecoded,
            receivedDecoded = receivedDecoded,
            intercepted = intercepted,
        )
    }

    private fun decodeSentIfNeeded() {
        if (sentDecoded != null) return
        if (protocol !in TCP_DECODABLE) return
        if (sentSniff.size() == 0) return
        val data = sentSniff.toByteArray()
        sentDecoded = when (protocol) {
            // TCP DNS 报文前有 2 字节长度前缀
            "DNS" -> TrafficDecoder.decodeDns(data, 0, data.size, tcpFramed = true)
            // HTTPS 是中间人解密后的明文，与 HTTP 走同一套解码。
            "HTTP", "HTTPS" -> TrafficDecoder.decodeHttp(data, 0, data.size)
            else -> null
        }
    }

    private fun decodeReceivedIfNeeded() {
        if (receivedDecoded != null) return
        if (protocol !in TCP_DECODABLE) return
        if (receivedSniff.size() == 0) return
        val data = receivedSniff.toByteArray()
        receivedDecoded = when (protocol) {
            "DNS" -> TrafficDecoder.decodeDns(data, 0, data.size, tcpFramed = true)
            "HTTP", "HTTPS" -> TrafficDecoder.decodeHttp(data, 0, data.size)
            else -> null
        }
    }

    private fun inspectTcpIfNeeded() {
        // 解密后的明文已由 markIntercepted 标成 HTTPS，不能再按 TLS 识别覆盖。
        if (intercepted) return
        // TLS 的首个数据块可能不足一个完整 ClientHello，需要等后续块继续解析。
        // 若前几块仍无法识别，就不再对每个数据块重复解析，避免长连接空耗 CPU。
        if (serverName.isNotEmpty()) return
        if (inspectAttempts >= MAX_INSPECT_ATTEMPTS) return
        if (sentSniff.size() == 0) return
        inspectAttempts++
        val data = sentSniff.toByteArray()
        val inspection = TrafficInspector.inspectTcp(host, port, data, data.size)
        if (inspection.protocol != "TCP" || protocol == "TCP") protocol = inspection.protocol
        inspection.serverName?.let { serverName = it }
    }

    private fun appendSniff(target: ByteArrayOutputStream, data: ByteArray, offset: Int, length: Int) {
        if (target.size() >= SNIFF_LIMIT) return
        val writable = min(length, SNIFF_LIMIT - target.size())
        target.write(data, offset, writable)
    }

    private fun dnsId(data: ByteArray, offset: Int, length: Int): Int =
        if (length >= 2) {
            ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
        } else {
            -1
        }

    private fun preview(data: ByteArray, offset: Int, length: Int): String {
        val size = min(length, PREVIEW_LIMIT)
        return buildString(size * 3) {
            for (index in 0 until size) {
                if (index > 0 && index % 16 == 0) append('\n')
                val value = data[offset + index].toInt() and 0xFF
                append(HEX[value ushr 4])
                append(HEX[value and 0x0F])
                append(' ')
            }
        }.trimEnd()
    }

    companion object {
        private const val SNIFF_LIMIT = 8192
        private const val PREVIEW_LIMIT = 256
        private const val MAX_INSPECT_ATTEMPTS = 8
        private const val HEX = "0123456789abcdef"

        private val TCP_DECODABLE = setOf("DNS", "HTTP", "HTTPS")
        private val UDP_DECODABLE = setOf("DNS", "mDNS")
    }
}