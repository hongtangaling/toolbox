package com.al.jmsearcher.tools.network.wake

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 局域网唤醒页面的状态：已保存目标、扫描结果与最近一次操作提示。
 */
class WakeOnLanViewModel(application: Application) : AndroidViewModel(application) {

    private val store = WakeTargetStore(application)
    private val discovery = LanDiscovery(application)

    var targets by mutableStateOf<List<WakeTarget>>(emptyList())
        private set

    var devices by mutableStateOf<List<LanDevice>>(emptyList())
        private set

    var scanning by mutableStateOf(false)
        private set

    var status by mutableStateOf<String?>(null)
        private set

    private var scanJob: Job? = null

    init {
        viewModelScope.launch {
            store.targets.collect { targets = it }
        }
    }

    fun scan() {
        if (scanning) return
        scanJob?.cancel()
        scanning = true
        status = "正在扫描局域网…"
        scanJob = viewModelScope.launch {
            try {
                val found = discovery.discover()
                devices = found
                status = if (found.isEmpty()) {
                    "没有发现设备。请确认手机与目标在同一局域网，路由器未开启 AP 隔离；部分设备不响应 SSDP/mDNS。"
                } else {
                    "发现 ${found.size} 台设备"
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

    fun wake(target: WakeTarget) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                sendMagicPacket(
                    mac = target.mac,
                    targetAddress = target.address,
                    directedBroadcast = localIpv4Broadcast(context),
                    port = target.port,
                )
            }
            status = result.fold(
                onSuccess = { count -> "已向「${target.name}」发送魔术包（$count 个地址）" },
                onFailure = { error -> "发送失败：${error.message ?: "未知错误"}" },
            )
        }
    }

    /** 返回 null 表示保存成功，否则返回给界面展示的错误文案。 */
    fun saveTarget(name: String, mac: String, address: String, portText: String): String? {
        val normalized = normalizeMac(mac)
            ?: return "MAC 格式应为 AA:BB:CC:DD:EE:FF 或 12 位十六进制"
        val port = portText.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: return "端口应为 1-65535"
        val target = WakeTarget(
            mac = normalized,
            name = name.trim().ifBlank { normalized },
            address = address.trim(),
            port = port,
        )
        val updated = targets.filterNot { it.mac == normalized } + target
        viewModelScope.launch {
            runCatching { store.save(updated) }
                .onSuccess { status = "已保存「${target.name}」" }
                .onFailure { status = "保存失败：${it.message ?: "未知错误"}" }
        }
        return null
    }

    fun deleteTarget(target: WakeTarget) {
        val updated = targets.filterNot { it.mac == target.mac }
        viewModelScope.launch {
            runCatching { store.save(updated) }
                .onSuccess { status = "已删除「${target.name}」" }
                .onFailure { status = "删除失败：${it.message ?: "未知错误"}" }
        }
    }
}