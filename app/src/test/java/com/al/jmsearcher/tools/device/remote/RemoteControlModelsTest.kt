package com.al.jmsearcher.tools.device.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteControlModelsTest {

    @Test
    fun `令牌为固定长度的安全字符`() {
        val token = newRemoteControlToken()
        assertEquals(10, token.length)
        assertTrue(token.all { it in "abcdefghijkmnpqrstuvwxyz23456789" })
        assertFalse(token.contains('l'))
        assertFalse(token.contains('o'))
        assertFalse(token.contains('0'))
        assertFalse(token.contains('1'))
    }

    @Test
    fun `链接包含令牌路径`() {
        assertEquals(
            "http://192.168.1.5:8090/t/abcd234567/",
            buildRemoteControlUrl("192.168.1.5", 8090, "abcd234567"),
        )
    }

    @Test
    fun `解析点击并限制坐标范围`() {
        val command = parseRemoteInput("""{"type":"tap","x":0.25,"y":1.4}""")
        assertEquals(RemoteInputCommand.Tap(0.25f, 1f), command)
    }

    @Test
    fun `解析长按`() {
        assertEquals(
            RemoteInputCommand.LongPress(0.5f, 0.6f),
            parseRemoteInput("""{"type":"longPress","x":0.5,"y":0.6}"""),
        )
    }

    @Test
    fun `解析滑动并限制时长`() {
        val command = parseRemoteInput(
            """{"type":"swipe","points":[{"x":0.1,"y":0.2},{"x":0.8,"y":0.9}],"durationMs":99999}""",
        )
        assertEquals(
            RemoteInputCommand.Swipe(
                points = listOf(RemotePoint(0.1f, 0.2f), RemotePoint(0.8f, 0.9f)),
                durationMs = 2000,
            ),
            command,
        )
    }

    @Test
    fun `解析系统按键`() {
        assertEquals(
            RemoteInputCommand.Key(RemoteKeyAction.BACK),
            parseRemoteInput("""{"type":"key","action":"back"}"""),
        )
        assertEquals(
            RemoteInputCommand.Key(RemoteKeyAction.HOME),
            parseRemoteInput("""{"type":"key","action":"HOME"}"""),
        )
        assertEquals(
            RemoteInputCommand.Key(RemoteKeyAction.RECENTS),
            parseRemoteInput("""{"type":"key","action":"recents"}"""),
        )
    }

    @Test
    fun `拒绝格式错误或越界的输入`() {
        listOf(
            "",
            "not json",
            """{"type":"tap"}""",
            """{"type":"tap","x":"0.5","y":0.5}""",
            """{"type":"tap","x":null,"y":0.5}""",
            """{"type":"swipe","points":[]}""",
            """{"type":"swipe","points":[{"x":0.1,"y":0.2}]}""",
            """{"type":"swipe","points":[{"x":0.1,"y":0.2},{"x":0.2,"y":0.3}],"durationMs":"x"}""",
            """{"type":"key","action":"power"}""",
            """{"type":"unknown"}""",
        ).forEach { json ->
            assertNull(json, parseRemoteInput(json))
        }
    }

    @Test
    fun `坐标缺失时返回空而不是零`() {
        assertNull(parseRemoteInput("""{"type":"tap","x":0.5}"""))
        assertNotNull(parseRemoteInput("""{"type":"tap","x":0,"y":0}"""))
    }
}