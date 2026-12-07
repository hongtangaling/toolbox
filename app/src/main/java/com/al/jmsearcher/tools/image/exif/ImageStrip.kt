package com.al.jmsearcher.tools.image.exif

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 支持的图片容器；UNKNOWN 表示无法从文件头识别。 */
internal enum class ImageFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
) {
    JPEG("JPEG", "jpg", "image/jpeg"),
    PNG("PNG", "png", "image/png"),
    WEBP("WebP", "webp", "image/webp"),
    HEIC("HEIC/HEIF", "heic", "image/heic"),
    UNKNOWN("未知格式", "bin", "application/octet-stream"),
}

internal fun detectImageFormat(file: File): ImageFormat =
    FileInputStream(file).use { detectImageFormat(readHeader(it)) }

/** 根据文件头判断格式，只读取前 16 个字节。 */
internal fun detectImageFormat(header: ByteArray): ImageFormat {
    if (header.size >= 2 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte()) {
        return ImageFormat.JPEG
    }
    if (header.size >= PNG_SIGNATURE.size && header.copyOf(PNG_SIGNATURE.size).contentEquals(PNG_SIGNATURE)) {
        return ImageFormat.PNG
    }
    if (header.size >= 12 && ascii(header, 0, 4) == "RIFF" && ascii(header, 8, 4) == "WEBP") {
        return ImageFormat.WEBP
    }
    if (header.size >= 12 && ascii(header, 4, 4) == "ftyp") {
        val brand = ascii(header, 8, 4)
        if (brand in HEIF_BRANDS) return ImageFormat.HEIC
    }
    return ImageFormat.UNKNOWN
}

internal fun readHeader(input: InputStream, size: Int = 16): ByteArray {
    val buffer = ByteArray(size)
    var filled = 0
    while (filled < size) {
        val read = input.read(buffer, filled, size - filled)
        if (read < 0) break
        filled += read
    }
    return buffer.copyOf(filled)
}

/**
 * 无损剥离 JPEG 中的元数据：移除 APP1（EXIF/XMP）、APP13（IPTC）、
 * 其它 APP3–APP15、APP2 里的 MPF 索引，以及 COM 注释；
 * 保留 APP0（JFIF）、APP2（ICC 色彩配置）、APP14（Adobe）和所有图像数据。
 *
 * 扫描数据只复制到 EOI 为止，因此额外附加在 JPEG 后的动态照片视频等数据会被丢弃。
 */
internal fun stripJpegMetadata(input: InputStream, output: OutputStream) {
    val source = BufferedInputStream(input, COPY_BUFFER_SIZE)
    val target = BufferedOutputStream(output, COPY_BUFFER_SIZE)
    if (source.read() != 0xFF || source.read() != 0xD8) {
        throw IOException("不是有效的 JPEG 文件")
    }
    target.write(0xFF)
    target.write(0xD8)

    while (true) {
        val first = source.read()
        if (first < 0) throw IOException("JPEG 数据不完整")
        if (first != 0xFF) throw IOException("JPEG 结构异常")
        var marker = source.read()
        if (marker < 0) throw IOException("JPEG 数据不完整")
        while (marker == 0xFF) {
            marker = source.read()
            if (marker < 0) throw IOException("JPEG 数据不完整")
        }

        when {
            marker == 0xD9 -> {
                target.write(0xFF)
                target.write(0xD9)
                target.flush()
                return
            }

            marker == 0xDA -> {
                target.write(0xFF)
                target.write(0xDA)
                copyJpegSegment(source, target)
                copyJpegScanData(source, target)
                target.flush()
                return
            }

            marker in 0xD0..0xD7 || marker == 0x01 -> {
                target.write(0xFF)
                target.write(marker)
            }

            else -> {
                val length = readU16(source)
                if (length < 2) throw IOException("JPEG 段长度异常")
                val payload = readExactly(source, length - 2)
                if (shouldKeepJpegSegment(marker, payload)) {
                    target.write(0xFF)
                    target.write(marker)
                    writeU16(target, length)
                    target.write(payload)
                }
            }
        }
    }
}

