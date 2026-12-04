package com.al.jmsearcher.tools.network.wake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeTargetStoreTest {

    @Test
    fun `唤醒目标 JSON 往返`() {
        val targets = listOf(
            WakeTarget(
                mac = "AA:BB:CC:DD:EE:01",
                name = "书房电脑",
                address = "192.168.1.20",
                port = 9,
            ),
            WakeTarget(
                mac = "AA:BB:CC:DD:EE:02",
                name = "NAS",
            ),
        )

        val decoded = decodeTargets(encodeTargets(targets))
        assertEquals(targets, decoded)
    }

    @Test
    fun `损坏或空数据返回空列表`() {
        assertTrue(decodeTargets(null).isEmpty())
        assertTrue(decodeTargets("").isEmpty())
        assertTrue(decodeTargets("not json").isEmpty())
        assertTrue(decodeTargets("""[{"mac":"bad"}]""").isEmpty())
    }

    @Test
    fun `读取时规范化 MAC 并修正端口`() {
        val decoded = decodeTargets(
            """[{"name":"旧设备","mac":"aabbccddeeff","address":"10.0.0.2","port":70000}]""",
        )
        assertEquals(1, decoded.size)
        assertEquals("AA:BB:CC:DD:EE:FF", decoded[0].mac)
        assertEquals(65535, decoded[0].port)
    }
}