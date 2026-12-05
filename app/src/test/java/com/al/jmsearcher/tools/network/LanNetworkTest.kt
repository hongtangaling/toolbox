package com.al.jmsearcher.tools.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class LanNetworkTest {

    @Test
    fun `公网 IPv6 客户端只在 IPv6 模式下允许`() {
        val address = InetAddress.getByName("2408:8207:1234:5678::1")

        assertFalse(isAllowedShareClient(address, allowGlobalIpv6 = false))
        assertTrue(isAllowedShareClient(address, allowGlobalIpv6 = true))
    }

    @Test
    fun `私有地址与本机回环始终允许`() {
        listOf(
            "192.168.1.10",
            "10.0.0.2",
            "172.16.0.1",
            "127.0.0.1",
            "fd12:3456::1",
            "::1",
        ).forEach { text ->
            assertTrue(text, isAllowedShareClient(InetAddress.getByName(text), false))
        }
    }

    @Test
    fun `Tailscale 共享地址空间被允许`() {
        listOf("100.64.0.1", "100.100.100.100", "100.127.255.254").forEach { text ->
            assertTrue(text, isAllowedShareClient(InetAddress.getByName(text), false))
        }
        listOf("100.63.255.255", "100.128.0.1", "8.8.8.8").forEach { text ->
            assertFalse(text, isAllowedShareClient(InetAddress.getByName(text), true))
        }
    }

    @Test
    fun `公网 IPv4 与链路本地 IPv6 被拒绝`() {
        listOf("8.8.8.8", "1.1.1.1", "fe80::1").forEach { text ->
            assertFalse(text, isAllowedShareClient(InetAddress.getByName(text), true))
        }
    }

    @Test
    fun `全局 IPv6 判定只接受 2000 到 3fff`() {
        listOf("2408:8207::1", "2a00:1450::1", "3fff::1").forEach { text ->
            assertTrue(text, isGlobalIpv6(InetAddress.getByName(text).address))
        }
        listOf("fe80::1", "fd00::1", "::1", "4000::1").forEach { text ->
            assertFalse(text, isGlobalIpv6(InetAddress.getByName(text).address))
        }
    }

    @Test
    fun `唯一本地地址识别`() {
        assertTrue(isUniqueLocalIpv6(InetAddress.getByName("fc00::1").address))
        assertTrue(isUniqueLocalIpv6(InetAddress.getByName("fdff::1").address))
        assertFalse(isUniqueLocalIpv6(InetAddress.getByName("fe80::1").address))
        assertFalse(isUniqueLocalIpv6(InetAddress.getByName("2408:8207::1").address))
    }
}