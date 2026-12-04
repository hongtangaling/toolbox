package com.al.jmsearcher.tools.network.wake

import androidx.compose.runtime.Immutable

/** 已保存的唤醒目标。MAC 使用大写冒号格式，同时作为唯一 id。 */
@Immutable
data class WakeTarget(
    val mac: String,
    val name: String,
    val address: String = "",
    val port: Int = DEFAULT_WOL_PORT,
) {
    val id: String get() = mac

    companion object {
        const val DEFAULT_WOL_PORT = 9
    }
}

/** 局域网扫描发现的一台设备。MAC 仅在能从 ARP 表读到时有值。 */
@Immutable
data class LanDevice(
    val address: String,
    val name: String,
    val source: String,
    val detail: String = "",
    val mac: String? = null,
)

/** 合并同名设备的展示名：优先使用人类可读的名称，而不是 IP。 */
internal fun preferredName(first: String, second: String): String = when {
    first.isBlank() -> second
    second.isBlank() -> first
    first == second -> first
    IPV4_PATTERN.matches(first) -> second
    IPV4_PATTERN.matches(second) -> first
    else -> first
}

/** 合并服务描述，去重后用中点分隔。 */
internal fun mergeDetail(first: String, second: String): String {
    val parts = (first.split(" · ") + second.split(" · "))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
    return parts.joinToString(" · ")
}

internal fun mergeSource(first: String, second: String): String =
    if (first == second) first else "mDNS + SSDP"

internal fun isIpv4(text: String): Boolean = IPV4_PATTERN.matches(text)

internal fun isPrivateIpv4(text: String): Boolean {
    val parts = text.split('.').map { it.toIntOrNull() ?: return false }
    if (parts.size != 4 || parts.any { it !in 0..255 }) return false
    return parts[0] == 10 ||
        (parts[0] == 172 && parts[1] in 16..31) ||
        (parts[0] == 192 && parts[1] == 168) ||
        (parts[0] == 169 && parts[1] == 254) ||
        parts[0] == 127
}

private val IPV4_PATTERN = Regex("""\d{1,3}(\.\d{1,3}){3}""")