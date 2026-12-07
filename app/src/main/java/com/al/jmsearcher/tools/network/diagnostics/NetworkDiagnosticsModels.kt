package com.al.jmsearcher.tools.network.diagnostics

/** 网络诊断页面的四个模式。 */
internal enum class DiagnosticMode(val label: String) {
    DNS("DNS 查询"),
    PING("Ping"),
    PORT("TCP 端口"),
    HTTP("HTTP 响应头"),
}

/** 支持的 DNS 记录类型。 */
internal enum class DnsRecordType(val label: String, val code: Int) {
    A("A", 1),
    AAAA("AAAA", 28),
    CNAME("CNAME", 5),
    MX("MX", 15),
    TXT("TXT", 16),
}

/** 可选的 DNS over HTTPS 服务商。 */
internal enum class DohProvider(
    val label: String,
    val endpoint: String,
) {
    CLOUDFLARE("Cloudflare", "https://cloudflare-dns.com/dns-query"),
    ALI("阿里 DNS", "https://dns.alidns.com/dns-query"),
    TENCENT("腾讯 DNS", "https://doh.pub/dns-query"),
    GOOGLE("Google", "https://dns.google/dns-query"),
}

/** 一条 DNS 应答记录。 */
internal data class DnsAnswer(
    val name: String,
    val typeLabel: String,
    val ttl: Long,
    val value: String,
)

/** 一次 DNS 查询的完整结果。 */
internal data class DnsLookupResult(
    val domain: String,
    val type: DnsRecordType,
    val resolver: String,
    val viaDoh: Boolean,
    val elapsedMillis: Long,
    val rcode: Int,
    val answers: List<DnsAnswer>,
)

internal sealed interface DnsQueryState {
    data object Idle : DnsQueryState
    data object Loading : DnsQueryState
    data class Success(val result: DnsLookupResult) : DnsQueryState
    data class Error(val message: String) : DnsQueryState
}

/** Ping 的统计结果；[output] 保留原始输出方便排查。 */
internal data class PingResult(
    val host: String,
    val transmitted: Int,
    val received: Int,
    val lossPercent: Double,
    val minMillis: Double?,
    val avgMillis: Double?,
    val maxMillis: Double?,
    val output: String,
)

internal sealed interface PingState {
    data object Idle : PingState
    data object Loading : PingState
    data class Success(val result: PingResult) : PingState
    data class Error(val message: String) : PingState
}

/** TCP 连接探测的结论。 */
internal enum class PortStatus(val label: String) {
    OPEN("开放"),
    CLOSED("关闭（连接被拒绝）"),
    TIMEOUT("超时（可能被过滤）"),
    ERROR("失败"),
}

internal data class PortCheckResult(
    val host: String,
    val port: Int,
    val status: PortStatus,
    val latencyMillis: Long?,
    val detail: String,
)

internal sealed interface PortCheckState {
    data object Idle : PortCheckState
    data object Loading : PortCheckState
    data class Success(val result: PortCheckResult) : PortCheckState
    data class Error(val message: String) : PortCheckState
}

internal data class HeaderLine(val name: String, val value: String)

internal data class HttpHeaderResult(
    val requestedUrl: String,
    val finalUrl: String,
    val code: Int,
    val message: String,
    val protocol: String,
    val elapsedMillis: Long,
    val headers: List<HeaderLine>,
)

internal sealed interface HttpHeaderState {
    data object Idle : HttpHeaderState
    data object Loading : HttpHeaderState
    data class Success(val result: HttpHeaderResult) : HttpHeaderState
    data class Error(val message: String) : HttpHeaderState
}

internal class DiagnosticException(message: String) : Exception(message)

/** DNS 返回码的中文说明。 */
internal fun rcodeLabel(code: Int): String = when (code) {
    0 -> "NOERROR（成功）"
    1 -> "FORMERR（查询格式错误）"
    2 -> "SERVFAIL（解析服务器失败）"
    3 -> "NXDOMAIN（域名不存在）"
    4 -> "NOTIMP（服务器不支持）"
    5 -> "REFUSED（服务器拒绝）"
    else -> "RCODE $code"
}