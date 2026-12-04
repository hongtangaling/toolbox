package com.al.jmsearcher.tools.network.portscan

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.al.jmsearcher.tools.network.wake.LanDevice
import com.al.jmsearcher.tools.network.wake.LanDiscovery
import com.al.jmsearcher.tools.network.wake.isPrivateIpv4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 内网端口扫描页面的状态。
 *
 * 目标只允许私有 IPv4，避免被当成对公网的批量扫描器；
 * 自定义端口按 TCP 扫描，UDP 只扫描内置常用端口。
 */
internal class PortScanViewModel(application: Application) : AndroidViewModel(application) {

    private val discovery = LanDiscovery(application)
    private val scanner = PortScanner()

    var devices by mutableStateOf<List<LanDevice>>(emptyList())
        private set
    var discovering by mutableStateOf(false)
        private set

    var targetIp by mutableStateOf("")
        private set
    var targetName by mutableStateOf("")
        private set

    var customPorts by mutableStateOf("")
        private set
    var scanUdp by mutableStateOf(true)
        private set

    var scanning by mutableStateOf(false)
        private set
    var completed by mutableStateOf(0)
        private set
    var total by mutableStateOf(0)
        private set
    var results by mutableStateOf<List<PortResult>>(emptyList())
        private set
    var status by mutableStateOf<String?>(null)
        private set

    private var scanJob: Job? = null
    private var discoverJob: Job? = null

    fun discover() {
        if (discovering) return
        discoverJob?.cancel()
        discovering = true
        status = "正在发现局域网设备…"
        discoverJob = viewModelScope.launch {
            try {
                // 端口扫描只处理 IPv4，过滤掉 mDNS 返回的 IPv6 地址。
                val found = discovery.discover().filter { isPrivateIpv4(it.address) }
                devices = found
                status = if (found.isEmpty()) {
                    "没有发现设备，可手动输入内网 IP。"
                } else {
                    "发现 ${found.size} 台设备"
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                status = "发现失败：${error.message ?: error.javaClass.simpleName}"
            } finally {
                discovering = false
            }
        }
    }

    fun selectDevice(device: LanDevice) {
        targetIp = device.address
        targetName = device.name
        resetResults()
    }

    fun onTargetChange(value: String) {
        if (value == targetIp) return
        targetIp = value
        targetName = ""
        resetResults()
    }

    fun onCustomPortsChange(value: String) {
        if (value == customPorts) return
        customPorts = value
        resetResults()
    }

    fun setUdpEnabled(enabled: Boolean) {
        if (enabled == scanUdp) return
        scanUdp = enabled
        resetResults()
    }

    fun startScan() {
        if (scanning) return
        val host = targetIp.trim()
        if (!isPrivateIpv4(host)) {
            status = "只允许扫描内网 IPv4 地址（10/8、172.16/12、192.168/16）"
            return
        }
        val custom = parsePortList(customPorts).getOrElse { error ->
            status = error.message ?: "自定义端口格式不正确"
            return
        }
        val tcpPorts = (COMMON_TCP_PORTS + custom).distinct().sorted()
        val udpPorts = if (scanUdp) COMMON_UDP_PORTS else emptyList()

        resetResults()
        total = tcpPorts.size + udpPorts.size
        scanning = true
        status = "正在扫描 $host…"

        scanJob = viewModelScope.launch {
            try {
                val found = scanner.scan(host, tcpPorts, udpPorts) { result ->
                    withContext(Dispatchers.Main.immediate) {
                        results = (results + result).sortedWith(
                            compareBy({ it.protocol }, { it.port }),
                        )
                        completed += 1
                    }
                }
                val tcpOpen = found.count {
                    it.protocol == ScanProtocol.TCP && it.state == PortState.OPEN
                }
                val udpOpen = found.count {
                    it.protocol == ScanProtocol.UDP && it.state == PortState.OPEN
                }
                status = when {
                    tcpOpen == 0 && udpOpen == 0 -> "扫描完成，没有发现开放端口"
                    udpPorts.isEmpty() -> "扫描完成：TCP 开放 $tcpOpen 个"
                    else -> "扫描完成：TCP 开放 $tcpOpen 个，UDP 有响应 $udpOpen 个"
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                status = "扫描失败：${error.message ?: error.javaClass.simpleName}"
            } finally {
                scanning = false
            }
        }
    }

    fun stop() {
        scanJob?.cancel()
        scanJob = null
        scanning = false
        status = "已停止扫描"
    }

    private fun resetResults() {
        scanJob?.cancel()
        scanJob = null
        scanning = false
        results = emptyList()
        completed = 0
        total = 0
        status = null
    }
}