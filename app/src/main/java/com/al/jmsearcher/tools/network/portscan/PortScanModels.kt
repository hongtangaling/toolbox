package com.al.jmsearcher.tools.network.portscan

import androidx.compose.runtime.Immutable

internal enum class ScanProtocol(val label: String) {
    TCP("TCP"),
    UDP("UDP"),
}

internal enum class PortState(val label: String) {
    OPEN("开放"),
    CLOSED("关闭"),
    FILTERED("被过滤"),
    NO_RESPONSE("无响应"),
}

@Immutable
internal data class PortResult(
    val port: Int,
    val protocol: ScanProtocol,
    val state: PortState,
    val service: String,
    val detail: String = "",
)

/** 默认扫描的常见 TCP 端口。 */
internal val COMMON_TCP_PORTS = listOf(
    21, 22, 23, 25, 53, 80, 81, 110, 111, 135, 139, 143,
    443, 445, 465, 587, 993, 995, 1080, 1433, 1521, 2375,
    3306, 3389, 5432, 5900, 6379, 8080, 8443, 8888, 9200,
    11211, 27017,
)

/** UDP 无连接，只能通过是否收到响应判断，默认只探测最有代表性的几个。 */
internal val COMMON_UDP_PORTS = listOf(53, 67, 68, 69, 123, 137, 161, 1900, 5353, 5355)

internal fun serviceName(port: Int): String = PORT_SERVICES[port] ?: "未知服务"

/** 解析 "22,80,8000-8002" 形式的自定义端口，最多 [MAX_CUSTOM_PORTS] 个。 */
internal fun parsePortList(raw: String): Result<List<Int>> {
    if (raw.isBlank()) return Result.success(emptyList())
    val ports = linkedSetOf<Int>()
    raw.split(',', '，', ' ', '\n', '\t')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .forEach { token ->
            if (token.contains('-')) {
                val bounds = token.split('-', limit = 2)
                val start = bounds[0].trim().toIntOrNull()
                val end = bounds[1].trim().toIntOrNull()
                if (start == null || end == null) {
                    return Result.failure(IllegalArgumentException("端口范围格式不正确：$token"))
                }
                if (start !in 1..65535 || end !in 1..65535 || start > end) {
                    return Result.failure(IllegalArgumentException("端口范围不合法：$token"))
                }
                if (end - start + 1 > MAX_CUSTOM_PORTS) {
                    return Result.failure(IllegalArgumentException("自定义端口最多 $MAX_CUSTOM_PORTS 个"))
                }
                for (port in start..end) {
                    ports += port
                    if (ports.size > MAX_CUSTOM_PORTS) {
                        return Result.failure(IllegalArgumentException("自定义端口最多 $MAX_CUSTOM_PORTS 个"))
                    }
                }
            } else {
                val port = token.toIntOrNull()
                    ?: return Result.failure(IllegalArgumentException("端口格式不正确：$token"))
                if (port !in 1..65535) {
                    return Result.failure(IllegalArgumentException("端口超出范围：$token"))
                }
                ports += port
                if (ports.size > MAX_CUSTOM_PORTS) {
                    return Result.failure(IllegalArgumentException("自定义端口最多 $MAX_CUSTOM_PORTS 个"))
                }
            }
        }
    return Result.success(ports.sorted())
}

internal const val MAX_CUSTOM_PORTS = 100

private val PORT_SERVICES = mapOf(
    21 to "FTP",
    22 to "SSH",
    23 to "Telnet",
    25 to "SMTP",
    53 to "DNS",
    67 to "DHCP",
    68 to "DHCP",
    69 to "TFTP",
    80 to "HTTP",
    81 to "HTTP 备用",
    110 to "POP3",
    111 to "rpcbind",
    123 to "NTP",
    135 to "MSRPC",
    137 to "NetBIOS",
    139 to "NetBIOS",
    143 to "IMAP",
    161 to "SNMP",
    443 to "HTTPS",
    445 to "SMB",
    465 to "SMTPS",
    587 to "SMTP 提交",
    993 to "IMAPS",
    995 to "POP3S",
    1080 to "SOCKS",
    1433 to "MSSQL",
    1521 to "Oracle",
    1900 to "SSDP",
    2375 to "Docker",
    3306 to "MySQL",
    3389 to "RDP",
    5037 to "ADB",
    5555 to "ADB",
    5353 to "mDNS",
    5355 to "LLMNR",
    5432 to "PostgreSQL",
    5900 to "VNC",
    6379 to "Redis",
    8080 to "HTTP 代理",
    8443 to "HTTPS 备用",
    8888 to "HTTP 备用",
    9200 to "Elasticsearch",
    11211 to "Memcached",
    27017 to "MongoDB",
)