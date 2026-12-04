package com.al.jmsearcher.tools.network.capture

/** 抓包时识别到的传输层协议。 */
enum class CaptureTransport(val label: String) {
    TCP("TCP"),
    UDP("UDP"),
}

/** 一条连接/会话在界面上展示的快照。 */
data class CaptureFlow(
    val id: String,
    val transport: CaptureTransport,
    /** 内网代理模式下发起请求的客户端 IP；本机 VPN 抓包为空。 */
    val clientAddress: String = "",
    /** 目标域名或 IP。 */
    val host: String,
    val port: Int,
    /** SOCKS5 解析出的真实目标地址（域名连接时是解析后的 IP）。 */
    val remoteAddress: String,
    /** 应用层协议提示，例如 TLS、HTTP、DNS、QUIC。 */
    val protocol: String,
    /** SNI / HTTP Host / DNS 查询名等。 */
    val serverName: String,
    val startedAt: Long,
    val lastSeenAt: Long,
    val bytesSent: Long,
    val bytesReceived: Long,
    /** 客户端前 256 字节的十六进制预览。 */
    val sentPreview: String,
    /** 服务端前 256 字节的十六进制预览。 */
    val receivedPreview: String,
    /** DNS / 明文 HTTP 等可读协议解码后的请求内容（TLS、QUIC 等为 null）。 */
    val sentDecoded: String? = null,
    /** DNS / 明文 HTTP 等可读协议解码后的响应内容。 */
    val receivedDecoded: String? = null,
    /** 响应正文是完整图片时的原始字节，用于详情页预览。 */
    val receivedImage: ByteArray? = null,
    /** 是否通过 Root 模式的中间人解密得到（协议显示为 HTTPS）。 */
    val intercepted: Boolean = false,
    /** 近似资源类型（参考开发者工具的网络面板），用于按类型筛选。 */
    val resource: CaptureResource = CaptureResource.OTHER,
)

/** 抓包服务的运行状态。 */
sealed interface CaptureState {
    data object Idle : CaptureState
    data object Starting : CaptureState
    data object Running : CaptureState
    data object Stopping : CaptureState
    data class Error(val message: String) : CaptureState
}

/** 抓包结果中的单个协议/域名识别结果。 */
internal data class TrafficInspection(
    val protocol: String,
    val serverName: String? = null,
)