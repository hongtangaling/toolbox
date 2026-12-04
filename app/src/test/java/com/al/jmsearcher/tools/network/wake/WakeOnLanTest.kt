package com.al.jmsearcher.tools.network.wake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeOnLanTest {

    @Test
    fun `规范化常见 MAC 写法`() {
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("aa:bb:cc:dd:ee:ff"))
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("AA-BB-CC-DD-EE-FF"))
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("aabbccddeeff"))
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac(" aa bb cc dd ee ff "))
    }

    @Test
    fun `非法 MAC 返回 null`() {
        assertNull(normalizeMac(""))
        assertNull(normalizeMac("aa:bb:cc:dd:ee"))
        assertNull(normalizeMac("aa:bb:cc:dd:ee:ff:00"))
        assertNull(normalizeMac("gg:bb:cc:dd:ee:ff"))
    }

    @Test
    fun `魔术包由 6 个 FF 与 16 次 MAC 组成`() {
        val packet = buildMagicPacket("01:23:45:67:89:ab")!!
        assertEquals(102, packet.size)
        for (index in 0 until 6) {
            assertEquals(0xFF.toByte(), packet[index])
        }
        val mac = byteArrayOf(0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xAB.toByte())
        for (repeat in 0 until 16) {
            assertTrue(
                mac.contentEquals(packet.copyOfRange(6 + repeat * 6, 6 + repeat * 6 + 6)),
            )
        }
    }

    @Test
    fun `计算 IPv4 定向广播地址`() {
        assertEquals("192.168.1.255", directedBroadcast("192.168.1.23", 24))
        assertEquals("192.168.255.255", directedBroadcast("192.168.1.23", 16))
        assertEquals("10.0.0.255", directedBroadcast("10.0.0.1", 24))
        assertEquals("255.255.255.255", directedBroadcast("10.0.0.1", 0))
        assertNull(directedBroadcast("192.168.1", 24))
        assertNull(directedBroadcast("192.168.1.1", 33))
    }

    @Test
    fun `解析 ARP 表并忽略全零 MAC`() {
        val lines = listOf(
            "IP address       HW type     Flags       HW address            Mask     Device",
            "192.168.1.1      0x1         0x2         aa:bb:cc:dd:ee:01     *        wlan0",
            "192.168.1.2      0x1         0x0         00:00:00:00:00:00     *        wlan0",
            "192.168.1.3      0x1         0x2         112233445566          *        wlan0",
        )
        val table = parseArpTable(lines)
        assertEquals("AA:BB:CC:DD:EE:01", table["192.168.1.1"])
        assertEquals("11:22:33:44:55:66", table["192.168.1.3"])
        assertNull(table["192.168.1.2"])
    }

    @Test
    fun `合并 SSDP 与 mDNS 的同一设备`() {
        val devices = listOf(
            LanDevice("192.168.1.50", "客厅电视", "SSDP", "MediaRenderer"),
            LanDevice("192.168.1.50", "Living Room TV", "mDNS", "Chromecast · 端口 8009"),
        )
        val merged = mergeDevices(devices, mapOf("192.168.1.50" to "AA:BB:CC:DD:EE:50"))
        assertEquals(1, merged.size)
        assertEquals("客厅电视", merged[0].name)
        assertTrue(merged[0].detail.contains("Chromecast"))
        assertEquals("AA:BB:CC:DD:EE:50", merged[0].mac)
    }
}