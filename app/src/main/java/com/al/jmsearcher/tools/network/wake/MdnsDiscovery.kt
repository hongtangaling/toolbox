package com.al.jmsearcher.tools.network.wake

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException

/**
 * 极简 mDNS 发现：一次性查询常见服务类型，收集 PTR / SRV / A / TXT 记录后聚合成设备。
 *
 * 优先绑定 5353 并加入组播组；如果端口被系统 mDNS 守护进程占用，
 * 退回临时端口并使用 "单播响应"（QU）位请求设备直接回复。
 */
internal class MdnsDiscovery(private val timeoutMillis: Long = 3500L) {

    fun discover(): List<LanDevice> {
        val records = MdnsRecords()
        val socket = openSocket() ?: return emptyList()
        try {
            socket.soTimeout = 250
            val group = InetAddress.getByName(MDNS_GROUP)
            val query = buildMdnsQuery(SERVICE_TYPES)
            repeat(2) { index ->
                socket.send(DatagramPacket(query, query.size, group, MDNS_PORT))
                if (index == 0) Thread.sleep(500)
            }

            val deadline = System.currentTimeMillis() + timeoutMillis
            val buffer = ByteArray(MAX_PACKET)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: IOException) {
                    break
                }
                parseMdnsMessage(packet.data, packet.offset, packet.length)
                    ?.let(records::merge)
            }
        } catch (_: Exception) {
            // 扫描失败时返回已收集到的部分结果。
        } finally {
            runCatching { socket.close() }
        }
        return mergeSameAddress(assembleMdnsDevices(records))
    }

    private fun openSocket(): DatagramSocket? {
        // 系统 mDNS 服务通常占用 5353，只有双方都设置 SO_REUSEADDR 时才能共享。
        val multicast = runCatching {
            MulticastSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(MDNS_PORT))
                timeToLive = 255
                @Suppress("DEPRECATION")
                joinGroup(InetAddress.getByName(MDNS_GROUP))
            }
        }.getOrNull()
        if (multicast != null) return multicast
        return runCatching { DatagramSocket() }.getOrNull()
    }

    private companion object {
        const val MDNS_GROUP = "224.0.0.251"
        const val MDNS_PORT = 5353
        const val MAX_PACKET = 9000

        val SERVICE_TYPES = listOf(
            "_googlecast._tcp.local",
            "_airplay._tcp.local",
            "_raop._tcp.local",
            "_ipp._tcp.local",
            "_printer._tcp.local",
            "_http._tcp.local",
            "_https._tcp.local",
            "_smb._tcp.local",
            "_ssh._tcp.local",
            "_workstation._tcp.local",
            "_device-info._tcp.local",
            "_hap._tcp.local",
            "_adb-tls-connect._tcp.local",
            "_companion-link._tcp.local",
        )
    }
}

internal data class MdnsPtr(val serviceType: String, val instance: String)

internal data class MdnsSrv(val instance: String, val target: String, val port: Int)

internal data class MdnsAddress(val host: String, val address: String)

internal data class MdnsTxt(val instance: String, val values: Map<String, String>)

internal class MdnsRecords {
    val ptrs = ArrayList<MdnsPtr>()
    val srvs = ArrayList<MdnsSrv>()
    val addresses = ArrayList<MdnsAddress>()
    val txts = ArrayList<MdnsTxt>()

    fun merge(other: MdnsRecords) {
        ptrs += other.ptrs
        srvs += other.srvs
        addresses += other.addresses
        txts += other.txts
    }
}

/** 构建 mDNS 查询报文，QCLASS 带 QU 位，要求设备用单播回复到临时端口。 */
internal fun buildMdnsQuery(serviceTypes: List<String>): ByteArray {
    val out = ByteArrayOutputStream()
    writeU16(out, 0) // id，mDNS 固定为 0
    writeU16(out, 0) // flags
    writeU16(out, serviceTypes.size)
    writeU16(out, 0)
    writeU16(out, 0)
    writeU16(out, 0)
    serviceTypes.forEach { type ->
        writeDnsName(out, type)
        writeU16(out, TYPE_PTR)
        writeU16(out, 0x8001) // IN + 单播响应请求
    }
    return out.toByteArray()
}

