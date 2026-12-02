package com.al.jmsearcher.tools.network.magnet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetPreviewTest {

    @Test
    fun parsesFolderResponseWithNullScreenshots() {
        val preview = parseMagnetPreview(
            """
            {"error":"","type":"FOLDER","file_type":"folder","name":"Big Buck Bunny",
             "size":276445467,"count":3,"screenshots":null}
            """.trimIndent(),
        )

        assertEquals("Big Buck Bunny", preview.name)
        assertEquals(MagnetMediaType.FOLDER, preview.mediaType)
        assertEquals(276445467L, preview.sizeBytes)
        assertEquals(3, preview.fileCount)
        assertTrue(preview.screenshots.isEmpty())
    }

    @Test
    fun parsesVideoResponseWithScreenshots() {
        val preview = parseMagnetPreview(
            """
            {"error":"","type":"VIDEO","file_type":"video","name":"movie.mp4",
             "size":1073741824,"count":1,"screenshots":[
               {"time":65,"screenshot":"https://whatslink.info/image/aaa"},
               {"time":120,"screenshot":"https://whatslink.info/image/bbb"},
               {"time":0,"screenshot":""}
             ]}
            """.trimIndent(),
        )

        assertEquals(MagnetMediaType.VIDEO, preview.mediaType)
        assertEquals("1.0 GB", preview.sizeLabel)
        assertEquals(2, preview.screenshots.size)
        assertEquals(65L, preview.screenshots[0].seconds)
        assertEquals("https://whatslink.info/image/bbb", preview.screenshots[1].url)
    }

    @Test
    fun fallsBackToTypeWhenFileTypeMissing() {
        val preview = parseMagnetPreview(
            """{"error":"","type":"AUDIO","name":"album","size":1,"count":2}""",
        )

        assertEquals(MagnetMediaType.AUDIO, preview.mediaType)
    }

    @Test
    fun unknownFileTypeFallsBackToUnknown() {
        val preview = parseMagnetPreview(
            """{"error":"","type":"WHATEVER","file_type":"exotic","name":"x","size":4096,"count":1}""",
        )

        assertEquals(MagnetMediaType.UNKNOWN, preview.mediaType)
    }

    @Test
    fun rejectsUnknownTypeWithoutSize() {
        // 真实接口对全 0 的 info hash 就返回这种结构，名称是 hash 本身，没有展示价值
        assertThrows(MagnetPreviewException::class.java) {
            parseMagnetPreview(
                """
                {"error":"","type":"UNKNOWN","file_type":"","name":"0000000000000000000000000000000000000000",
                 "size":0,"count":1,"screenshots":null}
                """.trimIndent(),
            )
        }
    }

    @Test
    fun reportsServerError() {
        val error = assertThrows(MagnetPreviewException::class.java) {
            parseMagnetPreview("""{"error":"解析超时，请稍后重试"}""")
        }

        assertEquals("解析超时，请稍后重试", error.message)
    }

    @Test
    fun rejectsUnrecognizedLink() {
        assertThrows(MagnetPreviewException::class.java) {
            parseMagnetPreview(
                """{"error":"","type":"UNKNOWN","file_type":"","name":"","size":0,"count":0,"screenshots":null}""",
            )
        }
    }

    @Test
    fun rejectsMalformedJson() {
        assertThrows(MagnetPreviewException::class.java) {
            parseMagnetPreview("not json")
        }
    }

    @Test
    fun formatsSizes() {
        assertEquals("未知", formatSize(0))
        assertEquals("未知", formatSize(-1))
        assertEquals("512 B", formatSize(512))
        assertEquals("1.0 KB", formatSize(1024))
        assertEquals("263.6 MB", formatSize(276445467))
        assertEquals("1.0 GB", formatSize(1073741824))
    }

    @Test
    fun formatsScreenshotTime() {
        assertEquals("0:00", formatScreenshotTime(0))
        assertEquals("1:05", formatScreenshotTime(65))
        assertEquals("1:02:05", formatScreenshotTime(3725))
        assertEquals("0:00", formatScreenshotTime(-10))
    }

    @Test
    fun validatesLinks() {
        assertNotNull(validatePreviewLink(""))
        assertNotNull(validatePreviewLink("   "))
        assertNotNull(validatePreviewLink("ftp://example.com/file"))

        assertNull(validatePreviewLink("magnet:?xt=urn:btih:abc"))
        assertNull(validatePreviewLink("  MAGNET:?xt=urn:btih:abc  "))
        assertNull(validatePreviewLink("https://example.com/file.torrent"))
        assertNull(validatePreviewLink("http://example.com/file.torrent"))
    }
}