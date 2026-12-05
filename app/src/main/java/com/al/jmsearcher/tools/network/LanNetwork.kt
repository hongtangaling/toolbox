package com.al.jmsearcher.tools.network

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 列出手机当前可用于局域网访问的 IPv4 地址。
 *
 * 排除 TUN / 蜂窝接口，避免把 VPN 地址或运营商内网地址当成入口。
 */
internal fun lanIpv4Addresses(): List<String> = runCatching {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .filterNot { network ->
            val name = network.name.orEmpty()
            name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet")
        }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .filter { it.isSiteLocalAddress }
        .mapNotNull { it.hostAddress }
        .filter { it.isNotBlank() }
        .distinct()
}.getOrDefault(emptyList())