/**
 * 解析一条 mDNS 报文。只处理 PTR / SRV / A / AAAA / TXT，
 * 其余记录（例如 NSEC）忽略，不影响设备列表。
 */
internal fun parseMdnsMessage(data: ByteArray, offset: Int, length: Int): MdnsRecords? {
    if (length < 12) return null
    val end = offset + length
    val questionCount = u16(data, offset + 4)
    val answerCount = u16(data, offset + 6)
    val authorityCount = u16(data, offset + 8)
    val additionalCount = u16(data, offset + 10)
    val records = MdnsRecords()

    var cursor = offset + 12
    repeat(questionCount) {
        val question = readDnsName(data, cursor, end) ?: return null
        cursor = question.second + 4
        if (cursor > end) return null
    }

    repeat(answerCount + authorityCount + additionalCount) {
        val name = readDnsName(data, cursor, end) ?: return records
        cursor = name.second
        if (cursor + 10 > end) return records
        val type = u16(data, cursor)
        val rdLength = u16(data, cursor + 8)
        val dataStart = cursor + 10
        if (dataStart + rdLength > end) return records

        when (type) {
            TYPE_PTR -> readDnsName(data, dataStart, end)?.let {
                records.ptrs += MdnsPtr(name.first, it.first)
            }

            TYPE_SRV -> if (rdLength >= 6) {
                val port = u16(data, dataStart + 4)
                readDnsName(data, dataStart + 6, end)?.let {
                    records.srvs += MdnsSrv(name.first, it.first, port)
                }
            }

            TYPE_A -> if (rdLength == 4) {
                records.addresses += MdnsAddress(name.first, ipv4Text(data, dataStart))
            }

            TYPE_AAAA -> if (rdLength == 16) {
                records.addresses += MdnsAddress(name.first, ipv6Text(data, dataStart))
            }

            TYPE_TXT -> records.txts += MdnsTxt(
                name.first,
                parseTxt(data, dataStart, rdLength),
            )
        }
        cursor = dataStart + rdLength
    }
    return records
}

/** 把 mDNS 记录聚合成设备；同一 IP 的多个服务会合并成一行。 */
internal fun assembleMdnsDevices(records: MdnsRecords): List<LanDevice> {
    if (records.ptrs.isEmpty() && records.srvs.isEmpty()) return emptyList()

    val srvByInstance = records.srvs.associateBy { it.instance.lowercase() }
    val txtByInstance = records.txts.associateBy { it.instance.lowercase() }
    val addressByHost = records.addresses.groupBy { it.host.lowercase() }

    val instances = LinkedHashMap<String, String>()
    records.ptrs.forEach { instances.putIfAbsent(it.instance, it.serviceType) }
    records.srvs.forEach { if (it.instance !in instances) instances[it.instance] = "" }

    val devices = ArrayList<LanDevice>()
    instances.forEach { (instance, ptrType) ->
        val srv = srvByInstance[instance.lowercase()] ?: return@forEach
        val candidates = addressByHost[srv.target.lowercase()].orEmpty()
        val address = candidates.firstOrNull { isIpv4(it.address) }
            ?: candidates.firstOrNull()
            ?: return@forEach
        val txt = txtByInstance[instance.lowercase()]?.values.orEmpty()
        val serviceType = ptrType.ifEmpty { instance.substringAfter('.', "") }
        val name = txt["fn"] ?: txt["name"] ?: instanceLabel(instance, serviceType)
        val label = serviceLabel(serviceType)
        val detail = if (srv.port > 0) "$label · 端口 ${srv.port}" else label
        devices += LanDevice(
            address = address.address,
            name = name.ifBlank { address.address },
            source = "mDNS",
            detail = detail,
        )
    }
    return devices
}

private fun instanceLabel(instance: String, serviceType: String): String {
    if (serviceType.isNotEmpty() &&
        instance.lowercase().endsWith("." + serviceType.lowercase())
    ) {
        return instance.dropLast(serviceType.length + 1)
    }
    return instance.substringBefore('.')
}

private fun serviceLabel(serviceType: String): String {
    val normalized = serviceType.lowercase().trimEnd('.')
    SERVICE_LABELS[normalized]?.let { return it }
    return normalized.removeSuffix(".local").trim('_').replace('.', ' ').ifBlank { "服务" }
}

