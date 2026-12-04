package com.al.jmsearcher.tools.network.wake

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * 并行执行 SSDP 与 mDNS 扫描，再按 IP 合并结果。
 *
 * 组播在部分手机上会被系统省电策略拦截，扫描期间持有 MulticastLock；
 * 没有 CHANGE_WIFI_MULTICAST_STATE 权限时静默跳过。
 */
class LanDiscovery(context: Context) {

    private val appContext = context.applicationContext

    suspend fun discover(timeoutMillis: Long = 4000L): List<LanDevice> =
        withContext(Dispatchers.IO) {
            val lock = acquireMulticastLock()
            try {
                coroutineScope {
                    val ssdp = async {
                        runCatching {
                            SsdpDiscovery().discover(min(timeoutMillis, 3000L))
                        }.getOrDefault(emptyList())
                    }
                    val mdns = async {
                        runCatching {
                            MdnsDiscovery(min(timeoutMillis, 3500L)).discover()
                        }.getOrDefault(emptyList())
                    }
                    val arp = readArpTable()
                    mergeDevices(ssdp.await() + mdns.await(), arp)
                }
            } finally {
                runCatching { lock?.release() }
            }
        }

    @SuppressLint("MissingPermission")
    private fun acquireMulticastLock(): WifiManager.MulticastLock? = runCatching {
        val wifi = appContext.getSystemService(WifiManager::class.java)
            ?: return@runCatching null
        wifi.createMulticastLock("jmsearcher-lan-wake").apply {
            setReferenceCounted(false)
            acquire()
        }
    }.getOrNull()
}

/** 合并 SSDP / mDNS 结果与 ARP 表：同一 IP 只保留一行，并尽量补上 MAC。 */
internal fun mergeDevices(devices: List<LanDevice>, arp: Map<String, String>): List<LanDevice> {
    val merged = LinkedHashMap<String, LanDevice>()
    devices.forEach { device ->
        val existing = merged[device.address]
        merged[device.address] = if (existing == null) {
            device.copy(mac = device.mac ?: arp[device.address])
        } else {
            existing.copy(
                name = preferredName(existing.name, device.name),
                source = mergeSource(existing.source, device.source),
                detail = mergeDetail(existing.detail, device.detail),
                mac = existing.mac ?: device.mac ?: arp[device.address],
            )
        }
    }
    return merged.values.sortedBy { it.address }
}