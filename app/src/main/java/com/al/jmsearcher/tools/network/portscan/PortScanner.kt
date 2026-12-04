package com.al.jmsearcher.tools.network.portscan

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PortUnreachableException
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Collections

/**
 * 局域网端口扫描。
 *
 * TCP 使用 connect 扫描：能建立连接即开放，Connection refused 即关闭，
 * 超时或网络不可达视为被过滤。
 *
 * UDP 无连接，只有收到响应才能确认开放；ICMP 端口不可达视为关闭；
 * 超时只能记为"无响应"，不能等同于关闭。
 */
internal class PortScanner(
    private val tcpTimeoutMillis: Int = 700,
    private val udpTimeoutMillis: Int = 900,
) {

    suspend fun scan(
        host: String,
        tcpPorts: List<Int>,
        udpPorts: List<Int> = emptyList(),
        onResult: suspend (PortResult) -> Unit = {},
    ): List<PortResult> = coroutineScope {
        val semaphore = Semaphore(MAX_CONCURRENCY)
        val results = Collections.synchronizedList(ArrayList<PortResult>())

        val jobs = buildList {
            tcpPorts.forEach { port ->
                add(
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            scanTcp(host, port).also {
                                results.add(it)
                                onResult(it)
                            }
                        }
                    },
                )
            }
            udpPorts.forEach { port ->
                add(
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            scanUdp(host, port).also {
                                results.add(it)
                                onResult(it)
                            }
                        }
                    },
                )
            }
        }
        jobs.awaitAll()
        synchronized(results) { results.toList() }
    }

    private fun scanTcp(host: String, port: Int): PortResult {
        val service = serviceName(port)
        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress(host, port), tcpTimeoutMillis)
            PortResult(port, ScanProtocol.TCP, PortState.OPEN, service)
        } catch (error: SocketTimeoutException) {
            PortResult(port, ScanProtocol.TCP, PortState.FILTERED, service, "连接超时")
        } catch (error: ConnectException) {
            val refused = error.message?.contains("refused", ignoreCase = true) == true
            PortResult(
                port = port,
                protocol = ScanProtocol.TCP,
                state = if (refused) PortState.CLOSED else PortState.FILTERED,
                service = service,
                detail = error.message ?: "连接被拒绝",
            )
        } catch (error: IOException) {
            PortResult(
                port,
                ScanProtocol.TCP,
                PortState.FILTERED,
                service,
                error.message ?: "连接失败",
            )
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun scanUdp(host: String, port: Int): PortResult {
        val service = serviceName(port)
        val socket = DatagramSocket()
        return try {
            socket.soTimeout = udpTimeoutMillis
            socket.connect(InetAddress.getByName(host), port)
            val probe = udpProbe(port)
            socket.send(DatagramPacket(probe, probe.size))
            val buffer = ByteArray(2048)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            PortResult(
                port,
                ScanProtocol.UDP,
                PortState.OPEN,
                service,
                "收到 ${packet.length} 字节响应",
            )
        } catch (_: PortUnreachableException) {
            PortResult(port, ScanProtocol.UDP, PortState.CLOSED, service, "ICMP 端口不可达")
        } catch (_: SocketTimeoutException) {
            PortResult(
                port,
                ScanProtocol.UDP,
                PortState.NO_RESPONSE,
                service,
                "无响应，可能开放或被过滤",
            )
        } catch (error: IOException) {
            PortResult(
                port,
                ScanProtocol.UDP,
                PortState.NO_RESPONSE,
                service,
                error.message ?: "无响应",
            )
        } finally {
            runCatching { socket.close() }
        }
    }

    /** 针对少数协议发送能被正常响应的探测包，其余端口发送 1 字节空探针。 */
    private fun udpProbe(port: Int): ByteArray = when (port) {
        53 -> dnsProbe()
        123 -> ByteArray(48).also { it[0] = 0x1B } // NTP client 模式
        1900 -> (
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: 239.255.255.250:1900\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 1\r\n" +
                "ST: ssdp:all\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        else -> byteArrayOf(0)
    }

    private fun dnsProbe(): ByteArray {
        val name = "www.example.com"
        val out = ByteArrayOutputStream()
        out.write(0x12)
        out.write(0x34)
        out.write(0x01) // 标准查询，期望递归
        out.write(0x00)
        out.write(0x00)
        out.write(0x01) // QDCOUNT = 1
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        name.split('.').forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        out.write(0x00)
        out.write(0x01) // QTYPE = A
        out.write(0x00)
        out.write(0x01) // QCLASS = IN
        return out.toByteArray()
    }

    private companion object {
        const val MAX_CONCURRENCY = 48
    }
}