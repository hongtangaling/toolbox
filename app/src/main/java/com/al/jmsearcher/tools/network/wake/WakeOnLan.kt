package com.al.jmsearcher.tools.network.wake

import android.content.Context
import android.net.ConnectivityManager
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Wake-on-LAN 的纯逻辑与发送实现。
 *
 * 魔术包格式：6 个 0xFF 后跟目标 MAC 重复 16 次，共 102 字节。
 * 发送时同时尝试全局广播、子网定向广播和目标 IP（如果有），
 * 兼容只监听 7/9 端口或只接受定向广播的网卡。
 */

/** 接受 AA:BB:CC:DD:EE:FF、AA-BB-...、aabbccddeeff 等写法，统一成大写冒号格式。 */
internal fun normalizeMac(raw: String): String? {
    val hex = raw.filter { ch ->
        ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
    }
    if (hex.length != 12) return null
    return hex.chunked(2).joinToString(":") { it.uppercase() }
}

internal fun buildMagicPacket(mac: String): ByteArray? {
    val normalized = normalizeMac(mac) ?: return null
    val bytes = normalized.split(':').map { it.toInt(16).toByte() }.toByteArray()
    val packet = ByteArray(6 + 16 * bytes.size)
    for (index in 0 until 6) packet[index] = 0xFF.toByte()
    for (repeat in 0 until 16) bytes.copyInto(packet, 6 + repeat * bytes.size)
    return packet
}

/** 计算 IPv4 定向广播地址，例如 192.168.1.23/24 -> 192.168.1.255。 */
internal fun directedBroadcast(ip: String, prefixLength: Int): String? {
    val octets = ip.split('.').map { it.toIntOrNull() ?: return null }
    if (octets.size != 4 || octets.any { it !in 0..255 }) return null
    if (prefixLength !in 0..32) return null
    var value = 0L
    octets.forEach { value = (value shl 8) or it.toLong() }
    val mask = if (prefixLength == 0) {
        0L
    } else {
        (0xFFFFFFFFL shl (32 - prefixLength)) and 0xFFFFFFFFL
    }
    val broadcast = value or (mask.inv() and 0xFFFFFFFFL)
    return (0..3).joinToString(".") {
        ((broadcast shr ((3 - it) * 8)) and 0xFF).toString()
    }
}

/** 当前活动网络的 IPv4 定向广播地址；读取失败时返回 null，发送端会退回全局广播。 */
internal fun localIpv4Broadcast(context: Context): String? = runCatching {
    val manager = context.getSystemService(ConnectivityManager::class.java)
        ?: return@runCatching null
    val network = manager.activeNetwork ?: return@runCatching null
    val properties = manager.getLinkProperties(network) ?: return@runCatching null
    val link = properties.linkAddresses.firstOrNull { it.address is Inet4Address }
        ?: return@runCatching null
    directedBroadcast(
        link.address.hostAddress ?: return@runCatching null,
        link.prefixLength,
    )
}.getOrNull()

/**
 * 发送魔术包，返回成功发送的地址/端口组合数。
 *
 * 空 IP 的目标只依赖广播，因此不要求 [targetAddress] 有值。
 */
internal fun sendMagicPacket(
    mac: String,
    targetAddress: String?,
    directedBroadcast: String?,
    port: Int,
): Result<Int> {
    val payload = buildMagicPacket(mac)
        ?: return Result.failure(IllegalArgumentException("MAC 地址格式不正确"))

    val hosts = linkedSetOf<String>()
    targetAddress?.trim()?.takeIf { it.isNotEmpty() }?.let(hosts::add)
    directedBroadcast?.takeIf { it.isNotBlank() }?.let(hosts::add)
    hosts += "255.255.255.255"
    val ports = linkedSetOf(port.coerceIn(1, 65535), 9, 7)

    var sent = 0
    var lastError: Exception? = null
    runCatching {
        DatagramSocket().use { socket ->
            socket.broadcast = true
            hosts.forEach { host ->
                val address = runCatching { InetAddress.getByName(host) }.getOrNull()
                    ?: return@forEach
                ports.forEach { currentPort ->
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, address, currentPort))
                        sent++
                    }.onFailure { lastError = it as? Exception ?: Exception(it) }
                }
            }
        }
    }.onFailure { lastError = it as? Exception ?: Exception(it) }

    return if (sent > 0) {
        Result.success(sent)
    } else {
        Result.failure(lastError ?: IllegalStateException("没有可用的广播地址"))
    }
}

/** 解析 /proc/net/arp（表头 + ip hwtype flags mac ...），Best-effort 读取 IP 到 MAC 的映射。 */
internal fun parseArpTable(lines: List<String>): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    lines.drop(1).forEach { line ->
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size >= 4) {
            val ip = parts[0]
            val mac = normalizeMac(parts[3])
            if (mac != null && mac != "00:00:00:00:00:00") result[ip] = mac
        }
    }
    return result
}

/**
 * Android 10 起普通应用通常读不到 ARP 表，这里只是尽力而为；
 * 读不到时用户仍可手动填写 MAC。
 */
internal fun readArpTable(): Map<String, String> = runCatching {
    parseArpTable(File("/proc/net/arp").readLines())
}.getOrDefault(emptyMap())