/** 按 IP 合并 mDNS 设备，例如同一台电视的 AirPlay 与 Google Cast 两个服务。 */
internal fun mergeSameAddress(devices: List<LanDevice>): List<LanDevice> {
    val merged = LinkedHashMap<String, LanDevice>()
    devices.forEach { device ->
        val existing = merged[device.address]
        merged[device.address] = if (existing == null) {
            device
        } else {
            existing.copy(
                name = preferredName(existing.name, device.name),
                source = mergeSource(existing.source, device.source),
                detail = mergeDetail(existing.detail, device.detail),
                mac = existing.mac ?: device.mac,
            )
        }
    }
    return merged.values.toList()
}

private fun readDnsName(data: ByteArray, start: Int, limit: Int): Pair<String, Int>? {
    val labels = ArrayList<String>()
    var cursor = start
    var next = -1
    var jumps = 0
    while (cursor < limit) {
        val length = data[cursor].toInt() and 0xFF
        if (length == 0) {
            if (next < 0) next = cursor + 1
            break
        }
        if (length and 0xC0 == 0xC0) {
            if (cursor + 1 >= limit) return null
            val pointer = ((length and 0x3F) shl 8) or (data[cursor + 1].toInt() and 0xFF)
            if (next < 0) next = cursor + 2
            if (pointer >= limit || jumps++ > 16) return null
            cursor = pointer
            continue
        }
        if (length > 63 || cursor + 1 + length > limit) return null
        labels += String(data, cursor + 1, length, Charsets.UTF_8)
        cursor += 1 + length
        if (labels.size > 32) return null
    }
    if (next < 0) return null
    return labels.joinToString(".") to next
}

private fun parseTxt(data: ByteArray, start: Int, length: Int): Map<String, String> {
    val values = LinkedHashMap<String, String>()
    var cursor = start
    val end = start + length
    while (cursor < end) {
        val itemLength = data[cursor].toInt() and 0xFF
        cursor++
        if (itemLength == 0) continue
        if (cursor + itemLength > end) break
        val item = String(data, cursor, itemLength, Charsets.UTF_8)
        val separator = item.indexOf('=')
        if (separator > 0) {
            values[item.substring(0, separator).lowercase()] = item.substring(separator + 1)
        }
        cursor += itemLength
    }
    return values
}

private fun writeDnsName(out: ByteArrayOutputStream, name: String) {
    name.trim('.').split('.').forEach { label ->
        val bytes = label.toByteArray(Charsets.UTF_8)
        if (bytes.isNotEmpty()) {
            out.write(bytes.size)
            out.write(bytes)
        }
    }
    out.write(0)
}

private fun writeU16(out: ByteArrayOutputStream, value: Int) {
    out.write((value shr 8) and 0xFF)
    out.write(value and 0xFF)
}

private fun u16(data: ByteArray, offset: Int): Int =
    ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

private fun ipv4Text(data: ByteArray, offset: Int): String =
    (0..3).joinToString(".") { (data[offset + it].toInt() and 0xFF).toString() }

private fun ipv6Text(data: ByteArray, offset: Int): String =
    (0..7).joinToString(":") {
        val value = ((data[offset + it * 2].toInt() and 0xFF) shl 8) or
            (data[offset + it * 2 + 1].toInt() and 0xFF)
        value.toString(16)
    }

private const val TYPE_A = 1
private const val TYPE_PTR = 12
private const val TYPE_TXT = 16
private const val TYPE_AAAA = 28
private const val TYPE_SRV = 33

private val SERVICE_LABELS = mapOf(
    "_googlecast._tcp.local" to "Chromecast / Google TV",
    "_airplay._tcp.local" to "AirPlay",
    "_raop._tcp.local" to "AirPlay 音频",
    "_ipp._tcp.local" to "IPP 打印机",
    "_printer._tcp.local" to "打印机",
    "_http._tcp.local" to "HTTP 服务",
    "_https._tcp.local" to "HTTPS 服务",
    "_smb._tcp.local" to "SMB 共享",
    "_ssh._tcp.local" to "SSH",
    "_workstation._tcp.local" to "工作站",
    "_device-info._tcp.local" to "设备信息",
    "_hap._tcp.local" to "HomeKit",
    "_adb-tls-connect._tcp.local" to "无线调试",
    "_companion-link._tcp.local" to "Apple 设备",
)