package com.al.jmsearcher.tools.network.jm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class JmChapterTest {

    @Test
    fun `解析章节图片列表`() {
        val chapter = parseJmChapter(
            decryptedJson =
                """{"id":638635,"name":"测试章节","series_id":"123","images":["00001.webp","00002.png"]}""",
            photoId = "638635",
            scrambleId = 220980L,
        )

        assertEquals("638635", chapter.photoId)
        assertEquals("123", chapter.albumId)
        assertEquals("测试章节", chapter.name)
        assertEquals(2, chapter.pages.size)
        assertEquals(1, chapter.pages[0].index)
        assertEquals("00001.webp", chapter.pages[0].fileName)
        // 638635 >= 421926：md5("63863500001") 末位为 'c'，99 % 8 * 2 + 2 = 8
        assertEquals(8, chapter.pages[0].segments)
        assertEquals("00002.png", chapter.pages[1].fileName)
    }

    @Test
    fun `series_id 为空时回退到章节号`() {
        val chapter = parseJmChapter(
            decryptedJson = """{"id":2,"name":"单章","series_id":"","images":["00001.webp"]}""",
            photoId = "2",
            scrambleId = 220980L,
        )

        assertEquals("2", chapter.albumId)
        // 2 < 220980，图片未乱序
        assertEquals(0, chapter.pages.single().segments)
    }

    @Test
    fun `没有图片时抛出异常`() {
        assertThrows(JmChapterMissingException::class.java) {
            parseJmChapter(
                decryptedJson = """{"id":1,"name":"空章节","images":[]}""",
                photoId = "1",
                scrambleId = 220980L,
            )
        }
    }

    @Test
    fun `乱序切片数与 jmcomic 一致`() {
        // 低于分界值：原图
        assertEquals(0, JmScramble.segments(220980L, 100000L, "00001"))
        // 服务端返回更高的分界值时，低于它的章节同样视为原图
        assertEquals(0, JmScramble.segments(268850L, 250000L, "00001"))
        // 中间区间：固定 10 片
        assertEquals(10, JmScramble.segments(220980L, 250000L, "00001"))
        // 新算法：md5 末位 % range * 2 + 2
        assertEquals(16, JmScramble.segments(220980L, 300000L, "00001"))
        assertEquals(14, JmScramble.segments(220980L, 421926L, "00001"))
        assertEquals(8, JmScramble.segments(220980L, 638635L, "00001"))
    }
}