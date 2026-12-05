package com.al.jmsearcher.tools.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageCompressorTest {

    @Test
    fun fittedSizeKeepsSmallImagesUntouched() {
        assertEquals(800 to 600, fittedSize(800, 600, 1920))
        assertEquals(1920 to 1080, fittedSize(1920, 1080, 1920))
    }

    @Test
    fun fittedSizeScalesLandscapeByLongSide() {
        assertEquals(1920 to 1080, fittedSize(4000, 2250, 1920))
    }

    @Test
    fun fittedSizeScalesPortraitByLongSide() {
        assertEquals(1080 to 1920, fittedSize(2250, 4000, 1920))
    }

    @Test
    fun fittedSizeWithoutLimitKeepsOriginal() {
        assertEquals(4000 to 3000, fittedSize(4000, 3000, null))
        assertEquals(4000 to 3000, fittedSize(4000, 3000, 0))
        assertEquals(4000 to 3000, fittedSize(4000, 3000, -1))
    }

    @Test
    fun fittedSizeNeverReturnsZeroOrUpscales() {
        assertEquals(1000 to 1, fittedSize(4000, 1, 1000))
        assertEquals(800 to 600, fittedSize(800, 600, 4000))
        assertEquals(0 to 0, fittedSize(0, 600, 1920))
        assertEquals(0 to 0, fittedSize(800, -1, 1920))
    }

    @Test
    fun formatByteSizeUsesReadableUnits() {
        assertEquals("0 B", formatByteSize(0))
        assertEquals("1023 B", formatByteSize(1023))
        assertEquals("1.0 KB", formatByteSize(1024))
        assertEquals("1.5 KB", formatByteSize(1536))
        assertEquals("1.0 MB", formatByteSize(1024L * 1024))
        assertEquals("2.5 MB", formatByteSize((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", formatByteSize(3L * 1024 * 1024 * 1024 / 2))
        assertEquals("未知", formatByteSize(-1))
    }

    @Test
    fun compressedFileNameReplacesExtension() {
        assertEquals("photo_compressed.jpg", compressedFileName("photo.png"))
        assertEquals("photo_compressed.jpg", compressedFileName("photo"))
        assertEquals("my.holiday.photo_compressed.jpg", compressedFileName("my.holiday.photo.jpeg"))
    }

    @Test
    fun compressedFileNameStripsIllegalCharacters() {
        assertEquals("a_b_c__compressed.jpg", compressedFileName("a/b:c*.jpg"))
        assertEquals("a_b_compressed.jpg", compressedFileName("a\u0001b.jpg"))
        assertEquals("a_b_compressed.jpg", compressedFileName("a\\b.png"))
    }

    @Test
    fun compressedFileNameFallsBackWhenBaseIsBlank() {
        assertEquals("image_compressed.jpg", compressedFileName("   .jpg"))
        assertEquals("image_compressed.jpg", compressedFileName(""))
        assertEquals("image_compressed.jpg", compressedFileName(".jpg"))
    }

    @Test
    fun compressedFileNameTruncatesLongNames() {
        val name = "a".repeat(120) + ".png"
        val result = compressedFileName(name)
        assertEquals(60 + "_compressed.jpg".length, result.length)
        assertEquals("a".repeat(60) + "_compressed.jpg", result)
    }
}