/**
 * 无损剥离 PNG 中的文本、EXIF 与修改时间块。
 *
 * 只删除 tEXt / zTXt / iTXt / eXIf / tIME，其余块连同 CRC 原样复制。
 */
internal fun stripPngMetadata(input: InputStream, output: OutputStream) {
    val source = BufferedInputStream(input, COPY_BUFFER_SIZE)
    val target = BufferedOutputStream(output, COPY_BUFFER_SIZE)
    val signature = readExactly(source, PNG_SIGNATURE.size)
    if (!signature.contentEquals(PNG_SIGNATURE)) throw IOException("不是有效的 PNG 文件")
    target.write(signature)

    while (true) {
        val lengthBytes = readExactly(source, 4)
        val length = readUInt32BE(lengthBytes)
        if (length > Int.MAX_VALUE) throw IOException("PNG 块过大")
        val typeBytes = readExactly(source, 4)
        val type = ascii(typeBytes, 0, 4)
        val keep = type !in PNG_DROPPED_CHUNKS

        if (keep) {
            target.write(lengthBytes)
            target.write(typeBytes)
            copyExactly(source, target, length.toInt())
            target.write(readExactly(source, 4))
        } else {
            skipExactly(source, length)
            skipExactly(source, 4)
        }

        if (type == "IEND") break
    }
    target.flush()
}

/**
 * 无损剥离 WebP 的 EXIF / XMP 块，并清掉 VP8X 里对应的存在标记位。
 *
 * WebP 的 RIFF 长度写在文件头，因此需要可随机写入的文件，而不是普通流。
 */
internal fun stripWebpMetadata(input: File, output: File) {
    RandomAccessFile(input, "r").use { source ->
        val totalSize = source.length()
        if (totalSize < 12) throw IOException("不是有效的 WebP 文件")
        val header = ByteArray(12)
        source.readFully(header)
        if (ascii(header, 0, 4) != "RIFF" || ascii(header, 8, 4) != "WEBP") {
            throw IOException("不是有效的 WebP 文件")
        }

        RandomAccessFile(output, "rw").use { target ->
            target.setLength(0)
            target.write("RIFF".toByteArray(Charsets.US_ASCII))
            target.write(ByteArray(4))
            target.write("WEBP".toByteArray(Charsets.US_ASCII))

            var position = 12L
            while (position + 8 <= totalSize) {
                source.seek(position)
                val fourCcBytes = ByteArray(4)
                source.readFully(fourCcBytes)
                val sizeBytes = ByteArray(4)
                source.readFully(sizeBytes)
                val chunkSize = readUInt32LE(sizeBytes)
                val dataStart = position + 8
                val paddedEnd = dataStart + chunkSize + (chunkSize and 1L)
                if (paddedEnd > totalSize) throw IOException("WebP 块长度异常")
                val fourCc = ascii(fourCcBytes, 0, 4)

                when {
                    fourCc == "EXIF" || fourCc == "XMP " -> Unit

                    fourCc == "VP8X" && chunkSize >= 1 -> {
                        target.write(fourCcBytes)
                        target.write(sizeBytes)
                        source.seek(dataStart)
                        val flags = source.read()
                        if (flags < 0) throw IOException("WebP 数据不完整")
                        target.write(flags and EXIF_XMP_FLAGS.inv())
                        copyRange(source, target, chunkSize - 1)
                        if ((chunkSize and 1L) == 1L) target.write(0)
                    }

                    else -> {
                        target.write(fourCcBytes)
                        target.write(sizeBytes)
                        copyRange(source, target, chunkSize)
                        if ((chunkSize and 1L) == 1L) target.write(0)
                    }
                }
                position = paddedEnd
            }

            val riffSize = target.length() - 8
            if (riffSize > 0xFFFFFFFFL) throw IOException("WebP 文件过大")
            target.seek(4)
            writeUInt32LE(target, riffSize)
        }
    }
}

