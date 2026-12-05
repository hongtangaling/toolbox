package com.al.jmsearcher.tools.network

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * 列出手机当前可用于局域网访问的 IPv4 地址。
 *
 * 排除 TUN / 蜂窝接口，避免把 VPN 地址或运营商内网地址当成入口；
 * 例外是 TUN 接口上的 100.64/10（Tailscale 等虚拟局域网），这类地址在
 * 安装了同一虚拟局域网的设备之间是可达的，可以用来跨网络传文件。
 */
internal fun lanIpv4Addresses(): List<String> = runCatching {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .filterNot { network ->
            val name = network.name.orEmpty()
            when {
                name.startsWith("ppp") || name.startsWith("rmnet") -> true
                name.startsWith("tun") -> network.inetAddresses.toList()
                    .none { it is Inet4Address && it.isSharedAddressSpace() }
                else -> false
            }
        }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .filter { it.isSiteLocalAddress || it.isSharedAddressSpace() }
        // 普通局域网地址排在虚拟局域网（100.64/10）前面，二维码默认用前者。
        .sortedBy { if (it.isSiteLocalAddress) 0 else 1 }
        .mapNotNull { it.hostAddress }
        .filter { it.isNotBlank() }
        .distinct()
}.getOrDefault(emptyList())

/**
 * 列出可用于公网 IPv6 直连的全局地址。
 *
 * 只接受 2000::/3 全局单播，排除 ::1、fe80::/10 链路本地、fc00::/7 唯一本地地址
 * 与组播；蜂窝接口（rmnet 等）会保留，因为移动网络通常只提供 IPv6 公网地址。
 * TUN 接口通常是 VPN，入站不可达，直接排除。
 */
internal fun globalIpv6Addresses(): List<String> = runCatching {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .filterNot { network ->
            val name = network.name.orEmpty()
            name.startsWith("tun") || name.startsWith("utun")
        }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet6Address>()
        .filter { it.isGlobalIpv6() }
        .mapNotNull { it.hostAddress?.substringBefore('%') }
        .filter { it.isNotBlank() }
        .distinct()
}.getOrDefault(emptyList())

/** 判断 IPv6 字节是否属于 2000::/3 全局单播范围。 */
internal fun isGlobalIpv6(bytes: ByteArray): Boolean =
    bytes.size == 16 && (bytes[0].toInt() and 0xE0) == 0x20

/** 判断 IPv6 字节是否属于 fc00::/7 唯一本地地址（ULA）。 */
internal fun isUniqueLocalIpv6(bytes: ByteArray): Boolean =
    bytes.size == 16 && (bytes[0].toInt() and 0xFE) == 0xFC

private fun Inet6Address.isGlobalIpv6(): Boolean {
    if (isAnyLocalAddress || isLoopbackAddress || isLinkLocalAddress ||
        isSiteLocalAddress || isMulticastAddress
    ) {
        return false
    }
    return isGlobalIpv6(address)
}

/**
 * 分享服务允许的客户端：
 * - 回环与私有网段（IPv4 10/8、172.16/12、192.168/16、100.64/10；
 *   IPv6 ULA/site-local）始终允许；
 * - 全局 IPv6 仅在公网 IPv6 分享模式下允许；
 * - 全局 IPv4、链路本地 IPv6、组播地址一律拒绝。
 *
 * 100.64/10 是共享地址空间，常用于 Tailscale 等虚拟局域网，不属于公网单播。
 */
internal fun isAllowedShareClient(
    address: InetAddress,
    allowGlobalIpv6: Boolean,
): Boolean {
    if (address.isLoopbackAddress) return true
    if (address.isAnyLocalAddress || address.isMulticastAddress) return false
    return when (address) {
        is Inet4Address -> address.isSiteLocalAddress || address.isSharedAddressSpace()
        is Inet6Address -> {
            val bytes = address.address
            when {
                isIpv4MappedIpv6(bytes) -> {
                    val ipv4 = bytes.copyOfRange(12, 16)
                    isPrivateIpv4(ipv4) || isSharedAddressSpaceIpv4(ipv4)
                }
                address.isLinkLocalAddress -> false
                isUniqueLocalIpv6(bytes) || address.isSiteLocalAddress -> true
                else -> allowGlobalIpv6 && isGlobalIpv6(bytes)
            }
        }
        else -> false
    }
}

private fun isIpv4MappedIpv6(bytes: ByteArray): Boolean =
    bytes.size == 16 &&
        (0..9).all { bytes[it] == 0.toByte() } &&
        bytes[10] == 0xFF.toByte() &&
        bytes[11] == 0xFF.toByte()

private fun isPrivateIpv4(bytes: ByteArray): Boolean {
    if (bytes.size != 4) return false
    val first = bytes[0].toInt() and 0xFF
    val second = bytes[1].toInt() and 0xFF
    return first == 10 ||
        (first == 172 && second in 16..31) ||
        (first == 192 && second == 168) ||
        first == 127
}

/** 判断 IPv4 是否属于 100.64.0.0/10（Tailscale 等共享地址空间）。 */
private fun isSharedAddressSpaceIpv4(bytes: ByteArray): Boolean =
    bytes.size == 4 &&
        (bytes[0].toInt() and 0xFF) == 100 &&
        (bytes[1].toInt() and 0xC0) == 0x40

private fun Inet4Address.isSharedAddressSpace(): Boolean =
    isSharedAddressSpaceIpv4(address)