package com.al.jmsearcher.tools.image.exif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class ExifStripTest {

    @Test
    fun `jpeg strips metadata but keeps pixels and icc`() {
        val scanData = byteArrayOf(
            0x12, 0x34, 0xFF.toByte(), 0x00, 0x56,
            0xFF.toByte(), 0xD0.toByte(), 0x78, 0x90.toByte(),
            0xFF.toByte(), 0xD9.toByte(),
        )
        val source = ByteArrayOutputStream().apply {
            write(0xFF)
            write(0xD8)
            segment(0xE0, "JFIF".toByteArray() + byteArrayOf(0, 1, 1, 0, 0, 1, 0, 1, 0, 0))
            segment(0xE1, "Exif".toByteArray() + byteArrayOf(0, 0) + "GPS_SECRET".toByteArray())
            segment(0xE2, "ICC_PROFILE".toByteArray() + byteArrayOf(0, 1, 0, 0) + "icc-data".toByteArray())
            segment(0xE2, "MPF".toByteArray() + byteArrayOf(0) + "motion-photo-index".toByteArray())
            segment(0xFE, "private comment".toByteArray())
            segment(0xDB, ByteArray(65) { 0x00 })
            segment(0xDA, ByteArray(10) { 0x11 })
            write(scanData)
            write("TRAILING_VIDEO_DATA".toByteArray())
        }.toByteArray()

        val output = stripJpeg(source)
        val text = String(output, Charsets.ISO_8859_1)

        assertTrue(text.contains("JFIF"))
        assertTrue(text.contains("ICC_PROFILE"))
        assertTrue(text.contains("icc-data"))
        assertFalse(text.contains("Exif"))
        assertFalse(text.contains("GPS_SECRET"))
        assertFalse(text.contains("MPF"))
        assertFalse(text.contains("private comment"))
        assertFalse(text.contains("TRAILING_VIDEO_DATA"))
        val actualTail = output.copyOfRange(output.size - scanData.size, output.size)
        assertTrue(
            "output=${toHex(output)} tail=${toHex(actualTail)} expected=${toHex(scanData)}",
            actualTail.contentEquals(scanData),
        )
        assertEquals(0xFF, output[output.size - 2].toInt() and 0xFF)
        assertEquals(0xD9, output.last().toInt() and 0xFF)
    }

    @Test
    fun `jpeg without metadata round trips`() {
        val scanData = byteArrayOf(0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
        val source = ByteArrayOutputStream().apply {
            write(0xFF)
            write(0xD8)
            segment(0xDB, ByteArray(65) { 0x22 })
            segment(0xDA, ByteArray(8) { 0x33 })
            write(scanData)
        }.toByteArray()

        val output = stripJpeg(source)

        val actualTail = output.copyOfRange(output.size - scanData.size, output.size)
        assertTrue(
            "output=${toHex(output)} tail=${toHex(actualTail)} expected=${toHex(scanData)}",
            actualTail.contentEquals(scanData),
        )
        assertEquals(source.size, output.size)
    }

    @Test
    fun `png strips text exif and time chunks`() {
        val source = ByteArrayOutputStream().apply {
            write(PNG_SIGNATURE)
            write(pngChunk("IHDR", ByteArray(13) { 0x01 }))
            write(pngChunk("tEXt", "Comment\u0000GPS".toByteArray()))
            write(pngChunk("eXIf", "ExifSecret".toByteArray()))
            write(pngChunk("iTXt", "XML:com.adobe.xmp".toByteArray()))
            write(pngChunk("IDAT", "pixeldata".toByteArray()))
            write(pngChunk("tIME", ByteArray(7) { 0x02 }))
            write(pngChunk("IEND", ByteArray(0)))
        }.toByteArray()

        val output = stripPng(source)

        assertTrue(output.copyOfRange(0, PNG_SIGNATURE.size).contentEquals(PNG_SIGNATURE))
        assertEquals(listOf("IHDR", "IDAT", "IEND"), pngChunkTypes(output))
        val text = String(output, Charsets.ISO_8859_1)
        assertFalse(text.contains("ExifSecret"))
        assertTrue(text.contains("pixeldata"))
        assertFalse(text.contains("XML:com.adobe.xmp"))
    }

    @Test
    fun `webp strips exif and xmp and clears flags`() {
        val vp8x = byteArrayOf(0x1C, 0, 0, 0, 0, 0, 0, 0, 0, 0) // alpha + EXIF + XMP
        val body = "WEBP".toByteArray() +
            webpChunk("VP8X", vp8x) +
            webpChunk("EXIF", "ExifSecret".toByteArray()) +
            webpChunk("XMP ", "XmpSecret".toByteArray()) +
            webpChunk("VP8 ", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9))
        val header = ByteArrayOutputStream().apply {
            write("RIFF".toByteArray())
            writeUInt32LE(body.size.toLong())
            write(body)
        }.toByteArray()

        val inputFile = File.createTempFile("exif-test", ".webp")
        val outputFile = File.createTempFile("exif-test-out", ".webp")
        try {
            inputFile.writeBytes(header)
            stripWebpMetadata(inputFile, outputFile)

            val output = outputFile.readBytes()
            assertEquals("RIFF", String(output.copyOfRange(0, 4), Charsets.US_ASCII))
            assertEquals("WEBP", String(output.copyOfRange(8, 12), Charsets.US_ASCII))
            assertEquals(output.size - 8L, readUInt32LE(output, 4))
            assertEquals(listOf("VP8X", "VP8 "), webpChunkTypes(output))

            val vp8xData = webpChunkData(output, "VP8X")
            assertEquals(0x10, vp8xData[0].toInt() and 0xFF)
            val text = String(output, Charsets.ISO_8859_1)
            assertFalse(text.contains("ExifSecret"))
            assertFalse(text.contains("XmpSecret"))
        } finally {
            inputFile.delete()
            outputFile.delete()
        }
    }

    @Test
    fun `detect format from header`() {
        assertEquals(ImageFormat.JPEG, detectImageFormat(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0, 0)))
        assertEquals(
            ImageFormat.PNG,
            detectImageFormat(PNG_SIGNATURE + ByteArray(8)),
        )
        assertEquals(
            ImageFormat.WEBP,
            detectImageFormat("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()),
        )
        assertEquals(
            ImageFormat.HEIC,
            detectImageFormat(byteArrayOf(0x18, 0, 0, 0) + "ftypheic".toByteArray()),
        )
        assertEquals(ImageFormat.UNKNOWN, detectImageFormat("GIF89a".toByteArray()))
    }

    @Test
    fun `exposure aperture and focal formatting`() {
        assertEquals("1/250 秒", formatExposureTime(0.004))
        assertEquals("2 秒", formatExposureTime(2.0))
        assertEquals("f/1.8", formatAperture(1.8))
        assertEquals("4 mm", formatFocalLength(4.0))
        assertEquals(null, formatExposureTime(0.0))
        assertEquals(null, formatAperture(0.0))
    }

    @Test
    fun `gps formatting uses hemisphere`() {
        assertEquals("北纬 31.230416°", formatLatitude(31.230416))
        assertEquals("南纬 33.868820°", formatLatitude(-33.86882))
        assertEquals("东经 121.473701°", formatLongitude(121.473701))
        assertEquals("西经 121.500000°", formatLongitude(-121.5))
        assertEquals("4", formatDecimal(4.0, 1))
        assertEquals("1.8", formatDecimal(1.8, 1))
    }

    @Test
    fun `cleaned file name removes invalid characters`() {
        assertEquals("IMG 001_clean.jpg", cleanedFileName("IMG 001.jpg", "jpg"))
        assertEquals("photo_clean.webp", cleanedFileName("photo", "webp"))
        assertEquals("a_b_c__clean.png", cleanedFileName("a:b*c?.png", "png"))
        assertEquals("image_clean.jpg", cleanedFileName(".jpg", "jpg"))
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    private fun stripJpeg(source: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        stripJpegMetadata(ByteArrayInputStream(source), output)
        return output.toByteArray()
    }

    private fun stripPng(source: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        stripPngMetadata(ByteArrayInputStream(source), output)
        return output.toByteArray()
    }

    private fun ByteArrayOutputStream.segment(marker: Int, payload: ByteArray) {
        write(0xFF)
        write(marker)
        write((payload.size + 2) ushr 8)
        write((payload.size + 2) and 0xFF)
        write(payload)
    }

    private fun pngChunk(type: String, data: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            write((data.size ushr 24) and 0xFF)
            write((data.size ushr 16) and 0xFF)
            write((data.size ushr 8) and 0xFF)
            write(data.size and 0xFF)
            write(type.toByteArray(Charsets.US_ASCII))
            write(data)
            write(ByteArray(4))
        }.toByteArray()

    private fun pngChunkTypes(bytes: ByteArray): List<String> {
        val types = mutableListOf<String>()
        var offset = PNG_SIGNATURE.size
        while (offset + 8 <= bytes.size) {
            val length = readUInt32BE(bytes, offset).toInt()
            val type = String(bytes, offset + 4, 4, Charsets.US_ASCII)
            types += type
            offset += 8 + length + 4
            if (type == "IEND") break
        }
        return types
    }

    private fun webpChunk(type: String, data: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            write(type.toByteArray(Charsets.US_ASCII))
            writeUInt32LE(data.size.toLong())
            write(data)
            if (data.size % 2 == 1) write(0)
        }.toByteArray()

    private fun webpChunkTypes(bytes: ByteArray): List<String> {
        val types = mutableListOf<String>()
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val size = readUInt32LE(bytes, offset + 4).toInt()
            types += String(bytes, offset, 4, Charsets.US_ASCII)
            offset += 8 + size + (size and 1)
        }
        return types
    }

    private fun webpChunkData(bytes: ByteArray, type: String): ByteArray {
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val size = readUInt32LE(bytes, offset + 4).toInt()
            val name = String(bytes, offset, 4, Charsets.US_ASCII)
            if (name == type) return bytes.copyOfRange(offset + 8, offset + 8 + size)
            offset += 8 + size + (size and 1)
        }
        error("chunk not found: $type")
    }

    private fun ByteArrayOutputStream.writeUInt32LE(value: Long) {
        write((value and 0xFF).toInt())
        write(((value ushr 8) and 0xFF).toInt())
        write(((value ushr 16) and 0xFF).toInt())
        write(((value ushr 24) and 0xFF).toInt())
    }

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)

    private fun readUInt32BE(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

    private companion object {
        val PNG_SIGNATURE = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
    }
}