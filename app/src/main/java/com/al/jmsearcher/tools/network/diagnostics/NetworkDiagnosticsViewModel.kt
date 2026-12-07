package com.al.jmsearcher.tools.network.diagnostics

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 网络诊断页面的状态与任务调度。
 *
 * 四个模式各自保留输入和结果；同一时间只运行一个探测任务，
 * 输入变化会清空对应结果，避免展示过期数据。
 */
internal class NetworkDiagnosticsViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val dnsClient = DnsClient()
    private val probes = ConnectivityProbes()

    var mode by mutableStateOf(DiagnosticMode.DNS)
        private set

    var dnsHost by mutableStateOf("")
        private set
    var dnsType by mutableStateOf(DnsRecordType.A)
        private set
    var useDoh by mutableStateOf(false)
        private set
    var dohProvider by mutableStateOf(DohProvider.ALI)
        private set
    var dnsState by mutableStateOf<DnsQueryState>(DnsQueryState.Idle)
        private set

    var pingHost by mutableStateOf("")
        private set
    var pingCount by mutableStateOf(4)
        private set
    var pingState by mutableStateOf<PingState>(PingState.Idle)
        private set

    var portHost by mutableStateOf("")
        private set
    var portText by mutableStateOf("")
        private set
    var portState by mutableStateOf<PortCheckState>(PortCheckState.Idle)
        private set

    var httpUrl by mutableStateOf("")
        private set
    var httpState by mutableStateOf<HttpHeaderState>(HttpHeaderState.Idle)
        private set

    private var dnsJob: Job? = null
    private var pingJob: Job? = null
    private var portJob: Job? = null
    private var httpJob: Job? = null

    fun selectMode(value: DiagnosticMode) {
        mode = value
    }

    fun onDnsHostChange(value: String) {
        if (value == dnsHost) return
        dnsHost = value
        dnsState = DnsQueryState.Idle
    }

    fun selectDnsType(value: DnsRecordType) {
        if (value == dnsType) return
        dnsType = value
        dnsState = DnsQueryState.Idle
    }

    fun setDohEnabled(value: Boolean) {
        if (value == useDoh) return
        useDoh = value
        dnsState = DnsQueryState.Idle
    }

    fun selectDohProvider(value: DohProvider) {
        if (value == dohProvider) return
        dohProvider = value
        dnsState = DnsQueryState.Idle
    }

    fun onPingHostChange(value: String) {
        if (value == pingHost) return
        pingHost = value
        pingState = PingState.Idle
    }

    fun selectPingCount(value: Int) {
        if (value == pingCount) return
        pingCount = value
        pingState = PingState.Idle
    }

    fun onPortHostChange(value: String) {
        if (value == portHost) return
        portHost = value
        portState = PortCheckState.Idle
    }

    fun onPortTextChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(5)
        if (digits == portText) return
        portText = digits
        portState = PortCheckState.Idle
    }

    fun onHttpUrlChange(value: String) {
        if (value == httpUrl) return
        httpUrl = value
        httpState = HttpHeaderState.Idle
    }

    fun runDns() {
        if (dnsState is DnsQueryState.Loading) return
        val domain = try {
            normalizeDomain(dnsHost)
        } catch (error: DiagnosticException) {
            dnsState = DnsQueryState.Error(error.message ?: "域名格式不正确")
            return
        }
        val type = dnsType
        val viaDoh = useDoh
        val provider = dohProvider

        dnsState = DnsQueryState.Loading
        dnsJob?.cancel()
        dnsJob = viewModelScope.launch {
            val start = System.nanoTime()
            dnsState = try {
                val response: ParsedDnsResponse
                val resolver: String
                if (viaDoh) {
                    response = dnsClient.queryDoh(provider, domain, type)
                    resolver = "DoH · ${provider.label}"
                } else {
                    val servers = systemDnsServers(getApplication())
                    if (servers.isEmpty()) {
                        throw DiagnosticException("无法获取系统 DNS 服务器，请改用 DoH")
                    }
                    var result: ParsedDnsResponse? = null
                    var lastError: Exception? = null
                    var serverText = ""
                    for (server in servers) {
                        try {
                            result = dnsClient.queryUdp(server, domain, type)
                            serverText = server.hostAddress ?: "系统 DNS"
                            lastError = null
                            break
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            lastError = error
                        }
                    }
                    val found = result
                    if (found == null) {
                        throw (lastError ?: DiagnosticException("系统 DNS 查询失败"))
                    }
                    response = found
                    resolver = "系统 DNS · $serverText"
                }

                DnsQueryState.Success(
                    DnsLookupResult(
                        domain = domain,
                        type = type,
                        resolver = resolver,
                        viaDoh = viaDoh,
                        elapsedMillis = (System.nanoTime() - start) / 1_000_000,
                        rcode = response.rcode,
                        answers = response.answers,
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DnsQueryState.Error(error.message ?: "DNS 查询失败")
            }
        }
    }

    fun runPing() {
        if (pingState is PingState.Loading) return
        if (pingHost.isBlank()) {
            pingState = PingState.Error("请输入主机名或 IP")
            return
        }
        val host = pingHost.trim()
        val count = pingCount
        pingState = PingState.Loading
        pingJob?.cancel()
        pingJob = viewModelScope.launch {
            pingState = try {
                PingState.Success(probes.ping(host, count))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                PingState.Error(error.message ?: "Ping 失败")
            }
        }
    }

    fun runPortCheck() {
        if (portState is PortCheckState.Loading) return
        if (portHost.isBlank()) {
            portState = PortCheckState.Error("请输入主机名或 IP")
            return
        }
        val port = portText.toIntOrNull()
        if (port == null || port !in 1..65535) {
            portState = PortCheckState.Error("请输入 1–65535 之间的端口")
            return
        }
        val host = portHost.trim()
        portState = PortCheckState.Loading
        portJob?.cancel()
        portJob = viewModelScope.launch {
            portState = try {
                PortCheckState.Success(probes.checkTcpPort(host, port))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                PortCheckState.Error(error.message ?: "端口检查失败")
            }
        }
    }

    fun runHttpHeaders() {
        if (httpState is HttpHeaderState.Loading) return
        if (httpUrl.isBlank()) {
            httpState = HttpHeaderState.Error("请输入网址")
            return
        }
        val url = httpUrl.trim()
        httpState = HttpHeaderState.Loading
        httpJob?.cancel()
        httpJob = viewModelScope.launch {
            httpState = try {
                HttpHeaderState.Success(probes.fetchHttpHeaders(url))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                HttpHeaderState.Error(error.message ?: "获取响应头失败")
            }
        }
    }

    fun stop() {
        dnsJob?.cancel()
        pingJob?.cancel()
        portJob?.cancel()
        httpJob?.cancel()
        dnsJob = null
        pingJob = null
        portJob = null
        httpJob = null
        if (dnsState is DnsQueryState.Loading) dnsState = DnsQueryState.Idle
        if (pingState is PingState.Loading) pingState = PingState.Idle
        if (portState is PortCheckState.Loading) portState = PortCheckState.Idle
        if (httpState is HttpHeaderState.Loading) httpState = HttpHeaderState.Idle
    }
}