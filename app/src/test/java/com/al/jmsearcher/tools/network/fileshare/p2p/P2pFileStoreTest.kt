package com.al.jmsearcher.tools.network.fileshare.p2p

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pFileStoreTest {

    @Test
    fun `文件名中的路径分隔符会被去掉`() {
        assertEquals("evil.txt", P2pFileStore.sanitizeReceivedFileName("../../evil.txt"))
        assertEquals("evil.txt", P2pFileStore.sanitizeReceivedFileName("C:\\temp\\evil.txt"))
        assertEquals("evil.txt", P2pFileStore.sanitizeReceivedFileName("/sdcard/evil.txt"))
    }

    @Test
    fun `非法字符替换为下划线`() {
        assertEquals(
            "a_b_c_d_e.txt",
            P2pFileStore.sanitizeReceivedFileName("a:b*c?d\"e.txt"),
        )
    }

    @Test
    fun `空文件名使用默认值`() {
        assertEquals("received.bin", P2pFileStore.sanitizeReceivedFileName(""))
        assertEquals("received.bin", P2pFileStore.sanitizeReceivedFileName("..."))
        assertEquals("received.bin", P2pFileStore.sanitizeReceivedFileName("///"))
    }

    @Test
    fun `超长文件名保留扩展名`() {
        val name = "a".repeat(300) + ".jpg"
        val sanitized = P2pFileStore.sanitizeReceivedFileName(name)

        assertTrue(sanitized.length <= 120)
        assertTrue(sanitized.endsWith(".jpg"))
    }

    @Test
    fun `正常文件名保持不变`() {
        assertEquals("报告 2026.pdf", P2pFileStore.sanitizeReceivedFileName("报告 2026.pdf"))
    }
}