/** 曝光时间：小于 0.5 秒时显示成 1/x 秒，否则保留一位小数。 */
internal fun formatExposureTime(seconds: Double): String? {
    if (!seconds.isFinite() || seconds <= 0.0) return null
    return if (seconds < 0.5) {
        val denominator = (1.0 / seconds).roundToInt().coerceAtLeast(1)
        "1/$denominator 秒"
    } else {
        "${formatDecimal(seconds, 1)} 秒"
    }
}

internal fun formatAperture(fNumber: Double): String? {
    if (!fNumber.isFinite() || fNumber <= 0.0) return null
    return "f/${formatDecimal(fNumber, 1)}"
}

internal fun formatFocalLength(millimeters: Double): String? {
    if (!millimeters.isFinite() || millimeters <= 0.0) return null
    return "${formatDecimal(millimeters, 1)} mm"
}

internal fun formatLatitude(latitude: Double): String {
    val hemisphere = if (latitude >= 0) "北纬" else "南纬"
    return "$hemisphere ${String.format(Locale.ROOT, "%.6f", abs(latitude))}°"
}

internal fun formatLongitude(longitude: Double): String {
    val hemisphere = if (longitude >= 0) "东经" else "西经"
    return "$hemisphere ${String.format(Locale.ROOT, "%.6f", abs(longitude))}°"
}

/** 去掉小数末尾多余的 0，用于光圈、焦距等展示。 */
internal fun formatDecimal(value: Double, decimals: Int): String {
    val text = String.format(Locale.ROOT, "%.${decimals}f", value)
    return text.trimEnd('0').trimEnd('.').ifEmpty { "0" }
}

/** 由原文件名生成干净副本的文件名，去掉路径分隔符等非法字符。 */
internal fun cleanedFileName(originalName: String, extension: String): String {
    val rawBase = originalName.substringBeforeLast('.', originalName)
    val base = buildString {
        for (character in rawBase) {
            append(if (character in INVALID_FILE_CHARS || character.isISOControl()) '_' else character)
        }
    }.trim().take(MAX_BASE_NAME_LENGTH).ifBlank { "image" }
    return "${base}_clean.$extension"
}

private fun shouldKeepJpegSegment(marker: Int, payload: ByteArray): Boolean = when {
    marker == 0xE0 || marker == 0xEE -> true
    marker == 0xE2 -> startsWithBytes(payload, ICC_PROFILE_ID)
    marker in 0xE1..0xEF -> false
    marker == 0xFE -> false
    else -> true
}

private fun copyJpegSegment(source: InputStream, target: OutputStream) {
    val length = readU16(source)
    if (length < 2) throw IOException("JPEG 段长度异常")
    writeU16(target, length)
    copyExactly(source, target, length - 2)
}

/**
 * 复制熵编码扫描数据，直到 EOI 为止。
 *
 * 处理 FF00 填充、RST 重启标记，以及渐进式 JPEG 扫描之间出现的
 * DHT/SOS 等标记段；EOI 之后的内容（动态照片视频、尾随数据）不再复制。
 */
private fun copyJpegScanData(source: InputStream, target: OutputStream) {
    var previousWasFF = false
    while (true) {
        val value = source.read()
        if (value < 0) return
        if (!previousWasFF) {
            // 先不写出 0xFF：等读到下一个字节再判断是填充、重启还是普通标记，
            // 避免重复写出 FF 造成扫描数据损坏。
            if (value == 0xFF) {
                previousWasFF = true
            } else {
                target.write(value)
            }
            continue
        }
        when {
            value == 0x00 -> {
                target.write(0xFF)
                target.write(0x00)
                previousWasFF = false
            }

            value == 0xFF -> Unit

            value in 0xD0..0xD7 || value == 0x01 -> {
                target.write(0xFF)
                target.write(value)
                previousWasFF = false
            }

            value == 0xD9 -> {
                target.write(0xFF)
                target.write(0xD9)
                return
            }

            else -> {
                target.write(0xFF)
                target.write(value)
                if (value == 0xDA) {
                    copyJpegSegment(source, target)
                } else {
                    val length = readU16(source)
                    if (length < 2) throw IOException("JPEG 段长度异常")
                    writeU16(target, length)
                    copyExactly(source, target, length - 2)
                }
                previousWasFF = false
            }
        }
    }
}

private fun readU16(input: InputStream): Int {
    val high = input.read()
    val low = input.read()
    if (high < 0 || low < 0) throw IOException("图片数据不完整")
    return (high shl 8) or low
}

private fun writeU16(output: OutputStream, value: Int) {
    output.write((value ushr 8) and 0xFF)
    output.write(value and 0xFF)
}

private fun readUInt32BE(bytes: ByteArray): Long =
    ((bytes[0].toLong() and 0xFF) shl 24) or
        ((bytes[1].toLong() and 0xFF) shl 16) or
        ((bytes[2].toLong() and 0xFF) shl 8) or
        (bytes[3].toLong() and 0xFF)

private fun readUInt32LE(bytes: ByteArray): Long =
    (bytes[0].toLong() and 0xFF) or
        ((bytes[1].toLong() and 0xFF) shl 8) or
        ((bytes[2].toLong() and 0xFF) shl 16) or
        ((bytes[3].toLong() and 0xFF) shl 24)

private fun writeUInt32LE(output: RandomAccessFile, value: Long) {
    output.write((value and 0xFF).toInt())
    output.write(((value ushr 8) and 0xFF).toInt())
    output.write(((value ushr 16) and 0xFF).toInt())
    output.write(((value ushr 24) and 0xFF).toInt())
}

private fun readExactly(input: InputStream, size: Int): ByteArray {
    val data = ByteArray(size)
    var offset = 0
    while (offset < size) {
        val read = input.read(data, offset, size - offset)
        if (read < 0) throw EOFException("图片数据不完整")
        offset += read
    }
    return data
}

private fun copyExactly(input: InputStream, output: OutputStream, size: Int) {
    val buffer = ByteArray(minOf(size, COPY_BUFFER_SIZE).coerceAtLeast(1))
    var remaining = size
    while (remaining > 0) {
        val read = input.read(buffer, 0, minOf(buffer.size, remaining))
        if (read < 0) throw EOFException("图片数据不完整")
        output.write(buffer, 0, read)
        remaining -= read
    }
}

private fun skipExactly(input: InputStream, size: Long) {
    val buffer = ByteArray(COPY_BUFFER_SIZE)
    var remaining = size
    while (remaining > 0) {
        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
        if (read < 0) throw EOFException("图片数据不完整")
        remaining -= read
    }
}

private fun copyRange(source: RandomAccessFile, target: RandomAccessFile, size: Long) {
    val buffer = ByteArray(COPY_BUFFER_SIZE)
    var remaining = size
    while (remaining > 0) {
        val read = source.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
        if (read < 0) throw EOFException("WebP 数据不完整")
        target.write(buffer, 0, read)
        remaining -= read
    }
}

private fun ascii(bytes: ByteArray, offset: Int, length: Int): String =
    String(bytes, offset, length, Charsets.ISO_8859_1)

private fun startsWithBytes(bytes: ByteArray, prefix: ByteArray): Boolean {
    if (bytes.size < prefix.size) return false
    for (index in prefix.indices) {
        if (bytes[index] != prefix[index]) return false
    }
    return true
}

private val PNG_SIGNATURE = byteArrayOf(
    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
)

private val PNG_DROPPED_CHUNKS = setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")

private val HEIF_BRANDS = setOf(
    "heic", "heix", "hevc", "hevx", "mif1", "msf1", "heif", "avif", "avis",
)

private val ICC_PROFILE_ID = "ICC_PROFILE".toByteArray(Charsets.ISO_8859_1)

private val INVALID_FILE_CHARS = "\\/:*?\"<>|"

/** VP8X 标志位：0x08 = 含 EXIF，0x04 = 含 XMP。 */
private const val EXIF_XMP_FLAGS = 0x08 or 0x04

private const val COPY_BUFFER_SIZE = 64 * 1024
private const val MAX_BASE_NAME_LENGTH = 60